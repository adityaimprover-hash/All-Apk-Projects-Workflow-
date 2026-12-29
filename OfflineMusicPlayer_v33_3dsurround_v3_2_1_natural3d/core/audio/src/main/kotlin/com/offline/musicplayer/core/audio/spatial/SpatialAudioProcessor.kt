package com.offline.musicplayer.core.audio.spatial

import android.content.Context
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import com.offline.musicplayer.core.audio.effects.SoundEffectsBridge
import com.offline.musicplayer.core.audio.engine.FloatOutputNegotiator
import com.offline.musicplayer.core.audio.engine.FloatOutputState
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.sqrt

/**
 * V3.1 Float32-native Media3 [AudioProcessor] hosting the Spatial Audio DSP Engine.
 */
@OptIn(UnstableApi::class)
class SpatialAudioProcessor(
    private val dsp: NativeSpatialAudioDsp = NativeSpatialAudioDsp(),
    private val connectToGlobalBridge: Boolean = true,
    private val appContext: Context? = null,
    private val alwaysOutputFloatToDownstream: Boolean = false
) : BaseAudioProcessor() {

    private var activeInputChannels: Int = 2
    private var activeInputEncoding: Int = C.ENCODING_PCM_16BIT
    private var activeOutputEncoding: Int = C.ENCODING_PCM_16BIT
    private var activeSampleRate: Int = 48000
    private var standaloneFloatState: FloatOutputState = FloatOutputState.AWAITING_STREAM
    private var standaloneFallbackReason: String? = null
    private var bridgeConnected: Boolean = false
    private val sadieLoadState = AtomicInteger(SADIE_STATE_UNLOADED)
    private val sadieLoadLock = Any()
    @Volatile private var lastHrirLoadStatus: String = "Not Loaded"
    @Volatile private var lastHrirValidationStatus: String = "Pending"
    @Volatile private var lastHrirFallbackReason: String? = null
    @Volatile private var lastKnownConfig: SpatialAudioConfig = SpatialAudioConfig.DEFAULT

    private var totalFramesProcessed: Long = 0L
    private var pcmConversionCount: Long = 0L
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
                    internalDspPrecisionLabel = LABEL_INTERNAL_FLOAT32,
                    lastErrorOrFallbackReason = dsp.lastErrorOrFallbackReason
                )
            }
            SpatialAudioBridge.registerProcessorListener(configListener)
            bridgeConnected = true
            safeLog("Processor initialized: nativeLibLoaded=${dsp.isNativeLibraryLoaded}, nativeHandleReady=${dsp.isUsingNativeEngine}, fallback=${dsp.lastErrorOrFallbackReason}")
        }
        if (appContext != null) {
            Thread({ ensureBundledSadieLoaded(appContext) }, "sadie-hrir-loader").apply {
                isDaemon = true
                start()
            }
        }
    }

    private fun ensureBundledSadieLoaded(context: Context, nonBlockingIfLoading: Boolean = false): SadieD1LoadAttempt? {
        val currentState = sadieLoadState.get()
        if (currentState == SADIE_STATE_LOADING && nonBlockingIfLoading) {
            return null
        }
        if (currentState == SADIE_STATE_LOADED && dsp.isSadieMeasuredActive) {
            return SadieBinaryHrirLoader.loadBundledOnce(context)
        }
        if (sadieLoadState.compareAndSet(SADIE_STATE_UNLOADED, SADIE_STATE_LOADING)) {
            return loadSadieUnderLock(context)
        }
        if (nonBlockingIfLoading && sadieLoadState.get() == SADIE_STATE_LOADING) {
            return null
        }
        return synchronized(sadieLoadLock) {
            val attempt = SadieBinaryHrirLoader.loadBundledOnce(context)
            if (attempt.loaded && attempt.dataset != null && !dsp.isSadieMeasuredActive) {
                applySadieAttemptLocked(attempt)
            }
            attempt
        }
    }

    private fun loadSadieUnderLock(context: Context): SadieD1LoadAttempt {
        val attempt = SadieBinaryHrirLoader.loadBundledOnce(context)
        synchronized(sadieLoadLock) {
            applySadieAttemptLocked(attempt)
        }
        return attempt
    }

    private fun applySadieAttemptLocked(attempt: SadieD1LoadAttempt) {
        lastHrirLoadStatus = attempt.loadStatusLabel
        lastHrirValidationStatus = attempt.validationStatusLabel
        if (attempt.loaded && attempt.dataset != null) {
            val ok = dsp.loadSadieDataset(attempt.dataset)
            if (ok && dsp.isSadieMeasuredActive) {
                lastHrirFallbackReason = null
                sadieLoadState.set(SADIE_STATE_LOADED)
            } else {
                lastHrirLoadStatus = "Native Load Failed"
                lastHrirValidationStatus = "Rejected by native DSP validator"
                lastHrirFallbackReason = "Native SADIE II D1 loader rejected binary"
                sadieLoadState.set(SADIE_STATE_FAILED)
            }
        } else {
            dsp.loadSadieDataset(null)
            lastHrirFallbackReason = attempt.fallbackReason ?: "Bundled SADIE II D1 unavailable"
            sadieLoadState.set(SADIE_STATE_FAILED)
        }
        if (connectToGlobalBridge) {
            publishHrirDiagnosticsToBridge()
        }
    }

    private fun publishHrirDiagnosticsToBridge() {
        val measuredActive = dsp.hasMeasuredHrir && dsp.isSadieMeasuredActive
        val fallbackActive = !measuredActive
        SpatialAudioBridge.updateDiagnostics { prev ->
            prev.copy(
                hasMeasuredHrir = measuredActive,
                hrirDatasetStatus = if (measuredActive) HrirDatasetStatus.LOADED else HrirDatasetStatus.NOT_BUNDLED,
                hrirDatasetDetail = if (measuredActive) {
                    "SADIE II D1 (KU100) • ${dsp.measuredHrirDirectionCount} dirs × ${dsp.measuredHrirReceiverCount} rx × ${dsp.measuredHrirTapCount} taps @ ${dsp.measuredHrirSampleRateHz} Hz"
                } else {
                    lastHrirFallbackReason ?: "Approximate Parametric HRTF fallback active"
                },
                hrirDatasetName = if (measuredActive) "SADIE II D1 (KU100)" else "None (Parametric Fallback)",
                hrirDatasetType = if (measuredActive) "Measured" else "Parametric Fallback",
                hrirLoadStatus = lastHrirLoadStatus,
                hrirValidationStatus = lastHrirValidationStatus,
                hrirDirectionCount = dsp.measuredHrirDirectionCount,
                hrirTapCount = dsp.measuredHrirTapCount,
                hrirSampleRateHz = dsp.measuredHrirSampleRateHz,
                hrirReceiverCount = dsp.measuredHrirReceiverCount,
                hrirHasElevation = dsp.hasElevationHrir,
                hrirInterpolationMethod = if (measuredActive) {
                    "3D Spherical k-NN (k=3) + Catmull-Rom ITD-Aligned"
                } else {
                    "Approximate Parametric HRTF"
                },
                hrirMemoryUsageBytes = dsp.measuredHrirMemoryBytes,
                hrirMeasuredConvolvedBlocks = dsp.measuredHrirConvolvedBlocks,
                hrirFallbackActive = fallbackActive,
                hrirFallbackReason = if (fallbackActive) lastHrirFallbackReason else null
            )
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
            SpatialAudioBridge.updateDiagnostics {
                it.copy(
                    hasMeasuredHrir = loaded,
                    hrirDirectionCount = dsp.measuredHrirDirectionCount,
                    hrirHasElevation = dsp.hasElevationHrir
                )
            }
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
        if (inputAudioFormat.sampleRate <= 0) {
            throw AudioProcessor.UnhandledAudioFormatException(inputAudioFormat)
        }

        activeInputChannels = channels
        activeInputEncoding = encoding
        activeSampleRate = inputAudioFormat.sampleRate.coerceIn(8000, 384000)
        dsp.configure(activeSampleRate)

        if (alwaysOutputFloatToDownstream) {
            // Chained mode: SpatialAudioProcessor ALWAYS outputs Float32 to downstream SoundEffectsProcessor.
            // Final AudioTrack capability probing & confirmation are owned strictly by SoundEffectsProcessor + AnalyticsListener.
            activeOutputEncoding = C.ENCODING_PCM_FLOAT
            standaloneFloatState = FloatOutputState.AWAITING_STREAM
            standaloneFallbackReason = null
        } else {
            // Standalone mode (no downstream SoundEffectsProcessor): probe AudioTrack capability for our own output.
            val probe = FloatOutputNegotiator.probeFloatOutput(activeSampleRate)
            activeOutputEncoding = if (probe.floatSupported) C.ENCODING_PCM_FLOAT else C.ENCODING_PCM_16BIT
            standaloneFloatState = probe.state
            standaloneFallbackReason = probe.fallbackReason
        }

        var hrirStatus = HrirDatasetStatus.NOT_BUNDLED
        var hrirDetail = "Approximate Parametric HRTF fallback active"
        if (appContext != null) {
            val sadieAttempt = ensureBundledSadieLoaded(appContext, nonBlockingIfLoading = true)
            if (sadieAttempt == null) {
                hrirStatus = HrirDatasetStatus.NOT_BUNDLED
                hrirDetail = "Loading bundled SADIE II D1 in background (Parametric HRTF active until ready)"
            } else if (sadieAttempt.loaded && dsp.isSadieMeasuredActive) {
                hrirStatus = HrirDatasetStatus.LOADED
                hrirDetail = "SADIE II D1 (KU100) • ${dsp.measuredHrirDirectionCount} dirs × ${dsp.measuredHrirReceiverCount} rx × ${dsp.measuredHrirTapCount} taps @ ${dsp.measuredHrirSampleRateHz} Hz"
            } else {
                val extAttempt = MeasuredHrirLoader.loadLicensedAssetForSampleRate(appContext, activeSampleRate)
                hrirStatus = extAttempt.status
                hrirDetail = extAttempt.detail
                val ds = extAttempt.dataset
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
                }
            }
        } else if (dsp.hasMeasuredHrir) {
            hrirStatus = HrirDatasetStatus.LOADED
            hrirDetail = if (dsp.isSadieMeasuredActive) {
                "SADIE II D1 (KU100) loaded programmatically (${dsp.measuredHrirDirectionCount} dirs)"
            } else {
                "Measured HRIR taps loaded programmatically"
            }
        }

        val inLabel = encodingLabel(activeInputEncoding)
        val actualSpatialOutLabel = encodingLabel(activeOutputEncoding)
        if (connectToGlobalBridge) {
            SpatialAudioBridge.updateDiagnostics { prev ->
                if (alwaysOutputFloatToDownstream) {
                    prev.copy(
                        nativeLibraryLoaded = dsp.isNativeLibraryLoaded,
                        nativeHandleReady = dsp.isUsingNativeEngine,
                        processorInitialized = true,
                        processorConfigured = true,
                        activeSampleRateHz = activeSampleRate,
                        inputChannelCount = activeInputChannels,
                        activeEncodingLabel = actualSpatialOutLabel,
                        inputEncodingLabel = inLabel,
                        internalDspPrecisionLabel = LABEL_INTERNAL_FLOAT32,
                        outputEncodingLabel = actualSpatialOutLabel,
                        spatialInputEncodingLabel = inLabel,
                        spatialOutputEncodingLabel = actualSpatialOutLabel,
                        pcmConversionCount = pcmConversionCount,
                        usingNativeDsp = dsp.isUsingNativeEngine,
                        hasMeasuredHrir = dsp.hasMeasuredHrir,
                        hrirDatasetStatus = hrirStatus,
                        hrirDatasetDetail = hrirDetail,
                        hrirDirectionCount = dsp.measuredHrirDirectionCount,
                        hrirHasElevation = dsp.hasElevationHrir,
                        lastErrorOrFallbackReason = dsp.lastErrorOrFallbackReason
                    )
                } else {
                    prev.copy(
                        nativeLibraryLoaded = dsp.isNativeLibraryLoaded,
                        nativeHandleReady = dsp.isUsingNativeEngine,
                        processorInitialized = true,
                        processorConfigured = true,
                        activeSampleRateHz = activeSampleRate,
                        inputChannelCount = activeInputChannels,
                        activeEncodingLabel = actualSpatialOutLabel,
                        inputEncodingLabel = inLabel,
                        internalDspPrecisionLabel = LABEL_INTERNAL_FLOAT32,
                        outputEncodingLabel = actualSpatialOutLabel,
                        spatialInputEncodingLabel = inLabel,
                        spatialOutputEncodingLabel = actualSpatialOutLabel,
                        audioTrackEncodingLabel = "Unconfirmed (Awaiting AudioTrack)",
                        floatOutputState = standaloneFloatState,
                        floatOutputNegotiated = false,
                        pcm16FallbackActive = activeOutputEncoding != C.ENCODING_PCM_FLOAT,
                        floatOutputStatusLabel = standaloneFloatState.code,
                        floatFallbackReason = standaloneFallbackReason,
                        pcmConversionCount = pcmConversionCount,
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
            if (alwaysOutputFloatToDownstream) {
                SoundEffectsBridge.updateDiagnostics { prev ->
                    prev.copy(
                        spatialInputEncodingLabel = inLabel,
                        spatialOutputEncodingLabel = actualSpatialOutLabel
                    )
                }
            }
        }
        if (connectToGlobalBridge && appContext != null) publishHrirDiagnosticsToBridge()
        safeLog("onConfigure: sr=${activeSampleRate}Hz, inCh=$activeInputChannels -> outCh=2, spatialIn=$inLabel, spatialOut=$actualSpatialOutLabel, downstreamFloat=$alwaysOutputFloatToDownstream")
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
            (totalFramesProcessed == 0L || nowNs - lastTelemetryPublishNs >= TELEMETRY_INTERVAL_NS)

        val inStartPos = inputBuffer.position()
        if (shouldSampleMeters) {
            measureBufferLevels(inputBuffer, inStartPos, frameCount, activeInputChannels, inIsFloat, inMeterScratch)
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
            lastTelemetryPublishNs = nowNs
            measureBufferLevels(outBuffer, 0, frameCount, 2, outIsFloat, outMeterScratch)
            val inLabel = encodingLabel(activeInputEncoding)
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
                    hrirTapCount = dsp.measuredHrirTapCount,
                    hrirSampleRateHz = dsp.measuredHrirSampleRateHz,
                    hrirReceiverCount = dsp.measuredHrirReceiverCount,
                    hrirMemoryUsageBytes = dsp.measuredHrirMemoryBytes,
                    hrirMeasuredConvolvedBlocks = dsp.measuredHrirConvolvedBlocks,
                    hrirFallbackActive = !dsp.hasMeasuredHrir,
                    totalFramesProcessed = totalFramesProcessed,
                    activeSampleRateHz = activeSampleRate,
                    inputChannelCount = activeInputChannels,
                    inputEncodingLabel = inLabel,
                    outputEncodingLabel = encodingLabel(activeOutputEncoding),
                    spatialInputEncodingLabel = inLabel,
                    spatialOutputEncodingLabel = encodingLabel(activeOutputEncoding),
                    internalDspPrecisionLabel = LABEL_INTERNAL_FLOAT32,
                    pcmConversionCount = pcmConversionCount,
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

    private fun encodingLabel(encoding: Int): String =
        if (encoding == C.ENCODING_PCM_FLOAT) LABEL_PCM_FLOAT else LABEL_PCM_16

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
        private const val LABEL_PCM_FLOAT = "PCM Float32"
        private const val LABEL_PCM_16 = "PCM 16-bit Signed"
        private const val LABEL_INTERNAL_FLOAT32 = "Float32"
        private const val SADIE_STATE_UNLOADED = 0
        private const val SADIE_STATE_LOADING = 1
        private const val SADIE_STATE_LOADED = 2
        private const val SADIE_STATE_FAILED = 3
    }
}
