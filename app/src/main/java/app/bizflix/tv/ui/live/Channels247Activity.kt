package app.bizflix.tv.ui.live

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
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items as lazyItems
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.itemsIndexed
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import app.bizflix.tv.data.Library
import app.bizflix.tv.sources.LiveTvRepository.LiveChannel
import app.bizflix.tv.sources.LiveTvRepository
import app.bizflix.tv.ui.player.PlayerActivity
import app.bizflix.tv.ui.theme.BX
import app.bizflix.tv.ui.theme.DrawIcon
import app.bizflix.tv.ui.theme.Ic
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * 24/7 hub: always-on channels by genre, the Pluto TV line-up, and virtual country channels
 * that play a country's movies or series back-to-back.
 */
class Channels247Activity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Library.init(this)
        LiveTvRepository.ensureInit(this)
        setContent {
            BackHandler {
                if (isTaskRoot) startActivity(Intent(this, app.bizflix.tv.ui.MainActivity::class.java))
                finish()
            }
            MaterialTheme {
                Channels247Screen(
                    onBack = { finish() },
                    onPlay = { playChannel(it) },
                    onCountry = { country, tv ->
                        startActivity(
                            Intent(this, CountryChannelActivity::class.java)
                                .putExtra("country", country.code)
                                .putExtra("countryName", country.label)
                                .putExtra("isTv", tv)
                        )
                    }
                )
            }
        }
    }

    private fun playChannel(c: Triple<String, Int, LiveChannel>) {
        Library.lastWatchedChannel = "${c.first}:${c.second}"
        Library.lastWatchedChannelName = c.third.name
        startActivity(
            Intent(this, PlayerActivity::class.java).apply {
                putExtra("tmdb_id", -1)
                putExtra("name", c.third.name)
                putExtra("is_series", false)
                putExtra("queryOverride", "${c.first}:${c.second}")
            }
        )
    }
}

private data class CountryOpt(val label: String, val code: String)

private val COUNTRIES_247 = listOf(
    CountryOpt("South Africa", "ZA"), CountryOpt("Nigeria", "NG"), CountryOpt("Kenya", "KE"),
    CountryOpt("Ghana", "GH"), CountryOpt("Egypt", "EG"), CountryOpt("Morocco", "MA"),
    CountryOpt("Ethiopia", "ET"), CountryOpt("Tanzania", "TZ"), CountryOpt("Uganda", "UG"),
    CountryOpt("Zimbabwe", "ZW"), CountryOpt("Namibia", "NA"), CountryOpt("Senegal", "SN"),
    CountryOpt("Ivory Coast", "CI"), CountryOpt("Cameroon", "CM"),
    CountryOpt("United States", "US"), CountryOpt("United Kingdom", "GB"),
    CountryOpt("Canada", "CA"), CountryOpt("France", "FR"), CountryOpt("Germany", "DE"),
    CountryOpt("Spain", "ES"), CountryOpt("Italy", "IT"), CountryOpt("India", "IN"),
    CountryOpt("Japan", "JP"), CountryOpt("South Korea", "KR"), CountryOpt("Brazil", "BR")
)

private val GENRES_247 = listOf(
    "Action", "Comedy", "Drama", "Thriller", "Sci-Fi", "Horror", "Romance",
    "Animation", "Family", "Documentary", "Crime", "Reality"
)

private fun genreMatches(genre: String, ch: LiveChannel): Boolean {
    val s = "${ch.name} ${ch.group.orEmpty()}".lowercase()
    // Sports and news are not 24/7 entertainment channels.
    if (listOf("sport", "espn", "news", "cnn", "msnbc", "fox news", "weather").any { s.contains(it) }) return false
    return when (genre) {
        "Action" -> listOf("action", "adrenaline", "adventure").any { s.contains(it) }
        "Comedy" -> listOf("comedy", "laugh", "sitcom").any { s.contains(it) }
        "Drama" -> listOf("drama", "drama", "love").any { s.contains(it) }
        "Thriller" -> listOf("thriller", "mystery", "crime").any { s.contains(it) }
        "Sci-Fi" -> listOf("sci-fi", "scifi", "science fiction", "space").any { s.contains(it) }
        "Horror" -> listOf("horror", "zombie", "haunt").any { s.contains(it) }
        "Romance" -> listOf("romance", "love", "dating").any { s.contains(it) }
        "Animation" -> listOf("animation", "anime", "cartoon", "kids").any { s.contains(it) }
        "Family" -> listOf("family", "kids", "junior").any { s.contains(it) }
        "Documentary" -> listOf("documentary", "docu", "nature", "history").any { s.contains(it) }
        "Crime" -> listOf("crime", "detective", "murder", "law & order").any { s.contains(it) }
        "Reality" -> listOf("reality", "bake", "housewives", "top model").any { s.contains(it) }
        else -> true
    }
}

