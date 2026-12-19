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
        subtitle = "Movies, series, live TV and sports in one place.",
        points = listOf(
            "Continue Watching and My List keep your place.",
            "Use the arrows to move, OK to select and Back to go back."
        )
    ),
    GuidePage(
        title = "Playback provider",
        subtitle = "Auto picks the fastest working source.",
        points = listOf(
            "Auto tries VixSrc and VidLink first, then VidUp as the fallback.",
            "For VidUp-only titles, set the VidUp resolver URL in Settings to open them in seconds.",
            "If a title won't play, switch the Playback provider in Settings.",
            "You can also force VidUp or any other available provider."
        )
    ),
    GuidePage(
        title = "Live TV & Sports",
        subtitle = "Channels, folders and live matches.",
        points = listOf(
            "Live TV remembers your last folder and channel.",
            "Favorites keeps the channels you watch most; the last 3 watched show first.",
            "Fullscreen: OK for controls, Left/Right switches channels, Back returns to the list.",
            "Set the Sports addon address in Settings. If it is unreachable, the screen tells you."
        )
    ),
    GuidePage(
        title = "Playlists & groups",
        subtitle = "Make it yours.",
        points = listOf(
            "Add your own M3U or Xtream playlist in Settings > Live TV playlist.",
            "Use Channel groups to hide folders or channels you don't watch.",
            "Reopen this guide any time from Settings > Show setup guide."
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
