package com.offline.musicplayer.core.audio.spatial

import androidx.media3.common.AudioAttributes
import androidx.media3.common.Format
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.AuxEffectInfo
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.AudioOffloadSupport
import androidx.media3.exoplayer.audio.AudioSink
import java.nio.FloatBuffer
import java.nio.ByteBuffer

/**
 * JVM test double for the native engine: records every call the processor makes and
 * writes `input * gain` to the stereo output (mono input is duplicated to both channels).
 */
class FakeSpatialDsp(
    var bypass: Boolean = false,
    var gain: Float = 1f
) : SpatialDsp {

    var configureCalls = 0
    var configuredSampleRate = 0
    var configuredChannels = 0
    var setParamsCalls = 0
    var lastParams: SpatialAudioParams? = null
    var processCalls = 0
    var processedFrames = 0
    var resetCalls = 0
    var lastFrames = 0

    override val isBypassed: Boolean get() = bypass
    override val latencySamples: Int = 0

    override fun configure(sampleRate: Int, inputChannels: Int) {
        configureCalls++
        configuredSampleRate = sampleRate
        configuredChannels = inputChannels
    }

    override fun setParams(params: SpatialAudioParams) {
        setParamsCalls++
        lastParams = params
    }

    override fun process(input: FloatBuffer, output: FloatBuffer, frames: Int): Boolean {
        processCalls++
        lastFrames = frames
        if (bypass) return false
        for (f in 0 until frames) {
            if (configuredChannels == 1) {
                val m = input.get(f) * gain
                output.put(f * 2, m)
                output.put(f * 2 + 1, m)
            } else {
                output.put(f * 2, input.get(f * 2) * gain)
                output.put(f * 2 + 1, input.get(f * 2 + 1) * gain)
            }
        }
        processedFrames += frames
        return true
    }

    override fun reset() {
        resetCalls++
    }

    override fun close() = Unit
}

/**
 * Minimal [AudioSink] delegate that mimics the part of DefaultAudioSink the spatial sink relies
 * on: it keeps the buffer instance it is draining and requires the same instance on retry.
 */
@UnstableApi
class FakeAudioSink(var maxBytesPerCall: Int = Int.MAX_VALUE) : AudioSink {

    var configuredFormat: Format? = null
    var configureCalls = 0
    var flushCalls = 0
    var resetCalls = 0
    var releaseCalls = 0

    val receivedInstances = mutableListOf<ByteBuffer>()
    val receivedBytes = mutableListOf<ByteArray>()
    private var pending: ByteBuffer? = null

    override fun setListener(listener: AudioSink.Listener) = Unit
    override fun supportsFormat(format: Format): Boolean = true
    override fun getFormatSupport(format: Format): Int = AudioSink.SINK_FORMAT_SUPPORTED_DIRECTLY
    override fun getFormatOffloadSupport(format: Format): AudioOffloadSupport = AudioOffloadSupport.DEFAULT_UNSUPPORTED
    override fun getCurrentPositionUs(sourceEnded: Boolean): Long = 0L

    override fun configure(inputFormat: Format, specifiedBufferSize: Int, outputChannels: IntArray?) {
        configureCalls++
        configuredFormat = inputFormat
        pending = null
    }

    override fun play() = Unit
    override fun handleDiscontinuity() = Unit

    override fun handleBuffer(buffer: ByteBuffer, presentationTimeUs: Long, encodedAccessUnitCount: Int): Boolean {
        val current = pending
        if (current != null) {
            // This is exactly what DefaultAudioSink asserts: the instance must not change.
            check(current === buffer) { "AudioSink received a different buffer instance while draining" }
        } else {
            receivedInstances += buffer
            val snapshot = ByteArray(buffer.remaining())
            buffer.duplicate().get(snapshot)
            receivedBytes += snapshot
            pending = buffer
        }
        val remaining = buffer.remaining()
        return if (remaining <= maxBytesPerCall) {
            buffer.position(buffer.limit())
            pending = null
            true
        } else {
            buffer.position(buffer.position() + maxBytesPerCall)
            false
        }
    }

    override fun playToEndOfStream() = Unit
    override fun isEnded(): Boolean = false
    override fun hasPendingData(): Boolean = pending?.hasRemaining() ?: false
    override fun setPlaybackParameters(playbackParameters: PlaybackParameters) = Unit
    override fun getPlaybackParameters(): PlaybackParameters = PlaybackParameters.DEFAULT
    override fun setSkipSilenceEnabled(skipSilenceEnabled: Boolean) = Unit
    override fun getSkipSilenceEnabled(): Boolean = false
    override fun setAudioAttributes(audioAttributes: AudioAttributes) = Unit
    override fun getAudioAttributes(): AudioAttributes = AudioAttributes.DEFAULT
    override fun setAudioSessionId(audioSessionId: Int) = Unit
    override fun setAuxEffectInfo(auxEffectInfo: AuxEffectInfo) = Unit
    override fun enableTunnelingV21() = Unit
    override fun disableTunneling() = Unit
    override fun setVolume(volume: Float) = Unit
    override fun pause() = Unit

    override fun flush() {
        flushCalls++
        pending = null
    }

    override fun reset() {
        resetCalls++
        pending = null
        receivedInstances.clear()
        receivedBytes.clear()
    }

    override fun release() {
        releaseCalls++
        pending = null
    }
}
