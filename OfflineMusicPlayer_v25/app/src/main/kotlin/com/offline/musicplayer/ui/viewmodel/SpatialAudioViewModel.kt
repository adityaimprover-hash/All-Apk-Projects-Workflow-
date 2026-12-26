package com.offline.musicplayer.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.offline.musicplayer.core.audio.spatial.SpatialAbModeResult
import com.offline.musicplayer.core.audio.spatial.SpatialAudioConfig
import com.offline.musicplayer.core.audio.spatial.SpatialAudioDiagnostics
import com.offline.musicplayer.core.audio.spatial.SpatialAudioEngine
import com.offline.musicplayer.core.audio.spatial.SpatialAudioPreset
import com.offline.musicplayer.core.audio.spatial.SpatialOutputRoute
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

@HiltViewModel
class SpatialAudioViewModel @Inject constructor(
    private val engine: SpatialAudioEngine
) : ViewModel() {

    val config: StateFlow<SpatialAudioConfig> = engine.config
    val outputRoute: StateFlow<SpatialOutputRoute> = engine.outputRoute
    val nativeEngineActive: StateFlow<Boolean> = engine.nativeEngineActive
    val diagnostics: StateFlow<SpatialAudioDiagnostics> = engine.diagnostics

    private val _abResults = MutableStateFlow<List<SpatialAbModeResult>>(emptyList())
    val abResults: StateFlow<List<SpatialAbModeResult>> = _abResults.asStateFlow()

    private val _isRunningAbTest = MutableStateFlow(false)
    val isRunningAbTest: StateFlow<Boolean> = _isRunningAbTest.asStateFlow()

    fun setEnabled(enabled: Boolean) = engine.setEnabled(enabled)
    fun setSpatialIntensity(value: Float) = engine.setSpatialIntensity(value)
    fun setStereoWidth(value: Float) = engine.setStereoWidth(value)
    fun setSurroundDepth(value: Float) = engine.setSurroundDepth(value)
    fun setBassEnhancement(value: Float) = engine.setBassEnhancement(value)
    fun setCrossfeed(value: Float) = engine.setCrossfeed(value)
    fun setAzimuthDegrees(degrees: Float) = engine.setAzimuthDegrees(degrees)
    fun applyPreset(preset: SpatialAudioPreset) = engine.applyPreset(preset)
    fun resetToDefault() = engine.resetToDefault()

    fun runAbSelfTest() {
        if (_isRunningAbTest.value) return
        viewModelScope.launch {
            _isRunningAbTest.value = true
            try {
                val results = withContext(Dispatchers.Default) {
                    engine.runAbSelfTest()
                }
                _abResults.value = results
            } finally {
                _isRunningAbTest.value = false
            }
        }
    }
}
