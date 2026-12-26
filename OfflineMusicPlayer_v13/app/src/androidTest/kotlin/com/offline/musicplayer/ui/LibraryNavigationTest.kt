package com.offline.musicplayer.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertDoesNotExist
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Dp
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
import org.junit.Assert.assertFalse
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

    private fun assertFiveEqualCenteredTabsWithoutClipping(screenWidth: Dp) {
        val song = sampleSong()
        composeRule.setContent {
            MinimalTheme {
                Box(modifier = Modifier.width(screenWidth)) {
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

        var prevTabRight = tabRowBounds.left.value
        var prevTextRight = tabRowBounds.left.value

        labels.forEachIndexed { index, key ->
            val tabNode = composeRule.onNodeWithTag("library_tab_$key")
            val textNode = composeRule.onNodeWithTag("library_tab_text_$key", useUnmergedTree = true)
            tabNode.assertIsDisplayed()
            textNode.assertIsDisplayed()

            val tabBounds = tabNode.getUnclippedBoundsInRoot()
            val textBounds = textNode.getUnclippedBoundsInRoot()
            val actualTabWidth = tabBounds.right.value - tabBounds.left.value
            val tabCenterX = (tabBounds.left.value + tabBounds.right.value) / 2f
            val textCenterX = (textBounds.left.value + textBounds.right.value) / 2f

            assertEquals(
                "[$screenWidth] Tab '$key' must occupy 1/5 width",
                expectedTabWidth,
                actualTabWidth,
                2.0f
            )
            assertEquals(
                "[$screenWidth] Tab '$key' must sit on single horizontal row",
                tabRowBounds.top.value,
                tabBounds.top.value,
                2.0f
            )
            assertTrue(
                "[$screenWidth] Tab '$key' must follow left-to-right order",
                tabBounds.left.value >= prevTabRight - 1.5f
            )
            assertTrue(
                "[$screenWidth] Tab '$key' must not overflow right edge",
                tabBounds.right.value <= tabRowBounds.right.value + 1.5f
            )
            assertEquals(
                "[$screenWidth] Tab '$key' text must be horizontally centered",
                tabCenterX,
                textCenterX,
                2.0f
            )
            assertTrue(
                "[$screenWidth] Tab '$key' text must stay inside its tab bounds",
                textBounds.left.value >= tabBounds.left.value - 0.5f &&
                    textBounds.right.value <= tabBounds.right.value + 0.5f
            )
            assertTrue(
                "[$screenWidth] Tab '$key' text must not overlap previous tab text",
                textBounds.left.value >= prevTextRight - 0.5f
            )

            // Verify actual glyph layout did not clip/overflow horizontally
            val layoutResults = mutableListOf<TextLayoutResult>()
            textNode.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { action ->
                action(layoutResults)
            }
            assertTrue("[$screenWidth] Expected TextLayoutResult for tab '$key'", layoutResults.isNotEmpty())
            assertFalse(
                "[$screenWidth] Tab '$key' text must not clip horizontally",
                layoutResults.first().didOverflowWidth
            )
            assertFalse(
                "[$screenWidth] Tab '$key' text must not clip vertically",
                layoutResults.first().didOverflowHeight
            )

            // Default selected tab (Songs) has slim indicator centered below text; others do not
            val indicatorNode = composeRule.onNodeWithTag("library_tab_indicator_$key", useUnmergedTree = true)
            if (index == 0) {
                tabNode.assertIsSelected()
                indicatorNode.assertIsDisplayed()
                val indicatorBounds = indicatorNode.getUnclippedBoundsInRoot()
                val indicatorHeight = indicatorBounds.bottom.value - indicatorBounds.top.value
                val indicatorCenterX = (indicatorBounds.left.value + indicatorBounds.right.value) / 2f
                assertEquals("[$screenWidth] Indicator must be slim (2.dp)", 2.0f, indicatorHeight, 0.75f)
                assertEquals("[$screenWidth] Indicator must be centered under active tab", tabCenterX, indicatorCenterX, 1.5f)
                assertTrue(
                    "[$screenWidth] Indicator must sit below tab text",
                    indicatorBounds.top.value >= textBounds.bottom.value - 0.5f
                )
            } else {
                indicatorNode.assertDoesNotExist()
            }

            prevTabRight = tabBounds.right.value
            prevTextRight = textBounds.right.value
        }

        // Row 2 filter navigation sits immediately below Row 1 inside unified navigation container
        val topBarBounds = composeRule.onNodeWithTag("library_top_bar").getUnclippedBoundsInRoot()
        val navContainerBounds = composeRule.onNodeWithTag("library_navigation_container").getUnclippedBoundsInRoot()
        val filterRowBounds = composeRule.onNodeWithTag("library_filter_row").getUnclippedBoundsInRoot()

        assertEquals(
            "[$screenWidth] Navigation container must sit flush below TopAppBar",
            topBarBounds.bottom.value,
            navContainerBounds.top.value,
            2.0f
        )
        assertTrue(
            "[$screenWidth] Filter row must sit immediately beneath tab row",
            filterRowBounds.top.value >= tabRowBounds.bottom.value - 1.0f &&
                filterRowBounds.top.value <= tabRowBounds.bottom.value + 4.0f
        )
        assertTrue(
            "[$screenWidth] Both rows must stay inside library_navigation_container",
            filterRowBounds.bottom.value <= navContainerBounds.bottom.value + 1.0f
        )
    }

    @Test
    fun allFiveTabsVisibleWithoutClipping_onNarrow320dpWidth() {
        assertFiveEqualCenteredTabsWithoutClipping(320.dp)
    }

    @Test
    fun allFiveTabsVisibleWithoutClipping_onStandard360dpWidth() {
        assertFiveEqualCenteredTabsWithoutClipping(360.dp)
    }

    @Test
    fun allFiveTabsVisibleWithoutClipping_onWide412dpWidth() {
        assertFiveEqualCenteredTabsWithoutClipping(412.dp)
    }

    @Test
    fun tabSelectionMovesIndicatorSwitchesContentAndFilterRowScrollsCleanly() {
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

        // Switch across all 4 remaining tabs and confirm indicator moves cleanly
        val tabExpectations = listOf(
            "albums" to "Gorgeous George",
            "artists" to "Edwyn Collins",
            "folders" to "Add Folder",
            "playlists" to "Roadtrip Mix"
        )
        var previousTabKey = "songs"
        tabExpectations.forEach { (tabKey, expectedContent) ->
            composeRule.onNodeWithTag("library_tab_$tabKey").performClick().assertIsSelected()
            composeRule.onNodeWithTag("library_tab_indicator_$tabKey", useUnmergedTree = true).assertIsDisplayed()
            composeRule.onNodeWithTag("library_tab_indicator_$previousTabKey", useUnmergedTree = true).assertDoesNotExist()
            composeRule.onNodeWithText(expectedContent).assertIsDisplayed()
            previousTabKey = tabKey
        }

        // Verify filter chips do not overlap each other in the scrollable row coordinate space
        val navContainerBounds = composeRule.onNodeWithTag("library_navigation_container").getUnclippedBoundsInRoot()
        val filterRowBounds = composeRule.onNodeWithTag("library_filter_row").getUnclippedBoundsInRoot()
        val filterKeys = listOf("all", "favorites", "recently_added", "recently_played")

        var prevChipRight = Float.NEGATIVE_INFINITY
        filterKeys.forEach { key ->
            val chipBounds = composeRule.onNodeWithTag("library_filter_$key").getUnclippedBoundsInRoot()
            assertTrue(
                "Filter chip '$key' must not overlap previous chip",
                chipBounds.left.value >= prevChipRight - 0.5f
            )
            assertTrue(
                "Filter chip '$key' must stay vertically inside filter row",
                chipBounds.top.value >= filterRowBounds.top.value - 1.0f &&
                    chipBounds.bottom.value <= filterRowBounds.bottom.value + 1.0f
            )
            prevChipRight = chipBounds.right.value
        }

        // Verify horizontal scrolling brings every chip cleanly inside the visible 360dp viewport
        filterKeys.forEach { key ->
            val chip = composeRule.onNodeWithTag("library_filter_$key")
            chip.performScrollTo().assertIsDisplayed()
            val chipBounds = chip.getUnclippedBoundsInRoot()
            assertTrue(
                "Filter chip '$key' must scroll cleanly inside visible viewport",
                chipBounds.left.value >= navContainerBounds.left.value - 1.0f &&
                    chipBounds.right.value <= navContainerBounds.right.value + 1.0f
            )
        }

        // Clicking Recently Played updates filter state and returns cleanly to Songs list
        composeRule.onNodeWithTag("library_filter_recently_played")
            .performScrollTo()
            .performClick()

        assertEquals(LibraryFilter.RECENTLY_PLAYED, selectedFilter)
        composeRule.onNodeWithTag("library_tab_songs").assertIsSelected()
        composeRule.onNodeWithTag("library_tab_indicator_songs", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("A Girl Like You").assertIsDisplayed()
    }
}
