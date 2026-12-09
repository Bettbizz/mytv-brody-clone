package app.bizzflix.tv.sources

import android.util.Base64
import android.util.Log
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.net.URL
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Vidly (https://vidly.pro) is a Next.js player with two source modes:
 *
 *  - **TV pages** embed the episode's real HLS playlist directly in the HTML.
 *  - **Movie pages** embed a `v1.<base64>` *sealed* payload that the app decrypts into a
 *    provider list + stream list. The payload is XOR-encrypted with a key/PRNG that lives in
 *    the page bundle; [decryptSealed] reproduces it.
 *
 * A single movie can be hosted by up to nine providers ("Edge", "Prism", "Zephyr", ...).
 * Edge is sometimes only a storyboard (PNG sprite) playlist, so after decrypting the default
 * payload this resolver also asks `/api/sources` for a few other providers and returns every
 * real stream, best hosts first.
 *
 * Playlists require `Referer: https://vidly.pro/`; PlayerActivity sends it on every request.
 */
class VidlySource : Source {

    override val name = "Vidly"

    private val client = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    private val absoluteM3u8 = Regex("""https?://[^"'\s\\<>]+\.m3u8[^"'\s\\<>]*""")
    private val relativeM3u8 = Regex("""["'](/[^"']+\.m3u8[^"']*)["']""")

    /** Providers in the order we prefer to fetch them (after the page's default provider). */
    private val providerOrder = listOf(
        "zephyr", "flux", "prism", "nimbus", "ember", "orbit", "citadel", "comet", "singularity"
    )

    override fun resolve(
        tmdbId: Int,
        isSeries: Boolean,
        season: Int?,
        episode: Int?,
        queryOverride: String?
    ): List<StreamUrl> {
        if (tmdbId <= 0) return emptyList()

        val page = if (isSeries) {
            "https://vidly.pro/tv/$tmdbId/${season ?: 1}/${episode ?: 1}"
        } else {
            "https://vidly.pro/movie/$tmdbId"
        }
        Log.i("VidlySource", "resolve start: tmdbId=$tmdbId, isSeries=$isSeries, page=$page")
        // The page must be requested as a browser document or no token is issued.
        val html = get(page, "text/html,application/xhtml+xml") ?: return emptyList()
        Log.i("VidlySource", "page fetch done, size=${html.length}")
        val flat = html.replace("\\/", "/").replace("\\\"", "\"")

        val found = LinkedHashMap<String, RawStream>()

        val sealed = Regex("\"sealed\":\"(v1\\.[^\"]+)\"").find(flat)?.groupValues?.get(1)
        Log.i("VidlySource", "sealed=${sealed != null}, length=${sealed?.length}")
        if (sealed != null) {
            val token = Regex("\"token\":\"([^\"]+)\"").find(flat)?.groupValues?.get(1)
            Log.i("VidlySource", "token=${token != null}, length=${token?.length}")
            val defaultPayload = decryptSealed(sealed)
            Log.i("VidlySource", "decryptSealed done, payload=${defaultPayload != null}")
            collect(defaultPayload, found)
            Log.i("VidlySource", "collect default done, found=${found.size}")

            if (token != null) {
                val defaultId = defaultPayload?.optJSONObject("provider")?.optString("id")
                val providers = orderedProviders(defaultPayload, defaultId)
                Log.i("VidlySource", "providers to query: $providers")
                if (providers.isNotEmpty()) {
                    val kind = if (isSeries) "tv" else "movie"
                    val tasks = providers.take(EXTRA_PROVIDERS).map { providerId ->
                        Callable {
                            val q = buildString {
                                append("https://vidly.pro/api/sources?kind=")
                                append(kind)
                                append("&provider=").append(providerId)
                                append("&t=").append(token)
                                append("&tmdb=").append(tmdbId)
                                if (isSeries) {
                                    append("&s=").append(season ?: 1)
                                    append("&e=").append(episode ?: 1)
                                }
                            }
                            Log.i("VidlySource", "API call for provider=$providerId")
                            val resp = get(q, "*/*")
                            Log.i("VidlySource", "API response for $providerId: len=${resp?.length}")
                            collect(decryptSealed(resp ?: ""), found)
                        }
                    }
                    Log.i("VidlySource", "invoking ${tasks.size} provider tasks")
                    runCatching { pool.invokeAll(tasks) }
                    Log.i("VidlySource", "provider tasks done, found=${found.size}")
                }
            }
        } else {
            // TV pages (and some movie pages) carry the playlist directly.
            absoluteM3u8.findAll(flat).forEach { found[it.value] = RawStream(it.value, null, null) }
            relativeM3u8.findAll(flat).forEach {
                val url = "https://vidly.pro" + it.groupValues[1]
                found[url] = RawStream(url, null, null)
            }
        }

        val candidates = found.values.toList()
        // Limit candidates to top 5 by host preference to avoid probe explosion
        val limitedCandidates = candidates
            .sortedBy { hostScore(it.url) }
            .take(5)

        // Probe sequentially with existing HTTP timeouts (connect 12s, read 15s)
        val probed = limitedCandidates.map { stream ->
            runCatching { probe(stream) }.getOrElse { Probed(stream, 0, false, 0, false, false) }
        }

        val real = probed.filterNot { it.storyboard }
        val usable = if (real.isNotEmpty()) real else probed
        return usable
            .sortedWith(
                compareBy(
                    { if (it.hasHevc) 1 else 0 },         // AVC first, HEVC last
                    { if (it.hasTsSegments) 0 else 1 },   // TS segments (MPEG-TS) first
                    { if (it.variants >= 2) 0 else 1 },   // adaptive masters
                    { it.height }                         // lower resolution first (more compatible)
                )
            )
            .map { probedStream ->
                StreamUrl(
                    url = probedStream.stream.url,
                    sourceName = name,
                    referer = "https://vidly.pro/",
                    origin = "https://vidly.pro",
                    userAgent = USER_AGENT,
                    isDirect = true,
                    mimeType = "application/x-mpegURL"
                )
            }
    }

    /**
     * Read a candidate's master playlist so we can:
     *  - drop storyboard/sprite playlists (`tiles.m3u8`, `video_720p.m3u8` of PNGs),
     *  - detect HEVC vs AVC codecs (from master or first variant),
     *  - detect segment container (TS vs fMP4).
     */
    private fun probe(stream: RawStream): Probed {
        val master = get(stream.url, "*/*") ?: return Probed(stream, 0, false, 0, false, false)
        var variants = 0
        var height = 0
        var storyboard = false
        var hasHevc = false
        var hasTsSegments = false
        val lines = master.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
        for (i in lines.indices) {
            val line = lines[i]
            if (!line.startsWith("#EXT-X-STREAM-INF")) continue
            variants++
            Regex("""RESOLUTION=\d+x(\d+)""").find(line)?.groupValues?.get(1)?.toIntOrNull()
                ?.let { if (it > height) height = it }
            // Check master for HEVC codec
            if (Regex("""CODECS=["']?(hvc1|hev1)[^"']*""").matches(line)) {
                hasHevc = true
            }
            val uri = lines.drop(i + 1).firstOrNull { !it.startsWith("#") } ?: continue
            val file = uri.substringAfterLast('/').substringBefore('?').lowercase()
            if (file == "tiles.m3u8" || Regex("""video_\d+p\.m3u8""").matches(file)) {
                storyboard = true
            }
            // Peek the variant playlist for codec + segment container
            if (!hasHevc || !hasTsSegments) {
                val absoluteUri = if (uri.startsWith("http")) uri else {
                    try {
                        URL(stream.url).let { base ->
                            if (uri.startsWith("/")) "${base.protocol}://${base.host}$uri"
                            else "${base.protocol}://${base.host}${base.path.substring(0, base.path.lastIndexOf('/') + 1)}$uri"
                        }
                    } catch (e: Exception) {
                        uri
                    }
                }
                // Use "application/vnd.apple.mpegurl" accept to avoid sending Origin header
                val variant = get(absoluteUri, "application/vnd.apple.mpegurl")
                if (variant != null) {
                    val varLines = variant.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
                    for (vline in varLines) {
                        if (vline.startsWith("#EXT-X-STREAM-INF") && Regex("""CODECS=["']?(hvc1|hev1)[^"']*""").matches(vline)) {
                            hasHevc = true
                        }
                        if (!vline.startsWith("#") && (vline.endsWith(".ts") || vline.contains(".ts?"))) {
                            hasTsSegments = true
                        }
                    }
                }
            }
        }
        return Probed(stream, variants, storyboard, height, hasHevc, hasTsSegments)
    }

    /** Fetch a page/API URL. Returns null on any network or HTTP error. */
    private fun get(url: String, accept: String?): String? = try {
        val builder = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .header("Referer", "https://vidly.pro/")
        // Origin header causes empty responses on page loads; only send for API calls (*/* accept)
        if (accept == "*/*") builder.header("Origin", "https://vidly.pro")
        if (accept != null) builder.header("Accept", accept)
        client.newCall(builder.build()).execute().use { response ->
            if (!response.isSuccessful) null else response.body?.string()
        }
    } catch (e: Exception) {
        null
    }

    /** Add every stream in a decrypted payload to [out], de-duplicated by URL. */
    private fun collect(payload: JSONObject?, out: MutableMap<String, RawStream>) {
        val streams = payload?.optJSONArray("streams") ?: return
        synchronized(out) {
            for (i in 0 until streams.length()) {
                val item = streams.optJSONObject(i) ?: continue
                val url = item.optString("url")
                if (!url.startsWith("http") || out.containsKey(url)) continue
                out[url] = RawStream(url, item.optString("quality"), item.optString("label"))
            }
        }
    }

    /** Provider ids to query, panning for real streams after the page's default provider. */
    private fun orderedProviders(payload: JSONObject?, defaultId: String?): List<String> {
        val fromPayload = payload?.optJSONArray("servers")?.let { servers ->
            (0 until servers.length()).mapNotNull { servers.optJSONObject(it)?.optString("id") }
        } ?: emptyList()
        val all = LinkedHashSet<String>()
        all += providerOrder
        all += fromPayload
        return all.filter { it.isNotBlank() && it != defaultId }
    }

    /**
     * Real video hosts rank before unknown hosts, and the `img.rousav.tech` host (which can be
     * a storyboard sprite playlist) ranks last.
     */
    private fun hostScore(url: String): Int = when {
        url.contains("img.rousav.tech") -> 3
        url.contains("streamrip.fun") ||
            url.contains("finepulfe") ||
            url.contains("api.rousav.tech") -> 1
        else -> 2
    }

    // ---------------------------------------------------------------- sealed payload

    /**
     * Decrypt a `v1.<base64url>` payload: 12-byte nonce followed by the XOR-encrypted JSON.
     * Reproduces the browser algorithm (FNV-style key expansion + an xorshift-like stream).
     */
    private fun decryptSealed(payload: String): JSONObject? {
        if (!payload.startsWith("v1.")) return null
        return try {
            val raw = Base64.decode(
                payload.substring(3).replace('-', '+').replace('_', '/'),
                Base64.NO_WRAP
            )
            if (raw.size <= NONCE_SIZE) return null
            val iv = raw.copyOfRange(0, NONCE_SIZE)
            val data = raw.copyOfRange(NONCE_SIZE, raw.size)
            val key = expandKey(iv)

            var n = key[0]
            var s = key[1]
            var l = key[2]
            var a = key[3]
            var r = 0
            for (i in data.indices) {
                if ((i and 3) == 0) {
                    var e = n + s
                    n = s xor (s ushr 9)
                    s = l + (l shl 3)
                    a += 1
                    e += a
                    l = ((l shl 21) or (l ushr 11)) + e
                    r = e
                }
                data[i] = (data[i].toInt() xor ((r ushr ((i and 3) * 8)) and 0xFF)).toByte()
            }
            JSONObject(String(data, Charsets.UTF_8))
        } catch (e: Exception) {
            null
        }
    }

    private fun expandKey(iv: ByteArray): IntArray {
        val out = IntArray(4)
        for (n in 0 until 4) {
            var s = 0x811c9dc5.toInt() xor (0x9e3779b9.toInt() * n)
            for (c in KEY) s = (s xor c.code) * 0x1000193
            for (b in iv) s = (s xor (b.toInt() and 0xFF)) * 0x1000193
            out[n] = s
        }
        return out
    }

    private data class RawStream(val url: String, val quality: String?, val label: String?)

    private data class Probed(
        val stream: RawStream,
        val variants: Int,
        val storyboard: Boolean,
        val height: Int,
        val hasHevc: Boolean,
        val hasTsSegments: Boolean
    )

    companion object {
        const val USER_AGENT =
            "Mozilla/5.0 (Linux; Android 10; TV) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

        private const val KEY = "vY7#qL2!mZ9@wK4$"
        private const val NONCE_SIZE = 12

        /** How many extra providers to query per title. Kept small so resolution stays quick. */
        private const val EXTRA_PROVIDERS = 4

        private val pool = Executors.newFixedThreadPool(EXTRA_PROVIDERS)
    }
}
