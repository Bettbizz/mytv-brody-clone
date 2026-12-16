package app.bizflix.tv.ui.browse

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.foundation.focusable
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.key
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import coil.compose.AsyncImage
import app.bizflix.tv.tmdb.TmdbApi
import app.bizflix.tv.ui.theme.BX
import app.bizflix.tv.ui.theme.DrawIcon
import app.bizflix.tv.ui.theme.Ic
import app.bizflix.tv.ui.theme.PillButton
import app.bizflix.tv.ui.theme.SkeletonBox
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Only these rows are allowed to re-point the full-screen backdrop. The backdrop is a w1280
 * bitmap (TMDB fetch + decode + a full-screen Crossfade), and moving it for every row made
 * browsing feel like the picture never stopped changing. Trending and Continue Watching are the
 * two rows the viewer browses by art, so they keep the cinematic effect; everywhere else the
 * backdrop stays put while the billboard text still follows focus.
 */
private val BACKDROP_ROWS = setOf("trending", "continue")

private val SIDEBAR_ACCENTS = mapOf(
    "Search" to Color(0xFF58C7FF),
    "Home" to Color(0xFFFF4F81),
    "Browse" to Color(0xFFFFB84D),
    "Animation" to Color(0xFFB57CFF),
    "Kids" to Color(0xFF43E0B5),
    "Live TV" to Color(0xFFFF5C5C),
    "My List" to Color(0xFFFFD166),
    "Exit" to Color(0xFFB7BBC7)
)
private val MOTION_VIOLET = Color(0xFFB57CFF)
private val MOTION_CYAN = Color(0xFF36D9FF)
private val KIDS_MINT = Color(0xFF43E0B5)
private val KIDS_GOLD = Color(0xFFF7D154)
private val KIDS_CORAL = Color(0xFFFF7F77)

/** How long focus must rest before anything is swapped (one D-pad press is ~110 ms). */
private const val FOCUS_SETTLE_MS = 700L

private data class FocusCandidate(val rowId: String, val hero: Hero)


/**
 * The immersive home screen: a pinned billboard that follows tile focus, Netflix-style
 * rows underneath, and a left icon rail that switches between Home / Movies / Series /
 * Live TV / My List.
 */
