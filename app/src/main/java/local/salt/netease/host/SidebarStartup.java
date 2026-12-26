package local.salt.netease.host;

import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

/** Handoff between background verification and the main-thread lifecycle hooks. */
final class SidebarStartup {
    private final AtomicReference<Runnable> ready = new AtomicReference<>();
    private boolean activitySeen; // main thread only

    // Called once by the worker, only after explicit opt-in and the exact APK digest match.
    void verified(Runnable install, Consumer<Runnable> post) {
        ready.set(install);
        post.accept(this::drain);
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
