package com.offline.musicplayer.lyrics

import com.offline.musicplayer.core.model.LyricsLine

/** Result of a lyrics discovery attempt (online providers). */
sealed interface LyricsDiscoveryResult {
    data class Synced(val lrc: String, val provider: String) : LyricsDiscoveryResult
    data class Plain(val text: String, val provider: String) : LyricsDiscoveryResult
    data object NotFound : LyricsDiscoveryResult
    data class Failed(val message: String) : LyricsDiscoveryResult
}

/** Result of an AI transcription request for one audio chunk. */
data class TranscriptionChunkResult(
    val language: String?,
    val confidence: Float,
    val lines: List<LyricsLine>
)

sealed interface TranscriptionResult {
    data class Success(val lines: List<LyricsLine>, val language: String?, val confidence: Float) : TranscriptionResult
    data class Failure(val message: String) : TranscriptionResult
}
