package com.offline.musicplayer.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.offline.musicplayer.core.audio.controller.PlaybackController
import com.offline.musicplayer.core.model.LyricsUiState
import com.offline.musicplayer.lyrics.AutoLyricsOrchestrator
import com.offline.musicplayer.lyrics.SecureLyricsApiClient
import com.offline.musicplayer.lyrics.WhisperModelManager
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class LyricsViewModel @Inject constructor(
    private val playbackController: PlaybackController,
    private val orchestrator: AutoLyricsOrchestrator,
    private val apiClient: SecureLyricsApiClient,
    private val whisperModelManager: WhisperModelManager
) : ViewModel() {

    val lyricsState: StateFlow<LyricsUiState> = orchestrator.state

    private val _cloudConsent = MutableStateFlow(apiClient.cloudConsent)
    val cloudConsent: StateFlow<Boolean> = _cloudConsent.asStateFlow()

    private val _backendUrl = MutableStateFlow(apiClient.baseUrl)
    val backendUrl: StateFlow<String> = _backendUrl.asStateFlow()

    private val _apiKey = MutableStateFlow(apiClient.apiKey)
    val apiKey: StateFlow<String> = _apiKey.asStateFlow()

    private val _backendStatus = MutableStateFlow("")
    val backendStatus: StateFlow<String> = _backendStatus.asStateFlow()

    val whisperModelState: StateFlow<WhisperModelManager.ModelState> = whisperModelManager.state

    private val _onDeviceEnabled = MutableStateFlow(whisperModelManager.enabled)
    val onDeviceEnabled: StateFlow<Boolean> = _onDeviceEnabled.asStateFlow()

    init {
        viewModelScope.launch {
            playbackController.state
                .map { it.currentSong }
                .distinctUntilChanged { a, b -> a?.id == b?.id }
                .collect { song -> orchestrator.onSongChanged(song) }
        }
        viewModelScope.launch {
            playbackController.state
                .map { it.positionMs }
                .distinctUntilChanged()
                .collect { position -> orchestrator.onPosition(position) }
        }
    }

    fun setCloudConsent(enabled: Boolean) {
        apiClient.cloudConsent = enabled
        _cloudConsent.value = enabled
        orchestrator.retryCurrentSong()
    }

    fun setBackendUrl(url: String) {
        apiClient.baseUrl = url
        _backendUrl.value = apiClient.baseUrl
        orchestrator.retryCurrentSong()
    }

    fun setApiKey(key: String) {
        apiClient.apiKey = key
        _apiKey.value = apiClient.apiKey
        orchestrator.retryCurrentSong()
    }

    fun setOnDeviceEnabled(enabled: Boolean) {
        whisperModelManager.enabled = enabled
        _onDeviceEnabled.value = enabled
        if (enabled && !whisperModelManager.isModelReady()) {
            viewModelScope.launch { whisperModelManager.ensureModel() }
        }
        orchestrator.retryCurrentSong()
    }

    fun downloadWhisperModel() {
        viewModelScope.launch { whisperModelManager.ensureModel() }
    }

    fun checkBackendHealth() {
        viewModelScope.launch {
            _backendStatus.value = "Checking…"
            _backendStatus.value = apiClient.checkHealth()
        }
    }
}
