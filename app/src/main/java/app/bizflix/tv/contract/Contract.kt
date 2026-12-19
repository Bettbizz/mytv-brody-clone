package app.bizflix.tv.contract

/**
 * Stable launcher <-> Bizflix integration surface. Everything here is optional for normal use:
 * Bizflix still launches from any Android TV home screen, and the launcher simply uses these
 * explicit entry points when it is installed.
 */
object Contract {
    const val VERSION = 1
    const val PKG = "app.bizflix.tv"
    const val LAUNCHER_PKG = "app.tvhome.launcher"

    /** Launcher -> RouterActivity. */
    const val ACTION_OPEN = "app.bizflix.tv.OPEN"

    /** Bizflix -> launcher (PiP mirror); unchanged. */
    const val ACTION_PLAY_INFO = "app.bizflix.tv.PLAY_INFO"
    /** Launcher -> Bizflix (resume position when leaving the PiP card); unchanged. */
    const val ACTION_SET_POSITION = "app.bizflix.tv.SET_POSITION"

    /** content://authority/<name> */
    const val AUTHORITY = "app.bizflix.tv.library"

    // Router types
    const val TYPE_HOME = "home"
    const val TYPE_DETAILS = "details"
    const val TYPE_PLAYER = "player"
    const val TYPE_SEARCH = "search"
    const val TYPE_CATALOG = "catalog"
    const val TYPE_SPORTS = "sports"
    const val TYPE_LIVE = "live"
    const val TYPE_CHANNELS247 = "channels247"
    const val TYPE_CONTINUE = "continue"
    const val TYPE_MYLIST = "mylist"
    const val TYPE_SETTINGS = "settings"

    // Router extras
    const val EXTRA_TYPE = "type"
    const val EXTRA_TAB = "tab"
    const val EXTRA_QUERY = "query"
    const val EXTRA_MODE = "mode"
    const val EXTRA_TMDB_ID = "tmdbId"
    const val EXTRA_IS_SERIES = "isSeries"
    const val EXTRA_TITLE = "title"
    const val EXTRA_SEASON = "season"
    const val EXTRA_EPISODE = "episode"
    const val EXTRA_YEAR = "year"
    const val EXTRA_POSTER = "poster"
    const val EXTRA_BACKDROP = "backdrop"
    const val EXTRA_OVERVIEW = "overview"
    const val EXTRA_VOTE = "vote"
    const val EXTRA_POSITION_MS = "positionMs"

    // Library provider names
    const val LIB_CONTINUE = "continue"
    const val LIB_MYLIST = "mylist"
    const val LIB_TRENDING = "trending"
    const val LIB_RECENT_CHANNELS = "recent_channels"
    const val LIB_FAVORITE_CHANNELS = "favorite_channels"
    const val LIB_LIVE_STATE = "live_state"
}
