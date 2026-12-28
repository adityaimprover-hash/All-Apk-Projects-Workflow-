package com.offline.musicplayer.ui

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertDoesNotExist
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.lifecycle.Lifecycle
import com.offline.musicplayer.core.model.LibraryFilter
import com.offline.musicplayer.core.model.Song
import com.offline.musicplayer.core.model.SortDirection
import com.offline.musicplayer.core.model.SortOrder
import com.offline.musicplayer.ui.navigation.AppLifecycleEffects
import com.offline.musicplayer.ui.screens.LibraryHomeScreen
import com.offline.musicplayer.ui.theme.MinimalTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class SearchLifecycleInstrumentationTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private fun song(id: Long, title: String) = Song(
        id = id,
        contentUri = "content://media/external/audio/media/$id",
        filePath = "/storage/emulated/0/Music/$title.mp3",
        folderPath = "/storage/emulated/0/Music",
        folderName = "Music",
        title = title,
        artist = "Artist $id",
        album = "Album $id",
        albumArtist = "",
        genre = "Pop",
        year = 2025,
        trackNumber = id.toInt(),
        discNumber = "1",
        composer = "",
        durationMs = 195_000L,
        bitrateKbps = 320,
        sampleRateHz = 48000,
        audioCodec = "MP3",
        artworkPath = null,
        dateAddedSec = 1_700_000_000L,
        dateModifiedSec = 1_700_000_000L,
        fileSizeBytes = 5_000_000L,
        isFavorite = false,
        lastPlayedAtMs = 0L
    )

    @Test
    fun backgroundingAndResumingActivity_clearsActiveSearchAndRestoresCompleteLibraryWithoutResettingPlayback() {
        val allSongs = listOf(
            song(1L, "Alpha Wave"),
            song(2L, "Beta Pulse"),
            song(3L, "Gamma Rays")
        )

        var searchActive by mutableStateOf(false)
        var searchQuery by mutableStateOf("")
        var activePlayingSongId by mutableStateOf<Long?>(2L)
        var resumeCallbacks = 0

        composeRule.setContent {
            MinimalTheme {
                // Uses the exact production AppLifecycleEffects composable from MusicAppRoot.kt
                AppLifecycleEffects(
                    onAppBackgrounded = {
                        searchActive = false
                        searchQuery = ""
                    },
                    onAppResumed = {
                        resumeCallbacks++
                    }
                )

                val displayedSongs = if (searchQuery.isBlank()) {
                    allSongs
                } else {
                    allSongs.filter { it.title.contains(searchQuery, ignoreCase = true) }
                }

                LibraryHomeScreen(
                    songs = displayedSongs,
                    albums = emptyList(),
                    folders = emptyList(),
                    playlists = emptyList(),
                    currentSongId = activePlayingSongId,
                    searchQuery = searchQuery,
                    sortOrder = SortOrder.TITLE,
                    sortDirection = SortDirection.ASC,
                    selectedFilter = LibraryFilter.ALL,
                    isScanning = false,
                    showHiddenFolders = false,
                    onSearchQueryChange = {
                        searchQuery = it
                        if (it.isNotEmpty()) searchActive = true
                    },
                    onSelectSort = {},
                    onSelectFilter = {},
                    onRescan = {},
                    onAddCustomFolder = {},
                    onToggleShowHiddenFolders = {},
                    onToggleFolderHidden = {},
                    onPlaySongs = { list, idx -> activePlayingSongId = list[idx].id },
                    onOpenAlbum = {},
                    onOpenFolder = {},
                    onOpenPlaylist = {},
                    onRequestCreatePlaylist = {},
                    onDeletePlaylist = {},
                    onToggleFavorite = {},
                    onAddToPlaylist = {},
                    onShowSongInfo = {},
                    onShareSong = {},
                    onDeleteSong = {},
                    onOpenSettings = {},
                    isSearchActive = searchActive,
                    onSearchActiveChange = { active ->
                        searchActive = active
                        if (!active) searchQuery = ""
                    }
                )
            }
        }

        // 1. Activate search and filter to "Beta"
        composeRule.onNodeWithTag("library_search_button").performClick()
        composeRule.onNodeWithText("Search title, artist, album").performTextInput("Beta")
        composeRule.waitForIdle()

        assertTrue("Search must be active before backgrounding", searchActive)
        assertEquals("Beta", searchQuery)
        composeRule.onNodeWithText("Beta Pulse").assertIsDisplayed()
        composeRule.onNodeWithText("Alpha Wave").assertDoesNotExist()

        // 2. Real Android Activity backgrounding: move to CREATED (triggers ON_PAUSE -> ON_STOP with !isChangingConfigurations)
        composeRule.activityRule.scenario.moveToState(Lifecycle.State.CREATED)

        // 3. Resume Activity back to foreground: move to RESUMED (triggers ON_START -> ON_RESUME)
        composeRule.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        composeRule.waitForIdle()

        // 4. Verify search is cleared, full library is restored, and active playback state was preserved
        assertFalse("Search UI must close after app minimization", searchActive)
        assertEquals("Search query must be cleared after app minimization", "", searchQuery)
        assertEquals("Unrelated active playback state must NOT be reset", 2L, activePlayingSongId)
        assertTrue("ON_RESUME callback must have fired upon returning to foreground", resumeCallbacks >= 1)

        composeRule.onNodeWithText("Music Library").assertIsDisplayed()
        composeRule.onNodeWithText("Alpha Wave").assertIsDisplayed()
        composeRule.onNodeWithText("Beta Pulse").assertIsDisplayed()
        composeRule.onNodeWithText("Gamma Rays").assertIsDisplayed()
    }
}
