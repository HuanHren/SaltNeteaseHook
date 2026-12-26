package local.salt.netease.audio;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.io.InputStream;
import java.net.SocketTimeoutException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

public class RangedAudioReaderTest {
    @Test public void briefOfflineWindowWaitsAndReturnsExactSameRange() throws Exception {
        byte[] data = AudioTestSupport.bytes(64, 7);
        AtomicInteger attempts = new AtomicInteger();
        AudioTestSupport.FakeTransport transport = new AudioTestSupport.FakeTransport((request, token) -> {
            if (request.getRangeStart() == 16 && attempts.incrementAndGet() <= 2)
                throw new java.net.UnknownHostException("offline fixture");
            return AudioTestSupport.partial(data, request);
        });
        try (RangedAudioReader reader = reader("outage", transport, AudioTestSupport.grant("a", 1L, 1L), null, 16)) {
            reader.length(CancellationToken.NONE);
            byte[] out = new byte[16];
            assertEquals(16, reader.read(16, out, 0, 16, CancellationToken.NONE));
            assertArrayEquals(Arrays.copyOfRange(data, 16, 32), out);
            assertEquals(3, attempts.get());
        }
    }
    @Rule
    public final TemporaryFolder temporary = new TemporaryFolder();

    @Test
    public void http206ReadsAcrossBlocksAndConcurrentBinderThreads() throws Exception {
        byte[] data = AudioTestSupport.bytes(1_000, 4);
        AudioTestSupport.FakeTransport transport = new AudioTestSupport.FakeTransport(
                (request, token) -> AudioTestSupport.partial(data, request));
        RangedAudioReader reader = reader("206", transport, AudioTestSupport.grant("a", 1L, 1L),
                null, 64);
        assertEquals(data.length, reader.length(CancellationToken.NONE));
        byte[] actual = new byte[400];
        assertEquals(actual.length, reader.read(120, actual, 0, actual.length,
                CancellationToken.NONE));
        assertArrayEquals(Arrays.copyOfRange(data, 120, 520), actual);

        ExecutorService executor = Executors.newFixedThreadPool(8);
        List<Future<?>> futures = new ArrayList<>();
        for (int thread = 0; thread < 16; thread++) {
            final int position = thread * 37;
            futures.add(executor.submit(() -> {
                byte[] chunk = new byte[113];
                int read = reader.read(position, chunk, 0, chunk.length, CancellationToken.NONE);
                assertEquals(chunk.length, read);
                assertArrayEquals(Arrays.copyOfRange(data, position, position + read), chunk);
                return null;
            }));
        }
        for (Future<?> future : futures) {
            future.get(3, TimeUnit.SECONDS);
        }
        executor.shutdownNow();
        reader.close();
    }

    @Test
    public void shortValid206ResponsesFillEveryBlockWithoutFalseEof() throws Exception {
        byte[] data = AudioTestSupport.bytes(83, 9);
        AudioTestSupport.FakeTransport transport = new AudioTestSupport.FakeTransport((request, token) -> {
            long start = request.getRangeStart();
            long end = Math.min(request.getRangeEnd(), start + 6L);
            return AudioTestSupport.partial(data, new HttpTransport.Request(request.getUrl(), request.getHeaders(), start, end));
        });
        RangedAudioReader reader = reader("short-206", transport, AudioTestSupport.grant("a", 91L, 1L), null, 32);
        assertEquals(data.length, reader.length(CancellationToken.NONE));
        byte[] actual = new byte[70];
        assertEquals(actual.length, reader.read(5, actual, 0, actual.length, CancellationToken.NONE));
        assertArrayEquals(Arrays.copyOfRange(data, 5, 75), actual);
        assertEquals(8, reader.read(75, new byte[16], 0, 16, CancellationToken.NONE));
        assertEquals(-1, reader.read(83, new byte[1], 0, 1, CancellationToken.NONE));
        reader.close();
    }

