package com.offline.musicplayer.core.audio.engine

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.AudioProcessorChain
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import com.offline.musicplayer.core.audio.effects.SoundEffectsProcessor
import com.offline.musicplayer.core.audio.spatial.SpatialAudioProcessor

/**
 * Media3 1.5.1-compatible [AudioProcessorChain] hosting ONLY our Float32-native DSP processors:
 *   Decoded PCM -> SpatialAudioProcessor (Float32 out) -> SoundEffectsProcessor (Float32 if AudioTrack supports it, else PCM16 fallback) -> AudioTrack.
 *
 * Avoids [DefaultAudioSink.DefaultAudioProcessorChain], which appends `SilenceSkippingAudioProcessor`
 * and `SonicAudioProcessor` (both reject `C.ENCODING_PCM_FLOAT` in Media3 1.5.1).
 */
@OptIn(UnstableApi::class)
class FloatCapableAudioProcessorChain(
    val spatialAudioProcessor: SpatialAudioProcessor,
    val soundEffectsProcessor: SoundEffectsProcessor
) : AudioProcessorChain {

    private val processors: Array<AudioProcessor> = arrayOf(spatialAudioProcessor, soundEffectsProcessor)

    override fun getAudioProcessors(): Array<AudioProcessor> = processors

    override fun applyPlaybackParameters(playbackParameters: PlaybackParameters): PlaybackParameters =
        PlaybackParameters.DEFAULT

    override fun applySkipSilenceEnabled(skipSilenceEnabled: Boolean): Boolean = false

    override fun getMediaDuration(playoutDuration: Long): Long = playoutDuration

    override fun getSkippedOutputFrameCount(): Long = 0L
}

@OptIn(UnstableApi::class)
class IndependentRenderersFactory(
    context: Context,
    private val spatialAudioProcessor: SpatialAudioProcessor = SpatialAudioProcessor(alwaysOutputFloatToDownstream = true),
    private val soundEffectsProcessor: SoundEffectsProcessor = SoundEffectsProcessor()
) : DefaultRenderersFactory(context) {

    val audioProcessorChain: FloatCapableAudioProcessorChain =
        FloatCapableAudioProcessorChain(spatialAudioProcessor, soundEffectsProcessor)

    init {
        setExtensionRendererMode(EXTENSION_RENDERER_MODE_PREFER)
        setEnableDecoderFallback(true)
    }

    override fun buildAudioSink(
        context: Context,
        enableFloatOutput: Boolean,
        enableAudioTrackPlaybackParams: Boolean
    ): AudioSink {
        return DefaultAudioSink.Builder(context)
            .setEnableFloatOutput(false)
            .setEnableAudioTrackPlaybackParams(false)
            .setAudioProcessorChain(audioProcessorChain)
            .build()
    }
}
