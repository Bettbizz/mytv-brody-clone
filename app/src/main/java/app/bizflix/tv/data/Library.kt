package app.bizflix.tv.data

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.bizflix.tv.tmdb.Title
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import kotlin.runCatching

/**
 * Everything the app remembers on the device: what you watched, your list, where you stopped,
 * and the settings. Plain SharedPreferences + JSON, no database.
 */
object Library {

    /** A title as stored on disk (enough to draw a card and resume playback). */
    data class Saved(
        val id: Int,
        val name: String,
        val posterPath: String? = null,
        val backdropPath: String? = null,
        val overview: String? = null,
        val year: Int? = null,
        val vote: Double? = null,
        val isTv: Boolean = false,
        val season: Int = 1,
        val episode: Int = 1,
        val ts: Long = 0L,
        val genreIds: List<Int>? = null
    ) {
        fun toTitle(): Title = Title(
            id = id,
            name = name,
            posterPath = posterPath,
            backdropPath = backdropPath,
            overview = overview,
            releaseDate = if (!isTv) year?.let { "$it-01-01" } else null,
            firstAirDate = if (isTv) year?.let { "$it-01-01" } else null,
            voteAverage = vote,
            genreIds = genreIds.orEmpty(),
            mediaType = if (isTv) "tv" else "movie"
        )
    }

    private val gson = Gson()
    private lateinit var prefs: SharedPreferences

    /** Same prefs file, for sibling stores that keep their own keys (e.g. [ChannelFilter]). */
    fun prefsRef(): SharedPreferences = prefs

    /** Bumped on every change so Compose screens that read the list recompose. */
    var version by mutableStateOf(0)
        private set

    // ---- Playback positions (resume) -------------------------------------------------------------

    /** One saved position per movie, one per episode. */
    fun positionKey(tmdbId: Int, isSeries: Boolean, season: Int, episode: Int): String =
        if (isSeries) "pos_${tmdbId}_s${season}_e$episode" else "pos_${tmdbId}_movie"

    fun savedPosition(key: String): Long = prefs.getLong(key, 0L)

    /** Remembers where the viewer stopped; near the end counts as finished and is cleared. */
    fun savePosition(key: String, positionMs: Long, durationMs: Long = 0L) {
        if (positionMs <= 0L) return
        if (durationMs > 0L && positionMs >= durationMs - 20_000L) {
            prefs.edit().remove(key).apply()
            return
        }
        prefs.edit().putLong(key, positionMs).apply()
    }

    fun clearPosition(key: String) {
        prefs.edit().remove(key).apply()
    }

    fun init(context: Context) {
        if (!::prefs.isInitialized) {
            prefs = context.applicationContext.getSharedPreferences("bizflix_library", Context.MODE_PRIVATE)
        }
    }

    // ------------------------------------------------------------------ settings

    object Settings {
        private fun p() = Library.prefs
        var autoPreview: Boolean
            get() = p().getBoolean("auto_preview", true)
            set(v) { p().edit().putBoolean("auto_preview", v).apply(); Library.version++ }
        /** "Auto", "1080p", "720p" or "480p". */
        var quality: String
            get() = p().getString("quality", "Auto") ?: "Auto"
            set(v) { p().edit().putString("quality", v).apply(); Library.version++ }
        var subtitlesOn: Boolean
            get() = p().getBoolean("subtitles_on", false)
            set(v) { p().edit().putBoolean("subtitles_on", v).apply(); Library.version++ }
        var audioLanguage: String
            get() = p().getString("audio_language", "en") ?: "en"
            set(v) { p().edit().putString("audio_language", v).apply(); Library.version++ }
        /** Optional live-scores ticker while watching. */
        var scoresTicker: Boolean
            get() = p().getBoolean("scores_ticker", false)
            set(v) { p().edit().putBoolean("scores_ticker", v).apply(); Library.version++ }
        /** Start the Live TV preview muted (recommended). */
        var previewMuted: Boolean
            get() = p().getBoolean("preview_muted", true)
            set(v) { p().edit().putBoolean("preview_muted", v).apply(); Library.version++ }
        /** Optional user playlist (M3U / Xtream-style get.php URL) added in Settings. */
        var playlistUrl: String
            get() = p().getString("playlist_url", "") ?: ""
            set(v) { p().edit().putString("playlist_url", v.trim()).apply(); Library.version++ }
        /**
         * Optional Nuvio sports addon address (the LAN service that serves `/api/matches` and
         * `/stream/tv/...`). Empty disables the Sports tab's addon feed. Editable in Settings so the
         * same APK works on any TV / network; defaults to the owner's current addon.
         */
        var nuvioSportsUrl: String
            get() = p().getString("nuvio_sports_url", DEF_NUVIO_SPORTS_URL) ?: DEF_NUVIO_SPORTS_URL
            set(v) { p().edit().putString("nuvio_sports_url", v.trim()).apply(); Library.version++ }

