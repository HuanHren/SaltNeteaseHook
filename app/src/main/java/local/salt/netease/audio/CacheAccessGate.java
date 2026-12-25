package local.salt.netease.audio;

import java.io.IOException;
import java.util.concurrent.atomic.AtomicBoolean;

/** Guards clearing against a session from its first open until its final descriptor release. */
final class CacheAccessGate {
    interface IdleOperation { long run() throws IOException; }
    private int active;

    synchronized Lease open() {
        active++;
        return new Lease(this);
    }

    synchronized boolean isActive() { return active > 0; }

    synchronized long whenIdle(IdleOperation block) throws IOException {
        if (active > 0) throw new CacheManagementException("播放或读取正在进行，请停止播放后重试");
        return block.run();
    }

    private synchronized void release() {
        if (active > 0) active--;
    }

    static final class Lease implements AutoCloseable {
        private final CacheAccessGate gate;
        private final AtomicBoolean closed = new AtomicBoolean();
        private Lease(CacheAccessGate gate) { this.gate = gate; }
        @Override public void close() {
            if (closed.compareAndSet(false, true)) gate.release();
        }
    }
}
