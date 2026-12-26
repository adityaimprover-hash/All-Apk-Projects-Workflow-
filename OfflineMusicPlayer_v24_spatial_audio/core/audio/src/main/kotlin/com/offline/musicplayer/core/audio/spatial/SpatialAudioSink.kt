package com.offline.musicplayer.core.audio.spatial

import androidx.annotation.OptIn
import androidx.media3.common.Format
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.ForwardingAudioSink
import java.nio.ByteBuffer

/**
 * Audio sink wrapper that inserts the independent Spatial Audio DSP into the live playback
 * pipeline: every PCM buffer that ExoPlayer is about to write to the AudioTrack passes through
 * [SpatialPcmProcessor] first.
 *
 * Why a sink wrapper instead of an ExoPlayer AudioProcessorChain?
 * With `enableFloatOutput = true`, media3 1.5.1 bypasses the configured AudioProcessor chain
 * whenever the decoder already outputs 32-bit float PCM (24/32-bit FLAC/ALAC/WAV and MIDI), so a
 * chain processor would silently skip exactly the highest quality tracks. Wrapping the sink
 * guarantees the DSP runs for 16-bit and float PCM alike, while the sink's own float output path
 * (v23 behaviour) stays intact.
 *
 * The delegate sink keeps a reference to the buffer instance it is draining and requires the same
 * instance on retry, so a produced buffer is remembered in [pendingOut] until it is consumed.
 */
@OptIn(UnstableApi::class)
class SpatialAudioSink(
    delegate: AudioSink,
    private val processor: SpatialPcmProcessor
) : ForwardingAudioSink(delegate) {

    private var pendingOut: ByteBuffer? = null

    override fun configure(inputFormat: Format, specifiedBufferSize: Int, outputChannels: IntArray?) {
        pendingOut = null
        val supported = processor.configure(
            sampleRate = inputFormat.sampleRate,
            channelCount = inputFormat.channelCount,
            pcmEncoding = inputFormat.pcmEncoding
        )
        // Mono sources are spatialised into stereo: tell the sink the stream is stereo so the
        // processed stereo PCM is played as such.
        val delegateFormat = if (supported && inputFormat.channelCount == 1) {
            inputFormat.buildUpon().setChannelCount(SpatialPcmProcessor.OUTPUT_CHANNELS).build()
        } else {
            inputFormat
        }
        super.configure(delegateFormat, specifiedBufferSize, outputChannels)
    }

    override fun handleBuffer(buffer: ByteBuffer, presentationTimeUs: Long, encodedAccessUnitCount: Int): Boolean {
        val pending = pendingOut
        if (pending != null) {
            // The delegate is still draining the buffer we produced on the previous call.
            val done = super.handleBuffer(pending, presentationTimeUs, encodedAccessUnitCount)
            if (done) pendingOut = null
            return done
        }

        val processed = processor.process(buffer)
        if (processed === buffer) {
            return super.handleBuffer(buffer, presentationTimeUs, encodedAccessUnitCount)
        }

        pendingOut = processed
        val done = super.handleBuffer(processed, presentationTimeUs, encodedAccessUnitCount)
        if (done) pendingOut = null
        return done
    }

    override fun flush() {
        pendingOut = null
        processor.flush()
        super.flush()
    }

    override fun reset() {
        pendingOut = null
        processor.reset()
        super.reset()
    }

    override fun release() {
        pendingOut = null
        processor.reset()
        super.release()
    }
}
