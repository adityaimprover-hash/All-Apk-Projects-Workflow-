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
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Album
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.QueueMusic
import androidx.compose.material.icons.filled.RadioButtonUnchecked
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
import androidx.compose.material3.HorizontalDivider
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
    onDeleteSongs: (List<Song>) -> Unit = {},
    onPlayNext: ((Song) -> Unit)? = null,
    onAddToQueue: ((List<Song>) -> Unit)? = null,
    favoritesCount: Int = 0,
    onOpenFavorites: (() -> Unit)? = null,
    onPlayPlaylist: ((Playlist) -> Unit)? = null,
    onRenamePlaylist: ((Playlist) -> Unit)? = null,
    onRequestDeletePlaylists: ((List<Playlist>) -> Unit)? = null,
    onPlayAlbums: ((List<Album>) -> Unit)? = null,
    onAddAlbumsToPlaylist: ((List<Album>) -> Unit)? = null,
    onSetFoldersHidden: ((List<MusicFolder>, Boolean) -> Unit)? = null
) {
    // Final 4-tab primary navigation order: 0 = Songs, 1 = Playlists, 2 = Albums, 3 = Folders
    val tabs = listOf("Songs", "Playlists", "Albums", "Folders")
    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    var searchActive by rememberSaveable { mutableStateOf(false) }

    // Per-tab multi-selection state (automatically cleared on tab switch and pruned on data change)
    var selectedSongIds by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var selectedPlaylistIds by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var selectedAlbumNames by remember { mutableStateOf<Set<String>>(emptySet()) }
    var selectedFolderPaths by remember { mutableStateOf<Set<String>>(emptySet()) }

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

    val isSongSelectionMode = selectedTab == 0 && selectedSongIds.isNotEmpty()
    val isPlaylistSelectionMode = selectedTab == 1 && selectedPlaylistIds.isNotEmpty()
    val isAlbumSelectionMode = selectedTab == 2 && selectedAlbumNames.isNotEmpty()
    val isFolderSelectionMode = selectedTab == 3 && selectedFolderPaths.isNotEmpty()
    val isAnySelectionMode = isSongSelectionMode || isPlaylistSelectionMode || isAlbumSelectionMode || isFolderSelectionMode

    val activeSelectionCount = when {
        isSongSelectionMode -> selectedSongs.size
        isPlaylistSelectionMode -> selectedPlaylists.size
        isAlbumSelectionMode -> selectedAlbums.size
        isFolderSelectionMode -> selectedFolders.size
        else -> 0
    }

    fun clearAllSelections() {
        selectedSongIds = emptySet()
        selectedPlaylistIds = emptySet()
        selectedAlbumNames = emptySet()
        selectedFolderPaths = emptySet()
    }

    val layoutDirection = LocalLayoutDirection.current
    val refreshRotation = remember { Animatable(0f) }

    LaunchedEffect(songs) {
        if (selectedSongIds.isNotEmpty()) {
            val pruned = SongSelectionLogic.pruneSelection(selectedSongIds, songs)
            if (pruned != selectedSongIds) selectedSongIds = pruned
        }
    }

    LaunchedEffect(playlists) {
        if (selectedPlaylistIds.isNotEmpty()) {
            val valid = playlists.map { it.id }.toSet()
            val pruned = selectedPlaylistIds.filterTo(LinkedHashSet()) { it in valid }
            if (pruned != selectedPlaylistIds) selectedPlaylistIds = pruned
        }
    }

    LaunchedEffect(albums) {
        if (selectedAlbumNames.isNotEmpty()) {
            val valid = albums.map { it.name }.toSet()
            val pruned = selectedAlbumNames.filterTo(LinkedHashSet()) { it in valid }
            if (pruned != selectedAlbumNames) selectedAlbumNames = pruned
        }
    }

    LaunchedEffect(displayedFolders) {
        if (selectedFolderPaths.isNotEmpty()) {
            val valid = displayedFolders.map { it.path }.toSet()
            val pruned = selectedFolderPaths.filterTo(LinkedHashSet()) { it in valid }
            if (pruned != selectedFolderPaths) selectedFolderPaths = pruned
        }
    }

    LaunchedEffect(selectedTab) {
        clearAllSelections()
    }

    BackHandler(enabled = isAnySelectionMode || searchActive) {
        when {
            isAnySelectionMode -> clearAllSelections()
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

    Scaffold(
        contentWindowInsets = AppWindowInsets.screenContent,
        topBar = {
            TopAppBar(
                modifier = Modifier.testTag("library_top_bar"),
                windowInsets = AppWindowInsets.topBar,
                navigationIcon = {
                    if (isAnySelectionMode) {
                        IconButton(
                            onClick = { clearAllSelections() },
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
                    if (isAnySelectionMode) {
                        Text(
                            text = "$activeSelectionCount selected",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.testTag("library_selection_count")
                        )
                    } else if (searchActive) {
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
                },
                actions = {
                    if (isAnySelectionMode) {
                        IconButton(
                            onClick = {
                                when {
                                    isSongSelectionMode -> selectedSongIds = SongSelectionLogic.selectAll(songs)
                                    isPlaylistSelectionMode -> selectedPlaylistIds = playlists.mapTo(LinkedHashSet()) { it.id }
                                    isAlbumSelectionMode -> selectedAlbumNames = albums.mapTo(LinkedHashSet()) { it.name }
                                    isFolderSelectionMode -> selectedFolderPaths = displayedFolders.mapTo(LinkedHashSet()) { it.path }
                                }
                            },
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
                if (isAnySelectionMode) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(navigationTopSpacing)
                            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
                            .padding(horizontal = 8.dp)
                            .testTag("library_selection_action_bar"),
                        horizontalArrangement = if (isSongSelectionMode) Arrangement.SpaceEvenly else Arrangement.spacedBy(8.dp, Alignment.End),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        when {
                            isSongSelectionMode -> {
                                val addToFavorites = SongSelectionLogic.shouldAddToFavorites(selectedSongs)
                                if (onAddToQueue != null) {
                                    IconButton(
                                        onClick = {
                                            if (selectedSongs.isNotEmpty()) {
                                                val snapshot = selectedSongs
                                                clearAllSelections()
                                                onAddToQueue(snapshot)
                                            }
                                        },
                                        modifier = Modifier.testTag("library_selection_queue_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Filled.QueueMusic,
                                            contentDescription = "Add selected to queue"
                                        )
                                    }
                                }

                                IconButton(
                                    onClick = {
                                        if (selectedSongs.isNotEmpty()) {
                                            val snapshot = selectedSongs
                                            clearAllSelections()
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
                                            clearAllSelections()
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
                                            clearAllSelections()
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
                            isPlaylistSelectionMode -> {
                                IconButton(
                                    onClick = {
                                        if (selectedPlaylists.isNotEmpty()) {
                                            val snapshot = selectedPlaylists
                                            clearAllSelections()
                                            if (onRequestDeletePlaylists != null) {
                                                onRequestDeletePlaylists(snapshot)
                                            } else {
                                                snapshot.forEach { onDeletePlaylist(it.id) }
                                            }
                                        }
                                    },
                                    modifier = Modifier.testTag("library_selection_delete_playlists_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Delete,
                                        contentDescription = "Delete selected playlists"
                                    )
                                }
                            }
                            isAlbumSelectionMode -> {
                                if (onPlayAlbums != null) {
                                    IconButton(
                                        onClick = {
                                            if (selectedAlbums.isNotEmpty()) {
                                                val snapshot = selectedAlbums
                                                clearAllSelections()
                                                onPlayAlbums(snapshot)
                                            }
                                        },
                                        modifier = Modifier.testTag("library_selection_play_albums_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.PlayArrow,
                                            contentDescription = "Play selected albums"
                                        )
                                    }
                                }
                                if (onAddAlbumsToPlaylist != null) {
                                    IconButton(
                                        onClick = {
                                            if (selectedAlbums.isNotEmpty()) {
                                                val snapshot = selectedAlbums
                                                clearAllSelections()
                                                onAddAlbumsToPlaylist(snapshot)
                                            }
                                        },
                                        modifier = Modifier.testTag("library_selection_albums_playlist_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Filled.PlaylistAdd,
                                            contentDescription = "Add selected albums to playlist"
                                        )
                                    }
                                }
                            }
                            isFolderSelectionMode -> {
                                val shouldHide = selectedFolders.any { !it.isHidden }
                                IconButton(
                                    onClick = {
                                        if (selectedFolders.isNotEmpty()) {
                                            val snapshot = selectedFolders
                                            clearAllSelections()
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
                                    },
                                    modifier = Modifier.testTag("library_selection_toggle_folders_hidden_button")
                                ) {
                                    Icon(
                                        imageVector = if (shouldHide) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                        contentDescription = if (shouldHide) "Hide selected folders" else "Unhide selected folders"
                                    )
                                }
                            }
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
                                    onPlayNext = onPlayNext,
                                    onAddToQueue = onAddToQueue,
                                    isSelectionMode = isSongSelectionMode,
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
                                    favoritesCount = favoritesCount,
                                    onOpenFavorites = onOpenFavorites,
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
                                    onTogglePlaylistSelection = { id ->
                                        selectedPlaylistIds = if (id in selectedPlaylistIds) {
                                            selectedPlaylistIds - id
                                        } else {
                                            selectedPlaylistIds + id
                                        }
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
                                    bottomContentPadding = bottomContentPadding,
                                    onOpenAlbum = onOpenAlbum,
                                    isSelectionMode = isAlbumSelectionMode,
                                    selectedAlbumNames = selectedAlbumNames,
                                    onToggleAlbumSelection = { name ->
                                        selectedAlbumNames = if (name in selectedAlbumNames) {
                                            selectedAlbumNames - name
                                        } else {
                                            selectedAlbumNames + name
                                        }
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
                                    showHiddenFolders = showHiddenFolders,
                                    bottomContentPadding = bottomContentPadding,
                                    onAddCustomFolder = onAddCustomFolder,
                                    onToggleShowHiddenFolders = onToggleShowHiddenFolders,
                                    onToggleFolderHidden = onToggleFolderHidden,
                                    onOpenFolder = onOpenFolder,
                                    isSelectionMode = isFolderSelectionMode,
                                    selectedFolderPaths = selectedFolderPaths,
                                    onToggleFolderSelection = { path ->
                                        selectedFolderPaths = if (path in selectedFolderPaths) {
                                            selectedFolderPaths - path
                                        } else {
                                            selectedFolderPaths + path
                                        }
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
    onPlayNext: ((Song) -> Unit)?,
    onAddToQueue: ((List<Song>) -> Unit)?,
    isSelectionMode: Boolean,
    selectedSongIds: Set<Long>,
    onStartSelection: (Long) -> Unit,
    onToggleSelection: (Long) -> Unit
) {
    var sortMenuOpen by remember { mutableStateOf(false) }

    Column(modifier = Modifier.fillMaxSize()) {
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
                Text(if (isScanning) "Scanning music library…" else "No songs found.", color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = 32.dp))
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
    bottomContentPadding: Dp,
    onOpenAlbum: (Album) -> Unit,
    isSelectionMode: Boolean,
    selectedAlbumNames: Set<String>,
    onToggleAlbumSelection: (String) -> Unit
) {
    if (albums.isEmpty()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(bottom = bottomContentPadding),
            contentAlignment = Alignment.Center
        ) {
            Text("No albums found.", color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = 32.dp))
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
                        onLongClick = { onToggleAlbumSelection(album.name) }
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

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FoldersTabContent(
    folders: List<MusicFolder>,
    displayed: List<MusicFolder>,
    showHiddenFolders: Boolean,
    bottomContentPadding: Dp,
    onAddCustomFolder: () -> Unit,
    onToggleShowHiddenFolders: () -> Unit,
    onToggleFolderHidden: (MusicFolder) -> Unit,
    onOpenFolder: (MusicFolder) -> Unit,
    isSelectionMode: Boolean,
    selectedFolderPaths: Set<String>,
    onToggleFolderSelection: (String) -> Unit
) {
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
                Text("No music folders found.", color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = 32.dp))
            }
        } else {
            LazyColumn(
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
                                onLongClick = { onToggleFolderSelection(folder.path) }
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
    favoritesCount: Int,
    onOpenFavorites: (() -> Unit)?,
    bottomContentPadding: Dp,
    onCreatePlaylist: () -> Unit,
    onOpenPlaylist: (Playlist) -> Unit,
    onPlayPlaylist: ((Playlist) -> Unit)?,
    onRenamePlaylist: ((Playlist) -> Unit)?,
    onRequestDeletePlaylist: (Playlist) -> Unit,
    isSelectionMode: Boolean,
    selectedPlaylistIds: Set<Long>,
    onTogglePlaylistSelection: (Long) -> Unit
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

        if (onOpenFavorites != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(enabled = !isSelectionMode, onClick = onOpenFavorites)
                    .padding(horizontal = 16.dp, vertical = 12.dp)
                    .testTag("library_favorites_entry"),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Default.Favorite,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Favorites",
                        style = MaterialTheme.typography.bodyLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = if (favoritesCount == 1) "1 song" else "$favoritesCount songs",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Icon(
                    imageVector = Icons.Default.ChevronRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
        }

        if (playlists.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(bottom = bottomContentPadding),
                contentAlignment = Alignment.Center
            ) {
                Text("No playlists created.", color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = 32.dp))
            }
        } else {
            LazyColumn(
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
                                onLongClick = { onTogglePlaylistSelection(playlist.id) }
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
