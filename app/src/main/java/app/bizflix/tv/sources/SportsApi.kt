package app.bizflix.tv.sources

import android.util.Log
import com.google.gson.Gson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.xmlpull.v1.XmlPullParserFactory
import java.util.concurrent.TimeUnit

/**
 * Sports data for the Live TV hub:
 *  - [fetchMatches]  live + upcoming matches from the ESPN scoreboards (best effort).
 *  - [fetchHeadlines] sports news from Google News RSS (works anywhere, no key).
 * Every call is defensive: a failure returns an empty list so the UI degrades gracefully.
 */
object SportsApi {

    private const val TAG = "SportsApi"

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
        val link: String? = null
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

    /** Live + upcoming matches, ordered: preferred leagues first, then LIVE, then upcoming. */
    suspend fun fetchMatches(): List<Match> = withContext(Dispatchers.IO) {
        val all = coroutineScope {
            val jobs = scoreboards.map { (slug, league) ->
                async {
                    runCatching {
                        val url = "https://site.api.espn.com/apis/site/v2/sports/$slug/scoreboard"
                        parseScoreboard(get(url) ?: return@async emptyList<Match>(), league, slug.substringBefore('/'))
                    }.getOrDefault(emptyList())
                }
            }
            jobs.flatMap { runCatching { it.await() }.getOrDefault(emptyList()) }
        }
        Log.i(TAG, "fetchMatches: ${all.size} matches")
        all.distinctBy { "${it.home}|${it.away}|${it.startTime}" }
            .sortedWith(
                compareBy(
                    { leaguePriority[it.league] ?: 99 },
                    { if (it.isLive) 0 else 1 },
                    { it.startTime ?: "" }
                )
            )
    }

    /** Sports headlines limited to European and African football, from Google News RSS. */
    suspend fun fetchHeadlines(): List<Headline> = withContext(Dispatchers.IO) {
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
            val events = root["events"] as? List<Map<String, Any>> ?: return emptyList()
            return events.mapNotNull { ev ->
                try {
                    val status = ev["status"] as? Map<String, Any>
                    val type = status?.get("type") as? Map<String, Any>
                    val stateCode = (type?.get("state") as? String) ?: "pre"
                    val desc = (type?.get("description") as? String) ?: stateCode
                    val comps = ev["competitions"] as? List<Map<String, Any>> ?: return@mapNotNull null
                    val comp = comps.firstOrNull() ?: return@mapNotNull null
                    val competitors = comp["competitors"] as? List<Map<String, Any>> ?: emptyList()

                    fun side(homeAway: String): Pair<String, Int?>? {
                        val c = competitors.firstOrNull { it["homeAway"] == homeAway } ?: return null
                        val team = c["team"] as? Map<String, Any>
                        val name = (team?.get("displayName") as? String) ?: (team?.get("shortName") as? String) ?: "TBD"
                        val score = (c["score"] as? String)?.toIntOrNull()
                        return name to score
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
                        link = link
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

    private fun get(url: String): String? {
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
