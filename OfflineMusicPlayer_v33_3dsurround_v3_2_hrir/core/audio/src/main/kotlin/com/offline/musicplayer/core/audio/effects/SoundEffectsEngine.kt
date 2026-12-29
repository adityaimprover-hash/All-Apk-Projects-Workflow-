package com.offline.musicplayer.core.audio.effects

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import com.offline.musicplayer.core.audio.spatial.SpatialAudioBridge
import com.offline.musicplayer.core.audio.spatial.SpatialAudioConfig
import com.offline.musicplayer.core.audio.spatial.SpatialOutputRoute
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

object SoundEffectsBridge {
    private const val TAG = "SoundEffectsPipeline"
    private const val PREFS_NAME = "sound_effects_engine_prefs"

    private val listeners = CopyOnWriteArraySet<(SoundEffectsConfig, Boolean, Int, Int) -> Unit>()
    private val _config = MutableStateFlow(SoundEffectsConfig.DEFAULT)
    val config: StateFlow<SoundEffectsConfig> = _config.asStateFlow()

    private val _diagnostics = MutableStateFlow(
        SoundEffectsDiagnostics(
            nativeLibraryLoaded = NativeSoundEffectsDsp.isNativeLibraryAvailable(),
            lastErrorOrFallbackReason = NativeSoundEffectsDsp.getLoadErrorReason()
        )
    )
    val diagnostics: StateFlow<SoundEffectsDiagnostics> = _diagnostics.asStateFlow()

    @Volatile private var prefs: SharedPreferences? = null
    @Volatile private var spatialListenerRegistered = false

    private val spatialObserver: (SpatialAudioConfig, Int) -> Unit = { spatialCfg, routeProfile ->
        dispatchToListeners(_config.value, spatialCfg, routeProfile)
    }

    fun initialize(context: Context) {
        if (!spatialListenerRegistered) {
            synchronized(this) {
                if (!spatialListenerRegistered) {
                    SpatialAudioBridge.registerProcessorListener(spatialObserver)
                    spatialListenerRegistered = true
                }
            }
        }
        if (prefs != null) return
        synchronized(this) {
            if (prefs != null) return
            val sp = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            prefs = sp
            val restored = loadFromPrefs(sp)
            _config.value = restored
            dispatchToListeners(restored, SpatialAudioBridge.config.value, SpatialAudioBridge.outputRoute.value.profileId)
        }
    }

    fun reloadFromStorage(context: Context): SoundEffectsConfig {
        val sp = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs = sp
        val restored = loadFromPrefs(sp)
        _config.value = restored
        dispatchToListeners(restored, SpatialAudioBridge.config.value, SpatialAudioBridge.outputRoute.value.profileId)
        return restored
    }

    fun updateConfig(newConfig: SoundEffectsConfig) {
        val clamped = newConfig.clamped()
        _config.value = clamped
        prefs?.let { saveToPrefs(it, clamped) }
        val spatialCfg = SpatialAudioBridge.config.value
        val routeProfile = SpatialAudioBridge.outputRoute.value.profileId
        dispatchToListeners(clamped, spatialCfg, routeProfile)
        safeLog(
            "Updated: master=${clamped.masterEnabled}, abDry=${clamped.abBypassDry}, " +
                "active=${clamped.activeEffects.joinToString(",") { it.displayName }.ifEmpty { "None" }}, " +
                "spatialCoActive=${spatialCfg.enabled}, routeProfile=$routeProfile"
        )
    }

    fun updateDiagnostics(transform: (SoundEffectsDiagnostics) -> SoundEffectsDiagnostics) {
        _diagnostics.update(transform)
    }

    fun registerProcessorListener(listener: (SoundEffectsConfig, Boolean, Int, Int) -> Unit) {
        listeners.add(listener)
        val spatial = SpatialAudioBridge.config.value
        val route = SpatialAudioBridge.outputRoute.value
        listener(_config.value, spatial.enabled, spatial.mode.modeId, route.profileId)
    }

    fun unregisterProcessorListener(listener: (SoundEffectsConfig, Boolean, Int, Int) -> Unit) {
        listeners.remove(listener)
    }

