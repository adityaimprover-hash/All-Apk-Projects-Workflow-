package com.offline.musicplayer.lyrics

import com.offline.musicplayer.core.model.LyricsLine
import com.offline.musicplayer.core.model.LyricsWord

/**
 * Parses both classic line-timed LRC and enhanced word-timed LRC (<mm:ss.xx>word).
 * Pure Kotlin — no Android dependencies, fully unit-testable.
 */
object LrcParser {

    private val LINE_TAG = Regex("\\[(\\d{1,3}):(\\d{1,2})(?:[.:](\\d{1,3}))?]")
    private val WORD_TAG = Regex("<(\\d{1,3}):(\\d{1,2})(?:[.:](\\d{1,3}))?>")

    private fun timeOf(match: MatchResult): Long {
        val minutes = match.groupValues[1].toLongOrNull() ?: 0L
        val seconds = match.groupValues[2].toLongOrNull() ?: 0L
        val fraction = match.groupValues.getOrNull(3).orEmpty()
        val millis = when (fraction.length) {
            0 -> 0L
            1 -> fraction.toLong() * 100L
            2 -> fraction.toLong() * 10L
            else -> fraction.take(3).toLong()
        }
        return minutes * 60_000L + seconds * 1_000L + millis
    }

    fun parse(lrc: String): List<LyricsLine> {
        data class Raw(val startMs: Long, val text: String)

        val raws = ArrayList<Raw>()
        for (rawLine in lrc.lineSequence()) {
            val line = rawLine.trim()
            if (line.isEmpty()) continue
            val tags = LINE_TAG.findAll(line).toList()
            if (tags.isEmpty()) continue
            val text = line.substring(tags.last().range.last + 1).trim()
            if (text.isEmpty()) continue
            for (tag in tags) raws.add(Raw(timeOf(tag), text))
        }
        if (raws.isEmpty()) return emptyList()
        raws.sortBy { it.startMs }

        val out = ArrayList<LyricsLine>(raws.size)
        for (i in raws.indices) {
            val raw = raws[i]
            val nextStart = if (i + 1 < raws.size) raws[i + 1].startMs else raw.startMs + 4_000L
            val lineEnd = maxOf(nextStart, raw.startMs + 1L)

            val wordMatches = WORD_TAG.findAll(raw.text).toList()
            val words = ArrayList<LyricsWord>()
            if (wordMatches.isNotEmpty()) {
                for (w in wordMatches.indices) {
                    val m = wordMatches[w]
                    val wStart = timeOf(m)
                    val textStart = m.range.last + 1
                    val textEnd = if (w + 1 < wordMatches.size) wordMatches[w + 1].range.first else raw.text.length
                    val wText = raw.text.substring(textStart, textEnd).trim()
                    if (wText.isEmpty()) continue
                    val wEnd = if (w + 1 < wordMatches.size) timeOf(wordMatches[w + 1]) else lineEnd
                    words.add(LyricsWord(text = wText, startMs = wStart, endMs = maxOf(wEnd, wStart + 1L)))
                }
            }

            val plainText = if (words.isNotEmpty()) {
                words.joinToString(" ") { it.text }
            } else {
                WORD_TAG.replace(raw.text, "").trim()
            }
            val lineStart = if (words.isNotEmpty()) words.first().startMs else raw.startMs
            out.add(
                LyricsLine(
                    startMs = lineStart,
                    endMs = lineEnd,
                    text = plainText,
                    words = words
                )
            )
        }
        return out
    }

    /** Splits plain (unsynchronised) lyrics into non-empty text lines. */
    fun splitPlainLines(plain: String): List<String> =
        plain.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
}
