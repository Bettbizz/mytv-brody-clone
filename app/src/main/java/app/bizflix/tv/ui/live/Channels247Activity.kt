package app.bizflix.tv.ui.live

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items as lazyItems
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import app.bizflix.tv.data.Library
import app.bizflix.tv.sources.LiveTvRepository
import app.bizflix.tv.sources.LiveTvRepository.LiveChannel
import app.bizflix.tv.ui.player.PlayerActivity
import app.bizflix.tv.ui.theme.BX
import app.bizflix.tv.ui.theme.DrawIcon
import app.bizflix.tv.ui.theme.Ic
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 24/7 hub (T1 "Always-On Window"): a huge live preview window on top, a
 * Genres / Pluto / Countries pill switcher, genre chips and a single row of channel tiles
 * (24/7 badge). Countries map to real live country channel line-ups. Everything the previous
 * screen offered is kept — only the layout changed.
 */
class Channels247Activity : ComponentActivity() {

    private var previewPlayer: ExoPlayer? = null
    private var previewName by mutableStateOf("Select a channel")
    private var previewMuted by mutableStateOf(true)
    private var previewKey: String = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Library.init(this)
        LiveTvRepository.ensureInit(this)

        val exo = app.bizflix.tv.ui.player.PlaybackTuning.builder(this)
            .setLoadControl(
                DefaultLoadControl.Builder()
                    .setBufferDurationsMs(4_000, 12_000, 1_000, 2_000)
                    .setTargetBufferBytes(16 * 1024 * 1024)
                    .setPrioritizeTimeOverSizeThresholds(false)
                    .build()
            )
            .build()
        exo.volume = 0f
        previewPlayer = exo
        startPreview()

        setContent {
            BackHandler {
                if (isTaskRoot) startActivity(Intent(this, app.bizflix.tv.ui.MainActivity::class.java))
                finish()
            }
            MaterialTheme {
                Channels247Screen(
                    onBack = { finish() },
                    onPreview = { c -> tunePreview(c.first, c.second, c.third.name) },
                    onFullScreen = { openFullScreen() },
                    onCountry = { country, tv ->
                        startActivity(
                            Intent(this, CountryChannelActivity::class.java)
                                .putExtra("country", country.code)
                                .putExtra("countryName", country.label)
                                .putExtra("isTv", tv)
                        )
                    },
                    player = previewPlayer,
                    sceneName = previewName,
                    muted = previewMuted,
                    onToggleMute = {
                        previewMuted = !previewMuted
                        previewPlayer?.volume = if (previewMuted) 0f else 1f
                    }
                )
            }
        }
    }

    private fun startPreview() {
        val saved = Library.lastWatchedChannel
        if (saved.isNullOrBlank()) { previewName = "Select a channel"; return }
        previewKey = saved
        loadPreview(saved, null)
    }

    /** Tapping a channel tunes the preview (does not leave the screen). */
    private fun tunePreview(provider: String, index: Int, name: String) {
        val key = "$provider:$index"
        previewKey = key
        previewName = name
        Library.lastWatchedChannel = key
        Library.lastWatchedChannelName = name
        loadPreview(key, name)
    }

    private fun loadPreview(key: String, name: String?) {
        val provider = key.substringBefore(':')
        val index = key.substringAfter(':', "").toIntOrNull() ?: return
        lifecycleScope.launch {
            val ch = withContext(Dispatchers.IO) {
                runCatching { LiveTvRepository.getChannels(provider).getOrNull(index) }.getOrNull()
            } ?: return@launch
            if (ch.url.isBlank()) return@launch
            previewName = name ?: ch.name
            val playable = if (app.bizflix.tv.sources.CdnLiveTv.isCdnLive(ch.url)) {
                withContext(Dispatchers.IO) { app.bizflix.tv.sources.CdnLiveTv.resolve(ch.url) } ?: return@launch
            } else {
                ch.url
            }
            previewPlayer?.apply {
                setMediaItem(MediaItem.fromUri(playable))
                prepare()
                playWhenReady = true
            }
        }
    }

    /** Fullscreen button on the preview: open the tuned channel in the full player. */
    private fun openFullScreen() {
        val key = previewKey.ifBlank { Library.lastWatchedChannel ?: return }
        startActivity(
            Intent(this, PlayerActivity::class.java).apply {
                putExtra("tmdb_id", -1)
                putExtra("name", previewName)
                putExtra("is_series", false)
                putExtra("queryOverride", key)
            }
        )
    }

    override fun onDestroy() {
        previewPlayer?.release()
        previewPlayer = null
        super.onDestroy()
    }
}