@Composable
fun ImmersiveBrowseScreen(
    section: Section,
    rows: List<RowSpec>,
    loading: Boolean,
    actions: Actions,
    onSection: (Section) -> Unit,
    onExit: () -> Unit,
    modifier: Modifier = Modifier
) {
    val visibleRows = remember(rows, section) { rows.filter { section in it.sections } }
    val filterLabels = when (section) {
        Section.ANIMATION -> listOf("ALL", "ANIME", "2D", "3D", "STOP MOTION", "SHORTS")
        Section.KIDS -> listOf("ALL AGES", "FUNNY", "ADVENTURE", "CALM", "LEARN")
        else -> emptyList()
    }
    var selectedFilter by remember(section) { mutableStateOf(filterLabels.firstOrNull().orEmpty()) }
    val screenRows = remember(visibleRows, selectedFilter) {
        if (selectedFilter.isBlank() || selectedFilter == "ALL" || selectedFilter == "ALL AGES") visibleRows
        else visibleRows.map { row ->
            val matching = row.tiles.filter { tile ->
                val text = (tile.title + " " + tile.hero.overview + " " + tile.hero.genres.joinToString(" ")).lowercase()
                when (selectedFilter) {
                    "ANIME" -> "anime" in text || "japan" in text
                    "2D" -> "2d" in text || "traditional" in text || "hand drawn" in text
                    "3D" -> "3d" in text || "computer animation" in text
                    "STOP MOTION" -> "stop motion" in text || "clay" in text
                    "SHORTS" -> "short" in text
                    "FUNNY" -> listOf("comedy", "funny", "humor").any { it in text }
                    "ADVENTURE" -> listOf("adventure", "action", "fantasy").any { it in text }
                    "CALM" -> listOf("family", "music", "nature", "calm").any { it in text }
                    "LEARN" -> listOf("education", "educational", "science", "documentary").any { it in text }
                    else -> false
                }
            }
            row.copy(tiles = if (matching.isEmpty()) row.tiles else matching)
        }
    }

    // Default billboard art = a Trending title (not Continue Watching). The billboard slowly
    // rotates through trending titles until the user starts scrolling the rows.
    val trendingHeroes = remember(visibleRows) {
        val row = visibleRows.firstOrNull { it.id == "trending" || it.title.equals("Trending Now", true) }
            ?: visibleRows.firstOrNull()
        row?.tiles?.map { it.hero }?.filter { it.backdropUrl != null }?.take(6).orEmpty()
    }
    var autoIndex by remember { mutableStateOf(0) }
    // Which row currently holds focus — the billboard only auto-rotates while it is Trending Now.
    // This is deliberately separate from focusedHero: ordinary rows may own focus without
    // changing either the title or the backdrop shown in the billboard.
    var focusedRowId by remember { mutableStateOf<String?>(null) }
    // Focus events during this window are the programmatic/auto focus on load, not the user.
    var settleUntil by remember { mutableStateOf(0L) }

    var focusedHero by remember { mutableStateOf<Hero?>(null) }
    var pendingFocus by remember { mutableStateOf<FocusCandidate?>(null) }
    // This is deliberately a separate piece of state from the billboard. It is changed only by a
    // focus event from Trending or Continue Watching. Once the viewer leaves either row, this
    // exact last-selected URL remains frozen until focus returns to one of those rows.
    var selectedBackdropUrl by remember { mutableStateOf<String?>(null) }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val firstTileRequester = remember { FocusRequester() }

    // Swap the billboard only once focus has settled, so fast D-pad travel stays smooth. This
    // effect is fed only by Trending/Continue candidates; ordinary row focus never supplies one.
    LaunchedEffect(pendingFocus?.hero?.key, pendingFocus?.rowId) {
        val focus = pendingFocus ?: return@LaunchedEffect
        val h = focus.hero
        if (focusedHero == null) focusedHero = h else { delay(FOCUS_SETTLE_MS); focusedHero = h }
        // Never derive this from the current focus after the delay. The candidate owns the row
        // that produced the tile, so a later focus event cannot make another row move the backdrop.
        if (focus.rowId in BACKDROP_ROWS) selectedBackdropUrl = h.backdropUrl
    }

    // On section change: default the billboard to Trending, jump to the top, focus the first tile.
    val firstRowId = visibleRows.firstOrNull()?.id
    LaunchedEffect(section, firstRowId) {
        runCatching { listState.scrollToItem(0) }
        focusedRowId = null
        autoIndex = 0
        val default = trendingHeroes.firstOrNull()
        focusedHero = default
        pendingFocus = default?.let { FocusCandidate("trending", it) }
        selectedBackdropUrl = default?.backdropUrl
        val first = visibleRows.firstOrNull()?.tiles?.firstOrNull()
        if (first != null) {
            settleUntil = System.currentTimeMillis() + 500
            delay(60)
            runCatching { firstTileRequester.requestFocus() }
        }
    }

    // Slowly rotate the billboard through trending titles, but only while the user is actually on
    // the Trending Now row. Continue Watching (and every other row) keeps its own focused title.
    LaunchedEffect(section, focusedRowId, trendingHeroes) {
        if (focusedRowId != "trending" || trendingHeroes.size <= 1) return@LaunchedEffect
        while (true) {
            delay(9_000)
            autoIndex = (autoIndex + 1) % trendingHeroes.size
            val hero = trendingHeroes[autoIndex]
            focusedHero = hero
            // This coroutine is entered only while the Trending row owns focus, so automatic
            // rotation is also a legitimate backdrop selection. Other rows never enter it.
            selectedBackdropUrl = hero.backdropUrl
        }
    }

    val motion = section == Section.ANIMATION
    val kids = section == Section.KIDS
    BoxWithConstraints(
        modifier.fillMaxSize().background(
            if (motion) Brush.linearGradient(listOf(Color(0xFF100B2C), Color(0xFF171638), Color(0xFF070A18)))
            else if (kids) Brush.linearGradient(listOf(Color(0xFF071A35), Color(0xFF102C4A), Color(0xFF071522)))
            else Brush.linearGradient(listOf(BX.Bg, BX.Bg))
        )
    ) {
        val compact = maxHeight < 620.dp
        val rail = if (compact) 74.dp else 90.dp
        val rowEdge = if (compact) 20.dp else 32.dp
        val edge = rail + rowEdge
        val topPad = if (compact) 22.dp else 34.dp
        val billboardTop = topPad
    val special = motion || kids
    val rowsTop = if (special) {
        if (compact) maxHeight * 0.68f else maxHeight * 0.52f
    } else if (compact) maxHeight * 0.56f else maxHeight * 0.40f

        if (kids) {
            // Quiet night-sky detail: decorative only, no animation or input surface.
            Canvas(Modifier.fillMaxSize().alpha(0.35f)) {
                drawCircle(KIDS_GOLD, radius = 4.dp.toPx(), center = Offset(size.width * .82f, size.height * .12f))
                drawCircle(KIDS_MINT, radius = 2.dp.toPx(), center = Offset(size.width * .74f, size.height * .22f))
                drawCircle(KIDS_GOLD, radius = 2.dp.toPx(), center = Offset(size.width * .91f, size.height * .31f))
            }
        }

        // ---------- backdrop (static; the billboard still cross-fades between trending titles) ----------
        // The old Ken Burns zoom repainted a full-screen bitmap every frame, which cost this
        // 1 GB TV ~60% CPU just sitting on Home. The slow backdrop rotation is the effect now,
        // and only the Trending / Continue Watching rows are allowed to move it at all.
        Crossfade(
            targetState = selectedBackdropUrl,
            animationSpec = tween(120),
            label = "backdrop"
        ) { url ->
            if (url != null) {
                AsyncImage(
                    model = url,
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop
                )
            } else {
                Box(Modifier.fillMaxSize().background(BX.Bg))
            }
        }

        // ---------- scrim so text always reads ----------
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.horizontalGradient(
                        0f to BX.Black.copy(alpha = 0.82f),
                        0.55f to BX.Black.copy(alpha = 0.35f),
                        1f to BX.Black.copy(alpha = 0.10f)
                    )
                )
        )
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0f to BX.Black.copy(alpha = 0.25f),
                        0.5f to BX.Black.copy(alpha = 0.55f),
                        1f to BX.Bg
                    )
                )
        )

        // ---------- billboard ----------
        Billboard(
            hero = focusedHero,
            compact = compact,
            firstTileRequester = firstTileRequester,
            motion = motion,
            kids = kids,
            filterLabels = filterLabels,
            selectedFilter = selectedFilter,
            onFilter = { selectedFilter = it },
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(start = edge, top = billboardTop)
                .widthIn(max = maxWidth * 0.58f)
                .height(rowsTop - billboardTop - 8.dp)
        )

        if (filterLabels.isNotEmpty()) {
            FilterStrip(
                labels = filterLabels,
                selected = selectedFilter,
                motion = motion,
                onSelect = { selectedFilter = it },
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(start = edge, top = rowsTop - 54.dp)
            )
        }

        // ---------- rows ----------
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .padding(top = rowsTop, start = rail)
                .clipToBounds(),
            contentPadding = PaddingValues(top = 8.dp, bottom = maxHeight),
            verticalArrangement = Arrangement.spacedBy(if (compact) 16.dp else 24.dp)
        ) {
            itemsIndexed(screenRows, key = { _, row -> row.id }) { rowIndex, row ->
                BrowseRow(
                    row = row,
                    edge = rowEdge,
                    compact = compact,
                    firstTileRequester = if (rowIndex == 0) firstTileRequester else null,
                    onFocusHero = { rowId, h ->
                        // Every row may own focus, which stops Trending's auto-cycle as soon as
                        // the viewer leaves it. But only Trending and Continue Watching are
                        // allowed to replace the billboard. On all other rows the focus ring moves
                        // normally while the last eligible title AND backdrop remain frozen.
                        focusedRowId = rowId
                        if (rowId in BACKDROP_ROWS && System.currentTimeMillis() >= settleUntil) {
                            // Set the row and tile as one transition. Separate Android TV focus
                            // callbacks previously paired a new tile with the old row.
                            pendingFocus = FocusCandidate(rowId, h)
                        }
                    },
                    onTitleClick = if (row.id == "mylist") ({ onSection(Section.LIST) }) else null
                )
            }
            if (visibleRows.isEmpty()) {
                item {
                    Text(
                        text = when {
                            loading -> "Loading…"
                            section == Section.LIST -> "Nothing saved yet. Add titles with “My List”."
                            section == Section.LIVE -> "Loading live channels…"
                            else -> "Nothing here yet."
                        },
                        color = BX.Muted,
                        fontSize = 18.sp,
                        modifier = Modifier.padding(start = edge, top = 24.dp)
                    )
                }
            }
        }

        // ---------- left rail ----------
        Sidebar(
            section = section,
            compact = compact,
            topPad = topPad,
            rail = rail,
            onSection = onSection,
            onSearch = actions.search,
            onLiveHub = actions.openLiveHub,
            onChannels247 = actions.openChannels247,
            onSettings = actions.openSettings,
            onExit = onExit
        )
    }
}

