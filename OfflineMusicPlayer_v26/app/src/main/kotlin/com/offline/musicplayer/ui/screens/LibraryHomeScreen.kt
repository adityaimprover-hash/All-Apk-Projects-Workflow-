package com.offline.musicplayer.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Album
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.QueueMusic
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsPropertyKey
import androidx.compose.ui.semantics.SemanticsPropertyReceiver
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.offline.musicplayer.core.model.Album
import com.offline.musicplayer.core.model.LibraryFilter
import com.offline.musicplayer.core.model.MusicFolder
import com.offline.musicplayer.core.model.Playlist
import com.offline.musicplayer.core.model.Song
import com.offline.musicplayer.core.model.SortDirection
import com.offline.musicplayer.core.model.SortOrder
import com.offline.musicplayer.ui.components.SongListItem
import com.offline.musicplayer.ui.theme.AppWindowInsets
import java.io.File
import kotlin.math.roundToInt

val RefreshRotationDegreesKey = SemanticsPropertyKey<Float>("RefreshRotationDegrees")
var SemanticsPropertyReceiver.refreshRotationDegrees by RefreshRotationDegreesKey

val RefreshAnimatingKey = SemanticsPropertyKey<Boolean>("RefreshAnimating")
var SemanticsPropertyReceiver.refreshAnimating by RefreshAnimatingKey

