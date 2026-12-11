package app.bizflix.tv.sources

import android.content.Context
import android.util.Log
import androidx.media3.common.C
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.cache.CacheDataSink
import androidx.media3.datasource.cache.CacheDataSource
import app.bizflix.tv.player.MediaCache
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.net.HttpURLConnection
import java.net.URL

/**
 * SportsGo halves are single large MP4s whose `moov` index sits at the end of the file. On a slow
 * CDN ExoPlayer spends 20-45s range-fetching that index before it can start. Warm the tail (and
 * a little of the head) into the same MediaCache while the viewer browses Rewatch, so tapping a
 * fixture starts in seconds.
 *
 * One prefetch at a time: focus moves cancel the previous job instead of competing for bandwidth.
 */
object ReplayPrefetcher {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var current: Job? = null
    private var currentUrl: String? = null
    private const val TAIL_BYTES = 4L * 1024 * 1024
    private const val HEAD_BYTES = 1L * 1024 * 1024

    fun prefetch(context: Context, fixtureUrl: String) {
        if (fixtureUrl.isBlank()) return
        if (fixtureUrl == currentUrl && current?.isActive == true) return
        current?.cancel()
        currentUrl = fixtureUrl
        val app = context.applicationContext
        current = scope.launch {
            // Let focus settle; don't download for cards the viewer is just skimming past.
            delay(600)
            val halves = runCatching { SportsGoApi.resolveHalves(fixtureUrl) }.getOrDefault(emptyList())
            val half = halves.firstOrNull() ?: return@launch
            val startedAt = android.os.SystemClock.elapsedRealtime()
            warm(app, half.mp4)
            Log.i("ReplayPrefetch", "warmed ${half.mp4.substringAfterLast('/')} in ${android.os.SystemClock.elapsedRealtime() - startedAt}ms")
        }
    }

    private suspend fun warm(context: Context, url: String) {
        val headers = mapOf(
            "User-Agent" to SportsGoApi.UA,
            "Referer" to SportsGoApi.PLAY_REFERER
        )
        val size = headSize(url, headers) ?: return
        val cache = runCatching { MediaCache.get(context) }.getOrNull() ?: return
        val upstream = DefaultHttpDataSource.Factory()
            .setDefaultRequestProperties(headers)
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(8_000)
            .setReadTimeoutMs(20_000)
        val factory = CacheDataSource.Factory()
            .setCache(cache)
            .setUpstreamDataSourceFactory(upstream)
            .setCacheWriteDataSinkFactory(CacheDataSink.Factory().setCache(cache))
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)

        val tailStart = (size - TAIL_BYTES).coerceAtLeast(0)
        readRange(factory, url, tailStart, size - tailStart)
        readRange(factory, url, 0, minOf(size, HEAD_BYTES))
    }

    private fun readRange(factory: CacheDataSource.Factory, url: String, position: Long, length: Long) {
        if (length <= 0) return
        val source = factory.createDataSource()
        try {
            val spec = DataSpec.Builder()
                .setUri(url)
                .setPosition(position)
                .setLength(length)
                .build()
            source.open(spec)
            val buffer = ByteArray(64 * 1024)
            while (source.read(buffer, 0, buffer.size) != C.RESULT_END_OF_INPUT) {
                // Reading through CacheDataSource writes the spans into the cache.
            }
        } catch (_: Throwable) {
            // Best-effort: the player will fetch whatever is still missing.
        } finally {
            runCatching { source.close() }
        }
    }

    private fun headSize(url: String, headers: Map<String, String>): Long? {
        var connection: HttpURLConnection? = null
        return try {
            connection = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "HEAD"
                connectTimeout = 8_000
                readTimeout = 10_000
                instanceFollowRedirects = true
                headers.forEach { (k, v) -> setRequestProperty(k, v) }
            }
            if (connection.responseCode in 200..299) {
                connection.getHeaderField("Content-Length")?.toLongOrNull()
            } else null
        } catch (_: Throwable) {
            null
        } finally {
            runCatching { connection?.disconnect() }
        }
    }
}
