package com.offline.musicplayer.ui

import com.offline.musicplayer.core.model.Song
import com.offline.musicplayer.ui.screens.SongSelectionLogic
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SongSelectionLogicTest {

    private fun song(id: Long, title: String, isFavorite: Boolean = false) = Song(
        id = id,
        contentUri = "content://media/external/audio/media/$id",
        filePath = "/storage/emulated/0/Music/$title.flac",
        folderPath = "/storage/emulated/0/Music",
        folderName = "Music",
        title = title,
        artist = "Artist $id",
        album = "Album $id",
        albumArtist = "Artist $id",
        genre = "Rock",
        year = 2024,
        trackNumber = id.toInt(),
        discNumber = "1",
        composer = "",
        durationMs = 200_000L,
        bitrateKbps = 960,
        sampleRateHz = 48000,
        audioCodec = "FLAC",
        artworkPath = null,
        dateAddedSec = 1000L,
        dateModifiedSec = 1000L,
        fileSizeBytes = 10_000_000L,
        isFavorite = isFavorite,
        lastPlayedAtMs = 0L
    )

    @Test
    fun selectionLifecycle_startToggleSelectAllAndClear() {
        val list = listOf(song(1, "One"), song(2, "Two"), song(3, "Three"))

        val started = SongSelectionLogic.startSelection(emptySet(), 2L)
        assertEquals(setOf(2L), started)

        val multi = SongSelectionLogic.toggleSelection(started, 1L)
        assertEquals(setOf(2L, 1L), multi)

        val deselected = SongSelectionLogic.toggleSelection(multi, 2L)
        assertEquals(setOf(1L), deselected)

        val all = SongSelectionLogic.selectAll(list)
        assertEquals(setOf(1L, 2L, 3L), all)

        val cleared = SongSelectionLogic.clearSelection()
        assertTrue(cleared.isEmpty())
    }

    @Test
    fun pruneAndResolve_keepOnlyCurrentlyVisibleSelectedSongs() {
        val full = listOf(song(1, "One"), song(2, "Two"), song(3, "Three"))
        val selected = setOf(1L, 3L)

        val resolved = SongSelectionLogic.resolveSelectedSongs(full, selected)
        assertEquals(listOf(1L, 3L), resolved.map { it.id })

        // Simulate song #3 deleted from storage
        val remaining = listOf(song(1, "One"), song(2, "Two"))
        val pruned = SongSelectionLogic.pruneSelection(selected, remaining)
        assertEquals(setOf(1L), pruned)
    }

    @Test
    fun shouldAddToFavorites_addsWhenMixedOrNone_removesOnlyWhenAllFavorite() {
        val s1 = song(1, "One", isFavorite = false)
        val s2 = song(2, "Two", isFavorite = true)
        val s3 = song(3, "Three", isFavorite = true)

        assertFalse(SongSelectionLogic.shouldAddToFavorites(emptyList()))
        assertTrue("None favorite -> should add", SongSelectionLogic.shouldAddToFavorites(listOf(s1)))
        assertTrue("Mixed -> should add all", SongSelectionLogic.shouldAddToFavorites(listOf(s1, s2)))
        assertFalse("All already favorite -> should remove", SongSelectionLogic.shouldAddToFavorites(listOf(s2, s3)))
    }
}
