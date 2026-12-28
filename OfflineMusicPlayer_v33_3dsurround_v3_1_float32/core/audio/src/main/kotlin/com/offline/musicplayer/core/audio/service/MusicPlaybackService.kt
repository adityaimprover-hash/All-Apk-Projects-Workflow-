package com.offline.musicplayer.core.audio.service

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes as PlatformAudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.AudioPlaybackConfiguration
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaSession
import com.offline.musicplayer.core.audio.engine.FloatOutputRuntimeVerifier
import com.offline.musicplayer.core.audio.engine.IndependentAudioDataSource
import com.offline.musicplayer.core.audio.engine.IndependentRenderersFactory
import com.offline.musicplayer.core.audio.engine.PlaybackErrorBus
import com.offline.musicplayer.core.audio.effects.SoundEffectsBridge
import com.offline.musicplayer.core.audio.effects.SoundEffectsProcessor
import com.offline.musicplayer.core.audio.spatial.SpatialAudioBridge
import com.offline.musicplayer.core.audio.spatial.SpatialAudioProcessor
import com.offline.musicplayer.core.audio.spatial.SpatialOutputRoute

@OptIn(UnstableApi::class)
class MusicPlaybackService : MediaLibraryService() {

    private var mediaLibrarySession: MediaLibrarySession? = null
    private var exoPlayer: ExoPlayer? = null
    private var spatialAudioProcessor: SpatialAudioProcessor? = null
    private var soundEffectsProcessor: SoundEffectsProcessor? = null
    private var audioManager: AudioManager? = null
    private var audioDeviceCallback: AudioDeviceCallback? = null
    private var audioPlaybackCallback: AudioManager.AudioPlaybackCallback? = null

    private val mediaPlatformAttributes: PlatformAudioAttributes by lazy {
        PlatformAudioAttributes.Builder()
            .setUsage(PlatformAudioAttributes.USAGE_MEDIA)
            .setContentType(PlatformAudioAttributes.CONTENT_TYPE_MUSIC)
            .build()
    }

