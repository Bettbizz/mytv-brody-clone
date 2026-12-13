package app.bizflix.tv.ui.live

import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import app.bizflix.tv.data.Library
import app.bizflix.tv.sources.LiveTvRepository
import app.bizflix.tv.sources.LiveTvRepository.LiveChannel
import app.bizflix.tv.sources.LiveTvSource
import app.bizflix.tv.sources.Source
import app.bizflix.tv.sources.SportsApi
import app.bizflix.tv.sources.SportsApi.Headline
import app.bizflix.tv.sources.SportsApi.Match
import app.bizflix.tv.sources.StreamUrl
import app.bizflix.tv.ui.MainActivity
import app.bizflix.tv.ui.player.PlayerActivity
import app.bizflix.tv.ui.theme.BX
import app.bizflix.tv.ui.theme.DrawIcon
import app.bizflix.tv.ui.theme.Ic
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.time.Instant
import java.util.Date
import java.util.Locale
import kotlin.math.max

/**
 * Cinema Window (Option 1). Big preview (50%) + live-sports panel (25%) + breaking-news panel (25%).
 * Selecting a channel loads it into the preview; a second action on the preview goes full screen.
 */
class LiveTvHubActivity : ComponentActivity() {

    private val liveSource: Source = LiveTvSource()
    private var player: ExoPlayer? = null

    private val allChannels = mutableStateOf<List<Triple<String, Int, LiveChannel>>>(emptyList())
    /** Normalized channel names, parallel to [allChannels], so auto-skip never re-runs regexes. */
    private var channelNames: List<String> = emptyList()
    private val matches = mutableStateOf<List<Match>?>(null)
    private val category = mutableStateOf("All")
    private val currentProvider = mutableStateOf<String?>(null)
    private val currentIndex = mutableStateOf(0)
    private val currentName = mutableStateOf("")
    private val currentStream = mutableStateOf<StreamUrl?>(null)
    private val buffering = mutableStateOf(false)
    private val statusLine = mutableStateOf("")
    private val muted = mutableStateOf(true)
    private val favsVersion = mutableStateOf(Library.version)

    private val mainHandler = Handler(Looper.getMainLooper())
    private var currentKey: String = ""
    private var previewSuspended = false
    // Channels that failed during this session, and how many auto-skips remain.
    private val failedKeys = mutableSetOf<String>()
    private var autoSkipBudget = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        Library.init(this)

