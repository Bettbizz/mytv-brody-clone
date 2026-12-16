package app.bizflix.tv.ui.browse

import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.bizflix.tv.ui.theme.BX
import app.bizflix.tv.ui.theme.DrawIcon
import app.bizflix.tv.ui.theme.Ic
import coil.compose.AsyncImage
import kotlin.math.cos
import kotlin.math.sin

private val StoryCream = Color(0xFFFFEAC2)
private val StoryMint = Color(0xFF71E0B1)
private val BedLavender = Color(0xFFC5C2FF)
private val BedGold = Color(0xFFFFE29A)
private val BedText = Color(0xFFF4F1FF)
private val KidsWordColors = listOf(
    Color(0xFFFFD21F), Color(0xFFFF4F5E), Color(0xFFFF6A00), Color(0xFF59D43C)
)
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
    loading: Boolean = false,
    onSection: (Section) -> Unit,
    onSearch: () -> Unit,
    onChannels247: () -> Unit,
    onKids247: () -> Unit,
    onSettings: () -> Unit,
    onExit: () -> Unit,
    locked: Boolean = false,
    modifier: Modifier = Modifier
) {
    val allTrails = rows.filter { it.tiles.isNotEmpty() }
    val mode = rememberKidsMode()
    var showParentPin by remember { mutableStateOf(false) }
    val askParentUnlock: (() -> Unit)? = if (locked) ({ showParentPin = true }) else null

    if (mode == KidsMode.BEDTIME) {
        if (showParentPin) {
            ParentPinOverlay(
                onDismiss = { showParentPin = false },
                onUnlocked = { showParentPin = false }
            )
            return
        }
        KidsBedtimeScreen(
            onSection = onSection,
            onSearch = onSearch,
            onChannels247 = onChannels247,
            onSettings = onSettings,
            onExit = onExit,
            locked = locked,
            onParentUnlock = askParentUnlock,
            modifier = modifier
        )
        return
    }

    // Kids filters are real metadata filters over the safe TMDB story rows, except the
    // last chip which opens live Kids 24/7 channels.
    var kidsFilter by remember { mutableStateOf("ALL") }
    val trails = remember(allTrails, kidsFilter) {
        if (kidsFilter == "ALL") {
            allTrails
        } else {
            allTrails.map { row ->
                row.copy(
                    tiles = row.tiles.filter { tile ->
                        tile.hero.genres.any { g -> g.equals(kidsFilter, ignoreCase = true) }
                    }
                )
            }.filter { it.tiles.isNotEmpty() }
        }
    }
    var selectedTrailId by remember { mutableStateOf(allTrails.firstOrNull()?.id) }
    val activeRow = trails.firstOrNull { it.id == selectedTrailId } ?: trails.firstOrNull()
    val trailStories = activeRow?.tiles.orEmpty()
    var selectedStoryKey by remember { mutableStateOf<String?>(null) }
    val heroTile = trailStories.firstOrNull { it.key == selectedStoryKey } ?: trailStories.firstOrNull()

    val readRequester = remember { FocusRequester() }
    val chipRequester = remember { FocusRequester() }
    val selectedTrailRequester = remember { FocusRequester() }
    val hasTrails = trails.isNotEmpty()

    // One shared clock drives every ambient animation, read inside draw/layer lambdas
    // so the heavy children don't recompose each frame.
    val ambient = rememberInfiniteTransition(label = "kidsAmbient")
    val pulseState = ambient.animateFloat(
        initialValue = 0.45f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1200, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "pulse"
    )
    val spinState = ambient.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(16000, easing = LinearEasing)),
        label = "spin"
    )

    if (showParentPin) {
        ParentPinOverlay(
            onDismiss = { showParentPin = false },
            onUnlocked = { showParentPin = false }
        )
        return
    }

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
        KidsMagicBackdrop()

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
                onExit = onExit,
                locked = locked,
                onParentUnlock = askParentUnlock
            )

            Column(
                Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .padding(start = if (compact) 22.dp else 32.dp, end = 28.dp, top = topPad, bottom = 14.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        KidsAnimatedWordmark(word = "KIDS", compact = compact)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                Modifier
                                    .size(if (compact) 7.dp else 9.dp)
                                    .graphicsLayer { val p = pulseState.value; scaleX = p; scaleY = p; alpha = p }
                                    .clip(CircleShape)
                                    .background(StoryMint)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                "STORYBOOK",
                                color = StoryMint,
                                fontSize = if (compact) 11.sp else 13.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 3.sp
                            )
                        }
                    }
                    StoryOrbitBadge(
                        heroKey = heroTile?.key ?: "storybook",
                        compact = compact,
                        spinState = spinState,
                        pulseState = pulseState
                    )
                }
                Spacer(Modifier.height(if (compact) 4.dp else 8.dp))
                Crossfade(targetState = heroTile, animationSpec = tween(280), label = "kidsHero") { tile ->
                    Column {
                        Text(
                            text = tile?.title ?: "Storybook",
                            color = StoryCream,
                            fontSize = if (compact) 28.sp else 42.sp,
                            fontWeight = FontWeight.Black,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = tile?.hero?.overview?.takeIf { it.isNotBlank() }
                                ?: "Pick a Story Trail below and choose a story to read together.",
                            color = Color(0xFFF1DCC5),
                            fontSize = if (compact) 13.sp else 17.sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(Modifier.height(if (compact) 5.dp else 8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("${trailStories.size} STORIES", color = StoryMint, fontSize = if (compact) 11.sp else 13.sp, fontWeight = FontWeight.Bold)
                            tile?.hero?.meta?.take(2)?.forEach { tag ->
                                Text(tag, color = StoryCream, fontSize = if (compact) 11.sp else 13.sp, fontWeight = FontWeight.Bold)
                            }
                        }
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
                            .focusProperties { down = chipRequester },
                        onClick = { heroTile?.hero?.onPlay?.invoke() }
                    )
                    StoryButton(
                        label = "More",
                        icon = Ic.Info,
                        filled = false,
                        compact = compact,
                        modifier = Modifier.focusProperties { down = chipRequester },
                        onClick = { heroTile?.hero?.onInfo?.invoke() }
                    )
                }
                Spacer(Modifier.height(if (compact) 10.dp else 16.dp))

                // Kids filter chips: metadata genres that really filter the stories below,
                // plus a live Kids 24/7 shortcut at the end.
                Row(
                    Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(if (compact) 8.dp else 10.dp)
                ) {
                    val chipLabels = listOf("ALL", "ANIMATION", "FAMILY", "COMEDY", "ADVENTURE")
                    val chipAccents = listOf(
                        Color(0xFFFFD166), Color(0xFF71E0B1), Color(0xFF8FD3FF),
                        Color(0xFFD0A8FF), Color(0xFFFFB35C)
                    )
                    chipLabels.forEachIndexed { index, label ->
                        KidsFilterChip(
                            label = label,
                            selected = kidsFilter == label,
                            accent = chipAccents[index % chipAccents.size],
                            compact = compact,
                            modifier = Modifier
                                .then(if (index == 0) Modifier.focusRequester(chipRequester) else Modifier)
                                .focusProperties {
                                    up = readRequester
                                    down = if (hasTrails) selectedTrailRequester else chipRequester
                                }
                        ) {
                            kidsFilter = label
                            selectedTrailId = null
                            selectedStoryKey = null
                        }
                    }
                    KidsFilterChip(
                        label = "KIDS 24/7",
                        selected = false,
                        accent = Color(0xFFFF6F91),
                        compact = compact,
                        pulseState = pulseState,
                        modifier = Modifier.focusProperties { up = readRequester },
                        onClick = onKids247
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
                if (!hasTrails) {
                    Text(
                        if (loading && allTrails.isEmpty()) "Loading stories..." else "No stories in this filter yet.",
                        color = Color(0xFFE9CDAF),
                        fontSize = if (compact) 14.sp else 17.sp,
                        fontWeight = FontWeight.Medium
                    )
                } else {
                    // Non-lazy row keeps every trail focusable target attached, so the
                    // explicit chip -> Trails link is always safe to resolve.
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
                                pulseState = pulseState,
                                modifier = Modifier
                                    .then(if (row.id == activeRow?.id) Modifier.focusRequester(selectedTrailRequester) else Modifier)
                                    .focusProperties { up = chipRequester },
                                onClick = {
                                    selectedTrailId = row.id
                                    selectedStoryKey = row.tiles.firstOrNull()?.key
                                }
                            )
                        }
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
 * Soft animated storybook backdrop: drifting warm glows, slow clouds and twinkling stars.
 * Reads the animation state only inside the draw pass so it never recomposes the screen.
 */
@Composable
private fun KidsMagicBackdrop() {
    val transition = rememberInfiniteTransition(label = "kidsBackdrop")
    val driftState = transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(20000, easing = LinearEasing), RepeatMode.Restart),
        label = "drift"
    )
    val twinkleState = transition.animateFloat(
        initialValue = 0.35f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1500, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "twinkle"
    )
    Canvas(Modifier.fillMaxSize()) {
        val drift = driftState.value
        val twinkle = twinkleState.value
        val w = size.width
        val h = size.height

        // Drifting colour glows.
        drawCircle(
            color = Color(0xFFFFB35C).copy(alpha = 0.10f * twinkle),
            radius = w * 0.28f,
            center = Offset(w * (((drift * 2f) % 1.2f) - 0.1f), h * 0.22f)
        )
        drawCircle(
            color = Color(0xFF71E0B1).copy(alpha = 0.08f * twinkle),
            radius = w * 0.22f,
            center = Offset(w * (1.05f - drift * 0.6f), h * 0.78f)
        )
        drawCircle(
            color = Color(0xFFE584A4).copy(alpha = 0.07f),
            radius = w * 0.18f,
            center = Offset(w * (0.35f + drift * 0.5f), h * 0.92f)
        )

        // Soft clouds sliding across the top.
        val clouds = listOf(0.08f to 0.18f, 0.55f to 0.34f, 0.76f to 0.62f)
        clouds.forEachIndexed { i, (bx, by) ->
            val cx = (((bx + drift * (0.10f + i * 0.03f)) % 1.15f) - 0.08f) * w
            val cy = by * h
            val c = Color(0xFFFFE9D0).copy(alpha = 0.055f)
            drawCircle(c, radius = 66f * density, center = Offset(cx, cy))
            drawCircle(c, radius = 48f * density, center = Offset(cx - 58f * density, cy + 12f * density))
            drawCircle(c, radius = 42f * density, center = Offset(cx + 62f * density, cy + 14f * density))
        }

        // Twinkling story stars.
        val stars = listOf(
            0.10f to 0.14f, 0.22f to 0.32f, 0.78f to 0.12f, 0.90f to 0.42f,
            0.62f to 0.08f, 0.48f to 0.50f, 0.94f to 0.82f, 0.70f to 0.92f,
            0.15f to 0.78f, 0.55f to 0.70f
        )
        stars.forEachIndexed { i, (x, y) ->
            val phase = (drift + i * 0.11f) % 1f
            val tw = 0.35f + 0.65f * kotlin.math.abs(sin(phase * 6.283f * 3f + i))
            val r = (if (i % 3 == 0) 5.5f else 3.2f) * density
            val cx = w * x + sin(phase * 6.283f * 2f + i) * 18f * density
            val cy = h * y + cos(phase * 6.283f * 2f + i) * 14f * density
            drawCircle(color = Color(0xFFFFF3C4).copy(alpha = 0.30f * tw), radius = r * 2.2f, center = Offset(cx, cy))
            drawCircle(color = Color(0xFFFFF6D8).copy(alpha = 0.85f * tw), radius = r * 0.65f, center = Offset(cx, cy))
        }
    }
}

/** Per-letter bouncing KIDS wordmark; keeps the colourful identity but feels alive. */
@Composable
private fun KidsAnimatedWordmark(word: String, compact: Boolean) {
    val transition = rememberInfiniteTransition(label = "kidsWordmark")
    val phaseState = transition.animateFloat(
        initialValue = 0f,
        targetValue = 6.2832f,
        animationSpec = infiniteRepeatable(tween(2200, easing = LinearEasing)),
        label = "wordPhase"
    )
    Row(verticalAlignment = Alignment.CenterVertically) {
        word.forEachIndexed { index, char ->
            val color = KidsWordColors[index % KidsWordColors.size]
            Text(
                char.toString(),
                color = color,
                fontSize = if (compact) 29.sp else 42.sp,
                fontWeight = FontWeight.Black,
                modifier = Modifier
                    .graphicsLayer {
                        val p = phaseState.value + index * 1.15f
                        val lift = sin(p)
                        translationY = -lift * 4.dp.toPx()
                        rotationZ = sin(p * 0.7f) * 3.5f + ((index % 3) - 1) * 2.5f
                        scaleX = 1f + 0.05f * lift
                        scaleY = 1f + 0.05f * lift
                    }
                    .padding(horizontal = if (compact) 1.dp else 2.dp)
            )
        }
    }
}

/** Small interactive story badge: orbiting sparkles + pulsing core that reacts to the hero title. */
@Composable
private fun StoryOrbitBadge(
    heroKey: String,
    compact: Boolean,
    spinState: State<Float>,
    pulseState: State<Float>
) {
    val size = if (compact) 66.dp else 86.dp
    val seed = (heroKey.hashCode() and 0x7fffffff) % 360
    val palette = listOf(Color(0xFFFFD166), Color(0xFFFF7F77), Color(0xFF71E0B1), Color(0xFF8FD3FF), Color(0xFFD0A8FF))
    Canvas(Modifier.size(size)) {
        val pulse = pulseState.value
        val spin = spinState.value + seed
        val radius = this.size.minDimension / 2f
        val c = Offset(this.size.width / 2f, this.size.height / 2f)

        // Soft pulsing halo.
        drawCircle(Color(0xFFFFD166).copy(alpha = 0.12f * pulse), radius = radius * 0.96f, center = c)
        drawCircle(Color(0xFFFFEAC2).copy(alpha = 0.55f), radius = radius * 0.46f, center = c, style = Stroke(width = 2.2f * density))
        drawCircle(Color(0xFFFFD166).copy(alpha = 0.14f), radius = radius * 0.44f, center = c)

        // Orbiting story sparkles.
        palette.forEachIndexed { i, color ->
            val angle = Math.toRadians((spin + i * 72f).toDouble())
            val orbit = radius * 0.84f
            val p = Offset(c.x + cos(angle).toFloat() * orbit, c.y + sin(angle).toFloat() * orbit)
            val r = (if (i % 2 == 0) 5.2f else 3.8f) * density
            drawCircle(color.copy(alpha = 0.35f), radius = r * 2f, center = p)
            drawCircle(color, radius = r, center = p)
        }

        // Center twinkle star.
        val twinkle = 0.75f + 0.25f * pulse
        val arm = radius * 0.30f * twinkle
        drawLine(Color(0xFFFFF6D8), Offset(c.x - arm, c.y), Offset(c.x + arm, c.y), strokeWidth = 3f * density)
        drawLine(Color(0xFFFFF6D8), Offset(c.x, c.y - arm), Offset(c.x, c.y + arm), strokeWidth = 3f * density)
        val diag = arm * 0.48f
        drawLine(Color(0xFFFFD166), Offset(c.x - diag, c.y - diag), Offset(c.x + diag, c.y + diag), strokeWidth = 1.6f * density)
        drawLine(Color(0xFFFFD166), Offset(c.x - diag, c.y + diag), Offset(c.x + diag, c.y - diag), strokeWidth = 1.6f * density)
        drawCircle(Color(0xFFFFF6D8), radius = 3.6f * density, center = c)
    }
}

/** D-pad friendly full-screen PIN pad shown behind the locked sidebar's Parent entry. */
@Composable
private fun ParentPinOverlay(
    onDismiss: () -> Unit,
    onUnlocked: () -> Unit
) {
    val context = LocalContext.current
    var pin by remember { mutableStateOf("") }
    var error by remember { mutableStateOf(false) }
    var completed by remember { mutableStateOf(false) }
    var firstKeyFocused by remember { mutableStateOf(false) }
    val firstKey = remember { FocusRequester() }
    BackHandler { onDismiss() }
    // Same window as the app, so focus lands immediately; keep asking until the keypad
    // really owns focus, otherwise the first D-pad press could go nowhere.
    LaunchedEffect(Unit) {
        repeat(40) {
            if (firstKeyFocused) return@LaunchedEffect
            runCatching { firstKey.requestFocus() }
            kotlinx.coroutines.delay(60)
        }
    }

    // Remove the overlay locally as soon as the fourth digit is accepted. This avoids
    // leaving the keypad visible for a frame while the parent recomposes from KidsLock.
    if (completed) return

    fun press(key: String) {
        if (error) error = false
        when (key) {
            "Del" -> pin = pin.dropLast(1)
            else -> {
                if (pin.length >= 4) return
                val next = pin + key
                pin = next
                if (next.length == 4) {
                    if (KidsLock.verifyPin(context, next)) {
                        completed = true
                        onUnlocked()
                        KidsLock.setLocked(context, false)
                    } else {
                        error = true
                        pin = ""
                    }
                }
            }
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(Color(0xFF1B2148), Color(0xFF070A1C)))),
        contentAlignment = Alignment.Center
    ) {
        Column(
            Modifier
                .clip(RoundedCornerShape(22.dp))
                .background(Color(0xFF161B38))
                .border(2.dp, BedLavender, RoundedCornerShape(22.dp))
                .padding(horizontal = 28.dp, vertical = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text("Parent unlock", color = BedText, fontSize = 26.sp, fontWeight = FontWeight.Black)
            Spacer(Modifier.height(6.dp))
            Text(
                if (error) "Wrong PIN. Try again." else "Enter the 4-digit PIN",
                color = if (error) Color(0xFFFF8C8C) else BedLavender,
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium
            )
            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                repeat(4) { i ->
                    Box(
                        Modifier
                            .size(20.dp)
                            .clip(CircleShape)
                            .background(if (i < pin.length) BedGold else Color(0xFF343B6C))
                            .border(2.dp, if (i < pin.length) BedGold else Color(0xFF4B538A), CircleShape)
                    )
                }
            }
            Spacer(Modifier.height(18.dp))
            val keys = listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "Del", "0", "Cancel")
            keys.chunked(3).forEachIndexed { rowIndex, rowKeys ->
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    rowKeys.forEachIndexed { colIndex, key ->
                        PinKey(
                            label = key,
                            modifier = Modifier.then(
                                if (rowIndex == 0 && colIndex == 0) Modifier.focusRequester(firstKey) else Modifier
                            ),
                            onFocusChange = if (rowIndex == 0 && colIndex == 0) {
                                { focusedNow -> firstKeyFocused = focusedNow }
                            } else null
                        ) {
                            if (key == "Cancel") onDismiss() else press(key)
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
            }
        }
    }
}

@Composable
private fun PinKey(
    label: String,
    modifier: Modifier = Modifier,
    onFocusChange: ((Boolean) -> Unit)? = null,
    onClick: () -> Unit
) {
    var focused by remember(label) { mutableStateOf(false) }
    val scale by animateFloatAsState(if (focused) 1.08f else 1f, tween(140), label = "pinKeyScale")
    Box(
        modifier
            .size(width = 86.dp, height = 52.dp)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .clip(RoundedCornerShape(12.dp))
            .background(if (focused) BedGold else Color(0xFF2A3160))
            .border(if (focused) 2.dp else 1.dp, if (focused) Color.White else Color(0xFF444C86), RoundedCornerShape(12.dp))
            .onFocusChanged {
                focused = it.isFocused
                onFocusChange?.invoke(it.isFocused)
            }
            .onKeyEvent { event ->
                if (event.key == Key.DirectionCenter || event.key == Key.Enter) {
                    if (event.type == KeyEventType.KeyDown) onClick()
                    true
                } else false
            }
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(
            label,
            color = if (focused) Color(0xFF251509) else BedText,
            fontSize = if (label.length > 1) 16.sp else 22.sp,
            fontWeight = FontWeight.Black
        )
    }
}

/**
 * Evening version of the Kids home: intentionally empty except for the countdown to
 * 06:00. No rows, no stories, no autoplay; reverts to [KidsStoryScreen] automatically
 * once the clock leaves the bedtime window.
 */
@Composable
private fun KidsBedtimeScreen(
    onSection: (Section) -> Unit,
    onSearch: () -> Unit,
    onChannels247: () -> Unit,
    onSettings: () -> Unit,
    onExit: () -> Unit,
    locked: Boolean = false,
    onParentUnlock: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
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
            Modifier.fillMaxWidth().height(maxHeight * .6f).background(
                Brush.verticalGradient(listOf(Color(0xFF343C8C).copy(alpha = .58f), Color.Transparent))
            )
        )
        Canvas(Modifier.fillMaxSize()) {
            val stars = listOf(
                0.28f to 0.12f, 0.40f to 0.22f, 0.55f to 0.10f, 0.68f to 0.24f,
                0.80f to 0.14f, 0.90f to 0.30f, 0.35f to 0.36f, 0.62f to 0.38f,
                0.74f to 0.08f, 0.46f to 0.06f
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
                onExit = onExit,
                locked = locked,
                onParentUnlock = onParentUnlock
            )

            Column(
                Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .padding(start = if (compact) 22.dp else 32.dp, end = 28.dp, top = topPad, bottom = 14.dp)
            ) {
                KidsAnimatedWordmark(word = "KIDS", compact = compact)
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        BedtimeCountdown(compact)
                        Spacer(Modifier.height(if (compact) 20.dp else 30.dp))
                        Text(
                            "BEDTIME MODE",
                            color = BedLavender,
                            fontSize = if (compact) 12.sp else 14.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 3.sp
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "Time to wind down",
                            color = BedText,
                            fontSize = if (compact) 28.sp else 42.sp,
                            fontWeight = FontWeight.Black
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            "Bedtime ends at 6:00 AM",
                            color = Color(0xFFD8D5F5),
                            fontSize = if (compact) 14.sp else 17.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun BedtimeCountdown(compact: Boolean) {
    val remaining = rememberBedtimeRemaining()
    val total = KidsBedtime.BEDTIME_WINDOW_MS.toFloat().coerceAtLeast(1f)
    val fraction = (remaining.toFloat() / total).coerceIn(0f, 1f)
    val totalMinutes = ((remaining + 59_999L) / 60_000L).toInt().coerceAtLeast(0)
    val hours = totalMinutes / 60
    val minutes = totalMinutes % 60
    val label = if (hours > 0) "${hours}h ${minutes}m" else "${minutes}m"
    val ringSize = if (compact) 150.dp else 210.dp
    Box(Modifier.size(ringSize), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val width = if (compact) 9f else 12f
            val stroke = Stroke(width = width)
            val inset = width / 2f
            val arcSize = Size(size.width - width, size.height - width)
            val topLeft = Offset(inset, inset)
            drawArc(
                color = Color(0xFF303A7A),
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
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                label,
                color = BedText,
                fontSize = if (compact) 30.sp else 40.sp,
                fontWeight = FontWeight.Black
            )
            Text(
                "until morning",
                color = BedLavender,
                fontSize = if (compact) 11.sp else 13.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.2.sp
            )
        }
    }
}

@Composable
private fun KidsFilterChip(
    label: String,
    selected: Boolean,
    accent: Color,
    compact: Boolean,
    modifier: Modifier = Modifier,
    pulseState: State<Float>? = null,
    onClick: () -> Unit
) {
    var focused by remember(label) { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (focused) 1.09f else if (selected) 1.03f else 1f,
        animationSpec = tween(160, easing = FastOutSlowInEasing),
        label = "filterChipScale"
    )
    Row(
        modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .height(if (compact) 36.dp else 44.dp)
            .clip(RoundedCornerShape(22.dp))
            .background(
                when {
                    selected -> Brush.linearGradient(listOf(accent, accent))
                    focused -> Brush.linearGradient(listOf(accent.copy(alpha = 0.82f), accent.copy(alpha = 0.82f)))
                    pulseState != null -> Brush.linearGradient(listOf(Color(0xFFFF6F91), Color(0xFFB44BC9)))
                    else -> Brush.linearGradient(
                        listOf(Color.White.copy(alpha = 0.12f), Color.White.copy(alpha = 0.05f))
                    )
                }
            )
            .border(
                width = if (focused) 2.5.dp else 1.dp,
                color = when {
                    focused -> Color.White
                    selected -> accent
                    else -> accent.copy(alpha = 0.55f)
                },
                shape = RoundedCornerShape(22.dp)
            )
            .onFocusChanged { focused = it.isFocused }
            .onKeyEvent { event ->
                if (event.key == Key.DirectionCenter || event.key == Key.Enter) {
                    if (event.type == KeyEventType.KeyDown) onClick()
                    true
                } else false
            }
            .clickable(onClick = onClick)
            .padding(horizontal = if (compact) 14.dp else 18.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        pulseState?.let { ps ->
            Box(
                Modifier
                    .padding(end = 8.dp)
                    .size(if (compact) 8.dp else 10.dp)
                    .graphicsLayer {
                        val p = ps.value
                        scaleX = 0.7f + 0.5f * p
                        scaleY = 0.7f + 0.5f * p
                        alpha = 0.55f + 0.45f * p
                    }
                    .clip(CircleShape)
                    .background(Color.White)
            )
        }
        Text(
            label,
            color = if (selected || focused) Color(0xFF23160B) else Color.White,
            fontSize = if (compact) 11.sp else 13.sp,
            fontWeight = FontWeight.Black,
            letterSpacing = 0.6.sp
        )
    }
}

@Composable
private fun StoryTrailCard(
    label: String,
    color: Color,
    selected: Boolean,
    compact: Boolean,
    pulseState: State<Float>,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    var focused by remember(label) { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (focused) 1.08f else if (selected) 1.03f else 1f,
        animationSpec = tween(180, easing = FastOutSlowInEasing),
        label = "trailScale"
    )
    val lift by animateFloatAsState(
        targetValue = if (focused) -6f else 0f,
        animationSpec = tween(180, easing = FastOutSlowInEasing),
        label = "trailLift"
    )
    val glow by animateFloatAsState(
        targetValue = if (focused) 1f else if (selected) 0.65f else 0.25f,
        animationSpec = tween(220),
        label = "trailGlow"
    )
    Box(
        modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                translationY = lift * density
            }
            .width(if (compact) 150.dp else 180.dp)
            .height(if (compact) 64.dp else 88.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(Brush.linearGradient(listOf(color, color.copy(alpha = .38f))))
            .border(
                width = if (focused || selected) (if (compact) 3.dp else 4.dp) else 1.dp,
                color = if (focused) Color.White else color.copy(alpha = 0.55f + 0.45f * glow),
                shape = RoundedCornerShape(12.dp)
            )
            .onFocusChanged { focused = it.isFocused }
            .onKeyEvent { event ->
                if (event.key == Key.DirectionCenter || event.key == Key.Enter) {
                    if (event.type == KeyEventType.KeyDown) onClick()
                    true
                } else false
            }
            .clickable(onClick = onClick)
            .padding(if (compact) 10.dp else 14.dp),
        contentAlignment = Alignment.BottomStart
    ) {
        // Ambient sparkle in the corner pulses with the shared clock.
        Box(
            Modifier
                .align(Alignment.TopEnd)
                .size(if (compact) 16.dp else 20.dp)
                .graphicsLayer {
                    val p = pulseState.value
                    alpha = 0.35f + 0.55f * glow * p
                    scaleX = 0.75f + 0.35f * p
                    scaleY = 0.75f + 0.35f * p
                }
                .clip(CircleShape)
                .background(Color.White.copy(alpha = 0.85f))
        )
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
    val scale by animateFloatAsState(
        targetValue = if (focused) 1.08f else 1f,
        animationSpec = tween(180, easing = FastOutSlowInEasing),
        label = "storyScale"
    )
    val imageZoom by animateFloatAsState(
        targetValue = if (focused) 1.14f else 1f,
        animationSpec = tween(420, easing = FastOutSlowInEasing),
        label = "storyImageZoom"
    )
    val borderWidth by animateFloatAsState(
        targetValue = if (focused) (if (compact) 4f else 5f) else 1f,
        animationSpec = tween(150),
        label = "storyBorder"
    )
    Box(
        modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .width(if (compact) 112.dp else 150.dp)
            .height(if (compact) 150.dp else 200.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(BX.Panel)
            .border(
                width = borderWidth.dp,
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
            AsyncImage(
                it,
                null,
                Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        scaleX = imageZoom
                        scaleY = imageZoom
                    },
                contentScale = ContentScale.Crop
            )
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
    val scale by animateFloatAsState(
        targetValue = if (focused) 1.08f else 1f,
        animationSpec = tween(160, easing = FastOutSlowInEasing),
        label = "storyButtonScale"
    )
    Row(
        modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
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
                if (event.key == Key.DirectionCenter || event.key == Key.Enter) {
                    if (event.type == KeyEventType.KeyDown) onClick()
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
