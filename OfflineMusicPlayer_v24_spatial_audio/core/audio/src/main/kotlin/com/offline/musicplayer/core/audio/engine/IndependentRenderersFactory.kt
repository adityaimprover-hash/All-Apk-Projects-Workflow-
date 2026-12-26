package com.offline.musicplayer.core.audio.engine

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import com.offline.musicplayer.core.audio.spatial.InMemorySpatialAudioStore
import com.offline.musicplayer.core.audio.spatial.SpatialAudioEntryPoint
import com.offline.musicplayer.core.audio.spatial.SpatialAudioSink
import com.offline.musicplayer.core.audio.spatial.SpatialAudioStore
import com.offline.musicplayer.core.audio.spatial.SpatialDspProvider
import com.offline.musicplayer.core.audio.spatial.SpatialPcmProcessor

@OptIn(UnstableApi::class)
class IndependentRenderersFactory(
    context: Context
) : DefaultRenderersFactory(context) {

    // Same singleton the Spatial Audio settings screen writes to, so slider moves are live.
    private val spatialAudioStore: SpatialAudioStore =
        SpatialAudioEntryPoint.get(context) ?: InMemorySpatialAudioStore()

    init {
        setExtensionRendererMode(EXTENSION_RENDERER_MODE_PREFER)
        setEnableDecoderFallback(true)
    }

    override fun buildAudioSink(
        context: Context,
        enableFloatOutput: Boolean,
        enableAudioTrackPlaybackParams: Boolean
    ): AudioSink {
        val defaultSink = DefaultAudioSink.Builder(context)
            // Preserve 24-bit/32-bit float resolution from FFmpeg & TinySoundFont without 16-bit truncation
            .setEnableFloatOutput(true)
            .setEnableAudioTrackPlaybackParams(false)
            .build()

        // V24: independent Spatial Audio DSP on the real playback output (PCM level, no UI-only effect).
        val processor = SpatialPcmProcessor(
            store = spatialAudioStore,
            dsp = SpatialDspProvider.create()
        )
        return SpatialAudioSink(defaultSink, processor)
    }
}
