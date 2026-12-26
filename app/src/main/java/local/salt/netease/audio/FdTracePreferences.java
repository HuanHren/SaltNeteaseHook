package local.salt.netease.audio;

import android.content.Context;
import android.os.Bundle;
import android.os.SystemClock;
import local.salt.netease.diagnostics.PlaybackDiagnostics;

/** Module-private default-off option; key lives only in RAM and is never a content authorization. */
public final class FdTracePreferences {
    public static final String READ_METHOD = "readDescriptorTraceV1";
    public static final String KEY = "ephemeralTraceKey";
    private static final String FILE = "descriptor_trace";
    private static byte[] key;
    private static FdTraceSession session;
    private static long deadlineMs;
    private static int events;

    private FdTracePreferences() {}
    public static boolean requested(Context context) {
        return context != null && context.getSharedPreferences(FILE, Context.MODE_PRIVATE).getBoolean("requested", false);
    }
    public static synchronized boolean setRequested(Context context, boolean value) {
        boolean success = context != null && context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
                .edit().putBoolean("requested", value).commit();
        if (success && !value) {
            key = null;
            session = null;
            deadlineMs = 0L;
            events = 0;
        }
        return success;
    }
    public static synchronized Bundle readConfig(Context context) {
        Bundle result = new Bundle();
        if (requested(context)) {
            if (session == null) {
                key = new byte[32];
                new java.security.SecureRandom().nextBytes(key);
                session = new FdTraceSession(key);
                events = 0;
                deadlineMs = SystemClock.elapsedRealtime() + 15 * 60 * 1000L;
            }
            if (SystemClock.elapsedRealtime() < deadlineMs && events < 512)
                result.putByteArray(KEY, key.clone());
        }
        return result;
    }
    // Create the trace session only during the host's explicit background config handshake;
    // the actual provider open never generates random data or makes new Binder/network calls.
    private static synchronized FdTraceSession existingSession(Context context) {
        if (!requested(context) || session == null || events >= 512
                || SystemClock.elapsedRealtime() >= deadlineMs) return null;
        events++;
        return session;
    }

    /** Only called AFTER normal URI authentication + account authorization; no further I/O. */
    static void provider(Context context, android.net.Uri uri, String fd, boolean query) {
        try {
            FdTraceSession s = existingSession(context);
            String alias = s == null || uri == null ? null : s.alias(uri.toString());
            if (alias == null) return;
            if (!query && (fd == null || !fd.matches("fd-[0-9]{1,19}"))) return;
            PlaybackDiagnostics.success(null, null, PlaybackDiagnostics.Stage.FD_TRACE, 0L,
                    "step=" + (query ? "probe_query" : "proxy_open") + " source=" + alias
                            + (query ? "" : " fd=" + fd) + " monoMs=" + SystemClock.elapsedRealtime());
        } catch (RuntimeException ignored) {
            // Diagnostics must not impede a valid source open. No exception messages or raw URI logged.
        }
    }
}
