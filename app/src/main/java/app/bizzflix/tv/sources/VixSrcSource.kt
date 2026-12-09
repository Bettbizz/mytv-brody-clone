package app.bizzflix.tv.sources

import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import java.util.concurrent.TimeUnit

/**
 * VixSrc (https://vixsrc.to) is a three-step direct resolver:
 *
 *   1. GET /api/movie/{tmdbId}            -> {"src": "/embed/{videoId}?token=...&expires=..."}
 *      GET /api/tv/{tmdbId}/{season}/{ep}
 *   2. GET {src}                          -> HTML with:
 *        window.streams = [{name, active, url}, ...]     (CDN servers)
 *        window.masterPlaylist = { params: {token, expires}, url }
 *   3. GET {stream.url}&token={token}&expires={expires} -> #EXTM3U master playlist
 *
 * The master playlist's child URLs carry their own tokens, so ExoPlayer can follow them
 * without extra headers beyond the Referer.
 */
class VixSrcSource : Source {

    override val name = "VixSrc"

    private val client = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    private val streamsRegex =
        Regex("""window\.streams\s*=\s*(\[.*?\])\s*;""", RegexOption.DOT_MATCHES_ALL)
    private val tokenRegex = Regex("""'token'\s*:\s*'([^']+)'""")
    private val expiresRegex = Regex("""'expires'\s*:\s*'([^']+)'""")

    override fun resolve(
        tmdbId: Int,
        isSeries: Boolean,
        season: Int?,
        episode: Int?,
        queryOverride: String?
    ): List<StreamUrl> {
        if (tmdbId <= 0) return emptyList()
        val apiPath = if (isSeries) {
            "tv/$tmdbId/${season ?: 1}/${episode ?: 1}"
        } else {
            "movie/$tmdbId"
        }

        val apiJson = get("https://vixsrc.to/api/$apiPath") ?: return emptyList()
        val src = runCatching {
            org.json.JSONObject(apiJson).optString("src")
        }.getOrNull()?.takeIf { it.startsWith("/") } ?: return emptyList()

        val embed = get("https://vixsrc.to$src") ?: return emptyList()

        val token = tokenRegex.find(embed)?.groupValues?.get(1)
        val expires = expiresRegex.find(embed)?.groupValues?.get(1)
        val querySuffix = if (token != null && expires != null) {
            "&token=$token&expires=$expires"
        } else {
            ""
        }

        val streams = runCatching {
            val raw = streamsRegex.find(embed)?.groupValues?.get(1) ?: return emptyList()
            JSONArray(raw)
        }.getOrNull() ?: return emptyList()

        val urls = LinkedHashSet<String>()
        // Active server first, then the others.
        val ordered = (0 until streams.length()).map { streams.getJSONObject(it) }
            .sortedByDescending { it.optBoolean("active", false) }
        for (entry in ordered) {
            val url = entry.optString("url").takeIf { it.startsWith("http") } ?: continue
            urls += if (url.contains("?")) url + querySuffix else url + "?" + querySuffix.trimStart('&')
        }

        return urls.map { url ->
            StreamUrl(
                url = url,
                sourceName = name,
                referer = "https://vixsrc.to/",
                origin = "https://vixsrc.to",
                userAgent = USER_AGENT,
                isDirect = true,
                mimeType = "application/x-mpegURL"
            )
        }
    }

    private fun get(url: String): String? = try {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .header("Referer", "https://vixsrc.to/")
            .header("Accept", "*/*")
            .header("Accept-Language", "en-US,en;q=0.9")
            .build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return null
            response.body?.string()
        }
    } catch (e: Exception) {
        null
    }

    companion object {
        const val USER_AGENT =
            "Mozilla/5.0 (Linux; Android 10; TV) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
    }
}
