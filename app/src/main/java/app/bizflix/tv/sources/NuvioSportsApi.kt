package app.bizflix.tv.sources

import android.content.Context
import android.net.Uri
import android.util.Log
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import app.bizflix.tv.data.Library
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

/** Read-only bridge to the (configurable) Nuvio sports addon. */
object NuvioSportsApi {
    private const val TAG = "NuvioSports"
    private const val CACHE_FILE = "sports_matches.json"
    private val client = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .build()
    private val gson = Gson()

    /** Result of a feed refresh, including whether the addon was reachable at all. */
    data class FeedResult(
        /** Matches to show: fresh when the addon answered, otherwise the saved cache. */
        val matches: List<Match>,
        val reachable: Boolean,
        /** Human-readable reason when [reachable] is false (safe to show on screen). */
        val error: String? = null
    )

    /** Set when the last [resolveMatch] failed because the addon itself was unreachable. */
    @Volatile
    var lastResolveError: String? = null
        private set

    /** Configured addon base URL (trimmed, no trailing slash). */
    private fun base(context: Context): String = Library.Settings.nuvioSportsUrl.trim().trimEnd('/')

    /** Null when [base] looks usable, otherwise the message to show on screen. */
    private fun baseError(base: String): String? = when {
        base.isEmpty() -> "No sports addon address set. Add it in Bizflix Settings."
        !base.startsWith("http://") && !base.startsWith("https://") ->
            "Sports addon address isn't a valid http(s) URL. Fix it in Bizflix Settings."
        else -> null
    }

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
    suspend fun refreshMatches(context: Context): List<Match> = refreshMatchesWithStatus(context).matches

    /**
     * Same as [refreshMatches] but also tells the caller whether the addon answered, so the UI can
     * say "addon unreachable" clearly instead of showing a silently empty board.
     */
    suspend fun refreshMatchesWithStatus(context: Context): FeedResult = withContext(Dispatchers.IO) {
        val base = base(context)
        baseError(base)?.let { msg ->
            Log.w(TAG, "feed skipped: $msg")
            return@withContext FeedResult(cachedMatches(context), reachable = false, error = msg)
        }
        var reachable = false
        var failure: String? = null
        val net: List<Match>? = runCatching {
            val req = Request.Builder().url("$base/api/matches").get().build()
            client.newCall(req).execute().use { response ->
                if (!response.isSuccessful) {
                    failure = "Sports addon answered HTTP ${response.code}."
                    return@use null
                }
                val type = object : TypeToken<List<Match>>() {}.type
                val parsed: List<Match> = gson.fromJson<List<Match>>(response.body?.string().orEmpty(), type).orEmpty()
                reachable = true
                freshOnly(parsed)
            }
        }.onFailure {
            Log.w(TAG, "match feed: ${it.message}")
            failure = "Sports addon unreachable (${it.javaClass.simpleName})."
        }.getOrNull()

        if (reachable) {
            val fresh = net ?: emptyList()
            memory = fresh
            if (fresh.isNotEmpty()) {
                runCatching {
                    val tmp = File(context.filesDir, "$CACHE_FILE.tmp")
                    tmp.writeText(gson.toJson(fresh))
                    tmp.renameTo(File(context.filesDir, CACHE_FILE))
                }.onFailure { Log.w(TAG, "match cache write: ${it.message}") }
            }
            Log.i(TAG, "feed refreshed: ${fresh.size} matches")
            FeedResult(fresh, reachable = true, error = null)
        } else {
            Log.w(TAG, "feed refresh failed (${failure ?: "unknown"}); using cache")
            FeedResult(cachedMatches(context), reachable = false, error = failure ?: "Sports addon unreachable.")
        }
    }

    /**
     * True when the stream endpoint actually lists at least one stream for this match. The feed's
     * `sources` array is only a hint: many fixtures carry sources while `/stream/...` answers
     * `{"streams":[]}`, which is why ~90 % of the list had nothing to play. Cached briefly so the
     * 60 s refresh does not hammer the endpoint.
     */
    fun hasStream(context: Context, matchId: String): Boolean {
        if (matchId.isBlank()) return false
        val base = base(context)
        if (baseError(base) != null) return false
        val now = System.currentTimeMillis()
        availability[matchId]?.let { (ok, at) -> if (now - at < AVAIL_TTL) return ok }
        val ok = runCatching {
            val url = "$base/stream/tv/nuvio_sport_${URLEncoder.encode(matchId, "UTF-8")}.json"
            val req = Request.Builder().url(url).get().build()
            // Short timeout: the service is slow for some fixtures and we only need a yes/no.
            val probe = client.newBuilder()
                .callTimeout(6, TimeUnit.SECONDS)
                .readTimeout(6, TimeUnit.SECONDS)
                .build()
            probe.newCall(req).execute().use { r ->
                if (!r.isSuccessful) return@use false
                val root = gson.fromJson(r.body?.string().orEmpty(), Map::class.java)
                val rows = root["streams"] as? List<*> ?: emptyList<Any>()
                // Plenty of Nuvio rows (PPV.st football, etc.) carry only an `externalUrl` to the
                // addon's own player page instead of a direct `url`; those are still watchable.
                // Only the "Support Us" / donate card has to be ignored.
                rows.any { row ->
                    val m = row as? Map<*, *>
                    if (m == null) {
                        false
                    } else {
                        val u = m["url"] as? String
                        val ext = m["externalUrl"] as? String
                        val extOk = ext != null && ext.isNotBlank() && !isDonateCard(m, ext)
                        !u.isNullOrBlank() || extOk
                    }
                }
            }
        }.onFailure { Log.w(TAG, "availability ${matchId.take(24)}: ${it.message}") }.getOrDefault(false)
        availability[matchId] = ok to now
        return ok
    }

