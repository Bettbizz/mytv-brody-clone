package com.you.mytv.ui

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.awaitPointerEventScope
import androidx.compose.ui.input.pointer.awaitFirstDown
import androidx.compose.ui.geometry.Offset
import coil.compose.AsyncImage
import com.you.mytv.sources.LiveTvRepository
import com.you.mytv.tmdb.Title
import com.you.mytv.tmdb.TmdbApi
import com.you.mytv.ui.player.PlayerActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Netflix-style Home Screen with:
 * - Top navigation bar (Home, Movies, Series, Live TV, Sports, Search)
 * - Hero banner (featured title with auto-preview)
 * - Rows: Continue Watching, Trending Movies, Trending TV, Live TV, Sports, Top Rated
 */
class HomeActivity : ComponentActivity() {

    private val tmdb = TmdbApi()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        LiveTvRepository.init(this)
        setContent {
            MaterialTheme {
                HomeScreenContent(tmdb = tmdb)
            }
        }
    }

    fun startTitle(title: Title) {
        startActivity(Intent(this, PlayerActivity::class.java).apply {
            putExtra("tmdb_id", title.id)
            putExtra("name", title.name)
            putExtra("is_series", title.mediaType == "tv")
            putExtra("season", 1)
            putExtra("episode", 1)
        })
    }
}

