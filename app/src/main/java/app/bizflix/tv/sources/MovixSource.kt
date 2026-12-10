package app.bizflix.tv.sources

import android.util.Log
import okhttp3.OkHttpClient
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * Resolver for the same metadata API Brody's TV uses (`api.movix.dog`).
 *
 * Two families of answers are useful:
 *
 *  - **FStream players** (`/api/fstream/movie/{id}`). These are old-style file hosts. Vidzy
 *    puts the finished HLS playlist in its embed HTML, so it can be read with a plain HTTP
 *    request; no browser, no JavaScript engine, no ads. This is the fast path and works even
 *    on old Android WebViews.
 *  - **Link pages** (`/api/links/{type}/{id}`). Newer hosts that wrap the stream in iframes
 *    and need the hidden WebView. Kept as the fallback.
 *
 * Series have no FStream support upstream, so they still use the link pages.
 */
class MovixSource : Source {

    override val name = "Movix"

    private val client = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    override fun resolve(
        tmdbId: Int,
        isSeries: Boolean,
        season: Int?,
        episode: Int?,
        queryOverride: String?
    ): List<StreamUrl> {
        if (tmdbId <= 0 || queryOverride != null) return emptyList()

        val direct = if (isSeries) resolveSeriesVidara(tmdbId, season ?: 1, episode ?: 1) else directVidzy(tmdbId)
        // When Vidzy already has the movie, skip the slower page list: the direct playlist is
        // probed before playback, so a bad link costs one request, not a five-second wait.
        val pages = if (direct.isNotEmpty()) emptyList()
        else linkPages(tmdbId, isSeries, season, episode)
        if (direct.isEmpty() && pages.isEmpty()) return emptyList()
        Log.i("MovixSource", "tmdb=$tmdbId direct=${direct.size} pages=${pages.size}")
        return direct + pages
    }

    /**
     * For series, resolve Vidara links directly via its stream API (no WebView needed).
     * Vidara embed pages are modern JS and do not boot in the TV's Chromium 91, but its
     * /api/stream endpoint returns the signed HLS URL with a plain POST containing the
     * episode's filecode.
     */
    private fun resolveSeriesVidara(tmdbId: Int, season: Int, episode: Int): List<StreamUrl> {
        val endpoint = "https://api.movix.dog/api/links/tv/$tmdbId?season=$season&episode=$episode"
        val body = runCatching { get(endpoint) }.getOrNull() ?: return emptyList()
        val root = runCatching { JSONObject(body) }.getOrNull() ?: return emptyList()
        if (!root.optBoolean("success", false)) return emptyList()

        val rows = root.optJSONArray("data") ?: return emptyList()
        val links = mutableListOf<String>()
        for (i in 0 until rows.length()) {
            val row = rows.optJSONObject(i) ?: continue
            val items = row.optJSONArray("links") ?: continue
            for (j in 0 until items.length()) {
                val item = items.opt(j)
                val link = when (item) {
                    is String -> item
                    is JSONObject -> item.optString("url")
                    else -> continue
                }
                if (link.contains("vidara.to/e/")) links += link
            }
        }

        return links.distinct().mapNotNull { link ->
            val code = Regex("/e/([A-Za-z0-9]+)").find(link)?.groupValues?.get(1) ?: return@mapNotNull null
            val hls = resolveVidaraApi(code, link)
            if (hls.isNotBlank()) {
                listOf<StreamUrl>(
                    StreamUrl(
                        url = hls,
                        sourceName = name,
                        referer = "https://vidara.to/",
                        origin = "https://vidara.to",
                        userAgent = UA,
                        isDirect = true,
                        mimeType = "application/x-mpegURL"
                    )
                )
            } else {
                null
            }
        }.flatten()
    }