        /**
         * Playback provider choice: "auto" (current auto chain = VidUp only) or one of the provider
         * ids in ProviderRegistry ("vidup", "vixsrc", "vidlink", "cinesrc", "vidfast", "vidrock").
         */
        var playbackProvider: String
            get() = p().getString("playback_provider", "auto") ?: "auto"
            set(v) { p().edit().putString("playback_provider", v.trim().lowercase()).apply(); Library.version++ }

        /**
         * Optional external VidUp resolver (e.g. http://192.168.3.13:7860). When set, the TV asks
         * the server for the stream URL first and only falls back to the slow on-TV WebView if the
         * resolver is unreachable or fails.
         */
        var vidupResolverUrl: String
            get() = p().getString("vidup_resolver_url", "") ?: ""
            set(v) { p().edit().putString("vidup_resolver_url", v.trim()).apply(); Library.version++ }
    }

    const val DEF_NUVIO_SPORTS_URL = "http://192.168.3.13:7000"

    // ------------------------------------------------------------------ lists

    private fun readList(key: String): MutableList<Saved> {
        val json = prefs.getString(key, null) ?: return mutableListOf()
        return runCatching {
            gson.fromJson<MutableList<Saved>>(json, object : TypeToken<MutableList<Saved>>() {}.type)
        }.getOrNull() ?: mutableListOf()
    }

    private fun writeList(key: String, list: List<Saved>) {
        prefs.edit().putString(key, gson.toJson(list)).apply()
        version++
    }

    /** Continue Watching: most recent first, capped at 30. */
    var continueWatching: MutableList<Saved>
        get() = readList("continue_watching")
        set(v) = writeList("continue_watching", v.take(30))

    /** My List: user-curated, no cap. */
    var myList: MutableList<Saved>
        get() = readList("my_list")
        set(v) = writeList("my_list", v)

    // ------------------------------------------------------------------ search history

    /** Recent search terms, most recent first. */
    var searchHistory: MutableList<String>
        get() {
            val json = prefs.getString("search_history", null) ?: return mutableListOf()
            return runCatching {
                gson.fromJson<MutableList<String>>(json, object : TypeToken<MutableList<String>>() {}.type)
            }.getOrNull() ?: mutableListOf()
        }
        set(v) { prefs.edit().putString("search_history", gson.toJson(v)).apply(); version++ }

    fun addSearch(term: String) {
        val t = term.trim()
        if (t.length < 2) return
        val list = searchHistory.toMutableList()
        list.removeAll { it.equals(t, ignoreCase = true) }
        list.add(0, t)
        searchHistory = list.take(20).toMutableList()
    }

    // ------------------------------------------------------------------ live channels

    /** A live channel as stored for favourites / last watched (provider + index into its playlist). */
    data class ChannelFav(
        val provider: String,
        val index: Int,
        val name: String,
        val logo: String? = null,
        val group: String? = null,
        val ts: Long = 0L
    )

    private fun readChannelList(key: String): MutableList<ChannelFav> {
        val json = prefs.getString(key, null) ?: return mutableListOf()
        return runCatching {
            gson.fromJson<MutableList<ChannelFav>>(json, object : TypeToken<MutableList<ChannelFav>>() {}.type)
        }.getOrNull() ?: mutableListOf()
    }

