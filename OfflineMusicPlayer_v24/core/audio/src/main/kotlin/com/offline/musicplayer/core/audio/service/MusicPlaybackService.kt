package com.offline.musicplayer.core.audio.service

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaSession
import com.offline.musicplayer.core.audio.engine.IndependentAudioDataSource
import com.offline.musicplayer.core.audio.engine.IndependentRenderersFactory
import com.offline.musicplayer.core.audio.engine.PlaybackErrorBus
import com.offline.musicplayer.core.audio.spatial.SpatialAudioBridge
import com.offline.musicplayer.core.audio.spatial.SpatialAudioProcessor
import com.offline.musicplayer.core.audio.spatial.SpatialOutputRoute

@OptIn(UnstableApi::class)
class MusicPlaybackService : MediaLibraryService() {

    private var mediaLibrarySession: MediaLibrarySession? = null
    private var exoPlayer: ExoPlayer? = null
    private var spatialAudioProcessor: SpatialAudioProcessor? = null
    private var audioManager: AudioManager? = null
    private var audioDeviceCallback: AudioDeviceCallback? = null

    override fun onCreate() {
        super.onCreate()

        // Restore persisted Spatial Audio DSP configuration before creating the audio pipeline
        SpatialAudioBridge.initialize(applicationContext)
        val spatialProcessor = SpatialAudioProcessor()
        spatialAudioProcessor = spatialProcessor
        registerOutputRouteObserver()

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
        val renderersFactory = IndependentRenderersFactory(applicationContext, spatialProcessor)

        val player = ExoPlayer.Builder(applicationContext, renderersFactory)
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

    private fun registerOutputRouteObserver() {
        val manager = getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
        audioManager = manager
        updateCurrentAudioRoute(manager)

        val callback = object : AudioDeviceCallback() {
            override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) {
                updateCurrentAudioRoute(manager)
            }

            override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) {
                updateCurrentAudioRoute(manager)
            }
        }
        audioDeviceCallback = callback
        manager.registerAudioDeviceCallback(callback, Handler(Looper.getMainLooper()))
    }

    private fun updateCurrentAudioRoute(manager: AudioManager) {
        val outputs = manager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        val route = when {
            outputs.any {
                it.type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES ||
                    it.type == AudioDeviceInfo.TYPE_WIRED_HEADSET
            } -> SpatialOutputRoute.HEADPHONES
            outputs.any {
                it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                    it.type == AudioDeviceInfo.TYPE_BLE_HEADSET ||
                    it.type == AudioDeviceInfo.TYPE_BLE_SPEAKER
            } -> SpatialOutputRoute.BLUETOOTH
            outputs.any {
                it.type == AudioDeviceInfo.TYPE_USB_HEADSET ||
                    it.type == AudioDeviceInfo.TYPE_USB_DEVICE
            } -> SpatialOutputRoute.USB
            outputs.any { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER } -> SpatialOutputRoute.SPEAKER
            else -> SpatialOutputRoute.UNKNOWN
        }
        SpatialAudioBridge.updateOutputRoute(route)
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
        audioDeviceCallback?.let { cb ->
            audioManager?.unregisterAudioDeviceCallback(cb)
        }
        audioDeviceCallback = null
        audioManager = null

        mediaLibrarySession?.release()
        mediaLibrarySession = null
        exoPlayer?.release()
        exoPlayer = null
        spatialAudioProcessor?.release()
        spatialAudioProcessor = null
        super.onDestroy()
    }
}
