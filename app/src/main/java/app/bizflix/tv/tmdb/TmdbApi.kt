package app.bizflix.tv.tmdb

import android.content.Context
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/**
 * TMDB API client with disk cache (OkHttp → files).
 * Reads TMDB_API_KEY from local.properties via BuildConfig.
 */
class TmdbApi {

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()

    private val gson = Gson()
    private val cacheDir: File
        get() = cacheDirForApp ?: File(System.getProperty("java.io.tmpdir"), "tmdb_cache")

    private val apiKey: String = try {
        val key = Class.forName("app.bizflix.tv.BuildConfig").getField("TMDB_API_KEY").get(null) as String
        android.util.Log.i("TmdbApi", "API Key loaded: ${key.take(20)}...")
        key
    } catch (e: Exception) {
        android.util.Log.e("TmdbApi", "Failed to load API key", e)
        ""
    }

    private fun cacheFileFor(url: String): File {
        val digest = MessageDigest.getInstance("SHA-256").digest(url.toByteArray())
        val name = digest.joinToString("") { "%02x".format(it.toInt() and 0xff) }
        cacheDir.mkdirs()
        return File(cacheDir, name)
    }

    private fun <T> getCachedOrFetch(url: String, type: java.lang.reflect.Type): T {
        // TMDB v4 read tokens must go in the Authorization header. A JWT sent as ?api_key=
        // makes every request 401, so strip it here and always use the Bearer header below.
        val cleanUrl = url.toHttpUrlOrNull()
            ?.newBuilder()
            ?.removeAllQueryParameters("api_key")
            ?.build()
            ?.toString()
            ?: url
        val cacheFile = cacheFileFor(cleanUrl)
        runCatching {
            if (cacheFile.exists() && (System.currentTimeMillis() - cacheFile.lastModified()) < 3600_000) {
                android.util.Log.i("TmdbApi", "Cache hit: $cleanUrl")
                return gson.fromJson(cacheFile.readText(), type)
            }
        }
        android.util.Log.i("TmdbApi", "Fetching: $cleanUrl")
        val request = Request.Builder()
            .url(cleanUrl)
            .addHeader("Authorization", "Bearer $apiKey")
            .addHeader("Accept", "application/json")
            .build()
        val body = client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw RuntimeException("TMDB HTTP ${response.code}")
            response.body?.string() ?: throw RuntimeException("Empty response from TMDB")
        }
        android.util.Log.i("TmdbApi", "Fetched: $cleanUrl")
        runCatching { cacheFile.writeText(body) }
        return gson.fromJson(body, type)
    }

    data class Title(
        val id: Int,
        val name: String,
        val posterPath: String? = null,
        val backdropPath: String? = null,
        val overview: String? = null,
        val releaseDate: String? = null,
        val firstAirDate: String? = null,
        val voteAverage: Double? = null,
        val genreIds: List<Int>? = null,
        val mediaType: String? = null,
        val popularity: Double? = null,
        val originalLanguage: String? = null
    ) {
        val posterUrl: String? get() = posterPath?.let { "https://image.tmdb.org/t/p/w342$it" }
        val year: Int? get() = releaseDate?.take(4)?.toIntOrNull() ?: firstAirDate?.take(4)?.toIntOrNull()
        val genreNames: List<String> get() = genreIds.orEmpty().mapNotNull { GENRES[it] }
        val matchPercent: Int? get() = voteAverage?.takeIf { it > 0.0 }?.let { (it * 10).toInt() }
        val isTv: Boolean = mediaType == "tv"
    }

    fun titleLogo(id: Int, isTv: Boolean): String? {
        if (id <= 0) return null
        val key = "${if (isTv) "tv" else "movie"}:$id"
        logoCache[key]?.let { return it.ifEmpty { null } }
        val url = "https://api.themoviedb.org/3/${if (isTv) "tv" else "movie"}/$id/images" +
            "?api_key=$apiKey&include_image_language=en,null"
        val response = runCatching { getCachedOrFetch<LogoResponse>(url, LogoResponse::class.java) }.getOrNull()
        val best = response?.logos.orEmpty()
            .filter { !it.file_path.isNullOrBlank() }
            .sortedWith(
                compareByDescending<LogoInfo> { it.iso_639_1.equals("en", ignoreCase = true) }
                    .thenByDescending { it.vote_average ?: 0.0 }
                    .thenByDescending { it.width ?: 0 }
            )
            .firstOrNull()
        val result = best?.file_path?.let { image(it, "w780") }
        logoCache[key] = result ?: ""
        return result
    }

    data class LogoResponse(val logos: List<LogoInfo> = emptyList())
    data class LogoInfo(
        val file_path: String? = null,
        val iso_639_1: String? = null,
        val vote_average: Double? = null,
        val width: Int? = null,
        val height: Int? = null
    )

    private val logoCache = java.util.concurrent.ConcurrentHashMap<String, String>()

    // --- Extensions used by the new UI ---

    /** Build full TMDB image URL for a given width (w342, w500, w780, w1280, original). */
    companion object {
        /** Persistent app-private cache dir, set once from Application.onCreate. */
        @Volatile private var cacheDirForApp: File? = null

        fun init(context: Context) {
            cacheDirForApp = File(context.applicationContext.filesDir, "tmdb_cache").also {
                runCatching { it.mkdirs() }
            }
        }

        /** One shared client/cache for UI helpers such as title logos. */
        val shared: TmdbApi by lazy { TmdbApi() }

        val GENRES = mapOf(
            28 to "Action", 12 to "Adventure", 16 to "Animation", 35 to "Comedy", 80 to "Crime",
            99 to "Documentary", 18 to "Drama", 10751 to "Family", 14 to "Fantasy", 36 to "History",
            27 to "Horror", 10402 to "Music", 9648 to "Mystery", 10749 to "Romance",
            878 to "Sci-Fi", 10770 to "TV Movie", 53 to "Thriller", 10752 to "War", 37 to "Western",
            10759 to "Action & Adventure", 10762 to "Kids", 10763 to "News", 10764 to "Reality",
            10765 to "Sci-Fi & Fantasy", 10766 to "Soap", 10767 to "Talk", 10768 to "War & Politics"
        )
        fun image(path: String?, width: String): String? = path?.let { "https://image.tmdb.org/t/p/$width$it" }

        /** ISO 3166-1 code → display name, used for the country tag on details. */
        val COUNTRY_NAMES = mapOf(
            "ZA" to "South Africa", "NG" to "Nigeria", "KE" to "Kenya", "GH" to "Ghana",
            "EG" to "Egypt", "MA" to "Morocco", "TN" to "Tunisia", "DZ" to "Algeria",
            "ET" to "Ethiopia", "TZ" to "Tanzania", "UG" to "Uganda", "ZW" to "Zimbabwe",
            "NA" to "Namibia", "BW" to "Botswana", "ZM" to "Zambia", "SN" to "Senegal",
            "CI" to "Ivory Coast", "CM" to "Cameroon", "MZ" to "Mozambique", "AO" to "Angola",
            "US" to "United States", "GB" to "United Kingdom", "CA" to "Canada",
            "AU" to "Australia", "FR" to "France", "DE" to "Germany", "ES" to "Spain",
            "IT" to "Italy", "IN" to "India", "JP" to "Japan", "KR" to "South Korea",
            "CN" to "China", "BR" to "Brazil", "MX" to "Mexico", "RU" to "Russia",
            "SE" to "Sweden", "NO" to "Norway", "DK" to "Denmark", "NL" to "Netherlands",
            "PL" to "Poland", "TR" to "Turkey", "AR" to "Argentina", "IE" to "Ireland",
            "NZ" to "New Zealand", "BE" to "Belgium", "CH" to "Switzerland", "AT" to "Austria",
            "PT" to "Portugal", "GR" to "Greece", "IL" to "Israel", "AE" to "UAE",
            "SA" to "Saudi Arabia", "TH" to "Thailand", "ID" to "Indonesia", "PH" to "Philippines",
            "MY" to "Malaysia", "SG" to "Singapore", "VN" to "Vietnam", "PK" to "Pakistan",
            "BD" to "Bangladesh", "LK" to "Sri Lanka", "UA" to "Ukraine", "CZ" to "Czechia"
        )
    }

    data class Genre(val id: Int, val name: String)

    data class TitleDetail(
        val id: Int,
        val name: String?,
        val title: String?,
        val overview: String?,
        val posterPath: String?,
        val backdropPath: String?,
        val releaseDate: String?,
        val firstAirDate: String?,
        val voteAverage: Double?,
        val genres: List<Genre>?,
        val mediaType: String?,
        val episodeRunTime: List<Int>?
    ) {
        val displayName: String = name ?: title ?: ""
        val year: Int? = releaseDate?.take(4)?.toIntOrNull() ?: firstAirDate?.take(4)?.toIntOrNull()
        val genreNames: List<String> = genres?.map { it.name } ?: emptyList()
        val matchPercent: Int? = null // populated from /search/multi if needed
    }

    private fun fetchList(endpoint: String, forceType: String? = null): List<Title> {
        val url = "https://api.themoviedb.org/3$endpoint&language=en-US&page=1"
        val json = getCachedOrFetch<Map<String, Any>>(url, object : TypeToken<Map<String, Any>>() {}.type)
        val results = (json["results"] as? List<Map<String, Any>>) ?: return emptyList()
        return results.mapNotNull { map ->
            try {
                Title(
                    id = (map["id"] as? Number)?.toInt() ?: return@mapNotNull null,
                    name = (map["title"] as? String) ?: (map["name"] as? String) ?: "",
                    posterPath = map["poster_path"] as? String,
                    backdropPath = map["backdrop_path"] as? String,
                    overview = map["overview"] as? String,
                    releaseDate = map["release_date"] as? String,
                    firstAirDate = map["first_air_date"] as? String,
                    voteAverage = (map["vote_average"] as? Number)?.toDouble(),
                    genreIds = (map["genre_ids"] as? List<*>)?.mapNotNull { (it as? Number)?.toInt() },
                    mediaType = forceType ?: (map["media_type"] as? String),
                    popularity = (map["popularity"] as? Number)?.toDouble(),
                    originalLanguage = map["original_language"] as? String
                )
            } catch (e: Exception) { null }
        }
    }

    fun trending(): List<Title> = fetchList("/trending/all/week?api_key=$apiKey")
    fun topRated(): List<Title> = fetchList("/movie/top_rated?api_key=$apiKey")
    fun popularMovies(): List<Title> = fetchList("/movie/popular?api_key=$apiKey")
    fun discoverByGenre(genreId: Int): List<Title> = fetchList("/discover/movie?api_key=$apiKey&with_genres=$genreId")

    fun popularSeries(): List<Title> = fetchList("/tv/popular?api_key=$apiKey", "tv")
    fun topRatedSeries(): List<Title> = fetchList("/tv/top_rated?api_key=$apiKey", "tv")
    fun airingSeries(): List<Title> = fetchList("/tv/on_the_air?api_key=$apiKey", "tv")
    fun nowPlaying(): List<Title> = fetchList("/movie/now_playing?api_key=$apiKey", "movie")
    fun upcoming(): List<Title> = fetchList("/movie/upcoming?api_key=$apiKey", "movie")
    fun moviesByGenre(genreId: Int): List<Title> = fetchList("/discover/movie?api_key=$apiKey&with_genres=$genreId", "movie")
    fun seriesByGenre(genreId: Int): List<Title> = fetchList("/discover/tv?api_key=$apiKey&with_genres=$genreId", "tv")

    /** Family/Animation movies with a G or PG US certificate and no mature genres. */
    fun kidsMovies(): List<Title> = fetchList(
        "/discover/movie?api_key=$apiKey&with_genres=10751%7C16" +
            "&certification_country=US&certification.lte=PG" +
            "&without_genres=28,80,27,53,10752,10749,10759" +
            "&include_adult=false&sort_by=popularity.desc",
        "movie"
    )

    /** Series carrying TMDB's dedicated Kids genre, excluding mature/action genres. */
    fun kidsSeries(): List<Title> = fetchList(
        "/discover/tv?api_key=$apiKey&with_genres=10762" +
            "&without_genres=80,27,53,10752,10759,10768" +
            "&include_adult=false&sort_by=popularity.desc",
        "tv"
    )
    fun similar(id: Int, isTv: Boolean): List<Title> =
        fetchList("/${if (isTv) "tv" else "movie"}/$id/recommendations?api_key=$apiKey", if (isTv) "tv" else "movie")

    /** Extra facts for the details page. */
    data class CountryInfo(val code: String, val name: String)

    data class Extra(
        val runtimeMinutes: Int?,
        val genres: List<String>,
        val seasons: List<SeasonInfo>,
        val tagline: String?,
        val countries: List<CountryInfo> = emptyList()
    )
    data class SeasonInfo(val number: Int, val episodeCount: Int, val name: String)
    data class Episode(
        val number: Int, val name: String, val overview: String?, val stillPath: String?, val runtime: Int?
    ) : java.io.Serializable

    @Suppress("UNCHECKED_CAST")
    fun extra(id: Int, isTv: Boolean): Extra? {
        val key = "${if (isTv) "tv" else "movie"}:$id"
        extraCache[key]?.let { return it }
        val e = loadExtra(id, isTv) ?: return null
        extraCache[key] = e
        return e
    }

    private val extraCache = java.util.concurrent.ConcurrentHashMap<String, Extra>()

    @Suppress("UNCHECKED_CAST")
    private fun loadExtra(id: Int, isTv: Boolean): Extra? = try {
        val url = "https://api.themoviedb.org/3/${if (isTv) "tv" else "movie"}/$id?api_key=$apiKey&language=en-US"
        val m = getCachedOrFetch<Map<String, Any>>(url, object : TypeToken<Map<String, Any>>() {}.type)
        val runtime = (m["runtime"] as? Number)?.toInt()
            ?: ((m["episode_run_time"] as? List<*>)?.firstOrNull() as? Number)?.toInt()
        val genres = (m["genres"] as? List<Map<String, Any>>)?.mapNotNull { it["name"] as? String }.orEmpty()
        val seasons = (m["seasons"] as? List<Map<String, Any>>).orEmpty().mapNotNull { sm ->
            val n = (sm["season_number"] as? Number)?.toInt() ?: return@mapNotNull null
            if (n == 0) return@mapNotNull null
            SeasonInfo(n, (sm["episode_count"] as? Number)?.toInt() ?: 0, (sm["name"] as? String) ?: "Season $n")
        }
        // Origin country is authoritative for series; movies list production countries.
        val origin = (m["origin_country"] as? List<*>).orEmpty().mapNotNull { raw ->
            val code = (raw as? String)?.uppercase() ?: return@mapNotNull null
            CountryInfo(code, COUNTRY_NAMES[code] ?: code)
        }
        val produced = (m["production_countries"] as? List<*>).orEmpty().mapNotNull { raw ->
            val cm = raw as? Map<*, *> ?: return@mapNotNull null
            val code = (cm["iso_3166_1"] as? String)?.uppercase() ?: return@mapNotNull null
            CountryInfo(code, (cm["name"] as? String) ?: COUNTRY_NAMES[code] ?: code)
        }
        val countries = (origin + produced).distinctBy { it.code }
        Extra(runtime, genres, seasons, (m["tagline"] as? String)?.takeIf { it.isNotBlank() }, countries)
    } catch (e: Exception) { null }

    /**
     * Top-billed cast names and the director, for the paused Dossier screen.
     * Series rarely credit a single Director on TMDB, so fall back to the creator
     * (`created_by` on the title details) and then to the executive producer.
     */
    @Suppress("UNCHECKED_CAST")
    fun credits(id: Int, isTv: Boolean): Pair<List<String>, String?>? = try {
        val url = "https://api.themoviedb.org/3/${if (isTv) "tv" else "movie"}/$id/credits?api_key=$apiKey&language=en-US"
        val m = getCachedOrFetch<Map<String, Any>>(url, object : TypeToken<Map<String, Any>>() {}.type)
        val cast = (m["cast"] as? List<Map<String, Any>>).orEmpty()
            .sortedBy { (it["order"] as? Number)?.toInt() ?: 999 }
            .mapNotNull { (it["name"] as? String)?.takeIf { n -> n.isNotBlank() } }
            .distinct()
            .take(3)
        val crew = (m["crew"] as? List<Map<String, Any>>).orEmpty()
        val director = crew.firstOrNull { (it["job"] as? String) == "Director" }?.get("name") as? String
            ?: crew.firstOrNull { (it["job"] as? String) == "Executive Producer" }?.get("name") as? String
        cast to director?.takeIf { it.isNotBlank() }
    } catch (e: Exception) { null }

    /** Named creators on a series, so the Dossier can credit someone when there is no director. */
    @Suppress("UNCHECKED_CAST")
    fun creators(id: Int): List<String> = try {
        val url = "https://api.themoviedb.org/3/tv/$id?api_key=$apiKey&language=en-US"
        val m = getCachedOrFetch<Map<String, Any>>(url, object : TypeToken<Map<String, Any>>() {}.type)
        (m["created_by"] as? List<Map<String, Any>>).orEmpty()
            .mapNotNull { it["name"] as? String }
            .distinct()
    } catch (e: Exception) { emptyList() }

    @Suppress("UNCHECKED_CAST")
    fun seasonEpisodes(tvId: Int, season: Int): List<Episode> = try {
        val url = "https://api.themoviedb.org/3/tv/$tvId/season/$season?api_key=$apiKey&language=en-US"
        val m = getCachedOrFetch<Map<String, Any>>(url, object : TypeToken<Map<String, Any>>() {}.type)
        (m["episodes"] as? List<Map<String, Any>>).orEmpty().mapNotNull { em ->
            val n = (em["episode_number"] as? Number)?.toInt() ?: return@mapNotNull null
            Episode(
                n, (em["name"] as? String) ?: "Episode $n", em["overview"] as? String,
                em["still_path"] as? String, (em["runtime"] as? Number)?.toInt()
            )
        }
    } catch (e: Exception) { emptyList() }

    fun getTitleDetail(id: Int, isTv: Boolean): TitleDetail? {
        val endpoint = if (isTv) "/tv/$id" else "/movie/$id"
        val url = "https://api.themoviedb.org/3$endpoint?api_key=$apiKey&language=en-US"
        return try {
            getCachedOrFetch<TitleDetail>(url, TitleDetail::class.java)
        } catch (e: Exception) {
            null
        }
    }

    fun searchMulti(query: String): List<Title> {
        val url = "https://api.themoviedb.org/3/search/multi?api_key=$apiKey&query=${java.net.URLEncoder.encode(query, "UTF-8")}&language=en-US&page=1"
        val json = getCachedOrFetch<Map<String, Any>>(url, object : TypeToken<Map<String, Any>>() {}.type)
        val results = (json["results"] as? List<Map<String, Any>>) ?: return emptyList()
        return results.mapNotNull { map ->
            val mediaType = map["media_type"] as? String
            if (mediaType !in listOf("movie", "tv")) null else parseTitle(map, mediaType)
        }
    }

    // ---------------------------------------------------------------- catalog browsing

    data class Page(val items: List<Title>, val page: Int, val totalPages: Int)

    /**
     * One page of TMDB discover results with the catalog filters applied.
     * Dates use primary_release_date for movies and first_air_date for series.
     */
    fun discoverPage(
        isTv: Boolean,
        page: Int,
        genreId: Int? = null,
        fromYear: Int? = null,
        toYear: Int? = null,
        minRating: Double? = null,
        language: String? = null,
        country: String? = null,
        sortBy: String = "popularity.desc"
    ): Page {
        val type = if (isTv) "tv" else "movie"
        val dateField = if (isTv) "first_air_date" else "primary_release_date"
        val sb = StringBuilder("https://api.themoviedb.org/3/discover/$type?api_key=$apiKey")
        sb.append("&language=en-US&include_adult=false&page=$page&sort_by=$sortBy")
        genreId?.let { sb.append("&with_genres=$it") }
        fromYear?.let { sb.append("&$dateField.gte=$it-01-01") }
        toYear?.let { sb.append("&$dateField.lte=$it-12-31") }
        minRating?.let { sb.append("&vote_average.gte=$it") }
        // Plain rating sort is dominated by one-vote titles; require a meaningful sample.
        if (sortBy == "vote_average.desc") sb.append("&vote_count.gte=200")
        language?.let { sb.append("&with_original_language=$it") }
        country?.let { sb.append("&with_origin_country=$it") }
        return fetchPage(sb.toString(), type)
    }

    /** One page of a type-restricted search (movies stay movies, series stay series). */
    fun searchPage(isTv: Boolean, query: String, page: Int): Page {
        val type = if (isTv) "tv" else "movie"
        val url = "https://api.themoviedb.org/3/search/$type?api_key=$apiKey" +
            "&query=${java.net.URLEncoder.encode(query, "UTF-8")}" +
            "&language=en-US&include_adult=false&page=$page"
        return fetchPage(url, type)
    }

    /** One mixed page for the All mode of the catalog (movies + series in one result set). */
    fun searchPageAll(query: String, page: Int): Page {
        val url = "https://api.themoviedb.org/3/search/multi?api_key=$apiKey" +
            "&query=${java.net.URLEncoder.encode(query, "UTF-8")}" +
            "&language=en-US&include_adult=false&page=$page"
        val json = getCachedOrFetch<Map<String, Any>>(url, object : TypeToken<Map<String, Any>>() {}.type)
        val results = (json["results"] as? List<Map<String, Any>>).orEmpty()
        val items = results.mapNotNull { map ->
            val type = map["media_type"] as? String
            if (type != "movie" && type != "tv") null else parseTitle(map, type)
        }
        val total = (json["total_pages"] as? Number)?.toInt() ?: 1
        val current = (json["page"] as? Number)?.toInt() ?: 1
        return Page(items, current, total.coerceIn(1, 500))
    }

    private fun fetchPage(url: String, forceType: String): Page {
        val json = getCachedOrFetch<Map<String, Any>>(url, object : TypeToken<Map<String, Any>>() {}.type)
        val results = (json["results"] as? List<Map<String, Any>>).orEmpty()
        val total = (json["total_pages"] as? Number)?.toInt() ?: 1
        val current = (json["page"] as? Number)?.toInt() ?: 1
        return Page(
            results.mapNotNull { parseTitle(it, forceType) },
            current,
            total.coerceIn(1, 500)
        )
    }

    private fun parseTitle(map: Map<String, Any>, forceType: String?): Title? {
        return try {
            val id = (map["id"] as? Number)?.toInt() ?: return null
            Title(
                id = id,
                name = (map["title"] as? String) ?: (map["name"] as? String) ?: "",
                posterPath = map["poster_path"] as? String,
                backdropPath = map["backdrop_path"] as? String,
                overview = map["overview"] as? String,
                releaseDate = map["release_date"] as? String,
                firstAirDate = map["first_air_date"] as? String,
                voteAverage = (map["vote_average"] as? Number)?.toDouble(),
                genreIds = (map["genre_ids"] as? List<*>)?.mapNotNull { (it as? Number)?.toInt() },
                mediaType = forceType ?: (map["media_type"] as? String),
                popularity = (map["popularity"] as? Number)?.toDouble(),
                originalLanguage = map["original_language"] as? String
            )
        } catch (e: Exception) {
            null
        }
    }
}
/** Convenience alias so UI code can import app.bizflix.tv.tmdb.Title. */
typealias Title = TmdbApi.Title