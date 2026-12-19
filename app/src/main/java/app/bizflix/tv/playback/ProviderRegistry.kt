package app.bizflix.tv.playback

/**
 * Ordered provider chain. Native resolvers run first (fast, no WebView); embed providers are
 * sniffed in order behind them. The resolver stops at the first verified playable stream.
 */
object ProviderRegistry {
    private val vixSrc = VixSrcProvider()
    private val vidLink = VidLinkProvider()
    private val cineSrc = CineSrcProvider()
    private val vidFast = VidFastProvider()
    private val vidUp = VidUpProvider()
    private val vidRock = VidRockProvider()

    /** Order matters: native resolvers first, then WebView sniff providers. */
    val providers: List<PlaybackProvider> = listOf(
        vixSrc,
        vidLink,
        cineSrc,
        vidFast,
        vidUp,
        vidRock
    )

    val native: List<PlaybackProvider> = providers.filter { it.native }
    val embed: List<PlaybackProvider> = providers.filterNot { it.native }

    fun byId(id: String): PlaybackProvider? = providers.firstOrNull { it.id.equals(id, ignoreCase = true) }
}
