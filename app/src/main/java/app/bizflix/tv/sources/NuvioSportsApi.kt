package app.bizflix.tv.sources

import android.content.Context
import android.util.Log
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.concurrent.TimeUnit

/** Read-only bridge to the LAN Nuvio addon. */
object NuvioSportsApi {
    private const val TAG = "NuvioSports"
    private const val BASE = "http://192.168.3.13:7000"
    private const val CACHE_FILE = "sports_matches.json"
    private val client = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .build()
    private val gson = Gson()

    data class Match(
        val id: String = "",
        val title: String = "",
        val category: String = "",
        val league: String = "",
        val date: String? = null,
        val status: String = "",
        val score: String? = null,
        val clock: String? = null,
        val sources: List<Source> = emptyList()
    ) {
        val isLive get() = status.equals("live", true)
    }

    data class Source(val source: String? = null, val id: String? = null)

    private data class CacheEnvelope(val savedAt: Long = 0L, val matches: List<Match> = emptyList())

    @Volatile
    private var memory: List<Match>? = null

    /** Instant list from the on-device cache (no network). Empty on first run. */
    fun cachedMatches(context: Context): List<Match> {
        memory?.let { return it }
        synchronized(this) {
            memory?.let { return it }
            val list = runCatching {
                val f = File(context.filesDir, CACHE_FILE)
                if (!f.exists()) {
                    Log.i(TAG, "cache: no file yet")
                    return@runCatching emptyList()
                }
                val txt = f.readText().trim()
                val raw: List<Match> = if (txt.startsWith("[")) {
                    // Current format: plain array of matches.
                    val type = object : TypeToken<List<Match>>() {}.type
                    gson.fromJson<List<Match>>(txt, type).orEmpty()
                } else {
                    // Legacy envelope {savedAt, matches} (files written before v256).
                    gson.fromJson(txt, CacheEnvelope::class.java)?.matches.orEmpty()
                }
                freshOnly(raw)
            }.onFailure { Log.w(TAG, "cache read failed: ${it.message}") }.getOrDefault(emptyList())
            Log.i(TAG, "cache: loaded ${list.size} matches")
            memory = list
            return list
        }
    }

    /** Fetch the feed, drop yesterday's stale matches, persist the trimmed list; falls back to cache. */
    suspend fun refreshMatches(context: Context): List<Match> = withContext(Dispatchers.IO) {
        val net = runCatching {
            val req = Request.Builder().url("$BASE/api/matches").get().build()
            client.newCall(req).execute().use { response ->
                if (!response.isSuccessful) return@use null
                val type = object : TypeToken<List<Match>>() {}.type
                val parsed: List<Match> = gson.fromJson<List<Match>>(response.body?.string().orEmpty(), type).orEmpty()
                freshOnly(parsed)
            }
        }.onFailure { Log.w(TAG, "match feed: ${it.message}") }.getOrNull()

        if (!net.isNullOrEmpty()) {
            memory = net
            runCatching {
                val tmp = File(context.filesDir, "$CACHE_FILE.tmp")
                tmp.writeText(gson.toJson(net))
                tmp.renameTo(File(context.filesDir, CACHE_FILE))
            }.onFailure { Log.w(TAG, "match cache write: ${it.message}") }
            Log.i(TAG, "feed refreshed: ${net.size} matches")
            net
        } else {
            Log.w(TAG, "feed refresh failed; using cache")
            cachedMatches(context)
        }
    }

    /** Back-compat entry point without cache. */
    suspend fun fetchMatches(): List<Match> = withContext(Dispatchers.IO) {
        runCatching {
            val req = Request.Builder().url("$BASE/api/matches").get().build()
            client.newCall(req).execute().use { response ->
                if (!response.isSuccessful) return@use emptyList()
                val type = object : TypeToken<List<Match>>() {}.type
                val parsed: List<Match> = gson.fromJson<List<Match>>(response.body?.string().orEmpty(), type).orEmpty()
                freshOnly(parsed)
            }
        }.onFailure { Log.w(TAG, "match feed: ${it.message}") }.getOrDefault(emptyList())
    }

    /**
     * True when the stream endpoint actually lists at least one stream for this match. The feed's
     * `sources` array is only a hint: many fixtures carry sources while `/stream/...` answers
     * `{"streams":[]}`, which is why ~90 % of the list had nothing to play. Cached briefly so the
     * 60 s refresh does not hammer the endpoint.
     */
    fun hasStream(matchId: String): Boolean {
        if (matchId.isBlank()) return false
        val now = System.currentTimeMillis()
        availability[matchId]?.let { (ok, at) -> if (now - at < AVAIL_TTL) return ok }
        val ok = runCatching {
            val url = "$BASE/stream/tv/nuvio_sport_${URLEncoder.encode(matchId, "UTF-8")}.json"
            val req = Request.Builder().url(url).get().build()
            client.newCall(req).execute().use { r ->
                if (!r.isSuccessful) return@use false
                val root = gson.fromJson(r.body?.string().orEmpty(), Map::class.java)
                val rows = root["streams"] as? List<*> ?: emptyList<Any>()
                rows.isNotEmpty()
            }
        }.onFailure { Log.w(TAG, "availability ${matchId.take(24)}: ${it.message}") }.getOrDefault(false)
        availability[matchId] = ok to now
        return ok
    }

