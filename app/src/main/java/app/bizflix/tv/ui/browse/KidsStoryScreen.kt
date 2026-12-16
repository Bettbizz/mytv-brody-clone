package app.bizflix.tv.ui.browse

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.KeyEventType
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
    val stories = remember(rows) { rows.flatMap { it.tiles }.distinctBy { it.key } }
    val trails = listOf(
        "Forest" to Color(0xFF6FAF68), "Ocean" to Color(0xFF48B9D2),
        "Space" to Color(0xFF7866C7), "Feelings" to Color(0xFFE584A4),
        "Animals" to Color(0xFFE3A84B), "Sleepy Time" to Color(0xFF8B83C8)
    )
    var trail by remember { mutableStateOf("Forest") }
    var selected by remember(stories.firstOrNull()?.key) { mutableStateOf(stories.firstOrNull()) }
    val trailStories = remember(stories, trail) {
        val words = when (trail) {
            "Forest" -> listOf("forest", "wood", "animal", "jungle")
            "Ocean" -> listOf("ocean", "sea", "water", "fish")
            "Space" -> listOf("space", "star", "planet", "galaxy")
            "Feelings" -> listOf("feel", "friend", "family", "heart")
            "Animals" -> listOf("animal", "dog", "cat", "bear")
            else -> listOf("sleep", "night", "moon", "calm")
        }
        stories.filter { story ->
            val text = (story.title + " " + story.hero.overview + " " + story.hero.genres.joinToString(" ")).lowercase()
            words.any { it in text }
        }.ifEmpty { stories }.take(10)
    }

    BoxWithConstraints(modifier.fillMaxSize().background(Color(0xFF17100D))) {
        val compact = maxHeight < 620.dp
        val rail = if (compact) 74.dp else 90.dp
        val edge = rail + if (compact) 20.dp else 32.dp
        Box(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(Color(0xFF2A190F), Color(0xFF110A07)))))
        Box(Modifier.fillMaxWidth().height(maxHeight * .52f).background(Brush.verticalGradient(listOf(Color(0xFF56351E).copy(.72f), Color.Transparent))))

        Column(
            Modifier.align(Alignment.TopStart).padding(start = edge, top = if (compact) 22.dp else 34.dp)
                .widthIn(max = maxWidth * .70f),
            verticalArrangement = Arrangement.spacedBy(if (compact) 8.dp else 12.dp)
        ) {
            Text("KIDS  •  STORYBOOK", color = StoryMint, fontSize = 13.sp, fontWeight = FontWeight.Bold, letterSpacing = 3.sp)
            Text("THE TINY LIGHTHOUSE", color = StoryCream, fontSize = if (compact) 34.sp else 48.sp,
                fontWeight = FontWeight.Black, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("A small lighthouse keeper learns that the sea sometimes needs a friend to hold the lamp.",
                color = Color(0xFFF1DCC5), fontSize = if (compact) 14.sp else 18.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("AGES 4–7", color = StoryMint, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                Text("READ ALOUD", color = StoryCream, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                Text("12 STORIES", color = StoryCream, fontSize = 13.sp, fontWeight = FontWeight.Bold)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                StoryButton("Read", Ic.Play) { selected?.hero?.onPlay?.invoke() }
                StoryButton("More", Ic.Info, filled = false) { selected?.hero?.onInfo?.invoke() }
            }
        }

        Column(Modifier.align(Alignment.TopStart).padding(start = edge, top = if (compact) maxHeight * .47f else maxHeight * .45f).fillMaxWidth()) {
            Text("Story Trails  ›", color = StoryCream, fontSize = 23.sp, fontWeight = FontWeight.Black)
            Spacer(Modifier.height(10.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(end = 36.dp)) {
                itemsIndexed(trails) { _, pair ->
                    StoryTrailCard(pair.first, pair.second, pair.first == trail) { trail = pair.first }
                }
            }
            Spacer(Modifier.height(16.dp))
            Text("Stories in $trail", color = StoryCream, fontSize = 16.sp, fontWeight = FontWeight.Bold)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(vertical = 8.dp)) {
                itemsIndexed(trailStories) { _, story -> StoryCard(story) { selected = story } }
            }
        }

        Sidebar(section = Section.KIDS, compact = compact, topPad = if (compact) 22.dp else 34.dp, rail = rail,
            onSection = onSection, onSearch = onSearch, onLiveHub = {}, onChannels247 = onChannels247,
            onSettings = onSettings, onExit = onExit)
    }
}

@Composable
private fun StoryTrailCard(label: String, color: Color, selected: Boolean, onClick: () -> Unit) {
    var focused by remember(label) { mutableStateOf(false) }
    Box(Modifier.width(180.dp).height(92.dp).clip(RoundedCornerShape(12.dp))
        .background(Brush.linearGradient(listOf(color, color.copy(alpha = .38f))))
        .border(if (focused || selected) 4.dp else 1.dp, if (focused) Color.White else color, RoundedCornerShape(12.dp))
        .onFocusChanged { focused = it.isFocused }.focusable().clickable(onClick = onClick)
        .onKeyEvent { e -> if (e.type == KeyEventType.KeyDown && (e.key == Key.DirectionCenter || e.key == Key.Enter)) { onClick(); true } else false }
        .padding(14.dp), contentAlignment = Alignment.BottomStart) {
        Text(label, color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.Black)
    }
}

@Composable
private fun StoryCard(tile: Tile, onFocus: () -> Unit) {
    var focused by remember(tile.key) { mutableStateOf(false) }
    Box(Modifier.width(150.dp).height(190.dp).clip(RoundedCornerShape(10.dp))
        .background(BX.Panel).border(if (focused) 5.dp else 1.dp, if (focused) StoryMint else Color(0xFF684329), RoundedCornerShape(10.dp))
        .onFocusChanged { focused = it.isFocused; if (it.isFocused) onFocus() }.focusable().clickable(onClick = tile.onClick),
        contentAlignment = Alignment.BottomStart) {
        tile.imageUrl?.let { AsyncImage(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
        Box(Modifier.fillMaxWidth().height(68.dp).align(Alignment.BottomStart).background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(.9f)))))
        Text(tile.title, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(10.dp))
    }
}

@Composable
private fun StoryButton(label: String, icon: Ic, filled: Boolean = true, onClick: () -> Unit) {
    Row(Modifier.height(48.dp).clip(RoundedCornerShape(24.dp)).background(if (filled) Color(0xFFFFD166) else Color.White.copy(.2f)).clickable(onClick = onClick).padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
        DrawIcon(icon, 20.dp, if (filled) Color(0xFF251509) else Color.White)
        Spacer(Modifier.width(8.dp))
        Text(label, color = if (filled) Color(0xFF251509) else Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
    }
}
