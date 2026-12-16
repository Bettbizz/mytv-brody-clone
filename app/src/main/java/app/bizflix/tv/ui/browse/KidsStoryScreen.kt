package app.bizflix.tv.ui.browse

import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.size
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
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
private val BedLavender = Color(0xFFC5C2FF)
private val BedGold = Color(0xFFFFE29A)
private val BedText = Color(0xFFF4F1FF)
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
    val mode = rememberKidsMode()
    if (mode == KidsMode.BEDTIME) {
        KidsBedtimeScreen(
            trails = trails,
            onSection = onSection,
            onSearch = onSearch,
            onChannels247 = onChannels247,
            onSettings = onSettings,
            onExit = onExit,
            modifier = modifier
        )
        return
    }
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

/**
 * Evening version of the Kids home: a calmer midnight composition with the wind-down
 * timer, Bedtime Story picks only, and no rotation/autoplay. Reverts to [KidsStoryScreen]
 * automatically once the clock leaves the bedtime window.
 */
@Composable
private fun KidsBedtimeScreen(
    trails: List<RowSpec>,
    onSection: (Section) -> Unit,
    onSearch: () -> Unit,
    onChannels247: () -> Unit,
    onSettings: () -> Unit,
    onExit: () -> Unit,
    modifier: Modifier = Modifier
) {
    val calmRow = trails.firstOrNull { it.id == "kids_bedtime" } ?: trails.firstOrNull()
    val stories = calmRow?.tiles.orEmpty()
    var selectedStoryKey by remember { mutableStateOf<String?>(null) }
    val heroTile = stories.firstOrNull { it.key == selectedStoryKey } ?: stories.firstOrNull()
    val readRequester = remember { FocusRequester() }
    val firstStoryRequester = remember { FocusRequester() }
    val hasStories = stories.isNotEmpty()

    LaunchedEffect(Unit) {
        repeat(12) {
            if (runCatching { readRequester.requestFocus() }.isSuccess) return@LaunchedEffect
            kotlinx.coroutines.delay(80)
        }
    }

    BoxWithConstraints(modifier.fillMaxSize().background(Color(0xFF080D22))) {
        val compact = maxHeight < 620.dp
        val rail = if (compact) 74.dp else 90.dp
        val topPad = if (compact) 18.dp else 30.dp

        Box(
            Modifier.fillMaxSize().background(
                Brush.linearGradient(listOf(Color(0xFF171F4D), Color(0xFF070A18)))
            )
        )
        Box(
            Modifier.fillMaxWidth().height(maxHeight * .55f).background(
                Brush.verticalGradient(listOf(Color(0xFF343C8C).copy(alpha = .58f), Color.Transparent))
            )
        )
        Canvas(Modifier.fillMaxSize()) {
            val stars = listOf(
                0.34f to 0.10f, 0.48f to 0.18f, 0.62f to 0.08f, 0.73f to 0.22f,
                0.86f to 0.12f, 0.94f to 0.30f, 0.41f to 0.30f, 0.68f to 0.34f
            )
            val radius = if (compact) 2f else 3f
            stars.forEachIndexed { i, (x, y) ->
                drawCircle(
                    color = Color(0xFFFFF3C4).copy(alpha = if (i % 2 == 0) .65f else .38f),
                    radius = if (i % 3 == 0) radius * 1.3f else radius,
                    center = Offset(size.width * x, size.height * y)
                )
            }
        }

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
                    "WIND DOWN · SHORT STORIES",
                    color = BedLavender,
                    fontSize = if (compact) 11.sp else 13.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 2.sp
                )
                Spacer(Modifier.height(if (compact) 4.dp else 8.dp))
                Text(
                    text = heroTile?.title ?: "Bedtime Stories",
                    color = BedText,
                    fontSize = if (compact) 28.sp else 42.sp,
                    fontWeight = FontWeight.Black,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = heroTile?.hero?.overview?.takeIf { it.isNotBlank() }
                        ?: "A calm story to wind down, then lights out.",
                    color = Color(0xFFD8D5F5),
                    fontSize = if (compact) 13.sp else 17.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(if (compact) 5.dp else 8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "${stories.size} BEDTIME STORIES",
                        color = BedLavender,
                        fontSize = if (compact) 11.sp else 13.sp,
                        fontWeight = FontWeight.Bold
                    )
                    heroTile?.hero?.meta?.take(2)?.forEach { tag ->
                        Text(tag, color = BedText, fontSize = if (compact) 11.sp else 13.sp, fontWeight = FontWeight.Bold)
                    }
                }
                Spacer(Modifier.height(if (compact) 8.dp else 12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    StoryButton(
                        label = "Read",
                        icon = Ic.Play,
                        filled = true,
                        compact = compact,
                        filledColor = BedGold,
                        contentColor = Color(0xFF1B1730),
                        modifier = Modifier
                            .focusRequester(readRequester)
                            .focusProperties { if (hasStories) down = firstStoryRequester },
                        onClick = { heroTile?.hero?.onPlay?.invoke() }
                    )
                    StoryButton(
                        label = "More",
                        icon = Ic.Info,
                        filled = false,
                        compact = compact,
                        modifier = Modifier.focusProperties { if (hasStories) down = firstStoryRequester },
                        onClick = { heroTile?.hero?.onInfo?.invoke() }
                    )
                    Spacer(Modifier.width(if (compact) 2.dp else 8.dp))
                    BedtimeTimerCard(compact)
                }

                Spacer(Modifier.weight(1f))

                Text(
                    "Bedtime Stories",
                    color = BedText,
                    fontSize = if (compact) 19.sp else 23.sp,
                    fontWeight = FontWeight.Black
                )
                Text(
                    "Quiet picks at a gentle pace",
                    color = BedLavender.copy(alpha = .85f),
                    fontSize = if (compact) 11.sp else 13.sp
                )
                Spacer(Modifier.height(if (compact) 6.dp else 10.dp))
                Row(
                    Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(if (compact) 10.dp else 12.dp)
                ) {
                    stories.forEachIndexed { index, story ->
                        StoryCard(
                            tile = story,
                            compact = compact,
                            focusColor = BedLavender,
                            idleColor = Color(0xFF343C70),
                            modifier = Modifier
                                .then(if (index == 0) Modifier.focusRequester(firstStoryRequester) else Modifier)
                                .focusProperties { up = readRequester },
                            onFocus = { selectedStoryKey = story.key }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun BedtimeTimerCard(compact: Boolean) {
    val context = LocalContext.current
    val remaining = rememberBedtimeRemaining()
    val total = KidsBedtime.sessionTotalMs(context).coerceAtLeast(1L)
    val fraction = (remaining.toFloat() / total.toFloat()).coerceIn(0f, 1f)
    val minutes = ((remaining + 59_999L) / 60_000L).toInt().coerceAtLeast(0)
    val status = if (remaining > 0L) "$minutes min left tonight" else "Lights out"
    Row(
        Modifier
            .clip(RoundedCornerShape(22.dp))
            .background(Color(0xFF1B2356).copy(alpha = .88f))
            .border(1.dp, BedLavender.copy(alpha = .5f), RoundedCornerShape(22.dp))
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(if (compact) 40.dp else 48.dp), contentAlignment = Alignment.Center) {
            Canvas(Modifier.fillMaxSize()) {
                val width = if (compact) 4f else 5f
                val stroke = Stroke(width = width)
                val inset = width / 2f
                val arcSize = Size(size.width - width, size.height - width)
                val topLeft = Offset(inset, inset)
                drawArc(
                    color = Color(0xFF3B458C),
                    startAngle = -90f,
                    sweepAngle = 360f,
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = stroke
                )
                if (fraction > 0f) {
                    drawArc(
                        color = BedGold,
                        startAngle = -90f,
                        sweepAngle = 360f * fraction,
                        useCenter = false,
                        topLeft = topLeft,
                        size = arcSize,
                        style = stroke
                    )
                }
            }
            Text(
                "${minutes}m",
                color = BedText,
                fontSize = if (compact) 11.sp else 13.sp,
                fontWeight = FontWeight.Black
            )
        }
        Spacer(Modifier.width(10.dp))
        Column {
            Text(
                "WIND-DOWN TIMER",
                color = BedLavender,
                fontSize = if (compact) 9.sp else 10.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.4.sp
            )
            Text(
                status,
                color = BedText,
                fontSize = if (compact) 13.sp else 15.sp,
                fontWeight = FontWeight.Bold
            )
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
    focusColor: Color = StoryMint,
    idleColor: Color = Color(0xFF684329),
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
                color = if (focused) focusColor else idleColor,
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
    filledColor: Color = Color(0xFFFFD166),
    contentColor: Color = Color(0xFF251509),
    onClick: () -> Unit
) {
    var focused by remember(label) { mutableStateOf(false) }
    Row(
        modifier
            .height(if (compact) 42.dp else 48.dp)
            .clip(RoundedCornerShape(24.dp))
            .background(
                when {
                    filled -> filledColor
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
        DrawIcon(icon, if (compact) 18.dp else 20.dp, if (filled) contentColor else Color.White)
        Spacer(Modifier.width(8.dp))
        Text(
            label,
            color = if (filled) contentColor else Color.White,
            fontSize = if (compact) 14.sp else 16.sp,
            fontWeight = FontWeight.Bold
        )
    }
}
