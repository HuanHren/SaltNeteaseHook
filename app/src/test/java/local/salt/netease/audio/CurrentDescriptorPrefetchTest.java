package local.salt.netease.audio;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import java.io.IOException;
import java.util.concurrent.*;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import static org.junit.Assert.*;

public class CurrentDescriptorPrefetchTest {
    @Rule public TemporaryFolder temp = new TemporaryFolder();
    private static final int BLOCK = 64;
    private final byte[] data = AudioTestSupport.bytes(BLOCK * 10, 9);

    private RangedAudioReader reader(HttpTransport transport) throws Exception {
        AudioBlobStore store = new AudioBlobStore(temp.newFolder());
        return new RangedAudioReader(AudioTestSupport.grant("fixture", 1, 1), store, transport,
                new AudioDownloader(store, transport, Runnable::run), null, BLOCK, 6, () -> 2000L);
    }

    private void consume(RangedAudioReader reader, int start) throws Exception {
        byte[] out = new byte[32];
        assertEquals(32, reader.read(start, out, 0, out.length, CancellationToken.NONE));
        assertArrayEquals(Arrays.copyOfRange(data, start, start + 32), out);
    }

    @Test public void cooldownSurvivesRepeatedDemandAfterSpeculativeRateLimit() throws Exception {
        AudioTestSupport.FakeTransport transport = new AudioTestSupport.FakeTransport((req, token) ->
                req.getRangeStart() == 0 ? AudioTestSupport.partial(data, req) :
                        AudioTestSupport.response(429, new byte[0], 0, null, null));
        try (RangedAudioReader reader = reader(transport)) {
            consume(reader, 0); consume(reader, 32);
            reader.prefetchFollowingBlocks(0, 32, 32, 32, () -> true, CancellationToken.NONE);
            for (int i=0; i<3; i++) {
                try { consume(reader, 64); fail(); }
                catch (HttpStatusException e) { assertEquals(429, e.getStatusCode()); }
            }
            assertEquals(2, transport.requestCount());
            consume(reader, 0);
        }
    }

    @Test public void stalledSpeculativeTransportCannotBlockDemandEvenIfItIgnoresCancellation() throws Exception {
        CountDownLatch busy = new CountDownLatch(1), finish = new CountDownLatch(1);
        AudioTestSupport.FakeTransport transport = new AudioTestSupport.FakeTransport((req, token) -> {
            if (req.getRangeStart() == 64) {
                busy.countDown();
                try { finish.await(5, TimeUnit.SECONDS); }
                catch (InterruptedException interrupted) { throw new IOException(interrupted); }
            }
            return AudioTestSupport.partial(data, req);
        });
        ExecutorService worker = Executors.newFixedThreadPool(2);
        try (RangedAudioReader reader = reader(transport)) {
            consume(reader, 0); consume(reader, 32);
            Future<Integer> ahead = worker.submit(() -> reader.prefetchFollowingBlocks(0,32,32,32,
                    () -> true, CancellationToken.NONE));
            assertTrue(busy.await(2,TimeUnit.SECONDS));
            worker.submit(() -> { consume(reader, 320); return null; }).get(1, TimeUnit.SECONDS);
            finish.countDown();
            assertEquals(0, (int) ahead.get(2, TimeUnit.SECONDS));
        } finally { finish.countDown(); worker.shutdownNow(); }
    }

