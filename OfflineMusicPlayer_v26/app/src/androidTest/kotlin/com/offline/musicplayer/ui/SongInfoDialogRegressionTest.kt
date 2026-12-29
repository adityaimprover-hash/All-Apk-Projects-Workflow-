package com.offline.musicplayer.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertDoesNotExist
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.offline.musicplayer.core.model.LibraryFilter
import com.offline.musicplayer.core.model.PlaybackState
import com.offline.musicplayer.core.model.RepeatMode
import com.offline.musicplayer.core.model.Song
import com.offline.musicplayer.core.model.SortDirection
import com.offline.musicplayer.core.model.SortOrder
import com.offline.musicplayer.ui.components.SongInfoDialog
import com.offline.musicplayer.ui.navigation.AppNavTransitions
import com.offline.musicplayer.ui.navigation.shouldAcceptDestinationAction
import com.offline.musicplayer.ui.screens.LibraryHomeScreen
import com.offline.musicplayer.ui.screens.NowPlayingScreen
import com.offline.musicplayer.ui.screens.SettingsScreen
import com.offline.musicplayer.ui.theme.MinimalTheme
import com.offline.musicplayer.ui.theme.PlayerTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test

class SongInfoDialogRegressionTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun sampleSongs(): List<Song> = listOf(
        Song(
            id = 1L,
            contentUri = "content://media/external/audio/media/1",
            filePath = "/storage/emulated/0/Music/1920.opus",
            folderPath = "/storage/emulated/0/Music",
            folderName = "Music",
            title = "1920 (Theme)",
            artist = "Adnan Sami",
            album = "1920 (Original Motion Picture Soundtrack)",
            albumArtist = "Adnan Sami",
            genre = "Bollywood",
            year = 2008,
            trackNumber = 7,
            discNumber = "1/1",
            composer = "",
            durationMs = 137_000L,
            bitrateKbps = 142,
            sampleRateHz = 48000,
            audioCodec = "Opus",
            artworkPath = null,
            dateAddedSec = 1_700_000_000L,
            dateModifiedSec = 1_700_000_000L,
            fileSizeBytes = 2_988_000L,
            isFavorite = false,
            lastPlayedAtMs = 0L
        ),
        Song(
            id = 2L,
            contentUri = "content://media/external/audio/media/2",
            filePath = "/storage/emulated/0/Music/AGirlLikeYou.flac",
            folderPath = "/storage/emulated/0/Music",
            folderName = "Music",
            title = "A Girl Like You",
            artist = "Edwyn Collins",
            album = "Gorgeous George",
            albumArtist = "Edwyn Collins",
            genre = "Rock",
            year = 1994,
            trackNumber = 1,
            discNumber = "1/1",
            composer = "",
            durationMs = 236_000L,
            bitrateKbps = 960,
            sampleRateHz = 48000,
            audioCodec = "FLAC",
            artworkPath = null,
            dateAddedSec = 1_700_000_000L,
            dateModifiedSec = 1_700_000_000L,
            fileSizeBytes = 24_000_000L,
            isFavorite = false,
            lastPlayedAtMs = 0L
        )
    )

    @Test
    fun libraryControlsAndEmptySpaces_neverTriggerSongInfoDialog() {
        val songs = sampleSongs()
        var settingsClicks = 0
        var infoDialogSong by mutableStateOf<Song?>(null)

        composeRule.setContent {
            MinimalTheme {
                Box(modifier = Modifier.width(360.dp).height(740.dp)) {
                    LibraryHomeScreen(
                        songs = songs,
                        albums = emptyList(),
                        folders = emptyList(),
                        playlists = emptyList(),
                        currentSongId = songs.first().id,
                        searchQuery = "",
                        sortOrder = SortOrder.TITLE,
                        sortDirection = SortDirection.ASC,
                        selectedFilter = LibraryFilter.ALL,
                        isScanning = false,
                        showHiddenFolders = false,
                        onSearchQueryChange = {},
                        onSelectSort = {},
                        onSelectFilter = {},
                        onRescan = {},
                        onAddCustomFolder = {},
                        onToggleShowHiddenFolders = {},
                        onToggleFolderHidden = {},
                        onPlaySongs = { _, _ -> },
                        onOpenAlbum = {},
                        onOpenFolder = {},
                        onOpenPlaylist = {},
                        onRequestCreatePlaylist = {},
                        onDeletePlaylist = {},
                        onToggleFavorite = {},
                        onAddToPlaylist = {},
                        onShowSongInfo = { infoDialogSong = it },
                        onShareSong = {},
                        onDeleteSong = {},
                        onOpenSettings = { settingsClicks++ }
                    )

                    infoDialogSong?.let { song ->
                        SongInfoDialog(song = song, onDismiss = { infoDialogSong = null })
                    }
                }
            }
        }

        // 1. Settings tap opens Settings and does not open Song Information
        composeRule.onNodeWithTag("library_settings_button").performClick()
        assertEquals(1, settingsClicks)
        assertNull(infoDialogSong)
        composeRule.onNodeWithText("Song Information").assertDoesNotExist()

        // 2. Search tap activates Search and does not open Song Information
        composeRule.onNodeWithTag("library_search_button").performClick()
        composeRule.onNodeWithText("Search title, artist, album").assertIsDisplayed()
        assertNull(infoDialogSong)
        composeRule.onNodeWithText("Song Information").assertDoesNotExist()
        composeRule.onNodeWithTag("library_search_button").performClick()

        // 3. Sort tap opens Sort menu and does not open Song Information
        composeRule.onNodeWithTag("library_sort_button").performClick()
        composeRule.onNodeWithText("Artist").assertIsDisplayed().performClick()
        assertNull(infoDialogSong)
        composeRule.onNodeWithText("Song Information").assertDoesNotExist()

        // 4. Main navigation tab taps switch tabs and do not open Song Information
        listOf("playlists", "albums", "folders", "songs").forEach { tabKey ->
            composeRule.onNodeWithTag("library_tab_$tabKey").performClick()
            composeRule.waitForIdle()
            assertNull("Tab '$tabKey' must never populate infoDialogSong", infoDialogSong)
            composeRule.onNodeWithText("Song Information").assertDoesNotExist()
        }

        // 5. Empty-space taps in top spacer and songs sort bar do not open Song Information
        composeRule.onNodeWithTag("library_navigation_top_spacer").performTouchInput {
            click(Offset(x = 24f, y = height / 2f))
        }
        composeRule.onNodeWithTag("library_songs_sort_bar").performTouchInput {
            click(Offset(x = 40f, y = height / 2f))
        }
        assertNull(infoDialogSong)
        composeRule.onNodeWithText("Song Information").assertDoesNotExist()

        // 6 & 7. Explicit Song Information action from song overflow menu opens dialog and dismissal clears state
        composeRule.onAllNodesWithContentDescription("Song options")[0].performClick()
        composeRule.onNodeWithText("Song Information").assertIsDisplayed().performClick()
        assertEquals(songs[0], infoDialogSong)
        composeRule.onNodeWithText("1920 (Original Motion Picture Soundtrack)").assertIsDisplayed()

        composeRule.onNodeWithText("Close").performClick()
        composeRule.waitForIdle()
        assertNull("Dismissing SongInfoDialog must clear infoDialogSong", infoDialogSong)
        composeRule.onNodeWithText("Song Information").assertDoesNotExist()
    }

    @Test
    fun navigatingBackFromNowPlaying_andImmediatelyTappingSettings_opensSettingsNotSongInfo() {
        val songs = sampleSongs()
        val playbackState = PlaybackState(
            currentSong = songs.first(),
            isPlaying = true,
            positionMs = 51_000L,
            durationMs = songs.first().durationMs,
            shuffleEnabled = false,
            repeatMode = RepeatMode.OFF
        )
        var navControllerRef: NavHostController? = null
        var infoDialogSong by mutableStateOf<Song?>(null)

        composeRule.setContent {
            MinimalTheme {
                val navController = rememberNavController()
                navControllerRef = navController
                val backStackEntry by navController.currentBackStackEntryAsState()
                val currentEntryId = backStackEntry?.id

                LaunchedEffect(currentEntryId) {
                    infoDialogSong = null
                }

                Box(modifier = Modifier.width(360.dp).height(740.dp)) {
                    NavHost(
                        navController = navController,
                        startDestination = "home",
                        enterTransition = { AppNavTransitions.enterTransition() },
                        exitTransition = { AppNavTransitions.exitTransition() },
                        popEnterTransition = { AppNavTransitions.popEnterTransition() },
                        popExitTransition = { AppNavTransitions.popExitTransition() }
                    ) {
                        composable("home") { entry ->
                            var isResumed by remember(entry) {
                                mutableStateOf(entry.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
                            }
                            DisposableEffect(entry) {
                                val obs = LifecycleEventObserver { _, _ ->
                                    isResumed = entry.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
                                }
                                entry.lifecycle.addObserver(obs)
                                onDispose { entry.lifecycle.removeObserver(obs) }
                            }
                            val isHomeActive = shouldAcceptDestinationAction(isResumed, entry.id, currentEntryId)

                            LibraryHomeScreen(
                                songs = songs,
                                albums = emptyList(),
                                folders = emptyList(),
                                playlists = emptyList(),
                                currentSongId = songs.first().id,
                                searchQuery = "",
                                sortOrder = SortOrder.TITLE,
                                sortDirection = SortDirection.ASC,
                                selectedFilter = LibraryFilter.ALL,
                                isScanning = false,
                                showHiddenFolders = false,
                                onSearchQueryChange = {},
                                onSelectSort = {},
                                onSelectFilter = {},
                                onRescan = {},
                                onAddCustomFolder = {},
                                onToggleShowHiddenFolders = {},
                                onToggleFolderHidden = {},
                                onPlaySongs = { _, _ -> },
                                onOpenAlbum = {},
                                onOpenFolder = {},
                                onOpenPlaylist = {},
                                onRequestCreatePlaylist = {},
                                onDeletePlaylist = {},
                                onToggleFavorite = {},
                                onAddToPlaylist = {},
                                onShowSongInfo = { song -> if (isHomeActive) infoDialogSong = song },
                                onShareSong = {},
                                onDeleteSong = {},
                                onOpenSettings = {
                                    if (isHomeActive) {
                                        navController.navigate("settings") { launchSingleTop = true }
                                    }
                                }
                            )
                        }

                        composable("now_playing") { entry ->
                            var isResumed by remember(entry) {
                                mutableStateOf(entry.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
                            }
                            DisposableEffect(entry) {
                                val obs = LifecycleEventObserver { _, _ ->
                                    isResumed = entry.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
                                }
                                entry.lifecycle.addObserver(obs)
                                onDispose { entry.lifecycle.removeObserver(obs) }
                            }
                            val isNowPlayingActive = shouldAcceptDestinationAction(isResumed, entry.id, currentEntryId)

                            NowPlayingScreen(
                                playbackState = playbackState,
                                onBack = { if (isNowPlayingActive) navController.popBackStack() },
                                onPlayPause = {},
                                onNext = {},
                                onPrevious = {},
                                onSeek = {},
                                onToggleShuffle = {},
                                onCycleRepeat = {},
                                onToggleFavorite = {},
                                onShowSongInfo = { song -> if (isNowPlayingActive) infoDialogSong = song },
                                selectedTheme = PlayerTheme.MINIMAL,
                                onOpenThemePicker = {},
                                isInteractive = isNowPlayingActive
                            )
                        }

                        composable("settings") {
                            SettingsScreen(
                                isScanning = false,
                                onBack = { navController.popBackStack() },
                                onRescanLibrary = {},
                                onAddCustomFolder = {},
                                onOpenDecoderDiagnostics = {}
                            )
                        }
                    }

                    infoDialogSong?.let { song ->
                        SongInfoDialog(song = song, onDismiss = { infoDialogSong = null })
                    }
                }
            }
        }

        // Navigate to Now Playing and verify explicit Song Information icon works intentionally
        composeRule.runOnUiThread { navControllerRef!!.navigate("now_playing") }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("now_playing_info_button").assertIsDisplayed().performClick()
        assertEquals(songs.first(), infoDialogSong)
        composeRule.onNodeWithText("Song Information").assertIsDisplayed()

        // Navigate back from Now Playing to Library while dialog was open -> stale dialog must clear
        composeRule.runOnUiThread { navControllerRef!!.popBackStack() }
        composeRule.waitForIdle()
        assertNull("Navigating back from Now Playing must clear stale dialog state", infoDialogSong)
        composeRule.onNodeWithText("Song Information").assertDoesNotExist()

        // Reproduce exact video sequence: Now Playing -> Back -> immediate Settings tap
        composeRule.runOnUiThread { navControllerRef!!.navigate("now_playing") }
        composeRule.waitForIdle()
        composeRule.runOnUiThread { navControllerRef!!.popBackStack() }
        // Tap Settings immediately on the next frame
        composeRule.onNodeWithTag("library_settings_button").performClick()
        composeRule.waitForIdle()

        // Settings screen MUST open; Song Information dialog MUST NOT open
        assertNull("Immediate Settings tap after leaving Now Playing must never open Song Information", infoDialogSong)
        composeRule.onNodeWithText("Song Information").assertDoesNotExist()
        composeRule.onNodeWithText("Settings").assertIsDisplayed()
        composeRule.onNodeWithText("Rescan Music Library").assertIsDisplayed()
    }

    @Test
    fun nonInteractiveNowPlayingScreen_ignoresSongInfoClicksInAllThemes() {
        val song = sampleSongs().first()
        val playbackState = PlaybackState(
            currentSong = song,
            isPlaying = true,
            positionMs = 20_000L,
            durationMs = song.durationMs
        )
        var openedSong: Song? = null
        var activeTheme by mutableStateOf(PlayerTheme.IMMERSIVE_ARTWORK)

        composeRule.setContent {
            MinimalTheme {
                Box(modifier = Modifier.width(360.dp).height(740.dp)) {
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
                        onShowSongInfo = { openedSong = it },
                        selectedTheme = activeTheme,
                        onOpenThemePicker = {},
                        isInteractive = false
                    )
                }
            }
        }

        // Non-interactive Immersive Full must ignore Song Information taps
        composeRule.onNodeWithTag("now_playing_info_button").performClick()
        assertNull(openedSong)

        // Non-interactive Minimal must ignore Song Information taps
        composeRule.runOnUiThread { activeTheme = PlayerTheme.MINIMAL }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("now_playing_info_button").performClick()
        assertNull(openedSong)

        // Non-interactive Vinyl must ignore Song Information taps
        composeRule.runOnUiThread { activeTheme = PlayerTheme.VINYL }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("now_playing_info_button").performClick()
        assertNull(openedSong)
    }
}
