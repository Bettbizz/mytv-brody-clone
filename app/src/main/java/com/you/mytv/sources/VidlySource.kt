package com.you.mytv.sources

import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/**
 * Vidly (https://vidly.pro) exposes a server-rendered watch page that already contains a
 * direct HLS playlist URL. No JavaScript, no signatures, no cookies: one GET + one regex.
 *
 *   movie: https://vidly.pro/movie/{tmdbId}
 *   tv:    https://vidly.pro/tv/{tmdbId}/{season}/{episode}
 *
 * The playlist host requires the Vidly page as Referer; that is carried on StreamUrl and
 * applied to every ExoPlayer request by PlayerActivity.
 */
class VidlySource : Source {

    override val name = "Vidly"

    private val client = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    // Matches absolute playlist URLs in the page, including JSON-escaped slashes.
    private val absoluteM3u8 = Regex("""https?://[^"'\s\\<>]+\.m3u8[^"'\s\\<>]*""")
    private val relativeM3u8 = Regex("""["'](/[^"']+\.m3u8[^"']*)["']""")

    override fun resolve(
        tmdbId: Int,
        isSeries: Boolean,
        season: Int?,
        episode: Int?,
        queryOverride: String?
    ): List<StreamUrl> {
        if (tmdbId <= 0) return emptyList()

        val page = when {
            isSeries -> "https://vidly.pro/tv/$tmdbId/${season ?: 1}/${episode ?: 1}"
            else -> "https://vidly.pro/movie/$tmdbId"
        }
        val request = Request.Builder()
            .url(page)
            .header("User-Agent", USER_AGENT)
            .header("Referer", "https://vidly.pro/")
            .header("Accept", "text/html,application/xhtml+xml")
            .build()

        val html = try {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return emptyList()
                response.body?.string() ?: return emptyList()
            }
        } catch (e: Exception) {
            return emptyList()
        }

        val urls = LinkedHashSet<String>()
        absoluteM3u8.findAll(html).forEach { match ->
            urls += match.value.replace("\\/", "/")
        }
        relativeM3u8.findAll(html).forEach { match ->
            urls += "https://vidly.pro" + match.groupValues[1].replace("\\/", "/")
        }

        return urls.map { url ->
            StreamUrl(
                url = url,
                sourceName = name,
                referer = "https://vidly.pro/",
                origin = "https://vidly.pro",
                userAgent = USER_AGENT,
                isDirect = true
            )
        }
    }

    companion object {
        const val USER_AGENT =
            "Mozilla/5.0 (Linux; Android 10; TV) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
    }
}
