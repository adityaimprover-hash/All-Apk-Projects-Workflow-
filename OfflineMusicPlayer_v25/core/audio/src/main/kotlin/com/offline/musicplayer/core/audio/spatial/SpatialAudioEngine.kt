package com.offline.musicplayer.core.audio.spatial

import android.content.Context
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
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Lock-free in-process bridge connecting [SpatialAudioEngine] (UI/ViewModel + persistence)
 * directly to active [SpatialAudioProcessor] instances inside ExoPlayer's audio pipeline,
 * and surfacing verified live PCM runtime diagnostics back to the UI.
 */
object SpatialAudioBridge {
    private const val TAG = "SpatialAudioPipeline"
    private const val PREFS_NAME = "spatial_audio_engine_prefs"
    private const val KEY_ENABLED = "spatial_enabled"
    private const val KEY_PRESET = "spatial_preset"
    private const val KEY_INTENSITY = "spatial_intensity"
    private const val KEY_WIDTH = "spatial_width"
    private const val KEY_DEPTH = "spatial_depth"
    private const val KEY_BASS = "spatial_bass"
    private const val KEY_CROSSFEED = "spatial_crossfeed"
    private const val KEY_AZIMUTH = "spatial_azimuth"

    private val listeners = CopyOnWriteArraySet<(SpatialAudioConfig, Int) -> Unit>()
    private val _config = MutableStateFlow(SpatialAudioConfig.DEFAULT)
    val config: StateFlow<SpatialAudioConfig> = _config.asStateFlow()

    private val _outputRoute = MutableStateFlow(SpatialOutputRoute.UNKNOWN)
    val outputRoute: StateFlow<SpatialOutputRoute> = _outputRoute.asStateFlow()

    private val _nativeEngineActive = MutableStateFlow(false)
    val nativeEngineActive: StateFlow<Boolean> = _nativeEngineActive.asStateFlow()

    private val _diagnostics = MutableStateFlow(
        SpatialAudioDiagnostics(nativeLibraryLoaded = NativeSpatialAudioDsp.isNativeLibraryAvailable())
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
        val routeProfile = _outputRoute.value.profileId
        dispatchToListeners(clamped, routeProfile)
        safeLog(
            "Config updated: enabled=${clamped.enabled}, preset=${clamped.preset?.displayName ?: "Custom"}, " +
                "intensity=${"%.2f".format(clamped.spatialIntensity)}, width=${"%.2f".format(clamped.stereoWidth)}, " +
                "depth=${"%.2f".format(clamped.surroundDepth)}, bass=${"%.2f".format(clamped.bassEnhancement)}, " +
                "crossfeed=${"%.2f".format(clamped.crossfeed)}, azimuth=${"%.1f".format(clamped.azimuthDegrees)}, " +
                "routeProfile=$routeProfile, listeners=${listeners.size}"
        )
    }

    fun updateOutputRoute(route: SpatialOutputRoute) {
        if (_outputRoute.value == route) return
        _outputRoute.value = route
        dispatchToListeners(_config.value, route.profileId)
        safeLog("Output route changed -> ${route.label} (profileId=${route.profileId})")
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
            preset = SpatialAudioPreset.fromStoredName(sp.getString(KEY_PRESET, def.preset?.name)),
            spatialIntensity = sp.getFloat(KEY_INTENSITY, def.spatialIntensity),
            stereoWidth = sp.getFloat(KEY_WIDTH, def.stereoWidth),
            surroundDepth = sp.getFloat(KEY_DEPTH, def.surroundDepth),
            bassEnhancement = sp.getFloat(KEY_BASS, def.bassEnhancement),
            crossfeed = sp.getFloat(KEY_CROSSFEED, def.crossfeed),
            azimuthDegrees = sp.getFloat(KEY_AZIMUTH, def.azimuthDegrees)
        ).clamped()
    }

    private fun saveToPrefs(sp: SharedPreferences, cfg: SpatialAudioConfig) {
        sp.edit()
            .putBoolean(KEY_ENABLED, cfg.enabled)
            .putString(KEY_PRESET, cfg.preset?.name)
            .putFloat(KEY_INTENSITY, cfg.spatialIntensity)
            .putFloat(KEY_WIDTH, cfg.stereoWidth)
            .putFloat(KEY_DEPTH, cfg.surroundDepth)
            .putFloat(KEY_BASS, cfg.bassEnhancement)
            .putFloat(KEY_CROSSFEED, cfg.crossfeed)
            .putFloat(KEY_AZIMUTH, cfg.azimuthDegrees)
            .apply()
    }
}

/**
 * Reproducible PCM A/B verifier that passes an identical stereo musical test signal through
 * [NativeSpatialAudioDsp] across Disabled + all 5 presets and measures actual PCM differences.
 */
object SpatialAudioAbVerifier {

