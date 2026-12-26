package com.offline.musicplayer.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertDoesNotExist
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.offline.musicplayer.core.model.Album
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

    private fun assertShiftedFourTabNavigationLayout(
        screenWidth: Dp,
        screenHeight: Dp,
        fontScale: Float = 1.0f
    ) {
        val songs = sampleSongs()
        composeRule.setContent {
            val baseDensity = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(density = baseDensity.density, fontScale = fontScale)
            ) {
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
        }

        val viewportBounds = composeRule.onNodeWithTag("test_viewport").getUnclippedBoundsInRoot()
        val topBarBounds = composeRule.onNodeWithTag("library_top_bar").getUnclippedBoundsInRoot()
        val topSpacerBounds = composeRule.onNodeWithTag("library_navigation_top_spacer").getUnclippedBoundsInRoot()
        val navContainerBounds = composeRule.onNodeWithTag("library_navigation_container").getUnclippedBoundsInRoot()
        val tabRowBounds = composeRule.onNodeWithTag("library_tab_row").getUnclippedBoundsInRoot()
        val songsSortBarBounds = composeRule.onNodeWithTag("library_songs_sort_bar").getUnclippedBoundsInRoot()
        val songsListBounds = composeRule.onNodeWithTag("library_songs_list").getUnclippedBoundsInRoot()

        // 1. TopAppBar stays at its original top position (0.dp)
        assertEquals(
            "[$screenWidth x $screenHeight] TopAppBar must remain at original top position",
            viewportBounds.top.value,
            topBarBounds.top.value,
            1.5f
        )

        // 2. Intentional reserved vertical gap directly below TopAppBar preserved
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

        // 3. Artists tab must NOT exist anywhere in primary navigation
        composeRule.onNodeWithTag("library_tab_artists").assertDoesNotExist()
        composeRule.onNodeWithTag("library_tab_text_artists", useUnmergedTree = true).assertDoesNotExist()
        composeRule.onNodeWithText("Artists").assertDoesNotExist()

        // 4. Verify exact 4-tab order: Songs, Playlists, Albums, Folders (equal 1/4 width each)
        val tabRowWidth = tabRowBounds.right.value - tabRowBounds.left.value
        val expectedTabWidth = tabRowWidth / 4f
        val orderedTabs = listOf("songs", "playlists", "albums", "folders")

        var prevTabRight = tabRowBounds.left.value
        var prevTextRight = tabRowBounds.left.value
        var songsCenterX = 0f
        var songsTextBottom = 0f

        orderedTabs.forEachIndexed { index, key ->
            val tabNode = composeRule.onNodeWithTag("library_tab_$key")
            val textNode = composeRule.onNodeWithTag("library_tab_text_$key", useUnmergedTree = true)
            tabNode.assertIsDisplayed()
            textNode.assertIsDisplayed()

            val tabBounds = tabNode.getUnclippedBoundsInRoot()
            val textBounds = textNode.getUnclippedBoundsInRoot()
            val actualTabWidth = tabBounds.right.value - tabBounds.left.value
            val tabCenterX = (tabBounds.left.value + tabBounds.right.value) / 2f
            val textCenterX = (textBounds.left.value + textBounds.right.value) / 2f

            assertEquals("[$screenWidth] Tab '$key' must occupy 1/4 width", expectedTabWidth, actualTabWidth, 2.0f)
            assertEquals("[$screenWidth] Tab '$key' must sit on single horizontal row", tabRowBounds.top.value, tabBounds.top.value, 2.0f)
            assertTrue("[$screenWidth] Tab '$key' must follow exact order ($orderedTabs)", tabBounds.left.value >= prevTabRight - 1.5f)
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
            val layoutResult = layoutResults.first()
            assertFalse("[$screenWidth] Tab '$key' text must not clip horizontally", layoutResult.didOverflowWidth)
            assertFalse("[$screenWidth] Tab '$key' text must not clip vertically", layoutResult.didOverflowHeight)

            val resolvedStyle = layoutResult.layoutInput.style
            val expectedWeight = if (index == 0) FontWeight.SemiBold else FontWeight.Medium
            assertEquals("[$screenWidth] Tab '$key' must use clean Medium/SemiBold weight", expectedWeight, resolvedStyle.fontWeight)
            if (fontScale == 1.0f && screenWidth >= 360.dp) {
                assertTrue(
                    "[$screenWidth] Tab '$key' fontSize (${resolvedStyle.fontSize.value}sp) should target 17-18sp on normal-width screens",
                    resolvedStyle.fontSize.value in 17.0f..18.0f
                )
            }

            if (index == 0) {
                tabNode.assertIsSelected()
                songsCenterX = tabCenterX
                songsTextBottom = textBounds.bottom.value
            }

            prevTabRight = tabBounds.right.value
            prevTextRight = textBounds.right.value
        }

        // Single shared animated indicator starts centered under Songs with consistent slim height
        val indicatorNode = composeRule.onNodeWithTag("library_tab_indicator")
        indicatorNode.assertIsDisplayed()
        val indicatorBounds = indicatorNode.getUnclippedBoundsInRoot()
        val indicatorWidth = indicatorBounds.right.value - indicatorBounds.left.value
        val indicatorHeight = indicatorBounds.bottom.value - indicatorBounds.top.value
        val indicatorCenterX = (indicatorBounds.left.value + indicatorBounds.right.value) / 2f
        assertEquals("[$screenWidth] Indicator height must be 2.dp", 2.0f, indicatorHeight, 0.75f)
        assertEquals("[$screenWidth] Indicator width must be 72% of tab width", expectedTabWidth * 0.72f, indicatorWidth, 2.0f)
        assertEquals("[$screenWidth] Indicator must be centered under Songs initially", songsCenterX, indicatorCenterX, 1.5f)
        assertTrue("[$screenWidth] Indicator must sit below tab text", indicatorBounds.top.value >= songsTextBottom - 0.5f)

        // 5. Filter chips and divider remain removed; Search & Sort sit in their relocated target zones (no duplicates)
        composeRule.onNodeWithTag("library_filter_row").assertDoesNotExist()
        composeRule.onNodeWithTag("library_filter_chips_region").assertDoesNotExist()
        composeRule.onNodeWithTag("library_filter_chips_group").assertDoesNotExist()
        composeRule.onNodeWithTag("library_filter_reserved_space").assertDoesNotExist()
        listOf("all", "favorites", "recently_added", "recently_played").forEach { key ->
            composeRule.onNodeWithTag("library_filter_$key").assertDoesNotExist()
            composeRule.onNodeWithTag("library_filter_text_$key", useUnmergedTree = true).assertDoesNotExist()
        }
        listOf("All", "Favorites", "Recently Added", "Recently Played").forEach { label ->
            composeRule.onNodeWithText(label).assertDoesNotExist()
        }

        assertEquals(
            "[$screenWidth fs=$fontScale] Songs sort bar must start directly below tab row (no divider)",
            tabRowBounds.bottom.value,
            songsSortBarBounds.top.value,
            1.5f
        )
        assertEquals(
            "[$screenWidth fs=$fontScale] Songs sort bar must preserve 68.dp height",
            68.0f,
            songsSortBarBounds.bottom.value - songsSortBarBounds.top.value,
            1.5f
        )

        // Verify Search & Sort exist once each and are NOT in the TopAppBar
        composeRule.onAllNodesWithContentDescription("Search").assertCountEquals(1)
        composeRule.onAllNodesWithContentDescription("Sort").assertCountEquals(1)
        val refreshBounds = composeRule.onNodeWithTag("library_refresh_button").assertIsDisplayed().getUnclippedBoundsInRoot()
        val settingsBounds = composeRule.onNodeWithTag("library_settings_button").assertIsDisplayed().getUnclippedBoundsInRoot()

        val searchBounds = composeRule.onNodeWithTag("library_search_button").getUnclippedBoundsInRoot()
        val sortBounds = composeRule.onNodeWithTag("library_sort_button").getUnclippedBoundsInRoot()
        val sortIconBounds = composeRule.onNodeWithTag("library_sort_icon", useUnmergedTree = true).getUnclippedBoundsInRoot()
        val firstSongOptionsBounds = composeRule.onAllNodesWithContentDescription("Song options")[0].getUnclippedBoundsInRoot()

        val refreshCenterX = (refreshBounds.left.value + refreshBounds.right.value) / 2f
        val settingsCenterX = (settingsBounds.left.value + settingsBounds.right.value) / 2f
        val refreshSettingsMidX = (refreshCenterX + settingsCenterX) / 2f
        val searchCenterX = (searchBounds.left.value + searchBounds.right.value) / 2f
        val sortCenterX = (sortBounds.left.value + sortBounds.right.value) / 2f
        val songOptionsCenterX = (firstSongOptionsBounds.left.value + firstSongOptionsBounds.right.value) / 2f

        // First green rectangle: Search sits below TopAppBar, above tabs, centered between Refresh and Settings
        assertTrue(
            "[$screenWidth] Search button must sit below TopAppBar (not in TopAppBar)",
            searchBounds.top.value >= topBarBounds.bottom.value - 1.0f
        )
        assertTrue(
            "[$screenWidth] Search button must sit inside top spacer above main tabs",
            searchBounds.bottom.value <= tabRowBounds.top.value + 1.0f
        )
        assertEquals(
            "[$screenWidth] Search button must be horizontally centered between Refresh and Settings icons",
            refreshSettingsMidX,
            searchCenterX,
            3.0f
        )

        // Second green rectangle (Songs only): larger Sort icon (28.dp) aligned directly above SongListItem MoreVert column
        assertTrue(
            "[$screenWidth] Sort button must sit below main tabs (not in TopAppBar)",
            sortBounds.top.value >= tabRowBounds.bottom.value - 1.0f
        )
        assertTrue(
            "[$screenWidth] Sort button must sit inside Songs sort bar above song list",
            sortBounds.bottom.value <= songsListBounds.top.value + 1.0f
        )
        assertEquals(
            "[$screenWidth] Sort button must align directly above SongListItem options icon",
            songOptionsCenterX,
            sortCenterX,
            2.5f
        )
        assertTrue(
            "[$screenWidth] Sort button must sit to the right of Search button",
            sortCenterX > searchCenterX
        )
        assertTrue(
            "[$screenWidth] Sort touch target must remain >= 48.dp",
            (sortBounds.right.value - sortBounds.left.value) >= 47.5f &&
                (sortBounds.bottom.value - sortBounds.top.value) >= 47.5f
        )
        assertEquals(
            "[$screenWidth] Sort icon visual width must be enlarged to 28.dp",
            28.0f,
            sortIconBounds.right.value - sortIconBounds.left.value,
            1.5f
        )
        assertEquals(
            "[$screenWidth] Sort icon visual height must be enlarged to 28.dp",
            28.0f,
            sortIconBounds.bottom.value - sortIconBounds.top.value,
            1.5f
        )

        // 6. Song list starts cleanly below Songs sort bar and never overflows the viewport height
        assertEquals(
            "[$screenWidth x $screenHeight] Song list must start directly below Songs sort bar",
            songsSortBarBounds.bottom.value,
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
    fun navigationLayout_fourTabs_narrowCompactHeight_320x568dp() {
        assertShiftedFourTabNavigationLayout(screenWidth = 320.dp, screenHeight = 568.dp)
    }

    @Test
    fun navigationLayout_fourTabs_standardPhone_360x740dp() {
        assertShiftedFourTabNavigationLayout(screenWidth = 360.dp, screenHeight = 740.dp)
    }

    @Test
    fun navigationLayout_fourTabs_tallPhone_412x915dp() {
        assertShiftedFourTabNavigationLayout(screenWidth = 412.dp, screenHeight = 915.dp)
    }

    @Test
    fun navigationLayout_fourTabs_shortLandscapeHeight_412x420dp_noOverflow() {
        assertShiftedFourTabNavigationLayout(screenWidth = 412.dp, screenHeight = 420.dp)
    }

    @Test
    fun navigationLayout_fourTabs_elevatedFontScale_360x740dp_noClipping() {
        assertShiftedFourTabNavigationLayout(screenWidth = 360.dp, screenHeight = 740.dp, fontScale = 1.25f)
    }

    @Test
    fun sharedIndicator_slidesSmoothly_andContentSlidesForwardAndReverseInCorrectDirection() {
        val songs = sampleSongs(3)
        val album = Album(name = "Gorgeous George", artist = "Edwyn Collins", songCount = 1, year = 1994, artworkPath = null)
        val folder = MusicFolder(path = "/storage/emulated/0/Music", name = "Music", songCount = 1, isHidden = false)
        val playlist = Playlist(id = 7L, name = "Roadtrip Mix", songCount = 1, createdAtMs = 1_700_000_000L)

        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            MinimalTheme {
                Box(
                    modifier = Modifier
                        .width(360.dp)
                        .height(740.dp)
                        .testTag("anim_viewport")
                ) {
                    LibraryHomeScreen(
                        songs = songs,
                        albums = listOf(album),
                        folders = listOf(folder),
                        playlists = listOf(playlist),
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

        composeRule.waitForIdle()
        val viewportLeft = composeRule.onNodeWithTag("anim_viewport").getUnclippedBoundsInRoot().left.value
        val initialIndicatorBounds = composeRule.onNodeWithTag("library_tab_indicator").getUnclippedBoundsInRoot()
        val expectedIndicatorWidth = initialIndicatorBounds.right.value - initialIndicatorBounds.left.value
        val expectedIndicatorHeight = initialIndicatorBounds.bottom.value - initialIndicatorBounds.top.value

        fun tabCenterX(key: String): Float {
            val b = composeRule.onNodeWithTag("library_tab_$key").getUnclippedBoundsInRoot()
            return (b.left.value + b.right.value) / 2f
        }

        fun indicatorCenterX(): Float {
            val b = composeRule.onNodeWithTag("library_tab_indicator").getUnclippedBoundsInRoot()
            return (b.left.value + b.right.value) / 2f
        }

        // Helper verifying forward slide (enter from right, exit to left) and smooth indicator slide
        fun verifyStepTransition(
            fromKey: String,
            toKey: String,
            movingForward: Boolean
        ) {
            val startCenterX = tabCenterX(fromKey)
            val targetCenterX = tabCenterX(toKey)

            composeRule.onNodeWithTag("library_tab_$toKey").performClick()
            composeRule.mainClock.advanceTimeBy(110L)
            composeRule.waitForIdle()

            // Shared indicator stays visible with consistent width & height and sits strictly between tabs mid-flight
            val midIndicator = composeRule.onNodeWithTag("library_tab_indicator").getUnclippedBoundsInRoot()
            val midCenterX = (midIndicator.left.value + midIndicator.right.value) / 2f
            assertEquals(
                "Indicator width must remain consistent during $fromKey -> $toKey",
                expectedIndicatorWidth,
                midIndicator.right.value - midIndicator.left.value,
                1.5f
            )
            assertEquals(
                "Indicator height must remain consistent during $fromKey -> $toKey",
                expectedIndicatorHeight,
                midIndicator.bottom.value - midIndicator.top.value,
                0.75f
            )
            if (movingForward) {
                assertTrue(
                    "Indicator must slide rightward mid-flight ($startCenterX < $midCenterX < $targetCenterX)",
                    midCenterX > startCenterX + 2f && midCenterX < targetCenterX - 2f
                )
            } else {
                assertTrue(
                    "Indicator must slide leftward mid-flight ($targetCenterX < $midCenterX < $startCenterX)",
                    midCenterX < startCenterX - 2f && midCenterX > targetCenterX + 2f
                )
            }

            // Content transition direction check mid-flight
            val exitingBounds = composeRule.onNodeWithTag("library_tab_content_$fromKey").getUnclippedBoundsInRoot()
            val enteringBounds = composeRule.onNodeWithTag("library_tab_content_$toKey").getUnclippedBoundsInRoot()
            if (movingForward) {
                assertTrue(
                    "Forward ($fromKey -> $toKey): exiting screen must slide LEFT (${exitingBounds.left.value} < $viewportLeft)",
                    exitingBounds.left.value < viewportLeft - 2f
                )
                assertTrue(
                    "Forward ($fromKey -> $toKey): entering screen must slide in from RIGHT (${enteringBounds.left.value} > $viewportLeft)",
                    enteringBounds.left.value > viewportLeft + 2f
                )
            } else {
                assertTrue(
                    "Reverse ($fromKey -> $toKey): exiting screen must slide RIGHT (${exitingBounds.left.value} > $viewportLeft)",
                    exitingBounds.left.value > viewportLeft + 2f
                )
                assertTrue(
                    "Reverse ($fromKey -> $toKey): entering screen must slide in from LEFT (${enteringBounds.left.value} < $viewportLeft)",
                    enteringBounds.left.value < viewportLeft - 2f
                )
            }

            // Let transition finish (~280ms total)
            composeRule.mainClock.advanceTimeBy(300L)
            composeRule.waitForIdle()

            assertEquals(
                "Indicator must settle centered under '$toKey'",
                targetCenterX,
                indicatorCenterX(),
                1.5f
            )
            composeRule.onNodeWithTag("library_tab_content_$fromKey").assertDoesNotExist()
            val settledBounds = composeRule.onNodeWithTag("library_tab_content_$toKey").getUnclippedBoundsInRoot()
            assertEquals("Settled '$toKey' screen must align at viewport left", viewportLeft, settledBounds.left.value, 1.5f)
        }

        // Forward: Songs (0) -> Playlists (1) -> Albums (2) -> Folders (3)
        verifyStepTransition("songs", "playlists", movingForward = true)
        verifyStepTransition("playlists", "albums", movingForward = true)
        verifyStepTransition("albums", "folders", movingForward = true)

        // Reverse: Folders (3) -> Albums (2) -> Playlists (1) -> Songs (0)
        verifyStepTransition("folders", "albums", movingForward = false)
        verifyStepTransition("albums", "playlists", movingForward = false)
        verifyStepTransition("playlists", "songs", movingForward = false)

        // Rapid tab switching stability check (interrupt in-flight animations multiple times)
        composeRule.onNodeWithTag("library_tab_playlists").performClick()
        composeRule.mainClock.advanceTimeBy(60L)
        composeRule.onNodeWithTag("library_tab_folders").performClick()
        composeRule.mainClock.advanceTimeBy(60L)
        composeRule.onNodeWithTag("library_tab_albums").performClick()
        composeRule.mainClock.advanceTimeBy(450L)
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("library_tab_albums").assertIsSelected()
        assertEquals("Indicator must settle under Albums after rapid switching", tabCenterX("albums"), indicatorCenterX(), 1.5f)
        composeRule.onNodeWithTag("library_tab_content_albums").assertIsDisplayed()
        composeRule.onNodeWithText("Gorgeous George").assertIsDisplayed()
    }

    @Test
    fun perTabControls_sortOnlyInSongs_relocatedButtonsAndAlbumsIntact() {
        val songs = sampleSongs(3)
        val album = Album(name = "Gorgeous George", artist = "Edwyn Collins", songCount = 3, year = 1994, artworkPath = null)
        val visibleFolder = MusicFolder(path = "/storage/emulated/0/Music", name = "Music 2", songCount = 437, isHidden = false)
        val hiddenFolder1 = MusicFolder(path = "/storage/emulated/0/Hidden1", name = "Hidden1", songCount = 2, isHidden = true)
        val hiddenFolder2 = MusicFolder(path = "/storage/emulated/0/Hidden2", name = "Hidden2", songCount = 5, isHidden = true)
        val playlist = Playlist(id = 7L, name = "Roadtrip Mix", songCount = 1, createdAtMs = 1_700_000_000L)

        var selectedFilter by mutableStateOf(LibraryFilter.ALL)
        var searchQuery by mutableStateOf("")
        var selectedSort by mutableStateOf(SortOrder.TITLE)
        var showHiddenFolders by mutableStateOf(false)
        var playedIndex = -1
        var createPlaylistClicks = 0
        var addFolderClicks = 0
        var openedAlbumName: String? = null
        var openedFolderName: String? = null

        composeRule.setContent {
            MinimalTheme {
                Box(modifier = Modifier.width(360.dp).height(740.dp)) {
                    LibraryHomeScreen(
                        songs = songs,
                        albums = listOf(album),
                        folders = listOf(visibleFolder, hiddenFolder1, hiddenFolder2),
                        playlists = listOf(playlist),
                        currentSongId = null,
                        searchQuery = searchQuery,
                        sortOrder = selectedSort,
                        sortDirection = SortDirection.ASC,
                        selectedFilter = selectedFilter,
                        isScanning = false,
                        showHiddenFolders = showHiddenFolders,
                        onSearchQueryChange = { searchQuery = it },
                        onSelectSort = { selectedSort = it },
                        onSelectFilter = { selectedFilter = it },
                        onRescan = {},
                        onAddCustomFolder = { addFolderClicks++ },
                        onToggleShowHiddenFolders = { showHiddenFolders = !showHiddenFolders },
                        onToggleFolderHidden = {},
                        onPlaySongs = { _, idx -> playedIndex = idx },
                        onOpenAlbum = { openedAlbumName = it.name },
                        onOpenFolder = { openedFolderName = it.name },
                        onOpenPlaylist = {},
                        onRequestCreatePlaylist = { createPlaylistClicks++ },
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

        // 1. Songs tab: Sort icon present and functional, playback callback preserved
        composeRule.onNodeWithTag("library_sort_button").assertIsDisplayed()
        composeRule.onNodeWithText("A Girl Like You").assertIsDisplayed().performClick()
        assertEquals(0, playedIndex)
        composeRule.onNodeWithTag("library_sort_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Artist").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        assertEquals("Sort dropdown selection must invoke onSelectSort", SortOrder.ARTIST, selectedSort)

        // 2. Playlists tab: Sort icon REMOVED, New Playlist button moved directly below tabs, no duplicate
        composeRule.onNodeWithTag("library_tab_playlists").performClick().assertIsSelected()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("library_sort_button").assertDoesNotExist()
        composeRule.onAllNodesWithContentDescription("Sort").assertCountEquals(0)
        composeRule.onAllNodesWithText("New Playlist").assertCountEquals(1)

        val newPlaylistBounds = composeRule.onNodeWithTag("library_new_playlist_button").assertIsDisplayed().getUnclippedBoundsInRoot()
        assertTrue(
            "New Playlist button must sit directly below main tabs (green target zone)",
            newPlaylistBounds.top.value >= tabRowBounds.bottom.value &&
                newPlaylistBounds.top.value <= tabRowBounds.bottom.value + 24.0f
        )
        composeRule.onNodeWithTag("library_new_playlist_button").performClick()
        assertEquals("New Playlist button must preserve click functionality", 1, createPlaylistClicks)
        composeRule.onNodeWithText("Roadtrip Mix").assertIsDisplayed()

        // 3. Albums tab: Sort icon REMOVED, Albums list starts cleanly right below tabs and click works
        composeRule.onNodeWithTag("library_tab_albums").performClick().assertIsSelected()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("library_sort_button").assertDoesNotExist()
        composeRule.onAllNodesWithContentDescription("Sort").assertCountEquals(0)

        val albumsListBounds = composeRule.onNodeWithTag("library_albums_list").assertIsDisplayed().getUnclippedBoundsInRoot()
        assertEquals(
            "Albums list must start directly below main navigation tabs without extra Sort spacer",
            tabRowBounds.bottom.value,
            albumsListBounds.top.value,
            2.0f
        )
        composeRule.onNodeWithText("Edwyn Collins • 3 songs").assertIsDisplayed()
        composeRule.onNodeWithText("Gorgeous George").assertIsDisplayed().performClick()
        assertEquals("Album click navigation must remain intact", "Gorgeous George", openedAlbumName)

        // 4. Folders tab: Sort icon REMOVED, Add Folder + dynamic Hidden (2) moved directly below tabs, no duplicates
        composeRule.onNodeWithTag("library_tab_folders").performClick().assertIsSelected()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("library_sort_button").assertDoesNotExist()
        composeRule.onAllNodesWithContentDescription("Sort").assertCountEquals(0)
        composeRule.onAllNodesWithText("Add Folder").assertCountEquals(1)
        composeRule.onAllNodesWithText("Hidden (2)").assertCountEquals(1)

        val addFolderBounds = composeRule.onNodeWithTag("library_add_folder_button").assertIsDisplayed().getUnclippedBoundsInRoot()
        val hiddenBtnBounds = composeRule.onNodeWithTag("library_hidden_folders_button").assertIsDisplayed().getUnclippedBoundsInRoot()
        assertTrue(
            "Add Folder button must sit directly below main tabs (green target zone)",
            addFolderBounds.top.value >= tabRowBounds.bottom.value &&
                addFolderBounds.top.value <= tabRowBounds.bottom.value + 24.0f
        )
        assertTrue(
            "Hidden button must sit beside Add Folder in the same row",
            hiddenBtnBounds.left.value >= addFolderBounds.right.value &&
                kotlin.math.abs(hiddenBtnBounds.top.value - addFolderBounds.top.value) <= 8.0f
        )

        composeRule.onNodeWithTag("library_add_folder_button").performClick()
        assertEquals("Add Folder button must preserve click functionality", 1, addFolderClicks)
        composeRule.onNodeWithTag("library_hidden_folders_button").performClick()
        composeRule.waitForIdle()
        assertTrue("Hidden folders toggle must remain functional", showHiddenFolders)
        composeRule.onNodeWithText("Hidden1 (Hidden)").assertIsDisplayed()
        composeRule.onNodeWithText("Music 2").assertIsDisplayed().performClick()
        assertEquals("Folder click navigation must remain intact", "Music 2", openedFolderName)

        // 5. Relocated Search icon opens search, switches back to Songs (restoring Sort), and closes cleanly
        composeRule.onNodeWithTag("library_search_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("library_tab_songs").assertIsSelected()
        composeRule.onNodeWithText("Search title, artist, album").assertIsDisplayed()
        composeRule.onNodeWithTag("library_sort_button").assertIsDisplayed()

        composeRule.onNodeWithTag("library_search_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Music Library").assertIsDisplayed()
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

        composeRule.onAllNodes(
            SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo),
            useUnmergedTree = true
        ).assertCountEquals(0)

        assertEquals("Spacer top must stay unchanged during scan", spacerIdle.top.value, spacerScanning.top.value, 0.5f)
        assertEquals("Spacer bottom must stay unchanged during scan", spacerIdle.bottom.value, spacerScanning.bottom.value, 0.5f)
        assertEquals("Navigation container top must stay unchanged during scan", navIdle.top.value, navScanning.top.value, 0.5f)
        assertTrue("Reserved spacer height must stay >= 16.dp", (spacerScanning.bottom.value - spacerScanning.top.value) >= 16f)
    }
}
