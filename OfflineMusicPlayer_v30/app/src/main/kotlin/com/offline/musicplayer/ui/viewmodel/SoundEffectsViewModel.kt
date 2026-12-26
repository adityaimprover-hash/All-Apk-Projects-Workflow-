package com.offline.musicplayer.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.offline.musicplayer.core.audio.effects.SoundEffectAbResult
import com.offline.musicplayer.core.audio.effects.SoundEffectType
import com.offline.musicplayer.core.audio.effects.SoundEffectsConfig
import com.offline.musicplayer.core.audio.effects.SoundEffectsDiagnostics
import com.offline.musicplayer.core.audio.effects.SoundEffectsEngine
import com.offline.musicplayer.core.audio.spatial.SpatialAudioConfig
import com.offline.musicplayer.core.audio.spatial.SpatialAudioEngine
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

@HiltViewModel
class SoundEffectsViewModel @Inject constructor(
    private val engine: SoundEffectsEngine,
    spatialAudioEngine: SpatialAudioEngine
) : ViewModel() {

    val config: StateFlow<SoundEffectsConfig> = engine.config
    val diagnostics: StateFlow<SoundEffectsDiagnostics> = engine.diagnostics
    val spatialConfig: StateFlow<SpatialAudioConfig> = spatialAudioEngine.config

    private val _abResults = MutableStateFlow<List<SoundEffectAbResult>>(emptyList())
    val abResults: StateFlow<List<SoundEffectAbResult>> = _abResults.asStateFlow()

    private val _isRunningAbTest = MutableStateFlow(false)
    val isRunningAbTest: StateFlow<Boolean> = _isRunningAbTest.asStateFlow()

    fun setMasterEnabled(enabled: Boolean) = engine.setMasterEnabled(enabled)
    fun setAbBypassDry(bypassDry: Boolean) = engine.setAbBypassDry(bypassDry)

    fun setConcertHallEnabled(on: Boolean) = engine.setConcertHallEnabled(on)
    fun setConcertHallIntensity(v: Float) = engine.setConcertHallIntensity(v)
    fun setConcertHallDecay(v: Float) = engine.setConcertHallDecay(v)
    fun setConcertHallRoomSize(v: Float) = engine.setConcertHallRoomSize(v)
    fun setConcertHallWetMix(v: Float) = engine.setConcertHallWetMix(v)

    fun setStudioRoomEnabled(on: Boolean) = engine.setStudioRoomEnabled(on)
    fun setStudioRoomIntensity(v: Float) = engine.setStudioRoomIntensity(v)
    fun setStudioRoomAmbience(v: Float) = engine.setStudioRoomAmbience(v)

    fun setLargeRoomEnabled(on: Boolean) = engine.setLargeRoomEnabled(on)
    fun setLargeRoomIntensity(v: Float) = engine.setLargeRoomIntensity(v)
    fun setLargeRoomDimensions(v: Float) = engine.setLargeRoomDimensions(v)
    fun setLargeRoomDecay(v: Float) = engine.setLargeRoomDecay(v)

    fun setTubeAmpEnabled(on: Boolean) = engine.setTubeAmpEnabled(on)
    fun setTubeAmpIntensity(v: Float) = engine.setTubeAmpIntensity(v)
    fun setTubeAmpWarmth(v: Float) = engine.setTubeAmpWarmth(v)

    fun setClarityEnabled(on: Boolean) = engine.setClarityEnabled(on)
    fun setClarityIntensity(v: Float) = engine.setClarityIntensity(v)
    fun setClarityPresence(v: Float) = engine.setClarityPresence(v)

    fun setBassBoostEnabled(on: Boolean) = engine.setBassBoostEnabled(on)
    fun setBassBoostIntensity(v: Float) = engine.setBassBoostIntensity(v)
    fun setBassBoostDepth(v: Float) = engine.setBassBoostDepth(v)

    fun setVirtualSurroundEnabled(on: Boolean) = engine.setVirtualSurroundEnabled(on)
    fun setVirtualSurroundIntensity(v: Float) = engine.setVirtualSurroundIntensity(v)
    fun setVirtualSurroundWidth(v: Float) = engine.setVirtualSurroundWidth(v)

    fun resetEffect(type: SoundEffectType) = engine.resetEffect(type)
    fun resetAll() = engine.resetAll()

    fun runAbVerification() {
        if (_isRunningAbTest.value) return
        viewModelScope.launch {
            _isRunningAbTest.value = true
            try {
                val results = withContext(Dispatchers.Default) {
                    engine.runAbVerification()
                }
                _abResults.value = results
            } finally {
                _isRunningAbTest.value = false
            }
        }
    }
}
