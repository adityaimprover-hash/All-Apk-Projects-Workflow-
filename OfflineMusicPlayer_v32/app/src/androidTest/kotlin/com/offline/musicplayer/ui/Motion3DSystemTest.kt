package com.offline.musicplayer.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertDoesNotExist
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import com.offline.musicplayer.core.model.Song
import com.offline.musicplayer.ui.motion.Motion3DExpandablePanel
import com.offline.musicplayer.ui.motion.Motion3DPlayPauseIcon
import com.offline.musicplayer.ui.motion.Motion3DSwitch
import com.offline.musicplayer.ui.motion.ProvideMotionConfig
import com.offline.musicplayer.ui.screens.CollectionDetailScreen
import com.offline.musicplayer.ui.screens.SettingsScreen
import com.offline.musicplayer.ui.theme.MinimalTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class Motion3DSystemTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun sampleSong(id: Long) = Song(
        id = id,
        contentUri = "content://media/external/audio/media/$id",
        filePath = "/Music/Track$id.flac",
        folderPath = "/Music",
        folderName = "Music",
        title = "Track $id",
        artist = "Artist $id",
        album = "3D Motion Album",
        albumArtist = "Artist $id",
        genre = "Electronic",
        year = 2026,
        trackNumber = id.toInt(),
        discNumber = "1",
        composer = "",
        durationMs = 180_000L,
        bitrateKbps = 960,
        sampleRateHz = 48000,
        audioCodec = "FLAC",
        artworkPath = null,
        dateAddedSec = 1_700_000_000L,
        dateModifiedSec = 1_700_000_000L,
        fileSizeBytes = 10_000_000L,
        isFavorite = false,
        lastPlayedAtMs = 0L
    )

    @Test
    fun motion3DSwitch_andExpandablePanel_handleRapidRepeatedTogglesCleanly() {
        var checked by mutableStateOf(false)
        var toggleCount = 0

        composeRule.setContent {
            ProvideMotionConfig(forceReducedMotion = false) {
                MinimalTheme {
                    Column {
                        Motion3DSwitch(
                            checked = checked,
                            onCheckedChange = {
                                checked = it
                                toggleCount++
                            },
                            modifier = Modifier.testTag("test_motion3d_switch")
                        )
                        Motion3DExpandablePanel(visible = checked) {
                            Text("Expanded Panel Content", modifier = Modifier.testTag("test_expanded_content"))
                        }
                    }
                }
            }
        }

        val sw = composeRule.onNodeWithTag("test_motion3d_switch")
        sw.assertIsOff()
        composeRule.onNodeWithTag("test_expanded_content").assertDoesNotExist()

        sw.performClick()
        sw.performClick()
        sw.performClick()
        composeRule.waitForIdle()

        assertEquals(3, toggleCount)
        assertTrue(checked)
        sw.assertIsOn()
        composeRule.onNodeWithText("Expanded Panel Content").assertIsDisplayed()

        sw.performClick()
        composeRule.waitForIdle()
        assertFalse(checked)
        sw.assertIsOff()
        composeRule.onNodeWithTag("test_expanded_content").assertDoesNotExist()
    }

    @Test
    fun settingsScreen_renders3DCategoryCardsAndExpandableAboutSection() {
        composeRule.setContent {
            ProvideMotionConfig(forceReducedMotion = false) {
                MinimalTheme {
                    SettingsScreen(
                        isScanning = false,
                        onBack = {},
                        onRescanLibrary = {},
                        onAddCustomFolder = {},
                        onOpenDecoderDiagnostics = {}
                    )
                }
            }
        }

        composeRule.onNodeWithTag("settings_category_library").assertIsDisplayed()
        composeRule.onNodeWithTag("settings_category_audio").assertIsDisplayed()
        composeRule.onNodeWithTag("settings_about_details_panel").assertDoesNotExist()

        composeRule.onNodeWithTag("settings_about_expand_row").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("settings_about_details_panel").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Motion Engine").assertIsDisplayed()
    }

    @Test
    fun collectionDetailScreen_renders3DParallaxHeaderAndPlaysSongsCleanly() {
        var playedIndex = -1
        val tracks = listOf(sampleSong(1L), sampleSong(2L), sampleSong(3L))

        composeRule.setContent {
            ProvideMotionConfig(forceReducedMotion = false) {
                MinimalTheme {
                    CollectionDetailScreen(
                        title = "3D Motion Album",
                        subtitle = null,
                        songs = tracks,
                        currentSongId = 1L,
                        onBack = {},
                        onPlaySongs = { _, idx -> playedIndex = idx },
                        onToggleFavorite = {},
                        onAddToPlaylist = {},
                        onShowInfo = {},
                        onShare = {},
                        onDelete = {}
                    )
                }
            }
        }

        composeRule.onNodeWithTag("collection_3d_header").assertIsDisplayed()
        composeRule.onNodeWithTag("collection_header_artwork").assertIsDisplayed()
        composeRule.onNodeWithTag("collection_play_all_button").performClick()
        assertEquals(0, playedIndex)
    }

    @Test
    fun reducedMotionMode_keepsControlsResponsiveAndPlayPauseMorphFunctional() {
        var playing by mutableStateOf(false)

        composeRule.setContent {
            ProvideMotionConfig(forceReducedMotion = true) {
                MinimalTheme {
                    Column {
                        Motion3DSwitch(
                            checked = playing,
                            onCheckedChange = { playing = it },
                            modifier = Modifier.testTag("reduced_motion_switch")
                        )
                        Motion3DPlayPauseIcon(
                            isPlaying = playing,
                            tint = Color.White,
                            iconSize = 28.dp
                        )
                    }
                }
            }
        }

        composeRule.onNodeWithContentDescription("Play").assertIsDisplayed()
        composeRule.onNodeWithTag("reduced_motion_switch").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("reduced_motion_switch").assertIsOn()
        composeRule.onNodeWithContentDescription("Pause").assertIsDisplayed()
    }
}