    @Test public void blockingDisconnectCallbackCannotHoldTheDemandLock() throws Exception {
        CountDownLatch busy = new CountDownLatch(1), disconnect = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        AudioTestSupport.FakeTransport transport = new AudioTestSupport.FakeTransport((req, token) -> {
            if (req.getRangeStart() == BLOCK) {
                try (CancellationToken.Registration ignored = token.onCancel(() -> {
                    disconnect.countDown();
                    try { release.await(5, TimeUnit.SECONDS); }
                    catch (InterruptedException e) { Thread.currentThread().interrupt(); }
                })) {
                    busy.countDown();
                    try { release.await(5, TimeUnit.SECONDS); }
                    catch (InterruptedException e) { throw new IOException(e); }
                    token.throwIfCancelled();
                }
            }
            return AudioTestSupport.partial(data, req);
        });
        ExecutorService workers = Executors.newFixedThreadPool(2);
        try (RangedAudioReader reader = reader(transport)) {
            consume(reader, 0); consume(reader, 32);
            Future<Integer> ahead = workers.submit(() -> reader.prefetchFollowingBlocks(
                    0, 32, 32, 32, () -> true, CancellationToken.NONE));
            assertTrue(busy.await(2, TimeUnit.SECONDS));
            Future<?> demand = workers.submit(() -> { consume(reader, 320); return null; });
            try {
                assertTrue(disconnect.await(2, TimeUnit.SECONDS));
                demand.get(1, TimeUnit.SECONDS);
            } finally { release.countDown(); }
            assertEquals(0, (int) ahead.get(2, TimeUnit.SECONDS));
        } finally { release.countDown(); workers.shutdownNow(); }
    }

    @Test public void nonAdjacentCallbackInsideWindowDoesNotLoseOfflineCoverage() throws Exception {
        AtomicBoolean offline = new AtomicBoolean();
        AudioTestSupport.FakeTransport transport = new AudioTestSupport.FakeTransport((req, token) -> {
            if (offline.get()) throw new IOException("offline");
            return AudioTestSupport.partial(data, req);
        });
        try (RangedAudioReader reader = reader(transport);
             CurrentDescriptorReadAhead ahead = new CurrentDescriptorReadAhead(reader, Runnable::run, () -> true)) {
            consume(reader, 0); ahead.onReadCompleted(0, 32);
            consume(reader, 32); ahead.onReadCompleted(32, 32);
            assertEquals(5, transport.requestCount());
            offline.set(true);
            // AppFuse need not deliver every intermediate page through this callback.
            consume(reader, 128); ahead.onReadCompleted(128, 32);
            consume(reader, 192);
            consume(reader, 256);
            assertEquals(5, transport.requestCount());
            assertThrows(IOException.class, () -> consume(reader, 64)); // skipped range reclaimed
        }
    }

    @Test public void overlappingForwardWindowDoesNotFetchTheSameBlocksAgain() throws Exception {
        AudioTestSupport.FakeTransport transport = new AudioTestSupport.FakeTransport(
                (req, token) -> AudioTestSupport.partial(data, req));
        try (RangedAudioReader reader = reader(transport);
             CurrentDescriptorReadAhead ahead = new CurrentDescriptorReadAhead(reader, Runnable::run, () -> true)) {
            for (int at : new int[]{0, 32, 128, 160, 256, 288}) {
                consume(reader, at);
                ahead.onReadCompleted(at, 32);
            }
            assertEquals(9, transport.requestCount());
        }
    }

    @Test public void backwardSeekReclaimsTheOldWindowAndRefillsTheNewOne() throws Exception {
        AtomicBoolean offline = new AtomicBoolean();
        AudioTestSupport.FakeTransport transport = new AudioTestSupport.FakeTransport((req, token) -> {
            if (offline.get()) throw new IOException("offline");
            return AudioTestSupport.partial(data, req);
        });
        try (RangedAudioReader reader = reader(transport);
             CurrentDescriptorReadAhead ahead = new CurrentDescriptorReadAhead(reader, Runnable::run, () -> true)) {
            for (int at : new int[]{320, 352, 0, 32}) {
                consume(reader, at);
                ahead.onReadCompleted(at, 32);
            }
            offline.set(true);
            for (int at = 64; at < 320; at += 32) consume(reader, at);
            assertThrows(IOException.class, () -> consume(reader, 384));
        }
    }

