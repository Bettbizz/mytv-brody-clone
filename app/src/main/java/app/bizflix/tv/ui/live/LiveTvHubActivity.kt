package app.bizflix.tv.ui.live

import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import android.view.ViewGroup
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import app.bizflix.tv.data.Library
import app.bizflix.tv.sources.LiveTvRepository
import app.bizflix.tv.sources.LiveTvRepository.LiveChannel
import app.bizflix.tv.sources.LiveTvSource
import app.bizflix.tv.sources.Source
import app.bizflix.tv.sources.SportsApi
import app.bizflix.tv.sources.SportsApi.Match
import app.bizflix.tv.ui.MainActivity
import app.bizflix.tv.ui.player.PlayerActivity
import app.bizflix.tv.ui.theme.BX
import app.bizflix.tv.ui.theme.DrawIcon
import app.bizflix.tv.ui.theme.Ic
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.runtime.rememberCoroutineScope

/**
 * Option 1 — Cinema Window. A huge live preview window on top (single ExoPlayer, muted by
 * default), category chips, one horizontal row of channel tiles, and a "Live sports now"
 * strip with match pills. Focus moves the preview (debounced); OK goes full screen via
 * PlayerActivity; the player exposes a live switcher (channels / live sports / favourites).
 */
class LiveTvHubActivity : ComponentActivity() {

    private val liveSource: Source = LiveTvSource()
    private var player: ExoPlayer? = null

    // ---- state
    private val allChannels = mutableStateOf<List<Triple<String, Int, LiveChannel>>>(emptyList())
    private val matches = mutableStateOf<List<Match>?>(null)
    private val category = mutableStateOf("All")
    private val currentProvider = mutableStateOf<String?>(null)
    private val currentIndex = mutableStateOf(0)
    private val currentName = mutableStateOf("")
    private val currentLogo = mutableStateOf<String?>(null)
    private val buffering = mutableStateOf(false)
    private val statusLine = mutableStateOf("")
    private val muted = mutableStateOf(true)
    private val favsVersion = mutableStateOf(Library.version)

    private val mainHandler = Handler(Looper.getMainLooper())
    private var retuneJob: Runnable? = null
    private var currentKey: String = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        Library.init(this)

        val exo = ExoPlayer.Builder(this).build()
        exo.volume = 0f
        player = exo
        muted.value = true