        val exo = app.bizflix.tv.ui.player.PlaybackTuning.builder(this)
            // The preview is a small muted live tile: a short, small buffer is plenty and
            // leaves memory for the rest of the UI on a 1 GB TV.
            .setLoadControl(
                DefaultLoadControl.Builder()
                    .setBufferDurationsMs(4_000, 12_000, 1_000, 2_000)
                    .setTargetBufferBytes(16 * 1024 * 1024)
                    .setPrioritizeTimeOverSizeThresholds(false)
                    .build()
            )
            .build()
        val startMuted = runCatching { Library.Settings.previewMuted }.getOrDefault(true)
        exo.volume = if (startMuted) 0f else 1f
        player = exo
        muted.value = startMuted
        exo.addListener(object : androidx.media3.common.Player.Listener {
            override fun onPlaybackStateChanged(state: Int) {
                buffering.value = state == androidx.media3.common.Player.STATE_BUFFERING
            }
            override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                statusLine.value = "Stream failed (${error.errorCodeName})"
                // Most playlist entries are geo-blocked or dead; skip to a working channel.
                mainHandler.postDelayed({ autoAdvanceAfterFailure() }, 1_200)
            }
        })

        setContent {
            BackHandler { backToApp() }
            MaterialTheme {
                LiveCinemaScreen(
                    allChannels = allChannels.value,
                    matches = matches.value,
                    category = category.value,
                    currentName = currentName.value,
                    buffering = buffering.value,
                    status = statusLine.value,
                    muted = muted.value,
                    player = player,
                    onToggleMute = { toggleMute() },
                    onFullScreen = { openFullScreenSeamless() },
                    onSearchOpenChange = { setPreviewSearchMode(it) },
                    onSelectCategory = { category.value = it },
                    onSelectChannel = { provider, index, name -> selectChannel(provider, index, name) },
                    onToggleFav = { provider, index, name, logo, group ->
                        Library.toggleFavChannel(provider, index, name, logo, group)
                        favsVersion.value = Library.version
                    },
                    favourites = Library.favouriteChannels,
                    recent = Library.recentChannels,
                    onPickFav = { f -> selectChannel(f.provider, f.index, f.name) },
                    onOpenMatch = { m -> openMatch(m) },
                    onOpenRewatch = {
                        startActivity(Intent(this@LiveTvHubActivity, RewatchActivity::class.java))
                    },
                    onOpenMarathon = { mode, title ->
                        startActivity(
                            Intent(this@LiveTvHubActivity, MarathonActivity::class.java)
                                .putExtra("mode", mode)
                                .putExtra("title", title)
                        )
                    },
                    onBack = { backToApp() }
                )
            }
        }

        loadChannels()
        loadMatches()
    }

    override fun onDestroy() {
        player?.release()
        player = null
        super.onDestroy()
    }

    override fun onResume() {
        super.onResume()
        Library.lastScreen = "live_hub"
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        when (event.keyCode) {
            KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.KEYCODE_VOLUME_DOWN -> {
                if (event.action == KeyEvent.ACTION_DOWN && muted.value) {
                    muted.value = false
                    player?.volume = 1f
                }
            }
            else -> {}
        }
        return super.dispatchKeyEvent(event)
    }

    // ------------------------------------------------------------------ data

    private fun loadChannels() {
        lifecycleScope.launch {
            val loaded = withContext(Dispatchers.IO) {
                LiveTvRepository.ensureInit(this@LiveTvHubActivity)
                val providers = runCatching { LiveTvRepository.getProviders() }.getOrDefault(emptyList())
                val all = providers.flatMap { p ->
                    runCatching { LiveTvRepository.getChannels(p) }
                        .getOrDefault(emptyList())
                        .mapIndexed { idx, ch -> Triple(p, idx, ch) }
                }
                // This hub is Sports only; non-sports channels never reach the UI.
                val rows = all.filter { isSportsChannel(it.third) }
                // Name work is regex/string heavy over thousands of channels: never on the UI thread.
                remapSavedChannels(rows)
                rows to rows.map { normChannelName(it.third.name) }
            }
            val rows = loaded.first
            channelNames = loaded.second
            allChannels.value = rows
            val last = Library.lastWatchedChannel
            val savedName = Library.lastWatchedChannelName
            val parts = last?.split(':')
            // Prefer the saved name: playlist pruning between releases shifts indices.
            val names = channelNames
            val target = savedName?.let { normChannelName(it) }
            val def = if (parts != null && parts.size == 2) {
                val byName = if (target != null) {
                    rows.indices.firstOrNull { i ->
                        rows[i].first == parts[0] && names.getOrNull(i) == target
                    }?.let { rows[it] }
                } else null
                byName ?: rows.firstOrNull {
                    it.first == parts[0] && it.second == (parts[1].toIntOrNull() ?: 0)
                }
            } else null
            val pick = def ?: rows.firstOrNull { it.third.name.isNotBlank() } ?: rows.firstOrNull() ?: return@launch
            selectChannel(pick.first, pick.second, pick.third.name)
        }
    }

    /**
     * Re-point favourites and recents by channel name. Pruning dead channels changes the index of
     * everything after them, so an old provider:index would zap to the wrong channel.
     * Called off the UI thread: it touches every row.
     */
    private fun remapSavedChannels(rows: List<Triple<String, Int, LiveChannel>>) {
        if (rows.isEmpty()) return
        val byName = HashMap<String, MutableList<Triple<String, Int, LiveChannel>>>()
        for (r in rows) byName.getOrPut(normChannelName(r.third.name)) { mutableListOf() }.add(r)

        fun resolve(f: Library.ChannelFav): Library.ChannelFav? {
            val exact = rows.firstOrNull { it.first == f.provider && it.second == f.index }
            if (exact != null && normChannelName(exact.third.name) == normChannelName(f.name)) return f
            val candidates = byName[normChannelName(f.name)] ?: return null
            val hit = candidates.firstOrNull { it.first == f.provider } ?: candidates.first()
            return f.copy(
                provider = hit.first,
                index = hit.second,
                name = hit.third.name,
                logo = hit.third.logo ?: f.logo,
                group = hit.third.group ?: f.group
            )
        }
        val favs = Library.favouriteChannels
        val newFavs = favs.mapNotNull { resolve(it) }
        if (newFavs != favs) Library.favouriteChannels = newFavs.toMutableList()
        val recents = Library.recentChannels
        val newRecents = recents.mapNotNull { resolve(it) }
        if (newRecents != recents) Library.recentChannels = newRecents.toMutableList()
    }

    private fun loadMatches() {
        lifecycleScope.launch {
            matches.value = withContext(Dispatchers.IO) {
                runCatching { SportsApi.fetchMatches() }.getOrDefault(emptyList())
            }
        }
    }

    private fun loadNews() {
        // Sports hub no longer shows news; headlines are not loaded here.
    }

    private fun selectChannel(provider: String, index: Int, name: String, auto: Boolean = false) {
        if (!auto) {
            failedKeys.remove("$provider:$index")
            autoSkipBudget = 12
            // Remember what the viewer actually chose, so a cold start resumes it.
            Library.lastWatchedChannel = "$provider:$index"
            Library.lastWatchedChannelName = name
        }
        currentProvider.value = provider
        currentIndex.value = index
        currentName.value = name
        statusLine.value = ""
        retuneTo(provider, index)
    }

    /** Try the next channel (preferring the same channel name from another provider) after a failure. */
    private fun autoAdvanceAfterFailure() {
        if (autoSkipBudget <= 0 || previewSuspended) return
        val rows = allChannels.value
        if (rows.isEmpty()) return
        // Use the pre-normalized names; never compile regexes per channel on the UI thread.
        val names = if (channelNames.size == rows.size) channelNames
                    else rows.map { normChannelName(it.third.name) }.also { channelNames = it }
        failedKeys.add(currentKey)
        val pool = if (category.value == "All") rows.indices.toList()
                   else rows.indices.filter { rows[it].third.group?.equals(category.value, true) == true }
                       .ifEmpty { rows.indices.toList() }
        if (pool.isEmpty()) return
        val curIdx = rows.indexOfFirst { "${it.first}:${it.second}" == currentKey }
        val curName = names.getOrNull(curIdx) ?: normChannelName(currentName.value)
        // 1) same-named channel from another provider (best odds of a working feed)
        val sameIdx = rows.indices.firstOrNull { i ->
            val key = "${rows[i].first}:${rows[i].second}"
            key != currentKey && key !in failedKeys && names.getOrNull(i) == curName
        }
        val startPos = pool.indexOfFirst { "${rows[it].first}:${rows[it].second}" == currentKey }
        val nextIdx = sameIdx ?: (1..pool.size).asSequence()
            .map { pool[(startPos + it).mod(pool.size)] }
            .firstOrNull { "${rows[it].first}:${rows[it].second}" !in failedKeys }
        val next = nextIdx?.let { rows[it] }
        if (next == null) {
            statusLine.value = "No working channel found"
            return
        }
        autoSkipBudget--
        statusLine.value = "Trying ${next.third.name}…"
        selectChannel(next.first, next.second, next.third.name, auto = true)
    }

    private fun normChannelName(raw: String): String =
        raw.lowercase()
            .replace(NAME_PARENS, " ")
            .replace(NAME_QUALITY, " ")
            .replace(NAME_PREFIX, " ")
            .replace(NAME_NON_ALNUM, "")
            .trim()

    private fun retuneTo(provider: String, index: Int) {
        if (previewSuspended) return
        val key = "$provider:$index"
        if (key == currentKey) return
        currentKey = key
        statusLine.value = "Tuning…"
        lifecycleScope.launch {
            val streams = withContext(Dispatchers.IO) {
                runCatching { liveSource.resolve(-1, false, null, null, key) }.getOrDefault(emptyList())
            }
            val stream = streams.firstOrNull()
            val p = player ?: return@launch
            // A newer tune (or a suspended preview) makes this result stale.
            if (previewSuspended || key != currentKey) return@launch
            if (stream == null) {
                statusLine.value = "No stream for this channel"
                return@launch
            }
            // cdnlv:// channels are minted by the app itself; expand before tuning the preview.
            val playable = if (app.bizflix.tv.sources.CdnLiveTv.isCdnLive(stream.url)) {
                val resolved = withContext(Dispatchers.IO) {
                    app.bizflix.tv.sources.CdnLiveTv.resolve(stream.url)
                }
                if (resolved == null) {
                    statusLine.value = "Channel unavailable"
                    return@launch
                }
                stream.copy(url = resolved)
            } else {
                stream
            }
            currentStream.value = playable
            statusLine.value = ""
            val headers = buildMap {
                playable.userAgent?.let { put("User-Agent", it) }
                playable.referer?.let { put("Referer", it) }
                playable.origin?.let { put("Origin", it) }
                playable.cookie?.takeIf { it.isNotBlank() }?.let { put("Cookie", it) }
            }
            val lower = playable.url.lowercase()
            val mime = playable.mimeType ?: when {
                lower.contains(".m3u8") -> MimeTypes.APPLICATION_M3U8
                lower.contains(".mpd") -> MimeTypes.APPLICATION_MPD
                else -> null
            }
            val item = MediaItem.Builder().setUri(playable.url).apply { mime?.let { setMimeType(it) } }.build()
            p.stop(); p.clearMediaItems(); p.setMediaItem(item); p.prepare(); p.playWhenReady = true
            p.volume = if (muted.value) 0f else 1f
        }
    }

    private fun toggleMute() {
        muted.value = !muted.value
        player?.volume = if (muted.value) 0f else 1f
    }

    /**
     * The channel keyboard is up: fully unload the preview (pause alone does not stop a live
     * HLS loader, and auto-skip could resume it behind the overlay). Tune it back on close.
     */
    private fun setPreviewSearchMode(searching: Boolean) {
        if (searching == previewSuspended) return
        previewSuspended = searching
        val p = player ?: return
        if (searching) {
            p.stop()
            p.clearMediaItems()
            currentStream.value = null
        } else {
            val provider = currentProvider.value ?: return
            currentKey = ""
            retuneTo(provider, currentIndex.value)
        }
    }

    private fun openFullScreenSeamless() {
        val provider = currentProvider.value ?: return
        val index = currentIndex.value
        val s = currentStream.value
        player?.pause()
        Library.lastWatchedChannel = "$provider:$index"
        Library.lastWatchedChannelName = currentName.value
        Library.recordRecentChannel(provider, index, currentName.value, null,
            allChannels.value.firstOrNull { it.first == provider && it.second == index }?.third?.group)
        startActivity(
            Intent(this, PlayerActivity::class.java).apply {
                putExtra("tmdb_id", -1)
                putExtra("name", currentName.value)
                putExtra("is_series", false)
                putExtra("queryOverride", "$provider:$index")
                s?.let {
                    putExtra("directUrl", it.url)
                    putExtra("mime", it.mimeType)
                    putExtra("ua", it.userAgent)
                    putExtra("referer", it.referer)
                    putExtra("origin", it.origin)
                    putExtra("cookie", it.cookie)
                }
            }
        )
    }

    private fun openMatch(m: Match) {
        val rows = allChannels.value
        val sports = rows.firstOrNull { (_, _, ch) ->
            ch.group?.let { it.contains("Sport", true) || it.contains("ESPN", true) || it.contains("Sky", true) } == true
        }
        if (sports != null) selectChannel(sports.first, sports.second, sports.third.name)
    }

    private fun backToApp() {
        if (isTaskRoot) startActivity(Intent(this, MainActivity::class.java))
        finish()
    }
}

// ---------------------------------------------------------------------------- categories

private val hubCategories = listOf(
    "All", "Football", "Cricket", "Motorsport", "Combat", "Tennis", "Rugby", "Golf", "Basketball", "Other"
)

private val SPORTS_HINTS = listOf(
    "sport", "espn", "sky sport", "tnt sport", "bt sport", "eurosport", "dazn", "bein",
    "supersport", "super sport", "football", "soccer", "cricket", "tennis", "golf", "rugby",
    "nfl", "nba", "nhl", "mlb", "ufc", "wwe", "boxing", "fight", "motorsport", "formula",
    "f1", "motogp", "nascar", "cycling", "olympic", "athletic", "willow", "star sport",
    "sony ten", "premier league", "la liga", "serie a", "bundesliga", "ligue 1", "uefa",
    "fifa", "caf", "afcon", "champions league", "europa league", "conference league",
    "fa cup", "carabao", "world cup", "wrestling", "aew", "bellator", "pga", "atp", "wta"
)

private fun isSportsNameGroup(name: String, group: String?): Boolean {
    val s = "$name ${group.orEmpty()}".lowercase()
    return SPORTS_HINTS.any { s.contains(it) }
}

private fun isSportsChannel(ch: LiveChannel): Boolean = isSportsNameGroup(ch.name, ch.group)