    private fun writeChannelList(key: String, list: List<ChannelFav>) {
        prefs.edit().putString(key, gson.toJson(list)).apply()
        version++
    }

    /** Favourite channels (local for now; sync later). */
    var favouriteChannels: MutableList<ChannelFav>
        get() = readChannelList("fav_channels")
        set(v) = writeChannelList("fav_channels", v)

    fun isFavChannel(provider: String, index: Int): Boolean =
        favouriteChannels.any { it.provider == provider && it.index == index }

    fun toggleFavChannel(provider: String, index: Int, name: String, logo: String?, group: String?) {
        val list = favouriteChannels.toMutableList()
        if (list.any { it.provider == provider && it.index == index }) {
            list.removeAll { it.provider == provider && it.index == index }
        } else {
            list.add(0, ChannelFav(provider, index, name, logo, group, System.currentTimeMillis()))
        }
        favouriteChannels = list
    }

    /** Last-watched live channel (provider + index), so the hub resumes it by default. */
    var lastWatchedChannel: String?
        get() = prefs.getString("last_watched_channel", null)
        set(v) { prefs.edit().putString("last_watched_channel", v).apply(); version++ }

    /** Name of the last live channel, so a cold start can reopen the player with a proper title. */
    var lastWatchedChannelName: String?
        get() = prefs.getString("last_watched_channel_name", null)
        set(v) { prefs.edit().putString("last_watched_channel_name", v).apply() }

    /** Separate resume slots for the normal 24/7 hub and the Kids-only 24/7 hub. */
    var lastWatchedChannel247: String?
        get() = prefs.getString("last_watched_channel_247", null)
        set(v) { prefs.edit().putString("last_watched_channel_247", v).apply(); version++ }

    var lastWatchedChannel247Name: String?
        get() = prefs.getString("last_watched_channel_247_name", null)
        set(v) { prefs.edit().putString("last_watched_channel_247_name", v).apply() }

    var lastWatchedKids247: String?
        get() = prefs.getString("last_watched_kids_247", null)
        set(v) { prefs.edit().putString("last_watched_kids_247", v).apply(); version++ }

    var lastWatchedKids247Name: String?
        get() = prefs.getString("last_watched_kids_247_name", null)
        set(v) { prefs.edit().putString("last_watched_kids_247_name", v).apply() }

    /**
     * The screen the user was last on: "home", "live_hub" (Live TV hub) or "live_player"
     * (full-screen live channel). On a cold start we reopen Live TV — and the channel itself
     * when they had one playing — instead of dumping them on Home.
     */
    var lastScreen: String
        get() = prefs.getString("last_screen", "home") ?: "home"
        set(v) { prefs.edit().putString("last_screen", v).apply() }

    /** Recently played live channels (most recent first). */
    var recentChannels: MutableList<ChannelFav>
        get() = readChannelList("recent_channels")
        set(v) = writeChannelList("recent_channels", v.take(20))

    fun recordRecentChannel(provider: String, index: Int, name: String, logo: String?, group: String?) {
        val list = recentChannels.toMutableList()
        list.removeAll { it.provider == provider && it.index == index }
        list.add(0, ChannelFav(provider, index, name, logo, group, System.currentTimeMillis()))
        recentChannels = list
    }

    /** Recently added to My List (for the "New" row). */
    var recentlyAdded: MutableList<Saved>
        get() = readList("recently_added")
        set(v) = writeList("recently_added", v.take(50))

    // ------------------------------------------------------------------ mutations

