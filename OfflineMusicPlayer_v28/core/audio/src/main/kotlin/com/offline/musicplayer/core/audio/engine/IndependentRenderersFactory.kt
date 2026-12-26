package com.offline.musicplayer.core.audio.engine

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import com.offline.musicplayer.core.audio.spatial.SpatialAudioProcessor

@OptIn(UnstableApi::class)
class IndependentRenderersFactory(
    context: Context,
    private val spatialAudioProcessor: SpatialAudioProcessor = SpatialAudioProcessor()
) : DefaultRenderersFactory(context) {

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
            // CRITICAL: In Media3 DefaultAudioSink.configure(), enabling float output on high-res/float PCM
            // skips audioProcessorChain entirely (using only ToFloatPcmAudioProcessor). Keeping float output
            // disabled forces Media3 to route ALL decoded formats through SpatialAudioProcessor, which still
            // performs all internal Spatial Audio DSP math in 32-bit IEEE float inside C++17.
            .setEnableFloatOutput(false)
            .setEnableAudioTrackPlaybackParams(false)
            .setAudioProcessors(arrayOf(spatialAudioProcessor))
            .build()
    }
}