    /** Keep only matches whose stream endpoint really lists streams (limited parallelism). */
    suspend fun onlyWithStreams(matches: List<Match>): List<Match> = withContext(Dispatchers.IO) {
        if (matches.isEmpty()) return@withContext matches
        val ok = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
        val pool = java.util.concurrent.Executors.newFixedThreadPool(6)
        try {
            matches.map { m -> pool.submit { if (hasStream(m.id)) ok.add(m.id) } }
                .forEach { runCatching { it.get(20, TimeUnit.SECONDS) } }
        } finally {
            pool.shutdownNow()
        }
        matches.filter { it.id in ok }
    }

    private val availability = java.util.concurrent.ConcurrentHashMap<String, Pair<Boolean, Long>>()
    private const val AVAIL_TTL = 2 * 60_000L

    suspend fun resolveMatch(id: String): StreamUrl? = withContext(Dispatchers.IO) {
        runCatching {
            val url = "$BASE/stream/tv/nuvio_sport_${URLEncoder.encode(id, "UTF-8")}.json"
            val req = Request.Builder().url(url).get().build()
            val candidates = client.newCall(req).execute().use { response ->
                if (!response.isSuccessful) return@use emptyList()
                val root = gson.fromJson(response.body?.string().orEmpty(), Map::class.java)
                val rows = root["streams"] as? List<*> ?: return@use emptyList()
                rows.asSequence().mapNotNull { it as? Map<*, *> }.mapNotNull { row ->
                    val streamUrl = row["url"] as? String ?: return@mapNotNull null
                    StreamUrl(
                        streamUrl,
                        row["name"] as? String ?: "Nuvio",
                        isDirect = true,
                        mimeType = if (streamUrl.contains("m3u8", true)) "application/x-mpegURL" else null
                    )
                }.distinctBy { it.url }.toList()
            }
            if (candidates.isEmpty()) return@runCatching null
            if (candidates.size == 1) return@runCatching candidates.first()
            // Nuvio lists several direct sources per match and the first one is often dead
            // (upstream proxy answers 502). Probe them so we open the first working source.
            val probe = client.newBuilder()
                .callTimeout(7, TimeUnit.SECONDS)
                .readTimeout(7, TimeUnit.SECONDS)
                .build()
            candidates.firstOrNull { c ->
                runCatching {
                    val pq = Request.Builder().url(c.url).get().build()
                    probe.newCall(pq).execute().use { r -> r.isSuccessful && !r.body?.string().isNullOrBlank() }
                }.onFailure { Log.w(TAG, "probe failed ${c.url.take(60)}: ${it.message}") }.getOrDefault(false)
            } ?: candidates.first()
        }.onFailure { Log.w(TAG, "stream resolve: ${it.message}") }.getOrNull()
    }

    /**
     * Keep only matches that are live now or genuinely upcoming. The upstream feed sometimes
     * carries yesterday's games marked "upcoming", and the cache can outlive a match, so every
     * list is pruned against the TV's clock: kickoff older than the later of local midnight /
     * 5 hours ago is dropped (yesterday's finished matches disappear).
     */
    private fun freshOnly(list: List<Match>): List<Match> {
        val now = System.currentTimeMillis()
        val startOfToday = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        val cutoff = minOf(startOfToday, now - 5L * 3600_000L)
        return list.asSequence()
            .filter { it.id.isNotBlank() && it.title.isNotBlank() && it.sources.isNotEmpty() }
            .filter { m ->
                val km = kickoffMs(m.date)
                when {
                    m.isLive -> km == null || km >= cutoff
                    m.status.equals("upcoming", true) -> km != null && km >= now - 10L * 60_000L
                    else -> false
                }
            }
            .sortedWith(
                compareBy<NuvioSportsApi.Match> { if (it.isLive) 0 else 1 }
                    .thenBy { kickoffMs(it.date) ?: Long.MAX_VALUE }
            )
            .take(300)
            .toList()
    }

    private fun kickoffMs(raw: String?): Long? {
        if (raw.isNullOrBlank()) return null
        val t = raw.trim()
        if (t.all { it.isDigit() }) {
            val v = t.toLongOrNull() ?: return null
            return if (v < 100_000_000_000L) v * 1000L else v
        }
        for (p in listOf(
            "yyyy-MM-dd'T'HH:mm:ss.SSSXXX", "yyyy-MM-dd'T'HH:mm:ssXXX",
            "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", "yyyy-MM-dd'T'HH:mm:ss'Z'",
            "yyyy-MM-dd'T'HH:mm", "yyyy-MM-dd HH:mm", "yyyy-MM-dd HH:mm:ss"
        )) {
            try {
                return SimpleDateFormat(p, Locale.US).parse(t)?.time
            } catch (_: Throwable) { /* next pattern */ }
        }
        return null
    }
}
