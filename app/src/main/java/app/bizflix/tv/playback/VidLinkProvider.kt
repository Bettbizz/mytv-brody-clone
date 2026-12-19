package app.bizflix.tv.playback

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/**
 * VidLink, resolved natively (no WebView):
 *
 *  1. GET https://enc-dec.app/api/enc-vidlink?text={tmdbId}          -> {"status":200,"result":"<enc>"}
 *  2. GET https://vidlink.pro/api/b/movie/{enc}
 *     GET https://vidlink.pro/api/b/tv/{enc}/{season}/{episode}      -> {"stream":{"qualities":{...}}}
 *
 * Qualities are `{"360":{"type":"mp4","url":"...","headers":{...}}}`. Some entries point at an
 * HTML landing page instead of a video file; those are dropped here and the player still probes
 * every candidate before playing.
 */
class VidLinkProvider(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .followRedirects(true)
        .build(),
    private val encBase: String = "https://enc-dec.app",
    private val apiBase: String = "https://vidlink.pro"
) : PlaybackProvider {
    override val id = "vidlink"
    override val displayName = "VidLink"
    override val native = true
    override val timeoutMs = 8_000L

    private val htmlLike = Regex("""\.html?(?:[/?#]|$)""", RegexOption.IGNORE_CASE)

    override suspend fun resolve(request: ResolveRequest): List<StreamCandidate> = withContext(Dispatchers.IO) {
        if (request.queryOverride != null || request.tmdbId <= 0) return@withContext emptyList()
        val enc = encId(request.tmdbId) ?: return@withContext emptyList()
        val encoded = URLEncoder.encode(enc, "UTF-8")
        val path = if (request.isSeries) {
            "$apiBase/api/b/tv/$encoded/${request.season.coerceAtLeast(1)}/${request.episode.coerceAtLeast(1)}"
        } else {
            "$apiBase/api/b/movie/$encoded"
        }
        val body = try {
            val req = okhttp3.Request.Builder().url(path)
                .header("User-Agent", UA)
                .header("Origin", apiBase)
                .header("Referer", "$apiBase/")
                .header("Accept", "application/json")
                .get()
                .build()
            client.newCall(req).execute().use { r ->
                if (!r.isSuccessful) return@use null
                r.body?.string()
            }
        } catch (_: Exception) {
            null
        } ?: return@withContext emptyList()
        parse(body)
    }

    private fun encId(tmdbId: Int): String? = try {
        val req = okhttp3.Request.Builder().url("$encBase/api/enc-vidlink?text=$tmdbId")
            .header("User-Agent", UA)
            .get()
            .build()
        client.newCall(req).execute().use { r ->
            if (!r.isSuccessful) return@use null
            val o = JSONObject(r.body?.string().orEmpty())
            if (o.optInt("status", 0) == 200) o.optString("result").takeIf { it.isNotEmpty() } else null
        }
    } catch (_: Exception) {
        null
    }

    private fun parse(body: String): List<StreamCandidate> {
        val root = runCatching { JSONObject(body) }.getOrNull() ?: return emptyList()
        val stream = root.optJSONObject("stream") ?: return emptyList()
        val qualities = stream.optJSONObject("qualities") ?: return emptyList()
        val subtitles = parseCaptions(stream)
        val out = ArrayList<Pair<Int, StreamCandidate>>()
        for (key in qualities.keys()) {
            val q = qualities.optJSONObject(key) ?: continue
            val url = q.optString("url")
            if (!url.startsWith("http")) continue
            // Some qualities point at an HTML landing page, not a video file.
            if (htmlLike.containsMatchIn(url)) continue
            val headers = q.optJSONObject("headers")
            val hdr = headers?.let { h -> h.keys().asSequence().associateWith { h.optString(it) } }.orEmpty()
            fun header(name: String): String? =
                hdr.entries.firstOrNull { it.key.equals(name, ignoreCase = true) }?.value?.takeIf { it.isNotBlank() }
            val height = key.filter { it.isDigit() }.toIntOrNull()
                ?: q.optString("height").filter { it.isDigit() }.toIntOrNull() ?: 0
            val mime = when {
                url.contains(".m3u8", true) -> "application/x-mpegURL"
                q.optString("type").equals("hls", true) -> "application/x-mpegURL"
                else -> "video/mp4"
            }
            out += height to StreamCandidate(
                url = url,
                source = displayName,
                mime = mime,
                referer = header("Referer") ?: "$apiBase/",
                origin = header("Origin") ?: apiBase,
                userAgent = header("User-Agent") ?: UA,
                cookie = header("Cookie"),
                isDirect = true,
                quality = if (height > 0) "${height}p" else key,
                subtitles = subtitles
            )
        }
        return out.sortedByDescending { it.first }.map { it.second }.distinctBy { it.url }.take(4)
    }

    private fun parseCaptions(stream: JSONObject): List<Subtitle> {
        val arr = stream.optJSONArray("captions") ?: return emptyList()
        val out = ArrayList<Subtitle>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val url = o.optString("url").ifEmpty { o.optString("src") }
            if (!url.startsWith("http")) continue
            val lang = o.optString("lang").ifEmpty { o.optString("language").ifEmpty { o.optString("srclang") } }
            val label = o.optString("label").ifEmpty { o.optString("name").ifEmpty { lang } }
            out.add(Subtitle(lang, label, url))
        }
        return out
    }

    companion object {
        const val UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
    }
}
