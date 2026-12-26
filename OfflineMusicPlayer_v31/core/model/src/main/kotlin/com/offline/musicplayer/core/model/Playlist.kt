package com.offline.musicplayer.core.model

data class Playlist(
    val id: Long,
    val name: String,
    val songCount: Int,
    val createdAtMs: Long
)
