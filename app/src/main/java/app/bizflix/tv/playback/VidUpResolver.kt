package app.bizflix.tv.playback

import app.bizflix.tv.data.Library
import app.bizflix.tv.sources.StreamUrl
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * Optional external VidUp resolver. The server runs VidUp's protected player in a real browser
 * and returns the final HLS URL, so the TV skips the ~60 s on-device WebView VM. If no URL is
 * configured, or the server is down, PlayerActivity falls back to the existing WebView path.
 */
object VidUpResolver {
    private val client = OkHttpClient.Builder()
        .connectTimeout(4, TimeUnit.SECONDS)
        .readTimeout(22, TimeUnit.SECONDS)
        .callTimeout(24, TimeUnit.SECONDS)
        .build()

    fun configured(): Boolean = Library.Settings.vidupResolverUrl.isNotBlank()

    @Volatile private var lastKey: String? = null
    @Volatile private var lastStream: StreamUrl? = null

    private fun key(request: ResolveRequest): String =
        if (request.isSeries) "tv:${request.tmdbId}:${request.season}:${request.episode}"
        else "movie:${request.tmdbId}"

    /** Result already fetched by Home/Details prewarm in this app process (no network). */
    fun cached(request: ResolveRequest): StreamUrl? {
        val s = lastStream ?: return null
        return if (key(request) == lastKey) s else null
    }

    /**
     * Ask the server to resolve a title in the background so pressing Play later finds it cached.
     * Used when opening a details page and for Continue Watching items.
     */
    fun prewarm(tmdbId: Int, isSeries: Boolean, season: Int = 1, episode: Int = 1) {
        if (!configured() || tmdbId <= 0) return
        kotlinx.coroutines.CoroutineScope(Dispatchers.IO).launch {
            runCatching { resolve(ResolveRequest(tmdbId, isSeries = isSeries, season = season, episode = episode)) }
        }
    }

    suspend fun resolve(request: ResolveRequest): StreamUrl? = withContext(Dispatchers.IO) {
        cached(request)?.let { return@withContext it }
        val base = Library.Settings.vidupResolverUrl.trim().trimEnd('/')
        if (base.isEmpty() || request.tmdbId <= 0) return@withContext null
        val url = if (request.isSeries) {
            "$base/resolve?type=tv&id=${request.tmdbId}&season=${request.season.coerceAtLeast(1)}&episode=${request.episode.coerceAtLeast(1)}"
        } else {
            "$base/resolve?type=movie&id=${request.tmdbId}"
        }
        val body = runCatching {
            val req = Request.Builder().url(url).header("Accept", "application/json").get().build()
            client.newCall(req).execute().use { r ->
                if (!r.isSuccessful) null else r.body?.string()
            }
        }.getOrNull() ?: return@withContext null
        val o = runCatching { JSONObject(body) }.getOrNull() ?: return@withContext null
        if (!o.optBoolean("ok", false)) return@withContext null
        val stream = o.optString("url")
        if (stream.isBlank()) return@withContext null
        StreamUrl(
            url = stream,
            sourceName = "VidUp",
            referer = o.optString("referer").ifBlank { "https://vidup.to/" },
            origin = o.optString("origin").ifBlank { "https://vidup.to" },
            userAgent = o.optString("userAgent").ifBlank { null },
            cookie = o.optString("cookie").ifBlank { null },
            isDirect = true,
            mimeType = o.optString("mime").ifBlank { "application/x-mpegURL" }
        ).also {
            lastKey = key(request)
            lastStream = it
        }
    }
}