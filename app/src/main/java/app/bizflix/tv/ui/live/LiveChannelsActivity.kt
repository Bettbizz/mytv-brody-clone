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
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import app.bizflix.tv.data.ChannelFilter
import app.bizflix.tv.sources.LiveTvRepository
import app.bizflix.tv.sources.LiveTvRepository.LiveChannel
import app.bizflix.tv.ui.MainActivity
import app.bizflix.tv.ui.player.PlayerActivity
import app.bizflix.tv.ui.theme.BX
import app.bizflix.tv.ui.theme.DrawIcon
import app.bizflix.tv.ui.theme.Ic
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Live Channels: every provider's channels, sorted into genre rows (group-title).
 * Selecting a channel streams it in [PlayerActivity] via the LiveTV source.
 */
class LiveChannelsActivity : ComponentActivity() {

    private val grouped = mutableStateOf<List<Pair<String, List<Triple<String, Int, LiveChannel>>>>?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            BackHandler {
                if (isTaskRoot) startActivity(Intent(this, MainActivity::class.java))
                finish()
            }
            MaterialTheme {
                LiveChannelsScreen(
                    grouped = grouped.value,
                    onLoad = {
                        if (grouped.value == null) {
                            // Parsing every bundled M3U can take a moment; keep it off the main thread
                            // so the screen paints its header immediately instead of freezing.
                            grouped.value = withContext(Dispatchers.IO) { loadGrouped() }
                        }
                    },
                    onBack = { finish() },
                    onPlay = { provider, index, channel ->
                        startActivity(
                            Intent(this, PlayerActivity::class.java).apply {
                                putExtra("tmdb_id", -1)
                                putExtra("name", channel.name)
                                putExtra("is_series", false)
                                putExtra("queryOverride", "$provider:$index")
                            }
                        )
                    }
                )
            }
        }
    }

    private fun loadGrouped(): List<Pair<String, List<Triple<String, Int, LiveChannel>>>> {
        val providers = runCatching { LiveTvRepository.getProviders() }.getOrDefault(emptyList())
        val channels = providers.flatMap { p ->
            runCatching { LiveTvRepository.getChannels(p) }
                .getOrDefault(emptyList())
                .mapIndexed { idx, ch -> Triple(p, idx, ch) }
        }
        return channels
            .groupBy { (_, _, ch) -> ch.group?.takeIf { g -> g.isNotBlank() } ?: "General" }
            .map { (genre, list) -> genre to list }
            // Sports first (SKY / TNT / BEIN), then the rest alphabetically.
            .sortedWith(compareBy({ ChannelFilter.groupRank(it.first) }, { it.first }))
    }
}

@Composable
private fun LiveChannelsScreen(
    grouped: List<Pair<String, List<Triple<String, Int, LiveChannel>>>>?,
    onLoad: suspend () -> Unit,
    onBack: () -> Unit,
    onPlay: (provider: String, index: Int, LiveChannel) -> Unit
) {
    LaunchedEffect(Unit) { onLoad() }
    Column(Modifier.fillMaxSize().background(BX.Bg).padding(48.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            DrawIcon(Ic.Back, 26.dp, BX.Ink)
            Spacer(Modifier.width(14.dp))
            Text("Live Channels", color = BX.Ink, fontSize = 30.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            Text("Back", color = BX.Muted, fontSize = 16.sp, modifier = Modifier.clickable(onClick = onBack))
        }
        Spacer(Modifier.height(22.dp))

        when {
            grouped == null -> Text("Loading channels…", color = BX.Muted, fontSize = 16.sp)
            grouped.isEmpty() -> Text("No channels found.", color = BX.Muted, fontSize = 16.sp)
            else -> LazyColumn(
                verticalArrangement = Arrangement.spacedBy(18.dp),
                contentPadding = PaddingValues(bottom = 48.dp)
            ) {
                items(grouped) { (genre, channels) ->
                    GenreRow(genre, channels, onPlay)
                }
            }
        }
    }
}

@Composable
private fun GenreRow(genre: String, channels: List<Triple<String, Int, LiveChannel>>, onPlay: (String, Int, LiveChannel) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(genre, color = BX.Ink, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items(channels, key = { "${it.first}_${it.second}" }) { (provider, index, ch) ->
                ChannelCard(provider, index, ch, onPlay)
            }
        }
    }
}

@Composable
private fun ChannelCard(provider: String, index: Int, channel: LiveChannel, onPlay: (String, Int, LiveChannel) -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val requester = remember { FocusRequester() }
    Box(
        Modifier
            .width(200.dp)
            .height(112.dp)
            .clip(RoundedCornerShape(8.dp))
            .focusRequester(requester)
            .onFocusChanged { focused = it.isFocused }
            .clickable { onPlay(provider, index, channel) }
            .border(
                width = if (focused) 3.dp else 0.dp,
                color = if (focused) BX.Ink else Color.Transparent,
                shape = RoundedCornerShape(8.dp)
            )
            .background(BX.Panel)
    ) {
        if (!channel.logo.isNullOrBlank()) {
            AsyncImage(
                model = channel.logo,
                contentDescription = channel.name,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Fit
            )
        } else {
            Box(Modifier.fillMaxSize().background(BX.PanelHi), contentAlignment = Alignment.Center) {
                Text(channel.name, color = BX.Ink2, fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        Box(
            Modifier.fillMaxWidth().height(30.dp).align(Alignment.BottomCenter)
                .background(Color.Black.copy(alpha = 0.75f))
        )
        Text(
            channel.name,
            color = BX.Ink,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.align(Alignment.BottomStart).padding(horizontal = 8.dp, vertical = 6.dp)
        )
    }
}
