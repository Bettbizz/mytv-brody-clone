package app.bizflix.tv.ui.browse

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import coil.compose.AsyncImage
import app.bizflix.tv.ui.theme.BX
import app.bizflix.tv.ui.theme.DrawIcon
import app.bizflix.tv.ui.theme.Ic
import app.bizflix.tv.ui.theme.PillButton
import app.bizflix.tv.ui.theme.SkeletonBox
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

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

    // Default billboard art = a Trending title (not Continue Watching). The billboard slowly
    // rotates through trending titles until the user starts scrolling the rows.
    val trendingHeroes = remember(visibleRows) {
        val row = visibleRows.firstOrNull { it.id == "trending" || it.title.equals("Trending Now", true) }
            ?: visibleRows.firstOrNull()
        row?.tiles?.map { it.hero }?.filter { it.backdropUrl != null }?.take(6).orEmpty()
    }
    var autoIndex by remember { mutableStateOf(0) }
    var userNavigated by remember { mutableStateOf(false) }
    // Focus events during this window are the programmatic/auto focus on load, not the user.
    var settleUntil by remember { mutableStateOf(0L) }

    var focusedHero by remember { mutableStateOf<Hero?>(null) }
    var pendingHero by remember { mutableStateOf<Hero?>(null) }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val firstTileRequester = remember { FocusRequester() }

    // Swap the billboard only once focus has settled, so fast D-pad travel stays smooth.
    LaunchedEffect(pendingHero?.key) {
        val h = pendingHero ?: return@LaunchedEffect
        if (focusedHero == null) focusedHero = h else { delay(90); focusedHero = h }
    }

    // On section change: default the billboard to Trending, jump to the top, focus the first tile.
    val firstRowId = visibleRows.firstOrNull()?.id
    LaunchedEffect(section, firstRowId) {
        runCatching { listState.scrollToItem(0) }
        userNavigated = false
        autoIndex = 0
        val default = trendingHeroes.firstOrNull()
        focusedHero = default
        pendingHero = default
        val first = visibleRows.firstOrNull()?.tiles?.firstOrNull()
        if (first != null) {
            settleUntil = System.currentTimeMillis() + 500
            delay(60)
            runCatching { firstTileRequester.requestFocus() }
        }
    }

    // Slowly rotate the default backdrop through trending titles until the user navigates.
    LaunchedEffect(section, userNavigated, trendingHeroes) {
        if (userNavigated || trendingHeroes.size <= 1) return@LaunchedEffect
        while (true) {
            delay(9_000)
            autoIndex = (autoIndex + 1) % trendingHeroes.size
            focusedHero = trendingHeroes[autoIndex]
        }
    }

    BoxWithConstraints(modifier.fillMaxSize().background(BX.Bg)) {
        val compact = maxHeight < 620.dp
        val rail = if (compact) 74.dp else 90.dp
        val rowEdge = if (compact) 20.dp else 32.dp
        val edge = rail + rowEdge
        val topPad = if (compact) 22.dp else 34.dp
        val billboardTop = topPad
        val rowsTop = if (compact) maxHeight * 0.60f else maxHeight * 0.56f

        // ---------- backdrop, slowly zooming (Ken Burns) ----------
        Crossfade(targetState = focusedHero?.backdropUrl, label = "backdrop") { url ->
            if (url != null) {
                val zoom = kenBurnsScale()
                AsyncImage(
                    model = url,
                    contentDescription = null,
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            scaleX = zoom
                            scaleY = zoom
                        },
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
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(start = edge, top = billboardTop)
                .widthIn(max = maxWidth * 0.58f)
                .height(rowsTop - billboardTop - 8.dp)
        )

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
            itemsIndexed(visibleRows, key = { _, row -> row.id }) { rowIndex, row ->
                BrowseRow(
                    row = row,
                    edge = rowEdge,
                    compact = compact,
                    firstTileRequester = if (rowIndex == 0) firstTileRequester else null,
                    onFocusHero = { h ->
                        // Ignore the auto/programmatic focus at load so the default Trending
                        // billboard stays until the user actually navigates the rows.
                        if (System.currentTimeMillis() >= settleUntil) {
                            pendingHero = h
                            userNavigated = true
                        }
                    },
                    onRowFocused = { }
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
            onSettings = actions.openSettings,
            onExit = onExit
        )
    }
}

@Composable
private fun kenBurnsScale(): Float {
    val transition = rememberInfiniteTransition(label = "kenburns")
    val zoom by transition.animateFloat(
        initialValue = 1f,
        targetValue = 1.09f,
        animationSpec = infiniteRepeatable(tween(16000, easing = LinearEasing), RepeatMode.Reverse),
        label = "zoom"
    )
    return zoom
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
        NavItem(Ic.Series, "Series", selected = section == Section.SERIES, compact = compact) { onSection(Section.SERIES) }
        NavItem(Ic.Movies, "Movies", selected = section == Section.MOVIES, compact = compact) { onSection(Section.MOVIES) }
        NavItem(Ic.Live, "Live TV", selected = false, compact = compact, onClick = onLiveHub)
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
    Column(
        Modifier
            .width(if (compact) 64.dp else 78.dp)
            .onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onClick)
            .padding(vertical = 5.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            Modifier
                .size(if (compact) 38.dp else 44.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(if (focused) BX.Ink.copy(alpha = 0.16f) else Color.Transparent)
                .border(
                    width = if (focused) 2.dp else 0.dp,
                    color = if (focused) BX.Ink else Color.Transparent,
                    shape = RoundedCornerShape(10.dp)
                ),
            contentAlignment = Alignment.Center
        ) {
            DrawIcon(icon, if (compact) 20.dp else 23.dp, if (selected || focused) BX.Ink else BX.Ink2)
        }
        Text(
            text = label,
            fontSize = if (compact) 8.sp else 9.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = if (selected) BX.Ink else BX.Muted,
            maxLines = 1
        )
    }
}

// ---------------------------------------------------------------------------- billboard

@Composable
private fun Billboard(hero: Hero?, compact: Boolean, firstTileRequester: FocusRequester? = null, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(if (compact) 8.dp else 11.dp)) {
        if (hero == null) {
            Spacer(Modifier.height(8.dp))
        } else {
            BillboardBody(hero, compact, firstTileRequester)
        }
    }
}

