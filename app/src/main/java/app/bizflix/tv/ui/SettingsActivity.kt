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
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.window.Dialog
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.remember
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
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
import app.bizflix.tv.data.ChannelFilter
import app.bizflix.tv.data.Library
import app.bizflix.tv.playback.ProviderRegistry
import app.bizflix.tv.player.MediaCache
import app.bizflix.tv.sources.LiveTvRepository
import app.bizflix.tv.ui.theme.BX
import app.bizflix.tv.ui.theme.DrawIcon
import app.bizflix.tv.ui.theme.Ic
import app.bizflix.tv.ui.common.FocusBackButton
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Settings: update check, playback defaults, live TV options, and data clearing. */
class SettingsActivity : ComponentActivity() {

    private var version by mutableStateOf("")
    private var checkMsg by mutableStateOf("")
    private var cacheLabel by mutableStateOf("…")
    private var playlistUrl by mutableStateOf(Library.Settings.playlistUrl)
    private var showUrlDialog by mutableStateOf(false)
    private var nuvioUrl by mutableStateOf(Library.Settings.nuvioSportsUrl)
    private var showNuvioDialog by mutableStateOf(false)
    private var vidupResolverUrl by mutableStateOf(Library.Settings.vidupResolverUrl)
    private var showVidupResolverDialog by mutableStateOf(false)

    // Settings -> "Channel groups": which Live TV folders and single channels are kept.
    private var showGroups by mutableStateOf(false)
    private var groupsLoading by mutableStateOf(false)
    private var groupEntries by mutableStateOf<List<GroupEntry>>(emptyList())
    private var channelEntries by mutableStateOf<List<ChannelEntry>>(emptyList())

    /**
     * Reads every playlist once and splits it into folders (with a tick) and the channels that have
     * no group-title at all (ticked one by one). Runs off the UI thread: the playlists here are
     * thousands of lines.
     */
    private fun loadChannelGroups() {
        groupsLoading = true
        lifecycleScope.launch {
            val data = withContext(Dispatchers.IO) {
                val groups = mutableListOf<GroupEntry>()
                val singles = mutableListOf<ChannelEntry>()
                runCatching { LiveTvRepository.getProviders() }.getOrDefault(emptyList()).forEach { p ->
                    val all = runCatching { LiveTvRepository.allChannels(p) }.getOrDefault(emptyList())
                    all.groupBy { it.group?.takeIf { g -> g.isNotBlank() } }.forEach { (g, list) ->
                        if (g == null) {
                            list.forEach { ch ->
                                singles += ChannelEntry(p, ch.name, ChannelFilter.isChannelOn(p, ch.name, null))
                            }
                        } else {
                            groups += GroupEntry(p, g, list.size, ChannelFilter.isGroupOn(p, g))
                        }
                    }
                }
                groups.sortedWith(compareBy({ ChannelFilter.groupRank(it.group) }, { it.provider }, { it.group })) to singles
            }
            groupEntries = data.first
            channelEntries = data.second
            groupsLoading = false
        }
    }

