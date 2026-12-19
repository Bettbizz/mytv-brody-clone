package app.bizflix.tv.playback

import app.bizflix.tv.sources.StreamUrl

/** Subtitle track advertised by a provider (direct .vtt/.srt URL). */
data class Subtitle(val lang: String, val label: String, val url: String)

/** Everything a provider needs to find a stream for one title or episode. */
data class ResolveRequest(
    val tmdbId: Int,
    val imdbId: String? = null,
    val isSeries: Boolean = false,
    val season: Int = 1,
    val episode: Int = 1,
    val title: String = "",
    val year: Int = 0,
    val queryOverride: String? = null
) {
    val key: String
        get() = if (isSeries) "tv:$tmdbId:$season:$episode" else "movie:$tmdbId"
}

/** One playable candidate. Mirrors [StreamUrl] so existing player code can consume it directly. */
data class StreamCandidate(
    val url: String,
    val source: String,
    val mime: String = "",
    val referer: String? = null,
    val origin: String? = null,
    val userAgent: String? = null,
    val cookie: String? = null,
    val isDirect: Boolean = false,
    val quality: String = "",
    val isLive: Boolean = false,
    val subtitles: List<Subtitle> = emptyList(),
    val audio: List<String> = emptyList()
) {
    fun toStreamUrl(): StreamUrl = StreamUrl(
        url = url,
        sourceName = source,
        referer = referer,
        origin = origin,
        userAgent = userAgent,
        cookie = cookie,
        isDirect = isDirect,
        mimeType = mime.ifEmpty { null }
    )
}

/**
 * A replaceable playback source.
 *
 * [native] = true means plain HTTP (cheap, no WebView). False means the stream is discovered by
 * loading the provider's embed page in the hidden sniffer WebView.
 */
interface PlaybackProvider {
    val id: String
    val displayName: String
    val native: Boolean

    /** Default per-provider budget used by [PlaybackResolver]. */
    val timeoutMs: Long
        get() = if (native) 8_000L else 22_000L

    suspend fun resolve(request: ResolveRequest): List<StreamCandidate>
}
