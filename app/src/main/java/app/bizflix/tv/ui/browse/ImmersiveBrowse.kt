package app.bizflix.tv.ui.browse

import androidx.compose.animation.Crossfade
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.geometry.Offset
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.ui.draw.clipToBounds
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import app.bizflix.tv.ui.theme.BX
import app.bizflix.tv.ui.theme.DrawIcon
import app.bizflix.tv.ui.theme.FocusBox
import app.bizflix.tv.ui.theme.Ic
import app.bizflix.tv.ui.theme.PillButton
import app.bizflix.tv.ui.theme.SkeletonBox

/**
 * The immersive home screen: a pinned billboard at the top that follows tile focus,
 * with the content rows underneath. Moving the remote across a row swaps the backdrop,
 * title, synopsis and buttons for whatever is focused.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun ImmersiveBrowseScreen(
    rows: List<RowSpec>,
    actions: Actions,
    modifier: Modifier = Modifier,
    onExit: () -> Unit = {}
) {
    var focusedHero by remember { mutableStateOf<Hero?>(null) }
    var pendingHero by remember { mutableStateOf<Hero?>(null) }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    // Swap the billboard only once focus has settled, so fast D-pad travel stays smooth.
    LaunchedEffect(pendingHero?.key) {
        val h = pendingHero ?: return@LaunchedEffect
        if (focusedHero == null) focusedHero = h else { delay(160); focusedHero = h }
    }
    val firstTileRequester = remember { FocusRequester() }

    // React only when the first row appears, so Live TV rows streaming in later don't steal focus.
    val firstRowId = rows.firstOrNull()?.id
    LaunchedEffect(firstRowId) {
        if (firstRowId != null) {
            if (focusedHero == null) { focusedHero = rows.firstOrNull()?.tiles?.firstOrNull()?.hero; pendingHero = focusedHero }
            runCatching { firstTileRequester.requestFocus() }
        }
    }

    BoxWithConstraints(modifier.fillMaxSize().background(BX.Bg)) {
        val compact = maxHeight < 620.dp
        val edge = if (compact) 40.dp else 56.dp
        val billboardTop = if (compact) 60.dp else 92.dp
        val rowsTop = if (compact) maxHeight * 0.58f else maxHeight * 0.54f

        // ---------- backdrop ----------
        Crossfade(targetState = focusedHero?.backdropUrl, label = "backdrop") { url ->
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
                    Brush.verticalGradient(
                        0f to BX.Black.copy(alpha = 0.30f),
                        0.45f to BX.Black.copy(alpha = 0.72f),
                        1f to BX.Bg
                    )
                )
        )

        // ---------- billboard (fixed height so nothing jumps) ----------
        Billboard(
            hero = focusedHero,
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(start = edge, top = billboardTop)
                .widthIn(max = maxWidth * 0.60f)
                .height(rowsTop - billboardTop - 6.dp)
        )

        // ---------- rows: start below the billboard and clip there ----------
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .padding(top = rowsTop)
                .clipToBounds(),
            contentPadding = PaddingValues(top = 10.dp, bottom = maxHeight),
            verticalArrangement = Arrangement.spacedBy(if (compact) 18.dp else 26.dp)
        ) {
            itemsIndexed(rows, key = { _, row -> row.id }) { rowIndex, row ->
                BrowseRow(
                    row = row,
                    edge = edge,
                    firstTileRequester = if (rowIndex == 0) firstTileRequester else null,
                    onFocusHero = { pendingHero = it },
                    onRowFocused = { scope.launch { listState.animateScrollToItem(rowIndex) } }
                )
            }
        }

        // ---------- top bar: solid-to-clear gradient so it never vanishes ----------
        Box(
            Modifier
                .align(Alignment.TopStart)
                .fillMaxWidth()
                .height(if (compact) 84.dp else 110.dp)
                .background(
                    Brush.verticalGradient(
                        0f to BX.Black.copy(alpha = 0.96f),
                        0.65f to BX.Black.copy(alpha = 0.78f),
                        1f to BX.Black.copy(alpha = 0f)
                    )
                )
        )
        Row(
            Modifier
                .align(Alignment.TopStart)
                .padding(start = edge, top = if (compact) 16.dp else 24.dp)
                .height(40.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(Modifier.size(36.dp).clickable(onClick = onExit), contentAlignment = Alignment.Center) {
                DrawIcon(Ic.Back, 24.dp, BX.Ink)
            }
            Spacer(Modifier.width(10.dp))
            Text(
                text = "BIZFLIX",
                fontSize = 28.sp,
                fontWeight = FontWeight.Black,
                color = BX.Red,
                style = TextStyle(shadow = Shadow(BX.Black, Offset(0f, 2f), 8f))
            )
            Spacer(Modifier.width(32.dp))
            listOf("Home", "Movies", "Series", "Live TV").forEachIndexed { i, label ->
                Text(
                    text = label,
                    fontSize = 17.sp,
                    fontWeight = if (i == 0) FontWeight.Bold else FontWeight.SemiBold,
                    color = if (i == 0) BX.Ink else BX.Ink2,
                    style = TextStyle(shadow = Shadow(BX.Black, Offset(0f, 2f), 6f)),
                    modifier = Modifier.padding(end = 24.dp)
                )
            }
        }
    }
}

// ---------------------------------------------------------------------------- billboard

@Composable
private fun Billboard(hero: Hero?, modifier: Modifier = Modifier) {
    Column(
        modifier,
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            hero?.match?.let { m ->
                Box(
                    Modifier
                        .background(BX.Green, RoundedCornerShape(4.dp))
                        .padding(horizontal = 8.dp, vertical = 3.dp)
                ) {
                    Text("$m% Match", color = BX.Black, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                }
            }
            if (hero?.isTv == true) {
                Box(
                    Modifier
                        .background(BX.Red, RoundedCornerShape(4.dp))
                        .padding(horizontal = 8.dp, vertical = 3.dp)
                ) {
                    Text("SERIES", color = BX.Ink, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                }
            }
            hero?.badge?.let { b ->
                Box(
                    Modifier
                        .background(BX.PanelHi, RoundedCornerShape(4.dp))
                        .padding(horizontal = 8.dp, vertical = 3.dp)
                ) {
                    Text(b, color = BX.Ink2, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                }
            }
        }

        // Live channel logo (channel tiles have no backdrop).
        val artUrl = hero?.artUrl
        if (artUrl != null && hero?.backdropUrl == null) {
            AsyncImage(
                model = artUrl,
                contentDescription = null,
                modifier = Modifier.height(64.dp).widthIn(max = 160.dp),
                contentScale = ContentScale.Fit
            )
        }

        Text(
            text = hero?.title ?: "",
            fontSize = 42.sp,
            fontWeight = FontWeight.Bold,
            color = BX.Ink,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )

        if (hero?.meta?.isNotEmpty() == true) {
            Text(
                text = hero.meta.joinToString("   •   "),
                fontSize = 15.sp,
                color = BX.Ink2,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        if (!hero?.overview.isNullOrBlank()) {
            Text(
                text = hero?.overview.orEmpty(),
                fontSize = 16.sp,
                color = BX.Ink2,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis
            )
        }

        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            PillButton(
                text = "Play",
                icon = Ic.Play,
                onClick = { hero?.onPlay?.invoke() }
            )
            PillButton(
                text = "More Info",
                icon = Ic.Info,
                filled = false,
                onClick = { hero?.onInfo?.invoke() }
            )
            hero?.saved?.let { saved ->
                PillButton(
                    text = if (saved.isTv) "Resume S${saved.season}E${saved.episode}" else "Resume",
                    icon = Ic.Play,
                    filled = false,
                    onClick = { hero?.onPlay?.invoke() }
                )
            }
        }
    }
}

// ---------------------------------------------------------------------------- rows

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun BrowseRow(
    row: RowSpec,
    edge: Dp,
    firstTileRequester: FocusRequester?,
    onFocusHero: (Hero) -> Unit,
    onRowFocused: () -> Unit
) {
    Column(
        Modifier.onFocusChanged { if (it.hasFocus) onRowFocused() },
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = row.title,
            fontSize = 20.sp,
            fontWeight = FontWeight.Bold,
            color = BX.Ink,
            modifier = Modifier.padding(start = edge)
        )
        LazyRow(
            modifier = Modifier.focusRestorer(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            contentPadding = PaddingValues(horizontal = edge)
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
    val size = tileSize(tile.kind)

    Box(
        Modifier
            .width(size.first)
            .height(size.second)
            .focusRequester(focusRequester)
            .onFocusChanged { state ->
                focused = state.isFocused
                if (state.isFocused) onFocusHero(tile.hero)
            }
            .clickable(onClick = tile.onClick)
    ) {
        FocusBox(Modifier.fillMaxSize(), focused) {
            Box(Modifier.fillMaxSize().clip(RoundedCornerShape(8.dp)).background(BX.Panel)) {
                if (!tile.imageUrl.isNullOrBlank()) {
                    AsyncImage(
                        model = tile.imageUrl,
                        contentDescription = tile.title,
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop
                    )
                } else {
                    SkeletonBox(Modifier.fillMaxSize())
                }

                // Channel name strip.
                if (tile.kind == TileKind.CHANNEL) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(32.dp)
                            .align(Alignment.BottomCenter)
                            .background(Brush.verticalGradient(0f to BX.Black.copy(alpha = 0f), 1f to BX.Black))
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
    }
}

private fun tileSize(kind: TileKind): Pair<Dp, Dp> = when (kind) {
    TileKind.LANDSCAPE -> 300.dp to 169.dp
    TileKind.POSTER -> 150.dp to 225.dp
    TileKind.TOP10 -> 140.dp to 210.dp
    TileKind.CHANNEL -> 200.dp to 112.dp
}
