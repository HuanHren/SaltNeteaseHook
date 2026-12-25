package local.salt.netease.playback;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import local.salt.netease.model.Song;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

public class QueueCoordinatorTest {
    private final Executor direct = Runnable::run;
    private final List<PlaybackReceipt> states = new ArrayList<>();
    private final FakeHostAdapter host = new FakeHostAdapter();
    private final long[] epoch = {1L};
    private ScheduledThreadPoolExecutor scheduler;
    private QueueAudioResolver resolver;

    @Before
    public void setUp() {
        scheduler = new ScheduledThreadPoolExecutor(1);
        resolver = song -> QueueAudioResolver.Result.available(
                "file:///audio/" + song.getId() + ".mp3", 100L, null);
    }

    @After
    public void tearDown() {
        scheduler.shutdownNow();
    }

    @Test
    public void abcStartsAtBAndSubmitsWholeQueue() {
        QueueCoordinator coordinator = coordinator(host, direct);
        PlaybackRequest request = request(1, true, true, true);
        coordinator.submit(request, resolver);
        QueueSnapshot snapshot = host.submissions.get(0);
        assertEquals(3, snapshot.getEntries().size());
        assertEquals(1, snapshot.getStartIndex());
        host.emit(snapshot, PlaybackState.DISPATCHED, 1L);
        host.emit(snapshot, PlaybackState.HOST_ACCEPTED, 2L);
        host.emit(snapshot, PlaybackState.QUEUE_CONFIRMED, 3L);
        host.emit(snapshot, PlaybackState.PLAYING, 4L);
        assertEquals(PlaybackState.PLAYING, coordinator.getState());
        assertEquals(snapshot.getStartEntryId(), lastState().getEntryId());
    }

    @Test
    public void repeatedSongStartsAtSecondOccurrence() {
        QueueCoordinator coordinator = coordinator(host, direct);
        PlaybackRequest request = PlaybackRequest.create(Arrays.asList(
                song(1L), song(2L), song(1L), song(3L)), 2, 1L, "test");
        coordinator.submit(request, resolver);
        QueueSnapshot snapshot = host.submissions.get(0);
        assertEquals(2, snapshot.getStartIndex());
        assertNotEquals(snapshot.getEntries().get(0).getEntryId(),
                snapshot.getEntries().get(2).getEntryId());
        assertEquals(request.getEntries().get(2).getEntryId(), snapshot.getStartEntryId());
    }

    @Test
    public void playingIsHeldUntilQueueIsConfirmed() {
        QueueCoordinator coordinator = coordinator(host, direct);
        PlaybackRequest request = request(0, true, true);
        coordinator.submit(request, resolver);
        QueueSnapshot snapshot = host.submissions.get(0);
        host.emit(snapshot, PlaybackState.PLAYING, 1L);
        assertFalse(hasState(PlaybackState.PLAYING));
        host.emit(snapshot, PlaybackState.QUEUE_CONFIRMED, 2L);
        assertTrue(hasState(PlaybackState.PLAYING));
        assertEquals(PlaybackState.PLAYING, coordinator.getState());
    }

    @Test
    public void staleQ1ReceiptCannotOverwriteQ2() {
        QueueCoordinator coordinator = coordinator(host, direct);
        PlaybackRequest q1 = request(0, true, true, true);
        PlaybackRequest q2 = PlaybackRequest.create(Arrays.asList(song(8L), song(9L)), 0, 1L, "test");
        coordinator.submit(q1, resolver);
        coordinator.submit(q2, resolver);
        QueueSnapshot first = host.submissions.get(0);
        QueueSnapshot second = host.submissions.get(1);
        host.emit(first, PlaybackState.QUEUE_CONFIRMED, 1L);
        host.emit(first, PlaybackState.PLAYING, 2L);
        assertFalse(hasState(PlaybackState.PLAYING));
        host.emit(second, PlaybackState.QUEUE_CONFIRMED, 1L);
        host.emit(second, PlaybackState.PLAYING, 2L);
        assertEquals(second.getRequestId(), lastState().getRequestId());
        assertEquals(PlaybackState.PLAYING, coordinator.getState());
    }