@Composable
private fun FilterStrip(
    labels: List<String>,
    selected: String,
    motion: Boolean,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        labels.forEach { label ->
            val active = label == selected
            Box(
                Modifier
                    .clip(RoundedCornerShape(16.dp))
                    .background(
                        when {
                            active && motion -> Brush.horizontalGradient(listOf(MOTION_VIOLET, MOTION_CYAN))
                            active -> Brush.horizontalGradient(listOf(KIDS_MINT, KIDS_GOLD))
                            else -> Brush.horizontalGradient(listOf(Color.White.copy(alpha = .16f), Color.White.copy(alpha = .07f)))
                        }
                    )
                    .border(if (active) 1.dp else 0.dp, if (motion) MOTION_CYAN else KIDS_MINT, RoundedCornerShape(16.dp))
                    .clickable { onSelect(label) }
                    .focusable()
                    .padding(horizontal = 12.dp, vertical = 7.dp)
            ) {
                Text(
                    label,
                    color = if (active) Color(0xFF071A35) else BX.Ink2,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.sp
                )
            }
        }
    }
}

// ---------------------------------------------------------------------------- sidebar

@Composable
private fun Sidebar(
    section: Section,
    compact: Boolean,
    topPad: Dp,
    rail: Dp,
    onSection: (Section) -> Unit,
    onSearch: () -> Unit,
    onLiveHub: () -> Unit,
    onChannels247: () -> Unit,
    onSettings: () -> Unit,
    onExit: () -> Unit
) {
    Column(
        Modifier
            .width(rail)
            .fillMaxHeight()
            .background(BX.Black.copy(alpha = 0.92f))
            .padding(top = topPad, bottom = 18.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(if (compact) 2.dp else 4.dp)
    ) {
        var bFocused by remember { mutableStateOf(false) }
        Box(
            Modifier
                .size(if (compact) 44.dp else 52.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(if (bFocused) BX.Ink.copy(alpha = 0.16f) else Color.Transparent)
                .border(
                    width = if (bFocused) 2.dp else 0.dp,
                    color = if (bFocused) BX.Ink else Color.Transparent,
                    shape = RoundedCornerShape(10.dp)
                )
                .onFocusChanged { bFocused = it.isFocused }
                .clickable(onClick = onSettings),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = "B",
                color = BX.Red,
                fontSize = if (compact) 30.sp else 36.sp,
                fontWeight = FontWeight.Black
            )
        }
        Spacer(Modifier.height(if (compact) 10.dp else 18.dp))

        NavItem(Ic.Search, "Search", selected = false, compact = compact, onClick = onSearch)
        NavItem(Ic.Home, "Home", selected = section == Section.HOME, compact = compact) { onSection(Section.HOME) }
        NavItem(Ic.Movies, "Browse", selected = section == Section.MOVIES || section == Section.SERIES, compact = compact) { onSection(Section.MOVIES) }
        NavItem(Ic.Movies, "Animation", selected = section == Section.ANIMATION, compact = compact) { onSection(Section.ANIMATION) }
        NavItem(Ic.Series, "Kids", selected = section == Section.KIDS, compact = compact) { onSection(Section.KIDS) }
        NavItem(Ic.Episodes, "Live TV", selected = false, compact = compact, onClick = onChannels247)
        NavItem(Ic.Plus, "My List", selected = section == Section.LIST, compact = compact) { onSection(Section.LIST) }

        Spacer(Modifier.weight(1f))
        NavItem(Ic.Back, "Exit", selected = false, compact = compact, onClick = onExit)
    }
}

@Composable
private fun NavItem(
    icon: Ic,
    label: String,
    selected: Boolean,
    compact: Boolean,
    onClick: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    val accent = SIDEBAR_ACCENTS[label] ?: BX.Red
    val scale by animateFloatAsState(
        targetValue = if (focused) 1.10f else if (selected) 1.04f else 1f,
        animationSpec = tween(160),
        label = "navScale"
    )
    Column(
        Modifier
            .width(if (compact) 64.dp else 78.dp)
            .onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onClick)
            .padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            Modifier
                .size(if (compact) 38.dp else 44.dp)
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                }
                .clip(RoundedCornerShape(12.dp))
                .background(
                    when {
                        focused -> Brush.linearGradient(
                            listOf(accent.copy(alpha = 0.82f), accent.copy(alpha = 0.18f))
                        )
                        selected -> Brush.verticalGradient(
                            listOf(accent.copy(alpha = 0.48f), accent.copy(alpha = 0.12f))
                        )
                        else -> Brush.verticalGradient(
                            listOf(Color.White.copy(alpha = 0.05f), Color.Transparent)
                        )
                    }
                )
                .border(
                    width = if (focused) 1.5.dp else 0.dp,
                    color = if (focused) accent else Color.Transparent,
                    shape = RoundedCornerShape(12.dp)
                ),
            contentAlignment = Alignment.Center
        ) {
            DrawIcon(icon, if (compact) 20.dp else 23.dp, if (selected || focused) accent else BX.Ink2)
        }
        Text(
            text = label,
            fontSize = if (compact) 8.sp else 9.sp,
            fontWeight = if (selected || focused) FontWeight.Bold else FontWeight.Medium,
             color = if (selected || focused) accent else BX.Muted,
            maxLines = 1
        )
    }
}

