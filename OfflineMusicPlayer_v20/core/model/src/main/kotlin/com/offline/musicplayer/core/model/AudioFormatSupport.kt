package com.offline.musicplayer.core.model

object AudioFormatSupport {
    /**
     * Practical audio extensions targeted by the independent FFmpeg 7.1 + TinySoundFont engines.
     * Extensions are only used for storage discovery; real format/codec verification is performed
     * by libavformat/libavcodec, TagLib 2.x, and TinySoundFont at scan/decode time.
     */
    val DISCOVERY_EXTENSIONS: Set<String> = setOf(
        "mp3", "flac", "wav", "aac", "m4a", "ogg", "opus",
        "wma", "aiff", "aif", "alac", "ape", "ac3", "eac3", "ec3",
        "dts", "amr", "mid", "midi"
    )

    val MIDI_EXTENSIONS: Set<String> = setOf("mid", "midi")

    fun isSupportedDiscoveryFile(fileName: String): Boolean {
        val ext = fileName.substringAfterLast('.', "").lowercase()
        return ext in DISCOVERY_EXTENSIONS
    }

    fun isMidiFileName(fileName: String): Boolean {
        val ext = fileName.substringAfterLast('.', "").lowercase()
        return ext in MIDI_EXTENSIONS
    }

    fun fallbackTitleFromFileName(fileName: String): String {
        val clean = fileName.substringAfterLast('/').substringAfterLast('\\')
        val withoutExt = clean.substringBeforeLast('.')
        return withoutExt.ifBlank { clean.ifBlank { "Unknown Track" } }
    }
}
