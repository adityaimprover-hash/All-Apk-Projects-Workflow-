package com.offline.musicplayer.ui

import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.offline.musicplayer.core.model.Album
import com.offline.musicplayer.core.model.CustomScanFolder
import com.offline.musicplayer.core.model.LibraryFilter
import com.offline.musicplayer.core.model.MusicFolder
import com.offline.musicplayer.core.model.PlaybackState
import com.offline.musicplayer.core.model.Playlist
import com.offline.musicplayer.core.model.RepeatMode
import com.offline.musicplayer.core.model.Song
import com.offline.musicplayer.core.model.SortDirection
import com.offline.musicplayer.core.model.SortOrder
import com.offline.musicplayer.ui.components.DeletePlaylistsConfirmationDialog
import com.offline.musicplayer.ui.components.PlaybackQueueSheet
import com.offline.musicplayer.ui.components.RenamePlaylistDialog
import com.offline.musicplayer.ui.screens.CollectionDetailScreen
import com.offline.musicplayer.ui.screens.LibraryHomeScreen
import com.offline.musicplayer.ui.screens.NowPlayingScreen
import com.offline.musicplayer.ui.screens.SettingsScreen
import com.offline.musicplayer.ui.theme.AppSettings
import com.offline.musicplayer.ui.theme.AppSettingsStore
import com.offline.musicplayer.ui.theme.AppThemeMode
import com.offline.musicplayer.ui.theme.MinimalTheme
import com.offline.musicplayer.ui.theme.PlayerTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class V27AuditInteractionsTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun sampleSongs(): List<Song> = listOf(
        Song(
            id = 1L,
            contentUri = "content://media/external/audio/media/1",
            filePath = "/storage/emulated/0/Music/Track1.flac",
            folderPath = "/storage/emulated/0/Music",
            folderName = "Music",
            title = "First Song",
            artist = "Artist A",
            album = "Album Alpha",
            albumArtist = "Artist A",
            genre = "Rock",
            year = 2022,
            trackNumber = 1,
            discNumber = "1",
            composer = "",
            durationMs = 200_000L,
            bitrateKbps = 960,
            sampleRateHz = 48000,
            audioCodec = "FLAC",
            artworkPath = null,
            dateAddedSec = 100L,
            dateModifiedSec = 100L,
            fileSizeBytes = 10_000_000L,
            isFavorite = true,
            lastPlayedAtMs = 0L
        ),
        Song(
            id = 2L,
            contentUri = "content://media/external/audio/media/2",
            filePath = "/storage/emulated/0/Music/Track2.flac",
            folderPath = "/storage/emulated/0/Music",
            folderName = "Music",
            title = "Second Song",
            artist = "Artist B",
            album = "Album Beta",
            albumArtist = "Artist B",
            genre = "Jazz",
            year = 2023,
            trackNumber = 2,
            discNumber = "1",
            composer = "",
            durationMs = 180_000L,
            bitrateKbps = 960,
            sampleRateHz = 48000,
            audioCodec = "FLAC",
            artworkPath = null,
            dateAddedSec = 200L,
            dateModifiedSec = 200L,
            fileSizeBytes = 12_000_000L,
            isFavorite = false,
            lastPlayedAtMs = 0L
        )
    )

    @Test
    fun appSettingsStore_persistsAllPreferencesAcrossRestart() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.getSharedPreferences(AppSettingsStore.PREFS_NAME, Context.MODE_PRIVATE)
            .edit().clear().commit()

        val store1 = AppSettingsStore(context)
        assertEquals(AppThemeMode.SYSTEM, store1.settings.value.themeMode)
        assertTrue(store1.settings.value.autoScanOnLaunch)
        assertTrue(store1.settings.value.restorePlaybackOnLaunch)
        assertEquals(3, store1.settings.value.restartTrackThresholdSec)

        store1.setThemeMode(AppThemeMode.DARK)
        store1.setAutoScanOnLaunch(false)
        store1.setRestorePlaybackOnLaunch(false)
        store1.setRestartTrackThresholdSec(5)

        // Simulate app restart with a fresh AppSettingsStore instance
        val store2 = AppSettingsStore(context)
        assertEquals(AppThemeMode.DARK, store2.settings.value.themeMode)
        assertFalse(store2.settings.value.autoScanOnLaunch)
        assertFalse(store2.settings.value.restorePlaybackOnLaunch)
        assertEquals(5, store2.settings.value.restartTrackThresholdSec)
    }

    @Test
    fun settingsScreen_wiresEverySettingAndDisplaysV27AboutInfo() {
        var settingsState by mutableStateOf(AppSettings())
        var customFoldersState by mutableStateOf(
            listOf(CustomScanFolder("content://tree/audio", "HiResAudio", 1_700_000_000L))
        )
        var themePickerOpened = false
        var artworkCacheCleared = false
        var diagnosticsOpened = false
        var rescanClicked = false

        composeRule.setContent {
            MinimalTheme(themeMode = settingsState.themeMode) {
                Box(modifier = Modifier.width(360.dp).height(760.dp)) {
                    SettingsScreen(
                        isScanning = false,
                        onBack = {},
                        onRescanLibrary = { rescanClicked = true },
                        onAddCustomFolder = {},
                        onOpenDecoderDiagnostics = { diagnosticsOpened = true },
                        appSettings = settingsState,
                        selectedPlayerTheme = PlayerTheme.IMMERSIVE_ARTWORK,
                        customFolders = customFoldersState,
                        onSelectAppThemeMode = { settingsState = settingsState.copy(themeMode = it) },
                        onOpenPlayerThemePicker = { themePickerOpened = true },
                        onSetAutoScanOnLaunch = { settingsState = settingsState.copy(autoScanOnLaunch = it) },
                        onSetRestorePlaybackOnLaunch = { settingsState = settingsState.copy(restorePlaybackOnLaunch = it) },
                        onSetRestartTrackThresholdSec = { settingsState = settingsState.copy(restartTrackThresholdSec = it) },
                        onRemoveCustomFolder = { uri -> customFoldersState = customFoldersState.filterNot { it.treeUri == uri } },
                        onClearArtworkCache = { artworkCacheCleared = true }
                    )
                }
            }
        }

        // Cycle App Theme: SYSTEM -> DARK
        composeRule.onNodeWithTag("settings_app_theme_row").performScrollTo().performClick()
        assertEquals(AppThemeMode.DARK, settingsState.themeMode)

        // Open Player Theme Picker shortcut
        composeRule.onNodeWithTag("settings_player_theme_row").performScrollTo().performClick()
        assertTrue(themePickerOpened)

        // Toggle Restore Last Playback & cycle Previous Button threshold (3 -> 5)
        composeRule.onNodeWithTag("settings_restore_playback_row").performScrollTo().performClick()
        assertFalse(settingsState.restorePlaybackOnLaunch)
        composeRule.onNodeWithTag("settings_restart_threshold_row").performScrollTo().performClick()
        assertEquals(5, settingsState.restartTrackThresholdSec)

        // Toggle Auto-Scan on Launch
        composeRule.onNodeWithTag("settings_auto_scan_row").performScrollTo().performClick()
        assertFalse(settingsState.autoScanOnLaunch)

        // Rescan & Remove Custom Folder & Clear Artwork Cache
        composeRule.onNodeWithTag("settings_rescan_row").performScrollTo().performClick()
        assertTrue(rescanClicked)
        composeRule.onNodeWithTag("settings_remove_custom_folder_HiResAudio").performScrollTo().performClick()
        assertTrue(customFoldersState.isEmpty())
        composeRule.onNodeWithTag("settings_clear_artwork_cache_row").performScrollTo().performClick()
        assertTrue(artworkCacheCleared)

        // Decoder Diagnostics & V27 About info
        composeRule.onNodeWithTag("settings_diagnostics_row").performScrollTo().performClick()
        assertTrue(diagnosticsOpened)
        composeRule.onNodeWithTag("settings_about_row").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Version V28 (Build 28) • Independent FFmpeg 7.1 + TagLib 2.x + Media3").assertIsDisplayed()
    }

    @Test
    fun collectionDetailScreen_supportsMultiSelectReorderAndRename() {
        var songsState by mutableStateOf(sampleSongs())
        var playlistTitle by mutableStateOf("Road Trip")
        var showRenameDialog by mutableStateOf(false)
        var bulkRemovedIds: List<Long> = emptyList()
        var queuedSongIds: List<Long> = emptyList()

        composeRule.setContent {
            MinimalTheme {
                Box(modifier = Modifier.width(360.dp).height(740.dp)) {
                    CollectionDetailScreen(
                        title = playlistTitle,
                        subtitle = "Empty",
                        songs = songsState,
                        currentSongId = songsState.first().id,
                        onBack = {},
                        onPlaySongs = { _, _ -> },
                        onToggleFavorite = {},
                        onAddToPlaylist = {},
                        onShowInfo = {},
                        onShare = {},
                        onDelete = {},
                        onAddToQueue = { queued -> queuedSongIds = queued.map { it.id } },
                        onRemoveSongsFromPlaylist = { removed -> bulkRemovedIds = removed.map { it.id } },
                        onRenameCollection = { showRenameDialog = true },
                        onReorderSongs = { orderedIds ->
                            val byId = songsState.associateBy { it.id }
                            songsState = orderedIds.mapNotNull { byId[it] }
                        }
                    )

                    if (showRenameDialog) {
                        RenamePlaylistDialog(
                            initialName = playlistTitle,
                            onConfirm = { newName ->
                                playlistTitle = newName
                                showRenameDialog = false
                            },
                            onDismiss = { showRenameDialog = false }
                        )
                    }
                }
            }
        }

        // 1. Rename playlist via top bar action
        composeRule.onNodeWithTag("collection_rename_button").performClick()
        composeRule.onNodeWithTag("rename_playlist_dialog").assertIsDisplayed()
        composeRule.onNodeWithTag("rename_playlist_input").performTextClearance()
        composeRule.onNodeWithTag("rename_playlist_input").performTextInput("Evening Chill")
        composeRule.onNodeWithTag("rename_playlist_confirm").performClick()
        composeRule.waitForIdle()
        assertEquals("Evening Chill", playlistTitle)

        // 2. Reorder tracks: move track #2 up to index 0
        composeRule.onNodeWithTag("collection_reorder_button").performClick()
        composeRule.onNodeWithTag("song_reorder_up_2").performClick()
        composeRule.onNodeWithTag("collection_reorder_done").performClick()
        composeRule.waitForIdle()
        assertEquals(listOf(2L, 1L), songsState.map { it.id })

        // 3. Long-press multi-select + Select All + Add to Queue + Remove from Playlist
        composeRule.onNodeWithTag("song_item_2").performTouchInput { longClick() }
        composeRule.onNodeWithTag("collection_selection_count").assertIsDisplayed()
        composeRule.onNodeWithTag("collection_selection_select_all").performClick()
        composeRule.onNodeWithText("2 selected").assertIsDisplayed()
        composeRule.onNodeWithTag("collection_selection_queue_button").performClick()
        assertEquals(listOf(2L, 1L), queuedSongIds)

        composeRule.onNodeWithTag("song_item_1").performTouchInput { longClick() }
        composeRule.onNodeWithTag("collection_selection_remove_playlist_button").performClick()
        assertEquals(listOf(1L), bulkRemovedIds)
    }

    @Test
    fun libraryHome_supportsFavoritesEntry_playlistConfirmationDelete_andAlbumsFoldersMultiSelect() {
        val playlists = listOf(Playlist(10L, "Workout", 4, 1_700_000_000L))
        val albums = listOf(
            Album("Album Alpha", "Artist A", 3, 2022, null),
            Album("Album Beta", "Artist B", 5, 2023, null)
        )
        val folders = listOf(
            MusicFolder("/storage/Music", "Music", 10, false),
            MusicFolder("/storage/Podcasts", "Podcasts", 2, false)
        )

        var favoritesOpened = false
        var playedAlbumNames: List<String> = emptyList()
        var hiddenFolderPaths: List<String> = emptyList()
        var pendingDeletePlaylists by mutableStateOf<List<Playlist>>(emptyList())
        var confirmedDeletedPlaylistIds: List<Long> = emptyList()

        composeRule.setContent {
            MinimalTheme {
                Box(modifier = Modifier.width(360.dp).height(740.dp)) {
                    LibraryHomeScreen(
                        songs = sampleSongs(),
                        albums = albums,
                        folders = folders,
                        playlists = playlists,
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
                        onOpenSettings = {},
                        favoritesCount = 1,
                        onOpenFavorites = { favoritesOpened = true },
                        onRequestDeletePlaylists = { pendingDeletePlaylists = it },
                        onPlayAlbums = { playedAlbumNames = it.map { a -> a.name } },
                        onSetFoldersHidden = { list, hide -> if (hide) hiddenFolderPaths = list.map { f -> f.path } }
                    )

                    if (pendingDeletePlaylists.isNotEmpty()) {
                        val snapshot = pendingDeletePlaylists
                        DeletePlaylistsConfirmationDialog(
                            playlists = snapshot,
                            onConfirm = {
                                confirmedDeletedPlaylistIds = snapshot.map { it.id }
                                pendingDeletePlaylists = emptyList()
                            },
                            onDismiss = { pendingDeletePlaylists = emptyList() }
                        )
                    }
                }
            }
        }

        // Playlists tab: Favorites entry + long-press playlist bulk delete confirmation
        composeRule.onNodeWithTag("library_tab_playlists").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("library_favorites_entry").assertIsDisplayed().performClick()
        assertTrue(favoritesOpened)

        composeRule.onNodeWithTag("playlist_item_10").performTouchInput { longClick() }
        composeRule.onNodeWithText("1 selected").assertIsDisplayed()
        composeRule.onNodeWithTag("library_selection_delete_playlists_button").performClick()
        composeRule.onNodeWithTag("delete_playlists_dialog").assertIsDisplayed()
        composeRule.onNodeWithTag("delete_playlists_confirm").performClick()
        assertEquals(listOf(10L), confirmedDeletedPlaylistIds)

        // Albums tab: long-press multi-select & Play Selected Albums
        composeRule.onNodeWithTag("library_tab_albums").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("album_item_Album Alpha").performTouchInput { longClick() }
        composeRule.onNodeWithTag("album_item_Album Beta").performClick()
        composeRule.onNodeWithText("2 selected").assertIsDisplayed()
        composeRule.onNodeWithTag("library_selection_play_albums_button").performClick()
        assertEquals(listOf("Album Alpha", "Album Beta"), playedAlbumNames)

        // Folders tab: long-press multi-select & Hide Selected Folders
        composeRule.onNodeWithTag("library_tab_folders").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("folder_item_Podcasts").performTouchInput { longClick() }
        composeRule.onNodeWithText("1 selected").assertIsDisplayed()
        composeRule.onNodeWithTag("library_selection_toggle_folders_hidden_button").performClick()
        assertEquals(listOf("/storage/Podcasts"), hiddenFolderPaths)
    }

    @Test
    fun nowPlayingQueueButton_andPlaybackQueueSheet_workAcrossThemes() {
        val songs = sampleSongs()
        val state = PlaybackState(
            currentSong = songs.first(),
            queue = songs,
            currentIndex = 0,
            isPlaying = true,
            positionMs = 15_000L,
            durationMs = songs.first().durationMs,
            shuffleEnabled = false,
            repeatMode = RepeatMode.OFF
        )
        var showSheet by mutableStateOf(false)
        var skippedIndex = -1
        var removedIndex = -1
        var cleared = false

        composeRule.setContent {
            MinimalTheme {
                Box(modifier = Modifier.width(360.dp).height(740.dp)) {
                    NowPlayingScreen(
                        playbackState = state,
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
                        onOpenThemePicker = {},
                        onOpenQueue = { showSheet = true }
                    )

                    if (showSheet) {
                        PlaybackQueueSheet(
                            playbackState = state,
                            onDismiss = { showSheet = false },
                            onSkipToIndex = { skippedIndex = it },
                            onRemoveAt = { removedIndex = it },
                            onMoveItem = { _, _ -> },
                            onClearQueue = { cleared = true }
                        )
                    }
                }
            }
        }

        composeRule.onNodeWithTag("now_playing_queue_button").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("playback_queue_sheet").assertIsDisplayed()
        composeRule.onNodeWithTag("queue_item_1").performClick()
        assertEquals(1, skippedIndex)
        composeRule.onNodeWithTag("queue_remove_1").performClick()
        assertEquals(1, removedIndex)
        composeRule.onNodeWithTag("queue_clear_button").performClick()
        assertTrue(cleared)
    }
}
