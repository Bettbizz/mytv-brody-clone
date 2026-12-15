package app.bizflix.tv.sources

import android.util.Log
import com.google.gson.Gson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.xmlpull.v1.XmlPullParserFactory
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.TimeUnit

/**
 * Sports data for the Live TV hub:
 *  - [fetchMatches]  live + upcoming matches from the ESPN scoreboards (best effort).
 *  - [fetchHeadlines] sports news from Google News RSS (works anywhere, no key).
 * Every call is defensive: a failure returns an empty list so the UI degrades gracefully.
 */
object SportsApi {

    private const val TAG = "SportsApi"
/** Mirrors a blocked host: returns the same JSON when the ISP drops ESPN / the Livescore CDN. */
private const val READER = "https://r.jina.ai/"

/** When the direct hosts time out, skip them for a while instead of paying the timeout on every request. */
@Volatile private var directBlockedUntil = 0L

    data class Match(
        val league: String,
        val sport: String,
        val home: String,
        val away: String,
        val homeScore: Int? = null,
        val awayScore: Int? = null,
        /** LIVE | SCHEDULED | FINAL | POSTPONED */
        val state: String,
        val clock: String? = null,
        val startTime: String? = null,
        val link: String? = null,
        val homeLogo: String? = null,
        val awayLogo: String? = null,
        val leagueLogo: String? = null
    ) {
        val isLive: Boolean get() = state == "LIVE"
    }

    data class Headline(
        val title: String,
        val source: String,
        val published: String? = null,
        val link: String? = null
    )

    private val client = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    private val gson = Gson()

    /** league slug on espn -> display league name, ordered by priority (top = most wanted). */
    private val scoreboards = listOf(
        "soccer/eng.1" to "Premier League",
        "soccer/esp.1" to "La Liga",
        "soccer/uefa.champions" to "Champions League",
        "soccer/ken.1" to "Kenyan Premier League",
        "soccer/caf.champions" to "CAF Champions League",
        "soccer/caf.nations" to "Africa Cup of Nations",
        "soccer/nga.1" to "Nigeria NPFL",
        "soccer/ita.1" to "Serie A",
        "soccer/ger.1" to "Bundesliga",
        "soccer/fra.1" to "Ligue 1",
        "soccer/fifa.world" to "World Football",
        "football/nfl" to "NFL",
        "basketball/nba" to "NBA",
        "hockey/nhl" to "NHL",
        "baseball/mlb" to "MLB",
        "mma/ufc" to "UFC",
        "boxing" to "Boxing",
        "tennis/atp" to "Tennis"
    )

    private val leaguePriority: Map<String, Int> =
        scoreboards.mapIndexed { i, (_, name) -> name to i }.toMap()

    /**
     * ESPN badge URLs for the leagues we surface. Livescore rows arrive without a usable badge (its image
     * CDN is blocked on this ISP), so the ticker borrows the ESPN logo for the same competition.
     */
    private val leagueBadges: Map<String, String> = mapOf(
        "Premier League" to "https://a.espncdn.com/i/leaguelogos/soccer/500/23.png",
        "La Liga" to "https://a.espncdn.com/i/leaguelogos/soccer/500/15.png",
        "Serie A" to "https://a.espncdn.com/i/leaguelogos/soccer/500/12.png",
        "Bundesliga" to "https://a.espncdn.com/i/leaguelogos/soccer/500/10.png",
        "Ligue 1" to "https://a.espncdn.com/i/leaguelogos/soccer/500/9.png",
        "Champions League" to "https://a.espncdn.com/i/leaguelogos/soccer/500/2.png",
        "CAF Champions League" to "https://a.espncdn.com/i/leaguelogos/soccer/500/2391.png"
    )

    /**
     * Live + upcoming + recent matches, ordered: preferred leagues first, then LIVE, then upcoming.
     * ESPN's scoreboard is canonical but is blocked on some ISPs (notably in East Africa), so we
     * try the reachable Livescore public CDN feed first and fall back to ESPN when needed.
     */
    // Short-lived cache so re-opening the hub doesn't hammer the score feeds.
    private var matchesCacheTime = 0L
    private var matchesCache: List<Match> = emptyList()