    @Test
    public void supersededPreparationCannotDispatch() {
        QueuedExecutor worker = new QueuedExecutor();
        QueueCoordinator coordinator = coordinator(host, worker);
        PlaybackRequest q1 = request(0, true);
        PlaybackRequest q2 = request(0, false, true);
        coordinator.submit(q1, resolver);
        coordinator.submit(q2, resolver);
        worker.runAll();
        assertEquals(1, host.submissions.size());
        assertEquals(q2.getRequestId(), host.submissions.get(0).getRequestId());
    }

    @Test
    public void duplicateClickReusesRequestAndDispatchesOnce() {
        QueueCoordinator coordinator = coordinator(host, direct);
        PlaybackRequest request = request(0, true, true);
        String first = coordinator.submit(request, resolver);
        String second = coordinator.submit(request, resolver);
        assertEquals(first, second);
        assertEquals(1, host.submissions.size());
    }

    @Test
    public void duplicateContentIsDetectedAcrossRequestObjects() {
        QueueCoordinator coordinator = coordinator(host, direct);
        coordinator.submit(request(0, true, true), resolver);
        PlaybackRequest sameContent = request(0, true, true);
        assertTrue(coordinator.isDuplicate(sameContent));
        assertNotEquals(coordinator.getActiveRequestId(), sameContent.getRequestId());
    }

    @Test
    public void resetClearsActiveRequestForLaterSubmission() {
        QueueCoordinator coordinator = coordinator(host, direct);
        PlaybackRequest request = request(0, true);
        coordinator.submit(request, resolver);
        coordinator.reset();
        assertNull(coordinator.getActiveRequestId());
        assertNull(coordinator.getActiveSnapshot());
        assertEquals(PlaybackState.IDLE, coordinator.getState());
        coordinator.submit(request(0, false, true), resolver);
        assertEquals(2, host.submissions.size());
    }

    @Test
    public void cancelPreventsPendingSubmission() {
        QueuedExecutor worker = new QueuedExecutor();
        QueueCoordinator coordinator = coordinator(host, worker);
        PlaybackRequest request = request(0, true, true);
        coordinator.submit(request, resolver);
        assertTrue(coordinator.cancel(request.getRequestId()));
        worker.runAll();
        assertTrue(host.submissions.isEmpty());
        assertEquals(PlaybackState.CANCELLED, coordinator.getState());
    }

    @Test
    public void accountEpochChangePreventsDispatch() {
        QueuedExecutor worker = new QueuedExecutor();
        QueueCoordinator coordinator = coordinator(host, worker);
        PlaybackRequest request = request(0, true, true);
        coordinator.submit(request, resolver);
        epoch[0]++;
        worker.runAll();
        assertTrue(host.submissions.isEmpty());
    }

    @Test
    public void largeQueueDoesNotEagerlyResolveAudio() {
        AtomicInteger calls = new AtomicInteger();
        QueueAudioResolver counting = song -> {
            calls.incrementAndGet();
            return resolver.resolve(song);
        };
        List<Song> songs = new ArrayList<>();
        for (int i = 0; i < 51; i++) {
            songs.add(song(i + 1L));
        }
        QueueCoordinator coordinator = coordinator(host, direct);
        coordinator.submit(PlaybackRequest.create(songs, 0, 1L, "test"), counting);
        assertEquals(0, calls.get());
        assertTrue(host.submissions.isEmpty());
        assertEquals(PlaybackState.FAILED, coordinator.getState());
    }

    @Test
    public void lazyProviderSubmits51EntriesWithoutNetworkResolution() {
        assertLazyQueueSubmitted(51, 50);
    }

    @Test
    public void lazyProviderSubmits500EntriesWithoutNetworkResolution() {
        assertLazyQueueSubmitted(500, 499);
    }