        exo.addListener(object : androidx.media3.common.Player.Listener {
            override fun onPlaybackStateChanged(state: Int) {
                buffering.value = state == androidx.media3.common.Player.STATE_BUFFERING
            }
            override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                statusLine.value = "Stream failed (${error.errorCodeName})"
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
                    currentLogo = currentLogo.value,
                    buffering = buffering.value,
                    status = statusLine.value,
                    muted = muted.value,
                    player = player,
                    onToggleMute = { toggleMute() },
                    onSelectCategory = { category.value = it; retuneToFirstOf(it) },
                    onChannelFocused = { provider, index, name, logo ->
                        scheduleRetune(provider, index, name, logo)
                    },
                    onOpenChannel = { provider, index, name, logo ->
                        Library.lastWatchedChannel = "$provider:$index"
                        openFullScreen(provider, index, name, logo)
                    },
                    onToggleFav = { provider, index, name, logo, group ->
                        Library.toggleFavChannel(provider, index, name, logo, group)
                        favsVersion.value = Library.version
                    },
                    isFav = { provider, index -> Library.isFavChannel(provider, index) },
                    favourites = Library.favouriteChannels,
                    recent = Library.recentChannels,
                    onOpenFav = { f ->
                        Library.lastWatchedChannel = "${f.provider}:${f.index}"
                        openFullScreen(f.provider, f.index, f.name, f.logo)
                    },
                    onOpenMatch = { m -> openMatch(m) },
                    onBack = { backToApp() }
                )
            }
        }

        loadChannels()
        loadMatches()
    }

    override fun onDestroy() {
        retuneJob?.let { mainHandler.removeCallbacks(it) }
        player?.release()
        player = null
        super.onDestroy()
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        // Like a phone video app: the preview starts muted and unmutes the moment a volume key
        // is pressed (volume up/down keeps working through the system).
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
            val rows = withContext(Dispatchers.IO) {
                LiveTvRepository.ensureInit(this@LiveTvHubActivity)
                val providers = runCatching { LiveTvRepository.getProviders() }.getOrDefault(emptyList())
                providers.flatMap { p ->
                    runCatching { LiveTvRepository.getChannels(p) }
                        .getOrDefault(emptyList())
                        .mapIndexed { idx, ch -> Triple(p, idx, ch) }
                }
            }
            allChannels.value = rows
            // Default: last watched, else first channel.
            val last = Library.lastWatchedChannel
            val (p, i, ch) = if (last != null) {
                val parts = last.split(':')
                val lp = parts[0]; val li = parts.getOrNull(1)?.toIntOrNull() ?: 0
                rows.firstOrNull { it.first == lp && it.second == li }
                    ?: rows.firstOrNull()
                    ?: return@launch
            } else rows.firstOrNull() ?: return@launch
            setCurrent(p, i, ch)
            retuneTo(p, i)
        }
    }

    private fun loadMatches() {
        lifecycleScope.launch {
            matches.value = withContext(Dispatchers.IO) {
                runCatching { SportsApi.fetchMatches() }.getOrDefault(emptyList())
            }.takeIf { it.isNotEmpty() }
        }
    }

    private fun setCurrent(provider: String, index: Int, ch: LiveChannel) {
        currentProvider.value = provider
        currentIndex.value = index
        currentName.value = ch.name
        currentLogo.value = ch.logo
        statusLine.value = ""
    }

    private fun scheduleRetune(provider: String, index: Int, name: String, logo: String?) {
        retuneJob?.let { mainHandler.removeCallbacks(it) }
        retuneJob = Runnable { retuneTo(provider, index) }
        mainHandler.postDelayed(retuneJob!!, 600)
        setCurrent(provider, index, LiveChannel(name, "", emptyMap(), logo, null, null))
    }

    private fun retuneTo(provider: String, index: Int) {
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
            if (stream == null) {
                statusLine.value = "No stream for this channel"
                return@launch
            }
            statusLine.value = ""
            val headers = buildMap {
                stream.userAgent?.let { put("User-Agent", it) }
                stream.referer?.let { put("Referer", it) }
                stream.origin?.let { put("Origin", it) }
                stream.cookie?.takeIf { it.isNotBlank() }?.let { put("Cookie", it) }
            }
            val lower = stream.url.lowercase()
            val mime = stream.mimeType ?: when {
                lower.contains(".m3u8") -> MimeTypes.APPLICATION_M3U8
                lower.contains(".mpd") -> MimeTypes.APPLICATION_MPD
                else -> null
            }
            val item = MediaItem.Builder()
                .setUri(stream.url)
                .apply { mime?.let { setMimeType(it) } }
                .build()
            p.stop()
            p.clearMediaItems()
            p.setMediaItem(item)
            p.prepare()
            p.playWhenReady = true
            p.volume = if (muted.value) 0f else 1f
        }
    }

    private fun toggleMute() {
        muted.value = !muted.value
        player?.volume = if (muted.value) 0f else 1f
    }

    private fun retuneToFirstOf(cat: String) {
        val rows = allChannels.value
        val first = rows.firstOrNull { (_, _, ch) -> (ch.group ?: "General").equals(cat, true) }
            ?: rows.firstOrNull() ?: return
        setCurrent(first.first, first.second, first.third)
        retuneTo(first.first, first.second)
    }

    private fun openFullScreen(provider: String, index: Int, name: String, logo: String?) {
        player?.pause()
        val group = allChannels.value.firstOrNull { it.first == provider && it.second == index }?.third?.group
        Library.recordRecentChannel(provider, index, name, logo, group)
        startActivity(
            Intent(this, PlayerActivity::class.java).apply {
                putExtra("tmdb_id", -1)
                putExtra("name", name)
                putExtra("is_series", false)
                putExtra("queryOverride", "$provider:$index")
            }
        )
    }

    private fun openMatch(m: Match) {
        // Best effort: play the first live channel carrying sports; otherwise open the Live Sports list.
        val rows = allChannels.value
        val sports = rows.firstOrNull { (_, _, ch) ->
            ch.group?.let { it.contains("Sport", true) || it.contains("ESPN", true) || it.contains("Sky", true) } == true
        }
        if (sports != null) {
            Library.lastWatchedChannel = "${sports.first}:${sports.second}"
            openFullScreen(sports.first, sports.second, sports.third.name, sports.third.logo)
        } else {
            // Fall back to the SportsActivity full list.
            startActivity(Intent(this, SportsActivity::class.java).putExtra("mode", "LIVE_SPORTS"))
        }
    }

    private fun backToApp() {
        if (isTaskRoot) startActivity(Intent(this, MainActivity::class.java))
        finish()
    }
}

