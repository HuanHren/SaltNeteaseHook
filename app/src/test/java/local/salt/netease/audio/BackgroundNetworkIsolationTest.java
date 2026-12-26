package local.salt.netease.audio;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.net.SocketTimeoutException;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.Assert.*;

/** Synthetic bytes only; characterizes the existing streaming architecture, not device policy. */
public class BackgroundNetworkIsolationTest {
    @Rule public final TemporaryFolder temp = new TemporaryFolder();

    @Test public void uncachedRangeFailsDuringNetworkLossButCachedRangeAndRecoveryRemainExact() throws Exception {
        byte[] data = AudioTestSupport.bytes(768 * 1024, 13);
        AtomicBoolean blocked = new AtomicBoolean();
        AudioTestSupport.FakeTransport transport = new AudioTestSupport.FakeTransport((request, token) -> {
            if (blocked.get()) throw new SocketTimeoutException("synthetic network suspension");
            return AudioTestSupport.partial(data, request);
        });
        AudioBlobStore store = new AudioBlobStore(temp.newFolder("range"));
        AudioDownloader downloader = new AudioDownloader(store, transport, Runnable::run);
        try (RangedAudioReader reader = new RangedAudioReader(
                AudioTestSupport.grant("fixture", 1, 1), store, transport, downloader, null, 256 * 1024, 16)) {
            assertEquals(data.length, reader.length(CancellationToken.NONE));
            assertEquals(1, transport.requestCount());
            blocked.set(true);
            byte[] cached = new byte[4096];
            assertEquals(cached.length, reader.read(0, cached, 0, cached.length, CancellationToken.NONE));
            assertArrayEquals(Arrays.copyOfRange(data, 0, cached.length), cached);
            assertEquals(1, transport.requestCount());
            byte[] missing = new byte[4096];
            int offset = 256 * 1024;
            try {
                reader.read(offset, missing, 0, missing.length, CancellationToken.NONE);
                fail("Uncached data must not masquerade as silence or EOF");
            } catch (SocketTimeoutException expected) {
                assertArrayEquals(new byte[missing.length], missing);
            }
            assertEquals(3, transport.requestCount());
            blocked.set(false);
            assertEquals(missing.length, reader.read(offset, missing, 0, missing.length, CancellationToken.NONE));
            assertArrayEquals(Arrays.copyOfRange(data, offset, offset + missing.length), missing);
            assertEquals(4, transport.requestCount());
        } finally {
            downloader.close();
        }
    }

    @Test public void completeValidatedCacheCanReadAndSeekWithoutNetworkWhileProviderIsAlive() throws Exception {
        byte[] data = AudioTestSupport.bytes(768 * 1024, 17);
        AtomicBoolean blocked = new AtomicBoolean();
        AudioTestSupport.FakeTransport transport = new AudioTestSupport.FakeTransport((request, token) -> {
            if (blocked.get()) throw new SocketTimeoutException("synthetic network suspension");
            return AudioTestSupport.partial(data, request);
        });
        AudioBlobStore store = new AudioBlobStore(temp.newFolder("complete"));
        AudioDownloader downloader = new AudioDownloader(store, transport, Runnable::run);
        AudioGrant grant = AudioTestSupport.grant("fixture", 2, 1);
        try {
            downloader.materialize(grant, CancellationToken.NONE);
            assertEquals(1, transport.requestCount());
            blocked.set(true);
            try (RangedAudioReader reader = new RangedAudioReader(grant, store, transport, downloader,
                    null, 256 * 1024, 16)) {
                assertEquals(data.length, reader.length(CancellationToken.NONE));
                byte[] sample = new byte[4096];
                int offset = data.length - sample.length;
                assertEquals(sample.length, reader.read(offset, sample, 0, sample.length, CancellationToken.NONE));
                assertArrayEquals(Arrays.copyOfRange(data, offset, data.length), sample);
                assertEquals(sample.length, reader.read(0, sample, 0, sample.length, CancellationToken.NONE));
                assertArrayEquals(Arrays.copyOfRange(data, 0, sample.length), sample);
            }
            assertEquals(1, transport.requestCount());
        } finally {
            downloader.close();
        }
    }
}
