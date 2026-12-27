package com.offline.musicplayer.core.audio.effects

import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import com.offline.musicplayer.core.audio.spatial.KotlinSpatialAudioDsp
import java.nio.ByteBuffer
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.sqrt

/**
 * Real-time Media3 [AudioProcessor] hosting the independent Sound Effects DSP Engine.
 * Sits cleanly after [com.offline.musicplayer.core.audio.spatial.SpatialAudioProcessor] inside
 * `DefaultAudioSink` at native sample rate (44.1 / 48 kHz+, mono & stereo, PCM16 & PCM Float).
 */
@OptIn(UnstableApi::class)
class SoundEffectsProcessor(
    private val dsp: NativeSoundEffectsDsp = NativeSoundEffectsDsp(),
    private val connectToGlobalBridge: Boolean = true
) : BaseAudioProcessor() {

    private var activeInputChannels: Int = 2
    private var activeEncoding: Int = C.ENCODING_PCM_16BIT
    private var activeSampleRate: Int = 48000
    private var bridgeConnected: Boolean = false
    @Volatile private var lastConfig: SoundEffectsConfig = SoundEffectsConfig.DEFAULT
    @Volatile private var lastSpatialActive: Boolean = false

    private var totalFramesProcessed: Long = 0L
    private var lastTelemetryNs: Long = 0L
    private var lastLogNs: Long = 0L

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

        activeInputChannels = channels
        activeEncoding = encoding
        activeSampleRate = inputAudioFormat.sampleRate.coerceAtLeast(8000)
        dsp.configure(activeSampleRate)

        val encLabel = if (encoding == C.ENCODING_PCM_FLOAT) "PCM 32-bit Float" else "PCM 16-bit Signed"
        if (connectToGlobalBridge) {
            SoundEffectsBridge.updateDiagnostics { prev ->
                prev.copy(
                    nativeLibraryLoaded = dsp.isNativeLibraryLoaded,
                    nativeHandleReady = dsp.isUsingNativeEngine,
                    processorInitialized = true,
                    processorConfigured = true,
                    activeSampleRateHz = activeSampleRate,
                    inputChannelCount = activeInputChannels,
                    activeEncodingLabel = encLabel,
                    usingNativeDsp = dsp.isUsingNativeEngine,
                    lastErrorOrFallbackReason = dsp.lastErrorOrFallbackReason
                )
            }
        }
        safeLog("onConfigure: sr=${activeSampleRate}Hz, inCh=$activeInputChannels -> outCh=2, enc=$encLabel")
        return AudioFormat(activeSampleRate, /* channelCount = */ 2, encoding)
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val remaining = inputBuffer.remaining()
        if (remaining <= 0) return

        val isFloat = activeEncoding == C.ENCODING_PCM_FLOAT
        val bytesPerSample = if (isFloat) 4 else 2
        val inputFrameBytes = activeInputChannels * bytesPerSample
        val frameCount = remaining / inputFrameBytes
        if (frameCount <= 0) return

        val nowNs = System.nanoTime()
        val shouldSampleMeters = connectToGlobalBridge &&
            (totalFramesProcessed == 0L || nowNs - lastTelemetryNs >= TELEMETRY_INTERVAL_NS)

        var inRmsDb = -96f
        var inPeakDb = -96f
        val inStartPos = inputBuffer.position()
        if (shouldSampleMeters) {
            val (r, p) = measureLevels(inputBuffer, inStartPos, frameCount, activeInputChannels, isFloat)
            inRmsDb = r
            inPeakDb = p
        }

        val outputBytes = frameCount * 2 * bytesPerSample
        val outBuffer = replaceOutputBuffer(outputBytes)

        val t0 = System.nanoTime()
        val usedNative = if (isFloat) {
            dsp.processFloatBuffer(inputBuffer, outBuffer, frameCount, activeInputChannels)
        } else {
            dsp.processPcm16Buffer(inputBuffer, outBuffer, frameCount, activeInputChannels)
        }
        val latencyUs = ((System.nanoTime() - t0) / 1_000L).coerceAtLeast(0L)

        inputBuffer.position(inStartPos + frameCount * inputFrameBytes)
        outBuffer.flip()
        totalFramesProcessed += frameCount.toLong()

        if (shouldSampleMeters) {
            lastTelemetryNs = nowNs
            val (outRmsDb, outPeakDb) = measureLevels(outBuffer, 0, frameCount, 2, isFloat)
            val encLabel = if (isFloat) "PCM 32-bit Float" else "PCM 16-bit Signed"
            val cfg = lastConfig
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
                    activeEncodingLabel = encLabel,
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
            if (nowNs - lastLogNs >= LOG_INTERVAL_NS) {
                lastLogNs = nowNs
                safeLog(
                    "PCM active: activeFX=${cfg.activeEffects.size}, bypassed=${!cfg.isEffectivelyProcessing}, " +
                        "frames=$totalFramesProcessed, sr=$activeSampleRate, native=$usedNative, " +
                        "inRMS=${"%.1f".format(inRmsDb)}dB, outRMS=${"%.1f".format(outRmsDb)}dB, " +
                        "outPeak=${"%.1f".format(outPeakDb)}dB, latency=${latencyUs}us"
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

    private fun measureLevels(
        buf: ByteBuffer,
        startOffsetBytes: Int,
        frameCount: Int,
        channels: Int,
        isFloat: Boolean
    ): Pair<Float, Float> {
        val sampleCount = frameCount * channels
        if (sampleCount <= 0) return -96f to -96f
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
        if (count == 0) return -96f to -96f
        val rmsDb = (20.0 * log10(max(sqrt(sumSq / count), 1e-5))).toFloat().coerceIn(-96f, 0f)
        val peakDb = (20.0 * log10(max(peak, 1e-5))).toFloat().coerceIn(-96f, 0f)
        return rmsDb to peakDb
    }

    private fun safeLog(msg: String) {
        runCatching { Log.i(TAG, msg) }
    }

    companion object {
        private const val TAG = "SoundEffectsPipeline"
        private const val TELEMETRY_INTERVAL_NS = 150_000_000L
        private const val LOG_INTERVAL_NS = 5_000_000_000L
    }
}
