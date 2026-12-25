package local.salt.netease.playback;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executor;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import local.salt.netease.diagnostics.PlaybackDiagnostics;

/** Serializes queue preparation and accepts only current, ordered host observations. */
public final class QueueCoordinator {
    public interface Listener {
        void onState(PlaybackReceipt receipt, QueueSnapshot snapshot);
    }

    public interface SessionEpochProvider {
        long get();
    }

    private static final int MAX_EAGER_UNRESOLVED_ENTRIES = 50;
    private static final long DEFAULT_CONFIRMATION_TIMEOUT_MS = 5_000L;

    private final Object lock = new Object();
    private final HostAdapter hostAdapter;
    private final Executor worker;
    private final Executor callbackExecutor;
    private final ScheduledExecutorService scheduler;
    private final SessionEpochProvider sessionEpochProvider;
    private final Listener listener;
    private final AtomicLong generation = new AtomicLong();
    private final long confirmationTimeoutMs;

    private PlaybackRequest activeRequest;
    private QueueSnapshot activeSnapshot;
    private PlaybackState state = PlaybackState.IDLE;
    private String activeFingerprint;
    private long lastSequence;
    private PlaybackReceipt pendingPlayback;
    private ScheduledFuture<?> timeoutTask;
    private boolean queueConfirmed;

    public QueueCoordinator(HostAdapter hostAdapter, Executor worker, Executor callbackExecutor,
                            ScheduledExecutorService scheduler,
                            SessionEpochProvider sessionEpochProvider, Listener listener) {
        this(hostAdapter, worker, callbackExecutor, scheduler, sessionEpochProvider, listener,
                DEFAULT_CONFIRMATION_TIMEOUT_MS);
    }

    public QueueCoordinator(HostAdapter hostAdapter, Executor worker, Executor callbackExecutor,
                            ScheduledExecutorService scheduler,
                            SessionEpochProvider sessionEpochProvider, Listener listener,
                            long confirmationTimeoutMs) {
        if (hostAdapter == null || worker == null || callbackExecutor == null || scheduler == null
                || sessionEpochProvider == null || listener == null) {
            throw new NullPointerException("QueueCoordinator dependencies are required");
        }
        if (confirmationTimeoutMs <= 0L) {
            throw new IllegalArgumentException("confirmationTimeoutMs must be positive");
        }
        this.hostAdapter = hostAdapter;
        this.worker = worker;
        this.callbackExecutor = callbackExecutor;
        this.scheduler = scheduler;
        this.sessionEpochProvider = sessionEpochProvider;
        this.listener = listener;
        this.confirmationTimeoutMs = confirmationTimeoutMs;
    }

    /** Returns the existing request id for an identical in-flight or active submission. */
    public String submit(PlaybackRequest request, QueueAudioResolver resolver) {
        if (request == null || resolver == null) {
            throw new NullPointerException("request and resolver are required");
        }
        final long requestGeneration;
        final long requestStartedNs = System.nanoTime();
        synchronized (lock) {
            String fingerprint = request.fingerprint();
            if (activeRequest != null && fingerprint.equals(activeFingerprint)
                    && state != PlaybackState.FAILED && state != PlaybackState.CANCELLED
                    && state != PlaybackState.TIMEOUT
                    && state != PlaybackState.COMPLETED && state != PlaybackState.IDLE) {
                return activeRequest.getRequestId();
            }
            requestGeneration = generation.incrementAndGet();
            if (activeRequest != null) {
                hostAdapter.cancel(activeRequest.getRequestId());
            }
            cancelTimeoutLocked();
            activeRequest = request;
            activeFingerprint = fingerprint;
            activeSnapshot = null;
            pendingPlayback = null;
            queueConfirmed = false;
            lastSequence = 0L;
            state = PlaybackState.PREPARING;
            PlaybackDiagnostics.success(request.getRequestId(), null,
                    PlaybackDiagnostics.Stage.PLAY_REQUEST_CREATED, 0L,
                    "entries=" + request.getEntries().size()
                            + " start=" + request.getStartIndex()
                            + " delivery=" + request.getDeliveryKey());
        }
        publish(PlaybackReceipt.forRequest(request, PlaybackState.PREPARING, ""), null);
        worker.execute(() -> prepareAndDispatch(request, resolver, requestGeneration, requestStartedNs));
        return request.getRequestId();
    }

    /** Cancels only a request which has not returned a dispatch observation. */
    public boolean cancel(String requestId) {
        synchronized (lock) {
            if (activeRequest == null || !activeRequest.getRequestId().equals(requestId)
                    || state != PlaybackState.PREPARING && state != PlaybackState.RESOLVING
                    && state != PlaybackState.DISPATCHING) {
                return false;
            }
            generation.incrementAndGet();
            state = PlaybackState.CANCELLED;
            hostAdapter.cancel(requestId);
            cancelTimeoutLocked();
            publish(PlaybackReceipt.forRequest(activeRequest, PlaybackState.CANCELLED, "已取消"), null);
            return true;
        }
    }

