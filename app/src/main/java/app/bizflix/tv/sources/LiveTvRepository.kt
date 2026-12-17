package app.bizflix.tv.sources

import android.content.Context
import android.content.res.AssetManager
import android.util.Log
import app.bizflix.tv.data.ChannelFilter
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap

/**
 * Loads and caches Live TV M3U playlists from assets/livetv/.
 * Call [init] once from Application or first Activity with a Context.
 */
object LiveTvRepository {

    private var assetManager: AssetManager? = null
    private val playlists = ConcurrentHashMap<String, List<LiveChannel>>()

    /** Playlist order minus the groups/channels hidden in Settings (see [ChannelFilter]). */
    private val filtered = ConcurrentHashMap<String, List<LiveChannel>>()
    private val providerNames = mutableListOf<String>()

    /** Call once at app startup (e.g., in MainActivity.onCreate). */
    fun init(context: Context) {
        assetManager = context.applicationContext.assets
        loadProviderList()
        warmUp()
    }

    /** Ensure initialized; call from any entry point (PlayerActivity, etc.). */
    fun ensureInit(context: Context) {
        if (assetManager == null) {
            assetManager = context.applicationContext.assets
            loadProviderList()
        }
        warmUp()
    }

    @Volatile private var warmUpStarted = false

    /**
     * Pre-parse the big 24/7 playlist off the UI thread so the LiveTV grid paints with channels
     * instead of a "Loading..." skeleton. Safe to call repeatedly; runs once.
     */
    fun warmUp() {
        if (warmUpStarted) return
        warmUpStarted = true
        Thread {
            runCatching { getChannels("PLUTO_TV") }
        }.apply { isDaemon = true; priority = Thread.MIN_PRIORITY }.start()
    }

    private fun loadProviderList() {
        assetManager?.let { am ->
            try {
                val files = am.list("livetv") ?: emptyArray()
                providerNames.clear()
                for (file in files) {
                    if (file.endsWith(".m3u")) {
                        val name = file.substring(0, file.length - 4)
                        providerNames.add(name)
                        Log.i("LiveTvRepo", "Found provider: $name")
                    }
                }
            } catch (e: Exception) {
                Log.e("LiveTvRepo", "Failed to list livetv assets", e)
            }
        }
        ensureRemoteProvider()
    }

    /** Name of the provider backed by the user's Settings playlist URL. */
    private val remoteProvider = "MY PLAYLIST"

    private fun remoteUrl(): String? =
        runCatching { app.bizflix.tv.data.Library.Settings.playlistUrl }
            .getOrNull()?.takeIf { it.isNotBlank() }

    private fun ensureRemoteProvider() {
        val hasUrl = remoteUrl() != null
        if (hasUrl && !providerNames.contains(remoteProvider)) providerNames.add(remoteProvider)
        if (!hasUrl) providerNames.remove(remoteProvider)
    }

    /** Call after the Settings playlist URL changes so the next load re-fetches it. */
    fun refreshRemote() {
        playlists.remove(remoteProvider)
        filtered.clear()
        ensureRemoteProvider()
    }

    /** Call after Settings -> "Channel groups" changes so the hidden groups drop out of every list. */
    fun refreshFilter() {
        filtered.clear()
    }

    /** Get all available provider names. */
    fun getProviders(): List<String> = providerNames.toList()

    /** Get channels for a provider (loads on first access). Hidden groups/channels are dropped. */
    fun getChannels(provider: String): List<LiveChannel> {
        return filtered.computeIfAbsent(provider) { visible(provider, rawChannels(provider)) }
    }

    /**
     * Everything in the playlist, ticks ignored. Only Settings -> "Channel groups" wants this; every
     * other screen must use [getChannels] so the provider:index it stores matches what it displays.
     */
    fun allChannels(provider: String): List<LiveChannel> = rawChannels(provider)

    private fun visible(provider: String, list: List<LiveChannel>): List<LiveChannel> = runCatching {
        list.filter { ChannelFilter.isChannelOn(provider, it.name, it.group) }
    }.getOrDefault(list)

    private fun rawChannels(provider: String): List<LiveChannel> {
        Log.i("LiveTvRepo", "getChannels called for: $provider, assetManager=${assetManager != null}")
        return playlists.computeIfAbsent(provider) {
            Log.i("LiveTvRepo", "Loading playlist for: $provider")
            loadPlaylist(provider)
        }
    }

