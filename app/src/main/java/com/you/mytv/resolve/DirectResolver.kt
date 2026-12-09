package com.you.mytv.resolve

import com.you.mytv.sources.StreamUrl

/**
 * Direct extraction for known file hosts (mixdrop, streamtape, voe, dood, filemoon, etc.).
 * Returns a StreamUrl with appropriate headers if the URL is a direct playable link.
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

    fun isDirectUrl(url: String): Boolean {
        return directHostPatterns.any { url.contains(it, ignoreCase = true) }
    }

    fun resolveDirect(url: String, referer: String? = null): StreamUrl? {
        if (!isDirectUrl(url)) return null
        return StreamUrl(
            url = url,
            sourceName = "Direct",
            referer = referer,
            origin = referer?.let { "https://${java.net.URI(it).host}" },
            userAgent = "Mozilla/5.0 (Linux; Android 10; TV) AppleWebKit/537.36",
            isDirect = true
        )
    }
}