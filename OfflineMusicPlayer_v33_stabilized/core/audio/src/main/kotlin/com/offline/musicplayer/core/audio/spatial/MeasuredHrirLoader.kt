package com.offline.musicplayer.core.audio.spatial

import android.content.Context
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

data class LoadedHrirDataset(
    val leftTaps: FloatArray,
    val rightTaps: FloatArray,
    val sampleRateHz: Int,
    val sourceAsset: String,
    val licenseSummary: String
)

data class HrirLoadAttempt(
    val status: HrirDatasetStatus,
    val detail: String,
    val dataset: LoadedHrirDataset? = null
)

/**
 * Loads genuine, properly licensed measured stereo HRIR WAV impulse responses from `assets/hrir/`
 * (for example, diffuse-field-equalized stereo HRIR WAV extracts from the University of York
 * SADIE II database under Apache-2.0 or MIT Media Lab KEMAR with attribution).
 *
 * Strict policy:
 *  1. Never fabricates synthetic impulse taps or labels parametric HRTF as measured HRIR.
 *  2. Requires an accompanying non-empty `assets/hrir/LICENSE.txt` attribution file before
 *     activating measured HRIR convolution.
 *  3. Validates uncompressed stereo WAV (PCM16, PCM24, or IEEE Float32), sample-rate match,
 *     and tap count in [16..256] for real-time FIR convolution.
 */
object MeasuredHrirLoader {

    private const val HRIR_ASSET_DIR = "hrir"
    private const val LICENSE_FILE = "$HRIR_ASSET_DIR/LICENSE.txt"
    const val MAX_HRIR_TAPS = 256

    @Volatile
    private var cachedHrirAssetFiles: Set<String>? = null

    fun loadLicensedAssetForSampleRate(context: Context, targetSampleRateHz: Int): HrirLoadAttempt {
        val candidateNames = when (targetSampleRateHz) {
            44100 -> listOf("hrir_measured_44k.wav", "hrir_measured_44100.wav")
            48000 -> listOf("hrir_measured_48k.wav", "hrir_measured_48000.wav")
            96000 -> listOf("hrir_measured_96k.wav", "hrir_measured_96000.wav")
            else -> listOf("hrir_measured_${targetSampleRateHz}.wav")
        }

        val assetFiles = cachedHrirAssetFiles ?: synchronized(this) {
            cachedHrirAssetFiles ?: runCatching { context.assets.list(HRIR_ASSET_DIR)?.toSet().orEmpty() }
                .getOrDefault(emptySet())
                .also { cachedHrirAssetFiles = it }
        }

        val matchedFile = candidateNames.firstOrNull { it in assetFiles }
            ?: return HrirLoadAttempt(
                status = HrirDatasetStatus.NOT_BUNDLED,
                detail = "No licensed measured HRIR/SOFA dataset bundled for ${targetSampleRateHz} Hz (using Approximate Parametric HRTF)"
            )

        // Enforce explicit dataset license attribution file alongside any bundled HRIR binary
        val licenseText = runCatching {
            context.assets.open(LICENSE_FILE).bufferedReader().use { it.readText().trim() }
        }.getOrNull()

        if (licenseText.isNullOrBlank() || licenseText.length < 20) {
            return HrirLoadAttempt(
                status = HrirDatasetStatus.INVALID_OR_UNLICENSED,
                detail = "Rejected $HRIR_ASSET_DIR/$matchedFile: missing valid $LICENSE_FILE attribution"
            )
        }

        val wavBytes = runCatching {
            context.assets.open("$HRIR_ASSET_DIR/$matchedFile").use { it.readBytes() }
        }.getOrNull() ?: return HrirLoadAttempt(
            status = HrirDatasetStatus.INVALID_OR_UNLICENSED,
            detail = "Could not read $HRIR_ASSET_DIR/$matchedFile"
        )

        return parseStereoHrirWav(
            wavBytes = wavBytes,
            expectedSampleRateHz = targetSampleRateHz,
            sourceAsset = "$HRIR_ASSET_DIR/$matchedFile",
            licenseSummary = licenseText.lineSequence().firstOrNull().orEmpty().take(96)
        )
    }

