package app.bizflix.tv.ui

import android.content.Context
import android.util.Log
import app.bizflix.tv.tmdb.Title
import app.bizflix.tv.ui.browse.Actions
import app.bizflix.tv.ui.browse.RowSpec
import app.bizflix.tv.ui.browse.Section
import app.bizflix.tv.ui.browse.TileKind
import app.bizflix.tv.ui.browse.toTile
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import java.io.File

/** Raw, serialisable home row snapshot; tiles are rebuilt with the current actions on load. */
data class CachedRow(
    val id: String = "",
    val title: String = "",
    val kind: String = TileKind.POSTER.name,
    val sections: List<String> = emptyList(),
    val titles: List<Title> = emptyList()
)

/**
 * Disk snapshot of the home rows, so opening the app can paint a full, populated layout on the
 * first frame instead of showing Continue/My List and adding rows as network replies arrive.
 * Fresh rows replace cached rows of the same id; rows are saved atomically via a temp file.
 */
object HomeCache {
    private const val TAG = "HomeCache"
    private const val FILE = "home_rows_cache.json"
    private val gson = Gson()

    /** Row order used everywhere on Home and the section screens. */
    val ROW_ORDER = listOf(
        "trending", "new_releases", "popular_series", "top_movies", "upcoming", "popular_movies",
        "top_series", "airing", "animation_movies", "animation_series",
        "kids_movies", "kids_series", "kids_animation", "kids_comedy", "kids_adventure", "kids_bedtime"
    )

    /** Every row a section needs; a section only paints from cache once all of these are present. */
    val SECTION_ROW_IDS: Map<Section, List<String>> = mapOf(
        Section.HOME to listOf("trending", "new_releases", "popular_series", "top_movies"),
        Section.MOVIES to listOf("new_releases", "top_movies", "upcoming", "popular_movies"),
        Section.SERIES to listOf("popular_series", "top_series", "airing"),
        Section.ANIMATION to listOf("animation_movies", "animation_series"),
        Section.KIDS to listOf(
            "kids_movies", "kids_series", "kids_animation",
            "kids_comedy", "kids_adventure", "kids_bedtime"
        )
    )

    fun load(context: Context): List<CachedRow> = runCatching {
        val f = File(context.applicationContext.filesDir, FILE)
        if (!f.exists()) return emptyList()
        val type = object : TypeToken<List<CachedRow>>() {}.type
        gson.fromJson<List<CachedRow>>(f.readText(), type).orEmpty()
    }.onFailure { Log.w(TAG, "read failed: ${it.message}") }.getOrDefault(emptyList())
        .filter { it.id.isNotBlank() && it.titles.isNotEmpty() }

    fun merge(existing: List<CachedRow>, fresh: List<CachedRow>): List<CachedRow> {
        val byId = LinkedHashMap<String, CachedRow>()
        existing.forEach { byId[it.id] = it }
        fresh.forEach { if (it.titles.isNotEmpty()) byId[it.id] = it }
        return byId.values.sortedBy {
            val i = ROW_ORDER.indexOf(it.id)
            if (i < 0) 999 else i
        }
    }

    fun save(context: Context, rows: List<CachedRow>) {
        runCatching {
            val dir = context.applicationContext.filesDir
            val f = File(dir, FILE)
            val tmp = File(dir, "$FILE.tmp")
            tmp.writeText(gson.toJson(rows))
            if (!tmp.renameTo(f)) {
                f.delete()
                tmp.renameTo(f)
            }
        }.onFailure { Log.w(TAG, "write failed: ${it.message}") }
    }

    /** True when every row expected by [section] is already cached. */
    fun hasSection(rows: List<CachedRow>, section: Section): Boolean {
        val needed = SECTION_ROW_IDS[section] ?: return true
        val present = rows.mapTo(HashSet()) { it.id }
        return needed.all { it in present }
    }

    fun toRowSpecs(rows: List<CachedRow>, actions: Actions): List<RowSpec> = rows.mapNotNull { row ->
        val kind = runCatching { TileKind.valueOf(row.kind) }.getOrDefault(TileKind.POSTER)
        val tiles = row.titles.map { it.toTile(kind, actions) }
        if (tiles.isEmpty()) {
            null
        } else {
            RowSpec(
                id = row.id,
                title = row.title,
                tiles = tiles,
                sections = row.sections.mapNotNull { name ->
                    runCatching { Section.valueOf(name) }.getOrNull()
                }.toSet()
            )
        }
    }
}
