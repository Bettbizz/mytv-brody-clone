package app.bizflix.tv.ui.details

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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import app.bizflix.tv.data.Library
import app.bizflix.tv.tmdb.Title
import app.bizflix.tv.tmdb.TmdbApi
import app.bizflix.tv.ui.player.PlayerActivity
import app.bizflix.tv.ui.putTitle
import app.bizflix.tv.ui.theme.BX
import app.bizflix.tv.ui.theme.DrawIcon
import app.bizflix.tv.ui.theme.Ic
import app.bizflix.tv.ui.theme.PillButton
import app.bizflix.tv.ui.theme.SkeletonBox
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Title page: art, facts, Play / My List, seasons + episodes, and more like this. */
class DetailsActivity : ComponentActivity() {

    private val tmdb = TmdbApi()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Library.init(this)
        val title = titleFromIntent(intent)

        setContent {
            BackHandler {
                if (isTaskRoot) startActivity(Intent(this, app.bizflix.tv.ui.MainActivity::class.java))
                finish()
            }
            MaterialTheme {
                DetailsScreen(
                    tmdb = tmdb,
                    title = title,
                    onPlay = { s, e, _ ->
                        startActivity(
                            Intent(this, PlayerActivity::class.java).apply {
                                putTitle(this, title)
                                putExtra("season", s)
                                putExtra("episode", e)
                            }
                        )
                    },
                    onOpen = { other ->
                        startActivity(
                            Intent(this, DetailsActivity::class.java).apply {
                                putTitle(this, other)
                            }
                        )
                    },
                    onBack = { finish() }
                )
            }
        }
    }
}

private fun titleFromIntent(intent: Intent): Title {
    val isTv = intent.getBooleanExtra("is_series", false)
    val year = intent.getIntExtra("year", 0)
    return Title(
        id = intent.getIntExtra("tmdb_id", -1),
        name = intent.getStringExtra("name") ?: "Title",
        posterPath = intent.getStringExtra("poster"),
        backdropPath = intent.getStringExtra("backdrop"),
        overview = intent.getStringExtra("overview"),
        releaseDate = if (!isTv && year > 0) "$year-01-01" else null,
        firstAirDate = if (isTv && year > 0) "$year-01-01" else null,
        voteAverage = intent.getDoubleExtra("vote", 0.0).takeIf { it > 0.0 },
        mediaType = if (isTv) "tv" else "movie"
    )
}

