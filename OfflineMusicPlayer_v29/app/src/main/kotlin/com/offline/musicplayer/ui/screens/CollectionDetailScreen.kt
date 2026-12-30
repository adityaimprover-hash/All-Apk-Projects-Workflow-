package com.offline.musicplayer.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PlaylistRemove
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.offline.musicplayer.core.model.Song
import com.offline.musicplayer.ui.components.SongListItem
import com.offline.musicplayer.ui.theme.AppWindowInsets

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CollectionDetailScreen(
    title: String,
    subtitle: String?,
    songs: List<Song>,
    currentSongId: Long?,
    onBack: () -> Unit,
    onPlaySongs: (List<Song>, Int) -> Unit,
    onToggleFavorite: (Song) -> Unit,
    onAddToPlaylist: (Song) -> Unit,
    onShowInfo: (Song) -> Unit,
    onShare: (Song) -> Unit,
    onDelete: (Song) -> Unit,
    onRemoveFromPlaylist: ((Song) -> Unit)? = null,
    onPlayNext: ((Song) -> Unit)? = null,
    onAddToQueue: ((List<Song>) -> Unit)? = null,
    onAddSongsToPlaylist: ((List<Song>) -> Unit)? = null,
    onSetSongsFavorite: ((List<Song>, Boolean) -> Unit)? = null,
    onShareSongs: ((List<Song>) -> Unit)? = null,
    onDeleteSongs: ((List<Song>) -> Unit)? = null,
    onRemoveSongsFromPlaylist: ((List<Song>) -> Unit)? = null,
    onRenameCollection: (() -> Unit)? = null,
    onReorderSongs: ((List<Long>) -> Unit)? = null
) {
    val layoutDirection = LocalLayoutDirection.current
    var selectedSongIds by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var isReorderMode by remember { mutableStateOf(false) }

    val isSelectionMode = selectedSongIds.isNotEmpty()
    val selectedSongs = remember(songs, selectedSongIds) {
        SongSelectionLogic.resolveSelectedSongs(songs, selectedSongIds)
    }

    LaunchedEffect(songs) {
        if (selectedSongIds.isNotEmpty()) {
            val pruned = SongSelectionLogic.pruneSelection(selectedSongIds, songs)
            if (pruned != selectedSongIds) {
                selectedSongIds = pruned
            }
        }
        if (songs.size < 2 && isReorderMode) {
            isReorderMode = false
        }
    }

    BackHandler(enabled = isSelectionMode || isReorderMode) {
        if (isSelectionMode) {
            selectedSongIds = SongSelectionLogic.clearSelection()
        } else if (isReorderMode) {
            isReorderMode = false
        }
    }

    Scaffold(
        contentWindowInsets = AppWindowInsets.screenContent,
        topBar = {
            TopAppBar(
                modifier = Modifier.testTag("collection_top_bar"),
                windowInsets = AppWindowInsets.topBar,
                title = {
                    Text(
                        text = when {
                            isSelectionMode -> "${selectedSongs.size} selected"
                            isReorderMode -> "Reorder Tracks"
                            else -> title
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.testTag(
                            if (isSelectionMode) "collection_selection_count" else "collection_title"
                        )
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = {
                            when {
                                isSelectionMode -> selectedSongIds = SongSelectionLogic.clearSelection()
                                isReorderMode -> isReorderMode = false
                                else -> onBack()
                            }
                        },
                        modifier = Modifier.testTag(
                            if (isSelectionMode) "collection_selection_clear" else "collection_back_button"
                        )
                    ) {
                        Icon(
                            imageVector = if (isSelectionMode || isReorderMode) Icons.Default.Close
                            else Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = if (isSelectionMode) "Clear selection" else "Back"
                        )
                    }
                },
                actions = {
                    // Header holds at most 2 edit actions so collection titles never crowd or truncate prematurely.
                    when {
                        isSelectionMode -> {
                            IconButton(
                                onClick = { selectedSongIds = SongSelectionLogic.selectAll(songs) },
                                modifier = Modifier.testTag("collection_selection_select_all")
                            ) {
                                Icon(Icons.Default.SelectAll, contentDescription = "Select all")
                            }
                        }
                        isReorderMode -> {
                            IconButton(
                                onClick = { isReorderMode = false },
                                modifier = Modifier.testTag("collection_reorder_done")
                            ) {
                                Icon(Icons.Default.Check, contentDescription = "Done reordering")
                            }
                        }
                        else -> {
                            if (onReorderSongs != null && songs.size >= 2) {
                                IconButton(
                                    onClick = { isReorderMode = true },
                                    modifier = Modifier.testTag("collection_reorder_button")
                                ) {
                                    Icon(Icons.Default.SwapVert, contentDescription = "Reorder playlist")
                                }
                            }
                            if (onRenameCollection != null) {
                                IconButton(
                                    onClick = onRenameCollection,
                                    modifier = Modifier.testTag("collection_rename_button")
                                ) {
                                    Icon(Icons.Default.Edit, contentDescription = "Rename playlist")
                                }
                            }
                        }
                    }
                }
            )
        }
    ) { padding ->
        if (songs.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .padding(horizontal = 32.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = subtitle ?: "No songs found.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(
                        top = padding.calculateTopPadding(),
                        start = padding.calculateStartPadding(layoutDirection),
                        end = padding.calculateEndPadding(layoutDirection)
                    )
            ) {
                if (isSelectionMode) {
                    val addToFavorites = SongSelectionLogic.shouldAddToFavorites(selectedSongs)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp)
                            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
                            .padding(horizontal = 8.dp)
                            .testTag("collection_selection_action_bar"),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (onAddToQueue != null) {
                            IconButton(
                                onClick = {
                                    val snapshot = selectedSongs
                                    selectedSongIds = SongSelectionLogic.clearSelection()
                                    onAddToQueue(snapshot)
                                },
                                modifier = Modifier.testTag("collection_selection_queue_button")
                            ) {
                                Icon(Icons.AutoMirrored.Filled.QueueMusic, contentDescription = "Add selected to queue")
                            }
                        }

                        if (onAddSongsToPlaylist != null) {
                            IconButton(
                                onClick = {
                                    val snapshot = selectedSongs
                                    selectedSongIds = SongSelectionLogic.clearSelection()
                                    onAddSongsToPlaylist(snapshot)
                                },
                                modifier = Modifier.testTag("collection_selection_playlist_button")
                            ) {
                                Icon(Icons.AutoMirrored.Filled.PlaylistAdd, contentDescription = "Add selected to playlist")
                            }
                        }

                        if (onSetSongsFavorite != null) {
                            IconButton(
                                onClick = {
                                    val snapshot = selectedSongs
                                    selectedSongIds = SongSelectionLogic.clearSelection()
                                    onSetSongsFavorite(snapshot, addToFavorites)
                                },
                                modifier = Modifier.testTag("collection_selection_favorite_button")
                            ) {
                                Icon(
                                    imageVector = if (addToFavorites) Icons.Default.FavoriteBorder else Icons.Default.Favorite,
                                    contentDescription = if (addToFavorites) "Add selected to favorites" else "Remove selected from favorites",
                                    tint = if (addToFavorites) MaterialTheme.colorScheme.onSurfaceVariant
                                    else MaterialTheme.colorScheme.primary
                                )
                            }
                        }

                        if (onShareSongs != null) {
                            IconButton(
                                onClick = {
                                    val snapshot = selectedSongs
                                    selectedSongIds = SongSelectionLogic.clearSelection()
                                    onShareSongs(snapshot)
                                },
                                modifier = Modifier.testTag("collection_selection_share_button")
                            ) {
                                Icon(Icons.Default.Share, contentDescription = "Share selected")
                            }
                        }

                        if (onRemoveSongsFromPlaylist != null) {
                            IconButton(
                                onClick = {
                                    val snapshot = selectedSongs
                                    selectedSongIds = SongSelectionLogic.clearSelection()
                                    onRemoveSongsFromPlaylist(snapshot)
                                },
                                modifier = Modifier.testTag("collection_selection_remove_playlist_button")
                            ) {
                                Icon(Icons.Default.PlaylistRemove, contentDescription = "Remove selected from playlist")
                            }
                        }

                        if (onDeleteSongs != null) {
                            IconButton(
                                onClick = {
                                    if (selectedSongs.isNotEmpty()) {
                                        onDeleteSongs(selectedSongs)
                                    }
                                },
                                modifier = Modifier.testTag("collection_selection_delete_button")
                            ) {
                                Icon(Icons.Default.Delete, contentDescription = "Delete selected")
                            }
                        }
                    }
                    HorizontalDivider()
                } else if (!isReorderMode) {
                    // Balanced primary playback actions row for the collection
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 8.dp)
                            .testTag("collection_playback_action_bar"),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        FilledTonalButton(
                            onClick = { onPlaySongs(songs, 0) },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("collection_play_all")
                        ) {
                            Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Play All", maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        OutlinedButton(
                            onClick = { onPlaySongs(songs.shuffled(), 0) },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("collection_shuffle_all")
                        ) {
                            Icon(Icons.Default.Shuffle, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Shuffle", maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }

                LazyColumn(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .testTag("collection_songs_list"),
                    contentPadding = PaddingValues(bottom = padding.calculateBottomPadding())
                ) {
                    itemsIndexed(songs, key = { _, song -> song.id }) { index, song ->
                        val isSelected = song.id in selectedSongIds
                        SongListItem(
                            song = song,
                            isCurrentSong = song.id == currentSongId,
                            onClick = {
                                when {
                                    isReorderMode -> Unit
                                    isSelectionMode -> selectedSongIds = SongSelectionLogic.toggleSelection(selectedSongIds, song.id)
                                    else -> onPlaySongs(songs, index)
                                }
                            },
                            onLongClick = {
                                if (!isReorderMode) {
                                    selectedSongIds = if (isSelectionMode) {
                                        SongSelectionLogic.toggleSelection(selectedSongIds, song.id)
                                    } else {
                                        SongSelectionLogic.startSelection(selectedSongIds, song.id)
                                    }
                                }
                            },
                            isSelectionMode = isSelectionMode,
                            isSelected = isSelected,
                            isReorderMode = isReorderMode,
                            canMoveUp = index > 0,
                            canMoveDown = index < songs.lastIndex,
                            onMoveUp = if (onReorderSongs != null && index > 0) {
                                {
                                    val ids = songs.map { it.id }.toMutableList()
                                    val moved = ids.removeAt(index)
                                    ids.add(index - 1, moved)
                                    onReorderSongs(ids)
                                }
                            } else null,
                            onMoveDown = if (onReorderSongs != null && index < songs.lastIndex) {
                                {
                                    val ids = songs.map { it.id }.toMutableList()
                                    val moved = ids.removeAt(index)
                                    ids.add(index + 1, moved)
                                    onReorderSongs(ids)
                                }
                            } else null,
                            onPlayNext = onPlayNext?.let { cb -> { cb(song) } },
                            onAddToQueue = onAddToQueue?.let { cb -> { cb(listOf(song)) } },
                            onToggleFavorite = { onToggleFavorite(song) },
                            onAddToPlaylist = { onAddToPlaylist(song) },
                            onShowInfo = { onShowInfo(song) },
                            onShare = { onShare(song) },
                            onDelete = { onDelete(song) },
                            onRemoveFromPlaylist = onRemoveFromPlaylist?.let { cb -> { cb(song) } }
                        )
                    }
                }
            }
        }
    }
}
