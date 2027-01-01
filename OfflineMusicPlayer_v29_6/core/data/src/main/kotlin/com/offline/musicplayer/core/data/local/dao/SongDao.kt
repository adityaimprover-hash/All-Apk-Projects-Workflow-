package com.offline.musicplayer.core.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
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

data class SongArtworkRecord(
    val id: Long,
    val contentUri: String,
    val filePath: String,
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

    @Query("SELECT * FROM songs WHERE id IN (:ids)")
    suspend fun getSongsByIds(ids: List<Long>): List<SongEntity>

    @Query("""
        SELECT * FROM songs
        WHERE folderPath NOT IN (SELECT folderPath FROM hidden_folders)
          AND (CASE WHEN album = '' THEN 'Unknown Album' ELSE album END) IN (:albumNames)
        ORDER BY LOWER(album) ASC, discNumber ASC, trackNumber ASC, LOWER(title) ASC
    """)
    suspend fun getSongsByAlbums(albumNames: List<String>): List<SongEntity>

    @Query("""
        SELECT * FROM songs
        WHERE folderPath IN (:folderPaths)
        ORDER BY LOWER(folderName) ASC, LOWER(title) ASC
    """)
    suspend fun getSongsByFolders(folderPaths: List<String>): List<SongEntity>

    @Query("SELECT COUNT(*) FROM songs")
    suspend fun getSongCount(): Int

    @Query("SELECT COUNT(*) FROM songs WHERE dateModifiedSec = :sentinel")
    suspend fun getPendingMetadataCount(sentinel: Long): Int

    @Query("SELECT id, contentUri, dateModifiedSec, fileSizeBytes, isFavorite, lastPlayedAtMs FROM songs")
    suspend fun getAllScanFingerprints(): List<SongScanFingerprint>

    @Query("SELECT id, contentUri, filePath, artworkPath FROM songs WHERE artworkPath IS NOT NULL AND artworkPath != ''")
    suspend fun getSongsWithArtwork(): List<SongArtworkRecord>

    @Query("UPDATE songs SET artworkPath = :artworkPath WHERE id = :songId")
    suspend fun updateArtworkPath(songId: Long, artworkPath: String?)

    @Transaction
    suspend fun updateArtworkPaths(updates: Map<Long, String?>) {
        if (updates.isEmpty()) return
        for ((songId, path) in updates) {
            updateArtworkPath(songId, path)
        }
    }

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSongs(songs: List<SongEntity>)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertSongsIgnore(songs: List<SongEntity>): List<Long>

    @Query("""
        UPDATE songs SET
            filePath = :filePath,
            folderPath = :folderPath,
            folderName = :folderName,
            title = :title,
            artist = :artist,
            album = :album,
            albumArtist = :albumArtist,
            genre = :genre,
            year = :year,
            trackNumber = :trackNumber,
            discNumber = :discNumber,
            composer = :composer,
            durationMs = :durationMs,
            bitrateKbps = :bitrateKbps,
            sampleRateHz = :sampleRateHz,
            audioCodec = :audioCodec,
            artworkPath = :artworkPath,
            dateAddedSec = :dateAddedSec,
            dateModifiedSec = :dateModifiedSec,
            fileSizeBytes = :fileSizeBytes
        WHERE contentUri = :contentUri
    """)
    suspend fun updateSongMetadata(
        contentUri: String,
        filePath: String,
        folderPath: String,
        folderName: String,
        title: String,
        artist: String,
        album: String,
        albumArtist: String,
        genre: String,
        year: Int,
        trackNumber: Int,
        discNumber: String,
        composer: String,
        durationMs: Long,
        bitrateKbps: Int,
        sampleRateHz: Int,
        audioCodec: String,
        artworkPath: String?,
        dateAddedSec: Long,
        dateModifiedSec: Long,
        fileSizeBytes: Long
    )

    /**
     * Atomically inserts new songs and updates metadata on existing rows without ever
     * overwriting user-mutated fields (isFavorite, lastPlayedAtMs) or disturbing
     * playlist foreign references via SQLite DELETE+INSERT replacement.
     */
    @Transaction
    suspend fun upsertSongsPreservingUserState(songs: List<SongEntity>) {
        if (songs.isEmpty()) return
        val rowIds = insertSongsIgnore(songs)
        for (i in songs.indices) {
            if (rowIds[i] == -1L) {
                val s = songs[i]
                updateSongMetadata(
                    contentUri = s.contentUri,
                    filePath = s.filePath,
                    folderPath = s.folderPath,
                    folderName = s.folderName,
                    title = s.title,
                    artist = s.artist,
                    album = s.album,
                    albumArtist = s.albumArtist,
                    genre = s.genre,
                    year = s.year,
                    trackNumber = s.trackNumber,
                    discNumber = s.discNumber,
                    composer = s.composer,
                    durationMs = s.durationMs,
                    bitrateKbps = s.bitrateKbps,
                    sampleRateHz = s.sampleRateHz,
                    audioCodec = s.audioCodec,
                    artworkPath = s.artworkPath,
                    dateAddedSec = s.dateAddedSec,
                    dateModifiedSec = s.dateModifiedSec,
                    fileSizeBytes = s.fileSizeBytes
                )
            }
        }
    }

    @Query("DELETE FROM songs WHERE id IN (:ids)")
    suspend fun deleteByIds(ids: List<Long>)

    @Query("DELETE FROM songs WHERE id = :songId")
    suspend fun deleteById(songId: Long)

    @Query("UPDATE songs SET isFavorite = NOT isFavorite WHERE id = :songId")
    suspend fun toggleFavorite(songId: Long)

    @Query("UPDATE songs SET isFavorite = :isFavorite WHERE id IN (:songIds)")
    suspend fun setFavoriteForIds(songIds: List<Long>, isFavorite: Boolean)

    @Query("UPDATE songs SET lastPlayedAtMs = :timestampMs WHERE id = :songId")
    suspend fun markPlayed(songId: Long, timestampMs: Long)
}
