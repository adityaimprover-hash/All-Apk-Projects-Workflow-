package com.offline.musicplayer.ui.viewmodel

import androidx.lifecycle.ViewModel
import com.offline.musicplayer.core.audio.controller.PlaybackController
import com.offline.musicplayer.core.model.PlaybackState
import com.offline.musicplayer.core.model.Song
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.StateFlow
import javax.inject.Inject

@HiltViewModel
class PlaybackViewModel @Inject constructor(
    private val playbackController: PlaybackController
) : ViewModel() {

    val playbackState: StateFlow<PlaybackState> = playbackController.state

    fun playSongs(songs: List<Song>, startIndex: Int = 0) {
        playbackController.playSongs(songs, startIndex)
    }

    fun togglePlayPause() = playbackController.togglePlayPause()
    fun next() = playbackController.next()
    fun previous() = playbackController.previous()
    fun seekTo(positionMs: Long) = playbackController.seekTo(positionMs)
    fun toggleShuffle() = playbackController.toggleShuffle()
    fun cycleRepeatMode() = playbackController.cycleRepeatMode()
    fun clearError() = playbackController.clearError()
}