private const val REFRESH_ROTATION_DURATION_MS = 1000
private const val TAB_TRANSITION_DURATION_MS = 280

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryHomeScreen(
    songs: List<Song>,
    albums: List<Album>,
    folders: List<MusicFolder>,
    playlists: List<Playlist>,
    currentSongId: Long?,
    searchQuery: String,
    sortOrder: SortOrder,
    sortDirection: SortDirection,
    selectedFilter: LibraryFilter,
    isScanning: Boolean,
    showHiddenFolders: Boolean,
    onSearchQueryChange: (String) -> Unit,
    onSelectSort: (SortOrder) -> Unit,
    onSelectFilter: (LibraryFilter) -> Unit,
    onRescan: () -> Unit,
    onAddCustomFolder: () -> Unit,
    onToggleShowHiddenFolders: () -> Unit,
    onToggleFolderHidden: (MusicFolder) -> Unit,
    onPlaySongs: (List<Song>, Int) -> Unit,
    onOpenAlbum: (Album) -> Unit,
    onOpenFolder: (MusicFolder) -> Unit,
    onOpenPlaylist: (Playlist) -> Unit,
    onRequestCreatePlaylist: () -> Unit,
    onDeletePlaylist: (Long) -> Unit,
    onToggleFavorite: (Song) -> Unit,
    onAddToPlaylist: (Song) -> Unit,
    onShowSongInfo: (Song) -> Unit,
    onShareSong: (Song) -> Unit,
    onDeleteSong: (Song) -> Unit,
    onOpenSettings: () -> Unit,
    onAddSongsToPlaylist: (List<Song>) -> Unit = {},
    onSetSongsFavorite: (List<Song>, Boolean) -> Unit = { _, _ -> },
    onShareSongs: (List<Song>) -> Unit = {},
    onDeleteSongs: (List<Song>) -> Unit = {}
) {
    // Final 4-tab primary navigation order: 0 = Songs, 1 = Playlists, 2 = Albums, 3 = Folders
    val tabs = listOf("Songs", "Playlists", "Albums", "Folders")
    var selectedTab by remember { mutableIntStateOf(0) }
    var searchActive by remember { mutableStateOf(false) }
    var selectedSongIds by remember { mutableStateOf<Set<Long>>(emptySet()) }
    val isSelectionMode = selectedSongIds.isNotEmpty()
    val selectedSongs = remember(songs, selectedSongIds) {
        SongSelectionLogic.resolveSelectedSongs(songs, selectedSongIds)
    }
    val layoutDirection = LocalLayoutDirection.current

    LaunchedEffect(songs) {
        if (selectedSongIds.isNotEmpty()) {
            val pruned = SongSelectionLogic.pruneSelection(selectedSongIds, songs)
            if (pruned != selectedSongIds) {
                selectedSongIds = pruned
            }
        }
    }

    LaunchedEffect(selectedTab) {
        if (selectedTab != 0 && selectedSongIds.isNotEmpty()) {
            selectedSongIds = SongSelectionLogic.clearSelection()
        }
    }

    BackHandler(enabled = isSelectionMode) {
        selectedSongIds = SongSelectionLogic.clearSelection()
    }
    val refreshRotation = remember { Animatable(0f) }

    LaunchedEffect(isScanning) {
        if (isScanning) {
            val current = ((refreshRotation.value % 360f) + 360f) % 360f
            if (current > 0.01f) {
                refreshRotation.snapTo(current)
                val remainingDegrees = (360f - current).coerceIn(0f, 360f)
                val finishDurationMs = ((remainingDegrees / 360f) * REFRESH_ROTATION_DURATION_MS)
                    .roundToInt()
                    .coerceAtLeast(1)
                refreshRotation.animateTo(
                    targetValue = 360f,
                    animationSpec = tween(
                        durationMillis = finishDurationMs,
                        easing = LinearEasing
                    )
                )
            }
            refreshRotation.snapTo(0f)
            refreshRotation.animateTo(
                targetValue = 360f,
                animationSpec = infiniteRepeatable(
                    animation = tween(
                        durationMillis = REFRESH_ROTATION_DURATION_MS,
                        easing = LinearEasing
                    ),
                    repeatMode = RepeatMode.Restart
                )
            )
        } else {
            val current = ((refreshRotation.value % 360f) + 360f) % 360f
            if (current > 0.01f) {
                refreshRotation.snapTo(current)
                val remainingDegrees = (360f - current).coerceIn(0f, 360f)
                val settleDurationMs = ((remainingDegrees / 360f) * REFRESH_ROTATION_DURATION_MS)
                    .roundToInt()
                    .coerceAtLeast(1)
                refreshRotation.animateTo(
                    targetValue = 360f,
                    animationSpec = tween(
                        durationMillis = settleDurationMs,
                        easing = LinearEasing
                    )
                )
            }
            refreshRotation.snapTo(0f)
        }
    }

    Scaffold(
        contentWindowInsets = AppWindowInsets.screenContent,
        topBar = {
            TopAppBar(
                modifier = Modifier.testTag("library_top_bar"),
                windowInsets = AppWindowInsets.topBar,
                navigationIcon = {
                    if (isSelectionMode) {
                        IconButton(
                            onClick = { selectedSongIds = SongSelectionLogic.clearSelection() },
                            modifier = Modifier.testTag("library_selection_clear_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "Clear selection"
                            )
                        }
                    }
                },
                title = {
                    if (isSelectionMode) {
                        Text(
                            text = "${selectedSongs.size} selected",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.testTag("library_selection_count")
                        )
                    } else if (searchActive) {
                        OutlinedTextField(
                            value = searchQuery,
                            onValueChange = onSearchQueryChange,
                            placeholder = { Text("Search title, artist, album") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    } else {
                        Text("Music Library")
                    }
                },
                actions = {
                    if (isSelectionMode) {
                        IconButton(
                            onClick = { selectedSongIds = SongSelectionLogic.selectAll(songs) },
                            modifier = Modifier.testTag("library_selection_select_all_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.SelectAll,
                                contentDescription = "Select all"
                            )
                        }
                    } else {
                        IconButton(
                            onClick = onRescan,
                            enabled = !isScanning,
                            modifier = Modifier
                                .semantics {
                                    refreshAnimating = isScanning
                                    refreshRotationDegrees = ((refreshRotation.value % 360f) + 360f) % 360f
                                }
                                .testTag("library_refresh_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Refresh,
                                contentDescription = if (isScanning) "Scanning music library" else "Rescan storage",
                                modifier = Modifier
                                    .graphicsLayer {
                                        rotationZ = refreshRotation.value
                                    }
                                    .testTag("library_refresh_icon")
                            )
                        }

                        IconButton(
                            onClick = onOpenSettings,
                            modifier = Modifier.testTag("library_settings_button")
                        ) {
                            Icon(Icons.Default.Settings, contentDescription = "Settings")
                        }
                    }
                }
            )
        }
    ) { padding ->
        val bottomContentPadding = padding.calculateBottomPadding()
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .padding(
                    top = padding.calculateTopPadding(),
                    start = padding.calculateStartPadding(layoutDirection),
                    end = padding.calculateEndPadding(layoutDirection)
                )
                .testTag("library_body_container")
        ) {
            val availableContentHeight = (maxHeight - bottomContentPadding).coerceAtLeast(0.dp)
            val navigationTopSpacing = (availableContentHeight * 0.065f).coerceIn(48.dp, 52.dp)

            Column(modifier = Modifier.fillMaxSize()) {
                // Intentional responsive vertical space below TopAppBar hosting the relocated Search action
                // horizontally centered between TopAppBar's Refresh and Settings icons.
                if (isSelectionMode) {
                    val addToFavorites = SongSelectionLogic.shouldAddToFavorites(selectedSongs)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(navigationTopSpacing)
                            .padding(horizontal = 8.dp)
                            .testTag("library_selection_action_bar"),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(
                            onClick = {
                                if (selectedSongs.isNotEmpty()) {
                                    val snapshot = selectedSongs
                                    selectedSongIds = SongSelectionLogic.clearSelection()
                                    onAddSongsToPlaylist(snapshot)
                                }
                            },
                            modifier = Modifier.testTag("library_selection_playlist_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.PlaylistAdd,
                                contentDescription = "Add selected to playlist"
                            )
                        }

                        IconButton(
                            onClick = {
                                if (selectedSongs.isNotEmpty()) {
                                    val snapshot = selectedSongs
                                    selectedSongIds = SongSelectionLogic.clearSelection()
                                    onSetSongsFavorite(snapshot, addToFavorites)
                                }
                            },
                            modifier = Modifier.testTag("library_selection_favorite_button")
                        ) {
                            Icon(
                                imageVector = if (addToFavorites) Icons.Default.FavoriteBorder else Icons.Default.Favorite,
                                contentDescription = if (addToFavorites) "Add selected to favorites" else "Remove selected from favorites",
                                tint = if (addToFavorites) MaterialTheme.colorScheme.onSurfaceVariant
                                else MaterialTheme.colorScheme.primary
                            )
                        }

                        IconButton(
                            onClick = {
                                if (selectedSongs.isNotEmpty()) {
                                    val snapshot = selectedSongs
                                    selectedSongIds = SongSelectionLogic.clearSelection()
                                    onShareSongs(snapshot)
                                }
                            },
                            modifier = Modifier.testTag("library_selection_share_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Share,
                                contentDescription = "Share selected"
                            )
                        }

                        IconButton(
                            onClick = {
                                if (selectedSongs.isNotEmpty()) {
                                    onDeleteSongs(selectedSongs)
                                }
                            },
                            modifier = Modifier.testTag("library_selection_delete_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Delete,
                                contentDescription = "Delete selected"
                            )
                        }
                    }
                } else {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(navigationTopSpacing)
                            .padding(end = 28.dp)
                            .testTag("library_navigation_top_spacer"),
                        contentAlignment = Alignment.CenterEnd
                    ) {
                        IconButton(
                            onClick = {
                                if (searchActive) {
                                    onSearchQueryChange("")
                                    searchActive = false
                                } else {
                                    searchActive = true
                                    selectedTab = 0
                                }
                            },
                            modifier = Modifier.testTag("library_search_button")
                        ) {
                            Icon(
                                imageVector = if (searchActive) Icons.Default.Close else Icons.Default.Search,
                                contentDescription = if (searchActive) "Close search" else "Search",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                // Primary navigation container:
                // Custom equal-width Row for all 4 main tabs (Songs, Playlists, Albums, Folders)
                // with larger responsive typography and a single shared animated sliding indicator.
                BoxWithConstraints(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("library_navigation_container")
                ) {
                    val tabWidth = maxWidth / tabs.size
                    val tabHorizontalPadding = if (tabWidth < 84.dp) 2.dp else 4.dp
                    val fontScale = LocalDensity.current.fontScale.coerceAtLeast(1f)
                    val effectiveTabWidthDp = (tabWidth - tabHorizontalPadding * 2).value.coerceAtLeast(1f)
                    // Conservative width estimate (~4.55em for "Playlists") prevents clipping on narrow widths & high font scales.
                    val maxFittingSp = effectiveTabWidthDp / (4.55f * fontScale)
                    val baseFontSizeSp = when {
                        tabWidth < 84.dp -> 15f
                        tabWidth < 96.dp -> 17f
                        else -> 18f
                    }
                    val tabFontSize = minOf(baseFontSizeSp, maxFittingSp).coerceAtLeast(12f).sp
                    val tabHeight = if (fontScale > 1.15f) 54.dp else 50.dp

                    val indicatorWidth = tabWidth * 0.72f
                    val indicatorInset = (tabWidth - indicatorWidth) / 2f
                    val targetIndicatorOffset = tabWidth * selectedTab + indicatorInset
                    val indicatorOffsetX by animateDpAsState(
                        targetValue = targetIndicatorOffset,
                        animationSpec = tween(
                            durationMillis = TAB_TRANSITION_DURATION_MS,
                            easing = FastOutSlowInEasing
                        ),
                        label = "library_tab_indicator_offset"
                    )

                    Column(modifier = Modifier.fillMaxWidth()) {
                        // Row 1 — Main Navigation with shared animated indicator
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(tabHeight)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .selectableGroup()
                                    .testTag("library_tab_row"),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                tabs.forEachIndexed { idx, label ->
                                    val isSelected = selectedTab == idx
                                    val labelColor = if (isSelected) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    }

                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(tabHeight)
                                            .selectable(
                                                selected = isSelected,
                                                role = Role.Tab,
                                                onClick = { selectedTab = idx }
                                            )
                                            .padding(horizontal = tabHorizontalPadding)
                                            .testTag("library_tab_${label.lowercase()}"),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = label,
                                            style = MaterialTheme.typography.titleMedium.copy(
                                                fontSize = tabFontSize,
                                                lineHeight = (tabFontSize.value + 4f).sp,
                                                letterSpacing = 0.sp,
                                                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium
                                            ),
                                            color = labelColor,
                                            textAlign = TextAlign.Center,
                                            maxLines = 1,
                                            softWrap = false,
                                            overflow = TextOverflow.Clip,
                                            modifier = Modifier.testTag("library_tab_text_${label.lowercase()}")
                                        )
                                    }
                                }
                            }

                            // Shared horizontal indicator that slides smoothly between tabs without disappearing
                            Box(
                                modifier = Modifier
                                    .align(Alignment.BottomStart)
                                    .offset { IntOffset(x = indicatorOffsetX.roundToPx(), y = 0) }
                                    .width(indicatorWidth)
                                    .height(2.dp)
                                    .background(
                                        color = MaterialTheme.colorScheme.primary,
                                        shape = RoundedCornerShape(topStart = 2.dp, topEnd = 2.dp)
                                    )
                                    .testTag("library_tab_indicator")
                            )
                        }

                    }
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .clipToBounds()
                        .testTag("library_content_container")
                ) {
                    AnimatedContent(
                        targetState = selectedTab,
                        transitionSpec = {
                            val movingForward = targetState > initialState
                            val enterOffset: (Int) -> Int = { fullWidth ->
                                if (movingForward) fullWidth else -fullWidth
                            }
                            val exitOffset: (Int) -> Int = { fullWidth ->
                                if (movingForward) -fullWidth else fullWidth
                            }
                            (slideInHorizontally(
                                animationSpec = tween(
                                    durationMillis = TAB_TRANSITION_DURATION_MS,
                                    easing = FastOutSlowInEasing
                                ),
                                initialOffsetX = enterOffset
                            ) togetherWith slideOutHorizontally(
                                animationSpec = tween(
                                    durationMillis = TAB_TRANSITION_DURATION_MS,
                                    easing = FastOutSlowInEasing
                                ),
                                targetOffsetX = exitOffset
                            )).using(SizeTransform(clip = true))
                        },
                        contentKey = { it },
                        label = "library_tab_content_transition",
                        modifier = Modifier.fillMaxSize()
                    ) { tabIndex ->
                        when (tabIndex) {
                            0 -> Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .testTag("library_tab_content_songs")
                            ) {
                                SongsTabContent(
                                    songs = songs,
                                    currentSongId = currentSongId,
                                    isScanning = isScanning,
                                    sortOrder = sortOrder,
                                    sortDirection = sortDirection,
                                    onSelectSort = onSelectSort,
                                    bottomContentPadding = bottomContentPadding,
                                    onPlaySongs = onPlaySongs,
                                    onToggleFavorite = onToggleFavorite,
                                    onAddToPlaylist = onAddToPlaylist,
                                    onShowSongInfo = onShowSongInfo,
                                    onShareSong = onShareSong,
                                    onDeleteSong = onDeleteSong,
                                    isSelectionMode = isSelectionMode,
                                    selectedSongIds = selectedSongIds,
                                    onStartSelection = { songId ->
                                        selectedSongIds = SongSelectionLogic.startSelection(selectedSongIds, songId)
                                    },
                                    onToggleSelection = { songId ->
                                        selectedSongIds = SongSelectionLogic.toggleSelection(selectedSongIds, songId)
                                    }
                                )
                            }
                            1 -> Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .testTag("library_tab_content_playlists")
                            ) {
                                PlaylistsTabContent(
                                    playlists = playlists,
                                    bottomContentPadding = bottomContentPadding,
                                    onCreatePlaylist = onRequestCreatePlaylist,
                                    onOpenPlaylist = onOpenPlaylist,
                                    onDeletePlaylist = onDeletePlaylist
                                )
                            }
                            2 -> Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .testTag("library_tab_content_albums")
                            ) {
                                AlbumsTabContent(
                                    albums = albums,
                                    bottomContentPadding = bottomContentPadding,
                                    onOpenAlbum = onOpenAlbum
                                )
                            }
                            3 -> Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .testTag("library_tab_content_folders")
                            ) {
                                FoldersTabContent(
                                    folders = folders,
                                    showHiddenFolders = showHiddenFolders,
                                    bottomContentPadding = bottomContentPadding,
                                    onAddCustomFolder = onAddCustomFolder,
                                    onToggleShowHiddenFolders = onToggleShowHiddenFolders,
                                    onToggleFolderHidden = onToggleFolderHidden,
                                    onOpenFolder = onOpenFolder
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SongsTabContent(
    songs: List<Song>,
    currentSongId: Long?,
    isScanning: Boolean,
    sortOrder: SortOrder,
    sortDirection: SortDirection,
    onSelectSort: (SortOrder) -> Unit,
    bottomContentPadding: Dp,
    onPlaySongs: (List<Song>, Int) -> Unit,
    onToggleFavorite: (Song) -> Unit,
    onAddToPlaylist: (Song) -> Unit,
    onShowSongInfo: (Song) -> Unit,
    onShareSong: (Song) -> Unit,
    onDeleteSong: (Song) -> Unit,
    isSelectionMode: Boolean,
    selectedSongIds: Set<Long>,
    onStartSelection: (Long) -> Unit,
    onToggleSelection: (Long) -> Unit
) {
    var sortMenuOpen by remember { mutableStateOf(false) }

    Column(modifier = Modifier.fillMaxSize()) {
        // Songs-only Sort action aligned directly above each song row's trailing options icon.
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(68.dp)
                .padding(horizontal = 16.dp)
                .testTag("library_songs_sort_bar"),
            contentAlignment = Alignment.CenterEnd
        ) {
            Box {
                IconButton(
                    onClick = { sortMenuOpen = true },
                    modifier = Modifier.testTag("library_sort_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.Sort,
                        contentDescription = "Sort",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .size(28.dp)
                            .testTag("library_sort_icon")
                    )
                }
                DropdownMenu(
                    expanded = sortMenuOpen,
                    onDismissRequest = { sortMenuOpen = false }
                ) {
                    SortOrder.entries.forEach { order ->
                        val marker = if (order == sortOrder) {
                            if (sortDirection == SortDirection.ASC) " ↑" else " ↓"
                        } else ""
                        DropdownMenuItem(
                            text = { Text("${order.label}$marker") },
                            onClick = {
                                sortMenuOpen = false
                                onSelectSort(order)
                            }
                        )
                    }
                }
            }
        }

        if (songs.isEmpty()) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(bottom = bottomContentPadding),
                contentAlignment = Alignment.Center
            ) {
                Text(if (isScanning) "Scanning music library…" else "No songs found.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .testTag("library_songs_list"),
                contentPadding = PaddingValues(bottom = bottomContentPadding)
            ) {
                itemsIndexed(songs, key = { _, song -> song.id }) { index, song ->
                    val isSelected = song.id in selectedSongIds
                    SongListItem(
                        song = song,
                        isCurrentSong = song.id == currentSongId,
                        onClick = {
                            if (isSelectionMode) {
                                onToggleSelection(song.id)
                            } else {
                                onPlaySongs(songs, index)
                            }
                        },
                        onLongClick = {
                            if (isSelectionMode) {
                                onToggleSelection(song.id)
                            } else {
                                onStartSelection(song.id)
                            }
                        },
                        isSelectionMode = isSelectionMode,
                        isSelected = isSelected,
                        onToggleFavorite = { onToggleFavorite(song) },
                        onAddToPlaylist = { onAddToPlaylist(song) },
                        onShowInfo = { onShowSongInfo(song) },
                        onShare = { onShareSong(song) },
                        onDelete = { onDeleteSong(song) }
                    )
                }
            }
        }
    }
}

@Composable
private fun AlbumsTabContent(
    albums: List<Album>,
    bottomContentPadding: Dp,
    onOpenAlbum: (Album) -> Unit
) {
    if (albums.isEmpty()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(bottom = bottomContentPadding),
            contentAlignment = Alignment.Center
        ) {
            Text("No albums found.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        return
    }
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .testTag("library_albums_list"),
        contentPadding = PaddingValues(top = 6.dp, bottom = bottomContentPadding)
    ) {
        items(albums, key = { it.name }) { album ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onOpenAlbum(album) }
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant),
                    contentAlignment = Alignment.Center
                ) {
                    if (!album.artworkPath.isNullOrBlank()) {
                        AsyncImage(
                            model = File(album.artworkPath!!),
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.size(48.dp)
                        )
                    } else {
                        Icon(Icons.Default.Album, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(album.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        "${album.artist} • ${album.songCount} songs",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun FoldersTabContent(
    folders: List<MusicFolder>,
    showHiddenFolders: Boolean,
    bottomContentPadding: Dp,
    onAddCustomFolder: () -> Unit,
    onToggleShowHiddenFolders: () -> Unit,
    onToggleFolderHidden: (MusicFolder) -> Unit,
    onOpenFolder: (MusicFolder) -> Unit
) {
    val displayed = if (showHiddenFolders) folders else folders.filterNot { it.isHidden }
    val hiddenCount = folders.count { it.isHidden }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp)
                .testTag("library_folders_action_bar"),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedButton(
                onClick = onAddCustomFolder,
                modifier = Modifier.testTag("library_add_folder_button")
            ) {
                Icon(Icons.Default.CreateNewFolder, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Add Folder")
            }

            FilterChip(
                selected = showHiddenFolders,
                onClick = onToggleShowHiddenFolders,
                label = { Text("Hidden ($hiddenCount)") },
                modifier = Modifier.testTag("library_hidden_folders_button")
            )
        }

        if (displayed.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(bottom = bottomContentPadding),
                contentAlignment = Alignment.Center
            ) {
                Text("No music folders found.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = bottomContentPadding)
            ) {
                items(displayed, key = { it.path }) { folder ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onOpenFolder(folder) }
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.Folder,
                            contentDescription = null,
                            tint = if (folder.isHidden) MaterialTheme.colorScheme.onSurfaceVariant
                            else MaterialTheme.colorScheme.primary
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (folder.isHidden) "${folder.name} (Hidden)" else folder.name,
                                style = MaterialTheme.typography.bodyLarge,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${folder.songCount} songs • ${folder.path}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        IconButton(onClick = { onToggleFolderHidden(folder) }) {
                            Icon(
                                imageVector = if (folder.isHidden) Icons.Default.Visibility else Icons.Default.VisibilityOff,
                                contentDescription = if (folder.isHidden) "Unhide Folder" else "Hide Folder"
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PlaylistsTabContent(
    playlists: List<Playlist>,
    bottomContentPadding: Dp,
    onCreatePlaylist: () -> Unit,
    onOpenPlaylist: (Playlist) -> Unit,
    onDeletePlaylist: (Long) -> Unit
) {
    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp)
                .testTag("library_playlists_action_bar"),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedButton(
                onClick = onCreatePlaylist,
                modifier = Modifier.testTag("library_new_playlist_button")
            ) {
                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("New Playlist")
            }
        }

        if (playlists.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(bottom = bottomContentPadding),
                contentAlignment = Alignment.Center
            ) {
                Text("No playlists created.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = bottomContentPadding)
            ) {
                items(playlists, key = { it.id }) { playlist ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onOpenPlaylist(playlist) }
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.QueueMusic, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(playlist.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                "${playlist.songCount} songs",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        IconButton(onClick = { onDeletePlaylist(playlist.id) }) {
                            Icon(Icons.Default.Delete, contentDescription = "Delete playlist")
                        }
                    }
                }
            }
        }
    }
}