private fun sportsCategory(ch: LiveChannel): String {
    val s = "${ch.name} ${ch.group.orEmpty()}".lowercase()
    return when {
        listOf("cricket", "willow", "star sport", "sony ten", "sky cricket").any { s.contains(it) } -> "Cricket"
        listOf(
            "football", "soccer", "premier league", "la liga", "laliga", "serie a", "bundesliga",
            "ligue 1", "uefa", "fifa", "caf", "afcon", "champions league", "europa league",
            "conference league", "fa cup", "carabao", "world cup", "espn", "super sport football"
        ).any { s.contains(it) } -> "Football"
        listOf("f1", "formula", "motogp", "nascar", "motorsport", "speed", "rally", "dakar").any { s.contains(it) } -> "Motorsport"
        listOf("ufc", "wwe", "boxing", "fight", "bellator", "aew", "wrestling", "combat").any { s.contains(it) } -> "Combat"
        listOf("tennis", "atp", "wta").any { s.contains(it) } -> "Tennis"
        s.contains("rugby") -> "Rugby"
        listOf("golf", "pga").any { s.contains(it) } -> "Golf"
        listOf("nba", "basketball", "euroleague").any { s.contains(it) } -> "Basketball"
        else -> "Other"
    }
}

// Compiled once. normChannelName runs over thousands of channels; compiling these per call
// was the cause of the Live TV hub ANRs while auto-skipping or remapping favourites.
private val NAME_PARENS = Regex("\\(.*?\\)")
private val NAME_QUALITY = Regex("\\b(1080p|720p|fhd|uhd|hd|sd|4k)\\b")
private val NAME_PREFIX = Regex("^[a-z]{2,3}\\s*\\|\\s*")
private val NAME_NON_ALNUM = Regex("[^a-z0-9]")

private fun ukSportsRank(name: String): Int = when {
    name.contains("Sky Sports", true) -> 0
    name.contains("TNT Sports", true) || name.contains("BT Sport", true) -> 1
    name.contains("Eurosport", true) -> 2
    else -> 9
}

private fun sortForCategory(
    list: List<Triple<String, Int, LiveChannel>>,
    category: String
): List<Triple<String, Int, LiveChannel>> =
    if (category == "Sports" || category == "UK")
        list.sortedWith(compareBy({ ukSportsRank(it.third.name) }, { it.third.name.lowercase() }))
    else list

// ---------------------------------------------------------------------------- screen

@Composable
private fun LiveCinemaScreen(
    allChannels: List<Triple<String, Int, LiveChannel>>,
    matches: List<Match>?,
    category: String,
    currentName: String,
    buffering: Boolean,
    status: String,
    muted: Boolean,
    player: ExoPlayer?,
    onToggleMute: () -> Unit,
    onFullScreen: () -> Unit,
    onSearchOpenChange: (Boolean) -> Unit,
    onSelectCategory: (String) -> Unit,
    onSelectChannel: (String, Int, String) -> Unit,
    onToggleFav: (String, Int, String, String?, String?) -> Unit,
    favourites: List<Library.ChannelFav>,
    recent: List<Library.ChannelFav>,
    onPickFav: (Library.ChannelFav) -> Unit,
    onOpenMatch: (Match) -> Unit,
    onOpenRewatch: () -> Unit,
    onOpenMarathon: (String, String) -> Unit,
    onBack: () -> Unit
) {
    var searchOpen by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var show247 by remember { mutableStateOf(false) }
    var filter247 by remember { mutableStateOf<String?>(null) }
    val searchFocus = remember { FocusRequester() }
    val favouriteKeys = remember(favourites) {
        favourites.mapTo(HashSet()) { "${it.provider}:${it.index}" }
    }
    val sportsFavs = remember(favourites) {
        favourites.filter { isSportsNameGroup(it.name, it.group) }
    }
    val sportsRecent = remember(recent) {
        recent.filter { isSportsNameGroup(it.name, it.group) }
    }
    // Filter/sort off the main thread. The full list is several thousand channels, and doing
    // this inside composition dropped whole seconds of frames on the TV while typing.
    var visibleChannels by remember { mutableStateOf(allChannels) }
    val bugMatch = remember(matches) {
        matches?.firstOrNull { it.state == "LIVE" } ?: matches?.firstOrNull { it.state == "SCHEDULED" }
    }
    LaunchedEffect(allChannels, category, query, filter247) {
        val q = query.trim()
        val cat = category
        val f = filter247
        // Coalesce fast typing: one render per pause instead of one per key on this TV.
        if (q.isNotBlank()) delay(250)
        val result = withContext(Dispatchers.Default) {
            when {
                q.isNotBlank() -> allChannels
                    .filter { it.third.name.contains(q, ignoreCase = true) }
                    .sortedBy { it.third.name.lowercase() }
                    .take(120)
                f != null -> allChannels.filter { matches247(f, it.third) }
                else -> sortForCategory(
                    if (cat == "All") allChannels
                    else allChannels.filter { (_, _, ch) -> sportsCategory(ch) == cat },
                    cat
                )
            }
        }
        visibleChannels = result
    }
    val searching = query.isNotBlank()
    // Focus the search keyboard once it has been composed; also suspend the live preview while
    // it is up so the TV isn't decoding video and handling D-pad input at the same time.
    LaunchedEffect(searchOpen) {
        onSearchOpenChange(searchOpen)
        if (searchOpen) {
            // The overlay replaces the previously focused hub content and Compose can drop the
            // focus right after it moves; re-assert it briefly until it sticks.
            repeat(3) { attempt ->
                delay(if (attempt == 0) 200L else 150L)
                runCatching { searchFocus.requestFocus() }
            }
        }
    }
    BackHandler(enabled = searchOpen) { searchOpen = false; query = "" }

    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFF101218), Color(0xFF0A0A0C))))) {
        if (searchOpen) {
            ChannelSearchOverlay(
                query = query,
                results = visibleChannels,
                favouriteKeys = favouriteKeys,
                recent = recent,
                onKey = { query += it },
                onDel = { query = query.dropLast(1) },
                onClear = { query = "" },
                onToggleFav = onToggleFav,
                onSelect = { provider, index, name ->
                    searchOpen = false
                    query = ""
                    onSelectChannel(provider, index, name)
                },
                onClose = { searchOpen = false; query = "" },
                firstKey = searchFocus
            )
        } else {
            // ---------- S1 Match Day Window: full-bleed hero backdrop ----------
            PreviewPane(
                Modifier.fillMaxWidth().height(460.dp).align(Alignment.TopCenter).clip(RoundedCornerShape(0.dp)),
                player = player,
                currentName = currentName,
                buffering = buffering,
                status = status,
                muted = muted,
                onToggleMute = onToggleMute,
                onFullScreen = onFullScreen,
                scoreBug = if (bugMatch != null) ({ ScoreBug(bugMatch) }) else null
            )
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                    .padding(start = 64.dp, top = 460.dp, bottom = 40.dp)
            ) {

            // ---------- channel search + category chips ----------
            LazyRow(
                modifier = Modifier.padding(start = 20.dp, top = 16.dp, end = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                item {
                    ChannelSearchBar(
                        query = query,
                        open = searchOpen,
                        onClick = {
                            if (searchOpen) {
                                searchOpen = false
                                query = ""
                            } else {
                                // Stop the preview synchronously, before the search overlay
                                // composes; decoding during composition was adding seconds.
                                onSearchOpenChange(true)
                                searchOpen = true
                            }
                        }
                    )
                }
                items(hubCategories) { c ->
                    val selected = c == category && !searching && filter247 == null
                    var chipFocused by remember { mutableStateOf(false) }
                    val cs by androidx.compose.animation.core.animateFloatAsState(
                        if (chipFocused) 1.05f else 1f,
                        androidx.compose.animation.core.tween(120), label = "chipScale"
                    )
                    Box(
                        Modifier
                            .graphicsLayer { scaleX = cs; scaleY = cs }
                            .clip(RoundedCornerShape(20.dp))
                            .background(
                                when {
                                    chipFocused -> Color.White
                                    selected -> Color.White.copy(alpha = 0.14f)
                                    else -> Color.White.copy(alpha = 0.06f)
                                }
                            )
                            .border(
                                width = if (chipFocused) 2.dp else 1.dp,
                                color = when {
                                    chipFocused -> BX.Red
                                    selected -> Color.White.copy(alpha = 0.35f)
                                    else -> Color.White.copy(alpha = 0.08f)
                                },
                                shape = RoundedCornerShape(20.dp)
                            )
                            .onFocusChanged { chipFocused = it.isFocused }
                            .clickable { onSelectCategory(c); filter247 = null; searchOpen = false; query = "" }
                            .padding(horizontal = 18.dp, vertical = 9.dp)
                    ) {
                        Text(
                            c,
                            color = if (chipFocused) Color.Black else if (selected) Color.White else Color(0xFFAEB3BD),
                            fontSize = 14.sp,
                            fontWeight = if (selected || chipFocused) FontWeight.Bold else FontWeight.Medium
                        )
                    }
                }
                item {
                    FilterChip("Rewatch", false, accent = Color(0xFFF0803C)) { onOpenRewatch() }
                }
            }

            if (!searching && filter247 == null && sportsFavs.isNotEmpty()) {
                SectionTitle("Favourites")
                LazyRow(Modifier.padding(top = 8.dp), contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    items(sportsFavs, key = { "fav_${it.provider}_${it.index}" }) { f ->
                        ChannelTile(f.provider, f.index, LiveChannel(f.name, "", emptyMap(), f.logo, f.group, null), true,
                            onSelect = { onPickFav(f) }, onToggleFav = { onToggleFav(f.provider, f.index, f.name, f.logo, f.group) })
                    }
                }
            }
            if (!searching && filter247 == null && sportsRecent.isNotEmpty()) {
                SectionTitle("Recently played")
                LazyRow(Modifier.padding(top = 8.dp), contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    items(sportsRecent, key = { "rec_${it.provider}_${it.index}" }) { f ->
                        ChannelTile(f.provider, f.index, LiveChannel(f.name, "", emptyMap(), f.logo, f.group, null), "${f.provider}:${f.index}" in favouriteKeys,
                            onSelect = { onPickFav(f) }, onToggleFav = { onToggleFav(f.provider, f.index, f.name, f.logo, f.group) })
                    }
                }
            }

            SectionTitle(
                when {
                    searching -> "Results"
                    filter247 != null -> label247(filter247!!)
                    else -> "Channels"
                }
            )
            if ((searching || filter247 != null) && visibleChannels.isEmpty()) {
                Text(
                    if (searching) "No channels match “${query.trim()}”" else "No channels in this collection.",
                    color = Color(0xFFB3B3B3), fontSize = 14.sp,
                    modifier = Modifier.padding(start = 20.dp, top = 8.dp)
                )
            }
            LazyRow(Modifier.padding(top = 8.dp), contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                items(visibleChannels) { (provider, index, ch) ->
                    ChannelTile(provider, index, ch, "${provider}:${index}" in favouriteKeys,
                        onSelect = { onSelectChannel(provider, index, ch.name) },
                        onToggleFav = { onToggleFav(provider, index, ch.name, ch.logo, ch.group) })
                }
            }

            // ---------- S1 Match Day Window: fixtures strip at the bottom (live → upcoming → FT) ----------
            SectionTitle("Fixtures")
            Box(
                Modifier.fillMaxWidth().height(300.dp)
                    .padding(start = 20.dp, end = 20.dp, top = 8.dp)
                    .clip(RoundedCornerShape(14.dp))
            ) {
                SportsSidePanel(
                    modifier = Modifier.fillMaxSize(),
                    matches = matches,
                    onOpenMatch = onOpenMatch
                )
            }
        }
        }

        if (show247) {
            Channel247Menu(
                active = filter247,
                onSelectFilter = { f ->
                    filter247 = f
                    show247 = false
                    searchOpen = false
                    query = ""
                },
                onMarathon = { mode, title ->
                    show247 = false
                    onOpenMarathon(mode, title)
                },
                onRewatch = {
                    show247 = false
                    onOpenRewatch()
                },
                onDismiss = { show247 = false }
            )
        }
    }
}

