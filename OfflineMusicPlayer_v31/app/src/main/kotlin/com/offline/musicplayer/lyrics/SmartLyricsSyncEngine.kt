package com.offline.musicplayer.lyrics

import com.offline.musicplayer.core.model.LyricsLine

/**
 * Pure position → (line, word) resolver driven exclusively by the playback engine's real
 * position. No wall-clock timers are used, so pause / seek / speed / song switch stay in sync.
 */
object SmartLyricsSyncEngine {

    fun currentLineIndex(lines: List<LyricsLine>, positionMs: Long): Int {
        if (lines.isEmpty()) return -1
        if (positionMs < lines.first().startMs) return -1
        var lo = 0
        var hi = lines.lastIndex
        var ans = -1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            if (lines[mid].startMs <= positionMs) {
                ans = mid
                lo = mid + 1
            } else {
                hi = mid - 1
            }
        }
        return ans
    }

    fun currentWordIndex(line: LyricsLine?, positionMs: Long): Int {
        if (line == null || line.words.isEmpty()) return -1
        var ans = -1
        for (i in line.words.indices) {
            val word = line.words[i]
            if (word.startMs <= positionMs) ans = i else break
        }
        return ans
    }
}
