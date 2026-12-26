package com.offline.musicplayer.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.RemoteViews
import com.offline.musicplayer.MainActivity
import com.offline.musicplayer.R
import com.offline.musicplayer.core.model.PlaybackState
import com.offline.musicplayer.core.model.LyricsUiState
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent

/**
 * Home-screen "Now playing" widget with a live lyric line.
 * Lyrics come from the same automatic lyrics pipeline as the in-app player.
 */
class NowPlayingWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        WidgetEntryPointBridge.startAll(context)
        WidgetEntryPointBridge.updater(context).refreshNow()
    }

    override fun onEnabled(context: Context) {
        WidgetEntryPointBridge.startAll(context)
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        val controller = WidgetEntryPointBridge.playbackController(context)
        when (intent.action) {
            ACTION_PLAY_PAUSE -> controller.togglePlayPause()
            ACTION_NEXT -> controller.next()
            ACTION_PREV -> controller.previous()
        }
    }

    companion object {
        const val ACTION_PLAY_PAUSE = "com.offline.musicplayer.widget.ACTION_PLAY_PAUSE"
        const val ACTION_NEXT = "com.offline.musicplayer.widget.ACTION_NEXT"
        const val ACTION_PREV = "com.offline.musicplayer.widget.ACTION_PREV"

        fun widgetIds(context: Context): IntArray {
            val manager = AppWidgetManager.getInstance(context)
            return manager.getAppWidgetIds(ComponentName(context, NowPlayingWidgetProvider::class.java))
        }
    }
}

@EntryPoint
@InstallIn(SingletonComponent::class)
interface WidgetEntryPoint {
    fun playbackController(): com.offline.musicplayer.core.audio.controller.PlaybackController
    fun widgetUpdater(): NowPlayingWidgetUpdater
    fun lyricsObserver(): LyricsPlaybackObserver
}

object WidgetEntryPointBridge {
    private fun entry(context: Context): WidgetEntryPoint =
        EntryPointAccessors.fromApplication(context.applicationContext, WidgetEntryPoint::class.java)

    fun playbackController(context: Context) = entry(context).playbackController()
    fun updater(context: Context) = entry(context).widgetUpdater()
    fun observer(context: Context) = entry(context).lyricsObserver()

    fun startAll(context: Context) {
        observer(context).start()
        updater(context).start()
    }
}

/** Builds the RemoteViews for the widget from the current playback + lyrics state. */
object WidgetRenderer {

    fun build(
        context: Context,
        state: PlaybackState,
        lyrics: LyricsUiState
    ): RemoteViews {
        val views = RemoteViews(context.packageName, R.layout.widget_now_playing)
        val song = state.currentSong

        views.setTextViewText(
            R.id.widget_title,
            song?.title ?: "Offline Music Player"
        )
        views.setTextViewText(
            R.id.widget_artist,
            song?.displayArtist ?: "Play a song to see live lyrics"
        )

        val lyricLine = lyrics.lines.getOrNull(lyrics.currentLineIndex)?.text
            ?: when (lyrics.status) {
                com.offline.musicplayer.core.model.LyricsStatus.LOADING -> "Finding lyrics…"
                else -> ""
            }
        views.setTextViewText(R.id.widget_lyric_line, lyricLine)

        val duration = state.durationMs.coerceAtLeast(1L)
        val progress = ((state.positionMs.coerceIn(0L, duration) * 1000) / duration).toInt()
        views.setProgressBar(R.id.widget_progress, 1000, progress, false)

        views.setImageViewResource(
            R.id.widget_play_pause,
            if (state.isPlaying) R.drawable.ic_widget_pause else R.drawable.ic_widget_play
        )

        val artwork = song?.artworkPath?.let { WidgetArtwork.load(context, it) }
        if (artwork != null) {
            views.setImageViewBitmap(R.id.widget_artwork, artwork)
        } else {
            views.setImageViewResource(R.id.widget_artwork, R.drawable.ic_launcher_foreground)
        }

        views.setOnClickPendingIntent(R.id.widget_prev, actionIntent(context, NowPlayingWidgetProvider.ACTION_PREV))
        views.setOnClickPendingIntent(R.id.widget_next, actionIntent(context, NowPlayingWidgetProvider.ACTION_NEXT))
        views.setOnClickPendingIntent(R.id.widget_play_pause, actionIntent(context, NowPlayingWidgetProvider.ACTION_PLAY_PAUSE))

        val openApp = PendingIntent.getActivity(
            context,
            0,
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        views.setOnClickPendingIntent(R.id.widget_root, openApp)

        return views
    }

    private fun actionIntent(context: Context, action: String): PendingIntent {
        val intent = Intent(context, NowPlayingWidgetProvider::class.java).setAction(action)
        return PendingIntent.getBroadcast(
            context,
            action.hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }
}
