package local.salt.netease.audio;

import java.util.concurrent.Executor;
import java.util.function.BooleanSupplier;

/**
 * Experimental scheduler for a single proven current decoder descriptor. No implicit
 * authorization: the owner must supply a revocable guard and only report confirmed
 * decoder reads (never content provider metadata/format probes). Not wired to provider.
 * The executor must be a dedicated bounded worker, never direct or a playback thread.
 */
final class CurrentDescriptorReadAhead implements AutoCloseable {
    private final RangedAudioReader reader;
    private final Executor worker;
    private final BooleanSupplier current;
    private long previousOffset = -1;
    private int previousCount;
    private AudioCancellation inFlight;
    private boolean closed;

    CurrentDescriptorReadAhead(RangedAudioReader reader, Executor worker, BooleanSupplier current) {
        this.reader = java.util.Objects.requireNonNull(reader);
        this.worker = java.util.Objects.requireNonNull(worker);
        this.current = java.util.Objects.requireNonNull(current);
    }

    /** Trigger only following positive, completed, confirmed decoder reads. */
    void onReadCompleted(long offset, int count) {
        long prior;
        int priorCount;
        AudioCancellation token = null;
        AudioCancellation cancel = null;
        synchronized (this) {
            if (closed || count <= 0 || offset < 0 || offset > Long.MAX_VALUE - count) return;
            boolean adjacent = previousOffset >= 0L && previousOffset + previousCount == offset;
            prior = previousOffset;
            priorCount = previousCount;
            previousOffset = offset;
            previousCount = count;
            boolean authorized = current.getAsBoolean();
            if (!authorized || !adjacent) {
                if (!authorized) closed = true; // never reactivate a revoked ownership lease
                cancel = inFlight;
            } else if (inFlight == null) {
                token = new AudioCancellation();
                inFlight = token;
            }
        }
        if (cancel != null) cancel.cancel();
        if (token == null) return; // coalesce until next completed read, no queued backlog
        final AudioCancellation taskToken = token;
        try {
            worker.execute(() -> {
                try {
                    reader.prefetchFollowingBlocks(prior, priorCount, offset, count, current, taskToken);
                } catch (Exception failed) {
                    // The speculative call is non-critical; disable future speculation.
                    // No URL or account data in failure reporting.
                    close();
                    local.salt.netease.diagnostics.PlaybackDiagnostics.record(null, null,
                            local.salt.netease.diagnostics.PlaybackDiagnostics.Stage.AUDIO_RANGE_READ,
                            local.salt.netease.diagnostics.PlaybackDiagnostics.Outcome.SKIPPED,
                            0L, "readAhead error=" + failed.getClass().getSimpleName(), null);
                } finally {
                    synchronized (this) {
                        if (inFlight == taskToken) inFlight = null;
                    }
                }
            });
        } catch (java.util.concurrent.RejectedExecutionException rejected) {
            close();
        }
    }

    @Override public void close() {
        AudioCancellation cancel;
        synchronized (this) {
            closed = true;
            cancel = inFlight;
        }
        if (cancel != null) cancel.cancel();
    }
}
