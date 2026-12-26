package local.salt.netease.audio;

import java.util.concurrent.Executor;
import java.util.function.BooleanSupplier;

/**
 * Coalescing scheduler for a single proven current decoder descriptor. No implicit
 * authorization: the owner must supply a revocable guard and only report confirmed
 * decoder reads (never content provider metadata/format probes).
 * The executor must be a dedicated bounded worker, never direct or a playback thread.
 */
final class CurrentDescriptorReadAhead implements AutoCloseable {
    private final RangedAudioReader reader;
    private final Executor worker;
    private final BooleanSupplier current;
    private long previousOffset = -1;
    private int previousCount;
    private AudioCancellation inFlight;
    private volatile boolean closed;

    CurrentDescriptorReadAhead(RangedAudioReader reader, Executor worker, BooleanSupplier current) {
        this.reader = java.util.Objects.requireNonNull(reader);
        this.worker = java.util.Objects.requireNonNull(worker);
        this.current = java.util.Objects.requireNonNull(current);
    }

    /** Trigger only following positive, completed, confirmed decoder reads. */
    void onReadCompleted(long offset, int count) {
        if (closed || count <= 0 || offset < 0 || offset > Long.MAX_VALUE - count) return;
        // The owner may close us while holding its own lock. Never call back into
        // that owner under the scheduler monitor.
        if (!current.getAsBoolean()) {
            close();
            return;
        }
        long prior;
        int priorCount;
        AudioCancellation token = null;
        synchronized (this) {
            if (closed) return;
            boolean adjacent = previousOffset >= 0L && previousOffset + previousCount == offset;
            prior = previousOffset;
            priorCount = previousCount;
            previousOffset = offset;
            previousCount = count;
            if (!adjacent) {
                if (prior >= 0L) {
                    if (inFlight != null) inFlight.cancel();
                    reader.repositionReadAhead(offset + count - 1);
                }
            } else if (inFlight == null) {
                token = new AudioCancellation();
                inFlight = token;
            }
        }
        if (token == null) return; // coalesce until next completed read, no queued backlog
        final AudioCancellation taskToken = token;
        try {
            worker.execute(() -> {
                try {
                    // Each call is a separately validated batch of at most 1 MiB.
                    for (int batch = 0; batch < 16 && !taskToken.isCancelled(); batch++) {
                        if (reader.prefetchFollowingBlocks(prior, priorCount, offset, count,
                                current, taskToken) < 4) break;
                    }
                    if (!taskToken.isCancelled() && !current.getAsBoolean()) close();
                } catch (Exception failed) {
                    if (taskToken.isCancelled()) return;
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
            // A superseded job may still occupy the bounded worker after a seek.
            // Drop this submission and let the next confirmed read try again.
            synchronized (this) {
                if (inFlight == taskToken) inFlight = null;
            }
        }
    }

    @Override public synchronized void close() {
        if (closed) return;
        closed = true;
        if (inFlight != null) inFlight.cancel();
        // Finish the trim before another lifecycle can reuse the same reader.
        reader.stopReadAhead();
    }
}
