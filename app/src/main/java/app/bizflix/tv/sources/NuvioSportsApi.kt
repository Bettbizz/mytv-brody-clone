package app.bizflix.tv.sources

import android.util.Log
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/** Read-only bridge to the LAN Nuvio addon. */
object NuvioSportsApi {
    private const val TAG = "NuvioSports"
    private const val BASE = "http://192.168.3.13:7000"
    private val client = OkHttpClient.Builder().connectTimeout(5, TimeUnit.SECONDS).readTimeout(12, TimeUnit.SECONDS).build()
    private val gson = Gson()

    data class Match(val id: String = "", val title: String = "", val category: String = "", val league: String = "", val date: String? = null, val status: String = "", val score: String? = null, val clock: String? = null, val sources: List<Source> = emptyList()) {
        val isLive get() = status.equals("live", true)
    }
    data class Source(val source: String? = null, val id: String? = null)

    suspend fun fetchMatches(): List<Match> = withContext(Dispatchers.IO) {
        runCatching {
            val req = Request.Builder().url("$BASE/api/matches").get().build()
            client.newCall(req).execute().use { response ->
                if (!response.isSuccessful) return@use emptyList()
                val type = object : TypeToken<List<Match>>() {}.type
                gson.fromJson<List<Match>>(response.body?.string().orEmpty(), type).orEmpty()
                    .filter { it.id.isNotBlank() && it.title.isNotBlank() && it.sources.isNotEmpty() }
                    .filter { it.isLive || it.status.equals("upcoming", true) }
                    .take(300)
            }
        }.onFailure { Log.w(TAG, "match feed: ${it.message}") }.getOrDefault(emptyList())
    }

    suspend fun resolveMatch(id: String): StreamUrl? = withContext(Dispatchers.IO) {
        runCatching {
            val url = "$BASE/stream/tv/nuvio_sport_${URLEncoder.encode(id, "UTF-8")}.json"
            val req = Request.Builder().url(url).get().build()
            client.newCall(req).execute().use { response ->
                if (!response.isSuccessful) return@use null
                val root = gson.fromJson(response.body?.string().orEmpty(), Map::class.java)
                val rows = root["streams"] as? List<*> ?: return@use null
                rows.asSequence().mapNotNull { it as? Map<*, *> }.mapNotNull { row ->
                    val streamUrl = row["url"] as? String ?: return@mapNotNull null
                    StreamUrl(streamUrl, row["name"] as? String ?: "Nuvio", isDirect = true, mimeType = if (streamUrl.contains("m3u8", true)) "application/x-mpegURL" else null)
                }.firstOrNull()
            }
        }.onFailure { Log.w(TAG, "stream resolve: ${it.message}") }.getOrNull()
    }
}
