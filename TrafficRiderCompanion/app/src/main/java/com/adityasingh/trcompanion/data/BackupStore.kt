package com.adityasingh.trcompanion.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Delete
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "backups")
data class BackupRecord(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val createdAt: Long,
    val label: String,
    val note: String,
    val rootsJson: String,
    val folder: String,
    val fileCount: Int,
    val totalBytes: Long,
    val manifestSha256: String
)

@Dao
interface BackupDao {

    @Query("SELECT * FROM backups ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<BackupRecord>>

    @Query("SELECT * FROM backups ORDER BY createdAt DESC LIMIT 1")
    suspend fun latest(): BackupRecord?

    @Insert
    suspend fun insert(record: BackupRecord): Long

    @Delete
    suspend fun delete(record: BackupRecord)
}

@Database(entities = [BackupRecord::class], version = 1, exportSchema = false)
abstract class AppDatabase : RoomDatabase() {

    abstract fun backupDao(): BackupDao

    companion object {
        @Volatile
        private var INSTANCE: AppDatabase? = null

        fun get(context: Context): AppDatabase =
            INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "trcompanion.db"
                ).build().also { INSTANCE = it }
            }
    }
}
