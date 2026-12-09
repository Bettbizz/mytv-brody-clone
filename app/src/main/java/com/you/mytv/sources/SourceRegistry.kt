package com.you.mytv.sources

/**
 * Registry of streaming sources (compiled defaults).
 * In Brody's TV, this list comes from remote config; here we ship a static list.
 */
object SourceRegistry {

    val movieSources: List<Source> = listOf(
        MovixSource(),
        CinecalidadSource()
    )

    val seriesSources: List<Source> = listOf(
        MovixSource(),
        CinecalidadSource()
    )
}

/**
 * MovixSource - queries the Movix API (one of the JSON APIs Brody's TV uses).
 * Endpoint pattern: https://movix-api.example.com/v1/movie/{tmdbId}
 */
class MovixSource : Source {
    override val name = "Movix"

    override fun resolve(
        tmdbId: Int,
        isSeries: Boolean,
        season: Int?,
        episode: Int?,
        queryOverride: String?
    ): List<StreamUrl> {
        // TODO: Implement actual Movix API call
        // For now, return empty list - real implementation would:
        // 1. Call Movix API with TMDB ID
        // 2. Parse embed URLs
        // 3. Return StreamUrl objects
        return emptyList()
    }
}

/**
 * CinecalidadSource - regex scrapes Cinecalidad (an embed scraper source).
 */
class CinecalidadSource : Source {
    override val name = "Cinecalidad"

    override fun resolve(
        tmdbId: Int,
        isSeries: Boolean,
        season: Int?,
        episode: Int?,
        queryOverride: String?
    ): List<StreamUrl> {
        // TODO: Implement actual scraping logic
        // For now, return empty list
        return emptyList()
    }
}