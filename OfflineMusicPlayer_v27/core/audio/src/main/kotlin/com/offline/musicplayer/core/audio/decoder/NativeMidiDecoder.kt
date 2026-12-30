package com.offline.musicplayer.core.audio.decoder

import android.content.Context
import java.io.Closeable

data class SoundFontLoadStatus(
    val assetPath: String,
    val assetPresent: Boolean,
    val fileSizeBytes: Long,
    val headerValid: Boolean,
    val nativeLoaded: Boolean,
    val presetCount: Int,
    val errorDetail: String?
)

class NativeMidiDecoder private constructor(
    private var handle: Long,
    val spec: DecodedAudioSpec
) : Closeable {

    fun seekToUs(positionUs: Long) {
        val h = handle
        if (h != 0L) nativeSeekUs(h, positionUs.coerceAtLeast(0L))
    }

    fun readFloatPcm(buffer: ByteArray, offset: Int, length: Int): Int {
        val h = handle
        if (h == 0L) return -1
        return nativeReadFloatPcm(h, buffer, offset, length)
    }

    override fun close() {
        val h = handle
        if (h != 0L) {
            handle = 0L
            nativeClose(h)
        }
    }

    companion object {
        const val SOUNDFONT_ASSET = "soundfont/gm_compact.sf2"
        @Volatile
        private var cachedSf2: ByteArray? = null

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

        fun isSoundFontAssetAvailable(context: Context): Boolean {
            return inspectSoundFont(context).let { it.assetPresent && it.headerValid }
        }

        fun inspectSoundFont(context: Context): SoundFontLoadStatus {
            val rawBytes = try {
                context.assets.open(SOUNDFONT_ASSET).use { it.readBytes() }
            } catch (e: Exception) {
                return SoundFontLoadStatus(
                    assetPath = SOUNDFONT_ASSET,
                    assetPresent = false,
                    fileSizeBytes = 0L,
                    headerValid = false,
                    nativeLoaded = false,
                    presetCount = 0,
                    errorDetail = "Asset not found: ${e.message ?: SOUNDFONT_ASSET}"
                )
            }

            val headerValid = rawBytes.size >= 12 &&
                String(rawBytes, 0, 4, Charsets.US_ASCII) == "RIFF" &&
                String(rawBytes, 8, 4, Charsets.US_ASCII) == "sfbk"

            if (!headerValid) {
                return SoundFontLoadStatus(
                    assetPath = SOUNDFONT_ASSET,
                    assetPresent = true,
                    fileSizeBytes = rawBytes.size.toLong(),
                    headerValid = false,
                    nativeLoaded = false,
                    presetCount = 0,
                    errorDetail = "Invalid SF2 header (expected RIFF/sfbk)"
                )
            }

            if (!isAvailable()) {
                return SoundFontLoadStatus(
                    assetPath = SOUNDFONT_ASSET,
                    assetPresent = true,
                    fileSizeBytes = rawBytes.size.toLong(),
                    headerValid = true,
                    nativeLoaded = false,
                    presetCount = 0,
                    errorDetail = loadResult.second
                        ?: "TinySoundFont native library is not available to load SF2"
                )
            }

            val presets = try {
                nativeValidateSoundFont(rawBytes)
            } catch (e: Throwable) {
                return SoundFontLoadStatus(
                    assetPath = SOUNDFONT_ASSET,
                    assetPresent = true,
                    fileSizeBytes = rawBytes.size.toLong(),
                    headerValid = true,
                    nativeLoaded = false,
                    presetCount = 0,
                    errorDetail = "TinySoundFont load error: ${e.message}"
                )
            }

            return if (presets > 0) {
                cachedSf2 = rawBytes
                SoundFontLoadStatus(
                    assetPath = SOUNDFONT_ASSET,
                    assetPresent = true,
                    fileSizeBytes = rawBytes.size.toLong(),
                    headerValid = true,
                    nativeLoaded = true,
                    presetCount = presets,
                    errorDetail = null
                )
            } else {
                SoundFontLoadStatus(
                    assetPath = SOUNDFONT_ASSET,
                    assetPresent = true,
                    fileSizeBytes = rawBytes.size.toLong(),
                    headerValid = true,
                    nativeLoaded = false,
                    presetCount = 0,
                    errorDetail = "tsf_load_memory rejected SoundFont binary (0 presets loaded)"
                )
            }
        }

        fun isMidiHeader(header: ByteArray): Boolean {
            return header.size >= 4 &&
                header[0] == 'M'.code.toByte() &&
                header[1] == 'T'.code.toByte() &&
                header[2] == 'h'.code.toByte() &&
                header[3] == 'd'.code.toByte()
        }

        @Throws(UnsupportedAudioCodecException::class)
        fun open(context: Context, midiBytes: ByteArray): NativeMidiDecoder {
            if (!isAvailable()) {
                val reason = loadResult.second ?: "TinySoundFont not linked"
                throw NativeDecoderUnavailableException(
                    "TinySoundFont native MIDI synthesizer is unavailable ($reason). System fallback is disabled."
                )
            }
            val sf2 = cachedSf2 ?: synchronized(this) {
                cachedSf2 ?: run {
                    try {
                        context.assets.open(SOUNDFONT_ASSET).use { it.readBytes() }
                    } catch (_: Exception) {
                        throw NativeDecoderUnavailableException(
                            "GM SoundFont asset ($SOUNDFONT_ASSET) is missing."
                        )
                    }
                }.also { cachedSf2 = it }
            }

            val handle = nativeOpen(midiBytes, sf2)
            if (handle == 0L) {
                throw UnsupportedAudioCodecException("Invalid or unsupported MIDI file")
            }
            val durationUs = nativeGetDurationUs(handle)
            val spec = DecodedAudioSpec(
                sampleRate = 44100,
                channels = 2,
                isFloatOutput = true,
                durationUs = durationUs,
                codecName = "MIDI (TinySoundFont GM)"
            )
            return NativeMidiDecoder(handle, spec)
        }

        @JvmStatic private external fun nativeIsAvailable(): Boolean
        @JvmStatic private external fun nativeValidateSoundFont(sf2Bytes: ByteArray): Int
        @JvmStatic private external fun nativeOpen(midiBytes: ByteArray, sf2Bytes: ByteArray): Long
        @JvmStatic private external fun nativeGetDurationUs(handle: Long): Long
        @JvmStatic private external fun nativeSeekUs(handle: Long, positionUs: Long)
        @JvmStatic private external fun nativeReadFloatPcm(handle: Long, buffer: ByteArray, offset: Int, length: Int): Int
        @JvmStatic private external fun nativeClose(handle: Long)
    }
}