    private fun dispatchToListeners(cfg: SoundEffectsConfig, spatial: SpatialAudioConfig, routeProfile: Int) {
        listeners.forEach { it(cfg, spatial.enabled, spatial.mode.modeId, routeProfile) }
        val advisories = SoundEffectsCompatibilityAnalyzer.analyze(cfg, spatial)
        val routeLabel = SpatialAudioBridge.outputRoute.value.label
        _diagnostics.update {
            it.copy(
                effectivelyBypassed = !cfg.isEffectivelyProcessing,
                spatialAudioCoActive = spatial.enabled,
                activeRouteLabel = routeLabel,
                compatibilityAdvisories = advisories
            )
        }
    }

    private fun safeLog(msg: String) { runCatching { Log.i(TAG, msg) } }

    private fun loadFromPrefs(sp: SharedPreferences): SoundEffectsConfig {
        if (sp.contains("sfx_lg_on") || sp.contains("sfx_vs_on")) {
            sp.edit()
                .remove("sfx_lg_on").remove("sfx_lg_int").remove("sfx_lg_dim").remove("sfx_lg_dec")
                .remove("sfx_vs_on").remove("sfx_vs_int").remove("sfx_vs_wid")
                .apply()
        }
        val d = SoundEffectsConfig.DEFAULT
        return SoundEffectsConfig(
            masterEnabled = sp.getBoolean("sfx_master", d.masterEnabled),
            abBypassDry = false,
            concertHallEnabled = sp.getBoolean("sfx_ch_on", d.concertHallEnabled),
            concertHallIntensity = sp.getFloat("sfx_ch_int", d.concertHallIntensity),
            concertHallDecay = sp.getFloat("sfx_ch_dec", d.concertHallDecay),
            concertHallRoomSize = sp.getFloat("sfx_ch_size", d.concertHallRoomSize),
            concertHallWetMix = sp.getFloat("sfx_ch_wet", d.concertHallWetMix),
            studioRoomEnabled = sp.getBoolean("sfx_st_on", d.studioRoomEnabled),
            studioRoomIntensity = sp.getFloat("sfx_st_int", d.studioRoomIntensity),
            studioRoomAmbience = sp.getFloat("sfx_st_amb", d.studioRoomAmbience),
            tubeAmpEnabled = sp.getBoolean("sfx_tb_on", d.tubeAmpEnabled),
            tubeAmpIntensity = sp.getFloat("sfx_tb_int", d.tubeAmpIntensity),
            tubeAmpWarmth = sp.getFloat("sfx_tb_wrm", d.tubeAmpWarmth),
            clarityEnabled = sp.getBoolean("sfx_cl_on", d.clarityEnabled),
            clarityIntensity = sp.getFloat("sfx_cl_int", d.clarityIntensity),
            clarityPresence = sp.getFloat("sfx_cl_prs", d.clarityPresence),
            bassBoostEnabled = sp.getBoolean("sfx_bs_on", d.bassBoostEnabled),
            bassBoostIntensity = sp.getFloat("sfx_bs_int", d.bassBoostIntensity),
            bassBoostDepth = sp.getFloat("sfx_bs_dep", d.bassBoostDepth)
        ).clamped()
    }

    private fun saveToPrefs(sp: SharedPreferences, c: SoundEffectsConfig) {
        sp.edit()
            .putBoolean("sfx_master", c.masterEnabled)
            .putBoolean("sfx_ch_on", c.concertHallEnabled)
            .putFloat("sfx_ch_int", c.concertHallIntensity)
            .putFloat("sfx_ch_dec", c.concertHallDecay)
            .putFloat("sfx_ch_size", c.concertHallRoomSize)
            .putFloat("sfx_ch_wet", c.concertHallWetMix)
            .putBoolean("sfx_st_on", c.studioRoomEnabled)
            .putFloat("sfx_st_int", c.studioRoomIntensity)
            .putFloat("sfx_st_amb", c.studioRoomAmbience)
            .putBoolean("sfx_tb_on", c.tubeAmpEnabled)
            .putFloat("sfx_tb_int", c.tubeAmpIntensity)
            .putFloat("sfx_tb_wrm", c.tubeAmpWarmth)
            .putBoolean("sfx_cl_on", c.clarityEnabled)
            .putFloat("sfx_cl_int", c.clarityIntensity)
            .putFloat("sfx_cl_prs", c.clarityPresence)
            .putBoolean("sfx_bs_on", c.bassBoostEnabled)
            .putFloat("sfx_bs_int", c.bassBoostIntensity)
            .putFloat("sfx_bs_dep", c.bassBoostDepth)
            .apply()
    }
}

object SoundEffectsAbVerifier {