    @Test
    public void oneTransientNetworkFailureResumesSameBlockWithoutSkippingBytes() throws Exception {
        byte[] data = AudioTestSupport.bytes(72, 5);
        AtomicInteger calls = new AtomicInteger();
        AudioTestSupport.FakeTransport transport = new AudioTestSupport.FakeTransport((request, token) -> {
            if (calls.incrementAndGet() == 2) throw new SocketTimeoutException("synthetic");
            return AudioTestSupport.partial(data, request);
        });
        RangedAudioReader reader = reader("retry", transport, AudioTestSupport.grant("a", 92L, 1L), null, 16);
        assertEquals(data.length, reader.length(CancellationToken.NONE));
        byte[] actual = new byte[data.length];
        assertEquals(data.length, reader.read(0, actual, 0, actual.length, CancellationToken.NONE));
        assertArrayEquals(data, actual);
        assertEquals(6, calls.get());
        reader.close();
    }

    @Test
    public void expiringGrantRenewsBeforeNextUncachedBlockAndPreservesLength() throws Exception {
        byte[] data = AudioTestSupport.bytes(33, 5);
        java.util.concurrent.atomic.AtomicLong now = new java.util.concurrent.atomic.AtomicLong(1000L);
        AudioGrant initial = AudioTestSupport.grant("a", 94L, 1L);
        AtomicInteger refreshes = new AtomicInteger();
        AudioTestSupport.FakeTransport transport = new AudioTestSupport.FakeTransport((request, token) -> {
            if (request.getRangeStart() > 0L) assertEquals("https://cdn.example/fresh", request.getUrl());
            return AudioTestSupport.partial(data, request);
        });
        AudioBlobStore store = new AudioBlobStore(temporary.newFolder("expiry"));
        AudioDownloader downloader = new AudioDownloader(store, transport, Runnable::run);
        RangedAudioReader reader = new RangedAudioReader(initial, store, transport, downloader,
                (previous, token) -> {
                    refreshes.incrementAndGet();
                    return new AudioGrant(previous.getAccountId(), previous.getSongId(), previous.getSourceInfo(),
                            "https://cdn.example/fresh", previous.getHeaders(), now.get());
                }, 16, 4, now::get);
        assertEquals(data.length, reader.length(CancellationToken.NONE));
        now.set(118_000L);
        byte[] actual = new byte[17];
        assertEquals(actual.length, reader.read(16, actual, 0, actual.length, CancellationToken.NONE));
        assertArrayEquals(Arrays.copyOfRange(data, 16, 33), actual);
        assertEquals(1, refreshes.get());
        assertEquals(data.length, reader.length(CancellationToken.NONE));
        reader.close();
        downloader.close();
    }

    @Test
    public void knownVersionCanRenewWithoutEtagButUnknownVersionCannotMixBytes() throws Exception {
        byte[] data = AudioTestSupport.bytes(24, 3);
        for (long version : new long[]{0L, 9L}) {
            AtomicInteger requests = new AtomicInteger();
            AudioTestSupport.FakeTransport transport = new AudioTestSupport.FakeTransport((request, token) -> {
                if (requests.incrementAndGet() == 2) return AudioTestSupport.response(403, new byte[0], 0L, null, null);
                return AudioTestSupport.partial(data, request, null);
            });
            RangedAudioReader reader = reader("no-etag-" + version, transport, AudioTestSupport.grant("a", 95L, version),
                    (previous, token) -> AudioTestSupport.grant("a", 95L, version), 8);
            assertEquals(24, reader.length(CancellationToken.NONE));
            byte[] second = new byte[8];
            if (version == 0L) {
                try {
                    reader.read(8, second, 0, second.length, CancellationToken.NONE);
                    fail("Unknown content identity cannot be silently mixed");
                } catch (SourceChangedException expected) {
                    assertArrayEquals(new byte[8], second);
                }
            } else {
                assertEquals(8, reader.read(8, second, 0, 8, CancellationToken.NONE));
                assertArrayEquals(Arrays.copyOfRange(data, 8, 16), second);
            }
            reader.close();
        }
    }

