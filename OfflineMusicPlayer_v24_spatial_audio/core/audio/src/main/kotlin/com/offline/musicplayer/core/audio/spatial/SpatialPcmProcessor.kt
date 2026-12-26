package com.offline.musicplayer.core.audio.spatial

import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.ShortBuffer
import kotlin.math.roundToInt

/**
 * Converts the PCM buffers of the audio sink into float samples, runs them through the native
 * Spatial Audio DSP and converts the processed stereo result back to the sink's encoding.
 *
 * No resampling is performed: the engine is configured with the stream's own sample rate.
 * When Spatial Audio is disabled the original [ByteBuffer] is returned untouched (bit-exact
 * passthrough, no copy).
 */
@UnstableApi
class SpatialPcmProcessor(
    private val store: SpatialAudioStore,
    private val dsp: SpatialDsp?
) {

    var sampleRate: Int = 0
        private set
    var inputChannels: Int = 0
        private set
    var inputEncoding: Int = C.ENCODING_INVALID
        private set

    /** Number of frames that actually went through the DSP (diagnostics / tests). */
    var processedFrames: Long = 0L
        private set

    /** Number of frames that were passed straight through while the engine was bypassed. */
    var bypassedFrames: Long = 0L
        private set

    val isSupported: Boolean
        get() = supported

    private var supported = false
    private var inputFrameBytes = 0
    private var outputFrameBytes = 0

    private var appliedParams: SpatialAudioParams? = null

    private var outDirect: ByteBuffer? = null
    private var outFloat: FloatBuffer? = null
    private var outShort: ShortBuffer? = null
    private var inScratch: FloatBuffer? = null

    /**
     * Called from the audio thread when the sink is configured with a new PCM format.
     * Returns true when the format is handled by the spatial engine.
     */
    fun configure(sampleRate: Int, channelCount: Int, pcmEncoding: Int): Boolean {
        this.sampleRate = sampleRate
        this.inputChannels = channelCount
        this.inputEncoding = pcmEncoding
        appliedParams = null
        outDirect = null
        outFloat = null
        outShort = null
        inScratch = null

        val encodingSupported = pcmEncoding == C.ENCODING_PCM_16BIT || pcmEncoding == C.ENCODING_PCM_FLOAT
        val channelsSupported = channelCount == 1 || channelCount == 2
        val rateSupported = sampleRate in MIN_SAMPLE_RATE..MAX_SAMPLE_RATE
        supported = dsp != null && encodingSupported && channelsSupported && rateSupported
        if (!supported) {
            inputFrameBytes = 0
            outputFrameBytes = 0
            return false
        }

        val bytesPerSample = if (pcmEncoding == C.ENCODING_PCM_FLOAT) 4 else 2
        inputFrameBytes = channelCount * bytesPerSample
        outputFrameBytes = OUTPUT_CHANNELS * bytesPerSample
        dsp!!.configure(sampleRate, channelCount)
        return true
    }

    /**
     * Processes one sink buffer. Returns the input instance unchanged when the engine is
     * bypassed or the format is not supported; otherwise a direct buffer holding the processed
     * stereo PCM (same encoding as the input, LITTLE_ENDIAN, position 0).
     */
    fun process(input: ByteBuffer): ByteBuffer {
        val engine = dsp ?: return input
        if (!supported) return input

        val params = store.params.value
        if (params != appliedParams) {
            engine.setParams(params)
            appliedParams = params
        }

        val remaining = input.remaining()
        if (remaining < inputFrameBytes || remaining % inputFrameBytes != 0) return input
        val frames = remaining / inputFrameBytes
        if (frames <= 0) return input

        val inFloat = readInputAsFloat(input, frames) ?: return input
        ensureCapacity(frames)
        val floatOut = outFloat ?: return input
        floatOut.position(0)
        floatOut.limit(frames * OUTPUT_CHANNELS)

        val processed = engine.process(inFloat, floatOut, frames)
        if (!processed) {
            bypassedFrames += frames
            return input
        }
        processedFrames += frames

        return if (inputEncoding == C.ENCODING_PCM_FLOAT) {
            val out = outDirect!!.duplicate().order(ByteOrder.LITTLE_ENDIAN)
            out.position(0)
            out.limit(frames * outputFrameBytes)
            out
        } else {
            val shorts = outShort!!
            val total = frames * OUTPUT_CHANNELS
            for (i in 0 until total) {
                val v = floatOut.get(i)
                // Symmetric float -> int16 scaling (0.5 -> 16384, -0.5 -> -16384), clamped.
                shorts.put(i, (v * 32768f).roundToInt().coerceIn(MIN_INT16, MAX_INT16).toShort())
            }
            val out = outDirect!!.duplicate().order(ByteOrder.LITTLE_ENDIAN)
            out.position(0)
            out.limit(frames * outputFrameBytes)
            out
        }
    }

    /** Seek / flush: clears delay lines and filter state but keeps the user's parameters. */
    fun flush() {
        dsp?.reset()
        appliedParams = null
    }

    /** Full reset: also drops cached buffers. */
    fun reset() {
        dsp?.reset()
        appliedParams = null
        outDirect = null
        outFloat = null
        outShort = null
        inScratch = null
        processedFrames = 0L
        bypassedFrames = 0L
    }

    private fun readInputAsFloat(input: ByteBuffer, frames: Int): FloatBuffer? {
        val samples = frames * inputChannels
        if (inputEncoding == C.ENCODING_PCM_FLOAT) {
            val view = input.duplicate().order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer()
            view.position(0)
            view.limit(samples)
            return view
        }
        // 16-bit PCM -> float scratch buffer (direct, required by the JNI bridge).
        var scratch = inScratch
        if (scratch == null || scratch.capacity() < samples) {
            scratch = ByteBuffer.allocateDirect(samples * 4).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer()
            inScratch = scratch
        }
        val shorts: ShortBuffer = input.duplicate().order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
        for (i in 0 until samples) {
            scratch.put(i, shorts.get(i) / 32768f)
        }
        scratch.position(0)
        scratch.limit(samples)
        return scratch
    }

    private fun ensureCapacity(frames: Int) {
        val floatSamples = frames * OUTPUT_CHANNELS
        val floatBytes = floatSamples * 4
        val outBytes = frames * outputFrameBytes

        if (outDirect == null || outDirect!!.capacity() < outBytes) {
            outDirect = ByteBuffer.allocateDirect(outBytes).order(ByteOrder.LITTLE_ENDIAN)
            outShort = if (inputEncoding == C.ENCODING_PCM_16BIT) outDirect!!.asShortBuffer() else null
        }
        if (inputEncoding == C.ENCODING_PCM_FLOAT) {
            // Zero-copy: the native engine writes directly into the buffer handed to the sink.
            outFloat = outDirect!!.asFloatBuffer()
        } else if (outFloat == null || outFloat!!.capacity() < floatSamples) {
            outFloat = ByteBuffer.allocateDirect(floatBytes).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer()
        }
    }

    companion object {
        const val OUTPUT_CHANNELS = 2
        const val MIN_SAMPLE_RATE = 8000
        const val MAX_SAMPLE_RATE = 192000
        private const val MIN_INT16 = -32768
        private const val MAX_INT16 = 32767
    }
}
