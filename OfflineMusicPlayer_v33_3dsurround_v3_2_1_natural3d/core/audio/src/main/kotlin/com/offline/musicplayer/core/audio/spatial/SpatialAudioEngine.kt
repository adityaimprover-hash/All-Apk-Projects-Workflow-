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
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

object SpatialAudioBridge {
    private const val TAG = "SpatialAudioPipeline"
    private const val PREFS_NAME = "spatial_audio_engine_prefs"
    private const val KEY_ENABLED = "spatial_enabled"
    private const val KEY_MODE = "spatial_mode_v31"
    private const val KEY_LEGACY_MODE_V26 = "spatial_mode_v26"
    private const val KEY_INTENSITY = "spatial_intensity"
    private const val KEY_BASS = "spatial_bass"

    private val listeners = CopyOnWriteArraySet<(SpatialAudioConfig, Int) -> Unit>()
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

    fun reloadFromStorage(context: Context): SpatialAudioConfig {
        val sp = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs = sp
        val restored = loadFromPrefs(sp)
        _config.value = restored
        dispatchToListeners(restored, _outputRoute.value.profileId)
        _diagnostics.update {
            it.copy(activeMode = restored.mode, dspBypassed = !restored.enabled)
        }
        return restored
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
                "intensity=${"%.2f".format(clamped.spatialIntensity)}, " +
                "bass=${"%.2f".format(clamped.bassEnhancement)}, " +
                "route=${route.label}(${route.profileId})"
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

    private fun dispatchToListeners(cfg: SpatialAudioConfig, routeProfile: Int) {
        listeners.forEach { it(cfg, routeProfile) }
        _diagnostics.update { it.copy(parameterSyncCount = it.parameterSyncCount + 1L) }
    }

    private fun safeLog(msg: String) {
        runCatching { Log.i(TAG, msg) }
    }

    private fun loadFromPrefs(sp: SharedPreferences): SpatialAudioConfig {
        val def = SpatialAudioConfig.DEFAULT
        val rawStored = sp.getString(KEY_MODE, null) ?: sp.getString(KEY_LEGACY_MODE_V26, def.mode.name)
        val resolvedMode = SpatialAudioMode.fromStoredName(rawStored)
        if (rawStored != null && rawStored != resolvedMode.name) {
            sp.edit().putString(KEY_MODE, resolvedMode.name).remove(KEY_LEGACY_MODE_V26).apply()
        }
        return SpatialAudioConfig(
            enabled = sp.getBoolean(KEY_ENABLED, def.enabled),
            mode = resolvedMode,
            spatialIntensity = sp.getFloat(KEY_INTENSITY, def.spatialIntensity),
            bassEnhancement = sp.getFloat(KEY_BASS, def.bassEnhancement)
        ).clamped()
    }

    private fun saveToPrefs(sp: SharedPreferences, cfg: SpatialAudioConfig) {
        sp.edit()
            .putBoolean(KEY_ENABLED, cfg.enabled)
            .putString(KEY_MODE, cfg.mode.name)
            .putFloat(KEY_INTENSITY, cfg.spatialIntensity)
            .putFloat(KEY_BASS, cfg.bassEnhancement)
            .apply()
    }
}

object SpatialAudioAbVerifier {

    private fun goertzelBandDb(
        buf: ByteBuffer,
        startFrame: Int,
        count: Int,
        sr: Float,
        freqHz: Float,
        channelMode: Int = 0 // 0=mid, 1=L, 2=R
    ): Float {
        val w = 2.0 * PI * freqHz / sr
        val coeff = 2.0 * cos(w)
        var s0 = 0.0
        var s1 = 0.0
        var s2 = 0.0
        for (i in 0 until count) {
            val base = (startFrame + i) * 8
            val l = buf.getFloat(base).toDouble()
            val r = buf.getFloat(base + 4).toDouble()
            val x = when (channelMode) {
                1 -> l
                2 -> r
                else -> 0.5 * (l + r)
            }
            s0 = x + coeff * s1 - s2
            s2 = s1
            s1 = s0
        }
        val power = s1 * s1 + s2 * s2 - coeff * s1 * s2
        val mag = sqrt(max(power, 1e-18)) / (count * 0.5)
        return (20.0 * log10(max(mag, 1e-9))).toFloat()
    }

