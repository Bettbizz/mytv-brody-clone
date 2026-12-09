package app.bizzflix.tv.sources

/** Interface for a streaming source: given a TMDB ID, return playable stream URLs. */
interface Source {
    val name: String
    fun resolve(
        tmdbId: Int,
        isSeries: Boolean,
        season: Int?,
        episode: Int?,
        queryOverride: String?
    ): List<StreamUrl>
}