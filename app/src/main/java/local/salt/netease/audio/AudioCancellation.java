package local.salt.netease.audio;

import java.io.InterruptedIOException;
import java.util.ArrayList;
import java.util.List;

/** Thread-safe cooperative cancellation; transport registration also disconnects active I/O. */
public final class AudioCancellation implements CancellationToken {
    private final Object lock = new Object();
    private final List<Runnable> actions = new ArrayList<>();
    private boolean cancelled;

    public void cancel() {
        List<Runnable> callbacks;
        synchronized (lock) {
            if (cancelled) {
                return;
            }
            cancelled = true;
            callbacks = new ArrayList<>(actions);
            actions.clear();
        }
        for (Runnable callback : callbacks) {
            callback.run();
        }
    }

    @Override
    public boolean isCancelled() {
        synchronized (lock) {
            return cancelled;
        }
    }

    @Override
    public Registration onCancel(Runnable action) {
        if (action == null) {
            throw new NullPointerException("action == null");
        }
        synchronized (lock) {
            if (!cancelled) {
                actions.add(action);
                return () -> {
                    synchronized (lock) {
                        actions.remove(action);
                    }
                };
            }
        }
        action.run();
        return () -> { };
    }

    @Override
    public void throwIfCancelled() throws InterruptedIOException {
        if (isCancelled()) {
            InterruptedIOException error = new InterruptedIOException("Audio request cancelled");
            error.bytesTransferred = 0;
            throw error;
        }
    }
}
