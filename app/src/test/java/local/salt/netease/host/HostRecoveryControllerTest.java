package local.salt.netease.host;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import local.salt.netease.playback.HostCapabilities;
import local.salt.netease.playback.PlaybackReceipt;
import local.salt.netease.playback.PlaybackRequest;
import local.salt.netease.playback.PlaybackState;
import local.salt.netease.playback.QueueEntry;
import local.salt.netease.playback.QueueSnapshot;
import local.salt.netease.playback.QueueSnapshotTest;

import org.junit.Before;
import org.junit.Test;

public class HostRecoveryControllerTest {
    private FakeHost host;
    private HostRecoveryController controller;
    private List<PlaybackReceipt> receipts;
    private QueueSnapshot snapshot;

    @Before
    public void setUp() throws Exception {
        host = new FakeHost();
        controller = new HostRecoveryController(host);
        receipts = new ArrayList<>();
        snapshot = snapshot("request-a");
    }

    @Test
    public void notReadyWaitsForReconnectAndDuplicateCallbacksAreIdempotent() {
        host.ready = false;
        submit(snapshot);

        assertEquals(1, host.readinessRequests);
        assertTrue(host.submissions.isEmpty());
        assertTrue(receipts.isEmpty());
        controller.onHostQueueChanged();
        controller.onHostServiceStarted();
        assertEquals(1, host.readinessRequests);

        host.ready = true;
        controller.onHostServiceStarted();
        controller.onHostServiceStarted();
        controller.onHostQueueChanged();
        assertEquals(1, host.submissions.size());
        assertEquals(1, count(PlaybackState.DISPATCHED));
        assertEquals(1, count(PlaybackState.HOST_ACCEPTED));

        host.publishQueue(snapshot);
        controller.onHostQueueChanged();
        controller.onHostQueueChanged();
        assertEquals(1, count(PlaybackState.QUEUE_CONFIRMED));

        host.publishPlaying(snapshot);
        controller.onHostPlaybackChanged();
        controller.onHostPlaybackChanged();
        assertEquals(1, count(PlaybackState.PLAYING));
        assertEquals(0, count(PlaybackState.FAILED));
    }

    @Test
    public void advancingPositionIsPublishedWithoutChangingPlaybackState() {
        submitAndPublishPlaying(snapshot);
        assertEquals(1, count(PlaybackState.PLAYING));

        host.publishPlayback(snapshot, true, true, false, 2_500L);
        controller.onHostPlaybackChanged();

        assertEquals(2, count(PlaybackState.PLAYING));
        PlaybackReceipt latest = receipts.get(receipts.size() - 1);
        assertEquals(2_500L, latest.getPositionMs());
        assertMonotonicSequences(receipts);
    }

    @Test
    public void advancingPlayheadWithoutConfirmedOutputIsObservedWithoutQueueMutation() {
        submitAndPublishPlaying(snapshot);
        host.publishPlayback(snapshot, true, false, false, 2_500L);
        controller.onHostPlaybackChanged();
        assertEquals(PlaybackState.OUTPUT_UNCONFIRMED, last().getState());
        assertEquals(2_500L, last().getPositionMs());
        assertTrue(last().getReason().contains("输出"));
        assertEquals(1, host.submissions.size());
        host.publishPlayback(snapshot, true, true, false, 3_000L);
        assertFalse(controller.observeOutputIfUnconfirmed());
        assertEquals(PlaybackState.PLAYING, last().getState());
        assertEquals(3_000L, last().getPositionMs());
        assertEquals(1, host.submissions.size());
    }

