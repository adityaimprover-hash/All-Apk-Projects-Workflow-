package com.offline.musicplayer.ui

import android.os.Build
import android.view.View
import android.view.WindowManager
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.exclude
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.onConsumedWindowInsetsChanged
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.core.app.ActivityScenario
import com.offline.musicplayer.MainActivity
import com.offline.musicplayer.core.model.LibraryFilter
import com.offline.musicplayer.core.model.PlaybackState
import com.offline.musicplayer.core.model.Song
import com.offline.musicplayer.core.model.SortDirection
import com.offline.musicplayer.core.model.SortOrder
import com.offline.musicplayer.ui.components.MiniPlayerBar
import com.offline.musicplayer.ui.screens.CollectionDetailScreen
import com.offline.musicplayer.ui.screens.DecoderDiagnosticsScreen
import com.offline.musicplayer.ui.screens.LibraryHomeScreen
import com.offline.musicplayer.ui.screens.NowPlayingScreen
import com.offline.musicplayer.ui.screens.PermissionScreen
import com.offline.musicplayer.ui.screens.SettingsScreen
import com.offline.musicplayer.ui.theme.AppWindowInsets
import com.offline.musicplayer.ui.theme.MinimalTheme
import com.offline.musicplayer.ui.viewmodel.DecoderDiagnosticsUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import kotlin.math.roundToInt

/**
 * End-to-end WindowInsets and Edge-to-Edge layout verification across all application screens.
 *
 * Verifies real non-zero system bar inset injection, ModifierLocal inset consumption,
 * single-owner top header positioning, MiniPlayer visible vs hidden bottom navigation bar
 * behavior, and live MainActivity edge-to-edge configuration for Android 10, 15, and 16.
 */
class WindowInsetsLayoutTest {

    @get:Rule
    val composeRule = createComposeRule()

    private data class InsetProfile(
        val name: String,
        val statusBarTop: Dp,
        val navBarBottom: Dp,
        val displayCutoutTop: Dp
    )

    private data class InsetProbeMetrics(
        var hostView: View? = null,
        var density: Density? = null,
        var activeStatusBarTopDp: Dp = 0.dp,
        var activeNavBarBottomDp: Dp = 0.dp,
        var rootConsumedTopPx: Int = -1,
        var rootConsumedBottomPx: Int = -1,
        var childRemainingTopPx: Int = -1,
        var childRemainingBottomPx: Int = -1
    )

    private val android10ThreeButtonProfile = InsetProfile(
        name = "Android 10 (3-button nav)",
        statusBarTop = 28.dp,
        navBarBottom = 48.dp,
        displayCutoutTop = 0.dp
    )

    private val android15And16GestureCutoutProfile = InsetProfile(
        name = "Android 15/16 (gesture nav + cutout)",
        statusBarTop = 44.dp,
        navBarBottom = 24.dp,
        displayCutoutTop = 44.dp
    )

    private fun sampleSongs(count: Int = 25): List<Song> = (1..count).map { idx ->
        Song(
            id = idx.toLong(),
            contentUri = "content://media/external/audio/media/$idx",
            filePath = "/storage/emulated/0/Music/Track$idx.flac",
            folderPath = "/storage/emulated/0/Music",
            folderName = "Music",
            title = "Sample Track $idx",
            artist = "Sample Artist",
            album = "Sample Album",
            albumArtist = "Sample Artist",
            genre = "Instrumental",
            year = 2025,
            trackNumber = idx,
            discNumber = "1",
            composer = "",
            durationMs = 210_000L,
            bitrateKbps = 960,
            sampleRateHz = 48000,
            audioCodec = "FLAC",
            artworkPath = null,
            dateAddedSec = 1_700_000_000L,
            dateModifiedSec = 1_700_000_000L,
            fileSizeBytes = 25_000_000L,
            isFavorite = false,
            lastPlayedAtMs = 0L
        )
    }

