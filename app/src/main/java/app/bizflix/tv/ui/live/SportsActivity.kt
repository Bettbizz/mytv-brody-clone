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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.bizflix.tv.sources.SportsApi
import app.bizflix.tv.sources.SportsApi.Headline
import app.bizflix.tv.sources.SportsApi.Match
import app.bizflix.tv.ui.MainActivity
import app.bizflix.tv.ui.theme.BX
import app.bizflix.tv.ui.theme.DrawIcon
import app.bizflix.tv.ui.theme.Ic
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Live TV hub modes. */
enum class LiveMode { CHANNELS, SPORTS_BOARD, LIVE_SPORTS }

/**
 * Sports Board: latest scores/news headlines.
 * Live Sports: live + upcoming matches across the major leagues.
 */
class SportsActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val mode = runCatching {
            LiveMode.valueOf(intent.getStringExtra("mode") ?: "SPORTS_BOARD")
        }.getOrDefault(LiveMode.SPORTS_BOARD)

        val headlines = mutableStateOf<List<Headline>?>(null)
        val matches = mutableStateOf<List<Match>?>(null)

        setContent {
            BackHandler {
                if (isTaskRoot) startActivity(Intent(this, MainActivity::class.java))
                finish()
            }
            MaterialTheme {
                LaunchedEffect(mode) {
                    when (mode) {
                        LiveMode.SPORTS_BOARD -> if (headlines.value == null)
                            headlines.value = withContext(Dispatchers.IO) {
                                runCatching { SportsApi.fetchHeadlines() }.getOrDefault(emptyList())
                            }
                        LiveMode.LIVE_SPORTS -> if (matches.value == null)
                            matches.value = withContext(Dispatchers.IO) {
                                runCatching { SportsApi.fetchMatches() }.getOrDefault(emptyList())
                            }
                        LiveMode.CHANNELS -> Unit
                    }
                }
                when (mode) {
                    LiveMode.SPORTS_BOARD -> SportsBoardScreen(headlines.value, onBack = { finish() })
                    LiveMode.LIVE_SPORTS -> LiveSportsScreen(matches.value, onBack = { finish() })
                    LiveMode.CHANNELS -> Unit
                }
            }
        }
    }
}

@Composable
private fun SportsBoardScreen(headlines: List<Headline>?, onBack: () -> Unit) {
    Column(Modifier.fillMaxSize().background(BX.Bg).padding(48.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            DrawIcon(Ic.Back, 26.dp, BX.Ink)
            Spacer(Modifier.width(14.dp))
            Text("Sports Board", color = BX.Ink, fontSize = 30.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            Text("Back", color = BX.Muted, fontSize = 16.sp, modifier = Modifier.clickable(onClick = onBack))
        }
        Spacer(Modifier.height(22.dp))
        when {
            headlines == null -> Text("Loading sports news…", color = BX.Muted, fontSize = 16.sp)
            headlines.isEmpty() -> Text("No sports news right now.", color = BX.Muted, fontSize = 16.sp)
            else -> LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(headlines) { h ->
                    HeadlineRow(h)
                }
            }
        }
    }
}

@Composable
private fun HeadlineRow(h: Headline) {
    var focused by remember { mutableStateOf(false) }
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(if (focused) BX.PanelHi else BX.Panel)
            .onFocusChanged { focused = it.isFocused }
            .clickable(onClick = { })
            .padding(horizontal = 16.dp, vertical = 12.dp)
    ) {
        Text(h.title, color = BX.Ink, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(6.dp))
        Row {
            Text(h.source, color = BX.Red, fontSize = 13.sp, fontWeight = FontWeight.Bold)
            h.published?.let {
                Spacer(Modifier.width(10.dp))
                Text(it, color = BX.Muted, fontSize = 13.sp)
            }
        }
    }
}

@Composable
private fun LiveSportsScreen(matches: List<Match>?, onBack: () -> Unit) {
    Column(Modifier.fillMaxSize().background(BX.Bg).padding(48.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            DrawIcon(Ic.Back, 26.dp, BX.Ink)
            Spacer(Modifier.width(14.dp))
            Text("Live Sports", color = BX.Ink, fontSize = 30.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            Text("Back", color = BX.Muted, fontSize = 16.sp, modifier = Modifier.clickable(onClick = onBack))
        }
        Spacer(Modifier.height(22.dp))
        when {
            matches == null -> Text("Loading matches…", color = BX.Muted, fontSize = 16.sp)
            matches.isEmpty() -> Text("No live or upcoming matches found right now.", color = BX.Muted, fontSize = 16.sp)
            else -> LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(matches, key = { "${it.home}|${it.away}|${it.startTime}" }) { m ->
                    MatchRow(m)
                }
            }
        }
    }
}

@Composable
private fun MatchRow(m: Match) {
    var focused by remember { mutableStateOf(false) }
    val requester = remember { FocusRequester() }
    Row(
        Modifier
            .fillMaxWidth()
            .height(64.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(if (focused) BX.PanelHi else BX.Panel)
            .focusRequester(requester)
            .onFocusChanged { focused = it.isFocused }
            .padding(horizontal = 18.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .width(64.dp)
                .background(
                    when (m.state) {
                        "LIVE" -> BX.Red
                        "SCHEDULED" -> BX.PanelHi
                        else -> BX.Muted
                    },
                    RoundedCornerShape(6.dp)
                )
                .padding(horizontal = 6.dp, vertical = 4.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                when (m.state) {
                    "LIVE" -> "LIVE"
                    "SCHEDULED" -> m.clock ?: "UP"
                    else -> "FT"
                },
                color = BX.Ink,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold
            )
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(
                "${m.home}  vs  ${m.away}",
                color = BX.Ink,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                "${m.league}  •  ${m.state}${m.clock?.let { "  •  $it" } ?: ""}",
                color = BX.Muted,
                fontSize = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (m.homeScore != null && m.awayScore != null) {
            Text(
                "${m.homeScore} - ${m.awayScore}",
                color = if (m.isLive) BX.Green else BX.Ink2,
                fontSize = 22.sp,
                fontWeight = FontWeight.Black
            )
        }
    }
}
