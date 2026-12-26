package com.offline.musicplayer.ui.viewmodel

import androidx.lifecycle.ViewModel
import com.offline.musicplayer.core.audio.spatial.SpatialAudioConfig
import com.offline.musicplayer.core.audio.spatial.SpatialAudioEngine
import com.offline.musicplayer.core.audio.spatial.SpatialAudioPreset
import com.offline.musicplayer.core.audio.spatial.SpatialOutputRoute
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.StateFlow
import javax.inject.Inject

@HiltViewModel
class SpatialAudioViewModel @Inject constructor(
    private val engine: SpatialAudioEngine
) : ViewModel() {

    val config: StateFlow<SpatialAudioConfig> = engine.config
    val outputRoute: StateFlow<SpatialOutputRoute> = engine.outputRoute
    val nativeEngineActive: StateFlow<Boolean> = engine.nativeEngineActive

    fun setEnabled(enabled: Boolean) = engine.setEnabled(enabled)
    fun setSpatialIntensity(value: Float) = engine.setSpatialIntensity(value)
    fun setStereoWidth(value: Float) = engine.setStereoWidth(value)
    fun setSurroundDepth(value: Float) = engine.setSurroundDepth(value)
    fun setBassEnhancement(value: Float) = engine.setBassEnhancement(value)
    fun setCrossfeed(value: Float) = engine.setCrossfeed(value)
    fun setAzimuthDegrees(degrees: Float) = engine.setAzimuthDegrees(degrees)
    fun applyPreset(preset: SpatialAudioPreset) = engine.applyPreset(preset)
    fun resetToDefault() = engine.resetToDefault()
}
