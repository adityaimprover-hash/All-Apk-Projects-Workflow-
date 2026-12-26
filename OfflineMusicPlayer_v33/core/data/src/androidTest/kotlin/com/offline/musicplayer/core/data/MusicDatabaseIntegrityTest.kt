package com.offline.musicplayer.core.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.offline.musicplayer.core.data.local.MusicDatabase
import com.offline.musicplayer.core.data.local.dao.SqlSearchUtils
import com.offline.musicplayer.core.data.local.entity.HiddenFolderEntity
import com.offline.musicplayer.core.data.local.entity.PlaylistEntity
import com.offline.musicplayer.core.data.local.entity.PlaylistSongCrossRef
import com.offline.musicplayer.core.data.local.entity.SongEntity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MusicDatabaseIntegrityTest {

    private lateinit var context: Context
    private lateinit var dbName: String
    private lateinit var db: MusicDatabase

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        dbName = "music_integrity_test_${System.nanoTime()}.db"
        context.deleteDatabase(dbName)
        db = openDb()
    }

    @After
    fun tearDown() {
        db.close()
        context.deleteDatabase(dbName)
    }

    private fun openDb(): MusicDatabase = Room.databaseBuilder(
        context,
        MusicDatabase::class.java,
        dbName
    ).build()

    private fun songEntity(
        id: Long,
        title: String,
        artist: String = "Artist",
        album: String = "Album",
        folderPath: String = "/storage/emulated/0/Music",
        discNumber: String = "1",
        trackNumber: Int = 1,
        artworkPath: String? = "/files/artwork/$id.jpg",
        isFavorite: Boolean = false
    ) = SongEntity(
        id = id,
        contentUri = "content://media/external/audio/media/$id",
        filePath = "$folderPath/$title.flac",
        folderPath = folderPath,
        folderName = folderPath.substringAfterLast('/'),
        title = title,
        artist = artist,
        album = album,
        albumArtist = artist,
        genre = "Rock",
        year = 2024,
        trackNumber = trackNumber,
        discNumber = discNumber,
        composer = "",
        durationMs = 200_000L,
        bitrateKbps = 900,
        sampleRateHz = 48000,
        audioCodec = "FLAC",
        artworkPath = artworkPath,
        dateAddedSec = 1_700_000_000L + id,
        dateModifiedSec = 1_700_000_000L + id,
        fileSizeBytes = 10_000_000L + id,
        isFavorite = isFavorite,
        lastPlayedAtMs = 0L
    )

    @Test
    fun songUpsert_preservesPlaylistMemberships_andSurvivesDatabaseReopen() = runTest {
        val songDao = db.songDao()
        val playlistDao = db.playlistDao()

        val s1 = songEntity(1L, "Opening Track", artworkPath = "/files/artwork/old.jpg", isFavorite = true)
        val s2 = songEntity(2L, "Second Track", artworkPath = "/files/artwork/s2.jpg")
        songDao.upsertSongs(listOf(s1, s2))

        val playlistId = playlistDao.insertPlaylist(PlaylistEntity(name = "Road Trip", createdAtMs = 1000L))
        assertTrue(playlistDao.addSongToPlaylist(PlaylistSongCrossRef(playlistId, 1L, 0)) >= 0L)
        assertTrue(playlistDao.addSongToPlaylist(PlaylistSongCrossRef(playlistId, 2L, 1)) >= 0L)

        // Duplicate insert must be ignored (returns -1L) without duplicating rows
        assertEquals(-1L, playlistDao.addSongToPlaylist(PlaylistSongCrossRef(playlistId, 1L, 2)))

        // BUG-06 regression: Upserting updated metadata/artwork for song 1 MUST NOT CASCADE-delete it from playlists!
        songDao.upsertSongs(listOf(s1.copy(title = "Opening Track (Remastered)", artworkPath = "/files/artwork/new.jpg")))
        playlistDao.renamePlaylist(playlistId, "Road Trip 2026")

        // Close and reopen the database to verify real on-disk SQLite persistence
        db.close()
        db = openDb()

        val reopenedPlaylists = db.playlistDao().observePlaylists().first()
        assertEquals(1, reopenedPlaylists.size)
        assertEquals("Road Trip 2026", reopenedPlaylists[0].name)
        assertEquals(2, reopenedPlaylists[0].songCount)

        val songsInPlaylist = db.playlistDao().observeSongsInPlaylist(playlistId).first()
        assertEquals(listOf(1L, 2L), songsInPlaylist.map { it.id })
        assertEquals("Opening Track (Remastered)", songsInPlaylist[0].title)
        assertEquals("/files/artwork/new.jpg", songsInPlaylist[0].artworkPath)
        assertTrue(songsInPlaylist[0].isFavorite)
    }

    @Test
    fun playlistCount_excludesHiddenFolderSongs_andMatchesVisibleSongsInPlaylist() = runTest {
        val songDao = db.songDao()
        val folderDao = db.folderDao()
        val playlistDao = db.playlistDao()

        val visibleSong = songEntity(10L, "Visible Song", folderPath = "/Music/Public")
        val hiddenSong = songEntity(11L, "Secret Song", folderPath = "/Music/Private")
        songDao.upsertSongs(listOf(visibleSong, hiddenSong))

        val playlistId = playlistDao.insertPlaylist(PlaylistEntity(name = "Mix", createdAtMs = 2000L))
        playlistDao.addSongToPlaylist(PlaylistSongCrossRef(playlistId, 10L, 0))
        playlistDao.addSongToPlaylist(PlaylistSongCrossRef(playlistId, 11L, 1))

        folderDao.hideFolder(HiddenFolderEntity("/Music/Private"))

        val summaries = playlistDao.observePlaylists().first()
        val visibleItems = playlistDao.observeSongsInPlaylist(playlistId).first()
        assertEquals("Playlist summary count must exclude hidden-folder tracks", 1, summaries.first().songCount)
        assertEquals(1, visibleItems.size)
        assertEquals(10L, visibleItems.first().id)
    }

    @Test
    fun sqlSearchAndAlbumGrouping_handleSpecialCharactersTrimmingAndNumericDiscOrder() = runTest {
        val songDao = db.songDao()

        songDao.upsertSongs(
            listOf(
                songEntity(21L, "100% Pure Love", album = " Greatest Hits ", discNumber = "10", trackNumber = 1),
                songEntity(22L, "Track_01", album = "Greatest Hits", discNumber = "2", trackNumber = 1),
                songEntity(23L, "AC\\DC Thunder", album = "Rock", discNumber = "1", trackNumber = 1),
                songEntity(24L, "Plain 1000 Song", album = "Other", discNumber = "1", trackNumber = 1)
            )
        )

        // Escaped '%' must match ONLY "100% Pure Love", not "Plain 1000 Song"
        val pctMatches = songDao.searchVisibleSongs(SqlSearchUtils.escapeLikeQuery("100%")).first()
        assertEquals(listOf(21L), pctMatches.map { it.id })

        val underscoreMatches = songDao.searchVisibleSongs(SqlSearchUtils.escapeLikeQuery("Track_01")).first()
        assertEquals(listOf(22L), underscoreMatches.map { it.id })

        val slashMatches = songDao.searchVisibleSongs(SqlSearchUtils.escapeLikeQuery("AC\\DC")).first()
        assertEquals(listOf(23L), slashMatches.map { it.id })

        // Trimmed album grouping merges " Greatest Hits " and "Greatest Hits", and orders Disc 2 before Disc 10
        val albumSongs = songDao.observeSongsByAlbum("Greatest Hits").first()
        assertEquals(listOf(22L, 21L), albumSongs.map { it.id })
    }
}