    private fun loadPlaylist(provider: String): List<LiveChannel> {
        if (provider == remoteProvider) return loadRemotePlaylist()
        val am = assetManager ?: return emptyList()
        val channels = mutableListOf<LiveChannel>()
        try {
            Log.i("LiveTvRepo", "Opening asset: livetv/$provider.m3u - start")
            am.open("livetv/$provider.m3u").use { input ->
                Log.i("LiveTvRepo", "Asset opened successfully")
                val text = InputStreamReader(input).readText()
                Log.i("LiveTvRepo", "Read text length: ${text.length}")
                parseM3u(text, channels)
                Log.i("LiveTvRepo", "Parsed ${channels.size} channels")
            }
            Log.i("LiveTvRepo", "Loaded ${channels.size} channels from $provider")
        } catch (e: Exception) {
            Log.e("LiveTvRepo", "Failed to load $provider", e)
        }
        return channels
    }

    private fun loadRemotePlaylist(): List<LiveChannel> {
        val url = remoteUrl() ?: return emptyList()
        val channels = mutableListOf<LiveChannel>()
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 15_000
                readTimeout = 25_000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 9) ExoPlayerLib/2.18")
            }
            conn.inputStream.use { input ->
                val text = input.readBytes().toString(Charsets.UTF_8)
                parseM3u(text, channels)
            }
            Log.i("LiveTvRepo", "Remote playlist: ${channels.size} channels")
            channels
        } catch (e: Exception) {
            Log.e("LiveTvRepo", "Remote playlist failed", e)
            emptyList()
        } finally {
            runCatching { conn?.disconnect() }
        }
    }

    /**
     * Parse an M3U body into [out].
     *
     * Deliberately a plain index scan instead of `text.lineSequence()`. On the TV, the Kotlin
     * stdlib sequence splitter (`splitToSequence` -> `findAnyOf`/`rangesDelimitedBy` with several
     * delimiters) is effectively quadratic: parsing the 954 KB Pluto playlist burned **20+ s of
     * CPU and never finished** (confirmed with a thread dump, all time in
     * `StringsKt.findAnyOf`), so the 24/7 grid sat on "Loading..." forever. The same work here
     * runs in a few milliseconds.
     */
    private fun parseM3u(text: String, out: MutableList<LiveChannel>) {
        val n = text.length
        var i = 0
        var currentExtinf: String? = null
        while (i < n) {
            var end = text.indexOf('\n', i)
            if (end < 0) end = n
            // Trim the line in place so no per-line String is allocated for comments/blanks.
            var s = i
            var e = end
            while (s < e && text[s].isWhitespace()) s++
            while (e > s && text[e - 1].isWhitespace()) e--
            if (e > s) {
                if (text[s] == '#') {
                    if (e - s >= 8 && text.regionMatches(s, "#EXTINF:", 0, 8)) {
                        currentExtinf = text.substring(s + 8, e)
                    }
                } else if (containsHttp(text, s, e) ||
                    text.regionMatches(s, CdnLiveTv.SCHEME, 0, CdnLiveTv.SCHEME.length)
                ) {
                    val (url, headers) = parseUrlWithHeaders(text.substring(s, e))
                    val extinf = currentExtinf ?: ""
                    val name = extinf.substringAfterLast(",").trim()
                    out.add(LiveChannel(
                        name = if (name.isNotEmpty()) name else "Channel ${out.size + 1}",
                        url = url,
                        headers = headers,
                        logo = extractAttr(extinf, "tvg-logo"),
                        group = extractAttr(extinf, "group-title"),
                        tvgId = extractAttr(extinf, "tvg-id")
                    ))
                    currentExtinf = null
                }
            }
            i = end + 1
        }
    }

    /** True when the ASCII text "http" appears in text[from, to). */
    private fun containsHttp(text: String, from: Int, to: Int): Boolean {
        val at = text.indexOf("http", from)
        return at in from until to
    }

    private fun parseUrlWithHeaders(line: String): Pair<String, Map<String, String>> {
        val parts = line.split('|')
        val url = parts[0].trim()
        val headers = mutableMapOf<String, String>()
        if (parts.size > 1) {
            val headerPart = parts.drop(1).joinToString("|")
            headerPart.split('&').forEach { kv ->
                val i = kv.indexOf('=')
                if (i > 0) {
                    headers[kv.substring(0, i).trim()] = kv.substring(i + 1).trim()
                }
            }
        }
        return url to headers
    }

    // Compiled once per attribute name. These run for every channel in every playlist; creating
    // a fresh Regex per channel made the Live TV hub take ~13s to populate on the TV.
    private val attrRegexes = ConcurrentHashMap<String, Regex>()

    private fun extractAttr(extinf: String, attr: String): String? {
        val regex = attrRegexes.getOrPut(attr) { Regex("$attr=\"([^\"]*)\"") }
        return regex.find(extinf)?.groupValues?.get(1)
    }

    data class LiveChannel(
        val name: String,
        val url: String,
        val headers: Map<String, String>,
        val logo: String?,
        val group: String?,
        val tvgId: String?
    )
}