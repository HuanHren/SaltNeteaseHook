package local.salt.netease.audio;

import java.util.concurrent.atomic.AtomicLong;
import java.util.function.LongSupplier;
import java.util.function.IntSupplier;
import local.salt.netease.diagnostics.PlaybackDiagnostics;

/** Bounded sampling of actual callback entry/exit, no source IDs or contents. */
final class ProxyReadEvidence {
    private static final AtomicLong SEQUENCE = new AtomicLong();
    private static final long SAMPLE_NS = 10_000_000_000L;
    private static final long SLOW_NS = 1_000_000_000L;
    private final String id = "fd-" + SEQUENCE.incrementAndGet();
    private final LongSupplier clock;
    private final IntSupplier importance;
    private boolean sampled;
    private long lastSampleNs;

    ProxyReadEvidence(LongSupplier clock) { this(clock, () -> -1); }

    ProxyReadEvidence(LongSupplier clock, IntSupplier importance) {
        this.clock = clock;
        this.importance = importance;
    }
    String id() { return id; }

    static final class Read {
        final long offset, startNs;
        final int size;
        final boolean sampled;
        Read(long offset, int size, long startNs, boolean sampled) {
            this.offset = offset; this.size = size; this.startNs = startNs; this.sampled = sampled;
        }
    }

    synchronized Read begin(long offset, int size) {
        long now = clock.getAsLong();
        boolean sample = !sampled || now - lastSampleNs >= SAMPLE_NS;
        if (sample) {
            sampled = true;
            lastSampleNs = now;
        }
        Read read = new Read(offset, size, now, sample);
        if (sample) record(read, "begin", PlaybackDiagnostics.Outcome.SKIPPED, 0L, "");
        return read;
    }

    void end(Read read, int returned) {
        long elapsed = Math.max(0L, clock.getAsLong() - read.startNs);
        if (read.sampled || elapsed >= SLOW_NS) {
            record(read, "end", PlaybackDiagnostics.Outcome.SUCCESS, elapsed / 1_000_000L, " count=" + returned);
        }
    }

    void fail(Read read, String category, int status) {
        long elapsed = Math.max(0L, clock.getAsLong() - read.startNs) / 1_000_000L;
        record(read, "fail", PlaybackDiagnostics.Outcome.FAILED, elapsed,
                " error=" + category + (status >= 100 && status <= 599 ? " http=" + status : ""));
    }

    private void record(Read read, String phase, PlaybackDiagnostics.Outcome result, long elapsedMs, String extra) {
        PlaybackDiagnostics.record(null, null, PlaybackDiagnostics.Stage.AUDIO_RANGE_READ,
                result, elapsedMs, "fd=" + id + " phase=" + phase + " onRead offset=" + read.offset
                        + " requested=" + read.size + extra + " processImportance=" + importance.getAsInt(), null);
    }
}
