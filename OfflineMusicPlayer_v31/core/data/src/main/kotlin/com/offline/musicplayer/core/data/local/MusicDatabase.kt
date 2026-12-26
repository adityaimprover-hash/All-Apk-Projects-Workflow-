package com.offline.musicplayer.core.data.local

import androidx.room.Database
import androidx.room.RoomDatabase
import com.offline.musicplayer.core.data.local.dao.FolderDao
import com.offline.musicplayer.core.data.local.dao.LyricsDao
import com.offline.musicplayer.core.data.local.dao.PlaylistDao
import com.offline.musicplayer.core.data.local.dao.SongDao
import com.offline.musicplayer.core.data.local.entity.CustomScanFolderEntity
import com.offline.musicplayer.core.data.local.entity.LyricsEntity
import com.offline.musicplayer.core.data.local.entity.HiddenFolderEntity
import com.offline.musicplayer.core.data.local.entity.PlaylistEntity
import com.offline.musicplayer.core.data.local.entity.PlaylistSongCrossRef
import com.offline.musicplayer.core.data.local.entity.SongEntity

@Database(
    entities = [
        SongEntity::class,
        HiddenFolderEntity::class,
        CustomScanFolderEntity::class,
        PlaylistEntity::class,
        PlaylistSongCrossRef::class,
        LyricsEntity::class
    ],
    version = 2,
    exportSchema = false
)
abstract class MusicDatabase : RoomDatabase() {
    abstract fun songDao(): SongDao
    abstract fun folderDao(): FolderDao
    abstract fun playlistDao(): PlaylistDao
    abstract fun lyricsDao(): LyricsDao
}
