package app.bizflix.tv.ui.search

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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import app.bizflix.tv.data.Library
import app.bizflix.tv.tmdb.Title
import app.bizflix.tv.tmdb.TmdbApi
import app.bizflix.tv.ui.details.DetailsActivity
import app.bizflix.tv.ui.putTitle
import app.bizflix.tv.ui.theme.BX
import app.bizflix.tv.ui.theme.DrawIcon
import app.bizflix.tv.ui.theme.Ic
import app.bizflix.tv.ui.theme.SkeletonBox
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** Search: small keyboard + suggestions/history on the left, results grid on the right. */
class SearchActivity : ComponentActivity() {

    private val tmdb = TmdbApi()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Library.init(this)
        setContent {
            BackHandler {
                if (isTaskRoot) startActivity(Intent(this, app.bizflix.tv.ui.MainActivity::class.java))
                finish()
            }
            MaterialTheme {
                SearchScreen(
                    tmdb = tmdb,
                    onOpen = { title ->
                        startActivity(
                            Intent(this, DetailsActivity::class.java).apply {
                                putTitle(this, title)
                            }
                        )
                    },
                    onBack = { finish() }
                )
            }
        }
    }
}

@Composable
private fun SearchScreen(
    tmdb: TmdbApi,
    onOpen: (Title) -> Unit,
    onBack: () -> Unit
) {
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<Title>>(emptyList()) }
    var searching by remember { mutableStateOf(false) }
    var history by remember { mutableStateOf(Library.searchHistory) }
    val firstKey = remember { FocusRequester() }

    LaunchedEffect(query) {
        if (query.length < 2) {
            results = emptyList(); searching = false; return@LaunchedEffect
        }
        delay(400)
        searching = true
        results = withContext(Dispatchers.IO) {
            runCatching { tmdb.searchMulti(query) }.getOrDefault(emptyList())
        }
        searching = false
    }
    LaunchedEffect(Unit) { runCatching { firstKey.requestFocus() } }

    Column(Modifier.fillMaxSize().background(BX.Bg).padding(horizontal = 40.dp, vertical = 28.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(44.dp).clickable(onClick = onBack), contentAlignment = Alignment.Center) {
                DrawIcon(Ic.Back, 24.dp, BX.Ink)
            }
            Spacer(Modifier.width(16.dp))
            Text("Search", color = BX.Ink, fontSize = 28.sp, fontWeight = FontWeight.Black)
            Spacer(Modifier.width(24.dp))
            Box(
                Modifier.weight(1f).height(50.dp).background(BX.Panel, RoundedCornerShape(8.dp)).padding(horizontal = 16.dp),
                contentAlignment = Alignment.CenterStart
            ) {
                Text(
                    if (query.isEmpty()) "Type a title…" else query,
                    color = if (query.isEmpty()) BX.Muted else BX.Ink,
                    fontSize = 18.sp, maxLines = 1, overflow = TextOverflow.Ellipsis
                )
            }
        }

        Spacer(Modifier.height(16.dp))

        Row(Modifier.weight(1f)) {
            // ---------- left: keyboard + history/suggestions ----------
            Column(Modifier.width(470.dp)) {
                Keyboard(firstKey = firstKey, onKey = { query += it }, onDel = { query = query.dropLast(1) }, onClear = { query = "" })
                Spacer(Modifier.height(16.dp))
                if (query.isBlank()) {
                    PanelTitle("Recent searches")
                    val recent = history.take(4)
                    if (recent.isEmpty()) {
                        Text("No recent searches yet.", color = BX.Muted, fontSize = 14.sp)
                    } else {
                        recent.forEach { h -> SuggestionRow(h) { query = h; Library.addSearch(h); history = Library.searchHistory } }
                    }
                } else {
                    PanelTitle("Suggestions")
                    val names = results.map { it.name }.distinct()
                    val ordered = names.sortedByDescending { n -> if (history.any { it.equals(n, true) }) 1 else 0 }.take(8)
                    if (searching && ordered.isEmpty()) {
                        Text("Searching…", color = BX.Muted, fontSize = 14.sp)
                    } else if (ordered.isEmpty()) {
                        Text("No suggestions.", color = BX.Muted, fontSize = 14.sp)
                    } else {
                        ordered.forEach { n ->
                            val fromHistory = history.any { it.equals(n, true) }
                            SuggestionRow(n, fromHistory) { query = n; Library.addSearch(n); history = Library.searchHistory }
                        }
                    }
                }
            }

            Spacer(Modifier.width(24.dp))

            // ---------- right: results grid ----------
            LazyVerticalGrid(
                columns = GridCells.Adaptive(120.dp),
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                if (results.isEmpty() && query.length >= 2 && !searching) {
                    item { Text("No results.", color = BX.Muted, fontSize = 16.sp) }
                }
                items(results, key = { "${it.id}_${it.isTv}" }) { title ->
                    ResultCard(title = title, onClick = {
                        Library.addSearch(query)
                        history = Library.searchHistory
                        onOpen(title)
                    })
                }
            }
        }
    }
}