    private fun resolveVidaraApi(code: String, referer: String): String {
        val jsonBody = "{\"filecode\":\"$code\",\"device\":\"desktop\",\"codecs\":[\"av1\",\"h265\"]}"
        val request = Request.Builder()
            .url("https://vidara.to/api/stream")
            .header("User-Agent", UA)
            .header("Referer", referer)
            .header("Origin", "https://vidara.to")
            .header("Content-Type", "application/json")
            .post(jsonBody.toRequestBody("application/json".toMediaType()))
            .build()
        return runCatching {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@runCatching ""
                val json = JSONObject(response.body?.string().orEmpty())
                json.optString("streaming_url")
            }
        }.getOrDefault("")
    }

    /**
     * Reads the Vidzy playlists for a movie. Vidzy's embed page contains the signed m3u8 URL
     * in its HTML, so the whole resolution is two requests and does not depend on the WebView
     * engine at all.
     */
    private fun directVidzy(tmdbId: Int): List<StreamUrl> {
        val body = runCatching { get("https://api.movix.dog/api/fstream/movie/$tmdbId") }.getOrNull()
            ?: return emptyList()
        val root = runCatching { JSONObject(body) }.getOrNull() ?: return emptyList()
        val players = root.optJSONObject("players") ?: return emptyList()

        // "Default" usually carries the multi-audio release; VFQ/VFF are language variants.
        val groups = listOf("Default", "VFQ", "VFF", "VOSTFR")
        val embeds = linkedSetOf<String>()
        for (group in groups) {
            val arr = players.optJSONArray(group) ?: continue
            for (i in 0 until arr.length()) {
                val item = arr.optJSONObject(i) ?: continue
                val player = item.optString("player")
                val url = item.optString("url")
                if (url.startsWith("http") && player.equals("Vidzy", ignoreCase = true)) {
                    embeds += url
                }
            }
        }
        if (embeds.isEmpty()) return emptyList()

        // Stop at the first embed page that yields a playlist; fetching all of them adds
        // several seconds for no benefit.
        for (embed in embeds) {
            val list = vidzyPlaylists(embed)
            if (list.isNotEmpty()) return list
        }
        return emptyList()
    }

    private fun vidzyPlaylists(embed: String): List<StreamUrl> {
        val html = runCatching { get(embed, referer = "https://vidzy.org/") }.getOrNull()
            ?: return emptyList()
        val found = LINK.findAll(html).map { it.value.replace("\\/", "/").replace("&amp;", "&") }
            .filter { it.contains("m3u8") }.toList()
        // The page also carries a decoy "troll" playlist; real streams are served by vidzy.
        val real = found.filter { !it.contains("/troll/") }
            .sortedByDescending { it.contains("vidzy") }
            .distinct()
        return real.map { url ->
            StreamUrl(
                url = url,
                sourceName = name,
                referer = "https://vidzy.org/",
                origin = "https://vidzy.org",
                userAgent = UA,
                isDirect = true,
                mimeType = "application/x-mpegURL"
            )
        }
    }

    /** The newer embed pages: each needs the hidden WebView, so they are only fallbacks. */
    private fun linkPages(tmdbId: Int, isSeries: Boolean, season: Int?, episode: Int?): List<StreamUrl> {
        val endpoint = if (isSeries) {
            "https://api.movix.dog/api/links/tv/$tmdbId?season=${season ?: 1}&episode=${episode ?: 1}"
        } else {
            "https://api.movix.dog/api/links/movie/$tmdbId"
        }

        val body = runCatching { get(endpoint) }.getOrNull() ?: return emptyList()
        val root = runCatching { JSONObject(body) }.getOrNull() ?: return emptyList()
        if (!root.optBoolean("success", false)) return emptyList()

        val links = mutableListOf<Pair<String, String>>()
        val rows: JSONArray? = when (val data = root.opt("data")) {
            is JSONArray -> data
            is JSONObject -> JSONArray().put(data)
            else -> null
        }
        if (rows == null) return emptyList()

        for (i in 0 until rows.length()) {
            val row = rows.optJSONObject(i) ?: continue
            val items = row.optJSONArray("links") ?: continue
            for (j in 0 until items.length()) {
                val added: String
                val url: String
                when (val item = items.opt(j)) {
                    is String -> {
                        url = item
                        added = ""
                    }
                    is JSONObject -> {
                        url = item.optString("url")
                        added = item.optString("added_at")
                    }
                    else -> continue
                }
                if (url.startsWith("http")) links += url to added
            }
        }
        if (links.isEmpty()) return emptyList()

        // The API lists players oldest-first; recently added hosts are the ones that still
        // work, so they are tried first.
        return links.distinctBy { it.first }
            .sortedByDescending { it.second }
            .map { (link, _) ->
                val referer = runCatching { "https://${java.net.URI(link).host}/" }.getOrNull()
                StreamUrl(
                    url = link,
                    sourceName = name,
                    referer = referer,
                    origin = referer?.trimEnd('/'),
                    userAgent = UA,
                    isDirect = false
                )
            }
    }

    private fun get(url: String, referer: String? = null): String {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", UA)
            .header("Accept", "application/json, text/html, */*")
            .apply { referer?.let { header("Referer", it) } }
            .get()
            .build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return ""
            return response.body?.string().orEmpty()
        }
    }

    companion object {
        const val UA =
            "Mozilla/5.0 (Linux; Android 9; TV) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/91.0.4472.114 Safari/537.36"

        private val LINK = Regex("""https?://[^"'\s<>\\]+?\.m3u8[^"'\s<>\\]*""")
    }
}
