package app.bizflix.tv.ui.browse

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.bizflix.tv.ui.theme.BX
import app.bizflix.tv.ui.theme.DrawIcon
import app.bizflix.tv.ui.theme.Ic
import coil.compose.AsyncImage

private val StoryCream = Color(0xFFFFEAC2)
private val StoryMint = Color(0xFF71E0B1)
private val TrailColors = listOf(
    Color(0xFF6FAF68),
    Color(0xFF48B9D2),
    Color(0xFF7866C7),
    Color(0xFFE584A4),
    Color(0xFFE3A84B),
    Color(0xFF8B83C8)
)

/**
 * Reading-first Kids home. Each Kids row is a Story Trail (real TMDB metadata),
 * so selecting a trail shows exactly that row's safe titles.
 */
@Composable
fun KidsStoryScreen(
    rows: List<RowSpec>,
    onSection: (Section) -> Unit,
    onSearch: () -> Unit,
    onChannels247: () -> Unit,
    onSettings: () -> Unit,
    onExit: () -> Unit,
    modifier: Modifier = Modifier
) {
    val trails = rows.filter { it.tiles.isNotEmpty() }
    var selectedTrailId by remember { mutableStateOf(trails.firstOrNull()?.id) }
    val activeRow = trails.firstOrNull { it.id == selectedTrailId } ?: trails.firstOrNull()
    val trailStories = activeRow?.tiles.orEmpty()
    var selectedStoryKey by remember { mutableStateOf<String?>(null) }
    val heroTile = trailStories.firstOrNull { it.key == selectedStoryKey } ?: trailStories.firstOrNull()

    val readRequester = remember { FocusRequester() }
    val selectedTrailRequester = remember { FocusRequester() }
    val hasTrails = trails.isNotEmpty()

    // Start on Read, the primary action. All other navigation is explicit below so
    // Down/Up stays inside the content column instead of jumping to the sidebar.
    LaunchedEffect(Unit) {
        repeat(12) {
            if (runCatching { readRequester.requestFocus() }.isSuccess) return@LaunchedEffect
            kotlinx.coroutines.delay(80)
        }
    }

    BoxWithConstraints(modifier.fillMaxSize().background(Color(0xFF17100D))) {
        val compact = maxHeight < 620.dp
        val rail = if (compact) 74.dp else 90.dp
        val topPad = if (compact) 18.dp else 30.dp

        Box(
            Modifier.fillMaxSize().background(
                Brush.linearGradient(listOf(Color(0xFF2A190F), Color(0xFF110A07)))
            )
        )
        Box(
            Modifier.fillMaxWidth().height(maxHeight * .52f).background(
                Brush.verticalGradient(listOf(Color(0xFF56351E).copy(alpha = .72f), Color.Transparent))
            )
        )

        Row(Modifier.fillMaxSize()) {
            Sidebar(
                section = Section.KIDS,
                compact = compact,
                topPad = if (compact) 22.dp else 34.dp,
                rail = rail,
                onSection = onSection,
                onSearch = onSearch,
                onLiveHub = {},
                onChannels247 = onChannels247,
                onSettings = onSettings,
                onExit = onExit
            )

            Column(
                Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .padding(start = if (compact) 22.dp else 32.dp, end = 28.dp, top = topPad, bottom = 14.dp)
            ) {
                SectionWordmark(word = "KIDS", motion = false, compact = compact)
                Text(
                    "STORYBOOK",
                    color = StoryMint,
                    fontSize = if (compact) 11.sp else 13.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 3.sp
                )
                Spacer(Modifier.height(if (compact) 4.dp else 8.dp))
                Text(
                    text = heroTile?.title ?: "Storybook",
                    color = StoryCream,
                    fontSize = if (compact) 28.sp else 42.sp,
                    fontWeight = FontWeight.Black,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = heroTile?.hero?.overview?.takeIf { it.isNotBlank() }
                        ?: "Pick a Story Trail below and choose a story to read together.",
                    color = Color(0xFFF1DCC5),
                    fontSize = if (compact) 13.sp else 17.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(if (compact) 5.dp else 8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("${trailStories.size} STORIES", color = StoryMint, fontSize = if (compact) 11.sp else 13.sp, fontWeight = FontWeight.Bold)
                    heroTile?.hero?.meta?.take(2)?.forEach { tag ->
                        Text(tag, color = StoryCream, fontSize = if (compact) 11.sp else 13.sp, fontWeight = FontWeight.Bold)
                    }
                }
                Spacer(Modifier.height(if (compact) 8.dp else 12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    StoryButton(
                        label = "Read",
                        icon = Ic.Play,
                        filled = true,
                        compact = compact,
                        modifier = Modifier
                            .focusRequester(readRequester)
                            .focusProperties { if (hasTrails) down = selectedTrailRequester },
                        onClick = { heroTile?.hero?.onPlay?.invoke() }
                    )
                    StoryButton(
                        label = "More",
                        icon = Ic.Info,
                        filled = false,
                        compact = compact,
                        modifier = Modifier.focusProperties { if (hasTrails) down = selectedTrailRequester },
                        onClick = { heroTile?.hero?.onInfo?.invoke() }
                    )
                }

                Spacer(Modifier.weight(1f))

                Text(
                    "Story Trails  >",
                    color = StoryCream,
                    fontSize = if (compact) 19.sp else 23.sp,
                    fontWeight = FontWeight.Black
                )
                Spacer(Modifier.height(if (compact) 6.dp else 10.dp))
                // Non-lazy row keeps every trail focusable target attached, so the
                // explicit Read -> Trails link is always safe to resolve.
                Row(
                    Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(if (compact) 10.dp else 12.dp)
                ) {
                    trails.forEachIndexed { index, row ->
                        val color = TrailColors[index % TrailColors.size]
                        StoryTrailCard(
                            label = row.title,
                            color = color,
                            selected = row.id == activeRow?.id,
                            compact = compact,
                            modifier = Modifier
                                .then(if (row.id == activeRow?.id) Modifier.focusRequester(selectedTrailRequester) else Modifier)
                                .focusProperties { up = readRequester },
                            onClick = {
                                selectedTrailId = row.id
                                selectedStoryKey = row.tiles.firstOrNull()?.key
                            }
                        )
                    }
                }
                Spacer(Modifier.height(if (compact) 8.dp else 14.dp))
                Text(
                    "Stories in ${activeRow?.title ?: "Kids"}",
                    color = StoryCream,
                    fontSize = if (compact) 14.sp else 17.sp,
                    fontWeight = FontWeight.Bold
                )
                Spacer(Modifier.height(if (compact) 4.dp else 6.dp))
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(if (compact) 10.dp else 12.dp),
                    contentPadding = PaddingValues(top = 6.dp, bottom = 8.dp, end = 36.dp)
                ) {
                    itemsIndexed(trailStories, key = { _, tile -> "${activeRow?.id}:${tile.key}" }) { _, story ->
                        StoryCard(
                            tile = story,
                            compact = compact,
                            modifier = Modifier.focusProperties { up = selectedTrailRequester },
                            onFocus = {
                                selectedStoryKey = story.key
                                selectedTrailId = activeRow?.id
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun StoryTrailCard(
    label: String,
    color: Color,
    selected: Boolean,
    compact: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    var focused by remember(label) { mutableStateOf(false) }
    Box(
        modifier
            .width(if (compact) 150.dp else 180.dp)
            .height(if (compact) 64.dp else 88.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(Brush.linearGradient(listOf(color, color.copy(alpha = .38f))))
            .border(
                width = if (focused || selected) (if (compact) 3.dp else 4.dp) else 1.dp,
                color = if (focused) Color.White else color,
                shape = RoundedCornerShape(12.dp)
            )
            .onFocusChanged { focused = it.isFocused }
            .onKeyEvent { event ->
                if (event.type == KeyEventType.KeyDown &&
                    (event.key == Key.DirectionCenter || event.key == Key.Enter)
                ) {
                    onClick()
                    true
                } else false
            }
            .clickable(onClick = onClick)
            .padding(if (compact) 10.dp else 14.dp),
        contentAlignment = Alignment.BottomStart
    ) {
        Text(
            label,
            color = Color.White,
            fontSize = if (compact) 16.sp else 19.sp,
            fontWeight = FontWeight.Black
        )
    }
}

@Composable
private fun StoryCard(
    tile: Tile,
    compact: Boolean,
    modifier: Modifier = Modifier,
    onFocus: () -> Unit
) {
    var focused by remember(tile.key) { mutableStateOf(false) }
    Box(
        modifier
            .width(if (compact) 112.dp else 150.dp)
            .height(if (compact) 150.dp else 200.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(BX.Panel)
            .border(
                width = if (focused) (if (compact) 4.dp else 5.dp) else 1.dp,
                color = if (focused) StoryMint else Color(0xFF684329),
                shape = RoundedCornerShape(10.dp)
            )
            .onFocusChanged {
                focused = it.isFocused
                if (it.isFocused) onFocus()
            }
            .clickable(onClick = tile.onClick),
        contentAlignment = Alignment.BottomStart
    ) {
        tile.imageUrl?.let {
            AsyncImage(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        }
        Box(
            Modifier
                .fillMaxWidth()
                .height(if (compact) 54.dp else 68.dp)
                .align(Alignment.BottomStart)
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = .9f))))
        )
        Text(
            tile.title,
            color = Color.White,
            fontSize = if (compact) 12.sp else 14.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(if (compact) 7.dp else 10.dp)
        )
    }
}

@Composable
private fun StoryButton(
    label: String,
    icon: Ic,
    filled: Boolean,
    compact: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    var focused by remember(label) { mutableStateOf(false) }
    Row(
        modifier
            .height(if (compact) 42.dp else 48.dp)
            .clip(RoundedCornerShape(24.dp))
            .background(
                when {
                    filled -> Color(0xFFFFD166)
                    focused -> Color.White.copy(alpha = .35f)
                    else -> Color.White.copy(alpha = .2f)
                }
            )
            .border(
                width = if (focused) 2.dp else 0.dp,
                color = if (focused) Color.White else Color.Transparent,
                shape = RoundedCornerShape(24.dp)
            )
            .onFocusChanged { focused = it.isFocused }
            .onKeyEvent { event ->
                if (event.type == KeyEventType.KeyDown &&
                    (event.key == Key.DirectionCenter || event.key == Key.Enter)
                ) {
                    onClick()
                    true
                } else false
            }
            .clickable(onClick = onClick)
            .padding(horizontal = if (compact) 16.dp else 20.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        DrawIcon(icon, if (compact) 18.dp else 20.dp, if (filled) Color(0xFF251509) else Color.White)
        Spacer(Modifier.width(8.dp))
        Text(
            label,
            color = if (filled) Color(0xFF251509) else Color.White,
            fontSize = if (compact) 14.sp else 16.sp,
            fontWeight = FontWeight.Bold
        )
    }
}