// ---------------------------------------------------------------------------- UI

private val hubCategories = listOf("All", "News", "Sports", "Movies", "Documentary", "UK", "US")

/** UK sports channels (Sky, TNT, Eurosport) float to the top of the Sports/UK lists. */
private fun ukSportsRank(name: String): Int = when {
    name.contains("Sky Sports", true) -> 0
    name.contains("TNT Sports", true) || name.contains("BT Sport", true) -> 1
    name.contains("Eurosport", true) -> 2
    name.contains("Premier Sports", true) || name.contains("Viaplay", true) -> 3
    else -> 9
}

private fun sortForCategory(
    list: List<Triple<String, Int, LiveChannel>>,
    category: String
): List<Triple<String, Int, LiveChannel>> =
    if (category == "Sports" || category == "UK")
        list.sortedWith(compareBy({ ukSportsRank(it.third.name) }, { it.third.name.lowercase() }))
    else list

@Composable
private fun LiveCinemaScreen(
    allChannels: List<Triple<String, Int, LiveChannel>>,
    matches: List<Match>?,
    category: String,
    currentName: String,
    currentLogo: String?,
    buffering: Boolean,
    status: String,
    muted: Boolean,
    player: ExoPlayer?,
    onToggleMute: () -> Unit,
    onSelectCategory: (String) -> Unit,
    onChannelFocused: (String, Int, String, String?) -> Unit,
    onOpenChannel: (String, Int, String, String?) -> Unit,
    onToggleFav: (String, Int, String, String?, String?) -> Unit,
    isFav: (String, Int) -> Boolean,
    favourites: List<Library.ChannelFav>,
    recent: List<Library.ChannelFav>,
    onOpenFav: (Library.ChannelFav) -> Unit,
    onOpenMatch: (Match) -> Unit,
    onBack: () -> Unit
) {
    val scope = rememberCoroutineScope()
    var visibleChannels by remember(allChannels, category) {
        mutableStateOf(
            sortForCategory(
                if (category == "All") allChannels
                else allChannels.filter { (_, _, ch) -> (ch.group ?: "General").equals(category, true) },
                category
            )
        )
    }
    LaunchedEffect(category, allChannels) {
        val base = if (category == "All") allChannels
        else allChannels.filter { (_, _, ch) -> (ch.group ?: "General").equals(category, true) }
        visibleChannels = sortForCategory(base, category)
    }
    // Merge favourites row (from Library) for the Favourites chip.

    Box(Modifier.fillMaxSize().background(Color(0xFF0B0B0D))) {
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(start = 64.dp, bottom = 40.dp)
        ) {
            // ---------- preview window + live sports side panel ----------
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(top = 24.dp, start = 24.dp, end = 24.dp)
                    .height(360.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    Modifier
                        .weight(3f)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color.Black)
                ) {
                    if (player != null) {
                        AndroidView(
                            factory = { ctx ->
                                PlayerView(ctx).apply {
                                    this.player = player
                                    resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                                    useController = false
                                    setShowBuffering(PlayerView.SHOW_BUFFERING_NEVER)
                                }
                            },
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                    Row(Modifier.align(Alignment.TopStart).padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            Modifier.background(BX.Red, RoundedCornerShape(4.dp)).padding(horizontal = 8.dp, vertical = 3.dp)
                        ) {
                            Text("LIVE", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Black, letterSpacing = 2.sp)
                        }
                        Spacer(Modifier.width(10.dp))
                        Text(currentName.ifBlank { "Select a channel" }, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                    }
                    if (buffering) {
                        Box(Modifier.align(Alignment.Center)) { DrawIcon(Ic.Live, 40.dp, BX.Red) }
                    } else if (status.isNotBlank()) {
                        Text(status, color = Color(0xFFFF6B73), fontSize = 14.sp, modifier = Modifier.align(Alignment.Center))
                    }
                    Row(Modifier.align(Alignment.BottomStart).padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        DrawIcon(Ic.Live, 18.dp, BX.Red)
                        Spacer(Modifier.width(8.dp))
                        Text(currentName, color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Black, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Row(Modifier.align(Alignment.BottomEnd).padding(16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        MuteButton(muted, onToggleMute)
                    }
                }
                SportsSidePanel(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(12.dp)),
                    matches = matches ?: emptyList(),
                    onOpenMatch = onOpenMatch
                )
            }

            // ---------- category chips ----------
            Row(
                Modifier.padding(start = 24.dp, top = 18.dp, end = 24.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                hubCategories.forEach { c ->
                    val selected = c == category
                    var chipFocused by remember { mutableStateOf(false) }
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(18.dp))
                            .background(
                                when {
                                    chipFocused -> Color.White
                                    selected -> Color(0xFF3A3A3A)
                                    else -> Color(0xFF17181B)
                                }
                            )
                            .border(
                                width = if (selected && !chipFocused) 2.dp else 0.dp,
                                color = if (selected && !chipFocused) BX.Red else Color.Transparent,
                                shape = RoundedCornerShape(18.dp)
                            )
                            .onFocusChanged { chipFocused = it.isFocused }
                            .clickable { onSelectCategory(c) }
                            .padding(horizontal = 16.dp, vertical = 8.dp)
                    ) {
                        Text(
                            c,
                            color = if (chipFocused) Color.Black else if (selected) Color.White else Color(0xFFB3B3B3),
                            fontSize = 14.sp,
                            fontWeight = if (selected || chipFocused) FontWeight.Bold else FontWeight.Medium
                        )
                    }
                }
            }

            // ---------- favourites ----------
            if (favourites.isNotEmpty()) {
                Text(
                    "Favourites",
                    color = Color.White,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(start = 24.dp, top = 16.dp)
                )
                LazyRow(
                    Modifier.padding(top = 10.dp),
                    contentPadding = PaddingValues(horizontal = 24.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    items(favourites, key = { "fav_${it.provider}_${it.index}" }) { f ->
                        ChannelTile(
                            provider = f.provider,
                            index = f.index,
                            channel = LiveChannel(f.name, "", emptyMap(), f.logo, f.group, null),
                            fav = true,
                            onFocused = {},
                            onOpen = { onOpenFav(f) },
                            onToggleFav = { onToggleFav(f.provider, f.index, f.name, f.logo, f.group) }
                        )
                    }
                }
            }

            // ---------- recently played ----------
            if (recent.isNotEmpty()) {
                Text(
                    "Recently played",
                    color = Color.White,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(start = 24.dp, top = 16.dp)
                )
                LazyRow(
                    Modifier.padding(top = 10.dp),
                    contentPadding = PaddingValues(horizontal = 24.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    items(recent, key = { "rec_${it.provider}_${it.index}" }) { f ->
                        ChannelTile(
                            provider = f.provider,
                            index = f.index,
                            channel = LiveChannel(f.name, "", emptyMap(), f.logo, f.group, null),
                            fav = isFav(f.provider, f.index),
                            onFocused = {},
                            onOpen = { onOpenFav(f) },
                            onToggleFav = { onToggleFav(f.provider, f.index, f.name, f.logo, f.group) }
                        )
                    }
                }
            }

            // ---------- channel row ----------
            Text(
                "Channels",
                color = Color.White,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(start = 24.dp, top = 16.dp)
            )
            LazyRow(
                Modifier.padding(top = 10.dp),
                contentPadding = PaddingValues(horizontal = 24.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                items(visibleChannels, key = { "${it.first}_${it.second}" }) { (provider, index, ch) ->
                    ChannelTile(
                        provider = provider,
                        index = index,
                        channel = ch,
                        fav = isFav(provider, index),
                        onFocused = { onChannelFocused(provider, index, ch.name, ch.logo) },
                        onOpen = { onOpenChannel(provider, index, ch.name, ch.logo) },
                        onToggleFav = { onToggleFav(provider, index, ch.name, ch.logo, ch.group) }
                    )
                }
            }

            // ---------- live sports moved into the side panel beside the preview ----------
        }
    }
}

/** League -> likely UK/international channel carrying it (best effort, shown as "On …"). */
private fun channelForLeague(league: String): String? = when {
    league.contains("Premier League", true) -> "Sky Sports / TNT Sports"
    league.contains("Champions League", true) -> "TNT Sports"
    league.contains("La Liga", true) -> "Premier Sports"
    league.contains("Serie A", true) || league.contains("Bundesliga", true) -> "TNT Sports"
    league.contains("Kenyan", true) -> "SuperSport"
    league.contains("CAF", true) || league.contains("Africa", true) -> "SuperSport"
    league.contains("Nigeria", true) -> "SuperSport"
    league.contains("NFL", true) -> "Sky Sports NFL"
    league.contains("NBA", true) -> "TNT Sports / NBA TV"
    league.contains("NHL", true) -> "Premier Sports"
    league.contains("MLB", true) -> "TNT Sports"
    league.contains("UFC", true) -> "TNT Sports"
    league.contains("Boxing", true) -> "Sky Sports / DAZN"
    league.contains("Tennis", true) -> "Sky Sports Tennis"
    else -> null
}

private enum class SportsFilter { LIVE, FINISHED, UPCOMING }

@Composable
private fun SportsSidePanel(
    modifier: Modifier,
    matches: List<Match>,
    onOpenMatch: (Match) -> Unit
) {
    var filter by remember { mutableStateOf(SportsFilter.LIVE) }
    var league by remember { mutableStateOf("All") }
    val leagues = remember(matches) {
        listOf("All") + matches.map { it.league }.distinct().sorted()
    }
    val shown = remember(matches, filter, league) {
        matches.filter { m ->
            (league == "All" || m.league == league) && when (filter) {
                SportsFilter.LIVE -> m.state == "LIVE"
                SportsFilter.FINISHED -> m.state == "FINAL"
                SportsFilter.UPCOMING -> m.state == "SCHEDULED"
            }
        }
    }

    Column(
        modifier.background(Color(0xFF141518)).padding(14.dp)
    ) {
        Text("Live sports", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Black)
        Spacer(Modifier.height(8.dp))
        // LIVE / FINISHED / UPCOMING tabs
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            SportsFilterChip("LIVE", filter == SportsFilter.LIVE) { filter = SportsFilter.LIVE }
            SportsFilterChip("FT", filter == SportsFilter.FINISHED) { filter = SportsFilter.FINISHED }
            SportsFilterChip("NEXT", filter == SportsFilter.UPCOMING) { filter = SportsFilter.UPCOMING }
        }
        Spacer(Modifier.height(6.dp))
        // league chips (horizontal scroll)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(leagues) { lg ->
                SportsFilterChip(shortLeague(lg), league == lg) { league = lg }
            }
        }
        Spacer(Modifier.height(8.dp))
        if (shown.isEmpty()) {
            Text(
                when (filter) {
                    SportsFilter.LIVE -> "No live matches now."
                    SportsFilter.FINISHED -> "No finished matches."
                    SportsFilter.UPCOMING -> "No upcoming matches."
                },
                color = Color(0xFFB3B3B3), fontSize = 13.sp
            )
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(shown, key = { "${it.home}|${it.away}|${it.startTime}" }) { m ->
                    SportsPanelRow(m, onOpenMatch)
                }
            }
        }
    }
}

