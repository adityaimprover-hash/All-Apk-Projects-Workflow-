package com.offline.musicplayer.core.model

data class Album(
    val name: String,
    val artist: String,
    val songCount: Int,
    val year: Int,
    val artworkPath: String?
)
