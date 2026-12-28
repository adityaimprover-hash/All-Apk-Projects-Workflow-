package com.offline.musicplayer.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material3.Icon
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
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import com.offline.musicplayer.core.model.LibraryFilter
import com.offline.musicplayer.core.model.Playlist
import com.offline.musicplayer.core.model.Song
import com.offline.musicplayer.core.model.SortDirection
import com.offline.musicplayer.core.model.SortOrder
import com.offline.musicplayer.ui.components.SafeArtworkImage
import com.offline.musicplayer.ui.screens.LibraryHomeScreen
import com.offline.musicplayer.ui.theme.MinimalTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class SearchAndArtworkRegressionTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun sampleSong(id: Long, title: String, artworkPath: String? = null) = Song(
        id = id,
        contentUri = "content://media/external/audio/media/$id",
        filePath = "/storage/emulated/0/Music/$title.mp3",
        folderPath = "/storage/emulated/0/Music",
        folderName = "Music",
        title = title,
        artist = "Artist $id",
        album = "Album $id",
        albumArtist = "",
        genre = "Rock",
        year = 2024,
        trackNumber = id.toInt(),
        discNumber = "1",
        composer = "",
        durationMs = 180_000L,
        bitrateKbps = 320,
        sampleRateHz = 48000,
        audioCodec = "MP3",
        artworkPath = artworkPath,
        dateAddedSec = 1_700_000_000L,
        dateModifiedSec = 1_700_000_000L,
        fileSizeBytes = 4_000_000L,
        isFavorite = false,
        lastPlayedAtMs = 0L
    )

    @Test
    fun searchState_clearsCleanlyOnTabSwitchAndLifecycleClear_restoringFullLibrary() {
        val allSongs = listOf(
            sampleSong(1L, "Alpha Wave"),
            sampleSong(2L, "Beta Pulse"),
            sampleSong(3L, "Gamma Rays")
        )
        var query by mutableStateOf("")
        var searchActive by mutableStateOf(false)
        var renamedTarget: Playlist? = null

        composeRule.setContent {
            MinimalTheme {
                val visibleSongs = if (query.isBlank()) allSongs else allSongs.filter {
                    it.title.contains(query, ignoreCase = true)
                }
                LibraryHomeScreen(
                    songs = visibleSongs,
                    albums = emptyList(),
                    folders = emptyList(),
                    playlists = listOf(Playlist(id = 10L, name = "Favorites Mix", songCount = 2, createdAtMs = 1L)),
                    currentSongId = 1L,
                    searchQuery = query,
                    sortOrder = SortOrder.TITLE,
                    sortDirection = SortDirection.ASC,
                    selectedFilter = LibraryFilter.ALL,
                    isScanning = false,
                    showHiddenFolders = false,
                    onSearchQueryChange = {
                        query = it
                        if (it.isNotEmpty()) searchActive = true
                    },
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
                    onShowSongInfo = {},
                    onShareSong = {},
                    onDeleteSong = {},
                    onOpenSettings = {},
                    isSearchActive = searchActive,
                    onSearchActiveChange = { active ->
                        searchActive = active
                        if (!active) query = ""
                    },
                    onRenamePlaylist = { renamedTarget = it }
                )
            }
        }

        // Open search & filter to "Beta"
        composeRule.onNodeWithTag("library_search_button").performClick()
        composeRule.onNodeWithText("Search title, artist, album").performTextInput("Beta")
        composeRule.waitForIdle()
        assertTrue(searchActive)
        assertEquals("Beta", query)
        composeRule.onNodeWithText("Beta Pulse").assertIsDisplayed()

        // Simulate app minimization (Lifecycle ON_STOP -> clearSearch())
        composeRule.runOnUiThread {
            searchActive = false
            query = ""
        }
        composeRule.waitForIdle()
        assertFalse(searchActive)
        assertEquals("", query)
        composeRule.onNodeWithText("Music Library").assertIsDisplayed()
        composeRule.onNodeWithText("Alpha Wave").assertIsDisplayed()
        composeRule.onNodeWithText("Gamma Rays").assertIsDisplayed()

        // Re-open search, type query, then switch to Playlists tab -> search automatically clears
        composeRule.onNodeWithTag("library_search_button").performClick()
        composeRule.onNodeWithText("Search title, artist, album").performTextInput("Alpha")
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("library_tab_playlists").performClick()
        composeRule.waitForIdle()
        assertFalse(searchActive)
        assertEquals("", query)

        // Rename playlist action is wired cleanly on Playlists tab
        composeRule.onNodeWithContentDescription("Rename playlist").performClick()
        assertEquals("Favorites Mix", renamedTarget?.name)
    }

    @Test
    fun safeArtworkImage_showsFallbackPlaceholderGracefullyWhenArtworkFileIsMissing() {
        composeRule.setContent {
            MinimalTheme {
                Box(modifier = Modifier.size(64.dp)) {
                    SafeArtworkImage(
                        artworkPath = "/non/existent/cleared_cache_artwork.jpg",
                        contentDescription = "Cover",
                        modifier = Modifier.size(64.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.MusicNote,
                            contentDescription = "Fallback Artwork",
                            modifier = Modifier.testTag("artwork_fallback_icon")
                        )
                    }
                }
            }
        }

        // Wait for Coil onError -> fallback icon displayed instead of blank box
        composeRule.waitUntil(timeoutMillis = 3_000L) {
            runCatching {
                composeRule.onNodeWithTag("artwork_fallback_icon").assertIsDisplayed()
                true
            }.getOrDefault(false)
        }
    }
}
