package app.bizflix.tv.ui

import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.bizflix.tv.data.Library
import app.bizflix.tv.ui.theme.BX
import kotlinx.coroutines.delay

private data class GuidePage(val title: String, val subtitle: String, val points: List<String>)

private val GUIDE_PAGES = listOf(
    GuidePage(
        title = "Welcome to Bizflix",
        subtitle = "A light, fast TV player that stays out of your way.",
        points = listOf(
            "Home opens on a full cached layout, then refreshes quietly in the background.",
            "Continue Watching and My List are built from what you watch and save.",
            "D-pad: arrows move, OK selects, Back returns to the sidebar."
        )
    ),
    GuidePage(
        title = "Playback provider",
        subtitle = "Auto uses VidUp for now, and you can switch any time.",
        points = listOf(
            "Settings > Playback > Playback provider switches between Auto and every available provider.",
            "Available providers: Auto (VidUp), VidUp, VixSrc, VidLink, CineSrc, VidFast, VidRock.",
            "Pick VidUp or Auto (VidUp) first; try another provider only if a stream is missing or fails."
        )
    ),
    GuidePage(
        title = "Live TV & Sports",
        subtitle = "24/7 channels, country folders and live matches.",
        points = listOf(
            "LiveTV opens on 24/7 genre folders and LiveTV country folders; your last folder and channel are remembered.",
            "Use the Favorites folder to keep channels you watch most. The last 3 channels you watched are shown first.",
            "In fullscreen: OK opens player controls, Left/Right switch channels, Back returns to the channel list.",
            "Sports addon: set its address in Settings > Sports addon. If it is unreachable, the board says so clearly."
        )
    ),
    GuidePage(
        title = "Playlists, groups & kids",
        subtitle = "Make the app yours without rebuilding it.",
        points = listOf(
            "Settings > Live TV playlist: add your own M3U or Xtream link; it appears as the MY PLAYLIST provider.",
            "Settings > Channel groups: tick which folders and channels show up in Live TV.",
            "Settings > Kids: lock the app to the Kids section (PIN 1234).",
            "You can reopen this guide any time from Settings > Show setup guide."
        )
    )
)

/** First-run guide shown once after install (and reopenable from Settings). */
@Composable
fun SetupGuideScreen(onDone: () -> Unit) {
    var page by remember { mutableStateOf(0) }
    val nextFocus = remember { FocusRequester() }
    val total = GUIDE_PAGES.size
    val current = GUIDE_PAGES[page.coerceIn(0, total - 1)]

    BackHandler {
        if (page > 0) page-- else onDone()
    }
    LaunchedEffect(page) {
        delay(90)
        runCatching { nextFocus.requestFocus() }
    }

    Box(
        Modifier.fillMaxSize().background(BX.Bg),
        contentAlignment = Alignment.Center
    ) {
        Column(
            Modifier
                .width(1080.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(BX.Panel)
                .border(1.dp, Color(0xFF26272C), RoundedCornerShape(18.dp))
                .padding(horizontal = 52.dp, vertical = 40.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("SETUP GUIDE", color = BX.Red, fontSize = 15.sp, fontWeight = FontWeight.Black, letterSpacing = 2.sp)
                Spacer(Modifier.weight(1f))
                Text("${page + 1} / $total", color = BX.Muted, fontSize = 15.sp, fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.height(18.dp))
            Text(current.title, color = BX.Ink, fontSize = 40.sp, fontWeight = FontWeight.Black)
            Spacer(Modifier.height(10.dp))
            Text(current.subtitle, color = BX.Muted, fontSize = 20.sp, fontWeight = FontWeight.Medium)
            Spacer(Modifier.height(26.dp))
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                current.points.forEach { point ->
                    Row(verticalAlignment = Alignment.Top) {
                        Box(
                            Modifier.padding(top = 9.dp).width(8.dp).height(8.dp)
                                .clip(RoundedCornerShape(4.dp)).background(BX.Red)
                        )
                        Spacer(Modifier.width(14.dp))
                        Text(point, color = BX.Ink, fontSize = 20.sp, lineHeight = 28.sp)
                    }
                }
            }
            Spacer(Modifier.height(34.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                GuideButton(
                    label = "Skip",
                    focused = false,
                    onClick = onDone
                )
                Spacer(Modifier.weight(1f))
                if (page > 0) {
                    GuideButton(label = "Back", onClick = { page-- })
                }
                GuideButton(
                    label = if (page == total - 1) "Finish" else "Next",
                    primary = true,
                    focusRequester = nextFocus,
                    onClick = { if (page == total - 1) onDone() else page++ }
                )
            }
        }
    }
}

@Composable
private fun GuideButton(
    label: String,
    primary: Boolean = false,
    focused: Boolean = false,
    focusRequester: FocusRequester? = null,
    onClick: () -> Unit
) {
    var f by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(12.dp)
    Box(
        Modifier
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .clip(shape)
            .background(
                when {
                    f -> BX.Ink
                    primary -> BX.Red
                    else -> Color(0xFF2A2C33)
                }
            )
            .border(
                if (f) 3.dp else 0.dp,
                if (f) Color.White else Color.Transparent,
                shape
            )
            .onFocusChanged { f = it.isFocused }
            .clickable(onClick = onClick)
            .padding(horizontal = 34.dp, vertical = 16.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            label,
            color = if (f) BX.Black else Color.White,
            fontSize = 19.sp,
            fontWeight = FontWeight.Black
        )
    }
}
