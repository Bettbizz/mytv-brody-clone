package app.bizflix.tv.ui.browse

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.Alignment.Companion.CenterVertically
import androidx.compose.ui.Alignment.Companion.TopStart
import androidx.compose.ui.Alignment.Companion.BottomCenter
import androidx.compose.ui.Alignment.Companion.Center
import app.bizflix.tv.data.Library
import app.bizflix.tv.tmdb.TmdbApi
import app.bizflix.tv.ui.theme.BX
import app.bizflix.tv.ui.theme.DrawIcon
import app.bizflix.tv.ui.theme.FocusBox
import app.bizflix.tv.ui.theme.Ic
import app.bizflix.tv.ui.theme.PillButton
import app.bizflix.tv.ui.theme.SkeletonBox
import coil.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.collections.buildMap
import kotlin.collections.buildList

/**
 * Option B: a pinned billboard that follows focus, with the rows underneath. Moving the
 * remote across the rows swaps the backdrop, logo, synopsis and buttons for whatever is focused.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun ImmersiveBrowseScreen(
    rows: List<RowSpec>,
    actions: Actions,
    modifier: Modifier = Modifier,
    onExit: () -> Unit = {}
) {
    val listState = rememberLazyListState()
    val coroutineScope = rememberCoroutineScope()
    var focusedHero by remember { mutableStateOf<Hero?>(null) }
    var focusedTileRequester by remember { mutableStateOf<FocusRequester?>(null) }

    // Initial hero = first tile of first row
    LaunchedEffect(rows) {
        focusedHero = rows.firstOrNull()?.tiles?.firstOrNull()?.hero
    }

    BoxWithConstraints(modifier.fillMaxSize()) {
        // ==================== BACKGROUND / BILLBOARD ====================
        Box(Modifier.fillMaxSize()) {
            // Backdrop
            AsyncImage(
                model = focusedHero?.backdropUrl,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
                placeholder = { SkeletonBox(Modifier.fillMaxSize()) }
            )

            // Dark gradient overlay
            Box(
                Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            0f to BX.Black.copy(alpha = 0f),
                            0.5f to BX.Black.copy(alpha = 0.6f),
                            1f to BX.Black
                        )
                    )
            )

            // Billboard content (left side)
            Column(
                Modifier
                    .fillMaxHeight()
                    .padding(64.dp)
                    .widthIn(min = 0.dp, max = 720.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
                horizontalAlignment = Alignment.Start
            ) {
                // Badge row
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    focusedHero?.match?.let { m ->
                        Box(
                            Modifier.padding(8.dp, 4.dp)
                                .background(BX.Green, RoundedCornerShape(4.dp))
                        ) {
                            Text("  $m% Match  ", color = BX.Black, fontWeight = FontWeight.Bold, fontSize = 12.sp, Modifier.padding(8.dp, 4.dp))
                        }
                    }
                    focusedHero?.isTv == true && {
                        Box(
                            Modifier.padding(8.dp, 4.dp)
                                .background(BX.Red, RoundedCornerShape(4.dp))
                        ) {
                            Text("  Series  ", color = BX.Ink, fontWeight = FontWeight.Bold, fontSize = 12.sp, Modifier.padding(8.dp, 4.dp))
                        }
                    }
                }

                // Title
                Text(
                    text = focusedHero?.title ?: "",
                    fontSize = 48.sp,
                    fontWeight = FontWeight.Bold,
                    color = BX.Ink,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )

                // Meta chips
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    focusedHero?.meta?.forEach { m ->
                        Text(text = m, fontSize = 16.sp, color = BX.Ink2)
                    }
                }

                // Overview
                Text(
                    text = focusedHero?.overview ?: "",
                    fontSize = 18.sp,
                    color = BX.Ink2,
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.width(600.dp)
                )

                // Action buttons
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    PillButton(text = "Play", icon = Ic.Play, onClick = { focusedHero?.onPlay?.invoke() })
                    PillButton(text = "Info", icon = Ic.Info, filled = false, onClick = { focusedHero?.onInfo?.invoke() })
                    focusedHero?.saved?.let { s ->
                        PillButton(
                            text = if (s.isTv) "Resume S${s.season}E${s.episode}" else "Resume",
                            icon = Ic.Play,
                            filled = false,
                            onClick = { focusedHero?.onPlay?.invoke() }
                        )
                    }
                    Library.Settings.autoPreview.get()?.let { _ ->
                        PillButton(text = "My List", icon = Ic.Plus, filled = false, onClick = {
                            focusedHero?.tmdbId?.let { id ->
                                // toggle my list would need access to Library
                            }
                        })
                    }
                }

                // Episodes strip (for series)
                focusedHero?.let { h ->
                    if (h.isTv && h.saved != null) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Episodes", fontSize = 16.sp, color = BX.Ink2)
                            (h.saved.season..h.saved.season + 4).forEach { ep ->
                                Box(
                                    Modifier
                                        .size(40.dp)
                                        .background(BX.PanelHi, RoundedCornerShape(4.dp))
                                        .wrapContentSize(Alignment.Center)
                                ) {
                                    Text("E$ep", fontSize = 12.sp, color = BX.Muted, textAlign = TextAlign.Center)
                                }
                            }
                        }
                    }
                }
            }
        }

        // ==================== ROWS LIST ====================
        Column(Modifier.fillMaxSize().padding(top = 200.dp)) {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(bottom = 120.dp)
                    .background(BX.Bg),
                contentPadding = PaddingValues(vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(32.dp)
            ) {
                itemsIndexed(rows) { rowIdx, row ->
                    Row(
                        Modifier.padding(horizontal = 64.dp),
                        horizontalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        // Row title
                        Text(text = row.title, fontSize = 24.sp, fontWeight = FontWeight.Bold, color = BX.Ink, modifier = Modifier
                            .width(320.dp)
                            .align(Alignment.CenterVertically)
                        )

                        // Tiles
                        val tileWidth = when (row.tiles.firstOrNull()?.kind) {
                            TileKind.LANDSCAPE -> 320.dp
                            TileKind.POSTER -> 160.dp
                            TileKind.TOP10 -> 140.dp
                            TileKind.CHANNEL -> 240.dp
                            else -> 160.dp
                        }

                        val tileHeight = when (row.tiles.firstOrNull()?.kind) {
                            TileKind.LANDSCAPE -> 180.dp
                            TileKind.POSTER -> 240.dp
                            TileKind.TOP10 -> 210.dp
                            TileKind.CHANNEL -> 135.dp
                            else -> 240.dp
                        }

                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(16.dp),
                            contentPadding = PaddingValues(start = 320.dp + 16.dp, end = 64.dp)
                        ) {
                            itemsIndexed(row.tiles) { tileIdx, tile ->
                                val requester = remember { FocusRequester() }
                                val hasFocus = remember { mutableStateOf(false) }
                                val scale = remember { mutableStateOf(1f) }

                                FocusBox(
                                    modifier = Modifier
                                        .size(tileWidth, tileHeight)
                                        .fillMaxHeight()
                                        .focusRequester(requester)
                                        .onFocusChanged { f ->
                                            hasFocus.value = f.isFocused
                                            if (f.isFocused) {
                                                focusedHero = tile.hero
                                                focusedTileRequester = requester
                                            }
                                        },
                                    hasFocus = hasFocus.value,
                                    content = {
                                        Box(Modifier.fillMaxSize()) {
                                            AsyncImage(
                                                model = tile.imageUrl,
                                                contentDescription = tile.title,
                                                modifier = Modifier
                                                    .fillMaxSize()
                                                    .clip(RoundedCornerShape(8.dp)),
                                                contentScale = ContentScale.Crop,
                                                placeholder = { SkeletonBox(Modifier.fillMaxSize()) }
                                            )

                                            // Progress bar
                                            if (tile.progress > 0f) {
                                                Box(
                                                    Modifier
                                                        .fillMaxWidth()
                                                        .height(4.dp)
                                                        .align(Alignment.BottomCenter)
                                                        .background(BX.Muted, RoundedCornerShape(2.dp))
                                                ) {
                                                    Box(
                                                        Modifier
                                                            .fillMaxHeight()
                                                            .width(tile.progress * 1f)
                                                            .background(BX.Red, RoundedCornerShape(2.dp))
                                                    )
                                                }
                                            }

                                            // Rank badge (for top10)
                                            if (tile.kind == TileKind.TOP10 && tile.rank > 0) {
                                                Box(
                                                    Modifier
                                                        .padding(8.dp)
                                                        .align(Alignment.TopStart)
                                                        .background(BX.Red, RoundedCornerShape(4.dp))
                                                ) {
                                                    Text("#${tile.rank}", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = BX.Ink, Modifier.padding(8.dp, 4.dp))
                                                }
                                            }

                                            // Title overlay
                                            Box(
                                                Modifier
                                                    .fillMaxWidth()
                                                    .padding(8.dp)
                                                    .align(Alignment.BottomCenter)
                                            ) {
                                                Text(
                                                    text = tile.title,
                                                    fontSize = 14.sp,
                                                    fontWeight = FontWeight.Medium,
                                                    color = BX.Ink,
                                                    maxLines = 2,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                        }
                                    }
                                ) {
                                    Box(Modifier
                                        .fillMaxSize()
                                        .clip(RoundedCornerShape(8.dp))
                                        .focusable()
                                    ) {
                                        // Focusable area
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // ==================== BOTTOM NAV HINT ====================
        Box(
            Modifier
                .fillMaxWidth()
                .height(80.dp)
                .align(Alignment.BottomCenter)
                .background(
                    Brush.verticalGradient(
                        0f to BX.Black.copy(alpha = 0f),
                        1f to BX.Black
                    )
                )
        ) {
            Row(
                Modifier.padding(horizontal = 64.dp),
                horizontalArrangement = Arrangement.spacedBy(24.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                DrawIcon(Ic.Back, 28.dp, BX.Muted)
                DrawIcon(Ic.Play, 28.dp, BX.Ink2)
                DrawIcon(Ic.Info, 28.dp, BX.Muted)
            }
        }
    }
}