package com.offline.musicplayer.core.audio.controller

import android.content.ComponentName
import android.content.Context
import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.Timeline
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

enum class PreviousTrackAction { RESTART_CURRENT, SEEK_PREVIOUS }
enum class NextTrackAction { SEEK_NEXT, WRAP_TO_START, NONE }

/**
 * Pure, JVM-testable queue & transport state transitions shared directly with [PlaybackController].
 */
object PlaybackQueueLogic {
    const val PREVIOUS_RESTART_THRESHOLD_MS = 3000L

    fun clampSeekPosition(positionMs: Long, durationMs: Long): Long {
        return if (durationMs > 0L) positionMs.coerceIn(0L, durationMs)
        else positionMs.coerceAtLeast(0L)
    }

    fun resolvePreviousAction(currentPositionMs: Long, hasPreviousMediaItem: Boolean): PreviousTrackAction {
        return if (currentPositionMs > PREVIOUS_RESTART_THRESHOLD_MS || !hasPreviousMediaItem) {
            PreviousTrackAction.RESTART_CURRENT
        } else {
            PreviousTrackAction.SEEK_PREVIOUS
        }
    }

    fun resolveNextAction(
        hasNextMediaItem: Boolean,
        mediaItemCount: Int,
        repeatMode: RepeatMode
    ): NextTrackAction {
        return when {
            hasNextMediaItem -> NextTrackAction.SEEK_NEXT
            mediaItemCount > 0 && repeatMode == RepeatMode.ALL -> NextTrackAction.WRAP_TO_START
            else -> NextTrackAction.NONE
        }
    }

    fun applyFavoriteUpdate(
        queue: List<Song>,
        currentSong: Song?,
        songId: Long,
        isFavorite: Boolean
    ): Pair<List<Song>, Song?> {
        val updatedQueue = queue.map { s -> if (s.id == songId) s.copy(isFavorite = isFavorite) else s }
        val updatedCurrent = currentSong?.let { cur -> if (cur.id == songId) cur.copy(isFavorite = isFavorite) else cur }
        return updatedQueue to updatedCurrent
    }

    fun applyArtworkRepairs(
        queue: List<Song>,
        currentSong: Song?,
        repairedArtwork: Map<Long, String?>
    ): Pair<List<Song>, Song?> {
        if (repairedArtwork.isEmpty()) return queue to currentSong
        val updatedQueue = queue.map { s ->
            if (s.id in repairedArtwork) s.copy(artworkPath = repairedArtwork[s.id]) else s
        }
        val updatedCurrent = currentSong?.let { cur ->
            if (cur.id in repairedArtwork) cur.copy(artworkPath = repairedArtwork[cur.id]) else cur
        }
        return updatedQueue to updatedCurrent
    }

    fun hydrateQueue(
        queue: List<Song>,
        currentSong: Song?,
        hydratedSongs: List<Song>
    ): Pair<List<Song>, Song?> {
        if (hydratedSongs.isEmpty() || queue.isEmpty()) return queue to currentSong
        val byId = hydratedSongs.associateBy { it.id }
        val updatedQueue = queue.map { existing -> byId[existing.id] ?: existing }
        val updatedCurrent = currentSong?.id?.let { byId[it] } ?: currentSong
        return updatedQueue to updatedCurrent
    }

    fun resolveMatchedSong(
        queue: List<Song>,
        currentIndex: Int,
        currentMediaId: Long?,
        fallbackReconstructed: Song?
    ): Song? {
        return queue.firstOrNull { currentMediaId != null && it.id == currentMediaId }
            ?: queue.getOrNull(currentIndex)
            ?: fallbackReconstructed
    }

    fun removeSongById(
        queue: List<Song>,
        currentSong: Song?,
        songId: Long
    ): Pair<List<Song>, Song?> {
        val updatedQueue = queue.filterNot { it.id == songId }
        val updatedCurrent = currentSong?.takeUnless { it.id == songId }
        return updatedQueue to updatedCurrent
    }
}

