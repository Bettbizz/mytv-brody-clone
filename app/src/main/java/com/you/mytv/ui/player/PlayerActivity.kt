package com.you.mytv.ui.player

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.media3.common.MediaItem
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import androidx.compose.ui.viewinterop.AndroidView
import com.you.mytv.resolve.DirectResolver
import com.you.mytv.sniff.SnifferWebView
import com.you.mytv.sources.SourceRegistry
import com.you.mytv.sources.StreamUrl
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The Watch screen: build the source list for THIS title, try direct URLs first,
 *  then hand embeds to the hidden sniffer WebView. First success wins (60 s budget in Brody's TV). */
class PlayerActivity : ComponentActivity() {

    private var player: ExoPlayer? = null
    private val httpFactory = DefaultHttpDataSource.Factory()
    private val sniffer = SnifferWebView(this)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val tmdbId = intent.getIntExtra("tmdb_id", -1)
        val name = intent.getStringExtra("name") ?: "Title"

        player = ExoPlayer.Builder(this)
            .setMediaSourceFactory(DefaultMediaSourceFactory(httpFactory))
            .build()

        setContent {
            MaterialTheme {
                var status by remember { mutableStateOf("Finding sources...") }
                var streams by remember { mutableStateOf<List<StreamUrl>>(emptyList()) }

                LaunchedEffect(Unit) {
                    val found = withContext(Dispatchers.IO) {
                        SourceRegistry.movieSources.flatMap {
                            runCatching { it.resolve(tmdbId, false, null, null, null) }.getOrDefault(emptyList())
                        }
                    }
                    streams = found
                    val direct = found.filter { DirectResolver.isDirectUrl(it.url) }
                    if (direct.isNotEmpty()) {
                        play(direct.first(), "direct")
                        status = ""
                    } else if (found.isNotEmpty()) {
                        status = "Sniffing ${found.first().sourceName}..."
                        sniffEmbed(found.first())
                    } else {
                        status = "No sources found for $name"
                    }
                }

                Column(Modifier.fillMaxSize()) {
                    Box(Modifier.weight(1f)) {
                        AndroidView(factory = {
                            PlayerView(it).apply {
                                player = this@PlayerActivity.player
                                resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                                useController = true
                            }
                        }, modifier = Modifier.fillMaxSize())
                    }
                    if (status.isNotEmpty()) Text(status, Modifier.padding(16.dp))
                }
            }
        }
    }

    private fun play(s: StreamUrl, how: String) {
        val headers = buildMap {
            s.referer?.let { put("Referer", it) }
            s.origin?.let { put("Origin", it) }
            s.userAgent?.let { put("User-Agent", it) }
        }
        httpFactory.setDefaultRequestProperties(headers)
        player?.setMediaItem(MediaItem.fromUri(s.url))
        player?.prepare()
        player?.playWhenReady = true
    }

    private fun sniffEmbed(s: StreamUrl) {
        sniffer.onFound { caught ->
            runOnUiThread { play(caught, "sniffed") }
        }
        sniffer.attachTo(window.decorView as android.view.ViewGroup)
        sniffer.load(s.url, wrapReferrer = s.referer?.let {
            if (it.startsWith("http")) it.trimEnd('/') .let { r -> r.substringBeforeLast("/", r) + "/" } else null
        })
    }

    override fun onDestroy() {
        super.onDestroy()
        sniffer.stop()
        player?.release()
    }
}
