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
    private var activeSampleRate: Int = 0
    private var bridgeConnected: Boolean = false
    @Volatile private var lastKnownConfig: SpatialAudioConfig = SpatialAudioConfig.DEFAULT

    private var totalFramesProcessed: Long = 0L
    private var lastTelemetryPublishNs: Long = 0L
    private var lastLogPublishNs: Long = 0L

    private val configListener: (SpatialAudioConfig, Int) -> Unit = { cfg, routeProfile ->
        lastKnownConfig = cfg
        dsp.setParameters(cfg, routeProfile)
    }

    private val hrirReloadListener: () -> Unit = {
        reloadHrirForSampleRate(if (activeSampleRate > 0) activeSampleRate else 48000)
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
            SpatialAudioBridge.registerHrirReloadListener(hrirReloadListener)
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

    fun reloadHrirForSampleRate(sampleRateHz: Int) {
        var hrirStatus = HrirDatasetStatus.NOT_BUNDLED
        var hrirDetail = "No licensed measured HRIR/SOFA dataset bundled for ${sampleRateHz} Hz (using Approximate Parametric HRTF)"
        var hrirLoadUs = 0L
        if (appContext != null) {
            val attempt = MeasuredHrirLoader.loadLicensedAssetForSampleRate(appContext, sampleRateHz)
            hrirStatus = attempt.status
            hrirDetail = attempt.detail
            hrirLoadUs = attempt.loadTimeUs
            val ds = attempt.dataset
            if (ds != null) {
                if (ds.isMultiPositionPack) {
                    val loaded = dsp.loadMultiPositionHrir(ds)
                    if (!loaded && !dsp.isUsingNativeEngine) {
                        hrirDetail = "Native library unavailable: Kotlin fallback cannot run 7-position UPOLS measured-HRTF convolution (using Parametric HRTF)"
                    }
                } else {
                    dsp.loadMeasuredHrir(ds.leftTaps, ds.rightTaps)
                }
            } else {
                dsp.loadMultiPositionHrir(null)
            }
        } else if (dsp.hasMeasuredHrir) {
            hrirStatus = HrirDatasetStatus.LOADED
            hrirDetail = "Measured HRIR taps loaded programmatically"
        }

        if (connectToGlobalBridge) {
            SpatialAudioBridge.updateDiagnostics { prev ->
                prev.copy(
                    hasMeasuredHrir = dsp.hasMeasuredHrir,
                    hrirDatasetStatus = hrirStatus,
                    hrirDatasetDetail = hrirDetail,
                    hrirProvenance = dsp.hrirProvenance,
                    binauralPositionCount = dsp.binauralPositionCount,
                    binauralTapCount = dsp.binauralTapCount,
                    hrirLoadTimeUs = hrirLoadUs
                )
            }
        }
        safeLog("HRIR bank sync @ ${sampleRateHz}Hz: status=$hrirStatus, measuredActive=${dsp.hasMeasuredHrir}, pos=${dsp.binauralPositionCount}, taps=${dsp.binauralTapCount}")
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

        val newSampleRate = inputAudioFormat.sampleRate.coerceAtLeast(8000)
        val sampleRateChanged = newSampleRate != activeSampleRate
        activeInputChannels = channels
        activeEncoding = encoding
        activeSampleRate = newSampleRate
        if (sampleRateChanged) {
            dsp.configure(activeSampleRate)
        }

        reloadHrirForSampleRate(activeSampleRate)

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
                    hrirProvenance = dsp.hrirProvenance,
                    binauralPositionCount = dsp.binauralPositionCount,
                    binauralTapCount = dsp.binauralTapCount,
                    lastErrorOrFallbackReason = dsp.lastErrorOrFallbackReason
                )
            }
        }
        safeLog("onConfigure: sr=${activeSampleRate}Hz, inCh=$activeInputChannels -> outCh=2, encoding=$encLabel")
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
            val cfg = lastKnownConfig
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
            if (nowNs - lastLogPublishNs >= LOG_INTERVAL_NS) {
                lastLogPublishNs = nowNs
                safeLog(
                    "PCM active: mode=${cfg.mode.displayName}, bypassed=${!cfg.enabled}, frames=$totalFramesProcessed, " +
                        "sr=$activeSampleRate, ch=$activeInputChannels, enc=$encLabel, native=$usedNative " +
                        "(nativeCalls=${dsp.nativeCallCount}, fallbackCalls=${dsp.kotlinFallbackCallCount}), " +
                        "inRMS=${"%.1f".format(inRmsDb)}dB, outRMS=${"%.1f".format(outRmsDb)}dB, " +
                        "outPeak=${"%.1f".format(outPeakDb)}dB, latency=${latencyUs}us"
                )
            }
        }
    }

    override fun onFlush() {
        // Use smooth track-transition flush instead of resetting smoothing & loudness state unnecessarily
        dsp.onTrackTransition()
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
            SpatialAudioBridge.unregisterHrirReloadListener(hrirReloadListener)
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
        private const val TELEMETRY_INTERVAL_NS = 150_000_000L
        private const val LOG_INTERVAL_NS = 5_000_000_000L
    }
}
