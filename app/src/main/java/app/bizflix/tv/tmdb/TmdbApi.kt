package app.bizflix.tv.tmdb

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
    private val cacheDir = File(System.getProperty("java.io.tmpdir"), "tmdb_cache")

    init { cacheDir.mkdirs() }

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
        val mediaType: String? = null
    ) {
        val posterUrl: String? get() = posterPath?.let { "https://image.tmdb.org/t/p/w342$it" }
        val year: Int? get() = releaseDate?.take(4)?.toIntOrNull() ?: firstAirDate?.take(4)?.toIntOrNull()
        val genreNames: List<String> = emptyList() // populated from genreIds if needed
        val matchPercent: Int? = null // populated from /search/multi if needed
        val isTv: Boolean = mediaType == "tv"
    }

    // --- Extensions used by the new UI ---

    /** Build full TMDB image URL for a given width (w342, w500, w780, w1280, original). */
    companion object {
        fun image(path: String?, width: String): String? = path?.let { "https://image.tmdb.org/t/p/$width$it" }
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

    private fun fetchList(endpoint: String): List<Title> {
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
                    mediaType = map["media_type"] as? String
                )
            } catch (e: Exception) { null }
        }
    }

    fun trending(): List<Title> = fetchList("/trending/all/week?api_key=$apiKey")
    fun topRated(): List<Title> = fetchList("/movie/top_rated?api_key=$apiKey")
    fun popularMovies(): List<Title> = fetchList("/movie/popular?api_key=$apiKey")
    fun discoverByGenre(genreId: Int): List<Title> = fetchList("/discover/movie?api_key=$apiKey&with_genres=$genreId")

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
            try {
                val mediaType = map["media_type"] as? String
                if (mediaType !in listOf("movie", "tv")) return@mapNotNull null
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
                    mediaType = mediaType
                )
            } catch (e: Exception) { null }
        }
    }
}

/** Convenience alias so UI code can import app.bizflix.tv.tmdb.Title. */
typealias Title = TmdbApi.Title