    private void assertLazyQueueSubmitted(int size, int startIndex) {
        AtomicInteger calls = new AtomicInteger();
        QueueAudioResolver lazy = new QueueAudioResolver() {
            @Override
            public Result resolve(Song song) {
                calls.incrementAndGet();
                return Result.available("content://local.salt.netease.audio/audio/"
                        + song.getId(), 0L, null);
            }

            @Override
            public boolean isLazy() {
                return true;
            }
        };
        List<Song> songs = new ArrayList<>();
        for (int i = 0; i < size; i++) {
            songs.add(song(i + 1L));
        }
        QueueCoordinator coordinator = coordinator(host, direct);
        coordinator.submit(PlaybackRequest.create(songs, startIndex, 1L, "test"), lazy);

        assertEquals(size, calls.get());
        assertEquals(1, host.submissions.size());
        QueueSnapshot snapshot = host.submissions.get(0);
        assertEquals(size, snapshot.getEntries().size());
        assertEquals(startIndex, snapshot.getStartIndex());
        assertNotEquals(PlaybackState.FAILED, coordinator.getState());
    }

    @Test
    public void emptyAndInvalidRequestsFailWithoutResolving() {
        QueueCoordinator coordinator = coordinator(host, direct);
        coordinator.submit(PlaybackRequest.create(Collections.emptyList(), 0, 1L, "test"), resolver);
        assertEquals(PlaybackState.FAILED, coordinator.getState());
        coordinator.submit(request(4, true), resolver);
        assertEquals(PlaybackState.FAILED, coordinator.getState());
        assertTrue(host.submissions.isEmpty());
    }

    @Test
    public void allUnavailableSkipsResolverAndSubmission() {
        AtomicInteger calls = new AtomicInteger();
        QueueAudioResolver counting = song -> {
            calls.incrementAndGet();
            return resolver.resolve(song);
        };
        QueueCoordinator coordinator = coordinator(host, direct);
        coordinator.submit(request(0, false, false), counting);
        assertEquals(0, calls.get());
        assertTrue(host.submissions.isEmpty());
        assertEquals(PlaybackState.FAILED, coordinator.getState());
    }

    @Test
    public void unavailableAudioIsFilteredAndStartMovesForward() {
        QueueAudioResolver partial = song -> song.getId() == 1L ? QueueAudioResolver.Result.unavailable()
                : resolver.resolve(song);
        QueueCoordinator coordinator = coordinator(host, direct);
        PlaybackRequest request = request(0, true, true, true);
        coordinator.submit(request, partial);
        QueueSnapshot snapshot = host.submissions.get(0);
        assertEquals(2, snapshot.getEntries().size());
        assertEquals(0, snapshot.getStartIndex());
        assertEquals(request.getEntries().get(1).getEntryId(), snapshot.getStartEntryId());
    }

    @Test
    public void olderSequenceIsIgnored() {
        QueueCoordinator coordinator = coordinator(host, direct);
        PlaybackRequest request = request(0, true);
        coordinator.submit(request, resolver);
        QueueSnapshot snapshot = host.submissions.get(0);
        host.emit(snapshot, PlaybackState.QUEUE_CONFIRMED, 2L);
        host.emit(snapshot, PlaybackState.PLAYING, 4L);
        host.emit(snapshot, PlaybackState.PAUSED, 3L);
        assertEquals(PlaybackState.PLAYING, coordinator.getState());
    }

    @Test
    public void timeoutIsExplicitAndLateConfirmationCanRecover() throws Exception {
        CountDownLatch timeout = new CountDownLatch(1);
        QueueCoordinator coordinator = new QueueCoordinator(host, direct, direct, scheduler,
                () -> epoch[0], (receipt, snapshot) -> {
            states.add(receipt);
            if (receipt.getState() == PlaybackState.TIMEOUT) {
                timeout.countDown();
            }
        }, 20L);
        PlaybackRequest request = request(0, true);
        coordinator.submit(request, resolver);
        assertTrue(timeout.await(2, TimeUnit.SECONDS));
        assertEquals(PlaybackState.TIMEOUT, coordinator.getState());
        assertFalse(coordinator.cancel(request.getRequestId()));
        host.emit(host.submissions.get(0), PlaybackState.QUEUE_CONFIRMED, 1L);
        assertEquals(PlaybackState.QUEUE_CONFIRMED, coordinator.getState());
    }

