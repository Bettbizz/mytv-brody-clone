package app.bizzflix.tv.tmdb

import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/**
 * TMDB API client with disk cache (OkHttp → files), matching Brody's TV architecture.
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
        val key = Class.forName("app.bizzflix.tv.BuildConfig").getField("TMDB_API_KEY").get(null) as String
        android.util.Log.i("TmdbApi", "API Key loaded: ${key.take(20)}...")
        key
    } catch (e: Exception) {
        android.util.Log.e("TmdbApi", "Failed to load API key", e)
        "" // Fallback: will fail at runtime if not set
    }

    private fun cacheFileFor(url: String): File {
        val digest = MessageDigest.getInstance("SHA-256").digest(url.toByteArray())
        val name = digest.joinToString("") { "%02x".format(it.toInt() and 0xff) }
        return File(cacheDir, name)
    }

    private fun <T> getCachedOrFetch(url: String, type: java.lang.reflect.Type): T {
        val cacheFile = cacheFileFor(url)
        runCatching {
            if (cacheFile.exists() && (System.currentTimeMillis() - cacheFile.lastModified()) < 3600_000) {
                android.util.Log.i("TmdbApi", "Cache hit: $url")
                return gson.fromJson(cacheFile.readText(), type)
            }
        }
        android.util.Log.i("TmdbApi", "Fetching: $url")
        val request = Request.Builder()
            .url(url)
            .addHeader("Authorization", "Bearer $apiKey")
            .addHeader("Accept", "application/json")
            .build()
        val body = client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw RuntimeException("TMDB HTTP ${response.code}")
            response.body?.string() ?: throw RuntimeException("Empty response from TMDB")
        }
        android.util.Log.i("TmdbApi", "Fetched: $url")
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
    }

    data class SeasonInfo(
        val seasonNumber: Int,
        val name: String,
        val overview: String?,
        val airDate: String?,
        val posterPath: String?,
        val episodes: List<EpisodeInfo>
    )

    data class EpisodeInfo(
        val episodeNumber: Int,
        val name: String,
        val overview: String?,
        val airDate: String?,
        val stillPath: String?,
        val voteAverage: Double?
    )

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

    fun getSeasonDetails(tmdbId: Int): List<SeasonInfo> {
        val url = "https://api.themoviedb.org/3/tv/$tmdbId?api_key=$apiKey&language=en-US"
        val json = getCachedOrFetch<Map<String, Any>>(url, object : TypeToken<Map<String, Any>>() {}.type)
        val seasonsData = (json["seasons"] as? List<Map<String, Any>>) ?: return emptyList()
        return seasonsData.mapNotNull { season ->
            try {
                val seasonNumber = (season["season_number"] as? Number)?.toInt() ?: return@mapNotNull null
                if (seasonNumber == 0) return@mapNotNull null // Skip specials
                val epUrl = "https://api.themoviedb.org/3/tv/$tmdbId/season/$seasonNumber?api_key=$apiKey&language=en-US"
                val epJson = getCachedOrFetch<Map<String, Any>>(epUrl, object : TypeToken<Map<String, Any>>() {}.type)
                val episodesData = (epJson["episodes"] as? List<Map<String, Any>>) ?: emptyList()
                val episodes = episodesData.mapNotNull { ep ->
                    try {
                        EpisodeInfo(
                            episodeNumber = (ep["episode_number"] as? Number)?.toInt() ?: return@mapNotNull null,
                            name = (ep["name"] as? String) ?: "",
                            overview = ep["overview"] as? String,
                            airDate = ep["air_date"] as? String,
                            stillPath = ep["still_path"] as? String,
                            voteAverage = (ep["vote_average"] as? Number)?.toDouble()
                        )
                    } catch (e: Exception) { null }
                }
                SeasonInfo(
                    seasonNumber = seasonNumber,
                    name = (season["name"] as? String) ?: "Season $seasonNumber",
                    overview = season["overview"] as? String,
                    airDate = season["air_date"] as? String,
                    posterPath = season["poster_path"] as? String,
                    episodes = episodes
                )
            } catch (e: Exception) { null }
        }
    }
}

/** Convenience alias so UI code can import app.bizzflix.tv.tmdb.Title. */
typealias Title = TmdbApi.Title