private enum class Tab247(val label: String) { GENRES("Genres"), PLUTO("Pluto"), COUNTRIES("Countries") }

@Composable
private fun Channels247Screen(
    onBack: () -> Unit,
    onPlay: (Triple<String, Int, LiveChannel>) -> Unit,
    onCountry: (CountryOpt, Boolean) -> Unit
) {
    var tab by remember { mutableStateOf(Tab247.GENRES) }
    var isTv by remember { mutableStateOf(false) }
    var genre by remember { mutableStateOf("Action") }
    var channels by remember { mutableStateOf<List<Triple<String, Int, LiveChannel>>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    val firstTab = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        loading = true
        channels = withContext(Dispatchers.IO) {
            val providers = listOf("PLUTO_TV", "US_TV", "UK_TV", "WORLD_MOVIES", "DOCUMENTARY")
            providers.flatMap { p ->
                runCatching { LiveTvRepository.getChannels(p) }
                    .getOrDefault(emptyList())
                    .mapIndexed { i, ch -> Triple(p, i, ch) }
            }
        }
        loading = false
    }
    LaunchedEffect(Unit) { delay(100); runCatching { firstTab.requestFocus() } }

    val pluto = remember(channels) { channels.filter { it.first == "PLUTO_TV" } }
    val genreList = remember(channels, genre) { channels.filter { genreMatches(genre, it.third) }.take(120) }

    Box(Modifier.fillMaxSize().background(BX.Bg)) {
        Column(Modifier.fillMaxSize().padding(start = 32.dp, end = 32.dp, top = 20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(44.dp).clip(RoundedCornerShape(8.dp)).clickable(onClick = onBack),
                    contentAlignment = Alignment.Center
                ) { DrawIcon(Ic.Back, 24.dp, BX.Ink) }
                Spacer(Modifier.width(14.dp))
                Text("24/7 Channels", color = BX.Ink, fontSize = 28.sp, fontWeight = FontWeight.Black)
                Spacer(Modifier.width(24.dp))
                Row(
                    Modifier.clip(RoundedCornerShape(24.dp)).background(Color.White.copy(alpha = 0.07f)).padding(3.dp),
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Tab247.entries.forEach { t ->
                        var f by remember(t) { mutableStateOf(false) }
                        Box(
                            Modifier
                                .height(38.dp)
                                .then(if (t == Tab247.GENRES) Modifier.focusRequester(firstTab) else Modifier)
                                .clip(RoundedCornerShape(20.dp))
                                .background(if (tab == t) BX.Ink else Color.Transparent)
                                .border(if (f) 2.dp else 0.dp, BX.Red, RoundedCornerShape(20.dp))
                                .onFocusChanged { f = it.isFocused }
                                .clickable { tab = t }
                                .padding(horizontal = 18.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(t.label, color = if (tab == t) BX.Black else BX.Ink2, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
                Spacer(Modifier.weight(1f))
                if (tab != Tab247.PLUTO) {
                    TypeToggle(isTv) { isTv = it }
                }
            }

            Spacer(Modifier.height(12.dp))

            when (tab) {
                Tab247.GENRES -> {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        lazyItems(GENRES_247) { g ->
                            var f by remember(g) { mutableStateOf(false) }
                            Box(
                                Modifier
                                    .height(38.dp)
                                    .clip(RoundedCornerShape(19.dp))
                                    .background(if (g == genre) BX.Ink else Color.White.copy(alpha = 0.07f))
                                    .border(2.dp, if (f) BX.Red else Color.Transparent, RoundedCornerShape(19.dp))
                                    .onFocusChanged { f = it.isFocused }
                                    .clickable { genre = g }
                                    .padding(horizontal = 16.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(g, color = if (g == genre) BX.Black else BX.Ink2, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    ChannelGrid(genreList, loading) { onPlay(it) }
                }
                Tab247.PLUTO -> {
                    Spacer(Modifier.height(6.dp))
                    ChannelGrid(pluto, loading) { onPlay(it) }
                }
                Tab247.COUNTRIES -> {
                    Spacer(Modifier.height(6.dp))
                    LazyVerticalGrid(
                        columns = GridCells.Adaptive(200.dp),
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                        contentPadding = PaddingValues(bottom = 40.dp)
                    ) {
                        itemsIndexed(COUNTRIES_247, key = { _, c -> c.code }) { _, c ->
                            CountryCard(c) { onCountry(c, isTv) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TypeToggle(isTv: Boolean, onPick: (Boolean) -> Unit) {
    Row(
        Modifier.clip(RoundedCornerShape(24.dp)).background(Color.White.copy(alpha = 0.07f)).padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        listOf(false to "Movies", true to "TV").forEach { (value, label) ->
            var f by remember(value) { mutableStateOf(false) }
            Box(
                Modifier
                    .height(36.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(if (isTv == value) BX.Red else Color.Transparent)
                    .border(if (f) 2.dp else 0.dp, BX.Ink, RoundedCornerShape(18.dp))
                    .onFocusChanged { f = it.isFocused }
                    .clickable { onPick(value) }
                    .padding(horizontal = 14.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(label, color = if (isTv == value) Color.White else BX.Ink2, fontSize = 13.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun ChannelGrid(
    list: List<Triple<String, Int, LiveChannel>>,
    loading: Boolean,
    onPlay: (Triple<String, Int, LiveChannel>) -> Unit
) {
    LazyVerticalGrid(
        columns = GridCells.Adaptive(180.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(bottom = 40.dp)
    ) {
        items(list, key = { "${it.first}:${it.second}" }) { c ->
            var f by remember { mutableStateOf(false) }
            Column(
                Modifier
                    .fillMaxWidth()
                    .onFocusChanged { f = it.isFocused }
                    .clickable { onPlay(c) },
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(110.dp)
                        .border(if (f) 4.dp else 0.dp, BX.Red, RoundedCornerShape(10.dp))
                        .border(if (f) 2.dp else 0.dp, BX.Ink, RoundedCornerShape(8.dp))
                        .clip(RoundedCornerShape(9.dp))
                        .background(BX.Panel),
                    contentAlignment = Alignment.Center
                ) {
                    val logo = c.third.logo
                    if (!logo.isNullOrBlank()) {
                        AsyncImage(
                            model = logo,
                            contentDescription = c.third.name,
                            modifier = Modifier.fillMaxWidth().padding(14.dp),
                            contentScale = ContentScale.Fit
                        )
                    } else {
                        Text(c.third.name, color = BX.Ink2, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 2)
                    }
                }
                Text(
                    c.third.name,
                    color = if (f) BX.Ink else BX.Ink2,
                    fontSize = 12.sp,
                    fontWeight = if (f) FontWeight.Bold else FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        if (loading) {
            items(12) {
                Box(Modifier.fillMaxWidth().height(110.dp).clip(RoundedCornerShape(9.dp)).background(BX.Panel))
            }
        }
    }
}

@Composable
private fun CountryCard(country: CountryOpt, onClick: () -> Unit) {
    var f by remember { mutableStateOf(false) }
    Row(
        Modifier
            .fillMaxWidth()
            .height(76.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(if (f) BX.Ink else BX.Panel)
            .border(if (f) 3.dp else 0.dp, BX.Red, RoundedCornerShape(12.dp))
            .onFocusChanged { f = it.isFocused }
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        AsyncImage(
            model = "https://flagcdn.com/w80/${country.code.lowercase()}.png",
            contentDescription = country.label,
            modifier = Modifier.size(width = 34.dp, height = 23.dp).clip(RoundedCornerShape(3.dp)),
            contentScale = ContentScale.Crop
        )
        Spacer(Modifier.width(12.dp))
        Text(
            country.label,
            color = if (f) BX.Black else BX.Ink,
            fontSize = 15.sp,
            fontWeight = FontWeight.Bold
        )
    }
}

