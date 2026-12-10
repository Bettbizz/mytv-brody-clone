package app.bizflix.tv.player

import android.content.Context
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import java.io.File

/**
 * Persistent on-disk cache for movie/series playback.
 *
 * A 5-minute read-ahead is capped to ~180 MB in memory (see PlayerActivity's load control), so
 * the TV never has to hold the whole window in RAM. Downloaded segments are also kept on disk
 * (LRU, 2 GB) which makes rewinds and resume-after-restart instant instead of re-downloading.
 * Live channels are not cached.
 */
object MediaCache {

    private const val MAX_BYTES = 2L * 1024 * 1024 * 1024 // 2 GB

    @Volatile
    private var cache: SimpleCache? = null

    fun get(context: Context): SimpleCache {
        cache?.let { return it }
        synchronized(this) {
            cache?.let { return it }
            val dir = File(context.cacheDir, "media_cache")
            val created = SimpleCache(
                dir,
                LeastRecentlyUsedCacheEvictor(MAX_BYTES),
                StandaloneDatabaseProvider(context)
            )
            cache = created
            return created
        }
    }

    fun sizeBytes(context: Context): Long =
        runCatching { get(context).cacheSpace }.getOrDefault(0L)

    fun clear(context: Context): Boolean = runCatching {
        val c = get(context)
        c.keys.toList().forEach { key -> runCatching { c.removeResource(key) } }
        true
    }.getOrDefault(false)

    fun formatSize(bytes: Long): String {
        if (bytes <= 0) return "0 MB"
        val mb = bytes / (1024.0 * 1024.0)
        return if (mb >= 1024) "%.1f GB".format(mb / 1024.0) else "%.0f MB".format(mb)
    }
}
