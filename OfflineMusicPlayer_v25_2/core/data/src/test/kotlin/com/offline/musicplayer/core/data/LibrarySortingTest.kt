package com.offline.musicplayer.core.data

import com.offline.musicplayer.core.data.repository.MusicRepositoryImpl
import com.offline.musicplayer.core.model.Song
import com.offline.musicplayer.core.model.SortDirection
import com.offline.musicplayer.core.model.SortOrder
import org.junit.Assert.assertEquals
import org.junit.Test

class LibrarySortingTest {

    private fun song(id: Long, title: String, artist: String, album: String, durationMs: Long) = Song(
        id = id,
        contentUri = "content://media/external/audio/media/$id",
        filePath = "/storage/emulated/0/Music/$title.flac",
        folderPath = "/storage/emulated/0/Music",
        folderName = "Music",
        title = title,
        artist = artist,
        album = album,
        albumArtist = artist,
        genre = "",
        year = 2024,
        trackNumber = id.toInt(),
        discNumber = "1",
        composer = "",
        durationMs = durationMs,
        bitrateKbps = 960,
        sampleRateHz = 48000,
        audioCodec = "FLAC",
        artworkPath = null,
        dateAddedSec = 1000L,
        dateModifiedSec = 1000L,
        fileSizeBytes = 10_000_000L,
        isFavorite = false,
        lastPlayedAtMs = 0L
    )

    @Test
    fun sortsByTitleArtistAlbumAndDuration() {
        val list = listOf(
            song(1, "Zebra", "Beta", "Ocean", 240_000),
            song(2, "Alpha", "Gamma", "Desert", 120_000),
            song(3, "Middle", "Alpha", "Sky", 180_000)
        )

        assertEquals(
            listOf("Alpha", "Middle", "Zebra"),
            MusicRepositoryImpl.sortSongs(list, SortOrder.TITLE, SortDirection.ASC).map { it.title }
        )
        assertEquals(
            listOf("Alpha", "Beta", "Gamma"),
            MusicRepositoryImpl.sortSongs(list, SortOrder.ARTIST, SortDirection.ASC).map { it.artist }
        )
        assertEquals(
            listOf("Desert", "Ocean", "Sky"),
            MusicRepositoryImpl.sortSongs(list, SortOrder.ALBUM, SortDirection.ASC).map { it.album }
        )
        assertEquals(
            listOf(240_000L, 180_000L, 120_000L),
            MusicRepositoryImpl.sortSongs(list, SortOrder.DURATION, SortDirection.DESC).map { it.durationMs }
        )
    }
}
