package local.salt.netease.audio;

import java.io.Closeable;
import java.io.InterruptedIOException;

final class CombinedCancellationToken implements CancellationToken, Closeable {
    private final AudioCancellation cancellation = new AudioCancellation();
    private final Registration first;
    private final Registration second;

    CombinedCancellationToken(CancellationToken first, CancellationToken second) {
        this.first = first.onCancel(cancellation::cancel);
        this.second = second.onCancel(cancellation::cancel);
    }

    @Override
    public boolean isCancelled() {
        return cancellation.isCancelled();
    }

    @Override
    public Registration onCancel(Runnable action) {
        return cancellation.onCancel(action);
    }

    @Override
    public void throwIfCancelled() throws InterruptedIOException {
        cancellation.throwIfCancelled();
    }

    @Override
    public void close() {
        first.close();
        second.close();
    }
}
