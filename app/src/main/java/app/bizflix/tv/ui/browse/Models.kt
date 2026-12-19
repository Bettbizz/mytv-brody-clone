package app.bizflix.tv.ui.browse

import app.bizflix.tv.data.Library
import app.bizflix.tv.tmdb.Title

enum class TileKind { LANDSCAPE, POSTER, TOP10, CHANNEL, HUB }

/** Sections switched by the left sidebar. */
enum class Section { HOME, MOVIES, SERIES, ANIMATION, KIDS, LIVE, LIST }

/** What the billboard shows while a tile has focus. */
data class Hero(
    val key: String,
    val title: String,
    val overview: String = "",
    val meta: List<String> = emptyList(),
    val match: Int? = null,
    val backdropUrl: String? = null,
    /** Centered artwork used when there is no backdrop (live channel logos). */
    val artUrl: String? = null,
    val tmdbId: Int? = null,
    val isTv: Boolean = false,
    val badge: String? = null,
    val onPlay: (() -> Unit)? = null,
    val onInfo: (() -> Unit)? = null,
    val saved: Library.Saved? = null,
    val year: Int? = null,
    val genres: List<String> = emptyList(),
    val originalLanguage: String? = null
)

data class Tile(
    val key: String,
    val kind: TileKind,
    val imageUrl: String?,
    val title: String,
    val rank: Int = 0,
    val progress: Float = 0f,
    val hero: Hero,
    val onClick: () -> Unit
)

data class RowSpec(
    val id: String,
    val title: String,
    val tiles: List<Tile>,
    val sections: Set<Section> = setOf(Section.HOME)
)

/** Everything a screen can ask the host to do. */
class Actions(
    val openDetails: (Title) -> Unit,
    val play: (title: Title, season: Int, episode: Int) -> Unit,
    val playLive: (provider: String, index: Int, name: String) -> Unit,
    val search: () -> Unit = {},
    val openLiveHub: () -> Unit = {},
    val openLiveChannels: () -> Unit = {},
    val openSportsBoard: () -> Unit = {},
    val openLiveSports: () -> Unit = {},
    val openSettings: () -> Unit = {},
    val openCatalog: (isTv: Boolean) -> Unit = {},
    val openChannels247: () -> Unit = {},
    /** Opens the Live TV hub already filtered to the 24/7 Kids channels. */
    val openKids247: () -> Unit = {}
)

private val WS = Regex("\\s+")

private fun typeLabel(t: Title) = if (t.isTv) "Series" else "Movie"

fun Title.toHero(actions: Actions, season: Int = 1, episode: Int = 1): Hero {
    val title = this
    val meta = buildList {
        title.year?.let { add(it.toString()) }
        add(typeLabel(title))
        title.genreNames.take(2).forEach { add(it) }
    }
    return Hero(
        key = "${if (isTv) "tv" else "m"}_$id",
        title = name,
        overview = WS.replace(overview.orEmpty(), " ").trim(),
        meta = meta,
        match = runCatching { Library.matchScore(title) }.getOrNull() ?: title.matchPercent,
        backdropUrl = app.bizflix.tv.tmdb.TmdbApi.image(backdropPath ?: posterPath, "w780"),
        tmdbId = id,
        isTv = isTv,
        year = year,
        genres = genreNames,
        originalLanguage = originalLanguage,
        onPlay = { actions.play(title, season, episode) },
        onInfo = { actions.openDetails(title) },
        saved = Library.savedFrom(title)
    )
}

fun Title.toTile(
    kind: TileKind,
    actions: Actions,
    rank: Int = 0,
    progress: Float = 0f,
    season: Int = 1,
    episode: Int = 1,
    playOnClick: Boolean = false
): Tile {
    val title = this
    val image = when (kind) {
        TileKind.LANDSCAPE -> app.bizflix.tv.tmdb.TmdbApi.image(backdropPath ?: posterPath, "w500")
        else -> app.bizflix.tv.tmdb.TmdbApi.image(posterPath ?: backdropPath, "w342")
    }
    return Tile(
        key = "${kind.name}_${if (isTv) "tv" else "m"}_$id",
        kind = kind,
        imageUrl = image,
        title = name,
        rank = rank,
        progress = progress,
        hero = toHero(actions, season, episode),
        onClick = { if (playOnClick) actions.play(title, season, episode) else actions.openDetails(title) }
    )
}
