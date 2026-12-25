package local.salt.netease.audio;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import local.salt.netease.metadata.HostMetadataBridge;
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
                ParcelFileDescriptor result = ParcelFileDescriptor.open(opened.getCompleteFile(),
                        ParcelFileDescriptor.MODE_READ_ONLY);
                opened.close();
                return result;
            }
            StorageManager storage = (StorageManager) getContext().getSystemService(
                    android.content.Context.STORAGE_SERVICE);
            if (storage == null) {
                throw new IOException("StorageManager is unavailable");
            }
            ParcelFileDescriptor result = storage.openProxyFileDescriptor(
                    ParcelFileDescriptor.MODE_READ_ONLY,
                    new AuthorizedProxyFileDescriptorCallback(opened.getSession()),
                    runtime.getCallbackHandler());
            Log.i(TAG, "Authorized audio proxy opened");
            return result;
        } catch (Exception error) {
            cancellation.cancel();
            if (opened != null) {
                try {
                    opened.close();
                } catch (IOException ignored) {
                }
            }
            Log.w(TAG, "Authorized audio open failed: " + error.getClass().getSimpleName());
            String message = error.getMessage();
            FileNotFoundException result = new FileNotFoundException(message);
            result.initCause(error);
            throw result;
        }
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection, String[] selectionArgs,
                        String sortOrder) {
        HandoffCallerPolicy.requireHostOrModule(getContext());
        AudioCancellation cancellation = new AudioCancellation();
        try (AudioProviderRuntime.OpenedAudio opened = runtime.open(uri, cancellation)) {
            String name = opened.getGrant().getSongId() + "."
                    + opened.getGrant().getSourceInfo().getFormat();
            long size = opened.getSession().length(cancellation);
            MatrixCursor cursor = new MatrixCursor(new String[]{OpenableColumns.DISPLAY_NAME,
                    OpenableColumns.SIZE}, 1);
            cursor.addRow(new Object[]{name, size});
            return cursor;
        } catch (Exception error) {
            Log.w(TAG, "Authorized audio inspection failed: "
                    + error.getClass().getSimpleName());
            throw new IllegalStateException("Cannot inspect authorized audio", error);
        }
    }

    @Override
    public Bundle call(String method, String arg, Bundle extras) {
        HandoffCallerPolicy.requireHostOrModule(getContext());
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

    @Override
    public void shutdown() {
        if (runtime != null) {
            runtime.close();
        }
        super.shutdown();
    }
}