    @Test
    public void rateLimitIsNotRetriedOrTreatedAsEof() throws Exception {
        AudioTestSupport.FakeTransport transport = new AudioTestSupport.FakeTransport((request, token) ->
                AudioTestSupport.response(429, new byte[0], 0, null, null));
        RangedAudioReader reader = reader("rate", transport, AudioTestSupport.grant("a", 93L, 1L), null, 16);
        try {
            reader.length(CancellationToken.NONE);
            fail("Expected rate-limited read to fail");
        } catch (HttpStatusException expected) {
            assertEquals(429, expected.getStatusCode());
        }
        assertEquals(1, transport.requestCount());
        reader.close();
    }

    @Test
    public void http200MaterializesWholeFileThenRandomAccessUsesCache() throws Exception {
        byte[] data = AudioTestSupport.bytes(900, 9);
        AudioTestSupport.FakeTransport transport = new AudioTestSupport.FakeTransport(
                (request, token) -> AudioTestSupport.response(200, data, data.length, null, null));
        AudioGrant grant = AudioTestSupport.grant("a", 2L, 1L);
        AudioBlobStore store = new AudioBlobStore(temporary.newFolder("200"));
        AudioDownloader downloader = new AudioDownloader(store, transport, Runnable::run);
        RangedAudioReader first = new RangedAudioReader(grant, store, transport, downloader,
                null, 64, 4);
        byte[] actual = new byte[100];
        assertEquals(100, first.read(400, actual, 0, 100, CancellationToken.NONE));
        assertArrayEquals(Arrays.copyOfRange(data, 400, 500), actual);
        assertEquals(1, transport.requestCount());
        first.close();

        RangedAudioReader second = new RangedAudioReader(grant, store, transport, downloader,
                null, 64, 4);
        assertEquals(data.length, second.length(CancellationToken.NONE));
        assertEquals(1, transport.requestCount());
        second.close();
        downloader.close();
    }

    @Test
    public void http401And403RefreshAuthorizationOnce() throws Exception {
        for (int status : new int[]{401, 403}) {
            byte[] data = AudioTestSupport.bytes(32, status);
            AtomicInteger responses = new AtomicInteger();
            AudioTestSupport.FakeTransport transport = new AudioTestSupport.FakeTransport(
                    (request, token) -> responses.getAndIncrement() == 0
                            ? AudioTestSupport.response(status, new byte[0], 0L, null, null)
                            : AudioTestSupport.partial(data, request));
            AtomicInteger refreshes = new AtomicInteger();
            RangedAudioReader reader = reader("auth-" + status, transport,
                    AudioTestSupport.grant("a", 3L, 1L), (previous, token) -> {
                        refreshes.incrementAndGet();
                        return AudioTestSupport.grant("a", 3L, 1L);
                    }, 8);
            assertEquals(data.length, reader.length(CancellationToken.NONE));
            assertEquals(1, refreshes.get());
            assertEquals(2, responses.get());
            reader.close();
        }
    }

    @Test
    public void failedRenewalAfterForbiddenCannotLoopOnRevokedUrl() throws Exception {
        AtomicInteger refreshes = new AtomicInteger();
        AudioTestSupport.FakeTransport transport = new AudioTestSupport.FakeTransport((req, token) ->
                AudioTestSupport.response(403, new byte[0], 0, null, null));
        try (RangedAudioReader reader = reader("renewal-offline", transport,
                AudioTestSupport.grant("a", 3L, 1L), (previous, token) -> {
                    refreshes.incrementAndGet();
                    throw new java.net.UnknownHostException("offline");
                }, 8)) {
            expectIOException(reader);
            expectIOException(reader);
            assertEquals(1, transport.requestCount());
            assertEquals(1, refreshes.get());
        }
    }

    @Test
    public void http416AtKnownEofIsNotARequestAndInitial416ReturnsLength() throws Exception {
        byte[] data = AudioTestSupport.bytes(16, 1);
        AudioTestSupport.FakeTransport transport = new AudioTestSupport.FakeTransport(
                (request, token) -> AudioTestSupport.partial(data, request));
        RangedAudioReader reader = reader("416-eof", transport,
                AudioTestSupport.grant("a", 4L, 1L), null, 8);
        assertEquals(16L, reader.length(CancellationToken.NONE));
        int requests = transport.requestCount();
        assertEquals(-1, reader.read(16, new byte[1], 0, 1, CancellationToken.NONE));
        assertEquals(requests, transport.requestCount());
        reader.close();

        RangedAudioReader empty = reader("416-empty", new AudioTestSupport.FakeTransport(
                (request, token) -> AudioTestSupport.response(416, new byte[0], 0L,
                        "bytes */0", null)), AudioTestSupport.grant("a", 5L, 1L), null, 8);
        assertEquals(0L, empty.length(CancellationToken.NONE));
        assertEquals(-1, empty.read(0, new byte[1], 0, 1, CancellationToken.NONE));
        empty.close();
    }

