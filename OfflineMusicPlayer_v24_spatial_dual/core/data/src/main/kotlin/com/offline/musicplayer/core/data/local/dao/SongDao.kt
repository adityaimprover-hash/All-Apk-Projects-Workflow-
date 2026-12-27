package com.offline.musicplayer.core.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.offline.musicplayer.core.data.local.entity.SongEntity
import kotlinx.coroutines.flow.Flow

data class SongScanFingerprint(
    val id: Long,
    val contentUri: String,
    val dateModifiedSec: Long,
    val fileSizeBytes: Long,
    val isFavorite: Boolean,
    val lastPlayedAtMs: Long
)

data class AlbumSummaryRow(
    val name: String,
    val artist: String,
    val songCount: Int,
    val year: Int,
    val artworkPath: String?
)

data class ArtistSummaryRow(
    val name: String,
    val songCount: Int,
    val albumCount: Int
)

@Dao
interface SongDao {

    @Query("""
        SELECT * FROM songs
        WHERE folderPath NOT IN (SELECT folderPath FROM hidden_folders)
        ORDER BY LOWER(title) ASC
    """)
    fun observeAllVisibleSongs(): Flow<List<SongEntity>>

    @Query("""
        SELECT * FROM songs
        WHERE folderPath NOT IN (SELECT folderPath FROM hidden_folders)
          AND (title LIKE '%' || :query || '%'
               OR artist LIKE '%' || :query || '%'
               OR album LIKE '%' || :query || '%')
        ORDER BY LOWER(title) ASC
    """)
    fun searchVisibleSongs(query: String): Flow<List<SongEntity>>

    @Query("""
        SELECT * FROM songs
        WHERE folderPath NOT IN (SELECT folderPath FROM hidden_folders)
          AND isFavorite = 1
        ORDER BY LOWER(title) ASC
    """)
    fun observeFavorites(): Flow<List<SongEntity>>

    @Query("""
        SELECT * FROM songs
        WHERE folderPath NOT IN (SELECT folderPath FROM hidden_folders)
        ORDER BY dateAddedSec DESC
        LIMIT :limit
    """)
    fun observeRecentlyAdded(limit: Int = 100): Flow<List<SongEntity>>

    @Query("""
        SELECT * FROM songs
        WHERE folderPath NOT IN (SELECT folderPath FROM hidden_folders)
          AND lastPlayedAtMs > 0
        ORDER BY lastPlayedAtMs DESC
        LIMIT :limit
    """)
    fun observeRecentlyPlayed(limit: Int = 100): Flow<List<SongEntity>>

    @Query("""
        SELECT
            CASE WHEN album = '' THEN 'Unknown Album' ELSE album END AS name,
            CASE WHEN albumArtist != '' THEN albumArtist
                 WHEN artist != '' THEN artist
                 ELSE 'Unknown Artist' END AS artist,
            COUNT(*) AS songCount,
            MAX(year) AS year,
            MAX(artworkPath) AS artworkPath
        FROM songs
        WHERE folderPath NOT IN (SELECT folderPath FROM hidden_folders)
        GROUP BY CASE WHEN album = '' THEN 'Unknown Album' ELSE album END
        ORDER BY LOWER(name) ASC
    """)
    fun observeAlbums(): Flow<List<AlbumSummaryRow>>

    @Query("""
        SELECT
            CASE WHEN artist = '' THEN 'Unknown Artist' ELSE artist END AS name,
            COUNT(*) AS songCount,
            COUNT(DISTINCT CASE WHEN album = '' THEN 'Unknown Album' ELSE album END) AS albumCount
        FROM songs
        WHERE folderPath NOT IN (SELECT folderPath FROM hidden_folders)
        GROUP BY CASE WHEN artist = '' THEN 'Unknown Artist' ELSE artist END
        ORDER BY LOWER(name) ASC
    """)
    fun observeArtists(): Flow<List<ArtistSummaryRow>>

    @Query("""
        SELECT * FROM songs
        WHERE folderPath NOT IN (SELECT folderPath FROM hidden_folders)
          AND (CASE WHEN album = '' THEN 'Unknown Album' ELSE album END) = :albumName
        ORDER BY discNumber ASC, trackNumber ASC, LOWER(title) ASC
    """)
    fun observeSongsByAlbum(albumName: String): Flow<List<SongEntity>>

    @Query("""
        SELECT * FROM songs
        WHERE folderPath NOT IN (SELECT folderPath FROM hidden_folders)
          AND (CASE WHEN artist = '' THEN 'Unknown Artist' ELSE artist END) = :artistName
        ORDER BY LOWER(album) ASC, trackNumber ASC, LOWER(title) ASC
    """)
    fun observeSongsByArtist(artistName: String): Flow<List<SongEntity>>

    @Query("""
        SELECT * FROM songs
        WHERE folderPath = :folderPath
        ORDER BY LOWER(title) ASC
    """)
    fun observeSongsByFolder(folderPath: String): Flow<List<SongEntity>>

    @Query("SELECT * FROM songs WHERE id = :songId LIMIT 1")
    suspend fun getSongById(songId: Long): SongEntity?

    @Query("SELECT id, contentUri, dateModifiedSec, fileSizeBytes, isFavorite, lastPlayedAtMs FROM songs")
    suspend fun getAllScanFingerprints(): List<SongScanFingerprint>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSongs(songs: List<SongEntity>)

    @Query("DELETE FROM songs WHERE id IN (:ids)")
    suspend fun deleteByIds(ids: List<Long>)

    @Query("DELETE FROM songs WHERE id = :songId")
    suspend fun deleteById(songId: Long)

    @Query("UPDATE songs SET isFavorite = NOT isFavorite WHERE id = :songId")
    suspend fun toggleFavorite(songId: Long)

    @Query("UPDATE songs SET lastPlayedAtMs = :timestampMs WHERE id = :songId")
    suspend fun markPlayed(songId: Long, timestampMs: Long)
}
