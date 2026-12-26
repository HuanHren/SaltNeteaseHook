package local.salt.netease.host;

import java.util.List;

import local.salt.netease.playback.HostAdapter;
import local.salt.netease.playback.HostCapabilities;
import local.salt.netease.playback.PlaybackReceipt;
import local.salt.netease.playback.PlaybackState;
import local.salt.netease.playback.QueueEntry;
import local.salt.netease.playback.QueueSnapshot;
import local.salt.netease.diagnostics.PlaybackDiagnostics;

/**
 * Main-thread-confined request state machine. Every receipt is based on a completed host call or
 * an observed host snapshot; a restart invalidates confirmation before any recovery dispatch.
 */
public final class HostRecoveryController {
    /** Version-specific operations. Implementations may throw; browsing must never depend on them. */
    public interface Host {
        HostCapabilities getCapabilities();

        /** A non-null identity changes only when the host controller/process instance changes. */
        Object getReadinessToken() throws Exception;

        void requestReadiness() throws Exception;

        void submit(QueueSnapshot snapshot) throws Exception;

        HostStateSnapshot readState() throws Exception;

        void pause() throws Exception;

        default String getDiagnosticHint() {
            return "";
        }

        default void onHostError(String stage, Throwable error) {
            // Optional Android/Xposed logging boundary; pure JVM fakes need no logger.
        }

        default void onHostReceipt(PlaybackReceipt receipt) {
            // Optional diagnostic boundary.
        }

        default void onHostState(HostStateSnapshot state, boolean queueMatches) {
            // Optional diagnostic boundary.
        }
        default void onDecoder(QueueSnapshot snapshot, QueueEntry entry) {}

        default void onDescriptorCurrent(QueueSnapshot snapshot, QueueEntry entry,
                                         boolean playing, boolean buffering) {
            // Optional read-only diagnostic; unknown when either argument is null.
        }
    }

    private final Host host;
    private final java.util.function.LongSupplier monotonicMillis;
    private final OutputStallGuard outputStall = new OutputStallGuard();
    private boolean outputProtectionEnabled;
    private String outputPauseRequestedEntry;

    private QueueSnapshot activeSnapshot;
    private HostAdapter.Callback activeCallback;
    private String dispatchedRequestId;
    private String failedRequestId;
    private Object hostInstance;
    private boolean readinessRequested;
    private boolean dispatching;
    private boolean queueConfirmed;
    private long sequence;
    private PlaybackState lastPlaybackState;
    private String lastPlaybackEntryId;
    private long lastPlaybackPositionMs = -1L;
    private String lastPlaybackReason = "";
    private String lastOutputCondition;
    private boolean outputConfirmed;
    // The legacy single-URI adapter receives the same process-wide callbacks.
    // It must not clear another adapter's active descriptor when it has no queue.
    private boolean descriptorPublished;
    private int decoderProbeMisses;
    private boolean closed;
    private long requestStartedNs;
    private boolean capabilitiesMarked;
    private boolean controllerMarked;
    private boolean currentSongMarked;
    private boolean outputMarked;

    public HostRecoveryController(Host host) {
        this(host, () -> System.nanoTime() / 1_000_000L);
    }

    HostRecoveryController(Host host, java.util.function.LongSupplier monotonicMillis) {
        if (host == null) {
            throw new NullPointerException("host is required");
        }
        this.host = host;
        this.monotonicMillis = monotonicMillis;
    }

    /** Opt-in only. Called on the host main thread; no automatic resume or extra player. */
    public void setOutputProtectionEnabled(boolean enabled) {
        outputProtectionEnabled = enabled;
        resetOutputProtection();
    }

    boolean isOutputProtectionEnabled() { return outputProtectionEnabled; }

    private void resetOutputProtection() {
        outputStall.reset();
        outputPauseRequestedEntry = null;
    }

    public HostCapabilities getCapabilities() {
        try {
            HostCapabilities capabilities = host.getCapabilities();
            return capabilities == null ? unavailableCapabilities() : capabilities;
        } catch (Throwable ignored) {
            return unavailableCapabilities();
        }
    }

