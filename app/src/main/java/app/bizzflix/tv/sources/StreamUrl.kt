package app.bizzflix.tv.sources

/** A resolved stream URL with metadata needed for playback (headers, referer, etc.). */
data class StreamUrl(
    val url: String,
    val sourceName: String,
    val referer: String? = null,
    val origin: String? = null,
    val userAgent: String? = null,
    val cookie: String? = null,
    val isDirect: Boolean = false,
    /** Explicit container hint, e.g. application/x-mpegURL for playlists whose URL has no .m3u8. */
    val mimeType: String? = null
)
