package local.salt.netease.host;

import java.lang.ref.WeakReference;

/** Main-thread, one retry after positive bridge readiness and one verified idle UI rebuild. */
final class SidebarColdRecovery<T> {
    private static final long FRESH_WINDOW_MS = 3500L;
    private enum Config { PENDING, TRANSIENT, TERMINAL, VERIFIED }
    private Config config = Config.PENDING;
    private boolean bridgeReady;
    private boolean retried;
    private boolean refreshed;
    private WeakReference<T> owner = new WeakReference<>(null);
    private long createdAt;
    private boolean missed;
    private boolean interacted;

    void bridgeReady() { bridgeReady = true; }
    void transientUnavailable() {
        if (config == Config.PENDING) config = Config.TRANSIENT;
    }
    void terminal() { config = Config.TERMINAL; }
    void verified() { config = Config.VERIFIED; }

    boolean takeRetry() {
        if (!bridgeReady || config != Config.TRANSIENT || retried) return false;
        retried = true;
        config = Config.PENDING;
        return true;
    }

    void created(T activity, long now) {
        owner = new WeakReference<>(activity);
        createdAt = now;
        missed = false;
        interacted = false;
    }
    void missed(T activity) { if (activity != null && owner.get() == activity) missed = true; }
    void interacted(T activity) { if (activity != null && owner.get() == activity) interacted = true; }

    boolean canRefresh(T activity, long now) {
        return config == Config.VERIFIED && activity != null && owner.get() == activity
                && missed && !interacted && !refreshed && now >= createdAt
                && now - createdAt <= FRESH_WINDOW_MS;
    }

    boolean takeRefresh(T activity, long now, boolean safe) {
        if (!safe || !canRefresh(activity, now)) return false;
        refreshed = true;
        return true;
    }
}