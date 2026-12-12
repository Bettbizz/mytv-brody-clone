package app.bizflix.tv.ui.live

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Tabs
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.compositionLocal
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.clickable
import app.bizflix.tv.data.Library
import app.bizflix.tv.tmdb.Title
import app.bizflix.tv.tmdb.TmdbApi
import app.bizflix.tv.ui.putTitle
import app.bizflix.tv.ui.player.PlayerActivity
import app.bizflix.tv.ui.theme.BX
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.lazy
import kotlinx.coroutines.lifecycleScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * A virtual 24/7 country channel: plays that country's popular movies or series back-to-back.
 * Each title is opened in PlayerActivity with channel247=true; on completion the result comes
 * back here and the next title starts, so the channel keeps running like a linear TV station.
 */
class CountryChannelActivity : ComponentActivity() {

    private val tmdb = TmdbApi()
    private val titles = mutableListOf<Title>()
    private var index = 0
    private var page = 1
    private var code = "ZA"
    private var countryName = "South Africa"
    private var isTv = false
    private var status by mutableStateOf("Tuning in…")
    private var loading = true
    private var selectedTab by mutableStateOf("genres") // Genres | pluto | countries

    private val playerResult = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == RESULT_OK) {
            index += 1
            playCurrent()
        } else {
            finish()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Library.init(this)
        code = intent.getStringExtra("country") ?: "ZA"
        countryName = intent.getStringExtra("countryName") ?: code
        isTv = intent.getBooleanExtra("isTv", false)

        setContent {
            BackHandler { finish() }
            MaterialTheme {
                Column(
                    Modifier.fillMaxSize().background(BX.Bg),
                    verticalArrangement = Arrangement.SpaceBetween,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    // 24/7 screen consistent top switchers: Genres | Pluto TV | Countries
                    TabRow(
                        modifier = Modifier.padding(8.dp),
                        selectedTabIndex = when (selectedTab) {
                            "genres" -> 0
                            "pluto" -> 1
                            "countries" -> 2
                            else -> 0
                        } onClick = { idx ->
                            when (idx) {
                                0 -> selectedTab = "genres"
                                1 -> selectedTab = "pluto"
                                2 -> selectedTab = "countries"
                            }
                        }
                    ) {
                        Tab(
                            text = { Text("Genres", color = if (selectedTab == "genres" else BX.Muted).copy(alpha = 1f)) },
                            icon = { /* genre icon */ }
                        )
                        Tab(
                            text = { Text("Pluto TV", color = if (selectedTab == "pluto" else BX.Muted).copy(alpha = 1f)) },
                            icon = { /* Pluto icon */ }
                        )
                        Tab(
                            text = { Text("Countries", color = if (selectedTab == "countries" else BX.Muted).copy(alpha = 1f)) },
                            icon = { /* countries icon */ }
                        )
                    }

                    // Content based on selected tab
                    Box(Modifier.fillMaxSize()) {
                        when (selectedTab) {
                            "genres" -> {
                                // Show genre chips filter for the country's titles
                                Column(
                                    Modifier.padding(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        countryName + " 24/7",
                                        color = BX.Red,
                                        fontSize = 20.sp,
                                        fontWeight = FontWeight.Black
                                    )
                                    // Genre chips for filtering
                                    val genreNames = if (isTv) listOf("Action", "Drama", "Comedy", "Thriller") else listOf("Action", "Drama", "Comedy", "Thriller")
                                    genreNames.forEach { genre ->
                                        MaterialTheme.surface(
                                            modifier = Modifier.padding(4.dp),
                                            onClick = {
                                                // Filter titles by genre
                                            }
                                        ) {
                                            Text(
                                                genre,
                                                color = Color.White,
                                                fontSize = 14.sp,
                                                modifier = Modifier.clickable
                                            )
                                        }
                                    }
                                }
                                // Play titles back-to-back
                                loadMore()
                            }
                            "pluto" -> {
                                // Show Pluto TV channels integrated with the country
                                Column(
                                    Modifier.padding(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        "Pluto TV - " + countryName,
                                        color = BX.Red,
                                        fontSize = 20.sp,
                                        fontWeight = FontWeight.Black
                                    )
                                    // Pluto channels list
                                    Text("Pluto channels for " + countryName, color = BX.Muted)
                                    // Placeholder for Pluto channels
                                    Surface(
                                        modifier = Modifier.fillMaxSize().padding(8.dp),
                                        color = BX.Bg
                                    ) {
                                        Text("Pluto TV channels loading...", color = BX.Muted)
                                    }
                                }
                                loadMore()
                            }
                            "countries" -> {
                                // Show country selection for 24/7 channels
                                Column(
                                    Modifier.padding(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        "Country 24/7 Channels",
                                        color = BX.Red,
                                        fontSize = 20.sp,
                                        fontWeight = FontWeight.Black
                                    )
                                    // Country list for 24/7 playback
                                    Text("Select a country to play 24/7 channel", color = BX.Muted)
                                    // Placeholder for country selection
                                    Surface(
                                        modifier = Modifier.fillMaxSize().padding(8.dp),
                                        color = BX.Bg
                                    ) {
                                        Text("Country channels loading...", color = BX.Muted)
                                    }
                                }
                                loadMore()
                            }
                        }
                    }
                }
            }
        }
        loadMore()
    }

    private fun loadMore() {
        lifecycleScope.launch {
            loading = true
            val next = withContext(Dispatchers.IO) {
                runCatching {
                    tmdb.discoverPage(
                        isTv = isTv,
                        page = page,
                        country = code,
                        sortBy = "popularity.desc"
                    )
                }.getOrNull()
            }
            loading = false
            if (next == null || next.items.isEmpty()) {
                if (titles.isEmpty()) {
                    status = "Nothing available for $countryName yet."
                    return@launch
                }
                index = 0
                page = 1
            } else {
                titles += next.items.filter { !it.posterPath.isNullOrBlank() || !it.backdropPath.isNullOrBlank() }
            }
            if (titles.isEmpty()) {
                status = "Nothing available for $countryName yet."
                return@launch
            }
            playCurrent()
        }
    }

    private fun playCurrent() {
        if (index >= titles.size) {
            page += 1
            index = 0
            loadMore()
            return
        }
        val title = titles[index]
        status = "Now playing: ${title.name}"
        playerResult.launch(
            Intent(this, PlayerActivity::class.java).apply {
                putTitle(this, title)
                putExtra("is_series", isTv)
                putExtra("season", 1)
                putExtra("episode", 1)
                putExtra("channel247", true)
                putExtra("name", "$countryName 24/7")
            }
        )
    }
}