package com.offline.musicplayer.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material3.Icon
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertDoesNotExist
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import coil.imageLoader
import com.offline.musicplayer.core.metadata.ArtworkCacheManager
import com.offline.musicplayer.core.metadata.ArtworkStorageHelper
import com.offline.musicplayer.core.model.PlaybackState
import com.offline.musicplayer.core.model.Song
import com.offline.musicplayer.ui.components.SafeArtworkImage
import com.offline.musicplayer.ui.screens.NowPlayingScreen
import com.offline.musicplayer.ui.theme.MinimalTheme
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File

class ArtworkCacheClearInstrumentationTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun createValidJpegBytes(color: Int): ByteArray {
        val bmp = Bitmap.createBitmap(96, 96, Bitmap.Config.ARGB_8888)
        Canvas(bmp).drawColor(color)
        return try {
            ByteArrayOutputStream().use { out ->
                assertTrue(bmp.compress(Bitmap.CompressFormat.JPEG, 90, out))
                out.toByteArray()
            }
        } finally {
            bmp.recycle()
        }
    }

    private fun sampleSong(artworkPath: String?) = Song(
        id = 701L,
        contentUri = "content://media/external/audio/media/701",
        filePath = "/storage/emulated/0/Music/PersistentCover.flac",
        folderPath = "/storage/emulated/0/Music",
        folderName = "Music",
        title = "Persistent Cover Song",
        artist = "Test Artist",
        album = "Persistent Album",
        albumArtist = "Test Artist",
        genre = "Electronic",
        year = 2025,
        trackNumber = 1,
        discNumber = "1",
        composer = "",
        durationMs = 210_000L,
        bitrateKbps = 960,
        sampleRateHz = 48000,
        audioCodec = "FLAC",
        artworkPath = artworkPath,
        dateAddedSec = 1_700_000_000L,
        dateModifiedSec = 1_700_000_000L,
        fileSizeBytes = 15_000_000L,
        isFavorite = false,
        lastPlayedAtMs = 0L
    )

    @Test
    fun clearingAppCache_preservesPersistentArtworkFile_andKeepsArtworkVisibleInUi() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val cacheManager = ArtworkCacheManager(context)

        // 1. Persist real JPEG album artwork through ArtworkCacheManager
        val jpegBytes = createValidJpegBytes(Color.rgb(42, 130, 210))
        val savedPath = cacheManager.saveEmbeddedArtwork(jpegBytes)
        assertNotNull("ArtworkCacheManager must save valid artwork", savedPath)
        val savedFile = File(savedPath!!)

        assertTrue("Artwork file must exist on disk", savedFile.exists() && savedFile.length() > 0L)
        assertTrue(
            "Artwork must be stored inside persistent filesDir/artwork, not cacheDir",
            cacheManager.isPersistentArtworkValid(savedPath)
        )
        assertFalse(
            "Artwork must NOT reside inside cacheDir",
            savedFile.canonicalPath.startsWith(context.cacheDir.canonicalPath)
        )

        // Also seed a legacy cache file inside cacheDir to confirm cache wipe genuinely executes
        val legacyCacheFile = File(
            File(context.cacheDir, ArtworkStorageHelper.LEGACY_CACHE_ARTWORK_DIR_NAME).apply { mkdirs() },
            "legacy_temp.jpg"
        ).apply { writeBytes(jpegBytes) }
        assertTrue(legacyCacheFile.exists())

        var recomposeTick by mutableIntStateOf(0)
        var loadErrorCount = 0

        composeRule.setContent {
            val tick = recomposeTick
            MinimalTheme {
                Box(modifier = Modifier.size(if (tick >= 0) 96.dp else 96.dp)) {
                    SafeArtworkImage(
                        artworkPath = savedPath,
                        contentDescription = "Persisted Album Artwork",
                        onLoadError = { loadErrorCount++ },
                        modifier = Modifier
                            .size(96.dp)
                            .testTag("cache_clear_artwork_box"),
                        imageModifier = Modifier
                            .size(96.dp)
                            .testTag("cache_clear_artwork_image")
                    ) {
                        Icon(
                            imageVector = Icons.Default.MusicNote,
                            contentDescription = "Missing Artwork Placeholder",
                            modifier = Modifier.testTag("cache_clear_artwork_placeholder")
                        )
                    }
                }
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("cache_clear_artwork_image").assertIsDisplayed()
        composeRule.onNodeWithTag("cache_clear_artwork_placeholder").assertDoesNotExist()

        // 2. Simulate Android Settings -> App Storage -> Clear Cache (wipes entire cacheDir + Coil caches)
        context.cacheDir.listFiles()?.forEach { it.deleteRecursively() }
        context.imageLoader.memoryCache?.clear()
        runCatching { context.imageLoader.diskCache?.clear() }

        assertFalse("Legacy cache file must be wiped by Clear Cache", legacyCacheFile.exists())
        assertTrue("Persistent artwork in filesDir/artwork must survive Clear Cache", savedFile.exists() && savedFile.length() > 0L)
        assertTrue(cacheManager.isPersistentArtworkValid(savedPath))

        // 3. Force fresh UI load after Clear Cache and verify artwork remains visible without fallback error
        composeRule.runOnUiThread { recomposeTick++ }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("cache_clear_artwork_image").assertIsDisplayed()
        composeRule.onNodeWithTag("cache_clear_artwork_placeholder").assertDoesNotExist()
        assertTrue("Zero artwork load errors expected after Clear Cache (got $loadErrorCount)", loadErrorCount == 0)

        // 4. Verify NowPlayingScreen also displays the surviving persistent artwork cleanly
        val playbackState = PlaybackState(
            currentSong = sampleSong(savedPath),
            isPlaying = false,
            positionMs = 15_000L,
            durationMs = 210_000L
        )
        composeRule.setContent {
            MinimalTheme {
                NowPlayingScreen(
                    playbackState = playbackState,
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
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("now_playing_artwork_content").assertIsDisplayed()

        // Cleanup test artifact
        savedFile.delete()
    }
}
