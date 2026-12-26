package com.offline.musicplayer.core.data.local.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "lyrics",
    indices = [Index(value = ["fingerprint"])]
)
data class LyricsEntity(
    @PrimaryKey val songId: Long,
    val fingerprint: String?,
    val title: String,
    val artist: String,
    val album: String,
    val lyricsText: String,
    val lineTimestampsJson: String,
    val wordTimestampsJson: String,
    val language: String?,
    val source: String,
    val confidence: Float,
    val createdAtMs: Long,
    val updatedAtMs: Long,
    val lyricsVersion: Int
)
