package com.offline.musicplayer.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color as AndroidColor
import androidx.compose.foundation.layout.Column
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.test.core.app.ApplicationProvider
import com.offline.musicplayer.core.metadata.ArtworkCacheManager
import com.offline.musicplayer.core.model.PlaybackState
import com.offline.musicplayer.core.model.Song
import com.offline.musicplayer.ui.components.MiniPlayerBar
import com.offline.musicplayer.ui.components.SongListItem
import com.offline.musicplayer.ui.screens.NowPlayingScreen
import com.offline.musicplayer.ui.theme.MinimalTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File

class ArtworkPersistenceInstrumentationTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun createTestJpegBytes(color: Int): ByteArray {
        val bmp = Bitmap.createBitmap(128, 128, Bitmap.Config.ARGB_8888)
        bmp.eraseColor(color)
        val out = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.JPEG, 92, out)
        bmp.recycle()
        return out.toByteArray()
    }

    private fun songWithArtwork(path: String): Song = Song(
        id = 77L,
        contentUri = "content://media/external/audio/media/77",
        filePath = "/storage/emulated/0/Music/PersistentArt.flac",
        folderPath = "/storage/emulated/0/Music",
        folderName = "Music",
        title = "Persistent Cover Song",
        artist = "Test Artist",
        album = "Persistent Album",
        albumArtist = "Test Artist",
        genre = "Electronic",
        year = 2026,
        trackNumber = 1,
        discNumber = "1",
        composer = "",
        durationMs = 215_000L,
        bitrateKbps = 960,
        sampleRateHz = 48000,
        audioCodec = "FLAC",
        artworkPath = path,
        dateAddedSec = 1_700_000_000L,
        dateModifiedSec = 1_700_000_000L,
        fileSizeBytes = 24_000_000L,
        isFavorite = false,
        lastPlayedAtMs = 0L
    )

    @Test
    fun artworkManager_storesOutsideCacheDir_deduplicates_migratesLegacy_andSurvivesClearCache() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val manager = ArtworkCacheManager(context)

        val jpegA = createTestJpegBytes(AndroidColor.rgb(30, 120, 220))
        val path1 = manager.saveEmbeddedArtwork(jpegA)
        val path2 = manager.saveEmbeddedArtwork(jpegA)

        assertNotNull(path1)
        assertEquals("Identical artwork bytes must deduplicate to a single persistent file", path1, path2)
        assertTrue("Artwork must be stored in persistent filesDir", manager.isPersistentArtworkPath(path1))
        assertFalse("Artwork must never be stored in cacheDir", manager.isLegacyCachePath(path1))

        // Seed a legacy file inside context.cacheDir/embedded_artwork and migrate it
        val legacyDir = File(context.cacheDir, ArtworkCacheManager.ARTWORK_DIR_NAME).apply { mkdirs() }
        val jpegLegacy = createTestJpegBytes(AndroidColor.rgb(220, 90, 40))
        val legacyFile = File(legacyDir, "legacy_test_cover.jpg").apply { writeBytes(jpegLegacy) }

        val migration = manager.migrateLegacyCacheDirectory()
        assertTrue("Legacy artwork file must be migrated", migration.migratedFilesCount >= 1)
        assertFalse("Legacy file must be removed from cacheDir after migration", legacyFile.exists())

        val migratedPath = manager.resolvePersistentPathIfAvailable(legacyFile.absolutePath)
        assertNotNull(migratedPath)
        assertTrue(manager.isPersistentArtworkPath(migratedPath))

        // Simulate Android Settings -> Clear cache (wipe cacheDir contents)
        context.cacheDir.listFiles()?.forEach { it.deleteRecursively() }

        // Both newly saved and migrated artwork files must survive and decode cleanly
        val decoded1 = BitmapFactory.decodeFile(path1)
        val decoded2 = BitmapFactory.decodeFile(migratedPath)
        assertNotNull("Persistent artwork must remain decodable after Clear cache", decoded1)
        assertNotNull("Migrated artwork must remain decodable after Clear cache", decoded2)
        assertTrue(decoded1!!.width > 0 && decoded1.height > 0)
        assertTrue(decoded2!!.width > 0 && decoded2.height > 0)
        decoded1.recycle()
        decoded2.recycle()

        // Verify persistent artwork renders across SongListItem, MiniPlayerBar, and NowPlayingScreen
        val song = songWithArtwork(path1!!)
        composeRule.setContent {
            MinimalTheme {
                Column {
                    SongListItem(
                        song = song,
                        isCurrentSong = true,
                        onClick = {},
                        onToggleFavorite = {},
                        onAddToPlaylist = {},
                        onShowInfo = {},
                        onShare = {},
                        onDelete = {}
                    )
                    MiniPlayerBar(
                        playbackState = PlaybackState(currentSong = song, queue = listOf(song), currentIndex = 0),
                        onOpenNowPlaying = {},
                        onPlayPause = {},
                        onNext = {}
                    )
                    NowPlayingScreen(
                        playbackState = PlaybackState(currentSong = song, queue = listOf(song), currentIndex = 0),
                        onBack = {},
                        onPlayPause = {},
                        onNext = {},
                        onPrevious = {},
                        onSeek = {},
                        onToggleShuffle = {},
                        onCycleRepeat = {},
                        onToggleFavorite = {},
                        onShowSongInfo = {}
                    )
                }
            }
        }

        composeRule.onNodeWithTag("song_item_77").assertIsDisplayed()
        composeRule.onNodeWithTag("mini_player_bar").assertIsDisplayed()
        composeRule.onNodeWithTag("now_playing_artwork_content").assertIsDisplayed()

        // Cleanup test artifacts
        File(path1).delete()
        File(migratedPath!!).delete()
    }
}