    @Test
    public void lengthAndVersionChangesRejectRefreshWithoutMixingBytes() throws Exception {
        byte[] oldData = AudioTestSupport.bytes(16, 1);
        byte[] newData = AudioTestSupport.bytes(32, 80);
        AtomicInteger responses = new AtomicInteger();
        AudioTestSupport.FakeTransport transport = new AudioTestSupport.FakeTransport(
                (request, token) -> {
                    int call = responses.incrementAndGet();
                    if (call == 2) {
                        return AudioTestSupport.response(416, new byte[0], 0L,
                                "bytes */32", null);
                    }
                    return AudioTestSupport.partial(call == 1 ? oldData : newData, request);
                });
        AtomicInteger refreshes = new AtomicInteger();
        RangedAudioReader reader = reader("length-change", transport,
                AudioTestSupport.grant("a", 6L, 1L), (previous, token) -> {
                    refreshes.incrementAndGet();
                    return AudioTestSupport.grant("a", 6L, 2L);
                }, 8);
        byte[] first = new byte[8];
        assertEquals(8, reader.read(0, first, 0, 8, CancellationToken.NONE));
        assertArrayEquals(Arrays.copyOfRange(oldData, 0, 8), first);
        byte[] second = new byte[8];
        try {
            reader.read(8, second, 0, 8, CancellationToken.NONE);
            fail("A descriptor must not switch content versions");
        } catch (SourceChangedException expected) {
            assertArrayEquals(new byte[8], second);
        }
        assertEquals(1, refreshes.get());
        reader.close();
    }

    @Test
    public void validatorChangeRejectsRefreshedDifferentVersion() throws Exception {
        byte[] oldData = AudioTestSupport.bytes(16, 1);
        byte[] newData = AudioTestSupport.bytes(16, 100);
        AtomicInteger responses = new AtomicInteger();
        AudioTestSupport.FakeTransport transport = new AudioTestSupport.FakeTransport(
                (request, token) -> {
                    int call = responses.incrementAndGet();
                    if (call == 1) {
                        return AudioTestSupport.partial(oldData, request, "\"v1\"");
                    }
                    return AudioTestSupport.partial(call == 2 ? oldData : newData, request,
                            "\"v2\"");
                });
        RangedAudioReader reader = reader("validator-change", transport,
                AudioTestSupport.grant("a", 7L, 1L), (previous, token) ->
                        AudioTestSupport.grant("a", 7L, 2L), 8);
        assertEquals(8, reader.read(0, new byte[8], 0, 8, CancellationToken.NONE));
        byte[] changed = new byte[8];
        try {
            reader.read(8, changed, 0, 8, CancellationToken.NONE);
            fail("Cannot mix a different version into this descriptor");
        } catch (SourceChangedException expected) {
            assertArrayEquals(new byte[8], changed);
        }
        reader.close();
    }

    @Test
    public void timeoutTruncationAndDisconnectAreFailuresNotFakeAudio() throws Exception {
        RangedAudioReader timeout = reader("timeout", new AudioTestSupport.FakeTransport(
                (request, token) -> {
                    throw new SocketTimeoutException("simulated timeout");
                }), AudioTestSupport.grant("a", 8L, 1L), null, 8);
        expectIOException(timeout);
        timeout.close();

        AudioTestSupport.FakeTransport truncatedTransport = new AudioTestSupport.FakeTransport(
                (request, token) -> AudioTestSupport.response(206, new byte[4], 8L,
                        "bytes 0-7/8", null));
        RangedAudioReader truncated = reader("truncated", truncatedTransport,
                AudioTestSupport.grant("a", 9L, 1L), null, 8);
        expectIOException(truncated);
        truncated.close();

        AudioTestSupport.FakeTransport disconnectedTransport = new AudioTestSupport.FakeTransport(
                (request, token) -> new HttpTransport.Response(206,
                        java.util.Collections.singletonMap("Content-Range", "bytes 0-7/8"),
                        8L, new AudioTestSupport.DisconnectStream(new byte[4])));
        RangedAudioReader disconnected = reader("disconnect", disconnectedTransport,
                AudioTestSupport.grant("a", 10L, 1L), null, 8);
        expectIOException(disconnected);
        disconnected.close();
    }