@Composable
private fun PanelTitle(text: String) {
    Text(text, color = BX.Ink, fontSize = 15.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(bottom = 8.dp))
}

@Composable
private fun SuggestionRow(text: String, fromHistory: Boolean = false, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Row(
        Modifier
            .fillMaxWidth()
            .height(40.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(if (focused) BX.Ink else Color.Transparent)
            .border(1.dp, if (focused) BX.Ink else Color.Transparent, RoundedCornerShape(6.dp))
            .onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (fromHistory) {
            DrawIcon(Ic.Search, 16.dp, if (focused) BX.Black else BX.Muted)
            Spacer(Modifier.width(8.dp))
        }
        Text(text, color = if (focused) BX.Black else BX.Ink2, fontSize = 15.sp, fontWeight = if (fromHistory) FontWeight.Bold else FontWeight.Normal, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun Keyboard(firstKey: FocusRequester, onKey: (String) -> Unit, onDel: () -> Unit, onClear: () -> Unit) {
    val layout = listOf("ABCDEFG", "HIJKLMN", "OPQRSTU", "VWXYZ")
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        layout.forEachIndexed { rowIndex, letters ->
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                letters.forEach { ch ->
                    Key(
                        label = ch.toString(),
                        width = 62.dp,
                        modifier = if (rowIndex == 0 && ch == 'A') Modifier.focusRequester(firstKey) else Modifier
                    ) { onKey(ch.toString()) }
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            "1234567890".forEach { ch -> Key(label = ch.toString(), width = 41.dp) { onKey(ch.toString()) } }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Key("SPACE", width = 250.dp) { onKey(" ") }
            Key("DEL", width = 100.dp, onPress = onDel)
            Key("CLEAR", width = 108.dp, onPress = onClear)
        }
    }
}

@Composable
private fun Key(
    label: String,
    width: Dp = 40.dp,
    modifier: Modifier = Modifier,
    onPress: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    Box(
        modifier
            .width(width)
            .height(40.dp)
            .onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onPress)
            .background(if (focused) BX.Ink else BX.PanelHi, RoundedCornerShape(6.dp))
            .border(if (focused) 2.dp else 0.dp, if (focused) BX.Red else Color.Transparent, RoundedCornerShape(6.dp)),
        contentAlignment = Alignment.Center
    ) {
        Text(label, color = if (focused) BX.Black else BX.Ink, fontSize = 13.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun ResultCard(title: Title, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Column(
        Modifier
            .fillMaxWidth()
            .onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onClick),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(160.dp)
                .clip(RoundedCornerShape(7.dp))
                .border(if (focused) 3.dp else 0.dp, if (focused) BX.Ink else Color.Transparent, RoundedCornerShape(7.dp))
                .background(BX.Panel)
        ) {
            val art = TmdbApi.image(title.posterPath ?: title.backdropPath, "w342")
            if (art != null) {
                AsyncImage(model = art, contentDescription = title.name, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            } else {
                SkeletonBox(Modifier.fillMaxSize())
            }
        }
        Text(title.name, color = if (focused) BX.Ink else BX.Ink2, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}