@Composable
private fun ChannelSearchBar(query: String, open: Boolean, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val active = open || query.isNotBlank()
    Row(
        Modifier
            .clip(RoundedCornerShape(18.dp))
            .background(when { focused -> Color.White; active -> Color(0xFF3A3A3A); else -> Color(0xFF17181B) })
            .border(if (active && !focused) 2.dp else 0.dp, BX.Red, RoundedCornerShape(18.dp))
            .onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        DrawIcon(Ic.Search, 16.dp, if (focused) Color.Black else Color(0xFFB3B3B3))
        Text(
            if (query.isBlank()) "Search channels" else query,
            color = if (focused) Color.Black else if (active) Color.White else Color(0xFFB3B3B3),
            fontSize = 14.sp,
            fontWeight = if (active || focused) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.width(190.dp)
        )
    }
}

@Composable
private fun ChannelKeyboard(
    firstKey: FocusRequester,
    onKey: (String) -> Unit,
    onDel: () -> Unit,
    onClear: () -> Unit
) {
    val layout = listOf("ABCDEFG", "HIJKLMN", "OPQRSTU", "VWXYZ")
    Column(Modifier.padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        layout.forEachIndexed { rowIndex, letters ->
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                letters.forEach { ch ->
                    ChannelKey(
                        label = ch.toString(),
                        width = 62.dp,
                        modifier = if (rowIndex == 0 && ch == 'A') Modifier.focusRequester(firstKey) else Modifier
                    ) { onKey(ch.toString()) }
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            "1234567890".forEach { ch -> ChannelKey(label = ch.toString(), width = 41.dp) { onKey(ch.toString()) } }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            ChannelKey("SPACE", width = 250.dp) { onKey(" ") }
            ChannelKey("DEL", width = 100.dp, onPress = onDel)
            ChannelKey("CLEAR", width = 108.dp, onPress = onClear)
        }
    }
}

@Composable
private fun ChannelKey(label: String, width: Dp = 62.dp, modifier: Modifier = Modifier, onPress: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Box(
        modifier
            .width(width)
            .height(40.dp)
            .onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onPress)
            .background(if (focused) BX.Ink else BX.PanelHi, RoundedCornerShape(6.dp))
            .border(if (focused) 2.dp else 0.dp, if (focused) BX.Red else Color.Transparent, RoundedCornerShape(6.dp)),
        contentAlignment = Alignment.Center
    ) {
        Text(label, color = if (focused) BX.Black else BX.Ink, fontSize = 13.sp, fontWeight = FontWeight.Bold)
    }
}

/**
 * Full-screen channel search, laid out like the main title search: compact keyboard and
 * suggestions on the left, a D-pad scrollable results grid on the right.
 */