    public QueueSnapshot getActiveSnapshot() {
        synchronized (lock) {
            return activeSnapshot;
        }
    }

    public PlaybackState getState() {
        synchronized (lock) {
            return state;
        }
    }

    public String getActiveRequestId() {
        synchronized (lock) {
            return activeRequest == null ? null : activeRequest.getRequestId();
        }
    }

    public int getOriginalIndex(String entryId) {
        synchronized (lock) {
            if (activeRequest == null || entryId == null) {
                return -1;
            }
            int index = 0;
            for (QueueEntry entry : activeRequest.getEntries()) {
                if (entryId.equals(entry.getEntryId())) {
                    return index;
                }
                index++;
            }
            return -1;
        }
    }

    public boolean isDuplicate(PlaybackRequest request) {
        synchronized (lock) {
            return activeRequest != null && request.fingerprint().equals(activeFingerprint)
                    && request.getSessionEpoch() == sessionEpochProvider.get()
                    && state != PlaybackState.FAILED && state != PlaybackState.CANCELLED
                    && state != PlaybackState.TIMEOUT
                    && state != PlaybackState.COMPLETED && state != PlaybackState.IDLE;
        }
    }

    /** Clears local request state without claiming that host playback has stopped. */
    public void reset() {
        synchronized (lock) {
            if (activeRequest != null) {
                hostAdapter.cancel(activeRequest.getRequestId());
            }
            generation.incrementAndGet();
            cancelTimeoutLocked();
            activeRequest = null;
            activeSnapshot = null;
            activeFingerprint = null;
            pendingPlayback = null;
            queueConfirmed = false;
            state = PlaybackState.IDLE;
        }
    }

    private void prepareAndDispatch(PlaybackRequest request, QueueAudioResolver resolver,
                                    long requestGeneration, long requestStartedNs) {
        if (!isCurrent(request, requestGeneration)) {
            return;
        }
        if (request.getEntries().isEmpty()) {
            fail(request, requestGeneration, "歌单为空");
            return;
        }
        if (request.getStartIndex() < 0 || request.getStartIndex() >= request.getEntries().size()) {
            fail(request, requestGeneration, "起播位置无效");
            return;
        }
        publish(PlaybackReceipt.forRequest(request, PlaybackState.RESOLVING, ""), null);
        List<QueueEntry> candidates = new ArrayList<>(request.getEntries().size());
        int unresolved = 0;
        for (QueueEntry entry : request.getEntries()) {
            if (entry.getSong().isPlayable() && !entry.hasAudio()) {
                unresolved++;
            }
        }
        if (unresolved > MAX_EAGER_UNRESOLVED_ENTRIES && !resolver.isLazy()) {
            fail(request, requestGeneration,
                    "大队列需要按需音源交付，未预取 " + unresolved + " 首歌曲");
            return;
        }
        try {
            for (QueueEntry entry : request.getEntries()) {
                if (!isCurrent(request, requestGeneration)) {
                    return;
                }
                if (!entry.getSong().isPlayable() || entry.hasAudio()) {
                    candidates.add(entry);
                    continue;
                }
                QueueAudioResolver.Result result;
                try {
                    result = resolver.resolve(entry.getSong());
                } catch (Exception error) {
                    PlaybackDiagnostics.failure(request.getRequestId(), entry.getEntryId(),
                            PlaybackDiagnostics.Stage.AUDIO_RESOLVED,
                            (System.nanoTime() - requestStartedNs) / 1_000_000L, error);
                    throw error;
                }
                PlaybackDiagnostics.success(request.getRequestId(), entry.getEntryId(),
                        PlaybackDiagnostics.Stage.AUDIO_RESOLVED,
                        (System.nanoTime() - requestStartedNs) / 1_000_000L,
                        "available=" + (result != null && result.isAvailable()));
                if (result != null && result.isAvailable() && result.getUri() != null
                        && !result.getUri().trim().isEmpty()) {
                    candidates.add(entry.withAudio(result.getUri(), result.getSize(),
                            result.getSource()));
                } else {
                    candidates.add(entry);
                }
            }
            QueueSnapshot snapshot = QueueSnapshot.prepare(request, candidates);
            PlaybackDiagnostics.success(request.getRequestId(),
                    snapshot.getEntries().get(snapshot.getStartIndex()).getEntryId(),
                    PlaybackDiagnostics.Stage.AUDIO_SOURCE_READY,
                    (System.nanoTime() - requestStartedNs) / 1_000_000L,
                    "accepted=" + snapshot.getEntries().size());
            synchronized (lock) {
                if (!isCurrentLocked(request, requestGeneration)) {
                    return;
                }
                activeSnapshot = snapshot;
                state = PlaybackState.DISPATCHING;
            }
            publish(PlaybackReceipt.forRequest(request, PlaybackState.DISPATCHING, ""), snapshot);
            hostAdapter.submit(snapshot, this::onHostReceipt);
            synchronized (lock) {
                if (isCurrentLocked(request, requestGeneration) && !queueConfirmed) {
                    timeoutTask = scheduler.schedule(
                            () -> onTimeout(request, requestGeneration),
                            confirmationTimeoutMs, TimeUnit.MILLISECONDS);
                }
            }
        } catch (QueueSnapshot.PreparationException error) {
            fail(request, requestGeneration, error.getMessage());
        } catch (Exception error) {
            fail(request, requestGeneration, safeMessage(error));
        }
    }

