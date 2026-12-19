package app.bizflix.tv.ui.live

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.bizflix.tv.sources.NuvioSportsApi
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

private val SP_BG = Color(0xFF08090B)
private val SP_PANEL = Color(0xFF121419)
private val SP_LINE = Color.White.copy(alpha = 0.10f)
private val SP_MUT = Color(0xFF9BA1AD)
private val SP_LIVE = Color(0xFFFF3B3B)
private val SP_GOLD = Color(0xFFFFCF6B)

private val CREST_PALETTE = listOf(
    Color(0xFF1F3A93), Color(0xFFC8102E), Color(0xFF2E8B57), Color(0xFFF59E0B),
    Color(0xFF0EA5E9), Color(0xFF8B0000), Color(0xFF5B3FA0), Color(0xFF1D4ED8)
)

// Top-tier football leagues for "Live Now" chip
private val TOP_LEAGUES = setOf(
    "Premier League", "La Liga", "Serie A", "Bundesliga", "Ligue 1",
    "Champions League", "Europa League", "Conference League",
    "World Cup", "European Championship", "Copa America", "AFC Asian Cup",
    "Nations League", "Copa Libertadores", "Copa Sudamericana"
)

// Basketball leagues
private val BASKETBALL_LEAGUES = setOf("NBA", "EuroLeague", "Basketball Champions League", "FIBA")

// Athletics/Track events
private val ATHLETICS_CATEGORIES = setOf("athletics", "track and field", "marathon", "diamond league")

// Major events (including wrestling replays per owner request)
private val MAJOR_EVENTS = setOf("formula 1", "f1", "boxing", "ufc", "mma", "cricket", "tennis", "atp", "wta", "grand slam", "wrestling", "wwe", "aew", "nxt", "wrestlemania")

/** Check if match is top-tier football for "Live Now" */
private fun isTopLeagueFootball(m: NuvioSportsApi.Match): Boolean {
    val isFootball = m.category.equals("football", true) || m.category.equals("soccer", true) ||
        m.league.contains("football", true) || m.league.contains("soccer", true)
    if (!isFootball) return false
    val isAmerican = m.league.contains("american", true) ||
        m.category.equals("american_football", true) || m.category.equals("college", true)
    if (isAmerican) return false
    return TOP_LEAGUES.any { m.league.contains(it, true) }
}

/** Check if match is football (soccer) */
private fun isFootball(m: NuvioSportsApi.Match): Boolean {
    val isFootball = m.category.equals("football", true) || m.category.equals("soccer", true) ||
        m.league.contains("football", true) || m.league.contains("soccer", true)
    val isAmerican = m.league.contains("american", true) ||
        m.category.equals("american_football", true) || m.category.equals("college", true)
    return isFootball && !isAmerican
}

/** Check if match is basketball */
private fun isBasketball(m: NuvioSportsApi.Match): Boolean {
    return m.category.equals("basketball", true) || BASKETBALL_LEAGUES.any { m.league.contains(it, true) }
}

/** Check if match is athletics */
private fun isAthletics(m: NuvioSportsApi.Match): Boolean {
    return ATHLETICS_CATEGORIES.any { m.category.contains(it, true) || m.league.contains(it, true) }
}

/** Check if match is a major event */
private fun isMajorEvent(m: NuvioSportsApi.Match): Boolean {
    val cat = m.category.lowercase()
    val lea = m.league.lowercase()
    return MAJOR_EVENTS.any { cat.contains(it) || lea.contains(it) }
}

/** Check if match kickoff is today */
private fun isToday(m: NuvioSportsApi.Match): Boolean {
    val cal = parseDate(m.date) ?: return false
    val now = Calendar.getInstance()
    return cal.get(Calendar.YEAR) == now.get(Calendar.YEAR) &&
        cal.get(Calendar.DAY_OF_YEAR) == now.get(Calendar.DAY_OF_YEAR)
}

