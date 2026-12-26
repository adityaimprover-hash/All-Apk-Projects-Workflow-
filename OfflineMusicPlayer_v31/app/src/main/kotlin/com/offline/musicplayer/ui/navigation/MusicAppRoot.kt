package com.offline.musicplayer.ui.navigation

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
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
import com.offline.musicplayer.ui.components.DeleteSongConfirmationDialog
import com.offline.musicplayer.ui.components.MiniPlayerBar
import com.offline.musicplayer.ui.components.RenamePlaylistDialog
import com.offline.musicplayer.ui.components.SongInfoDialog
import com.offline.musicplayer.ui.screens.CollectionDetailScreen
import com.offline.musicplayer.ui.screens.DecoderDiagnosticsScreen
import com.offline.musicplayer.ui.screens.LibraryHomeScreen
import com.offline.musicplayer.ui.screens.NowPlayingScreen
import com.offline.musicplayer.ui.screens.PlayerThemePickerScreen
import com.offline.musicplayer.ui.screens.PermissionScreen
import com.offline.musicplayer.ui.screens.SettingsScreen
import com.offline.musicplayer.ui.screens.SoundEffectsScreen
import com.offline.musicplayer.ui.screens.SpatialAudioScreen
import com.offline.musicplayer.ui.motion.AppNavTransitions
import com.offline.musicplayer.ui.motion.LocalMotionSettings
import com.offline.musicplayer.ui.motion.LocalNavAnimatedVisibilityScope
import com.offline.musicplayer.ui.motion.LocalSharedTransitionScope
import com.offline.musicplayer.ui.theme.AppWindowInsets
import com.offline.musicplayer.ui.theme.PlayerThemeViewModel
import com.offline.musicplayer.ui.viewmodel.DecoderDiagnosticsViewModel
import com.offline.musicplayer.ui.viewmodel.LibraryEvent
import com.offline.musicplayer.ui.viewmodel.LibraryViewModel
import com.offline.musicplayer.ui.viewmodel.LyricsViewModel
import com.offline.musicplayer.ui.viewmodel.PlaybackViewModel
import com.offline.musicplayer.ui.viewmodel.SoundEffectsViewModel
import com.offline.musicplayer.ui.viewmodel.SpatialAudioViewModel

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun MusicAppRoot(
    libraryViewModel: LibraryViewModel = hiltViewModel(),
    playbackViewModel: PlaybackViewModel = hiltViewModel(),
    playerThemeViewModel: PlayerThemeViewModel = hiltViewModel(),
    lyricsViewModel: LyricsViewModel = hiltViewModel()
) {
    val context = LocalContext.current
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
        if (hasAudioPermission) {
            libraryViewModel.scanLibrary(silent = true)
        }
    }

    AppLifecycleEffects(
        onAppBackgrounded = { libraryViewModel.clearSearch() },
        onAppResumed = {
            val grantedNow = ContextCompat.checkSelfPermission(
                context,
                requiredAudioPermission
            ) == PackageManager.PERMISSION_GRANTED
            if (grantedNow != hasAudioPermission) {
                hasAudioPermission = grantedNow
            }
            if (grantedNow) {
                libraryViewModel.repairMissingArtworkIfNeeded()
            }
        }
    )

    LaunchedEffect(hasAudioPermission) {
        if (hasAudioPermission) {
            libraryViewModel.repairMissingArtworkIfNeeded()
            libraryViewModel.scanLibrary(silent = true)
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
    val albums by libraryViewModel.albums.collectAsStateWithLifecycle()
    val folders by libraryViewModel.folders.collectAsStateWithLifecycle()
    val playlists by libraryViewModel.playlists.collectAsStateWithLifecycle()
    val isSearchActive by libraryViewModel.isSearchActive.collectAsStateWithLifecycle()
    val searchQuery by libraryViewModel.searchQuery.collectAsStateWithLifecycle()
    val sortOrder by libraryViewModel.sortOrder.collectAsStateWithLifecycle()
    val sortDirection by libraryViewModel.sortDirection.collectAsStateWithLifecycle()
    val selectedFilter by libraryViewModel.libraryFilter.collectAsStateWithLifecycle()
    val isScanning by libraryViewModel.isScanning.collectAsStateWithLifecycle()
    val showHiddenFolders by libraryViewModel.showHiddenFolders.collectAsStateWithLifecycle()

    val playbackState by playbackViewModel.playbackState.collectAsStateWithLifecycle()
    val selectedPlayerTheme by playerThemeViewModel.selectedTheme.collectAsStateWithLifecycle()
    val lyricsState by lyricsViewModel.lyricsState.collectAsStateWithLifecycle()
    val lyricsCloudConsent by lyricsViewModel.cloudConsent.collectAsStateWithLifecycle()
    val lyricsBackendUrl by lyricsViewModel.backendUrl.collectAsStateWithLifecycle()
    val lyricsApiKey by lyricsViewModel.apiKey.collectAsStateWithLifecycle()
    val lyricsBackendStatus by lyricsViewModel.backendStatus.collectAsStateWithLifecycle()
    val onDeviceLyricsEnabled by lyricsViewModel.onDeviceEnabled.collectAsStateWithLifecycle()
    val whisperModelState by lyricsViewModel.whisperModelState.collectAsStateWithLifecycle()
    val onDeviceLyricsStatus = when (val st = whisperModelState) {
        is com.offline.musicplayer.lyrics.WhisperModelManager.ModelState.Ready -> "Model ready (offline)"
        is com.offline.musicplayer.lyrics.WhisperModelManager.ModelState.Downloading -> "Downloading model… ${st.percent}%"
        is com.offline.musicplayer.lyrics.WhisperModelManager.ModelState.NotDownloaded -> "Model not downloaded"
        is com.offline.musicplayer.lyrics.WhisperModelManager.ModelState.Failed -> "Model download failed: ${st.message}"
    }

    var infoDialogSong by remember { mutableStateOf<Song?>(null) }
    var deleteDialogSong by remember { mutableStateOf<Song?>(null) }
    var addToPlaylistSong by remember { mutableStateOf<Song?>(null) }
    var showCreatePlaylistDialog by remember { mutableStateOf(false) }
    var renamePlaylistTarget by remember { mutableStateOf<Playlist?>(null) }
    var pendingDeleteSongId by rememberSaveable { mutableStateOf<Long?>(null) }

    val deleteConsentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        val songId = pendingDeleteSongId
        pendingDeleteSongId = null
        if (result.resultCode == Activity.RESULT_OK && songId != null) {
            libraryViewModel.onSongDeletedConfirmed(songId)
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
                    pendingDeleteSongId = event.songId
                    deleteConsentLauncher.launch(IntentSenderRequest.Builder(event.intentSender).build())
                }
                is LibraryEvent.LaunchShareIntent -> {
                    runCatching { context.startActivity(event.intent) }
                        .onFailure { snackbarHostState.showSnackbar("No app available to share audio.") }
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

    val motion = LocalMotionSettings.current
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route
    val showMiniPlayer = currentRoute != "now_playing" &&
        currentRoute != "player_themes" &&
        currentRoute != "settings/decoder_diagnostics" &&
        playbackState.currentSong != null

    SharedTransitionLayout(modifier = Modifier.fillMaxSize()) {
        CompositionLocalProvider(LocalSharedTransitionScope provides this) {
            Scaffold(
                contentWindowInsets = AppWindowInsets.rootScaffold,
                snackbarHost = {
                    SnackbarHost(
                        hostState = snackbarHostState,
                        modifier = if (showMiniPlayer) Modifier else Modifier.navigationBarsPadding()
                    )
                },
                bottomBar = {
                    AnimatedVisibility(
                        visible = showMiniPlayer,
                        enter = AppNavTransitions.miniPlayerEnter(motion),
                        exit = AppNavTransitions.miniPlayerExit(motion)
                    ) {
                        MiniPlayerBar(
                            playbackState = playbackState,
                            onOpenNowPlaying = { navController.navigate("now_playing") },
                            onPlayPause = playbackViewModel::togglePlayPause,
                            onNext = playbackViewModel::next,
                            animatedVisibilityScope = this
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
                        enterTransition = { AppNavTransitions.forwardEnter(motion) },
                        exitTransition = { AppNavTransitions.forwardExit(motion) },
                        popEnterTransition = { AppNavTransitions.backEnter(motion) },
                        popExitTransition = { AppNavTransitions.backExit(motion) }
                    ) {
                        composable(
                            route = "home",
                            exitTransition = {
                                if (targetState.destination.route == "now_playing") {
                                    AppNavTransitions.playerExpandUnderlyingExit(motion)
                                } else {
                                    AppNavTransitions.forwardExit(motion)
                                }
                            },
                            popEnterTransition = {
                                if (initialState.destination.route == "now_playing") {
                                    AppNavTransitions.playerCollapseUnderlyingEnter(motion)
                                } else {
                                    AppNavTransitions.backEnter(motion)
                                }
                            }
                        ) {
                            CompositionLocalProvider(LocalNavAnimatedVisibilityScope provides this) {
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
                            navController.navigate("album/${Uri.encode(album.name)}")
                        },
                        onOpenFolder = { folder ->
                            navController.navigate("folder/${Uri.encode(folder.path)}/${Uri.encode(folder.name)}")
                        },
                        onOpenPlaylist = { playlist ->
                            navController.navigate("playlist/${playlist.id}/${Uri.encode(playlist.name)}")
                        },
                        onRequestCreatePlaylist = { showCreatePlaylistDialog = true },
                        onDeletePlaylist = libraryViewModel::deletePlaylist,
                        onToggleFavorite = libraryViewModel::toggleFavorite,
                        onAddToPlaylist = { addToPlaylistSong = it },
                        onShowSongInfo = { infoDialogSong = it },
                        onShareSong = libraryViewModel::shareSong,
                        onDeleteSong = { deleteDialogSong = it },
                        onOpenSettings = { navController.navigate("settings") },
                        isSearchActive = isSearchActive,
                        onSearchActiveChange = libraryViewModel::onSearchActiveChange,
                        onRenamePlaylist = { renamePlaylistTarget = it }
                    )
                            }
                        }

                composable(
                    route = "album/{name}",
                    arguments = listOf(navArgument("name") { type = NavType.StringType })
                ) { entry ->
                    CompositionLocalProvider(LocalNavAnimatedVisibilityScope provides this) {
                    val albumName = Uri.decode(entry.arguments?.getString("name").orEmpty())
                    val albumSongs by remember(albumName) {
                        libraryViewModel.observeSongsByAlbum(albumName)
                    }.collectAsStateWithLifecycle(initialValue = emptyList())

                    CollectionDetailScreen(
                        title = albumName,
                        subtitle = "No songs in this album.",
                        songs = albumSongs,
                        currentSongId = playbackState.currentSong?.id,
                        onBack = { navController.popBackStack() },
                        onPlaySongs = playbackViewModel::playSongs,
                        onToggleFavorite = libraryViewModel::toggleFavorite,
                        onAddToPlaylist = { addToPlaylistSong = it },
                        onShowInfo = { infoDialogSong = it },
                        onShare = libraryViewModel::shareSong,
                        onDelete = { deleteDialogSong = it },
                        headerArtworkKey = albumName
                    )
                    }
                }

                composable(
                    route = "artist/{name}",
                    arguments = listOf(navArgument("name") { type = NavType.StringType })
                ) { entry ->
                    val artistName = Uri.decode(entry.arguments?.getString("name").orEmpty())
                    val artistSongs by remember(artistName) {
                        libraryViewModel.observeSongsByArtist(artistName)
                    }.collectAsStateWithLifecycle(initialValue = emptyList())

                    CollectionDetailScreen(
                        title = artistName,
                        subtitle = "No songs by this artist.",
                        songs = artistSongs,
                        currentSongId = playbackState.currentSong?.id,
                        onBack = { navController.popBackStack() },
                        onPlaySongs = playbackViewModel::playSongs,
                        onToggleFavorite = libraryViewModel::toggleFavorite,
                        onAddToPlaylist = { addToPlaylistSong = it },
                        onShowInfo = { infoDialogSong = it },
                        onShare = libraryViewModel::shareSong,
                        onDelete = { deleteDialogSong = it }
                    )
                }

                composable(
                    route = "folder/{path}/{name}",
                    arguments = listOf(
                        navArgument("path") { type = NavType.StringType },
                        navArgument("name") { type = NavType.StringType }
                    )
                ) { entry ->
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
                        onBack = { navController.popBackStack() },
                        onPlaySongs = playbackViewModel::playSongs,
                        onToggleFavorite = libraryViewModel::toggleFavorite,
                        onAddToPlaylist = { addToPlaylistSong = it },
                        onShowInfo = { infoDialogSong = it },
                        onShare = libraryViewModel::shareSong,
                        onDelete = { deleteDialogSong = it }
                    )
                }

                composable(
                    route = "playlist/{id}/{name}",
                    arguments = listOf(
                        navArgument("id") { type = NavType.LongType },
                        navArgument("name") { type = NavType.StringType }
                    )
                ) { entry ->
                    val playlistId = entry.arguments?.getLong("id") ?: -1L
                    val playlistName = Uri.decode(entry.arguments?.getString("name").orEmpty())
                    val playlistSongs by remember(playlistId) {
                        libraryViewModel.observeSongsInPlaylist(playlistId)
                    }.collectAsStateWithLifecycle(initialValue = emptyList())

                    CollectionDetailScreen(
                        title = playlistName,
                        subtitle = "This playlist is empty.",
                        songs = playlistSongs,
                        currentSongId = playbackState.currentSong?.id,
                        onBack = { navController.popBackStack() },
                        onPlaySongs = playbackViewModel::playSongs,
                        onToggleFavorite = libraryViewModel::toggleFavorite,
                        onAddToPlaylist = { addToPlaylistSong = it },
                        onShowInfo = { infoDialogSong = it },
                        onShare = libraryViewModel::shareSong,
                        onDelete = { deleteDialogSong = it },
                        onRemoveFromPlaylist = { song ->
                            libraryViewModel.removeSongFromPlaylist(playlistId, song.id)
                        }
                    )
                }

                composable("settings") {
                    SettingsScreen(
                        isScanning = isScanning,
                        onBack = { navController.popBackStack() },
                        onRescanLibrary = { libraryViewModel.scanLibrary(silent = false) },
                        onAddCustomFolder = { folderPickerLauncher.launch(null) },
                        onOpenDecoderDiagnostics = {
                            navController.navigate("settings/decoder_diagnostics")
                        },
                        onOpenSpatialAudio = {
                            navController.navigate("settings/spatial_audio")
                        },
                        onOpenSoundEffects = {
                            navController.navigate("settings/sound_effects")
                        },
                        lyricsCloudConsent = lyricsCloudConsent,
                        lyricsBackendUrl = lyricsBackendUrl,
                        lyricsApiKey = lyricsApiKey,
                        lyricsBackendStatus = lyricsBackendStatus,
                        onLyricsCloudConsentChange = lyricsViewModel::setCloudConsent,
                        onLyricsBackendUrlChange = lyricsViewModel::setBackendUrl,
                        onLyricsApiKeyChange = lyricsViewModel::setApiKey,
                        onLyricsCheckBackend = lyricsViewModel::checkBackendHealth,
                        onDeviceLyricsEnabled = onDeviceLyricsEnabled,
                        onDeviceLyricsStatus = onDeviceLyricsStatus,
                        onDeviceLyricsEnabledChange = lyricsViewModel::setOnDeviceEnabled,
                        onDownloadWhisperModel = lyricsViewModel::downloadWhisperModel
                    )
                }

                composable("settings/sound_effects") {
                    val sfxViewModel: SoundEffectsViewModel = hiltViewModel()
                    val sfxConfig by sfxViewModel.config.collectAsStateWithLifecycle()
                    val sfxDiagnostics by sfxViewModel.diagnostics.collectAsStateWithLifecycle()
                    val spatialConfig by sfxViewModel.spatialConfig.collectAsStateWithLifecycle()
                    val sfxAbResults by sfxViewModel.abResults.collectAsStateWithLifecycle()
                    val sfxAbRunning by sfxViewModel.isRunningAbTest.collectAsStateWithLifecycle()

                    SoundEffectsScreen(
                        config = sfxConfig,
                        spatialConfig = spatialConfig,
                        diagnostics = sfxDiagnostics,
                        onBack = { navController.popBackStack() },
                        onMasterEnabledChange = sfxViewModel::setMasterEnabled,
                        onAbBypassDryChange = sfxViewModel::setAbBypassDry,
                        onConcertHallEnabledChange = sfxViewModel::setConcertHallEnabled,
                        onConcertHallIntensityChange = sfxViewModel::setConcertHallIntensity,
                        onConcertHallDecayChange = sfxViewModel::setConcertHallDecay,
                        onConcertHallRoomSizeChange = sfxViewModel::setConcertHallRoomSize,
                        onConcertHallWetMixChange = sfxViewModel::setConcertHallWetMix,
                        onStudioRoomEnabledChange = sfxViewModel::setStudioRoomEnabled,
                        onStudioRoomIntensityChange = sfxViewModel::setStudioRoomIntensity,
                        onStudioRoomAmbienceChange = sfxViewModel::setStudioRoomAmbience,
                        onLargeRoomEnabledChange = sfxViewModel::setLargeRoomEnabled,
                        onLargeRoomIntensityChange = sfxViewModel::setLargeRoomIntensity,
                        onLargeRoomDimensionsChange = sfxViewModel::setLargeRoomDimensions,
                        onLargeRoomDecayChange = sfxViewModel::setLargeRoomDecay,
                        onTubeAmpEnabledChange = sfxViewModel::setTubeAmpEnabled,
                        onTubeAmpIntensityChange = sfxViewModel::setTubeAmpIntensity,
                        onTubeAmpWarmthChange = sfxViewModel::setTubeAmpWarmth,
                        onClarityEnabledChange = sfxViewModel::setClarityEnabled,
                        onClarityIntensityChange = sfxViewModel::setClarityIntensity,
                        onClarityPresenceChange = sfxViewModel::setClarityPresence,
                        onBassBoostEnabledChange = sfxViewModel::setBassBoostEnabled,
                        onBassBoostIntensityChange = sfxViewModel::setBassBoostIntensity,
                        onBassBoostDepthChange = sfxViewModel::setBassBoostDepth,
                        onVirtualSurroundEnabledChange = sfxViewModel::setVirtualSurroundEnabled,
                        onVirtualSurroundIntensityChange = sfxViewModel::setVirtualSurroundIntensity,
                        onVirtualSurroundWidthChange = sfxViewModel::setVirtualSurroundWidth,
                        onResetEffect = sfxViewModel::resetEffect,
                        onResetAll = sfxViewModel::resetAll,
                        abResults = sfxAbResults,
                        isRunningAbTest = sfxAbRunning,
                        onRunAbVerification = sfxViewModel::runAbVerification
                    )
                }

                composable("settings/spatial_audio") {
                    val spatialViewModel: SpatialAudioViewModel = hiltViewModel()
                    val spatialConfig by spatialViewModel.config.collectAsStateWithLifecycle()
                    val outputRoute by spatialViewModel.outputRoute.collectAsStateWithLifecycle()
                    val nativeActive by spatialViewModel.nativeEngineActive.collectAsStateWithLifecycle()
                    val spatialDiagnostics by spatialViewModel.diagnostics.collectAsStateWithLifecycle()
                    val abResults by spatialViewModel.abResults.collectAsStateWithLifecycle()
                    val isRunningAb by spatialViewModel.isRunningAbTest.collectAsStateWithLifecycle()

                    SpatialAudioScreen(
                        config = spatialConfig,
                        outputRoute = outputRoute,
                        nativeEngineActive = nativeActive,
                        onBack = { navController.popBackStack() },
                        onToggleEnabled = spatialViewModel::setEnabled,
                        onSelectMode = spatialViewModel::selectMode,
                        onSpatialIntensityChange = spatialViewModel::setSpatialIntensity,
                        onStereoWidthChange = spatialViewModel::setStereoWidth,
                        onSurroundDepthChange = spatialViewModel::setSurroundDepth,
                        onFrontRearPositionChange = spatialViewModel::setFrontRearPosition,
                        onRoomSizeChange = spatialViewModel::setRoomSize,
                        onEarlyReflectionChange = spatialViewModel::setEarlyReflection,
                        onBassEnhancementChange = spatialViewModel::setBassEnhancement,
                        onCrossfeedChange = spatialViewModel::setCrossfeed,
                        onSelectPreset = spatialViewModel::applyPreset,
                        onResetToDefault = spatialViewModel::resetToDefault,
                        diagnostics = spatialDiagnostics,
                        abResults = abResults,
                        isRunningAbTest = isRunningAb,
                        onRunAbSelfTest = spatialViewModel::runAbSelfTest
                    )
                }

                composable("settings/decoder_diagnostics") {
                    val diagnosticsViewModel: DecoderDiagnosticsViewModel = hiltViewModel()
                    val diagnosticsState by diagnosticsViewModel.uiState.collectAsStateWithLifecycle()

                    DecoderDiagnosticsScreen(
                        state = diagnosticsState,
                        onBack = { navController.popBackStack() },
                        onRefresh = diagnosticsViewModel::refreshEnvironment,
                        onClearResults = diagnosticsViewModel::clearResults,
                        onRunAllTests = diagnosticsViewModel::runAllTests,
                        onRunSingleTest = diagnosticsViewModel::runSingleFormatTest,
                        onRunSingleTestWithUri = diagnosticsViewModel::runSingleFormatTestWithFile
                    )
                }

                composable(
                    route = "now_playing",
                    enterTransition = { AppNavTransitions.playerExpandEnter(motion) },
                    exitTransition = {
                        if (targetState.destination.route == "player_themes") {
                            AppNavTransitions.playerExpandUnderlyingExit(motion)
                        } else {
                            AppNavTransitions.playerCollapseExit(motion)
                        }
                    },
                    popEnterTransition = { AppNavTransitions.playerCollapseUnderlyingEnter(motion) },
                    popExitTransition = { AppNavTransitions.playerCollapseExit(motion) }
                ) {
                    CompositionLocalProvider(LocalNavAnimatedVisibilityScope provides this) {
                        NowPlayingScreen(
                            playbackState = playbackState,
                            onBack = { navController.popBackStack() },
                            onPlayPause = playbackViewModel::togglePlayPause,
                            onNext = playbackViewModel::next,
                            onPrevious = playbackViewModel::previous,
                            onSeek = playbackViewModel::seekTo,
                            onToggleShuffle = playbackViewModel::toggleShuffle,
                            onCycleRepeat = playbackViewModel::cycleRepeatMode,
                            onToggleFavorite = libraryViewModel::toggleFavorite,
                            onShowSongInfo = { infoDialogSong = it },
                            selectedTheme = selectedPlayerTheme,
                            onOpenThemePicker = { navController.navigate("player_themes") },
                            lyricsState = lyricsState
                        )
                    }
                }

                composable(
                    route = "player_themes",
                    enterTransition = { AppNavTransitions.modalEnter(motion) },
                    exitTransition = { AppNavTransitions.modalExit(motion) },
                    popEnterTransition = { AppNavTransitions.modalEnter(motion) },
                    popExitTransition = { AppNavTransitions.modalExit(motion) }
                ) {
                    CompositionLocalProvider(LocalNavAnimatedVisibilityScope provides this) {
                        PlayerThemePickerScreen(
                            selectedTheme = selectedPlayerTheme,
                            playbackState = playbackState,
                            onApplyTheme = { theme ->
                                playerThemeViewModel.selectTheme(theme)
                                navController.popBackStack()
                            },
                            onBack = { navController.popBackStack() }
                        )
                    }
                }
            }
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

    if (showCreatePlaylistDialog) {
        CreatePlaylistDialog(
            onConfirm = { name ->
                libraryViewModel.createPlaylist(name)
                showCreatePlaylistDialog = false
            },
            onDismiss = { showCreatePlaylistDialog = false }
        )
    }

    renamePlaylistTarget?.let { playlist ->
        RenamePlaylistDialog(
            playlist = playlist,
            onConfirm = { newName ->
                libraryViewModel.renamePlaylist(playlist.id, newName)
                renamePlaylistTarget = null
            },
            onDismiss = { renamePlaylistTarget = null }
        )
    }
}

/**
 * Production Activity lifecycle observer shared by [MusicAppRoot] and Activity lifecycle tests:
 * - Invokes [onAppBackgrounded] on `ON_STOP` ONLY when the Activity is genuinely leaving the
 *   foreground (`!activity.isChangingConfigurations`), preserving state across screen rotation.
 * - Invokes [onAppResumed] on `ON_RESUME` to re-check permissions and trigger lightweight artwork checks.
 */
@Composable
fun AppLifecycleEffects(
    onAppBackgrounded: () -> Unit,
    onAppResumed: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, context, onAppBackgrounded, onAppResumed) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_STOP -> {
                    val isConfigChange = (context as? Activity)?.isChangingConfigurations == true
                    if (!isConfigChange) {
                        onAppBackgrounded()
                    }
                }
                Lifecycle.Event.ON_RESUME -> {
                    onAppResumed()
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
}
