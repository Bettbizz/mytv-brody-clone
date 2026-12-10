package app.bizflix.tv.ui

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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.bizflix.tv.data.Library
import app.bizflix.tv.player.MediaCache
import app.bizflix.tv.ui.theme.BX
import app.bizflix.tv.ui.theme.DrawIcon
import app.bizflix.tv.ui.theme.Ic
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Settings: update check, playback defaults, live TV options, and data clearing. */
class SettingsActivity : ComponentActivity() {

    private var version by mutableStateOf("")
    private var checkMsg by mutableStateOf("")
    private var cacheLabel by mutableStateOf("…")

    private fun refreshCacheLabel() {
        lifecycleScope.launch {
            val bytes = withContext(Dispatchers.IO) { MediaCache.sizeBytes(this@SettingsActivity) }
            cacheLabel = MediaCache.formatSize(bytes)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Library.init(this)
        version = runCatching {
            packageManager.getPackageInfo(packageName, 0).versionName ?: ""
        }.getOrDefault("")
        refreshCacheLabel()

        setContent {
            BackHandler { finish() }
            MaterialTheme {
                SettingsScreen(
                    version = version,
                    checkMsg = checkMsg,
                    cacheLabel = cacheLabel,
                    onBack = { finish() },
                    onCheckUpdates = {
                        checkMsg = "Checking for updates…"
                        runCatching { UpdateChecker.checkForUpdates(this) }
                    },
                    onToggleTicker = { Library.Settings.scoresTicker = !Library.Settings.scoresTicker },
                    onTogglePreviewMuted = { Library.Settings.previewMuted = !Library.Settings.previewMuted },
                    onToggleSubtitles = { Library.Settings.subtitlesOn = !Library.Settings.subtitlesOn },
                    onCycleQuality = {
                        val order = listOf("Auto", "1080p", "720p", "480p")
                        val next = order[(order.indexOf(Library.Settings.quality).coerceAtLeast(0) + 1) % order.size]
                        Library.Settings.quality = next
                    },
                    onClearHistory = { Library.searchHistory = mutableListOf() },
                    onClearContinue = { Library.continueWatching = mutableListOf() },
                    onClearMyList = { Library.myList = mutableListOf() },
                    onClearCache = {
                        lifecycleScope.launch {
                            withContext(Dispatchers.IO) { MediaCache.clear(this@SettingsActivity) }
                            refreshCacheLabel()
                        }
                    }
                )
            }
        }
    }
}

@Composable
private fun SettingsScreen(
    version: String,
    checkMsg: String,
    cacheLabel: String,
    onBack: () -> Unit,
    onCheckUpdates: () -> Unit,
    onToggleTicker: () -> Unit,
    onTogglePreviewMuted: () -> Unit,
    onToggleSubtitles: () -> Unit,
    onCycleQuality: () -> Unit,
    onClearHistory: () -> Unit,
    onClearContinue: () -> Unit,
    onClearMyList: () -> Unit,
    onClearCache: () -> Unit
) {
    // Read the version each recomposition so toggles repaint.
    val _v = Library.version
    Column(Modifier.fillMaxSize().background(BX.Bg).padding(horizontal = 56.dp, vertical = 32.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(48.dp).clickable(onClick = onBack), contentAlignment = Alignment.Center) {
                DrawIcon(Ic.Back, 26.dp, BX.Ink)
            }
            Spacer(Modifier.width(12.dp))
            Text("Settings", color = BX.Ink, fontSize = 30.sp, fontWeight = FontWeight.Black)
            Spacer(Modifier.weight(1f))
            Text("Bizflix v$version", color = BX.Muted, fontSize = 15.sp)
        }
        Spacer(Modifier.height(22.dp))

        Column(Modifier.fillMaxWidth().width(900.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            SectionLabel("Updates")
            ActionRow("Check for updates", checkMsg.ifBlank { "Open the updater if a newer build is available" }, onCheckUpdates)

            SectionLabel("Playback")
            ValueRow("Default quality", Library.Settings.quality, onCycleQuality)
            ToggleRow("Subtitles on by default", Library.Settings.subtitlesOn, onToggleSubtitles)
            ToggleRow("Live scores ticker while watching", Library.Settings.scoresTicker, onToggleTicker)
            ToggleRow("Start Live TV preview muted", Library.Settings.previewMuted, onTogglePreviewMuted)

            SectionLabel("Data")
            ActionRow("Clear search history", "Removes recent searches", onClearHistory)
            ActionRow("Clear Continue Watching", "Empties the resume row", onClearContinue)
            ActionRow("Clear My List", "Removes every saved title", onClearMyList)
            ActionRow("Clear playback cache", "Currently $cacheLabel · stored on this TV", onClearCache)

            Spacer(Modifier.height(20.dp))
        }
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(text, color = BX.Muted, fontSize = 13.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 10.dp, bottom = 2.dp))
}

@Composable
private fun ActionRow(title: String, subtitle: String, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Box(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
            .background(if (focused) BX.Ink else BX.Panel)
            .border(if (focused) 0.dp else 1.dp, Color(0xFF26272C), RoundedCornerShape(10.dp))
            .onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 14.dp)
    ) {
        Column {
            Text(title, color = if (focused) BX.Black else BX.Ink, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Text(subtitle, color = if (focused) BX.Black.copy(alpha = 0.7f) else BX.Muted, fontSize = 13.sp)
        }
    }
}

@Composable
private fun ValueRow(title: String, value: String, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
            .background(if (focused) BX.Ink else BX.Panel)
            .border(if (focused) 0.dp else 1.dp, Color(0xFF26272C), RoundedCornerShape(10.dp))
            .onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(title, color = if (focused) BX.Black else BX.Ink, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
        Text(value, color = if (focused) BX.Black else BX.Red, fontSize = 16.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun ToggleRow(title: String, on: Boolean, onToggle: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
            .background(if (focused) BX.Ink else BX.Panel)
            .border(if (focused) 0.dp else 1.dp, Color(0xFF26272C), RoundedCornerShape(10.dp))
            .onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onToggle)
            .padding(horizontal = 20.dp, vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(title, color = if (focused) BX.Black else BX.Ink, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
        Box(
            Modifier.width(52.dp).height(28.dp).clip(RoundedCornerShape(14.dp))
                .background(if (on) BX.Red else Color(0xFF3A3A3E)),
            contentAlignment = if (on) Alignment.CenterEnd else Alignment.CenterStart
        ) {
            Box(Modifier.padding(horizontal = 4.dp).width(20.dp).height(20.dp).clip(RoundedCornerShape(10.dp)).background(Color.White))
        }
    }
}
