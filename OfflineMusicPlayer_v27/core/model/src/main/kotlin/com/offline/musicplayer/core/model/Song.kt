package com.offline.musicplayer.core.model

data class Song(
    val id: Long,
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
    val isFavorite: Boolean,
    val lastPlayedAtMs: Long
) {
    val displayArtist: String
        get() = artist.ifBlank { "Unknown Artist" }

    val displayAlbum: String
        get() = album.ifBlank { "Unknown Album" }
}
