package app.bizflix.tv.ui.player

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.app.PictureInPictureParams
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import android.util.Rational
import android.view.KeyEvent
import android.view.ViewGroup
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.TrackGroup
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.cache.CacheDataSink
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import app.bizflix.tv.data.ChannelFilter
import app.bizflix.tv.data.Library
import app.bizflix.tv.playback.PlaybackProvider
import app.bizflix.tv.playback.PlaybackResolver
import app.bizflix.tv.playback.ProviderRegistry
import app.bizflix.tv.playback.ResolveRequest
import app.bizflix.tv.playback.VidUpResolver
import app.bizflix.tv.resolve.DirectResolver
import app.bizflix.tv.sniff.SnifferWebView
import app.bizflix.tv.sources.LiveTvRepository
import app.bizflix.tv.sources.LiveTvSource
import app.bizflix.tv.sources.IntroDb
import app.bizflix.tv.sources.SportsGoApi
import app.bizflix.tv.player.MediaCache
import app.bizflix.tv.sources.SportsApi
import app.bizflix.tv.sources.SourceHealth
import app.bizflix.tv.sources.StreamUrl
import app.bizflix.tv.tmdb.Title
import app.bizflix.tv.tmdb.TmdbApi
import app.bizflix.tv.ui.MainActivity
import app.bizflix.tv.ui.theme.BX
import app.bizflix.tv.ui.theme.DrawIcon
import app.bizflix.tv.ui.theme.Ic
import app.bizflix.tv.ui.theme.PillButton
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import okio.Buffer
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * Watch screen, Netflix style.
 *
 *  - While a source is being found the user sees a status screen: what is being tried, what each
 *    source answered, and a retry button if nothing plays.
 *  - Once playing, a controller overlay (red progress bar, play/pause, +/-10s, next episode,
 *    audio & subtitles, quality) appears on any remote key and hides itself after a few seconds.
 *
 * Resolution order: direct streams are played the moment a source returns them; embed pages are
 * sniffed afterwards, one at a time.
 */
private val LIVE_NAME_PARENS = Regex("\\(.*?\\)")
private val LIVE_NAME_QUALITY = Regex("\\b(1080p|720p|fhd|uhd|hd|sd|4k)\\b")
private val LIVE_NAME_NON_ALNUM = Regex("[^a-z0-9]")

class PlayerActivity : app.bizflix.tv.ui.common.TvActivity() {

    private val TAG = "BizflixPlayer"

    private enum class Phase { RESOLVING, PLAYING, ERROR }
    private enum class Panel { QUALITY, AUDIO_SUBS, EPISODES, RECOMMENDED, LIVE_SWITCH, REPLAY_MATCH, REPLAY_HALF }

/** A group of channels in the in-player switcher, so nobody has to scroll 600 rows. */
private data class SwitchFolder(
    val provider: String,
    val group: String,
    val page: Int,
    val start: Int,
    val count: Int,
) {
    val key: String get() = "$provider|$group|$page"
    val title: String
        get() = buildString {
            append(provider.replace('_', ' '))
            if (group.isNotBlank()) append("  ·  ").append(group)
        }
    val range: String get() = "${start + 1}–${start + count}"
}
    private enum class LiveTab { CHANNELS, LIVE_SPORTS, FAVOURITES }

    private class TrackOpt(val label: String, val group: TrackGroup, val index: Int, val selected: Boolean)

    private var player: ExoPlayer? = null
    private lateinit var trackSelector: DefaultTrackSelector
    private val httpFactory = DefaultHttpDataSource.Factory()
        .setAllowCrossProtocolRedirects(true)
        .setConnectTimeoutMs(15_000)
        .setReadTimeoutMs(20_000)
    private val sniffer = SnifferWebView(this)
    private val playbackResolver = PlaybackResolver()
    private val sourceCache by lazy { getSharedPreferences("bizflix_sources", MODE_PRIVATE) }
    /** Short-lived per-title cache for resolved embed streams (skips VidUp's slow VM on replay). */
    private val embedCache by lazy { getSharedPreferences("bizflix_embed_cache", MODE_PRIVATE) }
    private val probeClient = OkHttpClient.Builder()
        .connectTimeout(4, TimeUnit.SECONDS)
        .readTimeout(4, TimeUnit.SECONDS)
        .callTimeout(6, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    // ---- UI state (written by player/resolver, read by Compose)
    private val phase = mutableStateOf(Phase.RESOLVING)
    private val status = mutableStateOf("Starting…")
    private val errorText = mutableStateOf("")
    private val titleText = mutableStateOf("")
    private val episodeText = mutableStateOf("")
    private val sourceLabel = mutableStateOf("")
    private val overlay = mutableStateOf(false)
    private val bufferStats = mutableStateOf(LiveBufferStats())
    private var bufferMeter: LiveBufferMeter? = null
    private val pipMode = mutableStateOf(false)
    private val seekBarFocused = mutableStateOf(false)
    private val panel = mutableStateOf<Panel?>(null)
    private val interaction = mutableStateOf(0L)
    private val qualityOptions = mutableStateOf<List<Pair<String, Int>>>(emptyList())
    private val qualityChoice = mutableStateOf(0) // 0 = Auto, otherwise max height
    private val videoHeight = mutableStateOf(0)
    private val audioTracks = mutableStateOf<List<TrackOpt>>(emptyList())
    private val textTracks = mutableStateOf<List<TrackOpt>>(emptyList())
    private val subsOn = mutableStateOf(false)

    // ---- live switcher (channels / live sports / favourites)
    /** null = show the folder list; otherwise "<provider>|<page>" of the open folder. */
    private val switchFolder = mutableStateOf<String?>(null)
    private val liveChannels = mutableStateOf<List<Triple<String, Int, app.bizflix.tv.sources.LiveTvRepository.LiveChannel>>>(emptyList())
    private val liveMatches = mutableStateOf<List<SportsApi.Match>>(emptyList())
    private val liveTab = mutableStateOf(LiveTab.CHANNELS)
    private val tickerOn = mutableStateOf(false)
    // Session-only scores switch: cleared when the app process restarts, then the app setting rules again.
    @Volatile private var subsDefaultApplied = false
    // The viewer's own subtitle choice for this playback (null = not chosen yet). It beats the
    // "on by default" setting so "Off" cannot be undone by a retry, an episode change or a re-resolve.
    private var subsUserChoice: Boolean? = null
    // Stall watchdog: after a bad buffering episode the player can keep start-stopping on a stale segment;
    // a fresh prepare at the same position fixes it without making the viewer restart the player.
    private var bufferingSince = 0L
    private var stallRecoveries = 0
    /** Times the hardware decoder died on this session; stop()+prepare() rebuilds it. */
    private var decoderRecoveries = 0
    // Last position seen while the picture was actually moving. Used to tell "genuinely dead source"
    // (position frozen) from "healthy again" (position advancing), so the recovery budget refills.
    private var lastStallPosition = 0L
    // True while switching to another episode of the SAME series without a full-screen loader.
    private val switching = mutableStateOf(false)
    private var prefetchEp = -1
    private var prefetchUrl: StreamUrl? = null
    /** Cache key (the media URL) currently playing, protected from the disk-cache trim. */
    private var currentCacheKey: String? = null
    private val suggestion = mutableStateOf<Title?>(null)
    // The Recommended panel: the same TMDB recommendations the end card uses, as a list the viewer
    // can switch into without leaving the player.
    private val recommended = mutableStateOf<List<Title>>(emptyList())
    private val recommendedLoading = mutableStateOf(false)
    private val skipSegments = mutableStateOf<IntroDb.Segments?>(null)
    private var skipPrefetched = false
    // IntroDB skip affordance (Skip Recap / Skip Intro / Skip Credits). It sits outside the animated
    // controls overlay, so nothing ever focused it: the button was on screen but a press of OK just
    // toggled play/pause. Whichever skip is on screen now claims focus when it appears, and while it
    // holds focus OK runs the skip instead of opening the controls.
    private val skipAction = mutableStateOf<(() -> Unit)?>(null)
    private val skipHasFocus = mutableStateOf(false)
    private val tmdbApi = app.bizflix.tv.tmdb.TmdbApi()

    // ---- paused "Dossier" facts. One TMDB hop on open; empty until it lands, never blocks playback.
    private val dossierGenres = mutableStateOf("")
    private val dossierRuntimeMin = mutableStateOf(0)
    private val dossierCast = mutableStateOf<List<String>>(emptyList())
    private val dossierDirector = mutableStateOf<String?>(null)

    // ---- request
    private var tmdbId = -1
    private var name = "Title"
    private var isSeries = false
    private var isChannel247 = false
    private var season = 1
    private var episode = 1
    private var onlySource: String? = null
    private var queryOverride: String? = null
    private var posterPath: String? = null
    private var backdropPath: String? = null
    private var overview: String? = null
    private var year = 0
    private var vote = 0.0
    // Direct stream handed over by the Live TV hub so going full screen doesn't re-resolve.
    private var directUrl: String? = null
    private var directMime: String? = null
    private var directUa: String? = null
    private var directReferer: String? = null
    private var directOrigin: String? = null
    private var directCookie: String? = null
    // Player page handed over by Nuvio sports (PPV.st Web Stream): needs WebView sniffing, not ExoPlayer direct.
    private var embedUrl: String? = null
    private var embedReferer: String? = null

    // SportsGo replay context (present when playing a past match's half).
    private var sportsGoSlug: String? = null
    private val sportsGoFixture = mutableStateOf<String?>(null)
    private val replayFixtures = mutableStateOf<List<SportsGoApi.Fixture>>(emptyList())
    private val replayHalves = mutableStateOf<List<SportsGoApi.Half>>(emptyList())
    private var replayHalfIndex = mutableStateOf(-1)
    private val replayLoading = mutableStateOf(false)
    private val playerVersion = mutableStateOf(0)
    private val switchError = mutableStateOf<String?>(null)
    private var preflightPlayer: ExoPlayer? = null

    private var attempt: CompletableDeferred<Boolean>? = null
    /** How many times an expired live/replay URL may be re-resolved before showing an error. */
    private var refreshBudget = 2
    private var lastError: String = ""
    private var job: Job? = null
    private val episodeList = mutableStateOf<List<TmdbApi.Episode>?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        tmdbId = intent.getIntExtra("tmdb_id", -1)
        name = intent.getStringExtra("name") ?: "Title"
        isSeries = intent.getBooleanExtra("is_series", false)
        isChannel247 = intent.getBooleanExtra("channel247", false)
        season = intent.getIntExtra("season", 1)
        episode = intent.getIntExtra("episode", 1)
        onlySource = intent.getStringExtra("source")
        queryOverride = intent.getStringExtra("queryOverride")
            ?: intent.getStringExtra("query_override")
            ?: intent.getStringExtra("q")
        posterPath = intent.getStringExtra("poster")
        backdropPath = intent.getStringExtra("backdrop")
        overview = intent.getStringExtra("overview")
        year = intent.getIntExtra("year", 0)
        vote = intent.getDoubleExtra("vote", 0.0)
        directUrl = intent.getStringExtra("directUrl")
        directMime = intent.getStringExtra("mime")
        directUa = intent.getStringExtra("ua")
        directReferer = intent.getStringExtra("referer")
        directOrigin = intent.getStringExtra("origin")
        directCookie = intent.getStringExtra("cookie")
        embedUrl = intent.getStringExtra("embedUrl")
        embedReferer = intent.getStringExtra("embedReferer")
        sportsGoSlug = intent.getStringExtra("sportsgo_slug")
        sportsGoFixture.value = intent.getStringExtra("sportsgo_fixture")
        @Suppress("UNCHECKED_CAST")
        episodeList.value = intent.getSerializableExtra("episodeList") as? List<TmdbApi.Episode>
        // If the episode list wasn't supplied (e.g. played from Continue Watching), fetch it here so
        // the in-player Episodes panel always has something to show for a series.
        if (isSeries && tmdbId > 0 && episodeList.value.isNullOrEmpty()) {
            lifecycleScope.launch {
                val eps = withContext(Dispatchers.IO) {
                    runCatching { app.bizflix.tv.tmdb.TmdbApi().seasonEpisodes(tmdbId, season) }
                        .getOrDefault(emptyList())
                }
                if (eps.isNotEmpty()) episodeList.value = eps
            }
        }
        Library.init(this)
        SourceHealth.init(this)
        tickerOn.value = PlayerSession.tickerOverride ?: Library.Settings.scoresTicker
        // Open the disk cache off the main thread so the first play doesn't hitch.
        lifecycleScope.launch(Dispatchers.IO) { runCatching { MediaCache.get(this@PlayerActivity) } }
        // For movies, fetch the whole recommendation list once: the end-of-playback card uses the
        // first entry, and the Recommended panel shows the rest without a second request.
        if (!isSeries && tmdbId > 0) {
            lifecycleScope.launch {
                val list = withContext(Dispatchers.IO) {
                    runCatching { tmdbApi.similar(tmdbId, false) }.getOrDefault(emptyList())
                }
                recommended.value = list
                suggestion.value = list.firstOrNull()
            }
        }
        // Facts for the paused Dossier (runtime, genre, cast, director). One extra TMDB call per
        // title, cached on disk by TmdbApi, and entirely optional: the paused screen simply omits
        // whatever hasn't arrived.
        if (tmdbId > 0 && !isChannel247) {
            lifecycleScope.launch {
                withContext(Dispatchers.IO) { runCatching { tmdbApi.extra(tmdbId, isSeries) }.getOrNull() }
                    ?.let { ex ->
                        dossierGenres.value = ex.genres.take(2).joinToString(" · ")
                        dossierRuntimeMin.value = ex.runtimeMinutes ?: 0
                    }
                val pair = withContext(Dispatchers.IO) {
                    runCatching { tmdbApi.credits(tmdbId, isSeries) }.getOrNull()
                }
                dossierCast.value = pair?.first.orEmpty()
                val credited = pair?.second ?: if (isSeries) {
                    withContext(Dispatchers.IO) { runCatching { tmdbApi.creators(tmdbId) }.getOrDefault(emptyList()) }
                        .firstOrNull()
                } else null
                dossierDirector.value = credited
            }
        }
        Log.i(TAG, "onCreate tmdbId=$tmdbId name=$name series=$isSeries s=$season e=$episode only=$onlySource q=$queryOverride")
        stallHandler.removeCallbacks(stallCheck)
        stallHandler.postDelayed(stallCheck, 2_000L)

        // Adaptive (ABR) selection stays ON for video: on a multi-variant playlist (K24's Akamai
        // master, PPP TV, BTL TV) ExoPlayer then drops to a lower rendition as the TV's Wi-Fi
        // dips instead of stalling on one fixed bitrate. Single-rendition provider playlists have
        // only one track to pick, so this changes nothing for them.
        trackSelector = DefaultTrackSelector(this).apply {
            setParameters(
                buildUponParameters()
                    .setAllowVideoMixedMimeTypeAdaptiveness(true)
                    .setAllowVideoNonSeamlessAdaptiveness(true)
                    .build()
            )
        }
        val liveSession = isLiveSession
        val loadControl = DefaultLoadControl.Builder()
            // Large read-ahead for VOD, but the byte cap must be a hard cap: this TV only has
            // ~1 GB of RAM, and a time-prioritised 180 MB target caused GC thrash and stalls.
            // Live TV still aims for a 20 s cushion (liveConfig), but waits for at most 8 s before
            // starting and 6 s after a rebuffer: forcing a full 20 s refill made every hiccup a
            // 20 s black screen, and short-window HLS feeds can never reach it at all.
            // Nuvio sports feeds only have 10-20 s windows -> short live offset and 4 s thresholds.
            .setBufferDurationsMs(
                60_000,
                300_000,
                when {
                    !liveSession -> 2_500
                    isNuvioSport -> 4_000
                    else -> 6_000
                },
                when {
                    !liveSession -> 5_000
                    isNuvioSport -> 4_000
                    else -> 4_000
                }
            )
            // Hard RAM cap. The app heap on this TV is only 100 MB; 96 MB of read-ahead left no
            // room and caused an OutOfMemoryError after a few minutes. 24 MB is ~20-40 s at
            // typical 720p/1080p and leaves plenty of headroom for decoders and images.
            .setTargetBufferBytes(24 * 1024 * 1024)
            .setPrioritizeTimeOverSizeThresholds(false)
            .build()
        val exo = PlaybackTuning.builder(this)
            .setTrackSelector(trackSelector)
            .setLoadControl(loadControl)
            .setMediaSourceFactory(PlaybackTuning.mediaSourceFactory(httpFactory))
            .build()
        exo.trackSelectionParameters = exo.trackSelectionParameters.buildUpon()
            .setPreferredAudioLanguage("en")
            .build()
        exo.addListener(newPlayerListener())
        player = exo
        runCatching {
            val qh = when (Library.Settings.quality) { "1080p" -> 1080; "720p" -> 720; "480p" -> 480; else -> 0 }
            if (qh > 0) chooseQuality(qh)
        }

        setContent {
            BackHandler {
                // Closing the player must never close the app when it was opened straight
                // from a deep link or the updater, with no screen underneath.
                if (isTaskRoot) startActivity(Intent(this, app.bizflix.tv.ui.MainActivity::class.java))
                finish()
            }
            BizflixPlayerUi()
        }
        registerPipReceiver()
        start()
    }

    private var pausedByLeave = false

    override fun onPause() {
        super.onPause()
        // This TV brings the launcher forward with moveTaskToFront, so leaving often goes PAUSED without ever
        // reaching onStop — the video (and its audio) kept playing behind the launcher / its PiP. Resume on
        // return, but only when we paused it for leaving (a manual pause stays paused).
        if (isInPictureInPictureMode) return
        val p = player ?: return
        if (p.isPlaying) {
            pausedByLeave = true
            p.pause()
        }
    }

