package com.offline.musicplayer.core.audio.spatial

import android.content.Context
import android.net.Uri
import android.content.SharedPreferences
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.CopyOnWriteArraySet
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

object SpatialAudioBridge {
    private const val TAG = "SpatialAudioPipeline"
    private const val PREFS_NAME = "spatial_audio_engine_prefs"
    private const val KEY_ENABLED = "spatial_enabled"
    private const val KEY_MODE = "spatial_mode_v26"
    private const val KEY_PRESET = "spatial_preset"
    private const val KEY_INTENSITY = "spatial_intensity"
    private const val KEY_WIDTH = "spatial_width"
    private const val KEY_DEPTH = "spatial_depth"
    private const val KEY_FRONT_REAR = "spatial_front_rear"
    private const val KEY_ROOM_SIZE = "spatial_room_size"
    private const val KEY_EARLY_REFL = "spatial_early_refl"
    private const val KEY_BASS = "spatial_bass"
    private const val KEY_CROSSFEED = "spatial_crossfeed"

    private val listeners = CopyOnWriteArraySet<(SpatialAudioConfig, Int) -> Unit>()
    private val hrirReloadListeners = CopyOnWriteArraySet<() -> Unit>()
    private val _config = MutableStateFlow(SpatialAudioConfig.DEFAULT)
    val config: StateFlow<SpatialAudioConfig> = _config.asStateFlow()

    private val _outputRoute = MutableStateFlow(SpatialOutputRoute.UNKNOWN)
    val outputRoute: StateFlow<SpatialOutputRoute> = _outputRoute.asStateFlow()

    private val _nativeEngineActive = MutableStateFlow(false)
    val nativeEngineActive: StateFlow<Boolean> = _nativeEngineActive.asStateFlow()

    private val _diagnostics = MutableStateFlow(
        SpatialAudioDiagnostics(
            nativeLibraryLoaded = NativeSpatialAudioDsp.isNativeLibraryAvailable(),
            lastErrorOrFallbackReason = NativeSpatialAudioDsp.getLoadErrorReason()
        )
    )
    val diagnostics: StateFlow<SpatialAudioDiagnostics> = _diagnostics.asStateFlow()

    @Volatile
    private var prefs: SharedPreferences? = null

    fun initialize(context: Context) {
        if (prefs != null) return
        synchronized(this) {
            if (prefs != null) return
            val sp = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            prefs = sp
            val restored = loadFromPrefs(sp)
            _config.value = restored
            dispatchToListeners(restored, _outputRoute.value.profileId)
        }
    }

    fun updateConfig(newConfig: SpatialAudioConfig) {
        val clamped = newConfig.clamped()
        _config.value = clamped
        prefs?.let { saveToPrefs(it, clamped) }
        val route = _outputRoute.value
        dispatchToListeners(clamped, route.profileId)
        _diagnostics.update {
            it.copy(
                activeMode = clamped.mode,
                activeRoute = route,
                dspBypassed = !clamped.enabled
            )
        }
        safeLog(
            "Config updated: enabled=${clamped.enabled}, mode=${clamped.mode.displayName}, " +
                "preset=${clamped.preset?.displayName ?: "Custom"}, int=${"%.2f".format(clamped.spatialIntensity)}, " +
                "wid=${"%.2f".format(clamped.stereoWidth)}, dep=${"%.2f".format(clamped.surroundDepth)}, " +
                "fr=${"%.2f".format(clamped.frontRearPosition)}, room=${"%.2f".format(clamped.roomSize)}, " +
                "er=${"%.2f".format(clamped.earlyReflection)}, bass=${"%.2f".format(clamped.bassEnhancement)}, " +
                "cf=${"%.2f".format(clamped.crossfeed)}, route=${route.label}(${route.profileId})"
        )
    }

