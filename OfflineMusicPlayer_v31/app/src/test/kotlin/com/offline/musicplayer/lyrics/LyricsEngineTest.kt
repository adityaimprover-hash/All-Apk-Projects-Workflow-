package com.offline.musicplayer.lyrics

import com.offline.musicplayer.core.model.LyricsCodec
import com.offline.musicplayer.core.model.LyricsLine
import com.offline.musicplayer.core.model.LyricsWord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LyricsEngineTest {

    @Test
    fun lrcParser_parsesLineTimestamps() {
        val lrc = """
            [00:12.34]First line
            [00:15.50]Second line
            [01:02.10]Third line
        """.trimIndent()
        val lines = LrcParser.parse(lrc)
        assertEquals(3, lines.size)
        assertEquals(12_340L, lines[0].startMs)
        assertEquals(15_500L, lines[1].startMs)
        assertEquals(62_100L, lines[2].startMs)
        assertEquals("Second line", lines[1].text)
    }

    @Test
    fun lrcParser_parsesWordLevelTimestamps() {
        val lrc = "[00:10.00]<00:10.00>Hello <00:10.50>world <00:11.20>again"
        val lines = LrcParser.parse(lrc)
        assertEquals(1, lines.size)
        assertEquals(3, lines[0].words.size)
        assertEquals("Hello", lines[0].words[0].text)
        assertEquals(10_000L, lines[0].words[0].startMs)
        assertEquals(10_500L, lines[0].words[1].startMs)
        assertEquals("Hello world again", lines[0].text)
    }

    @Test
    fun lrcParser_handlesMultipleTimestampsOnOneLine() {
        val lines = LrcParser.parse("[00:01.00][00:20.00]Repeated chorus")
        assertEquals(2, lines.size)
        assertEquals(1_000L, lines[0].startMs)
        assertEquals(20_000L, lines[1].startMs)
    }

    @Test
    fun syncEngine_findsCurrentLineAndWord() {
        val lines = listOf(
            LyricsLine(0L, 1000L, "a"),
            LyricsLine(1000L, 2000L, "b"),
            LyricsLine(2000L, 3000L, "c")
        )
        assertEquals(-1, SmartLyricsSyncEngine.currentLineIndex(lines, 0L).let { if (it < 0) -1 else it })
        assertEquals(0, SmartLyricsSyncEngine.currentLineIndex(lines, 500L))
        assertEquals(1, SmartLyricsSyncEngine.currentLineIndex(lines, 1500L))
        assertEquals(2, SmartLyricsSyncEngine.currentLineIndex(lines, 2500L))

        val line = LyricsLine(
            0L, 1000L, "one two",
            listOf(
                LyricsWord("one", 0L, 500L),
                LyricsWord("two", 500L, 1000L)
            )
        )
        assertEquals(0, SmartLyricsSyncEngine.currentWordIndex(line, 100L))
        assertEquals(1, SmartLyricsSyncEngine.currentWordIndex(line, 700L))
    }

    @Test
    fun alignmentEngine_distributesLinesAcrossVocalSegments() {
        val lines = LyricsAlignmentEngine.align(
            plainLines = listOf("first", "second", "third"),
            vocalSegments = listOf(0L..1000L, 2000L..3000L),
            durationMs = 4000L
        )
        assertEquals(3, lines.size)
        assertTrue(lines[0].startMs >= 0L)
        assertTrue(lines[2].endMs <= 3000L)
        assertTrue(lines[0].startMs <= lines[1].startMs)
        assertTrue(lines[1].startMs <= lines[2].startMs)
    }

    @Test
    fun vocalActivityDetector_detectsActiveSegments() {
        val sampleRate = 8000
        val samples = ShortArray(sampleRate * 2)
        // first second silent, second second loud
        for (i in sampleRate until sampleRate * 2) {
            samples[i] = (if (i % 2 == 0) 8000 else -8000).toShort()
        }
        val segments = VocalActivityDetector.detect(samples, sampleRate)
        assertTrue(segments.isNotEmpty())
        assertTrue(segments.first().first >= 900L)
    }

    @Test
    fun codec_roundTripsLinesAndWordsWithSeparators() {
        val lines = listOf(
            LyricsLine(0L, 1000L, "hello|world;x", listOf(LyricsWord("hello|world;x", 0L, 1000L)))
        )
        val decodedLines = LyricsCodec.decodeLines(LyricsCodec.encodeLines(lines))
        assertEquals(lines, decodedLines)
        val decodedWords = LyricsCodec.decodeWords(LyricsCodec.encodeWords(lines))
        assertEquals(1, decodedWords.size)
        assertEquals("hello|world;x", decodedWords[0][0].text)
    }

    @Test
    fun taskManager_deduplicatesConcurrentJobs() {
        val manager = LyricsTaskManager()
        var runs = 0
        val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Unconfined)
        manager.launch(scope, 1L) { runs++ }
        manager.launch(scope, 1L) { runs++ }
        assertEquals(1, runs)
        assertTrue(manager.hasCompleted(1L))
        assertFalse(manager.isRunning(1L))
    }
}
