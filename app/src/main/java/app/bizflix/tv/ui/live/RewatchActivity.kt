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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.lifecycleScope
import app.bizflix.tv.sources.ReplayPrefetcher
import app.bizflix.tv.sources.SportsGoApi
import app.bizflix.tv.ui.player.PlayerActivity
import app.bizflix.tv.ui.theme.BX
import app.bizflix.tv.ui.theme.DrawIcon
import app.bizflix.tv.ui.theme.Ic
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Rewatch: historical football matches from SportsGo, with separate 1st/2nd half replays.
 */
class RewatchActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            BackHandler { finish() }
            MaterialTheme { RewatchScreen(onBack = { finish() }, onPlay = { fixture, slug -> play(fixture, slug) }) }
        }
    }

    private fun play(fixture: SportsGoApi.Fixture, leagueSlug: String) {
        startActivity(
            Intent(this, PlayerActivity::class.java).apply {
                putExtra("tmdb_id", -1)
                putExtra("name", fixture.title)
                putExtra("is_series", false)
                putExtra("sportsgo_slug", leagueSlug)
                putExtra("sportsgo_fixture", fixture.url)
            }
        )
    }
}

@Composable
private fun RewatchScreen(onBack: () -> Unit, onPlay: (SportsGoApi.Fixture, String) -> Unit) {
    var leagueIndex by remember { mutableStateOf(0) }
    var fixtures by remember { mutableStateOf<List<SportsGoApi.Fixture>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    val leagueFirst = remember { FocusRequester() }
    val league = SportsGoApi.leagues[leagueIndex]
    val ctx = LocalContext.current

    LaunchedEffect(leagueIndex) {
        loading = true
        fixtures = withContext(Dispatchers.IO) { SportsGoApi.fetchFixtures(league.slug) }
        loading = false
    }
    // Warm the first fixture's index while the viewer is still browsing.
    LaunchedEffect(fixtures) {
        fixtures.firstOrNull()?.let { ReplayPrefetcher.prefetch(ctx, it.url) }
    }
    LaunchedEffect(Unit) { delay(90); runCatching { leagueFirst.requestFocus() } }

    Box(Modifier.fillMaxSize().background(BX.Bg)) {
        Column(Modifier.fillMaxSize()) {
            // Header
            Row(Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(40.dp).clickable(onClick = onBack), contentAlignment = Alignment.Center) {
                    DrawIcon(Ic.Back, 24.dp, BX.Ink)
                }
                Spacer(Modifier.width(12.dp))
                Text("Rewatch", color = BX.Ink, fontSize = 28.sp, fontWeight = FontWeight.Black)
                Spacer(Modifier.width(14.dp))
                Text("Full-match replays · 1st & 2nd half", color = BX.Muted, fontSize = 14.sp)
            }

            Row(Modifier.weight(1f).fillMaxWidth().padding(start = 32.dp, end = 32.dp, bottom = 28.dp), horizontalArrangement = Arrangement.spacedBy(28.dp)) {
                // League rail
                LazyColumn(Modifier.width(250.dp).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(SportsGoApi.leagues) { lg ->
                        val i = SportsGoApi.leagues.indexOf(lg)
                        LeagueRow(
                            name = lg.name,
                            selected = i == leagueIndex,
                            modifier = if (i == 0) Modifier.focusRequester(leagueFirst) else Modifier
                        ) { leagueIndex = i }
                    }
                }

                // Fixtures grid
                Column(Modifier.weight(1f).fillMaxHeight()) {
                    Text(league.name, color = BX.Ink, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(12.dp))
                    Box(Modifier.weight(1f).fillMaxWidth()) {
                        when {
                            loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                RedSpinner()
                            }
                            fixtures.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                Text("No replays available right now.", color = BX.Muted, fontSize = 15.sp)
                            }
                            else -> LazyVerticalGrid(
                                columns = GridCells.Fixed(4),
                                modifier = Modifier.fillMaxSize(),
                                verticalArrangement = Arrangement.spacedBy(16.dp),
                                horizontalArrangement = Arrangement.spacedBy(16.dp)
                            ) {
                                items(fixtures, key = { it.url }) { f ->
                                    FixtureCard(
                                        f,
                                        onFocused = { ReplayPrefetcher.prefetch(ctx, f.url) }
                                    ) { onPlay(f, league.slug) }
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
private fun LeagueRow(name: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Box(
        modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
            .background(if (focused) BX.Ink else if (selected) BX.PanelHi else BX.Panel)
            .then(
                if (selected && !focused) Modifier.border(2.dp, BX.Red, RoundedCornerShape(10.dp))
                else Modifier
            )
            .onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 13.dp)
    ) {
        Text(name, color = if (focused) BX.Black else BX.Ink, fontSize = 15.sp, fontWeight = if (selected || focused) FontWeight.Bold else FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun FixtureCard(f: SportsGoApi.Fixture, onFocused: () -> Unit = {}, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Column(
        Modifier.graphicsLayer { scaleX = if (focused) 1.03f else 1f; scaleY = if (focused) 1.03f else 1f }
            .clip(RoundedCornerShape(12.dp))
            .background(if (focused) Brush.verticalGradient(listOf(Color(0xFF2A2C36), BX.Panel)) else Brush.verticalGradient(listOf(BX.Panel, BX.PanelHi)))
            .border(if (focused) 3.dp else 1.dp, if (focused) Color.White else Color(0xFF2A2C33), RoundedCornerShape(12.dp))
            .onFocusChanged { focused = it.isFocused; if (it.isFocused) onFocused() }
            .clickable(onClick = onClick)
            .padding(14.dp)
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
            TeamLogo(f.homeLogo)
            Box(
                Modifier.padding(horizontal = 10.dp).clip(RoundedCornerShape(6.dp)).background(BX.Red.copy(alpha = 0.15f))
                    .padding(horizontal = 8.dp, vertical = 3.dp)
            ) { Text("VS", color = BX.Red, fontSize = 10.sp, fontWeight = FontWeight.Black) }
            TeamLogo(f.awayLogo)
        }
        Spacer(Modifier.height(12.dp))
        Text(f.title, color = BX.Ink, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(4.dp))
        Text(f.date ?: "Replay", color = BX.Muted, fontSize = 12.sp)
    }
}

@Composable
private fun TeamLogo(url: String?) {
    Box(Modifier.size(46.dp).clip(CircleShape).background(Color(0xFF1A1B20)), contentAlignment = Alignment.Center) {
        if (!url.isNullOrBlank()) {
            coil.compose.AsyncImage(model = url, contentDescription = null, modifier = Modifier.fillMaxSize().padding(4.dp), contentScale = ContentScale.Fit)
        }
    }
}

@Composable
private fun HalfButton(label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Box(
        modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
            .background(if (focused) BX.Ink else BX.PanelHi)
            .border(if (focused) 0.dp else 1.dp, Color(0xFF2A2C33), RoundedCornerShape(10.dp))
            .onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onClick)
            .padding(vertical = 13.dp),
        contentAlignment = Alignment.Center
    ) {
        Text("▶  $label", color = if (focused) BX.Black else BX.Ink, fontSize = 16.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun RedSpinner() {
    CircularProgressIndicator(
        color = BX.Red,
        strokeWidth = 3.dp,
        modifier = Modifier.size(40.dp)
    )
}
