package com.offline.musicplayer.core.model

data class MusicFolder(
    val path: String,
    val name: String,
    val songCount: Int,
    val isHidden: Boolean
)
