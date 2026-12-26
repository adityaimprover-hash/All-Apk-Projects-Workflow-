package com.offline.musicplayer.lyrics

import com.offline.musicplayer.core.model.LyricsLine
import com.offline.musicplayer.core.model.LyricsWord

/**
 * Aligns plain-text lyric lines against detected vocal activity segments so that every line
 * receives a plausible start/end time (and word-level interpolation). Deterministic & pure.
 */
object LyricsAlignmentEngine {

    fun align(
        plainLines: List<String>,
        vocalSegments: List<LongRange>,
        durationMs: Long
    ): List<LyricsLine> {
        val lines = plainLines.map { it.trim() }.filter { it.isNotEmpty() }
        if (lines.isEmpty()) return emptyList()

        val safeDuration = durationMs.coerceAtLeast(1L)
        val segments = vocalSegments
            .filter { it.last > it.first }
            .sortedBy { it.first }
            .ifEmpty { listOf(0L..safeDuration) }

        val totalVocal = segments.sumOf { (it.last - it.first + 1) }.toDouble().coerceAtLeast(1.0)
        val weights = lines.map { it.length.coerceAtLeast(1).toDouble() }
        val totalWeight = weights.sum()

        fun pointAt(progress: Double): Long {
            val target = progress.coerceIn(0.0, 1.0) * totalVocal
            var acc = 0.0
            for (seg in segments) {
                val len = (seg.last - seg.first + 1).toDouble()
                if (target <= acc + len) return seg.first + (target - acc).toLong()
                acc += len
            }
            return segments.last().last
        }

        val out = ArrayList<LyricsLine>(lines.size)
        var cumulative = 0.0
        for (i in lines.indices) {
            val startProgress = cumulative / totalWeight
            cumulative += weights[i]
            val endProgress = cumulative / totalWeight
            val startMs = pointAt(startProgress)
            val endMs = maxOf(pointAt(endProgress), startMs + 1L)
            out.add(
                LyricsLine(
                    startMs = startMs,
                    endMs = endMs,
                    text = lines[i],
                    words = interpolateWords(lines[i], startMs, endMs)
                )
            )
        }
        return out
    }

    private fun interpolateWords(text: String, startMs: Long, endMs: Long): List<LyricsWord> {
        val tokens = text.split(' ').filter { it.isNotBlank() }
        if (tokens.isEmpty()) return emptyList()
        val span = (endMs - startMs).coerceAtLeast(1L)
        val totalChars = tokens.sumOf { it.length }.coerceAtLeast(1)
        var acc = 0
        return tokens.map { token ->
            val wStart = startMs + span * acc / totalChars
            acc += token.length
            val wEnd = startMs + span * acc / totalChars
            LyricsWord(text = token, startMs = wStart, endMs = maxOf(wEnd, wStart + 1L))
        }
    }
}
