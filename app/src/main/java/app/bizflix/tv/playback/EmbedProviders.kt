package app.bizflix.tv.playback

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Base for providers whose stream is found by loading an embed page in the hidden WebView
 * sniffer. [resolve] only builds the page URL and headers; the player does the sniffing and
 * reports success/failure back to the resolver for health ordering.
 */
abstract class EmbedProvider(
    override val id: String,
    override val displayName: String,
    private val movieTemplate: String,
    private val seriesTemplate: String,
    override val timeoutMs: Long = 22_000L
) : PlaybackProvider {
    override val native = false

    override suspend fun resolve(request: ResolveRequest): List<StreamCandidate> = withContext(Dispatchers.IO) {
        if (request.queryOverride != null || request.tmdbId <= 0) return@withContext emptyList()
        val url = (if (request.isSeries) seriesTemplate else movieTemplate)
            .replace("{id}", request.tmdbId.toString())
            .replace("{s}", request.season.coerceAtLeast(1).toString())
            .replace("{e}", request.episode.coerceAtLeast(1).toString())
        val uri = runCatching { java.net.URI(url) }.getOrNull()
        val origin = uri?.let { u -> listOfNotNull(u.scheme, u.host).joinToString("://") }?.takeIf { it.contains("://") }
        listOf(
            StreamCandidate(
                url = url,
                source = displayName,
                mime = "text/html",
                referer = origin?.let { "$it/" },
                origin = origin,
                userAgent = UA,
                isDirect = false
            )
        )
    }

    companion object {
        const val UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
    }
}

class CineSrcProvider : EmbedProvider(
    id = "cinesrc",
    displayName = "CineSrc",
    movieTemplate = "https://cinesrc.st/embed/movie/{id}",
    seriesTemplate = "https://cinesrc.st/embed/tv/{id}?season={s}&episode={e}"
)

class VidFastProvider : EmbedProvider(
    id = "vidfast",
    displayName = "VidFast",
    movieTemplate = "https://vidfast.pro/movie/{id}/",
    seriesTemplate = "https://vidfast.pro/tv/{id}/{s}/{e}/"
)

class VidUpProvider : EmbedProvider(
    id = "vidup",
    displayName = "VidUp",
    movieTemplate = "https://vidup.to/movie/{id}?autoPlay=true",
    seriesTemplate = "https://vidup.to/tv/{id}/{s}/{e}?autoPlay=true",
    // VidUp protects its player with a heavy client-side VM; on a 1 GB TV WebView it needs
    // more than the old 22 s budget to reach the stream, so give it one longer attempt.
    timeoutMs = 45_000L
)

class VidRockProvider : EmbedProvider(
    id = "vidrock",
    displayName = "VidRock",
    movieTemplate = "https://vidrock.net/movie/{id}",
    seriesTemplate = "https://vidrock.net/tv/{id}/{s}/{e}"
)
