package com.offline.musicplayer.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.offline.musicplayer.core.model.PlaybackState
import com.offline.musicplayer.core.model.RepeatMode
import com.offline.musicplayer.core.model.Song
import com.offline.musicplayer.ui.components.MiniPlayerBar
import com.offline.musicplayer.ui.screens.CollectionDetailScreen
import com.offline.musicplayer.ui.screens.DecoderDiagnosticsScreen
import com.offline.musicplayer.ui.screens.NowPlayingScreen
import com.offline.musicplayer.ui.screens.PlayerThemePickerScreen
import com.offline.musicplayer.ui.theme.MinimalTheme
import com.offline.musicplayer.ui.theme.PlayerTheme
import com.offline.musicplayer.ui.viewmodel.DecoderDiagnosticsUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class V28UiAlignmentAuditTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun sampleSongs(): List<Song> = listOf(
        Song(
            id = 1L,
            contentUri = "content://media/external/audio/media/1",
            filePath = "/storage/emulated/0/Music/Khamoshiyan.flac",
            folderPath = "/storage/emulated/0/Music",
            folderName = "Music",
            title = "Khamoshiyan (Title Track)",
            artist = "Arijit Singh",
            album = "Khamoshiyan (Original Motion Picture Soundtrack)",
            albumArtist = "Jeet Gannguli",
            genre = "Soundtrack",
            year = 2015,
            trackNumber = 1,
            discNumber = "1",
            composer = "",
            durationMs = 335_000L,
            bitrateKbps = 960,
            sampleRateHz = 48000,
            audioCodec = "FLAC",
            artworkPath = null,
            dateAddedSec = 100L,
            dateModifiedSec = 100L,
            fileSizeBytes = 32_000_000L,
            isFavorite = false,
            lastPlayedAtMs = 0L
        ),
        Song(
            id = 2L,
            contentUri = "content://media/external/audio/media/2",
            filePath = "/storage/emulated/0/Music/Track2.flac",
            folderPath = "/storage/emulated/0/Music",
            folderName = "Music",
            title = "Second Track With A Very Long Title To Verify Non-Overlap",
            artist = "Artist Two",
            album = "Album Two",
            albumArtist = "Artist Two",
            genre = "Pop",
            year = 2024,
            trackNumber = 2,
            discNumber = "1",
            composer = "",
            durationMs = 210_000L,
            bitrateKbps = 960,
            sampleRateHz = 48000,
            audioCodec = "FLAC",
            artworkPath = null,
            dateAddedSec = 200L,
            dateModifiedSec = 200L,
            fileSizeBytes = 20_000_000L,
            isFavorite = true,
            lastPlayedAtMs = 0L
        )
    )

    @Test
    fun minimalNowPlaying_headerTitleNeverOverlapsActions_across320_360_and_412dp() {
        val songs = sampleSongs()
        val playback = PlaybackState(
            currentSong = songs.first(),
            queue = songs,
            currentIndex = 0,
            isPlaying = true,
            positionMs = 45_000L,
            durationMs = songs.first().durationMs,
            shuffleEnabled = false,
            repeatMode = RepeatMode.OFF
        )
        var widthDp by mutableStateOf(360.dp)
        var queueClicks = 0
        var themeClicks = 0
        var favClicks = 0
        var infoClicks = 0

        composeRule.setContent {
            MinimalTheme {
                Box(modifier = Modifier.width(widthDp).height(740.dp)) {
                    NowPlayingScreen(
                        playbackState = playback,
                        onBack = {},
                        onPlayPause = {},
                        onNext = {},
                        onPrevious = {},
                        onSeek = {},
                        onToggleShuffle = {},
                        onCycleRepeat = {},
                        onToggleFavorite = { favClicks++ },
                        onShowSongInfo = { infoClicks++ },
                        selectedTheme = PlayerTheme.MINIMAL,
                        onOpenThemePicker = { themeClicks++ },
                        onOpenQueue = { queueClicks++ }
                    )
                }
            }
        }

        for (targetWidth in listOf(320.dp, 360.dp, 412.dp)) {
            composeRule.runOnUiThread { widthDp = targetWidth }
            composeRule.waitForIdle()

            val topBar = composeRule.onNodeWithTag("now_playing_top_bar").getUnclippedBoundsInRoot()
            val backBtn = composeRule.onNodeWithTag("now_playing_back_button").getUnclippedBoundsInRoot()
            val title = composeRule.onNodeWithTag("now_playing_title").getUnclippedBoundsInRoot()
            val actions = composeRule.onNodeWithTag("now_playing_actions").getUnclippedBoundsInRoot()
            val themeBtn = composeRule.onNodeWithTag("now_playing_theme_picker_button").getUnclippedBoundsInRoot()
            val infoBtn = composeRule.onNodeWithTag("now_playing_info_button").getUnclippedBoundsInRoot()

            assertTrue(
                "[$targetWidth] Title left (${title.left.value}) must clear Back button right (${backBtn.right.value})",
                title.left.value >= backBtn.right.value - 0.5f
            )
            assertTrue(
                "[$targetWidth] Title right (${title.right.value}) must NOT overlap trailing actions left (${actions.left.value})",
                title.right.value <= actions.left.value + 0.5f
            )
            assertTrue(
                "[$targetWidth] Theme and Info buttons must not overlap",
                themeBtn.right.value <= infoBtn.left.value + 0.5f
            )
            val barCenterX = (topBar.left.value + topBar.right.value) / 2f
            val titleCenterX = (title.left.value + title.right.value) / 2f
            assertEquals("[$targetWidth] Title must remain centered at 50% width", barCenterX, titleCenterX, 2.0f)

            // Favorite & Queue buttons must be cleanly aligned inside song info row with zero overlap
            val favBtn = composeRule.onNodeWithTag("now_playing_favorite_button").getUnclippedBoundsInRoot()
            val queueBtn = composeRule.onNodeWithTag("now_playing_queue_button").getUnclippedBoundsInRoot()
            assertTrue("[$targetWidth] Favorite and Queue buttons must not overlap", favBtn.right.value <= queueBtn.left.value + 0.5f)
            assertEquals("[$targetWidth] Favorite and Queue must share vertical alignment", favBtn.top.value, queueBtn.top.value, 1.5f)
        }

        // Verify all 4 actions remain functional
        composeRule.onNodeWithTag("now_playing_theme_picker_button").performClick()
        composeRule.onNodeWithTag("now_playing_info_button").performClick()
        composeRule.onNodeWithTag("now_playing_favorite_button").performClick()
        composeRule.onNodeWithTag("now_playing_queue_button").performClick()
        assertEquals(1, themeClicks)
        assertEquals(1, infoClicks)
        assertEquals(1, favClicks)
        assertEquals(1, queueClicks)
    }

    @Test
    fun allThreePlayerThemes_renderWithoutHeaderOrControlOverlap_inLandscape() {
        val songs = sampleSongs()
        val playback = PlaybackState(
            currentSong = songs.first(),
            queue = songs,
            currentIndex = 0,
            isPlaying = true,
            positionMs = 60_000L,
            durationMs = songs.first().durationMs
        )
        var theme by mutableStateOf(PlayerTheme.MINIMAL)

        composeRule.setContent {
            MinimalTheme {
                Box(modifier = Modifier.width(640.dp).height(360.dp)) {
                    NowPlayingScreen(
                        playbackState = playback,
                        onBack = {},
                        onPlayPause = {},
                        onNext = {},
                        onPrevious = {},
                        onSeek = {},
                        onToggleShuffle = {},
                        onCycleRepeat = {},
                        onToggleFavorite = {},
                        onShowSongInfo = {},
                        selectedTheme = theme,
                        onOpenThemePicker = {},
                        onOpenQueue = {}
                    )
                }
            }
        }

        for (candidate in PlayerTheme.entries) {
            composeRule.runOnUiThread { theme = candidate }
            composeRule.waitForIdle()

            val topBar = composeRule.onNodeWithTag("now_playing_top_bar").assertIsDisplayed().getUnclippedBoundsInRoot()
            val backBtn = composeRule.onNodeWithTag("now_playing_back_button").getUnclippedBoundsInRoot()
            val actions = composeRule.onNodeWithTag("now_playing_actions").getUnclippedBoundsInRoot()
            val playBtn = composeRule.onNodeWithTag("now_playing_play_pause").assertIsDisplayed().getUnclippedBoundsInRoot()

            assertTrue("[$candidate] Back and actions must not overlap", backBtn.right.value <= actions.left.value + 0.5f)
            assertTrue("[$candidate] Play button must sit cleanly below top bar", playBtn.top.value >= topBar.bottom.value - 1.0f)
        }
    }

    @Test
    fun playerThemePicker_indicatorDotsMeetAccessibleTouchTargetSize() {
        val songs = sampleSongs()
        val playback = PlaybackState(
            currentSong = songs.first(),
            queue = songs,
            currentIndex = 0,
            isPlaying = false,
            positionMs = 10_000L,
            durationMs = songs.first().durationMs
        )

        composeRule.setContent {
            MinimalTheme {
                Box(modifier = Modifier.width(360.dp).height(740.dp)) {
                    PlayerThemePickerScreen(
                        selectedTheme = PlayerTheme.MINIMAL,
                        playbackState = playback,
                        onApplyTheme = {},
                        onBack = {}
                    )
                }
            }
        }

        val backBounds = composeRule.onNodeWithTag("player_theme_picker_back").getUnclippedBoundsInRoot()
        val titleBounds = composeRule.onNodeWithTag("player_theme_picker_title").getUnclippedBoundsInRoot()
        assertTrue("Theme picker title must not overlap Back icon", titleBounds.left.value >= backBounds.right.value - 0.5f)

        for (theme in PlayerTheme.entries) {
            val dotBounds = composeRule.onNodeWithTag("theme_picker_dot_${theme.name.lowercase()}").getUnclippedBoundsInRoot()
            assertTrue(
                "Dot touch width for ${theme.name} must be >= 32.dp",
                (dotBounds.right.value - dotBounds.left.value) >= 31.5f
            )
            assertTrue(
                "Dot touch height for ${theme.name} must be >= 32.dp",
                (dotBounds.bottom.value - dotBounds.top.value) >= 31.5f
            )
        }
    }

    @Test
    fun collectionDetail_keepsHeaderUncrowdedAndAlignsPlayShuffleBar() {
        val songs = sampleSongs()

        composeRule.setContent {
            MinimalTheme {
                Box(modifier = Modifier.width(320.dp).height(640.dp)) {
                    CollectionDetailScreen(
                        title = "Very Long Playlist Title For Narrow Screen Alignment Audit",
                        subtitle = "Empty",
                        songs = songs,
                        currentSongId = songs.first().id,
                        onBack = {},
                        onPlaySongs = { _, _ -> },
                        onToggleFavorite = {},
                        onAddToPlaylist = {},
                        onShowInfo = {},
                        onShare = {},
                        onDelete = {},
                        onRenameCollection = {},
                        onReorderSongs = {}
                    )
                }
            }
        }

        val titleBounds = composeRule.onNodeWithTag("collection_title").getUnclippedBoundsInRoot()
        val reorderBounds = composeRule.onNodeWithTag("collection_reorder_button").getUnclippedBoundsInRoot()
        val renameBounds = composeRule.onNodeWithTag("collection_rename_button").getUnclippedBoundsInRoot()
        assertTrue("Collection title must not overlap Reorder icon", titleBounds.right.value <= reorderBounds.left.value + 1.0f)
        assertTrue("Reorder and Rename icons must not overlap", reorderBounds.right.value <= renameBounds.left.value + 0.5f)

        val playAll = composeRule.onNodeWithTag("collection_play_all").assertIsDisplayed().getUnclippedBoundsInRoot()
        val shuffleAll = composeRule.onNodeWithTag("collection_shuffle_all").assertIsDisplayed().getUnclippedBoundsInRoot()
        assertTrue("Play All and Shuffle must not overlap", playAll.right.value < shuffleAll.left.value)
        assertEquals("Play All and Shuffle must share width", playAll.right.value - playAll.left.value, shuffleAll.right.value - shuffleAll.left.value, 2.0f)
    }

    @Test
    fun miniPlayerBar_andDecoderDiagnostics_alignCleanlyOn320dpNarrowScreen() {
        val songs = sampleSongs()
        val playback = PlaybackState(
            currentSong = songs[1],
            queue = songs,
            currentIndex = 1,
            isPlaying = false,
            positionMs = 0L,
            durationMs = songs[1].durationMs
        )

        composeRule.setContent {
            MinimalTheme {
                Box(modifier = Modifier.width(320.dp).height(640.dp)) {
                    DecoderDiagnosticsScreen(
                        state = DecoderDiagnosticsUiState(),
                        onBack = {},
                        onRefresh = {},
                        onClearResults = {},
                        onRunAllTests = {},
                        onRunSingleTest = {},
                        onRunSingleTestWithUri = { _, _ -> }
                    )
                    MiniPlayerBar(
                        playbackState = playback,
                        onOpenNowPlaying = {},
                        onPrevious = {},
                        onPlayPause = {},
                        onNext = {}
                    )
                }
            }
        }

        val prev = composeRule.onNodeWithTag("mini_player_previous_button").getUnclippedBoundsInRoot()
        val play = composeRule.onNodeWithTag("mini_player_play_pause_button").getUnclippedBoundsInRoot()
        val next = composeRule.onNodeWithTag("mini_player_next_button").getUnclippedBoundsInRoot()
        assertTrue("MiniPlayer Previous -> Play/Pause must not overlap on 320dp", prev.right.value <= play.left.value + 0.5f)
        assertTrue("MiniPlayer Play/Pause -> Next must not overlap on 320dp", play.right.value <= next.left.value + 0.5f)
    }
}
