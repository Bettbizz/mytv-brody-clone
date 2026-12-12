package app.bizflix.tv.sources

/**
 * Registry of streaming sources.
 *
 * Brody's TV builds this list from remote config. Here it is static and ordered:
 *  1. Direct resolvers (return a playable HLS/MP4 URL immediately).
 *  2. Embed resolvers (return an HTML player page; PlayerActivity loads it in the hidden
 *     WebView and sniffs the real playlist out of the page's own player).
 *
 * Source URL templates come from the Brody APK / worker-config.json. Sites move often, so
 * every resolver is best-effort and the player simply moves on to the next one.
 */
object SourceRegistry {

    /** Sources that return a playable URL directly. */
    val directSources: List<Source> = listOf(
        VidlySource(),
        VixSrcSource(),
        LiveTvSource()
    )

    /** Sources that return an embed page which must be sniffed in a WebView. */
    val embedSources: List<Source> = listOf(
        // Brody's own API: the freshest set of players, usually the first page that works.
        MovixSource(),
        EmbedSource("VidFast", "https://vidfast.pro/movie/{id}", "https://vidfast.pro/tv/{id}/{s}/{e}"),
        EmbedSource("Mapple", "https://mapple.uk/watch/movie/{id}", "https://mapple.uk/watch/tv/{id}/{s}-{e}"),
        EmbedSource("VidNest", "https://vidnest.fun/movie/{id}", "https://vidnest.fun/tv/{id}/{s}/{e}"),
        EmbedSource("VsEmbed", "https://vsembed.ru/embed/movie/{id}", "https://vsembed.ru/embed/tv/{id}/{s}/{e}"),
        EmbedSource("VidUp", "https://vidup.to/movie/{id}", "https://vidup.to/tv/{id}/{s}/{e}"),
        EmbedSource("Watched", "https://watched.cx/movie/{id}", "https://watched.cx/tv/{id}/{s}/{e}"),
        EmbedSource("Dexter", "https://dexter.pw/movie/{id}", "https://dexter.pw/tv/{id}/{s}/{e}"),
        // Extra coverage for African/international titles.
        EmbedSource("Cuei", "https://ci-player.com/movie/{id}", "https://ci-player.com/tv/{id}/{s}/{e}"),
        EmbedSource("Fembed", "https://fembed.to/movie/{id}", "https://fembed.to/tv/{id}/{s}/{e}"),
        EmbedSource("Oload", "https://oload.to/movie/{id}", "https://oload.to/tv/{id}/{s}/{e}"),
        EmbedSource("Streamtape", "https://streamtape.com/movie/{id}", "https://streamtape.com/tv/{id}/{s}/{e}"),
        EmbedSource("TheStream", "https://thestream.re/movie/{id}", "https://thestream.re/tv/{id}/{s}/{e}")
    )

    val movieSources: List<Source> = directSources + embedSources
    val seriesSources: List<Source> = directSources + embedSources

    /**
     * Play order for one title. Remembered-for-this-title first, then the source that already
     * worked this session, then Movix (fastest direct API), healthy direct resolvers, embeds,
     * and finally sources that have been failing recently (retried after a cool-down).
     */
    fun ordered(isSeries: Boolean, remembered: String?, session: String?): List<Source> {
        val all = if (isSeries) seriesSources else movieSources
        fun rank(s: Source): Int = when {
            s.name == remembered -> 0
            s.name == session -> 1
            s.name == "Movix" -> 2
            s is EmbedSource -> 4
            else -> 3
        }
        return all.sortedWith(
            compareBy<Source> { if (SourceHealth.isCoolingDown(it.name)) 1 else 0 }
                .thenBy { rank(it) }
                .thenByDescending { SourceHealth.score(it.name) }
        )
    }
}

/**
 * A source that is just a URL template. The page itself contains the player; the sniffer
 * extracts the playlist. `{id}`, `{s}` and `{e}` are substituted at resolve time.
 */
class EmbedSource(
    override val name: String,
    private val movieTemplate: String,
    private val seriesTemplate: String
) : Source {

    override fun resolve(
        tmdbId: Int,
        isSeries: Boolean,
        season: Int?,
        episode: Int?,
        queryOverride: String?
    ): List<StreamUrl> {
        if (tmdbId <= 0) return emptyList()
        val template = if (isSeries) seriesTemplate else movieTemplate
        val url = template
            .replace("{id}", tmdbId.toString())
            .replace("{s}", (season ?: 1).toString())
            .replace("{e}", (episode ?: 1).toString())
        val referer = runCatching { "https://${java.net.URI(url).host}/" }.getOrNull()
        return listOf(
            StreamUrl(
                url = url,
                sourceName = name,
                referer = referer,
                origin = referer?.trimEnd('/'),
                userAgent = VidlySource.USER_AGENT,
                isDirect = false
            )
        )
    }
}