/** Sports tab, "Sports screen v2": feature live match + starting soon + 4x2 grid. */
@Composable
fun SportsScreen(
    sports: List<NuvioSportsApi.Match>,
    loading: Boolean,
    modifier: Modifier = Modifier,
    error: String? = null,
    onMatch: (NuvioSportsApi.Match) -> Unit
) {
    // The switcher opens on "Football" (a full slate) instead of "Live Now", which is often empty.
    var filter by remember { mutableStateOf("Football") }
    val chipFocusRequesters = remember { mutableMapOf<String, FocusRequester>() }
    val chips = remember { listOf("Live Now", "Live Others", "Today", "Football") }

    // Claim focus for the switcher when the Sports screen appears, landing on the selected chip.
    LaunchedEffect(Unit) {
        delay(200)
        runCatching { chipFocusRequesters[filter]?.requestFocus() }
    }

    val filtered = remember(sports, filter) {
        val base = when (filter) {
            "Live Now" -> sports.filter { it.isLive && isTopLeagueFootball(it) }
            "Live Others" -> sports.filter { it.isLive && !isTopLeagueFootball(it) && (isFootball(it) || isBasketball(it) || isAthletics(it) || isMajorEvent(it)) }
            "Today" -> sports.filter { isToday(it) }
            "Football" -> sports.filter { isFootball(it) }
            else -> sports
        }
        base.sortedWith(
            compareBy<NuvioSportsApi.Match> { if (it.isLive) 0 else 1 }
                .thenBy { it.date.orEmpty() }
        )
    }
    // Dedupe by id so a match never shows in two places.
    // Feature card criterion: first live match in the selected filter (sorted live-first, then
    // earliest kickoff); if nothing is live, the next match up in the filter.
    val live = filtered.filter { it.isLive }
    val featured = live.firstOrNull() ?: filtered.firstOrNull()
    val nowMs = System.currentTimeMillis()
    val soon = filtered.filter {
        it.id != featured?.id && !it.isLive && it.score.isNullOrBlank() &&
            (parseDate(it.date)?.timeInMillis ?: Long.MAX_VALUE) >= nowMs - 5L * 60_000L
    }.take(3)
    val soonIds = soon.map { it.id }.toSet()
    val gridMatches = filtered.filter { it.id != featured?.id && it.id !in soonIds }

    Column(modifier = modifier) {
        // Sports switcher. Every chip is its own focus target so D-pad Left/Right moves along the row
        // and OK selects. The row itself is NOT focusable: a focusable row used to grab focus, leaving
        // the chips looking unselectable (OK did nothing and Left/Right never moved them).
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .focusGroup(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            chips.forEach { chip ->
                val chipReq = chipFocusRequesters.getOrPut(chip) { FocusRequester() }
                var f by remember(chip) { mutableStateOf(false) }
                Row(
                    modifier = Modifier
                        .height(34.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(if (chip == filter) SP_LIVE.copy(alpha = 0.18f) else Color.White.copy(alpha = 0.07f))
                        .border(1.5.dp, if (f) SP_GOLD else Color.Transparent, RoundedCornerShape(999.dp))
                        .onFocusChanged { st ->
                            f = st.isFocused
                            // Focus is the selection: walking onto a chip switches the list under it.
                            if (st.isFocused) filter = chip
                        }
                        // onKeyEvent / focusRequester before clickable() so the handler is an ancestor of
                        // the focus target clickable() creates (see CompactChannelRow for the same note).
                        .focusRequester(chipReq)
                        .onKeyEvent { event ->
                            if (event.type != KeyEventType.KeyDown) return@onKeyEvent false
                            val i = chips.indexOf(chip)
                            when (event.key) {
                                Key.DirectionRight -> {
                                    if (i in 0 until chips.lastIndex) {
                                        chipFocusRequesters.getOrPut(chips[i + 1]) { FocusRequester() }.requestFocus()
                                    }
                                    true
                                }
                                Key.DirectionLeft -> {
                                    if (i > 0) {
                                        chipFocusRequesters.getOrPut(chips[i - 1]) { FocusRequester() }.requestFocus()
                                    }
                                    true
                                }
                                else -> false
                            }
                        }
                        .clickable { filter = chip }
                        .padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (chip == "Live Now") {
                        Box(Modifier.size(7.dp).clip(CircleShape).background(SP_LIVE))
                        Spacer(Modifier.width(6.dp))
                    }
                    Text(
                        chip,
                        color = if (chip == filter) Color(0xFFFFD4D4) else SP_MUT,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1
                    )
                }
            }
        }

        if (error != null) {
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color(0xFF3A1418))
                    .border(1.dp, SP_LIVE.copy(alpha = 0.55f), RoundedCornerShape(10.dp))
                    .padding(horizontal = 14.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(error, color = Color(0xFFFFD4D4), fontSize = 13.sp, fontWeight = FontWeight.Bold)
                if (sports.isNotEmpty()) {
                    Spacer(Modifier.width(8.dp))
                    Text("Showing last saved fixtures", color = SP_MUT, fontSize = 12.sp)
                }
            }
        }

        Spacer(Modifier.height(12.dp))

        if (loading) {
            Row(Modifier.weight(0.42f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(Modifier.weight(1.4f).fillMaxHeight().clip(RoundedCornerShape(12.dp)).background(SP_PANEL))
                Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    repeat(3) { Box(Modifier.fillMaxWidth().weight(1f).clip(RoundedCornerShape(10.dp)).background(SP_PANEL)) }
                }
            }
            Spacer(Modifier.height(12.dp))
            Row(Modifier.weight(0.58f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                repeat(4) { Box(Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(10.dp)).background(SP_PANEL)) }
            }
        } else if (featured == null) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(if (error != null) "Sports addon unreachable" else "No matches right now", color = SP_MUT, fontSize = 15.sp)
                    if (error != null) {
                        Spacer(Modifier.height(6.dp))
                        Text("Check the addon address in Bizflix Settings.", color = SP_MUT, fontSize = 13.sp)
                    }
                }
            }
        } else {
            Row(
                modifier = Modifier.weight(0.42f).fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                FeatureMatchCard(
                    match = featured,
                    modifier = Modifier.weight(1.4f).fillMaxHeight(),
                    onUp = { chipFocusRequesters[filter]?.requestFocus() },
                    onMatch = onMatch
                )
                Column(
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        "STARTING SOON",
                        color = SP_MUT,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = 1.2.sp
                    )
                    if (soon.isEmpty()) {
                        Box(
                            Modifier.fillMaxWidth().weight(1f).clip(RoundedCornerShape(10.dp)).background(SP_PANEL),
                            contentAlignment = Alignment.Center
                        ) {
                            Text("Nothing else scheduled", color = SP_MUT, fontSize = 12.sp)
                        }
                    } else {
                        soon.forEach { m ->
                            StartingSoonRow(
                                match = m,
                                modifier = Modifier.fillMaxWidth().weight(1f),
                                onMatch = onMatch
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(12.dp))

            LazyVerticalGrid(
                columns = GridCells.Fixed(4),
                modifier = Modifier.weight(0.58f).fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(bottom = 24.dp)
            ) {
                gridItems(gridMatches, key = { it.id.ifBlank { it.title } }) { m ->
                    SportsGridCard(
                        match = m,
                        modifier = Modifier.fillMaxWidth().height(124.dp),
                        onUp = if (gridMatches.indexOf(m) < 4) {
                            { chipFocusRequesters[filter]?.requestFocus() }
                        } else null,
                        onMatch = onMatch
                    )
                }
            }
        }
    }
}

@Composable
private fun FeatureMatchCard(
    match: NuvioSportsApi.Match,
    modifier: Modifier = Modifier,
    onUp: (() -> Unit)? = null,
    onMatch: (NuvioSportsApi.Match) -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    val (home, away) = teams(match)
    val (hs, as_) = scorePair(match)
    val shape = RoundedCornerShape(12.dp)
    Box(
        modifier = modifier
            .clip(shape)
            .background(
                Brush.linearGradient(
                    listOf(Color(0xFF2A0F14), SP_PANEL, Color(0xFF0C0D10))
                )
            )
            .border(2.dp, if (focused) SP_GOLD else SP_LINE, shape)
            .onFocusChanged { focused = it.isFocused }
            .onKeyEvent { e ->
                if (e.type == KeyEventType.KeyDown && e.key == Key.DirectionUp && onUp != null) {
                    onUp()
                    true
                } else false
            }
            .clickable { onMatch(match) }
            .padding(16.dp)
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    match.league.ifBlank { match.category.ifBlank { "Live sport" } },
                    color = Color.White,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (match.isLive) {
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(5.dp))
                            .background(SP_LIVE)
                            .padding(horizontal = 8.dp, vertical = 3.dp)
                    ) {
                        Text(
                            "LIVE ${match.clock.orEmpty()}".trim(),
                            color = Color.White,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.ExtraBold,
                            letterSpacing = 0.8.sp
                        )
                    }
                } else {
                    Text(
                        kickoff(match.date),
                        color = SP_GOLD,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.ExtraBold
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Crest(home, 50.dp, 18.sp)
                    Text(
                        home,
                        color = Color.White,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.ExtraBold,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        if (hs != null && as_ != null) "$hs–$as_" else "vs",
                        color = Color.White,
                        fontSize = 34.sp,
                        fontWeight = FontWeight.ExtraBold
                    )
                    if (match.isLive) {
                        Text(
                            "LIVE",
                            color = SP_LIVE,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.8.sp
                        )
                    }
                }
                Column(
                    modifier = Modifier.weight(1f),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Crest(away, 50.dp, 18.sp)
                    Text(
                        away,
                        color = Color.White,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.ExtraBold,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(
                    Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(Color.White)
                        .padding(horizontal = 12.dp, vertical = 5.dp)
                ) {
                    Text("Watch", color = Color.Black, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }
                val srcCount = match.sources.size
                if (srcCount > 0) {
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(Color.White.copy(alpha = 0.12f))
                            .padding(horizontal = 12.dp, vertical = 5.dp)
                    ) {
                        Text(
                            if (srcCount == 1) "1 stream" else "$srcCount streams",
                            color = Color.White,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun StartingSoonRow(
    match: NuvioSportsApi.Match,
    modifier: Modifier = Modifier,
    onMatch: (NuvioSportsApi.Match) -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(10.dp)
    val (home, away) = teams(match)
    Row(
        modifier = modifier
            .clip(shape)
            .background(SP_PANEL)
            .border(1.5.dp, if (focused) SP_GOLD else SP_LINE, shape)
            .onFocusChanged { focused = it.isFocused }
            .clickable { onMatch(match) }
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Column(Modifier.width(58.dp)) {
            Text(
                kickoff(match.date),
                color = SP_GOLD,
                fontSize = 15.sp,
                fontWeight = FontWeight.ExtraBold,
                maxLines = 1
            )
            Text(
                inLabel(match.date),
                color = SP_MUT,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1
            )
        }
        Column(Modifier.weight(1f)) {
            Text(
                "$home vs $away",
                color = Color.White,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                match.league.ifBlank { match.category },
                color = SP_MUT,
                fontSize = 10.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Crest(home, 22.dp, 9.sp)
            Crest(away, 22.dp, 9.sp)
        }
    }
}

@Composable
private fun SportsGridCard(
    match: NuvioSportsApi.Match,
    modifier: Modifier = Modifier,
    onUp: (() -> Unit)? = null,
    onMatch: (NuvioSportsApi.Match) -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(10.dp)
    val (home, away) = teams(match)
    val (hs, as_) = scorePair(match)
    val finished = !match.isLive && hs != null && as_ != null
    val barColor = when {
        match.isLive -> SP_LIVE
        finished -> Color(0xFF5B6170)
        else -> SP_GOLD
    }
    Column(
        modifier = modifier
            .clip(shape)
            .background(SP_PANEL)
            .border(2.dp, if (focused) SP_GOLD else SP_LINE, shape)
            .onFocusChanged { focused = it.isFocused }
            // Up from the top row goes back to the league chips; the grid otherwise swallows Up and the
            // chips become unreachable after the first entry.
            .onKeyEvent { e ->
                if (e.type == KeyEventType.KeyDown && e.key == Key.DirectionUp && onUp != null) {
                    onUp()
                    true
                } else false
            }
            .clickable { onMatch(match) }
    ) {
        Box(Modifier.fillMaxWidth().height(3.dp).background(barColor))
        Column(
            modifier = Modifier.fillMaxSize().padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    match.league.ifBlank { match.category.ifBlank { "Sport" } },
                    color = SP_MUT,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                val badge = when {
                    match.isLive -> match.clock?.takeIf { it.isNotBlank() } ?: "LIVE"
                    finished -> "FT"
                    else -> kickoff(match.date)
                }
                if (match.isLive) {
                    Box(
                        Modifier.clip(RoundedCornerShape(4.dp)).background(SP_LIVE).padding(horizontal = 5.dp, vertical = 1.dp)
                    ) {
                        Text(badge, color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.ExtraBold)
                    }
                } else {
                    Text(badge, color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.ExtraBold)
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                TeamLine(home, if (hs != null && as_ != null) hs else null)
                TeamLine(away, if (hs != null && as_ != null) as_ else null)
            }
        }
    }
}

@Composable
private fun TeamLine(name: String, score: String?) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Crest(name, 24.dp, 10.sp)
        Text(
            name,
            color = Color(0xFFE8E8EA),
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        Text(
            score ?: "·",
            color = if (score != null) Color.White else SP_MUT,
            fontSize = 14.sp,
            fontWeight = FontWeight.ExtraBold
        )
    }
}

@Composable
private fun Crest(name: String, size: Dp, font: androidx.compose.ui.unit.TextUnit) {
    val base = remember(name) {
        if (name.isBlank()) Color(0xFF444A56)
        else CREST_PALETTE[(name.hashCode() and 0x7FFFFFFF) % CREST_PALETTE.size]
    }
    val tint = if (base == Color(0xFFFFFFFF)) Color(0xFF111111) else Color.White
    Box(
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .background(base)
            .border(1.dp, Color.White.copy(alpha = 0.25f), CircleShape),
        contentAlignment = Alignment.Center
    ) {
        Text(
            initials(name),
            color = if (name.isBlank()) Color(0xFF8C93A0) else tint,
            fontSize = font,
            fontWeight = FontWeight.ExtraBold,
            maxLines = 1
        )
    }
}

private fun initials(name: String): String {
    val words = name.trim().split(Regex("\\s+")).map { w -> w.replace(Regex("[^A-Za-z0-9]"), "") }.filter { it.isNotBlank() }
    if (words.isEmpty()) return "?"
    return when {
        words.size == 1 -> words[0].take(2).uppercase(Locale.ROOT)
        else -> (words[0].first().toString() + words[1].first().toString()).uppercase(Locale.ROOT)
    }
}

private fun teams(m: NuvioSportsApi.Match): Pair<String, String> {
    val title = m.title.trim()
    var parts = title.split(Regex("\\s+(?:vs\\.?|v\\.?|at|@)\\s+", RegexOption.IGNORE_CASE))
    if (parts.size < 2) parts = title.split(Regex("\\s+[-–]\\s+"))
    if (parts.size >= 2) {
        val filtered = parts.map { it.trim() }.filter { it.isNotBlank() }
        if (filtered.size >= 2) return filtered[0] to filtered.drop(1).joinToString(" / ")
    }
    return title to ""
}

private fun scorePair(m: NuvioSportsApi.Match): Pair<String?, String?> {
    val raw = m.score?.trim().orEmpty()
    if (raw.isBlank()) return null to null
    val parts = raw.split(Regex("\\s*[-:–]\\s*")).filter { it.isNotBlank() }
    if (parts.size < 2) return null to null
    return parts[0].trim() to parts[1].trim()
}

private fun parseDate(raw: String?): Calendar? {
    if (raw.isNullOrBlank()) return null
    val trimmed = raw.trim()
    // Nuvio's /api/matches sends epoch milliseconds as a string.
    if (trimmed.all { it.isDigit() }) {
        val v = trimmed.toLongOrNull() ?: return null
        val ms = if (v < 100_000_000_000L) v * 1000L else v
        val c = Calendar.getInstance()
        c.timeInMillis = ms
        return c
    }
    val patterns = listOf(
        "yyyy-MM-dd'T'HH:mm:ss.SSSXXX", "yyyy-MM-dd'T'HH:mm:ssXXX",
        "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", "yyyy-MM-dd'T'HH:mm:ss'Z'",
        "yyyy-MM-dd'T'HH:mm", "yyyy-MM-dd HH:mm", "yyyy-MM-dd HH:mm:ss"
    )
    for (p in patterns) {
        try {
            val d = SimpleDateFormat(p, Locale.US).parse(raw) ?: continue
            val c = Calendar.getInstance()
            c.time = d
            return c
        } catch (_: Throwable) { /* next pattern */ }
    }
    return null
}

private fun kickoff(raw: String?): String {
    val c = parseDate(raw) ?: return "--:--"
    return String.format(Locale.US, "%02d:%02d", c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE))
}

private fun inLabel(raw: String?): String {
    val c = parseDate(raw) ?: return ""
    val mins = ((c.timeInMillis - System.currentTimeMillis()) / 60000L).toInt()
    if (mins <= 0) return "now"
    return when {
        mins < 60 -> "in ${mins} min"
        mins < 1440 -> "in ${mins / 60} h"
        else -> "in ${mins / 1440} d"
    }
}
