package app.bizflix.tv.ui.player

import android.content.Context
import androidx.media3.common.AudioCapabilities
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector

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

    /**
     * This set advertises AC3/EAC3 *passthrough*, so ExoPlayer bitstreams 5.1 audio (TNT Sports)
     * to the TV's audio output instead of decoding it. With no receiver attached that path is
     * silent. Declaring generic stereo capabilities forces a real decode to PCM, which the built-in
     * speakers can play - and PCM also downmixes 5.1 correctly.
     */
    private class PcmOnlyRenderers(context: Context) : DefaultRenderersFactory(context) {
        override fun buildAudioSink(
            context: Context,
            enableFloatOutput: Boolean,
            enableAudioTrackPlaybackParams: Boolean,
            enableOffload: Boolean,
        ): AudioSink = DefaultAudioSink.Builder(context)
            .setAudioCapabilities(AudioCapabilities.DEFAULT_AUDIO_CAPABILITIES)
            .setEnableFloatOutput(enableFloatOutput)
            .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
            .setEnableOffload(false)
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