    fun updateOutputRoute(route: SpatialOutputRoute, detectionSource: String = "System Audio Routing") {
        val routeChanged = _outputRoute.value != route
        _outputRoute.value = route
        if (routeChanged) {
            dispatchToListeners(_config.value, route.profileId)
        }
        _diagnostics.update {
            it.copy(
                activeRoute = route,
                routeDetectionSource = detectionSource
            )
        }
        if (routeChanged) {
            safeLog("Active playback output route -> ${route.label} (profileId=${route.profileId}, source=$detectionSource)")
        }
    }

    fun reportNativeEngineActive(active: Boolean) {
        _nativeEngineActive.value = active
    }

    fun updateDiagnostics(transform: (SpatialAudioDiagnostics) -> SpatialAudioDiagnostics) {
        _diagnostics.update(transform)
    }

    fun registerProcessorListener(listener: (SpatialAudioConfig, Int) -> Unit) {
        listeners.add(listener)
        listener(_config.value, _outputRoute.value.profileId)
    }

    fun unregisterProcessorListener(listener: (SpatialAudioConfig, Int) -> Unit) {
        listeners.remove(listener)
    }

    fun registerHrirReloadListener(listener: () -> Unit) {
        hrirReloadListeners.add(listener)
    }

    fun unregisterHrirReloadListener(listener: () -> Unit) {
        hrirReloadListeners.remove(listener)
    }

    fun notifyHrirPackChanged() {
        hrirReloadListeners.forEach { it() }
    }

    private fun dispatchToListeners(cfg: SpatialAudioConfig, routeProfile: Int) {
        listeners.forEach { it(cfg, routeProfile) }
        _diagnostics.update { it.copy(parameterSyncCount = it.parameterSyncCount + 1L) }
    }

    private fun safeLog(msg: String) {
        runCatching { Log.i(TAG, msg) }
    }

    private fun loadFromPrefs(sp: SharedPreferences): SpatialAudioConfig {
        val def = SpatialAudioConfig.DEFAULT
        return SpatialAudioConfig(
            enabled = sp.getBoolean(KEY_ENABLED, def.enabled),
            mode = SpatialAudioMode.fromStoredName(sp.getString(KEY_MODE, def.mode.name)),
            preset = SpatialAudioPreset.fromStoredName(sp.getString(KEY_PRESET, def.preset?.name)),
            spatialIntensity = sp.getFloat(KEY_INTENSITY, def.spatialIntensity),
            stereoWidth = sp.getFloat(KEY_WIDTH, def.stereoWidth),
            surroundDepth = sp.getFloat(KEY_DEPTH, def.surroundDepth),
            frontRearPosition = sp.getFloat(KEY_FRONT_REAR, def.frontRearPosition),
            roomSize = sp.getFloat(KEY_ROOM_SIZE, def.roomSize),
            earlyReflection = sp.getFloat(KEY_EARLY_REFL, def.earlyReflection),
            bassEnhancement = sp.getFloat(KEY_BASS, def.bassEnhancement),
            crossfeed = sp.getFloat(KEY_CROSSFEED, def.crossfeed)
        ).clamped()
    }

    private fun saveToPrefs(sp: SharedPreferences, cfg: SpatialAudioConfig) {
        sp.edit()
            .putBoolean(KEY_ENABLED, cfg.enabled)
            .putString(KEY_MODE, cfg.mode.name)
            .putString(KEY_PRESET, cfg.preset?.name)
            .putFloat(KEY_INTENSITY, cfg.spatialIntensity)
            .putFloat(KEY_WIDTH, cfg.stereoWidth)
            .putFloat(KEY_DEPTH, cfg.surroundDepth)
            .putFloat(KEY_FRONT_REAR, cfg.frontRearPosition)
            .putFloat(KEY_ROOM_SIZE, cfg.roomSize)
            .putFloat(KEY_EARLY_REFL, cfg.earlyReflection)
            .putFloat(KEY_BASS, cfg.bassEnhancement)
            .putFloat(KEY_CROSSFEED, cfg.crossfeed)
            .apply()
    }
}