    public void submit(QueueSnapshot snapshot, HostAdapter.Callback callback) {
        if (closed || snapshot == null || callback == null) {
            return;
        }
        String requestId = snapshot.getRequestId();
        if (activeSnapshot != null && requestId.equals(activeSnapshot.getRequestId())
                && !requestId.equals(failedRequestId)) {
            return;
        }
        clearDescriptorTrace();
        decoderProbeMisses = 0;
        activeSnapshot = snapshot;
        activeCallback = callback;
        dispatchedRequestId = null;
        failedRequestId = null;
        hostInstance = null;
        readinessRequested = false;
        dispatching = false;
        queueConfirmed = false;
        sequence = 0L;
        lastPlaybackState = null;
        lastPlaybackEntryId = null;
        lastPlaybackPositionMs = -1L;
        lastPlaybackReason = "";
        lastOutputCondition = null;
        outputConfirmed = false;
        resetOutputProtection();
        requestStartedNs = System.nanoTime();
        capabilitiesMarked = false;
        controllerMarked = false;
        currentSongMarked = false;
        outputMarked = false;
        PlaybackDiagnostics.success(requestId, null,
                PlaybackDiagnostics.Stage.PLAY_REQUEST_CREATED, 0L,
                "entries=" + snapshot.getEntries().size() + " start=" + snapshot.getStartIndex());
        dispatchWhenReady();
        observeHostState();
    }

    public void cancel(String requestId) {
        if (closed || activeSnapshot == null
                || !activeSnapshot.getRequestId().equals(requestId)) {
            return;
        }
        boolean wasDispatched = dispatchedRequestId != null;
        failedRequestId = requestId;
        clearDescriptorTrace();
        activeSnapshot = null;
        activeCallback = null;
        dispatchedRequestId = null;
        hostInstance = null;
        resetOutputProtection();
        if (wasDispatched) {
            try {
                host.pause();
            } catch (Throwable ignored) {
                // Local invalidation is authoritative even when the host is already gone.
            }
        }
    }

    public void onHostQueueChanged() {
        dispatchWhenReady();
        observeHostState();
    }

    public void onHostPlaybackChanged() {
        onHostQueueChanged();
    }

    public boolean isOutputUnconfirmed() {
        return canObserve() && lastPlaybackState == PlaybackState.OUTPUT_UNCONFIRMED;
    }

    public boolean observeOutputIfUnconfirmed() {
        if (!isOutputUnconfirmed()) return false;
        observeHostState();
        return canObserve() && lastPlaybackState == PlaybackState.OUTPUT_UNCONFIRMED;
    }

    /**
     * Return whether the same confirmed current entry should be re-observed.
     * A temporary output gap revokes speculation immediately, but does not
     * strand the observer when the native player recovers without a callback.
     * Never renew an unconfirmed descriptor, dispatch, or invoke transport controls.
     */
    boolean renewCurrentDecoder() {
        if (!canObserve() || !queueConfirmed ||
                (lastPlaybackState != PlaybackState.PLAYING
                 && lastPlaybackState != PlaybackState.BUFFERING
                 && lastPlaybackState != PlaybackState.OUTPUT_UNCONFIRMED)) {
            clearDescriptorTrace();
            decoderProbeMisses = 0;
            return false;
        }
        try {
            if (host.getReadinessToken() != hostInstance) {
                clearDescriptorTrace();
                decoderProbeMisses = 0;
                return false;
            }
            HostStateSnapshot state = host.readState();
            String entry = state == null || state.activeSongId == null ? null : entryIdForHostSong(state.activeSongId);
            boolean matches = state != null && queueMatches(state.normalSongIds);
            if (state != null) {
                // Periodic state diagnostics are independent of whether prefetch is permitted.
                try { host.onHostState(state, matches); } catch (Throwable ignored) { }
            }
            if (state != null && state.playbackAvailable && matches && entry != null
                    && entry.equals(lastPlaybackEntryId) && state.activeSongId.equals(state.publishedSongId)) {
                if (state.controllerPlaying && state.outputActive && !state.buffering) {
                    QueueEntry current = activeSnapshot.findEntry(entry);
                    if (current != null) {
                        decoderProbeMisses = 0;
                        descriptorPublished = true;
                        host.onDescriptorCurrent(activeSnapshot, current, true, false);
                        host.onDecoder(activeSnapshot, current);
                        return true;
                    }
                }
                clearDescriptorTrace();
                // No speculative reads: keep only the observation alive for up to 30 s.
                if (state.controllerPlaying || state.buffering) {
                    return ++decoderProbeMisses <= 12;
                }
            }
        } catch (Throwable ignored) { }
        clearDescriptorTrace();
        decoderProbeMisses = 0;
        return false;
    }

