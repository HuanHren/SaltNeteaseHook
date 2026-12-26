package local.salt.netease.audio;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import local.salt.netease.metadata.HostMetadataBridge;
import local.salt.netease.diagnostics.PlaybackDiagnostics;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;
import android.os.storage.StorageManager;
import android.util.Log;

import local.salt.netease.handoff.HandoffCallerPolicy;

import java.io.FileNotFoundException;
import java.io.IOException;

/** Read-only authorized source provider. No HTTP listener and no whole-playlist resolution. */
public final class AudioContentProvider extends ContentProvider {
    private static final String TAG = "SaltNeteaseAudio";

    private AudioProviderRuntime runtime;

    @Override
    public boolean onCreate() {
        runtime = AudioProviderRuntime.get(getContext());
        return true;
    }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        HandoffCallerPolicy.requireHostOrModule(getContext());
        if (!"r".equals(mode)) {
            throw new FileNotFoundException("Authorized audio is read-only");
        }
        AudioCancellation cancellation = new AudioCancellation();
        AudioProviderRuntime.OpenedAudio opened = null;
        try {
            Log.i(TAG, "Opening authorized audio");
            opened = runtime.open(uri, cancellation);
            if (Build.VERSION.SDK_INT < 26) {
                if (opened.getCompleteFile() == null) {
                    throw new IOException("API 24/25 requires a validated complete cache file");
                }
                final AudioProviderRuntime.OpenedAudio descriptorSession = opened;
                // Keep this cache file leased until Salt closes the actual descriptor.
                ParcelFileDescriptor legacy = ParcelFileDescriptor.open(opened.getCompleteFile(),
                        ParcelFileDescriptor.MODE_READ_ONLY, runtime.getCallbackHandler(), error -> {
                            try { descriptorSession.close(); } catch (IOException ignored) {}
                            PlaybackDiagnostics.success(null, null, PlaybackDiagnostics.Stage.PROVIDER_READY,
                                    0L, "state=released mode=legacy");
                        });
                PlaybackDiagnostics.success(null, null, PlaybackDiagnostics.Stage.PROVIDER_READY,
                        0L, "state=opened mode=legacy");
                return legacy;
            }
            StorageManager storage = (StorageManager) getContext().getSystemService(
                    android.content.Context.STORAGE_SERVICE);
            if (storage == null) {
                throw new IOException("StorageManager is unavailable");
            }
            final String accountKey = opened.getGrant().getAccountId();
            AuthorizedProxyFileDescriptorCallback callback = new AuthorizedProxyFileDescriptorCallback(
                    opened.getSession(), () -> runtime.requireCurrentAccount(accountKey));
            ParcelFileDescriptor result = storage.openProxyFileDescriptor(
                    ParcelFileDescriptor.MODE_READ_ONLY, callback, runtime.getCallbackHandler());
            callback.register(ProxyIdentity.of(result), uri.toString());
            FdTracePreferences.provider(getContext(), uri, callback.diagnosticId(), false);
            Log.i(TAG, "Authorized audio proxy opened");
            PlaybackDiagnostics.success(null, null, PlaybackDiagnostics.Stage.PROVIDER_READY,
                    0L, "state=opened mode=proxy fd=" + callback.diagnosticId());
            return result;
        } catch (Exception error) {
            cancellation.cancel();
            if (opened != null) {
                try {
                    opened.close();
                } catch (IOException ignored) {
                }
            }
            throw safeOpenFailure(error);
        }
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection, String[] selectionArgs,
                        String sortOrder) {
        HandoffCallerPolicy.requireHostOrModule(getContext());
        AudioCancellation cancellation = new AudioCancellation();
        try (AudioProviderRuntime.OpenedAudio opened = runtime.open(uri, cancellation)) {
            FdTracePreferences.provider(getContext(), uri, null, true);
            String name = opened.getGrant().getSongId() + "."
                    + opened.getGrant().getSourceInfo().getFormat();
            long size = opened.getSession().length(cancellation);
            MatrixCursor cursor = new MatrixCursor(new String[]{OpenableColumns.DISPLAY_NAME,
                    OpenableColumns.SIZE}, 1);
            cursor.addRow(new Object[]{name, size});
            return cursor;
        } catch (Exception error) {
            throw safeInspectionFailure(error);
        }
    }

    /** Keep exception messages and original causes out of cross-app Binder errors. */
    static FileNotFoundException safeOpenFailure(Exception error) {
        return new FileNotFoundException(logFailure("Authorized audio open failed", error));
    }

    static IllegalStateException safeInspectionFailure(Exception error) {
        return new IllegalStateException(logFailure("Authorized audio inspection failed", error));
    }

    private static String logFailure(String operation, Exception error) {
        String category = error.getClass().getSimpleName();
        Throwable current = error;
        for (int depth = 0; current != null && depth < 5; depth++) {
            if (current instanceof HttpStatusException) {
                category += " HTTP " + ((HttpStatusException) current).getStatusCode();
                break;
            }
            current = current.getCause();
        }
        String message = operation + ": " + category;
        Log.w(TAG, message);
        local.salt.netease.diagnostics.PlaybackDiagnostics.record(null, null,
                local.salt.netease.diagnostics.PlaybackDiagnostics.Stage.AUDIO_RANGE_READ,
                local.salt.netease.diagnostics.PlaybackDiagnostics.Outcome.FAILED,
                0L, message, null);
        return message;
    }

    @Override
    public Bundle call(String method, String arg, Bundle extras) {
        HandoffCallerPolicy.requireHostOrModule(getContext());
        if (DecoderRegistry.METHOD.equals(method) && extras != null && arg == null) {
            long now = android.os.SystemClock.elapsedRealtime();
            long sent = extras.getLong("elapsed", -1L);
            if (sent < 0 || sent > now || now - sent > 3000L) return Bundle.EMPTY;
            if (extras.getString("proxy") != null) updateMemoryPressure(now);
            String id = DecoderRegistry.INSTANCE.observe(extras.getString("request"),
                    extras.getString("queue"), extras.getString("entry"), extras.getString("proxy"),
                    extras.getLong("seq"), extras.getBoolean("reset"));
            Bundle result = new Bundle();
            if (id != null && FdTracePreferences.requested(getContext())) result.putString("id", id);
            return result;
        }
        if (HostMetadataBridge.METHOD.equals(method)) {
            return HostMetadataBridge.read(extras);
        }
        return super.call(method, arg, extras);
    }

    @Override
    public String getType(Uri uri) {
        return "audio/*";
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) {
        throw new UnsupportedOperationException("Read-only provider");
    }

    @Override
    public int delete(Uri uri, String selection, String[] selectionArgs) {
        throw new UnsupportedOperationException("Read-only provider");
    }

    @Override
    public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) {
        throw new UnsupportedOperationException("Read-only provider");
    }

    private volatile long lastTrim = -60_000L;
    private volatile long checkedAt = -60_000L;

    private void updateMemoryPressure(long now) {
        if (now - checkedAt < 10_000L || now - lastTrim < 30_000L) return;
        android.app.ActivityManager manager = getContext().getSystemService(android.app.ActivityManager.class);
        if (manager == null) return;
        android.app.ActivityManager.MemoryInfo info = new android.app.ActivityManager.MemoryInfo();
        manager.getMemoryInfo(info);
        checkedAt = now;
        Runtime vm = Runtime.getRuntime();
        long free = vm.maxMemory() - vm.totalMemory() + vm.freeMemory();
        DecoderRegistry.INSTANCE.pressure(free < 8L * 1024 * 1024 ? AdaptiveBufferBudget.Pressure.CRITICAL
                : info.lowMemory || manager.isLowRamDevice() || free < 32L * 1024 * 1024
                ? AdaptiveBufferBudget.Pressure.LOW : AdaptiveBufferBudget.Pressure.NORMAL);
    }

    @Override public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        // UI_HIDDEN alone is normal when switching apps.
        if (level == android.content.ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN) return;
        lastTrim = android.os.SystemClock.elapsedRealtime();
        DecoderRegistry.INSTANCE.pressure(level >= android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL
                ? AdaptiveBufferBudget.Pressure.CRITICAL : AdaptiveBufferBudget.Pressure.LOW);
    }

    @Override public void onLowMemory() {
        lastTrim = android.os.SystemClock.elapsedRealtime();
        DecoderRegistry.INSTANCE.pressure(AdaptiveBufferBudget.Pressure.CRITICAL);
    }

    @Override
    public void shutdown() {
        DecoderRegistry.stage(null);
        if (runtime != null) {
            runtime.close();
        }
        super.shutdown();
    }
}
