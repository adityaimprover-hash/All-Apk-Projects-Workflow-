package com.offline.musicplayer.core.audio.spatial

import android.content.Context
import android.content.SharedPreferences
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.CopyOnWriteArraySet
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Lock-free in-process bridge connecting [SpatialAudioEngine] (UI/ViewModel + persistence)
 * directly to active [SpatialAudioProcessor] instances inside ExoPlayer's audio pipeline.
 */
object SpatialAudioBridge {
    private const val PREFS_NAME = "spatial_audio_engine_prefs"
    private const val KEY_ENABLED = "spatial_enabled"
    private const val KEY_PRESET = "spatial_preset"
    private const val KEY_INTENSITY = "spatial_intensity"
    private const val KEY_WIDTH = "spatial_width"
    private const val KEY_DEPTH = "spatial_depth"
    private const val KEY_BASS = "spatial_bass"
    private const val KEY_CROSSFEED = "spatial_crossfeed"
    private const val KEY_AZIMUTH = "spatial_azimuth"

    private val listeners = CopyOnWriteArraySet<(SpatialAudioConfig) -> Unit>()
    private val _config = MutableStateFlow(SpatialAudioConfig.DEFAULT)
    val config: StateFlow<SpatialAudioConfig> = _config.asStateFlow()

    private val _outputRoute = MutableStateFlow(SpatialOutputRoute.UNKNOWN)
    val outputRoute: StateFlow<SpatialOutputRoute> = _outputRoute.asStateFlow()

    private val _nativeEngineActive = MutableStateFlow(false)
    val nativeEngineActive: StateFlow<Boolean> = _nativeEngineActive.asStateFlow()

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
            dispatchToListeners(restored)
        }
    }

    fun updateConfig(newConfig: SpatialAudioConfig) {
        val clamped = newConfig.clamped()
        _config.value = clamped
        prefs?.let { saveToPrefs(it, clamped) }
        dispatchToListeners(clamped)
    }

    fun updateOutputRoute(route: SpatialOutputRoute) {
        _outputRoute.value = route
    }

    fun reportNativeEngineActive(active: Boolean) {
        _nativeEngineActive.value = active
    }

    fun registerProcessorListener(listener: (SpatialAudioConfig) -> Unit) {
        listeners.add(listener)
        listener(_config.value)
    }

    fun unregisterProcessorListener(listener: (SpatialAudioConfig) -> Unit) {
        listeners.remove(listener)
    }

    private fun dispatchToListeners(cfg: SpatialAudioConfig) {
        listeners.forEach { it(cfg) }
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
}
