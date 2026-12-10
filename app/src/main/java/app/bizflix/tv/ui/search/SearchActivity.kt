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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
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

/** Search screen with a D-pad friendly on-screen keyboard and a results row. */
class SearchActivity : ComponentActivity() {

    private val tmdb = TmdbApi()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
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
    val firstKey = remember { FocusRequester() }

    LaunchedEffect(query) {
        if (query.length < 2) {
            results = emptyList()
            searching = false
            return@LaunchedEffect
        }
        delay(400)
        searching = true
        results = withContext(Dispatchers.IO) {
            runCatching { tmdb.searchMulti(query) }.getOrDefault(emptyList())
        }
        searching = false
    }

    LaunchedEffect(Unit) { runCatching { firstKey.requestFocus() } }

    Column(
        Modifier
            .fillMaxSize()
            .background(BX.Bg)
            .padding(horizontal = 56.dp, vertical = 40.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(44.dp).clickable(onClick = onBack),
                contentAlignment = Alignment.Center
            ) {
                DrawIcon(Ic.Back, 24.dp, BX.Ink)
            }
            Spacer(Modifier.width(18.dp))
            Text("Search", color = BX.Ink, fontSize = 30.sp, fontWeight = FontWeight.Black)
        }

        Spacer(Modifier.height(18.dp))

        Box(
            Modifier
                .fillMaxWidth()
                .height(58.dp)
                .background(BX.Panel, RoundedCornerShape(8.dp))
                .padding(horizontal = 18.dp),
            contentAlignment = Alignment.CenterStart
        ) {
            Text(
                text = if (query.isEmpty()) "Type a title…" else query,
                color = if (query.isEmpty()) BX.Muted else BX.Ink,
                fontSize = 20.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        Spacer(Modifier.height(18.dp))

        val layout = listOf("ABCDEFG", "HIJKLMN", "OPQRSTU", "VWXYZ")
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            layout.forEachIndexed { rowIndex, letters ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    letters.forEach { ch ->
                        Key(
                            label = ch.toString(),
                            modifier = if (rowIndex == 0 && ch == 'A') Modifier.focusRequester(firstKey) else Modifier
                        ) { query += ch }
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                "1234567890".forEach { ch ->
                    Key(label = ch.toString()) { query += ch }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Key("SPACE", width = 186.dp) { query += " " }
                Key("DEL", width = 90.dp) { query = query.dropLast(1) }
                Key("CLEAR", width = 100.dp) { query = "" }
            }
        }

        Spacer(Modifier.height(18.dp))

        Text(
            text = when {
                searching -> "Searching…"
                query.length >= 2 -> "${results.size} result${if (results.size == 1) "" else "s"}"
                else -> "Enter at least 2 letters"
            },
            color = BX.Muted,
            fontSize = 14.sp
        )

        Spacer(Modifier.height(12.dp))

        LazyRow(
            modifier = Modifier.weight(1f),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.Top
        ) {
            items(results, key = { "${it.id}_${it.isTv}" }) { title ->
                ResultCard(title = title, onClick = { onOpen(title) })
            }
        }
    }
}

@Composable
private fun Key(
    label: String,
    width: Dp = 54.dp,
    modifier: Modifier = Modifier,
    onPress: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    Box(
        modifier
            .width(width)
            .height(46.dp)
            .onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onPress)
            .background(if (focused) BX.Ink else BX.PanelHi, RoundedCornerShape(6.dp))
            .border(
                width = if (focused) 3.dp else 0.dp,
                color = if (focused) BX.Red else Color.Transparent,
                shape = RoundedCornerShape(6.dp)
            ),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = if (focused) BX.Black else BX.Ink,
            fontSize = 15.sp,
            fontWeight = FontWeight.Bold
        )
    }
}

@Composable
private fun ResultCard(title: Title, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Column(
        Modifier
            .width(110.dp)
            .onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onClick),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(160.dp)
                .clip(RoundedCornerShape(7.dp))
                .border(
                    width = if (focused) 3.dp else 0.dp,
                    color = if (focused) BX.Ink else Color.Transparent,
                    shape = RoundedCornerShape(7.dp)
                )
                .background(BX.Panel)
        ) {
            val art = TmdbApi.image(title.posterPath ?: title.backdropPath, "w342")
            if (art != null) {
                AsyncImage(
                    model = art,
                    contentDescription = title.name,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop
                )
            } else {
                SkeletonBox(Modifier.fillMaxSize())
            }
        }
        Text(
            title.name,
            color = if (focused) BX.Ink else BX.Ink2,
            fontSize = 12.sp,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}