    private void onHostReceipt(PlaybackReceipt receipt) {
        callbackExecutor.execute(() -> {
            synchronized (lock) {
                if (activeSnapshot == null || !matchesActiveLocked(receipt)
                        || receipt.getSequence() <= lastSequence) {
                    return;
                }
                lastSequence = receipt.getSequence();
                if ((receipt.getState() == PlaybackState.PLAYBACK_CONFIRMED
                        || receipt.getState() == PlaybackState.PLAYING
                        || receipt.getState() == PlaybackState.PAUSED
                        || receipt.getState() == PlaybackState.OUTPUT_UNCONFIRMED
                        || receipt.getState() == PlaybackState.BUFFERING)
                        && !queueConfirmed) {
                    pendingPlayback = receipt;
                    return;
                }
                state = receipt.getState();
                if (state == PlaybackState.QUEUE_CONFIRMED) {
                    queueConfirmed = true;
                    cancelTimeoutLocked();
                    publish(receipt, activeSnapshot);
                    if (pendingPlayback != null) {
                        PlaybackReceipt pending = pendingPlayback;
                        pendingPlayback = null;
                        state = pending.getState();
                        publish(pending, activeSnapshot);
                    }
                    return;
                }
                if (state == PlaybackState.FAILED || state == PlaybackState.COMPLETED) {
                    cancelTimeoutLocked();
                }
                publish(receipt, activeSnapshot);
            }
        });
    }

    private boolean hasQueueConfirmationLocked() {
        return queueConfirmed;
    }

    private boolean matchesActiveLocked(PlaybackReceipt receipt) {
        return activeRequest != null && activeSnapshot != null
                && activeRequest.getRequestId().equals(receipt.getRequestId())
                && activeSnapshot.getQueueId().equals(receipt.getQueueId())
                && activeSnapshot.getRevision() == receipt.getRevision()
                && activeSnapshot.getSessionEpoch() == sessionEpochProvider.get();
    }

    private void onTimeout(PlaybackRequest request, long requestGeneration) {
        callbackExecutor.execute(() -> {
            synchronized (lock) {
                if (!isCurrentLocked(request, requestGeneration)
                        || hasQueueConfirmationLocked()) {
                    return;
                }
                state = PlaybackState.TIMEOUT;
                publish(PlaybackReceipt.forRequest(request, PlaybackState.TIMEOUT,
                        "尚未收到椒盐队列确认"), activeSnapshot);
            }
        });
    }

    private void fail(PlaybackRequest request, long requestGeneration, String reason) {
        callbackExecutor.execute(() -> {
            synchronized (lock) {
                if (!isCurrentLocked(request, requestGeneration)) {
                    return;
                }
                state = PlaybackState.FAILED;
                cancelTimeoutLocked();
                publish(PlaybackReceipt.forRequest(request, PlaybackState.FAILED, reason),
                        activeSnapshot);
            }
        });
    }

    private boolean isCurrent(PlaybackRequest request, long requestGeneration) {
        synchronized (lock) {
            return isCurrentLocked(request, requestGeneration);
        }
    }

    private boolean isCurrentLocked(PlaybackRequest request, long requestGeneration) {
        return generation.get() == requestGeneration && activeRequest == request
                && request.getSessionEpoch() == sessionEpochProvider.get();
    }

    private void publish(PlaybackReceipt receipt, QueueSnapshot snapshot) {
        callbackExecutor.execute(() -> listener.onState(receipt, snapshot));
    }

    private void cancelTimeoutLocked() {
        if (timeoutTask != null) {
            timeoutTask.cancel(false);
            timeoutTask = null;
        }
    }

    private static String safeMessage(Exception error) {
        String message = error.getMessage();
        return message == null || message.trim().isEmpty()
                ? error.getClass().getSimpleName() : message;
    }
}
