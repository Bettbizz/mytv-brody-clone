package app.bizflix.tv.sources

import android.content.Context
import android.content.SharedPreferences
import java.util.concurrent.ConcurrentHashMap

/**
 * Per-source reliability, learned on the device (FlixQuest-style health ordering).
 *
 * Every resolver reports whether it produced usable links and how long it took. The registry
 * uses that to try sources that actually work for this box first, and to push sources that have
 * been failing to the back instead of paying their timeout on every play.
 */
object SourceHealth {

    private var prefs: SharedPreferences? = null
    private val memory = ConcurrentHashMap<String, Entry>()

    private data class Entry(
        var ok: Int = 0,
        var fail: Int = 0,
        var avgMs: Long = 4_000,
        var lastFailAt: Long = 0,
        var lastOkAt: Long = 0,
        /** Consecutive failures since the last success; used for the 10 minute demotion. */
        var streak: Int = 0
    )

    fun init(context: Context) {
        if (prefs != null) return
        prefs = context.applicationContext.getSharedPreferences("source_health", Context.MODE_PRIVATE)
    }

    private fun load(name: String): Entry = memory.getOrPut(name) {
        val p = prefs
        Entry(
            ok = p?.getInt("ok_$name", 0) ?: 0,
            fail = p?.getInt("fail_$name", 0) ?: 0,
            avgMs = p?.getLong("ms_$name", 4_000) ?: 4_000,
            lastFailAt = p?.getLong("lfail_$name", 0) ?: 0,
            lastOkAt = p?.getLong("lok_$name", 0) ?: 0,
            streak = p?.getInt("streak_$name", 0) ?: 0
        )
    }

    @Synchronized
    fun success(name: String, elapsedMs: Long = 0) {
        val e = load(name)
        e.ok = (e.ok + 1).coerceAtMost(999)
        e.lastOkAt = System.currentTimeMillis()
        e.streak = 0
        if (elapsedMs > 0) e.avgMs = (e.avgMs * 3 + elapsedMs) / 4
        persist(name, e)
    }

    @Synchronized
    fun failure(name: String) {
        val e = load(name)
        e.fail = (e.fail + 1).coerceAtMost(999)
        e.lastFailAt = System.currentTimeMillis()
        e.streak = (e.streak + 1).coerceAtMost(99)
        persist(name, e)
    }

    private fun persist(name: String, e: Entry) {
        prefs?.edit()
            ?.putInt("ok_$name", e.ok)
            ?.putInt("fail_$name", e.fail)
            ?.putLong("ms_$name", e.avgMs)
            ?.putLong("lfail_$name", e.lastFailAt)
            ?.putLong("lok_$name", e.lastOkAt)
            ?.putInt("streak_$name", e.streak)
            ?.apply()
    }

    /** 0..3-ish: success ratio plus a latency bonus. */
    fun score(name: String): Double {
        val e = load(name)
        val rate = (e.ok + 1.0) / (e.ok + e.fail + 2.0)
        val latency = 1.0 / (1.0 + e.avgMs / 6_000.0)
        return rate * 2.0 + latency
    }

    /**
     * A source that keeps failing recently goes last, but is not disabled forever: playlists and
     * providers change, and we want to retry after a while.
     */
    fun isCoolingDown(name: String): Boolean {
        val e = load(name)
        val now = System.currentTimeMillis()
        // Two failures in a row demote a provider for 10 minutes.
        if (e.streak >= 2 && now - e.lastFailAt < 10 * 60_000L) return true
        return e.fail >= 2 && e.fail > e.ok && e.lastFailAt > e.lastOkAt &&
            now - e.lastFailAt < 15 * 60_000L
    }
}