    @Test
    public void optionalStallProtectionRequestsPauseOnceAndWaitsForObservedPause() {
        java.util.concurrent.atomic.AtomicLong elapsed = new java.util.concurrent.atomic.AtomicLong();
        controller = new HostRecoveryController(host, elapsed::get);
        controller.setOutputProtectionEnabled(true);
        submitAndPublishPlaying(snapshot);
        for (int i = 0; i <= 4; i++) {
            elapsed.set(i * 1000L);
            host.publishPlayback(snapshot, true, false, false, 2000L + i * 1000L);
            controller.onHostPlaybackChanged();
            if (i < 4) assertEquals(0, host.pauses);
        }
        assertEquals(1, host.pauses);
        assertEquals(PlaybackState.OUTPUT_UNCONFIRMED, last().getState());
        assertTrue(last().getReason().contains("暂停"));
        elapsed.set(6000L);
        host.publishPlayback(snapshot, true, false, false, 8000L);
        controller.onHostPlaybackChanged();
        assertEquals(1, host.pauses);
        host.publishPaused(snapshot);
        controller.onHostPlaybackChanged();
        assertEquals(PlaybackState.PAUSED, last().getState());
        assertEquals(1, host.submissions.size());
    }

    @Test
    public void defaultProtectionNeverPausesAndNativeBufferingRemainsNative() {
        java.util.concurrent.atomic.AtomicLong elapsed = new java.util.concurrent.atomic.AtomicLong();
        controller = new HostRecoveryController(host, elapsed::get);
        submitAndPublishPlaying(snapshot);
        for (int i = 0; i <= 5; i++) {
            elapsed.set(i * 1000L);
            host.publishPlayback(snapshot, true, false, false, 2000L + i * 1000L);
            controller.onHostPlaybackChanged();
        }
        assertEquals(0, host.pauses);
        controller.setOutputProtectionEnabled(true);
        host.publishPlaying(snapshot);
        controller.onHostPlaybackChanged();
        for (int i = 0; i <= 6; i++) {
            elapsed.set(8000L + i * 1000L);
            host.publishPlayback(snapshot, true, false, true, 9000L + i * 1000L);
            controller.onHostPlaybackChanged();
        }
        assertEquals(0, host.pauses);
        assertEquals(PlaybackState.BUFFERING, last().getState());
    }

    @Test
    public void hostStateLossAndControllerRestartRequireFreshConfirmation() {
        submitAndPublishPlaying(snapshot);
        Object oldController = host.controller;
        int oldPlayingCount = count(PlaybackState.PLAYING);

        host.loseState();
        controller.onHostQueueChanged();
        assertEquals(oldPlayingCount, count(PlaybackState.PLAYING));
        assertEquals(0, count(PlaybackState.FAILED));

        host.restart(true);
        assertNotSame(oldController, host.controller);
        controller.onHostServiceStarted();
        assertEquals(2, host.submissions.size());
        assertEquals(2, count(PlaybackState.DISPATCHED));
        assertEquals(2, count(PlaybackState.HOST_ACCEPTED));
        assertEquals(1, count(PlaybackState.QUEUE_CONFIRMED));
        assertEquals(oldPlayingCount, count(PlaybackState.PLAYING));

        host.publishQueue(snapshot);
        controller.onHostQueueChanged();
        assertEquals(2, count(PlaybackState.QUEUE_CONFIRMED));
        host.publishPlaying(snapshot);
        controller.onHostPlaybackChanged();
        assertEquals(oldPlayingCount + 1, count(PlaybackState.PLAYING));
        assertMonotonicSequences(receipts);
    }

    @Test
    public void newProcessControllerDoesNotReuseOldReceiptState() {
        submitAndPublishPlaying(snapshot);
        controller.close();
        int oldReceiptCount = receipts.size();

        host.restart(true);
        List<PlaybackReceipt> newProcessReceipts = new ArrayList<>();
        HostRecoveryController newProcess = new HostRecoveryController(host);
        newProcess.submit(snapshot, newProcessReceipts::add);
        controller.onHostQueueChanged();

        assertEquals(oldReceiptCount, receipts.size());
        assertEquals(2, newProcessReceipts.size());
        assertEquals(PlaybackState.DISPATCHED, newProcessReceipts.get(0).getState());
        assertEquals(PlaybackState.HOST_ACCEPTED, newProcessReceipts.get(1).getState());
        assertEquals(0, count(newProcessReceipts, PlaybackState.PLAYING));
    }

