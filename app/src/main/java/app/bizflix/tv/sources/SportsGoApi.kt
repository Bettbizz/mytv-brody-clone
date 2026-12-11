package app.bizflix.tv.sources

import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/**
 * SportsGo (sportsgo.live) integration: historical football matches.
 *
 * Each fixture page exposes "Watch 1st Half" / "Watch 2nd Half" links. Those links are a POST to
 * /fixture/dl/ (CSRF-protected) which 302-redirects to a direct MP4 on videos.footballia.net.
 * The MP4 requires a Referer of https://www.sportsgo.live/.
 */
object SportsGoApi {

    private const val TAG = "SportsGoApi"
    private const val BASE = "https://www.sportsgo.live"
    const val PLAY_REFERER = "https://www.sportsgo.live/"
    const val UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/143.0.0.0 Safari/537.36"

    data class League(val name: String, val slug: String)
    data class Fixture(val title: String, val date: String?, val url: String, val homeLogo: String?, val awayLogo: String?)
    data class Half(val label: String, val mp4: String)

    /** Leagues available on SportsGo, ordered by interest. */
    val leagues = listOf(
        League("Premier League", "premier-league"),
        League("Champions League", "champions-league"),
        League("La Liga", "liga-1a-division"),
        League("Serie A", "serie-a"),
        League("Bundesliga", "bundesliga"),
        League("Ligue 1", "ligue-1"),
        League("Europa League", "europa-league"),
        League("Conference League", "conference-league"),
        League("Nations League", "nations-league-a"),
        League("Copa America", "copa-america"),
        League("Africa Cup of Nations", "africa-cup-of-nations"),
        League("World Cup", "world-cup")
    )

    // Shared cookie jar so the CSRF cookie set on the fixture page is sent with the POST.
    private val cookieJar = object : CookieJar {
        private val store = mutableMapOf<String, MutableList<Cookie>>()
        override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
            store[url.host] = cookies.toMutableList()
        }
        override fun loadForRequest(url: HttpUrl): List<Cookie> = store[url.host] ?: emptyList()
    }

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .cookieJar(cookieJar)
        .build()

    // No redirect-following for the POST: we need the 302 Location (the MP4), not the MP4 body.
    private val postClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .cookieJar(cookieJar)
        .followRedirects(false)
        .build()

    private val fixtureCache = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, List<Fixture>>>()
    private val halvesCache = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, List<Half>>>()

    suspend fun fetchFixtures(slug: String, page: Int = 1): List<Fixture> = withContext(Dispatchers.IO) {
        val key = "$slug:$page"
        val now = System.currentTimeMillis()
        fixtureCache[key]?.let { (t, list) -> if (list.isNotEmpty() && now - t < 600_000L) return@withContext list }
        runCatching {
            val suffix = if (page > 1) "?page=$page" else ""
            val html = get("$BASE/league/$slug/$suffix") ?: return@runCatching emptyList<Fixture>()
            parseFixtures(html)
        }.onFailure { Log.w(TAG, "fetchFixtures($slug): ${it.message}") }.getOrDefault(emptyList()).also {
            if (it.isNotEmpty()) fixtureCache[key] = System.currentTimeMillis() to it
        }
    }

    /** Resolve the 1st/2nd half MP4 links for a fixture page. */
    suspend fun resolveHalves(fixtureUrl: String): List<Half> = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        // The prefetcher and the player ask for the same fixture within seconds of each other.
        halvesCache[fixtureUrl]?.let { (t, list) ->
            if (list.isNotEmpty() && now - t < 600_000L) return@withContext list
        }
        runCatching {
            val html = get(fixtureUrl) ?: return@runCatching emptyList<Half>()
            val csrf = Regex("name='csrfmiddlewaretoken' value='([^']+)'").find(html)?.groupValues?.get(1)
                ?: Regex("csrfmiddlewaretoken' value='([^']+)'").find(html)?.groupValues?.get(1)
                ?: return@runCatching emptyList<Half>()
            val ids = Regex("data-id=\"([^\"]+)\"").findAll(html).map { it.groupValues[1] }.toList()
            val labels = Regex("Watch (1st|2nd) Half").findAll(html).map { it.groupValues[1] }.toList()
            ids.mapIndexedNotNull { i, id ->
                val mp4 = resolveMp4(id, csrf) ?: return@mapIndexedNotNull null
                val label = when (labels.getOrNull(i)) {
                    "2nd" -> "2nd Half"
                    "1st" -> "1st Half"
                    else -> "Half ${i + 1}"
                }
                Half(label, mp4)
            }
        }.onFailure { Log.w(TAG, "resolveHalves: ${it.message}") }.getOrDefault(emptyList()).also {
            if (it.isNotEmpty()) halvesCache[fixtureUrl] = System.currentTimeMillis() to it
        }
    }

    private fun resolveMp4(id: String, csrf: String): String? {
        val body = FormBody.Builder()
            .add("type", "football")
            .add("id", id)
            .add("csrfmiddlewaretoken", csrf)
            .build()
        val req = Request.Builder()
            .url("$BASE/fixture/dl/")
            .header("User-Agent", UA)
            .post(body)
            .build()
        return postClient.newCall(req).execute().use { resp ->
            if (resp.code in 300..399) resp.header("Location") else null
        }
    }

    private fun parseFixtures(html: String): List<Fixture> {
        val out = mutableListOf<Fixture>()
        val blocks = html.split("<div class=\"fixture-item\"")
        for (b in blocks.drop(1)) {
            val path = Regex("href=\"(/fixture/[^\"]+/)\"").find(b)?.groupValues?.get(1) ?: continue
            val title = Regex("<div class=\"date-title\"><a [^>]*>([^<]+)</a>").find(b)?.groupValues?.get(1)?.trim()
                ?: Regex("title=\"([^\"]+)\"").find(b)?.groupValues?.get(1)?.trim()
                ?: continue
            val date = Regex("<div class=\"date-label\"><span>([^<]+)</span>").find(b)?.groupValues?.get(1)?.trim()
            val logos = Regex("/media/images/team/32/([A-Za-z0-9]+)\\.png").findAll(b).map { it.groupValues[1] }.toList()
            out += Fixture(
                title = title,
                date = date,
                url = BASE + path,
                homeLogo = logos.getOrNull(0)?.let { "$BASE/media/images/team/64/$it.png" },
                awayLogo = logos.getOrNull(1)?.let { "$BASE/media/images/team/64/$it.png" }
            )
        }
        return out.distinctBy { it.url }
    }

    private fun get(url: String): String? = try {
        val req = Request.Builder().url(url).header("User-Agent", UA).get().build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) {
                Log.w(TAG, "GET $url -> ${resp.code}")
                null
            } else resp.body?.string()
        }
    } catch (e: Exception) {
        Log.w(TAG, "GET failed $url: ${e.message}")
        null
    }
}