    /**
     * Pure-Kotlin stereo WAV HRIR parser (unit-testable on JVM without Android assets).
     */
    fun parseStereoHrirWav(
        wavBytes: ByteArray,
        expectedSampleRateHz: Int,
        sourceAsset: String,
        licenseSummary: String
    ): HrirLoadAttempt {
        if (wavBytes.size < 44) {
            return HrirLoadAttempt(
                status = HrirDatasetStatus.INVALID_OR_UNLICENSED,
                detail = "Invalid HRIR WAV ($sourceAsset): file too small"
            )
        }
        val buf = ByteBuffer.wrap(wavBytes).order(ByteOrder.LITTLE_ENDIAN)
        val riff = String(wavBytes, 0, 4, Charsets.US_ASCII)
        val wave = String(wavBytes, 8, 4, Charsets.US_ASCII)
        if (riff != "RIFF" || wave != "WAVE") {
            return HrirLoadAttempt(
                status = HrirDatasetStatus.INVALID_OR_UNLICENSED,
                detail = "Invalid HRIR WAV ($sourceAsset): missing RIFF/WAVE header"
            )
        }

        var audioFormat = -1
        var channels = 0
        var sampleRate = 0
        var bitsPerSample = 0
        var dataOffset = -1
        var dataSize = 0

        var pos = 12
        while (pos + 8 <= wavBytes.size) {
            val chunkId = String(wavBytes, pos, 4, Charsets.US_ASCII)
            val chunkSize = buf.getInt(pos + 4)
            val chunkDataStart = pos + 8
            if (chunkSize < 0 || chunkDataStart + chunkSize > wavBytes.size) break

            when (chunkId) {
                "fmt " -> if (chunkSize >= 16) {
                    audioFormat = buf.getShort(chunkDataStart).toInt() and 0xFFFF
                    channels = buf.getShort(chunkDataStart + 2).toInt() and 0xFFFF
                    sampleRate = buf.getInt(chunkDataStart + 4)
                    bitsPerSample = buf.getShort(chunkDataStart + 14).toInt() and 0xFFFF
                }
                "data" -> {
                    dataOffset = chunkDataStart
                    dataSize = chunkSize
                }
            }
            pos = chunkDataStart + chunkSize + (chunkSize and 1)
        }

        if (channels != 2 || dataOffset < 0 || dataSize <= 0) {
            return HrirLoadAttempt(
                status = HrirDatasetStatus.INVALID_OR_UNLICENSED,
                detail = "Invalid HRIR WAV ($sourceAsset): expected stereo PCM/Float data chunk"
            )
        }
        if (sampleRate != expectedSampleRateHz) {
            return HrirLoadAttempt(
                status = HrirDatasetStatus.INVALID_OR_UNLICENSED,
                detail = "HRIR sample rate mismatch ($sourceAsset is $sampleRate Hz, track is $expectedSampleRateHz Hz)"
            )
        }
        val bytesPerSample = bitsPerSample / 8
        val validFormat = (audioFormat == 1 && (bitsPerSample == 16 || bitsPerSample == 24)) ||
            (audioFormat == 3 && bitsPerSample == 32)
        if (!validFormat) {
            return HrirLoadAttempt(
                status = HrirDatasetStatus.INVALID_OR_UNLICENSED,
                detail = "Unsupported HRIR WAV encoding (format=$audioFormat, bits=$bitsPerSample)"
            )
        }

        val frameBytes = channels * bytesPerSample
        val rawFrames = dataSize / frameBytes
        if (rawFrames < 16) {
            return HrirLoadAttempt(
                status = HrirDatasetStatus.INVALID_OR_UNLICENSED,
                detail = "HRIR WAV too short ($rawFrames taps < 16 minimum)"
            )
        }

        val tapCount = min(rawFrames, MAX_HRIR_TAPS)
        val left = FloatArray(tapCount)
        val right = FloatArray(tapCount)
        var energyL = 0.0
        var energyR = 0.0

        for (i in 0 until tapCount) {
            val fOff = dataOffset + i * frameBytes
            val l = readSample(wavBytes, buf, fOff, audioFormat, bitsPerSample)
            val r = readSample(wavBytes, buf, fOff + bytesPerSample, audioFormat, bitsPerSample)
            if (!l.isFinite() || !r.isFinite()) {
                return HrirLoadAttempt(
                    status = HrirDatasetStatus.INVALID_OR_UNLICENSED,
                    detail = "HRIR WAV contains non-finite samples"
                )
            }
            left[i] = l
            right[i] = r
            energyL += l * l
            energyR += r * r
        }

        val maxEnergy = max(energyL, energyR)
        if (maxEnergy < 1e-8) {
            return HrirLoadAttempt(
                status = HrirDatasetStatus.INVALID_OR_UNLICENSED,
                detail = "HRIR WAV is silent (zero impulse energy)"
            )
        }
        // Normalize to unit L2 energy so convolution never boosts or clips output loudness
        val norm = (1.0 / sqrt(maxEnergy)).toFloat()
        for (i in 0 until tapCount) {
            left[i] *= norm
            right[i] *= norm
        }

        return HrirLoadAttempt(
            status = HrirDatasetStatus.LOADED,
            detail = "Loaded $tapCount-tap measured HRIR ($sampleRate Hz) • $licenseSummary",
            dataset = LoadedHrirDataset(
                leftTaps = left,
                rightTaps = right,
                sampleRateHz = sampleRate,
                sourceAsset = sourceAsset,
                licenseSummary = licenseSummary
            )
        )
    }

    private fun readSample(
        raw: ByteArray,
        buf: ByteBuffer,
        offset: Int,
        audioFormat: Int,
        bitsPerSample: Int
    ): Float = when {
        audioFormat == 3 && bitsPerSample == 32 -> buf.getFloat(offset)
        audioFormat == 1 && bitsPerSample == 16 -> buf.getShort(offset).toFloat() / 32768f
        audioFormat == 1 && bitsPerSample == 24 -> {
            val b0 = raw[offset].toInt() and 0xFF
            val b1 = raw[offset + 1].toInt() and 0xFF
            val b2 = raw[offset + 2].toInt() // sign-extended MSB
            val v = (b2 shl 16) or (b1 shl 8) or b0
            v.toFloat() / 8388608f
        }
        else -> 0f
    }
}