    /**
     * Measures genuine binaural cues (contralateral ITD in ms and frequency-dependent ILD at 250 Hz vs 3.5 kHz)
     * on a unilateral left-channel stimulus so A/B tests distinguish real binaural localization from stereo widening.
     */
    private fun measureBinauralLeftSourceCues(
        dsp: NativeSpatialAudioDsp,
        cfg: SpatialAudioConfig,
        routeProfile: Int,
        sampleRate: Int,
        inBuf: ByteBuffer,
        outBuf: ByteBuffer
    ): Triple<Float, Float, Float> {
        if (!cfg.enabled) return Triple(0f, 0f, 0f)
        val probeFrames = 4096
        dsp.configure(sampleRate); dsp.setParameters(cfg, routeProfile); dsp.reset()

        // 1. Contralateral ITD on 700 Hz Hanning burst in Left channel only
        inBuf.clear()
        for (i in 0 until probeFrames) {
            val l = if (i in 512 until 640) {
                val env = sin(PI * (i - 512) / 128.0)
                (0.65 * env * sin(2.0 * PI * 700.0 * (i - 512) / sampleRate)).toFloat()
            } else 0f
            inBuf.putFloat(l); inBuf.putFloat(0f)
        }
        inBuf.flip(); outBuf.clear()
        dsp.processFloatBuffer(inBuf, outBuf, probeFrames, 2)
        outBuf.flip()
        var bestLag = 0; var bestCorr = -1e18
        for (lag in 0..48) {
            var acc = 0.0
            for (i in 500 until 850) acc += outBuf.getFloat(i * 8).toDouble() * outBuf.getFloat((i + lag) * 8 + 4).toDouble()
            if (acc > bestCorr) { bestCorr = acc; bestLag = lag }
        }
        val itdMs = (bestLag * 1000.0 / sampleRate).toFloat()

        // 2. Frequency-dependent ILD (250 Hz vs 3.5 kHz) on Left-channel dual-tone
        dsp.reset()
        inBuf.clear()
        for (i in 0 until probeFrames) {
            val t = i.toDouble() / sampleRate
            val l = (0.30 * sin(2.0 * PI * 250.0 * t) + 0.30 * sin(2.0 * PI * 3500.0 * t)).toFloat()
            inBuf.putFloat(l); inBuf.putFloat(0f)
        }
        inBuf.flip(); outBuf.clear()
        dsp.processFloatBuffer(inBuf, outBuf, probeFrames, 2)
        outBuf.flip()
        val n = probeFrames - 1024
        val ildLow = goertzelBandDb(outBuf, 1024, n, sampleRate.toFloat(), 250f, 1) -
            goertzelBandDb(outBuf, 1024, n, sampleRate.toFloat(), 250f, 2)
        val ildHigh = goertzelBandDb(outBuf, 1024, n, sampleRate.toFloat(), 3500f, 1) -
            goertzelBandDb(outBuf, 1024, n, sampleRate.toFloat(), 3500f, 2)
        return Triple(ildLow, ildHigh, itdMs)
    }