    private fun applyGroupFilter() {
        LiveTvRepository.refreshFilter()
    }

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
            BackHandler {
                if (showGroups) showGroups = false else finish()
            }
            MaterialTheme {
                if (showGroups) {
                    ChannelGroupsScreen(
                        loading = groupsLoading,
                        groups = groupEntries,
                        channels = channelEntries,
                        onBack = { showGroups = false },
                        onAll = {
                            ChannelFilter.setAllOn()
                            groupEntries = groupEntries.map { it.copy(on = true) }
                            channelEntries = channelEntries.map { it.copy(on = true) }
                            applyGroupFilter()
                        },
                        onNone = {
                            ChannelFilter.setAllOff(
                                groupEntries.map { it.provider to it.group },
                                channelEntries.map { Triple(it.provider, it.name, null) }
                            )
                            groupEntries = groupEntries.map { it.copy(on = false) }
                            channelEntries = channelEntries.map { it.copy(on = false) }
                            applyGroupFilter()
                        },
                        onReset = {
                            ChannelFilter.reset()
                            groupEntries = groupEntries.map { it.copy(on = true) }
                            channelEntries = channelEntries.map { it.copy(on = true) }
                            applyGroupFilter()
                        },
                        onToggleGroup = { g ->
                            val on = !g.on
                            ChannelFilter.setGroup(g.provider, g.group, on)
                            groupEntries = groupEntries.map { if (it.key == g.key) it.copy(on = on) else it }
                            applyGroupFilter()
                        },
                        onToggleChannel = { c ->
                            val on = !c.on
                            ChannelFilter.setChannel(c.provider, c.name, on)
                            channelEntries = channelEntries.map { if (it.key == c.key) it.copy(on = on) else it }
                            applyGroupFilter()
                        }
                    )
                } else {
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
                    onCycleProvider = {
                        val ids = listOf("auto") + ProviderRegistry.selectableIds
                        val cur = ids.indexOf(Library.Settings.playbackProvider).coerceAtLeast(0)
                        Library.Settings.playbackProvider = ids[(cur + 1) % ids.size]
                    },
                    onShowGuide = {
                        Library.prefsRef().edit().putBoolean("guide_requested", true).apply()
                        startActivity(
                            Intent(this, MainActivity::class.java).apply {
                                addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                            }
                        )
                        finish()
                    },
                    onClearHistory = { Library.searchHistory = mutableListOf() },
                    onClearContinue = { Library.continueWatching = mutableListOf() },
                    onClearMyList = { Library.myList = mutableListOf() },
                    onClearCache = {
                        lifecycleScope.launch {
                            withContext(Dispatchers.IO) { MediaCache.clear(this@SettingsActivity) }
                            refreshCacheLabel()
                        }
                    },
                    playlistUrl = playlistUrl,
                    nuvioUrl = nuvioUrl,
                    onEditNuvio = { showNuvioDialog = true },
                    onResetNuvio = {
                        Library.Settings.nuvioSportsUrl = Library.DEF_NUVIO_SPORTS_URL
                        nuvioUrl = Library.Settings.nuvioSportsUrl
                    },
                    vidupResolverUrl = vidupResolverUrl,
                    onEditVidupResolver = { showVidupResolverDialog = true },
                    onClearVidupResolver = {
                        Library.Settings.vidupResolverUrl = ""
                        vidupResolverUrl = ""
                    },
                    onAddPlaylist = { showUrlDialog = true },
                    onClearPlaylist = {
                        Library.Settings.playlistUrl = ""
                        LiveTvRepository.refreshRemote()
                        playlistUrl = ""
                    },
                    onOpenGroups = {
                        showGroups = true
                        if (!groupsLoading && groupEntries.isEmpty() && channelEntries.isEmpty()) loadChannelGroups()
                    }
                )
                if (showUrlDialog) {
                    var text by remember { mutableStateOf(playlistUrl) }
                    Dialog(onDismissRequest = { showUrlDialog = false }) {
                        Column(
                            Modifier.width(760.dp).clip(RoundedCornerShape(16.dp))
                                .background(Color(0xFF1A1B20)).border(1.dp, Color(0xFF2A2C33), RoundedCornerShape(16.dp))
                                .padding(26.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            Text("Add playlist (M3U / Xtream URL)", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Black)
                            Text(
                                "Paste a direct .m3u/.m3u8 link. Xtream get.php?…&type=m3u_plus links work too. It appears as the \"MY PLAYLIST\" provider in Live TV.",
                                color = BX.Muted, fontSize = 13.sp
                            )
                            BasicTextField(
                                value = text,
                                onValueChange = { text = it },
                                singleLine = true,
                                textStyle = TextStyle(color = Color.White, fontSize = 16.sp),
                                cursorBrush = SolidColor(BX.Red),
                                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                                    .background(Color(0xFF0F1014)).border(1.dp, Color(0xFF2A2C33), RoundedCornerShape(10.dp))
                                    .padding(horizontal = 14.dp, vertical = 16.dp)
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                DialogButton("Save") {
                                    Library.Settings.playlistUrl = text
                                    LiveTvRepository.refreshRemote()
                                    playlistUrl = text.trim()
                                    showUrlDialog = false
                                }
                                DialogButton("Cancel") { showUrlDialog = false }
                            }
                        }
                    }
                }
                if (showNuvioDialog) {
                    var text by remember { mutableStateOf(nuvioUrl) }
                    Dialog(onDismissRequest = { showNuvioDialog = false }) {
                        Column(
                            Modifier.width(760.dp).clip(RoundedCornerShape(16.dp))
                                .background(Color(0xFF1A1B20)).border(1.dp, Color(0xFF2A2C33), RoundedCornerShape(16.dp))
                                .padding(26.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            Text("Sports addon address", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Black)
                            Text(
                                "Base URL of the Nuvio sports addon (e.g. http://192.168.1.20:7000). It must be reachable from this TV. Leave empty to turn the addon Sports feed off.",
                                color = BX.Muted, fontSize = 13.sp
                            )
                            BasicTextField(
                                value = text,
                                onValueChange = { text = it },
                                singleLine = true,
                                textStyle = TextStyle(color = Color.White, fontSize = 16.sp),
                                cursorBrush = SolidColor(BX.Red),
                                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                                    .background(Color(0xFF0F1014)).border(1.dp, Color(0xFF2A2C33), RoundedCornerShape(10.dp))
                                    .padding(horizontal = 14.dp, vertical = 16.dp)
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                DialogButton("Save") {
                                    Library.Settings.nuvioSportsUrl = text
                                    nuvioUrl = Library.Settings.nuvioSportsUrl
                                    showNuvioDialog = false
                                }
                                DialogButton("Cancel") { showNuvioDialog = false }
                            }
                        }
                    }
                }
                if (showVidupResolverDialog) {
                    var text by remember { mutableStateOf(vidupResolverUrl) }
                    Dialog(onDismissRequest = { showVidupResolverDialog = false }) {
                        Column(
                            Modifier.width(760.dp).clip(RoundedCornerShape(16.dp))
                                .background(Color(0xFF1A1B20)).border(1.dp, Color(0xFF2A2C33), RoundedCornerShape(16.dp))
                                .padding(26.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            Text("VidUp resolver URL", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Black)
                            Text(
                                "Optional server that resolves VidUp links (e.g. http://192.168.3.13:7860). It makes VidUp-only titles open in seconds; leave empty to use the on-TV WebView fallback.",
                                color = BX.Muted, fontSize = 13.sp
                            )
                            BasicTextField(
                                value = text,
                                onValueChange = { text = it },
                                singleLine = true,
                                textStyle = TextStyle(color = Color.White, fontSize = 16.sp),
                                cursorBrush = SolidColor(BX.Red),
                                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                                    .background(Color(0xFF0F1014)).border(1.dp, Color(0xFF2A2C33), RoundedCornerShape(10.dp))
                                    .padding(horizontal = 14.dp, vertical = 16.dp)
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                DialogButton("Save") {
                                    Library.Settings.vidupResolverUrl = text
                                    vidupResolverUrl = Library.Settings.vidupResolverUrl
                                    showVidupResolverDialog = false
                                }
                                DialogButton("Cancel") { showVidupResolverDialog = false }
                            }
                        }
                    }
                }
                }
            }
        }
    }
}