@Composable
fun HomeScreenContent(tmdb: TmdbApi) {
    var rowModel by remember { mutableStateOf<HomeRowModel?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var featuredTitle by remember { mutableStateOf<Title?>(null) }

    LaunchedEffect(Unit) {
        val result = withContext(Dispatchers.IO) {
            runCatching {
                val trending = tmdb.trending()
                android.util.Log.i("HomeScreen", "Trending count: ${trending.size}")
                val trendingMovies = trending.filter { it.mediaType == "movie" }
                val trendingTv = trending.filter { it.mediaType == "tv" }
                val topRated = tmdb.topRated()
                val popular = tmdb.popularMovies()
                val featured = trendingMovies.firstOrNull()

                val liveCategories = LiveTvRepository.getProviders()
                    .filter { it.contains("SPORTS", ignoreCase = true) ||
                              it.contains("FREE", ignoreCase = true) ||
                              it.contains("PLUTO", ignoreCase = true) }
                    .take(6)

                HomeRowModel(
                    featured = featured,
                    continueWatching = emptyList(),
                    trendingMovies = trendingMovies,
                    trendingTv = trendingTv,
                    topRated = topRated,
                    popular = popular,
                    liveCategories = liveCategories
                )
            }
        }
        android.util.Log.i("HomeScreen", "Result: ${result.isSuccess}, rows: ${result.getOrDefault(null)?.rows?.size}")
        rowModel = result.getOrDefault(null)
        featuredTitle = rowModel?.featured
        error = result.exceptionOrNull()?.message
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .verticalScroll(rememberScrollState())
    ) {
        // Top Navigation Bar
        TopNavBar()

        // Hero Banner
        featuredTitle?.let { title ->
            HeroBanner(title = title)
        }

        error?.let {
            Text(text = "Error: $it", color = Color.Red, modifier = Modifier.padding(24.dp))
        }

        rowModel?.rows?.forEach { row ->
            HomeRow(
                title = row.title,
                items = row.items,
                itemType = row.itemType,
                onItemClick = row.onItemClick
            )
        }
    }
}

// Top Navigation Bar (Netflix-style)
@Composable
fun TopNavBar() {
    val navItems = listOf("Home", "Movies", "Series", "Live TV", "Sports", "Search")
    val selectedIndex = remember { mutableStateOf(0) }

    Row(
        Modifier
            .fillMaxWidth()
            .height(64.dp)
            .background(Color.Black),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically
    ) {
        navItems.forEachIndexed { index, item ->
            val isSelected = selectedIndex.value == index
            Box(
                Modifier
                    .padding(horizontal = 16.dp, vertical = 12.dp)
                    .fillMaxWidth()
                    .wrapContentWidth()
                    .onClick { selectedIndex.value = index }
            ) {
                Text(
                    text = item,
                    fontSize = 20.sp,
                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                    color = if (isSelected) Color.White else Color.White.copy(alpha = 0.7f)
                )
            }
        }
    }
}

@Composable
fun HeroBanner(title: Title) {
    val backdropUrl = title.backdropPath?.let { "https://image.tmdb.org/t/p/w1280$it" }
        ?: title.posterPath?.let { "https://image.tmdb.org/t/p/w500$it" }

    Box(
        Modifier
            .fillMaxWidth()
            .height(400.dp)
            .background(Color.Black)
    ) {
        AsyncImage(
            model = backdropUrl,
            contentDescription = title.name,
            modifier = Modifier.fillMaxSize()
        )
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.7f))
        )

        Column(
            Modifier
                .fillMaxWidth()
                .padding(48.dp)
                .align(Alignment.BottomStart),
            verticalArrangement = Arrangement.Bottom
        ) {
            Text(
                text = title.name,
                fontSize = 48.sp,
                fontWeight = FontWeight.Bold,
                color = Color.White,
                maxLines = 2
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = "${title.year ?: ""}  ${title.voteAverage?.let { "★ ${"%.1f".format(it)}/10" } ?: ""}  ${title.mediaType?.uppercase() ?: ""}",
                fontSize = 18.sp,
                color = Color.White.copy(alpha = 0.8f)
            )
            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
fun HomeRow(
    title: String,
    items: List<Any>,
    itemType: RowItemType,
    onItemClick: (Any) -> Unit
) {
    Column(Modifier.padding(horizontal = 24.dp, vertical = 16.dp)) {
        Text(
            text = title,
            fontSize = 24.sp,
            fontWeight = FontWeight.Bold,
            color = Color.White,
            modifier = Modifier.padding(bottom = 12.dp)
        )

        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            modifier = Modifier.padding(bottom = 8.dp)
        ) {
            items(items, key = {
                when (it) {
                    is Title -> it.id.toString()
                    is LiveCategoryItem -> it.providerName
                    else -> it.toString()
                }
            }) { item ->
                when (itemType) {
                    RowItemType.TITLE -> {
                        (item as Title).let { titleItem ->
                            TitleCard(title = titleItem, onClick = { onItemClick(titleItem) })
                        }
                    }
                    RowItemType.LIVE_CHANNEL -> {
                        (item as LiveCategoryItem).let { category ->
                            LiveCategoryCard(providerName = category.providerName, onClick = { onItemClick(category) })
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun TitleCard(
    title: Title,
    onClick: () -> Unit
) {
    Card(
        onClick = onClick,
        modifier = Modifier.width(160.dp),
        colors = androidx.compose.material3.CardDefaults.cardColors(
            containerColor = Color(0xFF181818)
        ),
        shape = RoundedCornerShape(8.dp)
    ) {
        Column(Modifier.width(160.dp)) {
            AsyncImage(
                model = title.posterUrl,
                contentDescription = title.name,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(240.dp)
                    .clip(RoundedCornerShape(topStart = 8.dp, topEnd = 8.dp))
            )
            Column(Modifier.padding(12.dp)) {
                Text(
                    text = title.name,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Medium,
                    color = Color.White,
                    maxLines = 2
                )
                if (title.year != null) {
                    Text(
                        text = title.year.toString(),
                        fontSize = 14.sp,
                        color = Color.White.copy(alpha = 0.6f)
                    )
                }
                if (title.voteAverage != null) {
                    Text(
                        text = "★ ${"%.1f".format(title.voteAverage!!)}/10",
                        fontSize = 14.sp,
                        color = Color.Yellow
                    )
                }
            }
        }
    }
}

@Composable
fun LiveCategoryCard(
    providerName: String,
    onClick: () -> Unit
) {
    Card(
        onClick = onClick,
        modifier = Modifier
            .width(200.dp)
            .height(280.dp),
        colors = androidx.compose.material3.CardDefaults.cardColors(
            containerColor = Color(0xFF181818)
        ),
        shape = RoundedCornerShape(8.dp)
    ) {
        Column(
            Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Box(
                Modifier
                    .size(120.dp)
                    .background(Color(0xFF333333))
                    .clip(RoundedCornerShape(16.dp))
            ) {
                Text(
                    text = providerName.replace("_", " ").uppercase(),
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                    modifier = Modifier.align(Alignment.Center)
                )
            }
            Spacer(Modifier.height(16.dp))
            Text(
                text = providerName.replace("_", " "),
                fontSize = 16.sp,
                fontWeight = FontWeight.Medium,
                color = Color.White,
                maxLines = 2,
                modifier = Modifier.padding(horizontal = 12.dp)
            )
            Text(
                text = "Live TV",
                fontSize = 14.sp,
                color = Color.Red,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

@Immutable
data class HomeRowData(
    val title: String,
    val items: List<Any>,
    val itemType: RowItemType,
    val onItemClick: (Any) -> Unit
)

enum class RowItemType {
    TITLE,
    LIVE_CHANNEL,
}

@Immutable
data class HomeRowModel(
    val featured: Title? = null,
    val continueWatching: List<Title> = emptyList(),
    val trendingMovies: List<Title> = emptyList(),
    val trendingTv: List<Title> = emptyList(),
    val topRated: List<Title> = emptyList(),
    val popular: List<Title> = emptyList(),
    val liveCategories: List<String> = emptyList()
) {
    val rows: List<HomeRowData>
        get() = buildList {
            if (continueWatching.isNotEmpty()) {
                add(HomeRowData("Continue Watching", continueWatching, RowItemType.TITLE) { title ->
                    (this@HomeRowModel as? HomeActivity)?.startTitle(title as Title)
                })
            }
            if (trendingMovies.isNotEmpty()) {
                add(HomeRowData("Trending Movies", trendingMovies, RowItemType.TITLE) { title ->
                    (this@HomeRowModel as? HomeActivity)?.startTitle(title as Title)
                })
            }
            if (trendingTv.isNotEmpty()) {
                add(HomeRowData("Trending TV Shows", trendingTv, RowItemType.TITLE) { title ->
                    (this@HomeRowModel as? HomeActivity)?.startTitle(title as Title)
                })
            }
            if (liveCategories.isNotEmpty()) {
                add(HomeRowData("Live TV", liveCategories.map { LiveCategoryItem(it) }, RowItemType.LIVE_CHANNEL) { item ->
                    // Navigate to live category grid
                })
            }
            val sportsProviders = LiveTvRepository.getProviders()
                .filter { it.contains("SPORTS", ignoreCase = true) || it.contains("SKY", ignoreCase = true) }
                .take(8)
            if (sportsProviders.isNotEmpty()) {
                add(HomeRowData("Sports", sportsProviders.map { LiveCategoryItem(it) }, RowItemType.LIVE_CHANNEL) { item ->
                    // Navigate to sports channels
                })
            }
            if (topRated.isNotEmpty()) {
                add(HomeRowData("Top Rated", topRated, RowItemType.TITLE) { title ->
                    (this@HomeRowModel as? HomeActivity)?.startTitle(title as Title)
                })
            }
        }
}

data class LiveCategoryItem(val providerName: String)