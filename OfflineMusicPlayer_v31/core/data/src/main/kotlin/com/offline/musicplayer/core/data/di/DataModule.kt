package com.offline.musicplayer.core.data.di

import android.content.Context
import androidx.room.Room
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.offline.musicplayer.core.data.local.MusicDatabase
import com.offline.musicplayer.core.data.local.dao.FolderDao
import com.offline.musicplayer.core.data.local.dao.LyricsDao
import com.offline.musicplayer.core.data.local.dao.PlaylistDao
import com.offline.musicplayer.core.data.local.dao.SongDao
import com.offline.musicplayer.core.data.repository.LyricsRepository
import com.offline.musicplayer.core.data.repository.LyricsRepositoryImpl
import com.offline.musicplayer.core.data.repository.MusicRepository
import com.offline.musicplayer.core.data.repository.MusicRepositoryImpl
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

val MIGRATION_1_2 = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `lyrics` (" +
                "`songId` INTEGER NOT NULL, " +
                "`fingerprint` TEXT, " +
                "`title` TEXT NOT NULL, " +
                "`artist` TEXT NOT NULL, " +
                "`album` TEXT NOT NULL, " +
                "`lyricsText` TEXT NOT NULL, " +
                "`lineTimestampsJson` TEXT NOT NULL, " +
                "`wordTimestampsJson` TEXT NOT NULL, " +
                "`language` TEXT, " +
                "`source` TEXT NOT NULL, " +
                "`confidence` REAL NOT NULL, " +
                "`createdAtMs` INTEGER NOT NULL, " +
                "`updatedAtMs` INTEGER NOT NULL, " +
                "`lyricsVersion` INTEGER NOT NULL, " +
                "PRIMARY KEY(`songId`))"
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_lyrics_fingerprint` ON `lyrics` (`fingerprint`)")
    }
}

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {

    @Provides
    @Singleton
    fun provideMusicDatabase(@ApplicationContext context: Context): MusicDatabase {
        return Room.databaseBuilder(
            context,
            MusicDatabase::class.java,
            "offline_music_player.db"
        ).addMigrations(MIGRATION_1_2).build()
    }

    @Provides
    fun provideSongDao(db: MusicDatabase): SongDao = db.songDao()

    @Provides
    fun provideFolderDao(db: MusicDatabase): FolderDao = db.folderDao()

    @Provides
    fun providePlaylistDao(db: MusicDatabase): PlaylistDao = db.playlistDao()

    @Provides
    fun provideLyricsDao(db: MusicDatabase): LyricsDao = db.lyricsDao()
}

@Module
@InstallIn(SingletonComponent::class)
abstract class RepositoryModule {

    @Binds
    @Singleton
    abstract fun bindMusicRepository(impl: MusicRepositoryImpl): MusicRepository

    @Binds
    @Singleton
    abstract fun bindLyricsRepository(impl: LyricsRepositoryImpl): LyricsRepository
}
