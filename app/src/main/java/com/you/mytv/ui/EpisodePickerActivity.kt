package com.you.mytv.ui

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.clip
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.IconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextAlign
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalContext
import coil.compose.AsyncImage
import com.you.mytv.tmdb.TmdbApi
import com.you.mytv.tmdb.TmdbApi.SeasonInfo
import com.you.mytv.tmdb.TmdbApi.EpisodeInfo
import com.you.mytv.ui.player.PlayerActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Episode picker screen for TV series.
 * Shows seasons and episodes in a Netflix-style grid.
 */
class EpisodePickerActivity : ComponentActivity() {

    private val tmdb = TmdbApi()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val tmdbId = intent.getIntExtra("tmdb_id", -1)
        val name = intent.getStringExtra("name") ?: "Title"
        val initialSeason = intent.getIntExtra("season", 1)
        val initialEpisode = intent.getIntExtra("episode", 1)

        setContent {
            MaterialTheme {
                EpisodePickerScreen(
                    tmdb = tmdb,
                    tmdbId = tmdbId,
                    name = name,
                    initialSeason = initialSeason,
                    initialEpisode = initialEpisode
                )
            }
        }
    }
}

@Composable
fun EpisodePickerScreen(
    tmdb: TmdbApi,
    tmdbId: Int,
    name: String,
    initialSeason: Int,
    initialEpisode: Int
) {
    var seasons by remember { mutableStateOf<List<SeasonInfo>>(emptyList()) }
    var selectedSeason by remember { mutableStateOf(initialSeason) }
    var selectedEpisode by remember { mutableStateOf(initialEpisode) }
    var error by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(true) }

    LaunchedEffect(Unit) {
        loading = true
        val result = withContext(Dispatchers.IO) {
            runCatching {
                tmdb.getSeasonDetails(tmdbId)
            }
        }
        seasons = result.getOrDefault(emptyList())
        error = result.exceptionOrNull()?.message
        loading = false
    }

    val episodes = seasons.firstOrNull { it.seasonNumber == selectedSeason }?.episodes ?: emptyList()

    Column(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .verticalScroll(rememberScrollState())
            .padding(24.dp)
    ) {
        // Header
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = name,
                fontSize = 28.sp,
                fontWeight = FontWeight.Bold,
                color = Color.White,
                maxLines = 2
            )
            Text(
                text = "Season $selectedSeason",
                fontSize = 20.sp,
                fontWeight = FontWeight.Medium,
                color = Color.White
            )
        }

        Spacer(Modifier.height(16.dp))

        // Season selector
        Text(
            text = "SEASONS",
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold,
            color = Color.White.copy(alpha = 0.7f),
            modifier = Modifier.padding(bottom = 8.dp)
        )

        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.padding(bottom = 24.dp)
        ) {
            items(seasons) { season ->
                val isSelected = season.seasonNumber == selectedSeason
                Card(
                    onClick = { selectedSeason = season.seasonNumber },
                    modifier = Modifier.width(80.dp),
                    colors = androidx.compose.material3.CardDefaults.cardColors(
                        containerColor = if (isSelected) Color.Red else Color(0xFF181818)
                    ),
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Text(
                        text = "S${season.seasonNumber}",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (isSelected) Color.White else Color.White.copy(alpha = 0.7f),
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(16.dp)
                    )
                }
            }
        }

        Spacer(Modifier.height(16.dp))

        // Episode grid
        if (loading) {
            Text("Loading episodes...", color = Color.White, modifier = Modifier.padding(24.dp))
        } else if (episodes.isEmpty()) {
            Text("No episodes available", color = Color.White.copy(alpha = 0.7f), modifier = Modifier.padding(24.dp))
        } else {
            Text(
                text = "EPISODES (${episodes.size})",
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                color = Color.White.copy(alpha = 0.7f),
                modifier = Modifier.padding(bottom = 8.dp)
            )

            // Simple column instead of LazyVerticalGrid for now
            androidx.compose.foundation.lazy.LazyColumn(
                modifier = Modifier.padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                items(episodes) { episode ->
                    val isSelected = episode.episodeNumber == selectedEpisode
                    Card(
                        onClick = { selectedEpisode = episode.episodeNumber },
                        modifier = Modifier.width(160.dp),
                        colors = androidx.compose.material3.CardDefaults.cardColors(
                            containerColor = if (isSelected) Color.Red else Color(0xFF181818)
                        ),
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Column(Modifier.width(160.dp)) {
                            AsyncImage(
                                model = episode.stillPath?.let { "https://image.tmdb.org/t/p/w300$it" },
                                contentDescription = episode.name,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(160.dp)
                                    .clip(RoundedCornerShape(topStart = 8.dp, topEnd = 8.dp)),
                                contentScale = ContentScale.Crop
                            )
                            Column(Modifier.padding(12.dp)) {
                                Text(
                                    text = "E${episode.episodeNumber}: ${episode.name}",
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = Color.White,
                                    maxLines = 2
                                )
                                if (episode.airDate != null) {
                                    Text(
                                        text = episode.airDate,
                                        fontSize = 12.sp,
                                        color = Color.White.copy(alpha = 0.6f)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Play button
        val context = LocalContext.current
        Card(
            onClick = {
                val episode = episodes.firstOrNull { it.episodeNumber == selectedEpisode }
                episode?.let { ep ->
                    context.startActivity(Intent(context, PlayerActivity::class.java).apply {
                        putExtra("tmdb_id", tmdbId)
                        putExtra("name", name)
                        putExtra("is_series", true)
                        putExtra("season", selectedSeason)
                        putExtra("episode", selectedEpisode)
                    })
                }
            },
            modifier = Modifier
                .fillMaxWidth()
                .padding(24.dp)
                .height(56.dp),
            colors = androidx.compose.material3.CardDefaults.cardColors(
                containerColor = Color.Red
            ),
            shape = RoundedCornerShape(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxSize(),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Play Episode $selectedEpisode",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White
                )
            }
        }
    }
}