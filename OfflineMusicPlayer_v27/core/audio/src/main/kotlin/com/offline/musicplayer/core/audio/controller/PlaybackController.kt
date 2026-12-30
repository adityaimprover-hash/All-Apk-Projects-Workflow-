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

data class PlaybackSessionSnapshot(
    val queueSongIds: List<Long>,
    val currentSongId: Long,
    val positionMs: Long,
    val shuffleEnabled: Boolean,
    val repeatMode: RepeatMode
)

@Singleton
class PlaybackController @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val prefs by lazy {
        context.applicationContext.getSharedPreferences(SESSION_PREFS, Context.MODE_PRIVATE)
    }

    private val _state = MutableStateFlow(PlaybackState())
    val state: StateFlow<PlaybackState> = _state.asStateFlow()

    private var controller: MediaController? = null
    private var isConnecting: Boolean = false
    private var progressJob: Job? = null
    private var currentQueue: List<Song> = emptyList()
    private var onTrackStartedCallback: ((Long) -> Unit)? = null
    private var restartTrackThresholdMs: Long = 3_000L

    private data class PendingPlayRequest(
        val songs: List<Song>,
        val startIndex: Int,
        val startPositionMs: Long,
        val autoPlay: Boolean,
        val shuffleEnabled: Boolean? = null,
        val repeatMode: RepeatMode? = null
    )

    private var pendingPlayRequest: PendingPlayRequest? = null
    private var lastPersistedPositionMs: Long = -1L

    init {
        connectController()
        observeErrors()
    }

    fun setOnTrackStartedListener(listener: (Long) -> Unit) {
        onTrackStartedCallback = listener
    }

    fun setRestartTrackThresholdMs(thresholdMs: Long) {
        restartTrackThresholdMs = thresholdMs.coerceAtLeast(0L)
    }

    fun readSavedSession(): PlaybackSessionSnapshot? {
        val rawIds = prefs.getString(KEY_QUEUE_IDS, null).orEmpty()
        if (rawIds.isBlank()) return null
        val queueIds = rawIds.split(",").mapNotNull { it.trim().toLongOrNull() }
        if (queueIds.isEmpty()) return null
        val currentId = prefs.getLong(KEY_CURRENT_SONG_ID, queueIds.first())
        val posMs = prefs.getLong(KEY_POSITION_MS, 0L).coerceAtLeast(0L)
        val shuffle = prefs.getBoolean(KEY_SHUFFLE, false)
        val repeat = RepeatMode.entries.firstOrNull {
            it.name == prefs.getString(KEY_REPEAT_MODE, RepeatMode.OFF.name)
        } ?: RepeatMode.OFF
        return PlaybackSessionSnapshot(
            queueSongIds = queueIds,
            currentSongId = currentId,
            positionMs = posMs,
            shuffleEnabled = shuffle,
            repeatMode = repeat
        )
    }

    fun restoreSession(snapshot: PlaybackSessionSnapshot, resolvedQueue: List<Song>) {
        if (resolvedQueue.isEmpty()) return
        if (currentQueue.isNotEmpty() || _state.value.currentSong != null) return

        val startIndex = resolvedQueue.indexOfFirst { it.id == snapshot.currentSongId }
            .takeIf { it >= 0 } ?: 0
        val startSong = resolvedQueue[startIndex]
        val clampedPos = if (startSong.durationMs > 0L) {
            snapshot.positionMs.coerceIn(0L, startSong.durationMs)
        } else {
            snapshot.positionMs.coerceAtLeast(0L)
        }

        currentQueue = resolvedQueue
        val request = PendingPlayRequest(
            songs = resolvedQueue,
            startIndex = startIndex,
            startPositionMs = clampedPos,
            autoPlay = false,
            shuffleEnabled = snapshot.shuffleEnabled,
            repeatMode = snapshot.repeatMode
        )

        val player = controller
        if (player == null) {
            pendingPlayRequest = request
            _state.update {
                it.copy(
                    currentSong = startSong,
                    queue = resolvedQueue,
                    currentIndex = startIndex,
                    isPlaying = false,
                    positionMs = clampedPos,
                    durationMs = startSong.durationMs,
                    shuffleEnabled = snapshot.shuffleEnabled,
                    repeatMode = snapshot.repeatMode
                )
            }
            connectController()
            return
        }

        applyPlayRequest(player, request)
    }

    private fun observeErrors() {
        scope.launch {
            PlaybackErrorBus.errors.collect { err ->
                _state.update { it.copy(errorMessage = err.message) }
            }
        }
    }

    private fun connectController() {
        if (isConnecting || controller != null) return
        isConnecting = true
        scope.launch {
            try {
                val token = SessionToken(context, ComponentName(context, MusicPlaybackService::class.java))
                val mediaController = MediaController.Builder(context, token).buildAsync().await()
                controller = mediaController
                mediaController.addListener(playerListener)
                val pending = pendingPlayRequest
                if (pending != null) {
                    pendingPlayRequest = null
                    applyPlayRequest(mediaController, pending)
                } else {
                    syncFromPlayer(mediaController)
                }
                startProgressLoop()
            } catch (e: Exception) {
                _state.update { it.copy(errorMessage = "Could not connect playback service: ${e.message}") }
            } finally {
                isConnecting = false
            }
        }
    }

    private val playerListener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            controller?.let {
                syncFromPlayer(it)
                if (!isPlaying) persistCurrentSession()
            }
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            controller?.let { player ->
                syncFromPlayer(player)
                persistCurrentSession()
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
            controller?.let {
                syncFromPlayer(it)
                persistCurrentSession()
            }
        }

        override fun onRepeatModeChanged(repeatMode: Int) {
            controller?.let {
                syncFromPlayer(it)
                persistCurrentSession()
            }
        }
    }

    fun playSongs(songs: List<Song>, startIndex: Int = 0) {
        if (songs.isEmpty()) return
        val safeIndex = startIndex.coerceIn(0, songs.lastIndex)
        currentQueue = songs

        val request = PendingPlayRequest(
            songs = songs,
            startIndex = safeIndex,
            startPositionMs = 0L,
            autoPlay = true
        )

        val player = controller
        if (player == null) {
            pendingPlayRequest = request
            connectController()
            return
        }

        applyPlayRequest(player, request)
    }

    private fun applyPlayRequest(player: MediaController, request: PendingPlayRequest) {
        val items = request.songs.map { it.toMediaItem() }
        player.setMediaItems(items, request.startIndex, request.startPositionMs)
        request.shuffleEnabled?.let { player.shuffleModeEnabled = it }
        request.repeatMode?.let { mode ->
            player.repeatMode = when (mode) {
                RepeatMode.ALL -> Player.REPEAT_MODE_ALL
                RepeatMode.ONE -> Player.REPEAT_MODE_ONE
                RepeatMode.OFF -> Player.REPEAT_MODE_OFF
            }
        }
        player.prepare()
        if (request.autoPlay) {
            player.play()
        } else {
            player.pause()
        }
        _state.update { it.copy(errorMessage = null) }
        syncFromPlayer(player)
        persistCurrentSession()
        if (request.autoPlay) {
            onTrackStartedCallback?.invoke(request.songs[request.startIndex].id)
        }
    }

    fun playNext(song: Song): Boolean {
        if (currentQueue.isEmpty() || controller == null) {
            playSongs(listOf(song), 0)
            return true
        }
        val player = controller ?: return false
        val insertIndex = (player.currentMediaItemIndex + 1).coerceIn(0, currentQueue.size)
        val updated = currentQueue.toMutableList()
        updated.add(insertIndex, song)
        currentQueue = updated
        player.addMediaItem(insertIndex, song.toMediaItem())
        syncFromPlayer(player)
        persistCurrentSession()
        return true
    }

    fun addToQueue(songs: List<Song>): Int {
        if (songs.isEmpty()) return 0
        if (currentQueue.isEmpty() || controller == null) {
            playSongs(songs, 0)
            return songs.size
        }
        val player = controller ?: return 0
        currentQueue = currentQueue + songs
        player.addMediaItems(songs.map { it.toMediaItem() })
        syncFromPlayer(player)
        persistCurrentSession()
        return songs.size
    }

    fun skipToQueueIndex(index: Int) {
        val player = controller ?: return
        if (index !in currentQueue.indices) return
        player.seekToDefaultPosition(index)
        if (!player.isPlaying) {
            player.play()
        }
        syncFromPlayer(player)
        persistCurrentSession()
    }

    fun removeFromQueueAt(index: Int) {
        val player = controller ?: return
        if (index !in currentQueue.indices) return
        val mutable = currentQueue.toMutableList()
        mutable.removeAt(index)
        currentQueue = mutable
        if (index < player.mediaItemCount) {
            player.removeMediaItem(index)
        }
        if (currentQueue.isEmpty()) {
            player.stop()
            player.clearMediaItems()
            clearSavedSession()
        }
        syncFromPlayer(player)
        if (currentQueue.isNotEmpty()) persistCurrentSession()
    }

    fun moveQueueItem(fromIndex: Int, toIndex: Int) {
        val player = controller ?: return
        if (fromIndex !in currentQueue.indices || toIndex !in currentQueue.indices || fromIndex == toIndex) return
        val mutable = currentQueue.toMutableList()
        val moved = mutable.removeAt(fromIndex)
        mutable.add(toIndex, moved)
        currentQueue = mutable
        if (fromIndex < player.mediaItemCount && toIndex < player.mediaItemCount) {
            player.moveMediaItem(fromIndex, toIndex)
        }
        syncFromPlayer(player)
        persistCurrentSession()
    }

    fun clearQueue() {
        pendingPlayRequest = null
        currentQueue = emptyList()
        controller?.let { player ->
            player.stop()
            player.clearMediaItems()
            syncFromPlayer(player)
        } ?: _state.update {
            it.copy(currentSong = null, queue = emptyList(), currentIndex = -1, isPlaying = false, positionMs = 0L, durationMs = 0L)
        }
        clearSavedSession()
    }

    fun togglePlayPause() {
        val player = controller ?: run {
            connectController()
            return
        }
        if (player.mediaItemCount == 0 && currentQueue.isNotEmpty()) {
            playSongs(currentQueue, _state.value.currentIndex.coerceAtLeast(0))
            return
        }
        if (player.isPlaying) {
            player.pause()
        } else {
            if (player.playbackState == Player.STATE_ENDED && player.mediaItemCount > 0) {
                player.seekTo(0, 0L)
            }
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
        if (restartTrackThresholdMs > 0L && player.currentPosition > restartTrackThresholdMs) {
            player.seekTo(0L)
            _state.update { it.copy(positionMs = 0L) }
        } else if (player.hasPreviousMediaItem()) {
            player.seekToPreviousMediaItem()
        } else {
            player.seekTo(0L)
            _state.update { it.copy(positionMs = 0L) }
        }
    }

    fun seekTo(positionMs: Long) {
        val player = controller ?: return
        val maxDur = player.duration.takeIf { it > 0L } ?: _state.value.durationMs
        val clamped = if (maxDur > 0L) positionMs.coerceIn(0L, maxDur) else positionMs.coerceAtLeast(0L)
        player.seekTo(clamped)
        _state.update { it.copy(positionMs = clamped) }
        persistCurrentSession()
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
        removeSongsFromQueue(listOf(songId))
    }

    fun removeSongsFromQueue(songIds: List<Long>) {
        if (songIds.isEmpty()) return
        val idSet = songIds.toSet()
        val hadAny = currentQueue.any { it.id in idSet }
        if (!hadAny) return

        currentQueue = currentQueue.filterNot { it.id in idSet }
        val player = controller
        if (player != null) {
            val idStrings = idSet.map { it.toString() }.toSet()
            for (i in (player.mediaItemCount - 1) downTo 0) {
                if (player.getMediaItemAt(i).mediaId in idStrings) {
                    player.removeMediaItem(i)
                }
            }
            if (currentQueue.isEmpty()) {
                player.stop()
                player.clearMediaItems()
                clearSavedSession()
            }
            syncFromPlayer(player)
            if (currentQueue.isNotEmpty()) persistCurrentSession()
        } else {
            _state.update { prev ->
                prev.copy(
                    queue = currentQueue,
                    currentSong = prev.currentSong?.takeUnless { it.id in idSet }
                )
            }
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
                    if (kotlin.math.abs(pos - lastPersistedPositionMs) >= 5_000L) {
                        persistCurrentSession()
                    }
                }
                delay(400L)
            }
        }
    }

    private fun syncFromPlayer(player: Player) {
        if (currentQueue.isEmpty() || player.mediaItemCount == 0) {
            _state.update { prev ->
                prev.copy(
                    currentSong = null,
                    queue = emptyList(),
                    currentIndex = -1,
                    isPlaying = false,
                    positionMs = 0L,
                    durationMs = 0L
                )
            }
            return
        }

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
                currentIndex = idx.coerceIn(0, currentQueue.lastIndex),
                isPlaying = player.isPlaying,
                positionMs = player.currentPosition.coerceAtLeast(0L),
                durationMs = duration,
                shuffleEnabled = player.shuffleModeEnabled,
                repeatMode = repeat
            )
        }
    }

    private fun persistCurrentSession() {
        val stateVal = _state.value
        val song = stateVal.currentSong ?: return
        if (currentQueue.isEmpty()) return
        lastPersistedPositionMs = stateVal.positionMs
        val queueToSave = if (currentQueue.size <= 250) {
            currentQueue
        } else {
            val curIdx = currentQueue.indexOfFirst { it.id == song.id }.coerceAtLeast(0)
            val start = (curIdx - 50).coerceAtLeast(0)
            val end = (start + 250).coerceAtMost(currentQueue.size)
            currentQueue.subList(start, end)
        }
        prefs.edit()
            .putString(KEY_QUEUE_IDS, queueToSave.joinToString(",") { it.id.toString() })
            .putLong(KEY_CURRENT_SONG_ID, song.id)
            .putLong(KEY_POSITION_MS, stateVal.positionMs)
            .putBoolean(KEY_SHUFFLE, stateVal.shuffleEnabled)
            .putString(KEY_REPEAT_MODE, stateVal.repeatMode.name)
            .apply()
    }

    private fun clearSavedSession() {
        lastPersistedPositionMs = -1L
        prefs.edit().clear().apply()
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

    companion object {
        private const val SESSION_PREFS = "offline_playback_session_prefs"
        private const val KEY_QUEUE_IDS = "queue_song_ids"
        private const val KEY_CURRENT_SONG_ID = "current_song_id"
        private const val KEY_POSITION_MS = "position_ms"
        private const val KEY_SHUFFLE = "shuffle_enabled"
        private const val KEY_REPEAT_MODE = "repeat_mode"
    }
}
