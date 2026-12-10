package app.bizflix.tv.ui

import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.bizflix.tv.R
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import app.bizflix.tv.data.Library
import app.bizflix.tv.sources.LiveTvRepository
import app.bizflix.tv.tmdb.Title
import app.bizflix.tv.tmdb.TmdbApi
import app.bizflix.tv.ui.browse.Actions
import app.bizflix.tv.ui.browse.Hero
import app.bizflix.tv.ui.browse.ImmersiveBrowseScreen
import app.bizflix.tv.ui.browse.RowSpec
import app.bizflix.tv.ui.browse.Tile
import app.bizflix.tv.ui.browse.TileKind
import app.bizflix.tv.ui.browse.toTile
import app.bizflix.tv.ui.player.PlayerActivity
import app.bizflix.tv.ui.theme.BX
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** New Bizflix home screen: immersive billboard + rows. */
class MainActivity : ComponentActivity() {

    private val tmdb = TmdbApi()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Init on-device library and the bundled Live TV playlists.
        Library.init(this)
        LiveTvRepository.init(this)

        // Check for updates once the UI has settled.
        Handler(Looper.getMainLooper()).postDelayed({
            runCatching { UpdateChecker.checkForUpdates(this) }
        }, 4000)

        val actions = Actions(
            openDetails = { title -> playTitle(title, 1, 1) },
            play = { title, season, episode -> playTitle(title, season, episode) },
            playLive = { provider, index, name -> playLive(provider, index, name) }
        )

        setContent {
            MaterialTheme {
                var splashDone by remember { mutableStateOf(false) }
                Box(Modifier.fillMaxSize().background(BX.Black)) {
                    // Home loads underneath the splash so it is ready when the logo fades.
                    BizflixHome(
                        tmdb = tmdb,
                        actions = actions,
                        onExit = { finish() }
                    )
                    if (!splashDone) BizflixSplash { splashDone = true }
                }
            }
        }
    }

    private fun playTitle(title: Title, season: Int, episode: Int) {
        startActivity(
            Intent(this, PlayerActivity::class.java).apply {
                putExtra("tmdb_id", title.id)
                putExtra("name", title.name)
                putExtra("is_series", title.isTv)
                putExtra("season", season)
                putExtra("episode", episode)
            }
        )
    }

    private fun playLive(provider: String, index: Int, name: String) {
        startActivity(
            Intent(this, PlayerActivity::class.java).apply {
                putExtra("tmdb_id", -1)
                putExtra("name", name)
                putExtra("is_series", false)
                putExtra("queryOverride", "$provider:$index")
            }
        )
    }
}

@Composable
private fun BizflixHome(tmdb: TmdbApi, actions: Actions, onExit: () -> Unit) {
    var rows by remember { mutableStateOf<List<RowSpec>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }

    LaunchedEffect(Unit) {
        // Phase 1: movies/series rows so the home screen appears immediately.
        val base = withContext(Dispatchers.IO) {
            runCatching { buildMovieRows(tmdb, actions) }
                .onFailure { Log.e("Bizflix", "Failed to build movie rows", it) }
                .getOrDefault(emptyList())
        }
        rows = base
        if (base.isNotEmpty()) loading = false

        // Phase 2: Live TV rows arrive provider by provider, appended as they parse.
        val accumulated = base.toMutableList()
        withContext(Dispatchers.IO) {
            val providers = runCatching { LiveTvRepository.getProviders() }.getOrDefault(emptyList())
            for (provider in providers) {
                val row = runCatching { buildLiveRow(provider, actions) }.getOrNull() ?: continue
                if (row.tiles.isEmpty()) continue
                accumulated += row
                val snapshot = accumulated.toList()
                withContext(Dispatchers.Main) {
                    rows = snapshot
                    loading = false
                }
            }
        }
        withContext(Dispatchers.Main) { loading = false }
    }

    if (loading) {
        Box(Modifier.fillMaxSize().background(BX.Bg), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(color = BX.Red)
        }
    } else {
        ImmersiveBrowseScreen(rows = rows, actions = actions, onExit = onExit)
    }
}