    /** Keep only matches whose stream endpoint really lists a playable stream (limited parallelism). */
    suspend fun onlyWithStreams(context: Context, matches: List<Match>): List<Match> = withContext(Dispatchers.IO) {
        if (matches.isEmpty()) return@withContext matches
        val now = System.currentTimeMillis()
        // Do not probe the whole 9k fixture list: only matches that are live or kicking off around now
        // can have a stream yet. Older/newer ones appear as their time comes (the tab refreshes each minute).
        val candidates = matches.filter { m ->
            if (m.isLive) return@filter true
            val t = dateMs(m.date) ?: return@filter false
            t in (now - 3 * 3600_000L)..(now + 8 * 3600_000L)
        }.take(120)
        if (candidates.isEmpty()) return@withContext emptyList()
        val ok = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
        val pool = java.util.concurrent.Executors.newFixedThreadPool(8)
        try {
            candidates.map { m -> pool.submit { if (hasStream(context, m.id)) ok.add(m.id) } }
                .forEach { runCatching { it.get(20, TimeUnit.SECONDS) } }
        } finally {
            pool.shutdownNow()
        }
        matches.filter { it.id in ok }
    }

    /** Match date as epoch ms: the feed sends either epoch ms or `yyyy-MM-dd`. */
    private fun dateMs(s: String?): Long? {
        if (s.isNullOrBlank()) return null
        s.toLongOrNull()?.let { return it }
        return runCatching {
            java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).parse(s)?.time
        }.getOrNull()
    }

    private val availability = java.util.concurrent.ConcurrentHashMap<String, Pair<Boolean, Long>>()
    private const val AVAIL_TTL = 2 * 60_000L

    suspend fun resolveMatch(context: Context, id: String): StreamUrl? = withContext(Dispatchers.IO) {
        lastResolveError = null
        val base = base(context)
        baseError(base)?.let { msg ->
            lastResolveError = msg
            return@withContext null
        }
        runCatching {
            val url = "$base/stream/tv/nuvio_sport_${URLEncoder.encode(id, "UTF-8")}.json"
            val req = Request.Builder().url(url).get().build()
            val rows = client.newCall(req).execute().use { response ->
                if (!response.isSuccessful) {
                    lastResolveError = "Sports addon answered HTTP ${response.code}."
                    return@use emptyList<Map<*, *>>()
                }
                val root = gson.fromJson(response.body?.string().orEmpty(), Map::class.java)
                (root["streams"] as? List<*>)?.mapNotNull { it as? Map<*, *> } ?: emptyList()
            }
            val direct = rows.mapNotNull { row ->
                val streamUrl = row["url"] as? String ?: return@mapNotNull null
                if (streamUrl.isBlank()) return@mapNotNull null
                StreamUrl(
                    streamUrl,
                    row["name"] as? String ?: "Nuvio",
                    isDirect = true,
                    mimeType = if (streamUrl.contains("m3u8", true)) "application/x-mpegURL" else null
                )
            }.distinctBy { it.url }
            // PPV.st / Web Stream rows only expose an externalUrl: the addon's /watch page wraps
            // the real player in an iframe. Unwrap `?url=` and hand the page to the WebView sniffer.
            val pages = rows.mapNotNull { row ->
                val ext = row["externalUrl"] as? String ?: return@mapNotNull null
                if (ext.isBlank() || isDonateCard(row, ext)) return@mapNotNull null
                StreamUrl(
                    url = openPageOf(ext),
                    sourceName = row["name"]?.toString() ?: "Nuvio",
                    isDirect = false
                )
            }.distinctBy { it.url }
            if (direct.isNotEmpty()) {
                if (direct.size == 1) return@runCatching direct.first()
                // Nuvio lists several direct sources per match and the first one is often dead
                // (upstream proxy answers 502). Probe them so we open the first working source.
                val probe = client.newBuilder()
                    .callTimeout(7, TimeUnit.SECONDS)
                    .readTimeout(7, TimeUnit.SECONDS)
                    .build()
                direct.firstOrNull { c ->
                    runCatching {
                        val pq = Request.Builder().url(c.url).get().build()
                        probe.newCall(pq).execute().use { r -> r.isSuccessful && !r.body?.string().isNullOrBlank() }
                    }.onFailure { Log.w(TAG, "probe failed ${c.url.take(60)}: ${it.message}") }.getOrDefault(false)
                } ?: direct.first()
            } else {
                pages.firstOrNull()
            }
        }.onFailure {
            Log.w(TAG, "stream resolve: ${it.message}")
            lastResolveError = "Sports addon unreachable (${it.javaClass.simpleName})."
        }.getOrNull()
    }

    /** The "Support Us" donation card is not a stream. */
    private fun isDonateCard(row: Map<*, *>, externalUrl: String): Boolean {
        val name = row["name"]?.toString().orEmpty()
        return name.contains("support us", true) || externalUrl.contains("/donate", true)
    }

    /** `/watch?url=<encoded player>` -> the player page itself, so it loads as a top-level frame. */
    private fun openPageOf(externalUrl: String): String {
        if (!externalUrl.contains("/watch", true)) return externalUrl
        val inner = runCatching { Uri.parse(externalUrl).getQueryParameter("url") }.getOrNull()
        return if (!inner.isNullOrBlank() && inner.startsWith("http")) inner else externalUrl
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