    fun runComparison(
        routeProfile: Int = KotlinSpatialAudioDsp.ROUTE_WIRED_HEADPHONES,
        sampleRate: Int = 48000,
        spatialIntensity: Float = 0.75f,
        bassEnhancement: Float = 0.30f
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

        val modes = buildList {
            add("Original (Bypass)" to SpatialAudioConfig(enabled = false, mode = SpatialAudioMode.WIDE_STEREO, spatialIntensity = spatialIntensity, bassEnhancement = bassEnhancement))
            SpatialAudioMode.entries.forEach { mode ->
                add(mode.displayName to SpatialAudioConfig(enabled = true, mode = mode, spatialIntensity = spatialIntensity, bassEnhancement = bassEnhancement))
            }
        }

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

                var sumMatchedDiff2 = 0.0
                for (f in analyzeStart until totalFrames) {
                    val dl = outBuf.getFloat(f * 8).toDouble() * matchGain - dry[f * 2]
                    val dr = outBuf.getFloat(f * 8 + 4).toDouble() * matchGain - dry[f * 2 + 1]
                    sumMatchedDiff2 += 0.5 * (dl * dl + dr * dr)
                }
                val diffMatchedRms = sqrt(sumMatchedDiff2 / n)

                val midRms = sqrt(sumMid2 / n)
                val sideRms = sqrt(sumSide2 / n)
                val dryMidRms = sqrt(sumDryMid2 / n)
                val corr = (sumLR / sqrt(max(sumL2 * sumR2, 1e-18))).toFloat()
                val sideMid = (sideRms / max(midRms, 1e-9)).toFloat()
                val monoPhase = (20.0 * log10(max(midRms, 1e-9) / max(dryMidRms, 1e-9))).toFloat()

                val low80 = goertzelBandDb(outBuf, analyzeStart, n, sampleRate.toFloat(), 80f)
                val mid1k = goertzelBandDb(outBuf, analyzeStart, n, sampleRate.toFloat(), 1000f)
                val hi38k = goertzelBandDb(outBuf, analyzeStart, n, sampleRate.toFloat(), 3800f)
                val (ildLow, ildHigh, itdMs) = if (cfg.enabled && cfg.mode == SpatialAudioMode.SURROUND_3D) {
                    measureBinauralLeftSourceCues(dsp, cfg, routeProfile, sampleRate, inBuf, outBuf)
                } else {
                    Triple(0f, 0f, 0f)
                }
                SpatialAbModeResult(
                    modeName = name,
                    rmsDbfs = (20.0 * log10(max(rmsOut, 1e-9))).toFloat(),
                    peakDbfs = (20.0 * log10(max(peak, 1e-9))).toFloat(),
                    midEnergyDbfs = (20.0 * log10(max(midRms, 1e-9))).toFloat(),
                    sideEnergyDbfs = (20.0 * log10(max(sideRms, 1e-9))).toFloat(),
                    sideToMidRatio = sideMid,
                    stereoCorrelation = corr,
                    monoPhaseRetentionDb = monoPhase,
                    lowBand80HzDb = low80,
                    midBand1kHzDb = mid1k,
                    highBand38kHzDb = hi38k,
                    loudnessMatchedDiffDb = (20.0 * log10(max(diffMatchedRms / max(rmsDry, 1e-9), 1e-9))).toFloat(),
                    processingLatencyUs = latencyUs,
                    framesProcessed = totalFrames,
                    usedNativeBackend = usedNative,
                    leftSourceIldLowDb = ildLow,
                    leftSourceIldHighDb = ildHigh,
                    leftSourceItdMs = itdMs
                )
            }
        } finally {
            dsp.release()
        }
    }

    /**
     * Repeatable loudness-matched ON/OFF verification specifically for V33 3D Surround
     * at Low (30%), Medium (65%), and High (100%) intensity with Bass=0% so listening
     * comparisons isolate spatialization rather than loudness boosts.
     */
    fun runSurround3DIntensitySweep(
        routeProfile: Int = KotlinSpatialAudioDsp.ROUTE_WIRED_HEADPHONES,
        sampleRate: Int = 48000
    ): List<SpatialAbModeResult> {
        val levels = listOf(
            "3D OFF (Bypass)" to (false to 0.0f),
            "3D Low (30%)" to (true to 0.30f),
            "3D Medium (65%)" to (true to 0.65f),
            "3D High (100%)" to (true to 1.00f)
        )
        return levels.map { (label, pair) ->
            val (enabled, intensity) = pair
            val res = runComparison(
                routeProfile = routeProfile,
                sampleRate = sampleRate,
                spatialIntensity = intensity,
                bassEnhancement = 0.0f
            )
            val entry = if (!enabled) res.first() else res.first { it.modeName == SpatialAudioMode.SURROUND_3D.displayName }
            entry.copy(modeName = label)
        }
    }
}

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

    /**
     * Switches the active Spatial Audio Engine Mode while strictly preserving the user's
     * Spatial Intensity and Bass Enhancement knob values.
     */
    fun selectMode(mode: SpatialAudioMode) {
        SpatialAudioBridge.updateConfig(config.value.copy(mode = mode))
    }

    fun setSpatialIntensity(value: Float) {
        SpatialAudioBridge.updateConfig(config.value.copy(spatialIntensity = value))
    }

    fun setBassEnhancement(value: Float) {
        SpatialAudioBridge.updateConfig(config.value.copy(bassEnhancement = value))
    }

    fun resetToDefault() {
        SpatialAudioBridge.updateConfig(
            SpatialAudioConfig.DEFAULT.copy(
                enabled = config.value.enabled,
                mode = config.value.mode
            )
        )
    }

    fun runAbSelfTest(): List<SpatialAbModeResult> {
        val sr = diagnostics.value.activeSampleRateHz.takeIf { it == 44100 || it == 48000 } ?: 48000
        val cfg = config.value
        return SpatialAudioAbVerifier.runComparison(
            routeProfile = outputRoute.value.profileId,
            sampleRate = sr,
            spatialIntensity = cfg.spatialIntensity.coerceAtLeast(0.55f),
            bassEnhancement = cfg.bassEnhancement
        )
    }
}
