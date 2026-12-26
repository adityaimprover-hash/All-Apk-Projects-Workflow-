package com.offline.musicplayer.core.data.local.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import com.offline.musicplayer.core.data.local.entity.LyricsEntity

@Dao
interface LyricsDao {

    @Query("SELECT * FROM lyrics WHERE songId = :songId LIMIT 1")
    suspend fun getBySongId(songId: Long): LyricsEntity?

    @Query("SELECT * FROM lyrics WHERE fingerprint = :fingerprint LIMIT 1")
    suspend fun getByFingerprint(fingerprint: String): LyricsEntity?

    @Upsert
    suspend fun upsert(entity: LyricsEntity)

    @Query("DELETE FROM lyrics WHERE songId = :songId")
    suspend fun deleteBySongId(songId: Long)

    @Query("SELECT COUNT(*) FROM lyrics")
    suspend fun count(): Int
}