private fun shortLeague(l: String): String = when {
    l == "All" -> "All"
    l.contains("Premier League", true) -> "EPL"
    l.contains("Champions League", true) -> "UCL"
    l.contains("La Liga", true) -> "LaLiga"
    l.contains("Kenyan", true) -> "Kenya"
    l.contains("CAF", true) || l.contains("Africa", true) -> "Africa"
    else -> l.split(" ").firstOrNull()?.take(8) ?: l
}

@Composable
private fun SportsFilterChip(label: String, selected: Boolean, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Box(
        Modifier
            .clip(RoundedCornerShape(12.dp))
            .background(if (focused) Color.White else if (selected) Color(0xFF3A3A3A) else Color(0xFF202126))
            .border(if (selected && !focused) 2.dp else 0.dp, BX.Red, RoundedCornerShape(12.dp))
            .onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 4.dp)
    ) {
        Text(
            label,
            color = if (focused) Color.Black else Color.White,
            fontSize = 11.sp,
            fontWeight = if (selected || focused) FontWeight.Bold else FontWeight.Medium
        )
    }
}

@Composable
private fun SportsPanelRow(m: Match, onOpenMatch: (Match) -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(if (focused) Color.White.copy(alpha = 0.14f) else Color(0xFF1C1D22))
            .border(if (focused) 2.dp else 0.dp, Color.White, RoundedCornerShape(8.dp))
            .onFocusChanged { focused = it.isFocused }
            .clickable { onOpenMatch(m) }
            .padding(horizontal = 8.dp, vertical = 6.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                when (m.state) {
                    "LIVE" -> "LIVE"
                    "SCHEDULED" -> m.clock ?: "UP"
                    else -> "FT"
                },
                color = if (m.isLive) BX.Red else Color(0xFFB3B3B3),
                fontSize = 10.sp,
                fontWeight = FontWeight.Black,
                modifier = Modifier.width(34.dp)
            )
            Column(Modifier.weight(1f)) {
                Text("${m.home} v ${m.away}", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(m.league, color = Color(0xFFB3B3B3), fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (m.homeScore != null && m.awayScore != null) {
                Text("${m.homeScore}-${m.awayScore}", color = if (m.isLive) BX.Green else Color.White, fontSize = 13.sp, fontWeight = FontWeight.Black)
            }
        }
        if (m.state != "FINAL") {
            channelForLeague(m.league)?.let { ch ->
                Text("On $ch", color = Color(0xFF8A8A8A), fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 34.dp))
            }
        }
    }
}

