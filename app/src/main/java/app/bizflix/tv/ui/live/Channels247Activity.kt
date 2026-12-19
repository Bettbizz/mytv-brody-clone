package app.bizflix.tv.ui.live

import android.content.Intent
import android.os.Bundle
import android.view.KeyEvent as AndroidKeyEvent
import androidx.compose.ui.input.key.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.lazy.items as lazyItems
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.foundation.focusable
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import coil.request.ImageRequest
import app.bizflix.tv.data.ChannelFilter
import app.bizflix.tv.sources.EpgRepository
import app.bizflix.tv.data.Library
import app.bizflix.tv.sources.LiveTvRepository
import app.bizflix.tv.sources.LiveTvRepository.LiveChannel
import app.bizflix.tv.sources.NuvioSportsApi
import app.bizflix.tv.ui.player.LiveBufferMeter
import app.bizflix.tv.ui.player.LiveBufferStats
import app.bizflix.tv.ui.player.PlayerActivity
import app.bizflix.tv.ui.theme.BX
import app.bizflix.tv.ui.theme.DrawIcon
import app.bizflix.tv.ui.theme.Ic
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * LiveTV hub: one always-on preview window on top, a two-way switcher and a channel grid.
 *
 *  24/7    - Pluto TV only, with the genre filters preserved.
 *  LiveTV  - every live source we actually curate (Sky/TNT, world sports, world TV, local
 *            country line-ups), grouped as Sports / International Live / Local Live.
 */
class Channels247Activity : app.bizflix.tv.ui.common.TvActivity() {

    private var previewPlayer: ExoPlayer? = null
    private var previewName by mutableStateOf("Select a channel")
    private var previewMuted by mutableStateOf(true)
    /** On-video control sheet (phase 2): OK in fullscreen opens it, Back closes it. */
    private var controlsOpen by mutableStateOf(false)
    /** 0 = Auto, otherwise the max video height (1080 / 720 / 480). */
    private var qualityCap by mutableStateOf(0)
    private var subtitlesOn by mutableStateOf(false)
    private var previewBufferStats by mutableStateOf(LiveBufferStats())
    private var previewMeter: LiveBufferMeter? = null
    private var previewKey: String = ""
    /** Already-resolved URL of the tuned preview, handed to fullscreen so nothing re-resolves. */
    private var previewUrl: String? = null
    private var kidsOnly = false
    
    /** Track last clicked channel and time for double-click detection. */
    private var lastClickedKey: String = ""
    private var lastClickTime: Long = 0L

    /**
     * Fullscreen is the same preview stretched over the whole screen (queue #2): no second activity, no
     * pause, no re-prepare - the picture just grows, so there is no black frame, spinner or audio gap.
     */
    private var expanded by mutableStateOf(false)
    /** "Switching to X ..." while a zap is resolving (queue #4). */
    private var zapHint by mutableStateOf("")
    private val zapHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private val clearZap = Runnable { zapHint = "" }

    /** Sports match: a spinner while a stream is being found, then a notice if there is none. */
    private var sportsBusy by mutableStateOf(false)
    private var sportsBusyTitle by mutableStateOf("")
    private var sportsNotice by mutableStateOf<String?>(null)
    private val sportsNoticeHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private val clearSportsNotice = Runnable { sportsNotice = null }

    /** Tells Bizzfy TV's launcher which live channel the preview is playing, so Home can mirror it. */
    private val infoHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private val previewInfoTick = object : Runnable {
        override fun run() {
            val p = previewPlayer
            if (p == null || previewUrl.isNullOrBlank()) return
            previewMeter?.tick((p.bufferedPosition - p.currentPosition).coerceAtLeast(0L))
            if (p.isPlaying) sendPreviewInfo("playing")
            // Same trap as the movie player: re-post from outside the "is playing" branch, otherwise
            // a tick that lands during the first buffer ends the heartbeat before the channel starts.
            if (p.isPlaying || p.playbackState == Player.STATE_BUFFERING) {
                infoHandler.postDelayed(this, 1_000L)
            }
        }
    }

