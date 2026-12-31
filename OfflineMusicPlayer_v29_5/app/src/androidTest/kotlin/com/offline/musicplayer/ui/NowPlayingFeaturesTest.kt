package com.offline.musicplayer.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.assertDoesNotExist
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import com.offline.musicplayer.core.model.PlaybackState
import com.offline.musicplayer.core.model.Song
import com.offline.musicplayer.ui.components.ArtworkPaletteExtractor
import com.offline.musicplayer.ui.components.ArtworkPaletteProvider
import com.offline.musicplayer.ui.components.MarqueeActiveKey
import com.offline.musicplayer.ui.components.MarqueeOffsetPxKey
import com.offline.musicplayer.ui.screens.AlbumGradientActiveKey
import com.offline.musicplayer.ui.screens.AlbumGradientColorsKey
import com.offline.musicplayer.ui.screens.NowPlayingScreen
import com.offline.musicplayer.ui.theme.MinimalTheme
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.atomic.AtomicInteger

class NowPlayingFeaturesTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Before
    fun setUp() {
        ArtworkPaletteExtractor.clearCache()
    }

    private fun createSong(
        id: Long = 1L,
        title: String = "Short Title",
        artist: String = "Short Artist",
        album: String = "Gorgeous George",
        artworkPath: String? = null
    ) = Song(
        id = id,
        contentUri = "content://media/external/audio/media/$id",
        filePath = "/storage/emulated/0/Music/track_$id.flac",
        folderPath = "/storage/emulated/0/Music",
        folderName = "Music",
        title = title,
        artist = artist,
        album = album,
        albumArtist = artist,
        genre = "Rock",
        year = 2025,
        trackNumber = 1,
        discNumber = "1",
        composer = "",
        durationMs = 236_000L,
        bitrateKbps = 960,
        sampleRateHz = 48000,
        audioCodec = "FLAC",
        artworkPath = artworkPath,
        dateAddedSec = 1_700_000_000L,
        dateModifiedSec = 1_700_000_000L,
        fileSizeBytes = 20_000_000L,
        isFavorite = false,
        lastPlayedAtMs = 0L
    )

    private fun createTestArtworkFile(fileName: String, leftColor: Int, rightColor: Int, bottomColor: Int): File {
        val cacheDir = InstrumentationRegistry.getInstrumentation().targetContext.cacheDir
        val file = File(cacheDir, fileName)
        val bitmap = Bitmap.createBitmap(240, 240, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint()

        paint.color = leftColor
        canvas.drawRect(0f, 0f, 120f, 160f, paint)
        paint.color = rightColor
        canvas.drawRect(120f, 0f, 240f, 160f, paint)
        paint.color = bottomColor
        canvas.drawRect(0f, 160f, 240f, 240f, paint)

        FileOutputStream(file).use { out ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
        bitmap.recycle()
        return file
    }

    private fun isMarqueeActive(tag: String): Boolean {
        val node = composeRule.onNodeWithTag(tag).fetchSemanticsNode()
        return node.config[MarqueeActiveKey]
    }

    private fun marqueeOffsetPx(tag: String): Float {
        val node = composeRule.onNodeWithTag(tag).fetchSemanticsNode()
        return node.config[MarqueeOffsetPxKey]
    }

    private fun isAlbumGradientActive(): Boolean {
        val node = composeRule.onNodeWithTag("now_playing_album_name").fetchSemanticsNode()
        return node.config[AlbumGradientActiveKey]
    }

    private fun albumGradientColors(): List<Color> {
        val node = composeRule.onNodeWithTag("now_playing_album_name").fetchSemanticsNode()
        return node.config[AlbumGradientColorsKey]
    }

    @Test
    fun shortTitleAndShortArtist_remainStaticWithoutMarquee() {
        val song = createSong(title = "Short Song", artist = "Edwyn Collins")
        val state = PlaybackState(currentSong = song, queue = listOf(song), currentIndex = 0, durationMs = song.durationMs)

        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            MinimalTheme {
                Box(modifier = Modifier.width(360.dp)) {
                    NowPlayingScreen(
                        playbackState = state,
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
        composeRule.mainClock.advanceTimeBy(2000L)
        composeRule.waitForIdle()

        assertFalse("Short title must remain static", isMarqueeActive("now_playing_song_title"))
        assertFalse("Short artist must remain static", isMarqueeActive("now_playing_song_artist"))
        assertEquals(0f, marqueeOffsetPx("now_playing_song_title"), 0.01f)
        assertEquals(0f, marqueeOffsetPx("now_playing_song_artist"), 0.01f)
    }

    @Test
    fun longTitle_activatesContinuousMarqueeAndScrollsLeft() {
        val longTitle = "An Extraordinarily Long Symphonic Track Title That Exceeds The Available Width By Far"
        val song = createSong(title = longTitle, artist = "Short Artist")
        val state = PlaybackState(currentSong = song, queue = listOf(song), currentIndex = 0, durationMs = song.durationMs)

        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            MinimalTheme {
                Box(modifier = Modifier.width(320.dp)) {
                    NowPlayingScreen(
                        playbackState = state,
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

        composeRule.waitForIdle()
        assertTrue("Long title must activate marquee", isMarqueeActive("now_playing_song_title"))
        assertFalse("Short artist must stay static while long title scrolls", isMarqueeActive("now_playing_song_artist"))

        composeRule.mainClock.advanceTimeBy(1800L)
        composeRule.waitForIdle()
        val offsetAfterScroll = marqueeOffsetPx("now_playing_song_title")
        assertTrue("Long title must scroll horizontally (offset=$offsetAfterScroll)", offsetAfterScroll > 0f)
        assertEquals("Short artist offset must remain 0", 0f, marqueeOffsetPx("now_playing_song_artist"), 0.01f)
    }

    @Test
    fun shortTitleAndLongArtist_onlyArtistActivatesMarqueeIndependently() {
        val longArtist = "The Royal Philharmonic Studio Orchestra Featuring Guest Vocalists & Ensemble Collective"
        val song = createSong(title = "Brief", artist = longArtist)
        val state = PlaybackState(currentSong = song, queue = listOf(song), currentIndex = 0, durationMs = song.durationMs)

        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            MinimalTheme {
                Box(modifier = Modifier.width(320.dp)) {
                    NowPlayingScreen(
                        playbackState = state,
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

        composeRule.waitForIdle()
        assertFalse("Short title must remain static", isMarqueeActive("now_playing_song_title"))
        assertTrue("Long artist must activate marquee independently", isMarqueeActive("now_playing_song_artist"))

        composeRule.mainClock.advanceTimeBy(1800L)
        composeRule.waitForIdle()
        assertEquals("Short title offset must stay 0", 0f, marqueeOffsetPx("now_playing_song_title"), 0.01f)
        assertTrue("Long artist must scroll left", marqueeOffsetPx("now_playing_song_artist") > 0f)
    }

    @Test
    fun songChange_cancelsPreviousAnimationAndResetsMarquee() {
        val longSong1 = createSong(
            id = 10L,
            title = "First Very Long Track Title Designed To Trigger Continuous Horizontal Marquee Scrolling",
            artist = "Artist One"
        )
        val longSong2 = createSong(
            id = 20L,
            title = "Second Completely Different Long Track Title That Should Start Fresh From Zero Offset",
            artist = "Artist Two"
        )

        var currentPlayback by mutableStateOf(
            PlaybackState(currentSong = longSong1, queue = listOf(longSong1, longSong2), currentIndex = 0, durationMs = longSong1.durationMs)
        )

        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            MinimalTheme {
                Box(modifier = Modifier.width(320.dp)) {
                    NowPlayingScreen(
                        playbackState = currentPlayback,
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

        composeRule.mainClock.advanceTimeBy(2200L)
        composeRule.waitForIdle()
        val offsetSong1 = marqueeOffsetPx("now_playing_song_title")
        assertTrue("Song 1 should have scrolled before track switch", offsetSong1 > 10f)

        // Switch to Song 2 -> animation must cancel and immediately reset to 0f
        composeRule.runOnUiThread {
            currentPlayback = currentPlayback.copy(currentSong = longSong2, currentIndex = 1)
        }
        composeRule.waitForIdle()
        val offsetImmediatelyAfterSwitch = marqueeOffsetPx("now_playing_song_title")
        assertEquals("Marquee offset must reset to 0 on song change", 0f, offsetImmediatelyAfterSwitch, 0.5f)
        assertTrue("Song 2 long title must remain marquee-eligible", isMarqueeActive("now_playing_song_title"))
    }

    @Test
    fun albumName_displaysBetweenArtworkAndTitle_andHidesWhenBlank() {
        val songWithAlbum = createSong(id = 1L, title = "A Girl Like You", artist = "Edwyn Collins", album = "Gorgeous George")
        val songWithoutAlbum = createSong(id = 2L, title = "Single Track", artist = "Artist", album = "   ")
        var currentPlayback by mutableStateOf(
            PlaybackState(currentSong = songWithAlbum, queue = listOf(songWithAlbum, songWithoutAlbum), currentIndex = 0, durationMs = 200_000L)
        )

        composeRule.setContent {
            MinimalTheme {
                NowPlayingScreen(
                    playbackState = currentPlayback,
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

        composeRule.onNodeWithTag("now_playing_album_name").assertIsDisplayed()
        composeRule.onNodeWithText("Gorgeous George").assertIsDisplayed()

        val artworkBounds = composeRule.onNodeWithTag("now_playing_artwork").getUnclippedBoundsInRoot()
        val albumBounds = composeRule.onNodeWithTag("now_playing_album_name").getUnclippedBoundsInRoot()
        val titleBounds = composeRule.onNodeWithTag("now_playing_song_title").getUnclippedBoundsInRoot()

        assertTrue("Album Name must appear below Album Artwork", albumBounds.top.value >= artworkBounds.bottom.value)
        assertTrue("Album Name must appear above Song Title", albumBounds.bottom.value <= titleBounds.top.value + 1f)

        // Switch to song with blank album -> Album Name composable must not render empty placeholder
        composeRule.runOnUiThread {
            currentPlayback = currentPlayback.copy(currentSong = songWithoutAlbum, currentIndex = 1)
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("now_playing_album_name").assertDoesNotExist()
    }

    @Test
    fun artworkPaletteExtractor_extractsMultipleColorsAndCachesResult() = runBlocking {
        val artFile = createTestArtworkFile(
            fileName = "test_art_multicolor.png",
            leftColor = 0xFFE53935.toInt(),
            rightColor = 0xFF1E88E5.toInt(),
            bottomColor = 0xFFFDD835.toInt()
        )
        try {
            assertNull(ArtworkPaletteExtractor.getCachedGradientColors(artFile.absolutePath, isDarkSurface = true))

            val colors = ArtworkPaletteExtractor.extractGradientColors(artFile.absolutePath, isDarkSurface = true)
            assertNotNull("Expected extracted gradient colours from real artwork", colors)
            assertTrue("Expected 2-3 gradient colours, got ${colors!!.size}", colors.size in 2..3)
            assertNotEquals("Gradient colours must be distinct", colors[0], colors[1])

            val cached = ArtworkPaletteExtractor.getCachedGradientColors(artFile.absolutePath, isDarkSurface = true)
            assertEquals("Extracted palette must be cached by artwork identity", colors, cached)
        } finally {
            artFile.delete()
        }
    }

    @Test
    fun missingArtwork_usesFallbackWithoutGradient_andArtworkChangeUpdatesPalette() {
        val art1 = createTestArtworkFile(
            fileName = "test_art_warm.png",
            leftColor = 0xFFE65100.toInt(),
            rightColor = 0xFFC62828.toInt(),
            bottomColor = 0xFFFFB300.toInt()
        )
        val art2 = createTestArtworkFile(
            fileName = "test_art_cool.png",
            leftColor = 0xFF00695C.toInt(),
            rightColor = 0xFF1565C0.toInt(),
            bottomColor = 0xFF7B1FA2.toInt()
        )

        try {
            val songNoArt = createSong(id = 1L, album = "Fallback Album", artworkPath = null)
            val songArt1 = createSong(id = 2L, album = "Warm Album", artworkPath = art1.absolutePath)
            val songArt2 = createSong(id = 3L, album = "Cool Album", artworkPath = art2.absolutePath)

            var currentPlayback by mutableStateOf(
                PlaybackState(currentSong = songNoArt, queue = listOf(songNoArt, songArt1, songArt2), currentIndex = 0, durationMs = 200_000L)
            )

            composeRule.setContent {
                MinimalTheme {
                    NowPlayingScreen(
                        playbackState = currentPlayback,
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
            assertFalse("Missing artwork must use MaterialTheme fallback without gradient", isAlbumGradientActive())
            assertTrue("Fallback must have empty gradient list", albumGradientColors().isEmpty())

            // Update to artwork 1 -> gradient activates
            composeRule.runOnUiThread {
                currentPlayback = currentPlayback.copy(currentSong = songArt1, currentIndex = 1)
            }
            composeRule.waitUntil(timeoutMillis = 5_000L) { isAlbumGradientActive() }
            val warmColors = albumGradientColors()
            assertTrue("Artwork 1 must produce 2-3 gradient colours", warmColors.size in 2..3)

            // Update to artwork 2 -> gradient updates to new artwork's palette
            composeRule.runOnUiThread {
                currentPlayback = currentPlayback.copy(currentSong = songArt2, currentIndex = 2)
            }
            composeRule.waitUntil(timeoutMillis = 5_000L) {
                isAlbumGradientActive() && albumGradientColors() != warmColors
            }
            val coolColors = albumGradientColors()
            assertTrue("Artwork 2 must produce 2-3 gradient colours", coolColors.size in 2..3)
            assertNotEquals("Palette must update when artwork changes", warmColors, coolColors)
        } finally {
            art1.delete()
            art2.delete()
        }
    }

    @Test
    fun playbackPositionUpdates_doNotTriggerRedundantPaletteExtraction() {
        val extractionCalls = AtomicInteger(0)
        val countingProvider = object : ArtworkPaletteProvider {
            private val map = mutableMapOf<String, List<Color>>()

            override fun getCachedGradientColors(artworkPath: String?, isDarkSurface: Boolean): List<Color>? {
                if (artworkPath == null) return null
                return map["$artworkPath:$isDarkSurface"]
            }

            override suspend fun extractGradientColors(artworkPath: String?, isDarkSurface: Boolean): List<Color>? {
                if (artworkPath == null) return null
                extractionCalls.incrementAndGet()
                val colors = listOf(Color(0xFFFF8A65), Color(0xFF64B5F6), Color(0xFFBA68C8))
                map["$artworkPath:$isDarkSurface"] = colors
                return colors
            }
        }

        val song = createSong(id = 99L, album = "Cached Album", artworkPath = "/virtual/cached_cover.jpg")
        var currentPlayback by mutableStateOf(
            PlaybackState(
                currentSong = song,
                queue = listOf(song),
                currentIndex = 0,
                isPlaying = true,
                positionMs = 0L,
                durationMs = 240_000L
            )
        )

        composeRule.setContent {
            MinimalTheme {
                NowPlayingScreen(
                    playbackState = currentPlayback,
                    onBack = {},
                    onPlayPause = {},
                    onNext = {},
                    onPrevious = {},
                    onSeek = {},
                    onToggleShuffle = {},
                    onCycleRepeat = {},
                    onToggleFavorite = {},
                    onShowSongInfo = {},
                    paletteProvider = countingProvider
                )
            }
        }

        composeRule.waitUntil(timeoutMillis = 3_000L) { isAlbumGradientActive() }
        assertEquals("Palette should be extracted once for initial artwork", 1, extractionCalls.get())

        // Simulate 25 playback position updates (400ms ticks during playback)
        for (tick in 1..25) {
            composeRule.runOnUiThread {
                currentPlayback = currentPlayback.copy(positionMs = tick * 400L)
            }
            composeRule.waitForIdle()
        }

        assertEquals(
            "Playback position updates must NOT re-trigger palette extraction",
            1,
            extractionCalls.get()
        )
    }

    @Test
    fun shortAlbumName_remainsStatic_andLongAlbumName_scrollsIndependentlyWithGradientPreserved() {
        val art1 = createTestArtworkFile(
            fileName = "test_album_marquee_art1.png",
            leftColor = 0xFFD81B60.toInt(),
            rightColor = 0xFF1E88E5.toInt(),
            bottomColor = 0xFFFFB300.toInt()
        )
        val art2 = createTestArtworkFile(
            fileName = "test_album_marquee_art2.png",
            leftColor = 0xFF00897B.toInt(),
            rightColor = 0xFF3949AB.toInt(),
            bottomColor = 0xFF8E24AA.toInt()
        )

        try {
            val shortAlbumSong = createSong(
                id = 101L,
                title = "Brief",
                artist = "Solo",
                album = "Short Album",
                artworkPath = art1.absolutePath
            )
            val longAlbumSong = createSong(
                id = 102L,
                title = "Brief",
                artist = "Solo",
                album = "An Exceptionally Long Collector's Deluxe Remastered Anniversary Edition Album Name",
                artworkPath = art1.absolutePath
            )
            val nextLongAlbumSong = createSong(
                id = 103L,
                title = "Brief Two",
                artist = "Solo Two",
                album = "Another Very Long Complete Symphonic Anthology Live Recording Album Title",
                artworkPath = art2.absolutePath
            )

            var currentPlayback by mutableStateOf(
                PlaybackState(
                    currentSong = shortAlbumSong,
                    queue = listOf(shortAlbumSong, longAlbumSong, nextLongAlbumSong),
                    currentIndex = 0,
                    durationMs = 200_000L
                )
            )
            var playPauseClicks = 0

            composeRule.mainClock.autoAdvance = false
            composeRule.setContent {
                MinimalTheme {
                    Box(modifier = Modifier.width(320.dp)) {
                        NowPlayingScreen(
                            playbackState = currentPlayback,
                            onBack = {},
                            onPlayPause = { playPauseClicks++ },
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

            // 1. Short album name remains static
            composeRule.mainClock.advanceTimeBy(1800L)
            composeRule.waitForIdle()
            assertFalse("Short album name must stay static", isMarqueeActive("now_playing_album_name"))
            assertEquals(0f, marqueeOffsetPx("now_playing_album_name"), 0.01f)

            // 2. Long album name activates marquee independently while short title & artist stay static
            composeRule.runOnUiThread {
                currentPlayback = currentPlayback.copy(currentSong = longAlbumSong, currentIndex = 1)
            }
            composeRule.waitUntil(timeoutMillis = 5_000L) {
                composeRule.mainClock.advanceTimeByFrame()
                isAlbumGradientActive()
            }
            assertTrue("Long album name must activate marquee", isMarqueeActive("now_playing_album_name"))
            assertFalse("Short title must stay static while album scrolls", isMarqueeActive("now_playing_song_title"))
            assertFalse("Short artist must stay static while album scrolls", isMarqueeActive("now_playing_song_artist"))

            composeRule.mainClock.advanceTimeBy(1800L)
            composeRule.waitForIdle()
            val albumOffsetDuringScroll = marqueeOffsetPx("now_playing_album_name")
            assertTrue("Long album name must scroll left (offset=$albumOffsetDuringScroll)", albumOffsetDuringScroll > 0f)
            assertEquals(0f, marqueeOffsetPx("now_playing_song_title"), 0.01f)
            assertEquals(0f, marqueeOffsetPx("now_playing_song_artist"), 0.01f)

            // Album gradient must remain active while marquee is scrolling
            assertTrue("Album gradient must remain active during marquee scrolling", isAlbumGradientActive())
            val firstGradientColors = albumGradientColors()
            assertTrue("Expected 2-3 gradient stops", firstGradientColors.size in 2..3)

            // 3. Song change resets album marquee to 0f and updates gradient for new artwork
            composeRule.runOnUiThread {
                currentPlayback = currentPlayback.copy(currentSong = nextLongAlbumSong, currentIndex = 2)
            }
            composeRule.waitForIdle()
            assertEquals(
                "Album marquee offset must reset to 0 on song change",
                0f,
                marqueeOffsetPx("now_playing_album_name"),
                0.5f
            )

            composeRule.waitUntil(timeoutMillis = 5_000L) {
                composeRule.mainClock.advanceTimeByFrame()
                isAlbumGradientActive() && albumGradientColors() != firstGradientColors
            }
            assertNotEquals("Artwork change must update album gradient", firstGradientColors, albumGradientColors())

            // 4. Existing playback controls remain functional
            composeRule.onNodeWithTag("now_playing_play_pause").performClick()
            assertEquals("Play/Pause control callback must remain intact", 1, playPauseClicks)
        } finally {
            art1.delete()
            art2.delete()
        }
    }
}
