package com.offline.musicplayer.ui.navigation

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.offline.musicplayer.core.model.Playlist
import com.offline.musicplayer.core.model.Song
import com.offline.musicplayer.ui.components.AddToPlaylistDialog
import com.offline.musicplayer.ui.components.CreatePlaylistDialog
import com.offline.musicplayer.ui.components.DeletePlaylistsConfirmationDialog
import com.offline.musicplayer.ui.components.DeleteSongConfirmationDialog
import com.offline.musicplayer.ui.components.DeleteSongsConfirmationDialog
import com.offline.musicplayer.ui.components.MiniPlayerBar
import com.offline.musicplayer.ui.components.PlaybackQueueSheet
import com.offline.musicplayer.ui.components.RenamePlaylistDialog
import com.offline.musicplayer.ui.components.SongInfoDialog
import com.offline.musicplayer.ui.screens.CollectionDetailScreen
import com.offline.musicplayer.ui.screens.DecoderDiagnosticsScreen
import com.offline.musicplayer.ui.screens.LibraryHomeScreen
import com.offline.musicplayer.ui.screens.NowPlayingScreen
import com.offline.musicplayer.ui.screens.PermissionScreen
import com.offline.musicplayer.ui.screens.PlayerThemePickerScreen
import com.offline.musicplayer.ui.screens.SettingsScreen
import com.offline.musicplayer.ui.theme.AppSettingsViewModel
import com.offline.musicplayer.ui.theme.AppWindowInsets
import com.offline.musicplayer.ui.theme.PlayerThemeViewModel
import com.offline.musicplayer.ui.viewmodel.DecoderDiagnosticsViewModel
import com.offline.musicplayer.ui.viewmodel.LibraryEvent
import com.offline.musicplayer.ui.viewmodel.LibraryViewModel
import com.offline.musicplayer.ui.viewmodel.PlaybackViewModel