    override fun onResume() {
        super.onResume()
        if (pausedByLeave) {
            pausedByLeave = false
            player?.playWhenReady = true
        }
        // Remember whether the app should come back to a live channel or to Home.
        if (isLiveSession) {
            Library.lastScreen = "live_player"
            queryOverride?.let { Library.lastWatchedChannel = it }
            if (name.isNotBlank()) Library.lastWatchedChannelName = name
        } else {
            Library.lastScreen = "home"
        }
    }

    private fun newPlayerListener(): Player.Listener = object : Player.Listener {
        override fun onPlaybackStateChanged(playbackState: Int) {
            if (isLiveSession) bufferMeter?.onState(playbackState)
            if (playbackState == Player.STATE_ENDED) {
                if (!isLiveSession) Library.clearPosition(resumeKey)
                if (isChannel247) {
                    setResult(RESULT_OK)
                    finish()
                    return
                }
                if (isReplaySession) {
                    val nextIdx = replayHalfIndex.value + 1
                    if (nextIdx < replayHalves.value.size) playReplayHalf(nextIdx)
                    else playNextReplayMatch()
                    return
                }
                if (isSeries) nextEpisode()
                return
            }
            if (playbackState == Player.STATE_READY) {
                attempt?.complete(true)
                // Resume where this title (or episode) was left off, once per player session.
                if (!resumeApplied) {
                    resumeApplied = true
                    if (!isLiveSession && !isChannel247 && tmdbId > 0) {
                        val saved = resumeTarget()
                        if (saved > 5_000L) player?.seekTo(saved)
                    }
                }
                // A stream that only started after our short attempt timeout: recover instead
                // of leaving the error screen while audio plays underneath.
                if (phase.value != Phase.PLAYING) {
                    phase.value = Phase.PLAYING
                    overlay.value = true
                    interaction.value = System.currentTimeMillis()
                    if (tmdbId > 0) runCatching { Library.markWatched(buildTitle(), season, episode) }
                    if (isLiveSession) loadLiveSwitcherData()
                    // Playback is real now: let Android 12 auto-enter PiP when Home is pressed
                    updatePipParams()
                }
                // Late start (READY after the attempt timeout): still tell the launcher what plays,
                // otherwise its mirrored PiP card never appears for slow sources.
                if (currentPlayable == null) {
                    attemptedStream?.let { late ->
                        currentPlayable = late
                        currentMime = attemptedMime
                        playHandler.removeCallbacks(playInfoTick)
                        playHandler.post(playInfoTick)
                    }
                }
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            Log.w(TAG, "playback error ${error.errorCodeName}", error)
            lastError = error.errorCodeName
            val a = attempt
            if (a != null) {
                a.complete(false)
            } else if (phase.value == Phase.PLAYING) {
                // A live HLS stream can drift past the end of its sliding window on slow Wi-Fi.
                // Re-prepare at the live edge rather than ending a match someone is watching.
                if (isLiveSession && error.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW) {
                    player?.let { p ->
                        p.seekToDefaultPosition()
                        p.prepare()
                        p.playWhenReady = true
                    }
                    return
                }
                // The HiSilicon H.264 decoder can die mid-stream (MediaCodec CodecException -110, seen
                // on First Blood). stop()+prepare() tears down and rebuilds the codec; retry twice.
                if (error.errorCode == PlaybackException.ERROR_CODE_DECODING_FAILED && decoderRecoveries < 2) {
                    decoderRecoveries++
                    val pos = player?.currentPosition ?: 0L
                    Log.w(TAG, "decoder died; rebuilding (try $decoderRecoveries) at ${pos}ms")
                    player?.let { p ->
                        runCatching {
                            p.stop()
                            p.prepare()
                            if (!isLiveSession && pos > 0L) p.seekTo(pos)
                            p.playWhenReady = true
                        }
                    }
                    return
                }
                // Sporty-style recovery: live and replay URLs expire. Re-sign/re-resolve once
                // or twice before giving up, so a mid-match 403 doesn't end the stream.
                if (tryRefreshStream()) return
                errorText.value = "Playback stopped (${error.errorCodeName})."
                phase.value = Phase.ERROR
            }
        }

        override fun onTracksChanged(tracks: Tracks) {
            readTracks(tracks)
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            // Android 12's auto-enter must know whether a video is actually playing
            updatePipParams()
            // Tell Bizzfy TV's launcher (mirrored PiP card): heartbeat while playing, position when paused
            if (isPlaying) {
                playHandler.removeCallbacks(playInfoTick)
                playHandler.post(playInfoTick)
            } else {
                playHandler.removeCallbacks(playInfoTick)
                sendPlayInfo("paused")
            }
        }

        override fun onVideoSizeChanged(videoSize: androidx.media3.common.VideoSize) {
            videoHeight.value = videoSize.height
        }
    }

    // ------------------------------------------------------------------ flow

    private fun start() {
        refreshBudget = 2
        subsDefaultApplied = false
        stallRecoveries = 0
        decoderRecoveries = 0
        bufferingSince = 0L
        lastStallPosition = 0L
        if (isLiveSession) bufferMeter().reset(name)
        if (isReplaySession) {
            startReplay()
            return
        }
        job?.cancel()
        sniffer.stop()
        skipSegments.value = null
        skipPrefetched = false
        skipAction.value = null
        skipHasFocus.value = false
        prefetchSkipSegments()
        val alreadyPlaying = phase.value == Phase.PLAYING
        if (alreadyPlaying) {
            // Episode switch: keep the current video playing and show only a small spinner.
            switching.value = true
        } else {
            // A live channel handed over from the LiveTV preview already has a prepared URL:
            // skip the resolving arc so going fullscreen feels like the video comes forward
            // instead of the player restarting.
            phase.value = if (isLiveSession && !directUrl.isNullOrBlank()) Phase.PLAYING else Phase.RESOLVING
            overlay.value = false
            panel.value = null
        }
        errorText.value = ""
        titleText.value = name
        episodeText.value = if (isSeries) "S$season:E$episode" else ""
        sourceLabel.value = ""
        job = lifecycleScope.launch {
            if (isLiveSession) fixStaleLiveKey()
            val ok = try {
                // Seamless handoff from the Live TV preview: play the known URL immediately.
                val direct = directUrl
                val embed = embedUrl
                if (!embed.isNullOrBlank()) {
                    // Sports "Web Stream" page: let the page's own player run in the hidden WebView
                    // and catch the playlist it loads.
                    log("Opening ${name}…")
                    val page = StreamUrl(
                        url = embed,
                        sourceName = name,
                        referer = embedReferer,
                        userAgent = SnifferWebView.USER_AGENT,
                        isDirect = false
                    )
                    val caught = sniff(page, EMBED_SNIFF_TIMEOUT_MS)
                    sniffer.stop()
                    if (caught != null) {
                        log("Found a stream")
                        attemptPlay(caught, if (isLiveSession) LIVE_ATTEMPT_TIMEOUT_MS else ATTEMPT_TIMEOUT_MS)
                    } else {
                        errorText.value = "No playable stream found on this page."
                        false
                    }
                } else if (!direct.isNullOrBlank()) {
                    val stream = StreamUrl(
                        url = direct,
                        sourceName = name,
                        referer = directReferer,
                        origin = directOrigin,
                        userAgent = directUa,
                        cookie = directCookie,
                        isDirect = true,
                        mimeType = directMime
                    )
                    attemptPlay(stream, if (isLiveSession) LIVE_ATTEMPT_TIMEOUT_MS else ATTEMPT_TIMEOUT_MS)
                } else {
                    resolveAndPlay()
                }
            } catch (e: Exception) {
                Log.e(TAG, "resolve crashed", e)
                errorText.value = "Something went wrong: ${e.message ?: e.javaClass.simpleName}"
                false
            }
            if (ok) {
                switching.value = false
                phase.value = Phase.PLAYING
                overlay.value = true
                interaction.value = System.currentTimeMillis()
                if (tmdbId > 0) Library.markWatched(buildTitle(), season, episode)
                if (isLiveSession) loadLiveSwitcherData()
                if (isSeries) prefetchNextEpisode()
            } else {
                // Give a late-starting stream a grace period before showing the error screen
                // (slow HLS manifests often reach READY just after the attempt timeout).
                var waited = 0
                while (waited < 9_000 && phase.value != Phase.PLAYING) {
                    delay(500); waited += 500
                }
                switching.value = false
                if (phase.value != Phase.PLAYING) {
                    if (errorText.value.isEmpty()) errorText.value = "Not on BIZFLIX yet."
                    phase.value = Phase.ERROR
                }
            }
        }
    }

    /** Resolve the next episode in the background so advancing is instant and seamless. */
    private fun prefetchNextEpisode() {
        if (!isSeries) return
        val nextNum = (episodeList.value?.firstOrNull { it.number > episode }?.number) ?: (episode + 1)
        val targetSeason = season
        prefetchEp = nextNum
        prefetchUrl = null
        lifecycleScope.launch {
            val request = ResolveRequest(
                tmdbId = tmdbId,
                isSeries = true,
                season = targetSeason,
                episode = nextNum,
                title = name,
                year = year
            )
            val streams = runCatching {
                playbackResolver.resolveNative(request, activeProviderFilter()).map { it.toStreamUrl() }
            }.getOrDefault(emptyList())
            val ok = firstPlayable(streams)
            if (ok != null && prefetchEp == nextNum) {
                prefetchUrl = ok
                Log.i(TAG, "prefetched S${targetSeason}E$nextNum via ${ok.sourceName}")
            }
        }
    }

    private fun log(msg: String) {
        Log.i(TAG, msg)
        status.value = msg
    }

    /** Fetch real intro/recap/credits timestamps early, so the button is ready at the intro. */
    private fun prefetchSkipSegments() {
        if (tmdbId <= 0 || isReplaySession || isLiveSession || skipPrefetched) return
        skipPrefetched = true
        lifecycleScope.launch {
            val segs = runCatching {
                IntroDb.fetch(tmdbId, isSeries, season, episode, 0)
            }.getOrNull()
            skipSegments.value = segs
        }
    }

    private fun buildTitle(): Title = Title(
        id = tmdbId,
        name = name,
        posterPath = posterPath,
        backdropPath = backdropPath,
        overview = overview,
        releaseDate = if (!isSeries && year > 0) "$year-01-01" else null,
        firstAirDate = if (isSeries && year > 0) "$year-01-01" else null,
        voteAverage = vote.takeIf { it > 0.0 },
        mediaType = if (isSeries) "tv" else "movie"
    )

    /**
     * Resolution strategy: the provider chain in [ProviderRegistry].
     *
     *  - Native providers (VixSrc, VidLink) are plain HTTP and tried first; every returned link
     *    is probed so dead/HTML links are skipped in a second.
     *  - Embed providers (CineSrc, VidFast, VidUp, VidRock) are loaded one at a time in the hidden
     *    WebView sniffer; the first verified playlist wins.
     *  - Live TV channels keep their playlist resolver ([LiveTvSource]).
     */
    private suspend fun resolveAndPlay(): Boolean {
        LiveTvRepository.ensureInit(this)
        if (isLiveSession) return resolveLiveAndPlay()

        val filter: Set<String> = onlySource?.let { src ->
            ProviderRegistry.providers
                .filter { it.id.equals(src, true) || it.displayName.equals(src, true) }
                .map { it.id }
                .toSet()
                .ifEmpty { setOf(src.lowercase()) }
        } ?: activeProviderFilter()
        val request = ResolveRequest(
            tmdbId = tmdbId,
            isSeries = isSeries,
            season = season,
            episode = episode,
            title = name,
            year = year,
            queryOverride = queryOverride
        )
        log("Looking for \u201C$name\u201D")

        // Fast path: if the external VidUp resolver is configured, check whether it already has
        // this title cached (warm from Home/Details prewarm). This avoids waiting for native
        // providers to fail on brand-new titles like Netflix releases.
        if (filter.contains("vidup") && VidUpResolver.configured()) {
            val warm = withTimeoutOrNull(2_500L) { VidUpResolver.resolve(request) }
            if (warm != null) {
                log("Trying VidUp (resolver).")
                if (attemptPlay(warm, ATTEMPT_TIMEOUT_MS)) {
                    ProviderRegistry.byId("vidup")?.let { saveEmbedStream(it, request, warm) }
                    rememberSource("VidUp")
                    return true
                }
            }
        }

        // 1) Native providers: fast, no WebView, verified before playback.
        val natives = if (tmdbId > 0) {
            runCatching {
                playbackResolver.resolveNative(request, filter) { provider ->
                    Log.i(TAG, "Trying native provider ${provider.id}")
                }
            }.getOrDefault(emptyList())
        } else emptyList()
        if (natives.isNotEmpty()) {
            val ordered = natives.sortedByDescending { qualityRank(it.quality) }
            log("${ordered.first().source}: ${ordered.size} link(s), checking.")
            val playable = firstPlayable(ordered.map { it.toStreamUrl() })
            if (playable != null) {
                log("Trying ${playable.sourceName}.")
                val ok = attemptPlay(playable, ATTEMPT_TIMEOUT_MS)
                if (ok) {
                    rememberSource(playable.sourceName)
                    return true
                }
            }
            // The native provider answered but nothing played: record the failure and fall back.
            ordered.firstOrNull()?.source?.let { SourceHealth.failure(it) }
            playbackResolver.invalidate(request)
        }

        // 2) Embed providers, one hidden-WebView sniff each, in health-aware order.
        val embeds = playbackResolver.embedChain(filter)
        if (embeds.isEmpty()) {
            errorText.value = if (tmdbId <= 0) "No sources are configured for this title." else "Not on BIZFLIX yet."
            return false
        }
        for (provider in embeds) {
            val saved = loadEmbedStream(provider, request)
            if (saved != null) {
                log("Trying ${provider.displayName} (saved).")
                if (attemptPlay(saved, ATTEMPT_TIMEOUT_MS)) {
                    playbackResolver.reportEmbedResult(provider, true)
                    rememberSource(provider.displayName)
                    return true
                }
                clearEmbedStream(provider, request)
            }
            if (provider.id == "vidup" && VidUpResolver.configured()) {
                log("Starting VidUp via resolver.")
                val viaResolver = runCatching { VidUpResolver.resolve(request) }.getOrNull()
                if (viaResolver != null && attemptPlay(viaResolver, ATTEMPT_TIMEOUT_MS)) {
                    playbackResolver.reportEmbedResult(provider, true)
                    saveEmbedStream(provider, request, viaResolver)
                    rememberSource(provider.displayName)
                    return true
                }
                log("VidUp resolver didn't answer; using the page.")
            }
            val started = System.currentTimeMillis()
            val pages = runCatching { playbackResolver.resolveEmbedPage(provider, request) }
                .getOrDefault(emptyList())
            if (pages.isEmpty()) {
                Log.i(TAG, "${provider.displayName}: no embed page")
                continue
            }
            val page = pages.first().toStreamUrl()
            // VidUp runs its own heavy protected player; sniffer stays out of its way (lean mode)
            // and gets one longer attempt instead of a retry that doubles the wait.
            val lean = provider.id == "vidup"
            log(if (lean) "Starting ${provider.displayName}. This can take a moment on this TV." else "Scanning ${provider.displayName} for a stream.")
            val caught = sniff(page, provider.timeoutMs.coerceAtMost(45_000L), lean)
            sniffer.stop()
            val elapsed = System.currentTimeMillis() - started
            if (caught == null) {
                log("${provider.displayName}: no stream on the page")
                playbackResolver.reportEmbedResult(provider, false)
                continue
            }
            log("Found a stream on ${provider.displayName}")
            val stream = caught.copy(sourceName = provider.displayName)
            val ok = attemptPlay(stream, ATTEMPT_TIMEOUT_MS)
            if (ok) {
                playbackResolver.reportEmbedResult(provider, true, elapsed)
                saveEmbedStream(provider, request, stream)
                rememberSource(provider.displayName)
                return true
            }
            playbackResolver.reportEmbedResult(provider, false)
        }
        sniffer.stop()
        errorText.value = "Not on BIZFLIX yet."
        return false
    }

    /** Live TV channels: playlist lookup only; title providers do not apply. */
    private suspend fun resolveLiveAndPlay(): Boolean {
        val streams = runCatching {
            withTimeoutOrNull(RESOLVE_TIMEOUT_MS) {
                LiveTvSource().resolve(tmdbId, isSeries, season, episode, queryOverride)
            }
        }.getOrNull().orEmpty().filter { it.isDirect || DirectResolver.isDirectUrl(it.url) }
        val playable = firstPlayable(streams)
        if (playable == null) {
            errorText.value = "Not on BIZFLIX yet."
            return false
        }
        log("Trying ${playable.sourceName}.")
        return attemptPlay(playable, ATTEMPT_TIMEOUT_MS)
    }

    private fun qualityRank(quality: String): Int =
        quality.filter { it.isDigit() }.toIntOrNull() ?: 0

    /** Provider ids chosen in Settings; "auto" uses the current auto chain (VidUp only). */
    private fun activeProviderFilter(): Set<String> {
        val setting = runCatching { Library.Settings.playbackProvider }.getOrDefault("auto").lowercase()
        if (setting.isBlank() || setting == "auto") return ProviderRegistry.autoIds
        return setOf(setting).takeIf { s -> ProviderRegistry.providers.any { it.id in s } }
            ?: ProviderRegistry.autoIds
    }

    /**
     * Probes every candidate in parallel and returns the first that really answers like video.
     * Playlist URLs must begin with #EXTM3U (or contain an MPD manifest); HTML pages, parking
     * domains and expired links fail here in a second instead of after an ExoPlayer timeout.
     */
    private suspend fun firstPlayable(streams: List<StreamUrl>): StreamUrl? = coroutineScope {
        if (streams.isEmpty()) return@coroutineScope null
        val winner = CompletableDeferred<StreamUrl>()
        val jobs = streams.map { stream ->
            launch(Dispatchers.IO) {
                // cdnlv:// entries are minted by the app itself and only become a URL on resolve;
                // probing them can never succeed, so treat them as video.
                val ok = app.bizflix.tv.sources.CdnLiveTv.isCdnLive(stream.url) ||
                    runCatching { probe(stream) }.getOrDefault(false)
                if (ok && !winner.isCompleted) {
                    winner.complete(stream)
                }
            }
        }
        val result = withTimeoutOrNull(PROBE_BUDGET_MS) { winner.await() }
        jobs.forEach { it.cancel() }
        result
    }

    private fun probe(stream: StreamUrl): Boolean = try {
        val request = Request.Builder()
            .url(stream.url)
            .header("User-Agent", stream.userAgent ?: SnifferWebView.USER_AGENT)
            .apply {
                stream.referer?.let { header("Referer", it) }
                stream.origin?.let { header("Origin", it) }
                stream.cookie?.takeIf { it.isNotBlank() }?.let { header("Cookie", it) }
            }
            .header("Range", "bytes=0-2047")
            .get()
            .build()
        probeClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return false
            val body = response.body ?: return false
            val type = response.header("Content-Type").orEmpty().lowercase()
            val buffer = Buffer()
            runCatching { body.source().read(buffer, 2048) }
            val head = buffer.readUtf8().trimStart('\uFEFF', ' ', '\n', '\r')
            val playlist = head.startsWith("#EXTM3U")
            val manifest = head.contains("<MPD")
            when {
                playlist || manifest -> true
                type.contains("html") -> false
                type.startsWith("video/") || type.contains("octet-stream") -> true
                stream.isDirect -> false
                else -> false
            }
        }
    } catch (e: Exception) {
        Log.w(TAG, "probe failed for ${stream.url.take(70)}: ${e.javaClass.simpleName}")
        false
    }

