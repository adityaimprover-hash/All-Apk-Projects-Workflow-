package com.offline.musicplayer.core.audio.spatial

import android.content.Context
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Single source of truth for the Spatial Audio parameters.
 *
 * The same singleton instance is observed by the settings screen (UI) and read by the
 * audio sink on every buffer, so a slider change reaches the DSP on the next audio buffer
 * without restarting playback.
 */
interface SpatialAudioStore {
    val params: StateFlow<SpatialAudioParams>

    fun update(transform: (SpatialAudioParams) -> SpatialAudioParams)
    fun setEnabled(enabled: Boolean)
    fun setParam(param: SpatialParam, value: Float)
    fun applyPreset(preset: SpatialPreset)
    fun resetToDefault()
}

/** Shared logic for every [SpatialAudioStore]; subclasses only decide how to persist. */
abstract class BaseSpatialAudioStore : SpatialAudioStore {

    private val _params = MutableStateFlow(SpatialAudioParams.DEFAULT)
    override val params: StateFlow<SpatialAudioParams> = _params.asStateFlow()

    protected abstract fun persist(params: SpatialAudioParams)

    protected fun loadInitial(params: SpatialAudioParams) {
        _params.value = params.sanitized()
    }

    override fun update(transform: (SpatialAudioParams) -> SpatialAudioParams) {
        val current = _params.value
        val updated = transform(current).sanitized()
        if (updated == current) return
        _params.value = updated
        persist(updated)
    }

    override fun setEnabled(enabled: Boolean) {
        update { it.copy(enabled = enabled) }
    }

    override fun setParam(param: SpatialParam, value: Float) {
        update { it.withParam(param, value) }
    }

    override fun applyPreset(preset: SpatialPreset) {
        update { current -> SpatialAudioParams.fromPreset(preset, enabled = current.enabled) }
    }

    override fun resetToDefault() {
        update { current -> SpatialAudioParams.DEFAULT.copy(enabled = current.enabled) }
    }
}

@Singleton
class SharedPreferencesSpatialAudioStore @Inject constructor(
    @ApplicationContext context: Context
) : BaseSpatialAudioStore() {

    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    init {
        loadInitial(read())
    }

    override fun persist(params: SpatialAudioParams) {
        prefs.edit()
            .putBoolean(KEY_ENABLED, params.enabled)
            .putFloat(KEY_INTENSITY, params.intensity)
            .putFloat(KEY_WIDTH, params.stereoWidth)
            .putFloat(KEY_DEPTH, params.surroundDepth)
            .putFloat(KEY_BASS, params.bassEnhance)
            .putFloat(KEY_CROSSFEED, params.crossfeed)
            .putFloat(KEY_AZIMUTH, params.azimuthDeg)
            .putString(KEY_PRESET, params.activePreset?.name ?: PRESET_CUSTOM)
            .apply()
    }

    private fun read(): SpatialAudioParams {
        val default = SpatialAudioParams.DEFAULT
        val presetName = prefs.getString(KEY_PRESET, PRESET_CUSTOM)
        val preset = SpatialPreset.entries.firstOrNull { it.name == presetName }
        return SpatialAudioParams(
            enabled = prefs.getBoolean(KEY_ENABLED, default.enabled),
            intensity = prefs.getFloat(KEY_INTENSITY, default.intensity),
            stereoWidth = prefs.getFloat(KEY_WIDTH, default.stereoWidth),
            surroundDepth = prefs.getFloat(KEY_DEPTH, default.surroundDepth),
            bassEnhance = prefs.getFloat(KEY_BASS, default.bassEnhance),
            crossfeed = prefs.getFloat(KEY_CROSSFEED, default.crossfeed),
            azimuthDeg = prefs.getFloat(KEY_AZIMUTH, default.azimuthDeg),
            activePreset = preset
        ).sanitized()
    }

    companion object {
        const val PREFS_NAME = "spatial_audio_prefs_v1"
        const val PRESET_CUSTOM = "CUSTOM"
        private const val KEY_ENABLED = "enabled"
        private const val KEY_INTENSITY = "intensity"
        private const val KEY_WIDTH = "stereo_width"
        private const val KEY_DEPTH = "surround_depth"
        private const val KEY_BASS = "bass_enhance"
        private const val KEY_CROSSFEED = "crossfeed"
        private const val KEY_AZIMUTH = "azimuth_deg"
        private const val KEY_PRESET = "preset"
    }
}

/** Non-persistent store used by previews, tests and as a safe fallback. */
class InMemorySpatialAudioStore(initial: SpatialAudioParams = SpatialAudioParams.DEFAULT) : BaseSpatialAudioStore() {

    private var persisted: SpatialAudioParams = initial.sanitized()

    init {
        loadInitial(initial)
    }

    override fun persist(params: SpatialAudioParams) {
        persisted = params
    }

    fun lastPersisted(): SpatialAudioParams = persisted
}

@Module
@InstallIn(SingletonComponent::class)
abstract class SpatialAudioModule {

    @Binds
    @Singleton
    abstract fun bindSpatialAudioStore(impl: SharedPreferencesSpatialAudioStore): SpatialAudioStore
}