// ---------------------------------------------------------------------------- billboard

@Composable
private fun Billboard(hero: Hero?, compact: Boolean, firstTileRequester: FocusRequester? = null, motion: Boolean = false, kids: Boolean = false, filterLabels: List<String> = emptyList(), selectedFilter: String = "", onFilter: (String) -> Unit = {}, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(if (compact) 8.dp else 11.dp)) {
        if (hero == null) {
            Spacer(Modifier.height(8.dp))
        } else {
            BillboardBody(hero, compact, firstTileRequester, motion, kids, filterLabels, selectedFilter, onFilter)
        }
    }
}

@Composable
private fun BillboardBody(hero: Hero, compact: Boolean, firstTileRequester: FocusRequester? = null, motion: Boolean = false, kids: Boolean = false, filterLabels: List<String> = emptyList(), selectedFilter: String = "", onFilter: (String) -> Unit = {}) {
        if (motion || kids) {
            SectionWordmark(
                word = if (motion) "ANIMATION" else "KIDS",
                motion = motion,
                compact = compact
            )
        }
        if (motion) {
            Text("MOTION GALLERY  •  ANIMATION SPOTLIGHT", color = MOTION_CYAN,
                fontSize = if (compact) 11.sp else 13.sp, fontWeight = FontWeight.Bold, letterSpacing = 3.sp)
        }
        if (kids) {
            Text(
                "KIDS CLUB  •  FAMILY PICKS",
                color = KIDS_MINT,
                fontSize = if (compact) 11.sp else 13.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 3.sp
            )
        }
        // Origin country for the focused title (cached TMDB detail), shown with its flag.
        var countries by remember(hero.key) {
            mutableStateOf<List<TmdbApi.CountryInfo>>(emptyList())
        }
        LaunchedEffect(hero.key) {
            val id = hero.tmdbId
            if (id == null || id <= 0) {
                countries = emptyList()
                return@LaunchedEffect
            }
            countries = withContext(Dispatchers.IO) {
                runCatching { TmdbApi.shared.extra(id, hero.isTv)?.countries }
                    .getOrNull().orEmpty().take(2)
            }
        }
        // Netflix-style info line: match %, year, HD, genres, FILM/SERIES, country.
        Row(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            hero.match?.let {
                Text("$it% Match", color = BX.Green, fontWeight = FontWeight.Bold, fontSize = 14.sp)
            }
            hero.year?.let { Text(it.toString(), color = BX.Ink2, fontSize = 14.sp) }
            Text(
                "HD",
                color = BX.Ink2,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier
                    .border(1.dp, BX.Muted, RoundedCornerShape(3.dp))
                    .padding(horizontal = 5.dp, vertical = 1.dp)
            )
            val genres = hero.genres.take(2).joinToString("  •  ")
            if (genres.isNotBlank()) Text(genres, color = BX.Ink2, fontSize = 14.sp)
            Box(
                Modifier
                    .background(BX.PanelHi, RoundedCornerShape(3.dp))
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            ) {
                Text(
                    if (hero.isTv) "SERIES" else "FILM",
                    color = BX.Ink,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold
                )
            }
            CountryTag(countries)
        }

        // Live channel logo (channels have no backdrop).
        val artUrl = hero.artUrl
        if (artUrl != null && hero.backdropUrl == null) {
            AsyncImage(
                model = artUrl,
                contentDescription = null,
                modifier = Modifier.height(52.dp).widthIn(max = 140.dp),
                contentScale = ContentScale.Fit
            )
        }

        TitleArtwork(
            id = hero.tmdbId,
            isTv = hero.isTv,
            title = hero.title,
            height = if (compact) 64.dp else 92.dp,
            fallbackSize = if (compact) 30.sp else 38.sp
        )

        if (hero.overview.isNotBlank()) {
            Text(
                text = hero.overview,
                fontSize = if (compact) 13.sp else 15.sp,
                color = BX.Ink2,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }

        if (filterLabels.isNotEmpty()) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                filterLabels.forEach { label ->
                    val active = label == selectedFilter
                    Box(
                        Modifier.clip(RoundedCornerShape(14.dp)).background(
                            if (active && motion) Brush.horizontalGradient(listOf(MOTION_VIOLET, MOTION_CYAN))
                            else if (active) Brush.horizontalGradient(listOf(KIDS_MINT, KIDS_GOLD))
                            else Brush.horizontalGradient(listOf(Color.White.copy(alpha = .12f), Color.White.copy(alpha = .06f)))
                        ).clickable { onFilter(label) }.padding(horizontal = 10.dp, vertical = 5.dp)
                    ) {
                        Text(label, color = if (active) Color(0xFF100B2C) else BX.Ink2,
                            fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
        }
        if (kids) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("ALL AGES", "FUNNY", "ADVENTURE", "CALM", "LEARN").forEachIndexed { i, label ->
                    Box(
                        Modifier.clip(RoundedCornerShape(14.dp)).background(
                            if (i == 0) Brush.horizontalGradient(listOf(KIDS_MINT, KIDS_GOLD))
                            else Brush.horizontalGradient(listOf(Color.White.copy(alpha = .12f), Color.White.copy(alpha = .06f)))
                        ).padding(horizontal = 10.dp, vertical = 5.dp)
                    ) {
                        Text(label, color = if (i == 0) Color(0xFF071A35) else BX.Ink2,
                            fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            val req = firstTileRequester
            val downMod = if (req != null) Modifier.focusProperties { down = req } else Modifier
            PillButton(text = "Play", icon = Ic.Play, modifier = downMod, onClick = { hero.onPlay?.invoke() })
            PillButton(
                text = "More Info",
                icon = Ic.Info,
                modifier = downMod,
                filled = false,
                onClick = { hero.onInfo?.invoke() }
            )
            hero.saved?.let { saved ->
                PillButton(
                    text = if (saved.isTv) "Resume S${saved.season}E${saved.episode}" else "Resume",
                    icon = Ic.Play,
                    modifier = downMod,
                    filled = false,
                    onClick = { hero.onPlay?.invoke() }
                )
            }
        }
}

/** Chunky per-letter section mark: playful for Kids, kinetic for Animation. */
@Composable
private fun SectionWordmark(word: String, motion: Boolean, compact: Boolean) {
    val kidsColors = listOf(Color(0xFFFFD21F), Color(0xFFFF4F5E), Color(0xFFFF6A00), Color(0xFF59D43C), Color(0xFF16C5F2), Color(0xFFD638F2))
    val motionColors = listOf(Color(0xFFB57CFF), Color(0xFF36D9FF), Color(0xFFFF58C8), Color(0xFFFF8A3D), Color(0xFF7CFFCB), Color(0xFFB57CFF))
    Row(verticalAlignment = Alignment.CenterVertically) {
        word.forEachIndexed { index, char ->
            val color = (if (motion) motionColors else kidsColors)[index % (if (motion) motionColors else kidsColors).size]
            Text(
                char.toString(),
                color = color,
                fontSize = if (compact) 29.sp else 42.sp,
                fontFamily = FontFamily.Default,
                fontWeight = FontWeight.Black,
                modifier = Modifier
                    .rotate(if (motion) ((index % 3) - 1) * 3f else ((index % 3) - 1) * 2.5f)
                    .padding(horizontal = if (compact) 1.dp else 2.dp)
            )
        }
    }
}

// ---------------------------------------------------------------------------- rows

@Composable
private fun BrowseRow(
    row: RowSpec,
    edge: Dp,
    compact: Boolean,
    firstTileRequester: FocusRequester?,
    onFocusHero: (String, Hero) -> Unit,
    onTitleClick: (() -> Unit)? = null
) {
    var focusedIndex by remember(row.id) { mutableStateOf<Int?>(null) }
    var movePending by remember(row.id) { mutableStateOf(false) }
    Column(
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        if (onTitleClick == null) {
            Text(
                text = row.title,
                fontSize = if (compact) 15.sp else 17.sp,
                fontWeight = FontWeight.Bold,
                color = BX.Ink,
                modifier = Modifier.padding(start = edge)
            )
        } else {
            // Clickable row header (My List) opens the dedicated screen.
            var headerFocused by remember { mutableStateOf(false) }
            Row(
                Modifier
                    .padding(start = edge)
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (headerFocused) BX.Ink.copy(alpha = 0.12f) else Color.Transparent)
                    .border(
                        width = if (headerFocused) 2.dp else 0.dp,
                        color = if (headerFocused) BX.Ink else Color.Transparent,
                        shape = RoundedCornerShape(8.dp)
                    )
                    .onFocusChanged { headerFocused = it.isFocused }
                    .clickable(onClick = onTitleClick)
                    .padding(horizontal = 10.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = row.title,
                    fontSize = if (compact) 15.sp else 17.sp,
                    fontWeight = FontWeight.Bold,
                    color = BX.Ink
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "›",
                    fontSize = if (compact) 20.sp else 24.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (headerFocused) BX.Ink else BX.Muted
                )
            }
        }
        LazyRow(
            modifier = Modifier
                .height(if (compact) 156.dp else 170.dp)
                .onPreviewKeyEvent { event ->
                    if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    val direction = when (event.key) {
                        androidx.compose.ui.input.key.Key.DirectionLeft -> -1
                        androidx.compose.ui.input.key.Key.DirectionRight -> 1
                        else -> return@onPreviewKeyEvent false
                    }
                    // Let Compose perform the first normal focus move. Once it has been
                    // requested, consume the remote's burst until onFocusChanged confirms the
                    // destination. Unlike the removed arbiter, this never calls requestFocus on
                    // a LazyRow child that may not yet be attached.
                    if (movePending) return@onPreviewKeyEvent true
                    val current = focusedIndex ?: return@onPreviewKeyEvent false
                    if (current + direction !in row.tiles.indices) return@onPreviewKeyEvent false
                    movePending = true
                    false
                },
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            contentPadding = PaddingValues(horizontal = edge),
            verticalAlignment = Alignment.CenterVertically
        ) {
            itemsIndexed(row.tiles, key = { _, tile -> tile.key }) { index, tile ->
                TileView(
                    tile = tile,
                    requester = if (index == 0) firstTileRequester else null,
                 onFocusHero = { hero ->
                     focusedIndex = index
                     movePending = false
                     onFocusHero(row.id, hero)
                 }
                )
            }
        }
    }
}

@Composable
private fun TileView(
    tile: Tile,
    requester: FocusRequester?,
    onFocusHero: (Hero) -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    val fallbackRequester = remember { FocusRequester() }
    val focusRequester = requester ?: fallbackRequester
    val base = tileSize(tile.kind)

    // Fixed portrait size. The old "expand into a landscape card" morph changed the row's item
    // width on every focus move and swapped poster→backdrop images; on this TV that was the main
    // source of scroll jank. Focus is now ring + slight scale only.
    val width = base.first
    val height = base.second

    Box(
        Modifier
            .zIndex(if (focused) 5f else 0f)
            .graphicsLayer {
                scaleX = if (focused) 1.03f else 1f
                scaleY = if (focused) 1.03f else 1f
            }
            .width(width)
            .height(height)
            .focusRequester(focusRequester)
            .onFocusChanged { state ->
                focused = state.isFocused
                if (state.isFocused) onFocusHero(tile.hero)
            }
            .clickable(onClick = tile.onClick)
            .border(
                width = if (focused) 6.dp else 0.dp,
                color = BX.Red,
                shape = RoundedCornerShape(10.dp)
            )
            .border(
                width = if (focused) 3.dp else 0.dp,
                color = BX.Ink,
                shape = RoundedCornerShape(8.dp)
            )
            .clip(RoundedCornerShape(8.dp))
            .background(BX.Panel)
    ) {
        val model = tile.imageUrl
        if (tile.kind == TileKind.HUB) {
            // Always-visible entry card: icon, name and a one-line description.
            val hubIcon = when (tile.key) {
                "hub_channels" -> Ic.Series
                "hub_sports" -> Ic.Info
                else -> Ic.Live
            }
            Box(
                Modifier.fillMaxSize().background(
                    Brush.linearGradient(listOf(Color(0xFF2A0A0D), BX.Panel))
                )
            )
            Column(
                Modifier.fillMaxSize().padding(18.dp),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                DrawIcon(hubIcon, 34.dp, if (focused) BX.Ink else BX.Red)
                Column {
                    Text(
                        tile.title, fontSize = 20.sp, fontWeight = FontWeight.Black, color = BX.Ink,
                        maxLines = 1, overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        tile.hero.overview.orEmpty(), fontSize = 12.sp, color = BX.Ink2,
                        maxLines = 2, overflow = TextOverflow.Ellipsis
                    )
                }
            }
        } else if (!model.isNullOrBlank()) {
            AsyncImage(
                model = model,
                contentDescription = tile.title,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop
            )
        } else {
            // No artwork: draw a filled card with the title instead of a loading skeleton,
            // so a missing image never looks like "still loading".
            Box(
                Modifier
                    .fillMaxSize()
                    .background(
                        Brush.linearGradient(listOf(BX.PanelHi, BX.Panel))
                    ),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    tile.title,
                    color = BX.Ink2,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 10.dp)
                )
            }
        }

        // Channel name strip.
        if (tile.kind == TileKind.CHANNEL) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(32.dp)
                    .align(Alignment.BottomCenter)
                    .background(
                        Brush.verticalGradient(
                            0f to BX.Black.copy(alpha = 0f),
                            1f to BX.Black.copy(alpha = 0.92f)
                        )
                    )
            )
            Text(
                text = tile.title,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                color = BX.Ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(horizontal = 8.dp, vertical = 8.dp)
            )
        }

        // Rank badge.
        if (tile.rank > 0) {
            Box(
                Modifier
                    .padding(6.dp)
                    .align(Alignment.TopStart)
                    .background(BX.Red, RoundedCornerShape(4.dp))
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            ) {
                Text("#${tile.rank}", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = BX.Ink)
            }
        }

        // Watch progress.
        if (tile.progress > 0f) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(4.dp)
                    .align(Alignment.BottomCenter)
                    .background(BX.Muted.copy(alpha = 0.5f))
            ) {
                Box(
                    Modifier
                        .fillMaxWidth(tile.progress.coerceIn(0f, 1f))
                        .fillMaxHeight()
                        .background(BX.Red)
                )
            }
        }
    }
}

private fun tileSize(kind: TileKind): Pair<Dp, Dp> = when (kind) {
    TileKind.LANDSCAPE -> 200.dp to 113.dp
    TileKind.POSTER -> 110.dp to 164.dp
    TileKind.TOP10 -> 104.dp to 156.dp
    TileKind.CHANNEL -> 150.dp to 84.dp
    TileKind.HUB -> 200.dp to 113.dp
}
