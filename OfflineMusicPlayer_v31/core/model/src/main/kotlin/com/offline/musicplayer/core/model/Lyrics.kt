package com.offline.musicplayer.core.model

/** Where a lyrics document came from. */
enum class LyricsSource {
    LOCAL_CACHE,
    ONLINE_SYNCED,
    ONLINE_PLAIN,
    AI_TRANSCRIPTION
}

/** Lifecycle of the automatic lyrics pipeline for the currently playing song. */
enum class LyricsStatus {
    IDLE,
    LOADING,
    READY,
    UNAVAILABLE
}

data class LyricsWord(
    val text: String,
    val startMs: Long,
    val endMs: Long
)

data class LyricsLine(
    val startMs: Long,
    val endMs: Long,
    val text: String,
    val words: List<LyricsWord> = emptyList()
)

data class LyricsDocument(
    val songId: Long,
    val lines: List<LyricsLine>,
    val plainText: String = "",
    val language: String? = null,
    val source: LyricsSource = LyricsSource.LOCAL_CACHE,
    val confidence: Float = 0f,
    val synced: Boolean = false,
    val fingerprint: String? = null,
    val lyricsVersion: Int = 1,
    val title: String = "",
    val artist: String = "",
    val album: String = ""
)

data class LyricsUiState(
    val songId: Long? = null,
    val status: LyricsStatus = LyricsStatus.IDLE,
    val lines: List<LyricsLine> = emptyList(),
    val source: LyricsSource? = null,
    val language: String? = null,
    val confidence: Float = 0f,
    val synced: Boolean = false,
    val currentLineIndex: Int = -1,
    val currentWordIndex: Int = -1
)