    private fun goertzelMag(buf: ByteBuffer, startFrame: Int, count: Int, sr: Float, freqHz: Float): Double {
        val w = 2.0 * PI * freqHz / sr; val coeff = 2.0 * cos(w)
        var s0 = 0.0; var s1 = 0.0; var s2 = 0.0
        for (i in 0 until count) {
            val off = (startFrame + i) * 8
            val x = 0.5 * (buf.getFloat(off).toDouble() + buf.getFloat(off + 4).toDouble())
            s0 = x + coeff * s1 - s2; s2 = s1; s1 = s0
        }
        return sqrt(max(s1 * s1 + s2 * s2 - coeff * s1 * s2, 1e-18)) / (count * 0.5)
    }

    fun runComparison(
        currentUserConfig: SoundEffectsConfig = SoundEffectsConfig.DEFAULT,
        sampleRate: Int = 48000,
        routeProfile: Int = SpatialOutputRoute.WIRED_HEADPHONES.profileId
    ): List<SoundEffectAbResult> {
        val totalFrames = 12288; val analyzeStart = 3072; val n = totalFrames - analyzeStart
        val dry = FloatArray(totalFrames * 2); val twoPi = 2.0 * PI
        for (i in 0 until totalFrames) {
            val t = i.toDouble() / sampleRate
            val bass = 0.24 * sin(twoPi * 65.0 * t); val mid = 0.22 * sin(twoPi * 440.0 * t)
            val gL = 0.16 * sin(twoPi * 740.0 * t); val gR = 0.16 * sin(twoPi * 1120.0 * t)
            val pres = 0.16 * sin(twoPi * 2700.0 * t)
            dry[i * 2] = (bass + mid + gL * 0.85 + gR * 0.20 + pres * 0.7).toFloat()
            dry[i * 2 + 1] = (bass + mid + gL * 0.20 + gR * 0.85 + pres * 0.5).toFloat()
        }
        val inBuf = ByteBuffer.allocateDirect(totalFrames * 8).order(ByteOrder.nativeOrder())
        val outBuf = ByteBuffer.allocateDirect(totalFrames * 8).order(ByteOrder.nativeOrder())
        val dryBuf = ByteBuffer.allocateDirect(totalFrames * 8).order(ByteOrder.nativeOrder())
        for (s in dry) dryBuf.putFloat(s); dryBuf.flip()
        val dryLow65 = goertzelMag(dryBuf, analyzeStart, n, sampleRate.toFloat(), 65f)
        val dryPres2700 = goertzelMag(dryBuf, analyzeStart, n, sampleRate.toFloat(), 2700f)

        val cases = mutableListOf<Pair<String, SoundEffectsConfig>>(
            "Bypass (Dry)" to SoundEffectsConfig(masterEnabled = false),
            "Concert Hall" to SoundEffectsConfig(masterEnabled = true, concertHallEnabled = true),
            "Studio Room" to SoundEffectsConfig(masterEnabled = true, studioRoomEnabled = true),
            "Tube Amp" to SoundEffectsConfig(masterEnabled = true, tubeAmpEnabled = true),
            "Clarity" to SoundEffectsConfig(masterEnabled = true, clarityEnabled = true),
            "Bass Boost" to SoundEffectsConfig(masterEnabled = true, bassBoostEnabled = true)
        )
        if (currentUserConfig.isEffectivelyProcessing) {
            cases.add("Current Active Chain" to currentUserConfig.copy(abBypassDry = false))
        }
        val dsp = NativeSoundEffectsDsp()
        return try {
            val usedNative = dsp.isUsingNativeEngine
            cases.map { (label, cfg) ->
                dsp.configure(sampleRate); dsp.setParameters(cfg, routeProfile = routeProfile); dsp.reset()
                inBuf.clear(); for (s in dry) inBuf.putFloat(s); inBuf.flip(); outBuf.clear()
                val t0 = System.nanoTime()
                dsp.processFloatBuffer(inBuf, outBuf, totalFrames, 2)
                val latencyUs = ((System.nanoTime() - t0) / 1_000L).coerceAtLeast(1L)
                outBuf.flip()
                var sumSq = 0.0; var sumDiff = 0.0; var sumDry = 0.0; var peak = 0.0
                for (f in analyzeStart until totalFrames) {
                    val l = outBuf.getFloat(f * 8).toDouble(); val r = outBuf.getFloat(f * 8 + 4).toDouble()
                    val dl = dry[f * 2].toDouble(); val dr = dry[f * 2 + 1].toDouble()
                    peak = max(peak, max(abs(l), abs(r)))
                    sumSq += 0.5 * (l * l + r * r); sumDry += 0.5 * (dl * dl + dr * dr)
                    val difL = l - dl; val difR = r - dr; sumDiff += 0.5 * (difL * difL + difR * difR)
                }
                val lowGain = 20.0 * log10(max(goertzelMag(outBuf, analyzeStart, n, sampleRate.toFloat(), 65f) / max(dryLow65, 1e-9), 1e-9))
                val presGain = 20.0 * log10(max(goertzelMag(outBuf, analyzeStart, n, sampleRate.toFloat(), 2700f) / max(dryPres2700, 1e-9), 1e-9))
                SoundEffectAbResult(
                    label = label,
                    rmsDbfs = (20.0 * log10(max(sqrt(sumSq / n), 1e-9))).toFloat(),
                    peakDbfs = (20.0 * log10(max(peak, 1e-9))).toFloat(),
                    relDiffFromDryDb = (20.0 * log10(max(sqrt(sumDiff / max(sumDry, 1e-18)), 1e-9))).toFloat(),
                    low65HzGainDb = lowGain.toFloat(),
                    presence2700HzGainDb = presGain.toFloat(),
                    processingLatencyUs = latencyUs,
                    usedNativeBackend = usedNative
                )
            }
        } finally {
            dsp.release()
        }
    }
}