    public void onHostServiceStarted() {
        // A changed controller identity is handled in dispatchWhenReady. Duplicate service
        // callbacks with the same identity cannot cause a second submission.
        dispatchWhenReady();
        observeHostState();
    }

    public void close() {
        closed = true;
        clearDescriptorTrace();
        activeSnapshot = null;
        activeCallback = null;
        dispatchedRequestId = null;
        hostInstance = null;
        resetOutputProtection();
    }

    private void dispatchWhenReady() {
        if (!canDispatch() || dispatching) {
            return;
        }
        HostCapabilities capabilities = getCapabilities();
        if (!capabilitiesMarked) {
            capabilitiesMarked = true;
            PlaybackDiagnostics.success(activeSnapshot.getRequestId(), null,
                    PlaybackDiagnostics.Stage.CAPABILITIES_CHECKED, elapsedMs(),
                    "submission=" + capabilities.hasQueueSubmission()
                            + " startIndex=" + capabilities.hasExplicitStartIndex()
                            + " queueObserver=" + capabilities.hasQueueObservation()
                            + " playbackObserver=" + capabilities.hasPlaybackObservation());
        }
        if (!capabilities.hasQueueSubmission() || !capabilities.hasExplicitStartIndex()) {
            String hint = host.getDiagnosticHint();
            PlaybackDiagnostics.record(activeSnapshot.getRequestId(), null,
                    PlaybackDiagnostics.Stage.CAPABILITIES_CHECKED,
                    PlaybackDiagnostics.Outcome.FAILED, elapsedMs(), hint, null);
            emitFailure("椒盐 13.0.0 队列适配不可用"
                    + (hint == null || hint.isEmpty() ? "" : "：" + hint));
            return;
        }
        if (!capabilities.hasQueueObservation()) {
            emitFailure("宿主队列观察不可用");
            return;
        }

        Object currentInstance = null;
        try {
            currentInstance = host.getReadinessToken();
        } catch (Throwable ignored) {
            host.onHostError("CONTROLLER_READY", ignored);
            // A temporarily unreadable controller is equivalent to a not-yet-ready controller.
        }
        if (currentInstance == null) {
            clearDescriptorTrace();
            resetOutputProtection();
            requestReadinessOnce();
            return;
        }
        readinessRequested = false;
        if (dispatchedRequestId != null && hostInstance != null
                && hostInstance != currentInstance) {
            invalidateHostConfirmation();
        }
        if (dispatchedRequestId != null) {
            hostInstance = currentInstance;
            return;
        }

        final QueueSnapshot snapshot = activeSnapshot;
        if (!controllerMarked) {
            controllerMarked = true;
            PlaybackDiagnostics.success(snapshot.getRequestId(), null,
                    PlaybackDiagnostics.Stage.CONTROLLER_READY, elapsedMs(), "ready=true");
        }
        hostInstance = currentInstance;
        dispatching = true;
        try {
            host.submit(snapshot);
            if (closed || activeSnapshot != snapshot) {
                return;
            }
            dispatchedRequestId = snapshot.getRequestId();
            PlaybackDiagnostics.success(snapshot.getRequestId(), null,
                    PlaybackDiagnostics.Stage.QUEUE_DISPATCHED, elapsedMs(), "invocation=returned");
            emit(PlaybackState.DISPATCHED, null, 0L);
            emit(PlaybackState.HOST_ACCEPTED, null, 0L);
        } catch (Throwable error) {
            if (!closed && activeSnapshot == snapshot) {
                host.onHostError("QUEUE_DISPATCHED", error);
                PlaybackDiagnostics.failure(snapshot.getRequestId(), null,
                        PlaybackDiagnostics.Stage.QUEUE_DISPATCHED, elapsedMs(), error);
                emitFailure("椒盐队列调用失败：" + throwableTypes(error));
            }
        } finally {
            dispatching = false;
        }
    }