    private fun cacheKey(): String =
        // Series is keyed by series id only, so a source that works for one episode is reused
        // for every episode of that series.
        "${if (isSeries) "tv" else "m"}_${tmdbId}"

    private fun embedCacheKey(provider: PlaybackProvider, request: ResolveRequest): String =
        "${provider.id}|${request.key}"

    private fun loadEmbedStream(provider: PlaybackProvider, request: ResolveRequest): StreamUrl? {
        return runCatching {
            val raw = embedCache.getString(embedCacheKey(provider, request), null) ?: return null
            val o = JSONObject(raw)
            if (System.currentTimeMillis() - o.optLong("at", 0L) > EMBED_CACHE_TTL_MS) return null
            val url = o.optString("url")
            if (url.isBlank()) return null
            StreamUrl(
                url = url,
                sourceName = provider.displayName,
                referer = o.optString("referer").ifBlank { null },
                origin = o.optString("origin").ifBlank { null },
                userAgent = o.optString("ua").ifBlank { null },
                cookie = o.optString("cookie").ifBlank { null },
                isDirect = true,
                mimeType = o.optString("mime").ifBlank { null }
            )
        }.getOrNull()
    }

    private fun saveEmbedStream(provider: PlaybackProvider, request: ResolveRequest, stream: StreamUrl) {
        runCatching {
            val o = JSONObject()
                .put("at", System.currentTimeMillis())
                .put("url", stream.url)
                .put("referer", stream.referer ?: "")
                .put("origin", stream.origin ?: "")
                .put("ua", stream.userAgent ?: "")
                .put("cookie", stream.cookie ?: "")
                .put("mime", stream.mimeType ?: "")
            embedCache.edit().putString(embedCacheKey(provider, request), o.toString()).apply()
        }
    }

    private fun clearEmbedStream(provider: PlaybackProvider, request: ResolveRequest) {
        runCatching { embedCache.edit().remove(embedCacheKey(provider, request)).apply() }
    }

    private fun rememberSource(name: String) {
        runCatching { sourceCache.edit().putString(cacheKey(), name).apply() }
        lastSessionSource = name
    }

    private suspend fun attemptPlay(stream: StreamUrl, timeoutMs: Long): Boolean {
        val p = player ?: return false
        val waiter = CompletableDeferred<Boolean>()
        attempt = waiter
        lastError = ""

        // A cdnlv:// entry is a channel the app mints itself; expand it to a real playlist first.
        val playable = if (app.bizflix.tv.sources.CdnLiveTv.isCdnLive(stream.url)) {
            val resolved = withContext(Dispatchers.IO) {
                app.bizflix.tv.sources.CdnLiveTv.resolve(stream.url)
            }
            if (resolved == null) {
                log("${stream.sourceName}: channel unavailable")
                attempt = null
                return false
            }
            stream.copy(url = resolved, mimeType = stream.mimeType ?: MimeTypes.APPLICATION_M3U8)
        } else {
            stream
        }

        val headers = buildMap {
            put("User-Agent", playable.userAgent ?: SnifferWebView.USER_AGENT)
            playable.referer?.let { put("Referer", it) }
            playable.origin?.let { put("Origin", it) }
            playable.cookie?.takeIf { it.isNotBlank() }?.let { put("Cookie", it) }
        }
        httpFactory.setDefaultRequestProperties(headers)

        val lower = playable.url.lowercase()
        val mime = playable.mimeType ?: when {
            lower.contains(".m3u8") -> MimeTypes.APPLICATION_M3U8
            lower.contains(".mpd") -> MimeTypes.APPLICATION_MPD
            else -> null
        }
        val item = MediaItem.Builder()
            .setUri(playable.url)
            .apply { mime?.let { setMimeType(it) } }
            .apply {
                // Live: sit a comfortable distance behind the edge. The 6 s target started faster
                // but a single Wi-Fi dip pushed playback past the window and forced a rejoin from
                // the live edge (a visible jump). 12 s behind with headroom to 30 s absorbs those
                // dips; startup is a little later only because the buffer is filled that much more.
                if (isLiveSession) {
                    setLiveConfiguration(liveConfig())
                }
            }
            .build()
        // Remember the stream being attempted: a slow source may become READY after the attempt
        // timeout and start playing through the recovery path, which still has to report it.
        attemptedStream = playable
        attemptedMime = mime
        Log.i(TAG, "attempt ${playable.sourceName}: ${playable.url} mime=$mime")

        p.stop()
        p.clearMediaItems()
        // Movies/series and replays go through the persistent disk cache; live is uncached.
        val useCache = !isLiveSession || isReplaySession
        currentCacheKey = if (useCache) playable.url else null
        val factory = if (useCache) cachedFactory() else httpFactory
        p.setMediaSource(PlaybackTuning.mediaSourceFactory(factory).createMediaSource(item))
        // Every source switch is a fresh start: let the READY handler seek back to the saved spot again.
        resumeApplied = false
        p.prepare()
        p.playWhenReady = true
        if (sniffer.isAttached()) sniffer.stop()

        val ok = try {
            withTimeoutOrNull(timeoutMs) { waiter.await() } ?: false
        } finally {
            attempt = null
        }
        if (ok) {
            sourceLabel.value = playable.sourceName
            currentPlayable = playable
            currentMime = mime
            playHandler.removeCallbacks(playInfoTick)
            playHandler.post(playInfoTick)
            if (!isLiveSession) SourceHealth.success(playable.sourceName.substringBefore(':'))
            guardCache()
            return true
        }
        log(
            if (lastError.isNotEmpty()) "${stream.sourceName}: failed (${lastError})"
            else "${stream.sourceName}: no picture after ${timeoutMs / 1000}s"
        )
        return false
    }

    private fun cachedFactory(): CacheDataSource.Factory {
        val cache = MediaCache.get(this)
        return CacheDataSource.Factory()
            .setCache(cache)
            .setUpstreamDataSourceFactory(httpFactory)
            .setCacheWriteDataSinkFactory(
                CacheDataSink.Factory()
                    .setCache(cache)
                    .setFragmentSize(CacheDataSink.DEFAULT_FRAGMENT_SIZE)
            )
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
    }

    /** Trim the disk cache without touching the current title or the prefetched next episode. */
    private fun guardCache() {
        val protect = buildSet {
            currentCacheKey?.let { add(it) }
            prefetchUrl?.url?.let { add(it) }
        }
        lifecycleScope.launch(Dispatchers.IO) {
            MediaCache.enforceLimit(this@PlayerActivity, protect)
        }
    }

    private suspend fun sniff(embed: StreamUrl, timeoutMs: Long, lean: Boolean = false): StreamUrl? {
        val first = CompletableDeferred<StreamUrl?>()
        sniffer.onFound { found -> if (!first.isCompleted) first.complete(found) }
        sniffer.attachTo(window.decorView as ViewGroup)
        sniffer.load(embed.url, wrapReferrer = embed.referer, lean = lean)
        return withTimeoutOrNull(timeoutMs) { first.await() }
    }

    // ------------------------------------------------------------------ tracks

    private fun trackLabel(f: Format, n: Int): String {
        f.label?.let { if (it.isNotBlank()) return it }
        val lang = f.language
        if (lang != null && lang != "und") {
            val d = Locale(lang).displayLanguage
            if (d.isNotBlank()) return d
        }
        return "Track $n"
    }

    private fun readTracks(tracks: Tracks) {
        val heights = mutableListOf<Int>()
        val audio = mutableListOf<TrackOpt>()
        val text = mutableListOf<TrackOpt>()
        var anyTextSelected = false
        for (g in tracks.groups) {
            for (i in 0 until g.length) {
                val f = g.getTrackFormat(i)
                when (g.type) {
                    C.TRACK_TYPE_VIDEO -> if (f.height > 0) heights += f.height
                    C.TRACK_TYPE_AUDIO -> if (g.isTrackSupported(i))
                        audio += TrackOpt(trackLabel(f, audio.size + 1), g.mediaTrackGroup, i, g.isTrackSelected(i))
                    C.TRACK_TYPE_TEXT -> {
                        if (g.isTrackSelected(i)) anyTextSelected = true
                        if (g.isTrackSupported(i))
                            text += TrackOpt(trackLabel(f, text.size + 1), g.mediaTrackGroup, i, g.isTrackSelected(i))
                    }
                }
            }
        }
        audioTracks.value = audio
        textTracks.value = text
        subsOn.value = anyTextSelected
        if (subsUserChoice == false) {
            // The viewer switched subtitles off. A stream can carry its own default text track (seen on
            // vixsrc titles: tracks=4 selected=true before any app setting was applied), and every fresh
            // player - retry, episode change, stall re-resolve - selects it again. Put the choice back in
            // force rather than trusting the stream.
            if (anyTextSelected) chooseSubs(null)
        } else if (text.isNotEmpty() && !anyTextSelected && !subsDefaultApplied) {
            // "Subtitles on by default" is applied at most once per playback, and never against an
            // explicit Off (the branch above owns that case).
            val wantOn = subsUserChoice ?: runCatching { Library.Settings.subtitlesOn }.getOrDefault(false)
            if (wantOn) {
                subsDefaultApplied = true
                chooseSubs(text.first())
            }
        }
        android.util.Log.i("BizflixPlayer", "subs: tracks=${text.size} selected=$anyTextSelected applied=$subsDefaultApplied choice=$subsUserChoice")
        if (heights.isNotEmpty() && qualityChoice.value == 0) {
            qualityOptions.value = heights.distinct().sortedDescending()
                .map { h ->
                    val label = when {
                        h >= 2000 -> "4K"
                        h >= 1000 -> "1080p"
                        h >= 700 -> "720p"
                        h >= 460 -> "480p"
                        else -> "${h}p"
                    }
                    label to h
                }
                .distinctBy { it.first }
        }
    }

    /** True for Nuvio Sports match streams (short 10-20 s HLS windows). */
    private val isNuvioSport: Boolean
        get() = queryOverride?.startsWith("NUVIO_SPORT:") == true

    private fun bufferMeter(): LiveBufferMeter {
        val m = bufferMeter ?: LiveBufferMeter(applicationContext) { bufferStats.value = it }
            .also { bufferMeter = it }
        return m
    }

    /**
     * Live playout shape, shared by the main player and the channel-switch preflight.
     * Channels sit ~8 s behind the live edge (min 4 s, drift up to 20 s): IPTV feeds often only
     * keep a 10-20 s sliding window, and a 20 s offset sat at/before the oldest segment and threw
     * BehindLiveWindow after a long black start (seen on Sky Sports Football).
     * Nuvio Sports feeds are even shorter (3-5 segments), so they use a 4 s offset.
     */
    private fun liveConfig(): MediaItem.LiveConfiguration =
        if (isNuvioSport) MediaItem.LiveConfiguration.Builder()
            .setTargetOffsetMs(4_000)
            .setMinOffsetMs(2_000)
            .setMaxOffsetMs(8_000)
            .build()
        else MediaItem.LiveConfiguration.Builder()
            .setTargetOffsetMs(8_000)
            .setMinOffsetMs(4_000)
            .setMaxOffsetMs(20_000)
            .build()

    private fun chooseQuality(maxHeight: Int) {
        val p = player ?: return
        qualityChoice.value = maxHeight
        val b = p.trackSelectionParameters.buildUpon()
        if (maxHeight == 0) b.clearVideoSizeConstraints() else b.setMaxVideoSize(Int.MAX_VALUE, maxHeight)
        p.trackSelectionParameters = b.build()
    }

    private fun chooseAudio(opt: TrackOpt) {
        val p = player ?: return
        p.trackSelectionParameters = p.trackSelectionParameters.buildUpon()
            .setOverrideForType(TrackSelectionOverride(opt.group, opt.index))
            .build()
    }

    private fun chooseSubs(opt: TrackOpt?) {
        val p = player ?: return
        subsUserChoice = opt != null
        val b = p.trackSelectionParameters.buildUpon()
            // Drop any earlier text override first: leaving it behind is what let a chosen subtitle
            // keep rendering after "Off" was pressed.
            .clearOverridesOfType(C.TRACK_TYPE_TEXT)
        if (opt == null) {
            b.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
        } else {
            b.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
            b.setOverrideForType(TrackSelectionOverride(opt.group, opt.index))
        }
        p.trackSelectionParameters = b.build()
        subsOn.value = opt != null
    }

    private fun chooseEpisode(picked: TmdbApi.Episode) {
        episode = picked.number
        start()
    }

    /**
     * Switch to a recommended title in place: the same ExoPlayer, surface and on-screen controls are
     * reused and only the request changes, so there is no activity restart, no black frame and no
     * second decoder. The resume point, the position bookkeeping and the recommendation list all
     * follow the new title.
     */
    private fun playRecommended(t: Title) {
        if (t.id <= 0) return
        if (t.id == tmdbId && t.isTv == isSeries) return
        panel.value = null
        switching.value = true
        tmdbId = t.id
        name = t.name
        isSeries = t.isTv
        isChannel247 = false
        season = 1
        episode = 1
        posterPath = t.posterPath
        backdropPath = t.backdropPath
        overview = t.overview
        year = t.year ?: 0
        vote = t.voteAverage ?: 0.0
        onlySource = null
        queryOverride = null
        directUrl = null
        directMime = null
        directUa = null
        directReferer = null
        directOrigin = null
        directCookie = null
        sportsGoSlug = null
        lastSessionSource = null
        prefetchUrl = null
        prefetchEp = -1
        episodeList.value = null
        // The saved position belongs to the title, so read it fresh for the one we just opened.
        resumeTargetMs = -1L
        resumeApplied = false
        start()
        // Load what the new title needs in the background: its recommendations (panel + end card)
        // and, if it is a series, its first season so the Episodes panel is ready.
        lifecycleScope.launch {
            recommended.value = emptyList()
            if (t.isTv) {
                val eps = withContext(Dispatchers.IO) {
                    runCatching { tmdbApi.seasonEpisodes(t.id, 1) }.getOrDefault(emptyList())
                }
                if (eps.isNotEmpty() && tmdbId == t.id) episodeList.value = eps
            }
            val list = withContext(Dispatchers.IO) {
                runCatching { tmdbApi.similar(t.id, t.isTv) }.getOrDefault(emptyList())
            }
            if (tmdbId == t.id) {
                recommended.value = list
                suggestion.value = list.firstOrNull()
            }
        }
    }

    /** Move to the next episode (next in the list, else S+1E1). Uses the prefetched link if ready. */
    private fun nextEpisode() {
        if (!isSeries) return
        val list = episodeList.value
        val next = list?.firstOrNull { it.number > episode }
        val nextNum = next?.number
        val pre = prefetchUrl
        if (next != null && prefetchEp == nextNum && pre != null) {
            // Instant seamless switch using the link we prepared in the background.
            prefetchUrl = null; prefetchEp = -1
            episode = nextNum!!
            titleText.value = name
            episodeText.value = "S$season:E$episode"
            switching.value = true
            job?.cancel()
            job = lifecycleScope.launch {
                val ok = runCatching { attemptPlay(pre, ATTEMPT_TIMEOUT_MS) }.getOrDefault(false)
                switching.value = false
                if (ok) {
                    phase.value = Phase.PLAYING
                    overlay.value = true
                    interaction.value = System.currentTimeMillis()
                    if (tmdbId > 0) Library.markWatched(buildTitle(), season, episode)
                    prefetchNextEpisode()
                } else {
                    start()
                }
            }
            return
        }
        if (next != null) {
            chooseEpisode(next)
        } else {
            season += 1
            episode = 1
            start()
        }
    }

    // ------------------------------------------------------------------ replay (SportsGo)

