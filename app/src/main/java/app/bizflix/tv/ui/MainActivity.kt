package app.bizflix.tv.ui

import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.height
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Alignment.Companion.CenterVertically
import androidx.compose.ui.Alignment.Companion.TopStart
import androidx.compose.ui.Alignment.Companion.BottomCenter
import androidx.compose.ui.Alignment.Companion.Center
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.bizflix.tv.data.Library
import app.bizflix.tv.data.Library.Saved
import app.bizflix.tv.tmdb.TmdbApi
import app.bizflix.tv.ui.browse.Actions
import app.bizflix.tv.ui.browse.ImmersiveBrowseScreen
import app.bizflix.tv.ui.browse.RowSpec
import app.bizflix.tv.ui.browse.TileKind
import app.bizflix.tv.ui.player.PlayerActivity
import app.bizflix.tv.ui.theme.BX
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.collections.buildList
import kotlin.collections.buildMap

/** New Bizflix home screen with immersive billboard + rows. */
class MainActivity : ComponentActivity() {

    private val tmdb = TmdbApi()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Init library (SharedPreferences) first
        Library.init(this)

        // Check for updates after a short delay to let UI load first
        Handler(Looper.getMainLooper()).postDelayed({
            app.bizflix.tv.ui.UpdateChecker.checkForUpdates(this)
        }, 3000)

        setContent {
            MaterialTheme {
                BizflixHomeScreen(onExit = { finish() })
            }
        }
    }
}

@Composable
fun BizflixHomeScreen(onExit: () -> Unit) {
    val rows by remember { mutableStateOf<List<RowSpec>>(emptyList()) }
    val isLoading by remember { mutableStateOf(true) }

    // Actions passed to the browse screen
    val actions = remember {
        Actions(
            openDetails = { title ->
                // Could open a details screen here; for now just play
                val intent = Intent(this@MainActivity, PlayerActivity::class.java).apply {
                    putExtra("tmdb_id", title.id)
                    putExtra("name", title.name)
                    putExtra("is_series", title.isTv)
                    putExtra("season", 1)
                    putExtra("episode", 1)
                }
                startActivity(intent)
            },
            play = { title, season, episode ->
                val intent = Intent(this@MainActivity, PlayerActivity::class.java).apply {
                    putExtra("tmdb_id", title.id)
                    putExtra("name", title.name)
                    putExtra("is_series", title.isTv)
                    putExtra("season", season)
                    putExtra("episode", episode)
                }
                startActivity(intent)
            },
            playLive = { provider, index, name ->
                val intent = Intent(this@MainActivity, PlayerActivity::class.java).apply {
                    putExtra("tmdb_id", -1)
                    putExtra("name", name)
                    putExtra("is_series", false)
                    putExtra("queryOverride", "$provider:$index")
                }
                startActivity(intent)
            }
        )
    }

    // Load TMDB data on first composition
    LaunchedEffect(Unit) {
        loadData()
    }

    fun loadData() {
        isLoading = true
        kotlinx.coroutines.CoroutineScope(Dispatchers.IO).launch {
            val trending = tmdb.trending()
            val topRated = tmdb.topRated()
            val popular = tmdb.popularMovies()
            val liveTv = loadLiveTvRows()

            val newRows = buildList<RowSpec> {
                // Continue Watching (from Library)
                val continue = Library.continueWatching.map { saved ->
                    saved.toTitle().toTile(
                        kind = app.bizflix.tv.ui.browse.TileKind.LANDSCAPE,
                        actions = actions,
                        progress = 0f
                    )
                }
                if (continue.isNotEmpty()) {
                    add(RowSpec("continue", "Continue Watching", continue))
                }

                // My List
                val myList = Library.myList.map { saved ->
                    saved.toTitle().toTile(
                        kind = app.bizflix.tv.ui.browse.TileKind.POSTER,
                        actions = actions
                    )
                }
                if (myList.isNotEmpty()) {
                    add(RowSpec("mylist", "My List", myList))
                }

                // Trending Now
                add(RowSpec("trending", "Trending Now",
                    trending.mapIndexed { i, t -> t.toTile(app.bizflix.tv.ui.browse.TileKind.LANDSCAPE, actions, rank = i + 1) }
                ))

                // Top Rated
                add(RowSpec("toprated", "Top Rated",
                    topRated.mapIndexed { i, t -> t.toTile(app.bizflix.tv.ui.browse.TileKind.POSTER, actions, rank = i + 1) }
                ))

                // Popular Movies
                add(RowSpec("popular", "Popular Movies",
                    popular.mapIndexed { i, t -> t.toTile(app.bizflix.tv.ui.browse.TileKind.POSTER, actions, rank = i + 1) }
                ))

                // Live TV rows
                addAll(liveTv)
            }

            kotlinx.coroutines.withContext(Dispatchers.Main) {
                rows = newRows
                isLoading = false
            }
        }
    }

    fun loadLiveTvRows(): List<RowSpec> {
        val liveRows = mutableListOf<RowSpec>()
        try {
            val providers = app.bizflix.tv.sources.LiveTvRepository.getProviders()
            for (provider in providers) {
                val channels = app.bizflix.tv.sources.LiveTvRepository.getChannels(provider)
                if (channels.isNotEmpty()) {
                    val tiles = channels.mapIndexed { i, ch ->
                        app.bizflix.tv.ui.browse.Tile(
                            key = "live_${provider}_$i",
                            kind = app.bizflix.tv.ui.browse.TileKind.CHANNEL,
                            imageUrl = ch.logo,
                            title = ch.name,
                            hero = app.bizflix.tv.ui.browse.Hero(
                                key = "live_${provider}_$i",
                                title = ch.name,
                                overview = "Live: ${ch.group ?: provider}",
                                backdropUrl = ch.logo,
                                onPlay = { actions.playLive(provider, i, ch.name) }
                            ),
                            onClick = { actions.playLive(provider, i, ch.name) }
                        )
                    }
                    liveRows.add(RowSpec("live_$provider", provider, tiles))
                }
            }
        } catch (e: Exception) {
            android.util.Log.e("Bizflix", "Failed to load live TV", e)
        }
        return liveRows
    }

    if (isLoading) {
        Box(
            Modifier.fillMaxSize().background(app.bizflix.tv.ui.theme.BX.Bg),
            contentAlignment = androidx.compose.ui.Alignment.Center
        ) {
            androidx.compose.material3.CircularProgressIndicator(color = app.bizflix.tv.ui.theme.BX.Red)
        }
    } else {
        ImmersiveBrowseScreen(
            rows = rows,
            actions = actions,
            onExit = onExit
        )
    }
}