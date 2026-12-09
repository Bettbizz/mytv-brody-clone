package app.bizflix.tv.ui.player

import android.os.Bundle
import android.util.Log
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.Spacer
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.IconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Card
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.foundation.clickable
import androidx.compose.ui.Alignment.Companion.CenterVertically
import androidx.compose.ui.Alignment.Companion.TopStart
import androidx.compose.ui.Alignment.Companion.BottomCenter
import androidx.compose.ui.Alignment.Companion.Center
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import app.bizflix.tv.resolve.DirectResolver
import app.bizflix.tv.sources.LiveTvRepository
import app.bizflix.tv.sniff.SnifferWebView
import app.bizflix.tv.sources.SourceRegistry
import app.bizflix.tv.sources.StreamUrl
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Watch screen: resolve the title through every configured source, in order.
 *
 *  1. Direct sources (Vidly) return a playlist URL. Each candidate is tried in turn; a
 *     playback error or a timeout moves on to the next one.
 *  2. Embed sources return a player page; the hidden WebView runs the page's own player and
 *     reports the playlist it requests.
 *
 * Every candidate is awaited until ExoPlayer reaches STATE_READY, so a broken host does not
 * strand the user on a black screen.
 */
class PlayerActivity : ComponentActivity() {

    private val TAG = "MyTVPlayer"

    private var player: ExoPlayer? = null
    private val httpFactory = DefaultHttpDataSource.Factory()
        .setAllowCrossProtocolRedirects(true)
        .setConnectTimeoutMs(15_000)
        .setReadTimeoutMs(20_000)
    private val sniffer = SnifferWebView(this)

    /** Written by the player listener and resolver coroutine, read by Compose. */
    private val status = mutableStateOf("")

    /** Completed with true on STATE_READY, false on a playback error. */
    private var attempt: CompletableDeferred<Boolean>? = null

    // Episode picker state
    private var showEpisodePicker = mutableStateOf(false)
    private var selectedSeason = mutableStateOf(1)
    private var selectedEpisode = mutableStateOf(1)
    private var availableSeasons = mutableStateOf<List<Int>>(listOf(1))
    private var episodesPerSeason = mutableStateOf<Map<Int, List<Int>>>(mapOf(1 to listOf(1)))

    // Quality selector state
    private var showQualityMenu = mutableStateOf(false)
    private var availableQualities = mutableStateOf<List<String>>(listOf("Auto"))
    private var selectedQuality = mutableStateOf("Auto")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val tmdbId = intent.getIntExtra("tmdb_id", -1)
        val name = intent.getStringExtra("name") ?: "Title"
        val isSeries = intent.getBooleanExtra("is_series", false)
        val season = intent.getIntExtra("season", 1)
        val episode = intent.getIntExtra("episode", 1)
        val onlySource = intent.getStringExtra("source")
        // Try both possible key names
        val queryOverride = intent.getStringExtra("queryOverride") ?: intent.getStringExtra("query_override") ?: intent.getStringExtra("q")
        // Log all extras
        val extras = intent.extras
        if (extras != null) {
            val keys = extras.keySet().joinToString(", ")
            Log.i(TAG, "onCreate extras keys: $keys")
            for (key in extras.keySet()) {
                val value = extras.get(key)
                Log.i(TAG, "  extra[$key] = $value (${value?.javaClass?.simpleName})")
            }
        } else {
            Log.i(TAG, "onCreate: no extras")
        }
        Log.i(TAG, "onCreate: tmdbId=$tmdbId, name=$name, isSeries=$isSeries, season=$season, episode=$episode, onlySource=$onlySource, queryOverride=$queryOverride")

