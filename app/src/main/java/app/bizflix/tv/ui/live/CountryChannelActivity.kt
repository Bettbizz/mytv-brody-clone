package app.bizflix.tv.ui.live

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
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
import androidx.lifecycle.lifecycleScope
import app.bizflix.tv.data.Library
import app.bizflix.tv.sources.LiveTvRepository
import app.bizflix.tv.ui.player.PlayerActivity
import app.bizflix.tv.ui.theme.BX
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Opens a country's *live* 24/7 channel line-up (from the baked free playlists in assets/livetv)
 * and starts the country's last-watched channel straight away in the player, which already
 * supports zapping between channels without leaving playback.
 */
class CountryChannelActivity : ComponentActivity() {

    private var status by mutableStateOf("Tuning in…")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Library.init(this)
        LiveTvRepository.ensureInit(this)

        val code = intent.getStringExtra("country") ?: "ZA"
        val label = intent.getStringExtra("countryName") ?: code
        val provider = providerFor(code)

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
                        Text(label, color = Color.White, fontSize = 34.sp, fontWeight = FontWeight.Black)
                        Text(status, color = Color(0xFFB3B3B3), fontSize = 15.sp)
                    }
                }
            }
        }

        if (provider == null) {
            status = "No live channels for $label yet."
            return
        }

        lifecycleScope.launch {
            val channels = withContext(Dispatchers.IO) {
                runCatching { LiveTvRepository.getChannels(provider) }.getOrDefault(emptyList())
            }
            if (channels.isEmpty()) {
                status = "No live channels for $label yet."
                return@launch
            }
            val prefs = getSharedPreferences("country_last", MODE_PRIVATE)
            var index = prefs.getInt("last_$code", 0)
            if (index !in channels.indices) index = 0
            // Prefer a channel with a real URL near the remembered position.
            if (channels[index].url.isBlank()) {
                val alt = channels.indexOfFirst { it.url.isNotBlank() }
                if (alt >= 0) index = alt
            }
            val channel = channels[index]
            prefs.edit().putInt("last_$code", index).apply()
            launchPlayer(provider, index, channel.name)
        }
    }

    private fun launchPlayer(provider: String, index: Int, name: String) {
        Library.lastWatchedChannel = "$provider:$index"
        Library.lastWatchedChannelName = name
        startActivity(
            Intent(this, PlayerActivity::class.java).apply {
                putExtra("tmdb_id", -1)
                putExtra("name", name)
                putExtra("is_series", false)
                putExtra("queryOverride", "$provider:$index")
            }
        )
        finish()
    }

    private fun providerFor(code: String): String? = when (code.uppercase()) {
        "KE" -> "KENYA"
        "ZA" -> "SOUTH_AFRICA"
        "NG" -> "NIGERIA"
        "GH" -> "GHANA"
        "EG" -> "EGYPT"
        "TZ" -> "TANZANIA"
        "UG" -> "UGANDA"
        else -> null
    }
}
