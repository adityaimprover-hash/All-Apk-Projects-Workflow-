package com.offline.musicplayer.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.offline.musicplayer.core.model.PlaybackState
import com.offline.musicplayer.core.model.Song
import com.offline.musicplayer.ui.components.MiniPlayerBar
import com.offline.musicplayer.ui.motion.AppNavTransitions
import com.offline.musicplayer.ui.motion.LocalMotionSettings
import com.offline.musicplayer.ui.motion.MorphingPlayPauseIcon
import com.offline.musicplayer.ui.motion.MotionSettings
import com.offline.musicplayer.ui.motion.PlayPauseMorphProgressKey
import com.offline.musicplayer.ui.motion.ProvideMotionSettings
import com.offline.musicplayer.ui.screens.NowPlayingScreen
import com.offline.musicplayer.ui.screens.SettingsScreen
import com.offline.musicplayer.ui.theme.MinimalTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class MotionAndTransitionsInstrumentationTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun song(id: Long, title: String, artist: String, album: String) = Song(
        id = id,
        contentUri = "content://media/external/audio/media/$id",
        filePath = "/Music/$title.flac",
        folderPath = "/Music",
        folderName = "Music",
        title = title,
        artist = artist,
        album = album,
        albumArtist = artist,
        genre = "Electronic",
        year = 2025,
        trackNumber = id.toInt(),
        discNumber = "1",
        composer = "",
        durationMs = 210_000L,
        bitrateKbps = 960,
        sampleRateHz = 48000,
        audioCodec = "FLAC",
        artworkPath = null,
        dateAddedSec = 1_700_000_000L,
        dateModifiedSec = 1_700_000_000L,
        fileSizeBytes = 12_000_000L,
        isFavorite = false,
        lastPlayedAtMs = 0L
    )

    @Test
    fun morphingPlayPauseIcon_interpolatesSmoothlyAndRecoversOnRapidInterruptions() {
        var playing by mutableStateOf(false)

        composeRule.setContent {
            ProvideMotionSettings(MotionSettings(reducedMotion = false, animatorDurationScale = 1f)) {
                MinimalTheme {
                    Box(modifier = Modifier.size(64.dp)) {
                        MorphingPlayPauseIcon(
                            isPlaying = playing,
                            size = 32.dp,
                            modifier = Modifier.testTag("morph_play_pause")
                        )
                    }
                }
            }
        }

        composeRule.waitForIdle()
        val p0 = composeRule.onNodeWithTag("morph_play_pause").fetchSemanticsNode().config[PlayPauseMorphProgressKey]
        assertEquals(0f, p0, 0.01f)
        composeRule.onNodeWithContentDescription("Play").assertIsDisplayed()

        composeRule.runOnUiThread { playing = true }
        composeRule.mainClock.advanceTimeBy(60L)
        composeRule.runOnUiThread { playing = false }
        composeRule.mainClock.advanceTimeBy(40L)
        composeRule.runOnUiThread { playing = true }
        composeRule.waitForIdle()

        val pFinal = composeRule.onNodeWithTag("morph_play_pause").fetchSemanticsNode().config[PlayPauseMorphProgressKey]
        assertEquals("Morph must settle cleanly to 1.0 (Pause) after interrupted rapid taps", 1f, pFinal, 0.01f)
        composeRule.onNodeWithContentDescription("Pause").assertIsDisplayed()
    }

    @Test
    fun reducedMotionSetting_snapsPlayPauseMorphImmediately() {
        var playing by mutableStateOf(false)

        composeRule.setContent {
            ProvideMotionSettings(MotionSettings(reducedMotion = true, animatorDurationScale = 0f)) {
                MinimalTheme {
                    MorphingPlayPauseIcon(
                        isPlaying = playing,
                        size = 32.dp,
                        modifier = Modifier.testTag("reduced_morph_play_pause")
                    )
                }
            }
        }

        composeRule.runOnUiThread { playing = true }
        composeRule.waitForIdle()
        val p = composeRule.onNodeWithTag("reduced_morph_play_pause").fetchSemanticsNode().config[PlayPauseMorphProgressKey]
        assertEquals(1f, p, 0.01f)
    }

    @Test
    fun forwardAndBackNavigation_andRapidTrackChanges_remainStableWithoutBlankFrames() {
        val s1 = song(1L, "First Horizon", "Artist One", "Dawn")
        val s2 = song(2L, "Second Pulse", "Artist Two", "Dusk")
        var playback by mutableStateOf(PlaybackState(currentSong = s1, queue = listOf(s1, s2), currentIndex = 0, isPlaying = true, durationMs = s1.durationMs))

        composeRule.setContent {
            ProvideMotionSettings(MotionSettings(reducedMotion = false, animatorDurationScale = 1f)) {
                MinimalTheme {
                    val motion = LocalMotionSettings.current
                    val nav = rememberNavController()
                    NavHost(
                        navController = nav,
                        startDestination = "settings",
                        enterTransition = { AppNavTransitions.forwardEnter(motion) },
                        exitTransition = { AppNavTransitions.forwardExit(motion) },
                        popEnterTransition = { AppNavTransitions.backEnter(motion) },
                        popExitTransition = { AppNavTransitions.backExit(motion) }
                    ) {
                        composable("settings") {
                            SettingsScreen(
                                isScanning = false,
                                onBack = {},
                                onRescanLibrary = {},
                                onAddCustomFolder = {},
                                onOpenDecoderDiagnostics = {},
                                onOpenSpatialAudio = { nav.navigate("now_playing") },
                                onOpenSoundEffects = {}
                            )
                        }
                        composable(
                            route = "now_playing",
                            enterTransition = { AppNavTransitions.playerExpandEnter(motion) },
                            popExitTransition = { AppNavTransitions.playerCollapseExit(motion) }
                        ) {
                            NowPlayingScreen(
                                playbackState = playback,
                                onBack = { nav.popBackStack() },
                                onPlayPause = { playback = playback.copy(isPlaying = !playback.isPlaying) },
                                onNext = { playback = playback.copy(currentSong = s2, currentIndex = 1) },
                                onPrevious = { playback = playback.copy(currentSong = s1, currentIndex = 0) },
                                onSeek = {},
                                onToggleShuffle = {},
                                onCycleRepeat = {},
                                onToggleFavorite = {},
                                onShowSongInfo = {}
                            )
                        }
                    }
                }
            }
        }

        composeRule.onNodeWithText("Spatial Audio").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("First Horizon").assertIsDisplayed()

        composeRule.onNodeWithContentDescription("Next").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Second Pulse").assertIsDisplayed()

        composeRule.onNodeWithTag("now_playing_play_pause").performClick()
        composeRule.waitForIdle()
        assertTrue(!playback.isPlaying)

        composeRule.onNodeWithTag("now_playing_back_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("settings_top_bar").assertIsDisplayed()
    }

    @Test
    fun miniPlayerBar_rendersMorphingPlayPauseAndRespondsToTaps() {
        val s1 = song(1L, "Mini Track", "Mini Artist", "Mini Album")
        var playing by mutableStateOf(true)
        var nextClicks = 0

        composeRule.setContent {
            ProvideMotionSettings(MotionSettings(reducedMotion = false, animatorDurationScale = 1f)) {
                MinimalTheme {
                    MiniPlayerBar(
                        playbackState = PlaybackState(currentSong = s1, isPlaying = playing, durationMs = s1.durationMs),
                        onOpenNowPlaying = {},
                        onPlayPause = { playing = !playing },
                        onNext = { nextClicks++ }
                    )
                }
            }
        }

        composeRule.onNodeWithTag("mini_player_play_pause").performClick()
        composeRule.onNodeWithTag("mini_player_next").performClick()
        composeRule.waitForIdle()
        assertTrue(!playing)
        assertEquals(1, nextClicks)
    }
}