    private void requestReadinessOnce() {
        if (readinessRequested || !canDispatch()) {
            return;
        }
        readinessRequested = true;
        try {
            host.requestReadiness();
        } catch (Throwable error) {
            host.onHostError("PLAYBACK_SERVICE", error);
            emitFailure("椒盐播放服务未就绪");
        }
    }

    private void observeHostState() {
        if (!canObserve()) {
            clearDescriptorTrace();
            return;
        }
        HostCapabilities capabilities = getCapabilities();
        if (!capabilities.hasQueueObservation()) {
            resetOutputProtection();
            clearDescriptorTrace();
            return;
        }
        final HostStateSnapshot state;
        try {
            state = host.readState();
        } catch (Throwable error) {
            host.onHostError("HOST_STATE_READ", error);
            outputConfirmed = false;
            resetOutputProtection();
            clearDescriptorTrace();
            return;
        }
        if (state == null) {
            outputConfirmed = false;
            resetOutputProtection();
            clearDescriptorTrace();
            return;
        }
        host.onHostState(state, queueMatches(state.normalSongIds));
        if (!queueConfirmed && queueMatches(state.normalSongIds)) {
            queueConfirmed = true;
            PlaybackDiagnostics.success(activeSnapshot.getRequestId(), null,
                    PlaybackDiagnostics.Stage.QUEUE_CONFIRMED, elapsedMs(),
                    "queueSize=" + state.normalSongIds.size());
            emit(PlaybackState.QUEUE_CONFIRMED, null, 0L);
        }
        if (!queueConfirmed || !canObserve()) {
            clearDescriptorTrace();
            return;
        }
        if (!queueMatches(state.normalSongIds)) {
            resetOutputProtection();
            emitFailure("宿主队列已被其他操作替换");
            clearDescriptorTrace();
            return;
        }
        if (!state.playbackAvailable || !capabilities.hasPlaybackObservation()) {
            resetOutputProtection();
            clearDescriptorTrace();
            return;
        }
        String activeSongId = state.activeSongId;
        if (activeSongId == null) {
            resetOutputProtection();
            clearDescriptorTrace();
            return;
        }
        String entryId = entryIdForHostSong(activeSongId);
        if (entryId == null || !activeSongId.equals(state.publishedSongId)) {
            resetOutputProtection();
            clearDescriptorTrace();
            if (entryId == null) return;
        }
        if (activeSongId.equals(state.publishedSongId)) {
            try {
                descriptorPublished = true;
                host.onDescriptorCurrent(activeSnapshot, activeSnapshot.findEntry(entryId),
                        state.controllerPlaying, state.buffering);
                boolean consuming = state.controllerPlaying && state.outputActive && !state.buffering;
                host.onDecoder(consuming ? activeSnapshot : null,
                        consuming ? activeSnapshot.findEntry(entryId) : null);
            } catch (Throwable ignored) {
                // Diagnostic observation cannot interrupt host recovery.
            }
        }
        if (lastPlaybackEntryId != null && !entryId.equals(lastPlaybackEntryId)) {
            resetOutputProtection();
        }
        if (!currentSongMarked && activeSongId.equals(state.publishedSongId)) {
            currentSongMarked = true;
            PlaybackDiagnostics.success(activeSnapshot.getRequestId(), entryId,
                    PlaybackDiagnostics.Stage.CURRENT_SONG_CONFIRMED, elapsedMs(),
                    "activeEntryMatches=true");
        }
        if (activeSongId.equals(state.publishedSongId)) {
            String condition = "controllerPlaying=" + state.controllerPlaying
                    + " outputActive=" + state.outputActive
                    + " buffering=" + state.buffering;
            if (!condition.equals(lastOutputCondition)) {
                lastOutputCondition = condition;
                boolean advanced = entryId.equals(lastPlaybackEntryId)
                        && lastPlaybackPositionMs >= 0L && state.positionMs > lastPlaybackPositionMs;
                PlaybackDiagnostics.record(activeSnapshot.getRequestId(), entryId,
                        PlaybackDiagnostics.Stage.HOST_OUTPUT_OBSERVED,
                        !state.outputActive && state.controllerPlaying
                                ? PlaybackDiagnostics.Outcome.SKIPPED : PlaybackDiagnostics.Outcome.SUCCESS,
                        elapsedMs(), condition + " positionMs=" + state.positionMs
                                + " playheadAdvanced=" + advanced, null);
            }
        }
        if (state.buffering) {
            outputStall.interrupt();
            outputPauseRequestedEntry = null;
            emitPlaybackOnce(PlaybackState.BUFFERING, entryId, state.positionMs);
        } else if (state.controllerPlaying && state.outputActive
                && activeSongId.equals(state.publishedSongId)) {
            outputConfirmed = true;
            outputStall.confirmed(entryId, state.positionMs);
            outputPauseRequestedEntry = null;
            if (!outputMarked) {
                outputMarked = true;
                PlaybackDiagnostics.success(activeSnapshot.getRequestId(), entryId,
                        PlaybackDiagnostics.Stage.PLAYBACK_STARTED, elapsedMs(),
                        "controllerPlaying=true");
                PlaybackDiagnostics.success(activeSnapshot.getRequestId(), entryId,
                        PlaybackDiagnostics.Stage.AUDIO_OUTPUT_ACTIVE, elapsedMs(),
                        "outputActive=true");
            }
            emitPlaybackOnce(PlaybackState.PLAYING, entryId, state.positionMs);
        } else if (state.controllerPlaying && !state.outputActive
                && activeSongId.equals(state.publishedSongId)) {
            // A running playhead and the host output flag are independent; neither
            // proves audible sound, and this is not a confirmed network buffer event.
            if (outputProtectionEnabled && outputStall.unconfirmed(entryId, state.positionMs,
                    monotonicMillis.getAsLong())) {
                try {
                    // Same confirmed bridge entry and uninterrupted observed output loss.
                    // Request native pause exactly once; wait for host confirmation.
                    host.pause();
                    outputPauseRequestedEntry = entryId;
                    PlaybackDiagnostics.success(activeSnapshot.getRequestId(), entryId,
                            PlaybackDiagnostics.Stage.OUTPUT_PROTECTION, elapsedMs(), "pause=requested");
                } catch (Throwable error) {
                    host.onHostError("OUTPUT_PROTECTION", error);
                    PlaybackDiagnostics.failure(activeSnapshot.getRequestId(), entryId,
                            PlaybackDiagnostics.Stage.OUTPUT_PROTECTION, elapsedMs(), error);
                }
            }
            emitPlaybackOnce(PlaybackState.OUTPUT_UNCONFIRMED, entryId, state.positionMs,
                    entryId.equals(outputPauseRequestedEntry)
                            ? "持续无输出，已请求暂停，等待椒盐确认"
                            : "宿主播放中，音频输出未确认");
        } else if (!state.controllerPlaying && (outputConfirmed || lastPlaybackState == PlaybackState.BUFFERING
                || lastPlaybackState == PlaybackState.OUTPUT_UNCONFIRMED)) {
            resetOutputProtection();
            emitPlaybackOnce(PlaybackState.PAUSED, entryId, state.positionMs);
        } else {
            resetOutputProtection();
        }
    }