@Composable
private fun ChannelSearchOverlay(
    query: String,
    results: List<Triple<String, Int, LiveChannel>>,
    favouriteKeys: Set<String>,
    recent: List<Library.ChannelFav>,
    onKey: (String) -> Unit,
    onDel: () -> Unit,
    onClear: () -> Unit,
    onToggleFav: (String, Int, String, String?, String?) -> Unit,
    onSelect: (String, Int, String) -> Unit,
    onClose: () -> Unit,
    firstKey: FocusRequester
) {
    Column(
        Modifier.fillMaxSize().background(Color(0xFF0B0B0D))
            .padding(horizontal = 40.dp, vertical = 28.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(44.dp)
                    // Remote users close search with Back; keeping this out of the focus order
                    // means the first D-pad press/types land on the keyboard, not on "close".
                    .focusProperties { canFocus = false }
                    .clickable(onClick = onClose),
                contentAlignment = Alignment.Center
            ) {
                Text("‹", color = Color.White, fontSize = 32.sp, fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.width(12.dp))
            Text("Search channels", color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Black)
            Spacer(Modifier.width(24.dp))
            Box(
                Modifier.weight(1f).height(50.dp)
                    .background(Color(0xFF17181B), RoundedCornerShape(8.dp))
                    .padding(horizontal = 16.dp),
                contentAlignment = Alignment.CenterStart
            ) {
                Text(
                    if (query.isBlank()) "Type a channel name…" else query,
                    color = if (query.isBlank()) Color(0xFF8A8F9A) else Color.White,
                    fontSize = 18.sp, maxLines = 1, overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.width(20.dp))
            Text(
                if (results.size >= 120) "120+ channels"
                else "${results.size} ${if (results.size == 1) "channel" else "channels"}",
                color = Color(0xFF8A8F9A), fontSize = 14.sp
            )
        }
        Spacer(Modifier.height(18.dp))
        Row(Modifier.weight(1f)) {
            // ---------- left: keyboard + suggestions ----------
            Column(Modifier.width(470.dp)) {
                ChannelKeyboard(firstKey, onKey, onDel, onClear)
                Spacer(Modifier.height(18.dp))
                if (query.isBlank()) {
                    SearchPanelTitle("Recent channels")
                    if (recent.isEmpty()) {
                        Text(
                            "Start typing to filter every channel.",
                            color = Color(0xFF8A8F9A), fontSize = 14.sp
                        )
                    } else {
                        recent.take(6).forEach { f ->
                            ChannelSuggestionRow(f.name, f.group) { onSelect(f.provider, f.index, f.name) }
                        }
                    }
                } else {
                    SearchPanelTitle("Suggestions")
                    if (results.isEmpty()) {
                        Text("No matches.", color = Color(0xFF8A8F9A), fontSize = 14.sp)
                    } else {
                        results.take(6).forEach { (p, i, ch) ->
                            ChannelSuggestionRow(ch.name, ch.group) { onSelect(p, i, ch.name) }
                        }
                    }
                }
            }

            Spacer(Modifier.width(24.dp))

            // ---------- right: results grid ----------
            if (query.isBlank()) {
                // Don't compose thousands of tiles until the viewer actually searches.
                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    Text(
                        "Type a channel name to search ${results.size} channels.",
                        color = Color(0xFF8A8F9A), fontSize = 16.sp
                    )
                }
            } else if (results.isEmpty()) {
                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    Text(
                        "No channels match “${query.trim()}”",
                        color = Color(0xFF8A8F9A), fontSize = 16.sp
                    )
                }
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(160.dp),
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    gridItems(results) { (provider, index, ch) ->
                        ChannelTile(
                            provider, index, ch, "$provider:$index" in favouriteKeys,
                            onSelect = { onSelect(provider, index, ch.name) },
                            onToggleFav = { onToggleFav(provider, index, ch.name, ch.logo, ch.group) },
                            showLogo = false
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SearchPanelTitle(text: String) {
    Text(
        text, color = Color(0xFF8A8F9A), fontSize = 13.sp, fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(bottom = 8.dp)
    )
}

@Composable
private fun ChannelSuggestionRow(name: String, group: String?, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(if (focused) Color.White else Color.Transparent)
            .onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            name, color = if (focused) Color.Black else Color.White, fontSize = 15.sp,
            fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        if (!group.isNullOrBlank()) {
            Text(
                group,
                color = if (focused) Color.Black.copy(alpha = 0.7f) else Color(0xFF8A8F9A),
                fontSize = 12.sp, maxLines = 1, modifier = Modifier.padding(start = 10.dp)
            )
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(text, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 20.dp, top = 16.dp))
}

// ---------------------------------------------------------------------------- preview

@Composable
private fun PreviewPane(
    modifier: Modifier,
    player: ExoPlayer?,
    currentName: String,
    buffering: Boolean,
    status: String,
    muted: Boolean,
    onToggleMute: () -> Unit,
    onFullScreen: () -> Unit,
    scoreBug: (@Composable () -> Unit)? = null
) {
    Box(
        modifier
            .background(Color.Black)
    ) {
        if (player != null) {
            AndroidView(
                factory = { ctx ->
                    PlayerView(ctx).apply {
                        this.player = player
                        resizeMode = AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                        useController = false
                        setShowBuffering(PlayerView.SHOW_BUFFERING_NEVER)
                    }
                },
                modifier = Modifier.fillMaxSize()
            )
        }
        // Bleed scrim: fades to the exact page colour so the hero melts into the backdrop.
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(
                    colorStops = arrayOf(
                        0.0f to Color.Black.copy(alpha = 0.5f),
                        0.26f to Color.Transparent,
                        0.58f to Color.Transparent,
                        0.82f to Color(0xFF0A0A0C).copy(alpha = 0.66f),
                        1.0f to Color(0xFF0A0A0C)
                    )
                )
            )
        )
        // Left scrim so the bottom-left channel title stays crisp over bright frames.
        Box(
            Modifier.fillMaxSize().background(
                Brush.horizontalGradient(
                    colorStops = arrayOf(
                        0.0f to Color.Black.copy(alpha = 0.55f),
                        0.34f to Color.Transparent
                    )
                )
            )
        )
        Box(
            Modifier.align(Alignment.TopStart).padding(16.dp)
                .background(BX.Red, RoundedCornerShape(4.dp)).padding(horizontal = 8.dp, vertical = 3.dp)
        ) {
            Text("LIVE", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Black, letterSpacing = 2.sp)
        }
        scoreBug?.let { bug ->
            Box(Modifier.align(Alignment.TopEnd).padding(16.dp)) { bug() }
        }
        if (buffering) Box(Modifier.align(Alignment.Center)) { DrawIcon(Ic.Live, 40.dp, BX.Red) }
        else if (status.isNotBlank()) Text(status, color = Color(0xFFFF6B73), fontSize = 14.sp, modifier = Modifier.align(Alignment.Center))

        // Big title — premium channel font
        Text(
            currentName.ifBlank { "Select a channel" },
            color = Color.White,
            fontSize = 30.sp,
            fontWeight = FontWeight.Black,
            letterSpacing = 0.5.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.align(Alignment.BottomStart).padding(16.dp)
        )
        // Two focusable actions: mute + fullscreen
        Row(Modifier.align(Alignment.BottomEnd).padding(16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            PreviewAction(if (muted) "Muted" else "Sound on", onToggleMute)
            PreviewAction("Fullscreen", onFullScreen)
        }
    }
}

@Composable
private fun PreviewAction(label: String, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Box(
        Modifier
            .clip(RoundedCornerShape(20.dp))
            .background(if (focused) Color.White else Color.White.copy(alpha = 0.16f))
            .border(if (focused) 2.dp else 0.dp, Color.White, RoundedCornerShape(20.dp))
            .onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 9.dp)
    ) {
        Text(label, color = if (focused) Color.Black else Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun ScoreBug(m: Match) {
    val accent = leagueAccent(m.league)
    val live = m.state == "LIVE"
    Row(
        Modifier
            .clip(RoundedCornerShape(12.dp))
            .background(Brush.horizontalGradient(listOf(Color(0xF2101217), Color(0xF21B1E26))))
            .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(12.dp))
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.width(3.dp).height(26.dp).clip(RoundedCornerShape(2.dp)).background(accent))
        Spacer(Modifier.width(10.dp))
        TeamBadge(m.homeLogo, m.home, accent)
        Spacer(Modifier.width(8.dp))
        Text(m.home, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.width(14.dp))
        Text("${m.homeScore ?: 0}", color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Black)
        Text(" : ", color = Color(0xFF8A8F9A), fontSize = 22.sp, fontWeight = FontWeight.Black)
        Text("${m.awayScore ?: 0}", color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Black)
        Spacer(Modifier.width(14.dp))
        Text(m.away, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.width(8.dp))
        TeamBadge(m.awayLogo, m.away, accent)
        if (live) {
            Spacer(Modifier.width(14.dp))
            Row(
                Modifier.clip(RoundedCornerShape(6.dp)).background(BX.Red.copy(alpha = 0.18f)).padding(horizontal = 8.dp, vertical = 3.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(Modifier.size(6.dp).clip(RoundedCornerShape(3.dp)).background(BX.Red))
                Spacer(Modifier.width(5.dp))
                Text(matchClock(m), color = BX.Red, fontSize = 12.sp, fontWeight = FontWeight.Black)
            }
        } else if (m.state == "FINAL") {
            Spacer(Modifier.width(12.dp))
            Text("FT", color = Color(0xFF9AA0AA), fontSize = 12.sp, fontWeight = FontWeight.Black)
        }
    }
}

// ---------------------------------------------------------------------------- channel tile

@Composable
private fun ChannelTile(
    provider: String,
    index: Int,
    channel: LiveChannel,
    fav: Boolean,
    onSelect: () -> Unit,
    onToggleFav: () -> Unit,
    showLogo: Boolean = true
) {
    var focused by remember { mutableStateOf(false) }
    val tileScale by androidx.compose.animation.core.animateFloatAsState(
        if (focused) 1.05f else 1f, androidx.compose.animation.core.tween(120), label = "tileScale"
    )
    Column(Modifier.width(168.dp)) {
        Box(
            Modifier
                .height(96.dp)
                .width(168.dp)
                .graphicsLayer { scaleX = tileScale; scaleY = tileScale }
                .clip(RoundedCornerShape(12.dp))
                .onFocusChanged { focused = it.isFocused }
                .clickable(onClick = onSelect)
                .background(Brush.verticalGradient(listOf(Color(0xFF20222A), Color(0xFF121319))))
                .border(1.dp, if (focused) Color.White.copy(alpha = 0.9f) else Color.White.copy(alpha = 0.08f), RoundedCornerShape(12.dp))
        ) {
            if (showLogo && !channel.logo.isNullOrBlank()) {
                coil.compose.AsyncImage(model = channel.logo, contentDescription = channel.name, modifier = Modifier.fillMaxSize().padding(10.dp), contentScale = ContentScale.Fit)
            } else {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(channel.name.take(4).uppercase(), color = Color(0xFFB3B3B3), fontSize = 16.sp, fontWeight = FontWeight.Black)
                }
            }
            if (focused) {
                Box(Modifier.matchParentSize().border(3.dp, BX.Red, RoundedCornerShape(12.dp)))
            }
            Box(
                Modifier.align(Alignment.TopStart).padding(7.dp).background(Color.Black.copy(alpha = 0.6f), RoundedCornerShape(5.dp))
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            ) { Text("${index + 1}", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold) }
            Box(Modifier.align(Alignment.TopEnd).padding(5.dp).clickable(onClick = onToggleFav)) {
                Text(if (fav) "★" else "☆", color = if (fav) Color(0xFFFFD700) else Color.White.copy(alpha = 0.65f), fontSize = 18.sp)
            }
        }
        Text(channel.name, color = if (focused) Color.White else Color(0xFFE8E8EA), fontSize = 13.sp, fontWeight = if (focused) FontWeight.Bold else FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 7.dp))
        Text((channel.group ?: "").ifBlank { "Live TV" }, color = Color(0xFF8A8F9A), fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

// ---------------------------------------------------------------------------- live sports panel

// Default view = the competitions the owner cares about, shown as one matchweek.
private enum class SportsFilter { TOP, LIVE, FINISHED, UPCOMING }

private val DEFAULT_SPORT_LEAGUES = listOf(
    "Premier League", "Champions League", "La Liga", "Serie A", "Ligue 1",
    "Europa League", "Conference League", "FA Cup", "Carabao Cup",
    "World Cup", "European Championship", "UEFA Nations League",
    "Africa Cup of Nations", "Copa America", "International"
)

private fun channelForLeague(league: String): String? = when {
    league.contains("Premier League", true) -> "Sky Sports / TNT Sports"
    league.contains("Champions League", true) -> "TNT Sports"
    league.contains("La Liga", true) -> "Premier Sports"
    league.contains("Serie A", true) || league.contains("Bundesliga", true) -> "TNT Sports"
    league.contains("Europa League", true) || league.contains("Conference League", true) -> "TNT Sports"
    league.contains("FA Cup", true) || league.contains("Carabao", true) -> "BBC / Sky Sports"
    league.contains("World Cup", true) || league.contains("European Championship", true) ||
        league.contains("Nations League", true) || league.contains("Copa America", true) -> "SuperSport / BBC"
    league.contains("Kenyan", true) || league.contains("CAF", true) || league.contains("Africa", true) || league.contains("Nigeria", true) -> "SuperSport"
    league.contains("NFL", true) -> "Sky Sports NFL"
    league.contains("NBA", true) -> "TNT Sports / NBA TV"
    league.contains("NHL", true) -> "Premier Sports"
    league.contains("MLB", true) || league.contains("UFC", true) -> "TNT Sports"
    league.contains("Boxing", true) -> "Sky Sports / DAZN"
    league.contains("Tennis", true) -> "Sky Sports Tennis"
    else -> null
}

private fun shortLeague(l: String): String = when {
    l == "Top 5" -> "Top 5"
    l == "All" -> "All"
    l.contains("Premier League", true) -> "EPL"
    l.contains("Champions League", true) -> "UCL"
    l.contains("Conference League", true) -> "UECL"
    l.contains("Europa League", true) -> "Europa"
    l.contains("La Liga", true) -> "LaLiga"
    l.contains("Serie A", true) -> "Serie A"
    l.contains("Ligue 1", true) -> "Ligue 1"
    l.contains("FA Cup", true) -> "FA Cup"
    l.contains("Carabao", true) -> "Carabao"
    l.contains("World Cup", true) -> "World Cup"
    l.contains("European Championship", true) -> "EURO"
    l.contains("Nations League", true) -> "Nations"
    l.contains("Africa Cup", true) -> "AFCON"
    l.contains("Copa America", true) -> "Copa"
    l.contains("International", true) -> "Intl"
    l.contains("Kenyan", true) -> "Kenya"
    l.contains("CAF", true) || l.contains("Africa", true) -> "Africa"
    else -> l.split(" ").firstOrNull()?.take(8) ?: l
}

// ---------------------------------------------------------------------------- 24/7 collections

private fun matches247(filter: String, ch: LiveChannel): Boolean {
    val g = (ch.group ?: "").lowercase()
    val n = ch.name.lowercase()
    return when (filter) {
        "movies" -> g.contains("movie") || g.contains("cine") || g.contains("film") ||
            n.contains("movie") || n.contains("cinema") || n.contains("film")
        "tv" -> g.contains("drama") || g.contains("binge") || g.contains("series") ||
            g.contains("comedy") || g.contains("entertain") || g.contains("reality") ||
            g.contains("crime") || g.contains("anime") || g.contains("animation") ||
            n.contains("tv") || n.contains("series")
        "sports" -> g.contains("sport") || n.contains("sport")
        else -> true
    }
}

private fun label247(filter: String): String = when (filter) {
    "movies" -> "Movies 24/7"
    "tv" -> "TV Shows 24/7"
    "sports" -> "Sports 24/7"
    else -> "24/7 Channels"
}

@Composable
private fun Channel247Menu(
    active: String?,
    onSelectFilter: (String) -> Unit,
    onMarathon: (String, String) -> Unit,
    onRewatch: () -> Unit,
    onDismiss: () -> Unit
) {
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { delay(90); runCatching { first.requestFocus() } }
    BackHandler { onDismiss() }
    Box(
        Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.80f)),
        contentAlignment = Alignment.Center
    ) {
        Column(
            Modifier.width(600.dp).clip(RoundedCornerShape(18.dp))
                .background(Brush.verticalGradient(listOf(Color(0xFF1B1D24), Color(0xFF101115))))
                .border(1.dp, Color(0xFF2A2C33), RoundedCornerShape(18.dp))
                .padding(24.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.clip(RoundedCornerShape(6.dp)).background(BX.Red).padding(horizontal = 9.dp, vertical = 3.dp)) {
                    Text("24/7", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Black)
                }
                Spacer(Modifier.width(10.dp))
                Text("Always-on channels", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Black)
            }
            Text("Pick a collection to filter the channel list, or start a virtual replay channel.", color = Color(0xFF8A8F9A), fontSize = 12.sp)
            Spacer(Modifier.height(16.dp))

            MenuRow("Movies 24/7", "Always-on movie channels", active == "movies", Modifier.focusRequester(first)) { onSelectFilter("movies") }
            MenuRow("TV Shows 24/7", "Drama, comedy and binge channels", active == "tv") { onSelectFilter("tv") }
            MenuRow("Sports 24/7", "Round-the-clock sports channels", active == "sports") { onSelectFilter("sports") }

            Spacer(Modifier.height(8.dp))
            Box(Modifier.fillMaxWidth().height(1.dp).background(Color(0xFF2A2C33)))
            Spacer(Modifier.height(8.dp))

            MenuRow("Recent Matches", "Latest matches, back-to-back", false) { onMarathon("recent", "Recent Matches 24/7") }
            MenuRow("Classic Matches", "Older matches from the archive", false) { onMarathon("classic", "Classic Matches 24/7") }
            MenuRow("Full-Match Replays", "Both halves, back-to-back", false) { onMarathon("full", "Full-Match Replays 24/7") }
            MenuRow("Rewatch by league", "Browse past matches on demand", false) { onRewatch() }

            Spacer(Modifier.height(8.dp))
            Text("Press Back to close", color = Color(0xFF6E737D), fontSize = 10.sp)
        }
    }
}

@Composable
private fun MenuRow(title: String, subtitle: String, active: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Row(
        modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
            .background(if (focused) Color.White else if (active) BX.Red.copy(alpha = 0.18f) else Color(0xFF1B1C22))
            .then(
                if (active && !focused) Modifier.border(1.5.dp, BX.Red, RoundedCornerShape(10.dp))
                else Modifier
            )
            .onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, color = if (focused) Color.Black else Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
            Text(subtitle, color = if (focused) Color.Black.copy(alpha = 0.65f) else Color(0xFF9AA0AA), fontSize = 11.sp)
        }
        if (active) Text("✓", color = if (focused) BX.Black else BX.Red, fontSize = 16.sp, fontWeight = FontWeight.Black)
    }
}

@Composable
private fun SportsSidePanel(modifier: Modifier, matches: List<Match>?, onOpenMatch: (Match) -> Unit) {
    // Default view: the 5 top leagues as a single matchweek (live -> upcoming -> FT).
    // Any other league is reachable by picking its chip manually.
    var filter by remember { mutableStateOf(SportsFilter.TOP) }
    var league by remember { mutableStateOf("Top 5") }
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { now = System.currentTimeMillis(); delay(5_000) } }

    val allMatches = matches ?: emptyList()
    val loading = matches == null

    val leagues = remember(allMatches) {
        listOf("Top 5") + allMatches.map { it.league }.distinct()
            .filter { it.isNotBlank() }
            .sortedBy { l -> DEFAULT_SPORT_LEAGUES.indexOf(l).let { if (it < 0) 99 else it } }
    }

    val shown = remember(allMatches, filter, league) {
        val pool = if (league == "Top 5") allMatches.filter { it.league in DEFAULT_SPORT_LEAGUES }
                   else allMatches.filter { it.league == league }
        when (filter) {
            SportsFilter.TOP -> pool.sortedWith(
                compareBy(
                    // live first, then upcoming, then FT
                    { when (it.state) { "LIVE" -> 0; "SCHEDULED" -> 1; else -> 2 } },
                    // keep league groups together inside each state
                    { DEFAULT_SPORT_LEAGUES.indexOf(it.league).let { i -> if (i < 0) 99 else i } },
                    { parseStart(it.startTime) ?: Long.MAX_VALUE }
                )
            )
            SportsFilter.LIVE -> pool.filter { it.state == "LIVE" }
            SportsFilter.FINISHED -> pool.filter { it.state == "FINAL" }
                .sortedByDescending { parseStart(it.startTime) ?: 0L }
            SportsFilter.UPCOMING -> pool.filter { it.state == "SCHEDULED" }
                .sortedBy { parseStart(it.startTime) ?: Long.MAX_VALUE }
        }
    }

    val listState = rememberLazyListState()
    var userActive by remember { mutableStateOf(false) }
    // Gently auto-advance the matchweek view (pauses while the user focuses a card).
    LaunchedEffect(shown, userActive) {
        if (userActive || shown.size <= 1) return@LaunchedEffect
        while (true) {
            delay(4_500)
            if (userActive) break
            val total = listState.layoutInfo.totalItemsCount
            if (total <= 1) break
            val next = listState.firstVisibleItemIndex + 1
            if (next < total) listState.animateScrollToItem(next)
            else { delay(3_000); listState.animateScrollToItem(0) }
        }
    }

    val accent = if (league == "Top 5") BX.Red else leagueAccent(league)
    val liveCount = shown.count { it.state == "LIVE" }

    Column(
        modifier
            .background(Brush.verticalGradient(listOf(Color(0xFF1B1D24), Color(0xFF101115))))
            .padding(14.dp)
    ) {
        // Header: accent bar + title + live counter
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(4.dp).height(18.dp).clip(RoundedCornerShape(2.dp)).background(accent))
            Spacer(Modifier.width(8.dp))
            Text("Live sports", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Black)
            Spacer(Modifier.weight(1f))
            if (liveCount > 0) {
                LivePill("$liveCount LIVE")
            } else if (shown.isNotEmpty()) {
                Text("${shown.size} fixtures", color = Color(0xFF8A8F9A), fontSize = 11.sp, fontWeight = FontWeight.Medium)
            }
        }
        Spacer(Modifier.height(10.dp))
        // Status filters + league chips on one scrollable row
        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            item { FilterChip("TOP", filter == SportsFilter.TOP, accent = BX.Red) { filter = SportsFilter.TOP } }
            item { FilterChip("LIVE", filter == SportsFilter.LIVE, accent = BX.Red, dot = true) { filter = SportsFilter.LIVE } }
            item { FilterChip("NEXT", filter == SportsFilter.UPCOMING, accent = Color(0xFF5B9BFF)) { filter = SportsFilter.UPCOMING } }
            item { FilterChip("FT", filter == SportsFilter.FINISHED, accent = Color(0xFF9AA0AA)) { filter = SportsFilter.FINISHED } }
            item { Spacer(Modifier.width(4.dp)) }
            items(leagues) { lg ->
                val la = if (lg == "Top 5") BX.Red else leagueAccent(lg)
                FilterChip(shortLeague(lg), league == lg, accent = la) { league = lg }
            }
        }
        Spacer(Modifier.height(10.dp))
        if (loading) {
            Column(
                Modifier.fillMaxWidth().weight(1f),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(Modifier.width(36.dp).height(3.dp).clip(RoundedCornerShape(2.dp)).background(accent.copy(alpha = 0.6f)))
                Spacer(Modifier.height(10.dp))
                Text("Loading scores…", color = Color(0xFF8A8F9A), fontSize = 12.sp)
            }
        } else if (shown.isEmpty()) {
            Column(
                Modifier.fillMaxWidth().weight(1f),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(Modifier.width(36.dp).height(3.dp).clip(RoundedCornerShape(2.dp)).background(accent.copy(alpha = 0.6f)))
                Spacer(Modifier.height(10.dp))
                Text(
                    when (filter) {
                        SportsFilter.TOP -> "No matches in these competitions right now."
                        SportsFilter.LIVE -> "No live matches now."
                        SportsFilter.FINISHED -> "No finished matches."
                        SportsFilter.UPCOMING -> "No upcoming matches."
                    },
                    color = Color(0xFF8A8F9A), fontSize = 12.sp
                )
            }
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(shown, key = { "${it.home}|${it.away}|${it.startTime}" }) { m ->
                    MatchCard(m, now, onOpenMatch) { focused -> if (focused) userActive = true }
                }
                item {
                    Text(
                        "OK to watch  ·  chips change competition",
                        color = Color(0xFF6E737D), fontSize = 10.sp, fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(top = 2.dp, start = 2.dp)
                    )
                }
            }
        }
    }
}

