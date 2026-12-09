package app.bizzflix.tv.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.bizzflix.tv.channels.ClockScheduler
import app.bizzflix.tv.tmdb.TmdbApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** A 24/7 "channel" row: TMDB genre list + nominal runtimes + ClockScheduler.
 *  No server needed - everyone sees the same film at the same point. */
class ChannelsActivity : ComponentActivity() {
    private val tmdb = TmdbApi()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme {
                var text by remember { mutableStateOf("Loading channel...") }
                LaunchedEffect(Unit) {
                    text = withContext(Dispatchers.IO) {
                        val titles = tmdb.discoverByGenre(28) // Action
                        if (titles.isEmpty()) return@withContext "Channel empty"
                        val runtimes = titles.map { 120 } // nominal 2 h per title, like Brody's gx
                        val s = ClockScheduler.schedule(runtimes)
                        "Now: ${titles[s.nowIndex].name} " +
                            "(${ClockScheduler.progressPercent(s, runtimes[s.nowIndex])}% in) - " +
                            "Next: ${titles[s.nextIndex].name}"
                    }
                }
                Column(Modifier.padding(24.dp)) { Text(text) }
            }
        }
    }
}

