package app.bizflix.tv.contract

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import app.bizflix.tv.data.Library
import org.json.JSONArray
import org.json.JSONObject

/**
 * Read-only view of Bizflix's library for the Bizzfy TV launcher. Replaces the launcher's old
 * `su 0 cat /data/data/.../bizflix_library.xml`. Only the launcher package (and adb shell for
 * testing) gets data; everyone else gets an empty list.
 *
 * Test: `adb shell content query --uri content://app.bizflix.tv.library/continue`
 */
class LibraryProvider : ContentProvider() {

    override fun onCreate(): Boolean {
        context?.let { Library.init(it) }
        return true
    }

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?
    ): Cursor {
        val cursor = MatrixCursor(arrayOf("json"))
        val caller = runCatching { callingPackage }.getOrNull()
        val allowed = caller == null || caller == Contract.LAUNCHER_PKG ||
            caller == Contract.PKG || caller == "com.android.shell"
        if (!allowed) {
            cursor.addRow(arrayOf("[]"))
            return cursor
        }
        context?.let { Library.init(it) }
        val name = uri.lastPathSegment ?: ""
        val json = runCatching { build(name) }.getOrElse { "[]" }
        cursor.addRow(arrayOf(json))
        return cursor
    }

    private fun build(name: String): String = when (name) {
        Contract.LIB_CONTINUE -> continueJson()
        Contract.LIB_MYLIST -> savedJson(Library.myList)
        Contract.LIB_RECENT_CHANNELS -> channelsJson(Library.recentChannels)
        Contract.LIB_FAVORITE_CHANNELS -> channelsJson(Library.favouriteChannels)
        Contract.LIB_LIVE_STATE -> liveStateJson()
        Contract.LIB_TRENDING -> Library.prefsRef().getString("trending_cache", "[]") ?: "[]"
        else -> "[]"
    }

    private fun continueJson(): String {
        val arr = JSONArray()
        for (s in Library.continueWatching) {
            val obj = savedObj(s)
            val posKey = Library.positionKey(s.id, s.isTv, s.season, s.episode)
            obj.put("positionMs", Library.savedPosition(posKey))
            obj.put("durationMs", 0L)
            arr.put(obj)
        }
        return arr.toString()
    }

    private fun savedJson(list: List<Library.Saved>): String {
        val arr = JSONArray()
        for (s in list) arr.put(savedObj(s))
        return arr.toString()
    }

    private fun savedObj(s: Library.Saved): JSONObject = JSONObject()
        .put("id", s.id)
        .put("isSeries", s.isTv)
        .put("title", s.name)
        .put("season", s.season)
        .put("episode", s.episode)
        .put("poster", s.posterPath ?: JSONObject.NULL)
        .put("backdrop", s.backdropPath ?: JSONObject.NULL)
        .put("overview", s.overview ?: JSONObject.NULL)
        .put("year", s.year ?: 0)
        .put("vote", s.vote ?: 0.0)
        .put("ts", s.ts)

    private fun channelsJson(list: List<Library.ChannelFav>): String {
        val arr = JSONArray()
        for (c in list) {
            arr.put(
                JSONObject()
                    .put("provider", c.provider)
                    .put("index", c.index)
                    .put("name", c.name)
                    .put("logo", c.logo ?: JSONObject.NULL)
                    .put("group", c.group ?: JSONObject.NULL)
                    .put("ts", c.ts)
            )
        }
        return arr.toString()
    }

    private fun liveStateJson(): String {
        val p = Library.prefsRef()
        return JSONObject()
            .put("lastChannel", p.getString("last_watched_channel", null) ?: JSONObject.NULL)
            .put("lastChannelName", p.getString("last_watched_channel_name", null) ?: JSONObject.NULL)
            .put("last247", p.getString("last_watched_channel_247", null) ?: JSONObject.NULL)
            .put("last247Name", p.getString("last_watched_channel_247_name", null) ?: JSONObject.NULL)
            .put("lastKids247", p.getString("last_watched_kids_247", null) ?: JSONObject.NULL)
            .put("lastKids247Name", p.getString("last_watched_kids_247_name", null) ?: JSONObject.NULL)
            .put("lastScreen", p.getString("last_screen", "home") ?: "home")
            .put("folder247", p.getString("live_folder_247", null) ?: JSONObject.NULL)
            .put("folderLive", p.getString("live_folder_live", null) ?: JSONObject.NULL)
            .toString()
    }

    override fun getType(uri: Uri): String = "application/json"

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0

    override fun update(
        uri: Uri,
        values: ContentValues?,
        selection: String?,
        selectionArgs: Array<out String>?
    ): Int = 0
}
