package local.salt.netease.audio;

import android.annotation.TargetApi;
import android.os.ProxyFileDescriptorCallback;
import android.system.ErrnoException;
import android.system.OsConstants;

import java.io.IOException;
import local.salt.netease.diagnostics.PlaybackDiagnostics;

/** API 26+ binder-facing adapter. All parsing, caching and Range decisions stay in JVM code. */
@TargetApi(26)
public final class AuthorizedProxyFileDescriptorCallback extends ProxyFileDescriptorCallback {
    public interface AccountGuard { void check() throws Exception; }

    private volatile DecoderRegistry.Open descriptor;
    private final AudioReadSession session;
    private final AccountGuard accountGuard;
    private final AudioCancellation cancellation = new AudioCancellation();
    private final ProxyReadEvidence evidence = new ProxyReadEvidence(System::nanoTime,
            local.salt.netease.diagnostics.ProcessImportance::current);

    public AuthorizedProxyFileDescriptorCallback(AudioReadSession session) {
        this(session, () -> { });
    }

    public AuthorizedProxyFileDescriptorCallback(AudioReadSession session, AccountGuard accountGuard) {
        if (session == null || accountGuard == null) {
            throw new NullPointerException("session == null");
        }
        this.session = session;
        this.accountGuard = accountGuard;
    }

    void register(String key, String source) {
        if (!(session instanceof LeasedAudioReadSession)) return;
        descriptor = new DecoderRegistry.Open(source, diagnosticId(),
                ((LeasedAudioReadSession) session).ranged(), () -> {
                    try { accountGuard.check(); return !cancellation.isCancelled(); }
                    catch (Exception revoked) { return false; }
                });
        if (descriptor.reader != null) descriptor.reader.requireAccount(descriptor.authorized);
        DecoderRegistry.INSTANCE.register(key, descriptor);
    }

    @Override
    public long onGetSize() throws ErrnoException {
        try {
            accountGuard.check();
            long length = session.length(cancellation);
            accountGuard.check();
            return length;
        } catch (Exception error) {
            throw errno("onGetSize", -1L, 0, error, true);
        }
    }

    @Override
    public int onRead(long offset, int size, byte[] data) throws ErrnoException {
        ProxyReadEvidence.Read readEvidence = evidence.begin(offset, size);
        try {
            accountGuard.check();
            int read = session.read(offset, data, 0, size, cancellation);
            accountGuard.check();
            // AudioReadSession uses -1 EOF; Android's callback returns zero bytes at EOF.
            int returned = read == -1 ? 0 : read;
            evidence.end(readEvidence, returned);
            try { DecoderRegistry.INSTANCE.completed(descriptor, offset, returned); }
            catch (RuntimeException ignored) { /* speculation cannot fail a real read */ }
            return returned;
        } catch (Exception error) {
            evidence.fail(readEvidence, error.getClass().getSimpleName(),
                    error instanceof HttpStatusException ? ((HttpStatusException) error).getStatusCode() : 0);
            throw errno("onRead", offset, size, error, false);
        }
    }

    String diagnosticId() { return evidence.id(); }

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
        PlaybackDiagnostics.success(null, null, PlaybackDiagnostics.Stage.PROVIDER_READY,
                0L, "state=released mode=proxy fd=" + evidence.id());
        DecoderRegistry.INSTANCE.release(descriptor);
        cancellation.cancel();
        try {
            session.close();
        } catch (IOException ignored) {
            // Release is idempotent and cannot return an IOException through this Android API.
        }
    }

    private static ErrnoException errno(String operation, long offset, int size, Exception error, boolean recordReport) {
        int code = error instanceof java.io.InterruptedIOException
                ? OsConstants.ECANCELED : OsConstants.EIO;
        // Do not attach the network exception as an Android/Binder-visible cause (it can
        // contain the signed URL). Record only the operation and exception category.
        String detail = operation + " offset=" + offset + " count=" + size
                + " error=" + error.getClass().getSimpleName()
                + (error instanceof HttpStatusException ? " http=" + ((HttpStatusException) error).getStatusCode() : "");
        android.util.Log.w("SaltNeteaseAudio", detail);
        if (recordReport) local.salt.netease.diagnostics.PlaybackDiagnostics.record(null, null,
                local.salt.netease.diagnostics.PlaybackDiagnostics.Stage.AUDIO_RANGE_READ,
                local.salt.netease.diagnostics.PlaybackDiagnostics.Outcome.FAILED,
                0L, detail, null);
        return new ErrnoException(operation, code);
    }
}
