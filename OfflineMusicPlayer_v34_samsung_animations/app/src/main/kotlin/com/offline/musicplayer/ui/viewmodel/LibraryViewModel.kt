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
import com.offline.musicplayer.core.data.storage.DeletePreparationResult
import com.offline.musicplayer.core.data.storage.SongFileManager
import com.offline.musicplayer.core.model.Album
import com.offline.musicplayer.core.model.Artist
import com.offline.musicplayer.core.model.LibraryFilter
import com.offline.musicplayer.core.model.MusicFolder
import com.offline.musicplayer.core.model.Playlist
import com.offline.musicplayer.core.model.Song
import com.offline.musicplayer.core.model.SortDirection
import com.offline.musicplayer.core.model.SortOrder
import com.offline.musicplayer.ui.components.ArtworkPaletteExtractor
import com.offline.musicplayer.ui.components.DynamicArtworkColorExtractor
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

sealed interface LibraryEvent {
    data class ShowMessage(val message: String) : LibraryEvent
    data class RequestDeleteConsent(
        val songId: Long,
        val intentSender: android.content.IntentSender
    ) : LibraryEvent
    data class LaunchShareIntent(val intent: Intent) : LibraryEvent
}

@OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
@HiltViewModel
class LibraryViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val repository: MusicRepository,
    private val fileManager: SongFileManager,
    private val playbackController: PlaybackController
) : ViewModel() {

    private val _isSearchActive = MutableStateFlow(false)
    val isSearchActive: StateFlow<Boolean> = _isSearchActive.asStateFlow()

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _sortOrder = MutableStateFlow(SortOrder.TITLE)
    val sortOrder: StateFlow<SortOrder> = _sortOrder.asStateFlow()

    private val _sortDirection = MutableStateFlow(SortDirection.ASC)
    val sortDirection: StateFlow<SortDirection> = _sortDirection.asStateFlow()

    private val _libraryFilter = MutableStateFlow(LibraryFilter.ALL)
    val libraryFilter: StateFlow<LibraryFilter> = _libraryFilter.asStateFlow()

    private val _isScanning = MutableStateFlow(false)
    val isScanning: StateFlow<Boolean> = _isScanning.asStateFlow()

    private val _showHiddenFolders = MutableStateFlow(false)
    val showHiddenFolders: StateFlow<Boolean> = _showHiddenFolders.asStateFlow()

    private val _events = MutableSharedFlow<LibraryEvent>(extraBufferCapacity = 8)
    val events: SharedFlow<LibraryEvent> = _events.asSharedFlow()

    private val debouncedQuery: Flow<String> = _searchQuery.debounce { query ->
        if (query.isBlank()) 0L else 100L
    }

    val songs: StateFlow<List<Song>> = combine(
        debouncedQuery,
        _sortOrder,
        _sortDirection,
        _libraryFilter
    ) { query, order, dir, filter ->
        QueryParams(query, order, dir, filter)
    }.flatMapLatest { p ->
        when {
            p.query.isNotBlank() -> repository.searchSongs(p.query, p.order, p.direction)
            p.filter == LibraryFilter.FAVORITES -> repository.observeFavorites().map { favs ->
                MusicRepositoryImpl.sortSongs(favs, p.order, p.direction)
            }
            p.filter == LibraryFilter.RECENTLY_ADDED -> repository.observeRecentlyAdded()
            p.filter == LibraryFilter.RECENTLY_PLAYED -> repository.observeRecentlyPlayed()
            else -> repository.observeSongs(p.order, p.direction)
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val albums: StateFlow<List<Album>> = repository.observeAlbums()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val artists: StateFlow<List<Artist>> = repository.observeArtists()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val folders: StateFlow<List<MusicFolder>> = repository.observeFolders()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val playlists: StateFlow<List<Playlist>> = repository.observePlaylists()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    init {
        playbackController.setOnTrackStartedListener { songId ->
            viewModelScope.launch {
                repository.markSongPlayed(songId)
            }
        }
        playbackController.setOnQueueHydrationRequestedListener { ids ->
            viewModelScope.launch {
                val hydrated = repository.getSongsByIds(ids)
                if (hydrated.isNotEmpty()) {
                    playbackController.hydrateQueueSongs(hydrated)
                }
            }
        }
    }

    fun onSearchActiveChange(active: Boolean) {
        _isSearchActive.value = active
        if (!active && _searchQuery.value.isNotEmpty()) {
            _searchQuery.value = ""
        }
    }

    fun onSearchQueryChange(query: String) {
        _searchQuery.value = query
        if (query.isNotEmpty() && !_isSearchActive.value) {
            _isSearchActive.value = true
        }
    }

    fun clearSearch() {
        _isSearchActive.value = false
        if (_searchQuery.value.isNotEmpty()) {
            _searchQuery.value = ""
        }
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
    }

    fun onSelectFilter(filter: LibraryFilter) {
        _libraryFilter.value = filter
    }

    fun toggleShowHiddenFolders() {
        _showHiddenFolders.value = !_showHiddenFolders.value
    }

    fun scanLibrary(silent: Boolean = false) {
        if (_isScanning.value) return
        viewModelScope.launch {
            _isScanning.value = true
            try {
                val updated = repository.scanLibrary()
                if (updated > 0) {
                    ArtworkPaletteExtractor.clearCache()
                    DynamicArtworkColorExtractor.clearCache()
                }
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

    fun repairMissingArtworkIfNeeded() {
        viewModelScope.launch {
            try {
                val repaired = repository.repairMissingArtwork()
                if (repaired.isNotEmpty()) {
                    ArtworkPaletteExtractor.clearCache()
                    DynamicArtworkColorExtractor.clearCache()
                    playbackController.updateSongsArtworkInQueue(repaired)
                }
            } catch (_: Exception) {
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

    fun toggleFavorite(song: Song) {
        viewModelScope.launch {
            val nowFav = repository.toggleFavorite(song.id)
            playbackController.updateSongFavoriteInQueue(song.id, nowFav)
        }
    }

    fun createPlaylist(name: String) {
        viewModelScope.launch {
            val clean = name.trim()
            if (clean.isEmpty()) return@launch
            repository.createPlaylist(clean)
            _events.emit(LibraryEvent.ShowMessage("Playlist \"$clean\" created."))
        }
    }

    fun renamePlaylist(playlistId: Long, newName: String) {
        viewModelScope.launch {
            val clean = newName.trim()
            if (clean.isEmpty()) return@launch
            repository.renamePlaylist(playlistId, clean)
            _events.emit(LibraryEvent.ShowMessage("Playlist renamed to \"$clean\"."))
        }
    }

    fun deletePlaylist(playlistId: Long) {
        viewModelScope.launch {
            repository.deletePlaylist(playlistId)
            _events.emit(LibraryEvent.ShowMessage("Playlist deleted."))
        }
    }

    fun addSongToPlaylist(playlistId: Long, songId: Long) {
        viewModelScope.launch {
            val inserted = repository.addSongToPlaylist(playlistId, songId)
            val msg = if (inserted) "Added to playlist." else "Song is already in this playlist."
            _events.emit(LibraryEvent.ShowMessage(msg))
        }
    }

    fun removeSongFromPlaylist(playlistId: Long, songId: Long) {
        viewModelScope.launch {
            repository.removeSongFromPlaylist(playlistId, songId)
            _events.emit(LibraryEvent.ShowMessage("Removed from playlist."))
        }
    }

    fun shareSong(song: Song) {
        viewModelScope.launch {
            val intent = fileManager.createShareIntent(song.contentUri, song.title)
            _events.emit(LibraryEvent.LaunchShareIntent(intent))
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

    fun onSongDeletedConfirmed(songId: Long) {
        viewModelScope.launch {
            repository.removeSongRecord(songId)
            playbackController.removeSongFromQueue(songId)
            _events.emit(LibraryEvent.ShowMessage("Song deleted."))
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
        val filter: LibraryFilter
    )
}
