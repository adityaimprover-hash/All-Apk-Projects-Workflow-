package com.offline.musicplayer.core.audio.effects

import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import com.offline.musicplayer.core.audio.engine.FloatOutputNegotiator
import com.offline.musicplayer.core.audio.engine.FloatOutputState
import com.offline.musicplayer.core.audio.spatial.KotlinSpatialAudioDsp
import com.offline.musicplayer.core.audio.spatial.SpatialAudioBridge
import java.nio.ByteBuffer
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.sqrt

/**
 * V3.1 Float32-native Media3 [AudioProcessor] hosting the independent Sound Effects DSP Engine.
 */
@OptIn(UnstableApi::class)
class SoundEffectsProcessor(
    private val dsp: NativeSoundEffectsDsp = NativeSoundEffectsDsp(),
    private val connectToGlobalBridge: Boolean = true
) : BaseAudioProcessor() {

    private var activeInputChannels: Int = 2
    private var activeInputEncoding: Int = C.ENCODING_PCM_16BIT
    private var activeOutputEncoding: Int = C.ENCODING_PCM_16BIT
    private var activeSampleRate: Int = 48000
    private var probeFloatState: FloatOutputState = FloatOutputState.AWAITING_STREAM
    private var probeFallbackReason: String? = null
    private var bridgeConnected: Boolean = false
    @Volatile private var lastConfig: SoundEffectsConfig = SoundEffectsConfig.DEFAULT
    @Volatile private var lastSpatialActive: Boolean = false

    private var totalFramesProcessed: Long = 0L
    private var pcmConversionCount: Long = 0L
    private var lastTelemetryNs: Long = 0L
    private val inMeterScratch = FloatArray(2)
    private val outMeterScratch = FloatArray(2)

    private val configListener: (SoundEffectsConfig, Boolean, Int, Int) -> Unit = { cfg, spatialOn, spatialMode, routeProfile ->
        lastConfig = cfg
        lastSpatialActive = spatialOn
        dsp.setParameters(cfg, spatialOn, spatialMode, routeProfile)
    }

    init {
        if (connectToGlobalBridge) {
            SoundEffectsBridge.updateDiagnostics { prev ->
                prev.copy(
                    nativeLibraryLoaded = dsp.isNativeLibraryLoaded,
                    nativeHandleReady = dsp.isUsingNativeEngine,
                    processorInitialized = true,
                    usingNativeDsp = dsp.isUsingNativeEngine,
                    internalDspPrecisionLabel = LABEL_INTERNAL_FLOAT32,
                    lastErrorOrFallbackReason = dsp.lastErrorOrFallbackReason
                )
            }
            SoundEffectsBridge.registerProcessorListener(configListener)
            bridgeConnected = true
            safeLog("SoundEffectsProcessor initialized: nativeLoaded=${dsp.isNativeLibraryLoaded}, handleReady=${dsp.isUsingNativeEngine}")
        }
    }

    fun updateParametersDirectly(
        config: SoundEffectsConfig,
        spatialAudioActive: Boolean = false,
        spatialAudioMode: Int = 0,
        routeProfile: Int = KotlinSpatialAudioDsp.ROUTE_UNKNOWN_SYSTEM
    ) {
        lastConfig = config
        lastSpatialActive = spatialAudioActive
        dsp.setParameters(config, spatialAudioActive, spatialAudioMode, routeProfile)
    }

    override fun onConfigure(inputAudioFormat: AudioFormat): AudioFormat {
        val encoding = inputAudioFormat.encoding
        if (encoding != C.ENCODING_PCM_FLOAT && encoding != C.ENCODING_PCM_16BIT) {
            val err = "Unsupported PCM encoding in SoundEffectsProcessor: $inputAudioFormat"
            safeLog(err)
            if (connectToGlobalBridge) {
                SoundEffectsBridge.updateDiagnostics { it.copy(lastErrorOrFallbackReason = err) }
            }
            throw AudioProcessor.UnhandledAudioFormatException(inputAudioFormat)
        }
        val channels = inputAudioFormat.channelCount
        if (channels != 1 && channels != 2) {
            return AudioFormat.NOT_SET
        }
        if (inputAudioFormat.sampleRate <= 0) {
            throw AudioProcessor.UnhandledAudioFormatException(inputAudioFormat)
        }

        activeInputChannels = channels
        activeInputEncoding = encoding
        activeSampleRate = inputAudioFormat.sampleRate.coerceIn(8000, 384000)
        dsp.configure(activeSampleRate)

        val probe = FloatOutputNegotiator.probeFloatOutput(activeSampleRate)
        probeFloatState = probe.state
        probeFallbackReason = probe.fallbackReason
        activeOutputEncoding = if (probe.floatSupported) C.ENCODING_PCM_FLOAT else C.ENCODING_PCM_16BIT

        val inLabel = encodingLabel(activeInputEncoding)
        val outLabel = encodingLabel(activeOutputEncoding)
        val awaitingTrackLabel = "Unconfirmed (Awaiting AudioTrack)"
        val isFallback = !probe.floatSupported

        if (connectToGlobalBridge) {
            SoundEffectsBridge.updateDiagnostics { prev ->
                prev.copy(
                    nativeLibraryLoaded = dsp.isNativeLibraryLoaded,
                    nativeHandleReady = dsp.isUsingNativeEngine,
                    processorInitialized = true,
                    processorConfigured = true,
                    activeSampleRateHz = activeSampleRate,
                    inputChannelCount = activeInputChannels,
                    activeEncodingLabel = outLabel,
                    inputEncodingLabel = inLabel,
                    internalDspPrecisionLabel = LABEL_INTERNAL_FLOAT32,
                    outputEncodingLabel = outLabel,
                    soundEffectsInputEncodingLabel = inLabel,
                    soundEffectsOutputEncodingLabel = outLabel,
                    audioTrackEncodingLabel = awaitingTrackLabel,
                    floatOutputState = probeFloatState,
                    // Capability probe alone NEVER confirms Float32 playback; wait for AnalyticsListener.onAudioTrackInitialized
                    floatOutputNegotiated = false,
                    pcm16FallbackActive = isFallback,
                    floatOutputStatusLabel = probeFloatState.code,
                    floatFallbackReason = probeFallbackReason,
                    pcmConversionCount = pcmConversionCount,
                    usingNativeDsp = dsp.isUsingNativeEngine,
                    lastErrorOrFallbackReason = dsp.lastErrorOrFallbackReason
                )
            }
            // Share SoundEffects stage & AudioTrack probe state with SpatialAudioBridge
            // WITHOUT overwriting SpatialAudioProcessor's own outputEncodingLabel / spatialOutputEncodingLabel!
            SpatialAudioBridge.updateDiagnostics { prev ->
                prev.copy(
                    soundEffectsInputEncodingLabel = inLabel,
                    soundEffectsOutputEncodingLabel = outLabel,
                    audioTrackEncodingLabel = awaitingTrackLabel,
                    floatOutputState = probeFloatState,
                    floatOutputNegotiated = false,
                    pcm16FallbackActive = isFallback,
                    floatOutputStatusLabel = probeFloatState.code,
                    floatFallbackReason = probeFallbackReason
                )
            }
        }
        safeLog("onConfigure: sr=${activeSampleRate}Hz, inCh=$activeInputChannels -> outCh=2, sfxIn=$inLabel, sfxOut=$outLabel, probeState=${probeFloatState.code}")
        return AudioFormat(activeSampleRate, /* channelCount = */ 2, activeOutputEncoding)
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val remaining = inputBuffer.remaining()
        if (remaining <= 0) return

        val inIsFloat = activeInputEncoding == C.ENCODING_PCM_FLOAT
        val outIsFloat = activeOutputEncoding == C.ENCODING_PCM_FLOAT
        val inBytesPerSample = if (inIsFloat) 4 else 2
        val outBytesPerSample = if (outIsFloat) 4 else 2
        val inputFrameBytes = activeInputChannels * inBytesPerSample
        val frameCount = remaining / inputFrameBytes
        if (frameCount <= 0) return

        val nowNs = System.nanoTime()
        val shouldSampleMeters = connectToGlobalBridge &&
            (totalFramesProcessed == 0L || nowNs - lastTelemetryNs >= TELEMETRY_INTERVAL_NS)

        val inStartPos = inputBuffer.position()
        if (shouldSampleMeters) {
            measureLevels(inputBuffer, inStartPos, frameCount, activeInputChannels, inIsFloat, inMeterScratch)
        }

        val outputBytes = frameCount * 2 * outBytesPerSample
        val outBuffer = replaceOutputBuffer(outputBytes)

        val t0 = System.nanoTime()
        val usedNative = when {
            inIsFloat && outIsFloat -> dsp.processFloatBuffer(inputBuffer, outBuffer, frameCount, activeInputChannels)
            !inIsFloat && outIsFloat -> {
                pcmConversionCount += frameCount.toLong()
                dsp.processPcm16ToFloatBuffer(inputBuffer, outBuffer, frameCount, activeInputChannels)
            }
            inIsFloat && !outIsFloat -> {
                pcmConversionCount += frameCount.toLong()
                dsp.processFloatToPcm16Buffer(inputBuffer, outBuffer, frameCount, activeInputChannels)
            }
            else -> {
                pcmConversionCount += frameCount.toLong() * 2L
                dsp.processPcm16Buffer(inputBuffer, outBuffer, frameCount, activeInputChannels)
            }
        }
        val latencyUs = ((System.nanoTime() - t0) / 1_000L).coerceAtLeast(0L)

        inputBuffer.position(inStartPos + frameCount * inputFrameBytes)
        outBuffer.flip()
        totalFramesProcessed += frameCount.toLong()

        if (shouldSampleMeters) {
            lastTelemetryNs = nowNs
            measureLevels(outBuffer, 0, frameCount, 2, outIsFloat, outMeterScratch)
            val inLabel = encodingLabel(activeInputEncoding)
            val outLabel = encodingLabel(activeOutputEncoding)
            val cfg = lastConfig
            val inRmsDb = inMeterScratch[0]
            val inPeakDb = inMeterScratch[1]
            val outRmsDb = outMeterScratch[0]
            val outPeakDb = outMeterScratch[1]
            SoundEffectsBridge.updateDiagnostics { prev ->
                prev.copy(
                    nativeLibraryLoaded = dsp.isNativeLibraryLoaded,
                    nativeHandleReady = dsp.isUsingNativeEngine,
                    processorInitialized = true,
                    processorConfigured = true,
                    receivingPcm = true,
                    effectivelyBypassed = !cfg.isEffectivelyProcessing,
                    totalFramesProcessed = totalFramesProcessed,
                    activeSampleRateHz = activeSampleRate,
                    inputChannelCount = activeInputChannels,
                    activeEncodingLabel = outLabel,
                    inputEncodingLabel = inLabel,
                    internalDspPrecisionLabel = LABEL_INTERNAL_FLOAT32,
                    outputEncodingLabel = outLabel,
                    soundEffectsInputEncodingLabel = inLabel,
                    soundEffectsOutputEncodingLabel = outLabel,
                    pcmConversionCount = pcmConversionCount,
                    usingNativeDsp = usedNative,
                    nativeCallCount = dsp.nativeCallCount,
                    kotlinFallbackCallCount = dsp.kotlinFallbackCallCount,
                    inputRmsDbfs = inRmsDb,
                    outputRmsDbfs = outRmsDb,
                    inputPeakDbfs = inPeakDb,
                    outputPeakDbfs = outPeakDb,
                    lastProcessingLatencyUs = latencyUs,
                    spatialAudioCoActive = lastSpatialActive,
                    lastErrorOrFallbackReason = dsp.lastErrorOrFallbackReason
                )
            }
        }
    }

    override fun onFlush() {
        dsp.reset()
    }

    override fun onReset() {
        dsp.reset()
        if (connectToGlobalBridge) {
            SoundEffectsBridge.updateDiagnostics { it.copy(receivingPcm = false) }
        }
    }

    fun release() {
        if (bridgeConnected) {
            SoundEffectsBridge.unregisterProcessorListener(configListener)
            SoundEffectsBridge.updateDiagnostics {
                it.copy(processorInitialized = false, processorConfigured = false, receivingPcm = false)
            }
            bridgeConnected = false
        }
        dsp.release()
    }

    private fun encodingLabel(encoding: Int): String =
        if (encoding == C.ENCODING_PCM_FLOAT) LABEL_PCM_FLOAT else LABEL_PCM_16

    private fun measureLevels(
        buf: ByteBuffer,
        startOffsetBytes: Int,
        frameCount: Int,
        channels: Int,
        isFloat: Boolean,
        outLevels: FloatArray
    ) {
        val sampleCount = frameCount * channels
        if (sampleCount <= 0) {
            outLevels[0] = -96f; outLevels[1] = -96f
            return
        }
        val step = max(1, sampleCount / 256)
        var sumSq = 0.0; var peak = 0.0; var count = 0
        val inv16 = 1.0 / 32768.0
        var i = 0
        while (i < sampleCount) {
            val s = if (isFloat) {
                buf.getFloat(startOffsetBytes + i * 4).toDouble()
            } else {
                buf.getShort(startOffsetBytes + i * 2).toDouble() * inv16
            }
            if (s.isFinite()) {
                val a = abs(s)
                if (a > peak) peak = a
                sumSq += s * s
                count++
            }
            i += step
        }
        if (count == 0) {
            outLevels[0] = -96f; outLevels[1] = -96f
            return
        }
        outLevels[0] = (20.0 * log10(max(sqrt(sumSq / count), 1e-5))).toFloat().coerceIn(-96f, 0f)
        outLevels[1] = (20.0 * log10(max(peak, 1e-5))).toFloat().coerceIn(-96f, 0f)
    }

    private fun safeLog(msg: String) {
        runCatching { Log.i(TAG, msg) }
    }

    companion object {
        private const val TAG = "SoundEffectsPipeline"
        private const val TELEMETRY_INTERVAL_NS = 150_000_000L
        private const val LABEL_PCM_FLOAT = "PCM Float32"
        private const val LABEL_PCM_16 = "PCM 16-bit Signed"
        private const val LABEL_INTERNAL_FLOAT32 = "Float32"
    }
}
