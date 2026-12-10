package app.bizflix.tv.sources

import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * Intro/recap/credits timestamps from TheIntroDB (https://theintrodb.org), v4 API.
 *
 * Community-verified and keyed by TMDB id (movies) or TMDB id + season/episode (TV). This is
 * what makes "Skip Intro" land on the real intro instead of a guessed 12–95s window.
 * No API key is required for reads.
 */
object IntroDb {

    private const val TAG = "IntroDb"
    private const val BASE = "https://api.theintrodb.org/v4/media"

    data class Seg(val startMs: Long, val endMs: Long) {
        fun contains(pos: Long): Boolean = pos in startMs..endMs
    }

    data class Segments(
        val intro: List<Seg> = emptyList(),
        val recap: List<Seg> = emptyList(),
        val credits: List<Seg> = emptyList(),
        val preview: List<Seg> = emptyList()
    ) {
        fun activeIntro(pos: Long): Seg? = intro.firstOrNull { it.contains(pos) }
        fun activeRecap(pos: Long): Seg? = recap.firstOrNull { it.contains(pos) }
        fun activeCredits(pos: Long): Seg? = credits.firstOrNull { it.contains(pos) }
        val isEmpty: Boolean get() = intro.isEmpty() && recap.isEmpty() && credits.isEmpty()
    }

    private val client = OkHttpClient.Builder()
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .callTimeout(10, TimeUnit.SECONDS)
        .build()

    // value = null is a valid "no data" cache entry, so use containsKey to distinguish misses.
    private val cache = ConcurrentHashMap<String, Segments?>()

    suspend fun fetch(
        tmdbId: Int,
        isSeries: Boolean,
        season: Int,
        episode: Int,
        durationMs: Long
    ): Segments? = withContext(Dispatchers.IO) {
        if (tmdbId <= 0) return@withContext null
        // Bucket duration to the nearest minute so a title isn't re-queried for tiny jitter.
        val durBucket = if (durationMs > 0) durationMs / 60_000 else 0
        val key = "tmdb:$tmdbId:${if (isSeries) "tv" else "m"}:$season:$episode:$durBucket"
        if (cache.containsKey(key)) return@withContext cache[key]

        val url = buildString {
            append(BASE).append("?tmdb_id=").append(tmdbId)
            if (isSeries) append("&season=").append(season).append("&episode=").append(episode)
            if (durationMs > 0) append("&duration_ms=").append(durationMs)
        }
        val body = runCatching { get(url) }.getOrNull()
        val segments = body?.let { parse(it, durationMs) }
        cache[key] = segments
        if (segments == null || segments.isEmpty) {
            Log.i(TAG, "no timestamps for $key")
        } else {
            Log.i(TAG, "timestamps for $key: intro=${segments.intro.size} recap=${segments.recap.size} credits=${segments.credits.size}")
        }
        segments
    }

    private fun get(url: String): String? {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", "Mozilla/5.0 (Linux; Android 13) Bizflix/1.0")
            .header("Accept", "application/json")
            .get()
            .build()
        client.newCall(request).execute().use { resp ->
            if (!resp.isSuccessful) {
                Log.i(TAG, "GET $url -> ${resp.code}")
                return null
            }
            return resp.body?.string()
        }
    }

    private fun parse(body: String, durationMs: Long): Segments? = runCatching {
        val root = JSONObject(body)
        Segments(
            intro = parseSegments(root, "intro", durationMs),
            recap = parseSegments(root, "recap", durationMs),
            credits = parseSegments(root, "credits", durationMs),
            preview = parseSegments(root, "preview", durationMs)
        )
    }.onFailure { Log.w(TAG, "parse failed: ${it.message}") }.getOrNull()

    private fun parseSegments(root: JSONObject, name: String, durationMs: Long): List<Seg> {
        val arr = root.optJSONArray(name) ?: return emptyList()
        val out = mutableListOf<Seg>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val start = if (o.isNull("start_ms")) 0L else o.optLong("start_ms", 0L)
            val end = if (o.isNull("end_ms")) (if (durationMs > 0) durationMs else Long.MAX_VALUE)
                      else o.optLong("end_ms", 0L)
            if (end > start) out += Seg(start, end)
        }
        return out.sortedBy { it.startMs }
    }
}
