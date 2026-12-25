package local.salt.netease.audio;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.Environment;
import java.io.File;
import java.io.IOException;

/** Persists a safe enum choice, and resolves an actual directory only from Android APIs. */
final class CacheStorageSettings {
    private static final String PREFS = "bridge_cache_location";
    private static final String KEY = "location";
    private final Context context;
    private final SharedPreferences settings;

    CacheStorageSettings(Context context) {
        this.context = context;
        this.settings = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    ManagedCacheDirectory.Location selected() {
        try {
            return ManagedCacheDirectory.Location.valueOf(settings.getString(KEY, "INTERNAL"));
        } catch (IllegalArgumentException | NullPointerException ignored) {
            return ManagedCacheDirectory.Location.INTERNAL;
        }
    }

    File internalRoot() { return context.getCacheDir(); }

    /** On older shared storage or legacy mode, do not persist account-bound audio externally. */
    File externalRoot() {
        if (Build.VERSION.SDK_INT < 29 || Environment.isExternalStorageLegacy()) return null;
        try {
            File root = context.getExternalCacheDir();
            return root != null && Environment.MEDIA_MOUNTED.equals(Environment.getExternalStorageState(root))
                    ? root : null;
        } catch (RuntimeException unavailable) {
            return null;
        }
    }

    ManagedCacheDirectory.Selection resolve() throws IOException {
        return ManagedCacheDirectory.resolve(internalRoot(), externalRoot(), selected());
    }

    synchronized void select(ManagedCacheDirectory.Location location) throws IOException {
        if (location == null) throw new CacheManagementException("未知缓存位置");
        ManagedCacheDirectory.checkedDirectory(location == ManagedCacheDirectory.Location.INTERNAL
                ? internalRoot() : externalRoot(), true);
        if (!settings.edit().putString(KEY, location.name()).commit()) {
            throw new CacheManagementException("缓存位置设置保存失败");
        }
    }
}
