package com.offline.musicplayer.lyrics

import com.offline.musicplayer.core.model.LyricsLine
import com.offline.musicplayer.core.model.LyricsWord
import com.offline.musicplayer.core.model.Song
import kotlinx.coroutines.CancellationException
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Cloud AI transcription of singing voice. Chunks are taken only from detected vocal activity
 * segments, uploaded to the configured provider with overlapping boundaries, then merged while
 * removing duplicated words created by the overlap.
 */
@Singleton
class AILyricsTranscriptionEngine @Inject constructor(
    private val analysisProcessor: AudioAnalysisProcessor,
    private val provider: HybridAIProvider
) {

    private companion object {
        const val MAX_CHUNK_MS = 20_000L
        const val CHUNK_OVERLAP_MS = 1_500L
        const val MIN_CONFIDENCE = 0.35f
    }

    suspend fun transcribe(song: Song, analysis: AudioAnalysisProcessor.AudioAnalysis): TranscriptionResult {
        if (analysis.vocalSegments.isEmpty()) return TranscriptionResult.Failure("No vocal activity detected")
        val chunks = planChunks(analysis.vocalSegments)
        if (chunks.isEmpty()) return TranscriptionResult.Failure("No usable audio chunks")

        val merged = ArrayList<LyricsLine>()
        var language: String? = null
        var confidenceSum = 0f
        var confidenceCount = 0

        for (chunk in chunks) {
            val wav = analysisProcessor.extractChunkWav(song, chunk.first, chunk.last)
            if (wav == null || wav.isEmpty()) continue
            val result = try {
                provider.transcribeChunk(wav, language)
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                null
            } ?: continue
            if (result.confidence > 0f) {
                confidenceSum += result.confidence
                confidenceCount++
            }
            if (!result.language.isNullOrBlank()) language = result.language
            for (line in result.lines) {
                merged.add(
                    LyricsLine(
                        startMs = line.startMs + chunk.first,
                        endMs = line.endMs + chunk.first,
                        text = line.text,
                        words = line.words.map {
                            LyricsWord(
                                text = it.text,
                                startMs = it.startMs + chunk.first,
                                endMs = it.endMs + chunk.first
                            )
                        }
                    )
                )
            }
        }

        if (merged.isEmpty()) return TranscriptionResult.Failure("Empty transcription")
        val deduped = dedupeOverlappingLines(merged)
        val confidence = if (confidenceCount > 0) confidenceSum / confidenceCount else 0f
        if (confidence in 0.0001f..MIN_CONFIDENCE) {
            return TranscriptionResult.Failure("Low-confidence transcription ($confidence)")
        }
        return TranscriptionResult.Success(deduped, language, confidence)
    }

    private fun planChunks(segments: List<LongRange>): List<LongRange> {
        val chunks = ArrayList<LongRange>()
        var cursor: Long? = null
        var start = 0L
        for (seg in segments) {
            val segStart = seg.first
            val segEnd = seg.last
            if (cursor == null) {
                start = segStart
                cursor = segEnd
            } else if (segEnd - start <= MAX_CHUNK_MS) {
                cursor = segEnd
            } else {
                chunks.add(start..cursor)
                start = maxOf(segStart - CHUNK_OVERLAP_MS, cursor - CHUNK_OVERLAP_MS).coerceAtLeast(0L)
                cursor = segEnd
            }
        }
        cursor?.let { chunks.add(start..it) }
        return chunks.filter { it.last > it.first }
    }

    /** Removes lines duplicated by overlapping chunk boundaries. */
    private fun dedupeOverlappingLines(lines: List<LyricsLine>): List<LyricsLine> {
        val sorted = lines.sortedBy { it.startMs }
        val out = ArrayList<LyricsLine>(sorted.size)
        for (line in sorted) {
            val last = out.lastOrNull()
            if (last != null && last.text.equals(line.text, ignoreCase = true) &&
                kotlin.math.abs(last.startMs - line.startMs) < 1_200L
            ) {
                continue
            }
            out.add(line)
        }
        return out
    }
}
