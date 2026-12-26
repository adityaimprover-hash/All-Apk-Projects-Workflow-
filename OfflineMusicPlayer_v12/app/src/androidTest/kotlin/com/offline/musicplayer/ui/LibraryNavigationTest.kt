package com.offline.musicplayer.ui

import androidx.compose.foundation.layout.Box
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
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import com.offline.musicplayer.core.model.Album
import com.offline.musicplayer.core.model.Artist
import com.offline.musicplayer.core.model.LibraryFilter
import com.offline.musicplayer.core.model.MusicFolder
import com.offline.musicplayer.core.model.Playlist
import com.offline.musicplayer.core.model.Song
import com.offline.musicplayer.core.model.SortDirection
import com.offline.musicplayer.core.model.SortOrder
import com.offline.musicplayer.ui.screens.LibraryHomeScreen
import com.offline.musicplayer.ui.theme.MinimalTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class LibraryNavigationTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun sampleSong() = Song(
        id = 1L,
        contentUri = "content://media/external/audio/media/1",
        filePath = "/storage/emulated/0/Music/A Girl Like You.flac",
        folderPath = "/storage/emulated/0/Music",
        folderName = "Music",
        title = "A Girl Like You",
        artist = "Edwyn Collins",
        album = "Gorgeous George",
        albumArtist = "Edwyn Collins",
        genre = "Rock",
        year = 1994,
        trackNumber = 1,
        discNumber = "1",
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

    @Test
    fun allFiveTabsAreVisibleOnSingleRowEquallyDistributedWithoutCutting() {
        val song = sampleSong()

        composeRule.setContent {
            MinimalTheme {
                Box(modifier = Modifier.width(360.dp)) {
                    LibraryHomeScreen(
                        songs = listOf(song),
                        albums = emptyList(),
                        artists = emptyList(),
                        folders = emptyList(),
                        playlists = emptyList(),
                        currentSongId = null,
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
                        onOpenArtist = {},
                        onOpenFolder = {},
                        onOpenPlaylist = {},
                        onRequestCreatePlaylist = {},
                        onDeletePlaylist = {},
                        onToggleFavorite = {},
                        onAddToPlaylist = {},
                        onShowSongInfo = {},
                        onShareSong = {},
                        onDeleteSong = {},
                        onOpenSettings = {}
                    )
                }
            }
        }

        val tabRowBounds = composeRule.onNodeWithTag("library_tab_row").getUnclippedBoundsInRoot()
        val tabRowWidth = tabRowBounds.right.value - tabRowBounds.left.value
        val expectedTabWidth = tabRowWidth / 5f
        val labels = listOf("songs", "albums", "artists", "folders", "playlists")

        var prevRight = tabRowBounds.left.value
        labels.forEach { key ->
            val tabNode = composeRule.onNodeWithTag("library_tab_$key")
            val textNode = composeRule.onNodeWithTag("library_tab_text_$key", useUnmergedTree = true)
            tabNode.assertIsDisplayed()
            textNode.assertIsDisplayed()

            val tabBounds = tabNode.getUnclippedBoundsInRoot()
            val textBounds = textNode.getUnclippedBoundsInRoot()
            val actualTabWidth = tabBounds.right.value - tabBounds.left.value

            assertEquals("Tab '$key' must occupy 1/5 of available width", expectedTabWidth, actualTabWidth, 2.0f)
            assertEquals("Tab '$key' must align on the same horizontal row", tabRowBounds.top.value, tabBounds.top.value, 2.0f)
            assertTrue("Tab '$key' must appear in left-to-right order", tabBounds.left.value >= prevRight - 1.5f)
            assertTrue("Tab '$key' must not overflow right edge", tabBounds.right.value <= tabRowBounds.right.value + 1.5f)
            assertTrue(
                "Tab '$key' text must fit cleanly inside its tab bounds without clipping",
                textBounds.left.value >= tabBounds.left.value - 1.0f &&
                    textBounds.right.value <= tabBounds.right.value + 1.0f
            )
            prevRight = tabBounds.right.value
        }

        // Filter row sits directly below tabs inside unified navigation container
        val navContainerBounds = composeRule.onNodeWithTag("library_navigation_container").getUnclippedBoundsInRoot()
        val filterRowBounds = composeRule.onNodeWithTag("library_filter_row").getUnclippedBoundsInRoot()
        assertTrue("Filter row must sit below tab row", filterRowBounds.top.value >= tabRowBounds.bottom.value - 1.0f)
        assertTrue(
            "Both rows must stay inside library_navigation_container",
            filterRowBounds.bottom.value <= navContainerBounds.bottom.value + 1.0f
        )
    }

    @Test
    fun tabSelectionSwitchesContentAndPreservesPlaybackAndFilterCallbacks() {
        val song = sampleSong()
        val album = Album(name = "Gorgeous George", artist = "Edwyn Collins", songCount = 1, year = 1994, artworkPath = null)
        val artist = Artist(name = "Edwyn Collins", songCount = 1, albumCount = 1)
        val folder = MusicFolder(path = "/storage/emulated/0/Music", name = "Music", songCount = 1, isHidden = false)
        val playlist = Playlist(id = 7L, name = "Roadtrip Mix", songCount = 1, createdAtMs = 1_700_000_000L)

        var selectedFilter by mutableStateOf(LibraryFilter.ALL)
        var playedIndex = -1

        composeRule.setContent {
            MinimalTheme {
                Box(modifier = Modifier.width(360.dp)) {
                    LibraryHomeScreen(
                        songs = listOf(song),
                        albums = listOf(album),
                        artists = listOf(artist),
                        folders = listOf(folder),
                        playlists = listOf(playlist),
                        currentSongId = null,
                        searchQuery = "",
                        sortOrder = SortOrder.TITLE,
                        sortDirection = SortDirection.ASC,
                        selectedFilter = selectedFilter,
                        isScanning = false,
                        showHiddenFolders = false,
                        onSearchQueryChange = {},
                        onSelectSort = {},
                        onSelectFilter = { selectedFilter = it },
                        onRescan = {},
                        onAddCustomFolder = {},
                        onToggleShowHiddenFolders = {},
                        onToggleFolderHidden = {},
                        onPlaySongs = { _, idx -> playedIndex = idx },
                        onOpenAlbum = {},
                        onOpenArtist = {},
                        onOpenFolder = {},
                        onOpenPlaylist = {},
                        onRequestCreatePlaylist = {},
                        onDeletePlaylist = {},
                        onToggleFavorite = {},
                        onAddToPlaylist = {},
                        onShowSongInfo = {},
                        onShareSong = {},
                        onDeleteSong = {},
                        onOpenSettings = {}
                    )
                }
            }
        }

        // Songs tab default & playback callback preserved
        composeRule.onNodeWithText("A Girl Like You").assertIsDisplayed().performClick()
        assertEquals(0, playedIndex)

        // Switch across all 4 remaining tabs
        composeRule.onNodeWithTag("library_tab_albums").performClick()
        composeRule.onNodeWithText("Gorgeous George").assertIsDisplayed()

        composeRule.onNodeWithTag("library_tab_artists").performClick()
        composeRule.onNodeWithText("Edwyn Collins").assertIsDisplayed()

        composeRule.onNodeWithTag("library_tab_folders").performClick()
        composeRule.onNodeWithText("Add Folder").assertIsDisplayed()

        composeRule.onNodeWithTag("library_tab_playlists").performClick()
        composeRule.onNodeWithText("Roadtrip Mix").assertIsDisplayed()

        // Horizontal scrolling of filter chips & selecting Recently Played switches cleanly back to Songs filter
        composeRule.onNodeWithTag("library_filter_recently_played")
            .performScrollTo()
            .assertIsDisplayed()
            .performClick()

        assertEquals(LibraryFilter.RECENTLY_PLAYED, selectedFilter)
        composeRule.onNodeWithText("A Girl Like You").assertIsDisplayed()
    }
}
