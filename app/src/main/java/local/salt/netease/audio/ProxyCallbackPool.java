package local.salt.netease.audio;

import android.os.Handler;
import android.os.HandlerThread;

/**
 * Two lazy, bounded callback lanes. Each opened descriptor keeps its own Handler,
 * so Android still serializes its callbacks; unrelated probes need not always queue
 * behind that descriptor's network wait. This is not a solution to process suspension.
 */
final class ProxyCallbackPool implements AutoCloseable {
    private final HandlerThread[] threads = new HandlerThread[2];
    private final Handler[] handlers = new Handler[threads.length];
    private int cursor;
    private boolean closed;

    synchronized Handler next() {
        if (closed) throw new IllegalStateException("Audio callback pool closed");
        int lane = cursor;
        cursor = (cursor + 1) % threads.length;
        if (handlers[lane] == null) {
            HandlerThread thread = new HandlerThread("SaltAudioProxy-" + lane);
            threads[lane] = thread;
            thread.start();
            handlers[lane] = new Handler(thread.getLooper());
        }
        return handlers[lane];
    }

    @Override public synchronized void close() {
        if (closed) return;
        closed = true;
        for (HandlerThread thread : threads) {
            if (thread != null) thread.quitSafely();
        }
    }
}