    private boolean canDispatch() {
        return !closed && activeSnapshot != null && activeCallback != null
                && !activeSnapshot.getRequestId().equals(failedRequestId);
    }

    private void clearDescriptorTrace() {
        if (!descriptorPublished) return;
        descriptorPublished = false;
        try { host.onDecoder(null, null); } catch (Throwable ignored) { }
        try { host.onDescriptorCurrent(null, null, false, false); }
        catch (Throwable ignored) { /* diagnostic only */ }
    }

    private boolean canObserve() {
        return canDispatch() && dispatchedRequestId != null && !readinessRequested;
    }

    private void invalidateHostConfirmation() {
        clearDescriptorTrace();
        dispatchedRequestId = null;
        hostInstance = null;
        readinessRequested = false;
        queueConfirmed = false;
        outputConfirmed = false;
        resetOutputProtection();
        lastPlaybackState = null;
        lastPlaybackEntryId = null;
        lastPlaybackPositionMs = -1L;
        lastPlaybackReason = "";
        lastOutputCondition = null;
    }

    private boolean queueMatches(List<String> actualIds) {
        List<QueueEntry> expected = activeSnapshot.getEntries();
        if (actualIds == null || actualIds.size() != expected.size()) {
            return false;
        }
        for (int i = 0; i < expected.size(); i++) {
            if (!HostSongSpec.hostId(expected.get(i)).equals(actualIds.get(i))) {
                return false;
            }
        }
        return true;
    }

