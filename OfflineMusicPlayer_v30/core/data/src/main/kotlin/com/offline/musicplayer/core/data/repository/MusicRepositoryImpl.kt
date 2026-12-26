package com.offline.musicplayer.core.data.repository

import android.net.Uri
import com.offline.musicplayer.core.data.local.dao.FolderDao
import com.offline.musicplayer.core.data.local.dao.PlaylistDao
import com.offline.musicplayer.core.data.local.dao.SongDao
import com.offline.musicplayer.core.data.local.dao.SqlSearchUtils
import com.offline.musicplayer.core.data.local.entity.CustomScanFolderEntity
import com.offline.musicplayer.core.data.local.entity.HiddenFolderEntity
import com.offline.musicplayer.core.data.local.entity.PlaylistEntity
import com.offline.musicplayer.core.data.local.entity.PlaylistSongCrossRef
import com.offline.musicplayer.core.data.mapper.toDomain
import com.offline.musicplayer.core.data.scanner.MusicLibraryScanner
import com.offline.musicplayer.core.model.Album
import com.offline.musicplayer.core.model.Artist
import com.offline.musicplayer.core.model.MusicFolder
import com.offline.musicplayer.core.model.Playlist
import com.offline.musicplayer.core.model.Song
import com.offline.musicplayer.core.model.SortDirection
import com.offline.musicplayer.core.model.SortOrder
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class MusicRepositoryImpl @Inject constructor(
    private val songDao: SongDao,
    private val folderDao: FolderDao,
    private val playlistDao: PlaylistDao,
    private val scanner: MusicLibraryScanner
) : MusicRepository {

    override fun observeSongs(sortOrder: SortOrder, direction: SortDirection): Flow<List<Song>> {
        return songDao.observeAllVisibleSongs().map { rows ->
            sortSongs(rows.map { it.toDomain() }, sortOrder, direction)
        }
    }

    override fun searchSongs(
        query: String,
        sortOrder: SortOrder,
        direction: SortDirection
    ): Flow<List<Song>> {
        val trimmed = query.trim()
        val source = if (trimmed.isEmpty()) {
            songDao.observeAllVisibleSongs()
        } else {
            songDao.searchVisibleSongs(SqlSearchUtils.escapeLikeQuery(trimmed))
        }
        return source.map { rows ->
            sortSongs(rows.map { it.toDomain() }, sortOrder, direction)
        }
    }

    override fun observeFavorites(): Flow<List<Song>> =
        songDao.observeFavorites().map { list -> list.map { it.toDomain() } }

    override fun observeRecentlyAdded(): Flow<List<Song>> =
        songDao.observeRecentlyAdded().map { list -> list.map { it.toDomain() } }

    override fun observeRecentlyPlayed(): Flow<List<Song>> =
        songDao.observeRecentlyPlayed().map { list -> list.map { it.toDomain() } }

    override fun observeAlbums(): Flow<List<Album>> =
        songDao.observeAlbums().map { list -> list.map { it.toDomain() } }

    override fun observeArtists(): Flow<List<Artist>> =
        songDao.observeArtists().map { list -> list.map { it.toDomain() } }

    override fun observeFolders(): Flow<List<MusicFolder>> =
        folderDao.observeAllFolders().map { list -> list.map { it.toDomain() } }

    override fun observePlaylists(): Flow<List<Playlist>> =
        playlistDao.observePlaylists().map { list -> list.map { it.toDomain() } }

    override fun observeSongsByAlbum(albumName: String): Flow<List<Song>> =
        songDao.observeSongsByAlbum(albumName).map { list -> list.map { it.toDomain() } }

    override fun observeSongsByArtist(artistName: String): Flow<List<Song>> =
        songDao.observeSongsByArtist(artistName).map { list -> list.map { it.toDomain() } }

    override fun observeSongsByFolder(folderPath: String): Flow<List<Song>> =
        songDao.observeSongsByFolder(folderPath).map { list -> list.map { it.toDomain() } }

    override fun observeSongsInPlaylist(playlistId: Long): Flow<List<Song>> =
        playlistDao.observeSongsInPlaylist(playlistId).map { list -> list.map { it.toDomain() } }

    override suspend fun getSongsByIds(ids: List<Long>): List<Song> {
        if (ids.isEmpty()) return emptyList()
        return ids.chunked(500).flatMap { batch ->
            songDao.getSongsByIds(batch).map { it.toDomain() }
        }
    }

    override suspend fun scanLibrary(): Int = scanner.scanLibrary()

    override suspend fun repairMissingArtwork(): Map<Long, String?> = scanner.repairMissingArtwork()

    override suspend fun repairSongArtwork(songId: Long): String? = scanner.repairSongArtwork(songId)

    override suspend fun toggleFavorite(songId: Long): Boolean {
        songDao.toggleFavorite(songId)
        return songDao.getSongById(songId)?.isFavorite ?: false
    }

    override suspend fun markSongPlayed(songId: Long) {
        songDao.markPlayed(songId, System.currentTimeMillis())
    }

    override suspend fun removeSongRecord(songId: Long) {
        songDao.deleteById(songId)
    }

    override suspend fun hideFolder(folderPath: String) {
        folderDao.hideFolder(HiddenFolderEntity(folderPath))
    }

    override suspend fun unhideFolder(folderPath: String) {
        folderDao.unhideFolder(folderPath)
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

    override suspend fun addSongToPlaylist(playlistId: Long, songId: Long): Boolean {
        val order = playlistDao.nextSortOrder(playlistId)
        val rowId = playlistDao.addSongToPlaylist(PlaylistSongCrossRef(playlistId, songId, order))
        return rowId >= 0L
    }

    override suspend fun removeSongFromPlaylist(playlistId: Long, songId: Long) {
        playlistDao.removeSongFromPlaylist(playlistId, songId)
    }

    companion object {
        fun sortSongs(songs: List<Song>, order: SortOrder, direction: SortDirection): List<Song> {
            val comparator: Comparator<Song> = when (order) {
                SortOrder.TITLE -> compareBy { it.title.lowercase() }
                SortOrder.ARTIST -> compareBy<Song> { it.displayArtist.lowercase() }.thenBy { it.title.lowercase() }
                SortOrder.ALBUM -> compareBy<Song> { it.displayAlbum.lowercase() }.thenBy { it.trackNumber }.thenBy { it.title.lowercase() }
                SortOrder.DURATION -> compareBy<Song> { it.durationMs }.thenBy { it.title.lowercase() }
            }
            return if (direction == SortDirection.ASC) songs.sortedWith(comparator)
            else songs.sortedWith(comparator.reversed())
        }
    }
}