/** One selectable folder (a group-title) on the Channel groups screen. */
private data class GroupEntry(
    val provider: String,
    val group: String,
    val count: Int,
    val on: Boolean
) {
    val key: String get() = "$provider|$group"
}

/** One channel that has no group-title, toggled on its own. */
private data class ChannelEntry(
    val provider: String,
    val name: String,
    val on: Boolean
) {
    val key: String get() = "$provider|$name"
}

/**
 * Settings -> "Channel groups": tick what shows up in Live TV. Folders first (one tick hides the
 * whole folder), then the channels that came without a group-title. Nothing here is destructive:
 * an unticked group is only hidden, and re-ticking brings the channels straight back.
 */
@Composable
private fun ChannelGroupsScreen(
    loading: Boolean,
    groups: List<GroupEntry>,
    channels: List<ChannelEntry>,
    onBack: () -> Unit,
    onAll: () -> Unit,
    onNone: () -> Unit,
    onReset: () -> Unit,
    onToggleGroup: (GroupEntry) -> Unit,
    onToggleChannel: (ChannelEntry) -> Unit
) {
    val first = remember { FocusRequester() }
    LaunchedEffect(loading) {
        if (!loading) {
            kotlinx.coroutines.delay(90)
            runCatching { first.requestFocus() }
        }
    }
    Column(Modifier.fillMaxSize().background(BX.Bg).padding(horizontal = 56.dp, vertical = 32.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            FocusBackButton(onClick = onBack)
            Spacer(Modifier.width(12.dp))
            Text("Channel groups", color = BX.Ink, fontSize = 30.sp, fontWeight = FontWeight.Black)
            Spacer(Modifier.weight(1f))
            val offCount = groups.count { !it.on }
            Text(
                if (offCount == 0) "Everything on" else "$offCount folder(s) hidden",
                color = BX.Muted, fontSize = 15.sp
            )
        }
        Spacer(Modifier.height(6.dp))
        Text(
            "Untick a folder to keep it out of Live TV, the channel grid and the fullscreen switcher. " +
                "Reset puts everything back on.",
            color = BX.Muted, fontSize = 13.sp
        )
        Spacer(Modifier.height(16.dp))

        when {
            loading -> Text("Reading playlists…", color = BX.Muted, fontSize = 16.sp)
            groups.isEmpty() && channels.isEmpty() ->
                Text("No playlists found. Add a playlist URL first.", color = BX.Muted, fontSize = 16.sp)
            else -> LazyColumn(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(bottom = 40.dp)
            ) {
                item(key = "bulk") {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        DialogButton("All on", if (groups.isNotEmpty()) Modifier.focusRequester(first) else Modifier, onAll)
                        DialogButton("All off", onClick = onNone)
                        DialogButton("Reset", onClick = onReset)
                    }
                }
                if (groups.isNotEmpty()) {
                    item(key = "hdr-groups") { SectionLabel("Folders") }
                    items(groups, key = { it.key }) { g ->
                        ChannelToggle(
                            title = g.group,
                            sub = "${g.provider.replace('_', ' ')} · ${g.count} channel${if (g.count == 1) "" else "s"}",
                            on = g.on
                        ) { onToggleGroup(g) }
                    }
                }
                if (channels.isNotEmpty()) {
                    item(key = "hdr-channels") { SectionLabel("Ungrouped channels") }
                    items(channels, key = { it.key }) { c ->
                        ChannelToggle(
                            title = c.name,
                            sub = c.provider.replace('_', ' '),
                            on = c.on
                        ) { onToggleChannel(c) }
                    }
                }
            }
        }
    }
}

