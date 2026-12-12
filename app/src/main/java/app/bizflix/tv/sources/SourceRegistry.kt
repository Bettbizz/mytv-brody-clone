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
        EmbedSource("TheStream", "https://thestream.re/movie/{id}", "https://thestream.re/tv/{id}/{s}/{e}"),

        // ---- Large TMDB-based embed catalog (breadth first, pruned by SourceHealth) ----
        EmbedSource("VidSrcTo", "https://vidsrc.to/embed/movie/{id}", "https://vidsrc.to/embed/tv/{id}/{s}/{e}"),
        EmbedSource("VidSrcMe", "https://vidsrc.me/embed/movie?tmdb={id}", "https://vidsrc.me/embed/tv?tmdb={id}&season={s}&episode={e}"),
        EmbedSource("VidSrcXyz", "https://vidsrc.xyz/embed/movie?tmdb={id}", "https://vidsrc.xyz/embed/tv?tmdb={id}&season={s}&episode={e}"),
        EmbedSource("VidSrcPro", "https://vidsrc.pro/embed/movie/{id}", "https://vidsrc.pro/embed/tv/{id}/{s}/{e}"),
        EmbedSource("VidSrcCc", "https://vidsrc.cc/v2/embed/movie/{id}", "https://vidsrc.cc/v2/embed/tv/{id}/{s}/{e}"),
        EmbedSource("VidSrcIn", "https://vidsrc.in/embed/movie/{id}", "https://vidsrc.in/embed/tv/{id}/{s}/{e}"),
        EmbedSource("VidSrcPm", "https://vidsrc.pm/embed/movie/{id}", "https://vidsrc.pm/embed/tv/{id}/{s}/{e}"),
        EmbedSource("VidSrcVip", "https://vidsrc.vip/embed/movie/{id}", "https://vidsrc.vip/embed/tv/{id}/{s}/{e}"),
        EmbedSource("VidSrcIcu", "https://vidsrc.icu/embed/movie/{id}", "https://vidsrc.icu/embed/tv/{id}/{s}/{e}"),
        EmbedSource("VidSrcDev", "https://vidsrc.dev/embed/movie/{id}", "https://vidsrc.dev/embed/tv/{id}/{s}/{e}"),
        EmbedSource("VidSrcRip", "https://vidsrc.rip/embed/movie/{id}", "https://vidsrc.rip/embed/tv/{id}/{s}/{e}"),
        EmbedSource("VidSrcWtf", "https://vidsrc.wtf/api/1/movie/?id={id}", "https://vidsrc.wtf/api/1/tv/?id={id}&s={s}&e={e}"),
        EmbedSource("TwoEmbedCc", "https://www.2embed.cc/embed/{id}", "https://www.2embed.cc/embedtv/{id}&s={s}&e={e}"),
        EmbedSource("TwoEmbedTo", "https://www.2embed.to/embed/tmdb/movie?id={id}", "https://www.2embed.to/embed/tmdb/tv?id={id}&s={s}&e={e}"),
        EmbedSource("EmbedSu", "https://embed.su/embed/movie/{id}", "https://embed.su/embed/tv/{id}/{s}/{e}"),
        EmbedSource("MultiEmbed", "https://multiembed.mov/?video_id={id}&tmdb=1", "https://multiembed.mov/?video_id={id}&tmdb=1&s={s}&e={e}"),
        EmbedSource("VidLink", "https://vidlink.pro/movie/{id}", "https://vidlink.pro/tv/{id}/{s}/{e}"),
        EmbedSource("MoviesApi", "https://moviesapi.club/movie/{id}", "https://moviesapi.club/tv/{id}-{s}-{e}"),
        EmbedSource("Smashy", "https://player.smashy.stream/movie/{id}", "https://player.smashy.stream/tv/{id}?s={s}&e={e}"),
        EmbedSource("AutoEmbed", "https://autoembed.co/movie/tmdb/{id}", "https://autoembed.co/tv/tmdb/{id}-{s}-{e}"),
        EmbedSource("Movies111", "https://111movies.com/movie/{id}", "https://111movies.com/tv/{id}/{s}/{e}"),
        EmbedSource("VidBinge", "https://vidbinge.com/movie/{id}", "https://vidbinge.com/tv/{id}/{s}/{e}"),
        EmbedSource("Videasy", "https://videasy.net/v2/movie/{id}", "https://videasy.net/v2/tv/{id}/{s}/{e}"),
        EmbedSource("Flicky", "https://flicky.host/embed/movie/{id}", "https://flicky.host/embed/tv/{id}/{s}/{e}"),
        EmbedSource("Vidora", "https://vidora.su/movie/{id}", "https://vidora.su/tv/{id}/{s}/{e}"),
        EmbedSource("VidFastIn", "https://vidfast.in/movie/{id}", "https://vidfast.in/tv/{id}/{s}/{e}"),
        EmbedSource("SuperEmbed", "https://superembed.tv/?tmdb={id}", "https://superembed.tv/?tmdb={id}&s={s}&e={e}"),
        EmbedSource("VidPlus", "https://vidplus.to/movie/{id}", "https://vidplus.to/tv/{id}/{s}/{e}"),
        EmbedSource("VidZee", "https://vidzee.wtf/movie/{id}", "https://vidzee.wtf/tv/{id}/{s}/{e}"),
        EmbedSource("WebFlix", "https://webflix.today/embed/movie/{id}", "https://webflix.today/embed/tv/{id}/{s}/{e}"),
        EmbedSource("Xprime", "https://xprime.tv/watch/movie/{id}", "https://xprime.tv/watch/tv/{id}/{s}/{e}")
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