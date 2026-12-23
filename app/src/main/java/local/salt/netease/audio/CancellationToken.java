package local.salt.netease.audio;

import java.io.InterruptedIOException;

public interface CancellationToken {
    CancellationToken NONE = new CancellationToken() {
        @Override
        public boolean isCancelled() {
            return false;
        }

        @Override
        public Registration onCancel(Runnable action) {
            return () -> { };
        }

        @Override
        public void throwIfCancelled() throws InterruptedIOException {
        }
    };

    boolean isCancelled();

    Registration onCancel(Runnable action);

    void throwIfCancelled() throws InterruptedIOException;

    interface Registration extends AutoCloseable {
        @Override
        void close();
    }
}