    @Test
    public void malformed200206And416MetadataIsRejected() throws Exception {
        RangedAudioReader missing206 = reader("bad206", new AudioTestSupport.FakeTransport(
                (request, token) -> AudioTestSupport.response(206, new byte[8], 8L,
                        null, null)), AudioTestSupport.grant("a", 11L, 1L), null, 8);
        expectIOException(missing206);
        missing206.close();
        RangedAudioReader missing416 = reader("bad416", new AudioTestSupport.FakeTransport(
                (request, token) -> AudioTestSupport.response(416, new byte[0], 0L,
                        null, null)), AudioTestSupport.grant("a", 12L, 1L), null, 8);
        expectIOException(missing416);
        missing416.close();
        RangedAudioReader unexpected = reader("bad200", new AudioTestSupport.FakeTransport(
                (request, token) -> AudioTestSupport.response(204, new byte[0], 0L,
                        null, null)), AudioTestSupport.grant("a", 13L, 1L), null, 8);
        expectIOException(unexpected);
        unexpected.close();
    }

    @Test
    public void closeCancelsActiveReadAndReleasesResponse() throws Exception {
        CountDownLatch reading = new CountDownLatch(1);
        CountDownLatch unblock = new CountDownLatch(1);
        final boolean[] bodyClosed = {false};
        InputStream blocking = new InputStream() {
            @Override
            public int read(byte[] buffer, int offset, int length) throws IOException {
                reading.countDown();
                try {
                    unblock.await(2, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                throw new IOException("Read aborted");
            }

            @Override
            public int read() throws IOException {
                return read(new byte[1], 0, 1);
            }

            @Override
            public void close() {
                bodyClosed[0] = true;
                unblock.countDown();
            }
        };
        AudioTestSupport.FakeTransport transport = new AudioTestSupport.FakeTransport(
                (request, token) -> {
                    HttpTransport.Response response = new HttpTransport.Response(206,
                            java.util.Collections.singletonMap("Content-Range", "bytes 0-7/8"),
                            8L, blocking);
                    token.onCancel(() -> {
                        try {
                            response.close();
                        } catch (IOException ignored) {
                        }
                    });
                    return response;
                });
        RangedAudioReader reader = reader("close", transport,
                AudioTestSupport.grant("a", 14L, 1L), null, 8);
        ExecutorService executor = Executors.newSingleThreadExecutor();
        Future<?> pending = executor.submit(() -> {
            try {
                reader.read(0, new byte[8], 0, 8, CancellationToken.NONE);
                return null;
            } catch (Exception expected) {
                return expected;
            }
        });
        assertTrue(reading.await(2, TimeUnit.SECONDS));
        reader.close();
        Object outcome = pending.get(2, TimeUnit.SECONDS);
        assertTrue(outcome instanceof Exception);
        assertTrue(bodyClosed[0]);
        executor.shutdownNow();
    }

    private RangedAudioReader reader(String folder, HttpTransport transport, AudioGrant grant,
                                     RangedAudioReader.GrantRefresher refresher, int blockSize)
            throws Exception {
        AudioBlobStore store = new AudioBlobStore(temporary.newFolder(folder));
        AudioDownloader downloader = new AudioDownloader(store, transport, Runnable::run);
        return new RangedAudioReader(grant, store, transport, downloader, refresher, blockSize, 8, () -> 1000L);
    }

    private static void expectIOException(RangedAudioReader reader) throws Exception {
        try {
            reader.length(CancellationToken.NONE);
            fail("Expected an IOException");
        } catch (IOException expected) {
            // Expected.
        }
    }
}