    @Test
    public void externallyReplacedQueueFailsOnceAndLateCallbacksAreIgnored() {
        submitAndPublishPlaying(snapshot);
        int beforeFailure = receipts.size();

        host.publishExternalQueue();
        controller.onHostQueueChanged();
        controller.onHostPlaybackChanged();
        host.publishPlaying(snapshot);
        controller.onHostPlaybackChanged();

        assertEquals(beforeFailure + 1, receipts.size());
        assertEquals(1, count(PlaybackState.FAILED));
        assertEquals("宿主队列已被其他操作替换", last().getReason());
        assertEquals(1, host.submissions.size());
    }

    @Test
    public void versionMismatchDisablesCapabilitiesWithoutPrivateInvocation() {
        host.versionSupported = false;
        HostCapabilities capabilities = controller.getCapabilities();
        assertFalse(capabilities.hasQueueSubmission());
        assertFalse(capabilities.hasExplicitStartIndex());
        assertFalse(capabilities.hasQueueObservation());
        assertFalse(capabilities.hasPlaybackObservation());

        submit(snapshot);
        assertEquals(1, count(PlaybackState.FAILED));
        assertTrue(host.submissions.isEmpty());
        assertEquals(0, host.readinessRequests);
        assertEquals(0, host.reads);
    }

    @Test
    public void playbackObservationSwitchPreservesQueueButDisablesPlaybackReceipts() {
        host.playbackObservation = false;
        HostCapabilities capabilities = controller.getCapabilities();
        assertTrue(capabilities.hasQueueSubmission());
        assertTrue(capabilities.hasQueueObservation());
        assertFalse(capabilities.hasPlaybackObservation());

        submit(snapshot);
        host.publishPlaying(snapshot);
        controller.onHostQueueChanged();
        assertEquals(1, count(PlaybackState.QUEUE_CONFIRMED));
        assertEquals(0, count(PlaybackState.PLAYING));
        assertEquals(0, count(PlaybackState.FAILED));
    }

    @Test
    public void queueOnlySnapshotConfirmsWithoutInferringPlayback() {
        submit(snapshot);
        host.publishQueue(snapshot);
        controller.onHostQueueChanged();

        assertEquals(1, count(PlaybackState.QUEUE_CONFIRMED));
        assertEquals(0, count(PlaybackState.PLAYING));
        assertEquals(0, count(PlaybackState.PAUSED));
        assertEquals(0, count(PlaybackState.FAILED));
    }

    @Test
    public void queueObservationSwitchRejectsUnverifiableSubmission() {
        host.queueObservation = false;
        assertTrue(controller.getCapabilities().hasQueueSubmission());
        assertFalse(controller.getCapabilities().hasQueueObservation());

        submit(snapshot);
        assertTrue(host.submissions.isEmpty());
        assertEquals(1, count(PlaybackState.FAILED));
        assertEquals("宿主队列观察不可用", last().getReason());
    }

    @Test
    public void stateReadFailurePublishesNothingAndLaterObservationRecovers() {
        submit(snapshot);
        int acceptedReceipts = receipts.size();
        host.failRead = true;
        host.publishPlaying(snapshot);
        controller.onHostQueueChanged();
        assertEquals(acceptedReceipts, receipts.size());

        host.failRead = false;
        controller.onHostQueueChanged();
        assertEquals(1, count(PlaybackState.QUEUE_CONFIRMED));
        assertEquals(1, count(PlaybackState.PLAYING));

        int confirmedReceipts = receipts.size();
        host.loseState();
        controller.onHostPlaybackChanged();
        assertEquals(confirmedReceipts, receipts.size());
        assertEquals(0, count(PlaybackState.PAUSED));
        assertEquals(0, count(PlaybackState.FAILED));
    }

    @Test
    public void failedInvocationHasNoAcceptedReceiptAndCanBeRetriedExplicitly() {
        host.failSubmit = true;
        submit(snapshot);
        assertEquals(1, receipts.size());
        assertEquals(PlaybackState.FAILED, last().getState());
        assertEquals(0, count(PlaybackState.DISPATCHED));
        assertEquals(0, count(PlaybackState.HOST_ACCEPTED));

        controller.onHostQueueChanged();
        controller.onHostServiceStarted();
        assertEquals(1, receipts.size());
        host.failSubmit = false;
        submit(snapshot);
        assertEquals(1, host.submissions.size());
        assertEquals(1, count(PlaybackState.DISPATCHED));
        assertEquals(1, count(PlaybackState.HOST_ACCEPTED));
        assertEquals(1, count(PlaybackState.FAILED));
    }

