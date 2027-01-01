package com.offline.musicplayer.ui.viewmodel

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.offline.musicplayer.core.audio.controller.PlaybackController
import com.offline.musicplayer.core.data.repository.MusicRepository
import com.offline.musicplayer.core.data.repository.MusicRepositoryImpl
import com.offline.musicplayer.core.data.scanner.ScanProgress
import com.offline.musicplayer.core.data.storage.DeletePreparationResult
import com.offline.musicplayer.core.data.storage.SongFileManager
import com.offline.musicplayer.core.model.Album
import com.offline.musicplayer.core.model.Artist
import com.offline.musicplayer.core.model.CustomScanFolder
import com.offline.musicplayer.core.model.LibraryFilter
import com.offline.musicplayer.core.model.MusicFolder
import com.offline.musicplayer.core.model.Playlist
import com.offline.musicplayer.core.model.Song
import com.offline.musicplayer.core.model.SortDirection
import com.offline.musicplayer.core.model.SortOrder
import com.offline.musicplayer.ui.screens.SongSelectionLogic
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

sealed interface LibraryEvent {
    data class ShowMessage(val message: String) : LibraryEvent
    data class RequestDeleteConsent(
        val songId: Long,
        val intentSender: android.content.IntentSender
    ) : LibraryEvent
    data class RequestBatchDeleteConsent(
        val songIds: List<Long>,
        val intentSender: android.content.IntentSender
    ) : LibraryEvent
    data class LaunchShareIntent(val intent: Intent) : LibraryEvent
}

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class LibraryViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val repository: MusicRepository,
    private val fileManager: SongFileManager,
    private val playbackController: PlaybackController
) : ViewModel() {

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _sortOrder = MutableStateFlow(SortOrder.TITLE)
    val sortOrder: StateFlow<SortOrder> = _sortOrder.asStateFlow()

    private val _sortDirection = MutableStateFlow(SortDirection.ASC)
    val sortDirection: StateFlow<SortDirection> = _sortDirection.asStateFlow()

    private val _libraryFilter = MutableStateFlow(LibraryFilter.ALL)
    val libraryFilter: StateFlow<LibraryFilter> = _libraryFilter.asStateFlow()

    private val _recentAddedExplicitSort = MutableStateFlow(false)

    private val _isScanning = MutableStateFlow(false)
    val isScanning: StateFlow<Boolean> = _isScanning.asStateFlow()

    val scanProgress: StateFlow<ScanProgress> = repository.scanProgress

    private var hasCheckedLaunchScan = false
    private var hasMigratedArtworkOnLaunch = false

    private val _showHiddenFolders = MutableStateFlow(false)
    val showHiddenFolders: StateFlow<Boolean> = _showHiddenFolders.asStateFlow()

    private val _events = MutableSharedFlow<LibraryEvent>(extraBufferCapacity = 8)
    val events: SharedFlow<LibraryEvent> = _events.asSharedFlow()

    val songs: StateFlow<List<Song>> = combine(
        _searchQuery,
        _sortOrder,
        _sortDirection,
        _libraryFilter,
        _recentAddedExplicitSort
    ) { query, order, dir, filter, recentExplicitSort ->
        QueryParams(query, order, dir, filter, recentExplicitSort)
    }.flatMapLatest { p ->
        when (p.filter) {
            LibraryFilter.ALL -> {
                if (p.query.isNotBlank()) repository.searchSongs(p.query, p.order, p.direction)
                else repository.observeSongs(p.order, p.direction)
            }
            LibraryFilter.FAVORITES -> {
                repository.observeFavorites().map { favs ->
                    val filtered = SongSelectionLogic.filterByQuery(favs, p.query)
                    MusicRepositoryImpl.sortSongs(filtered, p.order, p.direction)
                }
            }
            LibraryFilter.RECENTLY_ADDED -> {
                repository.observeRecentlyAdded().map { recent ->
                    val filtered = SongSelectionLogic.filterByQuery(recent, p.query)
                    if (p.recentAddedExplicitSort) {
                        MusicRepositoryImpl.sortSongs(filtered, p.order, p.direction)
                    } else {
                        filtered
                    }
                }
            }
            LibraryFilter.RECENTLY_PLAYED -> {
                repository.observeRecentlyPlayed().map { played ->
                    SongSelectionLogic.filterByQuery(played, p.query)
                }
            }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val favorites: StateFlow<List<Song>> = repository.observeFavorites()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val albums: StateFlow<List<Album>> = repository.observeAlbums()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val artists: StateFlow<List<Artist>> = repository.observeArtists()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val folders: StateFlow<List<MusicFolder>> = repository.observeFolders()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val customFolders: StateFlow<List<CustomScanFolder>> = repository.observeCustomFolders()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val playlists: StateFlow<List<Playlist>> = repository.observePlaylists()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    init {
        playbackController.setOnTrackStartedListener { songId ->
            viewModelScope.launch {
                repository.markSongPlayed(songId)
            }
        }
    }

    fun onSearchQueryChange(query: String) {
        _searchQuery.value = query
    }

    fun onSelectSort(order: SortOrder) {
        if (_sortOrder.value == order) {
            _sortDirection.value = if (_sortDirection.value == SortDirection.ASC) {
                SortDirection.DESC
            } else {
                SortDirection.ASC
            }
        } else {
            _sortOrder.value = order
            _sortDirection.value = SortDirection.ASC
        }
        if (_libraryFilter.value == LibraryFilter.RECENTLY_ADDED) {
            _recentAddedExplicitSort.value = true
        }
    }

    fun onSelectFilter(filter: LibraryFilter) {
        _libraryFilter.value = filter
        if (filter == LibraryFilter.RECENTLY_ADDED) {
            _recentAddedExplicitSort.value = false
        }
    }

    fun toggleShowHiddenFolders() {
        _showHiddenFolders.value = !_showHiddenFolders.value
    }

    /**
     * Migrates any legacy `cacheDir/embedded_artwork` files and Room references to persistent
     * `filesDir/embedded_artwork` before playback restoration, then schedules targeted background
     * recovery ONLY for songs whose artwork file is genuinely missing or corrupted (without
     * triggering a full library rescan).
     */
    suspend fun migrateArtworkStorageOnLaunch() {
        if (hasMigratedArtworkOnLaunch) return
        hasMigratedArtworkOnLaunch = true
        try {
            val summary = repository.migrateExistingArtwork()
            if (summary.missingRecords.isNotEmpty()) {
                viewModelScope.launch {
                    try {
                        repository.recoverMissingArtwork(summary.missingRecords)
                    } catch (_: Exception) {
                        // Best-effort background recovery; never crash startup
                    }
                }
            }
        } catch (_: Exception) {
            // Keep app startup resilient even if storage is temporarily unavailable
        }
    }

    fun scanLibraryOnLaunch(autoScanEnabled: Boolean = true) {
        if (hasCheckedLaunchScan || _isScanning.value) return
        hasCheckedLaunchScan = true
        viewModelScope.launch {
            try {
                if (!autoScanEnabled && songs.value.isNotEmpty()) return@launch
                if (!repository.needsLaunchScan()) return@launch
                _isScanning.value = true
                repository.scanLibrary()
            } catch (e: Exception) {
                _events.emit(LibraryEvent.ShowMessage("Scan failed: ${e.message}"))
            } finally {
                _isScanning.value = false
            }
        }
    }

    fun scanLibrary(silent: Boolean = false) {
        if (_isScanning.value) return
        viewModelScope.launch {
            _isScanning.value = true
            try {
                val updated = repository.scanLibrary()
                if (!silent) {
                    val msg = if (updated > 0) "Scan complete ($updated tracks updated)."
                    else "Library is up to date."
                    _events.emit(LibraryEvent.ShowMessage(msg))
                }
            } catch (e: Exception) {
                _events.emit(LibraryEvent.ShowMessage("Scan failed: ${e.message}"))
            } finally {
                _isScanning.value = false
            }
        }
    }

    fun addCustomFolder(treeUri: Uri) {
        viewModelScope.launch {
            try {
                val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                try {
                    context.contentResolver.takePersistableUriPermission(treeUri, flags)
                } catch (_: SecurityException) {
                    context.contentResolver.takePersistableUriPermission(
                        treeUri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION
                    )
                }
                val doc = DocumentFile.fromTreeUri(context, treeUri)
                val name = doc?.name?.ifBlank { "Selected Folder" } ?: "Selected Folder"
                repository.addCustomFolder(treeUri, name)
                scanLibrary(silent = false)
            } catch (e: Exception) {
                _events.emit(LibraryEvent.ShowMessage("Could not add folder: ${e.message}"))
            }
        }
    }

    fun toggleFolderHidden(folder: MusicFolder) {
        viewModelScope.launch {
            if (folder.isHidden) {
                repository.unhideFolder(folder.path)
                _events.emit(LibraryEvent.ShowMessage("Folder unhidden: ${folder.name}"))
            } else {
                repository.hideFolder(folder.path)
                _events.emit(LibraryEvent.ShowMessage("Folder hidden from library: ${folder.name}"))
            }
        }
    }

    fun setFoldersHidden(folders: List<MusicFolder>, hidden: Boolean) {
        val paths = folders.map { it.path }.distinct()
        if (paths.isEmpty()) return
        viewModelScope.launch {
            try {
                if (hidden) {
                    repository.hideFolders(paths)
                    val label = if (paths.size == 1) "1 folder" else "${paths.size} folders"
                    _events.emit(LibraryEvent.ShowMessage("Hidden $label from library."))
                } else {
                    repository.unhideFolders(paths)
                    val label = if (paths.size == 1) "1 folder" else "${paths.size} folders"
                    _events.emit(LibraryEvent.ShowMessage("Unhidden $label."))
                }
            } catch (e: Exception) {
                _events.emit(LibraryEvent.ShowMessage("Could not update folders: ${e.message}"))
            }
        }
    }

    fun toggleFavorite(song: Song) {
        viewModelScope.launch {
            val nowFav = repository.toggleFavorite(song.id)
            playbackController.updateSongFavoriteInQueue(song.id, nowFav)
        }
    }

    fun setFavoriteForSongs(songs: List<Song>, isFavorite: Boolean) {
        val uniqueIds = songs.map { it.id }.distinct()
        if (uniqueIds.isEmpty()) return
        viewModelScope.launch {
            try {
                repository.setFavoriteForSongs(uniqueIds, isFavorite)
                uniqueIds.forEach { songId ->
                    playbackController.updateSongFavoriteInQueue(songId, isFavorite)
                }
                val label = if (uniqueIds.size == 1) "1 song" else "${uniqueIds.size} songs"
                val msg = if (isFavorite) "Added $label to Favorites." else "Removed $label from Favorites."
                _events.emit(LibraryEvent.ShowMessage(msg))
            } catch (e: Exception) {
                _events.emit(LibraryEvent.ShowMessage("Could not update favorites: ${e.message}"))
            }
        }
    }

    fun playNext(song: Song) {
        viewModelScope.launch {
            playbackController.playNext(song)
            _events.emit(LibraryEvent.ShowMessage("Playing \"${song.title}\" next."))
        }
    }

    fun addToQueue(songs: List<Song>) {
        if (songs.isEmpty()) return
        viewModelScope.launch {
            val added = playbackController.addToQueue(songs)
            if (added > 0) {
                val label = if (added == 1) "1 song" else "$added songs"
                _events.emit(LibraryEvent.ShowMessage("Added $label to queue."))
            }
        }
    }

    fun playPlaylist(playlistId: Long) {
        viewModelScope.launch {
            val playlistSongs = repository.observeSongsInPlaylist(playlistId).first()
            if (playlistSongs.isEmpty()) {
                _events.emit(LibraryEvent.ShowMessage("This playlist is empty."))
            } else {
                playbackController.playSongs(playlistSongs, 0)
            }
        }
    }

    fun playPlaylists(playlists: List<Playlist>) {
        val ids = playlists.map { it.id }.distinct()
        if (ids.isEmpty()) return
        viewModelScope.launch {
            val tracks = repository.getSongsInPlaylists(ids)
            if (tracks.isEmpty()) {
                _events.emit(LibraryEvent.ShowMessage("Selected playlists are empty."))
            } else {
                playbackController.playSongs(tracks, 0)
            }
        }
    }

    fun addPlaylistsToQueue(playlists: List<Playlist>) {
        val ids = playlists.map { it.id }.distinct()
        if (ids.isEmpty()) return
        viewModelScope.launch {
            val tracks = repository.getSongsInPlaylists(ids)
            if (tracks.isEmpty()) {
                _events.emit(LibraryEvent.ShowMessage("Selected playlists are empty."))
            } else {
                val added = playbackController.addToQueue(tracks)
                if (added > 0) {
                    val label = if (added == 1) "1 song" else "$added songs"
                    _events.emit(LibraryEvent.ShowMessage("Added $label to queue."))
                }
            }
        }
    }

    fun playAlbums(albums: List<Album>) {
        val names = albums.map { it.name }.distinct()
        if (names.isEmpty()) return
        viewModelScope.launch {
            val tracks = repository.getSongsByAlbums(names)
            if (tracks.isEmpty()) {
                _events.emit(LibraryEvent.ShowMessage("No songs found in selected albums."))
            } else {
                playbackController.playSongs(tracks, 0)
            }
        }
    }

    fun addAlbumsToQueue(albums: List<Album>) {
        val names = albums.map { it.name }.distinct()
        if (names.isEmpty()) return
        viewModelScope.launch {
            val tracks = repository.getSongsByAlbums(names)
            if (tracks.isEmpty()) {
                _events.emit(LibraryEvent.ShowMessage("No songs found in selected albums."))
            } else {
                val added = playbackController.addToQueue(tracks)
                if (added > 0) {
                    val label = if (added == 1) "1 song" else "$added songs"
                    _events.emit(LibraryEvent.ShowMessage("Added $label to queue."))
                }
            }
        }
    }

    fun resolveSongsForAlbums(albums: List<Album>, onResolved: (List<Song>) -> Unit) {
        val names = albums.map { it.name }.distinct()
        if (names.isEmpty()) return
        viewModelScope.launch {
            val tracks = repository.getSongsByAlbums(names)
            if (tracks.isEmpty()) {
                _events.emit(LibraryEvent.ShowMessage("No songs found in selected albums."))
            } else {
                onResolved(tracks)
            }
        }
    }

    fun playFolders(folders: List<MusicFolder>) {
        val paths = folders.map { it.path }.distinct()
        if (paths.isEmpty()) return
        viewModelScope.launch {
            val tracks = repository.getSongsByFolders(paths)
            if (tracks.isEmpty()) {
                _events.emit(LibraryEvent.ShowMessage("No audio files found in selected folders."))
            } else {
                playbackController.playSongs(tracks, 0)
            }
        }
    }

    fun createPlaylist(name: String) {
        viewModelScope.launch {
            val clean = name.trim()
            if (clean.isEmpty()) return@launch
            try {
                repository.createPlaylist(clean)
                _events.emit(LibraryEvent.ShowMessage("Playlist \"$clean\" created."))
            } catch (e: Exception) {
                _events.emit(LibraryEvent.ShowMessage("Could not create playlist: ${e.message}"))
            }
        }
    }

    fun renamePlaylist(playlistId: Long, newName: String) {
        val clean = newName.trim()
        if (clean.isEmpty()) return
        viewModelScope.launch {
            try {
                repository.renamePlaylist(playlistId, clean)
                _events.emit(LibraryEvent.ShowMessage("Playlist renamed to \"$clean\"."))
            } catch (e: Exception) {
                _events.emit(LibraryEvent.ShowMessage("Could not rename playlist: ${e.message}"))
            }
        }
    }

    fun deletePlaylist(playlistId: Long) {
        viewModelScope.launch {
            try {
                repository.deletePlaylist(playlistId)
                _events.emit(LibraryEvent.ShowMessage("Playlist deleted."))
            } catch (e: Exception) {
                _events.emit(LibraryEvent.ShowMessage("Could not delete playlist: ${e.message}"))
            }
        }
    }

    fun deletePlaylists(playlists: List<Playlist>) {
        val ids = playlists.map { it.id }.distinct()
        if (ids.isEmpty()) return
        viewModelScope.launch {
            try {
                repository.deletePlaylists(ids)
                val label = if (ids.size == 1) "Playlist deleted." else "${ids.size} playlists deleted."
                _events.emit(LibraryEvent.ShowMessage(label))
            } catch (e: Exception) {
                _events.emit(LibraryEvent.ShowMessage("Could not delete playlists: ${e.message}"))
            }
        }
    }

    fun addSongToPlaylist(playlistId: Long, songId: Long) {
        viewModelScope.launch {
            repository.addSongToPlaylist(playlistId, songId)
            _events.emit(LibraryEvent.ShowMessage("Added to playlist."))
        }
    }

    fun addSongsToPlaylist(playlistId: Long, songIds: List<Long>) {
        val uniqueIds = songIds.distinct()
        if (uniqueIds.isEmpty()) return
        viewModelScope.launch {
            try {
                repository.addSongsToPlaylist(playlistId, uniqueIds)
                val label = if (uniqueIds.size == 1) "1 song" else "${uniqueIds.size} songs"
                _events.emit(LibraryEvent.ShowMessage("Added $label to playlist."))
            } catch (e: Exception) {
                _events.emit(LibraryEvent.ShowMessage("Could not add songs to playlist: ${e.message}"))
            }
        }
    }

    fun removeSongFromPlaylist(playlistId: Long, songId: Long) {
        viewModelScope.launch {
            repository.removeSongFromPlaylist(playlistId, songId)
            _events.emit(LibraryEvent.ShowMessage("Removed from playlist."))
        }
    }

    fun removeSongsFromPlaylist(playlistId: Long, songIds: List<Long>) {
        val uniqueIds = songIds.distinct()
        if (uniqueIds.isEmpty()) return
        viewModelScope.launch {
            try {
                repository.removeSongsFromPlaylist(playlistId, uniqueIds)
                val label = if (uniqueIds.size == 1) "1 song" else "${uniqueIds.size} songs"
                _events.emit(LibraryEvent.ShowMessage("Removed $label from playlist."))
            } catch (e: Exception) {
                _events.emit(LibraryEvent.ShowMessage("Could not remove songs: ${e.message}"))
            }
        }
    }

    fun reorderPlaylistSongs(playlistId: Long, orderedSongIds: List<Long>) {
        if (orderedSongIds.size < 2) return
        viewModelScope.launch {
            try {
                repository.reorderPlaylistSongs(playlistId, orderedSongIds)
            } catch (e: Exception) {
                _events.emit(LibraryEvent.ShowMessage("Could not reorder playlist: ${e.message}"))
            }
        }
    }

    fun shareSong(song: Song) {
        viewModelScope.launch {
            val intent = fileManager.createShareIntent(song.contentUri, song.title)
            _events.emit(LibraryEvent.LaunchShareIntent(intent))
        }
    }

    fun shareSongs(songs: List<Song>) {
        if (songs.isEmpty()) return
        viewModelScope.launch {
            val prep = withContext(Dispatchers.IO) {
                fileManager.createShareMultipleIntent(songs.map { it.contentUri to it.title })
            }
            val shareIntent = prep.intent
            if (shareIntent != null) {
                if (prep.skippedCount > 0) {
                    _events.emit(
                        LibraryEvent.ShowMessage(
                            "Sharing ${prep.sharedCount} songs (${prep.skippedCount} unavailable skipped)."
                        )
                    )
                }
                _events.emit(LibraryEvent.LaunchShareIntent(shareIntent))
            } else {
                _events.emit(LibraryEvent.ShowMessage("Selected audio files are unavailable or cannot be shared."))
            }
        }
    }

    fun confirmDeleteSong(song: Song) {
        viewModelScope.launch {
            when (val res = fileManager.prepareDelete(song.contentUri)) {
                is DeletePreparationResult.DeletedImmediately -> {
                    onSongDeletedConfirmed(song.id)
                }
                is DeletePreparationResult.RequiresUserConsent -> {
                    _events.emit(LibraryEvent.RequestDeleteConsent(song.id, res.intentSender))
                }
                is DeletePreparationResult.Failed -> {
                    _events.emit(LibraryEvent.ShowMessage(res.reason))
                }
            }
        }
    }

    fun confirmDeleteSongs(songs: List<Song>) {
        if (songs.isEmpty()) return
        if (songs.size == 1) {
            confirmDeleteSong(songs.first())
            return
        }
        viewModelScope.launch {
            val prep = withContext(Dispatchers.IO) {
                fileManager.prepareBatchDelete(songs.map { it.id to it.contentUri })
            }
            if (prep.deletedImmediatelyIds.isNotEmpty()) {
                repository.removeSongRecords(prep.deletedImmediatelyIds)
                playbackController.removeSongsFromQueue(prep.deletedImmediatelyIds)
            }

            val consentSender = prep.consentIntentSender
            if (consentSender != null && prep.pendingConsentIds.isNotEmpty()) {
                _events.emit(
                    LibraryEvent.RequestBatchDeleteConsent(
                        songIds = prep.pendingConsentIds,
                        intentSender = consentSender
                    )
                )
            } else {
                val deletedCount = prep.deletedImmediatelyIds.size
                val msg = when {
                    deletedCount > 0 && prep.failedCount > 0 ->
                        "Deleted $deletedCount songs; ${prep.failedCount} could not be deleted."
                    deletedCount > 0 ->
                        if (deletedCount == 1) "1 song deleted." else "$deletedCount songs deleted."
                    else ->
                        prep.failureMessage ?: "Selected songs could not be deleted."
                }
                _events.emit(LibraryEvent.ShowMessage(msg))
            }
        }
    }

    fun onSongDeletedConfirmed(songId: Long) {
        viewModelScope.launch {
            repository.removeSongRecord(songId)
            playbackController.removeSongFromQueue(songId)
            _events.emit(LibraryEvent.ShowMessage("Song deleted."))
        }
    }

    fun onSongsDeletedConfirmed(songIds: List<Long>) {
        val uniqueIds = songIds.distinct()
        if (uniqueIds.isEmpty()) return
        viewModelScope.launch {
            repository.removeSongRecords(uniqueIds)
            playbackController.removeSongsFromQueue(uniqueIds)
            val msg = if (uniqueIds.size == 1) "1 song deleted." else "${uniqueIds.size} songs deleted."
            _events.emit(LibraryEvent.ShowMessage(msg))
        }
    }

    fun observeSongsByAlbum(albumName: String): Flow<List<Song>> =
        repository.observeSongsByAlbum(albumName)

    fun observeSongsByArtist(artistName: String): Flow<List<Song>> =
        repository.observeSongsByArtist(artistName)

    fun observeSongsByFolder(folderPath: String): Flow<List<Song>> =
        repository.observeSongsByFolder(folderPath)

    fun observeSongsInPlaylist(playlistId: Long): Flow<List<Song>> =
        repository.observeSongsInPlaylist(playlistId)

    private data class QueryParams(
        val query: String,
        val order: SortOrder,
        val direction: SortDirection,
        val filter: LibraryFilter,
        val recentAddedExplicitSort: Boolean
    )
}