    @Test public void farDemandBlocksCannotStarveACloserPrefetchOnRewind() throws Exception {
        AudioTestSupport.FakeTransport transport = new AudioTestSupport.FakeTransport(
                (req, token) -> AudioTestSupport.partial(data, req));
        try (RangedAudioReader reader = reader(transport)) {
            for (int i = 5; i < 10; i++) consume(reader, BLOCK * i);
            consume(reader, 0); consume(reader, 32);
            assertEquals(4, reader.prefetchFollowingBlocks(0, 32, 32, 32, () -> true, CancellationToken.NONE));
            assertEquals(0, reader.prefetchFollowingBlocks(0, 32, 32, 32, () -> true, CancellationToken.NONE));
            assertEquals(10, transport.requestCount());
        }
    }

    @Test public void revokedSchedulerReclaimsPreviouslyCompletedFutureBlocks() throws Exception {
        AtomicBoolean current = new AtomicBoolean(true);
        AudioTestSupport.FakeTransport transport = new AudioTestSupport.FakeTransport((req, token) -> {
            if (!current.get()) throw new IOException("offline");
            return AudioTestSupport.partial(data, req);
        });
        try (RangedAudioReader reader = reader(transport);
             CurrentDescriptorReadAhead ahead = new CurrentDescriptorReadAhead(reader, Runnable::run, current::get)) {
            consume(reader, 0); ahead.onReadCompleted(0, 32);
            consume(reader, 32); ahead.onReadCompleted(32, 32);
            assertEquals(5, transport.requestCount());
            current.set(false);
            consume(reader, 64); ahead.onReadCompleted(64, 32);
            assertThrows(IOException.class, () -> consume(reader, 128));
            current.set(true);
            ahead.onReadCompleted(96, 32);
            assertEquals(6, transport.requestCount());
        }
    }

    @Test public void lateCancelledSpeculationCannotShortenDemandRetryAfter() throws Exception {
        CountDownLatch busy = new CountDownLatch(1), release = new CountDownLatch(1);
        AtomicLong now = new AtomicLong(2000L);
        AudioTestSupport.FakeTransport transport = new AudioTestSupport.FakeTransport((req, token) -> {
            if (req.getRangeStart() == BLOCK) {
                busy.countDown();
                try { release.await(5, TimeUnit.SECONDS); }
                catch (InterruptedException e) { throw new IOException(e); }
                return AudioTestSupport.response(403, new byte[0], 0L, null, null);
            }
            if (req.getRangeStart() == 320)
                return new HttpTransport.Response(429, java.util.Map.of("Retry-After", "120"), 0L,
                        new java.io.ByteArrayInputStream(new byte[0]));
            return AudioTestSupport.partial(data, req);
        });
        ExecutorService worker = Executors.newSingleThreadExecutor();
        AudioBlobStore store = new AudioBlobStore(temp.newFolder());
        try (RangedAudioReader reader = new RangedAudioReader(AudioTestSupport.grant("fixture", 1, 1),
                store, transport, new AudioDownloader(store, transport, Runnable::run), null, BLOCK, 6, now::get)) {
            consume(reader, 0); consume(reader, 32);
            Future<Integer> ahead = worker.submit(() -> reader.prefetchFollowingBlocks(
                    0, 32, 32, 32, () -> true, CancellationToken.NONE));
            assertTrue(busy.await(2, TimeUnit.SECONDS));
            assertEquals(429, assertThrows(HttpStatusException.class, () -> consume(reader, 320)).getStatusCode());
            release.countDown();
            assertEquals(0, (int) ahead.get(2, TimeUnit.SECONDS));
            now.addAndGet(61_000);
            assertEquals(429, assertThrows(HttpStatusException.class, () -> consume(reader, 384)).getStatusCode());
            assertEquals(3, transport.requestCount());
            now.addAndGet(60_000);
            consume(reader, 384);
        } finally { release.countDown(); worker.shutdownNow(); }
    }

