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
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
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
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import com.offline.musicplayer.core.model.PlaybackState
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
import com.offline.musicplayer.ui.motion.LocalNavAnimatedVisibilityScope
import com.offline.musicplayer.ui.motion.LocalReducedMotion
import com.offline.musicplayer.ui.motion.LocalSharedTransitionScope
import com.offline.musicplayer.ui.motion.Motion3DNavTransitions
import com.offline.musicplayer.ui.motion.MotionSpecs
import com.offline.musicplayer.ui.motion.PredictiveBack3DContainer
import com.offline.musicplayer.ui.motion.Screen3DEnterDirection
import com.offline.musicplayer.ui.motion.backgroundDepthRecession
import com.offline.musicplayer.ui.theme.AppWindowInsets
import com.offline.musicplayer.ui.theme.PlayerThemeViewModel
import com.offline.musicplayer.ui.viewmodel.DecoderDiagnosticsViewModel
import com.offline.musicplayer.ui.viewmodel.LibraryEvent
import com.offline.musicplayer.ui.viewmodel.LibraryViewModel
import com.offline.musicplayer.ui.viewmodel.PlaybackViewModel
import com.offline.musicplayer.ui.viewmodel.SoundEffectsViewModel
import com.offline.musicplayer.ui.viewmodel.SpatialAudioViewModel

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun MusicAppRoot(
    libraryViewModel: LibraryViewModel = hiltViewModel(),
    playbackViewModel: PlaybackViewModel = hiltViewModel(),
    playerThemeViewModel: PlayerThemeViewModel = hiltViewModel()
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

    // Scope playback updates narrowly so 250ms positionMs ticks NEVER recompose root NavHost,
    // Library lists, Settings, Sound Effects, Spatial Audio, or active Predictive Back gestures!
    val miniPlaybackState by remember(playbackViewModel) {
        playbackViewModel.playbackState
            .map { state ->
                PlaybackState(
                    currentSong = state.currentSong,
                    isPlaying = state.isPlaying
                )
            }
            .distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = PlaybackState())
    val playbackError by remember(playbackViewModel) {
        playbackViewModel.playbackState
            .map { it.errorMessage }
            .distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = null)
    val selectedPlayerTheme by playerThemeViewModel.selectedTheme.collectAsStateWithLifecycle()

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

    LaunchedEffect(playbackError) {
        val err = playbackError
        if (!err.isNullOrBlank()) {
            snackbarHostState.showSnackbar(err)
            playbackViewModel.clearError()
        }
    }

    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route
    val showMiniPlayer = currentRoute != "now_playing" &&
        currentRoute != "player_themes" &&
        currentRoute != "settings/decoder_diagnostics" &&
        miniPlaybackState.currentSong != null

    val reducedMotion = LocalReducedMotion.current

    SharedTransitionLayout {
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
                        enter = slideInVertically(
                            animationSpec = tween(
                                durationMillis = if (reducedMotion) MotionSpecs.REDUCED_MS else MotionSpecs.CARD_MS,
                                easing = MotionSpecs.EmphasizedDecelerate
                            ),
                            initialOffsetY = { it }
                        ) + fadeIn(tween(if (reducedMotion) MotionSpecs.REDUCED_MS else 200)),
                        exit = slideOutVertically(
                            animationSpec = tween(
                                durationMillis = if (reducedMotion) MotionSpecs.REDUCED_MS else 240,
                                easing = MotionSpecs.EmphasizedAccelerate
                            ),
                            targetOffsetY = { it }
                        ) + fadeOut(tween(if (reducedMotion) MotionSpecs.REDUCED_MS else 180))
                    ) {
                        CompositionLocalProvider(LocalNavAnimatedVisibilityScope provides this@AnimatedVisibility) {
                            MiniPlayerBar(
                                playbackState = miniPlaybackState,
                                onOpenNowPlaying = { navController.navigate("now_playing") },
                                onPlayPause = playbackViewModel::togglePlayPause,
                                onNext = playbackViewModel::next
                            )
                        }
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
                        enterTransition = { Motion3DNavTransitions.forwardEnter(reducedMotion) },
                        exitTransition = { Motion3DNavTransitions.forwardExit(reducedMotion) },
                        popEnterTransition = { Motion3DNavTransitions.backPopEnter(reducedMotion) },
                        popExitTransition = { Motion3DNavTransitions.backPopExit(reducedMotion) }
                    ) {
                        composable("home") {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .backgroundDepthRecession(isReceded = currentRoute != null && currentRoute != "home")
                    ) {
                        LibraryHomeScreen(
                        songs = songs,
                        albums = albums,
                        folders = folders,
                        playlists = playlists,
                        currentSongId = miniPlaybackState.currentSong?.id,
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
                    val albumName = Uri.decode(entry.arguments?.getString("name").orEmpty())
                    val albumSongs by remember(albumName) {
                        libraryViewModel.observeSongsByAlbum(albumName)
                    }.collectAsStateWithLifecycle(initialValue = emptyList())

                    PredictiveBack3DContainer(onBack = { navController.popBackStack() }) {
                        CollectionDetailScreen(
                            title = albumName,
                        subtitle = "No songs in this album.",
                        songs = albumSongs,
                        currentSongId = miniPlaybackState.currentSong?.id,
                        onBack = { navController.popBackStack() },
                        onPlaySongs = playbackViewModel::playSongs,
                        onToggleFavorite = libraryViewModel::toggleFavorite,
                        onAddToPlaylist = { addToPlaylistSong = it },
                        onShowInfo = { infoDialogSong = it },
                        onShare = libraryViewModel::shareSong,
                        onDelete = { deleteDialogSong = it }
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

                    PredictiveBack3DContainer(onBack = { navController.popBackStack() }) {
                        CollectionDetailScreen(
                            title = artistName,
                        subtitle = "No songs by this artist.",
                        songs = artistSongs,
                        currentSongId = miniPlaybackState.currentSong?.id,
                        onBack = { navController.popBackStack() },
                        onPlaySongs = playbackViewModel::playSongs,
                        onToggleFavorite = libraryViewModel::toggleFavorite,
                        onAddToPlaylist = { addToPlaylistSong = it },
                        onShowInfo = { infoDialogSong = it },
                        onShare = libraryViewModel::shareSong,
                        onDelete = { deleteDialogSong = it }
                        )
                    }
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

                    PredictiveBack3DContainer(onBack = { navController.popBackStack() }) {
                        CollectionDetailScreen(
                            title = folderName,
                        subtitle = "No audio files in this folder.",
                        songs = folderSongs,
                        currentSongId = miniPlaybackState.currentSong?.id,
                        onBack = { navController.popBackStack() },
                        onPlaySongs = playbackViewModel::playSongs,
                        onToggleFavorite = libraryViewModel::toggleFavorite,
                        onAddToPlaylist = { addToPlaylistSong = it },
                        onShowInfo = { infoDialogSong = it },
                        onShare = libraryViewModel::shareSong,
                        onDelete = { deleteDialogSong = it }
                        )
                    }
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

                    PredictiveBack3DContainer(onBack = { navController.popBackStack() }) {
                        CollectionDetailScreen(
                            title = playlistName,
                        subtitle = "This playlist is empty.",
                        songs = playlistSongs,
                        currentSongId = miniPlaybackState.currentSong?.id,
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
                }

                composable("settings") {
                    PredictiveBack3DContainer(onBack = { navController.popBackStack() }) {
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
                        }
                        )
                    }
                }

                composable("settings/sound_effects") {
                    val sfxViewModel: SoundEffectsViewModel = hiltViewModel()
                    val sfxConfig by sfxViewModel.config.collectAsStateWithLifecycle()
                    val sfxDiagnostics by sfxViewModel.diagnostics.collectAsStateWithLifecycle()
                    val spatialConfig by sfxViewModel.spatialConfig.collectAsStateWithLifecycle()
                    val sfxAbResults by sfxViewModel.abResults.collectAsStateWithLifecycle()
                    val sfxAbRunning by sfxViewModel.isRunningAbTest.collectAsStateWithLifecycle()

                    PredictiveBack3DContainer(onBack = { navController.popBackStack() }) {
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
                }

                composable("settings/spatial_audio") {
                    val spatialViewModel: SpatialAudioViewModel = hiltViewModel()
                    val spatialConfig by spatialViewModel.config.collectAsStateWithLifecycle()
                    val outputRoute by spatialViewModel.outputRoute.collectAsStateWithLifecycle()
                    val nativeActive by spatialViewModel.nativeEngineActive.collectAsStateWithLifecycle()
                    val spatialDiagnostics by spatialViewModel.diagnostics.collectAsStateWithLifecycle()
                    val abResults by spatialViewModel.abResults.collectAsStateWithLifecycle()
                    val isRunningAb by spatialViewModel.isRunningAbTest.collectAsStateWithLifecycle()

                    PredictiveBack3DContainer(onBack = { navController.popBackStack() }) {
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
                }

                composable("settings/decoder_diagnostics") {
                    val diagnosticsViewModel: DecoderDiagnosticsViewModel = hiltViewModel()
                    val diagnosticsState by diagnosticsViewModel.uiState.collectAsStateWithLifecycle()

                    PredictiveBack3DContainer(onBack = { navController.popBackStack() }) {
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
                }

                composable(
                    route = "now_playing",
                    enterTransition = { Motion3DNavTransitions.playerSheetEnter(reducedMotion) },
                    exitTransition = { Motion3DNavTransitions.playerSheetExit(reducedMotion) },
                    popEnterTransition = { Motion3DNavTransitions.playerSheetEnter(reducedMotion) },
                    popExitTransition = { Motion3DNavTransitions.playerSheetExit(reducedMotion) }
                ) {
                    val fullPlaybackState by playbackViewModel.playbackState.collectAsStateWithLifecycle()
                    CompositionLocalProvider(LocalNavAnimatedVisibilityScope provides this@composable) {
                        PredictiveBack3DContainer(
                            enterDirection = Screen3DEnterDirection.VERTICAL_SHEET,
                            onBack = { navController.popBackStack() }
                        ) {
                            NowPlayingScreen(
                        playbackState = fullPlaybackState,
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
                        onOpenThemePicker = { navController.navigate("player_themes") }
                            )
                        }
                    }
                }

                composable("player_themes") {
                    val themePreviewPlayback by remember(playbackViewModel) {
                        playbackViewModel.playbackState
                            .map { it.copy(positionMs = (it.positionMs / 5000L) * 5000L) }
                            .distinctUntilChanged()
                    }.collectAsStateWithLifecycle(initialValue = PlaybackState())
                    PredictiveBack3DContainer(onBack = { navController.popBackStack() }) {
                        PlayerThemePickerScreen(
                        selectedTheme = selectedPlayerTheme,
                        playbackState = themePreviewPlayback,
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