// Accent colour per competition — enough colour to tell leagues apart, not garish.
private fun leagueAccent(league: String): Color = when {
    league.contains("Premier League", true) -> Color(0xFF7C5CD6)
    league.contains("Champions League", true) -> Color(0xFF3D7BFF)
    league.contains("La Liga", true) -> Color(0xFFE0603F)
    league.contains("Serie A", true) -> Color(0xFF35B27A)
    league.contains("Ligue 1", true) -> Color(0xFFE3B341)
    league.contains("Europa League", true) -> Color(0xFFF0803C)
    league.contains("Conference League", true) -> Color(0xFF2FB39B)
    league.contains("FA Cup", true) || league.contains("Carabao", true) -> Color(0xFFD85C6A)
    league.contains("World Cup", true) -> Color(0xFFC25A7E)
    league.contains("European Championship", true) -> Color(0xFF5B8CE6)
    league.contains("Nations League", true) -> Color(0xFF64A0DA)
    league.contains("Africa Cup", true) -> Color(0xFF3DB56B)
    league.contains("Copa America", true) -> Color(0xFF607BE0)
    league.contains("International", true) -> Color(0xFF8A90A0)
    league.contains("Kenyan", true) -> Color(0xFF35B39B)
    league.contains("CAF", true) -> Color(0xFF3DB56B)
    league.contains("Bundesliga", true) -> Color(0xFFD14B4B)
    else -> Color(0xFF7A808C)
}

