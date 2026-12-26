package com.offline.musicplayer.core.data.local.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "songs",
    indices = [
        Index(value = ["contentUri"], unique = true),
        Index(value = ["folderPath"]),
        Index(value = ["album"]),
        Index(value = ["artist"]),
        Index(value = ["title"])
    ]
)
data class SongEntity(
    @PrimaryKey val id: Long,
    val contentUri: String,
    val filePath: String,
    val folderPath: String,
    val folderName: String,
    val title: String,
    val artist: String,
    val album: String,
    val albumArtist: String,
    val genre: String,
    val year: Int,
    val trackNumber: Int,
    val discNumber: String,
    val composer: String,
    val durationMs: Long,
    val bitrateKbps: Int,
    val sampleRateHz: Int,
    val audioCodec: String,
    val artworkPath: String?,
    val dateAddedSec: Long,
    val dateModifiedSec: Long,
    val fileSizeBytes: Long,
    val isFavorite: Boolean = false,
    val lastPlayedAtMs: Long = 0L
)
