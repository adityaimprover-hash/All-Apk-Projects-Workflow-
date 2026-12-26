package com.offline.musicplayer.lyrics

import com.offline.musicplayer.core.data.repository.LyricsRepository
import com.offline.musicplayer.core.model.LyricsDocument
import javax.inject.Inject
import javax.inject.Singleton

/** Small in-memory LRU in front of the Room-backed lyrics repository. */
@Singleton
class LyricsCacheManager @Inject constructor(
    private val repository: LyricsRepository
) {
    private val memory = object : LinkedHashMap<Long, LyricsDocument>(8, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Long, LyricsDocument>?): Boolean =
            size > MAX_ENTRIES
    }

    @Synchronized
    fun peek(songId: Long): LyricsDocument? = memory[songId]

    suspend fun get(songId: Long): LyricsDocument? {
        peek(songId)?.let { return it }
        val stored = repository.getCachedLyrics(songId) ?: return null
        synchronized(this) { memory[songId] = stored }
        return stored
    }

    suspend fun put(document: LyricsDocument) {
        synchronized(this) { memory[document.songId] = document }
        repository.saveLyrics(document)
    }

    suspend fun invalidate(songId: Long) {
        synchronized(this) { memory.remove(songId) }
        repository.deleteLyrics(songId)
    }

    @Synchronized
    fun clearMemory() = memory.clear()

    private companion object {
        const val MAX_ENTRIES = 12
    }
}
