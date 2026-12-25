package local.salt.netease.audio

import android.content.Context
import coil3.SingletonImageLoader
import coil3.disk.DiskCache

/** Uses the same cache as AsyncImage. Never delete the live Coil directory by hand. */
internal object CoverDiskCache {
    fun cache(context: Context): DiskCache? = SingletonImageLoader.get(context).diskCache

    fun bytes(cache: DiskCache?): Long = AppCacheStats.read { cache?.size ?: -1L }

    fun clear(cache: DiskCache?) {
        if (cache == null) throw CacheManagementException("封面图片磁盘缓存暂不可用")
        // Coil evicts under its own lock. Open snapshots/editors are removed after release.
        cache.clear()
    }
}