    /** True when this player session is a SportsGo past-match replay. */
    private val isReplaySession: Boolean
        get() = sportsGoFixture.value != null

    /** Entry point when the player is opened directly on a past match (from Rewatch). */
    private fun startReplay() {
        val url = sportsGoFixture.value ?: run {
            errorText.value = "No replay selected."
            phase.value = Phase.ERROR
            return
        }
        playReplayFixture(SportsGoApi.Fixture(name, null, url, null, null), seamless = false)
    }

    /**
     * Resolve a match's halves and play the first. `seamless` keeps the current video up with the
     * small corner loader (used for next-half / next-match switches).
     */
    private fun playReplayFixture(f: SportsGoApi.Fixture, seamless: Boolean = false) {
        refreshBudget = 2
        panel.value = null
        sportsGoFixture.value = f.url
        if (seamless) switching.value = true else phase.value = Phase.RESOLVING
        job?.cancel()
        job = lifecycleScope.launch {
            replayLoading.value = true
            val halves = withContext(Dispatchers.IO) {
                runCatching { SportsGoApi.resolveHalves(f.url) }.getOrDefault(emptyList())
            }
            replayLoading.value = false
            if (halves.isEmpty()) {
                switching.value = false
                if (errorText.value.isEmpty()) errorText.value = "No replay link found for “${f.title}”."
                phase.value = Phase.ERROR
                return@launch
            }
            replayHalves.value = halves
            replayHalfIndex.value = 0
            name = "${f.title} · ${halves.first().label}"
            titleText.value = name
            ensureReplayQueue()
            val startedAt = android.os.SystemClock.elapsedRealtime()
            val ok = attemptReplay(replayStream(halves.first()))
            if (ok) Log.i(TAG, "replay ready in ${android.os.SystemClock.elapsedRealtime() - startedAt}ms")
            switching.value = false
            if (ok) {
                phase.value = Phase.PLAYING
                overlay.value = true
                interaction.value = System.currentTimeMillis()
            } else {
                if (errorText.value.isEmpty()) errorText.value = "Could not play this replay."
                phase.value = Phase.ERROR
            }
        }
    }

    private fun replayStream(half: SportsGoApi.Half): StreamUrl = StreamUrl(
        url = half.mp4,
        sourceName = name,
        referer = SportsGoApi.PLAY_REFERER,
        userAgent = SportsGoApi.UA,
        isDirect = true,
        mimeType = "video/mp4"
    )

    /**
     * Start a replay MP4. Footballia files are large and their index is often at the end, so a
     * cold open can take longer than the standard attempt window. If it is still buffering (no
     * real playback error) keep the resolving screen up and let it finish, instead of flashing
     * "could not play" that the video then contradicts a second later.
     */
    private suspend fun attemptReplay(stream: StreamUrl): Boolean {
        if (runCatching { attemptPlay(stream, REPLAY_ATTEMPT_TIMEOUT_MS) }.getOrDefault(false)) return true
        if (lastError.isNotEmpty()) return false
        var waited = 0L
        while (waited < REPLAY_GRACE_MS) {
            if (lastError.isNotEmpty()) return false
            if (player?.playbackState == Player.STATE_READY) return true
            delay(500)
            waited += 500
        }
        return false
    }

    /** @return true when a recovery was started; the caller must not show the error screen. */
    private fun tryRefreshStream(): Boolean {
        if (refreshBudget <= 0) return false
        return when {
            isReplaySession -> { refreshBudget--; refreshReplay(); true }
            isLiveSession -> { refreshBudget--; refreshLive(); true }
            else -> false
        }
    }

    /** Re-resolve the current replay half and continue at the same position (URLs expire). */
    private fun refreshReplay() {
        val fixture = sportsGoFixture.value ?: return
        val position = player?.currentPosition ?: 0L
        val half = replayHalfIndex.value
        switching.value = true
        lifecycleScope.launch {
            val halves = withContext(Dispatchers.IO) {
                runCatching { SportsGoApi.resolveHalves(fixture) }.getOrDefault(emptyList())
            }
            val h = halves.getOrNull(half.coerceAtLeast(0)) ?: halves.firstOrNull()
            if (h == null) {
                switching.value = false
                errorText.value = "Replay link expired and could not be refreshed."
                phase.value = Phase.ERROR
                return@launch
            }
            replayHalves.value = halves
            val ok = attemptReplay(replayStream(h))
            switching.value = false
            if (ok) {
                runCatching { player?.seekTo(position) }
                runCatching { player?.play() }
                phase.value = Phase.PLAYING
                overlay.value = true
                interaction.value = System.currentTimeMillis()
            } else {
                errorText.value = "Replay link expired and could not be refreshed."
                phase.value = Phase.ERROR
            }
        }
    }

    /** Re-resolve the current live channel and swap it in (expired token/403). */
    private fun refreshLive() {
        val key = queryOverride ?: return
        val parts = key.split(':')
        if (parts.size != 2) return
        val provider = parts[0]
        val index = parts[1].toIntOrNull() ?: return
        switching.value = true
        lifecycleScope.launch {
            val stream = withContext(Dispatchers.IO) { buildLiveStream(provider, index) }
            if (stream == null) {
                switching.value = false
                switchError.value = "Stream dropped. Pick another channel."
                return@launch
            }
            val ok = preflightLive(stream)
            switching.value = false
            if (!ok) switchError.value = "Stream dropped. Pick another channel."
        }
    }

    /** Load the league's fixture list once so we can offer/advance to the next match. */
    private fun ensureReplayQueue() {
        if (replayFixtures.value.isNotEmpty()) return
        val slug = sportsGoSlug ?: return
        lifecycleScope.launch {
            val list = withContext(Dispatchers.IO) {
                runCatching { SportsGoApi.fetchFixtures(slug) }.getOrDefault(emptyList())
            }
            if (list.isNotEmpty()) replayFixtures.value = list
        }
    }

    private fun nextReplayFixture(): SportsGoApi.Fixture? {
        val q = replayFixtures.value
        if (q.isEmpty()) return null
        val cur = q.indexOfFirst { it.url == sportsGoFixture.value }
        if (cur < 0) return q.firstOrNull()
        return q.getOrNull((cur + 1) % q.size)
    }

    private fun playReplayHalf(index: Int) {
        val halves = replayHalves.value
        val h = halves.getOrNull(index) ?: return
        refreshBudget = 2
        replayHalfIndex.value = index
        val base = name.substringBefore(" · ")
        name = "$base · ${h.label}"
        titleText.value = name
        panel.value = null
        switching.value = true
        job?.cancel()
        job = lifecycleScope.launch {
            val ok = attemptReplay(replayStream(h))
            switching.value = false
            if (ok) {
                phase.value = Phase.PLAYING
                overlay.value = true
                interaction.value = System.currentTimeMillis()
            } else {
                if (errorText.value.isEmpty()) errorText.value = "Could not play this half."
                phase.value = Phase.ERROR
            }
        }
    }

    private fun playNextReplayMatch() {
        val next = nextReplayFixture() ?: return
        playReplayFixture(next, seamless = true)
    }

    /** Used by the in-player Halves panel. */
    private fun playReplay(fixtureUrl: String, title: String, half: SportsGoApi.Half) {
        refreshBudget = 2
        if (fixtureUrl == sportsGoFixture.value) {
            val idx = replayHalves.value.indexOfFirst { it.label == half.label }
            if (idx >= 0) {
                playReplayHalf(idx)
                return
            }
        }
        sportsGoFixture.value = fixtureUrl
        name = "$title · ${half.label}"
        titleText.value = name
        panel.value = null
        if (phase.value == Phase.PLAYING) switching.value = true else phase.value = Phase.RESOLVING
        job?.cancel()
        job = lifecycleScope.launch {
            val ok = attemptReplay(replayStream(half))
            switching.value = false
            if (ok) {
                phase.value = Phase.PLAYING
                overlay.value = true
                interaction.value = System.currentTimeMillis()
            } else {
                if (errorText.value.isEmpty()) errorText.value = "Could not play this replay."
                phase.value = Phase.ERROR
            }
        }
    }

    // ------------------------------------------------------------------ live switcher

    /** True when this player session is a live channel (queryOverride set, tmdb_id=-1). */
    private val isLiveSession: Boolean
        get() = tmdbId == -1 && !queryOverride.isNullOrBlank()

    /**
     * Playlist pruning between releases shifts channel indices. If the saved channel moved, find it
     * by its saved name before resolving so a cold-start resume doesn't play the wrong channel.
     */
    private suspend fun fixStaleLiveKey() {
        val key = queryOverride ?: return
        val wanted = Library.lastWatchedChannelName ?: return
        val parts = key.split(':')
        if (parts.size != 2) return
        val provider = parts[0]
        val index = parts[1].toIntOrNull() ?: return
        val channels = withContext(Dispatchers.IO) {
            runCatching { LiveTvRepository.ensureInit(this@PlayerActivity) }
            runCatching { LiveTvRepository.getChannels(provider) }.getOrDefault(emptyList())
        }
        if (channels.isEmpty()) return
        // Normalize and search off the UI thread; this list can be thousands of channels.
        val targetIndex = withContext(Dispatchers.IO) {
            fun norm(s: String) = s.lowercase()
                .replace(LIVE_NAME_PARENS, " ")
                .replace(LIVE_NAME_QUALITY, " ")
                .replace(LIVE_NAME_NON_ALNUM, "")
                .trim()
            val w = norm(wanted)
            val current = channels.getOrNull(index)
            if (current != null && norm(current.name) == w) index
            else channels.indexOfFirst { norm(it.name) == w }.takeIf { it >= 0 }
        } ?: return
        if (targetIndex != index) {
            queryOverride = "$provider:$targetIndex"
            Library.lastWatchedChannel = queryOverride
            name = channels[targetIndex].name
            titleText.value = name
        }
    }

    private fun loadLiveSwitcherData() {
        if (liveChannels.value.isNotEmpty() && liveMatches.value.isNotEmpty()) return
        lifecycleScope.launch {
            val channels = withContext(Dispatchers.IO) {
                LiveTvRepository.ensureInit(this@PlayerActivity)
                val providers = runCatching { LiveTvRepository.getProviders() }.getOrDefault(emptyList())
                providers.flatMap { p ->
                    runCatching { LiveTvRepository.getChannels(p) }
                        .getOrDefault(emptyList())
                        .mapIndexed { idx, ch -> Triple(p, idx, ch) }
                }
            }
            liveChannels.value = channels
            val matches = withContext(Dispatchers.IO) {
                runCatching { SportsApi.fetchMatches() }.getOrDefault(emptyList())
            }
            liveMatches.value = matches
        }
    }

    /** Zap to channel [provider]:[index] without losing the current channel if it doesn't play. */
    private fun zapTo(provider: String, index: Int, channelName: String) {
        panel.value = null
        val key = "$provider:$index"
        if (key == queryOverride && phase.value == Phase.PLAYING) return
        overlay.value = true
        switchError.value = null
        if (!isLiveSession || player == null || phase.value != Phase.PLAYING) {
            name = channelName
            episodeText.value = ""
            queryOverride = key
            Library.lastWatchedChannel = key
            Library.lastWatchedChannelName = channelName
            switching.value = false
            start()
            return
        }
        // Keep the current channel running while the new one is verified off-screen.
        preflightPlayer?.let { runCatching { it.release() } }
        preflightPlayer = null
        switching.value = true
        lifecycleScope.launch {
            val stream = withContext(Dispatchers.IO) { buildLiveStream(provider, index) }
            if (stream == null) {
                switching.value = false
                switchError.value = "That channel is no longer in the list."
                return@launch
            }
            val ok = preflightLive(stream)
            switching.value = false
            if (!ok) {
                switchError.value = "That channel isn't playing. Still on $name."
                return@launch
            }
            preflightPlayer = null
            name = channelName
            titleText.value = name
            episodeText.value = ""
            queryOverride = key
            bufferMeter()?.reset(channelName)
            Library.lastWatchedChannel = key
            Library.lastWatchedChannelName = channelName
            phase.value = Phase.PLAYING
            overlay.value = true
            interaction.value = System.currentTimeMillis()
            loadLiveSwitcherData()
        }
    }

    private suspend fun buildLiveStream(provider: String, index: Int): StreamUrl? = withContext(Dispatchers.IO) {
        LiveTvRepository.ensureInit(this@PlayerActivity)
        val ch = runCatching { LiveTvRepository.getChannels(provider).getOrNull(index) }.getOrNull() ?: return@withContext null
        StreamUrl(
            url = ch.url,
            sourceName = "$provider:${ch.name}",
            referer = ch.headers["Referer"],
            origin = ch.headers["Origin"],
            userAgent = ch.headers["User-Agent"],
            cookie = ch.headers["Cookie"],
            isDirect = true,
            mimeType = when {
                ch.url.contains(".m3u8", true) -> "application/x-mpegURL"
                ch.url.contains(".mpd", true) -> "application/dash+xml"
                else -> null
            }
        )
    }

    /**
     * Play the candidate on a silent second player and only swap it in once it reaches READY.
     * If it errors/times out, the current player is untouched and the caller shows a small error.
     */
    private suspend fun preflightLive(stream: StreamUrl): Boolean {
        val headers = buildMap {
            put("User-Agent", stream.userAgent ?: SnifferWebView.USER_AGENT)
            stream.referer?.let { put("Referer", it) }
            stream.origin?.let { put("Origin", it) }
            stream.cookie?.takeIf { it.isNotBlank() }?.let { put("Cookie", it) }
        }
        val ds = DefaultHttpDataSource.Factory()
            .setAllowCrossProtocolRedirects(true)
            .setDefaultRequestProperties(headers)
            .setConnectTimeoutMs(8_000)
            .setReadTimeoutMs(12_000)
        val pre = PlaybackTuning.builder(this)
            .setMediaSourceFactory(PlaybackTuning.mediaSourceFactory(ds))
            .build()
        preflightPlayer = pre
        pre.volume = 0f
        val lower = stream.url.lowercase()
        val mime = stream.mimeType ?: when {
            lower.contains(".m3u8") -> "application/x-mpegURL"
            lower.contains(".mpd") -> "application/dash+xml"
            else -> null
        }
        val item = MediaItem.Builder()
            .setUri(stream.url)
            .apply { mime?.let { setMimeType(it) } }
            .setLiveConfiguration(liveConfig())
            .build()
        pre.setMediaItem(item)
        pre.prepare()
        pre.playWhenReady = true

        val deadline = System.currentTimeMillis() + 9_000
        var ready = false
        while (System.currentTimeMillis() < deadline) {
            if (pre.playerError != null) break
            if (pre.playbackState == Player.STATE_READY) { ready = true; break }
            delay(200)
        }
        if (!ready) {
            runCatching { pre.release() }
            if (preflightPlayer === pre) preflightPlayer = null
            return false
        }

        // Verified: make it the live player and retire the old one.
        pre.volume = 1f
        pre.trackSelectionParameters = pre.trackSelectionParameters.buildUpon()
            .setPreferredAudioLanguage("en")
            .build()
        pre.addListener(newPlayerListener())
        val old = player
        player = pre
        playerVersion.value++
        readTracks(pre.currentTracks)
        videoHeight.value = pre.videoSize.height
        runCatching { old?.stop() }
        runCatching { old?.release() }
        runCatching { sniffer.stop() }
        return true
    }

    private fun zapDelta(delta: Int) {
        val channels = liveChannels.value
        if (channels.isEmpty()) return
        val current = queryOverride
        val currentPos = current?.let { key ->
            val p = key.substringBefore(':'); val i = key.substringAfter(':').toIntOrNull()
            channels.indexOfFirst { it.first == p && it.second == i }
        } ?: -1
        val next = if (currentPos >= 0) {
            (currentPos + delta + channels.size) % channels.size
        } else {
            0
        }
        val (p, i, ch) = channels[next]
        zapTo(p, i, ch.name)
    }

    /** Play a live-sports match: find a sports channel that carries it, else open the list. */
    private fun playLiveMatch(m: SportsApi.Match) {
        val channels = liveChannels.value
        val sports = channels.firstOrNull { (_, _, ch) ->
            ch.group?.let { it.contains("Sport", true) || it.contains("ESPN", true) || it.contains("Sky", true) } == true
        }
        if (sports != null) {
            zapTo(sports.first, sports.second, sports.third.name)
        } else {
            overlay.value = true
            panel.value = null
            startActivity(Intent(this, app.bizflix.tv.ui.live.SportsActivity::class.java).putExtra("mode", "LIVE_SPORTS"))
        }
    }

    // ------------------------------------------------------------------ keys

