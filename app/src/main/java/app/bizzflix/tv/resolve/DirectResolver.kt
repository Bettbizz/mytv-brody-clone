package app.bizzflix.tv.resolve

import app.bizzflix.tv.sources.StreamUrl

/**
 * Decides whether a resolved URL can be handed straight to ExoPlayer.
 *
 * A source may return a direct playlist/file or an embed page. Anything ending in a media
 * extension (or a master playlist) is playable; known file hosts are also accepted because
 * their watch URLs redirect to media.
 */
object DirectResolver {

    private val directHostPatterns = listOf(
        "mixdrop.to", "mixdrop.co", "mixdrop.sx",
        "streamtape.com", "streamtape.to", "streamtape.cc",
        "voe.sx", "voe.to",
        "dood.so", "dood.watch", "doodstream.com",
        "filemoon.sx", "filemoon.to",
        "streamwish.com", "streamwish.to",
        "upstream.to", "upstream.vip",
        "vidhide.com", "vidhidepro.com",
        "filelions.to", "filelions.com",
        "megacloud.tv", "megacloud.org"
    )

    /** Media extensions / markers that ExoPlayer can open without a WebView. */
    private val mediaMarkers = listOf(
        ".m3u8", ".mp4", ".m4v", ".mpd", ".webm", ".mkv",
        "/master.", "/playlist.", "manifest.mpd"
    )

    fun isDirectUrl(url: String): Boolean {
        val lower = url.lowercase()
        if (!lower.startsWith("http")) return false
        if (mediaMarkers.any { lower.contains(it) }) return true
        return directHostPatterns.any { lower.contains(it) }
    }

    fun resolveDirect(url: String, referer: String? = null): StreamUrl? {
        if (!isDirectUrl(url)) return null
        return StreamUrl(
            url = url,
            sourceName = "Direct",
            referer = referer,
            origin = referer?.let { runCatching { "https://${java.net.URI(it).host}" }.getOrNull() },
            userAgent = "Mozilla/5.0 (Linux; Android 10; TV) AppleWebKit/537.36",
            isDirect = true
        )
    }
}