    private fun sendPreviewInfo(state: String) {
        val url = previewUrl ?: return
        try {
            val i = Intent("app.bizflix.tv.PLAY_INFO").setPackage("app.tvhome.launcher")
            i.putExtra("url", url)
            i.putExtra("mime", "application/x-mpegURL")
            i.putExtra("title", previewName)
            i.putExtra("isLive", true)
            i.putExtra("state", state)
            i.putExtra("positionMs", 0L)
            i.putExtra("durationMs", 0L)
            i.putExtra("ts", System.currentTimeMillis())
            sendBroadcast(i)
        } catch (_: Exception) {
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Library.init(this)
        LiveTvRepository.ensureInit(this)
        kidsOnly = intent.getBooleanExtra("kidsOnly", false)

        previewMeter = LiveBufferMeter(applicationContext) {
            // Only the fullscreen preview shows buffer stats; dropping the per-second state
            // update while the grid is visible avoids recomposing the whole Live TV screen.
            if (expanded) previewBufferStats = it
        }
        val exo = app.bizflix.tv.ui.player.PlaybackTuning.builder(this)
            .setLoadControl(
                DefaultLoadControl.Builder()
                    // Keep up to 90 s of read-ahead when the stream has it, but only wait 6 s to
                    // start and 4 s to recover: IPTV windows are short and a 20 s wait made every
                    // hiccup a long black screen.
                    .setBufferDurationsMs(20_000, 90_000, 6_000, 4_000)
                    .setTargetBufferBytes(32 * 1024 * 1024)
                    .setPrioritizeTimeOverSizeThresholds(false)
                    .build()
            )
            .build()
        exo.volume = 0f
        exo.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                previewMeter?.onState(playbackState)
            }

            override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                android.util.Log.w("BizflixBuffer", "preview error ${error.errorCodeName}")
                // Sliding-window HLS: rejoin at the live edge instead of staying on a black frame.
                if (error.errorCode == androidx.media3.common.PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW) {
                    previewPlayer?.let { p ->
                        runCatching {
                            p.seekToDefaultPosition()
                            p.prepare()
                            p.playWhenReady = true
                        }
                    }
                }
            }
        })
        previewPlayer = exo

        val initialGenre = intent.getStringExtra("genre").orEmpty()

        setContent {
            BackHandler {
                when {
                    // The "No streams" card takes Back first; it also fades after a few seconds.
                    sportsNotice != null -> sportsNotice = null
                    // Fullscreen: Back shrinks the same picture back into the preview, grid and all.
                    expanded -> expanded = false
                    isTaskRoot -> {
                        startActivity(Intent(this, app.bizflix.tv.ui.MainActivity::class.java))
                        finish()
                    }
                    else -> finish()
                }
            }
            MaterialTheme {
                Box(Modifier.fillMaxSize()) {
                    LiveTvScreen(
                        onBack = { finish() },
                        initialGenre = initialGenre,
                        kidsOnly = kidsOnly,
                        onPreview = { c -> tunePreview(c.first, c.second, c.third.name) },
                        onMatch = { playNuvioMatch(it) },
                        onFullScreen = { expanded = true },
                        player = previewPlayer,
                        sceneName = previewName,
                        muted = previewMuted,
                        bufferStats = previewBufferStats,
                        expanded = expanded,
                        zapHint = zapHint,
                        onToggleMute = {
                            previewMuted = !previewMuted
                            previewPlayer?.volume = if (previewMuted) 0f else 1f
                        }
                    )
                    // Sports match feedback: a blocking spinner while the stream is found, then a
                    // notice card when there is no stream (instead of a silent no-op).
                    if (sportsBusy) {
                        Box(
                            Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.62f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(
                                Modifier
                                    .clip(RoundedCornerShape(18.dp))
                                    .background(Color(0xFF16181F))
                                    .border(1.5.dp, Color(0xFF2A2D36), RoundedCornerShape(18.dp))
                                    .padding(horizontal = 36.dp, vertical = 28.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(14.dp)
                            ) {
                                CircularProgressIndicator(
                                    color = BX.Red,
                                    strokeWidth = 3.dp,
                                    modifier = Modifier.size(44.dp)
                                )
                                Text("Finding a stream…", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                                Text(
                                    sportsBusyTitle,
                                    color = Color.White.copy(alpha = 0.7f),
                                    fontSize = 14.sp,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    } else {
                        sportsNotice?.let { msg ->
                            Box(
                                Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Column(
                                    Modifier
                                        .clip(RoundedCornerShape(18.dp))
                                        .background(Color(0xFF2A1114))
                                        .border(1.5.dp, BX.Red.copy(alpha = 0.85f), RoundedCornerShape(18.dp))
                                        .padding(horizontal = 36.dp, vertical = 26.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Box(
                                        Modifier.size(46.dp).clip(CircleShape).background(BX.Red),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text("!", color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Black)
                                    }
                                    Text("No streams", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Black)
                                    Text(
                                        msg,
                                        color = Color.White.copy(alpha = 0.78f),
                                        fontSize = 15.sp,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                    if (expanded && controlsOpen) {
                        PlayerControlsSheet(
                            muted = previewMuted,
                            quality = qualityCap,
                            subtitles = subtitlesOn,
                            onToggleMute = {
                                previewMuted = !previewMuted
                                previewPlayer?.volume = if (previewMuted) 0f else 1f
                            },
                            onQuality = { q -> qualityCap = q; applyQualityCap() },
                            onSubtitles = { subtitlesOn = !subtitlesOn; applySubtitles() },
                            onClose = { controlsOpen = false }
                        )
                    }
                }
            }
        }
        // Let the Live TV grid paint first, then resume the last channel in the preview behind it.
        window.decorView.post { startPreview() }
    }

    /**
     * Fullscreen keys, handled here so the (invisible) grid never sees them:
     *   LEFT / RIGHT  zap to the previous / next channel in the same line-up
     *   OK / MENU     open the rich player (subtitles, sources, quality, mute, sports ticker)
     *   BACK          shrink back to the grid (nothing is re-created)
     */
    override fun dispatchKeyEvent(event: AndroidKeyEvent): Boolean {
        if (!expanded || controlsOpen) return super.dispatchKeyEvent(event)
        if (event.action != AndroidKeyEvent.ACTION_DOWN) {
            // Swallow the ups of the keys we handled so nothing double-fires.
            return when (event.keyCode) {
                AndroidKeyEvent.KEYCODE_BACK, AndroidKeyEvent.KEYCODE_DPAD_LEFT, AndroidKeyEvent.KEYCODE_DPAD_RIGHT,
                AndroidKeyEvent.KEYCODE_DPAD_CENTER, AndroidKeyEvent.KEYCODE_ENTER, AndroidKeyEvent.KEYCODE_MENU -> true
                else -> super.dispatchKeyEvent(event)
            }
        }
        return when (event.keyCode) {
            AndroidKeyEvent.KEYCODE_BACK -> { expanded = false; true }
            AndroidKeyEvent.KEYCODE_DPAD_LEFT -> { zap(-1); true }
            AndroidKeyEvent.KEYCODE_DPAD_RIGHT -> { zap(1); true }
            AndroidKeyEvent.KEYCODE_DPAD_CENTER, AndroidKeyEvent.KEYCODE_ENTER -> {
                // Open the on-video control sheet (mute / quality / subtitles) without leaving the player.
                controlsOpen = true
                true
            }
            // The rich player (subtitles, scores ticker, channel folders, live sports) is still one key away.
            AndroidKeyEvent.KEYCODE_MENU -> { openFullScreen(); true }
            AndroidKeyEvent.KEYCODE_DPAD_UP, AndroidKeyEvent.KEYCODE_DPAD_DOWN -> true
            else -> super.dispatchKeyEvent(event)
        }
    }

    /** Next / previous channel inside the current line-up, with the "Switching to ..." notice. */
    private fun zap(delta: Int) {
        val key = previewKey.ifBlank {
            if (kidsOnly) Library.lastWatchedKids247 else Library.lastWatchedChannel247
        } ?: return
        val provider = key.substringBefore(':')
        val index = key.substringAfter(':', "").toIntOrNull() ?: return
        lifecycleScope.launch {
            val next = withContext(Dispatchers.IO) {
                val list = runCatching { LiveTvRepository.getChannels(provider) }.getOrNull() ?: return@withContext null
                if (list.isEmpty()) null else {
                    val i = ((index + delta) % list.size + list.size) % list.size
                    i to list[i]
                }
            } ?: return@launch
            val (i, ch) = next
            zapHint = "Switching to ${ch.name} ..."
            zapHandler.removeCallbacks(clearZap)
            zapHandler.postDelayed(clearZap, 3_000L)
            tunePreview(provider, i, ch.name)
        }
    }

    /** Tapping a channel tunes the preview (does not leave the screen). */
    private fun tunePreview(provider: String, index: Int, name: String) {
        val key = "$provider:$index"
        val now = System.currentTimeMillis()
        
        // Double-click detection: same channel clicked within 500ms → grow the preview in place (no reload).
        if (key == lastClickedKey && now - lastClickTime < 500) {
            lastClickedKey = ""
            lastClickTime = 0L
            expanded = true
            return
        }
        lastClickedKey = key
        lastClickTime = now
        
        // If same channel is already playing, do nothing (single click on playing channel = no-op)
        if (key == previewKey && previewUrl != null) {
            return
        }
        
        previewKey = key
        previewName = name
        if (kidsOnly) {
            Library.lastWatchedKids247 = key
            Library.lastWatchedKids247Name = name
        } else {
            Library.lastWatchedChannel247 = key
            Library.lastWatchedChannel247Name = name
        }
        loadPreview(key, name)
    }

    private fun playNuvioMatch(match: NuvioSportsApi.Match) {
        if (sportsBusy) return
        val title = match.title.ifBlank { "this match" }
        sportsBusy = true
        sportsBusyTitle = title
        sportsNotice = null
        sportsNoticeHandler.removeCallbacks(clearSportsNotice)
        lifecycleScope.launch {
            val stream = runCatching { NuvioSportsApi.resolveMatch(this@Channels247Activity, match.id) }.getOrNull()
            sportsBusy = false
            if (stream == null) {
                // Say so on screen both ways: a notice card, not a silent no-op.
                val why = NuvioSportsApi.lastResolveError
                sportsNotice = if (why != null) "$why Can't play $title." else "No stream available for $title"
                sportsNoticeHandler.postDelayed(clearSportsNotice, 4500L)
                return@launch
            }
            startActivity(Intent(this@Channels247Activity, PlayerActivity::class.java).apply {
                putExtra("tmdb_id", -1)
                putExtra("name", match.title)
                putExtra("is_series", false)
                putExtra("channel247", true)
                // Mark the session as live so it gets live timing + the 20 s live buffer.
                putExtra("queryOverride", "NUVIO_SPORT:${match.id}")
                if (stream.isDirect) {
                    putExtra("directUrl", stream.url)
                    stream.mimeType?.let { putExtra("mime", it) }
                    stream.userAgent?.let { putExtra("ua", it) }
                    stream.referer?.let { putExtra("referer", it) }
                    stream.origin?.let { putExtra("origin", it) }
                    stream.cookie?.let { putExtra("cookie", it) }
                } else {
                    // Web Stream page (PPV.st etc.): the player lives inside the page, so the
                    // rich player opens it in its hidden WebView and sniffs the real playlist.
                    putExtra("embedUrl", stream.url)
                    stream.referer?.let { putExtra("embedReferer", it) }
                }
            })
        }
    }

    private fun loadPreview(key: String, name: String?) {
        val provider = key.substringBefore(':')
        val index = key.substringAfter(':', "").toIntOrNull() ?: return
        previewMeter?.reset(name ?: previewName)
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
            val item = MediaItem.Builder()
                .setUri(playable)
                .setMimeType("application/x-mpegURL")
                .setLiveConfiguration(
                    MediaItem.LiveConfiguration.Builder()
                        .setTargetOffsetMs(8_000)
                        .setMinOffsetMs(4_000)
                        .setMaxOffsetMs(20_000)
                        .build()
                )
                .build()
            previewPlayer?.apply {
                setMediaItem(item)
                prepare()
                playWhenReady = true
            }
            previewUrl = playable
            infoHandler.removeCallbacks(previewInfoTick)
            infoHandler.postDelayed(previewInfoTick, 1_500L)
        }
    }

    /** Fullscreen button on the preview: open the tuned channel in the full player. */
    private fun openFullScreen() {
        val key = previewKey.ifBlank {
            if (kidsOnly) Library.lastWatchedKids247 else Library.lastWatchedChannel247
        } ?: return
        // Stop the preview before handing off: otherwise the same channel plays twice (preview
        // audio/video underneath, player on top) and both decoders fight for bandwidth.
        previewPlayer?.pause()
        startActivity(
            Intent(this, PlayerActivity::class.java).apply {
                putExtra("tmdb_id", -1)
                putExtra("channel247", true)
                putExtra("name", previewName)
                putExtra("is_series", false)
                putExtra("queryOverride", key)
                // Hand over the URL the preview is already playing: the player starts from the
                // same stream instead of re-resolving, so going fullscreen feels like a scale-up.
                previewUrl?.let {
                    putExtra("directUrl", it)
                    putExtra("mime", "application/x-mpegURL")
                }
            }
        )
    }

    /** Apply the quality cap to the preview player (0 = Auto). */
    private fun applyQualityCap() {
        val p = previewPlayer ?: return
        val maxH = if (qualityCap == 0) Int.MAX_VALUE else qualityCap
        runCatching {
            p.trackSelectionParameters = p.trackSelectionParameters.buildUpon()
                .setMaxVideoSize(Int.MAX_VALUE, maxH)
                .build()
        }
    }

    /** Turn subtitles on/off on the preview player. */
    private fun applySubtitles() {
        val p = previewPlayer ?: return
        runCatching {
            p.trackSelectionParameters = p.trackSelectionParameters.buildUpon()
                .setTrackTypeDisabled(androidx.media3.common.C.TRACK_TYPE_TEXT, !subtitlesOn)
                .build()
        }
    }

    private fun startPreview() {
        val key = if (kidsOnly) Library.lastWatchedKids247 else Library.lastWatchedChannel247
        val name = if (kidsOnly) Library.lastWatchedKids247Name else Library.lastWatchedChannel247Name
        if (key == null) return
        previewKey = key
        previewName = name ?: "Select a channel"
        loadPreview(key, name)
    }

    override fun onResume() {
        super.onResume()
        // Coming back from fullscreen: the preview was paused for the handoff, so resume it.
        if (previewKey.isNotBlank()) previewPlayer?.playWhenReady = true
        infoHandler.removeCallbacks(previewInfoTick)
        infoHandler.postDelayed(previewInfoTick, 1_000L)
    }

    override fun onPause() {
        super.onPause()
        // The launcher is brought forward with moveTaskToFront, so this screen often goes PAUSED and is never
        // STOPPED — the preview kept playing under the launcher's PiP, which is the second audio stream the
        // viewer hears. Pausing here leaves exactly one player: the one on screen.
        if (previewPlayer?.isPlaying == true) sendPreviewInfo("playing")
        infoHandler.removeCallbacks(previewInfoTick)
        previewPlayer?.pause()
    }

    override fun onStop() {
        // Home pressed while a live channel is tuned: the launcher's Orbit card takes the stream over.
        // Tell it the URL, then let the preview stop so only one decoder runs.
        if (previewPlayer?.isPlaying == true) sendPreviewInfo("playing")
        infoHandler.removeCallbacks(previewInfoTick)
        previewPlayer?.pause()
        super.onStop()
    }

    override fun onDestroy() {
        infoHandler.removeCallbacks(previewInfoTick)
        sportsNoticeHandler.removeCallbacks(clearSportsNotice)
        previewMeter?.finish("preview closed")
        previewPlayer?.release()
        previewPlayer = null
        super.onDestroy()
    }
}

private val GENRES_247 = listOf(
    "All", "Kids", "Action", "Comedy", "Drama", "Thriller", "Sci-Fi", "Horror", "Romance",
    "Animation", "Family", "Documentary", "Crime", "Reality"
)

/** One folder in the left pane: a genre for 24/7, a country/source for LiveTV. */
private data class LiveFolder(val key: String, val label: String, val providers: List<String>)

private val GENRE_FOLDERS = GENRES_247.map { LiveFolder(it, it, listOf("PLUTO_TV")) }

/**
 * LiveTV folders: the three country folders first, then the remaining sources. (Australia is not
 * listed because there is no AU playlist yet; no empty folder.)
 */
private val COUNTRY_FOLDERS = listOf(
    LiveFolder(
        "AFRICA", "Africa",
        listOf("KENYA", "SOUTH_AFRICA", "NIGERIA", "GHANA", "EGYPT", "TANZANIA", "UGANDA", "AFRICA_ALL")
    ),
    LiveFolder("UK", "United Kingdom", listOf("UK_TV", "UK_SPORTS")),
    LiveFolder("US", "United States", listOf("US_TV")),
    LiveFolder("WORLD_NEWS", "World News", listOf("WORLD_NEWS")),
    LiveFolder("WORLD_MOVIES", "World Movies", listOf("WORLD_MOVIES")),
    LiveFolder("WORLD_SPORTS", "World Sports", listOf("WORLD_SPORTS")),
    LiveFolder("SPORTS_WORLD", "Sports World", listOf("SPORTS_WORLD")),
    LiveFolder("FREE_SPORTS", "Free Sports", listOf("FREE_SPORTS")),
    LiveFolder("DOCUMENTARY", "Documentary", listOf("DOCUMENTARY")),
    LiveFolder("SAMSUNG_TV", "Samsung TV", listOf("SAMSUNG_TV"))
)

private fun genreMatches(genre: String, ch: LiveChannel): Boolean {
    if (genre == "All") return true
    val s = "${ch.name} ${ch.group.orEmpty()}".lowercase()
    if (listOf("sport", "espn", "news", "cnn", "msnbc", "fox news", "weather").any { s.contains(it) }) return false
    return when (genre) {
        "Kids" -> ch.group.orEmpty().lowercase().contains("kids") ||
            listOf("kids", "cartoon", "junior", "paw patrol", "peppa", "sesame", "mister rogers", "nick jr", "disney junior").any { s.contains(it) }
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

private enum class Tab247(val label: String) { ALWAYS_ON("24/7"), LIVE("LiveTV"), SPORTS("Sports") }

private enum class LiveFilter(val label: String, val providers: List<String>) {
    SPORTS("Sports", listOf("UK_SPORTS", "WORLD_SPORTS", "SPORTS_WORLD", "FREE_SPORTS")),
    INTERNATIONAL("International Live", listOf("UK_TV", "US_TV", "WORLD_NEWS", "DOCUMENTARY")),
    LOCAL(
        "Local Live",
        listOf("KENYA", "SOUTH_AFRICA", "NIGERIA", "GHANA", "EGYPT", "TANZANIA", "UGANDA", "AFRICA_ALL")
    )
}

@Composable
private fun LiveTvScreen(
    onBack: () -> Unit,
    initialGenre: String = "",
    kidsOnly: Boolean = false,
    onPreview: (Triple<String, Int, LiveChannel>) -> Unit,
    onMatch: (NuvioSportsApi.Match) -> Unit,
    onFullScreen: () -> Unit,
    player: ExoPlayer?,
    sceneName: String,
    muted: Boolean,
    bufferStats: LiveBufferStats,
    expanded: Boolean,
    zapHint: String,
    onToggleMute: () -> Unit
) {
    val initial = initialGenre.takeIf { it.isNotBlank() } ?: if (kidsOnly) "Kids" else "All"
    val tabs = if (kidsOnly) listOf(Tab247.ALWAYS_ON) else Tab247.entries
    val genres = if (kidsOnly) listOf("Kids") else GENRES_247
    var tab by remember { mutableStateOf(Tab247.ALWAYS_ON) }
    var filter by remember { mutableStateOf(LiveFilter.SPORTS) }
    var genre by remember { mutableStateOf(initial) }
    // Folders: a genre for 24/7, a country/source for LiveTV. Null = the folder list itself is showing.
    // The last folder opened on each tab is remembered.
    val prefs = remember { Library.prefsRef() }
    val folderPref = if (tab == Tab247.ALWAYS_ON) "live_folder_247" else "live_folder_live"
    val folders = if (tab == Tab247.ALWAYS_ON) GENRE_FOLDERS else COUNTRY_FOLDERS
    var folder by remember(tab) {
        val saved = runCatching { prefs.getString(folderPref, null) }.getOrNull()
            ?.takeIf { k -> folders.any { it.key == k } }
        val fromIntent = if (tab == Tab247.ALWAYS_ON && initialGenre.isNotBlank()) {
            initialGenre.takeIf { g -> folders.any { it.key == g } }
        } else null
        mutableStateOf(saved ?: fromIntent)
    }
    var channels by remember { mutableStateOf<List<Triple<String, Int, LiveChannel>>>(emptyList()) }
    var sports by remember { mutableStateOf<List<NuvioSportsApi.Match>>(emptyList()) }
    /** Non-null when the sports addon is unreachable / not configured; shown above the board. */
    var sportsError by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(true) }
    // Back inside a folder returns to the folder list (sports has no folders).
    BackHandler(enabled = folder != null && tab != Tab247.SPORTS) { folder = null }
    val firstTab = remember { FocusRequester() }
    val listFocus = remember { FocusRequester() }
    // Which row currently owns listFocus: the row the user focused last, so Left from the
    // preview controls returns to THAT channel/folder (even when it was scrolled down), and
    // the FocusRequester stays attached instead of pointing at an off-screen item 0.
    var lastChannelPos by remember { mutableStateOf(0) }
    var lastFolderPos by remember { mutableStateOf(0) }
    val muteFocus = remember { FocusRequester() }
    val fullscreenFocus = remember { FocusRequester() }
    val tabFocusRequesters = remember { mutableMapOf<Tab247, FocusRequester>() }
    val ctx = LocalContext.current.applicationContext

    // Load only what the current tab needs: keeps first paint light and scrolling smooth.
    // ChannelFilter.version is a key so unticking a folder in Settings refreshes a live screen.
    // Read defensively: a global Compose state can throw here if it was created on another thread's
    // snapshot; a crash on entering Live TV is far worse than missing one auto-refresh.
    val filterVersion = runCatching { ChannelFilter.version }.getOrDefault(0)
    LaunchedEffect(tab, folder, filterVersion) {
        loading = true
        val folderKey = folder
        if (tab == Tab247.SPORTS) {
            channels = emptyList()
            // Only matches that actually have a stream are useful — most of the fixture list is posted
            // hours ahead with no source yet. Show the cached feed instantly, then refresh from Nuvio.
            val cached = withContext(Dispatchers.IO) { NuvioSportsApi.cachedMatches(ctx) }
                .filter { it.sources.isNotEmpty() }
            sports = cached
            loading = cached.isEmpty()
            val result = runCatching { NuvioSportsApi.refreshMatchesWithStatus(ctx) }.getOrNull()
            sportsError = result?.error
            if (result != null && result.reachable) {
                // The feed's sources are only a hint; keep the matches that really have a stream.
                val fresh = result.matches.filter { it.sources.isNotEmpty() }
                sports = NuvioSportsApi.onlyWithStreams(ctx, fresh)
            } else if (result != null) {
                // Addon unreachable: keep whatever the last successful feed saved on this TV.
                sports = result.matches.filter { it.sources.isNotEmpty() }
            }
        } else if (folderKey == null) {
            // The folder list is showing; there is no channel list to load yet.
            channels = emptyList()
        } else channels = withContext(Dispatchers.IO) {
            val providers = if (tab == Tab247.ALWAYS_ON) listOf("PLUTO_TV")
                else folders.firstOrNull { it.key == folderKey }?.providers ?: emptyList()
            providers.forEach { EpgRepository.ensureLoaded(ctx, it) }
            providers.flatMap { p ->
                runCatching { LiveTvRepository.getChannels(p) }
                    .getOrDefault(emptyList())
                    .mapIndexed { i, ch -> Triple(p, i, ch) }
            }.let { all ->
                // 24/7 folders are genres; LiveTV folders are their own provider.
                if (tab == Tab247.ALWAYS_ON) all.filter { genreMatches(folderKey, it.third) } else all
            }.take(400)
        }
        loading = false
    }
    // Streams are posted closer to kick-off: while the Sports tab is open, re-check the feed every minute
    // so newly added streams appear without leaving the screen.
    LaunchedEffect(tab) {
        if (tab != Tab247.SPORTS) return@LaunchedEffect
        while (true) {
            delay(60_000L)
            val result = runCatching { NuvioSportsApi.refreshMatchesWithStatus(ctx) }.getOrNull()
                ?: continue
            sportsError = result.error
            if (!result.reachable) {
                sports = result.matches.filter { it.sources.isNotEmpty() }
                continue
            }
            val fresh = result.matches.filter { it.sources.isNotEmpty() }
            sports = NuvioSportsApi.onlyWithStreams(ctx, fresh)
        }
    }
    // Opening a folder puts focus on its first channel.
    LaunchedEffect(folder) {
        if (folder != null) {
            lastChannelPos = 0
            delay(120)
            runCatching { listFocus.requestFocus() }
        }
    }
    LaunchedEffect(tab) {
        lastChannelPos = 0
        lastFolderPos = 0
    }
    // First-time focus: only claim 24/7 focus on real cold start, not on every recomposition.
    val firstComposition = remember { mutableStateOf(true) }
    LaunchedEffect(!firstComposition.value) {
        firstComposition.value = false
        if (!expanded) {
            runCatching { firstTab.requestFocus() }
        }
    }

    // Coming back from fullscreen: give the grid a moment, then let its own focus handle it.
    LaunchedEffect(expanded) {
        if (!expanded) { delay(140); runCatching { firstTab.requestFocus() } }
    }

    // Keep focus on the selected tab when tab changes
    LaunchedEffect(tab) {
        val req = tabFocusRequesters.getOrPut(tab) { FocusRequester() }
        delay(50) // let composition settle
        runCatching { req.requestFocus() }
    }

    BoxWithConstraints(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFF14161C), Color(0xFF0A0A0C))))) {
        // Bleed layout: the preview is already full-screen behind this chrome, so Fullscreen only fades
        // the chrome out — the same ExoPlayer, never a second activity, no reload.
        val chromeAlpha by animateFloatAsState(
            targetValue = if (expanded) 0f else 1f,
            animationSpec = tween(durationMillis = 240),
            label = "chromeAlpha"
        )
        // Full-bleed picture (same preview player), behind the chrome.
        if (tab != Tab247.SPORTS) {
            Preview247(
                modifier = Modifier.fillMaxSize(),
                player = player,
                sceneName = sceneName,
                muted = muted,
                bufferStats = bufferStats,
                expanded = expanded,
                zapHint = zapHint,
                onToggleMute = onToggleMute,
                onFullScreen = onFullScreen,
                onNavigateBackToList = {
                    // The list may not be attached yet (loading / empty folder): never let a
                    // missing FocusRequester crash the whole player - fall back to the tab row.
                    if (runCatching { listFocus.requestFocus() }.isFailure) {
                        runCatching { firstTab.requestFocus() }
                    }
                },
                muteFocus = muteFocus,
                fullscreenFocus = fullscreenFocus
            )
        }
        // Chrome over the picture: left scrim + header + folder/channel list.
        if (chromeAlpha > 0.01f) {
        Box(Modifier.fillMaxSize().alpha(chromeAlpha)) {
            Box(
                Modifier
                    .fillMaxWidth(0.52f)
                    .fillMaxHeight()
                    .background(
                        Brush.horizontalGradient(
                            listOf(Color(0xF00A0A0C), Color(0xD00A0A0C), Color(0x000A0A0C))
                        )
                    )
            )
        Column(
            Modifier
                .fillMaxSize()
                .padding(start = 32.dp, end = 32.dp, top = 4.dp)
        ) {

                AnimatedVisibility(
                    visible = !expanded,
                    enter = expandVertically(tween(300), expandFrom = Alignment.Top) + fadeIn(tween(200)),
                    exit = shrinkVertically(tween(300), shrinkTowards = Alignment.Top) + fadeOut(tween(160))
                ) {
                    Column(Modifier.fillMaxWidth()) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.size(44.dp).clip(RoundedCornerShape(8.dp)).clickable(onClick = onBack),
                        contentAlignment = Alignment.Center
                    ) { DrawIcon(Ic.Back, 24.dp, BX.Ink) }
                    Spacer(Modifier.width(14.dp))
                    Text(if (kidsOnly) "Kids 24/7" else "LiveTV", color = BX.Ink, fontSize = 26.sp, fontWeight = FontWeight.Black)
                    Spacer(Modifier.width(24.dp))
                    val tabRowFocus = remember { FocusRequester() }
                    // REMOVED: repeat(20) { delay(100); tabRowFocus.requestFocus() } — this was stealing focus on every composition.
                    Row(
                        Modifier
                            .clip(RoundedCornerShape(24.dp))
                            .background(Color.White.copy(alpha = 0.07f))
                            .padding(3.dp)
                            .focusable()
                            .focusRequester(tabRowFocus)
                            .onKeyEvent { event ->
                                if (event.type == KeyEventType.KeyDown) {
                                    when (event.key) {
                                        Key.DirectionRight -> {
                                            val currentIndex = tabs.indexOf(tab)
                                            if (currentIndex < tabs.lastIndex) {
                                                tab = tabs[currentIndex + 1]
                                            }
                                            true
                                        }
                                        Key.DirectionLeft -> {
                                            val currentIndex = tabs.indexOf(tab)
                                            if (currentIndex > 0) {
                                                tab = tabs[currentIndex - 1]
                                            }
                                            true
                                        }
                                        else -> false
                                    }
                                } else false
                            }
                        ,
                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        tabs.forEach { t ->
                            val tabReq = tabFocusRequesters.getOrPut(t) { FocusRequester() }
                            var f by remember(t) { mutableStateOf(false) }
                            Box(
                                Modifier
                                    .height(38.dp)
                                    .focusRequester(tabReq)
                                    .clip(RoundedCornerShape(20.dp))
                                    .background(if (tab == t) BX.Ink else Color.Transparent)
                                    .border(if (f) 2.dp else 0.dp, BX.Red, RoundedCornerShape(20.dp))
                                    .onFocusChanged { f = it.isFocused }
                                    .onKeyEvent { event ->
                                        if (event.type == KeyEventType.KeyDown &&
                                            (event.key == Key.DirectionCenter || event.key == Key.Enter)
                                        ) {
                                            tab = t
                                            true
                                        } else false
                                    }
                                    .clickable { tab = t }
                                    .padding(horizontal = 18.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(t.label, color = if (tab == t) BX.Black else BX.Ink2, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                    Spacer(Modifier.weight(1f))
                    Text(
                        if (loading) "Loading..."
                        else if (tab == Tab247.SPORTS) "${sports.count { it.isLive }} live · ${sports.size} matches today"
                        else if (folder == null) "${folders.size} folders"
                        else "${channels.size} channels",
                        color = BX.Ink2,
                        fontSize = 13.sp
                    )
                        }

                        Spacer(Modifier.height(12.dp))
                    }
                }

                when (tab) {
                    Tab247.SPORTS -> {
                        SportsScreen(
                            sports = sports,
                            loading = loading,
                            error = sportsError,
                            modifier = Modifier.weight(1f).fillMaxWidth(),
                            onMatch = onMatch
                        )
                    }
                    else -> {
                        // Option 2 Compact Guide: two-pane layout. Expanded: the channel column
                        // animates to zero width and the preview takes the whole row.
                        Row(
                            modifier = Modifier.weight(1f).fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            // LEFT: folder / channel list, floating over the picture on the scrim.
                            Column(
                                modifier = Modifier
                                    .weight(0.36f)
                                    .fillMaxHeight()
                                    .clipToBounds()
                                    .padding(end = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                if (folder == null) {
                                    FolderList(
                                        folders = folders,
                                        listFocus = listFocus,
                                        focusAt = lastFolderPos,
                                        onRowFocused = { lastFolderPos = it },
                                        onPick = { key ->
                                            lastFolderPos = folders.indexOfFirst { it.key == key }.coerceAtLeast(0)
                                            folder = key
                                            runCatching { prefs.edit().putString(folderPref, key).apply() }
                                        }
                                    )
                                } else {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        var bf by remember { mutableStateOf(false) }
                                        Box(
                                            Modifier
                                                .height(32.dp)
                                                .clip(RoundedCornerShape(16.dp))
                                                .background(Color.White.copy(alpha = 0.06f))
                                                .border(1.5.dp, if (bf) BX.Red else Color.Transparent, RoundedCornerShape(16.dp))
                                                .onFocusChanged { bf = it.isFocused }
                                                .clickable {
                                                    folder = null
                                                    runCatching { prefs.edit().remove(folderPref).apply() }
                                                }
                                                .padding(horizontal = 12.dp),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text("‹ Folders", color = BX.Ink2, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                        }
                                        Text(
                                            folders.firstOrNull { it.key == folder }?.label ?: folder.orEmpty(),
                                            color = BX.Ink,
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.Black,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    Spacer(Modifier.height(8.dp))

                                    ChannelList(
                                        channels = channels,
                                        loading = loading,
                                        listFocus = listFocus,
                                        focusAt = lastChannelPos,
                                        onRowFocused = { lastChannelPos = it },
                                        muteFocus = muteFocus,
                                        onPreview = onPreview,
                                        modifier = Modifier.weight(1f).fillMaxWidth()
                                    )
                                }
                            }

                            // The picture fills the screen behind this row; the rest is the scrim.
                            Spacer(Modifier.weight(0.64f))
                        }
                    }
                }
        }
        }
        }
    }
}

@Composable
private fun ChannelTile(
    channel: Triple<String, Int, LiveChannel>,
    onClick: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    Column(
        Modifier
            .fillMaxWidth()
            .onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onClick),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(112.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(Brush.verticalGradient(listOf(Color(0xFF20222A), Color(0xFF121319))))
                .border(
                    if (focused) 3.dp else 1.dp,
                    if (focused) BX.Red else Color.White.copy(alpha = 0.08f),
                    RoundedCornerShape(12.dp)
                ),
            contentAlignment = Alignment.Center
        ) {
            val logo = channel.third.logo
            if (!logo.isNullOrBlank()) {
                AsyncImage(
                    model = ImageRequest.Builder(androidx.compose.ui.platform.LocalContext.current)
                        .data(logo)
                        .crossfade(false)
                        .build(),
                    contentDescription = null,
                    modifier = Modifier.fillMaxWidth().padding(14.dp),
                    contentScale = ContentScale.Fit
                )
            } else {
                Text(
                    channel.third.name,
                    color = if (focused) Color.White else BX.Ink2,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(10.dp)
                )
            }
        }
        Text(
            channel.third.name,
            color = if (focused) Color.White else Color(0xFFE8E8EA),
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun FolderList(
    folders: List<LiveFolder>,
    listFocus: FocusRequester,
    focusAt: Int,
    onRowFocused: (Int) -> Unit,
    onPick: (String) -> Unit
) {
    val focusIndex = focusAt.coerceIn(0, (folders.size - 1).coerceAtLeast(0))
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(6.dp),
        contentPadding = PaddingValues(bottom = 40.dp)
    ) {
        itemsIndexed(folders, key = { _, f -> f.key }) { i, f ->
            var focused by remember(f.key) { mutableStateOf(false) }
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(54.dp)
                    .then(if (i == focusIndex) Modifier.focusRequester(listFocus) else Modifier)
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (focused) Color.White.copy(alpha = 0.18f) else Color(0xFF1A1D24))
                    .border(
                        if (focused) 2.dp else 1.dp,
                        if (focused) BX.Red else Color.White.copy(alpha = 0.05f),
                        RoundedCornerShape(10.dp)
                    )
                    .onFocusChanged {
                        focused = it.isFocused
                        if (it.isFocused) onRowFocused(i)
                    }
                    .clickable { onPick(f.key) }
                    .padding(horizontal = 14.dp),
                contentAlignment = Alignment.CenterStart
            ) {
                Text(f.label, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun ChannelList(
    channels: List<Triple<String, Int, LiveTvRepository.LiveChannel>>,
    loading: Boolean,
    listFocus: FocusRequester,
    focusAt: Int,
    onRowFocused: (Int) -> Unit,
    muteFocus: FocusRequester,
    onPreview: (Triple<String, Int, LiveTvRepository.LiveChannel>) -> Unit,
    modifier: Modifier = Modifier
) {
    val focusIndex = focusAt.coerceIn(0, (channels.size - 1).coerceAtLeast(0))
    LazyColumn(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(4.dp),
        contentPadding = PaddingValues(bottom = 40.dp)
    ) {
        if (loading) {
            lazyItems((0 until 10).toList(), key = { it }) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(64.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(BX.Panel)
                        .padding(horizontal = 4.dp, vertical = 2.dp)
                )
            }
        } else {
            itemsIndexed(channels, key = { _, row -> "${row.first}:${row.second}" }) { position, row ->
                CompactChannelRow(
                    channel = row.third,
                    provider = row.first,
                    index = row.second,
                    selected = false,
                    onClick = { onPreview(row) },
                    onFocused = { onRowFocused(position) },
                    muteFocus = muteFocus,
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(if (position == focusIndex) Modifier.focusRequester(listFocus) else Modifier)
                )
            }
        }
    }
}

@Composable
private fun CompactChannelRow(
    channel: LiveChannel,
    provider: String,
    index: Int,
    selected: Boolean,
    onClick: () -> Unit,
    muteFocus: FocusRequester,
    onFocused: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    var focused by remember("${provider}:${index}") { mutableStateOf(false) }
    // Recompute when a guide finishes loading; fall back to the provider tag when there is none.
    val epgVersion = EpgRepository.version
    val nowTitle = remember(epgVersion, provider, channel.tvgId) {
        EpgRepository.nowNext(provider, channel.tvgId)?.first?.title
    }
    Box(
        modifier
            .fillMaxWidth()
            .height(64.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(
                when {
                    focused -> Color.White.copy(alpha = 0.18f)
                    selected -> BX.Ink.copy(alpha = 0.12f)
                    else -> Color(0xFF1A1D24)
                }
            )
            .border(
                if (focused) 2.dp else 1.dp,
                if (focused) BX.Red else Color.White.copy(alpha = 0.05f),
                RoundedCornerShape(8.dp)
            )
            .onFocusChanged {
                focused = it.isFocused
                if (it.isFocused) onFocused()
            }
            // onKeyEvent MUST sit before clickable(): the clickable modifier creates this node's focus
            // target, so a key handler placed after it is a descendant of that target and never sees the
            // event. Before it, the handler is an ancestor of the focus target and gets D-pad keys.
            .onKeyEvent { event ->
                if (event.type == KeyEventType.KeyDown && event.key == Key.DirectionRight) {
                    runCatching { muteFocus.requestFocus() }
                    true
                } else false
            }
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        contentAlignment = Alignment.CenterStart
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Logo
            channel.logo?.let { logo ->
                AsyncImage(
                    model = ImageRequest.Builder(androidx.compose.ui.platform.LocalContext.current)
                        .data(logo)
                        .crossfade(false)
                        .build(),
                    contentDescription = null,
                    modifier = Modifier.size(40.dp).clip(RoundedCornerShape(6.dp)),
                    contentScale = ContentScale.Fit
                )
            }
            Spacer(Modifier.width(12.dp))
            // Name and source. Explicit lineHeights keep the 13sp name + 10sp source inside the
            // 64.dp row at any TV font scale; the source line used to be clipped by the row clip.
            Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(
                    channel.name,
                    color = Color.White,
                    fontSize = 13.sp,
                    lineHeight = 17.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    nowTitle?.let { "Now · $it" } ?: provider.replace("_", " ").uppercase(),
                    color = if (focused) Color.White.copy(alpha = 0.8f) else BX.Ink2,
                    fontSize = 11.sp,
                    lineHeight = 14.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.weight(1f))
            // Selected indicator
            if (selected) {
                Box(
                    Modifier
                        .size(14.dp)
                        .clip(RoundedCornerShape(7.dp))
                        .background(BX.Red)
                )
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
    bufferStats: LiveBufferStats,
    expanded: Boolean,
    zapHint: String,
    onToggleMute: () -> Unit,
    onFullScreen: () -> Unit,
    onNavigateBackToList: () -> Unit,
    muteFocus: FocusRequester,
    fullscreenFocus: FocusRequester
) {
    val controlsFocus = remember { FocusRequester() }
    // In fullscreen the LIVE / channel-name tag shows for a moment, then fades away — the picture is the screen.
    // It comes back whenever the channel changes (sceneName) or when leaving fullscreen.
    var tagVisible by remember { mutableStateOf(true) }
    LaunchedEffect(expanded, sceneName) {
        if (expanded) {
            tagVisible = true
            delay(3_000L)
            tagVisible = false
        } else {
            tagVisible = true
        }
    }
    val tagAlpha by animateFloatAsState(
        targetValue = if (expanded && tagVisible) 1f else 0f,
        animationSpec = tween(durationMillis = 420),
        label = "liveTagAlpha"
    )
    Box(modifier.background(Color.Black)) {
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    useController = false
                    setShowBuffering(PlayerView.SHOW_BUFFERING_NEVER)
                    resizeMode = AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                    this.player = player
                }
            },
            modifier = Modifier.fillMaxSize()
        )
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(
                    colorStops = arrayOf(
                        0.0f to Color.Black.copy(alpha = 0.42f),
                        0.30f to Color.Transparent,
                        0.70f to Color.Transparent,
                        0.93f to Color(0xFF0A0A0C).copy(alpha = 0.35f),
                        1.0f to Color(0xFF0A0A0C).copy(alpha = 0.78f)
                    )
                )
            )
        )
        Row(
            Modifier.align(Alignment.TopStart).padding(16.dp).alpha(tagAlpha),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                Modifier.clip(RoundedCornerShape(6.dp)).background(BX.Red)
                    .padding(horizontal = 10.dp, vertical = 4.dp)
            ) {
                Text("LIVE", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Black, letterSpacing = 1.5.sp)
            }
            Spacer(Modifier.width(12.dp))
            Text(sceneName, color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Black, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (muted) {
                Spacer(Modifier.width(12.dp))
                Text("· muted", color = Color.White.copy(alpha = 0.55f), fontSize = 14.sp, fontWeight = FontWeight.Medium)
            }
        }
        if (expanded && bufferStats.label.isNotEmpty()) {
            Row(
                Modifier.align(Alignment.TopEnd).padding(16.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color.Black.copy(alpha = 0.55f))
                    .padding(horizontal = 10.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    Modifier.size(6.dp).clip(CircleShape)
                        .background(if (bufferStats.totalBufferedMs > 0L) BX.Red else Color(0xFF4CAF50))
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    "Buffers ${bufferStats.rebuffers} · ${LiveBufferStats.fmtSecs(bufferStats.totalBufferedMs)}" +
                        (if (bufferStats.aheadMs > 0L) " · ahead ${LiveBufferStats.fmtSecs(bufferStats.aheadMs)}" else ""),
                    color = Color.White,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
        if (expanded) {
            // No buttons in fullscreen: the picture is the screen. The keys do the rest.
            if (zapHint.isNotEmpty()) {
                Box(
                    Modifier.align(Alignment.BottomCenter).padding(bottom = 84.dp)
                        .clip(RoundedCornerShape(20.dp))
                        .background(Color.Black.copy(alpha = 0.62f))
                        .padding(horizontal = 18.dp, vertical = 10.dp)
                ) {
                    Text(zapHint, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                }
            }
            Box(
                Modifier.align(Alignment.BottomCenter).padding(bottom = 28.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(Color.Black.copy(alpha = 0.42f))
                    .padding(horizontal = 16.dp, vertical = 8.dp)
            ) {
                Text(
                    "OK  player settings   ·   ◀ ▶  channel   ·   BACK  guide",
                    color = Color.White.copy(alpha = 0.8f), fontSize = 13.sp, fontWeight = FontWeight.SemiBold
                )
            }
        } else {
            Row(
                Modifier
                    .align(Alignment.BottomEnd)
                    .padding(16.dp)
                    .focusRequester(controlsFocus)
                    .onKeyEvent { event ->
                        if (event.type == KeyEventType.KeyDown) {
                            when (event.key) {
                                Key.DirectionLeft -> {
                                    // Left from controls goes back to channel list
                                    onNavigateBackToList()
                                    true
                                }
                                else -> false
                            }
                        } else false
                    },
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                PreviewAct(
                    label = if (muted) "Muted" else "Sound on",
                    onClick = onToggleMute,
                    focusRequester = muteFocus,
                    onKeyEvent = { event ->
                        if (event.type == KeyEventType.KeyDown) {
                            when (event.key) {
                                Key.DirectionRight -> {
                                    runCatching { fullscreenFocus.requestFocus() }
                                    true
                                }
                                else -> false
                            }
                        } else false
                    }
                )
                PreviewAct(
                    label = "Fullscreen",
                    onClick = onFullScreen,
                    focusRequester = fullscreenFocus,
                    onKeyEvent = { event ->
                        if (event.type == KeyEventType.KeyDown) {
                            when (event.key) {
                                Key.DirectionLeft -> {
                                    runCatching { muteFocus.requestFocus() }
                                    true
                                }
                                else -> false
                            }
                        } else false
                    }
                )
            }
        }
    }
}

@Composable
private fun PreviewAct(
    label: String,
    onClick: () -> Unit,
    focusRequester: FocusRequester,
    onKeyEvent: ((androidx.compose.ui.input.key.KeyEvent) -> Boolean)? = null
) {
    var f by remember { mutableStateOf(false) }
    Box(
        Modifier
            .clip(RoundedCornerShape(20.dp))
            .background(if (f) Color.White else Color.White.copy(alpha = 0.16f))
            .border(if (f) 2.dp else 0.dp, Color.White, RoundedCornerShape(20.dp))
            .onFocusChanged { f = it.isFocused }
            // focusRequester + onKeyEvent before clickable so this button's own D-pad handler (and the
            // focus requester it is bound to) is an ancestor of the focus target clickable() creates.
            .focusRequester(focusRequester)
            .onKeyEvent { event -> onKeyEvent?.invoke(event) ?: false }
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 9.dp)
    ) {
        Text(label, color = if (f) Color.Black else Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun SportsMatchCard(
    match: NuvioSportsApi.Match,
    onClick: () -> Unit
) {
    var focused by remember(match.id) { mutableStateOf(false) }
    val live = match.isLive
    Column(
        Modifier
            .fillMaxWidth()
            .onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onClick),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(112.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(
                    Brush.verticalGradient(
                        listOf(
                            if (live) Color(0xFF1A3A1A) else Color(0xFF20222A),
                            if (live) Color(0xFF0D220D) else Color(0xFF121319)
                        )
                    )
                )
                .border(
                    if (focused) 3.dp else 1.dp,
                    if (focused) BX.Red else (if (live) Color(0xFF4CAF50).copy(alpha = 0.4f) else Color.White.copy(alpha = 0.08f)),
                    RoundedCornerShape(12.dp)
                ),
            contentAlignment = Alignment.Center
        ) {
            Column(
                modifier = Modifier.padding(12.dp).fillMaxWidth(),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                if (live) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            "● LIVE",
                            color = Color(0xFF4CAF50),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold
                        )
                        match.clock?.let { clock ->
                            Text(
                                clock,
                                color = Color(0xFF4CAF50),
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                }
                Text(
                    match.title,
                    color = if (focused) Color.White else (if (live) Color(0xFF81C784) else Color(0xFFE8E8EA)),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center
                )
                match.league?.let { league ->
                    if (league.isNotBlank()) {
                        Text(
                            league,
                            color = if (focused) Color.White.copy(alpha = 0.8f) else Color(0xFFB0BEC5),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center
                        )
                    }
                }
                match.score?.let { score ->
                    if (score.isNotBlank()) {
                        Text(
                            score,
                            color = if (focused) Color.White else Color(0xFFFFC107),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }
        }
        Text(
            match.title.take(30) + (if (match.title.length > 30) "…" else ""),
            color = if (focused) Color.White else Color(0xFFE8E8EA),
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun PlayerControlsSheet(
    muted: Boolean,
    quality: Int,
    subtitles: Boolean,
    onToggleMute: () -> Unit,
    onQuality: (Int) -> Unit,
    onSubtitles: () -> Unit,
    onClose: () -> Unit
) {
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { delay(80); runCatching { first.requestFocus() } }
    BackHandler { onClose() }
    Box(
        Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.55f)),
        contentAlignment = Alignment.BottomCenter
    ) {
        Column(
            Modifier
                .padding(24.dp)
                .fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .background(Color(0xF012141A))
                .border(1.dp, Color(0xFF2A2D36), RoundedCornerShape(18.dp))
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Player", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Black)
                CtrlPill("Mute: " + (if (muted) "Off" else "On"), first, onToggleMute)
                CtrlPill("Subtitles: " + (if (subtitles) "On" else "Off"), null, onSubtitles)
                CtrlPill("Close", null, onClose)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Quality", color = Color.White.copy(alpha = 0.7f), fontSize = 14.sp, fontWeight = FontWeight.Bold)
                CtrlPill("Auto", null) { onQuality(0) }
                CtrlPill("1080p", null) { onQuality(1080) }
                CtrlPill("720p", null) { onQuality(720) }
                CtrlPill("480p", null) { onQuality(480) }
            }
        }
    }
}

@Composable
private fun CtrlPill(label: String, focusRequester: FocusRequester? = null, onClick: () -> Unit) {
    var f by remember { mutableStateOf(false) }
    Box(
        Modifier
            .clip(RoundedCornerShape(20.dp))
            .background(if (f) Color.White else Color.White.copy(alpha = 0.14f))
            .border(if (f) 2.dp else 0.dp, BX.Red, RoundedCornerShape(20.dp))
            .onFocusChanged { f = it.isFocused }
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(label, color = if (f) Color.Black else Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
    }
}