    @Test
    public void readinessInvocationFailureIsExplicitAndContained() {
        host.ready = false;
        host.failReadinessRequest = true;
        submit(snapshot);

        assertEquals(1, host.readinessRequests);
        assertTrue(host.submissions.isEmpty());
        assertEquals(1, receipts.size());
        assertEquals(PlaybackState.FAILED, last().getState());
        assertEquals("椒盐播放服务未就绪", last().getReason());
        controller.onHostQueueChanged();
        assertEquals(1, receipts.size());
    }

    @Test
    public void cancelInvalidatesCallbacksEvenWhenPauseFails() {
        submitAndPublishPlaying(snapshot);
        host.failPause = true;
        int beforeCancel = receipts.size();

        controller.cancel(snapshot.getRequestId());
        host.publishPaused(snapshot);
        controller.onHostPlaybackChanged();

        assertEquals(1, host.pauses);
        assertEquals(beforeCancel, receipts.size());
        assertEquals(0, count(PlaybackState.PAUSED));
    }

    @Test public void idleCompatibilityObserverCannotRevokeAnActiveAdaptersDecoder() {
        submitAndPublishPlaying(snapshot);
        HostRecoveryController compatibility = new HostRecoveryController(host);
        compatibility.onHostPlaybackChanged();
        compatibility.onHostQueueChanged();
        compatibility.close();
        assertEquals(snapshot.getStartEntryId(), host.decoderEntry);
        assertEquals(snapshot.getStartEntryId(), host.descriptorEntry);
        controller.close();
        assertEquals(null, host.decoderEntry);
    }

    @Test public void heartbeatRequiresLiveOutputAndNeverResubmitsAfterProcessReplacement() {
        submitAndPublishPlaying(snapshot);
        assertTrue(controller.renewCurrentDecoder());
        assertEquals(snapshot.getStartEntryId(), host.decoderEntry);
        host.controller = new Object();
        assertFalse(controller.renewCurrentDecoder());
        assertEquals(null, host.decoderEntry);
        assertEquals(1, host.submissions.size());
    }

    @Test public void heartbeatRechecksTransientOutputLossWithoutLeasingUntilConfirmedRecovery() {
        submitAndPublishPlaying(snapshot);
        host.publishPlayback(snapshot, true, false, true, 2_000L);
        // The host may not emit a callback for this temporary stall or recovery.
        assertTrue("Keep a bounded observation alive during a confirmed current-track stall",
                controller.renewCurrentDecoder());
        assertNull("Do not renew speculative authorization while output is absent", host.decoderEntry);
        host.publishPlaying(snapshot);
        assertTrue(controller.renewCurrentDecoder());
        assertEquals(snapshot.getStartEntryId(), host.decoderEntry);
        assertEquals(1, host.submissions.size());
        assertEquals(0, host.pauses);
        host.publishPaused(snapshot);
        assertFalse(controller.renewCurrentDecoder());
        assertNull(host.decoderEntry);
    }

    @Test public void heartbeatStopsOnUnrelatedQueueEvenAfterTransientOutputLoss() {
        submitAndPublishPlaying(snapshot);
        host.publishPlayback(snapshot, true, false, false, 2_000L);
        assertTrue(controller.renewCurrentDecoder());
        assertNull(host.decoderEntry);
        host.publishExternalQueue();
        assertFalse(controller.renewCurrentDecoder());
        assertNull(host.decoderEntry);
        assertEquals(1, host.submissions.size());
        assertEquals(0, host.pauses);
    }


    @Test public void permanentOutputLossStopsObservationAfterFiniteBudget() {
        submitAndPublishPlaying(snapshot);
        host.publishPlayback(snapshot, true, false, false, 2000L);
        for (int i = 0; i < 12; i++) {
            assertTrue(controller.renewCurrentDecoder());
            assertNull(host.decoderEntry);
        }
        assertFalse(controller.renewCurrentDecoder());
        assertNull(host.decoderEntry);
        assertEquals(1, host.submissions.size());
        assertEquals(0, host.pauses);
    }

