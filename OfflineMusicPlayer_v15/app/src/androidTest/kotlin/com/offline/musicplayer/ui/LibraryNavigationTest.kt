package com.offline.musicplayer.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertDoesNotExist
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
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
import com.offline.musicplayer.ui.screens.RefreshAnimatingKey
import com.offline.musicplayer.ui.screens.RefreshRotationDegreesKey
import com.offline.musicplayer.ui.theme.MinimalTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class LibraryNavigationTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun sampleSongs(count: Int = 8): List<Song> = (1..count).map { idx ->
        Song(
            id = idx.toLong(),
            contentUri = "content://media/external/audio/media/$idx",
            filePath = "/storage/emulated/0/Music/Track$idx.flac",
            folderPath = "/storage/emulated/0/Music",
            folderName = "Music",
            title = if (idx == 1) "A Girl Like You" else "Sample Track $idx",
            artist = if (idx == 1) "Edwyn Collins" else "Artist $idx",
            album = "Gorgeous George",
            albumArtist = "Edwyn Collins",
            genre = "Rock",
            year = 1994,
            trackNumber = idx,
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
    }

    private fun assertShiftedTwoRowNavigationLayout(
        screenWidth: Dp,
        screenHeight: Dp
    ) {
        val songs = sampleSongs()
        composeRule.setContent {
            MinimalTheme {
                Box(
                    modifier = Modifier
                        .width(screenWidth)
                        .height(screenHeight)
                        .testTag("test_viewport")
                ) {
                    LibraryHomeScreen(
                        songs = songs,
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

        val viewportBounds = composeRule.onNodeWithTag("test_viewport").getUnclippedBoundsInRoot()
        val topBarBounds = composeRule.onNodeWithTag("library_top_bar").getUnclippedBoundsInRoot()
        val topSpacerBounds = composeRule.onNodeWithTag("library_navigation_top_spacer").getUnclippedBoundsInRoot()
        val navContainerBounds = composeRule.onNodeWithTag("library_navigation_container").getUnclippedBoundsInRoot()
        val tabRowBounds = composeRule.onNodeWithTag("library_tab_row").getUnclippedBoundsInRoot()
        val filterRowBounds = composeRule.onNodeWithTag("library_filter_row").getUnclippedBoundsInRoot()
        val songsListBounds = composeRule.onNodeWithTag("library_songs_list").getUnclippedBoundsInRoot()

        // 1. TopAppBar stays at its original top position (0.dp)
        assertEquals(
            "[$screenWidth x $screenHeight] TopAppBar must remain at original top position",
            viewportBounds.top.value,
            topBarBounds.top.value,
            1.5f
        )

        // 2. Intentional reserved vertical gap directly below TopAppBar (navigation NOT flush with toolbar)
        assertEquals(
            "[$screenWidth x $screenHeight] Top spacer must start immediately below TopAppBar",
            topBarBounds.bottom.value,
            topSpacerBounds.top.value,
            1.5f
        )
        val reservedGapDp = topSpacerBounds.bottom.value - topSpacerBounds.top.value
        assertTrue(
            "[$screenWidth x $screenHeight] Expected intentional vertical gap >= 16.dp below TopAppBar, got ${reservedGapDp}dp",
            reservedGapDp >= 16.0f
        )
        assertEquals(
            "[$screenWidth x $screenHeight] Navigation container must start right after reserved top spacer",
            topSpacerBounds.bottom.value,
            navContainerBounds.top.value,
            1.5f
        )
        assertTrue(
            "[$screenWidth x $screenHeight] Navigation container must sit below TopAppBar after intentional gap",
            navContainerBounds.top.value >= topBarBounds.bottom.value + 16.0f
        )

        // 3. Verify all 5 main tabs sit on a single equal-width row without clipping or overlapping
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

            assertEquals("[$screenWidth] Tab '$key' must occupy 1/5 width", expectedTabWidth, actualTabWidth, 2.0f)
            assertEquals("[$screenWidth] Tab '$key' must sit on single horizontal row", tabRowBounds.top.value, tabBounds.top.value, 2.0f)
            assertTrue("[$screenWidth] Tab '$key' must follow left-to-right order", tabBounds.left.value >= prevTabRight - 1.5f)
            assertTrue("[$screenWidth] Tab '$key' must not overflow right edge", tabBounds.right.value <= tabRowBounds.right.value + 1.5f)
            assertEquals("[$screenWidth] Tab '$key' text must be horizontally centered", tabCenterX, textCenterX, 2.0f)
            assertTrue(
                "[$screenWidth] Tab '$key' text must stay inside its tab bounds",
                textBounds.left.value >= tabBounds.left.value - 0.5f &&
                    textBounds.right.value <= tabBounds.right.value + 0.5f
            )
            assertTrue("[$screenWidth] Tab '$key' text must not overlap previous tab text", textBounds.left.value >= prevTextRight - 0.5f)

            val layoutResults = mutableListOf<TextLayoutResult>()
            textNode.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { action ->
                action(layoutResults)
            }
            assertTrue("[$screenWidth] Expected TextLayoutResult for tab '$key'", layoutResults.isNotEmpty())
            assertFalse("[$screenWidth] Tab '$key' text must not clip horizontally", layoutResults.first().didOverflowWidth)
            assertFalse("[$screenWidth] Tab '$key' text must not clip vertically", layoutResults.first().didOverflowHeight)

            val indicatorNode = composeRule.onNodeWithTag("library_tab_indicator_$key", useUnmergedTree = true)
            if (index == 0) {
                tabNode.assertIsSelected()
                indicatorNode.assertIsDisplayed()
                val indicatorBounds = indicatorNode.getUnclippedBoundsInRoot()
                val indicatorHeight = indicatorBounds.bottom.value - indicatorBounds.top.value
                val indicatorCenterX = (indicatorBounds.left.value + indicatorBounds.right.value) / 2f
                assertEquals("[$screenWidth] Indicator must be slim (2.dp)", 2.0f, indicatorHeight, 0.75f)
                assertEquals("[$screenWidth] Indicator must be centered under active tab", tabCenterX, indicatorCenterX, 1.5f)
                assertTrue("[$screenWidth] Indicator must sit below tab text", indicatorBounds.top.value >= textBounds.bottom.value - 0.5f)
            } else {
                indicatorNode.assertDoesNotExist()
            }

            prevTabRight = tabBounds.right.value
            prevTextRight = textBounds.right.value
        }

        // 4. Main tabs and filter row both sit inside the lower green target zone below the empty top spacer
        assertTrue(
            "[$screenWidth x $screenHeight] Main tabs must start at or below top spacer",
            tabRowBounds.top.value >= topSpacerBounds.bottom.value - 1.0f
        )
        assertTrue(
            "[$screenWidth x $screenHeight] Filter row must sit immediately beneath tab row",
            filterRowBounds.top.value >= tabRowBounds.bottom.value - 1.0f &&
                filterRowBounds.top.value <= tabRowBounds.bottom.value + 4.0f
        )
        assertTrue(
            "[$screenWidth x $screenHeight] Both rows must remain inside library_navigation_container",
            filterRowBounds.bottom.value <= navContainerBounds.bottom.value + 1.0f
        )

        // Verify navigation fits within the target lower band (shifted down from TopAppBar, without pushing too low)
        val navTopOffsetFromBar = navContainerBounds.top.value - topBarBounds.bottom.value
        val navBottomOffsetFromBar = navContainerBounds.bottom.value - topBarBounds.bottom.value
        assertTrue(
            "[$screenWidth x $screenHeight] Navigation top offset ($navTopOffsetFromBar dp) must stay inside target band",
            navTopOffsetFromBar in 16.0f..54.0f
        )
        assertTrue(
            "[$screenWidth x $screenHeight] Navigation bottom ($navBottomOffsetFromBar dp) must remain compact above song list",
            navBottomOffsetFromBar <= 185.0f
        )

        // 5. Song list starts cleanly below navigation and never overflows the viewport height
        assertEquals(
            "[$screenWidth x $screenHeight] Song list must start directly below navigation container",
            navContainerBounds.bottom.value,
            songsListBounds.top.value,
            1.5f
        )
        assertTrue(
            "[$screenWidth x $screenHeight] Song list must have positive visible height",
            (songsListBounds.bottom.value - songsListBounds.top.value) > 60.0f
        )
        assertTrue(
            "[$screenWidth x $screenHeight] Layout must not overflow bottom of viewport",
            songsListBounds.bottom.value <= viewportBounds.bottom.value + 1.5f
        )
        composeRule.onNodeWithText("A Girl Like You").assertIsDisplayed()
    }

    @Test
    fun navigationLayout_narrowCompactHeight_320x568dp() {
        assertShiftedTwoRowNavigationLayout(screenWidth = 320.dp, screenHeight = 568.dp)
    }

    @Test
    fun navigationLayout_standardPhone_360x740dp() {
        assertShiftedTwoRowNavigationLayout(screenWidth = 360.dp, screenHeight = 740.dp)
    }

    @Test
    fun navigationLayout_tallPhoneMatchingScreenshot_412x915dp() {
        assertShiftedTwoRowNavigationLayout(screenWidth = 412.dp, screenHeight = 915.dp)
    }

    @Test
    fun navigationLayout_shortLandscapeHeight_412x420dp_noOverflow() {
        assertShiftedTwoRowNavigationLayout(screenWidth = 412.dp, screenHeight = 420.dp)
    }

    @Test
    fun tabSelectionMovesIndicatorSwitchesContentAndFilterRowScrollsCleanly() {
        val songs = sampleSongs(3)
        val album = Album(name = "Gorgeous George", artist = "Edwyn Collins", songCount = 1, year = 1994, artworkPath = null)
        val artist = Artist(name = "Edwyn Collins", songCount = 1, albumCount = 1)
        val folder = MusicFolder(path = "/storage/emulated/0/Music", name = "Music", songCount = 1, isHidden = false)
        val playlist = Playlist(id = 7L, name = "Roadtrip Mix", songCount = 1, createdAtMs = 1_700_000_000L)

        var selectedFilter by mutableStateOf(LibraryFilter.ALL)
        var playedIndex = -1

        composeRule.setContent {
            MinimalTheme {
                Box(modifier = Modifier.width(360.dp).height(740.dp)) {
                    LibraryHomeScreen(
                        songs = songs,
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

    private fun refreshRotationDegrees(): Float {
        val node = composeRule.onNodeWithTag("library_refresh_button").fetchSemanticsNode()
        return node.config[RefreshRotationDegreesKey]
    }

    private fun isRefreshAnimating(): Boolean {
        val node = composeRule.onNodeWithTag("library_refresh_button").fetchSemanticsNode()
        return node.config[RefreshAnimatingKey]
    }

    @Test
    fun refreshIcon_isStaticWhenIdle_rotatesContinuouslyWhileScanning_andSettlesToZeroOnComplete() {
        val songs = sampleSongs(3)
        var isScanning by mutableStateOf(false)
        var rescanClicks = 0

        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            MinimalTheme {
                Box(modifier = Modifier.width(360.dp).height(740.dp)) {
                    LibraryHomeScreen(
                        songs = songs,
                        albums = emptyList(),
                        artists = emptyList(),
                        folders = emptyList(),
                        playlists = emptyList(),
                        currentSongId = null,
                        searchQuery = "",
                        sortOrder = SortOrder.TITLE,
                        sortDirection = SortDirection.ASC,
                        selectedFilter = LibraryFilter.ALL,
                        isScanning = isScanning,
                        showHiddenFolders = false,
                        onSearchQueryChange = {},
                        onSelectSort = {},
                        onSelectFilter = {},
                        onRescan = {
                            rescanClicks++
                            isScanning = true
                        },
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

        // 1. Idle state (isScanning = false): 0 degrees, not animating, enabled, meaningful label
        composeRule.waitForIdle()
        val refreshButton = composeRule.onNodeWithTag("library_refresh_button")
        refreshButton.assertIsDisplayed()
            .assertIsEnabled()
            .assertContentDescriptionEquals("Rescan storage")
        assertFalse("Refresh icon must not animate when isScanning = false", isRefreshAnimating())
        assertEquals("Refresh icon must rest at 0° when idle", 0f, refreshRotationDegrees(), 0.5f)

        composeRule.mainClock.advanceTimeBy(1500L)
        composeRule.waitForIdle()
        assertEquals("Idle refresh icon must stay stationary at 0°", 0f, refreshRotationDegrees(), 0.5f)

        // 2. Trigger scan via button click -> duplicate-scan disabled, clockwise continuous rotation
        refreshButton.performClick()
        composeRule.waitForIdle()
        assertEquals("onRescan callback must be invoked once", 1, rescanClicks)
        refreshButton.assertIsNotEnabled()
            .assertContentDescriptionEquals("Scanning music library")
        assertTrue("Refresh animation must activate when isScanning = true", isRefreshAnimating())

        // No horizontal LinearProgressIndicator rendered anywhere while scanning
        composeRule.onAllNodes(
            SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo),
            useUnmergedTree = true
        ).assertCountEquals(0)

        composeRule.mainClock.advanceTimeBy(250L)
        composeRule.waitForIdle()
        val angleAt250 = refreshRotationDegrees()
        assertTrue("Expected clockwise rotation around ~90° at 250ms, got $angleAt250", angleAt250 in 45f..150f)

        composeRule.mainClock.advanceTimeBy(300L)
        composeRule.waitForIdle()
        val angleAt550 = refreshRotationDegrees()
        assertTrue(
            "Expected continuous clockwise progression (angleAt550=$angleAt550 > angleAt250=$angleAt250)",
            angleAt550 > angleAt250
        )

        // Verify continuous repeat past full 360° cycle while scanning remains true
        composeRule.mainClock.advanceTimeBy(700L)
        composeRule.waitForIdle()
        val angleAt1250 = refreshRotationDegrees()
        assertTrue(
            "Expected wrapped rotation during continuous infinite loop, got $angleAt1250",
            angleAt1250 in 30f..180f
        )

        // 3. Complete scan (isScanning = false) -> smoothly finishes rotation and settles back at 0°
        composeRule.runOnUiThread { isScanning = false }
        composeRule.waitForIdle()
        assertFalse("Refresh animating flag must clear once scan finishes", isRefreshAnimating())
        refreshButton.assertIsEnabled()
            .assertContentDescriptionEquals("Rescan storage")

        composeRule.mainClock.advanceTimeBy(1100L)
        composeRule.waitForIdle()
        assertEquals("Refresh icon must settle back to 0° after scan completes", 0f, refreshRotationDegrees(), 0.5f)
    }

    @Test
    fun navigationTopSpacer_rendersNoProgressIndicator_andPreservesPositionWhileScanning() {
        val songs = sampleSongs(3)
        var isScanning by mutableStateOf(false)

        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            MinimalTheme {
                Box(modifier = Modifier.width(360.dp).height(740.dp)) {
                    LibraryHomeScreen(
                        songs = songs,
                        albums = emptyList(),
                        artists = emptyList(),
                        folders = emptyList(),
                        playlists = emptyList(),
                        currentSongId = null,
                        searchQuery = "",
                        sortOrder = SortOrder.TITLE,
                        sortDirection = SortDirection.ASC,
                        selectedFilter = LibraryFilter.ALL,
                        isScanning = isScanning,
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

        composeRule.waitForIdle()
        val spacerIdle = composeRule.onNodeWithTag("library_navigation_top_spacer").getUnclippedBoundsInRoot()
        val navIdle = composeRule.onNodeWithTag("library_navigation_container").getUnclippedBoundsInRoot()

        composeRule.onAllNodes(
            SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo),
            useUnmergedTree = true
        ).assertCountEquals(0)

        composeRule.runOnUiThread { isScanning = true }
        composeRule.mainClock.advanceTimeBy(300L)
        composeRule.waitForIdle()

        val spacerScanning = composeRule.onNodeWithTag("library_navigation_top_spacer").getUnclippedBoundsInRoot()
        val navScanning = composeRule.onNodeWithTag("library_navigation_container").getUnclippedBoundsInRoot()

        // No LinearProgressIndicator while scanning either
        composeRule.onAllNodes(
            SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo),
            useUnmergedTree = true
        ).assertCountEquals(0)

        // Spacer dimensions & navigation row positions stay completely unchanged
        assertEquals("Spacer top must stay unchanged during scan", spacerIdle.top.value, spacerScanning.top.value, 0.5f)
        assertEquals("Spacer bottom must stay unchanged during scan", spacerIdle.bottom.value, spacerScanning.bottom.value, 0.5f)
        assertEquals("Navigation container top must stay unchanged during scan", navIdle.top.value, navScanning.top.value, 0.5f)
        assertTrue("Reserved spacer height must stay >= 16.dp", (spacerScanning.bottom.value - spacerScanning.top.value) >= 16f)
    }
}
