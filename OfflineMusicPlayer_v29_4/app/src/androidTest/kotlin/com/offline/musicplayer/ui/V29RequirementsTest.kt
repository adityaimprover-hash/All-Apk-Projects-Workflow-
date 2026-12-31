package com.offline.musicplayer.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertDoesNotExist
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.unit.dp
import com.offline.musicplayer.core.model.Album
import com.offline.musicplayer.core.model.LibraryFilter
import com.offline.musicplayer.core.model.MusicFolder
import com.offline.musicplayer.core.model.Playlist
import com.offline.musicplayer.core.model.Song
import com.offline.musicplayer.core.model.SortDirection
import com.offline.musicplayer.core.model.SortOrder
import com.offline.musicplayer.ui.components.SelectAllStateKey
import com.offline.musicplayer.ui.screens.LibraryHomeScreen
import com.offline.musicplayer.ui.screens.SelectAllState
import com.offline.musicplayer.ui.screens.SettingsScreen
import com.offline.musicplayer.ui.theme.AppSettings
import com.offline.musicplayer.ui.theme.MinimalTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class V29RequirementsTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun sampleSongs(): List<Song> = listOf(
        Song(
            id = 1L,
            contentUri = "content://media/external/audio/media/1",
            filePath = "/storage/emulated/0/Music/Track1.flac",
            folderPath = "/storage/emulated/0/Music",
            folderName = "Music",
            title = "Alpha Track",
            artist = "Artist One",
            album = "Album A",
            albumArtist = "Artist One",
            genre = "Rock",
            year = 2022,
            trackNumber = 1,
            discNumber = "1",
            composer = "",
            durationMs = 210_000L,
            bitrateKbps = 960,
            sampleRateHz = 48000,
            audioCodec = "FLAC",
            artworkPath = null,
            dateAddedSec = 1_700_000_001L,
            dateModifiedSec = 1_700_000_001L,
            fileSizeBytes = 20_000_000L,
            isFavorite = true,
            lastPlayedAtMs = 0L
        ),
        Song(
            id = 2L,
            contentUri = "content://media/external/audio/media/2",
            filePath = "/storage/emulated/0/Music/Track2.flac",
            folderPath = "/storage/emulated/0/Music",
            folderName = "Music",
            title = "Beta Track",
            artist = "Artist Two",
            album = "Album B",
            albumArtist = "Artist Two",
            genre = "Jazz",
            year = 2023,
            trackNumber = 2,
            discNumber = "1",
            composer = "",
            durationMs = 185_000L,
            bitrateKbps = 960,
            sampleRateHz = 48000,
            audioCodec = "FLAC",
            artworkPath = null,
            dateAddedSec = 1_700_000_999L,
            dateModifiedSec = 1_700_000_999L,
            fileSizeBytes = 18_000_000L,
            isFavorite = false,
            lastPlayedAtMs = 0L
        ),
        Song(
            id = 3L,
            contentUri = "content://media/external/audio/media/3",
            filePath = "/storage/emulated/0/Music/Track3.flac",
            folderPath = "/storage/emulated/0/Music",
            folderName = "Music",
            title = "Gamma Track",
            artist = "Artist Three",
            album = "Album C",
            albumArtist = "Artist Three",
            genre = "Pop",
            year = 2024,
            trackNumber = 3,
            discNumber = "1",
            composer = "",
            durationMs = 240_000L,
            bitrateKbps = 960,
            sampleRateHz = 48000,
            audioCodec = "FLAC",
            artworkPath = null,
            dateAddedSec = 1_700_000_500L,
            dateModifiedSec = 1_700_000_500L,
            fileSizeBytes = 25_000_000L,
            isFavorite = false,
            lastPlayedAtMs = 0L
        )
    )

    @Test
    fun selectionToolbar_selectAllReplacesSort_centeredStackedCount_andTopRightDeletePlusMore() {
        val songs = sampleSongs()

        composeRule.setContent {
            MinimalTheme {
                Box(modifier = Modifier.width(360.dp).height(740.dp)) {
                    LibraryHomeScreen(
                        songs = songs,
                        albums = emptyList(),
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

        val sortBoundsNormal = composeRule.onNodeWithTag("library_sort_button").assertIsDisplayed().getUnclippedBoundsInRoot()

        composeRule.onNodeWithTag("song_item_1").performTouchInput { longClick() }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("library_sort_button").assertDoesNotExist()
        val selectAllNode = composeRule.onNodeWithTag("library_selection_select_all_button").assertIsDisplayed()
        val selectAllBounds = selectAllNode.getUnclippedBoundsInRoot()
        assertEquals(sortBoundsNormal.left.value, selectAllBounds.left.value, 2.0f)
        assertEquals(sortBoundsNormal.top.value, selectAllBounds.top.value, 2.0f)
        assertEquals(SelectAllState.PARTIAL, selectAllNode.fetchSemanticsNode().config[SelectAllStateKey])

        val barBounds = composeRule.onNodeWithTag("library_selection_action_bar").getUnclippedBoundsInRoot()
        val countBounds = composeRule.onNodeWithTag("library_selection_count").getUnclippedBoundsInRoot()
        val numBounds = composeRule.onNodeWithTag("library_selection_count_number", useUnmergedTree = true).getUnclippedBoundsInRoot()
        val lblBounds = composeRule.onNodeWithTag("library_selection_count_label", useUnmergedTree = true).getUnclippedBoundsInRoot()
        val barCenterX = (barBounds.left.value + barBounds.right.value) / 2f
        val countCenterX = (countBounds.left.value + countBounds.right.value) / 2f
        assertEquals("Selection count must be horizontally centered", barCenterX, countCenterX, 2.0f)
        assertTrue("Number must be stacked directly above 'selected'", numBounds.bottom.value <= lblBounds.top.value + 1.5f)

        val topBarBounds = composeRule.onNodeWithTag("library_top_bar").getUnclippedBoundsInRoot()
        val deleteBounds = composeRule.onNodeWithTag("library_selection_delete_button").assertIsDisplayed().getUnclippedBoundsInRoot()
        val moreBounds = composeRule.onNodeWithTag("library_selection_more_button").assertIsDisplayed().getUnclippedBoundsInRoot()
        assertTrue("Delete must be inside TopAppBar", deleteBounds.bottom.value <= topBarBounds.bottom.value + 1.0f)
        assertTrue("More must sit immediately beside Delete", deleteBounds.right.value <= moreBounds.left.value + 1.0f)

        selectAllNode.performClick()
        composeRule.waitForIdle()
        assertEquals(SelectAllState.ALL_SELECTED, selectAllNode.fetchSemanticsNode().config[SelectAllStateKey])
        composeRule.onNodeWithContentDescription("3 selected").assertIsDisplayed()

        selectAllNode.performClick()
        composeRule.waitForIdle()
        assertEquals(SelectAllState.NONE, selectAllNode.fetchSemanticsNode().config[SelectAllStateKey])
        composeRule.onNodeWithContentDescription("0 selected").assertIsDisplayed()

        composeRule.onNodeWithTag("library_selection_clear_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("library_sort_button").assertIsDisplayed()
        composeRule.onNodeWithTag("library_selection_select_all_button").assertDoesNotExist()
    }

    @Test
    fun songsTabFilters_switchBetweenAllFavouriteAndRecentAdded_andPlaylistsHasNoFavorites() {
        val allSongs = sampleSongs()
        var activeFilter by mutableStateOf(LibraryFilter.ALL)

        composeRule.setContent {
            val displayedSongs = when (activeFilter) {
                LibraryFilter.ALL -> allSongs
                LibraryFilter.FAVORITES -> allSongs.filter { it.isFavorite }
                LibraryFilter.RECENTLY_ADDED -> allSongs.sortedByDescending { it.dateAddedSec }
                LibraryFilter.RECENTLY_PLAYED -> emptyList()
            }

            MinimalTheme {
                Box(modifier = Modifier.width(360.dp).height(740.dp)) {
                    LibraryHomeScreen(
                        songs = displayedSongs,
                        albums = emptyList(),
                        folders = emptyList(),
                        playlists = listOf(Playlist(1L, "My Mix", 2, 100L)),
                        currentSongId = null,
                        searchQuery = "",
                        sortOrder = SortOrder.TITLE,
                        sortDirection = SortDirection.ASC,
                        selectedFilter = activeFilter,
                        isScanning = false,
                        showHiddenFolders = false,
                        onSearchQueryChange = {},
                        onSelectSort = {},
                        onSelectFilter = { activeFilter = it },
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
                        onOpenSettings = {}
                    )
                }
            }
        }

        composeRule.onNodeWithTag("songs_filter_all").assertIsSelected()
        composeRule.onNodeWithText("Alpha Track").assertIsDisplayed()
        composeRule.onNodeWithText("Beta Track").assertIsDisplayed()

        composeRule.onNodeWithTag("songs_filter_favourite").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("songs_filter_favourite").assertIsSelected()
        composeRule.onNodeWithText("Alpha Track").assertIsDisplayed()
        composeRule.onNodeWithText("Beta Track").assertDoesNotExist()

        composeRule.onNodeWithTag("songs_filter_recent_added").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("songs_filter_recent_added").assertIsSelected()
        composeRule.onNodeWithText("Beta Track").assertIsDisplayed()

        composeRule.onNodeWithTag("library_tab_playlists").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("library_favorites_entry").assertDoesNotExist()
        composeRule.onNodeWithText("My Mix").assertIsDisplayed()
    }

    @Test
    fun horizontalSwipeNavigation_movesBetweenAllFourTabsAndRespectsBoundaries() {
        composeRule.setContent {
            MinimalTheme {
                Box(modifier = Modifier.width(360.dp).height(740.dp)) {
                    LibraryHomeScreen(
                        songs = sampleSongs(),
                        albums = listOf(Album("Album A", "Artist One", 1, 2022, null)),
                        folders = listOf(MusicFolder("/storage/Music", "Music", 3, false)),
                        playlists = listOf(Playlist(1L, "Road Trip", 3, 100L)),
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

        composeRule.onNodeWithTag("library_tab_songs").assertIsSelected()
        composeRule.onNodeWithTag("library_horizontal_pager").performTouchInput { swipeRight() }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("library_tab_songs").assertIsSelected()

        composeRule.onNodeWithTag("library_horizontal_pager").performTouchInput { swipeLeft() }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("library_tab_playlists").assertIsSelected()

        composeRule.onNodeWithTag("library_horizontal_pager").performTouchInput { swipeLeft() }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("library_tab_albums").assertIsSelected()

        composeRule.onNodeWithTag("library_horizontal_pager").performTouchInput { swipeLeft() }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("library_tab_folders").assertIsSelected()

        composeRule.onNodeWithTag("library_horizontal_pager").performTouchInput { swipeLeft() }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("library_tab_folders").assertIsSelected()

        composeRule.onNodeWithTag("library_horizontal_pager").performTouchInput { swipeRight() }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("library_tab_albums").assertIsSelected()
    }

    @Test
    fun settingsV29_containsOnlyPreservedOptionsWithCleanSections() {
        composeRule.setContent {
            MinimalTheme {
                Box(modifier = Modifier.width(360.dp).height(740.dp)) {
                    SettingsScreen(
                        onBack = {},
                        appSettings = AppSettings()
                    )
                }
            }
        }

        composeRule.onNodeWithText("Appearance").assertIsDisplayed()
        composeRule.onNodeWithText("App Theme").assertIsDisplayed()
        composeRule.onNodeWithText("Playback").assertIsDisplayed()
        composeRule.onNodeWithText("Restore Last Playback").assertIsDisplayed()
        composeRule.onNodeWithText("Previous Button Behaviour").assertIsDisplayed()
        composeRule.onNodeWithText("Library").assertIsDisplayed()
        composeRule.onNodeWithText("Auto-Scan on Launch").assertIsDisplayed()
        composeRule.onNodeWithText("About").assertIsDisplayed()
        composeRule.onNodeWithText("Version V29.4 (Build 30) • Offline Audio Player").assertIsDisplayed()

        listOf(
            "Rescan Music Library",
            "Add Music Folder",
            "Now Playing Theme",
            "Clear Artwork Cache",
            "Audio Engine & Diagnostics",
            "Decoder Diagnostics"
        ).forEach { removed ->
            composeRule.onNodeWithText(removed).assertDoesNotExist()
        }
    }
}