@Singleton
class SoundEffectsEngine @Inject constructor(
    @ApplicationContext context: Context
) {
    init { SoundEffectsBridge.initialize(context) }

    val config: StateFlow<SoundEffectsConfig> = SoundEffectsBridge.config
    val diagnostics: StateFlow<SoundEffectsDiagnostics> = SoundEffectsBridge.diagnostics

    fun update(transform: (SoundEffectsConfig) -> SoundEffectsConfig) {
        SoundEffectsBridge.updateConfig(transform(config.value))
    }

    fun setMasterEnabled(enabled: Boolean) = update { it.copy(masterEnabled = enabled, abBypassDry = false) }
    fun setAbBypassDry(bypassDry: Boolean) = update { it.copy(abBypassDry = bypassDry) }
    fun setConcertHallEnabled(on: Boolean) = update { it.copy(concertHallEnabled = on) }
    fun setConcertHallIntensity(v: Float) = update { it.copy(concertHallIntensity = v) }
    fun setConcertHallDecay(v: Float) = update { it.copy(concertHallDecay = v) }
    fun setConcertHallRoomSize(v: Float) = update { it.copy(concertHallRoomSize = v) }
    fun setConcertHallWetMix(v: Float) = update { it.copy(concertHallWetMix = v) }
    fun setStudioRoomEnabled(on: Boolean) = update { it.copy(studioRoomEnabled = on) }
    fun setStudioRoomIntensity(v: Float) = update { it.copy(studioRoomIntensity = v) }
    fun setStudioRoomAmbience(v: Float) = update { it.copy(studioRoomAmbience = v) }
    fun setTubeAmpEnabled(on: Boolean) = update { it.copy(tubeAmpEnabled = on) }
    fun setTubeAmpIntensity(v: Float) = update { it.copy(tubeAmpIntensity = v) }
    fun setTubeAmpWarmth(v: Float) = update { it.copy(tubeAmpWarmth = v) }
    fun setClarityEnabled(on: Boolean) = update { it.copy(clarityEnabled = on) }
    fun setClarityIntensity(v: Float) = update { it.copy(clarityIntensity = v) }
    fun setClarityPresence(v: Float) = update { it.copy(clarityPresence = v) }
    fun setBassBoostEnabled(on: Boolean) = update { it.copy(bassBoostEnabled = on) }
    fun setBassBoostIntensity(v: Float) = update { it.copy(bassBoostIntensity = v) }
    fun setBassBoostDepth(v: Float) = update { it.copy(bassBoostDepth = v) }

    fun resetEffect(type: SoundEffectType) = update { it.resetEffect(type) }

    fun resetAll() = SoundEffectsBridge.updateConfig(
        SoundEffectsConfig.DEFAULT.copy(masterEnabled = config.value.masterEnabled)
    )

    fun runAbVerification(): List<SoundEffectAbResult> {
        val sr = diagnostics.value.activeSampleRateHz.takeIf { it == 44100 || it == 48000 } ?: 48000
        return SoundEffectsAbVerifier.runComparison(
            currentUserConfig = config.value,
            sampleRate = sr,
            routeProfile = SpatialAudioBridge.outputRoute.value.profileId
        )
    }
}
