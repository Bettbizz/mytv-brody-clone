package app.bizzflix.tv.ui

import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.tv.material3.*
import coil.compose.AsyncImage
import app.bizzflix.tv.sources.LiveTvRepository
import app.bizzflix.tv.tmdb.Title
import app.bizzflix.tv.tmdb.TmdbApi
import app.bizzflix.tv.ui.player.PlayerActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Home screen: rows of TMDB titles. Selecting a tile opens the resolve chain
 *  in PlayerActivity, which shows a source picker then plays. */
class MainActivity : ComponentActivity() {

    private val tmdb = TmdbApi()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        LiveTvRepository.init(this)
        // Deep link support: mytv://open?type=movie&id=550  (Brody's TV has none; mine does)
        
        // Check for updates after a short delay to let UI load first
        Handler(Looper.getMainLooper()).postDelayed({
            UpdateChecker.checkForUpdates(this)
        }, 3000)
        
        setContent {
            MaterialTheme {
                var rows by remember { mutableStateOf<List<Pair<String, List<Title>>>>(emptyList()) }
                var error by remember { mutableStateOf<String?>(null) }
                LaunchedEffect(Unit) {
                    val result = withContext(Dispatchers.IO) {
                        runCatching {
                            listOf(
                                "Trending" to tmdb.trending(),
                                "Top Rated" to tmdb.topRated(),
                                "Popular" to tmdb.popularMovies()
                            )
                        }
                    }
                    rows = result.getOrDefault(emptyList())
                    error = result.exceptionOrNull()?.message
                }
                Column(Modifier.fillMaxSize().padding(24.dp)) {
                    Text("MyTV", style = MaterialTheme.typography.headlineMedium)
                    error?.let { Text("Could not load TMDB: $it") }
                    rows.forEach { (name, titles) ->
                        Text(name, style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.padding(top = 16.dp, bottom = 8.dp))
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            items(titles) { t ->
                                Card(onClick = {
                                    startActivity(Intent(this@MainActivity, PlayerActivity::class.java).apply {
                                        putExtra("tmdb_id", t.id)
                                        putExtra("name", t.name)
                                        putExtra("is_series", t.mediaType == "tv")
                                        putExtra("season", 1)
                                        putExtra("episode", 1)
                                    })
                                }) {
                                    Column(Modifier.width(160.dp)) {
                                        AsyncImage(model = t.posterUrl, contentDescription = t.name,
                                            modifier = Modifier.height(240.dp))
                                        Text(t.name + (t.year?.let { " ($it)" } ?: ""), maxLines = 2)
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
