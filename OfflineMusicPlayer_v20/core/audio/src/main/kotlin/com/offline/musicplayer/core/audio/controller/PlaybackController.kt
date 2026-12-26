package com.offline.musicplayer.core.audio.controller

import android.content.ComponentName
import android.content.Context
import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.offline.musicplayer.core.audio.engine.PlaybackErrorBus
import com.offline.musicplayer.core.audio.service.MusicPlaybackService
import com.offline.musicplayer.core.model.PlaybackState
import com.offline.musicplayer.core.model.RepeatMode
import com.offline.musicplayer.core.model.Song
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.guava.await
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class PlaybackController @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _state = MutableStateFlow(PlaybackState())
    val state: StateFlow<PlaybackState> = _state.asStateFlow()

    private var controller: MediaController? = null
    private var progressJob: Job? = null
    private var currentQueue: List<Song> = emptyList()
    private var onTrackStartedCallback: ((Long) -> Unit)? = null

    init {
        connectController()
        observeErrors()
    }

    fun setOnTrackStartedListener(listener: (Long) -> Unit) {
        onTrackStartedCallback = listener
    }

    private fun observeErrors() {
        scope.launch {
            PlaybackErrorBus.errors.collect { err ->
                _state.update { it.copy(errorMessage = err.message) }
            }
        }
    }

    private fun connectController() {
        scope.launch {
            try {
                val token = SessionToken(context, ComponentName(context, MusicPlaybackService::class.java))
                val mediaController = MediaController.Builder(context, token).buildAsync().await()
                controller = mediaController
                mediaController.addListener(playerListener)
                syncFromPlayer(mediaController)
                startProgressLoop()
            } catch (e: Exception) {
                _state.update { it.copy(errorMessage = "Could not connect playback service: ${e.message}") }
            }
        }
    }

    private val playerListener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            controller?.let { syncFromPlayer(it) }
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            controller?.let { player ->
                syncFromPlayer(player)
                val songId = mediaItem?.mediaId?.toLongOrNull()
                if (songId != null) {
                    onTrackStartedCallback?.invoke(songId)
                }
            }
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            controller?.let { syncFromPlayer(it) }
        }

        override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {
            controller?.let { syncFromPlayer(it) }
        }

        override fun onRepeatModeChanged(repeatMode: Int) {
            controller?.let { syncFromPlayer(it) }
        }
    }

    fun playSongs(songs: List<Song>, startIndex: Int = 0) {
        if (songs.isEmpty()) return
        val safeIndex = startIndex.coerceIn(0, songs.lastIndex)
        currentQueue = songs

        val player = controller ?: run {
            connectController()
            return
        }

        val items = songs.map { it.toMediaItem() }
        player.setMediaItems(items, safeIndex, 0L)
        player.prepare()
        player.play()
        _state.update { it.copy(errorMessage = null) }
        syncFromPlayer(player)
        onTrackStartedCallback?.invoke(songs[safeIndex].id)
    }

    fun togglePlayPause() {
        val player = controller ?: return
        if (player.isPlaying) {
            player.pause()
        } else {
            player.play()
        }
    }

    fun next() {
        val player = controller ?: return
        if (player.hasNextMediaItem()) {
            player.seekToNextMediaItem()
        }
    }

    fun previous() {
        val player = controller ?: return
        if (player.currentPosition > 3000L) {
            player.seekTo(0L)
        } else if (player.hasPreviousMediaItem()) {
            player.seekToPreviousMediaItem()
        } else {
            player.seekTo(0L)
        }
    }

    fun seekTo(positionMs: Long) {
        val player = controller ?: return
        val clamped = positionMs.coerceAtLeast(0L)
        player.seekTo(clamped)
        _state.update { it.copy(positionMs = clamped) }
    }

    fun toggleShuffle() {
        val player = controller ?: return
        player.shuffleModeEnabled = !player.shuffleModeEnabled
    }

    fun cycleRepeatMode() {
        val player = controller ?: return
        player.repeatMode = when (player.repeatMode) {
            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_OFF
        }
    }

    fun clearError() {
        _state.update { it.copy(errorMessage = null) }
    }

    fun updateSongFavoriteInQueue(songId: Long, isFavorite: Boolean) {
        currentQueue = currentQueue.map { song ->
            if (song.id == songId) song.copy(isFavorite = isFavorite) else song
        }
        _state.update { s ->
            s.copy(
                queue = currentQueue,
                currentSong = s.currentSong?.let { cur ->
                    if (cur.id == songId) cur.copy(isFavorite = isFavorite) else cur
                }
            )
        }
    }

    fun removeSongFromQueue(songId: Long) {
        val idx = currentQueue.indexOfFirst { it.id == songId }
        if (idx >= 0) {
            currentQueue = currentQueue.filterNot { it.id == songId }
            controller?.removeMediaItem(idx)
            controller?.let { syncFromPlayer(it) }
        }
    }

    private fun startProgressLoop() {
        progressJob?.cancel()
        progressJob = scope.launch {
            while (isActive) {
                val player = controller
                if (player != null && player.isPlaying) {
                    val pos = player.currentPosition.coerceAtLeast(0L)
                    val dur = player.duration.takeIf { it > 0L }
                        ?: _state.value.currentSong?.durationMs
                        ?: 0L
                    _state.update { it.copy(positionMs = pos, durationMs = dur) }
                }
                delay(400L)
            }
        }
    }

    private fun syncFromPlayer(player: Player) {
        val idx = player.currentMediaItemIndex
        val currentId = player.currentMediaItem?.mediaId?.toLongOrNull()
        val matchedSong = currentQueue.firstOrNull { it.id == currentId }
            ?: currentQueue.getOrNull(idx)

        val repeat = when (player.repeatMode) {
            Player.REPEAT_MODE_ALL -> RepeatMode.ALL
            Player.REPEAT_MODE_ONE -> RepeatMode.ONE
            else -> RepeatMode.OFF
        }

        val duration = player.duration.takeIf { it > 0L } ?: matchedSong?.durationMs ?: 0L

        _state.update { prev ->
            prev.copy(
                currentSong = matchedSong,
                queue = currentQueue,
                currentIndex = idx,
                isPlaying = player.isPlaying,
                positionMs = player.currentPosition.coerceAtLeast(0L),
                durationMs = duration,
                shuffleEnabled = player.shuffleModeEnabled,
                repeatMode = repeat
            )
        }
    }

    private fun Song.toMediaItem(): MediaItem {
        val artworkUri = artworkPath?.takeIf { it.isNotBlank() }?.let { Uri.fromFile(File(it)) }
        val metadata = MediaMetadata.Builder()
            .setTitle(title)
            .setArtist(displayArtist)
            .setAlbumTitle(displayAlbum)
            .setArtworkUri(artworkUri)
            .build()

        return MediaItem.Builder()
            .setMediaId(id.toString())
            .setUri(Uri.parse(contentUri))
            .setMediaMetadata(metadata)
            .build()
    }
}
