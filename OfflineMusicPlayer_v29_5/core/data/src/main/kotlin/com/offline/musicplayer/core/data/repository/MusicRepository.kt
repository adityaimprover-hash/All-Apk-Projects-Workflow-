package com.offline.musicplayer.core.data.repository

import android.net.Uri
import com.offline.musicplayer.core.data.local.dao.SongArtworkRecord
import com.offline.musicplayer.core.data.scanner.ArtworkMigrationSummary
import com.offline.musicplayer.core.data.scanner.ArtworkRecoverySummary
import com.offline.musicplayer.core.data.scanner.ScanPerformanceMetrics
import com.offline.musicplayer.core.data.scanner.ScanProgress
import com.offline.musicplayer.core.model.Album
import com.offline.musicplayer.core.model.Artist
import com.offline.musicplayer.core.model.CustomScanFolder
import com.offline.musicplayer.core.model.MusicFolder
import com.offline.musicplayer.core.model.Playlist
import com.offline.musicplayer.core.model.Song
import com.offline.musicplayer.core.model.SortDirection
import com.offline.musicplayer.core.model.SortOrder
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

interface MusicRepository {
    val scanProgress: StateFlow<ScanProgress>
    val lastScanMetrics: StateFlow<ScanPerformanceMetrics?>

    fun observeSongs(sortOrder: SortOrder, direction: SortDirection): Flow<List<Song>>
    fun searchSongs(query: String, sortOrder: SortOrder, direction: SortDirection): Flow<List<Song>>
    fun observeFavorites(): Flow<List<Song>>
    fun observeRecentlyAdded(): Flow<List<Song>>
    fun observeRecentlyPlayed(): Flow<List<Song>>
    fun observeAlbums(): Flow<List<Album>>
    fun observeArtists(): Flow<List<Artist>>
    fun observeFolders(): Flow<List<MusicFolder>>
    fun observeCustomFolders(): Flow<List<CustomScanFolder>>
    fun observePlaylists(): Flow<List<Playlist>>

    fun observeSongsByAlbum(albumName: String): Flow<List<Song>>
    fun observeSongsByArtist(artistName: String): Flow<List<Song>>
    fun observeSongsByFolder(folderPath: String): Flow<List<Song>>
    fun observeSongsInPlaylist(playlistId: Long): Flow<List<Song>>

    suspend fun getSongsByIds(ids: List<Long>): List<Song>
    suspend fun getSongsByAlbums(albumNames: List<String>): List<Song>
    suspend fun getSongsByFolders(folderPaths: List<String>): List<Song>
    suspend fun getSongsInPlaylists(playlistIds: List<Long>): List<Song>

    suspend fun needsLaunchScan(): Boolean
    suspend fun scanLibraryIfNeeded(): Int
    suspend fun scanLibrary(): Int
    suspend fun migrateExistingArtwork(): ArtworkMigrationSummary
    suspend fun recoverMissingArtwork(missingRecords: List<SongArtworkRecord>): ArtworkRecoverySummary
    suspend fun toggleFavorite(songId: Long): Boolean
    suspend fun setFavoriteForSongs(songIds: List<Long>, isFavorite: Boolean)
    suspend fun markSongPlayed(songId: Long)
    suspend fun removeSongRecord(songId: Long)
    suspend fun removeSongRecords(songIds: List<Long>)

    suspend fun hideFolder(folderPath: String)
    suspend fun unhideFolder(folderPath: String)
    suspend fun hideFolders(folderPaths: List<String>)
    suspend fun unhideFolders(folderPaths: List<String>)
    suspend fun addCustomFolder(treeUri: Uri, displayName: String)
    suspend fun removeCustomFolder(treeUri: String)

    suspend fun createPlaylist(name: String): Long
    suspend fun renamePlaylist(playlistId: Long, newName: String)
    suspend fun deletePlaylist(playlistId: Long)
    suspend fun deletePlaylists(playlistIds: List<Long>)
    suspend fun addSongToPlaylist(playlistId: Long, songId: Long)
    suspend fun addSongsToPlaylist(playlistId: Long, songIds: List<Long>)
    suspend fun removeSongFromPlaylist(playlistId: Long, songId: Long)
    suspend fun removeSongsFromPlaylist(playlistId: Long, songIds: List<Long>)
    suspend fun reorderPlaylistSongs(playlistId: Long, orderedSongIds: List<Long>)
}