    @Test public void lowMemoryKeepsCurrentAndNearestSevenBlocksDuringNetworkLoss() throws Exception {
        int block = (int) AdaptiveBufferBudget.BLOCK_BYTES;
        byte[] pcm = AudioTestSupport.bytes(14 * block, 19);
        AtomicBoolean offline = new AtomicBoolean();
        AudioTestSupport.FakeTransport transport = new AudioTestSupport.FakeTransport((req, token) -> {
            if (offline.get()) throw new IOException("offline");
            return AudioTestSupport.partial(pcm, req);
        });
        AudioSourceInfo source = new AudioSourceInfo(AudioSourceInfo.Level.EXHIGH, "exhigh", "pcm",
                9_216_000L, false, 0L, 0L, 120, 1);
        AudioGrant grant = new AudioGrant("fixture", 1, source, "https://cdn.example/fixture",
                java.util.Collections.emptyMap(), 1_000L);
        AudioBlobStore store = new AudioBlobStore(temp.newFolder());
        try (RangedAudioReader reader = new RangedAudioReader(grant, store, transport,
                new AudioDownloader(store, transport, Runnable::run), null, block, 16, () -> 2_000L);
             CurrentDescriptorReadAhead ahead = new CurrentDescriptorReadAhead(reader, Runnable::run, () -> true)) {
            AdaptiveBufferBudget.Decision full = reader.configure(AdaptiveBufferBudget.Pressure.NORMAL);
            assertTrue(full.targetLimited);
            assertEquals(63L * block, full.targetAheadBytes);
            byte[] buffer = new byte[32];
            for (int at : new int[]{0, 32}) {
                assertEquals(32, reader.read(at, buffer, 0, 32, CancellationToken.NONE));
                ahead.onReadCompleted(at, 32);
            }
            assertEquals(14, transport.requestCount());
            offline.set(true);
            AdaptiveBufferBudget.Decision low = reader.configure(AdaptiveBufferBudget.Pressure.LOW);
            assertEquals(7L * block, low.targetAheadBytes);
            assertTrue(low.estimatedCoverageMillis < 24_000L);
            for (int i = 0; i < 8; i++) {
                assertEquals(32, reader.read(i * block, buffer, 0, 32, CancellationToken.NONE));
                assertArrayEquals(Arrays.copyOfRange(pcm, i * block, i * block + 32), buffer);
            }
            assertThrows(IOException.class, () ->
                    reader.read(8L * block, buffer, 0, 32, CancellationToken.NONE));
        }
    }

    @Test public void rejectedSubmissionDoesNotDisableTheCurrentDescriptorPermanently() throws Exception {
        AtomicBoolean reject = new AtomicBoolean(true);
        Executor executor = task -> {
            if (reject.getAndSet(false)) throw new RejectedExecutionException();
            task.run();
        };
        AudioTestSupport.FakeTransport transport = new AudioTestSupport.FakeTransport(
                (req, token) -> AudioTestSupport.partial(data, req));
        try (RangedAudioReader reader = reader(transport);
             CurrentDescriptorReadAhead ahead = new CurrentDescriptorReadAhead(reader, executor, () -> true)) {
            consume(reader, 0); ahead.onReadCompleted(0, 32);
            consume(reader, 32); ahead.onReadCompleted(32, 32);
            assertEquals(1, transport.requestCount());
            consume(reader, 64); ahead.onReadCompleted(64, 32);
            assertEquals(6, transport.requestCount());
        }
    }

    @Test public void currentDecoderWaitsThroughTwoConsecutiveTimeouts() throws Exception {
        java.util.concurrent.atomic.AtomicInteger attempts = new java.util.concurrent.atomic.AtomicInteger();
        AudioTestSupport.FakeTransport transport = new AudioTestSupport.FakeTransport((req, token) -> {
            if (req.getRangeStart() == BLOCK && attempts.incrementAndGet() <= 2)
                throw new java.net.SocketTimeoutException("fixture");
            return AudioTestSupport.partial(data, req);
        });
        try (RangedAudioReader reader = reader(transport)) {
            consume(reader, 0);
            reader.configure(AdaptiveBufferBudget.Pressure.NORMAL);
            consume(reader, BLOCK);
            assertEquals(3, attempts.get());
        }
    }

