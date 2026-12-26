package com.offline.musicplayer.core.model

/**
 * Pure-Kotlin, dependency-free codec used to persist lyric line/word timestamps inside Room
 * text columns. Escapes the field separator so arbitrary lyric text round-trips losslessly.
 */
object LyricsCodec {

    private const val LINE_SEP = '\n'
    private const val FIELD_SEP = '|'
    private const val WORD_SEP = ';'

    private fun escape(text: String): String = buildString(text.length + 4) {
        for (ch in text) {
            when (ch) {
                '\\' -> append("\\\\")
                '|' -> append("\\p")
                ';' -> append("\\s")
                '\n' -> append("\\n")
                '\r' -> {}
                else -> append(ch)
            }
        }
    }

    private fun unescape(text: String): String = buildString(text.length) {
        var i = 0
        while (i < text.length) {
            val ch = text[i]
            if (ch == '\\' && i + 1 < text.length) {
                when (text[i + 1]) {
                    'p' -> append('|')
                    's' -> append(';')
                    'n' -> append('\n')
                    '\\' -> append('\\')
                    else -> append(text[i + 1])
                }
                i += 2
            } else {
                append(ch)
                i++
            }
        }
    }

    fun encodeLines(lines: List<LyricsLine>): String =
        lines.joinToString(LINE_SEP.toString()) { line ->
            "${line.startMs}$FIELD_SEP${line.endMs}$FIELD_SEP${escape(line.text)}"
        }

    fun decodeLines(encoded: String): List<LyricsLine> {
        if (encoded.isBlank()) return emptyList()
        return encoded.split(LINE_SEP).mapNotNull { row ->
            val parts = row.split(FIELD_SEP, limit = 3)
            if (parts.size < 3) return@mapNotNull null
            val start = parts[0].toLongOrNull() ?: return@mapNotNull null
            val end = parts[1].toLongOrNull() ?: return@mapNotNull null
            LyricsLine(startMs = start, endMs = end, text = unescape(parts[2]))
        }
    }

    fun encodeWords(lines: List<LyricsLine>): String =
        lines.joinToString(LINE_SEP.toString()) { line ->
            line.words.joinToString(WORD_SEP.toString()) { word ->
                "${word.startMs}$FIELD_SEP${word.endMs}$FIELD_SEP${escape(word.text)}"
            }
        }

    fun decodeWords(encoded: String): List<List<LyricsWord>> {
        if (encoded.isBlank()) return emptyList()
        return encoded.split(LINE_SEP).map { row ->
            if (row.isBlank()) return@map emptyList()
            row.split(WORD_SEP).mapNotNull { cell ->
                val parts = cell.split(FIELD_SEP, limit = 3)
                if (parts.size < 3) return@mapNotNull null
                val start = parts[0].toLongOrNull() ?: return@mapNotNull null
                val end = parts[1].toLongOrNull() ?: return@mapNotNull null
                LyricsWord(startMs = start, endMs = end, text = unescape(parts[2]))
            }
        }
    }
}
