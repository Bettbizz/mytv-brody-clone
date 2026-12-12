package app.bizflix.tv.ui.live

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import app.bizflix.tv.sources.SportsGoApi
import app.bizflix.tv.ui.theme.BX
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * A virtual 24/7 channel that plays SportsGo replays back-to-back:
 *  - "recent"  → recent matches (second half, the closest thing to a highlights reel)
 *  - "classic" → older matches
 *  - "full"    → both halves of recent matches
 */
class MarathonActivity : ComponentActivity() {

    private var exo: ExoPlayer? = null
    private val mainHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private val nowPlaying = mutableStateOf("")
    private val currentHalf = mutableStateOf("")
    private val errorText = mutableStateOf("")

    private val fixtures = mutableListOf<SportsGoApi.Fixture>()
    private var fixtureIndex = 0
    private val queue = ArrayDeque<SportsGoApi.Half>()
    private var resolving = false
    private var mode = "recent"

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        mode = intent.getStringExtra("mode") ?: "recent"
        val channelTitle = intent.getStringExtra("title") ?: run {
            when (mode) {
                "classic" -> "Classic Matches 24/7"
                "full" -> "Full-Match Replays 24/7"
                else -> "Recent Matches 24/7"
            }
        }

        val headers = mapOf(
            "User-Agent" to SportsGoApi.UA,
            "Referer" to SportsGoApi.PLAY_REFERER
        )
        val ds = DefaultHttpDataSource.Factory().setDefaultRequestProperties(headers)
        val exoPlayer = app.bizflix.tv.ui.player.PlaybackTuning.builder(this)
            .setMediaSourceFactory(DefaultMediaSourceFactory(ds))
            .build()
        exo = exoPlayer
        exoPlayer.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_ENDED) playNext()
            }
            override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                errorText.value = "Skipping a match that wouldn't play…"
                mainHandler.postDelayed({ playNext() }, 1_500)
            }
        })

        setContent {
            BackHandler { finish() }
            MaterialTheme { MarathonScreen(exoPlayer, channelTitle, nowPlaying, currentHalf, errorText) }
        }

        lifecycleScope.launch {
            loadFixtures()
            playNext()
        }
    }

    private suspend fun loadFixtures() {
        val leagues = if (mode == "classic") {
            SportsGoApi.leagues.filterIndexed { i, _ -> i in 1..8 }
        } else {
            SportsGoApi.leagues.take(8)
        }
        val pages = if (mode == "classic") listOf(3, 4) else listOf(1)
        val all = mutableListOf<SportsGoApi.Fixture>()
        for (lg in leagues) {
            for (p in pages) {
                runCatching { SportsGoApi.fetchFixtures(lg.slug, p) }.getOrDefault(emptyList()).forEach { f ->
                    if (all.none { it.url == f.url }) all += f
                }
            }
        }
        fixtures.clear()
        fixtures += all
        if (fixtures.isEmpty()) errorText.value = "No replays available right now."
    }

    private fun playNext() {
        if (resolving) return
        val half = queue.removeFirstOrNull()
        if (half != null) {
            val p = exo ?: return
            errorText.value = ""
            currentHalf.value = half.label
            val item = MediaItem.Builder().setUri(half.mp4).setMimeType("video/mp4").build()
            p.stop()
            p.clearMediaItems()
            p.setMediaItem(item)
            p.prepare()
            p.playWhenReady = true
            return
        }
        if (fixtures.isEmpty()) return
        resolving = true
        lifecycleScope.launch {
            var attempts = 0
            while (attempts < fixtures.size && queue.isEmpty()) {
                val f = fixtures[fixtureIndex % fixtures.size]
                fixtureIndex++
                attempts++
                val halves = withContext(Dispatchers.IO) { SportsGoApi.resolveHalves(f.url) }
                if (halves.isNotEmpty()) {
                    nowPlaying.value = f.title
                    val picks = if (mode == "full") halves else listOf(halves.last())
                    queue.addAll(picks)
                }
            }
            resolving = false
            if (queue.isEmpty()) {
                errorText.value = "No replay links found. Retrying…"
                delay(4_000)
                playNext()
            } else {
                playNext()
            }
        }
    }

    override fun onDestroy() {
        exo?.release()
        exo = null
        super.onDestroy()
    }
}

@Composable
private fun MarathonScreen(
    player: ExoPlayer,
    channelTitle: String,
    nowPlaying: State<String>,
    currentHalf: State<String>,
    errorText: State<String>
) {
    val np by nowPlaying
    val half by currentHalf
    val err by errorText
    Box(Modifier.fillMaxSize().background(Color.Black)) {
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
        Box(
            Modifier.align(Alignment.TopStart).fillMaxWidth().height(120.dp)
                .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.8f), Color.Transparent)))
        )
        Row(Modifier.align(Alignment.TopStart).padding(28.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.clip(RoundedCornerShape(6.dp)).background(BX.Red).padding(horizontal = 9.dp, vertical = 3.dp)) {
                Text("24/7", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Black)
            }
            Spacer(Modifier.width(10.dp))
            Text(channelTitle, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
        }
        Column(Modifier.align(Alignment.BottomStart).padding(28.dp)) {
            Text(np, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            if (half.isNotBlank()) Text("Now: $half", color = BX.Red, fontSize = 13.sp, fontWeight = FontWeight.Bold)
            if (err.isNotBlank()) Text(err, color = Color(0xFFE0A0A0), fontSize = 12.sp)
            Text("Press Back to exit", color = Color(0xFFB9B9B9), fontSize = 12.sp)
        }
    }
}
