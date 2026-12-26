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
            // Preserve 24-bit/32-bit float resolution from FFmpeg & TinySoundFont without 16-bit truncation
            .setEnableFloatOutput(true)
            .setEnableAudioTrackPlaybackParams(false)
            .setAudioProcessors(arrayOf(spatialAudioProcessor))
            .build()
    }
}
