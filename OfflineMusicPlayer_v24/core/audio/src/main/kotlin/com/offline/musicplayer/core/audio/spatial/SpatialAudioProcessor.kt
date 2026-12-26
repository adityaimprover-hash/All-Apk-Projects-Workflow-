package com.offline.musicplayer.core.audio.spatial

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer

/**
 * Real-time Media3 [AudioProcessor] that processes decoded PCM samples (16-bit signed or
 * 32-bit IEEE float, mono or stereo) directly inside ExoPlayer's `DefaultAudioSink` pipeline
 * at the native track sample rate without unnecessary resampling.
 */
@OptIn(UnstableApi::class)
class SpatialAudioProcessor(
    private val dsp: NativeSpatialAudioDsp = NativeSpatialAudioDsp(),
    connectToGlobalBridge: Boolean = true
) : BaseAudioProcessor() {

    private var activeInputChannels: Int = 2
    private var activeEncoding: Int = C.ENCODING_PCM_FLOAT
    private var activeSampleRate: Int = 48000
    private var bridgeConnected: Boolean = false

    private val configListener: (SpatialAudioConfig) -> Unit = { cfg ->
        dsp.setParameters(cfg)
    }

    init {
        if (connectToGlobalBridge) {
            SpatialAudioBridge.reportNativeEngineActive(dsp.isUsingNativeEngine)
            SpatialAudioBridge.registerProcessorListener(configListener)
            bridgeConnected = true
        }
    }

    fun updateParametersDirectly(config: SpatialAudioConfig) {
        dsp.setParameters(config)
    }

    override fun onConfigure(inputAudioFormat: AudioFormat): AudioFormat {
        val encoding = inputAudioFormat.encoding
        if (encoding != C.ENCODING_PCM_FLOAT && encoding != C.ENCODING_PCM_16BIT) {
            throw AudioProcessor.UnhandledAudioFormatException(inputAudioFormat)
        }
        val channels = inputAudioFormat.channelCount
        if (channels != 1 && channels != 2) {
            // Leave multi-channel surround streams untouched so playback never fails
            return AudioFormat.NOT_SET
        }

        activeInputChannels = channels
        activeEncoding = encoding
        activeSampleRate = inputAudioFormat.sampleRate.coerceAtLeast(8000)
        dsp.configure(activeSampleRate)

        // Preserve exact native sample rate & bit depth; upmix mono to stereo so 3D spatialization works on mono tracks
        return AudioFormat(activeSampleRate, /* channelCount = */ 2, encoding)
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val remaining = inputBuffer.remaining()
        if (remaining <= 0) return

        val bytesPerSample = if (activeEncoding == C.ENCODING_PCM_FLOAT) 4 else 2
        val inputFrameBytes = activeInputChannels * bytesPerSample
        val frameCount = remaining / inputFrameBytes
        if (frameCount <= 0) return

        val outputBytes = frameCount * 2 * bytesPerSample
        val outBuffer = replaceOutputBuffer(outputBytes)

        if (activeEncoding == C.ENCODING_PCM_FLOAT) {
            dsp.processFloatBuffer(inputBuffer, outBuffer, frameCount, activeInputChannels)
        } else {
            dsp.processPcm16Buffer(inputBuffer, outBuffer, frameCount, activeInputChannels)
        }

        inputBuffer.position(inputBuffer.position() + frameCount * inputFrameBytes)
        outBuffer.flip()
    }

    override fun onFlush() {
        dsp.reset()
    }

    override fun onReset() {
        dsp.reset()
    }

    fun release() {
        if (bridgeConnected) {
            SpatialAudioBridge.unregisterProcessorListener(configListener)
            bridgeConnected = false
        }
        dsp.release()
    }
}