@Composable
private fun BillboardBody(hero: Hero, compact: Boolean, firstTileRequester: FocusRequester? = null) {
        // Netflix-style info line: match %, year, HD, genres, FILM/SERIES.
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

        Text(
            text = hero.title,
            fontSize = if (compact) 32.sp else 42.sp,
            fontWeight = FontWeight.Bold,
            color = BX.Ink,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )

        if (hero.overview.isNotBlank()) {
            Text(
                text = hero.overview,
                fontSize = if (compact) 14.sp else 16.sp,
                color = BX.Ink2,
                maxLines = if (compact) 2 else 3,
                overflow = TextOverflow.Ellipsis
            )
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

// ---------------------------------------------------------------------------- rows

@Composable
private fun BrowseRow(
    row: RowSpec,
    edge: Dp,
    compact: Boolean,
    firstTileRequester: FocusRequester?,
    onFocusHero: (Hero) -> Unit,
    onRowFocused: () -> Unit
) {
    Column(
        Modifier.onFocusChanged { if (it.hasFocus) onRowFocused() },
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(
            text = row.title,
            fontSize = if (compact) 17.sp else 20.sp,
            fontWeight = FontWeight.Bold,
            color = BX.Ink,
            modifier = Modifier.padding(start = edge)
        )
        LazyRow(
            modifier = Modifier.height(if (compact) 208.dp else 234.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            contentPadding = PaddingValues(horizontal = edge),
            verticalAlignment = Alignment.CenterVertically
        ) {
            itemsIndexed(row.tiles, key = { _, tile -> tile.key }) { index, tile ->
                TileView(
                    tile = tile,
                    requester = if (index == 0) firstTileRequester else null,
                    onFocusHero = onFocusHero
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
    val expandable = tile.kind == TileKind.POSTER || tile.kind == TileKind.TOP10

    // Focused posters expand into a 16:9 landscape card, like Netflix's hover state.
    // Applied instantly (no size animation) so D-pad scrolling never waits on layout.
    val width = if (focused && expandable) 300.dp else base.first
    val height = if (focused && expandable) 169.dp else base.second

    val landscape = focused && expandable && tile.hero.backdropUrl != null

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
        val model = if (landscape) tile.hero.backdropUrl else tile.imageUrl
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

        // Title strip on the expanded landscape card.
        if (landscape) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(56.dp)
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
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                color = BX.Ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(horizontal = 10.dp, vertical = 8.dp)
            )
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
    TileKind.LANDSCAPE -> 300.dp to 169.dp
    TileKind.POSTER -> 150.dp to 225.dp
    TileKind.TOP10 -> 140.dp to 210.dp
    TileKind.CHANNEL -> 200.dp to 112.dp
    TileKind.HUB -> 280.dp to 150.dp
}