@Composable
private fun DetailsScreen(
    tmdb: TmdbApi,
    title: Title,
    onPlay: (Int, Int, List<TmdbApi.Episode>) -> Unit,
    onOpen: (Title) -> Unit,
    onBack: () -> Unit
) {
    var extra by remember { mutableStateOf<TmdbApi.Extra?>(null) }
    var similar by remember { mutableStateOf<List<Title>>(emptyList()) }
    var ready by remember { mutableStateOf(false) }
    var season by remember { mutableStateOf(1) }
    var episodes by remember { mutableStateOf<List<TmdbApi.Episode>>(emptyList()) }
    val playFocus = remember { FocusRequester() }

    // Reading the version makes the My List button repaint after a toggle.
    val libVersion = Library.version
    val inList = remember(title.id, title.isTv, libVersion) { Library.isInMyList(title) }
    val resume = remember(title.id, title.isTv, libVersion) {
        Library.continueWatching.firstOrNull { it.id == title.id && it.isTv == title.isTv }
    }

    LaunchedEffect(title.id) {
        withContext(Dispatchers.IO) {
            extra = runCatching { tmdb.extra(title.id, title.isTv) }.getOrNull()
            similar = runCatching { tmdb.similar(title.id, title.isTv) }.getOrDefault(emptyList())
        }
        ready = true
    }

    LaunchedEffect(extra) {
        if (title.isTv) season = extra?.seasons?.firstOrNull()?.number ?: 1
    }

    LaunchedEffect(title.id, season, title.isTv) {
        if (title.isTv) {
            episodes = withContext(Dispatchers.IO) {
                runCatching { tmdb.seasonEpisodes(title.id, season) }.getOrDefault(emptyList())
            }
        }
    }

    LaunchedEffect(ready) {
        if (ready) runCatching { playFocus.requestFocus() }
    }

    val seasons = extra?.seasons.orEmpty()
    val seasonItems = if (seasons.isEmpty()) listOf(TmdbApi.SeasonInfo(1, 0, "Season 1")) else seasons
    val genreText = (extra?.genres?.takeIf { it.isNotEmpty() } ?: title.genreNames).take(2)
    val runtime = extra?.runtimeMinutes?.takeIf { it > 0 }

    if (!ready) {
        // Show the title's own artwork immediately so the transition never flashes black.
        Box(Modifier.fillMaxSize().background(BX.Bg)) {
            val art = TmdbApi.image(title.backdropPath ?: title.posterPath, "w1280")
            if (art != null) {
                AsyncImage(
                    model = art,
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop
                )
            } else {
                SkeletonBox(Modifier.fillMaxSize())
            }
            Box(
                Modifier.fillMaxSize().background(
                    Brush.verticalGradient(
                        0f to BX.Black.copy(alpha = 0.15f),
                        0.55f to BX.Bg.copy(alpha = 0.55f),
                        1f to BX.Bg
                    )
                )
            )
            Column(
                Modifier.align(Alignment.BottomStart).padding(start = 64.dp, end = 64.dp, bottom = 40.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Text(
                    title.name,
                    color = BX.Ink, fontSize = 42.sp, fontWeight = FontWeight.Black,
                    maxLines = 2, overflow = TextOverflow.Ellipsis
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(color = BX.Red, strokeWidth = 3.dp, modifier = Modifier.size(22.dp))
                    Spacer(Modifier.width(12.dp))
                    Text("Loading details…", color = BX.Ink2, fontSize = 14.sp)
                }
            }
        }
        return
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().background(BX.Bg),
        contentPadding = PaddingValues(bottom = 64.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // ---------- header ----------
        item {
            Box(Modifier.fillMaxWidth().height(380.dp)) {
                val art = TmdbApi.image(title.backdropPath ?: title.posterPath, "w1280")
                if (art != null) {
                    AsyncImage(
                        model = art,
                        contentDescription = null,
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop
                    )
                } else {
                    SkeletonBox(Modifier.fillMaxSize())
                }
                Box(
                    Modifier.fillMaxSize().background(
                        Brush.verticalGradient(
                            0f to BX.Black.copy(alpha = 0.25f),
                            0.55f to BX.Bg.copy(alpha = 0.55f),
                            1f to BX.Bg
                        )
                    )
                )
                Box(
                    Modifier.fillMaxSize().background(
                        Brush.horizontalGradient(
                            0f to BX.Black.copy(alpha = 0.85f),
                            0.65f to Color.Transparent
                        )
                    )
                )

                Column(
                    Modifier
                        .align(Alignment.BottomStart)
                        .padding(start = 64.dp, end = 64.dp, bottom = 18.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = title.name,
                        color = BX.Ink,
                        fontSize = 44.sp,
                        fontWeight = FontWeight.Black,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )

                    // Netflix-style facts line.
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        runCatching { Library.matchScore(title) }.getOrNull()?.let {
                            Text("$it% Match", color = BX.Green, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                        }
                        title.year?.let { Text(it.toString(), color = BX.Ink2, fontSize = 14.sp) }
                        runtime?.let { Text("${it}m", color = BX.Ink2, fontSize = 14.sp) }
                        Text(
                            "HD",
                            color = BX.Ink2,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier
                                .border(1.dp, BX.Muted, RoundedCornerShape(3.dp))
                                .padding(horizontal = 5.dp, vertical = 1.dp)
                        )
                        if (genreText.isNotEmpty()) {
                            Text(genreText.joinToString("  •  "), color = BX.Ink2, fontSize = 14.sp)
                        }
                        Box(
                            Modifier
                                .background(BX.PanelHi, RoundedCornerShape(3.dp))
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        ) {
                            Text(
                                if (title.isTv) "SERIES" else "FILM",
                                color = BX.Ink,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }

                    Text(
                        text = (extra?.tagline?.takeIf { it.isNotBlank() } ?: title.overview.orEmpty())
                            .replace(Regex("\\s+"), " ")
                            .trim(),
                        color = BX.Ink2,
                        fontSize = 15.sp,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis
                    )

                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        PillButton(
                            text = if (resume != null && title.isTv) {
                                "Resume S${resume.season}E${resume.episode}"
                            } else "Play",
                            icon = Ic.Play,
                            modifier = Modifier.focusRequester(playFocus),
                            onClick = { onPlay(resume?.season ?: 1, resume?.episode ?: 1, emptyList()) }
                        )
                        PillButton(
                            text = if (inList) "In My List" else "My List",
                            icon = if (inList) Ic.Check else Ic.Plus,
                            filled = false,
                            onClick = { Library.toggleMyList(title) }
                        )
                        PillButton(text = "Back", icon = Ic.Back, filled = false, onClick = onBack)
                    }
                }
            }
        }

        // ---------- seasons ----------
        if (title.isTv) {
            item {
                Text(
                    "Episodes",
                    color = BX.Ink,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(start = 64.dp, top = 6.dp)
                )
            }
            item {
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(horizontal = 64.dp)
                ) {
                    items(seasonItems) { info ->
                        PillButton(
                            text = info.name,
                            filled = info.number == season,
                            onClick = { season = info.number }
                        )
                    }
                }
            }
            if (episodes.isEmpty()) {
                item {
                    Text(
                        "Loading episodes…",
                        color = BX.Muted,
                        fontSize = 15.sp,
                        modifier = Modifier.padding(start = 64.dp)
                    )
                }
            } else {
                items(episodes, key = { it.number }) { ep ->
                    EpisodeRow(episode = ep, onPlay = { onPlay(season, ep.number, episodes) })
                }
            }
        }

        // ---------- more like this ----------
        if (similar.isNotEmpty()) {
            item {
                Text(
                    "More Like This",
                    color = BX.Ink,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(start = 64.dp, top = 10.dp)
                )
            }
            item {
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    contentPadding = PaddingValues(horizontal = 64.dp)
                ) {
                    items(similar, key = { "${it.id}_${it.isTv}" }) { other ->
                        PosterCard(title = other, onClick = { onOpen(other) })
                    }
                }
            }
        }
    }
}

@Composable
private fun EpisodeRow(episode: TmdbApi.Episode, onPlay: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 64.dp)
            .onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onPlay)
            .background(if (focused) BX.PanelHi else Color.Transparent, RoundedCornerShape(8.dp))
            .border(
                width = if (focused) 2.dp else 0.dp,
                color = if (focused) BX.Ink else Color.Transparent,
                shape = RoundedCornerShape(8.dp)
            )
            .padding(10.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        val still = TmdbApi.image(episode.stillPath, "w300")
        Box(Modifier.size(150.dp, 84.dp).clip(RoundedCornerShape(6.dp)).background(BX.Panel)) {
            if (still != null) {
                AsyncImage(
                    model = still,
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop
                )
            } else {
                SkeletonBox(Modifier.fillMaxSize())
            }
        }
        Column(Modifier.weight(1f)) {
            Text(
                "${episode.number}. ${episode.name}",
                color = BX.Ink,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            episode.overview?.takeIf { it.isNotBlank() }?.let {
                Text(
                    it,
                    color = BX.Muted,
                    fontSize = 13.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        DrawIcon(Ic.Play, 22.dp, if (focused) BX.Ink else BX.Ink2)
    }
}

@Composable
private fun PosterCard(title: Title, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Column(
        Modifier
            .width(132.dp)
            .onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onClick),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(196.dp)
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
