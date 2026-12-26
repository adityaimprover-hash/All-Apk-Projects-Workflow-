package com.offline.musicplayer.core.audio.decoder

import java.io.Closeable
import java.io.IOException

data class DecodedAudioSpec(
    val sampleRate: Int,
    val channels: Int,
    val isFloatOutput: Boolean,
    val durationUs: Long,
    val codecName: String
) {
    val bytesPerSample: Int get() = if (isFloatOutput) 4 else 2
    val bytesPerSecond: Long get() = sampleRate.toLong() * channels.toLong() * bytesPerSample.toLong()
}

data class NativeFormatCapability(
    val formatId: String,
    val demuxerName: String,
    val demuxerAvailable: Boolean,
    val codecName: String,
    val decoderAvailable: Boolean
) {
    val isReady: Boolean get() = demuxerAvailable && decoderAvailable
}

open class UnsupportedAudioCodecException(
    message: String
) : IOException(message)

/**
 * Thrown whenever the independent native FFmpeg or TinySoundFont engine is not loaded/compiled.
 * System Android decoder fallback is intentionally disabled so unavailability is never masked.
 */
class NativeDecoderUnavailableException(
    message: String
) : UnsupportedAudioCodecException(message)

class NativeFfmpegDecoder private constructor(
    private var handle: Long,
    val spec: DecodedAudioSpec
) : Closeable {

    fun seekToUs(positionUs: Long): Boolean {
        val h = handle
        if (h == 0L) return false
        return nativeSeekUs(h, positionUs.coerceAtLeast(0L))
    }

    fun readPcm(buffer: ByteArray, offset: Int, length: Int): Int {
        val h = handle
        if (h == 0L) return -1
        return nativeReadPcm(h, buffer, offset, length)
    }

    override fun close() {
        val h = handle
        if (h != 0L) {
            handle = 0L
            nativeClose(h)
        }
    }

    companion object {
        private val loadResult: Pair<Boolean, String?> = try {
            System.loadLibrary("music_audio_engine")
            true to null
        } catch (e: UnsatisfiedLinkError) {
            false to (e.message ?: "UnsatisfiedLinkError loading libmusic_audio_engine.so")
        } catch (e: SecurityException) {
            false to (e.message ?: "SecurityException loading libmusic_audio_engine.so")
        }

        fun isLibraryLoaded(): Boolean = loadResult.first

        fun getLibraryLoadError(): String? = loadResult.second

        fun isAvailable(): Boolean = loadResult.first && nativeIsAvailable()

        fun getFfmpegVersion(): String {
            if (!loadResult.first) return "NATIVE_LIBRARY_NOT_LOADED"
            return try {
                nativeGetFfmpegVersion()
            } catch (_: UnsatisfiedLinkError) {
                "UNAVAILABLE"
            }
        }

        fun probeFormatCapabilities(): List<NativeFormatCapability> {
            if (!isAvailable()) return emptyList()
            return nativeProbeCapabilities().mapNotNull { row ->
                val parts = row.split("|")
                if (parts.size < 5) return@mapNotNull null
                NativeFormatCapability(
                    formatId = parts[0],
                    demuxerName = parts[1],
                    demuxerAvailable = parts[2] == "1",
                    codecName = parts[3],
                    decoderAvailable = parts[4] == "1"
                )
            }
        }

        @Throws(UnsupportedAudioCodecException::class)
        fun openFd(fd: Int): NativeFfmpegDecoder {
            if (!isAvailable()) {
                val reason = loadResult.second
                    ?: "FFmpeg 7.1 native libraries were not compiled into libmusic_audio_engine.so"
                throw NativeDecoderUnavailableException(
                    "Independent FFmpeg 7.1 native decoder is unavailable ($reason). " +
                        "Silent fallback to Android system decoder is disabled."
                )
            }
            val errHolder = arrayOfNulls<String>(1)
            val handle = nativeOpenFd(fd, errHolder)
            if (handle == 0L) {
                throw UnsupportedAudioCodecException(
                    errHolder[0] ?: "Unable to decode audio stream with FFmpeg"
                )
            }
            val spec = DecodedAudioSpec(
                sampleRate = nativeGetSampleRate(handle),
                channels = nativeGetChannels(handle),
                isFloatOutput = nativeIsFloatOutput(handle),
                durationUs = nativeGetDurationUs(handle),
                codecName = nativeGetCodecName(handle)
            )
            return NativeFfmpegDecoder(handle, spec)
        }

        @JvmStatic private external fun nativeIsAvailable(): Boolean
        @JvmStatic private external fun nativeGetFfmpegVersion(): String
        @JvmStatic private external fun nativeProbeCapabilities(): Array<String>
        @JvmStatic private external fun nativeOpenFd(fd: Int, errorHolder: Array<String?>): Long
        @JvmStatic private external fun nativeGetSampleRate(handle: Long): Int
        @JvmStatic private external fun nativeGetChannels(handle: Long): Int
        @JvmStatic private external fun nativeIsFloatOutput(handle: Long): Boolean
        @JvmStatic private external fun nativeGetDurationUs(handle: Long): Long
        @JvmStatic private external fun nativeGetCodecName(handle: Long): String
        @JvmStatic private external fun nativeSeekUs(handle: Long, positionUs: Long): Boolean
        @JvmStatic private external fun nativeReadPcm(handle: Long, buffer: ByteArray, offset: Int, length: Int): Int
        @JvmStatic private external fun nativeClose(handle: Long)
    }
}
