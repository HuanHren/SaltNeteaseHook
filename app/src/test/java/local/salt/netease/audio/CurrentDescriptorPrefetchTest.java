package local.salt.netease.audio;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import java.io.IOException;
import java.util.concurrent.*;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicBoolean;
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
