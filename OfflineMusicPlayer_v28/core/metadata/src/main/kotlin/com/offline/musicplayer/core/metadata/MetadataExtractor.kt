package com.offline.musicplayer.core.metadata

import android.content.Context
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.util.Size
import com.offline.musicplayer.core.model.AudioFormatSupport
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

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

/**
 * Distinguishes whether artwork extraction found artwork, confirmed the source audio file
 * has no artwork, or could not access the audio file (e.g., revoked permission / unmounted storage).
 */
sealed interface ArtworkExtractionOutcome {
    data class Found(val artworkPath: String) : ArtworkExtractionOutcome
    data object NotPresent : ArtworkExtractionOutcome
    data object Inaccessible : ArtworkExtractionOutcome
}

@Singleton
class MetadataExtractor @Inject constructor(
    @ApplicationContext private val context: Context,
    private val tagLibReader: TagLibMetadataReader,
    private val artworkCacheManager: ArtworkCacheManager
) {
    suspend fun extract(uri: Uri, displayName: String): ExtractedMetadata = withContext(Dispatchers.IO) {
        val fallbackTitle = AudioFormatSupport.fallbackTitleFromFileName(displayName)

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
                ?: extractFallbackArtwork(uri)
            return@withContext ExtractedMetadata(
                title = nativeMeta.title.trim().ifBlank { fallbackTitle },
                artist = nativeMeta.artist.trim(),
                album = nativeMeta.album.trim(),
                albumArtist = nativeMeta.albumArtist.trim(),
                genre = nativeMeta.genre.trim(),
                year = nativeMeta.year,
                trackNumber = nativeMeta.trackNumber,
                discNumber = nativeMeta.discNumber.trim(),
                composer = nativeMeta.composer.trim(),
                durationMs = nativeMeta.durationMs,
                bitrateKbps = nativeMeta.bitrateKbps,
                sampleRateHz = nativeMeta.sampleRateHz,
                audioCodec = nativeMeta.audioCodec.trim().ifBlank {
                    if (AudioFormatSupport.isMidiFileName(displayName)) "MIDI (TinySoundFont)" else "Unknown"
                },
                artworkPath = artPath
            )
        }

        extractWithAndroidFallback(uri, displayName, fallbackTitle)
    }

    suspend fun extractArtworkOnly(uri: Uri, displayName: String): String? {
        return when (val outcome = extractArtworkDetailed(uri, displayName)) {
            is ArtworkExtractionOutcome.Found -> outcome.artworkPath
            else -> null
        }
    }

    suspend fun extractArtworkDetailed(uri: Uri, displayName: String): ArtworkExtractionOutcome =
        withContext(Dispatchers.IO) {
            val fallbackTitle = AudioFormatSupport.fallbackTitleFromFileName(displayName)
            var sourceReadable = false

            val nativeArt = try {
                context.contentResolver.openFileDescriptor(uri, "r")?.use { pfd ->
                    sourceReadable = true
                    tagLibReader.readFromFd(pfd.fd, displayName, fallbackTitle)?.artworkBytes
                }
            } catch (_: SecurityException) {
                return@withContext ArtworkExtractionOutcome.Inaccessible
            } catch (_: IOException) {
                return@withContext ArtworkExtractionOutcome.Inaccessible
            } catch (_: Exception) {
                null
            }

            artworkCacheManager.saveEmbeddedArtwork(nativeArt)?.let { path ->
                return@withContext ArtworkExtractionOutcome.Found(path)
            }

            val fallbackResult = extractFallbackArtworkDetailed(uri)
            when (fallbackResult) {
                is ArtworkExtractionOutcome.Found -> fallbackResult
                ArtworkExtractionOutcome.NotPresent -> ArtworkExtractionOutcome.NotPresent
                ArtworkExtractionOutcome.Inaccessible -> {
                    if (sourceReadable) ArtworkExtractionOutcome.NotPresent
                    else ArtworkExtractionOutcome.Inaccessible
                }
            }
        }

    private fun extractFallbackArtwork(uri: Uri): String? {
        return when (val outcome = extractFallbackArtworkDetailed(uri)) {
            is ArtworkExtractionOutcome.Found -> outcome.artworkPath
            else -> null
        }
    }

    private fun extractFallbackArtworkDetailed(uri: Uri): ArtworkExtractionOutcome {
        var mmrReadable = false
        val mmr = MediaMetadataRetriever()
        val mmrBytes = try {
            mmr.setDataSource(context, uri)
            mmrReadable = true
            mmr.embeddedPicture
        } catch (_: SecurityException) {
            return ArtworkExtractionOutcome.Inaccessible
        } catch (_: Exception) {
            null
        } finally {
            runCatching { mmr.release() }
        }
        artworkCacheManager.saveEmbeddedArtwork(mmrBytes)?.let { path ->
            return ArtworkExtractionOutcome.Found(path)
        }

        if (uri.scheme == "content") {
            val bitmap = try {
                context.contentResolver.loadThumbnail(uri, Size(512, 512), null)
            } catch (_: Exception) {
                null
            }
            if (bitmap != null) {
                val saved = try {
                    artworkCacheManager.saveBitmapArtwork(uri.toString(), bitmap)
                } finally {
                    if (!bitmap.isRecycled) bitmap.recycle()
                }
                if (saved != null) {
                    return ArtworkExtractionOutcome.Found(saved)
                }
            }
        }
        return if (mmrReadable) ArtworkExtractionOutcome.NotPresent else ArtworkExtractionOutcome.Inaccessible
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
                ?.trim()?.takeIf { it.isNotBlank() } ?: fallbackTitle
            artist = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST).orEmpty().trim()
            album = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM).orEmpty().trim()
            albumArtist = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST).orEmpty().trim()
            genre = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_GENRE).orEmpty().trim()
            year = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_YEAR)
                ?.trim()?.take(4)?.toIntOrNull() ?: 0
            trackNumber = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_CD_TRACK_NUMBER)
                ?.substringBefore('/')?.trim()?.toIntOrNull() ?: 0
            discNumber = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DISC_NUMBER).orEmpty().trim()
            composer = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_COMPOSER).orEmpty().trim()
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
        } finally {
            runCatching { mmr.release() }
        }

        if (artPath == null && uri.scheme == "content") {
            val bitmap = try {
                context.contentResolver.loadThumbnail(uri, Size(512, 512), null)
            } catch (_: Exception) {
                null
            }
            if (bitmap != null) {
                artPath = try {
                    artworkCacheManager.saveBitmapArtwork(uri.toString(), bitmap)
                } finally {
                    if (!bitmap.isRecycled) bitmap.recycle()
                }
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