    @Test public void pausedBufferingOrSilentHostLosesDecoderLeaseWithoutFakeTransportControls() {
        submitAndPublishPlaying(snapshot);
        for (boolean buffering : new boolean[]{true, false}) {
            host.publishPlayback(snapshot, true, false, buffering, 2000L);
            controller.onHostPlaybackChanged();
            assertEquals(null, host.decoderEntry);
            host.publishPlaying(snapshot);
            controller.onHostPlaybackChanged();
            assertEquals(snapshot.getStartEntryId(), host.decoderEntry);
        }
        host.publishPaused(snapshot);
        controller.onHostPlaybackChanged();
        assertEquals(null, host.decoderEntry);
        assertEquals(0, host.pauses);
        assertEquals(1, host.submissions.size());
    }

    @Test public void unreadableControllerCannotRenewOldDescriptorFromStaleState() {
        submitAndPublishPlaying(snapshot);
        host.ready = false;
        controller.onHostPlaybackChanged();
        assertEquals(null, host.descriptorEntry);
        host.ready = true;
        controller.onHostPlaybackChanged();
        assertEquals(snapshot.getStartEntryId(), host.descriptorEntry);
        assertEquals(1, host.submissions.size());
    }

    @Test public void descriptorTraceRequiresMatchingCurrentAndClearsOnReplacementOrCancel() {
        submit(snapshot);
        host.publishQueue(snapshot);
        controller.onHostQueueChanged();
        assertEquals(null, host.descriptorEntry);
        host.publishPlaying(snapshot);
        controller.onHostPlaybackChanged();
        assertEquals(snapshot.getStartEntryId(), host.descriptorEntry);
        assertEquals(snapshot.getQueueId(), host.descriptorQueue);
        HostStateSnapshot before = host.state;
        host.state = new HostStateSnapshot(before.normalSongIds, before.activeSongId, "stale",
                true, true, false, 2000L);
        controller.onHostPlaybackChanged();
        assertEquals(null, host.descriptorEntry);
        host.publishPlaying(snapshot);
        controller.onHostPlaybackChanged();
        assertEquals(snapshot.getStartEntryId(), host.descriptorEntry);
        host.publishExternalQueue();
        controller.onHostQueueChanged();
        assertEquals(null, host.descriptorEntry);
        controller.cancel(snapshot.getRequestId());
        assertEquals(null, host.descriptorQueue);
    }

    private void submitAndPublishPlaying(QueueSnapshot value) {
        submit(value);
        host.publishQueue(value);
        controller.onHostQueueChanged();
        host.publishPlaying(value);
        controller.onHostPlaybackChanged();
        assertEquals(1, count(PlaybackState.QUEUE_CONFIRMED));
        assertEquals(1, count(PlaybackState.PLAYING));
    }

    private void submit(QueueSnapshot value) {
        controller.submit(value, receipts::add);
    }

    private PlaybackReceipt last() {
        return receipts.get(receipts.size() - 1);
    }

    private int count(PlaybackState state) {
        return count(receipts, state);
    }

    private static int count(List<PlaybackReceipt> values, PlaybackState state) {
        int result = 0;
        for (PlaybackReceipt receipt : values) {
            if (receipt.getState() == state) {
                result++;
            }
        }
        return result;
    }

    private static void assertMonotonicSequences(List<PlaybackReceipt> values) {
        long previous = 0L;
        for (PlaybackReceipt receipt : values) {
            assertTrue(receipt.getSequence() > previous);
            previous = receipt.getSequence();
        }
    }

    private static QueueSnapshot snapshot(String requestId) throws Exception {
        PlaybackRequest request = PlaybackRequest.create(Arrays.asList(
                QueueSnapshotTest.song(1L, true), QueueSnapshotTest.song(2L, true)),
                1, 1L, requestId);
        List<QueueEntry> resolved = new ArrayList<>();
        for (QueueEntry entry : request.getEntries()) {
            resolved.add(entry.withAudio("file:///audio/" + entry.getSong().getId() + ".mp3",
                    100L, null));
        }
        return QueueSnapshot.prepare(request, resolved);
    }
}