private data class CountryOpt(val label: String, val code: String)

private val COUNTRIES_247 = listOf(
    CountryOpt("Kenya", "KE"), CountryOpt("South Africa", "ZA"), CountryOpt("Nigeria", "NG"),
    CountryOpt("Ghana", "GH"), CountryOpt("Egypt", "EG"), CountryOpt("Tanzania", "TZ"),
    CountryOpt("Uganda", "UG"), CountryOpt("Morocco", "MA"), CountryOpt("Ethiopia", "ET"),
    CountryOpt("Zimbabwe", "ZW"), CountryOpt("Namibia", "NA"), CountryOpt("Senegal", "SN"),
    CountryOpt("Ivory Coast", "CI"), CountryOpt("Cameroon", "CM"),
    CountryOpt("United States", "US"), CountryOpt("United Kingdom", "GB"),
    CountryOpt("Canada", "CA"), CountryOpt("France", "FR"), CountryOpt("Germany", "DE"),
    CountryOpt("Spain", "ES"), CountryOpt("Italy", "IT"), CountryOpt("India", "IN"),
    CountryOpt("Japan", "JP"), CountryOpt("South Korea", "KR"), CountryOpt("Brazil", "BR")
)

private val GENRES_247 = listOf(
    "Action", "Comedy", "Drama", "Thriller", "Sci-Fi", "Horror", "Romance",
    "Animation", "Family", "Documentary", "Crime", "Reality"
)

private fun genreMatches(genre: String, ch: LiveChannel): Boolean {
    val s = "${ch.name} ${ch.group.orEmpty()}".lowercase()
    if (listOf("sport", "espn", "news", "cnn", "msnbc", "fox news", "weather").any { s.contains(it) }) return false
    return when (genre) {
        "Action" -> listOf("action", "adrenaline", "adventure").any { s.contains(it) }
        "Comedy" -> listOf("comedy", "laugh", "sitcom").any { s.contains(it) }
        "Drama" -> listOf("drama", "love").any { s.contains(it) }
        "Thriller" -> listOf("thriller", "mystery", "crime").any { s.contains(it) }
        "Sci-Fi" -> listOf("sci-fi", "scifi", "science fiction", "space").any { s.contains(it) }
        "Horror" -> listOf("horror", "zombie", "haunt").any { s.contains(it) }
        "Romance" -> listOf("romance", "love", "dating").any { s.contains(it) }
        "Animation" -> listOf("animation", "anime", "cartoon", "kids").any { s.contains(it) }
        "Family" -> listOf("family", "kids", "junior").any { s.contains(it) }
        "Documentary" -> listOf("documentary", "docu", "nature", "history").any { s.contains(it) }
        "Crime" -> listOf("crime", "detective", "murder", "law & order").any { s.contains(it) }
        "Reality" -> listOf("reality", "bake", "housewives", "top model").any { s.contains(it) }
        else -> true
    }
}

private enum class Tab247(val label: String) { GENRES("Genres"), PLUTO("Pluto"), COUNTRIES("Countries") }

