package local.salt.netease.audio;

import android.annotation.TargetApi;
import android.os.ProxyFileDescriptorCallback;
import android.system.ErrnoException;
import android.system.OsConstants;

import java.io.IOException;

/** API 26+ binder-facing adapter. All parsing, caching and Range decisions stay in JVM code. */
@TargetApi(26)
public final class AuthorizedProxyFileDescriptorCallback extends ProxyFileDescriptorCallback {
    private final AudioReadSession session;
    private final AudioCancellation cancellation = new AudioCancellation();

    public AuthorizedProxyFileDescriptorCallback(AudioReadSession session) {
        if (session == null) {
            throw new NullPointerException("session == null");
        }
        this.session = session;
    }

    @Override
    public long onGetSize() throws ErrnoException {
        try {
            return session.length(cancellation);
        } catch (Exception error) {
            throw errno("onGetSize", error);
        }
    }

    @Override
    public int onRead(long offset, int size, byte[] data) throws ErrnoException {
        try {
            return session.read(offset, data, 0, size, cancellation);
        } catch (Exception error) {
            throw errno("onRead", error);
        }
    }

    @Override
    public int onWrite(long offset, int size, byte[] data) throws ErrnoException {
        throw new ErrnoException("onWrite", OsConstants.EROFS);
    }

    @Override
    public void onFsync() {
        // Read-only source: no dirty local buffers exist.
    }

    @Override
    public void onRelease() {
        cancellation.cancel();
        try {
            session.close();
        } catch (IOException ignored) {
            // Release is idempotent and cannot return an IOException through this Android API.
        }
    }

    private static ErrnoException errno(String operation, Exception error) {
        int code = error instanceof java.io.InterruptedIOException
                ? OsConstants.ECANCELED : OsConstants.EIO;
        return new ErrnoException(operation, code, error);
    }
}