    @Test public void offlineSpeculationDoesNotPollOnEveryCachedRead() throws Exception {
        AtomicLong now = new AtomicLong(2_000L);
        AtomicBoolean offline = new AtomicBoolean();
        AudioTestSupport.FakeTransport transport = new AudioTestSupport.FakeTransport((req, token) -> {
            if (offline.get()) throw new java.net.UnknownHostException("fixture");
            return AudioTestSupport.partial(data, req);
        });
        AudioBlobStore store = new AudioBlobStore(temp.newFolder());
        try (RangedAudioReader reader = new RangedAudioReader(AudioTestSupport.grant("fixture", 1, 1),
                store, transport, new AudioDownloader(store, transport, Runnable::run), null, BLOCK, 6, now::get)) {
            consume(reader, 0); consume(reader, 32);
            offline.set(true);
            for (int i = 0; i < 10; i++)
                assertEquals(0, reader.prefetchFollowingBlocks(0, 32, 32, 32, () -> true, CancellationToken.NONE));
            assertEquals(2, transport.requestCount());
            now.addAndGet(2_000);
            offline.set(false);
            assertEquals(4, reader.prefetchFollowingBlocks(0, 32, 32, 32, () -> true, CancellationToken.NONE));
        }
    }

    @Test public void sequentialCurrentDescriptorSurvivesBoundedOutage() throws Exception {
        AtomicBoolean offline = new AtomicBoolean();
        AudioTestSupport.FakeTransport transport = new AudioTestSupport.FakeTransport((req, token) -> {
            if (offline.get()) throw new IOException("fixture offline");
            return AudioTestSupport.partial(data, req);
        });
        try (RangedAudioReader reader = reader(transport)) {
            consume(reader, 0); consume(reader, 32);
            assertEquals(4, reader.prefetchFollowingBlocks(0, 32, 32, 32, () -> true, CancellationToken.NONE));
            assertEquals(5, transport.requestCount());
            offline.set(true);
            for (int offset = 64; offset < 320; offset += 32) consume(reader, offset);
            assertEquals(5, transport.requestCount());
            try { consume(reader, 320); fail("must not invent EOF or audio"); }
            catch (IOException expected) { assertEquals("fixture offline", expected.getMessage()); }
        }
    }

    @Test public void mustBeCurrentAndSequentialAndNeverRetryForbiddenOrLimited() throws Exception {
        for (int status : new int[]{403,429}) {
            AudioTestSupport.FakeTransport transport = new AudioTestSupport.FakeTransport((req, token) ->
                req.getRangeStart() == 0 ? AudioTestSupport.partial(data, req) :
                    AudioTestSupport.response(status, new byte[0], 0, null, null));
            try (RangedAudioReader reader = reader(transport)) {
                consume(reader, 0); consume(reader, 32);
                assertEquals(0, reader.prefetchFollowingBlocks(0, 32, 64, 32, () -> true, CancellationToken.NONE));
                assertEquals(0, reader.prefetchFollowingBlocks(0, 32, 32, 32, () -> false, CancellationToken.NONE));
                assertEquals(1, transport.requestCount());
                assertEquals(0, reader.prefetchFollowingBlocks(0, 32, 32, 32, () -> true, CancellationToken.NONE));
                assertEquals(0, reader.prefetchFollowingBlocks(0, 32, 32, 32, () -> true, CancellationToken.NONE));
                assertEquals(2, transport.requestCount());
            }
        }
    }

    @Test public void revocationDuringFetchDiscardsUncommittedBlock() throws Exception {
        AtomicBoolean current = new AtomicBoolean(true), offline = new AtomicBoolean();
        AudioTestSupport.FakeTransport transport = new AudioTestSupport.FakeTransport((req, token) -> {
            if (offline.get()) throw new IOException("offline");
            if (req.getRangeStart() >= 64) current.set(false);
            return AudioTestSupport.partial(data, req);
        });
        try (RangedAudioReader reader = reader(transport)) {
            consume(reader, 0); consume(reader, 32);
            assertEquals(0, reader.prefetchFollowingBlocks(0, 32, 32, 32, current::get, CancellationToken.NONE));
            offline.set(true);
            try { consume(reader, 64); fail("revoked speculative block must not be published"); }
            catch (IOException expected) { }
        }
    }

