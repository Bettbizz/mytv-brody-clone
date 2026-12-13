package app.bizflix.tv.sources

import android.util.Base64
import android.util.Log
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap

/**
 * Resolves cdnlivetv.tv channels entirely inside the app, so live UK sports no longer needs a
 * helper process on the LAN.
 *
 * The provider's public player page hides the real playlist URL in base64 fragments that its own
 * JavaScript reassembles, e.g.
 *
 *     var a='aHR0cHM', b='Og', c='Ly8', ...  url = dec(a)+dec(b)+dec(c)+...
 *
 * We do the same thing here. The resulting playlist carries a signed token valid for ~4 hours, and
 * because the segment URLs inside it are absolute, ExoPlayer can load it (and keep reloading the
 * live playlist) directly.
 */
object CdnLiveTv {

    private const val TAG = "CdnLiveTv"
    private const val BASE = "https://cdnlivetv.tv"
    private const val UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

    /** Playlist entries use this scheme plus a URL-encoded channel name. */
    const val SCHEME = "cdnlv://"

    private class Entry(val url: String, val expiresAt: Long)

    private val cache = ConcurrentHashMap<String, Entry>()

    fun isCdnLive(url: String): Boolean = url.startsWith(SCHEME, ignoreCase = true)

    fun channelName(url: String): String =
        runCatching { URLDecoder.decode(url.removePrefix(SCHEME), "UTF-8") }
            .getOrDefault(url.removePrefix(SCHEME))

    /**
     * Blocking network call: always invoke from an IO dispatcher.
     * @return a playable HLS URL, or null when the channel is unavailable right now.
     */
    fun resolve(url: String): String? {
        val name = channelName(url)
        val now = System.currentTimeMillis()
        cache[name]?.let { if (it.expiresAt - now > 5 * 60_000L) return it.url }

        val page = fetch(playerUrl(name)) ?: return null
        val playable = extractPlaylist(page) ?: run {
            Log.w(TAG, "no playlist in player page for $name")
            return null
        }
        val expiresAt = tokenExpiry(playable) ?: (now + 60 * 60_000L)
        cache[name] = Entry(playable, expiresAt)
        Log.i(TAG, "resolved $name (expires in ${(expiresAt - now) / 60_000} min)")
        return playable
    }

    /** Drop a cached entry so the next resolve mints a fresh token (used when playback expires). */
    fun invalidate(url: String) {
        cache.remove(channelName(url))
    }

    private fun playerUrl(name: String): String {
        val encoded = URLEncoder.encode(name, "UTF-8")
        return "$BASE/api/v1/channels/player/?name=$encoded&code=&user=cdnlivetv&plan=free"
    }

    private fun fetch(target: String): String? {
        repeat(2) { attempt ->
            var conn: HttpURLConnection? = null
            try {
                conn = (URL(target).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 12_000
                    readTimeout = 20_000
                    instanceFollowRedirects = true
                    setRequestProperty("User-Agent", UA)
                    setRequestProperty("Referer", "$BASE/")
                }
                if (conn.responseCode == 200) {
                    return conn.inputStream.bufferedReader().use { it.readText() }
                }
                Log.w(TAG, "http ${conn.responseCode} for ${target.substringBefore('?')}")
            } catch (e: Exception) {
                Log.w(TAG, "fetch failed (attempt ${attempt + 1}): ${e.message}")
            } finally {
                conn?.disconnect()
            }
            if (attempt == 0) Thread.sleep(400)
        }
        return null
    }

    /** Mirrors the page's own decoder: concatenate base64-decode(var) in the order it was built. */
    private fun extractPlaylist(html: String): String? {
        val decoder = Regex("""function (\w+)\(s\)\s*\{[^}]*atob""")
            .find(html)?.groupValues?.get(1) ?: return null
        val assembled = Regex("""var (\w+)=((?:$decoder\(\w+\)\+?)+);\s*var _p2pMode""")
            .find(html)?.groupValues?.get(2) ?: return null
        val vars = Regex("""var (\w+)='([A-Za-z0-9+/=_-]+)'""")
            .findAll(html)
            .associate { it.groupValues[1] to it.groupValues[2] }

        val url = Regex("""$decoder\((\w+)\)""").findAll(assembled)
            .mapNotNull { match -> vars[match.groupValues[1]]?.let(::decodeChunk) }
            .joinToString("")

        return url.takeIf { it.contains(".m3u8") }
    }

    private fun decodeChunk(value: String): String? = runCatching {
        val normalised = value.replace('-', '+').replace('_', '/')
        val padded = normalised + "=".repeat((4 - normalised.length % 4) % 4)
        String(Base64.decode(padded, Base64.DEFAULT), Charsets.UTF_8)
    }.getOrNull()

    /** The token payload is "<channelId>:<expiryEpochMillis>:<host>:<signature>". */
    private fun tokenExpiry(playable: String): Long? = runCatching {
        val token = Regex("""[?&]token=([^&]+)""").find(playable)?.groupValues?.get(1) ?: return null
        val payload = decodeChunk(URLDecoder.decode(token, "UTF-8")) ?: return null
        payload.split(':').getOrNull(1)?.toLongOrNull()
    }.getOrNull()
}
