package com.offline.musicplayer.core.data.repository

import com.offline.musicplayer.core.data.local.dao.LyricsDao
import com.offline.musicplayer.core.data.local.entity.LyricsEntity
import com.offline.musicplayer.core.model.LyricsCodec
import com.offline.musicplayer.core.model.LyricsDocument
import com.offline.musicplayer.core.model.LyricsLine
import com.offline.musicplayer.core.model.LyricsSource
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class LyricsRepositoryImpl @Inject constructor(
    private val lyricsDao: LyricsDao
) : LyricsRepository {

    override suspend fun getCachedLyrics(songId: Long): LyricsDocument? =
        lyricsDao.getBySongId(songId)?.toDomain()

    override suspend fun getCachedLyricsByFingerprint(fingerprint: String): LyricsDocument? =
        lyricsDao.getByFingerprint(fingerprint)?.toDomain()

    override suspend fun saveLyrics(document: LyricsDocument) {
        val now = System.currentTimeMillis()
        val existing = lyricsDao.getBySongId(document.songId)
        val entity = LyricsEntity(
            songId = document.songId,
            fingerprint = document.fingerprint,
            title = document.title,
            artist = document.artist,
            album = document.album,
            lyricsText = document.plainText,
            lineTimestampsJson = LyricsCodec.encodeLines(document.lines),
            wordTimestampsJson = LyricsCodec.encodeWords(document.lines),
            language = document.language,
            source = document.source.name,
            confidence = document.confidence,
            createdAtMs = existing?.createdAtMs ?: now,
            updatedAtMs = now,
            lyricsVersion = document.lyricsVersion
        )
        lyricsDao.upsert(entity)
    }

    override suspend fun deleteLyrics(songId: Long) = lyricsDao.deleteBySongId(songId)

    override suspend fun count(): Int = lyricsDao.count()

    private fun LyricsEntity.toDomain(): LyricsDocument {
        val lines: List<LyricsLine> = LyricsCodec.decodeLines(lineTimestampsJson)
        val words = LyricsCodec.decodeWords(wordTimestampsJson)
        val merged = if (words.size == lines.size) {
            lines.mapIndexed { index, line -> line.copy(words = words[index]) }
        } else {
            lines
        }
        return LyricsDocument(
            songId = songId,
            lines = merged,
            plainText = lyricsText,
            language = language,
            source = runCatching { LyricsSource.valueOf(source) }.getOrDefault(LyricsSource.LOCAL_CACHE),
            confidence = confidence,
            synced = merged.any { it.startMs > 0L },
            fingerprint = fingerprint,
            lyricsVersion = lyricsVersion,
            title = title,
            artist = artist,
            album = album
        )
    }
}
