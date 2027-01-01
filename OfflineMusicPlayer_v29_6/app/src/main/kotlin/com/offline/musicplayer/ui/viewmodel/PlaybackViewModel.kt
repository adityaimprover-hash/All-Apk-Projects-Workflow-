package com.offline.musicplayer.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.offline.musicplayer.core.audio.controller.PlaybackController
import com.offline.musicplayer.core.data.repository.MusicRepository
import com.offline.musicplayer.core.model.PlaybackState
import com.offline.musicplayer.core.model.Song
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class PlaybackViewModel @Inject constructor(
    private val playbackController: PlaybackController,
    private val repository: MusicRepository
) : ViewModel() {

    val playbackState: StateFlow<PlaybackState> = playbackController.state
    private var hasAttemptedRestore = false

    fun playSongs(songs: List<Song>, startIndex: Int = 0) {
        playbackController.playSongs(songs, startIndex)
    }

    fun playNext(song: Song) {
        playbackController.playNext(song)
    }

    fun addToQueue(songs: List<Song>): Int {
        return playbackController.addToQueue(songs)
    }

    fun skipToQueueIndex(index: Int) {
        playbackController.skipToQueueIndex(index)
    }

    fun removeFromQueueAt(index: Int) {
        playbackController.removeFromQueueAt(index)
    }

    fun moveQueueItem(fromIndex: Int, toIndex: Int) {
        playbackController.moveQueueItem(fromIndex, toIndex)
    }

    fun clearQueue() {
        playbackController.clearQueue()
    }

    fun setRestartTrackThresholdMs(thresholdMs: Long) {
        playbackController.setRestartTrackThresholdMs(thresholdMs)
    }

    fun restoreLastPlaybackIfEnabled(enabled: Boolean) {
        if (!enabled || hasAttemptedRestore) return
        hasAttemptedRestore = true
        viewModelScope.launch {
            val snapshot = playbackController.readSavedSession() ?: return@launch
            val resolvedSongs = repository.getSongsByIds(snapshot.queueSongIds)
            if (resolvedSongs.isNotEmpty()) {
                playbackController.restoreSession(snapshot, resolvedSongs)
            }
        }
    }

    fun togglePlayPause() = playbackController.togglePlayPause()
    fun next() = playbackController.next()
    fun previous() = playbackController.previous()
    fun seekTo(positionMs: Long) = playbackController.seekTo(positionMs)
    fun toggleShuffle() = playbackController.toggleShuffle()
    fun cycleRepeatMode() = playbackController.cycleRepeatMode()
    fun clearError() = playbackController.clearError()
}
