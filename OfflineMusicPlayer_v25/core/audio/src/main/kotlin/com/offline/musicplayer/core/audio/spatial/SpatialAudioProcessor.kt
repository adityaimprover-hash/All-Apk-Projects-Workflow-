package com.offline.musicplayer.core.audio.spatial

import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.sqrt

/**
 * Real-time Media3 [AudioProcessor] that processes decoded PCM samples (16-bit signed or
 * 32-bit IEEE float, mono or stereo) directly inside ExoPlayer's `DefaultAudioSink` pipeline
 * at the native track sample rate without unnecessary resampling, while publishing real-time
 * PCM diagnostics (frames processed, input/output RMS & peak, DSP latency, native call count).
 */
@OptIn(UnstableApi::class)
class SpatialAudioProcessor(
    private val dsp: NativeSpatialAudioDsp = NativeSpatialAudioDsp(),
    private val connectToGlobalBridge: Boolean = true
) : BaseAudioProcessor() {

    private var activeInputChannels: Int = 2
    private var activeEncoding: Int = C.ENCODING_PCM_16BIT
    private var activeSampleRate: Int = 48000
    private var bridgeConnected: Boolean = false

    private var totalFramesProcessed: Long = 0L
    private var lastTelemetryPublishNs: Long = 0L
    private var lastLogPublishNs: Long = 0L

    private val configListener: (SpatialAudioConfig, Int) -> Unit = { cfg, routeProfile ->
        dsp.setParameters(cfg, routeProfile)
    }

    init {
        if (connectToGlobalBridge) {
            SpatialAudioBridge.reportNativeEngineActive(dsp.isUsingNativeEngine)
            SpatialAudioBridge.updateDiagnostics { prev ->
                prev.copy(
                    nativeLibraryLoaded = dsp.isNativeLibraryLoaded,
                    nativeHandleReady = dsp.isUsingNativeEngine,
                    processorInitialized = true,
                    usingNativeDsp = dsp.isUsingNativeEngine
                )
            }
            SpatialAudioBridge.registerProcessorListener(configListener)
            bridgeConnected = true
            safeLog("Processor initialized: nativeLibLoaded=${dsp.isNativeLibraryLoaded}, nativeHandleReady=${dsp.isUsingNativeEngine}")
        }
    }

    fun updateParametersDirectly(
        config: SpatialAudioConfig,
        routeProfile: Int = KotlinSpatialAudioDsp.ROUTE_HEADPHONES
    ) {
        dsp.setParameters(config, routeProfile)
    }

    override fun onConfigure(inputAudioFormat: AudioFormat): AudioFormat {
        val encoding = inputAudioFormat.encoding
        if (encoding != C.ENCODING_PCM_FLOAT && encoding != C.ENCODING_PCM_16BIT) {
            safeLog("Unhandled encoding in onConfigure: $inputAudioFormat")
            throw AudioProcessor.UnhandledAudioFormatException(inputAudioFormat)
        }
        val channels = inputAudioFormat.channelCount
        if (channels != 1 && channels != 2) {
            safeLog("Skipping multi-channel stream ($channels ch) in onConfigure")
            return AudioFormat.NOT_SET
        }

        activeInputChannels = channels
        activeEncoding = encoding
        activeSampleRate = inputAudioFormat.sampleRate.coerceAtLeast(8000)
        dsp.configure(activeSampleRate)

        val encLabel = if (encoding == C.ENCODING_PCM_FLOAT) "PCM 32-bit Float" else "PCM 16-bit Signed"
        if (connectToGlobalBridge) {
            SpatialAudioBridge.updateDiagnostics { prev ->
                prev.copy(
                    nativeLibraryLoaded = dsp.isNativeLibraryLoaded,
                    nativeHandleReady = dsp.isUsingNativeEngine,
                    processorInitialized = true,
                    processorConfigured = true,
                    activeSampleRateHz = activeSampleRate,
                    inputChannelCount = activeInputChannels,
                    activeEncodingLabel = encLabel,
                    usingNativeDsp = dsp.isUsingNativeEngine
                )
            }
        }
        safeLog("onConfigure: sr=${activeSampleRate}Hz, inCh=$activeInputChannels -> outCh=2, encoding=$encLabel")

        // Preserve exact native sample rate & bit depth; upmix mono to stereo so 3D spatialization works on mono tracks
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
            (totalFramesProcessed == 0L || nowNs - lastTelemetryPublishNs >= TELEMETRY_INTERVAL_NS)

        var inRmsDb = -96f
        var inPeakDb = -96f
        val inStartPos = inputBuffer.position()
        if (shouldSampleMeters) {
            val (r, p) = measureBufferLevels(inputBuffer, inStartPos, frameCount, activeInputChannels, isFloat)
            inRmsDb = r
            inPeakDb = p
        }

        val outputBytes = frameCount * 2 * bytesPerSample
        val outBuffer = replaceOutputBuffer(outputBytes)
        val inputWasDirect = inputBuffer.isDirect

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
            lastTelemetryPublishNs = nowNs
            val (outRmsDb, outPeakDb) = measureBufferLevels(outBuffer, 0, frameCount, 2, isFloat)
            val encLabel = if (isFloat) "PCM 32-bit Float" else "PCM 16-bit Signed"
            SpatialAudioBridge.updateDiagnostics { prev ->
                prev.copy(
                    nativeLibraryLoaded = dsp.isNativeLibraryLoaded,
                    nativeHandleReady = dsp.isUsingNativeEngine,
                    processorInitialized = true,
                    processorConfigured = true,
                    receivingPcm = true,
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
                    lastBufferDirect = inputWasDirect
                )
            }
            if (nowNs - lastLogPublishNs >= LOG_INTERVAL_NS) {
                lastLogPublishNs = nowNs
                safeLog(
                    "PCM active: frames=$totalFramesProcessed, sr=$activeSampleRate, ch=$activeInputChannels, " +
                        "enc=$encLabel, native=$usedNative (nativeCalls=${dsp.nativeCallCount}, fallbackCalls=${dsp.kotlinFallbackCallCount}), " +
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
            SpatialAudioBridge.updateDiagnostics { prev ->
                prev.copy(receivingPcm = false)
            }
        }
    }

    fun release() {
        if (bridgeConnected) {
            SpatialAudioBridge.unregisterProcessorListener(configListener)
            SpatialAudioBridge.updateDiagnostics { prev ->
                prev.copy(
                    processorInitialized = false,
                    processorConfigured = false,
                    receivingPcm = false
                )
            }
            bridgeConnected = false
        }
        dsp.release()
    }

    private fun measureBufferLevels(
        buf: ByteBuffer,
        startOffsetBytes: Int,
        frameCount: Int,
        channels: Int,
        isFloat: Boolean
    ): Pair<Float, Float> {
        val sampleCount = frameCount * channels
        if (sampleCount <= 0) return -96f to -96f
        val step = max(1, sampleCount / 256)
        var sumSq = 0.0
        var peak = 0.0
        var count = 0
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
        val rms = sqrt(sumSq / count)
        val rmsDb = (20.0 * log10(max(rms, 1e-5))).toFloat().coerceIn(-96f, 0f)
        val peakDb = (20.0 * log10(max(peak, 1e-5))).toFloat().coerceIn(-96f, 0f)
        return rmsDb to peakDb
    }

    private fun safeLog(msg: String) {
        runCatching { Log.i(TAG, msg) }
    }

    companion object {
        private const val TAG = "SpatialAudioPipeline"
        private const val TELEMETRY_INTERVAL_NS = 150_000_000L // ~6.6 Hz UI telemetry refresh
        private const val LOG_INTERVAL_NS = 5_000_000_000L     // 5 s periodic Logcat heartbeat
    }
}