    suspend fun fetchMatches(): List<Match> = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        if (matchesCache.isNotEmpty() && now - matchesCacheTime < 180_000L) {
            return@withContext matchesCache
        }
        val espn = runCatching {
            withTimeoutOrNull(25_000) { fetchEspnMatches() }
        }.getOrNull().orEmpty()
        // Livescore only when ESPN gave nothing: its CDN is blocked on this ISP, so it is the slow path.
        val livescore = if (espn.isEmpty()) {
            runCatching {
                withTimeoutOrNull(30_000) { fetchLivescoreMatches() }
            }.getOrNull().orEmpty()
        } else emptyList()
        val all = if (espn.isNotEmpty()) espn else livescore
        Log.i(TAG, "fetchMatches: espn=${espn.size} livescore=${livescore.size} using=${all.size}")
        val ordered = all.distinctBy { "${it.home}|${it.away}|${it.startTime}" }
            .sortedWith(
                compareBy(
                    { leaguePriority[it.league] ?: 99 },
                    { if (it.isLive) 0 else 1 },
                    { it.startTime ?: "" }
                )
            )
        if (ordered.isNotEmpty()) {
            matchesCache = ordered
            matchesCacheTime = System.currentTimeMillis()
        }
        ordered
    }

    /** ESPN scoreboards (canonical, but unreachable on some networks). */
    private suspend fun fetchEspnMatches(): List<Match> = coroutineScope {
        // The reader endpoint throttles bursts, so only a few scoreboards at a time; all 18 at once
        // comes back mostly empty.
        val gate = Semaphore(3)
        val jobs = scoreboards.map { (slug, league) ->
            async {
                gate.withPermit {
                    runCatching {
                        val url = "https://site.api.espn.com/apis/site/v2/sports/$slug/scoreboard"
                        parseScoreboard(get(url) ?: return@withPermit emptyList<Match>(), league, slug.substringBefore('/'))
                    }.getOrDefault(emptyList())
                }
            }
        }
        jobs.flatMap { runCatching { it.await() }.getOrDefault(emptyList()) }
    }

    // ------------------------------------------------------------------ Livescore (fallback)

    /**
     * Livescore's public CDN feed, aggregated over a +/-3 day window so the UI has finished,
     * live and upcoming fixtures for the requested leagues in one pass. Reachable where ESPN
     * is blocked. Requests are throttled and retried because bursts to the CDN are unreliable.
     */
    private suspend fun fetchLivescoreMatches(): List<Match> = coroutineScope {
        val cal = Calendar.getInstance(TimeZone.getTimeZone("UTC"))
        val fmt = SimpleDateFormat("yyyyMMdd", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
        val days = (-3..3).map { offset ->
            val c = cal.clone() as Calendar
            c.add(Calendar.DAY_OF_YEAR, offset)
            fmt.format(c.time)
        }
        val gate = Semaphore(2)
        val jobs = days.map { day ->
            async {
                gate.withPermit {
                    repeat(3) { attempt ->
                        val r = runCatching { fetchLivescoreDate(day) }.getOrDefault(emptyList())
                        if (r.isNotEmpty()) return@withPermit r
                        if (attempt < 2) delay(400)
                    }
                    emptyList()
                }
            }
        }
        jobs.flatMap { runCatching { it.await() }.getOrDefault(emptyList()) }
            .filter { it.home.isNotBlank() && it.away.isNotBlank() }
    }

    @Suppress("UNCHECKED_CAST")
    private fun fetchLivescoreDate(day: String): List<Match> {
        val url = "https://prod-cdn-public-api.livescore.com/v1/api/app/date/soccer/$day/0"
        val body = get(url) ?: return emptyList()
        val root = gson.fromJson(body, Map::class.java) ?: return emptyList()
        val stages = root["Stages"] as? List<Map<String, Any>> ?: return emptyList()
        val out = mutableListOf<Match>()
        for (stage in stages) {
            val league = mapLivescoreLeague(stage) ?: continue
            val events = stage["Events"] as? List<Map<String, Any>> ?: continue
            for (ev in events) {
                try {
                    val t1 = (ev["T1"] as? List<Map<String, Any>>)?.firstOrNull()
                    val t2 = (ev["T2"] as? List<Map<String, Any>>)?.firstOrNull()
                    val home = t1?.get("Nm") as? String ?: continue
                    val away = t2?.get("Nm") as? String ?: continue
                    val eps = (ev["Eps"] as? String).orEmpty().uppercase(Locale.US)
                    val state = when (eps) {
                        "FT", "AET", "PEN", "AWD", "WO" -> "FINAL"
                        "1H", "HT", "2H", "ET", "BT", "P", "LIVE", "INT" -> "LIVE"
                        else -> "SCHEDULED"
                    }
                    if (state == "SCHEDULED" && eps in setOf("PST", "CANC", "ABD", "SUSP")) continue
                    val tr1 = (ev["Tr1"] as? String)?.toIntOrNull()
                    val tr2 = (ev["Tr2"] as? String)?.toIntOrNull()
                    val epr = (ev["Epr"] as? Number)?.toInt() ?: (ev["Epr"] as? String)?.toIntOrNull()
                    val clock = when {
                        state != "LIVE" -> null
                        eps == "HT" -> "HT"
                        eps == "P" -> "Pens"
                        epr != null -> "$epr'"
                        else -> null
                    }
                    out += Match(
                        league = league,
                        sport = "soccer",
                        home = home,
                        away = away,
                        homeScore = if (state != "SCHEDULED") tr1 else null,
                        awayScore = if (state != "SCHEDULED") tr2 else null,
                        state = state,
                        clock = clock,
                        startTime = livescoreDateToIso(ev["Esd"]),
                        link = null,
                        homeLogo = (t1?.get("Img") as? String)?.let { "https://lsm-static-prod.livescore.com/medium/$it" },
                        awayLogo = (t2?.get("Img") as? String)?.let { "https://lsm-static-prod.livescore.com/medium/$it" },
                        leagueLogo = leagueBadges[league] ?: (stage["badgeUrl"] as? String)?.let { "https://lsm-static-prod.livescore.com/medium/$it" }
                    )
                } catch (_: Exception) {
                    // skip malformed event
                }
            }
        }
        return out
    }

    /** Map a Livescore stage to one of the competitions we surface (null = ignore). */
    private fun mapLivescoreLeague(stage: Map<String, Any>): String? {
        val comp = ((stage["CompN"] as? String) ?: "").lowercase(Locale.US)
        val cnm = ((stage["Cnm"] as? String) ?: "").lowercase(Locale.US)
        val country = ((stage["Ccd"] as? String) ?: "").lowercase(Locale.US)
        val name = comp.ifBlank { cnm }
        return when {
            name.contains("champions league") &&
                !name.contains("africa") && !name.contains("caf") && !name.contains("afc") -> "Champions League"
            name.contains("conference league") -> "Conference League"
            name.contains("europa league") -> "Europa League"
            name.contains("africa cup") || name.contains("afcon") -> "Africa Cup of Nations"
            name.contains("caf") && name.contains("champions") -> "CAF Champions League"
            name.contains("world cup") -> "World Cup"
            name.contains("nations league") -> "UEFA Nations League"
            name.contains("european championship") || name == "euro" || name == "euros" -> "European Championship"
            name.contains("copa america") || name.contains("copa am") -> "Copa America"
            name.contains("fa cup") || name.contains("fa challenge cup") -> "FA Cup"
            name.contains("carabao") || name.contains("league cup") || name.contains("efl cup") -> "Carabao Cup"
            name.contains("international friendl") || name == "international" -> "International"
            name == "premier league" && country == "england" -> "Premier League"
            (name == "laliga" || name == "la liga") && country == "spain" -> "La Liga"
            name == "serie a" && country == "italy" -> "Serie A"
            name == "ligue 1" && country == "france" -> "Ligue 1"
            name == "bundesliga" && country == "germany" -> "Bundesliga"
            country == "kenya" -> "Kenyan Premier League"
            country == "nigeria" -> "Nigeria NPFL"
            else -> null
        }
    }

    /** Livescore "Esd" (yyyyMMddHHmmss, UTC — comes as a number or string) to ISO-8601. */
    private fun livescoreDateToIso(esd: Any?): String? {
        val raw = when (esd) {
            is Number -> esd.toLong().toString()
            is String -> esd
            else -> null
        } ?: return null
        if (raw.length < 14) return null
        return try {
            val fmt = SimpleDateFormat("yyyyMMddHHmmss", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
            fmt.parse(raw.substring(0, 14))?.toInstant()?.toString()
        } catch (e: Exception) {
            null
        }
    }

    /** Sports headlines limited to European and African football, from Google News RSS. */    suspend fun fetchHeadlines(): List<Headline> = withContext(Dispatchers.IO) {
        // European football (top leagues + UEFA) and African football (CAF/AFCON/national).
        val queries = listOf(
            "%22Premier+League%22+OR+%22Champions+League%22+OR+%22La+Liga%22+OR+%22Serie+A%22+OR+%22Ligue+1%22+OR+%22Europa+League%22+OR+%22Bundesliga%22",
            "%22African+football%22+OR+%22Africa+Cup+of+Nations%22+OR+CAF+OR+AFCON+OR+%22Nigerian+football%22+OR+%22Kenyan+football%22"
        )
        val all = mutableListOf<Headline>()
        for (q in queries) {
            runCatching {
                val url = "https://news.google.com/rss/search?q=$q&hl=en-US&gl=US&ceid=US:en"
                val body = get(url) ?: return@runCatching emptyList<Headline>()
                parseRss(body)
            }.getOrDefault(emptyList()).let { all += it }
        }
        all.distinctBy { it.title.lowercase() }.take(20)
    }

    // ------------------------------------------------------------------ ESPN

    @Suppress("UNCHECKED_CAST")
    private fun parseScoreboard(body: String, league: String, sport: String): List<Match> {
        try {
            val root = gson.fromJson(body, Map::class.java)
            val events = root["events"] as? List<Map<String, Any>> ?: run {
                android.util.Log.w(TAG, "espn $league: no events in ${body.length} chars")
                return emptyList()
            }
            // League badge for the ticker rows, straight from the scoreboard header.
            val leagueLogo = ((root["leagues"] as? List<Map<String, Any>>)?.firstOrNull()
                ?.get("logos") as? List<Map<String, Any>>)?.firstOrNull()?.get("href") as? String
            android.util.Log.i(TAG, "espn $league: ${events.size} events, badge=${leagueLogo ?: "none"}")
            return events.mapNotNull { ev ->
                try {
                    val status = ev["status"] as? Map<String, Any>
                    val type = status?.get("type") as? Map<String, Any>
                    val stateCode = (type?.get("state") as? String) ?: "pre"
                    val desc = (type?.get("description") as? String) ?: stateCode
                    val comps = ev["competitions"] as? List<Map<String, Any>> ?: return@mapNotNull null
                    val comp = comps.firstOrNull() ?: return@mapNotNull null
                    val competitors = comp["competitors"] as? List<Map<String, Any>> ?: emptyList()

                    fun side(homeAway: String): Triple<String, Int?, String?>? {
                        val c = competitors.firstOrNull { it["homeAway"] == homeAway } ?: return null
                        val team = c["team"] as? Map<String, Any>
                        val name = (team?.get("displayName") as? String) ?: (team?.get("shortName") as? String) ?: "TBD"
                        val score = (c["score"] as? String)?.toIntOrNull()
                        val logo = team?.get("logo") as? String
                        return Triple(name, score, logo)
                    }

                    val home = side("home")
                    val away = side("away")
                    if (home == null || away == null) return@mapNotNull null

                    val state = when (stateCode) {
                        "in" -> "LIVE"
                        "pre" -> "SCHEDULED"
                        "post" -> "FINAL"
                        else -> desc.uppercase()
                    }
                    val clock = (comp["details"] as? String)?.takeIf { it.isNotBlank() }
                        ?: (type?.get("shortDetail") as? String)?.takeIf { it.isNotBlank() }
                    val links = comp["links"] as? List<Map<String, Any>>
                    val link = links?.firstOrNull()?.get("href") as? String

                    Match(
                        league = league,
                        sport = sport,
                        home = home.first,
                        away = away.first,
                        homeScore = home.second,
                        awayScore = away.second,
                        state = state,
                        clock = clock,
                        startTime = ev["date"] as? String,
                        link = link,
                        homeLogo = home.third,
                        awayLogo = away.third,
                        leagueLogo = leagueLogo
                    )
                } catch (e: Exception) {
                    null
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "parseScoreboard failed: ${e.message}")
            return emptyList()
        }
    }

    // ------------------------------------------------------------------ RSS

    private fun parseRss(body: String): List<Headline> = try {
        val factory = XmlPullParserFactory.newInstance()
        val parser = factory.newPullParser()
        parser.setInput(body.reader())
        val items = mutableListOf<Headline>()
        var inItem = false
        var title: String? = null
        var link: String? = null
        var source: String? = null
        var pubDate: String? = null
        var eventType: String? = null

        while (parser.eventType != org.xmlpull.v1.XmlPullParser.END_DOCUMENT) {
            when (parser.eventType) {
                org.xmlpull.v1.XmlPullParser.START_TAG -> {
                    eventType = parser.name
                    when (parser.name) {
                        "item" -> {
                            inItem = true
                            title = null; link = null; source = null; pubDate = null
                        }
                        "source" -> {
                            source = parser.getAttributeValue(null, "url")
                                ?.let { u -> u.substringAfter("//").substringBefore("/") }
                        }
                    }
                }
                org.xmlpull.v1.XmlPullParser.TEXT -> {
                    when (eventType) {
                        "title" -> if (inItem && title == null) title = parser.text.trim()
                        "link" -> if (inItem && link == null) link = parser.text.trim()
                        "pubDate" -> if (inItem && pubDate == null) pubDate = parser.text.trim()
                    }
                }
                org.xmlpull.v1.XmlPullParser.END_TAG -> {
                    if (parser.name == "item" && inItem) {
                        if (!title.isNullOrBlank()) {
                            items += Headline(
                                title = title!!,
                                source = source ?: "Sports",
                                published = pubDate,
                                link = link
                            )
                        }
                        inItem = false
                    }
                }
            }
            parser.next()
        }
        items.take(20)
    } catch (e: Exception) {
        Log.w(TAG, "parseRss failed: ${e.message}")
        emptyList()
    }

    /**
     * Reads a score feed. Some ISPs (this one included) drop ESPN and the Livescore CDN at the network
     * level, so a failed direct call is retried through the reader endpoint, which returns the same JSON.
     */
    private fun get(url: String): String? {
        if (System.currentTimeMillis() >= directBlockedUntil) {
            direct(url)?.let { return it }
            // ESPN/Livescore are dropped by this ISP: stop paying a 12 s timeout on every request.
            directBlockedUntil = System.currentTimeMillis() + 10 * 60_000L
        }
        // The reader caches pages, so an unchanging URL can answer with stale scores.
        val bust = url + (if (url.contains('?')) "&" else "?") + "_=" + System.currentTimeMillis()
        val viaReader = direct(READER + bust) ?: return null
        val start = viaReader.indexOf('{')
        Log.i(TAG, "direct feed blocked, reader used for ${url.take(50)}")
        return if (start >= 0) viaReader.substring(start) else null
    }

    private fun direct(url: String): String? {
        try {
            val request = Request.Builder()
                .url(url)
                .header("User-Agent", "Mozilla/5.0 (Linux; Android 13) Bizflix/1.0")
                .get()
                .build()
            client.newCall(request).execute().use { resp ->
                if (!resp.isSuccessful) {
                    Log.w(TAG, "GET ${url.take(60)} -> ${resp.code}")
                    return null
                }
                return resp.body?.string()
            }
        } catch (e: Exception) {
            Log.w(TAG, "GET failed ${url.take(60)}: ${e.message}")
            return null
        }
    }
}