@Singleton
class PlaybackController @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _state = MutableStateFlow(PlaybackState())
    val state: StateFlow<PlaybackState> = _state.asStateFlow()

    private var controller: MediaController? = null
    private var isConnecting: Boolean = false
    private var pendingPlayRequest: Pair<List<Song>, Int>? = null
    private var progressJob: Job? = null
    private var currentQueue: List<Song> = emptyList()
    private var onTrackStartedCallback: ((Long) -> Unit)? = null
    private var onQueueHydrationRequestedCallback: ((List<Long>) -> Unit)? = null

    init {
        connectController()
        observeErrors()
    }

    fun setOnTrackStartedListener(listener: (Long) -> Unit) {
        onTrackStartedCallback = listener
    }

    fun setOnQueueHydrationRequestedListener(listener: (List<Long>) -> Unit) {
        onQueueHydrationRequestedCallback = listener
        val ids = currentQueue.map { it.id }.filter { it != 0L }
        if (ids.isNotEmpty() && currentQueue.any { it.filePath.isBlank() }) {
            listener(ids)
        }
    }

    private fun observeErrors() {
        scope.launch {
            PlaybackErrorBus.errors.collect { err ->
                _state.update { it.copy(errorMessage = err.message) }
            }
        }
    }

    private fun connectController() {
        if (controller != null || isConnecting) return
        isConnecting = true
        scope.launch {
            try {
                val token = SessionToken(context, ComponentName(context, MusicPlaybackService::class.java))
                val mediaController = MediaController.Builder(context, token).buildAsync().await()
                controller = mediaController
                isConnecting = false
                mediaController.addListener(playerListener)

                val queued = pendingPlayRequest
                pendingPlayRequest = null
                if (queued != null) {
                    applyPlaySongs(mediaController, queued.first, queued.second)
                } else {
                    syncFromPlayer(mediaController)
                }
                startProgressLoop()
            } catch (e: Exception) {
                isConnecting = false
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

        override fun onTimelineChanged(timeline: Timeline, reason: Int) {
            controller?.let { syncFromPlayer(it) }
        }

        override fun onPositionDiscontinuity(
            oldPosition: Player.PositionInfo,
            newPosition: Player.PositionInfo,
            reason: Int
        ) {
            controller?.let { syncFromPlayer(it) }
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

        val player = controller
        if (player == null) {
            pendingPlayRequest = songs to safeIndex
            connectController()
            return
        }

        applyPlaySongs(player, songs, safeIndex)
    }

    private fun applyPlaySongs(player: MediaController, songs: List<Song>, safeIndex: Int) {
        currentQueue = songs
        val items = songs.map { it.toMediaItem() }
        player.setMediaItems(items, safeIndex, 0L)
        player.prepare()
        player.play()
        _state.update { it.copy(errorMessage = null) }
        syncFromPlayer(player)
        onTrackStartedCallback?.invoke(songs[safeIndex].id)
    }

    fun togglePlayPause() {
        val player = controller ?: run {
            connectController()
            return
        }
        if (player.isPlaying) {
            player.pause()
        } else {
            if (player.playbackState == Player.STATE_IDLE && player.mediaItemCount > 0) {
                player.prepare()
            }
            if (player.playbackState == Player.STATE_ENDED && player.mediaItemCount > 0) {
                player.seekTo(0L)
            }
            player.play()
        }
    }

    fun next() {
        val player = controller ?: return
        val repeat = mapRepeatMode(player.repeatMode)
        when (PlaybackQueueLogic.resolveNextAction(player.hasNextMediaItem(), player.mediaItemCount, repeat)) {
            NextTrackAction.SEEK_NEXT -> player.seekToNextMediaItem()
            NextTrackAction.WRAP_TO_START -> player.seekTo(0, 0L)
            NextTrackAction.NONE -> Unit
        }
    }

    fun previous() {
        val player = controller ?: return
        when (PlaybackQueueLogic.resolvePreviousAction(player.currentPosition, player.hasPreviousMediaItem())) {
            PreviousTrackAction.RESTART_CURRENT -> player.seekTo(0L)
            PreviousTrackAction.SEEK_PREVIOUS -> player.seekToPreviousMediaItem()
        }
    }

    fun seekTo(positionMs: Long) {
        val player = controller ?: return
        val duration = player.duration.takeIf { it > 0L } ?: _state.value.durationMs
        val clamped = PlaybackQueueLogic.clampSeekPosition(positionMs, duration)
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
        val (newQueue, newCurrent) = PlaybackQueueLogic.applyFavoriteUpdate(
            currentQueue, _state.value.currentSong, songId, isFavorite
        )
        currentQueue = newQueue
        _state.update { it.copy(queue = newQueue, currentSong = newCurrent) }
    }

    fun updateSongsArtworkInQueue(repairedArtwork: Map<Long, String?>) {
        if (repairedArtwork.isEmpty()) return
        val (newQueue, newCurrent) = PlaybackQueueLogic.applyArtworkRepairs(
            currentQueue, _state.value.currentSong, repairedArtwork
        )
        currentQueue = newQueue
        _state.update { it.copy(queue = newQueue, currentSong = newCurrent) }
    }

    fun hydrateQueueSongs(hydratedSongs: List<Song>) {
        if (hydratedSongs.isEmpty() || currentQueue.isEmpty()) return
        val (newQueue, newCurrent) = PlaybackQueueLogic.hydrateQueue(
            currentQueue, _state.value.currentSong, hydratedSongs
        )
        currentQueue = newQueue
        _state.update { it.copy(queue = newQueue, currentSong = newCurrent) }
    }

    fun removeSongFromQueue(songId: Long) {
        val player = controller
        if (player != null) {
            for (i in player.mediaItemCount - 1 downTo 0) {
                if (player.getMediaItemAt(i).mediaId.toLongOrNull() == songId) {
                    player.removeMediaItem(i)
                }
            }
        }
        val (newQueue, newCurrent) = PlaybackQueueLogic.removeSongById(
            currentQueue, _state.value.currentSong, songId
        )
        currentQueue = newQueue
        if (player != null) {
            syncFromPlayer(player)
        } else {
            _state.update { it.copy(queue = newQueue, currentSong = newCurrent) }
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
        if (currentQueue.isEmpty() && player.mediaItemCount > 0) {
            val reconstructed = ArrayList<Song>(player.mediaItemCount)
            for (i in 0 until player.mediaItemCount) {
                reconstructed.add(reconstructSongFromMediaItem(player.getMediaItemAt(i), player.duration))
            }
            currentQueue = reconstructed
            val idsToHydrate = reconstructed.map { it.id }.filter { it != 0L }
            if (idsToHydrate.isNotEmpty()) {
                onQueueHydrationRequestedCallback?.invoke(idsToHydrate)
            }
        }

        val idx = player.currentMediaItemIndex
        val currentItem = player.currentMediaItem
        val currentId = currentItem?.mediaId?.toLongOrNull()
        val matchedSong = PlaybackQueueLogic.resolveMatchedSong(
            queue = currentQueue,
            currentIndex = idx,
            currentMediaId = currentId,
            fallbackReconstructed = currentItem?.let { reconstructSongFromMediaItem(it, player.duration) }
        )

        val repeat = mapRepeatMode(player.repeatMode)
        val duration = player.duration.takeIf { it > 0L } ?: matchedSong?.durationMs ?: 0L

        _state.update { prev ->
            prev.copy(
                currentSong = matchedSong,
                queue = currentQueue,
                currentIndex = idx.coerceAtLeast(0),
                isPlaying = player.isPlaying,
                positionMs = player.currentPosition.coerceAtLeast(0L),
                durationMs = duration,
                shuffleEnabled = player.shuffleModeEnabled,
                repeatMode = repeat
            )
        }
    }

    private fun mapRepeatMode(playerRepeatMode: Int): RepeatMode = when (playerRepeatMode) {
        Player.REPEAT_MODE_ALL -> RepeatMode.ALL
        Player.REPEAT_MODE_ONE -> RepeatMode.ONE
        else -> RepeatMode.OFF
    }

    private fun reconstructSongFromMediaItem(item: MediaItem, playerDurationMs: Long): Song {
        val meta = item.mediaMetadata
        val artPath = meta.artworkUri?.takeIf { it.scheme == "file" }?.path
        return Song(
            id = item.mediaId.toLongOrNull() ?: 0L,
            contentUri = item.localConfiguration?.uri?.toString().orEmpty(),
            filePath = "",
            folderPath = "",
            folderName = "",
            title = meta.title?.toString()?.ifBlank { "Unknown Track" } ?: "Unknown Track",
            artist = meta.artist?.toString().orEmpty(),
            album = meta.albumTitle?.toString().orEmpty(),
            albumArtist = "",
            genre = "",
            year = 0,
            trackNumber = 0,
            discNumber = "",
            composer = "",
            durationMs = playerDurationMs.coerceAtLeast(0L),
            bitrateKbps = 0,
            sampleRateHz = 0,
            audioCodec = "",
            artworkPath = artPath,
            dateAddedSec = 0L,
            dateModifiedSec = 0L,
            fileSizeBytes = 0L,
            isFavorite = false,
            lastPlayedAtMs = 0L
        )
    }

    private fun Song.toMediaItem(): MediaItem {
        val artworkUri = artworkPath
            ?.takeIf { it.isNotBlank() }
            ?.let { File(it) }
            ?.takeIf { it.exists() && it.length() > 0L }
            ?.let { Uri.fromFile(it) }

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
