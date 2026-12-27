package com.offline.musicplayer.ui.viewmodel

import androidx.lifecycle.ViewModel
import com.offline.musicplayer.core.audio.spatial.SpatialAudioParams
import com.offline.musicplayer.core.audio.spatial.SpatialAudioStore
import com.offline.musicplayer.core.audio.spatial.SpatialDspProvider
import com.offline.musicplayer.core.audio.spatial.SpatialParam
import com.offline.musicplayer.core.audio.spatial.SpatialPreset
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.StateFlow
import javax.inject.Inject

@HiltViewModel
class SpatialAudioViewModel @Inject constructor(
    private val store: SpatialAudioStore
) : ViewModel() {

    val params: StateFlow<SpatialAudioParams> = store.params

    val engineAvailable: Boolean = SpatialDspProvider.isAvailable()
    val engineVersion: String = SpatialDspProvider.engineVersion()

    fun setEnabled(enabled: Boolean) = store.setEnabled(enabled)

    fun setParam(param: SpatialParam, value: Float) = store.setParam(param, value)

    fun applyPreset(preset: SpatialPreset) = store.applyPreset(preset)

    fun resetToDefault() = store.resetToDefault()
}