private fun buildMovieRows(tmdb: TmdbApi, actions: Actions): List<RowSpec> {
    val rows = mutableListOf<RowSpec>()

    val resume = Library.continueWatching.map { saved ->
        saved.toTitle().toTile(
            kind = TileKind.LANDSCAPE,
            actions = actions,
            season = saved.season,
            episode = saved.episode,
            playOnClick = true
        )
    }
    if (resume.isNotEmpty()) rows += RowSpec("continue", "Continue Watching", resume)

    val mine = Library.myList.map { saved ->
        saved.toTitle().toTile(
            kind = TileKind.POSTER,
            actions = actions,
            season = saved.season,
            episode = saved.episode,
            playOnClick = true
        )
    }
    if (mine.isNotEmpty()) rows += RowSpec("mylist", "My List", mine)

    val trending = tmdb.trending()
    if (trending.isNotEmpty()) {
        rows += RowSpec(
            "trending",
            "Trending Now",
            trending.map { title -> title.toTile(TileKind.LANDSCAPE, actions, playOnClick = true) }
        )
    }

    val topRated = tmdb.topRated()
    if (topRated.isNotEmpty()) {
        rows += RowSpec(
            "toprated",
            "Top Rated",
            topRated.map { title -> title.toTile(TileKind.POSTER, actions) }
        )
    }

    val popular = tmdb.popularMovies()
    if (popular.isNotEmpty()) {
        rows += RowSpec(
            "popular",
            "Popular Movies",
            popular.map { title -> title.toTile(TileKind.POSTER, actions) }
        )
    }

    return rows
}

private fun buildLiveRow(provider: String, actions: Actions): RowSpec? {
    val channels = runCatching { LiveTvRepository.getChannels(provider) }.getOrDefault(emptyList())
    if (channels.isEmpty()) return null

    val tiles = channels.mapIndexed { index, channel ->
        val key = "live_${provider}_$index"
        val logo = channel.logo?.takeIf { it.isNotBlank() }
        Tile(
            key = key,
            kind = TileKind.CHANNEL,
            imageUrl = logo,
            title = channel.name,
            hero = Hero(
                key = key,
                title = channel.name,
                overview = "Live TV • ${channel.group ?: provider}",
                meta = listOfNotNull(channel.group, "Live"),
                artUrl = logo,
                badge = "LIVE",
                onPlay = { actions.playLive(provider, index, channel.name) }
            ),
            onClick = { actions.playLive(provider, index, channel.name) }
        )
    }
    return RowSpec("live_$provider", provider, tiles)
}


/**
 * Launch animation: the red "b" punches in from small with a glow, the wordmark spreads out
 * under it, then the whole thing fades to reveal the home screen.
 */
@Composable
private fun BizflixSplash(onDone: () -> Unit) {
    val logoScale = remember { Animatable(0.55f) }
    val logoAlpha = remember { Animatable(0f) }
    val wordAlpha = remember { Animatable(0f) }
    val wordSpread = remember { Animatable(0f) }
    val overall = remember { Animatable(1f) }

    LaunchedEffect(Unit) {
        coroutineScope {
            launch { logoAlpha.animateTo(1f, tween(450)) }
            launch { logoScale.animateTo(1f, tween(900, easing = FastOutSlowInEasing)) }
            launch {
                kotlinx.coroutines.delay(550)
                wordAlpha.animateTo(1f, tween(500))
            }
            launch {
                kotlinx.coroutines.delay(550)
                wordSpread.animateTo(1f, tween(900, easing = FastOutSlowInEasing))
            }
        }
        kotlinx.coroutines.delay(500)
        overall.animateTo(0f, tween(450))
        onDone()
    }

    Box(
        Modifier.fillMaxSize().background(BX.Black).alpha(overall.value),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Image(
                painter = painterResource(R.drawable.bizflix_b),
                contentDescription = null,
                modifier = Modifier
                    .size(220.dp)
                    .graphicsLayer {
                        scaleX = logoScale.value
                        scaleY = logoScale.value
                        alpha = logoAlpha.value
                    }
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = "BIZFLIX",
                color = BX.Red,
                fontSize = 30.sp,
                fontWeight = FontWeight.Black,
                style = TextStyle(letterSpacing = (2f + 14f * wordSpread.value).sp),
                modifier = Modifier.alpha(wordAlpha.value)
            )
        }
    }
}
