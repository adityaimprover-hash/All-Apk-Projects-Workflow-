package com.offline.musicplayer.core.audio.service

import android.app.PendingIntent
import android.content.Intent
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.wav.WavExtractor
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaSession
import com.offline.musicplayer.core.audio.engine.IndependentAudioDataSource
import com.offline.musicplayer.core.audio.engine.IndependentRenderersFactory
import com.offline.musicplayer.core.audio.engine.PlaybackErrorBus

@OptIn(UnstableApi::class)
class MusicPlaybackService : MediaLibraryService() {

    private var mediaLibrarySession: MediaLibrarySession? = null
    private var exoPlayer: ExoPlayer? = null

    override fun onCreate() {
        super.onCreate()

        val audioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .build()

        // IndependentAudioDataSource outputs raw PCM behind a RIFF/WAVE header so ExoPlayer
        // receives uncompressed PCM directly from FFmpeg / TinySoundFont without MediaCodec decoding.
        val extractorsFactory = DefaultExtractorsFactory()
            .setConstantBitrateSeekingEnabled(true)

        val dataSourceFactory = IndependentAudioDataSource.Factory(applicationContext)
        val mediaSourceFactory = DefaultMediaSourceFactory(dataSourceFactory, extractorsFactory)
        val renderersFactory = IndependentRenderersFactory(applicationContext)

        // Keep the decode-ahead buffer short. The default (50 s) makes FFmpeg decode the
        // whole track as fast as the CPU allows right after pressing play, which pegs every
        // core on an old armv7 phone and heats it up. 10-20 s is plenty for a local file.
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                /* minBufferMs = */ 10_000,
                /* maxBufferMs = */ 20_000,
                /* bufferForPlaybackMs = */ 1_000,
                /* bufferForPlaybackAfterRebufferMs = */ 2_000
            )
            .build()

        val player = ExoPlayer.Builder(applicationContext, renderersFactory)
            .setLoadControl(loadControl)
            .setMediaSourceFactory(mediaSourceFactory)
            .setAudioAttributes(audioAttributes, /* handleAudioFocus = */ true)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_LOCAL)
            .setPauseAtEndOfMediaItems(false)
            .build()

        player.addListener(object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                val uri = player.currentMediaItem?.localConfiguration?.uri?.toString()
                PlaybackErrorBus.emit(PlaybackErrorBus.mapPlaybackException(error, uri))
            }
        })

        exoPlayer = player

        val launchIntent = packageManager.getLaunchIntentForPackage(packageName)
        val sessionActivityIntent = launchIntent?.let {
            PendingIntent.getActivity(
                this,
                0,
                it,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }

        val sessionBuilder = MediaLibrarySession.Builder(
            this,
            player,
            object : MediaLibrarySession.Callback {}
        )
        if (sessionActivityIntent != null) {
            sessionBuilder.setSessionActivity(sessionActivityIntent)
        }

        mediaLibrarySession = sessionBuilder.build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibrarySession? {
        return mediaLibrarySession
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = mediaLibrarySession?.player
        if (player == null || !player.playWhenReady || player.mediaItemCount == 0) {
            stopSelf()
        }
    }

    override fun onDestroy() {
        mediaLibrarySession?.release()
        mediaLibrarySession = null
        exoPlayer?.release()
        exoPlayer = null
        super.onDestroy()
    }
}
