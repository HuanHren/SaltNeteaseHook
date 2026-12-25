package local.salt.netease.audio;

import android.app.usage.StorageStatsManager;
import android.content.Context;
import android.os.Build;
import android.os.Process;
import android.os.storage.StorageManager;

/** Android's package cache accounting, independent of the bridge's managed audio files. */
final class AppCacheStats {
    private AppCacheStats() {}

    interface Reader {
        long query() throws Exception;
    }

    static long read(Reader reader) {
        try {
            long bytes = reader.query();
            return bytes >= 0L ? bytes : -1L;
        } catch (Exception unavailable) {
            // An unavailable service/volume or permission restriction is not an empty cache.
            return -1L;
        }
    }

    static long query(Context context) {
        if (Build.VERSION.SDK_INT < 26) return -1L;
        return read(() -> Api26.query(context));
    }

    private static final class Api26 {
        static long query(Context context) throws Exception {
            StorageManager storage = context.getSystemService(StorageManager.class);
            StorageStatsManager stats = context.getSystemService(StorageStatsManager.class);
            if (storage == null || stats == null) return -1L;
            // Own package only, on the actual data/cache volume (not a hard-coded default UUID).
            // The Android API needs no PACKAGE_USAGE_STATS permission for one's own package.
            return stats.queryStatsForPackage(storage.getUuidForPath(context.getCacheDir()),
                    context.getPackageName(), Process.myUserHandle()).getCacheBytes();
        }
    }
}
