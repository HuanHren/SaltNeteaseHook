package local.salt.netease.audio;

/**
 * Pure isolated planning experiment. A future caller must prove current decoder
 * descriptor ownership, authorization, immutable source identity and consumption.
 * Per-batch I/O and total future-resident byte budgets are deliberately independent.
 * This does not allocate memory or enable production read-ahead.
 */
final class AdaptiveBufferBudget {
    static final long MIB = 1024L * 1024L;
    static final long BLOCK_BYTES = 256L * 1024L;
    static final long MAX_AHEAD_BYTES = 16L * MIB;
    static final long MAX_BATCH_BYTES = MIB;
    static final long FALLBACK_BYTES = MIB;
    static final long LOW_MEMORY_BYTES = 2L * MIB;
    static final long TARGET_MS = 24_000L;
    private static final long MIN_OBSERVATION_MS = 5_000L;
    private static final long MAX_OBSERVATION_MS = 30_000L;

    enum Pressure { NORMAL, LOW, CRITICAL }
    enum State {
        CURRENT, SEEKING, REVOKED, UNPROVEN,
        // Current ownership remains proven, but speculation failed. Keep usable bytes;
        // no further speculative requests until a separately verified new descriptor.
        SPECULATION_FAILED
    }

    private AdaptiveBufferBudget() {}

    /**
     * @param reliableBitsPerSecond actual verified bitrate, bits/sec; <=0 if unknown
     * @param confirmedConsumedBytes actual consumed bytes over consecutive, verified
     *        playhead advancement, not arbitrary provider reads or metadata probes
     * @param confirmedProgressMs progress interval; zero if unavailable, paused, seeked,
     *        playback rate changed, discontinuous or unverified
     * @param aheadAllocationLimitBytes total permitted speculative resident capacity
     *        (including resident bytes), AFTER ordinary 4 MiB cache, decoder and scratch
     *        reservations; negative = unknown headroom, zero = no extra room
     * @param aheadResidentBytes only speculative unconsumed bytes currently resident
     * @param pressure memory pressure; unknown/null is treated as critical
     * @param state verified ownership/seek/revocation status; unknown/null is unproven
     */
    static Decision plan(long reliableBitsPerSecond, long confirmedConsumedBytes,
                         long confirmedProgressMs, long aheadAllocationLimitBytes,
                         long aheadResidentBytes, Pressure pressure, State state) {
        long resident = Math.max(0L, aheadResidentBytes);
        if ((state != State.CURRENT && state != State.SPECULATION_FAILED)
                || pressure == null || pressure == Pressure.CRITICAL)
            return new Decision(0L, 0L, resident, 0L, -1L, false, true);
        long measured = 0L;
        if (confirmedConsumedBytes > 0L && confirmedProgressMs >= MIN_OBSERVATION_MS
                && confirmedProgressMs <= MAX_OBSERVATION_MS) {
            measured = saturatingRatio(confirmedConsumedBytes, 8_000L, confirmedProgressMs);
        }
        long effectiveRate = Math.max(Math.max(0L, reliableBitsPerSecond), measured);
        long desired = effectiveRate == 0L ? FALLBACK_BYTES : ceilRateBytes(effectiveRate, TARGET_MS);
        long limit = aheadAllocationLimitBytes < 0L ? FALLBACK_BYTES
                : Math.min(MAX_AHEAD_BYTES, Math.max(0L, aheadAllocationLimitBytes));
        if (pressure == Pressure.LOW) limit = Math.min(limit, LOW_MEMORY_BYTES);
        long alignedLimit = (limit / BLOCK_BYTES) * BLOCK_BYTES;
        long roundedDesired = desired > MAX_AHEAD_BYTES ? MAX_AHEAD_BYTES
                : ((desired + BLOCK_BYTES - 1L) / BLOCK_BYTES) * BLOCK_BYTES;
        boolean failed = state == State.SPECULATION_FAILED;
        long target = Math.min(alignedLimit, roundedDesired);
        if (failed) target = Math.min(target, resident);
        long evict = Math.max(0L, resident - target);
        long remaining = Math.max(0L, target - resident);
        long batch = Math.min(MAX_BATCH_BYTES, (remaining / BLOCK_BYTES) * BLOCK_BYTES);
        long targetCoverage = effectiveRate == 0L ? -1L
                : saturatingRatio(target, 8_000L, effectiveRate);
        return new Decision(target, batch, evict, effectiveRate, targetCoverage, target < desired, failed);
    }

    private static long ceilRateBytes(long rate, long durationMs) {
        java.math.BigInteger n = java.math.BigInteger.valueOf(rate)
                .multiply(java.math.BigInteger.valueOf(durationMs))
                .add(java.math.BigInteger.valueOf(7999L))
                .divide(java.math.BigInteger.valueOf(8000L));
        return n.min(java.math.BigInteger.valueOf(Long.MAX_VALUE)).longValue();
    }
    private static long saturatingRatio(long a, long b, long divisor) {
        java.math.BigInteger n = java.math.BigInteger.valueOf(a)
                .multiply(java.math.BigInteger.valueOf(b))
                .divide(java.math.BigInteger.valueOf(divisor));
        return n.min(java.math.BigInteger.valueOf(Long.MAX_VALUE)).longValue();
    }

    static final class Decision {
        final long targetAheadBytes;
        final long nextBatchBytes;
        final long evictAheadBytes;
        final long effectiveBitsPerSecond;
        final long estimatedCoverageMillis;
        final boolean targetLimited;
        final boolean cancelled;
        Decision(long targetAheadBytes, long nextBatchBytes, long evictAheadBytes,
                 long effectiveBitsPerSecond, long estimatedCoverageMillis,
                 boolean targetLimited, boolean cancelled) {
            this.targetAheadBytes = targetAheadBytes;
            this.nextBatchBytes = nextBatchBytes;
            this.evictAheadBytes = evictAheadBytes;
            this.effectiveBitsPerSecond = effectiveBitsPerSecond;
            this.estimatedCoverageMillis = estimatedCoverageMillis;
            this.targetLimited = targetLimited;
            this.cancelled = cancelled;
        }
    }
}
