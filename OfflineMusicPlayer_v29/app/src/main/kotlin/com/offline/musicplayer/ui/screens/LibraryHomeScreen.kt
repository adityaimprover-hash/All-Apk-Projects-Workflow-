package com.offline.musicplayer.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Album
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.QueueMusic
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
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
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsPropertyKey
import androidx.compose.ui.semantics.SemanticsPropertyReceiver
import androidx.compose.ui.semantics.selected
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
import com.offline.musicplayer.ui.components.SelectAllCircleButton
import com.offline.musicplayer.ui.components.SelectionMenuAction
import com.offline.musicplayer.ui.components.SelectionTopBarActions
import com.offline.musicplayer.ui.components.SongListItem
import com.offline.musicplayer.ui.components.StackedSelectionCount
import com.offline.musicplayer.ui.theme.AppWindowInsets
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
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
    onDeleteSongs: (List<Song>) -> Unit = {},
    onPlayNext: ((Song) -> Unit)? = null,
    onAddToQueue: ((List<Song>) -> Unit)? = null,
    onPlayPlaylist: ((Playlist) -> Unit)? = null,
    onPlayPlaylists: ((List<Playlist>) -> Unit)? = null,
    onAddPlaylistsToQueue: ((List<Playlist>) -> Unit)? = null,
    onRenamePlaylist: ((Playlist) -> Unit)? = null,
    onRequestDeletePlaylists: ((List<Playlist>) -> Unit)? = null,
    onPlayAlbums: ((List<Album>) -> Unit)? = null,
    onAddAlbumsToQueue: ((List<Album>) -> Unit)? = null,
    onAddAlbumsToPlaylist: ((List<Album>) -> Unit)? = null,
    onPlayFolders: ((List<MusicFolder>) -> Unit)? = null,
    onSetFoldersHidden: ((List<MusicFolder>, Boolean) -> Unit)? = null
) {
    val tabs = remember { listOf("Songs", "Playlists", "Albums", "Folders") }
    val pagerState = rememberPagerState(initialPage = 0, pageCount = { tabs.size })
    val coroutineScope = rememberCoroutineScope()
    var tabScrollJob by remember { mutableStateOf<Job?>(null) }

    val songsListState = rememberLazyListState()
    val playlistsListState = rememberLazyListState()
    val albumsListState = rememberLazyListState()
    val foldersListState = rememberLazyListState()

    var searchActive by rememberSaveable { mutableStateOf(false) }

    var selectionModeTab by remember { mutableStateOf<Int?>(null) }
    var selectedSongIds by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var selectedPlaylistIds by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var selectedAlbumNames by remember { mutableStateOf<Set<String>>(emptySet()) }
    var selectedFolderPaths by remember { mutableStateOf<Set<String>>(emptySet()) }

    val selectedTab = pagerState.currentPage

    val selectedSongs = remember(songs, selectedSongIds) {
        SongSelectionLogic.resolveSelectedSongs(songs, selectedSongIds)
    }
    val selectedPlaylists = remember(playlists, selectedPlaylistIds) {
        playlists.filter { it.id in selectedPlaylistIds }
    }
    val selectedAlbums = remember(albums, selectedAlbumNames) {
        albums.filter { it.name in selectedAlbumNames }
    }
    val displayedFolders = remember(folders, showHiddenFolders) {
        if (showHiddenFolders) folders else folders.filterNot { it.isHidden }
    }
    val selectedFolders = remember(displayedFolders, selectedFolderPaths) {
        displayedFolders.filter { it.path in selectedFolderPaths }
    }

    val isSongSelectionMode = selectionModeTab == 0 && selectedTab == 0
    val isPlaylistSelectionMode = selectionModeTab == 1 && selectedTab == 1
    val isAlbumSelectionMode = selectionModeTab == 2 && selectedTab == 2
    val isFolderSelectionMode = selectionModeTab == 3 && selectedTab == 3
    val isAnySelectionMode = isSongSelectionMode || isPlaylistSelectionMode || isAlbumSelectionMode || isFolderSelectionMode

    val activeSelectionCount = when {
        isSongSelectionMode -> selectedSongs.size
        isPlaylistSelectionMode -> selectedPlaylists.size
        isAlbumSelectionMode -> selectedAlbums.size
        isFolderSelectionMode -> selectedFolders.size
        else -> 0
    }

    fun exitSelectionMode() {
        selectionModeTab = null
        selectedSongIds = emptySet()
        selectedPlaylistIds = emptySet()
        selectedAlbumNames = emptySet()
        selectedFolderPaths = emptySet()
    }

    fun animateToTab(targetPage: Int) {
        val clamped = targetPage.coerceIn(0, tabs.lastIndex)
        tabScrollJob?.cancel()
        tabScrollJob = coroutineScope.launch {
            pagerState.animateScrollToPage(
                page = clamped,
                animationSpec = tween(
                    durationMillis = TAB_TRANSITION_DURATION_MS,
                    easing = FastOutSlowInEasing
                )
            )
        }
    }

    val layoutDirection = LocalLayoutDirection.current
    val refreshRotation = remember { Animatable(0f) }

    LaunchedEffect(songs) {
        if (selectedSongIds.isNotEmpty()) {
            val pruned = SongSelectionLogic.pruneSelection(selectedSongIds, songs)
            if (pruned != selectedSongIds) {
                selectedSongIds = pruned
                if (pruned.isEmpty() && selectionModeTab == 0) {
                    selectionModeTab = null
                }
            }
        }
        if (songs.isEmpty() && selectionModeTab == 0) {
            selectionModeTab = null
        }
    }

    LaunchedEffect(playlists) {
        if (selectedPlaylistIds.isNotEmpty()) {
            val valid = playlists.map { it.id }.toSet()
            val pruned = selectedPlaylistIds.filterTo(LinkedHashSet()) { it in valid }
            if (pruned != selectedPlaylistIds) {
                selectedPlaylistIds = pruned
                if (pruned.isEmpty() && selectionModeTab == 1) {
                    selectionModeTab = null
                }
            }
        }
        if (playlists.isEmpty() && selectionModeTab == 1) {
            selectionModeTab = null
        }
    }

    LaunchedEffect(albums) {
        if (selectedAlbumNames.isNotEmpty()) {
            val valid = albums.map { it.name }.toSet()
            val pruned = selectedAlbumNames.filterTo(LinkedHashSet()) { it in valid }
            if (pruned != selectedAlbumNames) {
                selectedAlbumNames = pruned
                if (pruned.isEmpty() && selectionModeTab == 2) {
                    selectionModeTab = null
                }
            }
        }
        if (albums.isEmpty() && selectionModeTab == 2) {
            selectionModeTab = null
        }
    }

    LaunchedEffect(displayedFolders) {
        if (selectedFolderPaths.isNotEmpty()) {
            val valid = displayedFolders.map { it.path }.toSet()
            val pruned = selectedFolderPaths.filterTo(LinkedHashSet()) { it in valid }
            if (pruned != selectedFolderPaths) {
                selectedFolderPaths = pruned
                if (pruned.isEmpty() && selectionModeTab == 3) {
                    selectionModeTab = null
                }
            }
        }
        if (displayedFolders.isEmpty() && selectionModeTab == 3) {
            selectionModeTab = null
        }
    }

    LaunchedEffect(selectedTab) {
        if (selectionModeTab != null && selectionModeTab != selectedTab) {
            exitSelectionMode()
        }
    }

    BackHandler(enabled = isAnySelectionMode || searchActive) {
        when {
            isAnySelectionMode -> exitSelectionMode()
            searchActive -> {
                onSearchQueryChange("")
                searchActive = false
            }
        }
    }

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

    val selectionMoreActions: List<SelectionMenuAction> = when {
        isSongSelectionMode -> {
            val hasSelection = selectedSongs.isNotEmpty()
            val addToFavorites = SongSelectionLogic.shouldAddToFavorites(selectedSongs)
            buildList {
                if (onAddToQueue != null) {
                    add(
                        SelectionMenuAction(
                            label = "Add to Queue",
                            testTag = "library_selection_queue_button",
                            enabled = hasSelection,
                            onClick = {
                                val snapshot = selectedSongs
                                exitSelectionMode()
                                onAddToQueue(snapshot)
                            }
                        )
                    )
                }
                add(
                    SelectionMenuAction(
                        label = "Add to Playlist",
                        testTag = "library_selection_playlist_button",
                        enabled = hasSelection,
                        onClick = {
                            val snapshot = selectedSongs
                            exitSelectionMode()
                            onAddSongsToPlaylist(snapshot)
                        }
                    )
                )
                add(
                    SelectionMenuAction(
                        label = if (addToFavorites) "Add to Favorites" else "Remove from Favorites",
                        testTag = "library_selection_favorite_button",
                        enabled = hasSelection,
                        onClick = {
                            val snapshot = selectedSongs
                            exitSelectionMode()
                            onSetSongsFavorite(snapshot, addToFavorites)
                        }
                    )
                )
                add(
                    SelectionMenuAction(
                        label = "Share",
                        testTag = "library_selection_share_button",
                        enabled = hasSelection,
                        onClick = {
                            val snapshot = selectedSongs
                            exitSelectionMode()
                            onShareSongs(snapshot)
                        }
                    )
                )
            }
        }
        isPlaylistSelectionMode -> {
            val hasSelection = selectedPlaylists.isNotEmpty()
            buildList {
                if (onPlayPlaylists != null) {
                    add(
                        SelectionMenuAction(
                            label = "Play Selected",
                            testTag = "library_selection_play_playlists_button",
                            enabled = hasSelection,
                            onClick = {
                                val snapshot = selectedPlaylists
                                exitSelectionMode()
                                onPlayPlaylists(snapshot)
                            }
                        )
                    )
                }
                if (onAddPlaylistsToQueue != null) {
                    add(
                        SelectionMenuAction(
                            label = "Add to Queue",
                            testTag = "library_selection_playlists_queue_button",
                            enabled = hasSelection,
                            onClick = {
                                val snapshot = selectedPlaylists
                                exitSelectionMode()
                                onAddPlaylistsToQueue(snapshot)
                            }
                        )
                    )
                }
                if (onRenamePlaylist != null && selectedPlaylists.size == 1) {
                    val target = selectedPlaylists.first()
                    add(
                        SelectionMenuAction(
                            label = "Rename Playlist",
                            testTag = "library_selection_rename_playlist_button",
                            enabled = true,
                            onClick = {
                                exitSelectionMode()
                                onRenamePlaylist(target)
                            }
                        )
                    )
                }
            }
        }
        isAlbumSelectionMode -> {
            val hasSelection = selectedAlbums.isNotEmpty()
            buildList {
                if (onPlayAlbums != null) {
                    add(
                        SelectionMenuAction(
                            label = "Play Selected",
                            testTag = "library_selection_play_albums_button",
                            enabled = hasSelection,
                            onClick = {
                                val snapshot = selectedAlbums
                                exitSelectionMode()
                                onPlayAlbums(snapshot)
                            }
                        )
                    )
                }
                if (onAddAlbumsToQueue != null) {
                    add(
                        SelectionMenuAction(
                            label = "Add to Queue",
                            testTag = "library_selection_albums_queue_button",
                            enabled = hasSelection,
                            onClick = {
                                val snapshot = selectedAlbums
                                exitSelectionMode()
                                onAddAlbumsToQueue(snapshot)
                            }
                        )
                    )
                }
                if (onAddAlbumsToPlaylist != null) {
                    add(
                        SelectionMenuAction(
                            label = "Add to Playlist",
                            testTag = "library_selection_albums_playlist_button",
                            enabled = hasSelection,
                            onClick = {
                                val snapshot = selectedAlbums
                                exitSelectionMode()
                                onAddAlbumsToPlaylist(snapshot)
                            }
                        )
                    )
                }
            }
        }
        isFolderSelectionMode -> {
            val hasSelection = selectedFolders.isNotEmpty()
            val shouldHide = selectedFolders.any { !it.isHidden }
            buildList {
                add(
                    SelectionMenuAction(
                        label = if (shouldHide) "Hide Selected" else "Unhide Selected",
                        testTag = "library_selection_toggle_folders_hidden_button",
                        enabled = hasSelection,
                        onClick = {
                            val snapshot = selectedFolders
                            exitSelectionMode()
                            if (onSetFoldersHidden != null) {
                                onSetFoldersHidden(snapshot, shouldHide)
                            } else {
                                snapshot.forEach { folder ->
                                    if (folder.isHidden != shouldHide) {
                                        onToggleFolderHidden(folder)
                                    }
                                }
                            }
                        }
                    )
                )
                if (onPlayFolders != null) {
                    add(
                        SelectionMenuAction(
                            label = "Play Selected",
                            testTag = "library_selection_play_folders_button",
                            enabled = hasSelection,
                            onClick = {
                                val snapshot = selectedFolders
                                exitSelectionMode()
                                onPlayFolders(snapshot)
                            }
                        )
                    )
                }
            }
        }
        else -> emptyList()
    }

    Scaffold(
        contentWindowInsets = AppWindowInsets.screenContent,
        topBar = {
            TopAppBar(
                modifier = Modifier.testTag("library_top_bar"),
                windowInsets = AppWindowInsets.topBar,
                navigationIcon = {
                    if (isAnySelectionMode) {
                        IconButton(
                            onClick = { exitSelectionMode() },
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
                    if (!isAnySelectionMode) {
                        if (searchActive) {
                            OutlinedTextField(
                                value = searchQuery,
                                onValueChange = onSearchQueryChange,
                                placeholder = {
                                    Text(
                                        text = "Search title, artist, album",
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                },
                                trailingIcon = if (searchQuery.isNotEmpty()) {
                                    {
                                        IconButton(onClick = { onSearchQueryChange("") }) {
                                            Icon(
                                                imageVector = Icons.Default.Close,
                                                contentDescription = "Clear search query"
                                            )
                                        }
                                    }
                                } else null,
                                singleLine = true,
                                textStyle = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 2.dp)
                            )
                        } else {
                            Text("Music Library")
                        }
                    }
                },
                actions = {
                    if (isAnySelectionMode) {
                        val showDeleteAction = isSongSelectionMode || isPlaylistSelectionMode
                        val deleteTag = if (isPlaylistSelectionMode) {
                            "library_selection_delete_playlists_button"
                        } else {
                            "library_selection_delete_button"
                        }
                        SelectionTopBarActions(
                            showDelete = showDeleteAction,
                            deleteEnabled = activeSelectionCount > 0,
                            onDelete = {
                                when {
                                    isSongSelectionMode && selectedSongs.isNotEmpty() -> {
                                        onDeleteSongs(selectedSongs)
                                    }
                                    isPlaylistSelectionMode && selectedPlaylists.isNotEmpty() -> {
                                        val snapshot = selectedPlaylists
                                        exitSelectionMode()
                                        if (onRequestDeletePlaylists != null) {
                                            onRequestDeletePlaylists(snapshot)
                                        } else {
                                            snapshot.forEach { onDeletePlaylist(it.id) }
                                        }
                                    }
                                }
                            },
                            moreActions = selectionMoreActions,
                            deleteTestTag = deleteTag,
                            moreTestTag = "library_selection_more_button"
                        )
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
                if (isAnySelectionMode) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = navigationTopSpacing)
                            .padding(vertical = 4.dp)
                            .testTag("library_selection_action_bar"),
                        contentAlignment = Alignment.Center
                    ) {
                        StackedSelectionCount(
                            count = activeSelectionCount,
                            modifier = Modifier.testTag("library_selection_count"),
                            numberTestTag = "library_selection_count_number",
                            labelTestTag = "library_selection_count_label"
                        )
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
                                    animateToTab(0)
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

                BoxWithConstraints(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("library_navigation_container")
                ) {
                    val tabWidth = maxWidth / tabs.size
                    val tabHorizontalPadding = if (tabWidth < 84.dp) 2.dp else 4.dp
                    val fontScale = LocalDensity.current.fontScale.coerceAtLeast(1f)
                    val effectiveTabWidthDp = (tabWidth - tabHorizontalPadding * 2).value.coerceAtLeast(1f)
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
                    val fractionalPage = (pagerState.currentPage + pagerState.currentPageOffsetFraction)
                        .coerceIn(0f, tabs.lastIndex.toFloat())
                    val indicatorOffsetX = tabWidth * fractionalPage + indicatorInset

                    Column(modifier = Modifier.fillMaxWidth()) {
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
                                                onClick = { animateToTab(idx) }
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
                    HorizontalPager(
                        state = pagerState,
                        beyondViewportPageCount = 0,
                        modifier = Modifier
                            .fillMaxSize()
                            .testTag("library_horizontal_pager")
                    ) { tabIndex ->
                        when (tabIndex) {
                            0 -> Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .testTag("library_tab_content_songs")
                            ) {
                                SongsTabContent(
                                    songs = songs,
                                    listState = songsListState,
                                    currentSongId = currentSongId,
                                    isScanning = isScanning,
                                    selectedFilter = selectedFilter,
                                    onSelectFilter = onSelectFilter,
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
                                    onPlayNext = onPlayNext,
                                    onAddToQueue = onAddToQueue,
                                    isSelectionMode = isSongSelectionMode,
                                    selectedSongIds = selectedSongIds,
                                    onStartSelection = { songId ->
                                        selectionModeTab = 0
                                        selectedSongIds = SongSelectionLogic.startSelection(selectedSongIds, songId)
                                    },
                                    onToggleSelection = { songId ->
                                        selectedSongIds = SongSelectionLogic.toggleSelection(selectedSongIds, songId)
                                    },
                                    onToggleSelectAll = {
                                        selectedSongIds = SongSelectionLogic.toggleSelectAll(
                                            current = selectedSongIds,
                                            allKeys = songs.map { it.id }
                                        )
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
                                    listState = playlistsListState,
                                    bottomContentPadding = bottomContentPadding,
                                    onCreatePlaylist = onRequestCreatePlaylist,
                                    onOpenPlaylist = onOpenPlaylist,
                                    onPlayPlaylist = onPlayPlaylist,
                                    onRenamePlaylist = onRenamePlaylist,
                                    onRequestDeletePlaylist = { pl ->
                                        if (onRequestDeletePlaylists != null) {
                                            onRequestDeletePlaylists(listOf(pl))
                                        } else {
                                            onDeletePlaylist(pl.id)
                                        }
                                    },
                                    isSelectionMode = isPlaylistSelectionMode,
                                    selectedPlaylistIds = selectedPlaylistIds,
                                    onStartPlaylistSelection = { id ->
                                        selectionModeTab = 1
                                        selectedPlaylistIds = selectedPlaylistIds + id
                                    },
                                    onTogglePlaylistSelection = { id ->
                                        selectedPlaylistIds = if (id in selectedPlaylistIds) {
                                            selectedPlaylistIds - id
                                        } else {
                                            selectedPlaylistIds + id
                                        }
                                    },
                                    onToggleSelectAll = {
                                        selectedPlaylistIds = SongSelectionLogic.toggleSelectAll(
                                            current = selectedPlaylistIds,
                                            allKeys = playlists.map { it.id }
                                        )
                                    }
                                )
                            }
                            2 -> Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .testTag("library_tab_content_albums")
                            ) {
                                AlbumsTabContent(
                                    albums = albums,
                                    listState = albumsListState,
                                    bottomContentPadding = bottomContentPadding,
                                    onOpenAlbum = onOpenAlbum,
                                    isSelectionMode = isAlbumSelectionMode,
                                    selectedAlbumNames = selectedAlbumNames,
                                    onStartAlbumSelection = { name ->
                                        selectionModeTab = 2
                                        selectedAlbumNames = selectedAlbumNames + name
                                    },
                                    onToggleAlbumSelection = { name ->
                                        selectedAlbumNames = if (name in selectedAlbumNames) {
                                            selectedAlbumNames - name
                                        } else {
                                            selectedAlbumNames + name
                                        }
                                    },
                                    onToggleSelectAll = {
                                        selectedAlbumNames = SongSelectionLogic.toggleSelectAll(
                                            current = selectedAlbumNames,
                                            allKeys = albums.map { it.name }
                                        )
                                    }
                                )
                            }
                            3 -> Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .testTag("library_tab_content_folders")
                            ) {
                                FoldersTabContent(
                                    folders = folders,
                                    displayed = displayedFolders,
                                    listState = foldersListState,
                                    showHiddenFolders = showHiddenFolders,
                                    bottomContentPadding = bottomContentPadding,
                                    onAddCustomFolder = onAddCustomFolder,
                                    onToggleShowHiddenFolders = onToggleShowHiddenFolders,
                                    onToggleFolderHidden = onToggleFolderHidden,
                                    onOpenFolder = onOpenFolder,
                                    isSelectionMode = isFolderSelectionMode,
                                    selectedFolderPaths = selectedFolderPaths,
                                    onStartFolderSelection = { path ->
                                        selectionModeTab = 3
                                        selectedFolderPaths = selectedFolderPaths + path
                                    },
                                    onToggleFolderSelection = { path ->
                                        selectedFolderPaths = if (path in selectedFolderPaths) {
                                            selectedFolderPaths - path
                                        } else {
                                            selectedFolderPaths + path
                                        }
                                    },
                                    onToggleSelectAll = {
                                        selectedFolderPaths = SongSelectionLogic.toggleSelectAll(
                                            current = selectedFolderPaths,
                                            allKeys = displayedFolders.map { it.path }
                                        )
                                    }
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
    listState: LazyListState,
    currentSongId: Long?,
    isScanning: Boolean,
    selectedFilter: LibraryFilter,
    onSelectFilter: (LibraryFilter) -> Unit,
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
    onPlayNext: ((Song) -> Unit)?,
    onAddToQueue: ((List<Song>) -> Unit)?,
    isSelectionMode: Boolean,
    selectedSongIds: Set<Long>,
    onStartSelection: (Long) -> Unit,
    onToggleSelection: (Long) -> Unit,
    onToggleSelectAll: () -> Unit
) {
    var sortMenuOpen by remember { mutableStateOf(false) }
    val songFilters = remember {
        listOf(
            Triple(LibraryFilter.ALL, "All", "songs_filter_all"),
            Triple(LibraryFilter.FAVORITES, "Favourite", "songs_filter_favourite"),
            Triple(LibraryFilter.RECENTLY_ADDED, "Recent Added", "songs_filter_recent_added")
        )
    }
    val selectAllState = remember(selectedSongIds, songs) {
        val visibleSelected = songs.count { it.id in selectedSongIds }
        SongSelectionLogic.computeSelectAllState(visibleSelected, songs.size)
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(68.dp)
                .padding(horizontal = 16.dp)
                .testTag("library_songs_sort_bar"),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .horizontalScroll(rememberScrollState())
                    .testTag("songs_filter_row"),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                songFilters.forEach { (filter, label, tag) ->
                    val isActive = selectedFilter == filter
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = if (isActive) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
                        },
                        border = BorderStroke(
                            width = 1.dp,
                            color = if (isActive) {
                                MaterialTheme.colorScheme.primary.copy(alpha = 0.65f)
                            } else {
                                Color.Transparent
                            }
                        ),
                        modifier = Modifier
                            .height(34.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .clickable { onSelectFilter(filter) }
                            .semantics { selected = isActive }
                            .testTag(tag)
                    ) {
                        Box(
                            modifier = Modifier.padding(horizontal = 11.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelMedium.copy(
                                    fontWeight = if (isActive) FontWeight.SemiBold else FontWeight.Medium
                                ),
                                color = if (isActive) {
                                    MaterialTheme.colorScheme.onPrimaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.width(6.dp))

            if (isSelectionMode) {
                SelectAllCircleButton(
                    state = selectAllState,
                    onClick = onToggleSelectAll,
                    enabled = songs.isNotEmpty(),
                    modifier = Modifier.testTag("library_selection_select_all_button")
                )
            } else {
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
        }

        if (songs.isEmpty()) {
            val emptyMessage = when {
                isScanning -> "Scanning music library…"
                selectedFilter == LibraryFilter.FAVORITES -> "No favourite songs yet."
                selectedFilter == LibraryFilter.RECENTLY_ADDED -> "No recently added songs found."
                else -> "No songs found."
            }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(bottom = bottomContentPadding),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = emptyMessage,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 32.dp)
                )
            }
        } else {
            LazyColumn(
                state = listState,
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
                        onPlayNext = onPlayNext?.let { cb -> { cb(song) } },
                        onAddToQueue = onAddToQueue?.let { cb -> { cb(listOf(song)) } },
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

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun AlbumsTabContent(
    albums: List<Album>,
    listState: LazyListState,
    bottomContentPadding: Dp,
    onOpenAlbum: (Album) -> Unit,
    isSelectionMode: Boolean,
    selectedAlbumNames: Set<String>,
    onStartAlbumSelection: (String) -> Unit,
    onToggleAlbumSelection: (String) -> Unit,
    onToggleSelectAll: () -> Unit
) {
    val selectAllState = remember(selectedAlbumNames, albums) {
        val visibleSelected = albums.count { it.name in selectedAlbumNames }
        SongSelectionLogic.computeSelectAllState(visibleSelected, albums.size)
    }

    if (albums.isEmpty()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(bottom = bottomContentPadding),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = "No albums found.",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(horizontal = 32.dp)
            )
        }
        return
    }

    Column(modifier = Modifier.fillMaxSize()) {
        if (isSelectionMode) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .padding(horizontal = 16.dp)
                    .testTag("library_albums_selection_bar"),
                contentAlignment = Alignment.CenterEnd
            ) {
                SelectAllCircleButton(
                    state = selectAllState,
                    onClick = onToggleSelectAll,
                    modifier = Modifier.testTag("library_selection_select_all_button")
                )
            }
        }

        LazyColumn(
            state = listState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .testTag("library_albums_list"),
            contentPadding = PaddingValues(top = 6.dp, bottom = bottomContentPadding)
        ) {
            items(albums, key = { it.name }) { album ->
                val isSelected = album.name in selectedAlbumNames
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            if (isSelected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                            else Color.Transparent
                        )
                        .combinedClickable(
                            onClick = {
                                if (isSelectionMode) onToggleAlbumSelection(album.name)
                                else onOpenAlbum(album)
                            },
                            onLongClick = {
                                if (isSelectionMode) onToggleAlbumSelection(album.name)
                                else onStartAlbumSelection(album.name)
                            }
                        )
                        .padding(horizontal = 16.dp, vertical = 10.dp)
                        .testTag("album_item_${album.name}"),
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
                    if (isSelectionMode) {
                        Spacer(modifier = Modifier.width(8.dp))
                        Box(
                            modifier = Modifier.size(48.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = if (isSelected) Icons.Default.CheckCircle else Icons.Default.RadioButtonUnchecked,
                                contentDescription = if (isSelected) "Selected" else "Not selected",
                                tint = if (isSelected) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FoldersTabContent(
    folders: List<MusicFolder>,
    displayed: List<MusicFolder>,
    listState: LazyListState,
    showHiddenFolders: Boolean,
    bottomContentPadding: Dp,
    onAddCustomFolder: () -> Unit,
    onToggleShowHiddenFolders: () -> Unit,
    onToggleFolderHidden: (MusicFolder) -> Unit,
    onOpenFolder: (MusicFolder) -> Unit,
    isSelectionMode: Boolean,
    selectedFolderPaths: Set<String>,
    onStartFolderSelection: (String) -> Unit,
    onToggleFolderSelection: (String) -> Unit,
    onToggleSelectAll: () -> Unit
) {
    val hiddenCount = folders.count { it.isHidden }
    val selectAllState = remember(selectedFolderPaths, displayed) {
        val visibleSelected = displayed.count { it.path in selectedFolderPaths }
        SongSelectionLogic.computeSelectAllState(visibleSelected, displayed.size)
    }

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

            Spacer(modifier = Modifier.weight(1f))

            if (isSelectionMode) {
                SelectAllCircleButton(
                    state = selectAllState,
                    onClick = onToggleSelectAll,
                    enabled = displayed.isNotEmpty(),
                    modifier = Modifier.testTag("library_selection_select_all_button")
                )
            }
        }

        if (displayed.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(bottom = bottomContentPadding),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "No music folders found.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 32.dp)
                )
            }
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = bottomContentPadding)
            ) {
                items(displayed, key = { it.path }) { folder ->
                    val isSelected = folder.path in selectedFolderPaths
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(
                                if (isSelected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                                else Color.Transparent
                            )
                            .combinedClickable(
                                onClick = {
                                    if (isSelectionMode) onToggleFolderSelection(folder.path)
                                    else onOpenFolder(folder)
                                },
                                onLongClick = {
                                    if (isSelectionMode) onToggleFolderSelection(folder.path)
                                    else onStartFolderSelection(folder.path)
                                }
                            )
                            .padding(horizontal = 16.dp, vertical = 10.dp)
                            .testTag("folder_item_${folder.name}"),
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
                        if (isSelectionMode) {
                            Spacer(modifier = Modifier.width(8.dp))
                            Box(
                                modifier = Modifier.size(48.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = if (isSelected) Icons.Default.CheckCircle else Icons.Default.RadioButtonUnchecked,
                                    contentDescription = if (isSelected) "Selected" else "Not selected",
                                    tint = if (isSelected) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        } else {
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
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PlaylistsTabContent(
    playlists: List<Playlist>,
    listState: LazyListState,
    bottomContentPadding: Dp,
    onCreatePlaylist: () -> Unit,
    onOpenPlaylist: (Playlist) -> Unit,
    onPlayPlaylist: ((Playlist) -> Unit)?,
    onRenamePlaylist: ((Playlist) -> Unit)?,
    onRequestDeletePlaylist: (Playlist) -> Unit,
    isSelectionMode: Boolean,
    selectedPlaylistIds: Set<Long>,
    onStartPlaylistSelection: (Long) -> Unit,
    onTogglePlaylistSelection: (Long) -> Unit,
    onToggleSelectAll: () -> Unit
) {
    val selectAllState = remember(selectedPlaylistIds, playlists) {
        val visibleSelected = playlists.count { it.id in selectedPlaylistIds }
        SongSelectionLogic.computeSelectAllState(visibleSelected, playlists.size)
    }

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

            Spacer(modifier = Modifier.weight(1f))

            if (isSelectionMode) {
                SelectAllCircleButton(
                    state = selectAllState,
                    onClick = onToggleSelectAll,
                    enabled = playlists.isNotEmpty(),
                    modifier = Modifier.testTag("library_selection_select_all_button")
                )
            }
        }

        if (playlists.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(bottom = bottomContentPadding),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "No playlists created.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 32.dp)
                )
            }
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = bottomContentPadding)
            ) {
                items(playlists, key = { it.id }) { playlist ->
                    val isSelected = playlist.id in selectedPlaylistIds
                    var menuExpanded by remember(playlist.id) { mutableStateOf(false) }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(
                                if (isSelected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                                else Color.Transparent
                            )
                            .combinedClickable(
                                onClick = {
                                    if (isSelectionMode) onTogglePlaylistSelection(playlist.id)
                                    else onOpenPlaylist(playlist)
                                },
                                onLongClick = {
                                    if (isSelectionMode) onTogglePlaylistSelection(playlist.id)
                                    else onStartPlaylistSelection(playlist.id)
                                }
                            )
                            .padding(horizontal = 16.dp, vertical = 12.dp)
                            .testTag("playlist_item_${playlist.id}"),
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
                        if (isSelectionMode) {
                            Spacer(modifier = Modifier.width(8.dp))
                            Box(
                                modifier = Modifier.size(48.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = if (isSelected) Icons.Default.CheckCircle else Icons.Default.RadioButtonUnchecked,
                                    contentDescription = if (isSelected) "Selected" else "Not selected",
                                    tint = if (isSelected) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        } else {
                            Box {
                                IconButton(
                                    onClick = { menuExpanded = true },
                                    modifier = Modifier.testTag("playlist_menu_${playlist.id}")
                                ) {
                                    Icon(Icons.Default.MoreVert, contentDescription = "Playlist options")
                                }
                                DropdownMenu(
                                    expanded = menuExpanded,
                                    onDismissRequest = { menuExpanded = false }
                                ) {
                                    if (onPlayPlaylist != null) {
                                        DropdownMenuItem(
                                            text = { Text("Play Playlist") },
                                            onClick = {
                                                menuExpanded = false
                                                onPlayPlaylist(playlist)
                                            }
                                        )
                                    }
                                    if (onRenamePlaylist != null) {
                                        DropdownMenuItem(
                                            text = { Text("Rename Playlist") },
                                            onClick = {
                                                menuExpanded = false
                                                onRenamePlaylist(playlist)
                                            }
                                        )
                                    }
                                    DropdownMenuItem(
                                        text = { Text("Delete Playlist") },
                                        onClick = {
                                            menuExpanded = false
                                            onRequestDeletePlaylist(playlist)
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
