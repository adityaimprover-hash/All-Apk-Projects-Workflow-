package com.offline.musicplayer.widget

import com.offline.musicplayer.core.audio.controller.PlaybackController
import com.offline.musicplayer.lyrics.AutoLyricsOrchestrator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

/**
 * App-scope driver for the automatic lyrics pipeline. It keeps the lyrics state updated even
 * when no player screen is open, so the home-screen widget can show the live lyric line.
 */
@Singleton
class LyricsPlaybackObserver @Inject constructor(
    private val playbackController: PlaybackController,
    private val orchestrator: AutoLyricsOrchestrator
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var started = false

    fun start() {
        if (started) return
        started = true
        scope.launch {
            playbackController.state
                .map { it.currentSong }
                .distinctUntilChanged { a, b -> a?.id == b?.id }
                .collect { song -> orchestrator.onSongChanged(song) }
        }
        scope.launch {
            playbackController.state
                .map { it.positionMs }
                .distinctUntilChanged()
                .collect { position -> orchestrator.onPosition(position) }
        }
    }
}
