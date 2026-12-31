package com.offline.musicplayer.ui

import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertDoesNotExist
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import com.offline.musicplayer.core.model.LibraryFilter
import com.offline.musicplayer.core.model.PlaybackState
import com.offline.musicplayer.core.model.RepeatMode
import com.offline.musicplayer.core.model.Song
import com.offline.musicplayer.core.model.SortDirection
import com.offline.musicplayer.core.model.SortOrder
import com.offline.musicplayer.ui.components.DeleteSongsConfirmationDialog
import com.offline.musicplayer.ui.components.MiniPlayerBar
import com.offline.musicplayer.ui.components.SongItemSelectedKey
import com.offline.musicplayer.ui.screens.LibraryHomeScreen
import com.offline.musicplayer.ui.theme.MinimalTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class MultiSelectAndMiniPlayerTest {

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
            isFavorite = false,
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
            dateAddedSec = 1_700_000_002L,
            dateModifiedSec = 1_700_000_002L,
            fileSizeBytes = 18_000_000L,
            isFavorite = true,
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
            genre = "Electronic",
            year = 2024,
            trackNumber = 3,
            discNumber = "1",
            composer = "",
            durationMs = 240_000L,
            bitrateKbps = 960,
            sampleRateHz = 48000,
            audioCodec = "FLAC",
            artworkPath = null,
            dateAddedSec = 1_700_000_003L,
            dateModifiedSec = 1_700_000_003L,
            fileSizeBytes = 25_000_000L,
            isFavorite = false,
            lastPlayedAtMs = 0L
        )
    )

    private fun isSongSelected(songId: Long): Boolean {
        val node = composeRule.onNodeWithTag("song_item_$songId").fetchSemanticsNode()
        return node.config[SongItemSelectedKey]
    }

    @Test
    fun multiSelect_longPressTapDeselectSelectAllClearAndBackWorkCleanly() {
        val songs = sampleSongs()
        var playedIndex = -1
        var backDispatcher: androidx.activity.OnBackPressedDispatcher? = null

        composeRule.setContent {
            MinimalTheme {
                backDispatcher = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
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
                        onPlaySongs = { _, index -> playedIndex = index },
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

        // Normal single tap plays song when selection mode is inactive
        composeRule.onNodeWithTag("song_item_1").performClick()
        assertEquals(0, playedIndex)
        composeRule.onNodeWithTag("library_selection_count").assertDoesNotExist()

        // Long-press song #1 enters selection mode without triggering playback
        playedIndex = -1
        composeRule.onNodeWithTag("song_item_1").performTouchInput { longClick() }
        composeRule.waitForIdle()
        assertEquals("Long-press must not trigger normal single-tap playback", -1, playedIndex)
        assertTrue(isSongSelected(1L))
        assertFalse(isSongSelected(2L))
        composeRule.onNodeWithTag("library_selection_count").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("1 selected").assertIsDisplayed()

        // Tap song #2 while in selection mode selects it too
        composeRule.onNodeWithTag("song_item_2").performClick()
        composeRule.waitForIdle()
        assertTrue(isSongSelected(1L))
        assertTrue(isSongSelected(2L))
        composeRule.onNodeWithContentDescription("2 selected").assertIsDisplayed()

        // Tap song #1 again deselects it
        composeRule.onNodeWithTag("song_item_1").performClick()
        composeRule.waitForIdle()
        assertFalse(isSongSelected(1L))
        assertTrue(isSongSelected(2L))
        composeRule.onNodeWithContentDescription("1 selected").assertIsDisplayed()

        // Select All selects all 3 songs
        composeRule.onNodeWithTag("library_selection_select_all_button").performClick()
        composeRule.waitForIdle()
        assertTrue(isSongSelected(1L))
        assertTrue(isSongSelected(2L))
        assertTrue(isSongSelected(3L))
        composeRule.onNodeWithContentDescription("3 selected").assertIsDisplayed()

        // Clear Selection exits selection mode cleanly
        composeRule.onNodeWithTag("library_selection_clear_button").performClick()
        composeRule.waitForIdle()
        assertFalse(isSongSelected(1L))
        assertFalse(isSongSelected(2L))
        assertFalse(isSongSelected(3L))
        composeRule.onNodeWithTag("library_selection_count").assertDoesNotExist()
        composeRule.onNodeWithText("Music Library").assertIsDisplayed()

        // Re-enter selection mode and verify Back button exits and clears selection
        composeRule.onNodeWithTag("song_item_3").performTouchInput { longClick() }
        composeRule.waitForIdle()
        assertTrue(isSongSelected(3L))
        composeRule.onNodeWithContentDescription("1 selected").assertIsDisplayed()

        composeRule.runOnUiThread { backDispatcher?.onBackPressed() }
        composeRule.waitForIdle()
        assertFalse(isSongSelected(3L))
        composeRule.onNodeWithTag("library_selection_count").assertDoesNotExist()
        composeRule.onNodeWithText("Music Library").assertIsDisplayed()
    }

    @Test
    fun multiSelect_bulkActionsTargetOnlySelectedSongs_andDeleteUsesConfirmationDialog() {
        val initialSongs = sampleSongs()
        var songsState by mutableStateOf(initialSongs)
        var playlistAddedSongs: List<Long> = emptyList()
        var favoriteAction: Pair<List<Long>, Boolean>? = null
        var sharedSongIds: List<Long> = emptyList()
        var pendingDeleteSongs by mutableStateOf<List<Song>>(emptyList())
        var confirmedDeletedIds: List<Long> = emptyList()

        composeRule.setContent {
            MinimalTheme {
                Box(modifier = Modifier.width(360.dp).height(740.dp)) {
                    LibraryHomeScreen(
                        songs = songsState,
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
                        onOpenSettings = {},
                        onAddSongsToPlaylist = { selected -> playlistAddedSongs = selected.map { it.id } },
                        onSetSongsFavorite = { selected, fav -> favoriteAction = selected.map { it.id } to fav },
                        onShareSongs = { selected -> sharedSongIds = selected.map { it.id } },
                        onDeleteSongs = { selected -> pendingDeleteSongs = selected }
                    )

                    if (pendingDeleteSongs.isNotEmpty()) {
                        val snapshot = pendingDeleteSongs
                        DeleteSongsConfirmationDialog(
                            songs = snapshot,
                            onConfirm = {
                                confirmedDeletedIds = snapshot.map { it.id }
                                songsState = songsState.filterNot { it.id in confirmedDeletedIds }
                                pendingDeleteSongs = emptyList()
                            },
                            onDismiss = { pendingDeleteSongs = emptyList() }
                        )
                    }
                }
            }
        }

        // Select songs #1 and #3 -> Add to Playlist
        composeRule.onNodeWithTag("song_item_1").performTouchInput { longClick() }
        composeRule.onNodeWithTag("song_item_3").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("library_selection_more_button").performClick()
        composeRule.onNodeWithTag("library_selection_playlist_button").performClick()
        composeRule.waitForIdle()
        assertEquals(listOf(1L, 3L), playlistAddedSongs)

        // Select songs #1 (not fav) and #2 (fav) -> Bulk Favorite adds both (true)
        composeRule.onNodeWithTag("song_item_1").performTouchInput { longClick() }
        composeRule.onNodeWithTag("song_item_2").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("library_selection_more_button").performClick()
        composeRule.onNodeWithTag("library_selection_favorite_button").performClick()
        composeRule.waitForIdle()
        assertEquals(listOf(1L, 2L) to true, favoriteAction)

        // Select only song #2 (already fav) -> Bulk Favorite removes (false)
        composeRule.onNodeWithTag("song_item_2").performTouchInput { longClick() }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("library_selection_more_button").performClick()
        composeRule.onNodeWithTag("library_selection_favorite_button").performClick()
        composeRule.waitForIdle()
        assertEquals(listOf(2L) to false, favoriteAction)

        // Select songs #2 and #3 -> Bulk Share targets only #2 and #3
        composeRule.onNodeWithTag("song_item_2").performTouchInput { longClick() }
        composeRule.onNodeWithTag("song_item_3").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("library_selection_more_button").performClick()
        composeRule.onNodeWithTag("library_selection_share_button").performClick()
        composeRule.waitForIdle()
        assertEquals(listOf(2L, 3L), sharedSongIds)

        // Select songs #1 and #3 -> Bulk Delete opens confirmation dialog; cancel does not delete; confirm deletes only #1 & #3
        composeRule.onNodeWithTag("song_item_1").performTouchInput { longClick() }
        composeRule.onNodeWithTag("song_item_3").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("library_selection_delete_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("bulk_delete_dialog").assertIsDisplayed()
        composeRule.onNodeWithText("Delete 2 Songs").assertIsDisplayed()

        // Cancel preserves songs and selection
        composeRule.onNodeWithTag("bulk_delete_cancel_button").performClick()
        composeRule.waitForIdle()
        assertTrue(confirmedDeletedIds.isEmpty())
        assertEquals(3, songsState.size)

        // Confirm deletes only songs #1 and #3 and automatically exits selection mode
        composeRule.onNodeWithTag("library_selection_delete_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("bulk_delete_confirm_button").performClick()
        composeRule.waitForIdle()
        assertEquals(listOf(1L, 3L), confirmedDeletedIds)
        assertEquals(listOf(2L), songsState.map { it.id })
        composeRule.onNodeWithTag("library_selection_count").assertDoesNotExist()
    }

    @Test
    fun miniPlayerBar_rendersPreviousPlayPauseNextInOrder_andInvokesAllCallbacks() {
        val song = sampleSongs().first()
        val playbackState = PlaybackState(
            currentSong = song,
            isPlaying = true,
            positionMs = 45_000L,
            durationMs = song.durationMs,
            shuffleEnabled = false,
            repeatMode = RepeatMode.OFF
        )
        var prevClicks = 0
        var playPauseClicks = 0
        var nextClicks = 0
        var openNowPlayingClicks = 0

        composeRule.setContent {
            MinimalTheme {
                Box(modifier = Modifier.width(360.dp)) {
                    MiniPlayerBar(
                        playbackState = playbackState,
                        onOpenNowPlaying = { openNowPlayingClicks++ },
                        onPrevious = { prevClicks++ },
                        onPlayPause = { playPauseClicks++ },
                        onNext = { nextClicks++ }
                    )
                }
            }
        }

        // Preserve existing song title & artist display
        composeRule.onNodeWithText("Alpha Track").assertIsDisplayed()
        composeRule.onNodeWithText("Artist One").assertIsDisplayed()

        val prevNode = composeRule.onNodeWithTag("mini_player_previous_button").assertIsDisplayed()
        val playNode = composeRule.onNodeWithTag("mini_player_play_pause_button").assertIsDisplayed()
        val nextNode = composeRule.onNodeWithTag("mini_player_next_button").assertIsDisplayed()

        val prevBounds = prevNode.getUnclippedBoundsInRoot()
        val playBounds = playNode.getUnclippedBoundsInRoot()
        val nextBounds = nextNode.getUnclippedBoundsInRoot()

        // Verify strict left-to-right order: Previous -> Play/Pause -> Next
        assertTrue(
            "Previous must sit directly before Play/Pause (${prevBounds.right.value} <= ${playBounds.left.value})",
            prevBounds.right.value <= playBounds.left.value + 1.0f
        )
        assertTrue(
            "Play/Pause must sit directly before Next (${playBounds.right.value} <= ${nextBounds.left.value})",
            playBounds.right.value <= nextBounds.left.value + 1.0f
        )

        // Consistent touch target sizes (>= 48.dp) and vertical alignment
        val prevWidth = prevBounds.right.value - prevBounds.left.value
        val playWidth = playBounds.right.value - playBounds.left.value
        val nextWidth = nextBounds.right.value - nextBounds.left.value
        assertEquals("Previous and Play/Pause button widths must match", prevWidth, playWidth, 1.0f)
        assertEquals("Play/Pause and Next button widths must match", playWidth, nextWidth, 1.0f)
        assertTrue("Button touch target must be >= 48.dp", prevWidth >= 47.5f)
        assertEquals("Buttons must be vertically aligned", prevBounds.top.value, playBounds.top.value, 1.0f)
        assertEquals("Buttons must be vertically aligned", playBounds.top.value, nextBounds.top.value, 1.0f)

        // Verify all callbacks
        prevNode.performClick()
        playNode.performClick()
        nextNode.performClick()
        composeRule.onNodeWithText("Alpha Track").performClick()

        assertEquals(1, prevClicks)
        assertEquals(1, playPauseClicks)
        assertEquals(1, nextClicks)
        assertEquals(1, openNowPlayingClicks)
    }
}
