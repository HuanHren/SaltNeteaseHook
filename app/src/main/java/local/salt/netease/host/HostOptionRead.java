package local.salt.netease.host;

import java.util.function.Supplier;

/** Worker-only read of an immutable, UID-gated experiment setting. */
final class HostOptionRead {
    private static final long[] DELAYS_MS = {80L, 250L, 750L};

    private HostOptionRead() {}

    @FunctionalInterface
    interface Sleep {
        void delay(long millis) throws InterruptedException;
    }

    static <T> T read(Supplier<T> operation, Runnable onRetry) throws InterruptedException {
        return read(operation, onRetry, Thread::sleep);
    }

    static <T> T read(Supplier<T> operation, Runnable onRetry, Sleep sleep) throws InterruptedException {
        for (int attempt = 0; ; attempt++) {
            try {
                T result = operation.get();
                if (result != null || attempt == DELAYS_MS.length) return result;
            } catch (IllegalArgumentException unavailable) {
                // ContentResolver.call can report an unavailable authority during cold start.
                // Never retry a permission denial or an explicit opt-out.
                if (attempt == DELAYS_MS.length) throw unavailable;
            }
            onRetry.run();
            sleep.delay(DELAYS_MS[attempt]);
        }
    }
}
