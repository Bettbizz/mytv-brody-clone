package app.bizflix.tv.ui.player

import android.content.Context
import androidx.media3.datasource.DataSource
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory

/**
 * Shared player construction preferences.
 *
 * Several cheap Android TVs (the HiSilicon set in the lounge included) advertise a *software*
 * AAC decoder, `c2.android.aac.decoder`, which throws `MediaCodec CodecException 0xe` on the
 * first audio frame of an HLS/TS live stream while the vendor OMX decoder plays the very same
 * stream perfectly. Ranking vendor `OMX.*` codecs first for audio-only keeps video selection
 * exactly as it was and stops live channels dying on the resolving screen.
 */
object PlaybackTuning {

    private const val TAG = "PlaybackTuning"

    val hwFirstCodecSelector: MediaCodecSelector = MediaCodecSelector { mime, secure, tunneling ->
        val infos = MediaCodecSelector.DEFAULT.getDecoderInfos(mime, secure, tunneling)
        if (!mime.startsWith("audio/")) return@MediaCodecSelector infos
        android.util.Log.i(TAG, "audio decoders for $mime: " + infos.joinToString(",") { it.name })
        val vendor = infos.filter { it.name.startsWith("OMX.") }
        val rest = infos.filterNot { it.name.startsWith("OMX.") }
        (vendor + rest).ifEmpty { infos }
    }

    fun builder(context: Context): ExoPlayer.Builder =
        ExoPlayer.Builder(
            context,
            DefaultRenderersFactory(context)
                .setMediaCodecSelector(hwFirstCodecSelector)
                .setEnableDecoderFallback(true)
                // Use the bundled FFmpeg audio renderer only where the platform has no decoder
                // (E-AC3 on this TV), never as the default path.
                .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON),
        )

    /**
     * Media source factory that survives the cheap providers' HTTP 503 rates. Always build the media
     * source through here instead of `DefaultMediaSourceFactory(...)` so every player retries with
     * [TolerantLoadErrorPolicy] rather than the stock three attempts.
     */
    fun mediaSourceFactory(upstream: DataSource.Factory): DefaultMediaSourceFactory =
        DefaultMediaSourceFactory(upstream).setLoadErrorHandlingPolicy(TolerantLoadErrorPolicy())
}
