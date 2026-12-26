package local.salt.netease.handoff;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.res.AssetFileDescriptor;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;

import java.io.IOException;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.LinkedHashMap;
import java.util.Collections;

import local.salt.netease.playback.QueueSnapshot;
import local.salt.netease.host.NativeSidebarPreferences;
import local.salt.netease.host.OutputProtectionPreferences;
import local.salt.netease.audio.FdTracePreferences;

/** In-memory, read-only queue manifests. URI grants are issued per host and request. */
public final class QueueManifestProvider extends ContentProvider {
    private static final int MAX_MANIFESTS = 4;
    private static final Map<String, String> MANIFESTS = Collections.synchronizedMap(
            new LinkedHashMap<String, String>(16, 0.75f, true));

    public static Uri put(QueueSnapshot snapshot) {
        try {
            synchronized (MANIFESTS) {
                MANIFESTS.put(snapshot.getRequestId(), QueueManifestCodec.write(snapshot));
                while (MANIFESTS.size() > MAX_MANIFESTS) {
                    String eldest = MANIFESTS.keySet().iterator().next();
                    MANIFESTS.remove(eldest);
                }
            }
            return Uri.parse("content://" + HandoffContract.MANIFEST_AUTHORITY + "/queue/"
                    + snapshot.getRequestId());
        } catch (Exception error) {
            throw new IllegalStateException("Unable to create queue manifest", error);
        }
    }

    public static void remove(String requestId) {
        MANIFESTS.remove(requestId);
    }

    public static local.salt.netease.playback.QueueSnapshot read(Uri uri)
            throws org.json.JSONException, local.salt.netease.playback.QueueSnapshot.PreparationException {
        String requestId = uri.getLastPathSegment();
        String value = requestId == null ? null : MANIFESTS.get(requestId);
        if (value == null) {
            throw new org.json.JSONException("Queue manifest is unavailable");
        }
        return QueueManifestCodec.read(value);
    }

    @Override
    public boolean onCreate() {
        return true;
    }

    @Override
    public Bundle call(String method, String arg, Bundle extras) {
        if (NativeSidebarPreferences.READ_METHOD.equals(method)) {
            HandoffCallerPolicy.requireHostOrModule(getContext());
            if (arg != null || extras != null) {
                throw new IllegalArgumentException("Unexpected native sidebar request arguments");
            }
            Bundle result = new Bundle();
            result.putBoolean(NativeSidebarPreferences.REQUESTED_KEY,
                    NativeSidebarPreferences.requested(getContext()));
            return result;
        }
        if (OutputProtectionPreferences.READ_METHOD.equals(method)) {
            HandoffCallerPolicy.requireHostOrModule(getContext());
            if (arg != null || extras != null) {
                throw new IllegalArgumentException("Unexpected output protection arguments");
            }
            Bundle result = new Bundle();
            result.putBoolean(OutputProtectionPreferences.REQUESTED_KEY,
                    OutputProtectionPreferences.requested(getContext()));
            return result;
        }
        if (FdTracePreferences.READ_METHOD.equals(method)) {
            HandoffCallerPolicy.requireHostOrModule(getContext());
            if (arg != null || extras != null) throw new IllegalArgumentException("Unexpected descriptor trace arguments");
            return FdTracePreferences.readConfig(getContext());
        }
        return super.call(method, arg, extras);
    }

    @Override
    public String getType(Uri uri) {
        return "application/json";
    }

    @Override
    public AssetFileDescriptor openAssetFile(Uri uri, String mode) {
        HandoffCallerPolicy.requireHostOrModule(getContext());
        if (!"r".equals(mode)) {
            throw new UnsupportedOperationException("Read-only manifest");
        }
        String requestId = uri.getLastPathSegment();
        String json = requestId == null ? null : MANIFESTS.get(requestId);
        if (json == null) {
            throw new IllegalArgumentException("Queue manifest is unavailable");
        }
        try {
            byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
            return new AssetFileDescriptor(openPipeHelper(uri, "application/json", null, bytes,
                    (output, ignoredUri, ignoredMime, ignoredOptions, data) -> {
                        try (FileOutputStream stream = new FileOutputStream(output.getFileDescriptor())) {
                            stream.write(data);
                        } catch (IOException error) {
                            throw new IllegalStateException("Unable to write queue manifest pipe", error);
                        }
                    }), 0, bytes.length);
        } catch (IOException error) {
            throw new IllegalStateException("Unable to stream queue manifest", error);
        }
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection, String[] selectionArgs,
                        String sortOrder) {
        throw new UnsupportedOperationException("Manifest is opened as a file");
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) {
        throw new UnsupportedOperationException("Read-only manifest");
    }

    @Override
    public int delete(Uri uri, String selection, String[] selectionArgs) {
        HandoffCallerPolicy.requireHostOrModule(getContext());
        String requestId = uri.getLastPathSegment();
        if (requestId != null) {
            MANIFESTS.remove(requestId);
            return 1;
        }
        return 0;
    }

    @Override
    public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) {
        throw new UnsupportedOperationException("Read-only manifest");
    }
}