@Composable
private fun LivePill(text: String) {
    val transition = rememberInfiniteTransition(label = "live")
    val alpha by transition.animateFloat(
        initialValue = 0.35f, targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "liveAlpha"
    )
    Row(
        // Alpha is applied in the draw phase, so the pulse doesn't recompose the panel every frame.
        Modifier
            .graphicsLayer { this.alpha = 0.6f + 0.4f * alpha }
            .clip(RoundedCornerShape(10.dp))
            .background(BX.Red.copy(alpha = 0.16f))
            .padding(horizontal = 8.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(6.dp).clip(RoundedCornerShape(3.dp)).background(BX.Red))
        Spacer(Modifier.width(5.dp))
        Text(text, color = BX.Red, fontSize = 9.sp, fontWeight = FontWeight.Black)
    }
}

@Composable
private fun FilterChip(label: String, selected: Boolean, accent: Color, dot: Boolean = false, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Row(
        Modifier
            .clip(RoundedCornerShape(12.dp))
            .background(if (focused) Color.White else if (selected) accent.copy(alpha = 0.22f) else Color(0xFF202127))
            .border(
                width = if (selected && !focused) 1.5.dp else 0.dp,
                color = if (selected && !focused) accent else Color.Transparent,
                shape = RoundedCornerShape(12.dp)
            )
            .onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onClick)
            .padding(horizontal = 9.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (dot) {
            Box(Modifier.size(5.dp).clip(RoundedCornerShape(3.dp)).background(if (focused) Color.Black else accent))
            Spacer(Modifier.width(4.dp))
        }
        Text(
            label,
            color = if (focused) Color.Black else if (selected) accent else Color(0xFFAEB3BD),
            fontSize = 11.sp,
            fontWeight = if (selected || focused) FontWeight.Bold else FontWeight.Medium
        )
    }
}

