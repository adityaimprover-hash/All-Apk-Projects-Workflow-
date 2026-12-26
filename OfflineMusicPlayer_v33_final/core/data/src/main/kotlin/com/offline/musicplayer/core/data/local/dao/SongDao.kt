package com.offline.musicplayer.core.data.local.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import com.offline.musicplayer.core.data.local.entity.SongEntity
import kotlinx.coroutines.flow.Flow

data class SongScanFingerprint(
    val id: Long,
    val contentUri: String,
    val dateModifiedSec: Long,
    val fileSizeBytes: Long,
    val isFavorite: Boolean,
    val lastPlayedAtMs: Long,
    val artworkPath: String?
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

object SqlSearchUtils {
    fun escapeLikeQuery(rawQuery: String): String {
        val sb = StringBuilder(rawQuery.length + 8)
        for (ch in rawQuery) {
            if (ch == '\\' || ch == '%' || ch == '_') {
                sb.append('\\')
            }
            sb.append(ch)
        }
        return sb.toString()
    }
}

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
          AND (title LIKE '%' || :escapedQuery || '%' ESCAPE '\'
               OR artist LIKE '%' || :escapedQuery || '%' ESCAPE '\'
               OR album LIKE '%' || :escapedQuery || '%' ESCAPE '\')
        ORDER BY LOWER(title) ASC
    """)
    fun searchVisibleSongs(escapedQuery: String): Flow<List<SongEntity>>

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
            CASE WHEN TRIM(album) = '' THEN 'Unknown Album' ELSE TRIM(album) END AS name,
            CASE WHEN TRIM(albumArtist) != '' THEN TRIM(albumArtist)
                 WHEN TRIM(artist) != '' THEN TRIM(artist)
                 ELSE 'Unknown Artist' END AS artist,
            COUNT(*) AS songCount,
            MAX(year) AS year,
            MAX(NULLIF(artworkPath, '')) AS artworkPath
        FROM songs
        WHERE folderPath NOT IN (SELECT folderPath FROM hidden_folders)
        GROUP BY CASE WHEN TRIM(album) = '' THEN 'Unknown Album' ELSE TRIM(album) END
        ORDER BY LOWER(name) ASC
    """)
    fun observeAlbums(): Flow<List<AlbumSummaryRow>>

    @Query("""
        SELECT
            CASE WHEN TRIM(artist) = '' THEN 'Unknown Artist' ELSE TRIM(artist) END AS name,
            COUNT(*) AS songCount,
            COUNT(DISTINCT CASE WHEN TRIM(album) = '' THEN 'Unknown Album' ELSE TRIM(album) END) AS albumCount
        FROM songs
        WHERE folderPath NOT IN (SELECT folderPath FROM hidden_folders)
        GROUP BY CASE WHEN TRIM(artist) = '' THEN 'Unknown Artist' ELSE TRIM(artist) END
        ORDER BY LOWER(name) ASC
    """)
    fun observeArtists(): Flow<List<ArtistSummaryRow>>

    @Query("""
        SELECT * FROM songs
        WHERE folderPath NOT IN (SELECT folderPath FROM hidden_folders)
          AND (CASE WHEN TRIM(album) = '' THEN 'Unknown Album' ELSE TRIM(album) END) = :albumName
        ORDER BY CAST(discNumber AS INTEGER) ASC, trackNumber ASC, LOWER(title) ASC
    """)
    fun observeSongsByAlbum(albumName: String): Flow<List<SongEntity>>

    @Query("""
        SELECT * FROM songs
        WHERE folderPath NOT IN (SELECT folderPath FROM hidden_folders)
          AND (CASE WHEN TRIM(artist) = '' THEN 'Unknown Artist' ELSE TRIM(artist) END) = :artistName
        ORDER BY LOWER(TRIM(album)) ASC, CAST(discNumber AS INTEGER) ASC, trackNumber ASC, LOWER(title) ASC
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

    @Query("SELECT * FROM songs WHERE id IN (:ids)")
    suspend fun getSongsByIds(ids: List<Long>): List<SongEntity>

    @Query("SELECT id, contentUri, dateModifiedSec, fileSizeBytes, isFavorite, lastPlayedAtMs, artworkPath FROM songs")
    suspend fun getAllScanFingerprints(): List<SongScanFingerprint>

    @Query("SELECT * FROM songs")
    suspend fun getAllSongsSnapshot(): List<SongEntity>

    @Query("SELECT DISTINCT artworkPath FROM songs WHERE artworkPath IS NOT NULL AND artworkPath != ''")
    suspend fun getAllReferencedArtworkPaths(): List<String>

    /**
     * Uses Room `@Upsert` (`INSERT ... ON CONFLICT DO UPDATE`) instead of `OnConflictStrategy.REPLACE`
     * so updating a song's metadata/artwork never triggers `ON DELETE CASCADE` on `playlist_songs`.
     */
    @Upsert
    suspend fun upsertSongs(songs: List<SongEntity>)

    @Query("UPDATE songs SET artworkPath = :artworkPath WHERE id = :songId")
    suspend fun updateArtworkPath(songId: Long, artworkPath: String?)

    @Query("DELETE FROM songs WHERE id IN (:ids)")
    suspend fun deleteByIds(ids: List<Long>)

    @Query("DELETE FROM songs WHERE id = :songId")
    suspend fun deleteById(songId: Long)

    @Query("UPDATE songs SET isFavorite = NOT isFavorite WHERE id = :songId")
    suspend fun toggleFavorite(songId: Long)

    @Query("UPDATE songs SET lastPlayedAtMs = :timestampMs WHERE id = :songId")
    suspend fun markPlayed(songId: Long, timestampMs: Long)
}
