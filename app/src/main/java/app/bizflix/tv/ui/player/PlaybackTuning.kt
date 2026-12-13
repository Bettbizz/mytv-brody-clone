package app.bizflix.tv.ui.player

import android.content.Context
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioCapabilities
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector

/**
 * Shared player construction preferences.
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

    /**
     * This set advertises AC3/EAC3 passthrough, so ExoPlayer bitstreams those feeds (every Sky
     * channel that is E-AC3, plus TNT) to an output with no receiver attached: the picture plays,
     * the sound is silent. Declaring generic capabilities forces a real decode to PCM, which the
     * built-in speakers can play, and PCM also downmixes 5.1 properly.
     */
    private class PcmOnlyRenderers(context: Context) : DefaultRenderersFactory(context) {
        override fun buildAudioSink(
            context: Context,
            enableFloatOutput: Boolean,
            enableAudioTrackPlaybackParams: Boolean,
        ): AudioSink = DefaultAudioSink.Builder(context)
            .setAudioCapabilities(AudioCapabilities.DEFAULT_AUDIO_CAPABILITIES)
            .setEnableFloatOutput(enableFloatOutput)
            .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
            .build()
    }

    fun builder(context: Context): ExoPlayer.Builder =
        ExoPlayer.Builder(
            context,
            PcmOnlyRenderers(context)
                .setMediaCodecSelector(hwFirstCodecSelector)
                .setEnableDecoderFallback(true),
        )
}