@Composable
private fun MatchCard(m: Match, now: Long, onOpenMatch: (Match) -> Unit, onFocusChange: (Boolean) -> Unit = {}) {
    var focused by remember { mutableStateOf(false) }
    val start = parseStart(m.startTime)
    val accent = leagueAccent(m.league)
    val live = m.state == "LIVE"
    val isFinal = m.state == "FINAL"
    val showScore = live || isFinal
    val scale by animateFloatAsState(if (focused) 1.02f else 1f, tween(120), label = "cardScale")

    Column(
        Modifier
            .fillMaxWidth()
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .clip(RoundedCornerShape(12.dp))
            .background(
                Brush.verticalGradient(
                    listOf(accent.copy(alpha = if (focused) 0.30f else 0.14f), Color(0xFF17181E))
                )
            )
            .border(
                width = if (focused) 2.dp else 1.dp,
                color = if (focused) Color.White else accent.copy(alpha = 0.40f),
                shape = RoundedCornerShape(12.dp)
            )
            .onFocusChanged { focused = it.isFocused; onFocusChange(it.isFocused) }
            .clickable { onOpenMatch(m) }
            .padding(horizontal = 11.dp, vertical = 9.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            LeaguePill(m.league, accent)
            Spacer(Modifier.weight(1f))
            StatusText(m, start, now, live)
        }
        Spacer(Modifier.height(7.dp))
        TeamRow(m.homeLogo, m.home, if (showScore) m.homeScore else null, showScore, live, accent)
        Spacer(Modifier.height(5.dp))
        TeamRow(m.awayLogo, m.away, if (showScore) m.awayScore else null, showScore, live, accent)
        if (!isFinal) {
            Spacer(Modifier.height(6.dp))
            val kickoff = if (live) channelForLeague(m.league) else null
            val line = when {
                kickoff != null -> "On $kickoff"
                start != null -> "${fmtDate(start)} · ${fmtTime(start)}"
                else -> ""
            }
            if (line.isNotBlank()) {
                Text(line, color = Color(0xFF8A8F9A), fontSize = 9.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun LeaguePill(league: String, accent: Color) {
    Row(
        Modifier.clip(RoundedCornerShape(8.dp)).background(accent.copy(alpha = 0.16f)).padding(horizontal = 6.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(5.dp).clip(RoundedCornerShape(3.dp)).background(accent))
        Spacer(Modifier.width(4.dp))
        Text(shortLeague(league), color = accent, fontSize = 9.sp, fontWeight = FontWeight.Black, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun StatusText(m: Match, start: Long?, now: Long, live: Boolean) {
    when {
        live -> Row(verticalAlignment = Alignment.CenterVertically) {
            val transition = rememberInfiniteTransition(label = "dot")
            val alpha by transition.animateFloat(
                initialValue = 0.35f, targetValue = 1f,
                animationSpec = infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "dotAlpha"
            )
            // Draw-phase alpha: the blink doesn't recompose the fixture card every frame.
            Box(
                Modifier
                    .graphicsLayer { this.alpha = 0.5f + 0.5f * alpha }
                    .size(6.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(BX.Red)
            )
            Spacer(Modifier.width(4.dp))
            Text(matchClock(m), color = BX.Red, fontSize = 11.sp, fontWeight = FontWeight.Black)
        }
        m.state == "FINAL" -> Text("FT", color = Color(0xFF9AA0AA), fontSize = 10.sp, fontWeight = FontWeight.Black)
        start != null -> {
            val diff = start - now
            if (diff in 0..(24L * 3600 * 1000))
                Text("in ${countdown(diff)}", color = Color(0xFF6FD3A2), fontSize = 10.sp, fontWeight = FontWeight.Bold)
            else
                Text(fmtTime(start), color = Color(0xFFAEB3BD), fontSize = 10.sp, fontWeight = FontWeight.Bold)
        }
        else -> Text("TBD", color = Color(0xFF8A8F9A), fontSize = 10.sp)
    }
}

@Composable
private fun TeamRow(logo: String?, name: String, score: Int?, showScore: Boolean, live: Boolean, accent: Color) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        TeamBadge(logo, name, accent)
        Spacer(Modifier.width(7.dp))
        Text(
            name, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f)
        )
        if (showScore) {
            Text(
                score?.toString() ?: "—",
                color = if (live) BX.Green else Color.White,
                fontSize = 16.sp, fontWeight = FontWeight.Black
            )
        }
    }
}

@Composable
private fun TeamBadge(logo: String?, name: String, accent: Color) {
    Box(
        Modifier.size(20.dp).clip(RoundedCornerShape(10.dp)).background(accent.copy(alpha = 0.12f)),
        contentAlignment = Alignment.Center
    ) {
        if (!logo.isNullOrBlank()) {
            coil.compose.AsyncImage(
                model = logo, contentDescription = name,
                modifier = Modifier.fillMaxSize().padding(2.dp), contentScale = ContentScale.Fit
            )
        } else {
            Text(name.take(2).uppercase(), color = accent, fontSize = 7.sp, fontWeight = FontWeight.Black)
        }
    }
}

@Composable
private fun OnChannel(ch: String) {
    Text("On $ch", color = Color(0xFF7F7F7F), fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

// ---------------------------------------------------------------------------- news panel

@Composable
private fun NewsSidePanel(modifier: Modifier, news: List<Headline>) {
    val ordered = remember(news) {
        val prio = listOf(
            "premier league", "champions league", "la liga", "serie a", "ligue 1", "bundesliga",
            "europa league", "afcon", "africa cup", "caf", "african football", "kenya", "nigeria", "football"
        )
        news.sortedByDescending { h -> if (prio.any { h.title.lowercase().contains(it) }) 1 else 0 }
    }
    var index by remember(ordered) { mutableStateOf(0) }
    LaunchedEffect(ordered) {
        if (ordered.size <= 1) return@LaunchedEffect
        while (true) {
            delay(10_000) // ~10s per headline: enough to read, not too slow
            index = (index + 1) % ordered.size
        }
    }
    Column(modifier.background(Brush.verticalGradient(listOf(Color(0xFF14161B), Color(0xFF101115)))).padding(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(8.dp).clip(RoundedCornerShape(4.dp)).background(BX.Red))
            Spacer(Modifier.width(8.dp))
            Text("Breaking sports", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Black)
        }
        Spacer(Modifier.height(10.dp))
        if (ordered.isEmpty()) {
            Text("Loading headlines…", color = Color(0xFFB3B3B3), fontSize = 13.sp)
        } else {
            val h = ordered[index.coerceIn(0, ordered.size - 1)]
            // Image/logo of the article's source over a gradient backdrop.
            Box(
                Modifier.fillMaxWidth().height(140.dp).clip(RoundedCornerShape(10.dp))
                    .background(Brush.linearGradient(listOf(Color(0xFF23262E), Color(0xFF14161B))))
            ) {
                val domain = h.source.ifBlank { "news.google.com" }
                coil.compose.AsyncImage(
                    model = "https://www.google.com/s2/favicons?domain=$domain&sz=256",
                    contentDescription = h.source,
                    modifier = Modifier.align(Alignment.Center).size(72.dp),
                    contentScale = ContentScale.Fit
                )
            }
            Spacer(Modifier.height(12.dp))
            Text(h.source.uppercase(), color = BX.Red, fontSize = 12.sp, fontWeight = FontWeight.Black, letterSpacing = 1.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(4.dp))
            Text(h.title, color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold, lineHeight = 27.sp, maxLines = 6, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.weight(1f))
            // page dots
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                repeat(minOf(ordered.size, 8)) { i ->
                    Box(
                        Modifier
                            .size(if (i == index % 8) 8.dp else 5.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(if (i == index % 8) BX.Red else Color(0xFF3A3A3E))
                    )
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------- time helpers

private fun parseStart(iso: String?): Long? = try {
    if (iso.isNullOrBlank()) null else Instant.parse(iso).toEpochMilli()
} catch (e: Exception) { null }

private fun fmtDate(ms: Long): String =
    try { SimpleDateFormat("EEE d MMM", Locale.getDefault()).format(Date(ms)) } catch (e: Exception) { "" }

private fun fmtTime(ms: Long): String =
    try { SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(ms)) } catch (e: Exception) { "" }

private fun countdown(ms: Long): String {
    val total = max(0L, ms) / 1000
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}

/** ESPN short detail like "45'", "HT", "2H", "FT", "Q3 04:12". */
private fun matchClock(m: Match): String {
    val c = m.clock?.trim().orEmpty()
    return if (c.isNotBlank()) c else "LIVE"
}