/**
 * Reproducible loudness-matched A/B PCM comparison across:
 *   1. Original (DSP Bypass)
 *   2. Wide Stereo
 *   3. 3D Surround
 *   4. Immersive Cinema
 */
object SpatialAudioAbVerifier {

    private fun goertzelBandDb(
        buf: ByteBuffer,
        startFrame: Int,
        count: Int,
        sr: Float,
        freqHz: Float
    ): Float {
        val w = 2.0 * PI * freqHz / sr
        val coeff = 2.0 * cos(w)
        var s0 = 0.0
        var s1 = 0.0
        var s2 = 0.0
        for (i in 0 until count) {
            val base = (startFrame + i) * 8
            val x = 0.5 * (buf.getFloat(base).toDouble() + buf.getFloat(base + 4).toDouble())
            s0 = x + coeff * s1 - s2
            s2 = s1
            s1 = s0
        }
        val power = s1 * s1 + s2 * s2 - coeff * s1 * s2
        val mag = sqrt(max(power, 1e-18)) / (count * 0.5)
        return (20.0 * log10(max(mag, 1e-9))).toFloat()
    }

    fun runComparison(
        routeProfile: Int = KotlinSpatialAudioDsp.ROUTE_WIRED_HEADPHONES,
        sampleRate: Int = 48000
    ): List<SpatialAbModeResult> {
        val totalFrames = 12288
        val analyzeStart = 3072
        val dry = FloatArray(totalFrames * 2)
        val twoPi = 2.0 * PI

        for (i in 0 until totalFrames) {
            val t = i.toDouble() / sampleRate
            val bass = 0.25 * sin(twoPi * 80.0 * t)
            val vocal = 0.20 * sin(twoPi * 1000.0 * t)
            val gtrL = 0.16 * sin(twoPi * 620.0 * t)
            val gtrR = 0.16 * sin(twoPi * 940.0 * t)
            val air = 0.12 * sin(twoPi * 3800.0 * t)
            dry[i * 2] = (bass + vocal + gtrL * 0.85 + gtrR * 0.22 + air * 0.72).toFloat()
            dry[i * 2 + 1] = (bass + vocal + gtrL * 0.22 + gtrR * 0.85 + air * 0.48).toFloat()
        }

        val inBuf = ByteBuffer.allocateDirect(totalFrames * 2 * 4).order(ByteOrder.nativeOrder())
        val outBuf = ByteBuffer.allocateDirect(totalFrames * 2 * 4).order(ByteOrder.nativeOrder())

        val modes = listOf(
            "Original (Bypass)" to SpatialAudioConfig.fromModeDefaults(SpatialAudioMode.WIDE_STEREO, enabled = false),
            "Wide Stereo" to SpatialAudioConfig.fromModeDefaults(SpatialAudioMode.WIDE_STEREO, enabled = true),
            "3D Surround" to SpatialAudioConfig.fromModeDefaults(SpatialAudioMode.SURROUND_3D, enabled = true),
            "Immersive Cinema" to SpatialAudioConfig.fromModeDefaults(SpatialAudioMode.IMMERSIVE_CINEMA, enabled = true),
            "Deep Space" to SpatialAudioConfig.fromModeDefaults(SpatialAudioMode.DEEP_SPACE, enabled = true)
        )

        val dsp = NativeSpatialAudioDsp()
        return try {
            val usedNative = dsp.isUsingNativeEngine
            modes.map { (name, cfg) ->
                dsp.configure(sampleRate)
                dsp.setParameters(cfg, routeProfile)
                dsp.reset()

                inBuf.clear()
                for (s in dry) inBuf.putFloat(s)
                inBuf.flip()
                outBuf.clear()

                val t0 = System.nanoTime()
                dsp.processFloatBuffer(inBuf, outBuf, totalFrames, inputChannels = 2)
                val latencyUs = ((System.nanoTime() - t0) / 1_000L).coerceAtLeast(1L)
                outBuf.flip()

                var sumL2 = 0.0
                var sumR2 = 0.0
                var sumLR = 0.0
                var sumMid2 = 0.0
                var sumSide2 = 0.0
                var sumDryMid2 = 0.0
                var sumDry2 = 0.0
                var peak = 0.0
                val n = totalFrames - analyzeStart

                for (f in analyzeStart until totalFrames) {
                    val l = outBuf.getFloat(f * 8).toDouble()
                    val r = outBuf.getFloat(f * 8 + 4).toDouble()
                    val dl = dry[f * 2].toDouble()
                    val dr = dry[f * 2 + 1].toDouble()
                    peak = max(peak, max(abs(l), abs(r)))
                    sumL2 += l * l
                    sumR2 += r * r
                    sumLR += l * r
                    val m = 0.5 * (l + r)
                    val s = 0.5 * (l - r)
                    val dm = 0.5 * (dl + dr)
                    sumMid2 += m * m
                    sumSide2 += s * s
                    sumDryMid2 += dm * dm
                    sumDry2 += 0.5 * (dl * dl + dr * dr)
                }

                val rmsOut = sqrt(0.5 * (sumL2 + sumR2) / n)
                val rmsDry = sqrt(sumDry2 / n)
                val matchGain = rmsDry / max(rmsOut, 1e-9)

                val lookahead = if (cfg.enabled) KotlinSpatialAudioDsp.TRUE_PEAK_LOOKAHEAD_SAMPLES else 0
                var sumMatchedDiff2 = 0.0
                for (f in analyzeStart until totalFrames) {
                    val df = (f - lookahead).coerceAtLeast(0)
                    val dl = outBuf.getFloat(f * 8).toDouble() * matchGain - dry[df * 2]
                    val dr = outBuf.getFloat(f * 8 + 4).toDouble() * matchGain - dry[df * 2 + 1]
                    sumMatchedDiff2 += 0.5 * (dl * dl + dr * dr)
                }
                val diffMatchedRms = sqrt(sumMatchedDiff2 / n)

                val midRms = sqrt(sumMid2 / n)
                val sideRms = sqrt(sumSide2 / n)
                val dryMidRms = sqrt(sumDryMid2 / n)
                val corr = (sumLR / sqrt(max(sumL2 * sumR2, 1e-18))).toFloat()
                val sideMid = (sideRms / max(midRms, 1e-9)).toFloat()
                val monoPhase = (20.0 * log10(max(midRms, 1e-9) / max(dryMidRms, 1e-9))).toFloat()

                SpatialAbModeResult(
                    modeName = name,
                    rmsDbfs = (20.0 * log10(max(rmsOut, 1e-9))).toFloat(),
                    peakDbfs = (20.0 * log10(max(peak, 1e-9))).toFloat(),
                    midEnergyDbfs = (20.0 * log10(max(midRms, 1e-9))).toFloat(),
                    sideEnergyDbfs = (20.0 * log10(max(sideRms, 1e-9))).toFloat(),
                    sideToMidRatio = sideMid,
                    stereoCorrelation = corr,
                    monoPhaseRetentionDb = monoPhase,
                    lowBand80HzDb = goertzelBandDb(outBuf, analyzeStart, n, sampleRate.toFloat(), 80f),
                    midBand1kHzDb = goertzelBandDb(outBuf, analyzeStart, n, sampleRate.toFloat(), 1000f),
                    highBand38kHzDb = goertzelBandDb(outBuf, analyzeStart, n, sampleRate.toFloat(), 3800f),
                    loudnessMatchedDiffDb = (20.0 * log10(max(diffMatchedRms / max(rmsDry, 1e-9), 1e-9))).toFloat(),
                    processingLatencyUs = latencyUs,
                    framesProcessed = totalFrames,
                    usedNativeBackend = usedNative
                )
            }
        } finally {
            dsp.release()
        }
    }
}