    /** Record that the user watched this title at the given episode. */
    fun markWatched(title: Title, season: Int = 1, episode: Int = 1) {
        // An opener that only passes id + name (the launcher does this) must not wipe the artwork and
        // metadata the same title already has from an earlier Bizflix visit.
        val existing = runCatching {
            continueWatching.firstOrNull { it.id == title.id && it.isTv == title.isTv }
        }.getOrNull()
        val saved = Saved(
            id = title.id,
            name = title.name,
            posterPath = title.posterPath ?: existing?.posterPath,
            backdropPath = title.backdropPath ?: existing?.backdropPath,
            overview = title.overview ?: existing?.overview,
            year = title.year ?: existing?.year,
            vote = title.voteAverage ?: existing?.vote,
            isTv = title.isTv,
            season = if (title.isTv) season else 1,
            episode = if (title.isTv) episode else 1,
            ts = System.currentTimeMillis(),
            genreIds = title.genreIds
        )
        val list = continueWatching.toMutableList()
        list.removeAll { it.id == saved.id && it.isTv == saved.isTv }
        list.add(0, saved)
        continueWatching = list
    }

    /** Toggle a title in My List. */
    fun toggleMyList(title: Title) {
        val saved = Saved(
            id = title.id,
            name = title.name,
            posterPath = title.posterPath,
            backdropPath = title.backdropPath,
            overview = title.overview,
            year = title.year,
            vote = title.voteAverage,
            isTv = title.isTv,
            ts = System.currentTimeMillis(),
            genreIds = title.genreIds
        )
        val list = myList.toMutableList()
        if (list.any { it.id == saved.id && it.isTv == saved.isTv }) {
            list.removeAll { it.id == saved.id && it.isTv == saved.isTv }
        } else {
            list.add(0, saved)
            val recent = recentlyAdded.toMutableList()
            recent.removeAll { it.id == saved.id && it.isTv == saved.isTv }
            recent.add(0, saved)
            recentlyAdded = recent
        }
        myList = list
    }

    fun isInMyList(title: Title): Boolean = myList.any { it.id == title.id && it.isTv == title.isTv }

    /** Build a Saved from a Title (for hero badge). */
    private var savedIndexVersion = -1
    private var savedIndex: Map<String, Saved> = emptyMap()

    private fun savedKey(id: Int, isTv: Boolean): String = "${if (isTv) "tv" else "m"}:$id"

    /**
     * Look up a title in Continue Watching / My List without re-reading SharedPreferences for
     * every tile. Building a home row used to trigger one JSON parse per tile (160+ on open).
     */
    fun savedFrom(title: Title): Saved? {
        if (savedIndexVersion != version) {
            val map = HashMap<String, Saved>()
            for (s in myList) map[savedKey(s.id, s.isTv)] = s
            for (s in continueWatching) map[savedKey(s.id, s.isTv)] = s
            savedIndex = map
            savedIndexVersion = version
        }
        return savedIndex[savedKey(title.id, title.isTv)]
    }

    // ------------------------------------------------------------------ recommendation

    private var tasteVersion = -1
    private var tasteCache: Map<Int, Int> = emptyMap()

    /** How often each genre appears across the user's watch history + My List. */
    private fun tasteProfile(): Map<Int, Int> {
        if (tasteVersion == version) return tasteCache
        val counts = mutableMapOf<Int, Int>()
        for (s in (continueWatching + myList)) {
            s.genreIds.orEmpty().forEach { g -> counts[g] = (counts[g] ?: 0) + 1 }
        }
        tasteCache = counts
        tasteVersion = version
        return counts
    }

    /**
     * A personalised "Match" score (40–99) blending TMDB's audience rating with how often the
     * title's genres appear in what the user actually watches and saves. Falls back to the
     * audience rating when there is no history yet.
     */
    fun matchScore(title: Title): Int? {
        val quality = title.voteAverage?.let { (it * 10).coerceIn(0.0, 100.0) }
        val genres = title.genreIds.orEmpty()
        if (quality == null && genres.isEmpty()) return null
        val q = quality ?: 65.0
        val prefs = tasteProfile()
        if (prefs.isEmpty() || genres.isEmpty()) return q.toInt().coerceIn(40, 98)
        val max = prefs.values.maxOrNull()?.coerceAtLeast(1) ?: 1
        val overlap = genres.sumOf { prefs[it] ?: 0 }
        val affinity = (overlap.toDouble() / (genres.size * max)).coerceIn(0.0, 1.0) * 100.0
        val score = q * 0.55 + affinity * 0.45
        return score.toInt().coerceIn(40, 99)
    }
}
