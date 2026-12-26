package com.offline.musicplayer.core.data.repository

import com.offline.musicplayer.core.model.LyricsDocument

interface LyricsRepository {

    suspend fun getCachedLyrics(songId: Long): LyricsDocument?

    suspend fun getCachedLyricsByFingerprint(fingerprint: String): LyricsDocument?

    suspend fun saveLyrics(document: LyricsDocument)

    suspend fun deleteLyrics(songId: Long)

    suspend fun count(): Int
}
