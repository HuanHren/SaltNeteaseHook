package local.salt.netease.handoff;

/** Bounded reconnect schedule; a lifecycle event or new request explicitly re-arms it. */
final class ReconnectBackoff {
    static final long INITIAL_DELAY_MS = 250L;
    static final long MAX_DELAY_MS = 5_000L;
    static final int MAX_ATTEMPTS = 12;

    private int failures;

    synchronized long nextDelay() {
        if (failures >= MAX_ATTEMPTS) {
            return -1L;
        }
        int shift = Math.min(failures, 5);
        failures++;
        return Math.min(MAX_DELAY_MS, INITIAL_DELAY_MS << shift);
    }

    synchronized void reset() {
        failures = 0;
    }
}
