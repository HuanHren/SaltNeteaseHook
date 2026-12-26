package local.salt.netease.audio;

import java.io.IOException;
import java.util.concurrent.atomic.AtomicBoolean;

/** Keeps the cache lease attached to the descriptor-facing session, not to an open call. */
final class LeasedAudioReadSession implements AudioReadSession {
    private final AudioReadSession delegate;
    private final CacheAccessGate.Lease lease;
    private final AtomicBoolean closed = new AtomicBoolean();

    LeasedAudioReadSession(AudioReadSession delegate, CacheAccessGate.Lease lease) {
        this.delegate = delegate;
        this.lease = lease;
    }

    RangedAudioReader ranged() {
        return delegate instanceof RangedAudioReader ? (RangedAudioReader) delegate : null;
    }

    @Override public long length(CancellationToken token) throws Exception {
        return delegate.length(token);
    }

    @Override public int read(long position, byte[] buffer, int offset, int length,
                              CancellationToken token) throws Exception {
        return delegate.read(position, buffer, offset, length, token);
    }

    @Override public void close() throws IOException {
        if (closed.compareAndSet(false, true)) {
            try { delegate.close(); }
            finally { lease.close(); }
        }
    }
}
