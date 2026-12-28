package com.offline.musicplayer.core.audio.spatial

import android.content.Context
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

@OptIn(UnstableApi::class)
class SpatialAudioProcessor(
    private val dsp: NativeSpatialAudioDsp = NativeSpatialAudioDsp(),
    private val connectToGlobalBridge: Boolean = true,
    private val appContext: Context? = null
) : BaseAudioProcessor() {

    private var activeInputChannels: Int = 2
    private var activeEncoding: Int = C.ENCODING_PCM_16BIT
    private var activeSampleRate: Int = 48000
    private var bridgeConnected: Boolean = false
    @Volatile private var lastKnownConfig: SpatialAudioConfig = SpatialAudioConfig.DEFAULT

    private var totalFramesProcessed: Long = 0L
    private var lastTelemetryPublishNs: Long = 0L
    private val inMeterScratch = FloatArray(2)
    private val outMeterScratch = FloatArray(2)

    private val configListener: (SpatialAudioConfig, Int) -> Unit = { cfg, routeProfile ->
        lastKnownConfig = cfg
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
                    usingNativeDsp = dsp.isUsingNativeEngine,
                    hasMeasuredHrir = dsp.hasMeasuredHrir,
                    lastErrorOrFallbackReason = dsp.lastErrorOrFallbackReason
                )
            }
            SpatialAudioBridge.registerProcessorListener(configListener)
            bridgeConnected = true
            safeLog("Processor initialized: nativeLibLoaded=${dsp.isNativeLibraryLoaded}, nativeHandleReady=${dsp.isUsingNativeEngine}, fallback=${dsp.lastErrorOrFallbackReason}")
        }
    }

    fun updateParametersDirectly(
        config: SpatialAudioConfig,
        routeProfile: Int = KotlinSpatialAudioDsp.ROUTE_UNKNOWN_SYSTEM
    ) {
        lastKnownConfig = config
        dsp.setParameters(config, routeProfile)
    }

    fun loadMeasuredHrir(leftIr: FloatArray?, rightIr: FloatArray?): Boolean {
        val loaded = dsp.loadMeasuredHrir(leftIr, rightIr)
        if (connectToGlobalBridge) {
            SpatialAudioBridge.updateDiagnostics { it.copy(hasMeasuredHrir = loaded) }
        }
        return loaded
    }

    override fun onConfigure(inputAudioFormat: AudioFormat): AudioFormat {
        val encoding = inputAudioFormat.encoding
        if (encoding != C.ENCODING_PCM_FLOAT && encoding != C.ENCODING_PCM_16BIT) {
            val err = "Unhandled PCM encoding: $inputAudioFormat"
            safeLog(err)
            if (connectToGlobalBridge) {
                SpatialAudioBridge.updateDiagnostics { it.copy(lastErrorOrFallbackReason = err) }
            }
            throw AudioProcessor.UnhandledAudioFormatException(inputAudioFormat)
        }
        val channels = inputAudioFormat.channelCount
        if (channels != 1 && channels != 2) {
            val msg = "Bypassed multi-channel stream ($channels ch)"
            safeLog(msg)
            if (connectToGlobalBridge) {
                SpatialAudioBridge.updateDiagnostics { it.copy(lastErrorOrFallbackReason = msg) }
            }
            return AudioFormat.NOT_SET
        }

        activeInputChannels = channels
        // Always expose Float PCM downstream. Input may remain PCM16; it is converted
        // before the DSP so subsequent processors receive the higher-precision stream.
        activeEncoding = encoding
        if (inputAudioFormat.sampleRate <= 0) {
            throw AudioProcessor.UnhandledAudioFormatException(inputAudioFormat)
        }
        activeSampleRate = inputAudioFormat.sampleRate.coerceIn(8000, 384000)
        dsp.configure(activeSampleRate)

        // Check for a genuine licensed measured HRIR dataset matching this sample rate (never fabricates fake taps)
        var hrirStatus = HrirDatasetStatus.NOT_BUNDLED
        var hrirDetail = "No licensed measured HRIR/SOFA dataset bundled for ${activeSampleRate} Hz (using Approximate Parametric HRTF)"
        if (appContext != null) {
            val attempt = MeasuredHrirLoader.loadLicensedAssetForSampleRate(appContext, activeSampleRate)
            hrirStatus = attempt.status
            hrirDetail = attempt.detail
            val ds = attempt.dataset
            if (ds != null) {
                if (ds.isMultiDirection && ds.azimuthsDeg != null) {
                    dsp.loadSpatialHrirGrid(
                        azimuthsDeg = ds.azimuthsDeg,
                        elevationsDeg = ds.elevationsDeg,
                        leftIrsFlat = ds.leftTaps,
                        rightIrsFlat = ds.rightTaps,
                        dirCount = ds.directionCount,
                        tapCount = ds.tapsPerDirection
                    )
                } else {
                    dsp.loadMeasuredHrir(ds.leftTaps, ds.rightTaps)
                }
            } else {
                dsp.loadMeasuredHrir(null, null)
            }
        } else if (dsp.hasMeasuredHrir) {
            hrirStatus = HrirDatasetStatus.LOADED
            hrirDetail = "Measured HRIR taps loaded programmatically"
        }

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
                    usingNativeDsp = dsp.isUsingNativeEngine,
                    hasMeasuredHrir = dsp.hasMeasuredHrir,
                    hrirDatasetStatus = hrirStatus,
                    hrirDatasetDetail = hrirDetail,
                    hrirDirectionCount = dsp.measuredHrirDirectionCount,
                    hrirHasElevation = dsp.hasElevationHrir,
                    lastErrorOrFallbackReason = dsp.lastErrorOrFallbackReason
                )
            }
        }
        safeLog("onConfigure: sr=${activeSampleRate}Hz, inCh=$activeInputChannels, input=${if (encoding == C.ENCODING_PCM_FLOAT) "PCM Float" else "PCM16"} -> outCh=2, output=PCM Float")
        return AudioFormat(activeSampleRate, /* channelCount = */ 2, C.ENCODING_PCM_FLOAT)
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val remaining = inputBuffer.remaining()
        if (remaining <= 0) return

        val inputIsFloat = activeEncoding == C.ENCODING_PCM_FLOAT
        val inputBytesPerSample = if (inputIsFloat) 4 else 2
        val inputFrameBytes = activeInputChannels * inputBytesPerSample
        val frameCount = remaining / inputFrameBytes
        if (frameCount <= 0) return

        val nowNs = System.nanoTime()
        val shouldSampleMeters = connectToGlobalBridge &&
            (totalFramesProcessed == 0L || nowNs - lastTelemetryPublishNs >= TELEMETRY_INTERVAL_NS)

        val inStartPos = inputBuffer.position()
        if (shouldSampleMeters) {
            measureBufferLevels(inputBuffer, inStartPos, frameCount, activeInputChannels, inputIsFloat, inMeterScratch)
        }

        val outputBytes = frameCount * 2 * 4
        val outBuffer = replaceOutputBuffer(outputBytes)

        val t0 = System.nanoTime()
        val usedNative = if (inputIsFloat) {
            dsp.processFloatBuffer(inputBuffer, outBuffer, frameCount, activeInputChannels)
        } else {
            dsp.processPcm16ToFloatBuffer(inputBuffer, outBuffer, frameCount, activeInputChannels)
        }
        val latencyUs = ((System.nanoTime() - t0) / 1_000L).coerceAtLeast(0L)

        inputBuffer.position(inStartPos + frameCount * inputFrameBytes)
        outBuffer.flip()
        totalFramesProcessed += frameCount.toLong()

        if (shouldSampleMeters) {
            lastTelemetryPublishNs = nowNs
            measureBufferLevels(outBuffer, 0, frameCount, 2, true, outMeterScratch)
            val encLabel = LABEL_PCM_FLOAT
            val cfg = lastKnownConfig
            val inRmsDb = inMeterScratch[0]
            val inPeakDb = inMeterScratch[1]
            val outRmsDb = outMeterScratch[0]
            val outPeakDb = outMeterScratch[1]
            SpatialAudioBridge.updateDiagnostics { prev ->
                prev.copy(
                    activeMode = cfg.mode,
                    nativeLibraryLoaded = dsp.isNativeLibraryLoaded,
                    nativeHandleReady = dsp.isUsingNativeEngine,
                    processorInitialized = true,
                    processorConfigured = true,
                    receivingPcm = true,
                    dspBypassed = !cfg.enabled,
                    hasMeasuredHrir = dsp.hasMeasuredHrir,
                    hrirDirectionCount = dsp.measuredHrirDirectionCount,
                    hrirHasElevation = dsp.hasElevationHrir,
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
            SpatialAudioBridge.updateDiagnostics { prev -> prev.copy(receivingPcm = false) }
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
        isFloat: Boolean,
        outLevels: FloatArray
    ) {
        val sampleCount = frameCount * channels
        if (sampleCount <= 0) {
            outLevels[0] = -96f; outLevels[1] = -96f
            return
        }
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
        if (count == 0) {
            outLevels[0] = -96f; outLevels[1] = -96f
            return
        }
        val rms = sqrt(sumSq / count)
        outLevels[0] = (20.0 * log10(max(rms, 1e-5))).toFloat().coerceIn(-96f, 0f)
        outLevels[1] = (20.0 * log10(max(peak, 1e-5))).toFloat().coerceIn(-96f, 0f)
    }

    private fun safeLog(msg: String) {
        runCatching { Log.i(TAG, msg) }
    }

    companion object {
        private const val TAG = "SpatialAudioPipeline"
        private const val TELEMETRY_INTERVAL_NS = 150_000_000L
        private const val LABEL_PCM_FLOAT = "PCM 32-bit Float"
        private const val LABEL_PCM_16 = "PCM 16-bit Signed"
    }
}