@Singleton
class SpatialAudioEngine @Inject constructor(
    @ApplicationContext private val appContext: Context
) {
    init {
        SpatialAudioBridge.initialize(appContext)
    }

    val config: StateFlow<SpatialAudioConfig> = SpatialAudioBridge.config
    val outputRoute: StateFlow<SpatialOutputRoute> = SpatialAudioBridge.outputRoute
    val nativeEngineActive: StateFlow<Boolean> = SpatialAudioBridge.nativeEngineActive
    val diagnostics: StateFlow<SpatialAudioDiagnostics> = SpatialAudioBridge.diagnostics

    fun setEnabled(enabled: Boolean) {
        SpatialAudioBridge.updateConfig(config.value.copy(enabled = enabled))
    }

    fun selectMode(mode: SpatialAudioMode) {
        SpatialAudioBridge.updateConfig(
            SpatialAudioConfig.fromModeDefaults(mode, enabled = config.value.enabled)
        )
    }

    fun setSpatialIntensity(value: Float) {
        SpatialAudioBridge.updateConfig(config.value.copy(spatialIntensity = value, preset = null))
    }

    fun setStereoWidth(value: Float) {
        SpatialAudioBridge.updateConfig(config.value.copy(stereoWidth = value, preset = null))
    }

    fun setSurroundDepth(value: Float) {
        SpatialAudioBridge.updateConfig(config.value.copy(surroundDepth = value, preset = null))
    }

    fun setFrontRearPosition(value: Float) {
        SpatialAudioBridge.updateConfig(config.value.copy(frontRearPosition = value, preset = null))
    }

    fun setRoomSize(value: Float) {
        SpatialAudioBridge.updateConfig(config.value.copy(roomSize = value, preset = null))
    }

    fun setEarlyReflection(value: Float) {
        SpatialAudioBridge.updateConfig(config.value.copy(earlyReflection = value, preset = null))
    }

    fun setBassEnhancement(value: Float) {
        SpatialAudioBridge.updateConfig(config.value.copy(bassEnhancement = value, preset = null))
    }

    fun setCrossfeed(value: Float) {
        SpatialAudioBridge.updateConfig(config.value.copy(crossfeed = value, preset = null))
    }

    fun applyPreset(preset: SpatialAudioPreset) {
        SpatialAudioBridge.updateConfig(
            SpatialAudioConfig.fromPreset(preset, enabled = config.value.enabled)
        )
    }

    fun resetToDefault() {
        SpatialAudioBridge.updateConfig(
            SpatialAudioConfig.fromModeDefaults(config.value.mode, enabled = config.value.enabled)
        )
    }

    fun importMeasuredHrirPack(uri: Uri): HrirLoadAttempt {
        val result = MeasuredHrirLoader.importOmphFromUri(appContext, uri)
        if (result.dataset != null) {
            // Immediately hot-swap the active UPOLS FFT binaural bank in the running SpatialAudioProcessor!
            SpatialAudioBridge.notifyHrirPackChanged()
        } else {
            SpatialAudioBridge.updateDiagnostics { prev ->
                prev.copy(
                    hrirDatasetStatus = result.status,
                    hrirDatasetDetail = result.detail
                )
            }
        }
        return result
    }

    fun clearImportedHrirPacks(): Int {
        val removed = MeasuredHrirLoader.clearImportedHrirPacks(appContext)
        SpatialAudioBridge.notifyHrirPackChanged()
        return removed
    }

    fun hasUserImportedHrirPacks(): Boolean = MeasuredHrirLoader.hasUserImportedPacks(appContext)

    fun runAbSelfTest(): List<SpatialAbModeResult> {
        val sr = diagnostics.value.activeSampleRateHz.takeIf { it == 44100 || it == 48000 } ?: 48000
        return SpatialAudioAbVerifier.runComparison(outputRoute.value.profileId, sr)
    }
}