    @Test public void schedulerAutomaticallyFillsAfterSequentialReadAndStopsAtSeek() throws Exception {
        AudioTestSupport.FakeTransport transport = new AudioTestSupport.FakeTransport(
                (req, token) -> AudioTestSupport.partial(data, req));
        ExecutorService worker = Executors.newSingleThreadExecutor();
        try (RangedAudioReader reader = reader(transport);
             CurrentDescriptorReadAhead ahead = new CurrentDescriptorReadAhead(reader, worker, () -> true)) {
            consume(reader, 0); ahead.onReadCompleted(0, 32);
            worker.submit(() -> {}).get(2, TimeUnit.SECONDS);
            assertEquals(1, transport.requestCount());
            consume(reader, 32); ahead.onReadCompleted(32, 32);
            worker.submit(() -> {}).get(2, TimeUnit.SECONDS);
            assertEquals(5, transport.requestCount());
            consume(reader, 512); ahead.onReadCompleted(512, 32);
            worker.submit(() -> {}).get(2, TimeUnit.SECONDS);
            assertEquals(6, transport.requestCount()); // jump is demand only
        } finally { worker.shutdownNow(); }
    }

    @Test public void demandCancelsInFlightSpeculationAndReadsRealBytes() throws Exception {
        CountDownLatch begun = new CountDownLatch(1);
        AtomicBoolean pref = new AtomicBoolean();
        AudioTestSupport.FakeTransport transport = new AudioTestSupport.FakeTransport((req, token) -> {
            if (req.getRangeStart() == 64 && pref.compareAndSet(false, true)) {
                begun.countDown();
                CountDownLatch cancelled = new CountDownLatch(1);
                try (CancellationToken.Registration ignored = token.onCancel(cancelled::countDown)) {
                    try {
                        if (!cancelled.await(2, TimeUnit.SECONDS)) throw new IOException("cancel missing");
                        token.throwIfCancelled();
                    } catch (InterruptedException stopped) { throw new IOException(stopped); }
                }
            }
            return AudioTestSupport.partial(data, req);
        });
        ExecutorService worker = Executors.newSingleThreadExecutor();
        try (RangedAudioReader reader = reader(transport);
             CurrentDescriptorReadAhead ahead = new CurrentDescriptorReadAhead(reader, worker, () -> true)) {
            consume(reader, 0); ahead.onReadCompleted(0, 32);
            consume(reader, 32); ahead.onReadCompleted(32, 32);
            assertTrue(begun.await(2, TimeUnit.SECONDS));
            consume(reader, 256); // demand cancels speculative 64-block I/O
            worker.submit(() -> {}).get(2, TimeUnit.SECONDS);
            assertEquals(3, transport.requestCount());
        } finally { worker.shutdownNow(); }
    }

    @Test public void noFullFileFallbackOrRetryFromSpeculativeHttp200() throws Exception {
        AudioTestSupport.FakeTransport transport = new AudioTestSupport.FakeTransport((req, token) ->
                req.getRangeStart() == 0 ? AudioTestSupport.partial(data, req) :
                        AudioTestSupport.response(200, data, data.length, null, null));
        try (RangedAudioReader reader = reader(transport)) {
            consume(reader, 0); consume(reader, 32);
            assertEquals(0, reader.prefetchFollowingBlocks(0, 32, 32, 32, () -> true, CancellationToken.NONE));
            assertEquals(0, reader.prefetchFollowingBlocks(0, 32, 32, 32, () -> true, CancellationToken.NONE));
            assertEquals(2, transport.requestCount());
        }
    }
}