@Composable
fun MusicAppRoot(
    libraryViewModel: LibraryViewModel = hiltViewModel(),
    playbackViewModel: PlaybackViewModel = hiltViewModel(),
    playerThemeViewModel: PlayerThemeViewModel = hiltViewModel(),
    appSettingsViewModel: AppSettingsViewModel = hiltViewModel()
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val requiredAudioPermission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        Manifest.permission.READ_MEDIA_AUDIO
    } else {
        Manifest.permission.READ_EXTERNAL_STORAGE
    }

    var hasAudioPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, requiredAudioPermission) == PackageManager.PERMISSION_GRANTED
        )
    }

    DisposableEffect(lifecycleOwner, context, requiredAudioPermission) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val grantedNow = ContextCompat.checkSelfPermission(
                    context,
                    requiredAudioPermission
                ) == PackageManager.PERMISSION_GRANTED
                if (grantedNow != hasAudioPermission) {
                    hasAudioPermission = grantedNow
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val permissionsToRequest = remember {
        buildList {
            add(requiredAudioPermission)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                add(Manifest.permission.POST_NOTIFICATIONS)
            }
        }.toTypedArray()
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        hasAudioPermission = grants[requiredAudioPermission] == true ||
            ContextCompat.checkSelfPermission(context, requiredAudioPermission) == PackageManager.PERMISSION_GRANTED
    }

    val appSettings by appSettingsViewModel.settings.collectAsStateWithLifecycle()

    LaunchedEffect(appSettings.restartTrackThresholdMs) {
        playbackViewModel.setRestartTrackThresholdMs(appSettings.restartTrackThresholdMs)
    }

    LaunchedEffect(hasAudioPermission) {
        if (hasAudioPermission) {
            libraryViewModel.scanLibraryOnLaunch(autoScanEnabled = appSettings.autoScanOnLaunch)
            playbackViewModel.restoreLastPlaybackIfEnabled(enabled = appSettings.restorePlaybackOnLaunch)
        }
    }

    if (!hasAudioPermission) {
        PermissionScreen(
            onRequestPermission = { permissionLauncher.launch(permissionsToRequest) }
        )
        return
    }

    val navController = rememberNavController()
    val snackbarHostState = remember { SnackbarHostState() }

    val songs by libraryViewModel.songs.collectAsStateWithLifecycle()
    val favorites by libraryViewModel.favorites.collectAsStateWithLifecycle()
    val albums by libraryViewModel.albums.collectAsStateWithLifecycle()
    val folders by libraryViewModel.folders.collectAsStateWithLifecycle()
    val customFolders by libraryViewModel.customFolders.collectAsStateWithLifecycle()
    val playlists by libraryViewModel.playlists.collectAsStateWithLifecycle()
    val searchQuery by libraryViewModel.searchQuery.collectAsStateWithLifecycle()
    val sortOrder by libraryViewModel.sortOrder.collectAsStateWithLifecycle()
    val sortDirection by libraryViewModel.sortDirection.collectAsStateWithLifecycle()
    val selectedFilter by libraryViewModel.libraryFilter.collectAsStateWithLifecycle()
    val isScanning by libraryViewModel.isScanning.collectAsStateWithLifecycle()
    val showHiddenFolders by libraryViewModel.showHiddenFolders.collectAsStateWithLifecycle()

    val playbackState by playbackViewModel.playbackState.collectAsStateWithLifecycle()
    val selectedPlayerTheme by playerThemeViewModel.selectedTheme.collectAsStateWithLifecycle()

    var infoDialogSong by remember { mutableStateOf<Song?>(null) }
    var deleteDialogSong by remember { mutableStateOf<Song?>(null) }
    var deleteDialogSongs by remember { mutableStateOf<List<Song>>(emptyList()) }
    var addToPlaylistSong by remember { mutableStateOf<Song?>(null) }
    var addToPlaylistSongs by remember { mutableStateOf<List<Song>>(emptyList()) }
    var showCreatePlaylistDialog by remember { mutableStateOf(false) }
    var renameDialogPlaylist by remember { mutableStateOf<Playlist?>(null) }
    var deleteDialogPlaylists by remember { mutableStateOf<List<Playlist>>(emptyList()) }
    var showQueueSheet by remember { mutableStateOf(false) }
    var pendingDeleteSongId by remember { mutableStateOf<Long?>(null) }
    var pendingDeleteSongIds by remember { mutableStateOf<List<Long>>(emptyList()) }

    val deleteConsentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        val songId = pendingDeleteSongId
        val songIds = pendingDeleteSongIds
        pendingDeleteSongId = null
        pendingDeleteSongIds = emptyList()
        if (result.resultCode == Activity.RESULT_OK) {
            when {
                songIds.isNotEmpty() -> libraryViewModel.onSongsDeletedConfirmed(songIds)
                songId != null -> libraryViewModel.onSongDeletedConfirmed(songId)
            }
        }
    }

    val folderPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            libraryViewModel.addCustomFolder(uri)
        }
    }

    LaunchedEffect(Unit) {
        libraryViewModel.events.collect { event ->
            when (event) {
                is LibraryEvent.ShowMessage -> snackbarHostState.showSnackbar(event.message)
                is LibraryEvent.RequestDeleteConsent -> {
                    pendingDeleteSongIds = emptyList()
                    pendingDeleteSongId = event.songId
                    deleteConsentLauncher.launch(IntentSenderRequest.Builder(event.intentSender).build())
                }
                is LibraryEvent.RequestBatchDeleteConsent -> {
                    pendingDeleteSongId = null
                    pendingDeleteSongIds = event.songIds
                    deleteConsentLauncher.launch(IntentSenderRequest.Builder(event.intentSender).build())
                }
                is LibraryEvent.LaunchShareIntent -> {
                    try {
                        context.startActivity(event.intent)
                    } catch (_: Exception) {
                        snackbarHostState.showSnackbar("Unable to share selected audio files.")
                    }
                }
            }
        }
    }

    LaunchedEffect(playbackState.errorMessage) {
        val err = playbackState.errorMessage
        if (!err.isNullOrBlank()) {
            snackbarHostState.showSnackbar(err)
            playbackViewModel.clearError()
        }
    }

    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentEntryId = backStackEntry?.id
    val currentRoute = backStackEntry?.destination?.route
    val showMiniPlayer = currentRoute != "now_playing" &&
        currentRoute != "player_themes" &&
        currentRoute != "settings/decoder_diagnostics" &&
        playbackState.currentSong != null

    LaunchedEffect(currentEntryId) {
        infoDialogSong = null
        deleteDialogSong = null
        deleteDialogSongs = emptyList()
        addToPlaylistSong = null
        addToPlaylistSongs = emptyList()
        renameDialogPlaylist = null
        deleteDialogPlaylists = emptyList()
        showQueueSheet = false
    }

    Scaffold(
        contentWindowInsets = AppWindowInsets.rootScaffold,
        snackbarHost = {
            SnackbarHost(
                hostState = snackbarHostState,
                modifier = if (showMiniPlayer) Modifier else Modifier.navigationBarsPadding()
            )
        },
        bottomBar = {
            if (showMiniPlayer) {
                MiniPlayerBar(
                    playbackState = playbackState,
                    onOpenNowPlaying = {
                        if (currentRoute != "now_playing") {
                            navController.navigate("now_playing") {
                                launchSingleTop = true
                            }
                        }
                    },
                    onPrevious = playbackViewModel::previous,
                    onPlayPause = playbackViewModel::togglePlayPause,
                    onNext = playbackViewModel::next
                )
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .consumeWindowInsets(innerPadding)
        ) {
            NavHost(
                navController = navController,
                startDestination = "home",
                enterTransition = { AppNavTransitions.enterTransition() },
                exitTransition = { AppNavTransitions.exitTransition() },
                popEnterTransition = { AppNavTransitions.popEnterTransition() },
                popExitTransition = { AppNavTransitions.popExitTransition() }
            ) {
                composable("home") { entry ->
                    val isHomeActive = entry.rememberIsActiveDestination(currentEntryId)
                    LibraryHomeScreen(
                        songs = songs,
                        albums = albums,
                        folders = folders,
                        playlists = playlists,
                        currentSongId = playbackState.currentSong?.id,
                        searchQuery = searchQuery,
                        sortOrder = sortOrder,
                        sortDirection = sortDirection,
                        selectedFilter = selectedFilter,
                        isScanning = isScanning,
                        showHiddenFolders = showHiddenFolders,
                        onSearchQueryChange = libraryViewModel::onSearchQueryChange,
                        onSelectSort = libraryViewModel::onSelectSort,
                        onSelectFilter = libraryViewModel::onSelectFilter,
                        onRescan = { libraryViewModel.scanLibrary(silent = false) },
                        onAddCustomFolder = { folderPickerLauncher.launch(null) },
                        onToggleShowHiddenFolders = libraryViewModel::toggleShowHiddenFolders,
                        onToggleFolderHidden = libraryViewModel::toggleFolderHidden,
                        onPlaySongs = playbackViewModel::playSongs,
                        onOpenAlbum = { album ->
                            if (isHomeActive) {
                                navController.navigate("album/${Uri.encode(album.name)}") {
                                    launchSingleTop = true
                                }
                            }
                        },
                        onOpenFolder = { folder ->
                            if (isHomeActive) {
                                navController.navigate("folder/${Uri.encode(folder.path)}/${Uri.encode(folder.name)}") {
                                    launchSingleTop = true
                                }
                            }
                        },
                        onOpenPlaylist = { playlist ->
                            if (isHomeActive) {
                                navController.navigate("playlist/${playlist.id}/${Uri.encode(playlist.name)}") {
                                    launchSingleTop = true
                                }
                            }
                        },
                        onRequestCreatePlaylist = {
                            if (isHomeActive) showCreatePlaylistDialog = true
                        },
                        onDeletePlaylist = libraryViewModel::deletePlaylist,
                        onToggleFavorite = libraryViewModel::toggleFavorite,
                        onAddToPlaylist = { song ->
                            if (isHomeActive) addToPlaylistSong = song
                        },
                        onShowSongInfo = { song ->
                            if (isHomeActive) infoDialogSong = song
                        },
                        onShareSong = libraryViewModel::shareSong,
                        onDeleteSong = { song ->
                            if (isHomeActive) deleteDialogSong = song
                        },
                        onOpenSettings = {
                            if (isHomeActive) {
                                navController.navigate("settings") {
                                    launchSingleTop = true
                                }
                            }
                        },
                        onAddSongsToPlaylist = { selected ->
                            if (isHomeActive && selected.isNotEmpty()) addToPlaylistSongs = selected
                        },
                        onSetSongsFavorite = { selected, isFavorite ->
                            if (isHomeActive && selected.isNotEmpty()) {
                                libraryViewModel.setFavoriteForSongs(selected, isFavorite)
                            }
                        },
                        onShareSongs = { selected ->
                            if (isHomeActive && selected.isNotEmpty()) {
                                libraryViewModel.shareSongs(selected)
                            }
                        },
                        onDeleteSongs = { selected ->
                            if (isHomeActive && selected.isNotEmpty()) deleteDialogSongs = selected
                        },
                        onPlayNext = libraryViewModel::playNext,
                        onAddToQueue = libraryViewModel::addToQueue,
                        favoritesCount = favorites.size,
                        onOpenFavorites = {
                            if (isHomeActive) {
                                navController.navigate("favorites") {
                                    launchSingleTop = true
                                }
                            }
                        },
                        onPlayPlaylist = { playlist ->
                            if (isHomeActive) libraryViewModel.playPlaylist(playlist.id)
                        },
                        onRenamePlaylist = { playlist ->
                            if (isHomeActive) renameDialogPlaylist = playlist
                        },
                        onRequestDeletePlaylists = { selected ->
                            if (isHomeActive && selected.isNotEmpty()) deleteDialogPlaylists = selected
                        },
                        onPlayAlbums = { selected ->
                            if (isHomeActive && selected.isNotEmpty()) libraryViewModel.playAlbums(selected)
                        },
                        onAddAlbumsToPlaylist = { selected ->
                            if (isHomeActive && selected.isNotEmpty()) {
                                libraryViewModel.resolveSongsForAlbums(selected) { resolved ->
                                    addToPlaylistSongs = resolved
                                }
                            }
                        },
                        onSetFoldersHidden = { selected, hidden ->
                            if (isHomeActive && selected.isNotEmpty()) {
                                libraryViewModel.setFoldersHidden(selected, hidden)
                            }
                        }
                    )
                }

                composable("favorites") { entry ->
                    val isActive = entry.rememberIsActiveDestination(currentEntryId)
                    CollectionDetailScreen(
                        title = "Favorites",
                        subtitle = "No favorite songs yet. Mark songs as favorites to see them here.",
                        songs = favorites,
                        currentSongId = playbackState.currentSong?.id,
                        onBack = { if (isActive) navController.popBackStack() },
                        onPlaySongs = playbackViewModel::playSongs,
                        onToggleFavorite = libraryViewModel::toggleFavorite,
                        onAddToPlaylist = { song -> if (isActive) addToPlaylistSong = song },
                        onShowInfo = { song -> if (isActive) infoDialogSong = song },
                        onShare = libraryViewModel::shareSong,
                        onDelete = { song -> if (isActive) deleteDialogSong = song },
                        onPlayNext = libraryViewModel::playNext,
                        onAddToQueue = libraryViewModel::addToQueue,
                        onAddSongsToPlaylist = { selected -> if (isActive) addToPlaylistSongs = selected },
                        onSetSongsFavorite = { selected, fav ->
                            if (isActive) libraryViewModel.setFavoriteForSongs(selected, fav)
                        },
                        onShareSongs = libraryViewModel::shareSongs,
                        onDeleteSongs = { selected -> if (isActive) deleteDialogSongs = selected }
                    )
                }

                composable(
                    route = "album/{name}",
                    arguments = listOf(navArgument("name") { type = NavType.StringType })
                ) { entry ->
                    val isActive = entry.rememberIsActiveDestination(currentEntryId)
                    val albumName = Uri.decode(entry.arguments?.getString("name").orEmpty())
                    val albumSongs by remember(albumName) {
                        libraryViewModel.observeSongsByAlbum(albumName)
                    }.collectAsStateWithLifecycle(initialValue = emptyList())

                    CollectionDetailScreen(
                        title = albumName,
                        subtitle = "No songs in this album.",
                        songs = albumSongs,
                        currentSongId = playbackState.currentSong?.id,
                        onBack = { if (isActive) navController.popBackStack() },
                        onPlaySongs = playbackViewModel::playSongs,
                        onToggleFavorite = libraryViewModel::toggleFavorite,
                        onAddToPlaylist = { song -> if (isActive) addToPlaylistSong = song },
                        onShowInfo = { song -> if (isActive) infoDialogSong = song },
                        onShare = libraryViewModel::shareSong,
                        onDelete = { song -> if (isActive) deleteDialogSong = song },
                        onPlayNext = libraryViewModel::playNext,
                        onAddToQueue = libraryViewModel::addToQueue,
                        onAddSongsToPlaylist = { selected -> if (isActive) addToPlaylistSongs = selected },
                        onSetSongsFavorite = { selected, fav ->
                            if (isActive) libraryViewModel.setFavoriteForSongs(selected, fav)
                        },
                        onShareSongs = libraryViewModel::shareSongs,
                        onDeleteSongs = { selected -> if (isActive) deleteDialogSongs = selected }
                    )
                }

                composable(
                    route = "artist/{name}",
                    arguments = listOf(navArgument("name") { type = NavType.StringType })
                ) { entry ->
                    val isActive = entry.rememberIsActiveDestination(currentEntryId)
                    val artistName = Uri.decode(entry.arguments?.getString("name").orEmpty())
                    val artistSongs by remember(artistName) {
                        libraryViewModel.observeSongsByArtist(artistName)
                    }.collectAsStateWithLifecycle(initialValue = emptyList())

                    CollectionDetailScreen(
                        title = artistName,
                        subtitle = "No songs by this artist.",
                        songs = artistSongs,
                        currentSongId = playbackState.currentSong?.id,
                        onBack = { if (isActive) navController.popBackStack() },
                        onPlaySongs = playbackViewModel::playSongs,
                        onToggleFavorite = libraryViewModel::toggleFavorite,
                        onAddToPlaylist = { song -> if (isActive) addToPlaylistSong = song },
                        onShowInfo = { song -> if (isActive) infoDialogSong = song },
                        onShare = libraryViewModel::shareSong,
                        onDelete = { song -> if (isActive) deleteDialogSong = song },
                        onPlayNext = libraryViewModel::playNext,
                        onAddToQueue = libraryViewModel::addToQueue,
                        onAddSongsToPlaylist = { selected -> if (isActive) addToPlaylistSongs = selected },
                        onSetSongsFavorite = { selected, fav ->
                            if (isActive) libraryViewModel.setFavoriteForSongs(selected, fav)
                        },
                        onShareSongs = libraryViewModel::shareSongs,
                        onDeleteSongs = { selected -> if (isActive) deleteDialogSongs = selected }
                    )
                }

                composable(
                    route = "folder/{path}/{name}",
                    arguments = listOf(
                        navArgument("path") { type = NavType.StringType },
                        navArgument("name") { type = NavType.StringType }
                    )
                ) { entry ->
                    val isActive = entry.rememberIsActiveDestination(currentEntryId)
                    val folderPath = Uri.decode(entry.arguments?.getString("path").orEmpty())
                    val folderName = Uri.decode(entry.arguments?.getString("name").orEmpty())
                    val folderSongs by remember(folderPath) {
                        libraryViewModel.observeSongsByFolder(folderPath)
                    }.collectAsStateWithLifecycle(initialValue = emptyList())

                    CollectionDetailScreen(
                        title = folderName,
                        subtitle = "No audio files in this folder.",
                        songs = folderSongs,
                        currentSongId = playbackState.currentSong?.id,
                        onBack = { if (isActive) navController.popBackStack() },
                        onPlaySongs = playbackViewModel::playSongs,
                        onToggleFavorite = libraryViewModel::toggleFavorite,
                        onAddToPlaylist = { song -> if (isActive) addToPlaylistSong = song },
                        onShowInfo = { song -> if (isActive) infoDialogSong = song },
                        onShare = libraryViewModel::shareSong,
                        onDelete = { song -> if (isActive) deleteDialogSong = song },
                        onPlayNext = libraryViewModel::playNext,
                        onAddToQueue = libraryViewModel::addToQueue,
                        onAddSongsToPlaylist = { selected -> if (isActive) addToPlaylistSongs = selected },
                        onSetSongsFavorite = { selected, fav ->
                            if (isActive) libraryViewModel.setFavoriteForSongs(selected, fav)
                        },
                        onShareSongs = libraryViewModel::shareSongs,
                        onDeleteSongs = { selected -> if (isActive) deleteDialogSongs = selected }
                    )
                }

                composable(
                    route = "playlist/{id}/{name}",
                    arguments = listOf(
                        navArgument("id") { type = NavType.LongType },
                        navArgument("name") { type = NavType.StringType }
                    )
                ) { entry ->
                    val isActive = entry.rememberIsActiveDestination(currentEntryId)
                    val playlistId = entry.arguments?.getLong("id") ?: -1L
                    val fallbackName = Uri.decode(entry.arguments?.getString("name").orEmpty())
                    val currentPlaylist = playlists.firstOrNull { it.id == playlistId }
                    val livePlaylistName = currentPlaylist?.name ?: fallbackName
                    val playlistSongs by remember(playlistId) {
                        libraryViewModel.observeSongsInPlaylist(playlistId)
                    }.collectAsStateWithLifecycle(initialValue = emptyList())

                    CollectionDetailScreen(
                        title = livePlaylistName,
                        subtitle = "This playlist is empty.",
                        songs = playlistSongs,
                        currentSongId = playbackState.currentSong?.id,
                        onBack = { if (isActive) navController.popBackStack() },
                        onPlaySongs = playbackViewModel::playSongs,
                        onToggleFavorite = libraryViewModel::toggleFavorite,
                        onAddToPlaylist = { song -> if (isActive) addToPlaylistSong = song },
                        onShowInfo = { song -> if (isActive) infoDialogSong = song },
                        onShare = libraryViewModel::shareSong,
                        onDelete = { song -> if (isActive) deleteDialogSong = song },
                        onRemoveFromPlaylist = { song ->
                            libraryViewModel.removeSongFromPlaylist(playlistId, song.id)
                        },
                        onPlayNext = libraryViewModel::playNext,
                        onAddToQueue = libraryViewModel::addToQueue,
                        onAddSongsToPlaylist = { selected -> if (isActive) addToPlaylistSongs = selected },
                        onSetSongsFavorite = { selected, fav ->
                            if (isActive) libraryViewModel.setFavoriteForSongs(selected, fav)
                        },
                        onShareSongs = libraryViewModel::shareSongs,
                        onDeleteSongs = { selected -> if (isActive) deleteDialogSongs = selected },
                        onRemoveSongsFromPlaylist = { selected ->
                            libraryViewModel.removeSongsFromPlaylist(playlistId, selected.map { it.id })
                        },
                        onRenameCollection = {
                            if (isActive) {
                                renameDialogPlaylist = currentPlaylist ?: Playlist(
                                    id = playlistId,
                                    name = livePlaylistName,
                                    songCount = playlistSongs.size,
                                    createdAtMs = 0L
                                )
                            }
                        },
                        onReorderSongs = { orderedIds ->
                            libraryViewModel.reorderPlaylistSongs(playlistId, orderedIds)
                        }
                    )
                }

                composable("settings") { entry ->
                    val isActive = entry.rememberIsActiveDestination(currentEntryId)
                    SettingsScreen(
                        isScanning = isScanning,
                        onBack = { if (isActive) navController.popBackStack() },
                        onRescanLibrary = { libraryViewModel.scanLibrary(silent = false) },
                        onAddCustomFolder = { folderPickerLauncher.launch(null) },
                        onOpenDecoderDiagnostics = {
                            if (isActive) {
                                navController.navigate("settings/decoder_diagnostics") {
                                    launchSingleTop = true
                                }
                            }
                        },
                        appSettings = appSettings,
                        selectedPlayerTheme = selectedPlayerTheme,
                        customFolders = customFolders,
                        onSelectAppThemeMode = appSettingsViewModel::setThemeMode,
                        onOpenPlayerThemePicker = {
                            if (isActive) {
                                navController.navigate("player_themes") {
                                    launchSingleTop = true
                                }
                            }
                        },
                        onSetAutoScanOnLaunch = appSettingsViewModel::setAutoScanOnLaunch,
                        onSetRestorePlaybackOnLaunch = appSettingsViewModel::setRestorePlaybackOnLaunch,
                        onSetRestartTrackThresholdSec = appSettingsViewModel::setRestartTrackThresholdSec,
                        onRemoveCustomFolder = libraryViewModel::removeCustomFolder,
                        onClearArtworkCache = libraryViewModel::clearArtworkCache
                    )
                }

                composable("settings/decoder_diagnostics") { entry ->
                    val isActive = entry.rememberIsActiveDestination(currentEntryId)
                    val diagnosticsViewModel: DecoderDiagnosticsViewModel = hiltViewModel()
                    val diagnosticsState by diagnosticsViewModel.uiState.collectAsStateWithLifecycle()

                    DecoderDiagnosticsScreen(
                        state = diagnosticsState,
                        onBack = { if (isActive) navController.popBackStack() },
                        onRefresh = diagnosticsViewModel::refreshEnvironment,
                        onClearResults = diagnosticsViewModel::clearResults,
                        onRunAllTests = diagnosticsViewModel::runAllTests,
                        onRunSingleTest = diagnosticsViewModel::runSingleFormatTest,
                        onRunSingleTestWithUri = diagnosticsViewModel::runSingleFormatTestWithFile
                    )
                }

                composable("now_playing") { entry ->
                    val isNowPlayingActive = entry.rememberIsActiveDestination(currentEntryId)
                    NowPlayingScreen(
                        playbackState = playbackState,
                        onBack = {
                            if (isNowPlayingActive) {
                                navController.popBackStack()
                            }
                        },
                        onPlayPause = playbackViewModel::togglePlayPause,
                        onNext = playbackViewModel::next,
                        onPrevious = playbackViewModel::previous,
                        onSeek = playbackViewModel::seekTo,
                        onToggleShuffle = playbackViewModel::toggleShuffle,
                        onCycleRepeat = playbackViewModel::cycleRepeatMode,
                        onToggleFavorite = libraryViewModel::toggleFavorite,
                        onShowSongInfo = { song ->
                            if (isNowPlayingActive) {
                                infoDialogSong = song
                            }
                        },
                        selectedTheme = selectedPlayerTheme,
                        onOpenThemePicker = {
                            if (isNowPlayingActive) {
                                navController.navigate("player_themes") {
                                    launchSingleTop = true
                                }
                            }
                        },
                        onOpenQueue = {
                            if (isNowPlayingActive) {
                                showQueueSheet = true
                            }
                        },
                        isInteractive = isNowPlayingActive
                    )
                }

                composable("player_themes") { entry ->
                    val isActive = entry.rememberIsActiveDestination(currentEntryId)
                    PlayerThemePickerScreen(
                        selectedTheme = selectedPlayerTheme,
                        playbackState = playbackState,
                        onApplyTheme = { theme ->
                            playerThemeViewModel.selectTheme(theme)
                            if (isActive) navController.popBackStack()
                        },
                        onBack = { if (isActive) navController.popBackStack() }
                    )
                }
            }
        }
    }

    infoDialogSong?.let { song ->
        SongInfoDialog(song = song, onDismiss = { infoDialogSong = null })
    }

    deleteDialogSong?.let { song ->
        DeleteSongConfirmationDialog(
            song = song,
            onConfirm = {
                deleteDialogSong = null
                libraryViewModel.confirmDeleteSong(song)
            },
            onDismiss = { deleteDialogSong = null }
        )
    }

    if (deleteDialogSongs.isNotEmpty()) {
        val toDelete = deleteDialogSongs
        DeleteSongsConfirmationDialog(
            songs = toDelete,
            onConfirm = {
                deleteDialogSongs = emptyList()
                libraryViewModel.confirmDeleteSongs(toDelete)
            },
            onDismiss = { deleteDialogSongs = emptyList() }
        )
    }

    addToPlaylistSong?.let { song ->
        AddToPlaylistDialog(
            playlists = playlists,
            onSelectPlaylist = { playlistId ->
                libraryViewModel.addSongToPlaylist(playlistId, song.id)
                addToPlaylistSong = null
            },
            onCreateNewPlaylist = { name ->
                libraryViewModel.createPlaylist(name)
            },
            onDismiss = { addToPlaylistSong = null }
        )
    }

    if (addToPlaylistSongs.isNotEmpty()) {
        val toAdd = addToPlaylistSongs
        val title = if (toAdd.size == 1) "Add to Playlist" else "Add ${toAdd.size} Songs to Playlist"
        AddToPlaylistDialog(
            playlists = playlists,
            onSelectPlaylist = { playlistId ->
                libraryViewModel.addSongsToPlaylist(playlistId, toAdd.map { it.id })
                addToPlaylistSongs = emptyList()
            },
            onCreateNewPlaylist = { name ->
                libraryViewModel.createPlaylist(name)
            },
            onDismiss = { addToPlaylistSongs = emptyList() },
            title = title
        )
    }

    if (showCreatePlaylistDialog) {
        CreatePlaylistDialog(
            onConfirm = { name ->
                libraryViewModel.createPlaylist(name)
                showCreatePlaylistDialog = false
            },
            onDismiss = { showCreatePlaylistDialog = false }
        )
    }

    renameDialogPlaylist?.let { playlist ->
        RenamePlaylistDialog(
            initialName = playlist.name,
            onConfirm = { newName ->
                renameDialogPlaylist = null
                libraryViewModel.renamePlaylist(playlist.id, newName)
            },
            onDismiss = { renameDialogPlaylist = null }
        )
    }

    if (deleteDialogPlaylists.isNotEmpty()) {
        val toDelete = deleteDialogPlaylists
        DeletePlaylistsConfirmationDialog(
            playlists = toDelete,
            onConfirm = {
                deleteDialogPlaylists = emptyList()
                libraryViewModel.deletePlaylists(toDelete)
            },
            onDismiss = { deleteDialogPlaylists = emptyList() }
        )
    }

    if (showQueueSheet) {
        PlaybackQueueSheet(
            playbackState = playbackState,
            onDismiss = { showQueueSheet = false },
            onSkipToIndex = playbackViewModel::skipToQueueIndex,
            onRemoveAt = playbackViewModel::removeFromQueueAt,
            onMoveItem = playbackViewModel::moveQueueItem,
            onClearQueue = playbackViewModel::clearQueue
        )
    }
}

internal object AppNavTransitions {
    fun enterTransition(): EnterTransition = fadeIn(animationSpec = tween(180))
    fun exitTransition(): ExitTransition = ExitTransition.None
    fun popEnterTransition(): EnterTransition = EnterTransition.None
    fun popExitTransition(): ExitTransition = ExitTransition.None
}

internal fun shouldAcceptDestinationAction(
    isResumed: Boolean,
    entryId: String,
    currentEntryId: String?
): Boolean = isResumed && currentEntryId != null && entryId == currentEntryId

@Composable
private fun NavBackStackEntry.rememberIsActiveDestination(currentEntryId: String?): Boolean {
    var isResumed by remember(this) {
        mutableStateOf(lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
    }
    DisposableEffect(this) {
        val observer = LifecycleEventObserver { _, _ ->
            isResumed = lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    return shouldAcceptDestinationAction(
        isResumed = isResumed,
        entryId = id,
        currentEntryId = currentEntryId
    )
}