@Composable
private fun ChannelToggle(
    title: String,
    sub: String,
    on: Boolean,
    focusRequester: FocusRequester? = null,
    onToggle: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    val mod = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
        .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
    Row(
        mod
            .background(if (focused) BX.Ink else BX.Panel)
            .border(if (focused) 0.dp else 1.dp, Color(0xFF26272C), RoundedCornerShape(10.dp))
            .onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onToggle)
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, color = if (focused) BX.Black else BX.Ink, fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 1)
            Text(sub, color = if (focused) BX.Black.copy(alpha = 0.7f) else BX.Muted, fontSize = 12.sp, maxLines = 1)
        }
        Box(
            Modifier.width(52.dp).height(28.dp).clip(RoundedCornerShape(14.dp))
                .background(if (on) BX.Red else Color(0xFF3A3A3E)),
            contentAlignment = if (on) Alignment.CenterEnd else Alignment.CenterStart
        ) {
            Box(Modifier.padding(horizontal = 4.dp).width(20.dp).height(20.dp).clip(RoundedCornerShape(10.dp)).background(Color.White))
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
    onCycleProvider: () -> Unit,
    onShowGuide: () -> Unit,
    onClearHistory: () -> Unit,
    onClearContinue: () -> Unit,
    onClearMyList: () -> Unit,
    onClearCache: () -> Unit,
    playlistUrl: String,
    nuvioUrl: String,
    onEditNuvio: () -> Unit,
    onResetNuvio: () -> Unit,
    vidupResolverUrl: String,
    onEditVidupResolver: () -> Unit,
    onClearVidupResolver: () -> Unit,
    onAddPlaylist: () -> Unit,
    onClearPlaylist: () -> Unit,
    onOpenGroups: () -> Unit
) {
    // Read the version each recomposition so toggles repaint.
    val _v = Library.version
    // Land on the first row instead of requiring the viewer to step down to it.
    val firstRow = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        kotlinx.coroutines.delay(90)
        runCatching { firstRow.requestFocus() }
    }
    Column(Modifier.fillMaxSize().background(BX.Bg).padding(horizontal = 56.dp, vertical = 32.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            FocusBackButton(onClick = onBack)
            Spacer(Modifier.width(12.dp))
            Text("Settings", color = BX.Ink, fontSize = 30.sp, fontWeight = FontWeight.Black)
            Spacer(Modifier.weight(1f))
            Text("Bizflix v$version", color = BX.Muted, fontSize = 15.sp)
        }
        Spacer(Modifier.height(22.dp))

        Column(Modifier.fillMaxWidth().width(900.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            SectionLabel("Updates")
            ActionRow(
                "Check for updates",
                checkMsg.ifBlank { "Open the updater if a newer build is available" },
                onCheckUpdates,
                Modifier.focusRequester(firstRow),
            )
            ActionRow(
                "Show setup guide",
                "Providers, Live TV, sports addon and playlists",
                onShowGuide
            )

            SectionLabel("Playback")
            ValueRow("Playback provider", ProviderRegistry.label(Library.Settings.playbackProvider), onCycleProvider)
            ValueRow("Default quality", Library.Settings.quality, onCycleQuality)
            ToggleRow("Subtitles on by default", Library.Settings.subtitlesOn, onToggleSubtitles)
            ToggleRow("Live scores ticker while watching", Library.Settings.scoresTicker, onToggleTicker)
            ToggleRow("Start Live TV preview muted", Library.Settings.previewMuted, onTogglePreviewMuted)

            SectionLabel("Live TV playlist")
            ActionRow(
                "Add playlist URL",
                if (playlistUrl.isBlank()) "No custom playlist added (M3U / Xtream)"
                else "Added · ${if (playlistUrl.length > 52) playlistUrl.take(52) + "…" else playlistUrl}",
                onAddPlaylist
            )
            if (playlistUrl.isNotBlank()) {
                ActionRow("Remove custom playlist", "Stops loading the MY PLAYLIST provider", onClearPlaylist)
            }
            ActionRow(
                "Channel groups",
                "Tick which folders and channels show up in Live TV",
                onOpenGroups
            )

            SectionLabel("Sports addon")
            ActionRow(
                "Sports addon address",
                if (nuvioUrl.isBlank()) "Not set - addon Sports feed off"
                else nuvioUrl,
                onEditNuvio
            )
            if (nuvioUrl.trim() != Library.DEF_NUVIO_SPORTS_URL) {
                ActionRow("Reset to default addon", Library.DEF_NUVIO_SPORTS_URL, onResetNuvio)
            }

            SectionLabel("VidUp resolver")
            ActionRow(
                "VidUp resolver URL",
                if (vidupResolverUrl.isBlank()) "Not set - VidUp uses the slow on-TV fallback"
                else vidupResolverUrl,
                onEditVidupResolver
            )
            if (vidupResolverUrl.isNotBlank()) {
                ActionRow("Clear VidUp resolver", "Return to the on-TV WebView fallback", onClearVidupResolver)
            }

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
private fun ActionRow(title: String, subtitle: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    var focused by remember { mutableStateOf(false) }
    Box(
        modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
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

@Composable
private fun DialogButton(label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val base = modifier.clip(RoundedCornerShape(10.dp))
        .background(if (focused) Color.White else Color(0xFF2A2C33))
        .border(if (focused) 2.dp else 0.dp, BX.Red, RoundedCornerShape(10.dp))
        .onFocusChanged { focused = it.isFocused }
        .clickable(onClick = onClick)
        .padding(horizontal = 22.dp, vertical = 12.dp)
    Box(base) {
        Text(label, color = if (focused) Color.Black else Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
    }
}
