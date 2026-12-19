package app.bizflix.tv.sources

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.util.Xml
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.xmlpull.v1.XmlPullParser
import java.io.BufferedInputStream
import java.io.InputStream
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.ConcurrentHashMap

/**
 * XMLTV programme guide for the Live TV channels.
 *
 * Files go in `assets/epg/`:
 *   - `<PROVIDER>.xml` (e.g. `PLUTO_TV.xml`, `UK_TV.xml`) or `<PROVIDER>.xml.gz`
 *   - or a single `epg.xml` / `epg.xml.gz` covering everything
 *
 * Programmes are matched to channels by [LiveChannel.tvgId] (every playlist channel has one:
 * Pluto ids like `64b585f84ea480000838e446`, iptv-org ids like `AathavanTV.uk@SD`). Only a
 * window around now is kept in memory (programmes that ended over an hour ago or start more than
 * 8 hours ahead are dropped) so a large Pluto guide does not fill the TV's 1 GB of RAM.
 */
object EpgRepository {

    data class Programme(val startMs: Long, val stopMs: Long, val title: String, val desc: String = "")

    /** Bumped when a guide finishes loading, so Compose screens that read it recompose. */
    var version by mutableStateOf(0)
        private set

    // provider -> (tvgId -> programmes sorted by start)
    private val cache = ConcurrentHashMap<String, Map<String, List<Programme>>>()
    private val loading = ConcurrentHashMap<String, Boolean>()
    private val main = Handler(Looper.getMainLooper())

    @Volatile private var guideFiles: Set<String>? = null

    private fun guideFileName(app: Context, provider: String): String? {
        val names = guideFiles ?: runCatching { app.assets.list("epg")?.toSet() }.getOrNull()
            .orEmpty().also { guideFiles = it }
        return listOf("$provider.xml", "$provider.xml.gz", "epg.xml", "epg.xml.gz")
            .firstOrNull { it in names }
    }

    /** Start loading the guide for a provider if it is not loaded yet (no-op when no file exists). */
    fun ensureLoaded(context: Context, provider: String) {
        if (cache.containsKey(provider)) return
        val app = context.applicationContext
        // No guide assets bundled: cache an empty guide without spawning a thread or bumping
        // the Compose version (which used to recompose every channel row for nothing).
        if (guideFileName(app, provider) == null) {
            cache[provider] = emptyMap()
            return
        }
        if (loading.putIfAbsent(provider, true) != null) return
        Thread {
            val map = try {
                parseProvider(app, provider)
            } catch (t: Throwable) {
                Log.w(TAG, "guide $provider: ${t.message}")
                emptyMap()
            }
            cache[provider] = map
            loading.remove(provider)
            if (map.isNotEmpty()) {
                Log.i(TAG, "guide $provider: ${map.size} channels")
                main.post { version++ }
            }
        }.apply { isDaemon = true }.start()
    }

    /** Current and next programme for a channel, or null when the guide has nothing for it. */
    fun nowNext(provider: String, tvgId: String?): Pair<Programme?, Programme?>? {
        if (tvgId.isNullOrBlank()) return null
        val list = cache[provider]?.get(tvgId) ?: return null
        if (list.isEmpty()) return null
        val now = System.currentTimeMillis()
        var current: Programme? = null
        var next: Programme? = null
        for (p in list) {
            if (now >= p.startMs && now < p.stopMs) {
                current = p
            } else if (p.startMs > now) {
                next = p
                break
            }
        }
        return if (current == null && next == null) null else current to next
    }

    private fun parseProvider(context: Context, provider: String): Map<String, List<Programme>> {
        val am = context.applicationContext.assets
        val names = runCatching { am.list("epg") }.getOrNull() ?: return emptyMap()
        val file = listOf("$provider.xml", "$provider.xml.gz", "epg.xml", "epg.xml.gz")
            .firstOrNull { it in names } ?: return emptyMap()
        val raw = am.open("epg/$file", android.content.res.AssetManager.ACCESS_STREAMING)
        val input: InputStream = if (file.endsWith(".gz")) {
            java.util.zip.GZIPInputStream(BufferedInputStream(raw))
        } else BufferedInputStream(raw)
        return input.use { parseXml(it) }
    }

    private fun parseXml(input: InputStream): Map<String, List<Programme>> {
        val now = System.currentTimeMillis()
        val minEnd = now - 60 * 60_000L
        val maxStart = now + 8 * 3600_000L
        val map = HashMap<String, MutableList<Programme>>()
        val parser = Xml.newPullParser()
        parser.setInput(input, null)
        var event = parser.eventType
        var channel: String? = null
        var start = 0L
        var stop = 0L
        var title = ""
        var desc = ""
        var inTitle = false
        var inDesc = false
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> when (parser.name?.lowercase(Locale.US)) {
                    "programme" -> {
                        channel = parser.getAttributeValue(null, "channel")
                        start = parseTime(parser.getAttributeValue(null, "start"))
                        stop = parseTime(parser.getAttributeValue(null, "stop"))
                        title = ""
                        desc = ""
                        inTitle = false
                        inDesc = false
                    }
                    "title" -> if (channel != null) inTitle = true
                    "desc" -> if (channel != null) inDesc = true
                }
                XmlPullParser.TEXT -> {
                    val t = parser.text ?: ""
                    if (inTitle) title += t else if (inDesc) desc += t
                }
                XmlPullParser.END_TAG -> when (parser.name?.lowercase(Locale.US)) {
                    "title" -> inTitle = false
                    "desc" -> inDesc = false
                    "programme" -> {
                        val ch = channel
                        if (ch != null && stop > start && stop >= minEnd && start <= maxStart) {
                            map.getOrPut(ch) { ArrayList() }.add(
                                Programme(start, stop, title.trim(), desc.trim())
                            )
                        }
                        channel = null
                    }
                }
            }
            event = parser.next()
        }
        map.values.forEach { it.sortBy { p -> p.startMs } }
        return map
    }

    /** XMLTV time: `20261217180000 +0300` (or `20261217180000` = UTC). */
    private fun parseTime(s: String?): Long {
        if (s.isNullOrBlank()) return 0L
        val parts = s.trim().split(Regex("\\s+"))
        val digits = parts.getOrNull(0).orEmpty().take(14)
        val tz = parts.getOrNull(1).orEmpty()
        return runCatching {
            val tzId = if (tz.length == 5 && (tz[0] == '+' || tz[0] == '-')) {
                "GMT${tz.substring(0, 3)}:${tz.substring(3)}"
            } else "UTC"
            val fmt = SimpleDateFormat("yyyyMMddHHmmss", Locale.US)
            fmt.timeZone = TimeZone.getTimeZone(tzId)
            fmt.parse(digits)?.time ?: 0L
        }.getOrDefault(0L)
    }

    private const val TAG = "TvEpg"
}