    override fun onCreate() {
        super.onCreate()

        SpatialAudioBridge.initialize(applicationContext)
        SoundEffectsBridge.initialize(applicationContext)
        val spatialProcessor = SpatialAudioProcessor(appContext = applicationContext, alwaysOutputFloatToDownstream = true)
        spatialAudioProcessor = spatialProcessor
        val sfxProcessor = SoundEffectsProcessor()
        soundEffectsProcessor = sfxProcessor
        registerOutputRouteObservers()

        val audioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .build()

        val extractorsFactory = DefaultExtractorsFactory()
            .setConstantBitrateSeekingEnabled(true)

        val dataSourceFactory = IndependentAudioDataSource.Factory(applicationContext)
        val mediaSourceFactory = DefaultMediaSourceFactory(dataSourceFactory, extractorsFactory)
        val renderersFactory = IndependentRenderersFactory(applicationContext, spatialProcessor, sfxProcessor)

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

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                audioManager?.let { updateCurrentAudioRoute(it) }
            }
        })

        // Runtime AudioTrack verification via Media3's official AnalyticsListener:
        // confirms the ACTUAL encoding opened on the Android AudioTrack (never assumed from getMinBufferSize probe).
        player.addAnalyticsListener(object : AnalyticsListener {
            override fun onAudioTrackInitialized(
                eventTime: AnalyticsListener.EventTime,
                audioTrackConfig: AudioSink.AudioTrackConfig
            ) {
                FloatOutputRuntimeVerifier.onAudioTrackInitialized(
                    encoding = audioTrackConfig.encoding,
                    sampleRateHz = audioTrackConfig.sampleRate,
                    channelConfig = audioTrackConfig.channelConfig,
                    bufferSizeBytes = audioTrackConfig.bufferSize
                )
            }

            override fun onAudioTrackReleased(
                eventTime: AnalyticsListener.EventTime,
                audioTrackConfig: AudioSink.AudioTrackConfig
            ) {
                FloatOutputRuntimeVerifier.onAudioTrackReleased()
            }

            override fun onAudioSinkError(
                eventTime: AnalyticsListener.EventTime,
                audioSinkError: Exception
            ) {
                FloatOutputRuntimeVerifier.onAudioSinkError(audioSinkError)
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

    private fun registerOutputRouteObservers() {
        val manager = getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
        audioManager = manager
        val mainHandler = Handler(Looper.getMainLooper())
        updateCurrentAudioRoute(manager)

        val devCallback = object : AudioDeviceCallback() {
            override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) {
                updateCurrentAudioRoute(manager)
            }

            override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) {
                updateCurrentAudioRoute(manager)
            }
        }
        audioDeviceCallback = devCallback
        manager.registerAudioDeviceCallback(devCallback, mainHandler)

        val playbackCb = object : AudioManager.AudioPlaybackCallback() {
            override fun onPlaybackConfigChanged(configs: MutableList<AudioPlaybackConfiguration>?) {
                updateCurrentAudioRoute(manager, configs)
            }
        }
        audioPlaybackCallback = playbackCb
        manager.registerAudioPlaybackCallback(playbackCb, mainHandler)
    }

    /**
     * Determines the ACTUAL active playback output route without ever guessing from all connected devices:
     *   1. API 30+: Active media playback session's `AudioPlaybackConfiguration.audioDeviceInfo`.
     *   2. API 33+: `AudioManager.getAudioDevicesForAttributes(USAGE_MEDIA / CONTENT_TYPE_MUSIC)`.
     *   3. If neither authoritative API returns a route, reports [SpatialOutputRoute.UNKNOWN]
     *      ("Unknown / System Output") rather than classifying unrelated connected devices as active.
     */
    private fun updateCurrentAudioRoute(
        manager: AudioManager,
        callbackConfigs: List<AudioPlaybackConfiguration>? = null
    ) {
        // 1. Authoritative active playback track device (API 30+)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val configs = callbackConfigs ?: runCatching { manager.activePlaybackConfigurations }.getOrDefault(emptyList())
            val activeMediaDevice = configs
                .filter { it.audioAttributes.usage == PlatformAudioAttributes.USAGE_MEDIA }
                .mapNotNull { runCatching { it.audioDeviceInfo }.getOrNull() }
                .firstOrNull()
            if (activeMediaDevice != null) {
                val route = classifyDevice(activeMediaDevice)
                if (route != SpatialOutputRoute.UNKNOWN) {
                    SpatialAudioBridge.updateOutputRoute(route, "Active Playback Session (AudioPlaybackConfiguration)")
                    return
                }
            }
        }

        // 2. Authoritative media policy routing query (API 33+)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val routedDevices = runCatching {
                manager.getAudioDevicesForAttributes(mediaPlatformAttributes)
            }.getOrDefault(emptyList())
            val resolved = routedDevices
                .asSequence()
                .map { classifyDevice(it) }
                .firstOrNull { it != SpatialOutputRoute.UNKNOWN }
            if (resolved != null) {
                SpatialAudioBridge.updateOutputRoute(resolved, "System Media Routing (getAudioDevicesForAttributes)")
                return
            }
        }

        // 3. Do NOT fall back to AudioManager.getDevices(GET_DEVICES_OUTPUTS) (connected != active).
        SpatialAudioBridge.updateOutputRoute(
            SpatialOutputRoute.UNKNOWN,
            "Undetermined (no authoritative active playback route reported)"
        )
    }

    private fun classifyDevice(dev: AudioDeviceInfo): SpatialOutputRoute {
        return when (dev.type) {
            AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
            AudioDeviceInfo.TYPE_WIRED_HEADSET -> SpatialOutputRoute.WIRED_HEADPHONES
            AudioDeviceInfo.TYPE_USB_HEADSET,
            AudioDeviceInfo.TYPE_USB_DEVICE -> SpatialOutputRoute.USB_HEADPHONES
            AudioDeviceInfo.TYPE_BLE_SPEAKER -> SpatialOutputRoute.BLUETOOTH_SPEAKER
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
            AudioDeviceInfo.TYPE_BLE_HEADSET -> {
                val name = dev.productName?.toString().orEmpty().lowercase()
                if (name.contains("speaker") || name.contains("soundbar") || name.contains("boombox")) {
                    SpatialOutputRoute.BLUETOOTH_SPEAKER
                } else {
                    SpatialOutputRoute.BLUETOOTH_HEADPHONES
                }
            }
            AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> SpatialOutputRoute.BUILT_IN_SPEAKER
            else -> SpatialOutputRoute.UNKNOWN
        }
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
        audioPlaybackCallback?.let { cb ->
            audioManager?.unregisterAudioPlaybackCallback(cb)
        }
        audioDeviceCallback = null
        audioPlaybackCallback = null
        audioManager = null

        mediaLibrarySession?.release()
        mediaLibrarySession = null
        exoPlayer?.release()
        exoPlayer = null
        spatialAudioProcessor?.release()
        spatialAudioProcessor = null
        soundEffectsProcessor?.release()
        soundEffectsProcessor = null
        super.onDestroy()
    }
}