    @Composable
    private fun CoordinatedRootHarness(
        playbackState: PlaybackState?,
        metrics: InsetProbeMetrics,
        content: @Composable () -> Unit
    ) {
        val view = LocalView.current
        val density = LocalDensity.current
        metrics.hostView = view
        metrics.density = density
        metrics.activeStatusBarTopDp = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
        metrics.activeNavBarBottomDp = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

        val screenInsets = AppWindowInsets.screenContent

        MinimalTheme {
            Scaffold(
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("root_scaffold"),
                contentWindowInsets = AppWindowInsets.rootScaffold,
                bottomBar = {
                    if (playbackState?.currentSong != null) {
                        MiniPlayerBar(
                            playbackState = playbackState,
                            onOpenNowPlaying = {},
                            onPlayPause = {},
                            onNext = {}
                        )
                    }
                }
            ) { innerPadding ->
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .consumeWindowInsets(innerPadding)
                        .onConsumedWindowInsetsChanged { consumed ->
                            metrics.rootConsumedTopPx = consumed.getTop(density)
                            metrics.rootConsumedBottomPx = consumed.getBottom(density)
                            val remaining = screenInsets.exclude(consumed)
                            metrics.childRemainingTopPx = remaining.getTop(density)
                            metrics.childRemainingBottomPx = remaining.getBottom(density)
                        }
                        .testTag("root_content_box")
                ) {
                    content()
                }
            }
        }
    }

    private fun dispatchSimulatedSystemInsets(
        metrics: InsetProbeMetrics,
        profile: InsetProfile
    ) {
        composeRule.waitForIdle()
        val hostView = requireNotNull(metrics.hostView) { "Host ComposeView not captured" }
        val density = requireNotNull(metrics.density) { "Density not captured" }

        val topPx = with(density) { profile.statusBarTop.toPx().roundToInt() }
        val bottomPx = with(density) { profile.navBarBottom.toPx().roundToInt() }
        val cutoutTopPx = with(density) { profile.displayCutoutTop.toPx().roundToInt() }

        val insets = WindowInsetsCompat.Builder()
            .setInsets(WindowInsetsCompat.Type.statusBars(), Insets.of(0, topPx, 0, 0))
            .setInsets(WindowInsetsCompat.Type.navigationBars(), Insets.of(0, 0, 0, bottomPx))
            .setInsets(WindowInsetsCompat.Type.displayCutout(), Insets.of(0, cutoutTopPx, 0, 0))
            .build()

        composeRule.runOnUiThread {
            ViewCompat.dispatchApplyWindowInsets(hostView, insets)
        }
        composeRule.waitForIdle()

        assertEquals(
            "Injected status bar inset mismatch (${profile.name})",
            profile.statusBarTop.value,
            metrics.activeStatusBarTopDp.value,
            1.5f
        )
        assertEquals(
            "Injected navigation bar inset mismatch (${profile.name})",
            profile.navBarBottom.value,
            metrics.activeNavBarBottomDp.value,
            1.5f
        )
    }

    private fun assertSingleTopAppBarInsets(
        topBarTag: String,
        titleText: String,
        expectedTopInset: Dp,
        metrics: InsetProbeMetrics
    ) {
        val density = requireNotNull(metrics.density)
        val expectedTopPx = with(density) { expectedTopInset.toPx().roundToInt() }

        // Root Scaffold must NOT consume top status bar inset; child header owns it exclusively
        assertEquals("Root Scaffold must consume 0px at top", 0, metrics.rootConsumedTopPx)
        assertEquals(
            "Child screen must receive exact 1x status bar inset",
            expectedTopPx.toFloat(),
            metrics.childRemainingTopPx.toFloat(),
            2f
        )

        val topBarBounds = composeRule.onNodeWithTag(topBarTag).getUnclippedBoundsInRoot()
        val titleBounds = composeRule.onNodeWithText(titleText).getUnclippedBoundsInRoot()

        // Header starts at y = 0.dp (no blank space above TopAppBar)
        assertEquals("TopAppBar must start at 0.dp", 0f, topBarBounds.top.value, 1.5f)
        // Material 3 TopAppBar standard height is 64.dp -> total height must be statusBar + 64.dp (1x inset, never 0x or 2x)
        val expectedHeaderHeight = expectedTopInset.value + 64f
        assertEquals(
            "TopAppBar height must equal statusBar + 64.dp (single top inset)",
            expectedHeaderHeight,
            (topBarBounds.bottom - topBarBounds.top).value,
            3.0f
        )
        // Title text sits strictly below status bar (no overlap) and inside single TopAppBar band (no double offset)
        assertTrue(
            "Title '$titleText' top (${titleBounds.top}) overlaps status bar ($expectedTopInset)",
            titleBounds.top.value >= expectedTopInset.value - 1.0f
        )
        assertTrue(
            "Title '$titleText' top (${titleBounds.top}) has excessive duplicate top spacing",
            titleBounds.top.value < expectedTopInset.value + 40f
        )
    }

    @Test
    fun libraryHome_withMiniPlayerVisible_consumesNavInsetOnceAndPositionsHeaderAndTabs() {
        val songs = sampleSongs(25)
        val playback = PlaybackState(currentSong = songs.first(), queue = songs, currentIndex = 0, isPlaying = true)
        val metrics = InsetProbeMetrics()

        composeRule.setContent {
            CoordinatedRootHarness(playbackState = playback, metrics = metrics) {
                LibraryHomeScreen(
                    songs = songs,
                    albums = emptyList(),
                    artists = emptyList(),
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

        // Verify under Android 10 3-button nav AND Android 15/16 gesture + cutout profiles
        for (profile in listOf(android10ThreeButtonProfile, android15And16GestureCutoutProfile)) {
            dispatchSimulatedSystemInsets(metrics, profile)

            val expectedTop = maxOf(profile.statusBarTop, profile.displayCutoutTop)
            assertSingleTopAppBarInsets("library_top_bar", "Music Library", expectedTop, metrics)

            val topBarBounds = composeRule.onNodeWithTag("library_top_bar").getUnclippedBoundsInRoot()
            val topSpacerBounds = composeRule.onNodeWithTag("library_navigation_top_spacer").getUnclippedBoundsInRoot()
            val tabRowBounds = composeRule.onNodeWithTag("library_tab_row").getUnclippedBoundsInRoot()
            assertEquals(
                "Reserved top spacer must start directly beneath TopAppBar (${profile.name})",
                topBarBounds.bottom.value,
                topSpacerBounds.top.value,
                2.0f
            )
            assertEquals(
                "Library tabs must sit directly beneath reserved top spacer (${profile.name})",
                topSpacerBounds.bottom.value,
                tabRowBounds.top.value,
                2.0f
            )
            assertTrue(
                "Library tabs must be intentionally shifted below TopAppBar (${profile.name})",
                tabRowBounds.top.value >= topBarBounds.bottom.value + 16.0f
            )

            // Bottom inset consumption: MiniPlayerBar consumes navigation bar inset; child screen receives 0px bottom inset
            assertEquals(
                "Child screen remaining bottom inset must be 0px when MiniPlayer is visible (${profile.name})",
                0,
                metrics.childRemainingBottomPx
            )

            val rootBounds = composeRule.onNodeWithTag("root_scaffold").getUnclippedBoundsInRoot()
            val contentBoxBounds = composeRule.onNodeWithTag("root_content_box").getUnclippedBoundsInRoot()
            val miniBarBounds = composeRule.onNodeWithTag("mini_player_bar").getUnclippedBoundsInRoot()
            val miniContentBounds = composeRule.onNodeWithTag("mini_player_content").getUnclippedBoundsInRoot()

            // MiniPlayer Surface extends to bottom edge; interactive content Row sits strictly above navBar
            assertEquals("MiniPlayer surface must reach screen bottom", rootBounds.bottom.value, miniBarBounds.bottom.value, 1.5f)
            assertEquals(
                "MiniPlayer interactive row must sit exactly above navigation bar (${profile.name})",
                rootBounds.bottom.value - profile.navBarBottom.value,
                miniContentBounds.bottom.value,
                2.0f
            )
            // Library list container meets MiniPlayer top flush with 0.dp blank gap
            assertEquals(
                "Content box must sit flush above MiniPlayer (${profile.name})",
                miniBarBounds.top.value,
                contentBoxBounds.bottom.value,
                2.0f
            )

            // Scroll to final song and confirm NO duplicate bottom inset gap above MiniPlayer
            composeRule.onNodeWithTag("library_songs_list").performScrollToIndex(songs.lastIndex)
            composeRule.waitForIdle()
            val lastSongBounds = composeRule.onNodeWithText("Sample Track ${songs.size}").getUnclippedBoundsInRoot()
            assertTrue(
                "Last song must stay above MiniPlayer top (${profile.name})",
                lastSongBounds.bottom.value <= miniBarBounds.top.value + 1.5f
            )
            assertTrue(
                "Last song must not have redundant navBar gap above MiniPlayer (${profile.name})",
                (miniBarBounds.top.value - lastSongBounds.bottom.value) < 24f
            )
        }
    }

    @Test
    fun libraryHome_withMiniPlayerHidden_appliesBottomNavInsetOnceToList() {
        val songs = sampleSongs(25)
        val metrics = InsetProbeMetrics()

        composeRule.setContent {
            CoordinatedRootHarness(playbackState = null, metrics = metrics) {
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

        for (profile in listOf(android10ThreeButtonProfile, android15And16GestureCutoutProfile)) {
            dispatchSimulatedSystemInsets(metrics, profile)

            val density = requireNotNull(metrics.density)
            val expectedBottomPx = with(density) { profile.navBarBottom.toPx().roundToInt() }

            // Root Scaffold consumes 0px when MiniPlayer is hidden; child receives full 1x navBar inset
            assertEquals("Root must consume 0px bottom when MiniPlayer hidden", 0, metrics.rootConsumedBottomPx)
            assertEquals(
                "Child screen must receive exact 1x navBar inset when MiniPlayer hidden (${profile.name})",
                expectedBottomPx.toFloat(),
                metrics.childRemainingBottomPx.toFloat(),
                2f
            )

            composeRule.onNodeWithTag("library_songs_list").performScrollToIndex(songs.lastIndex)
            composeRule.waitForIdle()

            val rootBounds = composeRule.onNodeWithTag("root_scaffold").getUnclippedBoundsInRoot()
            val lastSongBounds = composeRule.onNodeWithText("Sample Track ${songs.size}").getUnclippedBoundsInRoot()

            // Last song must clear navigation bar (no overlap) and NOT be pushed up by 2x navBar
            assertTrue(
                "Last song overlaps navigation bar when MiniPlayer hidden (${profile.name})",
                lastSongBounds.bottom.value <= rootBounds.bottom.value - profile.navBarBottom.value + 2.0f
            )
            assertTrue(
                "Last song has duplicate bottom navigation inset (${profile.name})",
                lastSongBounds.bottom.value >= rootBounds.bottom.value - (profile.navBarBottom.value * 1.5f) - 24f
            )
        }
    }

    @Test
    fun settingsScreen_verifiesHeaderAndMiniPlayerVisibleVsHiddenBottomInsets() {
        val songs = sampleSongs(1)
        var currentPlayback by mutableStateOf<PlaybackState?>(
            PlaybackState(currentSong = songs.first(), queue = songs, currentIndex = 0, isPlaying = false)
        )
        val metrics = InsetProbeMetrics()

        composeRule.setContent {
            CoordinatedRootHarness(playbackState = currentPlayback, metrics = metrics) {
                SettingsScreen(
                    isScanning = false,
                    onBack = {},
                    onRescanLibrary = {},
                    onAddCustomFolder = {},
                    onOpenDecoderDiagnostics = {}
                )
            }
        }

        // State 1: MiniPlayer visible -> bottom nav inset consumed by MiniPlayer, child receives 0px
        dispatchSimulatedSystemInsets(metrics, android15And16GestureCutoutProfile)
        assertSingleTopAppBarInsets(
            topBarTag = "settings_top_bar",
            titleText = "Settings",
            expectedTopInset = android15And16GestureCutoutProfile.statusBarTop,
            metrics = metrics
        )
        assertEquals("Settings child bottom inset must be 0px when MiniPlayer visible", 0, metrics.childRemainingBottomPx)
        composeRule.onNodeWithTag("mini_player_bar").assertIsDisplayed()
        composeRule.onNodeWithText("Decoder Diagnostics").assertIsDisplayed()

        // State 2: MiniPlayer hidden -> root consumes 0px bottom, Settings receives full 1x navBar inset
        composeRule.runOnUiThread { currentPlayback = null }
        composeRule.waitForIdle()
        val density = requireNotNull(metrics.density)
        val expectedBottomPx = with(density) { android15And16GestureCutoutProfile.navBarBottom.toPx().roundToInt() }
        assertEquals("Root must consume 0px bottom when MiniPlayer hidden on Settings", 0, metrics.rootConsumedBottomPx)
        assertEquals(
            "Settings must receive 1x navBar inset when MiniPlayer hidden",
            expectedBottomPx.toFloat(),
            metrics.childRemainingBottomPx.toFloat(),
            2f
        )
    }

    @Test
    fun collectionDetailScreen_verifiesHeaderAndNavInsetForAlbumArtistFolderPlaylist() {
        val songs = sampleSongs(20)
        val metrics = InsetProbeMetrics()

        composeRule.setContent {
            CoordinatedRootHarness(playbackState = null, metrics = metrics) {
                CollectionDetailScreen(
                    title = "Sample Album",
                    subtitle = null,
                    songs = songs,
                    currentSongId = null,
                    onBack = {},
                    onPlaySongs = { _, _ -> },
                    onToggleFavorite = {},
                    onAddToPlaylist = {},
                    onShowInfo = {},
                    onShare = {},
                    onDelete = {}
                )
            }
        }

        dispatchSimulatedSystemInsets(metrics, android10ThreeButtonProfile)
        assertSingleTopAppBarInsets(
            topBarTag = "collection_top_bar",
            titleText = "Sample Album",
            expectedTopInset = android10ThreeButtonProfile.statusBarTop,
            metrics = metrics
        )

        composeRule.onNodeWithTag("collection_songs_list").performScrollToIndex(songs.lastIndex)
        composeRule.waitForIdle()
        val rootBounds = composeRule.onNodeWithTag("root_scaffold").getUnclippedBoundsInRoot()
        val lastSongBounds = composeRule.onNodeWithText("Sample Track ${songs.size}").getUnclippedBoundsInRoot()
        assertTrue(
            "Collection detail last item must stay above navigation bar",
            lastSongBounds.bottom.value <= rootBounds.bottom.value - android10ThreeButtonProfile.navBarBottom.value + 2.0f
        )
    }

    @Test
    fun nowPlayingScreen_appliesSingleStatusBarAndSingleBottomNavInset() {
        val songs = sampleSongs(1)
        val playback = PlaybackState(
            currentSong = songs.first(),
            queue = songs,
            currentIndex = 0,
            isPlaying = true,
            positionMs = 30_000L,
            durationMs = 210_000L
        )
        val metrics = InsetProbeMetrics()

        composeRule.setContent {
            // MiniPlayer is always hidden on NowPlayingScreen
            CoordinatedRootHarness(playbackState = null, metrics = metrics) {
                NowPlayingScreen(
                    playbackState = playback,
                    onBack = {},
                    onPlayPause = {},
                    onNext = {},
                    onPrevious = {},
                    onSeek = {},
                    onToggleShuffle = {},
                    onCycleRepeat = {},
                    onToggleFavorite = {},
                    onShowSongInfo = {}
                )
            }
        }

        for (profile in listOf(android10ThreeButtonProfile, android15And16GestureCutoutProfile)) {
            dispatchSimulatedSystemInsets(metrics, profile)

            val expectedTop = maxOf(profile.statusBarTop, profile.displayCutoutTop)
            val topBarBounds = composeRule.onNodeWithTag("now_playing_top_bar").getUnclippedBoundsInRoot()
            val titleBounds = composeRule.onNodeWithTag("now_playing_title").getUnclippedBoundsInRoot()
            val rootBounds = composeRule.onNodeWithTag("root_scaffold").getUnclippedBoundsInRoot()
            val artworkBounds = composeRule.onNodeWithTag("now_playing_artwork").getUnclippedBoundsInRoot()
            val songInfoBounds = composeRule.onNodeWithTag("now_playing_song_info").getUnclippedBoundsInRoot()
            val progressBounds = composeRule.onNodeWithTag("now_playing_progress").getUnclippedBoundsInRoot()
            val controlsBounds = composeRule.onNodeWithTag("now_playing_controls").getUnclippedBoundsInRoot()
            val playPauseBounds = composeRule.onNodeWithTag("now_playing_play_pause").getUnclippedBoundsInRoot()

            val screenCenterX = (rootBounds.left.value + rootBounds.right.value) / 2f

            assertEquals("NowPlaying top bar must start at 0.dp", 0f, topBarBounds.top.value, 1.5f)
            // IconButton (48.dp) + vertical padding (4.dp * 2) = 56.dp + 1x statusBarTop
            assertEquals(
                "NowPlaying top bar must apply status bar inset exactly once (${profile.name})",
                expectedTop.value + 56f,
                (topBarBounds.bottom - topBarBounds.top).value,
                4.0f
            )
            assertTrue(
                "NowPlaying title overlaps status bar (${profile.name})",
                titleBounds.top.value >= expectedTop.value - 1.0f
            )
            // Title center must be exact 50% of screen width regardless of asymmetric left/right icons
            val titleCenterX = (titleBounds.left.value + titleBounds.right.value) / 2f
            assertEquals(
                "NowPlaying title must be horizontally centered at 50% screen width (${profile.name})",
                screenCenterX,
                titleCenterX,
                2.0f
            )

            // Artwork container & content boundaries must match 1:1 on all 4 sides with symmetric horizontal margins
            val artworkContentBounds = composeRule.onNodeWithTag("now_playing_artwork_content").getUnclippedBoundsInRoot()
            assertEquals("Artwork left edge must equal container left", artworkBounds.left.value, artworkContentBounds.left.value, 0.5f)
            assertEquals("Artwork right edge must equal container right", artworkBounds.right.value, artworkContentBounds.right.value, 0.5f)
            assertEquals("Artwork top edge must equal container top", artworkBounds.top.value, artworkContentBounds.top.value, 0.5f)
            assertEquals("Artwork bottom edge must equal container bottom", artworkBounds.bottom.value, artworkContentBounds.bottom.value, 0.5f)

            val leftMargin = artworkBounds.left.value - rootBounds.left.value
            val rightMargin = rootBounds.right.value - artworkBounds.right.value
            assertEquals("Left and right artwork margins must be equal (no extra right space)", leftMargin, rightMargin, 1.5f)

            val artworkWidth = artworkBounds.right.value - artworkBounds.left.value
            val artworkHeight = artworkBounds.bottom.value - artworkBounds.top.value
            val artworkCenterX = (artworkBounds.left.value + artworkBounds.right.value) / 2f
            assertEquals("Artwork must maintain 1:1 square aspect ratio", artworkWidth, artworkHeight, 1.5f)
            assertEquals("Artwork must be centered at 50% screen width", screenCenterX, artworkCenterX, 2.0f)
            assertTrue("Artwork overlaps header", artworkBounds.top.value >= topBarBounds.bottom.value)
            assertTrue("Song info overlaps artwork", songInfoBounds.top.value >= artworkBounds.bottom.value)
            assertTrue("Progress bar overlaps song info", progressBounds.top.value >= songInfoBounds.bottom.value)
            assertTrue("Controls overlap progress bar", controlsBounds.top.value >= progressBounds.bottom.value)

            // Play/Pause button must be horizontally centered at 50% screen width
            val playCenterX = (playPauseBounds.left.value + playPauseBounds.right.value) / 2f
            assertEquals("Play/Pause button must be horizontally centered", screenCenterX, playCenterX, 2.0f)

            // Playback controls must clear navigation bar without duplicate bottom spacing
            assertTrue(
                "NowPlaying controls overlap navigation bar (${profile.name})",
                controlsBounds.bottom.value <= rootBounds.bottom.value - profile.navBarBottom.value + 1.5f
            )
            val bottomClearance = rootBounds.bottom.value - controlsBounds.bottom.value
            assertTrue(
                "NowPlaying controls have excessive duplicate bottom inset (${bottomClearance}dp for ${profile.name})",
                bottomClearance < profile.navBarBottom.value + 44f
            )
        }
    }

    @Test
    fun decoderDiagnosticsScreen_verifiesSingleTopAndBottomInsets() {
        val metrics = InsetProbeMetrics()

        composeRule.setContent {
            // MiniPlayer is hidden on DecoderDiagnosticsScreen
            CoordinatedRootHarness(playbackState = null, metrics = metrics) {
                DecoderDiagnosticsScreen(
                    state = DecoderDiagnosticsUiState(),
                    onBack = {},
                    onRefresh = {},
                    onClearResults = {},
                    onRunAllTests = {},
                    onRunSingleTest = {},
                    onRunSingleTestWithUri = { _, _ -> }
                )
            }
        }

        dispatchSimulatedSystemInsets(metrics, android15And16GestureCutoutProfile)
        assertSingleTopAppBarInsets(
            topBarTag = "diagnostics_top_bar",
            titleText = "Decoder Diagnostics",
            expectedTopInset = android15And16GestureCutoutProfile.statusBarTop,
            metrics = metrics
        )

        val density = requireNotNull(metrics.density)
        val expectedBottomPx = with(density) { android15And16GestureCutoutProfile.navBarBottom.toPx().roundToInt() }
        assertEquals(
            "Decoder Diagnostics must receive exact 1x navigation bar inset",
            expectedBottomPx.toFloat(),
            metrics.childRemainingBottomPx.toFloat(),
            2f
        )
    }

    @Test
    fun permissionScreen_keepsContentWithinSafeSystemBarBounds() {
        val metrics = InsetProbeMetrics()

        composeRule.setContent {
            val view = LocalView.current
            val density = LocalDensity.current
            metrics.hostView = view
            metrics.density = density
            metrics.activeStatusBarTopDp = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
            metrics.activeNavBarBottomDp = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

            MinimalTheme {
                Box(modifier = Modifier.fillMaxSize().testTag("permission_root")) {
                    PermissionScreen(onRequestPermission = {})
                }
            }
        }

        dispatchSimulatedSystemInsets(metrics, android10ThreeButtonProfile)

        val rootBounds = composeRule.onNodeWithTag("permission_root").getUnclippedBoundsInRoot()
        val titleBounds = composeRule.onNodeWithText("Audio Access Required").getUnclippedBoundsInRoot()
        val buttonBounds = composeRule.onNodeWithText("Grant Permission").getUnclippedBoundsInRoot()

        assertTrue(
            "Permission title must stay below status bar",
            titleBounds.top.value >= android10ThreeButtonProfile.statusBarTop.value
        )
        assertTrue(
            "Permission button must stay above navigation bar",
            buttonBounds.bottom.value <= rootBounds.bottom.value - android10ThreeButtonProfile.navBarBottom.value
        )
    }

    @Test
    fun mainActivity_configuresEdgeToEdgeCleanlyAcrossAndroid10To16() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val window = activity.window
                val decorView = window.decorView

                // Edge-to-edge display cutout configuration check (Android 10 API 29 vs Android 11-16 API 30-36)
                val cutoutMode = window.attributes.layoutInDisplayCutoutMode
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    assertEquals(
                        "Android 11-16 edge-to-edge must use LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS",
                        WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS,
                        cutoutMode
                    )
                } else {
                    assertTrue(
                        "Android 10 edge-to-edge must enable SHORT_EDGES or ALWAYS cutout mode",
                        cutoutMode == WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES ||
                            cutoutMode == WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                    )
                }

                // DecorView must not reserve legacy fitsSystemWindows padding
                assertTrue(
                    "DecorView must be configured for edge-to-edge inset dispatch",
                    !decorView.fitsSystemWindows
                )

                val rootInsets = ViewCompat.getRootWindowInsets(decorView)
                assertNotNull("Root WindowInsets must be available on MainActivity", rootInsets)
            }
        }
    }
}