    fun runComparison(routeProfile: Int = KotlinSpatialAudioDsp.ROUTE_HEADPHONES): List<SpatialAbModeResult> {
        val sampleRate = 48000
        val totalFrames = 8192
        val analyzeStart = 2048
        val dry = FloatArray(totalFrames * 2)
        val twoPi = 2.0 * PI

        for (i in 0 until totalFrames) {
            val t = i.toDouble() / sampleRate
            val bass = 0.28 * sin(twoPi * 80.0 * t)
            val vocal = 0.22 * sin(twoPi * 440.0 * t)
            val gtrL = 0.18 * sin(twoPi * 660.0 * t)
            val gtrR = 0.18 * sin(twoPi * 990.0 * t)
            val air = 0.12 * sin(twoPi * 3800.0 * t)
            dry[i * 2] = (bass + vocal + gtrL * 0.85 + gtrR * 0.25 + air * 0.70).toFloat()
            dry[i * 2 + 1] = (bass + vocal + gtrL * 0.25 + gtrR * 0.85 + air * 0.50).toFloat()
        }

        val inBuf = ByteBuffer.allocateDirect(totalFrames * 2 * 4).order(ByteOrder.nativeOrder())
        val outBuf = ByteBuffer.allocateDirect(totalFrames * 2 * 4).order(ByteOrder.nativeOrder())

        val modes = listOf(
            "Disabled (Bypass)" to SpatialAudioConfig.fromPreset(SpatialAudioPreset.NATURAL, enabled = false),
            "Natural" to SpatialAudioConfig.fromPreset(SpatialAudioPreset.NATURAL, enabled = true),
            "Wide Stereo" to SpatialAudioConfig.fromPreset(SpatialAudioPreset.WIDE_STEREO, enabled = true),
            "Immersive" to SpatialAudioConfig.fromPreset(SpatialAudioPreset.IMMERSIVE, enabled = true),
            "Cinema" to SpatialAudioConfig.fromPreset(SpatialAudioPreset.CINEMA, enabled = true),
            "Deep Space" to SpatialAudioConfig.fromPreset(SpatialAudioPreset.DEEP_SPACE, enabled = true)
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

                dsp.processFloatBuffer(inBuf, outBuf, totalFrames, inputChannels = 2)
                outBuf.flip()

                var sumL2 = 0.0
                var sumR2 = 0.0
                var sumLR = 0.0
                var sumMid2 = 0.0
                var sumSide2 = 0.0
                var sumDiff2 = 0.0
                var peak = 0.0
                val n = totalFrames - analyzeStart

                for (f in analyzeStart until totalFrames) {
                    val l = outBuf.getFloat(f * 8).toDouble()
                    val r = outBuf.getFloat(f * 8 + 4).toDouble()
                    peak = max(peak, max(abs(l), abs(r)))
                    sumL2 += l * l
                    sumR2 += r * r
                    sumLR += l * r
                    val m = 0.5 * (l + r)
                    val s = 0.5 * (l - r)
                    sumMid2 += m * m
                    sumSide2 += s * s
                    val dl = l - dry[f * 2]
                    val dr = r - dry[f * 2 + 1]
                    sumDiff2 += 0.5 * (dl * dl + dr * dr)
                }

                val rmsLin = sqrt(0.5 * (sumL2 + sumR2) / n)
                val diffLin = sqrt(sumDiff2 / n)
                val corr = (sumLR / sqrt(max(sumL2 * sumR2, 1e-18))).toFloat()
                val sideMid = sqrt(sumSide2 / max(sumMid2, 1e-18)).toFloat()

                SpatialAbModeResult(
                    modeName = name,
                    rmsDbfs = (20.0 * log10(max(rmsLin, 1e-9))).toFloat(),
                    peakDbfs = (20.0 * log10(max(peak, 1e-9))).toFloat(),
                    stereoCorrelation = corr,
                    sideToMidRatio = sideMid,
                    diffFromDryDbfs = (20.0 * log10(max(diffLin, 1e-9))).toFloat(),
                    usedNativeBackend = usedNative
                )
            }
        } finally {
            dsp.release()
        }
    }
}

/**
 * Injectable controller for UI screens and tests to control the real-time Spatial Audio DSP engine.
 */
@Singleton
class SpatialAudioEngine @Inject constructor(
    @ApplicationContext context: Context
) {
    init {
        SpatialAudioBridge.initialize(context)
    }

    val config: StateFlow<SpatialAudioConfig> = SpatialAudioBridge.config
    val outputRoute: StateFlow<SpatialOutputRoute> = SpatialAudioBridge.outputRoute
    val nativeEngineActive: StateFlow<Boolean> = SpatialAudioBridge.nativeEngineActive
    val diagnostics: StateFlow<SpatialAudioDiagnostics> = SpatialAudioBridge.diagnostics

    fun setEnabled(enabled: Boolean) {
        SpatialAudioBridge.updateConfig(config.value.copy(enabled = enabled))
    }

    fun setSpatialIntensity(value: Float) {
        SpatialAudioBridge.updateConfig(
            config.value.copy(spatialIntensity = value, preset = null)
        )
    }

    fun setStereoWidth(value: Float) {
        SpatialAudioBridge.updateConfig(
            config.value.copy(stereoWidth = value, preset = null)
        )
    }

    fun setSurroundDepth(value: Float) {
        SpatialAudioBridge.updateConfig(
            config.value.copy(surroundDepth = value, preset = null)
        )
    }

    fun setBassEnhancement(value: Float) {
        SpatialAudioBridge.updateConfig(
            config.value.copy(bassEnhancement = value, preset = null)
        )
    }

    fun setCrossfeed(value: Float) {
        SpatialAudioBridge.updateConfig(
            config.value.copy(crossfeed = value, preset = null)
        )
    }

    fun setAzimuthDegrees(degrees: Float) {
        SpatialAudioBridge.updateConfig(
            config.value.copy(azimuthDegrees = degrees, preset = null)
        )
    }

    fun applyPreset(preset: SpatialAudioPreset) {
        SpatialAudioBridge.updateConfig(
            SpatialAudioConfig.fromPreset(preset, enabled = config.value.enabled)
        )
    }

    fun resetToDefault() {
        SpatialAudioBridge.updateConfig(
            SpatialAudioConfig.fromPreset(SpatialAudioPreset.NATURAL, enabled = config.value.enabled)
        )
    }

    fun runAbSelfTest(): List<SpatialAbModeResult> {
        return SpatialAudioAbVerifier.runComparison(outputRoute.value.profileId)
    }
}