        player = ExoPlayer.Builder(this)
            .setMediaSourceFactory(DefaultMediaSourceFactory(httpFactory))
            .build()
        player?.trackSelectionParameters = TrackSelectionParameters.Builder()
            .setPreferredAudioLanguage("en")
            .build()
        player?.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_READY) {
                    attempt?.complete(true)
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                Log.w(TAG, "playback error ${error.errorCodeName}", error)
                status.value = "Playback error: ${error.errorCodeName}"
                attempt?.complete(false)
            }
        })

        setContent {
            MaterialTheme {
                val message by status
                val showEpPicker by showEpisodePicker
                val showQualMenu by showQualityMenu
                val selSeason by selectedSeason
                val selEpisode by selectedEpisode
                val seasons by availableSeasons
                val epsBySeason by episodesPerSeason
                val qualities by availableQualities
                val selQuality by selectedQuality

                Column(Modifier.fillMaxSize().background(Color.Black)) {
                    // Video area with custom controls overlay
                    Box(Modifier.weight(1f)) {
                        AndroidView(factory = {
                            PlayerView(it).apply {
                                player = this@PlayerActivity.player
                                resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                                useController = true
                                setShowBuffering(PlayerView.SHOW_BUFFERING_ALWAYS)
                            }
                        }, modifier = Modifier.fillMaxSize())

                        // Episode picker overlay
                        if (showEpPicker) {
                            EpisodePickerDialog(
                                seasons = seasons,
                                episodesBySeason = epsBySeason,
                                selectedSeason = selSeason,
                                selectedEpisode = selEpisode,
                                onSeasonChange = { selectedSeason.value = it },
                                onEpisodeChange = { selectedEpisode.value = it },
                                onConfirm = {
                                    showEpisodePicker.value = false
                                    // Re-resolve with new season/episode
                                },
                                onDismiss = { showEpisodePicker.value = false }
                            )
                        }

                        // Quality selector overlay
                        if (showQualMenu) {
                            QualitySelectorDialog(
                                qualities = qualities,
                                selectedQuality = selQuality,
                                onQualityChange = { q ->
                                    selectedQuality.value = q
                                    applyQualitySelection(q)
                                },
                                onDismiss = { showQualityMenu.value = false }
                            )
                        }
                    }

                    // Bottom control bar with episode/quality buttons
                    if (message.isNotEmpty()) {
                        Text(
                            message,
                            color = Color.White,
                            modifier = Modifier.padding(20.dp),
                            style = MaterialTheme.typography.titleMedium
                        )
                    }

                    // Control bar
                    PlayerControlBar(
                        isSeries = intent.getBooleanExtra("is_series", false),
                        onEpisodePickerClick = { showEpisodePicker.value = true },
                        onQualityClick = { showQualityMenu.value = true }
                    )
                }
            }
        }
    }

    private suspend fun resolveAndPlay(
        tmdbId: Int,
        name: String,
        isSeries: Boolean,
        season: Int,
        episode: Int,
        onlySource: String?,
        queryOverride: String?
    ) {
        LiveTvRepository.ensureInit(this)
        Log.i(TAG, "resolveAndPlay start: tmdbId=$tmdbId, isSeries=$isSeries, season=$season, episode=$episode, onlySource=$onlySource, queryOverride=$queryOverride")
        val sources = (if (isSeries) SourceRegistry.seriesSources else SourceRegistry.movieSources)
            .filter { onlySource == null || it.name.equals(onlySource, ignoreCase = true) }
        Log.i(TAG, "sources after filter: ${sources.map { it.name }}")

        status.value = "Finding sources for $name..."
        val resolved = withContext(Dispatchers.IO) {
            try {
                val results = mutableListOf<StreamUrl>()
                for (source in sources) {
                    Log.i(TAG, "Resolving with ${source.name}...")
                    val streams = runCatching {
                        withTimeoutOrNull(15_000) { source.resolve(tmdbId, isSeries, season, episode, queryOverride) }
                    }.getOrDefault(emptyList()) ?: emptyList()
                    Log.i(TAG, "${source.name} returned ${streams.size} streams")
                    streams.onEach { Log.i(TAG, "${source.name} -> ${it.url}") }
                    results.addAll(streams)
                }
                results
            } catch (e: Exception) {
                Log.e(TAG, "resolveAndPlay exception", e)
                status.value = "Resolution error: ${e.message}"
                emptyList()
            }
        }
        Log.i(TAG, "resolved ${resolved.size} streams")

        // 1. Direct / already-playable URLs, best first.
        val direct = resolved.filter { it.isDirect || DirectResolver.isDirectUrl(it.url) }
        for ((index, stream) in direct.withIndex()) {
            status.value = "Opening ${stream.sourceName} (${index + 1}/${direct.size})..."
            if (attemptPlay(stream, ATTEMPT_TIMEOUT_MS)) return
        }

        // 2. Sniff embed pages, one source at a time.
        val embeds = resolved.filter { !it.isDirect }
        if (embeds.isEmpty()) {
            status.value = "No playable stream found for $name"
            return
        }
        val deadline = System.currentTimeMillis() + 45_000
        for ((index, embed) in embeds.withIndex()) {
            val remaining = deadline - System.currentTimeMillis()
            if (remaining <= 1_000) break
            status.value = "Trying ${embed.sourceName} (${index + 1}/${embeds.size})...."
            val caught = sniff(embed, minOf(SNIFF_TIMEOUT_MS, remaining))
            if (caught != null) {
                status.value = "Opening ${caught.sourceName}..."
                if (attemptPlay(caught, ATTEMPT_TIMEOUT_MS)) return
            }
            sniffer.stop()
        }
        status.value = "No playable stream found for $name"
    }

    /**
     * Prepare [stream] and wait until it is actually playable. Returns true once the player
     * reaches STATE_READY; false on error or when the attempt times out.
     */
    private suspend fun attemptPlay(stream: StreamUrl, timeoutMs: Long): Boolean {
        val player = this.player ?: return false
        val waiter = CompletableDeferred<Boolean>()
        attempt = waiter

        val headers = buildMap {
            put("User-Agent", stream.userAgent ?: SnifferWebView.USER_AGENT)
            stream.referer?.let { put("Referer", it) }
            stream.origin?.let { put("Origin", it) }
            stream.cookie?.takeIf { it.isNotBlank() }?.let { put("Cookie", it) }
        }
        Log.i(TAG, "Setting headers for playback: $headers")
        httpFactory.setDefaultRequestProperties(headers)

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

        Log.i(TAG, "attempt ${stream.sourceName}: ${stream.url} (mime=$mime, referer=${stream.referer})")
        status.value = "Opening ${stream.sourceName}..."
        player.stop()
        player.clearMediaItems()
        player.setMediaItem(item)
        player.prepare()
        player.playWhenReady = true

        // The WebView only matters while sniffing; free it before real playback.
        if (sniffer.isAttached()) sniffer.stop()

        val ok = withTimeoutOrNull(timeoutMs) { waiter.await() } ?: false
        attempt = null
        if (ok) {
            status.value = "Playing via ${stream.sourceName}"
            return true
        }
        Log.w(TAG, "no playback from ${stream.sourceName}, trying next")
        return false
    }

    /** Load an embed page in the hidden WebView and wait for the first playlist request. */
    private suspend fun sniff(embed: StreamUrl, timeoutMs: Long): StreamUrl? {
        val first = CompletableDeferred<StreamUrl?>()
        sniffer.onFound { found ->
            if (!first.isCompleted) first.complete(found)
        }
        sniffer.attachTo(window.decorView as ViewGroup)
        sniffer.load(embed.url, wrapReferrer = embed.referer)
        return withTimeoutOrNull(timeoutMs) { first.await() }
    }

    override fun onDestroy() {
        super.onDestroy()
        sniffer.stop()
        player?.release()
        player = null
    }

    private fun applyQualitySelection(quality: String) {
        player?.let { player ->
            val trackSelector = player.trackSelector as? DefaultTrackSelector
            trackSelector?.let { selector ->
                val parameters = selector.buildUponParameters()
                when (quality) {
                    "Auto" -> selector.setParameters(parameters.setRendererDisabled(0, false))
                    "4K" -> selector.setParameters(parameters)
                    "1080p" -> selector.setParameters(parameters)
                    "720p" -> selector.setParameters(parameters)
                    "480p" -> selector.setParameters(parameters)
                }
            }
        }
    }

    // Episode Picker Dialog
    @Composable
    fun EpisodePickerDialog(
        seasons: List<Int>,
        episodesBySeason: Map<Int, List<Int>>,
        selectedSeason: Int,
        selectedEpisode: Int,
        onSeasonChange: (Int) -> Unit,
        onEpisodeChange: (Int) -> Unit,
        onConfirm: () -> Unit,
        onDismiss: () -> Unit
    ) {
        val episodes = episodesBySeason[selectedSeason] ?: listOf(1)

        Box(
            Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.7f))
                .clickable { onDismiss() }
        ) {
            Card(
                modifier = Modifier
                    .fillMaxWidth(0.8f)
                    .height(400.dp)
                    .align(Alignment.Center),
                shape = RoundedCornerShape(16.dp),
                colors = androidx.compose.material3.CardDefaults.cardColors(
                    containerColor = Color(0xFF181818)
                )
            ) {
                Column(Modifier.padding(24.dp)) {
                    Text("Select Episode", fontSize = 24.sp, fontWeight = FontWeight.Bold, color = Color.White)
                    Spacer(Modifier.height(16.dp))

                    // Season selector
                    Text("Season", fontSize = 16.sp, color = Color.White.copy(alpha = 0.7f))
                    Spacer(Modifier.height(8.dp))
                    androidx.compose.material3.DropdownMenu(
                        expanded = true,
                        onDismissRequest = {}
                    ) {
                        seasons.forEach { season ->
                            androidx.compose.material3.DropdownMenuItem(
                                text = { Text(text = "Season $season", color = Color.White) },
                                onClick = { onSeasonChange(season) }
                            )
                        }
                    }

                    Spacer(Modifier.height(16.dp))

                    // Episode selector
                    Text("Episode", fontSize = 16.sp, color = Color.White.copy(alpha = 0.7f))
                    Spacer(Modifier.height(8.dp))
                    androidx.compose.material3.DropdownMenu(
                        expanded = true,
                        onDismissRequest = {}
                    ) {
                        (episodesBySeason[selectedSeason] ?: listOf(1)).forEach { ep ->
                            androidx.compose.material3.DropdownMenuItem(
                                text = { Text(text = "Episode $ep", color = Color.White) },
                                onClick = { onEpisodeChange(ep) }
                            )
                        }
                    }

                    Spacer(Modifier.height(24.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End
                    ) {
                        Text(
                            text = "Cancel",
                            color = Color.White.copy(alpha = 0.7f),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onDismiss() }
                                .padding(16.dp)
                        )
                        Text(
                            text = "Play",
                            color = Color.Red,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onConfirm() }
                                .padding(16.dp)
                        )
                    }
                }
            }
        }
    }

    // Quality Selector Dialog
    @Composable
    fun QualitySelectorDialog(
        qualities: List<String>,
        selectedQuality: String,
        onQualityChange: (String) -> Unit,
        onDismiss: () -> Unit
    ) {
        Box(
            Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.7f))
                .clickable { onDismiss() }
        ) {
            Card(
                modifier = Modifier
                    .fillMaxWidth(0.5f)
                    .align(Alignment.Center),
                shape = RoundedCornerShape(16.dp),
                colors = androidx.compose.material3.CardDefaults.cardColors(
                    containerColor = Color(0xFF181818)
                )
            ) {
                Column(Modifier.padding(24.dp)) {
                    Text("Video Quality", fontSize = 24.sp, fontWeight = FontWeight.Bold, color = Color.White)
                    Spacer(Modifier.height(16.dp))

                    androidx.compose.material3.DropdownMenu(
                        expanded = true,
                        onDismissRequest = {}
                    ) {
                        listOf("Auto", "4K", "1080p", "720p", "480p").forEach { q ->
                            androidx.compose.material3.DropdownMenuItem(
                                text = { Text(text = q, color = Color.White) },
                                onClick = { onQualityChange(q) }
                            )
                        }
                    }

                    Spacer(Modifier.height(24.dp))

                    Text(
                        text = "Done",
                        color = Color.Red,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onDismiss() }
                            .padding(16.dp)
                    )
                }
            }
        }
    }

    // Player Control Bar
    @Composable
    fun PlayerControlBar(
        isSeries: Boolean,
        onEpisodePickerClick: () -> Unit,
        onQualityClick: () -> Unit
    ) {
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            colors = androidx.compose.material3.CardDefaults.cardColors(
                containerColor = Color(0xFF181818)
            ),
            shape = RoundedCornerShape(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(16.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (isSeries) {
                    IconButton(onClick = { showEpisodePicker.value = true }) {
                        Text("Episodes", color = Color.White)
                    }
                }
                IconButton(onClick = { showQualityMenu.value = true }) {
                    Text("Quality", color = Color.White)
                }
            }
        }
    }

    companion object {
        private const val ATTEMPT_TIMEOUT_MS = 20_000L
        private const val SNIFF_TIMEOUT_MS = 15_000L
    }
}