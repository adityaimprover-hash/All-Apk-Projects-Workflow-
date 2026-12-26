package com.offline.musicplayer.lyrics

import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import com.offline.musicplayer.core.audio.decoder.NativeFfmpegDecoder
import com.offline.musicplayer.core.model.Song
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.sqrt

/**
 * Read-only analysis of the already-decoded audio stream (no microphone, no signal modification).
 * Produces a vocal activity map plus a compact acoustic fingerprint used as a cache key.
 */
@Singleton
class AudioAnalysisProcessor @Inject constructor(
    @ApplicationContext private val context: Context
) {

    data class AudioAnalysis(
        val durationMs: Long,
        val vocalSegments: List<LongRange>,
        val fingerprint: String,
        val sampleRate: Int
    )

    private companion object {
        const val FRAME_MS = 50
        const val READ_BUFFER_BYTES = 64 * 1024
    }

    private fun openDescriptor(song: Song): ParcelFileDescriptor? {
        val uriString = song.contentUri
        if (uriString.isNotBlank()) {
            val uri = Uri.parse(uriString)
            when (uri.scheme) {
                "content" -> runCatching {
                    return context.contentResolver.openFileDescriptor(uri, "r")
                }
                "file" -> uri.path?.let { path ->
                    runCatching {
                        return ParcelFileDescriptor.open(File(path), ParcelFileDescriptor.MODE_READ_ONLY)
                    }
                }
            }
        }
        if (song.filePath.isNotBlank()) {
            runCatching {
                return ParcelFileDescriptor.open(File(song.filePath), ParcelFileDescriptor.MODE_READ_ONLY)
            }
        }
        return null
    }

    /** Streams the decoded PCM once, keeping only a tiny per-frame RMS envelope in memory. */
    suspend fun analyze(song: Song): AudioAnalysis? = withContext(Dispatchers.IO) {
        val pfd = openDescriptor(song) ?: return@withContext null
        var decoder: NativeFfmpegDecoder? = null
        try {
            val dec = NativeFfmpegDecoder.openFd(pfd.fd)
            decoder = dec
            val spec = dec.spec
            val frameSamples = ((spec.sampleRate * FRAME_MS) / 1000).coerceAtLeast(1)
            val bytesPerSample = if (spec.isFloatOutput) 4 else 2
            val frameBytes = frameSamples * spec.channels * bytesPerSample
            val buffer = ByteArray(maxOf(READ_BUFFER_BYTES, frameBytes))
            val rms = ArrayList<Float>()
            var carry = ByteArray(0)

            fun consume(bytes: ByteArray, length: Int) {
                val chunk = if (carry.isEmpty()) bytes.copyOf(length) else carry + bytes.copyOf(length)
                var offset = 0
                while (offset + frameBytes <= chunk.size) {
                    var sum = 0.0
                    var count = 0
                    var pos = offset
                    val frameEnd = offset + frameBytes
                    while (pos + bytesPerSample <= frameEnd) {
                        val value: Float = if (spec.isFloatOutput) {
                            val bits = (chunk[pos].toInt() and 0xFF) or
                                ((chunk[pos + 1].toInt() and 0xFF) shl 8) or
                                ((chunk[pos + 2].toInt() and 0xFF) shl 16) or
                                ((chunk[pos + 3].toInt() and 0xFF) shl 24)
                            Float.fromBits(bits)
                        } else {
                            val lo = chunk[pos].toInt() and 0xFF
                            val hi = chunk[pos + 1].toInt()
                            ((hi shl 8) or lo).toShort().toFloat() / 32768f
                        }
                        sum += (value * value).toDouble()
                        count++
                        pos += bytesPerSample
                    }
                    if (count > 0) rms.add(sqrt(sum / count).toFloat())
                    offset += frameBytes
                }
                carry = chunk.copyOfRange(offset, chunk.size)
            }

            while (true) {
                val read = dec.readPcm(buffer, 0, buffer.size)
                if (read <= 0) break
                consume(buffer, read)
            }
            if (rms.isEmpty()) return@withContext null

            val vocal = VocalActivityDetector.detectFromRms(rms.toFloatArray(), FRAME_MS)
            val durationMs = if (spec.durationUs > 0L) spec.durationUs / 1000L else rms.size.toLong() * FRAME_MS
            AudioAnalysis(
                durationMs = durationMs,
                vocalSegments = vocal,
                fingerprint = fingerprintOf(rms),
                sampleRate = spec.sampleRate
            )
        } catch (_: Throwable) {
            null
        } finally {
            runCatching { decoder?.close() }
            runCatching { pfd.close() }
        }
    }

    /**
     * Extracts a mono 16-bit PCM WAV slice for cloud transcription. The slice is taken from the
     * same independent decoder and never touches the playback signal path.
     */
    suspend fun extractChunkWav(song: Song, startMs: Long, endMs: Long): ByteArray? =
        withContext(Dispatchers.IO) {
            val pfd = openDescriptor(song) ?: return@withContext null
            var decoder: NativeFfmpegDecoder? = null
            try {
                val dec = NativeFfmpegDecoder.openFd(pfd.fd)
                decoder = dec
                val spec = dec.spec
                dec.seekToUs(startMs * 1000L)
                val targetSamples = (((endMs - startMs).coerceAtLeast(1L) * spec.sampleRate) / 1000L).toInt()
                val out = ArrayList<Short>(targetSamples)
                val buffer = ByteArray(64 * 1024)
                val bytesPerSample = if (spec.isFloatOutput) 4 else 2
                while (out.size < targetSamples) {
                    val read = dec.readPcm(buffer, 0, buffer.size)
                    if (read <= 0) break
                    var pos = 0
                    while (pos + bytesPerSample * spec.channels <= read) {
                        var mono = 0f
                        for (c in 0 until spec.channels) {
                            val at = pos + c * bytesPerSample
                            val v = if (spec.isFloatOutput) {
                                val bits = (buffer[at].toInt() and 0xFF) or
                                    ((buffer[at + 1].toInt() and 0xFF) shl 8) or
                                    ((buffer[at + 2].toInt() and 0xFF) shl 16) or
                                    ((buffer[at + 3].toInt() and 0xFF) shl 24)
                                Float.fromBits(bits)
                            } else {
                                val lo = buffer[at].toInt() and 0xFF
                                val hi = buffer[at + 1].toInt()
                                ((hi shl 8) or lo).toShort().toFloat() / 32768f
                            }
                            mono += v
                        }
                        mono /= spec.channels.toFloat()
                        out.add((mono.coerceIn(-1f, 1f) * 32767f).toInt().toShort())
                        pos += bytesPerSample * spec.channels
                        if (out.size >= targetSamples) break
                    }
                }
                if (out.isEmpty()) return@withContext null
                buildWav16Mono(out.toShortArray(), spec.sampleRate)
            } catch (_: Throwable) {
                null
            } finally {
                runCatching { decoder?.close() }
                runCatching { pfd.close() }
            }
        }

    private fun fingerprintOf(rms: List<Float>): String {
        val buckets = 64
        val digest = MessageDigest.getInstance("SHA-256")
        if (rms.isEmpty()) return ""
        for (b in 0 until buckets) {
            val start = b * rms.size / buckets
            val end = ((b + 1) * rms.size / buckets).coerceAtLeast(start + 1).coerceAtMost(rms.size)
            var sum = 0f
            for (i in start until end) sum += rms[i]
            val avg = sum / (end - start).coerceAtLeast(1)
            val quantized = (avg * 1000f).toInt()
            digest.update((quantized and 0xFF).toByte())
        }
        return digest.digest().take(16).joinToString("") { "%02x".format(it) }
    }

    private fun buildWav16Mono(samples: ShortArray, sampleRate: Int): ByteArray {
        val dataSize = samples.size * 2
        val out = ByteArray(44 + dataSize)
        fun putStr(offset: Int, text: String) {
            for (i in text.indices) out[offset + i] = text[i].code.toByte()
        }
        fun putIntLE(offset: Int, value: Int) {
            out[offset] = (value and 0xFF).toByte()
            out[offset + 1] = ((value shr 8) and 0xFF).toByte()
            out[offset + 2] = ((value shr 16) and 0xFF).toByte()
            out[offset + 3] = ((value shr 24) and 0xFF).toByte()
        }
        fun putShortLE(offset: Int, value: Int) {
            out[offset] = (value and 0xFF).toByte()
            out[offset + 1] = ((value shr 8) and 0xFF).toByte()
        }
        putStr(0, "RIFF")
        putIntLE(4, 36 + dataSize)
        putStr(8, "WAVE")
        putStr(12, "fmt ")
        putIntLE(16, 16)
        putShortLE(20, 1) // PCM
        putShortLE(22, 1) // mono
        putIntLE(24, sampleRate)
        putIntLE(28, sampleRate * 2)
        putShortLE(32, 2)
        putShortLE(34, 16)
        putStr(36, "data")
        putIntLE(40, dataSize)
        for (i in samples.indices) {
            val v = samples[i].toInt()
            out[44 + i * 2] = (v and 0xFF).toByte()
            out[44 + i * 2 + 1] = ((v shr 8) and 0xFF).toByte()
        }
        return out
    }
}
