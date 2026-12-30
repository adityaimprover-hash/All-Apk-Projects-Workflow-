package com.offline.musicplayer.core.data.scanner

import android.net.Uri
import com.offline.musicplayer.core.model.AudioFormatSupport

enum class ScanPhase {
    IDLE,
    DISCOVERING,
    ENRICHING,
    SCANNING_CUSTOM_FOLDERS,
    CLEANING_UP,
    COMPLETED
}

data class ScanProgress(
    val isScanning: Boolean = false,
    val phase: ScanPhase = ScanPhase.IDLE,
    val discoveredCount: Int = 0,
    val enrichedCount: Int = 0,
    val totalToEnrich: Int = 0
)

data class ScanPerformanceMetrics(
    val totalDiscovered: Int,
    val fastSeededCount: Int,
    val metadataExtractedCount: Int,
    val skippedUnchangedCount: Int,
    val staleRemovedCount: Int,
    val timeToFirstSongMs: Long,
    val timeToFirstBatchMs: Long,
    val totalScanTimeMs: Long,
    val metadataExtractionTimeMs: Long,
    val seedBatchSizes: List<Int>,
    val enrichmentBatchSizes: List<Int>
)

/**
 * Pure-Kotlin representation of a discovered audio file for JVM-testable progressive scanning.
 */
data class ScanCandidate(
    val id: Long,
    val contentUri: String,
    val filePath: String,
    val folderPath: String,
    val folderName: String,
    val displayName: String,
    val dateAddedSec: Long,
    val dateModifiedSec: Long,
    val fileSizeBytes: Long,
    val basicTitle: String = "",
    val basicArtist: String = "",
    val basicAlbum: String = "",
    val basicAlbumArtist: String = "",
    val basicDurationMs: Long = 0L,
    val basicTrackNumber: Int = 0,
    val basicYear: Int = 0,
    val basicBitrateKbps: Int = 0,
    val basicMimeType: String = "",
    val isFromSaf: Boolean = false
) {
    fun inferredCodecLabel(): String {
        if (AudioFormatSupport.isMidiFileName(displayName)) return "MIDI (TinySoundFont)"
        val ext = displayName.substringAfterLast('.', "").lowercase()
        return when (ext) {
            "mp3" -> "MP3"
            "flac" -> "FLAC"
            "wav" -> "PCM WAV"
            "aac" -> "AAC"
            "m4a" -> "MP4 Audio"
            "alac" -> "ALAC"
            "ogg" -> "Vorbis"
            "opus" -> "Opus"
            "wma" -> "WMA"
            "aiff", "aif" -> "PCM AIFF"
            "ape" -> "APE (Monkey's Audio)"
            "ac3" -> "AC3"
            "eac3", "ec3" -> "E-AC3"
            "dts" -> "DTS"
            "amr" -> "AMR"
            else -> basicMimeType.removePrefix("audio/").uppercase().ifBlank { "Audio" }
        }
    }
}

/**
 * Android-typed discovered audio file wrapper preserved for API compatibility.
 */
data class DiscoveredAudioFile(
    val id: Long,
    val contentUri: Uri,
    val filePath: String,
    val folderPath: String,
    val folderName: String,
    val displayName: String,
    val dateAddedSec: Long,
    val dateModifiedSec: Long,
    val fileSizeBytes: Long,
    val basicTitle: String = "",
    val basicArtist: String = "",
    val basicAlbum: String = "",
    val basicAlbumArtist: String = "",
    val basicDurationMs: Long = 0L,
    val basicTrackNumber: Int = 0,
    val basicYear: Int = 0,
    val basicBitrateKbps: Int = 0,
    val basicMimeType: String = ""
) {
    fun toScanCandidate(isFromSaf: Boolean = false): ScanCandidate = ScanCandidate(
        id = id,
        contentUri = contentUri.toString(),
        filePath = filePath,
        folderPath = folderPath,
        folderName = folderName,
        displayName = displayName,
        dateAddedSec = dateAddedSec,
        dateModifiedSec = dateModifiedSec,
        fileSizeBytes = fileSizeBytes,
        basicTitle = basicTitle,
        basicArtist = basicArtist,
        basicAlbum = basicAlbum,
        basicAlbumArtist = basicAlbumArtist,
        basicDurationMs = basicDurationMs,
        basicTrackNumber = basicTrackNumber,
        basicYear = basicYear,
        basicBitrateKbps = basicBitrateKbps,
        basicMimeType = basicMimeType,
        isFromSaf = isFromSaf
    )
}
