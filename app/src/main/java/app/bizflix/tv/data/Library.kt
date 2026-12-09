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
        val ts: Long = 0L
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
            genreIds = emptyList(),
            mediaType = if (isTv) "tv" else "movie"
        )
    }

    private val gson = Gson()
    private lateinit var prefs: SharedPreferences

    /** Bumped on every change so Compose screens that read the list recompose. */
    var version by mutableStateOf(0)
        private set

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
    }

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

    /** Recently added to My List (for the "New" row). */
    var recentlyAdded: MutableList<Saved>
        get() = readList("recently_added")
        set(v) = writeList("recently_added", v.take(50))

    // ------------------------------------------------------------------ mutations

    /** Record that the user watched this title at the given episode. */
    fun markWatched(title: Title, season: Int = 1, episode: Int = 1) {
        val saved = Saved(
            id = title.id,
            name = title.name,
            posterPath = title.posterPath,
            backdropPath = title.backdropPath,
            overview = title.overview,
            year = title.year,
            vote = title.voteAverage,
            isTv = title.isTv,
            season = if (title.isTv) season else 1,
            episode = if (title.isTv) episode else 1,
            ts = System.currentTimeMillis()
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
            ts = System.currentTimeMillis()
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
    fun savedFrom(title: Title): Saved? = continueWatching.firstOrNull { it.id == title.id && it.isTv == title.isTv }
        ?: myList.firstOrNull { it.id == title.id && it.isTv == title.isTv }
}