@Composable
private fun Channels247Screen(
    onBack: () -> Unit,
    onPreview: (Triple<String, Int, LiveChannel>) -> Unit,
    onFullScreen: () -> Unit,
    onCountry: (CountryOpt, Boolean) -> Unit,
    player: ExoPlayer?,
    sceneName: String,
    muted: Boolean,
    onToggleMute: () -> Unit
) {
    var tab by remember { mutableStateOf(Tab247.GENRES) }
    var isTv by remember { mutableStateOf(false) }
    var genre by remember { mutableStateOf("Action") }
    var channels by remember { mutableStateOf<List<Triple<String, Int, LiveChannel>>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    val firstTab = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        loading = true
        channels = withContext(Dispatchers.IO) {
            val providers = listOf("PLUTO_TV", "US_TV", "UK_TV", "WORLD_MOVIES", "DOCUMENTARY",
                "KENYA", "SOUTH_AFRICA", "NIGERIA", "GHANA", "EGYPT", "TANZANIA", "UGANDA")
            providers.flatMap { p ->
                runCatching { LiveTvRepository.getChannels(p) }
                    .getOrDefault(emptyList())
                    .mapIndexed { i, ch -> Triple(p, i, ch) }
            }
        }
        loading = false
    }
    LaunchedEffect(Unit) { delay(100); runCatching { firstTab.requestFocus() } }

    val pluto = remember(channels) { channels.filter { it.first == "PLUTO_TV" } }
    val genreList = remember(channels, genre) { channels.filter { genreMatches(genre, it.third) }.take(120) }

    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFF14161C), Color(0xFF0A0A0C))))) {
        Column(Modifier.fillMaxSize()) {
            // ---------- T1: full-bleed live window (edge-to-edge, fades into the page) ----------
            Preview247(
                Modifier.fillMaxWidth().height(460.dp).clip(RoundedCornerShape(0.dp)),
                player = player,
                sceneName = sceneName,
                muted = muted,
                onToggleMute = onToggleMute,
                onFullScreen = onFullScreen
            )
            Column(Modifier.weight(1f).padding(start = 32.dp, end = 32.dp, top = 4.dp)) {

            // ---------- header: title + pill switcher + Movies/TV ----------
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(44.dp).clip(RoundedCornerShape(8.dp)).clickable(onClick = onBack),
                    contentAlignment = Alignment.Center
                ) { DrawIcon(Ic.Back, 24.dp, BX.Ink) }
                Spacer(Modifier.width(14.dp))
                Text("24/7 Channels", color = BX.Ink, fontSize = 26.sp, fontWeight = FontWeight.Black)
                Spacer(Modifier.width(24.dp))
                Row(
                    Modifier.clip(RoundedCornerShape(24.dp)).background(Color.White.copy(alpha = 0.07f)).padding(3.dp),
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Tab247.entries.forEach { t ->
                        var f by remember(t) { mutableStateOf(false) }
                        Box(
                            Modifier
                                .height(38.dp)
                                .then(if (t == Tab247.GENRES) Modifier.focusRequester(firstTab) else Modifier)
                                .clip(RoundedCornerShape(20.dp))
                                .background(if (tab == t) BX.Ink else Color.Transparent)
                                .border(if (f) 2.dp else 0.dp, BX.Red, RoundedCornerShape(20.dp))
                                .onFocusChanged { f = it.isFocused }
                                .clickable { tab = t }
                                .padding(horizontal = 18.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(t.label, color = if (tab == t) BX.Black else BX.Ink2, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
                Spacer(Modifier.weight(1f))
                if (tab != Tab247.PLUTO) {
                    TypeToggle(isTv) { isTv = it }
                }
            }

            Spacer(Modifier.height(12.dp))

            when (tab) {
                Tab247.GENRES -> {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        lazyItems(GENRES_247) { g ->
                            var f by remember(g) { mutableStateOf(false) }
                            Box(
                                Modifier
                                    .height(38.dp)
                                    .clip(RoundedCornerShape(19.dp))
                                    .background(if (g == genre) BX.Ink else Color.White.copy(alpha = 0.07f))
                                    .border(2.dp, if (f) BX.Red else Color.Transparent, RoundedCornerShape(19.dp))
                                    .onFocusChanged { f = it.isFocused }
                                    .clickable { genre = g }
                                    .padding(horizontal = 16.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(g, color = if (g == genre) BX.Black else BX.Ink2, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    ChannelRow(genreList, loading) { onPreview(it) }
                }
                Tab247.PLUTO -> {
                    Spacer(Modifier.height(6.dp))
                    ChannelRow(pluto, loading) { onPreview(it) }
                }
                Tab247.COUNTRIES -> {
                    Spacer(Modifier.height(6.dp))
                    LazyVerticalGrid(
                        modifier = Modifier.weight(1f),
                        columns = GridCells.Adaptive(200.dp),
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                        contentPadding = PaddingValues(bottom = 40.dp)
                    ) {
                        itemsIndexed(COUNTRIES_247, key = { _, c -> c.code }) { _, c ->
                            CountryCard(c) { onCountry(c, isTv) }
                        }
                    }
                }
            }
            }
        }
    }
}

@Composable
private fun Preview247(
    modifier: Modifier,
    player: ExoPlayer?,
    sceneName: String,
    muted: Boolean,
    onToggleMute: () -> Unit,
    onFullScreen: () -> Unit
) {
    Box(modifier.background(Color.Black)) {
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
        // Left scrim so the bottom-left title stays crisp over bright frames.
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
        Row(Modifier.align(Alignment.TopStart).padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.background(BX.Red, RoundedCornerShape(4.dp)).padding(horizontal = 8.dp, vertical = 3.dp)) {
                Text("24/7", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Black, letterSpacing = 1.5.sp)
            }
        }
        Text(
            sceneName, color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Black,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.align(Alignment.BottomStart).padding(16.dp)
        )
        Row(
            Modifier.align(Alignment.BottomEnd).padding(14.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            PreviewAct(if (muted) "Muted" else "Sound on", onToggleMute)
            PreviewAct("Fullscreen", onFullScreen)
        }
    }
}

@Composable
private fun PreviewAct(label: String, onClick: () -> Unit) {
    var f by remember { mutableStateOf(false) }
    Box(
        Modifier
            .clip(RoundedCornerShape(20.dp))
            .background(if (f) Color.White else Color.White.copy(alpha = 0.16f))
            .border(if (f) 2.dp else 0.dp, Color.White, RoundedCornerShape(20.dp))
            .onFocusChanged { f = it.isFocused }
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 9.dp)
    ) {
        Text(label, color = if (f) Color.Black else Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun TypeToggle(isTv: Boolean, onPick: (Boolean) -> Unit) {
    Row(
        Modifier.clip(RoundedCornerShape(24.dp)).background(Color.White.copy(alpha = 0.07f)).padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        listOf(false to "Movies", true to "TV").forEach { (value, label) ->
            var f by remember(value) { mutableStateOf(false) }
            Box(
                Modifier
                    .height(36.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(if (isTv == value) BX.Red else Color.Transparent)
                    .border(if (f) 2.dp else 0.dp, BX.Ink, RoundedCornerShape(18.dp))
                    .onFocusChanged { f = it.isFocused }
                    .clickable { onPick(value) }
                    .padding(horizontal = 14.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(label, color = if (isTv == value) Color.White else BX.Ink2, fontSize = 13.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun ChannelRow(
    list: List<Triple<String, Int, LiveChannel>>,
    loading: Boolean,
    onPlay: (Triple<String, Int, LiveChannel>) -> Unit
) {
    LazyRow(
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(bottom = 24.dp)
    ) {
        lazyItems(list, key = { "${it.first}:${it.second}" }) { c ->
            var f by remember { mutableStateOf(false) }
            val sc by androidx.compose.animation.core.animateFloatAsState(
                if (f) 1.05f else 1f, androidx.compose.animation.core.tween(120), label = "t247"
            )
            Column(
                Modifier
                    .width(210.dp)
                    .graphicsLayer { scaleX = sc; scaleY = sc }
                    .onFocusChanged { f = it.isFocused }
                    .clickable { onPlay(c) },
                verticalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(118.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Brush.verticalGradient(listOf(Color(0xFF20222A), Color(0xFF121319))))
                        .border(1.dp, if (f) Color.White.copy(alpha = 0.9f) else Color.White.copy(alpha = 0.08f), RoundedCornerShape(12.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    val logo = c.third.logo
                    if (!logo.isNullOrBlank()) {
                        AsyncImage(
                            model = logo,
                            contentDescription = c.third.name,
                            modifier = Modifier.fillMaxWidth().padding(16.dp),
                            contentScale = ContentScale.Fit
                        )
                    } else {
                        Text(c.third.name, color = BX.Ink2, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 2)
                    }
                    if (f) { Box(Modifier.matchParentSize().border(3.dp, BX.Red, RoundedCornerShape(12.dp))) }
                    Box(
                        Modifier.align(Alignment.TopStart).padding(7.dp)
                            .clip(RoundedCornerShape(5.dp)).background(BX.Red)
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    ) { Text("24/7", color = Color.White, fontSize = 9.sp, fontWeight = FontWeight.Black) }
                }
                Text(
                    c.third.name,
                    color = if (f) Color.White else Color(0xFFE8E8EA),
                    fontSize = 13.sp,
                    fontWeight = if (f) FontWeight.Bold else FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text((c.third.group ?: "").ifBlank { "24/7 Channel" }, color = Color(0xFF8A8F9A), fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (loading) {
            lazyItems((0 until 8).toList()) {
                Box(Modifier.width(200.dp).height(112.dp).clip(RoundedCornerShape(9.dp)).background(BX.Panel))
            }
        }
    }
}

@Composable
private fun CountryCard(country: CountryOpt, onClick: () -> Unit) {
    var f by remember { mutableStateOf(false) }
    Row(
        Modifier
            .fillMaxWidth()
            .height(76.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(if (f) BX.Ink else BX.Panel)
            .border(if (f) 3.dp else 0.dp, BX.Red, RoundedCornerShape(12.dp))
            .onFocusChanged { f = it.isFocused }
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        AsyncImage(
            model = "https://flagcdn.com/w80/${country.code.lowercase()}.png",
            contentDescription = country.label,
            modifier = Modifier.size(width = 34.dp, height = 23.dp).clip(RoundedCornerShape(3.dp)),
            contentScale = ContentScale.Crop
        )
        Spacer(Modifier.width(12.dp))
        Text(
            country.label,
            color = if (f) BX.Black else BX.Ink,
            fontSize = 15.sp,
            fontWeight = FontWeight.Bold
        )
    }
}