@Composable
private fun MuteButton(muted: Boolean, onToggle: () -> Unit) {
    Box(
        Modifier
            .clip(RoundedCornerShape(18.dp))
            .background(Color.White.copy(alpha = 0.16f))
            .clickable(onClick = onToggle)
            .padding(horizontal = 14.dp, vertical = 8.dp)
    ) {
        Text(
            if (muted) "🔇 Muted" else "🔊 Sound on",
            color = Color.White,
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold
        )
    }
}

@Composable
private fun ChannelTile(
    provider: String,
    index: Int,
    channel: LiveChannel,
    fav: Boolean,
    onFocused: () -> Unit,
    onOpen: () -> Unit,
    onToggleFav: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    val requester = remember { FocusRequester() }
    Column(Modifier.width(152.dp)) {
        Box(
            Modifier
                .height(86.dp)
                .width(152.dp)
                .clip(RoundedCornerShape(10.dp))
                .focusRequester(requester)
                .onFocusChanged { st ->
                    focused = st.isFocused
                }
                .clickable(onClick = onOpen)
                .border(
                    width = if (focused) 3.dp else 0.dp,
                    color = if (focused) Color.White else Color.Transparent,
                    shape = RoundedCornerShape(10.dp)
                )
                .background(Color(0xFF141518))
        ) {
            if (!channel.logo.isNullOrBlank()) {
                coil.compose.AsyncImage(
                    model = channel.logo,
                    contentDescription = channel.name,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Fit
                )
            } else {
                Box(Modifier.fillMaxSize().background(Color(0xFF17181B)), contentAlignment = Alignment.Center) {
                    Text(
                        channel.name.take(4).uppercase(),
                        color = Color(0xFFB3B3B3),
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Black
                    )
                }
            }
            // number badge
            Box(
                Modifier.align(Alignment.TopStart).padding(6.dp)
                    .background(Color.Black.copy(alpha = 0.7f), RoundedCornerShape(4.dp))
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            ) {
                Text("${index + 1}", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }
            // fav star
            Box(
                Modifier.align(Alignment.TopEnd).padding(6.dp).clickable(onClick = onToggleFav)
            ) {
                Text(if (fav) "★" else "☆", color = if (fav) Color(0xFFFFD700) else Color.White.copy(alpha = 0.6f), fontSize = 18.sp)
            }
        }
        Text(channel.name, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
        Text(channel.group ?: "", color = Color(0xFFB3B3B3), fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun MatchPill(m: Match, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Row(
        Modifier
            .width(280.dp)
            .height(64.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(if (focused) Color(0xFF17181B) else Color(0xFF141518))
            .onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onClick)
            .border(if (focused) 2.dp else 0.dp, Color.White, RoundedCornerShape(12.dp))
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text("${m.home} vs ${m.away}", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(m.league, color = Color(0xFFB3B3B3), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Text(
            when (m.state) {
                "LIVE" -> "LIVE"
                "SCHEDULED" -> m.clock ?: "UP"
                else -> "FT"
            },
            color = if (m.isLive) BX.Red else Color(0xFFB3B3B3),
            fontSize = 13.sp,
            fontWeight = FontWeight.Black,
            letterSpacing = 1.sp
        )
    }
}
