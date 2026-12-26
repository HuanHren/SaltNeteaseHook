package local.salt.netease.host;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import local.salt.netease.playback.HostCapabilities;
import local.salt.netease.playback.QueueEntry;
import local.salt.netease.playback.QueueSnapshot;

/** Deterministic host fixture: tests must explicitly publish every observable state. */
final class FakeHost implements HostRecoveryController.Host {
    boolean versionSupported = true;
    boolean contractReady = true;
    boolean queueObservation = true;
    boolean playbackObservation = true;
    boolean ready = true;
    boolean failReadiness;
    boolean failReadinessRequest;
    boolean failSubmit;
    boolean failRead;
    boolean failPause;

    Object controller = new Object();
    HostStateSnapshot state;
    final List<QueueSnapshot> submissions = new ArrayList<>();
    int readinessRequests;
    int reads;
    int pauses;
    String decoderEntry;
    @Override public void onDecoder(QueueSnapshot queue, QueueEntry entry) {
        decoderEntry = entry == null ? null : entry.getEntryId();
    }

    String descriptorEntry;
    String descriptorQueue;

    @Override
    public HostCapabilities getCapabilities() {
        boolean submission = versionSupported && contractReady;
        return new HostCapabilities(submission, submission,
                submission && queueObservation, submission && playbackObservation);
    }

    @Override
    public Object getReadinessToken() throws Exception {
        if (failReadiness) {
            throw new IllegalStateException("controller read failed");
        }
        return ready ? controller : null;
    }

    @Override
    public void requestReadiness() throws Exception {
        readinessRequests++;
        if (failReadinessRequest) {
            throw new IllegalStateException("service start failed");
        }
    }

    @Override
    public void submit(QueueSnapshot snapshot) throws Exception {
        if (failSubmit) {
            throw new IllegalStateException("submit invocation failed");
        }
        submissions.add(snapshot);
    }

    @Override
    public HostStateSnapshot readState() throws Exception {
        reads++;
        if (failRead) {
            throw new IllegalStateException("state read failed");
        }
        return state;
    }

    @Override
    public void onDescriptorCurrent(QueueSnapshot snapshot, QueueEntry entry, boolean playing, boolean buffering) {
        descriptorQueue = snapshot == null ? null : snapshot.getQueueId();
        descriptorEntry = entry == null ? null : entry.getEntryId();
    }

    @Override
    public void pause() throws Exception {
        pauses++;
        if (failPause) {
            throw new IllegalStateException("pause failed");
        }
    }

    void publishQueue(QueueSnapshot snapshot) {
        List<String> ids = hostIds(snapshot);
        state = new HostStateSnapshot(ids, null, null,
                false, false, false, 0L, false);
    }

    void publishPlaying(QueueSnapshot snapshot) {
        publishPlayback(snapshot, true, true, false, 1_250L);
    }

    void publishPaused(QueueSnapshot snapshot) {
        publishPlayback(snapshot, false, true, false, 1_250L);
    }

    void publishPlayback(QueueSnapshot snapshot, boolean playing, boolean outputActive,
                         boolean buffering, long positionMs) {
        List<String> ids = hostIds(snapshot);
        QueueEntry start = snapshot.getEntries().get(snapshot.getStartIndex());
        String activeId = HostSongSpec.hostId(start);
        state = new HostStateSnapshot(ids, activeId, activeId,
                playing, outputActive, buffering, positionMs);
    }

    void publishExternalQueue() {
        state = new HostStateSnapshot(Arrays.asList("external-a", "external-b"),
                "external-a", "external-a", true, true, false, 9_000L);
    }

    void loseState() {
        ready = false;
        state = null;
    }

    void restart(boolean becomesReady) {
        controller = new Object();
        ready = becomesReady;
        state = null;
    }

    private static List<String> hostIds(QueueSnapshot snapshot) {
        List<String> ids = new ArrayList<>();
        for (QueueEntry entry : snapshot.getEntries()) {
            ids.add(HostSongSpec.hostId(entry));
        }
        return ids;
    }
}
