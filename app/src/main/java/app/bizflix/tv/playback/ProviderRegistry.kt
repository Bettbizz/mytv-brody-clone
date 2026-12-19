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

    /**
     * Providers used by the "Auto" setting. Native VixSrc/VidLink are fast on this TV; VidUp is
     * kept as the fallback for titles the native pair does not carry. VidUp alone is still
     * selectable explicitly in Settings.
     */
    val autoProviders: List<PlaybackProvider> = listOf(vixSrc, vidLink, vidUp)
    val autoIds: Set<String> = autoProviders.map { it.id }.toSet()

    /** Provider ids offered in Settings (Auto is handled separately). */
    val selectableIds: List<String> = providers.map { it.id }

    fun label(id: String): String = when (id) {
        "auto" -> "Auto (fast)"
        else -> byId(id)?.displayName ?: id.replaceFirstChar { it.uppercase() }
    }

    val native: List<PlaybackProvider> = providers.filter { it.native }
    val embed: List<PlaybackProvider> = providers.filterNot { it.native }

    fun byId(id: String): PlaybackProvider? = providers.firstOrNull { it.id.equals(id, ignoreCase = true) }
}
