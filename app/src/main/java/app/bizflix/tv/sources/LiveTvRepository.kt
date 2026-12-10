package app.bizflix.tv.sources

import android.content.Context
import android.content.res.AssetManager
import android.util.Log
import java.io.InputStreamReader
import java.util.concurrent.ConcurrentHashMap

/**
 * Loads and caches Live TV M3U playlists from assets/livetv/.
 * Call [init] once from Application or first Activity with a Context.
 */
object LiveTvRepository {

    private var assetManager: AssetManager? = null
    private val playlists = ConcurrentHashMap<String, List<LiveChannel>>()
    private val providerNames = mutableListOf<String>()

    /** Call once at app startup (e.g., in MainActivity.onCreate). */
    fun init(context: Context) {
        assetManager = context.applicationContext.assets
        loadProviderList()
    }

    /** Ensure initialized; call from any entry point (PlayerActivity, etc.). */
    fun ensureInit(context: Context) {
        if (assetManager == null) {
            assetManager = context.applicationContext.assets
            loadProviderList()
        }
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
    }

    /** Get all available provider names. */
    fun getProviders(): List<String> = providerNames.toList()

    /** Get channels for a provider (loads on first access). */
    fun getChannels(provider: String): List<LiveChannel> {
        Log.i("LiveTvRepo", "getChannels called for: $provider, assetManager=${assetManager != null}")
        return playlists.computeIfAbsent(provider) {
            Log.i("LiveTvRepo", "Loading playlist for: $provider")
            loadPlaylist(provider)
        }
    }

    private fun loadPlaylist(provider: String): List<LiveChannel> {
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

    private fun parseM3u(text: String, out: MutableList<LiveChannel>) {
        val lines = text.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .toList()

        var currentExtinf: String? = null
        for (line in lines) {
            if (line.startsWith("#EXTINF:")) {
                currentExtinf = line.substringAfter("#EXTINF:")
            } else if (!line.startsWith("#") && line.contains("http")) {
                val (url, headers) = parseUrlWithHeaders(line)
                val extinf = currentExtinf ?: ""
                val name = extinf.substringAfterLast(",").trim()
                val logo = extractAttr(extinf, "tvg-logo")
                val group = extractAttr(extinf, "group-title")
                val tvgId = extractAttr(extinf, "tvg-id")

                out.add(LiveChannel(
                    name = if (name.isNotEmpty()) name else "Channel ${out.size + 1}",
                    url = url,
                    headers = headers,
                    logo = logo,
                    group = group,
                    tvgId = tvgId
                ))
                currentExtinf = null
            }
        }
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