    /** Closing the player returns to the app, even when nothing is beneath it. */
    private fun leavePlayer() {
        if (isTaskRoot) startActivity(Intent(this, MainActivity::class.java))
        finish()
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val code = event.keyCode
        val down = event.action == KeyEvent.ACTION_DOWN
        interaction.value = System.currentTimeMillis()

        if (code == KeyEvent.KEYCODE_BACK) {
            if (down) {
                when {
                    panel.value != null -> panel.value = null
                    overlay.value && phase.value == Phase.PLAYING -> overlay.value = false
                    else -> leavePlayer()
                }
            }
            return true
        }
        val p = player
        if (phase.value != Phase.PLAYING || p == null) return super.dispatchKeyEvent(event)

        val mediaKey = when (code) {
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_MEDIA_PLAY, KeyEvent.KEYCODE_MEDIA_PAUSE,
            KeyEvent.KEYCODE_MEDIA_REWIND, KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> true
            else -> false
        }
        if (mediaKey) {
            if (down) {
                when (code) {
                    KeyEvent.KEYCODE_MEDIA_PLAY -> p.play()
                    KeyEvent.KEYCODE_MEDIA_PAUSE -> p.pause()
                    KeyEvent.KEYCODE_MEDIA_REWIND -> seekBy(-10_000)
                    KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> seekBy(10_000)
                    else -> if (p.isPlaying) p.pause() else p.play()
                }
                overlay.value = true
            }
            return true
        }

        // While the progress bar itself has focus, left/right scrub immediately. Using the
        // native event here gives us key-repeat acceleration (10s → 30s → 60s → 120s).
        if (overlay.value && panel.value == null && seekBarFocused.value &&
            (code == KeyEvent.KEYCODE_DPAD_LEFT || code == KeyEvent.KEYCODE_DPAD_RIGHT)
        ) {
            if (down) {
                val repeats = event.repeatCount
                val step = when {
                    repeats >= 20 -> 120_000L
                    repeats >= 10 -> 60_000L
                    repeats >= 4 -> 30_000L
                    else -> 10_000L
                }
                seekBy(if (code == KeyEvent.KEYCODE_DPAD_LEFT) -step else step)
                overlay.value = true
            }
            return true
        }

        // With the overlay or a panel open, Compose owns the D-pad.
        if (overlay.value || panel.value != null) return super.dispatchKeyEvent(event)

        val handled = when (code) {
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                if (down) {
                    val skip = skipAction.value
                    if (skip != null && skipHasFocus.value) {
                        // The skip offer is the focused thing on screen: OK takes it (Skip Intro /
                        // Recap / Credits) instead of toggling play and opening the controls.
                        skip()
                    } else if (isLiveSession) {
                        overlay.value = true
                    } else {
                        if (p.isPlaying) p.pause() else p.play(); overlay.value = true
                    }
                }
                true
            }
            KeyEvent.KEYCODE_DPAD_LEFT -> {
                if (down) {
                    overlay.value = true
                }
                true
            }
            KeyEvent.KEYCODE_DPAD_RIGHT -> { if (down) { seekBy(10_000); overlay.value = true }; true }
            // Channel switching is panel-only (like the episode selector) so a stray scroll
            // never changes the channel. UP/DOWN just reveal the controls.
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> { if (down) overlay.value = true; true }
            KeyEvent.KEYCODE_CHANNEL_UP, KeyEvent.KEYCODE_CHANNEL_DOWN -> { if (down) overlay.value = true; true }
            else -> false
        }
        return handled || super.dispatchKeyEvent(event)
    }

    private fun seekBy(deltaMs: Long) {
        val p = player ?: return
        val dur = p.duration
        var target = p.currentPosition + deltaMs
        if (dur > 0) target = target.coerceAtMost(dur - 1_000)
        p.seekTo(target.coerceAtLeast(0))
    }

    override fun onStop() {
        super.onStop()
        // Save the exit position so reopening this title resumes here.
        if (!isLiveSession && !isChannel247 && tmdbId > 0) {
            val p = player
            if (p != null) {
                val pos = p.currentPosition
                val target = resumeTarget()
                if (!(target > 30_000L && pos < 5_000L)) {
                    Library.savePosition(resumeKey, pos, p.duration.coerceAtLeast(0L))
                }
            }
        }
        // In picture-in-picture the video must keep playing; outside it, leaving pauses as before.
        if (!isInPictureInPictureMode) player?.pause()
        guardCache()
    }

    // ------------------------------------------------------------------ picture-in-picture

    private val pipReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                ACTION_ENTER_PIP -> {
                    Log.i(TAG, "pip receiver: playing=${player?.isPlaying == true} phase=${phase.value} pip=$isInPictureInPictureMode")
                    if (phase.value == Phase.PLAYING && player?.isPlaying == true && !isInPictureInPictureMode) {
                        overlay.value = false
                        panel.value = null
                        runCatching { enterPictureInPictureMode(pipParams(autoEnter = false)!!) }
                            .onFailure { Log.w(TAG, "enter pip (launcher): $it") }
                    }
                }
                ACTION_SET_POSITION -> {
                    // The launcher's PiP card played the mirrored stream; continue here from its position
                    val pos = intent.getLongExtra("positionMs", -1L)
                    if (pos >= 0L && phase.value == Phase.PLAYING) {
                        runCatching {
                            player?.seekTo(pos)
                            player?.play()
                        }
                    }
                }
            }
        }
    }

    private fun registerPipReceiver() {
        try {
            val f = IntentFilter().apply {
                addAction(ACTION_ENTER_PIP)
                addAction(ACTION_SET_POSITION)
            }
            if (Build.VERSION.SDK_INT >= 33) registerReceiver(pipReceiver, f, Context.RECEIVER_EXPORTED)
            else registerReceiver(pipReceiver, f)
        } catch (e: Exception) {
            Log.w(TAG, "pip receiver: $e")
        }
    }

    // ---- Play info for Bizzfy TV's launcher (mirrored PiP card; this TV has no system PiP) ----
    @Volatile private var currentPlayable: StreamUrl? = null
    @Volatile private var currentMime: String? = null
    @Volatile private var attemptedStream: StreamUrl? = null
    @Volatile private var attemptedMime: String? = null
    /** Resume support: the saved position is applied once, and saved every few seconds while playing. */
    // Rebuilt from the current request: playRecommended swaps the title inside this same activity,
    // so a cached key would keep saving the previous title's position.
    private val resumeKey: String get() = Library.positionKey(tmdbId, isSeries, season, episode)
    @Volatile private var resumeApplied = false
    /** The position to resume from, captured once so a source switch cannot lose it. */
    private var resumeTargetMs = -1L
    private fun resumeTarget(): Long {
        if (resumeTargetMs < 0L) resumeTargetMs = Library.savedPosition(resumeKey)
        return resumeTargetMs
    }
    private var saveTicks = 0
    private val playHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private val playInfoTick = object : Runnable {
        override fun run() {
            val p = player
            if (isLiveSession) {
                bufferMeter?.tick(p?.let { (it.bufferedPosition - it.currentPosition).coerceAtLeast(0L) } ?: 0L)
            }
            if (phase.value == Phase.PLAYING && p?.isPlaying == true) {
                sendPlayInfo("playing")
                // Remember the position so this title resumes where it was left (movies and episodes).
                if (!isLiveSession && !isChannel247 && tmdbId > 0) {
                    saveTicks++
                    if (saveTicks % 5 == 0) {
                        val pos = p.currentPosition
                        val target = resumeTarget()
                        // A freshly switched source sits at 0 before the resume seek lands; never let
                        // that overwrite the position the viewer actually stopped at.
                        if (!(target > 30_000L && pos < 5_000L)) {
                            Library.savePosition(resumeKey, pos, p.duration.coerceAtLeast(0L))
                        }
                    }
                }
            }
            // Keep ticking while the player is still working on the stream. The old code re-posted
            // itself only from inside the "is playing" branch, so the first tick - which can land
            // while the player is still buffering, a moment before isPlaying flips true - killed the
            // heartbeat for the rest of the session and Home's PiP card never received a stream.
            if (p != null && (phase.value == Phase.PLAYING || p.playbackState == Player.STATE_BUFFERING)) {
                playHandler.postDelayed(this, 1_000L)
            }
        }
    }

    /**
     * Stall watchdog: after a bad buffering episode the player can keep start-stopping on a stale segment
     * even when the network recovers. Re-preparing at the same position fixes it without a player restart.
     *
     * The deeper problem with the free sports providers is that their *segments* fail while the playlist
     * keeps sliding (cdnlivetv 503s about half of them on a busy Sky channel), and their signed playlist
     * URLs expire after a few hours. So the recovery escalates instead of repeating the same useless
     * prepare forever: twice in place, then a fresh resolve to mint a new signed URL, then a visible
     * error the viewer can retry — never an endlessly frozen picture.
     */
    private val stallCheck = object : Runnable {
        override fun run() {
            val p = player
            if (p != null && phase.value == Phase.PLAYING) {
                val pos = p.currentPosition.coerceAtLeast(0L)
                if (p.isPlaying && pos > lastStallPosition + 400L) {
                    // Picture is moving again: a later stall earns a fresh set of recoveries rather
                    // than inheriting a budget spent half an hour ago.
                    lastStallPosition = pos
                    stallRecoveries = 0
                    bufferingSince = 0L
                } else if (switching.value) {
                    // A re-resolve / source swap is already running. Give it a clean window instead of
                    // escalating on top of it.
                    bufferingSince = 0L
                } else if (p.playbackState == Player.STATE_BUFFERING ||
                    // Some live HLS providers leave Media3 in READY/isPlaying while the last
                    // decoded frame is frozen. Treat an unchanged live position as a stall too;
                    // otherwise the watchdog kept resetting forever and the viewer got no error.
                    (isLiveSession && p.isPlaying)
                ) {
                    if (bufferingSince == 0L) bufferingSince = SystemClock.elapsedRealtime()
                    if (SystemClock.elapsedRealtime() - bufferingSince > 12_000L) {
                        bufferingSince = SystemClock.elapsedRealtime()
                        stallRecoveries++
                        Log.i(TAG, "stall recovery #$stallRecoveries at ${pos}ms")
                        when {
                            // 1-2: the URL is usually still valid, the CDN just dropped some segments.
                            stallRecoveries <= 2 -> runCatching {
                                p.stop()
                                p.prepare()
                                p.seekTo(pos)
                                p.playWhenReady = true
                            }
                            // 3: most likely the signed URL/token expired mid-match. Re-resolve it.
                            stallRecoveries == 3 -> if (!tryRefreshStream()) stallGiveUp()
                            // 4+: nothing left to try on this source.
                            else -> stallGiveUp()
                        }
                    }
                } else {
                    bufferingSince = 0L
                    lastStallPosition = pos
                }
            }
            stallHandler.postDelayed(this, 2_000L)
        }
    }
    private val stallHandler = android.os.Handler(android.os.Looper.getMainLooper())

    /**
     * Stop pretending a dead source is still buffering. A frozen picture with no message is worse than
     * an honest error, because the viewer has no way to ask for a different channel or source.
     */
    private fun stallGiveUp() {
        Log.w(TAG, "stall: giving up on this source after $stallRecoveries recoveries")
        runCatching { player?.stop() }
        errorText.value = "This channel kept stalling. Try another channel or source."
        phase.value = Phase.ERROR
    }

    private fun sendPlayInfo(state: String) {
        val s = currentPlayable ?: return
        try {
            val p = player
            val i = Intent("app.bizflix.tv.PLAY_INFO").setPackage("app.tvhome.launcher")
            i.putExtra("url", s.url)
            i.putExtra("mime", currentMime ?: s.mimeType ?: "")
            i.putExtra("ua", s.userAgent ?: "")
            i.putExtra("referer", s.referer ?: "")
            i.putExtra("origin", s.origin ?: "")
            i.putExtra("cookie", s.cookie ?: "")
            i.putExtra("title", titleText.value.ifEmpty { name })
            i.putExtra("isLive", isLiveSession)
            i.putExtra("state", state)
            i.putExtra("positionMs", p?.currentPosition ?: 0L)
            i.putExtra("durationMs", if (isLiveSession) 0L else (p?.duration ?: 0L).coerceAtLeast(0L))
            i.putExtra("ts", System.currentTimeMillis())
            sendBroadcast(i)
        } catch (_: Exception) {
        }
    }

    private fun unregisterPipReceiver() {
        runCatching { unregisterReceiver(pipReceiver) }
    }

    private fun pipParams(autoEnter: Boolean = false): PictureInPictureParams? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return null
        val b = PictureInPictureParams.Builder().setAspectRatio(Rational(16, 9))
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            b.setAutoEnterEnabled(autoEnter && phase.value == Phase.PLAYING && player?.isPlaying == true)
            b.setSeamlessResizeEnabled(true)
        }
        return b.build()
    }

    /** Keep Android 12's auto-enter in step with playback, and keep the aspect ratio current. */
    private fun updatePipParams() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val params = pipParams(autoEnter = true) ?: return
        runCatching { setPictureInPictureParams(params) }
            .onSuccess {
                Log.i(TAG, "pip params set (playing=${player?.isPlaying == true}, phase=${phase.value}, sdk=${Build.VERSION.SDK_INT})")
            }
            .onFailure { Log.w(TAG, "pip params: $it") }
    }

    /** Home on a remote (system Home, not the launcher's helper): shrink the playing video to PiP. */
    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !isInPictureInPictureMode &&
            phase.value == Phase.PLAYING && player?.isPlaying == true
        ) {
            runCatching { enterPictureInPictureMode(pipParams(autoEnter = false)!!) }
                .onFailure { Log.w(TAG, "enter pip: $it") }
        }
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        Log.i(TAG, "pip mode=$isInPictureInPictureMode")
        pipMode.value = isInPictureInPictureMode
        // Controls and panels belong to the full screen only
        overlay.value = false
        panel.value = null
    }

    override fun onDestroy() {
        super.onDestroy()
        unregisterPipReceiver()
        playHandler.removeCallbacks(playInfoTick)
        stallHandler.removeCallbacks(stallCheck)
        if (isLiveSession) bufferMeter?.finish("closed")
        job?.cancel()
        sniffer.stop()
        player?.release()
        player = null
        runCatching { preflightPlayer?.release() }
        preflightPlayer = null
    }

    // ------------------------------------------------------------------ UI

    @Composable
    private fun BizflixPlayerUi() {
        val ph by phase
        // Read the version so swapping the ExoPlayer instance rebinds the PlayerView.
        val pv = playerVersion.value
        // Clear the switch-failure toast after a few seconds; auto-close a menu left idle.
        LaunchedEffect(switchError.value) {
            if (switchError.value != null) {
                delay(4_000)
                switchError.value = null
            }
        }
        LaunchedEffect(panel.value, interaction.value) {
            val opened = panel.value ?: return@LaunchedEffect
            delay(10_000)
            if (panel.value == opened) panel.value = null
        }
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            AndroidView(
                factory = {
                    PlayerView(it).apply {
                        player = this@PlayerActivity.player
                        resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                        useController = false
                        setShowBuffering(PlayerView.SHOW_BUFFERING_NEVER)
                    }
                },
                update = { it.player = this@PlayerActivity.player },
                modifier = Modifier.fillMaxSize()
            )
            if (!pipMode.value) {
                when (ph) {
                    Phase.RESOLVING -> ResolvingScreen()
                    Phase.ERROR -> StatusScreen(true)
                    Phase.PLAYING -> PlayingLayer()
                }
                if (ph == Phase.PLAYING && tickerOn.value) {
                    ScoresTicker(Modifier.align(Alignment.BottomCenter))
                }
                if (ph == Phase.PLAYING && switching.value) {
                    ResolvingMini(Modifier.align(Alignment.BottomEnd).padding(28.dp))
                }
                if (ph == Phase.PLAYING) {
                    switchError.value?.let { msg ->
                        SwitchErrorBox(msg, Modifier.align(Alignment.BottomEnd).padding(28.dp))
                    }
                }
                if (ph == Phase.PLAYING && isLiveSession) {
                    BufferProbeBadge(
                        bufferStats.value,
                        Modifier.align(Alignment.TopEnd).padding(top = 18.dp, end = 22.dp)
                    )
                }
            }
        }
    }

    /** Small on-screen live buffer counter so a channel can be left running and checked by eye. */
    @Composable
    private fun BufferProbeBadge(stats: LiveBufferStats, modifier: Modifier = Modifier) {
        Row(
            modifier
                .clip(RoundedCornerShape(8.dp))
                .background(Color.Black.copy(alpha = 0.55f))
                .padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                Modifier.size(6.dp).clip(CircleShape)
                    .background(if (stats.totalBufferedMs > 0L) BX.Red else Color(0xFF4CAF50))
            )
            Spacer(Modifier.width(6.dp))
            Text(
                "Buffers ${stats.rebuffers} · ${LiveBufferStats.fmtSecs(stats.totalBufferedMs)}" +
                    (if (stats.aheadMs > 0L) " · ahead ${LiveBufferStats.fmtSecs(stats.aheadMs)}" else ""),
                color = Color.White,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold
            )
        }
    }

    @Composable
    private fun SwitchErrorBox(text: String, modifier: Modifier) {
        Column(
            modifier
                .width(260.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(Color.Black.copy(alpha = 0.90f))
                .border(1.dp, BX.Red.copy(alpha = 0.6f), RoundedCornerShape(12.dp))
                .padding(14.dp)
        ) {
            Text("Couldn't switch", color = BX.Red, fontSize = 12.sp, fontWeight = FontWeight.Black)
            Spacer(Modifier.height(4.dp))
            Text(text, color = BX.Ink2, fontSize = 12.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
        }
    }

    @Composable
    private fun ResolvingMini(modifier: Modifier) {
        Column(
            modifier
                .width(190.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(Color.Black.copy(alpha = 0.86f))
                .padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            RedSpinner(40.dp)
            Spacer(Modifier.height(10.dp))
            Text("Loading next…", color = BX.Ink2, fontSize = 13.sp, fontWeight = FontWeight.Medium)
        }
    }

    /** Kickoff clock for scheduled ticker rows ("15:00"), from ESPN's ISO start time. */
    private fun kickoff(iso: String?): String? {
        if (iso.isNullOrBlank()) return null
        return runCatching {
            java.time.OffsetDateTime.parse(iso)
                .atZoneSameInstant(java.time.ZoneId.systemDefault())
                .format(java.time.format.DateTimeFormatter.ofPattern("HH:mm"))
        }.getOrNull()
    }

    @Composable
    private fun ScoresTicker(modifier: Modifier) {
        var list by remember { mutableStateOf<List<SportsApi.Match>>(emptyList()) }
        LaunchedEffect(Unit) {
            val all = withContext(Dispatchers.IO) {
                runCatching { SportsApi.fetchMatches() }.getOrDefault(emptyList())
            }
            // Live matches first; when nothing is in play, show the finished ones so the strip is never empty.
            val live = all.filter { it.state == "LIVE" }
            val finished = all.filter { it.state == "FINAL" }
            val next = all.filter { it.state == "SCHEDULED" }
            // Live first, then results, then today's fixtures — so the strip always has something and
            // keeps the ESPN rows (with their league badges) instead of dropping to the logo-less feed.
            list = live.ifEmpty { finished }.ifEmpty { next }
        }
        // Two copies of the list give a seamless wrap: when the first copy has scrolled past, we jump back
        // exactly one copy and the same matches continue under the eye without a visible reset.
        val loop = remember(list) { if (list.isEmpty()) emptyList() else list + list }
        val state = rememberLazyListState()
        LaunchedEffect(loop) {
            if (loop.isEmpty()) return@LaunchedEffect
            while (true) {
                withFrameNanos { }
                state.scrollBy(3.2f)
                if (state.firstVisibleItemIndex >= list.size) {
                    state.scrollToItem(state.firstVisibleItemIndex - list.size, state.firstVisibleItemScrollOffset)
                }
            }
        }
        Box(
            modifier
                .fillMaxWidth()
                .height(40.dp)
                .background(Color.Black.copy(alpha = 0.72f))
        ) {
            if (list.isEmpty()) {
                Text("Live scores — none right now", color = BX.Ink2, fontSize = 12.sp,
                    modifier = Modifier.align(Alignment.CenterStart).padding(horizontal = 16.dp))
            } else {
                LazyRow(
                    state = state,
                    userScrollEnabled = false,
                    modifier = Modifier.fillMaxHeight(),
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(28.dp)
                ) {
                    items(loop.size) { i ->
                        val m = loop[i]
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (!m.leagueLogo.isNullOrBlank()) {
                                coil.compose.AsyncImage(
                                    model = m.leagueLogo,
                                    contentDescription = null,
                                    modifier = Modifier.size(20.dp),
                                    contentScale = ContentScale.Fit
                                )
                            } else {
                                // Leagues ESPN has no badge for (Kenya, Nigeria, NBA...): a tidy monogram keeps
                                // every row anchored by a league mark instead of starting straight at the text.
                                Box(
                                    Modifier
                                        .size(20.dp)
                                        .clip(CircleShape)
                                        .background(BX.Red.copy(alpha = 0.85f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        m.league.take(2).uppercase(),
                                        color = Color.White,
                                        fontSize = 8.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                            Spacer(Modifier.width(6.dp))
                            Text(m.league, color = BX.Red, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            Spacer(Modifier.width(8.dp))
                            val label = when (m.state) {
                                "SCHEDULED" -> "${m.home} v ${m.away}" + (kickoff(m.startTime)?.let { "  $it" } ?: "")
                                else -> "${m.home} ${m.homeScore}-${m.awayScore} ${m.away}"
                            }
                            Text(label, color = BX.Ink, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun ResolvingScreen() {
        var p by remember { mutableStateOf(0f) }
        LaunchedEffect(Unit) {
            // Ease the percentage toward 99% while sources resolve.
            while (true) { p = p + (0.99f - p) * 0.03f; delay(120) }
        }
        val t = rememberInfiniteTransition(label = "resolveSpin")
        val angle by t.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(tween(1500, easing = LinearEasing), RepeatMode.Restart),
            label = "resolveAngle"
        )
        Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
            Box(contentAlignment = Alignment.Center) {
                Canvas(Modifier.size(150.dp)) {
                    val maxW = 12.dp.toPx()
                    val minW = 1.2.dp.toPx()
                    val radius = (size.minDimension - maxW) / 2f
                    val cx = size.width / 2f
                    val cy = size.height / 2f
                    val topLeft = Offset(cx - radius, cy - radius)
                    val arcSize = Size(radius * 2f, radius * 2f)
                    val sweep = 165f
                    val segments = 56

                    // Soft glow behind the arc.
                    for (i in 0 until segments) {
                        val f = 1f - i / (segments - 1f)          // thick -> thin
                        val w = (minW + (maxW - minW) * f) * 2.1f
                        val a0 = angle + sweep * (i / segments.toFloat())
                        val seg = sweep / segments + 0.8f
                        drawArc(
                            color = BX.Red.copy(alpha = 0.07f),
                            startAngle = a0, sweepAngle = seg, useCenter = false,
                            topLeft = topLeft, size = arcSize,
                            style = Stroke(width = w, cap = StrokeCap.Butt)
                        )
                    }
                    // Crisp tapered arc: thick at the leading end, tapering to a point.
                    for (i in 0 until segments) {
                        val f = 1f - i / (segments - 1f)
                        val w = minW + (maxW - minW) * f
                        val a0 = angle + sweep * (i / segments.toFloat())
                        val seg = sweep / segments + 0.8f
                        drawArc(
                            color = BX.Red,
                            startAngle = a0, sweepAngle = seg, useCenter = false,
                            topLeft = topLeft, size = arcSize,
                            style = Stroke(width = w, cap = StrokeCap.Butt)
                        )
                    }
                }
                Text("${(p * 100).toInt()}%", color = Color(0xFFF2F2F2), fontSize = 15.sp, fontWeight = FontWeight.Medium)
            }
        }
    }

    @Composable
    private fun StatusScreen(isError: Boolean) {
        val retry = remember { FocusRequester() }
        LaunchedEffect(isError) { if (isError) runCatching { retry.requestFocus() } }
        Box(
            Modifier.fillMaxSize().background(Color.Black).padding(horizontal = 80.dp),
            contentAlignment = Alignment.Center
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    "BIZFLIX", color = BX.Red, fontSize = 22.sp, fontWeight = FontWeight.Black
                )
                Spacer(Modifier.height(28.dp))
                if (!isError) {
                    RedSpinner(64.dp)
                    Spacer(Modifier.height(24.dp))
                }
                Text(
                    titleText.value + if (episodeText.value.isNotEmpty()) "  ·  ${episodeText.value}" else "",
                    color = BX.Ink, fontSize = 30.sp, fontWeight = FontWeight.Bold,
                    maxLines = 2, overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(10.dp))
                if (isError) {
                    Text(errorText.value, color = BX.Ink2, fontSize = 18.sp)
                } else {
                    Text(status.value, color = BX.Ink2, fontSize = 18.sp)
                }
                if (isError) {
                    Spacer(Modifier.height(28.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        PillButton(
                            text = "Try again",
                            icon = Ic.Play,
                            modifier = Modifier.focusRequester(retry),
                            onClick = { start() }
                        )
                        if (isSeries) {
                            PillButton(text = "Skip episode", icon = Ic.Next, filled = false, onClick = { nextEpisode() })
                        }
                        PillButton(text = "Back", icon = Ic.Back, filled = false, onClick = { leavePlayer() })
                    }
                }
            }
        }
    }

    @Composable
    private fun RedSpinner(size: Dp) {
        val t = rememberInfiniteTransition(label = "spin")
        val angle by t.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(tween(900, easing = LinearEasing), RepeatMode.Restart),
            label = "angle"
        )
        Canvas(Modifier.size(size)) {
            val w = this.size.minDimension / 10f
            drawArc(
                color = BX.Red,
                startAngle = angle,
                sweepAngle = 270f,
                useCenter = false,
                style = Stroke(width = w, cap = StrokeCap.Round)
            )
        }
    }

    @Composable
    private fun PlayingLayer() {
        var position by remember { mutableStateOf(0L) }
        var duration by remember { mutableStateOf(0L) }
        var playing by remember { mutableStateOf(true) }
        var buffering by remember { mutableStateOf(false) }
        var ended by remember { mutableStateOf(false) }
        LaunchedEffect(Unit) {
            while (true) {
                val p = player
                if (p != null) {
                    position = p.currentPosition
                    duration = p.duration.let { if (it == C.TIME_UNSET) 0L else it }
                    playing = p.isPlaying
                    buffering = p.playbackState == Player.STATE_BUFFERING
                    ended = p.playbackState == Player.STATE_ENDED
                }
                delay(400)
            }
        }
        val visible by overlay
        val currentPanel by panel
        val touched by interaction
        val barFocused by seekBarFocused
        LaunchedEffect(touched, visible, currentPanel, playing, barFocused) {
            if (visible && currentPanel == null && playing && !barFocused) {
                delay(5_000)
                overlay.value = false
            }
        }

        Box(Modifier.fillMaxSize()) {
            if (buffering) {
                Box(Modifier.align(Alignment.Center)) { RedSpinner(56.dp) }
            }
            val live = duration <= 0L
            val replay = isReplaySession
            // Real timestamps from TheIntroDB — no guessed windows.
            val segs = skipSegments.value
            val recapSeg = if (!live && !replay) segs?.activeRecap(position) else null
            val introSeg = if (!live && !replay) segs?.activeIntro(position) else null
            val creditsSeg = if (!live && !replay) segs?.activeCredits(position) else null

            when {
                recapSeg != null -> SkipButton(
                    "Skip Recap",
                    Modifier.align(Alignment.BottomEnd).padding(end = 48.dp, bottom = 150.dp),
                    autoFocus = true
                ) { player?.seekTo(recapSeg.endMs) }
                introSeg != null -> SkipButton(
                    "Skip Intro",
                    Modifier.align(Alignment.BottomEnd).padding(end = 48.dp, bottom = 150.dp),
                    autoFocus = true
                ) { player?.seekTo(introSeg.endMs) }
            }

            val nearEnd = !isChannel247 && !live && (!replay || (replayHalfIndex.value >= replayHalves.value.size - 1)) &&
                duration > 180_000 && position > duration - 120_000
            if (nearEnd) {
                val remainingSec = ((duration - position) / 1000).coerceAtLeast(0)
                Row(
                    Modifier.align(Alignment.BottomEnd).padding(end = 40.dp, bottom = 104.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.Bottom
                ) {
                    if (creditsSeg != null) {
                        SkipButton("Skip Credits", Modifier.align(Alignment.Bottom), autoFocus = true) {
                            if (isSeries) nextEpisode() else player?.seekTo(duration)
                        }
                    }
                    UpNextCard(remainingSec)
                }
            }
            // Paused on a real frame: the Dossier. Playing: the usual controls bar.
            val paused = visible && !playing && !buffering && !ended && position > 0L
            if (paused) {
                Dossier(position, duration, live)
            } else {
                AnimatedVisibility(visible = visible, enter = fadeIn(tween(180)), exit = fadeOut(tween(280))) {
                    Controls(position, duration, playing)
                }
            }
            currentPanel?.let { SidePanel(it) }
        }
    }

    @Composable
    private fun SkipButton(label: String, modifier: Modifier, autoFocus: Boolean = false, onClick: () -> Unit) {
        var focused by remember { mutableStateOf(false) }
        val requester = remember { FocusRequester() }
        // Publish the live skip for dispatchKeyEvent. SideEffect runs after every successful commit,
        // so the action is always the newest one (a `DisposableEffect(label)` would keep the stale
        // segment and could be cleared by the outgoing button when Recap hands over to Intro).
        SideEffect { skipAction.value = onClick }
        DisposableEffect(Unit) {
            onDispose {
                skipAction.value = null
                skipHasFocus.value = false
            }
        }
        // Highlight on arrival. A skip offer is the one thing a viewer reaching for the remote wants to
        // press, so it claims focus as soon as it appears — and again whenever the controls close, so
        // closing them leaves you on the skip rather than on nothing.
        LaunchedEffect(autoFocus, overlay.value, panel.value) {
            if (autoFocus && !overlay.value && panel.value == null) {
                delay(60)
                if (skipAction.value != null) runCatching { requester.requestFocus() }
            }
        }
        Box(
            modifier
                .focusRequester(requester)
                .clip(RoundedCornerShape(8.dp))
                .background(Color.White)
                .border(if (focused) 3.dp else 0.dp, BX.Red, RoundedCornerShape(8.dp))
                .onFocusChanged {
                    focused = it.isFocused
                    skipHasFocus.value = it.isFocused
                }
                .clickable(onClick = onClick)
                .padding(horizontal = 20.dp, vertical = 12.dp)
        ) {
            Text(label, color = Color.Black, fontSize = 15.sp, fontWeight = FontWeight.Bold)
        }
    }

    @Composable
    private fun UpNextCard(remainingSec: Long) {
        if (isReplaySession) {
            val nf = nextReplayFixture() ?: return
            var rf by remember { mutableStateOf(false) }
            Box(
                Modifier
                    .width(360.dp).height(200.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(Brush.verticalGradient(listOf(Color(0xFF1B1D24), Color(0xFF101115))))
                    .border(
                        if (rf) 3.dp else 1.dp,
                        if (rf) Color.White else BX.Red.copy(alpha = 0.5f),
                        RoundedCornerShape(10.dp)
                    )
                    .onFocusChanged { rf = it.isFocused }
                    .clickable { playNextReplayMatch() }
            ) {
                Row(
                    Modifier.align(Alignment.Center).padding(bottom = 42.dp),
                    horizontalArrangement = Arrangement.spacedBy(18.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    ReplayCrest(nf.homeLogo)
                    Text("VS", color = BX.Red, fontSize = 12.sp, fontWeight = FontWeight.Black)
                    ReplayCrest(nf.awayLogo)
                }
                Box(
                    Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(96.dp)
                        .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.92f))))
                )
                Column(Modifier.align(Alignment.BottomStart).padding(14.dp)) {
                    Text("Next match in ${clockShort(remainingSec)}", color = BX.Red, fontSize = 12.sp, fontWeight = FontWeight.Black)
                    Text(nf.title, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Box(
                    Modifier.align(Alignment.TopEnd).padding(10.dp).size(34.dp).clip(RoundedCornerShape(17.dp))
                        .background(Color.Black.copy(alpha = 0.55f)),
                    contentAlignment = Alignment.Center
                ) { DrawIcon(Ic.Play, 18.dp, Color.White) }
            }
            return
        }
        val next = if (isSeries) episodeList.value?.firstOrNull { it.number > episode } else null
        val suggested = suggestion.value
        val showSeries = isSeries && next != null
        val showMovie = !isSeries && suggested != null
        if (!showSeries && !showMovie) return
        var focused by remember { mutableStateOf(false) }
        val image = if (showSeries) next?.stillPath?.let { app.bizflix.tv.tmdb.TmdbApi.image(it, "w300") }
                    else suggested?.posterPath?.let { app.bizflix.tv.tmdb.TmdbApi.image(it, "w342") }
        val kicker = if (showSeries) "Next episode in ${clockShort(remainingSec)}" else "Because you watched"
        val label = if (showSeries) (next?.name ?: "Next episode") else (suggested?.name ?: "")
        Box(
            Modifier
                .width(360.dp).height(200.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(BX.Panel)
                .border(if (focused) 3.dp else 0.dp, Color.White, RoundedCornerShape(10.dp))
                .onFocusChanged { focused = it.isFocused }
                .clickable {
                    if (showSeries) nextEpisode()
                    else suggested?.let { s ->
                        startActivity(
                            Intent(this@PlayerActivity, app.bizflix.tv.ui.details.DetailsActivity::class.java).apply {
                                app.bizflix.tv.ui.putTitle(this, s)
                            }
                        )
                    }
                }
        ) {
            if (image != null) {
                coil.compose.AsyncImage(model = image, contentDescription = label, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            }
            Box(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(96.dp)
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.92f))))
            )
            Column(Modifier.align(Alignment.BottomStart).padding(14.dp)) {
                Text(kicker, color = BX.Red, fontSize = 12.sp, fontWeight = FontWeight.Black)
                Text(label, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Box(
                Modifier.align(Alignment.TopEnd).padding(10.dp).size(34.dp).clip(RoundedCornerShape(17.dp))
                    .background(Color.Black.copy(alpha = 0.55f)),
                contentAlignment = Alignment.Center
            ) { DrawIcon(Ic.Play, 18.dp, Color.White) }
        }
    }

    @Composable
    private fun ReplayCrest(url: String?) {
        Box(
            Modifier.size(54.dp).clip(CircleShape).background(Color(0xFF1A1B20)),
            contentAlignment = Alignment.Center
        ) {
            if (!url.isNullOrBlank()) {
                coil.compose.AsyncImage(
                    model = url,
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize().padding(6.dp),
                    contentScale = ContentScale.Fit
                )
            }
        }
    }

    private fun clockShort(sec: Long): String {
        val s = sec.coerceAtLeast(0)
        return "%d:%02d".format(s / 60, s % 60)
    }

    /** Initials badge text for the Dossier's cast row. */
    private fun mono(name: String): String {
        val parts = name.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
        return when {
            parts.isEmpty() -> "?"
            parts.size == 1 -> parts[0].take(2).uppercase()
            else -> (parts[0].take(1) + parts[1].take(1)).uppercase()
        }
    }

    private fun runtimeLabel(ms: Long): String {
        val total = (ms / 60_000L).coerceAtLeast(0)
        val h = total / 60
        val m = total % 60
        return if (h > 0) String.format(Locale.US, "%d h %02d min", h, m)
        else String.format(Locale.US, "%d min", m)
    }

    /**
     * The paused screen: "Dossier". Left holds one idea (kicker, title, facts, synopsis, cast and a
     * progress line), right holds the still — the paused frame itself, wearing a film edge and a
     * diagonal PAUSED stamp. Live sessions use the same layout with a red window and a
     * "Back to live" action in place of the scrub buttons.
     */
    @Composable
    private fun Dossier(position: Long, duration: Long, live: Boolean) {
        val amber = Color(0xFFFFB547)
        val liveRed = Color(0xFFFF5C5C)
        val accent = if (live) liveRed else amber
        val first = remember { FocusRequester() }
        // Claim focus when the pause screen appears, and again when a side panel closes, so the
        // D-pad always has somewhere to be.
        LaunchedEffect(panel.value) {
            if (panel.value == null) {
                delay(60)
                runCatching { first.requestFocus() }
            }
        }
        DisposableEffect(Unit) { onDispose { seekBarFocused.value = false } }

        val behindMs = if (live) {
            val off = player?.currentLiveOffset ?: C.TIME_UNSET
            if (off == C.TIME_UNSET || off < 0L) 0L else off
        } else 0L
        val runtimeMs = when {
            duration > 0L -> duration
            dossierRuntimeMin.value > 0 -> dossierRuntimeMin.value * 60_000L
            else -> 0L
        }
        val frac = when {
            live -> 1f
            runtimeMs > 0L -> (position.toFloat() / runtimeMs.toFloat()).coerceIn(0f, 1f)
            else -> 0f
        }
        val episodeName = if (isSeries) {
            episodeList.value?.firstOrNull { it.number == episode }?.name
        } else null
        val facts = buildList {
            if (live) {
                add("24/7")
                add("Live")
                queryOverride?.substringBefore(':')?.replace('_', ' ')?.takeIf { it.isNotBlank() }?.let { add(it) }
            } else {
                if (isSeries) add("S$season:E$episode")
                if (year > 0) add(year.toString())
                if (runtimeMs > 0L) add(runtimeLabel(runtimeMs))
                if (dossierGenres.value.isNotBlank()) add(dossierGenres.value)
            }
        }.joinToString("  ·  ")
        val synopsis = if (live) {
            "Paused a moment behind the channel. Press play, or Back to live, to jump to the edge."
        } else {
            overview?.takeIf { it.isNotBlank() } ?: ""
        }
        val people = if (live) listOf(titleText.value) else dossierCast.value
        val credit = if (live) {
            "Live channel"
        } else {
            dossierDirector.value?.let { "Directed by $it" }
        }
        val caption = when {
            live -> (queryOverride?.substringBefore(':')?.replace('_', ' ') ?: "Live") + "  ·  Channel"
            isSeries && episodeName != null -> "S$season:E$episode  ·  $episodeName"
            else -> "Paused at ${fmt(position)}"
        }

        Box(Modifier.fillMaxSize()) {
            // Left scrim so the type always reads, fading out across the still.
            Box(
                Modifier.fillMaxSize().background(
                    Brush.horizontalGradient(
                        0f to Color(0xF20C0D11),
                        0.52f to Color(0xE60C0D11),
                        0.78f to Color(0x000C0D11)
                    )
                )
            )
            // Bottom scrim for the action row.
            Box(
                Modifier.fillMaxWidth().height(170.dp).align(Alignment.BottomStart).background(
                    Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.85f)))
                )
            )

            Column(
                Modifier.align(Alignment.TopStart)
                    .fillMaxHeight(0.76f)
                    .fillMaxWidth(0.52f)
                    .padding(start = 56.dp, top = 64.dp, end = 24.dp)
            ) {
                Text(
                    if (live) "LIVE  ·  PAUSED" else "PAUSED",
                    color = accent, fontSize = 13.sp, fontWeight = FontWeight.Bold, letterSpacing = 3.sp
                )
                Spacer(Modifier.height(12.dp))
                Text(
                    titleText.value.ifBlank { name },
                    color = BX.Ink, fontSize = 40.sp, fontWeight = FontWeight.Black,
                    lineHeight = 44.sp, maxLines = 2, overflow = TextOverflow.Ellipsis
                )
                if (facts.isNotBlank()) {
                    Spacer(Modifier.height(12.dp))
                    Text(
                        facts, color = BX.Muted, fontSize = 14.sp, letterSpacing = 1.sp,
                        maxLines = 1, overflow = TextOverflow.Ellipsis
                    )
                }
                if (synopsis.isNotBlank()) {
                    Spacer(Modifier.height(16.dp))
                    Text(
                        synopsis, color = Color(0xFFC9CCD3), fontSize = 15.sp, lineHeight = 22.sp,
                        maxLines = 3, overflow = TextOverflow.Ellipsis
                    )
                }
                if (people.isNotEmpty()) {
                    Spacer(Modifier.height(18.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        people.take(3).forEachIndexed { i, person ->
                            Box(
                                Modifier.size(38.dp).clip(CircleShape).background(Color(0xFF1A1E27))
                                    .then(
                                        if (i == 0) Modifier.border(1.dp, accent, CircleShape) else Modifier
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    mono(person),
                                    color = if (i == 0) accent else BX.Ink,
                                    fontSize = 13.sp, fontWeight = FontWeight.Bold
                                )
                            }
                        }
                        if (credit != null) {
                            Text(
                                credit, color = BX.Muted, fontSize = 14.sp,
                                maxLines = 1, overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
                Spacer(Modifier.weight(1f))
                Canvas(Modifier.fillMaxWidth().height(16.dp)) {
                    val cy = size.height / 2f
                    drawLine(Color(0x33F3F1EC), Offset(0f, cy), Offset(size.width, cy), strokeWidth = 3f)
                    val x = size.width * frac
                    if (x > 0f) drawLine(accent, Offset(0f, cy), Offset(x, cy), strokeWidth = 3f)
                    drawCircle(accent, radius = 6.5f, center = Offset(x.coerceIn(6.5f, size.width - 6.5f), cy))
                }
                Spacer(Modifier.height(8.dp))
                if (live) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Behind live", color = BX.Muted, fontSize = 14.sp)
                        Text(
                            if (behindMs > 0L) "−${fmt(behindMs)}" else "LIVE",
                            color = accent, fontSize = 14.sp, fontWeight = FontWeight.Bold
                        )
                    }
                } else {
                    Row {
                        Text(fmt(position), color = BX.Ink, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                        Text(
                            if (runtimeMs > 0L) "  /  ${fmt(runtimeMs)}" else "",
                            color = BX.Muted, fontSize = 15.sp
                        )
                    }
                }
            }

            // The still: the paused frame, framed with a film edge and stamped PAUSED.
            Box(
                Modifier.align(Alignment.TopEnd)
                    .fillMaxHeight(0.76f)
                    .fillMaxWidth(0.44f)
                    .padding(end = 48.dp, top = 64.dp)
            ) {
                FilmEdge(Modifier.align(Alignment.CenterStart))
                FilmEdge(Modifier.align(Alignment.CenterEnd))
                Box(
                    Modifier.align(Alignment.Center)
                        .graphicsLayer(rotationZ = -14f)
                        .background(Color(0x330C0D11), RoundedCornerShape(6.dp))
                        .border(2.dp, accent.copy(alpha = 0.92f), RoundedCornerShape(6.dp))
                        .padding(horizontal = 22.dp, vertical = 8.dp)
                ) {
                    Text(
                        "PAUSED", color = accent.copy(alpha = 0.95f), fontSize = 26.sp,
                        fontWeight = FontWeight.Black, letterSpacing = 4.sp
                    )
                }
                Text(
                    caption, color = BX.Ink, fontSize = 12.sp, letterSpacing = 1.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.align(Alignment.BottomStart).padding(start = 26.dp, bottom = 8.dp)
                )
            }

            Column(
                Modifier.align(Alignment.BottomStart).fillMaxWidth()
                    .padding(horizontal = 48.dp, vertical = 30.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    DossierPill(if (live) "Back to live" else "Resume", accent, Modifier.focusRequester(first)) {
                        if (live) {
                            player?.seekToDefaultPosition()
                            player?.play()
                        } else {
                            player?.play()
                        }
                    }
                    if (!live) {
                        CtrlButton(Ic.Back10, "-10s") { seekBy(-10_000) }
                        CtrlButton(Ic.Fwd10, "+10s") { seekBy(10_000) }
                    }
                    if (isSeries) {
                        CtrlButton(Ic.Next, "Next episode") { nextEpisode() }
                        CtrlButton(Ic.Episodes, "Episodes") { panel.value = Panel.EPISODES }
                    } else if (isReplaySession) {
                        val canNextHalf = replayHalfIndex.value in 0 until (replayHalves.value.size - 1)
                        CtrlButton(Ic.Next, if (canNextHalf) "Next half" else "Next match") {
                            if (canNextHalf) playReplayHalf(replayHalfIndex.value + 1) else playNextReplayMatch()
                        }
                        CtrlButton(Ic.Episodes, "Matches") { panel.value = Panel.REPLAY_MATCH }
                        CtrlButton(Ic.Play, "Halves") { panel.value = Panel.REPLAY_HALF }
                    } else if (tmdbId > 0) {
                        CtrlButton(Ic.Episodes, "Recommended") { panel.value = Panel.RECOMMENDED }
                    }
                    Spacer(Modifier.weight(1f))
                    if (videoHeight.value > 0) Text("${videoHeight.value}p", color = BX.Muted, fontSize = 14.sp)
                    if (isLiveSession) {
                        CtrlButton(Ic.Next, "Channels") { panel.value = Panel.LIVE_SWITCH }
                    }
                    CtrlButton(Ic.Info, if (tickerOn.value) "Scores on" else "Scores") {
                        tickerOn.value = !tickerOn.value
                        PlayerSession.tickerOverride = tickerOn.value
                    }
                    CtrlButton(Ic.Subs, "Audio & Subtitles") { panel.value = Panel.AUDIO_SUBS }
                    CtrlButton(Ic.Quality, "Quality") { panel.value = Panel.QUALITY }
                }
            }
        }
    }

    /** The punched film edge either side of the Dossier's still. */
    @Composable
    private fun FilmEdge(modifier: Modifier) {
        Canvas(modifier.fillMaxHeight().width(9.dp)) {
            val step = size.height / 11f
            val hole = step * 0.42f
            var y = step * 0.22f
            while (y < size.height) {
                drawRect(Color(0xD9000000), topLeft = Offset(0f, y), size = Size(size.width, hole))
                y += step
            }
        }
    }

    @Composable
    private fun DossierPill(label: String, accent: Color, modifier: Modifier = Modifier, onClick: () -> Unit) {
        var focused by remember { mutableStateOf(false) }
        Box(
            modifier
                .height(48.dp)
                .clip(RoundedCornerShape(24.dp))
                .background(if (focused) Color.White else accent)
                .onFocusChanged { focused = it.isFocused }
                .clickable(onClick = onClick)
                .padding(horizontal = 24.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                label,
                color = if (focused) Color.Black else Color(0xFF0C0D11),
                fontSize = 15.sp, fontWeight = FontWeight.Black
            )
        }
    }

    @Composable
    private fun Controls(position: Long, duration: Long, playing: Boolean) {
        val first = remember { FocusRequester() }
        LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
        DisposableEffect(Unit) { onDispose { seekBarFocused.value = false } }
        val live = duration <= 0L
        Box(Modifier.fillMaxSize()) {
            // top
            Box(
                Modifier.fillMaxWidth().height(130.dp).align(Alignment.TopStart)
                    .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.85f), Color.Transparent)))
            )
            Row(
                Modifier.align(Alignment.TopStart).padding(start = 48.dp, top = 28.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                DrawIcon(Ic.Back, 28.dp, BX.Ink)
                Spacer(Modifier.width(14.dp))
                Text(
                    titleText.value + if (episodeText.value.isNotEmpty()) "   ${episodeText.value}" else "",
                    color = BX.Ink, fontSize = 24.sp, fontWeight = FontWeight.Bold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis
                )
            }
            // bottom
            Box(
                Modifier.fillMaxWidth().height(260.dp).align(Alignment.BottomStart)
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.92f))))
            )
            Column(
                Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(horizontal = 48.dp, vertical = 32.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (live) {
                        Box(Modifier.background(BX.Red, RoundedCornerShape(4.dp)).padding(horizontal = 8.dp, vertical = 3.dp)) {
                            Text("LIVE", color = BX.Ink, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        }
                        Spacer(Modifier.weight(1f))
                    } else {
                        ProgressBar(position, duration, Modifier.weight(1f))
                        Spacer(Modifier.width(16.dp))
                        Text(fmt(duration - position), color = BX.Ink, fontSize = 16.sp, fontWeight = FontWeight.Medium)
                    }
                }
                Spacer(Modifier.height(14.dp))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    CtrlButton(if (playing) Ic.Pause else Ic.Play, if (playing) "Pause" else "Play", Modifier.focusRequester(first)) {
                        player?.let { if (it.isPlaying) it.pause() else it.play() }
                    }
                    if (!live) {
                        CtrlButton(Ic.Back10, "-10s") { seekBy(-10_000) }
                        CtrlButton(Ic.Fwd10, "+10s") { seekBy(10_000) }
                    }
                    if (isSeries) {
                        CtrlButton(Ic.Next, "Next episode") { nextEpisode() }
                        CtrlButton(Ic.Episodes, "Episodes") { panel.value = Panel.EPISODES }
                    } else if (isReplaySession) {
                        val canNextHalf = replayHalfIndex.value in 0 until (replayHalves.value.size - 1)
                        CtrlButton(Ic.Next, if (canNextHalf) "Next half" else "Next match") {
                            if (canNextHalf) playReplayHalf(replayHalfIndex.value + 1) else playNextReplayMatch()
                        }
                        CtrlButton(Ic.Episodes, "Matches") { panel.value = Panel.REPLAY_MATCH }
                        CtrlButton(Ic.Play, "Halves") { panel.value = Panel.REPLAY_HALF }
                    } else if (tmdbId > 0) {
                        // Movies: a real title, so offer what to watch next without leaving the player.
                        CtrlButton(Ic.Episodes, "Recommended") { panel.value = Panel.RECOMMENDED }
                    }
                    Spacer(Modifier.weight(1f))
                    if (videoHeight.value > 0) Text("${videoHeight.value}p", color = BX.Muted, fontSize = 14.sp)
                    if (isLiveSession) {
                        CtrlButton(Ic.Next, "Channels") { panel.value = Panel.LIVE_SWITCH }
                    }
                    // Scores strip: available in every player. This switch is session-scoped — it holds until
                    // the app is restarted, then the Settings toggle takes over again.
                    CtrlButton(Ic.Info, if (tickerOn.value) "Scores on" else "Scores") {
                        tickerOn.value = !tickerOn.value
                        PlayerSession.tickerOverride = tickerOn.value
                    }
                    CtrlButton(Ic.Subs, "Audio & Subtitles") { panel.value = Panel.AUDIO_SUBS }
                    CtrlButton(Ic.Quality, "Quality") { panel.value = Panel.QUALITY }
                }
            }
        }
    }

    @Composable
    private fun ProgressBar(position: Long, duration: Long, modifier: Modifier) {
        val frac = (position.toFloat() / duration.toFloat()).coerceIn(0f, 1f)
        var focused by remember { mutableStateOf(false) }
        // Focusable bar: with the controls open, D-pad LEFT/RIGHT on it scrubs without having to
        // step onto the -10s/+10s buttons. Holding the key accelerates the step.
        Box(
            modifier
                .height(44.dp)
                .onFocusChanged {
                    focused = it.isFocused
                    seekBarFocused.value = it.isFocused
                }
                .focusable()
                .onKeyEvent { ev ->
                    if (ev.type != KeyEventType.KeyDown) return@onKeyEvent false
                    when (ev.key) {
                        Key.DirectionLeft -> {
                            seekBy(-10_000); overlay.value = true; true
                        }
                        Key.DirectionRight -> {
                            seekBy(10_000); overlay.value = true; true
                        }
                        Key.DirectionCenter, Key.Enter -> {
                            player?.let { if (it.isPlaying) it.pause() else it.play() }
                            overlay.value = true; true
                        }
                        else -> false
                    }
                }
                .clip(RoundedCornerShape(10.dp))
                .background(if (focused) Color.White.copy(alpha = 0.10f) else Color.Transparent)
                .border(
                    width = if (focused) 2.dp else 0.dp,
                    color = if (focused) BX.Ink else Color.Transparent,
                    shape = RoundedCornerShape(10.dp)
                )
                .padding(horizontal = 10.dp),
            contentAlignment = Alignment.CenterStart
        ) {
            val barHeight = if (focused) 8.dp else 5.dp
            Box(Modifier.fillMaxWidth().height(barHeight).background(Color.White.copy(alpha = 0.3f), RoundedCornerShape(4.dp)))
            Box(Modifier.fillMaxWidth(frac).height(barHeight).background(BX.Red, RoundedCornerShape(4.dp)))
            Row(Modifier.fillMaxWidth()) {
                Spacer(Modifier.weight(frac.coerceAtLeast(0.0001f)))
                Box(
                    Modifier
                        .size(if (focused) 22.dp else 16.dp)
                        .background(BX.Red, CircleShape)
                        .border(if (focused) 2.dp else 0.dp, BX.Ink, CircleShape)
                )
                Spacer(Modifier.weight((1f - frac).coerceAtLeast(0.0001f)))
            }
        }
    }

    @Composable
    private fun CtrlButton(icon: Ic, label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
        var focused by remember { mutableStateOf(false) }
        Row(
            modifier
                .height(48.dp)
                .background(if (focused) BX.Ink else Color.White.copy(alpha = 0.14f), RoundedCornerShape(24.dp))
                .onFocusChanged { focused = it.isFocused }
                .clickable(onClick = onClick)
                .padding(horizontal = 18.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            DrawIcon(icon, 22.dp, if (focused) BX.Black else BX.Ink)
            if (focused) {
                Spacer(Modifier.width(8.dp))
                Text(label, color = BX.Black, fontSize = 15.sp, fontWeight = FontWeight.Bold)
            }
        }
    }

    @Composable
    private fun SidePanel(kind: Panel) {
        val first = remember { FocusRequester() }
        LaunchedEffect(kind) { runCatching { first.requestFocus() } }
        val compact = kind == Panel.QUALITY || kind == Panel.AUDIO_SUBS
        val shape = RoundedCornerShape(if (compact) 14.dp else 0.dp)
        Box(Modifier.fillMaxSize()) {
            Column(
                Modifier
                    .align(if (compact) Alignment.BottomEnd else Alignment.CenterEnd)
                    .then(
                        if (compact) Modifier.padding(end = 40.dp, bottom = 118.dp).width(420.dp).heightIn(max = 460.dp)
                        else Modifier.fillMaxHeight().width(380.dp)
                    )
                    .clip(shape)
                    .background(Color.Black.copy(alpha = 0.96f), shape)
                    .padding(horizontal = if (compact) 24.dp else 28.dp, vertical = if (compact) 20.dp else 40.dp)
            ) {
                when (kind) {
                    Panel.EPISODES -> {
                        val eps = episodeList.value ?: emptyList()
                        Text("Episodes", color = BX.Ink, fontSize = 26.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(12.dp))
                        if (eps.isEmpty()) {
                            Text("No episode list for this series.", color = BX.Muted, fontSize = 14.sp)
                        } else {
                            LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                items(eps) { ep ->
                                    val selected = ep.number == episode
                                    val mod = if (ep === eps.first()) Modifier.focusRequester(first) else Modifier
                                    var focused by remember { mutableStateOf(false) }
                                    Column(
                                        mod
                                            .fillMaxWidth()
                                            .heightIn(min = 52.dp)
                                            .background(
                                                if (focused) Color.White.copy(alpha = 0.14f)
                                                else if (selected) BX.PanelHi else Color.Transparent,
                                                RoundedCornerShape(8.dp)
                                            )
                                            .border(
                                                width = if (focused) 3.dp else 0.dp,
                                                color = Color.White,
                                                shape = RoundedCornerShape(8.dp)
                                            )
                                            .onFocusChanged { focused = it.isFocused }
                                            .clickable { chooseEpisode(ep); panel.value = null }
                                            .padding(horizontal = 14.dp, vertical = 8.dp),
                                        verticalArrangement = Arrangement.Center
                                    ) {
                                        Text(
                                            "${if (selected) "▶ " else ""}${ep.number}. ${ep.name}",
                                            color = if (selected) BX.Red else BX.Ink,
                                            fontSize = 16.sp,
                                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        if (!ep.overview.isNullOrBlank()) {
                                            Text(
                                                ep.overview,
                                                color = BX.Muted,
                                                fontSize = 13.sp,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                    Panel.RECOMMENDED -> {
                        Text("Recommended", color = BX.Ink, fontSize = 26.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(12.dp))
                        val list = recommended.value
                        // Opened before the background fetch finished (or after a title swap): fill in.
                        LaunchedEffect(tmdbId) {
                            if (list.isNotEmpty() || tmdbId <= 0) return@LaunchedEffect
                            recommendedLoading.value = true
                            recommended.value = withContext(Dispatchers.IO) {
                                runCatching { tmdbApi.similar(tmdbId, false) }.getOrDefault(emptyList())
                            }
                            recommendedLoading.value = false
                        }
                        when {
                            list.isEmpty() && recommendedLoading.value ->
                                Text("Finding titles like this…", color = BX.Muted, fontSize = 14.sp)
                            list.isEmpty() ->
                                Text("Nothing to recommend yet.", color = BX.Muted, fontSize = 14.sp)
                            else -> LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                items(list) { rec ->
                                    val mod = if (rec === list.first()) Modifier.focusRequester(first) else Modifier
                                    var focused by remember { mutableStateOf(false) }
                                    Row(
                                        mod
                                            .fillMaxWidth()
                                            .heightIn(min = 62.dp)
                                            .background(
                                                if (focused) Color.White.copy(alpha = 0.14f) else Color.Transparent,
                                                RoundedCornerShape(8.dp)
                                            )
                                            .border(
                                                width = if (focused) 3.dp else 0.dp,
                                                color = Color.White,
                                                shape = RoundedCornerShape(8.dp)
                                            )
                                            .onFocusChanged { focused = it.isFocused }
                                            .clickable { playRecommended(rec) }
                                            .padding(horizontal = 10.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        AsyncImage(
                                            model = rec.posterUrl,
                                            contentDescription = null,
                                            modifier = Modifier
                                                .width(40.dp)
                                                .height(58.dp)
                                                .clip(RoundedCornerShape(6.dp)),
                                            contentScale = ContentScale.Crop
                                        )
                                        Column(Modifier.weight(1f)) {
                                            Text(
                                                rec.name,
                                                color = BX.Ink,
                                                fontSize = 16.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            val meta = buildString {
                                                rec.year?.let { append(it).append("  ·  ") }
                                                (Library.matchScore(rec) ?: rec.matchPercent)?.let { append("$it% Match") }
                                            }
                                            if (meta.isNotEmpty()) {
                                                Text(meta, color = BX.Green, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    Panel.REPLAY_MATCH -> {
                        Text("Matches", color = BX.Ink, fontSize = 26.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(12.dp))
                        val fixtures = replayFixtures.value
                        LaunchedEffect(sportsGoSlug) {
                            val slug = sportsGoSlug ?: return@LaunchedEffect
                            if (replayFixtures.value.isNotEmpty()) return@LaunchedEffect
                            replayLoading.value = true
                            replayFixtures.value = withContext(Dispatchers.IO) {
                                runCatching { SportsGoApi.fetchFixtures(slug) }.getOrDefault(emptyList())
                            }
                            replayLoading.value = false
                        }
                        when {
                            replayLoading.value && fixtures.isEmpty() ->
                                Text("Loading matches…", color = BX.Muted, fontSize = 14.sp)
                            fixtures.isEmpty() ->
                                Text("No matches available.", color = BX.Muted, fontSize = 14.sp)
                            else -> LazyColumn(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                items(fixtures) { f ->
                                    val selected = f.url == sportsGoFixture.value
                                    val mod = if (f === fixtures.first()) Modifier.focusRequester(first) else Modifier
                                    OptionRow((if (selected) "▶ " else "") + f.title, selected, mod) {
                                        playReplayFixture(f, seamless = phase.value == Phase.PLAYING)
                                    }
                                }
                            }
                        }
                    }
                    Panel.REPLAY_HALF -> {
                        Text("Halves", color = BX.Ink, fontSize = 26.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(12.dp))
                        val halves = replayHalves.value
                        LaunchedEffect(sportsGoFixture.value) {
                            val url = sportsGoFixture.value ?: return@LaunchedEffect
                            replayLoading.value = true
                            replayHalves.value = withContext(Dispatchers.IO) {
                                runCatching { SportsGoApi.resolveHalves(url) }.getOrDefault(emptyList())
                            }
                            replayLoading.value = false
                        }
                        when {
                            replayLoading.value && halves.isEmpty() ->
                                Text("Preparing halves…", color = BX.Muted, fontSize = 14.sp)
                            halves.isEmpty() ->
                                Text("No halves found for this match.", color = BX.Muted, fontSize = 14.sp)
                            else -> LazyColumn(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                items(halves) { h ->
                                    val selected = name.endsWith("· ${h.label}")
                                    val mod = if (h === halves.first()) Modifier.focusRequester(first) else Modifier
                                    OptionRow(h.label, selected, mod) {
                                        playReplay(sportsGoFixture.value ?: "", name.substringBefore(" · "), h)
                                    }
                                }
                            }
                        }
                    }
                    Panel.QUALITY -> {
                        Text("Quality", color = BX.Ink, fontSize = 26.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(16.dp))
                        val opts = qualityOptions.value
                        LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            item {
                                OptionRow("Auto", qualityChoice.value == 0, Modifier.focusRequester(first)) {
                                    chooseQuality(0); panel.value = null
                                }
                            }
                            items(opts) { (label, h) ->
                                OptionRow(label, qualityChoice.value == h) { chooseQuality(h); panel.value = null }
                            }
                            if (opts.isEmpty()) {
                                item { Text("This stream offers a single quality.", color = BX.Muted, fontSize = 14.sp) }
                            }
                        }
                    }
                    Panel.AUDIO_SUBS -> {
                        val audio = audioTracks.value
                        val text = textTracks.value
                        Text("Audio & Subtitles", color = BX.Ink, fontSize = 26.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(16.dp))
                        LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            item { Text("Audio", color = BX.Muted, fontSize = 14.sp, fontWeight = FontWeight.Bold) }
                            if (audio.isEmpty()) {
                                item { Text("Default", color = BX.Ink2, fontSize = 16.sp) }
                            }
                            items(audio) { t ->
                                val mod = if (t === audio.first()) Modifier.focusRequester(first) else Modifier
                                OptionRow(t.label, t.selected, mod) { chooseAudio(t); panel.value = null }
                            }
                            item { Spacer(Modifier.height(10.dp)) }
                            item { Text("Subtitles", color = BX.Muted, fontSize = 14.sp, fontWeight = FontWeight.Bold) }
                            item {
                                val mod = if (audio.isEmpty()) Modifier.focusRequester(first) else Modifier
                                OptionRow("Off", !subsOn.value, mod) { chooseSubs(null); panel.value = null }
                            }
                            items(text) { t ->
                                OptionRow(t.label, subsOn.value && t.selected) { chooseSubs(t); panel.value = null }
                            }
                            if (text.isEmpty()) {
                                item { Text("No subtitles in this stream.", color = BX.Muted, fontSize = 14.sp) }
                            }
                        }
                    }
                    Panel.LIVE_SWITCH -> {
                        loadLiveSwitcherData()
                        val channels = liveChannels.value
                        val matches = liveMatches.value
                        val favourites = Library.favouriteChannels
                        Text("Switch", color = BX.Ink, fontSize = 26.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(12.dp))
                        // tabs
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            LiveTabChip("Channels", liveTab.value == LiveTab.CHANNELS, Modifier.focusRequester(first)) { liveTab.value = LiveTab.CHANNELS }
                            LiveTabChip("Live sports", liveTab.value == LiveTab.LIVE_SPORTS) { liveTab.value = LiveTab.LIVE_SPORTS }
                            LiveTabChip("Favourites", liveTab.value == LiveTab.FAVOURITES) { liveTab.value = LiveTab.FAVOURITES }
                        }
                        Spacer(Modifier.height(12.dp))
                        when (liveTab.value) {
                            LiveTab.CHANNELS -> {
                                if (channels.isEmpty()) {
                                    Text("Loading channels…", color = BX.Muted, fontSize = 14.sp)
                                } else {
                                    val openFolder = switchFolder.value
                                    if (openFolder == null) {
                                        val folders = channels
                                            .groupBy { it.first to (it.third.group ?: "") }
                                            .flatMap { (key, list) ->
                                                list.chunked(10).mapIndexed { page, chunk ->
                                                    SwitchFolder(key.first, key.second, page, chunk.first().second, chunk.size)
                                                }
                                            }
                                            // SKY SPORTS -> TNT SPORTS -> BEIN SPORTS -> the rest, stable so
                                            // the page order inside a folder is untouched.
                                            .sortedBy { ChannelFilter.groupRank(it.group) }
                                        LazyColumn(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                            items(folders, key = { it.key }) { folder ->
                                                LiveRow(
                                                    number = "${folder.count}",
                                                    name = "${folder.title}  ${folder.range}",
                                                    sub = "Folder",
                                                    selected = false,
                                                    onClick = { switchFolder.value = folder.key }
                                                )
                                            }
                                        }
                                    } else {
                                        val parts = openFolder.split('|')
                                        val provider = parts.getOrElse(0) { "" }
                                        val group = parts.getOrElse(1) { "" }
                                        val page = parts.getOrNull(2)?.toIntOrNull() ?: 0
                                        val list = channels
                                            .filter { it.first == provider && (it.third.group ?: "") == group }
                                            .drop(page * 10)
                                            .take(10)
                                        LazyColumn(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                            item(key = "back") {
                                                LiveRow(
                                                    number = "‹",
                                                    name = "All folders",
                                                    sub = provider.replace('_', ' '),
                                                    selected = false,
                                                    onClick = { switchFolder.value = null }
                                                )
                                            }
                                            items(list) { (p, i, ch) ->
                                                LiveRow(
                                                    number = "${i + 1}",
                                                    name = ch.name,
                                                    sub = ch.group ?: "",
                                                    selected = queryOverride == "$p:$i",
                                                    onClick = { zapTo(p, i, ch.name) }
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                            LiveTab.LIVE_SPORTS -> {
                                if (matches.isEmpty()) {
                                    Text("No live/upcoming matches right now.", color = BX.Muted, fontSize = 14.sp)
                                } else {
                                    LazyColumn(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        items(matches) { m ->
                                            LiveRow(
                                                number = if (m.isLive) "●" else "",
                                                name = "${m.home} vs ${m.away}",
                                                sub = "${m.league} • ${m.state}",
                                                selected = false,
                                                onClick = { playLiveMatch(m) }
                                            )
                                        }
                                    }
                                }
                            }
                            LiveTab.FAVOURITES -> {
                                if (favourites.isEmpty()) {
                                    Text("No favourites yet. Star a channel on the Live TV page.", color = BX.Muted, fontSize = 14.sp)
                                } else {
                                    LazyColumn(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        items(favourites) { f ->
                                            LiveRow(
                                                number = "★",
                                                name = f.name,
                                                sub = f.group ?: "",
                                                selected = queryOverride == "${f.provider}:${f.index}",
                                                onClick = { zapTo(f.provider, f.index, f.name) }
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun OptionRow(text: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
        var focused by remember { mutableStateOf(false) }
        Row(
            modifier
                .fillMaxWidth()
                .height(48.dp)
                .background(if (focused) BX.Ink else Color.Transparent, RoundedCornerShape(8.dp))
                .border(1.dp, if (focused) BX.Ink else Color.Transparent, RoundedCornerShape(8.dp))
                .onFocusChanged { focused = it.isFocused }
                .clickable(onClick = onClick)
                .padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(Modifier.size(24.dp), contentAlignment = Alignment.Center) {
                if (selected) DrawIcon(Ic.Check, 22.dp, if (focused) BX.Red else BX.Ink)
            }
            Spacer(Modifier.width(10.dp))
            Text(
                text,
                color = if (focused) BX.Black else BX.Ink,
                fontSize = 18.sp,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }

    @Composable
    private fun LiveTabChip(label: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
        var focused by remember { mutableStateOf(false) }
        Box(
            modifier
                .clip(RoundedCornerShape(16.dp))
                .background(if (selected || focused) Color.White else Color(0xFF1F1F1F), RoundedCornerShape(16.dp))
                .onFocusChanged { focused = it.isFocused }
                .clickable(onClick = onClick)
                .padding(horizontal = 14.dp, vertical = 7.dp)
        ) {
            Text(
                label,
                color = if (selected || focused) Color.Black else BX.Ink2,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold
            )
        }
    }

    @Composable
    private fun LiveRow(number: String, name: String, sub: String, selected: Boolean, onClick: () -> Unit) {
        var focused by remember { mutableStateOf(false) }
        Row(
            Modifier
                .fillMaxWidth()
                .height(52.dp)
                .background(if (selected) BX.PanelHi else if (focused) Color(0xFF2B2B2B) else Color.Transparent, RoundedCornerShape(8.dp))
                .border(2.dp, if (focused) Color.White else Color.Transparent, RoundedCornerShape(8.dp))
                .onFocusChanged { focused = it.isFocused }
                .clickable(onClick = onClick)
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                number,
                color = if (number == "●" || number == "★") BX.Red else BX.Muted,
                fontSize = 13.sp,
                fontWeight = FontWeight.Black,
                modifier = Modifier.width(28.dp)
            )
            Column(Modifier.weight(1f)) {
                Text(name, color = BX.Ink, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (sub.isNotBlank()) Text(sub, color = BX.Muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }

    private fun fmt(ms: Long): String {
        val s = (ms / 1000).coerceAtLeast(0)
        val h = s / 3600
        val m = (s % 3600) / 60
        val sec = s % 60
        return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, sec)
        else String.format(Locale.US, "%d:%02d", m, sec)
    }

    companion object {
        /** Source that most recently played in this app session (any title). */
        private var lastSessionSource: String? = null
        /** Sent by Bizzfy TV's launcher when Home is pressed over a playing video: shrink into PiP first. */
        const val ACTION_ENTER_PIP = "app.bizflix.tv.ENTER_PIP"
        /** Sent by the launcher's mirrored PiP card on return: continue playing from this position. */
        const val ACTION_SET_POSITION = "app.bizflix.tv.SET_POSITION"
        private const val ATTEMPT_TIMEOUT_MS = 10_000L
    /** Live HLS needs far longer: at ~10 Mbps the 12 s live buffer alone takes ~12 s to fill. */
    private const val LIVE_ATTEMPT_TIMEOUT_MS = 30_000L
        /** Replay MP4s are big; give them longer before deciding, then a grace period. */
        private const val REPLAY_ATTEMPT_TIMEOUT_MS = 20_000L
        private const val REPLAY_GRACE_MS = 15_000L
        private const val PROBE_BUDGET_MS = 5_000L
        private const val SNIFF_TIMEOUT_MS = 12_000L
        private const val SNIFF_BUDGET_MS = 20_000L
        /** Sports Web Stream pages load a full third-party player (ads, bundles), so give them longer. */
        private const val EMBED_SNIFF_TIMEOUT_MS = 22_000L
        private const val RESOLVE_TIMEOUT_MS = 12_000L
        private const val EMBED_CACHE_TTL_MS = 45 * 60_000L
    }
}

/**
 * Per-session player switches. They hold for as long as the app process lives (so the switch in one player
 * carries to the next), and vanish on restart — then the persisted Settings values take over again.
 */
object PlayerSession {
    @Volatile var tickerOverride: Boolean? = null
}
