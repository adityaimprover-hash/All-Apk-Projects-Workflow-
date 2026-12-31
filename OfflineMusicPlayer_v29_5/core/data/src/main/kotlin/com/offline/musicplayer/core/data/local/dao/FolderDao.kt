package com.offline.musicplayer.core.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.offline.musicplayer.core.data.local.entity.CustomScanFolderEntity
import com.offline.musicplayer.core.data.local.entity.HiddenFolderEntity
import kotlinx.coroutines.flow.Flow

data class FolderSummaryRow(
    val path: String,
    val name: String,
    val songCount: Int,
    val isHidden: Boolean
)

@Dao
interface FolderDao {

    @Query("""
        SELECT
            s.folderPath AS path,
            s.folderName AS name,
            COUNT(s.id) AS songCount,
            CASE WHEN h.folderPath IS NOT NULL THEN 1 ELSE 0 END AS isHidden
        FROM songs s
        LEFT JOIN hidden_folders h ON s.folderPath = h.folderPath
        GROUP BY s.folderPath
        ORDER BY LOWER(s.folderName) ASC
    """)
    fun observeAllFolders(): Flow<List<FolderSummaryRow>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun hideFolder(entity: HiddenFolderEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun hideFolders(entities: List<HiddenFolderEntity>)

    @Query("DELETE FROM hidden_folders WHERE folderPath = :folderPath")
    suspend fun unhideFolder(folderPath: String)

    @Query("DELETE FROM hidden_folders WHERE folderPath IN (:folderPaths)")
    suspend fun unhideFolders(folderPaths: List<String>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun addCustomScanFolder(entity: CustomScanFolderEntity)

    @Query("DELETE FROM custom_scan_folders WHERE treeUri = :treeUri")
    suspend fun removeCustomScanFolder(treeUri: String)

    @Query("SELECT * FROM custom_scan_folders ORDER BY addedAtMs DESC")
    suspend fun getAllCustomScanFolders(): List<CustomScanFolderEntity>

    @Query("SELECT * FROM custom_scan_folders ORDER BY addedAtMs DESC")
    fun observeCustomScanFolders(): Flow<List<CustomScanFolderEntity>>
}
