package app.bizflix.tv.sources

import android.util.Log

/**
 * Live TV source: reads M3U playlists from LiveTvRepository (assets/livetv/).
 * Query format: "providerName" or "providerName:channelIndex"
 */
class LiveTvSource : Source {

    override val name = "LiveTV"

    override fun resolve(
        tmdbId: Int,
        isSeries: Boolean,
        season: Int?,
        episode: Int?,
        queryOverride: String?
    ): List<StreamUrl> {
        Log.i("LiveTvSource", "resolve: tmdbId=$tmdbId, queryOverride=$queryOverride")
        val query = queryOverride ?: return emptyList()
        val parts = query.split(':')
        val providerName = parts[0]
        val channelIndex = if (parts.size > 1) parts[1].toIntOrNull() else null

        val channels = LiveTvRepository.getChannels(providerName)
        Log.i("LiveTvSource", "Provider $providerName has ${channels.size} channels")
        if (channels.isEmpty()) {
            Log.w("LiveTvSource", "No channels for provider: $providerName")
            return emptyList()
        }

        val selected = if (channelIndex != null && channelIndex in channels.indices) {
            listOf(channels[channelIndex])
        } else {
            channels
        }

        return selected.map { ch ->
            val mime = when {
                ch.url.contains(".m3u8", true) -> "application/x-mpegURL"
                ch.url.contains(".mpd", true) -> "application/dash+xml"
                else -> null
            }
            Log.i("LiveTvSource", "Channel ${ch.name}: url=${ch.url}, headers=${ch.headers}")
            StreamUrl(
                url = ch.url,
                sourceName = "$providerName:${ch.name}",
                referer = ch.headers["Referer"],
                origin = ch.headers["Origin"],
                userAgent = ch.headers["User-Agent"],
                cookie = ch.headers["Cookie"],
                isDirect = true,
                mimeType = mime
            )
        }
    }

    companion object {
        const val TAG = "LiveTvSource"
    }
}