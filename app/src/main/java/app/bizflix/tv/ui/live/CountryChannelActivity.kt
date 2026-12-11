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
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.bizflix.tv.data.Library
import app.bizflix.tv.tmdb.Title
import app.bizflix.tv.tmdb.TmdbApi
import app.bizflix.tv.ui.putTitle
import app.bizflix.tv.ui.player.PlayerActivity
import app.bizflix.tv.ui.theme.BX
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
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
                Box(Modifier.fillMaxSize().background(BX.Bg), contentAlignment = Alignment.Center) {
                    Column(
                        Modifier.padding(48.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Text("24/7", color = BX.Red, fontSize = 16.sp, fontWeight = FontWeight.Black, letterSpacing = 3.sp)
                        Text(countryName, color = Color.White, fontSize = 34.sp, fontWeight = FontWeight.Black)
                        Text(
                            if (loading) status else status,
                            color = Color(0xFFB3B3B3),
                            fontSize = 15.sp
                        )
                        Text(
                            if (isTv) "Series, back-to-back" else "Movies, back-to-back",
                            color = BX.Muted,
                            fontSize = 13.sp
                        )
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
