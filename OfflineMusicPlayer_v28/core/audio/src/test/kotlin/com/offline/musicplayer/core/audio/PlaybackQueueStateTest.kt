package com.offline.musicplayer.core.audio

import com.offline.musicplayer.core.audio.controller.NextTrackAction
import com.offline.musicplayer.core.audio.controller.PlaybackQueueLogic
import com.offline.musicplayer.core.audio.controller.PreviousTrackAction
import com.offline.musicplayer.core.model.RepeatMode
import com.offline.musicplayer.core.model.Song
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackQueueStateTest {

    private fun song(
        id: Long,
        title: String = "Song $id",
        filePath: String = "/Music/song_$id.flac",
        artworkPath: String? = "/files/artwork/$id.jpg",
        isFavorite: Boolean = false
    ) = Song(
        id = id,
        contentUri = "content://media/external/audio/media/$id",
        filePath = filePath,
        folderPath = "/Music",
        folderName = "Music",
        title = title,
        artist = "Artist $id",
        album = "Album $id",
        albumArtist = "",
        genre = "Pop",
        year = 2025,
        trackNumber = id.toInt(),
        discNumber = "1",
        composer = "",
        durationMs = 200_000L,
        bitrateKbps = 320,
        sampleRateHz = 48000,
        audioCodec = "FLAC",
        artworkPath = artworkPath,
        dateAddedSec = 0L,
        dateModifiedSec = 0L,
        fileSizeBytes = 1000L,
        isFavorite = isFavorite,
        lastPlayedAtMs = 0L
    )

    @Test
    fun seekClampingAndNextPreviousDecisions_areConsistent() {
        assertEquals(0L, PlaybackQueueLogic.clampSeekPosition(-500L, 200_000L))
        assertEquals(200_000L, PlaybackQueueLogic.clampSeekPosition(250_000L, 200_000L))
        assertEquals(45_000L, PlaybackQueueLogic.clampSeekPosition(45_000L, 200_000L))
        assertEquals(45_000L, PlaybackQueueLogic.clampSeekPosition(45_000L, 0L))

        assertEquals(
            PreviousTrackAction.RESTART_CURRENT,
            PlaybackQueueLogic.resolvePreviousAction(currentPositionMs = 4500L, hasPreviousMediaItem = true)
        )
        assertEquals(
            PreviousTrackAction.SEEK_PREVIOUS,
            PlaybackQueueLogic.resolvePreviousAction(currentPositionMs = 1500L, hasPreviousMediaItem = true)
        )
        assertEquals(
            PreviousTrackAction.RESTART_CURRENT,
            PlaybackQueueLogic.resolvePreviousAction(currentPositionMs = 1000L, hasPreviousMediaItem = false)
        )

        assertEquals(
            NextTrackAction.SEEK_NEXT,
            PlaybackQueueLogic.resolveNextAction(hasNextMediaItem = true, mediaItemCount = 3, repeatMode = RepeatMode.OFF)
        )
        assertEquals(
            NextTrackAction.WRAP_TO_START,
            PlaybackQueueLogic.resolveNextAction(hasNextMediaItem = false, mediaItemCount = 3, repeatMode = RepeatMode.ALL)
        )
        assertEquals(
            NextTrackAction.NONE,
            PlaybackQueueLogic.resolveNextAction(hasNextMediaItem = false, mediaItemCount = 3, repeatMode = RepeatMode.OFF)
        )
    }

    @Test
    fun queueHydrationArtworkRepairAndFavoriteToggle_preserveQueueOrderAndActiveTrack() {
        // Reconstructed minimal queue after background service reconnection
        val placeholderQueue = listOf(
            song(1L, filePath = "", artworkPath = null),
            song(2L, filePath = "", artworkPath = null),
            song(3L, filePath = "", artworkPath = null)
        )
        val fullRoomSongs = listOf(
            song(2L, title = "Hydrated Two", filePath = "/Music/2.flac", artworkPath = "/files/artwork/2.jpg", isFavorite = true),
            song(1L, title = "Hydrated One", filePath = "/Music/1.flac", artworkPath = "/files/artwork/1.jpg")
        )

        val (hydratedQ, hydratedCur) = PlaybackQueueLogic.hydrateQueue(placeholderQueue, placeholderQueue[1], fullRoomSongs)
        assertEquals(listOf(1L, 2L, 3L), hydratedQ.map { it.id })
        assertEquals("Hydrated Two", hydratedCur?.title)
        assertEquals("/files/artwork/2.jpg", hydratedCur?.artworkPath)
        assertTrue(hydratedCur?.isFavorite == true)

        val (artQ, artCur) = PlaybackQueueLogic.applyArtworkRepairs(hydratedQ, hydratedCur, mapOf(2L to "/files/artwork/repaired_2.jpg"))
        assertEquals("/files/artwork/repaired_2.jpg", artCur?.artworkPath)
        assertEquals("/files/artwork/repaired_2.jpg", artQ[1].artworkPath)
        assertEquals("/files/artwork/1.jpg", artQ[0].artworkPath)

        val (favQ, favCur) = PlaybackQueueLogic.applyFavoriteUpdate(artQ, artCur, 2L, false)
        assertEquals(false, favCur?.isFavorite)
        assertEquals(false, favQ[1].isFavorite)
    }

    @Test
    fun removeSongByIdAndMatchedSongResolution_handleMissingIdsSafely() {
        val q = listOf(song(10L), song(20L), song(30L))
        // Removing non-existent song leaves queue intact without throwing
        val (sameQ, sameCur) = PlaybackQueueLogic.removeSongById(q, q[1], 999L)
        assertEquals(3, sameQ.size)
        assertEquals(20L, sameCur?.id)

        // Removing active song clears currentSong cleanly and preserves remaining order
        val (afterDelQ, afterDelCur) = PlaybackQueueLogic.removeSongById(q, q[1], 20L)
        assertEquals(listOf(10L, 30L), afterDelQ.map { it.id })
        assertNull(afterDelCur)

        // resolveMatchedSong prefers mediaId match over index (critical when shuffle or queue edits occur)
        val matched = PlaybackQueueLogic.resolveMatchedSong(
            queue = q,
            currentIndex = 0,
            currentMediaId = 30L,
            fallbackReconstructed = null
        )
        assertEquals(30L, matched?.id)
    }
}
