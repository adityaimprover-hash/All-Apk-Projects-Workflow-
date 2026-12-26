package com.offline.musicplayer.core.audio.engine

import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import com.offline.musicplayer.core.audio.decoder.DecodedAudioSpec
import com.offline.musicplayer.core.audio.decoder.NativeDecoderUnavailableException
import com.offline.musicplayer.core.audio.decoder.NativeFfmpegDecoder
import com.offline.musicplayer.core.audio.decoder.NativeMidiDecoder
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.min

/**
 * Strictly independent audio decoding pipeline backed by FFmpeg 7.1 (libavformat + libavcodec +
 * libswresample) and TinySoundFont (MIDI + bundled GM SF2).
 *
 * Silent fallback to Android's system MediaCodec/MediaExtractor is intentionally NOT performed.
 * If native FFmpeg or TinySoundFont libraries are unavailable, NativeDecoderUnavailableException
 * is raised explicitly so engine unavailability is reported transparently.
 */
@OptIn(UnstableApi::class)
class IndependentAudioDataSource(
    private val context: Context
) : BaseDataSource(/* isNetwork = */ false) {

    private var currentUri: Uri? = null
    private var openPfd: ParcelFileDescriptor? = null
    private var tempAssetFile: File? = null
    private var ffmpegDecoder: NativeFfmpegDecoder? = null
    private var midiDecoder: NativeMidiDecoder? = null

    private var wavHeader: ByteArray = ByteArray(0)
    private var virtualPos: Long = 0L
    private var virtualTotalLength: Long = C.LENGTH_UNSET.toLong()
    private var activeSpec: DecodedAudioSpec? = null
    private var isTransferActive: Boolean = false

    override fun open(dataSpec: DataSpec): Long {
        transferInitializing(dataSpec)
        currentUri = dataSpec.uri

        val uri = dataSpec.uri
        val probeBytes = readHeaderMagic(uri)

        // 1. Real binary MIDI header ("MThd") -> TinySoundFont synthesizer
        if (probeBytes != null && NativeMidiDecoder.isMidiHeader(probeBytes)) {
            if (!NativeMidiDecoder.isAvailable()) {
                throw NativeDecoderUnavailableException(
                    "TinySoundFont native MIDI synthesizer is unavailable. System fallback is disabled."
                )
            }
            val allMidiBytes = readAllBytes(uri)
                ?: throw IOException("Unable to read MIDI file: $uri")
            val decoder = NativeMidiDecoder.open(context, allMidiBytes)
            midiDecoder = decoder
            configureWavStream(decoder.spec, dataSpec.position) { targetUs ->
                decoder.seekToUs(targetUs)
            }
            isTransferActive = true
            transferStarted(dataSpec)
            return remainingBytes()
        }

        // 2. Strictly Independent FFmpeg 7.1 Engine — never silently fall back to Android system decoder
        if (!NativeFfmpegDecoder.isAvailable()) {
            throw NativeDecoderUnavailableException(
                "Independent FFmpeg 7.1 native decoder is not available in this build. " +
                    "Silent fallback to Android system decoder is disabled."
            )
        }

        val pfd = openFileDescriptorForUri(uri)
            ?: throw IOException("Unable to open file descriptor for audio URI: $uri")
        openPfd = pfd
        try {
            val decoder = NativeFfmpegDecoder.openFd(pfd.fd)
            ffmpegDecoder = decoder
            configureWavStream(decoder.spec, dataSpec.position) { targetUs ->
                decoder.seekToUs(targetUs)
            }
            isTransferActive = true
            transferStarted(dataSpec)
            return remainingBytes()
        } catch (t: Throwable) {
            runCatching { ffmpegDecoder?.close() }
            ffmpegDecoder = null
            runCatching { openPfd?.close() }
            openPfd = null
            runCatching { tempAssetFile?.delete() }
            tempAssetFile = null
            throw t
        }
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0

        var written = 0
        if (virtualPos < WAV_HEADER_SIZE) {
            val headerAvail = (WAV_HEADER_SIZE - virtualPos).toInt()
            val toCopy = min(headerAvail, length)
            System.arraycopy(wavHeader, virtualPos.toInt(), buffer, offset, toCopy)
            virtualPos += toCopy
            written += toCopy
        }

        if (written < length) {
            val remain = length - written
            val ff = ffmpegDecoder
            val md = midiDecoder
            val pcmRead = when {
                ff != null -> ff.readPcm(buffer, offset + written, remain)
                md != null -> md.readFloatPcm(buffer, offset + written, remain)
                else -> C.RESULT_END_OF_INPUT
            }
            if (pcmRead > 0) {
                virtualPos += pcmRead
                written += pcmRead
            } else if (written == 0) {
                return C.RESULT_END_OF_INPUT
            }
        }

        if (written > 0) {
            bytesTransferred(written)
        }
        return written
    }

    override fun getUri(): Uri? = currentUri

    override fun close() {
        try {
            ffmpegDecoder?.close()
            midiDecoder?.close()
            openPfd?.close()
            tempAssetFile?.delete()
        } finally {
            ffmpegDecoder = null
            midiDecoder = null
            openPfd = null
            tempAssetFile = null
            activeSpec = null
            currentUri = null
            if (isTransferActive) {
                isTransferActive = false
                transferEnded()
            }
        }
    }

    private fun configureWavStream(
        spec: DecodedAudioSpec,
        requestedPosition: Long,
        onSeekUs: (Long) -> Unit
    ) {
        activeSpec = spec
        val bytesPerSec = spec.bytesPerSecond.coerceAtLeast(1L)
        val estimatedPcmBytes = if (spec.durationUs > 0L) {
            val frameAlign = (spec.channels.coerceAtLeast(1) * spec.bytesPerSample.coerceAtLeast(1)).toLong()
            val raw = (spec.durationUs * bytesPerSec) / 1_000_000L
            val aligned = (raw / frameAlign) * frameAlign
            aligned.coerceAtMost(0x7FFF_FF00L)
        } else {
            0x7FFF_FF00L
        }

        wavHeader = buildWavHeader(
            sampleRate = spec.sampleRate,
            channels = spec.channels,
            isFloat = spec.isFloatOutput,
            pcmDataBytes = estimatedPcmBytes
        )

        virtualTotalLength = if (spec.durationUs > 0L) {
            WAV_HEADER_SIZE + estimatedPcmBytes
        } else {
            C.LENGTH_UNSET.toLong()
        }

        virtualPos = requestedPosition.coerceAtLeast(0L)
        if (virtualPos > WAV_HEADER_SIZE) {
            val pcmOffsetBytes = virtualPos - WAV_HEADER_SIZE
            val seekUs = (pcmOffsetBytes * 1_000_000L) / bytesPerSec
            onSeekUs(seekUs)
        }
    }

    private fun remainingBytes(): Long {
        if (virtualTotalLength == C.LENGTH_UNSET.toLong()) return C.LENGTH_UNSET.toLong()
        return (virtualTotalLength - virtualPos).coerceAtLeast(0L)
    }

    private fun openFileDescriptorForUri(uri: Uri): ParcelFileDescriptor? {
        return when (uri.scheme) {
            "content" -> context.contentResolver.openFileDescriptor(uri, "r")
            "file" -> {
                val path = uri.path ?: return null
                ParcelFileDescriptor.open(File(path), ParcelFileDescriptor.MODE_READ_ONLY)
            }
            "asset" -> {
                val assetPath = uri.path?.removePrefix("/") ?: return null
                val temp = File.createTempFile("asset_audio_", ".bin", context.cacheDir)
                context.assets.open(assetPath).use { input ->
                    temp.outputStream().use { output -> input.copyTo(output) }
                }
                tempAssetFile = temp
                ParcelFileDescriptor.open(temp, ParcelFileDescriptor.MODE_READ_ONLY)
            }
            else -> null
        }
    }

    private fun readHeaderMagic(uri: Uri): ByteArray? {
        return try {
            val stream = when (uri.scheme) {
                "content" -> context.contentResolver.openInputStream(uri)
                "file" -> uri.path?.let { File(it).inputStream() }
                "asset" -> uri.path?.removePrefix("/")?.let { context.assets.open(it) }
                else -> null
            }
            stream?.use { s ->
                val buf = ByteArray(16)
                val n = s.read(buf)
                if (n > 0) buf.copyOf(n) else null
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun readAllBytes(uri: Uri): ByteArray? {
        return try {
            val stream = when (uri.scheme) {
                "content" -> context.contentResolver.openInputStream(uri)
                "file" -> uri.path?.let { File(it).inputStream() }
                "asset" -> uri.path?.removePrefix("/")?.let { context.assets.open(it) }
                else -> null
            }
            stream?.use { it.readBytes() }
        } catch (_: Exception) {
            null
        }
    }

    class Factory(
        private val context: Context
    ) : DataSource.Factory {
        override fun createDataSource(): DataSource {
            return IndependentAudioDataSource(context.applicationContext)
        }
    }

    companion object {
        private const val WAV_HEADER_SIZE = 44L

        fun buildWavHeader(
            sampleRate: Int,
            channels: Int,
            isFloat: Boolean,
            pcmDataBytes: Long
        ): ByteArray {
            val bitsPerSample = if (isFloat) 32 else 16
            val audioFormat: Short = if (isFloat) 3 else 1 // 3 = IEEE Float, 1 = PCM
            val byteRate = sampleRate * channels * (bitsPerSample / 8)
            val blockAlign: Short = (channels * (bitsPerSample / 8)).toShort()
            val dataSize = pcmDataBytes.coerceIn(0L, 0x7FFF_FF00L).toInt()
            val riffSize = 36 + dataSize

            return ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
                put("RIFF".toByteArray(Charsets.US_ASCII))
                putInt(riffSize)
                put("WAVE".toByteArray(Charsets.US_ASCII))
                put("fmt ".toByteArray(Charsets.US_ASCII))
                putInt(16)
                putShort(audioFormat)
                putShort(channels.toShort())
                putInt(sampleRate)
                putInt(byteRate)
                putShort(blockAlign)
                putShort(bitsPerSample.toShort())
                put("data".toByteArray(Charsets.US_ASCII))
                putInt(dataSize)
            }.array()
        }
    }
}