    private String entryIdForHostSong(String hostSongId) {
        for (QueueEntry entry : activeSnapshot.getEntries()) {
            if (HostSongSpec.hostId(entry).equals(hostSongId)) {
                return entry.getEntryId();
            }
        }
        return null;
    }

    private void emitPlaybackOnce(PlaybackState state, String entryId, long positionMs) {
        emitPlaybackOnce(state, entryId, positionMs, "");
    }

    private void emitPlaybackOnce(PlaybackState state, String entryId, long positionMs, String reason) {
        if (state == lastPlaybackState && entryId.equals(lastPlaybackEntryId)
                && positionMs == lastPlaybackPositionMs && reason.equals(lastPlaybackReason)) {
            return;
        }
        lastPlaybackState = state;
        lastPlaybackEntryId = entryId;
        lastPlaybackPositionMs = positionMs;
        lastPlaybackReason = reason;
        if (canObserve()) emitReceipt(state, entryId, positionMs, reason);
    }

    private void emitFailure(String reason) {
        if (!canDispatch()) {
            return;
        }
        clearDescriptorTrace();
        failedRequestId = activeSnapshot.getRequestId();
        emitEvenAfterFailure(PlaybackState.FAILED, reason);
    }

    private void emit(PlaybackState state, String entryId, long positionMs) {
        if (!canObserve() && state != PlaybackState.FAILED) {
            return;
        }
        emitReceipt(state, entryId, positionMs, "");
    }

    private void emitEvenAfterFailure(PlaybackState state, String reason) {
        if (activeSnapshot == null || activeCallback == null) {
            return;
        }
        emitReceipt(state, null, 0L, reason);
    }

    private void emitReceipt(PlaybackState state, String entryId, long positionMs, String reason) {
        if (activeSnapshot == null || activeCallback == null) {
            return;
        }
        PlaybackReceipt receipt = PlaybackReceipt.forSnapshot(activeSnapshot, entryId, ++sequence,
                state, positionMs, reason);
        host.onHostReceipt(receipt);
        try {
            activeCallback.onReceipt(receipt);
        } catch (Throwable ignored) {
            // A UI/consumer failure cannot escape into a host publication callback.
        }
    }

    private static HostCapabilities unavailableCapabilities() {
        return new HostCapabilities(false, false, false, false);
    }

    private static String throwableTypes(Throwable error) {
        StringBuilder result = new StringBuilder();
        Throwable current = error;
        int count = 0;
        while (current != null && count < 4) {
            if (count > 0) {
                result.append(" <- ");
            }
            result.append(current.getClass().getSimpleName());
            current = current.getCause();
            count++;
        }
        return result.toString();
    }

    private long elapsedMs() {
        return requestStartedNs == 0L ? 0L : (System.nanoTime() - requestStartedNs) / 1_000_000L;
    }
}
