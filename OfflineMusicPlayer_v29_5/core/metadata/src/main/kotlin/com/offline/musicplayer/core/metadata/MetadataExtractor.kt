package com.offline.musicplayer.core.metadata

import android.content.Context
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import com.offline.musicplayer.core.model.AudioFormatSupport
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

sealed interface EmbeddedArtworkExtractionResult {
    data class Found(val artworkPath: String) : EmbeddedArtworkExtractionResult
    data object NoEmbeddedArtwork : EmbeddedArtworkExtractionResult
    data object SourceUnavailable : EmbeddedArtworkExtractionResult
}

data class ExtractedMetadata(
    val title: String,
    val artist: String,
    val album: String,
    val albumArtist: String,
    val genre: String,
    val year: Int,
    val trackNumber: Int,
    val discNumber: String,
    val composer: String,
    val durationMs: Long,
    val bitrateKbps: Int,
    val sampleRateHz: Int,
    val audioCodec: String,
    val artworkPath: String?
)

@Singleton
class MetadataExtractor @Inject constructor(
    @ApplicationContext private val context: Context,
    private val tagLibReader: TagLibMetadataReader,
    private val artworkCacheManager: ArtworkCacheManager
) {
    suspend fun extract(uri: Uri, displayName: String): ExtractedMetadata = withContext(Dispatchers.IO) {
        val fallbackTitle = AudioFormatSupport.fallbackTitleFromFileName(displayName)

        // 1. Primary engine: TagLib 2.x + FFmpeg libavformat probe via Scoped Storage FD
        val nativeMeta = try {
            context.contentResolver.openFileDescriptor(uri, "r")?.use { pfd ->
                tagLibReader.readFromFd(pfd.fd, displayName, fallbackTitle)
            }
        } catch (_: Exception) {
            null
        }

        if (nativeMeta != null && (
                nativeMeta.durationMs > 0L ||
                nativeMeta.sampleRateHz > 0 ||
                nativeMeta.audioCodec.isNotBlank() ||
                nativeMeta.artist.isNotBlank()
            )
        ) {
            val artPath = artworkCacheManager.saveEmbeddedArtwork(nativeMeta.artworkBytes)
            return@withContext ExtractedMetadata(
                title = nativeMeta.title.ifBlank { fallbackTitle },
                artist = nativeMeta.artist,
                album = nativeMeta.album,
                albumArtist = nativeMeta.albumArtist,
                genre = nativeMeta.genre,
                year = nativeMeta.year,
                trackNumber = nativeMeta.trackNumber,
                discNumber = nativeMeta.discNumber,
                composer = nativeMeta.composer,
                durationMs = nativeMeta.durationMs,
                bitrateKbps = nativeMeta.bitrateKbps,
                sampleRateHz = nativeMeta.sampleRateHz,
                audioCodec = nativeMeta.audioCodec.ifBlank {
                    if (AudioFormatSupport.isMidiFileName(displayName)) "MIDI (TinySoundFont)" else "Unknown"
                },
                artworkPath = artPath
            )
        }

        // 2. Secondary fallback only when native TagLib/FFmpeg returned no stream info
        extractWithAndroidFallback(uri, displayName, fallbackTitle)
    }

    /**
     * Targeted embedded-artwork-only recovery from the original audio file without performing
     * a full library rescan or altering other track metadata.
     */
    suspend fun extractEmbeddedArtwork(
        uri: Uri,
        displayName: String
    ): EmbeddedArtworkExtractionResult = withContext(Dispatchers.IO) {
        val fallbackTitle = AudioFormatSupport.fallbackTitleFromFileName(displayName)
        var sourceWasReadable = false

        // 1. Primary: TagLib 2.x via Scoped Storage FD
        try {
            context.contentResolver.openFileDescriptor(uri, "r")?.use { pfd ->
                sourceWasReadable = true
                val nativeMeta = tagLibReader.readFromFd(pfd.fd, displayName, fallbackTitle)
                val savedPath = artworkCacheManager.saveEmbeddedArtwork(nativeMeta?.artworkBytes)
                if (!savedPath.isNullOrBlank()) {
                    return@withContext EmbeddedArtworkExtractionResult.Found(savedPath)
                }
            }
        } catch (_: Exception) {
            // Fall through to MediaMetadataRetriever fallback
        }

        // 2. Secondary fallback: MediaMetadataRetriever embeddedPicture
        val mmr = MediaMetadataRetriever()
        try {
            mmr.setDataSource(context, uri)
            sourceWasReadable = true
            val savedPath = artworkCacheManager.saveEmbeddedArtwork(mmr.embeddedPicture)
            if (!savedPath.isNullOrBlank()) {
                return@withContext EmbeddedArtworkExtractionResult.Found(savedPath)
            }
        } catch (_: Exception) {
            // Source unreadable or unsupported
        } finally {
            try {
                mmr.release()
            } catch (_: Exception) {
            }
        }

        if (sourceWasReadable) {
            EmbeddedArtworkExtractionResult.NoEmbeddedArtwork
        } else {
            EmbeddedArtworkExtractionResult.SourceUnavailable
        }
    }

    private fun extractWithAndroidFallback(
        uri: Uri,
        displayName: String,
        fallbackTitle: String
    ): ExtractedMetadata {
        val mmr = MediaMetadataRetriever()
        var title = fallbackTitle
        var artist = ""
        var album = ""
        var albumArtist = ""
        var genre = ""
        var year = 0
        var trackNumber = 0
        var discNumber = ""
        var composer = ""
        var durationMs = 0L
        var bitrateKbps = 0
        var sampleRateHz = 0
        var audioCodec = if (AudioFormatSupport.isMidiFileName(displayName)) "MIDI (TinySoundFont)" else ""
        var artPath: String? = null

        try {
            mmr.setDataSource(context, uri)
            title = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)
                ?.takeIf { it.isNotBlank() } ?: fallbackTitle
            artist = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST).orEmpty()
            album = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM).orEmpty()
            albumArtist = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST).orEmpty()
            genre = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_GENRE).orEmpty()
            year = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_YEAR)
                ?.take(4)?.toIntOrNull() ?: 0
            trackNumber = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_CD_TRACK_NUMBER)
                ?.substringBefore('/')?.trim()?.toIntOrNull() ?: 0
            discNumber = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DISC_NUMBER).orEmpty()
            composer = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_COMPOSER).orEmpty()
            durationMs = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull() ?: 0L
            val bitrateBps = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)
                ?.toIntOrNull() ?: 0
            bitrateKbps = if (bitrateBps > 0) bitrateBps / 1000 else 0

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                sampleRateHz = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_SAMPLERATE)
                    ?.toIntOrNull() ?: 0
            }

            artPath = artworkCacheManager.saveEmbeddedArtwork(mmr.embeddedPicture)
        } catch (_: Exception) {
            // Keep safe defaults
        } finally {
            try {
                mmr.release()
            } catch (_: Exception) {
            }
        }

        if (sampleRateHz == 0 || audioCodec.isBlank()) {
            val extractor = MediaExtractor()
            try {
                extractor.setDataSource(context, uri, null)
                for (i in 0 until extractor.trackCount) {
                    val format = extractor.getTrackFormat(i)
                    val mime = format.getString(MediaFormat.KEY_MIME).orEmpty()
                    if (mime.startsWith("audio/")) {
                        if (sampleRateHz == 0 && format.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                            sampleRateHz = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        }
                        if (audioCodec.isBlank()) {
                            audioCodec = mime.removePrefix("audio/").uppercase()
                        }
                        break
                    }
                }
            } catch (_: Exception) {
            } finally {
                extractor.release()
            }
        }

        return ExtractedMetadata(
            title = title,
            artist = artist,
            album = album,
            albumArtist = albumArtist,
            genre = genre,
            year = year,
            trackNumber = trackNumber,
            discNumber = discNumber,
            composer = composer,
            durationMs = durationMs,
            bitrateKbps = bitrateKbps,
            sampleRateHz = sampleRateHz,
            audioCodec = audioCodec.ifBlank { "Unknown" },
            artworkPath = artPath
        )
    }
}
