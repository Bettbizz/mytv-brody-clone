package app.bizflix.tv.playback

import app.bizflix.tv.sources.VixSrcSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * VixSrc is the only provider that needs no WebView: three plain HTTP calls (~2.5 s on the TV
 * network) yield the master playlist URL directly. Audio tracks include English (the first
 * track is Italian and marked default, so the player must prefer `en`).
 */
class VixSrcProvider(
    private val source: VixSrcSource = VixSrcSource()
) : PlaybackProvider {
    override val id = "vixsrc"
    override val displayName = "VixSrc"
    override val native = true

    override suspend fun resolve(request: ResolveRequest): List<StreamCandidate> =
        withContext(Dispatchers.IO) {
            if (request.queryOverride != null || request.tmdbId <= 0) return@withContext emptyList()
            source.resolve(
                request.tmdbId,
                request.isSeries,
                request.season,
                request.episode,
                null
            ).map { s ->
                StreamCandidate(
                    url = s.url,
                    source = id,
                    mime = s.mimeType ?: "application/x-mpegURL",
                    referer = s.referer,
                    origin = s.origin,
                    userAgent = s.userAgent,
                    cookie = s.cookie,
                    isDirect = true,
                    audio = listOf("it", "en")
                )
            }
        }
}
