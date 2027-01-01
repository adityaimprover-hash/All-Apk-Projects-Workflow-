package com.offline.musicplayer.core.data.repository

import android.net.Uri
import com.offline.musicplayer.core.data.local.dao.FolderDao
import com.offline.musicplayer.core.data.local.dao.PlaylistDao
import com.offline.musicplayer.core.data.local.dao.SongArtworkRecord
import com.offline.musicplayer.core.data.local.dao.SongDao
import com.offline.musicplayer.core.data.local.entity.CustomScanFolderEntity
import com.offline.musicplayer.core.data.local.entity.HiddenFolderEntity
import com.offline.musicplayer.core.data.local.entity.PlaylistEntity
import com.offline.musicplayer.core.data.local.entity.PlaylistSongCrossRef
import com.offline.musicplayer.core.data.mapper.toDomain
import com.offline.musicplayer.core.data.scanner.ArtworkMigrationSummary
import com.offline.musicplayer.core.data.scanner.ArtworkPersistenceManager
import com.offline.musicplayer.core.data.scanner.ArtworkRecoverySummary
import com.offline.musicplayer.core.data.scanner.MusicLibraryScanner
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class MusicRepositoryImpl @Inject constructor(
    private val songDao: SongDao,
    private val folderDao: FolderDao,
    private val playlistDao: PlaylistDao,
    private val scanner: MusicLibraryScanner,
    private val artworkPersistenceManager: ArtworkPersistenceManager
) : MusicRepository {

    override val scanProgress: StateFlow<ScanProgress> = scanner.scanProgress
    override val lastScanMetrics: StateFlow<ScanPerformanceMetrics?> = scanner.lastScanMetrics

    override fun observeSongs(sortOrder: SortOrder, direction: SortDirection): Flow<List<Song>> {
        return songDao.observeAllVisibleSongs()
            .conflate()
            .map { rows -> sortSongs(rows.map { it.toDomain() }, sortOrder, direction) }
            .flowOn(Dispatchers.Default)
    }

    override fun searchSongs(
        query: String,
        sortOrder: SortOrder,
        direction: SortDirection
    ): Flow<List<Song>> {
        val trimmed = query.trim()
        val source = if (trimmed.isEmpty()) songDao.observeAllVisibleSongs()
        else songDao.searchVisibleSongs(trimmed)
        return source
            .conflate()
            .map { rows -> sortSongs(rows.map { it.toDomain() }, sortOrder, direction) }
            .flowOn(Dispatchers.Default)
    }

    override fun observeFavorites(): Flow<List<Song>> =
        songDao.observeFavorites()
            .conflate()
            .map { list -> list.map { it.toDomain() } }
            .flowOn(Dispatchers.Default)

    override fun observeRecentlyAdded(): Flow<List<Song>> =
        songDao.observeRecentlyAdded()
            .conflate()
            .map { list -> list.map { it.toDomain() } }
            .flowOn(Dispatchers.Default)

    override fun observeRecentlyPlayed(): Flow<List<Song>> =
        songDao.observeRecentlyPlayed()
            .conflate()
            .map { list -> list.map { it.toDomain() } }
            .flowOn(Dispatchers.Default)

    override fun observeAlbums(): Flow<List<Album>> =
        songDao.observeAlbums()
            .conflate()
            .map { list -> list.map { it.toDomain() } }
            .flowOn(Dispatchers.Default)

    override fun observeArtists(): Flow<List<Artist>> =
        songDao.observeArtists()
            .conflate()
            .map { list -> list.map { it.toDomain() } }
            .flowOn(Dispatchers.Default)

    override fun observeFolders(): Flow<List<MusicFolder>> =
        folderDao.observeAllFolders()
            .conflate()
            .map { list -> list.map { it.toDomain() } }
            .flowOn(Dispatchers.Default)

    override fun observeCustomFolders(): Flow<List<CustomScanFolder>> =
        folderDao.observeCustomScanFolders()
            .conflate()
            .map { list ->
                list.map {
                    CustomScanFolder(
                        treeUri = it.treeUri,
                        displayName = it.displayName,
                        addedAtMs = it.addedAtMs
                    )
                }
            }
            .flowOn(Dispatchers.Default)

    override fun observePlaylists(): Flow<List<Playlist>> =
        playlistDao.observePlaylists()
            .conflate()
            .map { list -> list.map { it.toDomain() } }
            .flowOn(Dispatchers.Default)

    override fun observeSongsByAlbum(albumName: String): Flow<List<Song>> =
        songDao.observeSongsByAlbum(albumName)
            .conflate()
            .map { list -> list.map { it.toDomain() } }
            .flowOn(Dispatchers.Default)

    override fun observeSongsByArtist(artistName: String): Flow<List<Song>> =
        songDao.observeSongsByArtist(artistName)
            .conflate()
            .map { list -> list.map { it.toDomain() } }
            .flowOn(Dispatchers.Default)

    override fun observeSongsByFolder(folderPath: String): Flow<List<Song>> =
        songDao.observeSongsByFolder(folderPath)
            .conflate()
            .map { list -> list.map { it.toDomain() } }
            .flowOn(Dispatchers.Default)

    override fun observeSongsInPlaylist(playlistId: Long): Flow<List<Song>> =
        playlistDao.observeSongsInPlaylist(playlistId)
            .conflate()
            .map { list -> list.map { it.toDomain() } }
            .flowOn(Dispatchers.Default)

    override suspend fun getSongsByIds(ids: List<Long>): List<Song> = withContext(Dispatchers.IO) {
        if (ids.isEmpty()) return@withContext emptyList()
        val fetched = LinkedHashMap<Long, Song>(ids.size)
        ids.distinct().chunked(500).forEach { chunk ->
            songDao.getSongsByIds(chunk).forEach { entity ->
                fetched[entity.id] = entity.toDomain()
            }
        }
        ids.mapNotNull { fetched[it] }
    }

    override suspend fun getSongsByAlbums(albumNames: List<String>): List<Song> = withContext(Dispatchers.IO) {
        if (albumNames.isEmpty()) return@withContext emptyList()
        val out = ArrayList<Song>()
        albumNames.distinct().chunked(200).forEach { chunk ->
            songDao.getSongsByAlbums(chunk).mapTo(out) { it.toDomain() }
        }
        out
    }

    override suspend fun getSongsByFolders(folderPaths: List<String>): List<Song> = withContext(Dispatchers.IO) {
        if (folderPaths.isEmpty()) return@withContext emptyList()
        val out = ArrayList<Song>()
        folderPaths.distinct().chunked(200).forEach { chunk ->
            songDao.getSongsByFolders(chunk).mapTo(out) { it.toDomain() }
        }
        out
    }

    override suspend fun getSongsInPlaylists(playlistIds: List<Long>): List<Song> = withContext(Dispatchers.IO) {
        if (playlistIds.isEmpty()) return@withContext emptyList()
        val seen = HashSet<Long>()
        val out = ArrayList<Song>()
        playlistIds.distinct().chunked(200).forEach { chunk ->
            playlistDao.getSongsInPlaylists(chunk).forEach { entity ->
                if (seen.add(entity.id)) {
                    out.add(entity.toDomain())
                }
            }
        }
        out
    }

    override suspend fun needsLaunchScan(): Boolean = scanner.needsLaunchScan()

    override suspend fun scanLibraryIfNeeded(): Int = scanner.scanLibraryIfNeeded()

    override suspend fun scanLibrary(): Int = scanner.scanLibrary()

    override suspend fun migrateExistingArtwork(): ArtworkMigrationSummary =
        artworkPersistenceManager.migrateExistingArtwork()

    override suspend fun recoverMissingArtwork(missingRecords: List<SongArtworkRecord>): ArtworkRecoverySummary =
        artworkPersistenceManager.recoverMissingArtwork(missingRecords)

    override suspend fun toggleFavorite(songId: Long): Boolean {
        songDao.toggleFavorite(songId)
        return songDao.getSongById(songId)?.isFavorite ?: false
    }

    override suspend fun setFavoriteForSongs(songIds: List<Long>, isFavorite: Boolean) {
        if (songIds.isEmpty()) return
        songIds.distinct().chunked(500).forEach { batch ->
            songDao.setFavoriteForIds(batch, isFavorite)
        }
    }

    override suspend fun markSongPlayed(songId: Long) {
        songDao.markPlayed(songId, System.currentTimeMillis())
    }

    override suspend fun removeSongRecord(songId: Long) {
        songDao.deleteById(songId)
    }

    override suspend fun removeSongRecords(songIds: List<Long>) {
        if (songIds.isEmpty()) return
        songIds.distinct().chunked(500).forEach { batch ->
            songDao.deleteByIds(batch)
        }
    }

    override suspend fun hideFolder(folderPath: String) {
        folderDao.hideFolder(HiddenFolderEntity(folderPath))
    }

    override suspend fun unhideFolder(folderPath: String) {
        folderDao.unhideFolder(folderPath)
    }

    override suspend fun hideFolders(folderPaths: List<String>) {
        if (folderPaths.isEmpty()) return
        folderDao.hideFolders(folderPaths.distinct().map { HiddenFolderEntity(it) })
    }

    override suspend fun unhideFolders(folderPaths: List<String>) {
        if (folderPaths.isEmpty()) return
        folderPaths.distinct().chunked(500).forEach { batch ->
            folderDao.unhideFolders(batch)
        }
    }

    override suspend fun addCustomFolder(treeUri: Uri, displayName: String) {
        folderDao.addCustomScanFolder(
            CustomScanFolderEntity(
                treeUri = treeUri.toString(),
                displayName = displayName,
                addedAtMs = System.currentTimeMillis()
            )
        )
    }

    override suspend fun removeCustomFolder(treeUri: String) {
        folderDao.removeCustomScanFolder(treeUri)
    }

    override suspend fun createPlaylist(name: String): Long {
        val clean = name.trim()
        require(clean.isNotEmpty()) { "Playlist name cannot be empty" }
        return playlistDao.insertPlaylist(
            PlaylistEntity(name = clean, createdAtMs = System.currentTimeMillis())
        )
    }

    override suspend fun renamePlaylist(playlistId: Long, newName: String) {
        val clean = newName.trim()
        require(clean.isNotEmpty()) { "Playlist name cannot be empty" }
        playlistDao.renamePlaylist(playlistId, clean)
    }

    override suspend fun deletePlaylist(playlistId: Long) {
        playlistDao.deletePlaylist(playlistId)
    }

    override suspend fun deletePlaylists(playlistIds: List<Long>) {
        if (playlistIds.isEmpty()) return
        playlistIds.distinct().chunked(500).forEach { batch ->
            playlistDao.deletePlaylists(batch)
        }
    }

    override suspend fun addSongToPlaylist(playlistId: Long, songId: Long) {
        val order = playlistDao.nextSortOrder(playlistId)
        playlistDao.addSongToPlaylist(PlaylistSongCrossRef(playlistId, songId, order))
    }

    override suspend fun addSongsToPlaylist(playlistId: Long, songIds: List<Long>) {
        if (songIds.isEmpty()) return
        playlistDao.addSongsToPlaylistOrdered(playlistId, songIds)
    }

    override suspend fun removeSongFromPlaylist(playlistId: Long, songId: Long) {
        playlistDao.removeSongFromPlaylist(playlistId, songId)
    }

    override suspend fun removeSongsFromPlaylist(playlistId: Long, songIds: List<Long>) {
        if (songIds.isEmpty()) return
        songIds.distinct().chunked(500).forEach { batch ->
            playlistDao.removeSongsFromPlaylist(playlistId, batch)
        }
    }

    override suspend fun reorderPlaylistSongs(playlistId: Long, orderedSongIds: List<Long>) {
        if (orderedSongIds.isEmpty()) return
        playlistDao.reorderPlaylistSongs(playlistId, orderedSongIds)
    }

    companion object {
        fun sortSongs(songs: List<Song>, order: SortOrder, direction: SortDirection): List<Song> {
            val comparator: Comparator<Song> = when (order) {
                SortOrder.TITLE -> compareBy<Song, String>(String.CASE_INSENSITIVE_ORDER) { it.title }
                SortOrder.ARTIST -> compareBy<Song, String>(String.CASE_INSENSITIVE_ORDER) { it.displayArtist }
                    .thenBy(String.CASE_INSENSITIVE_ORDER) { it.title }
                SortOrder.ALBUM -> compareBy<Song, String>(String.CASE_INSENSITIVE_ORDER) { it.displayAlbum }
                    .thenBy { it.trackNumber }
                    .thenBy(String.CASE_INSENSITIVE_ORDER) { it.title }
                SortOrder.DURATION -> compareBy<Song> { it.durationMs }
                    .thenBy(String.CASE_INSENSITIVE_ORDER) { it.title }
            }
            return if (direction == SortDirection.ASC) songs.sortedWith(comparator)
            else songs.sortedWith(comparator.reversed())
        }
    }
}
