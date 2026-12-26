package local.salt.netease.host;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

/** Handoff between background verification and the main-thread lifecycle hooks. */
final class SidebarStartup {
    private final AtomicReference<Runnable> ready = new AtomicReference<>();
    private final CountDownLatch preparationFinished = new CountDownLatch(1);
    private boolean activitySeen; // main thread only
    private boolean beforeContentWaited; // at most once per process

    // Called once by the worker, only after the enabled option and exact APK digest match.
    void verified(Runnable install, Consumer<Runnable> post) {
        ready.set(install);
        preparationFinished.countDown();
        post.accept(this::drain);
    }

    /** Worker completion includes disabled/mismatch/unavailable. No Binder/disk on main. */
    void unavailable() { preparationFinished.countDown(); }

    /** Before the first Compose body only, wait a bounded interval for the already-running
     * verifier. A late or absent verifier still falls back; never wait again on resume. */
    boolean beforeContent(long maxWaitMillis) {
        if (!beforeContentWaited) {
            beforeContentWaited = true;
            try {
                preparationFinished.await(maxWaitMillis, TimeUnit.MILLISECONDS);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            }
        }
        onMainActivity();
        return preparationFinished.getCount() == 0;
    }

    // A launch transaction can reach setContent before queued messages run.
    void onMainActivity() {
        activitySeen = true;
        drain();
    }

    private void drain() {
        if (!activitySeen) return;
        Runnable install = ready.getAndSet(null);
        if (install != null) install.run();
    }
}
