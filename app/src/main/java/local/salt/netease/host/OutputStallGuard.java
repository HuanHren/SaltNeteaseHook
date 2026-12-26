package local.salt.netease.host;

/**
 * Conservative, one-shot protection against a native controller advancing
 * while its observed output flag stays false. This is NOT a PCM sensor or
 * proof of a network failure. Only use observations for one confirmed entry.
 */
final class OutputStallGuard {
    static final long MIN_STALL_MS = 4_000L;
    private static final long MIN_ADVANCED_MS = 1_500L;
    private String confirmedEntry;
    private long startTime = -1L, startPosition, lastTime, lastPosition;
    private int samples;
    private boolean attempted;

    void confirmed(String entryId, long positionMs) {
        confirmedEntry = entryId;
        interrupt();
        attempted = false;
    }

    boolean unconfirmed(String entryId, long positionMs, long elapsedMs) {
        if (entryId == null || !entryId.equals(confirmedEntry) || positionMs < 0L || elapsedMs < 0L) {
            reset();
            return false;
        }
        if (attempted) return false;
        if (startTime < 0L || elapsedMs < lastTime || positionMs < lastPosition
                || positionMs - lastPosition > (elapsedMs - lastTime) * 3L + 2_000L) {
            // A seek/discontinuity or a new episode may not inherit old evidence.
            startTime = lastTime = elapsedMs;
            startPosition = lastPosition = positionMs;
            samples = 1;
            return false;
        }
        samples++;
        lastTime = elapsedMs;
        lastPosition = positionMs;
        if (samples >= 3 && elapsedMs - startTime >= MIN_STALL_MS
                && positionMs - startPosition >= MIN_ADVANCED_MS) {
            attempted = true; // Never loop pause calls within this failure episode.
            return true;
        }
        return false;
    }

    /** Native buffering breaks the continuity of an output-unconfirmed window. */
    void interrupt() {
        startTime = -1L;
        startPosition = lastTime = lastPosition = 0L;
        samples = 0;
    }

    /** User pause, changed queue/entry, lost host, close: no stale evidence. */
    void reset() {
        confirmedEntry = null;
        attempted = false;
        interrupt();
    }
}