    @Test
    public void timeoutAllowsSameContentRetry() throws Exception {
        CountDownLatch timeout = new CountDownLatch(1);
        QueueCoordinator coordinator = new QueueCoordinator(host, direct, direct, scheduler,
                () -> epoch[0], (receipt, snapshot) -> {
            states.add(receipt);
            if (receipt.getState() == PlaybackState.TIMEOUT) {
                timeout.countDown();
            }
        }, 20L);
        PlaybackRequest first = request(0, true);
        coordinator.submit(first, resolver);
        assertTrue(timeout.await(2, TimeUnit.SECONDS));
        PlaybackRequest retry = request(0, true);

        assertFalse(coordinator.isDuplicate(retry));
        coordinator.submit(retry, resolver);

        assertEquals(2, host.submissions.size());
        assertEquals(retry.getRequestId(), host.submissions.get(1).getRequestId());
        assertEquals(PlaybackState.DISPATCHING, coordinator.getState());
    }

    @Test
    public void dispatchedRequestCannotBeCancelledAsPreparation() {
        QueueCoordinator coordinator = coordinator(host, direct);
        PlaybackRequest request = request(0, true);
        coordinator.submit(request, resolver);
        host.emit(host.submissions.get(0), PlaybackState.DISPATCHED, 1L);
        assertFalse(coordinator.cancel(request.getRequestId()));
    }

    @Test
    public void hostFailureIsPublished() {
        QueueCoordinator coordinator = coordinator(host, direct);
        PlaybackRequest request = request(0, true);
        coordinator.submit(request, resolver);
        host.emit(host.submissions.get(0), PlaybackState.FAILED, 1L);
        assertEquals(PlaybackState.FAILED, coordinator.getState());
    }

    private QueueCoordinator coordinator(HostAdapter adapter, Executor worker) {
        return new QueueCoordinator(adapter, worker, direct, scheduler, () -> epoch[0],
                (receipt, snapshot) -> states.add(receipt));
    }

    private PlaybackReceipt lastState() {
        return states.get(states.size() - 1);
    }

    private boolean hasState(PlaybackState state) {
        for (PlaybackReceipt receipt : states) {
            if (receipt.getState() == state) {
                return true;
            }
        }
        return false;
    }

    private static PlaybackRequest request(int start, boolean... playable) {
        List<Song> songs = new ArrayList<>();
        for (int i = 0; i < playable.length; i++) {
            songs.add(QueueSnapshotTest.song(i + 1L, playable[i]));
        }
        return PlaybackRequest.create(songs, start, 1L, "test");
    }

    private static Song song(long id) {
        return QueueSnapshotTest.song(id, true);
    }

    private static final class QueuedExecutor implements Executor {
        private final List<Runnable> tasks = new ArrayList<>();

        @Override
        public void execute(Runnable command) {
            tasks.add(command);
        }

        void runAll() {
            List<Runnable> copy = new ArrayList<>(tasks);
            tasks.clear();
            for (Runnable task : copy) {
                task.run();
            }
        }
    }

    private static final class FakeHostAdapter implements HostAdapter {
        private final List<QueueSnapshot> submissions = new ArrayList<>();
        private final List<String> cancellations = new ArrayList<>();
        private Callback callback;

        @Override
        public HostCapabilities getCapabilities() {
            return new HostCapabilities(true, true, true, true);
        }

        @Override
        public void submit(QueueSnapshot snapshot, Callback callback) {
            submissions.add(snapshot);
            this.callback = callback;
        }

        @Override
        public void cancel(String requestId) {
            cancellations.add(requestId);
        }

        @Override
        public void toggle() {
        }

        @Override
        public void next() {
        }

        @Override
        public void previous() {
        }

        @Override
        public void pause() {
        }

        @Override
        public void close() {
        }

        void emit(QueueSnapshot snapshot, PlaybackState state, long sequence) {
            assertNotNull(callback);
            String entryId = state == PlaybackState.PLAYING || state == PlaybackState.PAUSED
                    ? snapshot.getStartEntryId() : null;
            callback.onReceipt(PlaybackReceipt.forSnapshot(snapshot, entryId, sequence, state, 0L,
                    state == PlaybackState.FAILED ? "host failure" : ""));
        }
    }
}
