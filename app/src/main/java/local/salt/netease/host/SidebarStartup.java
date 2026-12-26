package local.salt.netease.host;

import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

/** Non-blocking handoff between worker verification and main-thread lifecycle hooks. */
final class SidebarStartup {
    private final AtomicReference<Runnable> ready = new AtomicReference<>();
    private boolean activitySeen;

    void verified(Runnable install, Consumer<Runnable> post) {
        ready.set(install);
        post.accept(this::drain);
    }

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