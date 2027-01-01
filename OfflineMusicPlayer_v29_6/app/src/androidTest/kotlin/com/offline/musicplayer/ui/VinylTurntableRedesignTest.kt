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
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import com.offline.musicplayer.core.model.PlaybackState
import com.offline.musicplayer.core.model.RepeatMode
import com.offline.musicplayer.core.model.Song
import com.offline.musicplayer.ui.components.VinylDiscRotationKey
import com.offline.musicplayer.ui.components.VinylIsSpinningKey
import com.offline.musicplayer.ui.components.VinylTonearmAngleKey
import com.offline.musicplayer.ui.components.VinylTurntableMath
import com.offline.musicplayer.ui.screens.NowPlayingScreen
import com.offline.musicplayer.ui.theme.MinimalTheme
import com.offline.musicplayer.ui.theme.PlayerTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class VinylTurntableRedesignTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun song(id: Long, title: String, artist: String, artworkPath: String? = null): Song = Song(
        id = id,
        contentUri = "content://media/external/audio/media/$id",
        filePath = "/storage/emulated/0/Music/$title.flac",
        folderPath = "/storage/emulated/0/Music",
        folderName = "Music",
        title = title,
        artist = artist,
        album = "Vinyl Album $id",
        albumArtist = artist,
        genre = "Indie",
        year = 2024,
        trackNumber = id.toInt(),
        discNumber = "1",
        composer = "",
        durationMs = 200_000L,
        bitrateKbps = 960,
        sampleRateHz = 48000,
        audioCodec = "FLAC",
        artworkPath = artworkPath,
        dateAddedSec = 1_700_000_000L,
        dateModifiedSec = 1_700_000_000L,
        fileSizeBytes = 22_000_000L,
        isFavorite = false,
        lastPlayedAtMs = 0L
    )

    @Test
    fun vinylTurntable_synchronizesTonearmAndRotationWithPlayPauseAndTrackChanges() {
        val track1 = song(1L, "BLUE", "Billie Eilish")
        val track2 = song(2L, "Birds of a Feather", "Billie Eilish")

        var playbackState by mutableStateOf(
            PlaybackState(
                currentSong = track1,
                queue = listOf(track1, track2),
                currentIndex = 0,
                isPlaying = false,
                positionMs = 10_000L,
                durationMs = 200_000L,
                shuffleEnabled = false,
                repeatMode = RepeatMode.OFF
            )
        )

        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            MinimalTheme {
                Box(modifier = Modifier.width(360.dp).height(760.dp)) {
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
                        onShowSongInfo = {},
                        selectedTheme = PlayerTheme.VINYL,
                        onOpenThemePicker = {},
                        onOpenQueue = {}
                    )
                }
            }
        }
        composeRule.mainClock.advanceTimeBy(600L)
        composeRule.waitForIdle()

        // 1. Paused state: vinyl stationary, stylus resting on the outer groove at its natural position
        val pausedStage = composeRule.onNodeWithTag("vinyl_turntable_stage").assertIsDisplayed().fetchSemanticsNode()
        assertFalse(pausedStage.config[VinylIsSpinningKey])
        assertEquals(VinylTurntableMath.STYLUS_ENGAGED_ANGLE_DEG, pausedStage.config[VinylTonearmAngleKey], 0.5f)
        composeRule.onNodeWithTag("vinyl_artwork_surface").assertIsDisplayed()
        composeRule.onNodeWithTag("vinyl_tonearm").assertIsDisplayed()

        // 2. Start playback: vinyl rotates smoothly & tonearm moves over playable grooves
        composeRule.runOnUiThread {
            playbackState = playbackState.copy(isPlaying = true, positionMs = 40_000L)
        }
        composeRule.mainClock.advanceTimeBy(1_200L)
        composeRule.waitForIdle()

        val playingStage = composeRule.onNodeWithTag("vinyl_turntable_stage").fetchSemanticsNode()
        val angleWhilePlaying = playingStage.config[VinylTonearmAngleKey]
        val rotationWhilePlaying = playingStage.config[VinylDiscRotationKey]
        assertTrue("Vinyl must be spinning during playback", playingStage.config[VinylIsSpinningKey])
        assertTrue("Vinyl must advance rotation angle while playing ($rotationWhilePlaying)", rotationWhilePlaying > 10f)
        assertEquals(
            "Tonearm must hold its natural position over the outer groove while the vinyl rotates",
            VinylTurntableMath.STYLUS_ENGAGED_ANGLE_DEG,
            angleWhilePlaying,
            0.5f
        )
        assertTrue(
            "Stylus must sit on the outer playable groove ($angleWhilePlaying°)",
            VinylTurntableMath.stylusRadiusFraction(angleWhilePlaying) <= VinylTurntableMath.PLAYABLE_OUTER_RADIUS_FRACTION
        )

        // 3. Pause playback: vinyl holds its exact angle (no snap back to 0°); tonearm smoothly parks
        composeRule.runOnUiThread {
            playbackState = playbackState.copy(isPlaying = false)
        }
        composeRule.mainClock.advanceTimeBy(700L)
        composeRule.waitForIdle()

        val afterPauseStage = composeRule.onNodeWithTag("vinyl_turntable_stage").fetchSemanticsNode()
        assertFalse(afterPauseStage.config[VinylIsSpinningKey])
        assertEquals(
            "Vinyl must hold its rotation angle when paused instead of snapping to 0°",
            rotationWhilePlaying,
            afterPauseStage.config[VinylDiscRotationKey],
            4.0f
        )
        assertEquals(
            "Tonearm must hold its natural position on the outer groove when paused",
            VinylTurntableMath.STYLUS_ENGAGED_ANGLE_DEG,
            afterPauseStage.config[VinylTonearmAngleKey],
            0.5f
        )

        // 4. Switch track and resume playback: metadata updates & tonearm repositions smoothly
        composeRule.runOnUiThread {
            playbackState = playbackState.copy(currentSong = track2, currentIndex = 1, isPlaying = true, positionMs = 0L)
        }
        composeRule.mainClock.advanceTimeBy(700L)
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Birds of a Feather").assertIsDisplayed()
        val track2Stage = composeRule.onNodeWithTag("vinyl_turntable_stage").fetchSemanticsNode()
        assertTrue(track2Stage.config[VinylIsSpinningKey])
        assertEquals(
            VinylTurntableMath.STYLUS_ENGAGED_ANGLE_DEG,
            track2Stage.config[VinylTonearmAngleKey],
            0.8f
        )
    }

    @Test
    fun vinylTurntable_rendersEnlargedFullSurfaceArtworkExactlyCenteredWithoutOverlap() {
        val current = song(1L, "BLUE", "Billie Eilish")
        val state = PlaybackState(
            currentSong = current,
            queue = listOf(current),
            currentIndex = 0,
            isPlaying = true,
            positionMs = 50_000L,
            durationMs = 200_000L
        )
        var widthDp by mutableStateOf(360.dp)
        var heightDp by mutableStateOf(760.dp)

        composeRule.setContent {
            MinimalTheme {
                Box(modifier = Modifier.width(widthDp).height(heightDp)) {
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
                        onShowSongInfo = {},
                        selectedTheme = PlayerTheme.VINYL,
                        onOpenThemePicker = {},
                        onOpenQueue = {}
                    )
                }
            }
        }

        for ((w, h) in listOf(320.dp to 568.dp, 360.dp to 760.dp, 412.dp to 915.dp, 640.dp to 360.dp)) {
            composeRule.runOnUiThread {
                widthDp = w
                heightDp = h
            }
            composeRule.waitForIdle()

            val stageBounds = composeRule.onNodeWithTag("vinyl_turntable_stage").assertIsDisplayed().getUnclippedBoundsInRoot()
            val discBounds = composeRule.onNodeWithTag("now_playing_artwork").assertIsDisplayed().getUnclippedBoundsInRoot()
            val artBounds = composeRule.onNodeWithTag("vinyl_artwork_surface").assertIsDisplayed().getUnclippedBoundsInRoot()
            val topBarBounds = composeRule.onNodeWithTag("now_playing_top_bar").getUnclippedBoundsInRoot()
            val songInfoBounds = composeRule.onNodeWithTag("now_playing_song_info").getUnclippedBoundsInRoot()

            val discW = discBounds.right.value - discBounds.left.value
            val discH = discBounds.bottom.value - discBounds.top.value
            val artW = artBounds.right.value - artBounds.left.value
            val artH = artBounds.bottom.value - artBounds.top.value

            // 1. Perfect 1:1 circular geometry for both vinyl disc and full-surface artwork
            assertEquals("[$w x $h] Vinyl disc must remain circular (1:1)", discW, discH, 1.5f)
            assertEquals("[$w x $h] Full-surface artwork must remain circular (1:1)", artW, artH, 1.5f)

            // 2. Artwork covers the full circular vinyl surface (>= 97% of disc diameter, no wide black ring)
            assertTrue(
                "[$w x $h] Artwork ($artW) must cover full vinyl surface ($discW)",
                artW >= discW * 0.97f
            )

            // 3. Vinyl disc is horizontally centered inside the available artwork area
            val stageCenterX = (stageBounds.left.value + stageBounds.right.value) / 2f
            val discCenterX = (discBounds.left.value + discBounds.right.value) / 2f
            assertEquals("[$w x $h] Vinyl disc must be horizontally centered", stageCenterX, discCenterX, 1.5f)

            // 4. Enlarged prominence on standard/tall portrait phones (>= 85% of viewport width)
            if (w >= 360.dp && h > w) {
                assertTrue(
                    "[$w x $h] Enlarged vinyl ($discW dp) must be >= 85% of screen width (${w.value} dp)",
                    discW >= w.value * 0.85f
                )
            }

            // 5. Never overlaps top toolbar or song metadata in portrait
            assertTrue("[$w x $h] Vinyl must stay below top toolbar", discBounds.top.value >= topBarBounds.bottom.value - 1.0f)
            if (h > w) {
                assertTrue("[$w x $h] Vinyl must stay above song info", discBounds.bottom.value <= songInfoBounds.top.value + 1.0f)
            }
        }
    }
}
