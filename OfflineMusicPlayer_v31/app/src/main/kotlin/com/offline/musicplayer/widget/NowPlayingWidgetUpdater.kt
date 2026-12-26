package com.offline.musicplayer.widget

import android.appwidget.AppWidgetManager
import android.content.Context
import com.offline.musicplayer.core.audio.controller.PlaybackController
import com.offline.musicplayer.core.model.LyricsUiState
import com.offline.musicplayer.core.model.PlaybackState
import com.offline.musicplayer.lyrics.AutoLyricsOrchestrator
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Pushes RemoteViews updates to the "Now playing" widget whenever the song, play state,
 * lyric line or the progress percent changes.
 */
@Singleton
class NowPlayingWidgetUpdater @Inject constructor(
    @ApplicationContext private val context: Context,
    private val playbackController: PlaybackController,
    private val orchestrator: AutoLyricsOrchestrator
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var started = false

    fun start() {
        if (started) return
        started = true
        scope.launch {
            combine(playbackController.state, orchestrator.state) { p, l -> p to l }
                .distinctUntilChanged { old, new -> key(old.first, old.second) == key(new.first, new.second) }
                .collect { (playback, lyrics) -> render(playback, lyrics) }
        }
    }

    /** Forces one render (e.g. when the widget is added to the home screen). */
    fun refreshNow() {
        render(playbackController.state.value, orchestrator.state.value)
    }

    private fun key(playback: PlaybackState, lyrics: LyricsUiState): String {
        val duration = playback.durationMs.coerceAtLeast(1L)
        val percent = ((playback.positionMs.coerceIn(0L, duration) * 100) / duration).toInt()
        return "${playback.currentSong?.id}|${playback.isPlaying}|${lyrics.currentLineIndex}|$percent"
    }

    private fun render(playback: PlaybackState, lyrics: LyricsUiState) {
        val ids = NowPlayingWidgetProvider.widgetIds(context)
        if (ids.isEmpty()) return
        val views = WidgetRenderer.build(context, playback, lyrics)
        AppWidgetManager.getInstance(context).updateAppWidget(ids, views)
    }
}
