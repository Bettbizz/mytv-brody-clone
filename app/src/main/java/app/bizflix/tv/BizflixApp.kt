package app.bizflix.tv

import android.app.Application
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.disk.DiskCache
import coil.memory.MemoryCache
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

/**
 * Shared Coil pipeline: a larger memory cache, a persistent disk cache and no crossfade.
 * Brody's TV feels light because posters are already decoded when a row scrolls in; this
 * gives us the same effect instead of decoding each tile the moment it appears.
 */
class BizflixApp : Application(), ImageLoaderFactory {

    override fun onCreate() {
        super.onCreate()
        // TMDB cache on the app's persistent files dir (java.io.tmpdir is not reliable on TV).
        runCatching { app.bizflix.tv.tmdb.TmdbApi.init(this) }
        // Create the global Compose state (ChannelFilter.version) on the main thread at process start.
        // LiveTvRepository.warmUp() parses a playlist on a background thread, and if that thread touched
        // ChannelFilter first the state was born in another snapshot - the Live TV screen then crashed
        // with "Reading a state that was created after the snapshot was taken".
        runCatching { app.bizflix.tv.data.ChannelFilter.version }
    }

    override fun newImageLoader(): ImageLoader =
        ImageLoader.Builder(this)
            .memoryCache {
                MemoryCache.Builder(this)
                    .maxSizePercent(0.15)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(cacheDir.resolve("image_cache"))
                    .maxSizeBytes(64L * 1024 * 1024)
                    .build()
            }
            .crossfade(false)
            .allowHardware(true)
            .respectCacheHeaders(false)
            .okHttpClient {
                OkHttpClient.Builder()
                    .connectTimeout(10, TimeUnit.SECONDS)
                    .readTimeout(15, TimeUnit.SECONDS)
                    .build()
            }
            .build()
}
