package com.offline.musicplayer.ui

import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.offline.musicplayer.core.model.PlaybackState
import com.offline.musicplayer.core.model.RepeatMode
import com.offline.musicplayer.core.model.Song
import com.offline.musicplayer.ui.components.ArtworkPaletteProvider
import com.offline.musicplayer.ui.screens.AlbumGradientActiveKey
import com.offline.musicplayer.ui.screens.AlbumGradientColorsKey
import com.offline.musicplayer.ui.screens.NowPlayingScreen
import com.offline.musicplayer.ui.screens.PlayerThemePickerScreen
import com.offline.musicplayer.ui.theme.MinimalTheme
import com.offline.musicplayer.ui.theme.PlayerTheme
import com.offline.musicplayer.ui.theme.SharedPreferencesPlayerThemeStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class PlayerThemeAndImmersiveTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun sampleSong(artworkPath: String? = null): Song = Song(
        id = 101L,
        contentUri = "content://media/external/audio/media/101",
        filePath = "/storage/emulated/0/Music/MidnightCity.flac",
        folderPath = "/storage/emulated/0/Music",
        folderName = "Music",
        title = "Midnight City",
        artist = "M83",
        album = "Hurry Up, We're Dreaming",
        albumArtist = "M83",
        genre = "Electronic",
        year = 2011,
        trackNumber = 2,
        discNumber = "1",
        composer = "",
        durationMs = 243_000L,
        bitrateKbps = 980,
        sampleRateHz = 48000,
        audioCodec = "FLAC",
        artworkPath = artworkPath,
        dateAddedSec = 1_700_000_000L,
        dateModifiedSec = 1_700_000_000L,
        fileSizeBytes = 28_000_000L,
        isFavorite = false,
        lastPlayedAtMs = 0L
    )

    @Test
    fun themeStore_persistsSelectionAcrossInstances() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.getSharedPreferences(SharedPreferencesPlayerThemeStore.PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()

        val firstStore = SharedPreferencesPlayerThemeStore(context)
        assertEquals(PlayerTheme.MINIMAL, firstStore.selectedTheme.value)

        firstStore.selectTheme(PlayerTheme.IMMERSIVE_ARTWORK)
        assertEquals(PlayerTheme.IMMERSIVE_ARTWORK, firstStore.selectedTheme.value)

        // Recreate store to simulate closing and reopening the application
        val reopenedStore = SharedPreferencesPlayerThemeStore(context)
        assertEquals(PlayerTheme.IMMERSIVE_ARTWORK, reopenedStore.selectedTheme.value)

        reopenedStore.selectTheme(PlayerTheme.VINYL)
        val thirdStore = SharedPreferencesPlayerThemeStore(context)
        assertEquals(PlayerTheme.VINYL, thirdStore.selectedTheme.value)

        thirdStore.selectTheme(PlayerTheme.GRAFFITI_TRAIN)
        val fourthStore = SharedPreferencesPlayerThemeStore(context)
        assertEquals(PlayerTheme.GRAFFITI_TRAIN, fourthStore.selectedTheme.value)
    }

    @Test
    fun immersiveFullTheme_rendersGradientAlbumText_handlesMissingArtwork_andWiresAllControls() {
        var playPauseClicks = 0
        var nextClicks = 0
        var prevClicks = 0
        var shuffleClicks = 0
        var repeatClicks = 0
        var favoriteClicks = 0
        var themePickerClicks = 0

        val deterministicProvider = object : ArtworkPaletteProvider {
            private val colors = listOf(Color(0xFFFF8A65), Color(0xFFFFD54F), Color(0xFF4FC3F7))
            override fun getCachedGradientColors(artworkPath: String?, isDarkSurface: Boolean) = colors
            override suspend fun extractGradientColors(artworkPath: String?, isDarkSurface: Boolean) = colors
        }

        val playbackState = PlaybackState(
            currentSong = sampleSong(artworkPath = null),
            isPlaying = true,
            positionMs = 64_000L,
            durationMs = 243_000L,
            shuffleEnabled = true,
            repeatMode = RepeatMode.ALL
        )

        composeRule.setContent {
            MinimalTheme {
                Box(modifier = Modifier.width(360.dp).height(740.dp)) {
                    NowPlayingScreen(
                        playbackState = playbackState,
                        onBack = {},
                        onPlayPause = { playPauseClicks++ },
                        onNext = { nextClicks++ },
                        onPrevious = { prevClicks++ },
                        onSeek = {},
                        onToggleShuffle = { shuffleClicks++ },
                        onCycleRepeat = { repeatClicks++ },
                        onToggleFavorite = { favoriteClicks++ },
                        onShowSongInfo = {},
                        paletteProvider = deterministicProvider,
                        selectedTheme = PlayerTheme.IMMERSIVE_ARTWORK,
                        onOpenThemePicker = { themePickerClicks++ }
                    )
                }
            }
        }

        composeRule.onNodeWithTag("now_playing_immersive_full").assertIsDisplayed()
        composeRule.onNodeWithTag("now_playing_artwork_content").assertIsDisplayed()

        // Album title renders uppercased with multi-colour gradient text
        val albumNode = composeRule.onNodeWithTag("now_playing_album_name").assertIsDisplayed()
        val semantics = albumNode.fetchSemanticsNode().config
        assertTrue("Immersive Full album title must render with gradient brush", semantics[AlbumGradientActiveKey])
        assertTrue(
            "Immersive Full album title gradient must contain >= 2 distinct colours",
            semantics[AlbumGradientColorsKey].toSet().size >= 2
        )

        composeRule.onNodeWithTag("now_playing_play_pause").performClick()
        composeRule.onNodeWithTag("now_playing_next").performClick()
        composeRule.onNodeWithTag("now_playing_previous").performClick()
        composeRule.onNodeWithTag("now_playing_shuffle").performClick()
        composeRule.onNodeWithTag("now_playing_repeat").performClick()
        composeRule.onNodeWithTag("now_playing_favorite_button").performClick()
        composeRule.onNodeWithTag("now_playing_theme_picker_button").performClick()

        assertEquals(1, playPauseClicks)
        assertEquals(1, nextClicks)
        assertEquals(1, prevClicks)
        assertEquals(1, shuffleClicks)
        assertEquals(1, repeatClicks)
        assertEquals(1, favoriteClicks)
        assertEquals(1, themePickerClicks)
    }

    @Test
    fun switchingThemes_preservesPlaybackStateUninterrupted() {
        var currentTheme by mutableStateOf(PlayerTheme.MINIMAL)
        val livePlayback = PlaybackState(
            currentSong = sampleSong(),
            isPlaying = true,
            positionMs = 95_000L,
            durationMs = 243_000L,
            shuffleEnabled = true,
            repeatMode = RepeatMode.ONE
        )

        composeRule.setContent {
            MinimalTheme {
                Box(modifier = Modifier.width(360.dp).height(740.dp)) {
                    NowPlayingScreen(
                        playbackState = livePlayback,
                        onBack = {},
                        onPlayPause = {},
                        onNext = {},
                        onPrevious = {},
                        onSeek = {},
                        onToggleShuffle = {},
                        onCycleRepeat = {},
                        onToggleFavorite = {},
                        onShowSongInfo = {},
                        selectedTheme = currentTheme,
                        onOpenThemePicker = {}
                    )
                }
            }
        }

        composeRule.onNodeWithText("1:35").assertIsDisplayed()

        composeRule.runOnUiThread { currentTheme = PlayerTheme.IMMERSIVE_ARTWORK }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("now_playing_immersive_full").assertIsDisplayed()
        composeRule.onNodeWithText("1:35").assertIsDisplayed()
        composeRule.onNodeWithText("Midnight City").assertIsDisplayed()

        composeRule.runOnUiThread { currentTheme = PlayerTheme.VINYL }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("now_playing_vinyl").assertIsDisplayed()
        composeRule.onNodeWithText("1:35").assertIsDisplayed()

        composeRule.runOnUiThread { currentTheme = PlayerTheme.GRAFFITI_TRAIN }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("now_playing_graffiti_train").assertIsDisplayed()
        composeRule.onNodeWithText("1:35").assertIsDisplayed()
        composeRule.onNodeWithText("Midnight City").assertIsDisplayed()
    }

    @Test
    fun graffitiTrainTheme_rendersLayeredStageAndWiresAllPlaybackControls() {
        var playPauseClicks = 0
        var nextClicks = 0
        var prevClicks = 0
        var shuffleClicks = 0
        var repeatClicks = 0
        var favoriteClicks = 0
        var themePickerClicks = 0

        val playbackState = PlaybackState(
            currentSong = sampleSong(artworkPath = null),
            isPlaying = true,
            positionMs = 64_000L,
            durationMs = 243_000L,
            shuffleEnabled = false,
            repeatMode = RepeatMode.OFF
        )

        composeRule.setContent {
            MinimalTheme {
                Box(modifier = Modifier.width(360.dp).height(740.dp)) {
                    NowPlayingScreen(
                        playbackState = playbackState,
                        onBack = {},
                        onPlayPause = { playPauseClicks++ },
                        onNext = { nextClicks++ },
                        onPrevious = { prevClicks++ },
                        onSeek = {},
                        onToggleShuffle = { shuffleClicks++ },
                        onCycleRepeat = { repeatClicks++ },
                        onToggleFavorite = { favoriteClicks++ },
                        onShowSongInfo = {},
                        selectedTheme = PlayerTheme.GRAFFITI_TRAIN,
                        onOpenThemePicker = { themePickerClicks++ }
                    )
                }
            }
        }

        composeRule.onNodeWithTag("now_playing_graffiti_train").assertIsDisplayed()
        composeRule.onNodeWithTag("now_playing_artwork_content").assertIsDisplayed()
        composeRule.onNodeWithTag("now_playing_play_pause").performClick()
        composeRule.onNodeWithTag("now_playing_next").performClick()
        composeRule.onNodeWithTag("now_playing_previous").performClick()
        composeRule.onNodeWithTag("now_playing_shuffle").performClick()
        composeRule.onNodeWithTag("now_playing_repeat").performClick()
        composeRule.onNodeWithTag("now_playing_favorite_button").performClick()
        composeRule.onNodeWithTag("now_playing_theme_picker_button").performClick()

        assertEquals(1, playPauseClicks)
        assertEquals(1, nextClicks)
        assertEquals(1, prevClicks)
        assertEquals(1, shuffleClicks)
        assertEquals(1, repeatClicks)
        assertEquals(1, favoriteClicks)
        assertEquals(1, themePickerClicks)
    }

    @Test
    fun themePicker_browsesAndAppliesImmersiveFullTheme() {
        var appliedTheme: PlayerTheme? = null
        val livePlayback = PlaybackState(
            currentSong = sampleSong(),
            isPlaying = true,
            positionMs = 45_000L,
            durationMs = 243_000L
        )

        composeRule.setContent {
            MinimalTheme {
                Box(modifier = Modifier.width(360.dp).height(740.dp)) {
                    PlayerThemePickerScreen(
                        selectedTheme = PlayerTheme.MINIMAL,
                        playbackState = livePlayback,
                        onApplyTheme = { appliedTheme = it },
                        onBack = {}
                    )
                }
            }
        }

        composeRule.onNodeWithText("Player theme").assertIsDisplayed()
        composeRule.onNodeWithText("Minimal").assertIsDisplayed()
        composeRule.onNodeWithText("APPLIED").assertIsDisplayed()
        composeRule.onNodeWithTag("theme_active_badge_minimal").assertIsDisplayed()

        // Navigate to Immersive Full via indicator dot and apply
        composeRule.onNodeWithTag("theme_picker_dot_immersive_artwork").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Immersive Full").assertIsDisplayed()
        composeRule.onNodeWithText("APPLY").assertIsDisplayed()

        composeRule.onNodeWithTag("player_theme_apply_button").performClick()
        assertEquals(PlayerTheme.IMMERSIVE_ARTWORK, appliedTheme)
    }

    @Test
    fun immersiveFullTheme_responsiveAcrossCompactAndLandscapeViewports() {
        val livePlayback = PlaybackState(
            currentSong = sampleSong(),
            isPlaying = false,
            positionMs = 30_000L,
            durationMs = 243_000L
        )

        composeRule.setContent {
            MinimalTheme {
                Box(modifier = Modifier.width(640.dp).height(360.dp)) {
                    NowPlayingScreen(
                        playbackState = livePlayback,
                        onBack = {},
                        onPlayPause = {},
                        onNext = {},
                        onPrevious = {},
                        onSeek = {},
                        onToggleShuffle = {},
                        onCycleRepeat = {},
                        onToggleFavorite = {},
                        onShowSongInfo = {},
                        selectedTheme = PlayerTheme.IMMERSIVE_ARTWORK,
                        onOpenThemePicker = {}
                    )
                }
            }
        }

        composeRule.onNodeWithTag("now_playing_immersive_full").assertIsDisplayed()
        composeRule.onNodeWithTag("now_playing_album_name").assertIsDisplayed()
        composeRule.onNodeWithTag("now_playing_play_pause").assertIsDisplayed()
    }
}
