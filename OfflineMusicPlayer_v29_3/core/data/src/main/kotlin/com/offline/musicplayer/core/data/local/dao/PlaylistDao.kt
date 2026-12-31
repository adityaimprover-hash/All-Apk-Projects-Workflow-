package com.offline.musicplayer.core.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import com.offline.musicplayer.core.data.local.entity.PlaylistEntity
import com.offline.musicplayer.core.data.local.entity.PlaylistSongCrossRef
import com.offline.musicplayer.core.data.local.entity.SongEntity
import kotlinx.coroutines.flow.Flow

data class PlaylistSummaryRow(
    val playlistId: Long,
    val name: String,
    val createdAtMs: Long,
    val songCount: Int
)

@Dao
interface PlaylistDao {

    @Query("""
        SELECT
            p.playlistId,
            p.name,
            p.createdAtMs,
            COUNT(s.id) AS songCount
        FROM playlists p
        LEFT JOIN playlist_songs ps ON p.playlistId = ps.playlistId
        LEFT JOIN songs s ON ps.songId = s.id
            AND s.folderPath NOT IN (SELECT folderPath FROM hidden_folders)
        GROUP BY p.playlistId
        ORDER BY LOWER(p.name) ASC
    """)
    fun observePlaylists(): Flow<List<PlaylistSummaryRow>>

    @Query("""
        SELECT s.* FROM songs s
        INNER JOIN playlist_songs ps ON s.id = ps.songId
        WHERE ps.playlistId = :playlistId
          AND s.folderPath NOT IN (SELECT folderPath FROM hidden_folders)
        ORDER BY ps.sortOrder ASC
    """)
    fun observeSongsInPlaylist(playlistId: Long): Flow<List<SongEntity>>

    @Query("""
        SELECT s.* FROM songs s
        INNER JOIN playlist_songs ps ON s.id = ps.songId
        WHERE ps.playlistId IN (:playlistIds)
          AND s.folderPath NOT IN (SELECT folderPath FROM hidden_folders)
        ORDER BY ps.playlistId ASC, ps.sortOrder ASC
    """)
    suspend fun getSongsInPlaylists(playlistIds: List<Long>): List<SongEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPlaylist(playlist: PlaylistEntity): Long

    @Query("DELETE FROM playlists WHERE playlistId = :playlistId")
    suspend fun deletePlaylist(playlistId: Long)

    @Query("DELETE FROM playlists WHERE playlistId IN (:playlistIds)")
    suspend fun deletePlaylists(playlistIds: List<Long>)

    @Query("UPDATE playlists SET name = :newName WHERE playlistId = :playlistId")
    suspend fun renamePlaylist(playlistId: Long, newName: String)

    @Query("SELECT COALESCE(MAX(sortOrder), -1) + 1 FROM playlist_songs WHERE playlistId = :playlistId")
    suspend fun nextSortOrder(playlistId: Long): Int

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun addSongToPlaylist(ref: PlaylistSongCrossRef)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun addSongsToPlaylist(refs: List<PlaylistSongCrossRef>)

    @Transaction
    suspend fun addSongsToPlaylistOrdered(playlistId: Long, songIds: List<Long>) {
        if (songIds.isEmpty()) return
        val startOrder = nextSortOrder(playlistId)
        val refs = songIds.distinct().mapIndexed { offset, songId ->
            PlaylistSongCrossRef(
                playlistId = playlistId,
                songId = songId,
                sortOrder = startOrder + offset
            )
        }
        addSongsToPlaylist(refs)
    }

    @Query("DELETE FROM playlist_songs WHERE playlistId = :playlistId AND songId = :songId")
    suspend fun removeSongFromPlaylist(playlistId: Long, songId: Long)

    @Query("DELETE FROM playlist_songs WHERE playlistId = :playlistId AND songId IN (:songIds)")
    suspend fun removeSongsFromPlaylist(playlistId: Long, songIds: List<Long>)

    @Query("UPDATE playlist_songs SET sortOrder = :sortOrder WHERE playlistId = :playlistId AND songId = :songId")
    suspend fun updateSongSortOrder(playlistId: Long, songId: Long, sortOrder: Int)

    @Transaction
    suspend fun reorderPlaylistSongs(playlistId: Long, orderedSongIds: List<Long>) {
        orderedSongIds.distinct().forEachIndexed { index, songId ->
            updateSongSortOrder(playlistId, songId, index)
        }
    }
}
