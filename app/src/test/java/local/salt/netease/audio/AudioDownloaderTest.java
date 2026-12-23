package local.salt.netease.audio;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.net.SocketTimeoutException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

public class AudioDownloaderTest {
    @Rule
    public final TemporaryFolder temporary = new TemporaryFolder();

    @Test
    public void completePathAcceptsStrict200And206() throws Exception {
        for (int status : new int[]{200, 206}) {
            byte[] data = AudioTestSupport.bytes(128, status);
            AudioTestSupport.FakeTransport transport = new AudioTestSupport.FakeTransport(
                    (request, token) -> status == 200
                            ? AudioTestSupport.response(200, data, data.length, null, null)
                            : AudioTestSupport.response(206, data, data.length,
                            "bytes 0-127/128", null));
            AudioBlobStore store = new AudioBlobStore(temporary.newFolder("full-" + status));
            AudioDownloader downloader = new AudioDownloader(store, transport, Runnable::run);
            AudioBlobStore.CacheEntry entry = downloader.materialize(
                    AudioTestSupport.grant("a", status, 1L), CancellationToken.NONE);
            assertEquals(data.length, entry.getLength());
            assertNotNull(store.findValid(entry.getKey()));
            downloader.close();
        }
    }

    @Test
    public void completePathRejects401403416TimeoutTruncationAndDisconnect() throws Exception {
        for (int status : new int[]{401, 403, 416}) {
            AudioTestSupport.FakeTransport transport = new AudioTestSupport.FakeTransport(
                    (request, token) -> AudioTestSupport.response(status, new byte[0], 0L,
                            status == 416 ? "bytes */100" : null, null));
            expectDownloadFailure("status-" + status, status, transport);
        }
        expectDownloadFailure("timeout", -1, new AudioTestSupport.FakeTransport(
                (request, token) -> {
                    throw new SocketTimeoutException("timeout");
                }));
        expectDownloadFailure("truncated", -1, new AudioTestSupport.FakeTransport(
                (request, token) -> AudioTestSupport.response(200, new byte[10], 20L,
                        null, null)));
        expectDownloadFailure("disconnect", -1, new AudioTestSupport.FakeTransport(
                (request, token) -> new HttpTransport.Response(200, null, 20L,
                        new AudioTestSupport.DisconnectStream(new byte[10]))));
    }

    @Test
    public void concurrentFullDownloadsUseSingleFlightAndPublishOnce() throws Exception {
        byte[] data = AudioTestSupport.bytes(1_024, 6);
        AtomicInteger requests = new AtomicInteger();
        AudioTestSupport.FakeTransport transport = new AudioTestSupport.FakeTransport(
                (request, token) -> {
                    requests.incrementAndGet();
                    try {
                        Thread.sleep(100L);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                    return AudioTestSupport.response(200, data, data.length, null, null);
                });
        AudioBlobStore store = new AudioBlobStore(temporary.newFolder("concurrent-full"));
        ExecutorService executor = Executors.newCachedThreadPool();
        AudioDownloader downloader = new AudioDownloader(store, transport, executor);
        AudioGrant grant = AudioTestSupport.grant("a", 99L, 1L);
        List<Future<AudioBlobStore.CacheEntry>> futures = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            futures.add(executor.submit(() -> downloader.materialize(grant,
                    CancellationToken.NONE)));
        }
        for (Future<AudioBlobStore.CacheEntry> future : futures) {
            assertEquals(data.length, future.get(3, TimeUnit.SECONDS).getLength());
        }
        assertEquals(1, requests.get());
        assertEquals(1, store.size());
        downloader.close();
        executor.shutdownNow();
    }

    private void expectDownloadFailure(String folder, int expectedStatus,
                                       HttpTransport transport) throws Exception {
        AudioBlobStore store = new AudioBlobStore(temporary.newFolder(folder));
        AudioDownloader downloader = new AudioDownloader(store, transport, Runnable::run);
        try {
            downloader.materialize(AudioTestSupport.grant("a", 100L, 1L),
                    CancellationToken.NONE);
            fail("Expected download failure");
        } catch (IOException expected) {
            if (expectedStatus > 0) {
                assertEquals(expectedStatus, ((HttpStatusException) expected).getStatusCode());
            }
        }
        assertEquals(0, store.size());
        downloader.close();
    }
}
