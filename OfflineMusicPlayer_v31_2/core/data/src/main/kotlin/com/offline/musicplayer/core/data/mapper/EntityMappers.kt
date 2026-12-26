package com.offline.musicplayer.core.data.mapper

import com.offline.musicplayer.core.data.local.dao.AlbumSummaryRow
import com.offline.musicplayer.core.data.local.dao.ArtistSummaryRow
import com.offline.musicplayer.core.data.local.dao.FolderSummaryRow
import com.offline.musicplayer.core.data.local.dao.PlaylistSummaryRow
import com.offline.musicplayer.core.data.local.entity.SongEntity
import com.offline.musicplayer.core.model.Album
import com.offline.musicplayer.core.model.Artist
import com.offline.musicplayer.core.model.MusicFolder
import com.offline.musicplayer.core.model.Playlist
import com.offline.musicplayer.core.model.Song

fun SongEntity.toDomain(): Song = Song(
    id = id,
    contentUri = contentUri,
    filePath = filePath,
    folderPath = folderPath,
    folderName = folderName,
    title = title,
    artist = artist,
    album = album,
    albumArtist = albumArtist,
    genre = genre,
    year = year,
    trackNumber = trackNumber,
    discNumber = discNumber,
    composer = composer,
    durationMs = durationMs,
    bitrateKbps = bitrateKbps,
    sampleRateHz = sampleRateHz,
    audioCodec = audioCodec,
    artworkPath = artworkPath,
    dateAddedSec = dateAddedSec,
    dateModifiedSec = dateModifiedSec,
    fileSizeBytes = fileSizeBytes,
    isFavorite = isFavorite,
    lastPlayedAtMs = lastPlayedAtMs
)

fun AlbumSummaryRow.toDomain(): Album = Album(
    name = name,
    artist = artist,
    songCount = songCount,
    year = year,
    artworkPath = artworkPath
)

fun ArtistSummaryRow.toDomain(): Artist = Artist(
    name = name,
    songCount = songCount,
    albumCount = albumCount
)

fun FolderSummaryRow.toDomain(): MusicFolder = MusicFolder(
    path = path,
    name = name,
    songCount = songCount,
    isHidden = isHidden
)

fun PlaylistSummaryRow.toDomain(): Playlist = Playlist(
    id = playlistId,
    name = name,
    songCount = songCount,
    createdAtMs = createdAtMs
)
