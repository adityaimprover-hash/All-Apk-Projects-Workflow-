package com.offline.musicplayer.core.audio.spatial

import android.content.Context
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

data class LoadedHrirDataset(
    val leftTaps: FloatArray,
    val rightTaps: FloatArray,
    val sampleRateHz: Int,
    val sourceAsset: String,
    val licenseSummary: String,
    val azimuthsDeg: FloatArray? = null,
    val directionCount: Int = 1,
    val tapsPerDirection: Int = leftTaps.size,
    val resampledFromHz: Int? = null
) {
    val isMultiDirection: Boolean
        get() = azimuthsDeg != null && directionCount > 1 &&
            leftTaps.size >= directionCount * tapsPerDirection &&
            rightTaps.size >= directionCount * tapsPerDirection
}

data class HrirLoadAttempt(
    val status: HrirDatasetStatus,
    val detail: String,
    val dataset: LoadedHrirDataset? = null
)

/**
 * Loads genuine, properly licensed measured HRIR WAV impulse responses from `assets/hrir/`:
 *  - Multi-direction HRIR sets via `assets/hrir/manifest.txt` (`<azimuthDeg> <wavFileName>` per line,
 *    with stereo WAV channels `[LeftEar, RightEar]`) for up to 12 horizontal-plane directions.
 *  - Legacy single-direction stereo WAV extracts (`hrir_measured_44k.wav`, `hrir_measured_48k.wav`, etc.).
 *  - High-quality windowed-sinc sample-rate conversion when a licensed dataset's native sample rate
 *    (e.g., 44.1 kHz MIT KEMAR or 48 kHz SADIE II) differs from the active track sample rate.
 *
 * Strict policy:
 *  1. Never fabricates synthetic impulse taps or labels parametric HRTF as measured HRIR.
 *  2. Requires an accompanying non-empty `assets/hrir/LICENSE.txt` attribution file before
 *     activating measured HRIR convolution.
 *  3. Validates uncompressed stereo WAV (PCM16, PCM24, or IEEE Float32) and tap count in [16..256].
 */
object MeasuredHrirLoader {

    private const val HRIR_ASSET_DIR = "hrir"
    private const val LICENSE_FILE = "$HRIR_ASSET_DIR/LICENSE.txt"
    private const val MANIFEST_FILE = "$HRIR_ASSET_DIR/manifest.txt"
    const val MAX_HRIR_TAPS = 256
    const val MAX_HRIR_DIRECTIONS = 12

    @Volatile
    private var cachedHrirAssetFiles: Set<String>? = null

    private data class ParsedRawWav(
        val left: FloatArray,
        val right: FloatArray,
        val sampleRateHz: Int
    )

    fun loadLicensedAssetForSampleRate(context: Context, targetSampleRateHz: Int): HrirLoadAttempt {
        val assetFiles = cachedHrirAssetFiles ?: synchronized(this) {
            cachedHrirAssetFiles ?: runCatching { context.assets.list(HRIR_ASSET_DIR)?.toSet().orEmpty() }
                .getOrDefault(emptySet())
                .also { cachedHrirAssetFiles = it }
        }

        if (assetFiles.isEmpty()) {
            return HrirLoadAttempt(
                status = HrirDatasetStatus.NOT_BUNDLED,
                detail = "No licensed measured HRIR/SOFA dataset bundled for ${targetSampleRateHz} Hz (using Approximate Parametric HRTF)"
            )
        }

        val licenseText = runCatching {
            context.assets.open(LICENSE_FILE).bufferedReader().use { it.readText().trim() }
        }.getOrNull()

        if ("manifest.txt" in assetFiles) {
            if (licenseText.isNullOrBlank() || licenseText.length < 20) {
                return HrirLoadAttempt(
                    status = HrirDatasetStatus.INVALID_OR_UNLICENSED,
                    detail = "Rejected $MANIFEST_FILE: missing valid $LICENSE_FILE attribution"
                )
            }
            val manifestText = runCatching {
                context.assets.open(MANIFEST_FILE).bufferedReader().use { it.readText() }
            }.getOrNull().orEmpty()

            val licenseSummary = licenseText.lineSequence().firstOrNull().orEmpty().take(96)
            return loadMultiDirectionFromManifest(
                manifestText = manifestText,
                targetSampleRateHz = targetSampleRateHz,
                licenseSummary = licenseSummary
            ) { fileName ->
                runCatching { context.assets.open("$HRIR_ASSET_DIR/$fileName").use { it.readBytes() } }.getOrNull()
            }
        }

        val exactCandidates = when (targetSampleRateHz) {
            44100 -> listOf("hrir_measured_44k.wav", "hrir_measured_44100.wav")
            48000 -> listOf("hrir_measured_48k.wav", "hrir_measured_48000.wav")
            96000 -> listOf("hrir_measured_96k.wav", "hrir_measured_96000.wav")
            else -> listOf("hrir_measured_${targetSampleRateHz}.wav")
        }
        val anyRateCandidates = listOf(
            "hrir_measured_48k.wav", "hrir_measured_48000.wav",
            "hrir_measured_44k.wav", "hrir_measured_44100.wav",
            "hrir_measured_96k.wav", "hrir_measured_96000.wav"
        )
        val matchedFile = exactCandidates.firstOrNull { it in assetFiles }
            ?: anyRateCandidates.firstOrNull { it in assetFiles }
            ?: return HrirLoadAttempt(
                status = HrirDatasetStatus.NOT_BUNDLED,
                detail = "No licensed measured HRIR/SOFA dataset bundled for ${targetSampleRateHz} Hz (using Approximate Parametric HRTF)"
            )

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
            licenseSummary = licenseText.lineSequence().firstOrNull().orEmpty().take(96),
            allowResample = true
        )
    }

    fun loadMultiDirectionFromManifest(
        manifestText: String,
        targetSampleRateHz: Int,
        licenseSummary: String,
        readFileBytes: (String) -> ByteArray?
    ): HrirLoadAttempt {
        val entries = manifestText.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("#") }
            .mapNotNull { line ->
                val parts = line.split(Regex("\\s+"))
                if (parts.size < 2) null
                else parts[0].toFloatOrNull()?.let { az -> az to parts[1] }
            }
            .take(MAX_HRIR_DIRECTIONS)
            .toList()

        if (entries.isEmpty()) {
            return HrirLoadAttempt(
                status = HrirDatasetStatus.INVALID_OR_UNLICENSED,
                detail = "HRIR manifest contains no valid '<azimuthDeg> <wavFile>' entries"
            )
        }

        val parsedDirs = ArrayList<Triple<Float, FloatArray, FloatArray>>(entries.size)
        var sourceRate = 0
        var maxEnergy = 0.0
        var targetTapCount = 0

        for ((az, fileName) in entries) {
            val raw = readFileBytes(fileName) ?: return HrirLoadAttempt(
                status = HrirDatasetStatus.INVALID_OR_UNLICENSED,
                detail = "Missing HRIR WAV '$fileName' referenced in manifest"
            )
            val parsed = decodeStereoWavRaw(raw, fileName).getOrElse { err ->
                return HrirLoadAttempt(
                    status = HrirDatasetStatus.INVALID_OR_UNLICENSED,
                    detail = err.message ?: "Invalid HRIR WAV: $fileName"
                )
            }
            if (sourceRate == 0) sourceRate = parsed.sampleRateHz
            val resampledL = if (parsed.sampleRateHz != targetSampleRateHz) {
                resampleHrir(parsed.left, parsed.sampleRateHz, targetSampleRateHz, MAX_HRIR_TAPS)
            } else {
                parsed.left.copyOf(min(parsed.left.size, MAX_HRIR_TAPS))
            }
            val resampledR = if (parsed.sampleRateHz != targetSampleRateHz) {
                resampleHrir(parsed.right, parsed.sampleRateHz, targetSampleRateHz, MAX_HRIR_TAPS)
            } else {
                parsed.right.copyOf(min(parsed.right.size, MAX_HRIR_TAPS))
            }
            val taps = min(resampledL.size, resampledR.size)
            if (taps < 16) {
                return HrirLoadAttempt(
                    status = HrirDatasetStatus.INVALID_OR_UNLICENSED,
                    detail = "HRIR '$fileName' too short after resampling ($taps taps < 16)"
                )
            }
            targetTapCount = max(targetTapCount, taps)
            var eL = 0.0; var eR = 0.0
            for (i in 0 until taps) {
                eL += resampledL[i] * resampledL[i]
                eR += resampledR[i] * resampledR[i]
            }
            maxEnergy = max(maxEnergy, max(eL, eR))
            parsedDirs.add(Triple(az, resampledL, resampledR))
        }

        if (maxEnergy < 1e-8) {
            return HrirLoadAttempt(
                status = HrirDatasetStatus.INVALID_OR_UNLICENSED,
                detail = "Multi-direction HRIR dataset is silent (zero energy)"
            )
        }

        val globalNorm = (1.0 / sqrt(maxEnergy)).toFloat()
        val dirCount = parsedDirs.size
        val azArray = FloatArray(dirCount)
        val flatL = FloatArray(dirCount * targetTapCount)
        val flatR = FloatArray(dirCount * targetTapCount)

        for (d in 0 until dirCount) {
            val (az, lArr, rArr) = parsedDirs[d]
            azArray[d] = az
            val base = d * targetTapCount
            val n = min(targetTapCount, min(lArr.size, rArr.size))
            for (i in 0 until n) {
                flatL[base + i] = lArr[i] * globalNorm
                flatR[base + i] = rArr[i] * globalNorm
            }
        }

        val resampledFrom = if (sourceRate != targetSampleRateHz) sourceRate else null
        val rateNote = if (resampledFrom != null) "${targetSampleRateHz} Hz (resampled from ${resampledFrom} Hz)" else "${targetSampleRateHz} Hz"
        return HrirLoadAttempt(
            status = HrirDatasetStatus.LOADED,
            detail = "Loaded $dirCount-direction $targetTapCount-tap measured HRIR ($rateNote) • $licenseSummary",
            dataset = LoadedHrirDataset(
                leftTaps = flatL,
                rightTaps = flatR,
                sampleRateHz = targetSampleRateHz,
                sourceAsset = MANIFEST_FILE,
                licenseSummary = licenseSummary,
                azimuthsDeg = azArray,
                directionCount = dirCount,
                tapsPerDirection = targetTapCount,
                resampledFromHz = resampledFrom
            )
        )
    }

    fun parseStereoHrirWav(
        wavBytes: ByteArray,
        expectedSampleRateHz: Int,
        sourceAsset: String,
        licenseSummary: String,
        allowResample: Boolean = false
    ): HrirLoadAttempt {
        val parsed = decodeStereoWavRaw(wavBytes, sourceAsset).getOrElse { err ->
            return HrirLoadAttempt(
                status = HrirDatasetStatus.INVALID_OR_UNLICENSED,
                detail = err.message ?: "Invalid HRIR WAV ($sourceAsset)"
            )
        }
        if (parsed.sampleRateHz != expectedSampleRateHz && !allowResample) {
            return HrirLoadAttempt(
                status = HrirDatasetStatus.INVALID_OR_UNLICENSED,
                detail = "HRIR sample rate mismatch ($sourceAsset is ${parsed.sampleRateHz} Hz, track is $expectedSampleRateHz Hz)"
            )
        }

        val left: FloatArray
        val right: FloatArray
        val resampledFrom: Int?
        if (parsed.sampleRateHz != expectedSampleRateHz) {
            left = resampleHrir(parsed.left, parsed.sampleRateHz, expectedSampleRateHz, MAX_HRIR_TAPS)
            right = resampleHrir(parsed.right, parsed.sampleRateHz, expectedSampleRateHz, MAX_HRIR_TAPS)
            resampledFrom = parsed.sampleRateHz
        } else {
            val tapCount = min(parsed.left.size, MAX_HRIR_TAPS)
            left = parsed.left.copyOf(tapCount)
            right = parsed.right.copyOf(tapCount)
            resampledFrom = null
        }

        val tapCount = min(left.size, right.size)
        if (tapCount < 16) {
            return HrirLoadAttempt(
                status = HrirDatasetStatus.INVALID_OR_UNLICENSED,
                detail = "HRIR WAV too short ($tapCount taps < 16 minimum)"
            )
        }

        var energyL = 0.0
        var energyR = 0.0
        for (i in 0 until tapCount) {
            energyL += left[i] * left[i]
            energyR += right[i] * right[i]
        }
        val maxEnergy = max(energyL, energyR)
        if (maxEnergy < 1e-8) {
            return HrirLoadAttempt(
                status = HrirDatasetStatus.INVALID_OR_UNLICENSED,
                detail = "HRIR WAV is silent (zero impulse energy)"
            )
        }

        val norm = (1.0 / sqrt(maxEnergy)).toFloat()
        for (i in 0 until tapCount) {
            left[i] *= norm
            right[i] *= norm
        }

        val rateNote = if (resampledFrom != null) "${expectedSampleRateHz} Hz (resampled from ${resampledFrom} Hz)" else "${expectedSampleRateHz} Hz"
        return HrirLoadAttempt(
            status = HrirDatasetStatus.LOADED,
            detail = "Loaded $tapCount-tap measured HRIR ($rateNote) • $licenseSummary",
            dataset = LoadedHrirDataset(
                leftTaps = left,
                rightTaps = right,
                sampleRateHz = expectedSampleRateHz,
                sourceAsset = sourceAsset,
                licenseSummary = licenseSummary,
                directionCount = 1,
                tapsPerDirection = tapCount,
                resampledFromHz = resampledFrom
            )
        )
    }

    fun resampleHrir(
        input: FloatArray,
        srcRateHz: Int,
        dstRateHz: Int,
        maxOutputTaps: Int = MAX_HRIR_TAPS
    ): FloatArray {
        if (input.isEmpty() || srcRateHz <= 0 || dstRateHz <= 0) return FloatArray(0)
        if (srcRateHz == dstRateHz) return input.copyOf(min(input.size, maxOutputTaps))

        val ratio = dstRateHz.toDouble() / srcRateHz.toDouble()
        val outLen = min(maxOutputTaps, max(16, (input.size * ratio).toInt()))
        val out = FloatArray(outLen)
        val halfWidth = 12
        val cutoff = min(1.0, ratio) * 0.96
        val scale = cutoff / ratio

        for (n in 0 until outLen) {
            val srcPos = n.toDouble() / ratio
            val iStart = max(0, ceil(srcPos - halfWidth).toInt())
            val iEnd = min(input.size - 1, floor(srcPos + halfWidth).toInt())
            var acc = 0.0
            for (k in iStart..iEnd) {
                val x = srcPos - k.toDouble()
                val arg = PI * cutoff * x
                val sinc = if (kotlin.math.abs(arg) < 1e-9) 1.0 else sin(arg) / arg
                val u = (x + halfWidth) / (2.0 * halfWidth)
                val blackman = 0.42 - 0.50 * cos(2.0 * PI * u) + 0.08 * cos(4.0 * PI * u)
                acc += input[k].toDouble() * sinc * blackman
            }
            val v = (acc * scale).toFloat()
            out[n] = if (v.isFinite()) v else 0f
        }
        return out
    }

    private fun decodeStereoWavRaw(wavBytes: ByteArray, sourceAsset: String): Result<ParsedRawWav> {
        if (wavBytes.size < 44) {
            return Result.failure(IllegalArgumentException("Invalid HRIR WAV ($sourceAsset): file too small"))
        }
        val buf = ByteBuffer.wrap(wavBytes).order(ByteOrder.LITTLE_ENDIAN)
        val riff = String(wavBytes, 0, 4, Charsets.US_ASCII)
        val wave = String(wavBytes, 8, 4, Charsets.US_ASCII)
        if (riff != "RIFF" || wave != "WAVE") {
            return Result.failure(IllegalArgumentException("Invalid HRIR WAV ($sourceAsset): missing RIFF/WAVE header"))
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

        if (channels != 2 || dataOffset < 0 || dataSize <= 0 || sampleRate <= 0) {
            return Result.failure(IllegalArgumentException("Invalid HRIR WAV ($sourceAsset): expected stereo PCM/Float data chunk"))
        }
        val bytesPerSample = bitsPerSample / 8
        val validFormat = (audioFormat == 1 && (bitsPerSample == 16 || bitsPerSample == 24)) ||
            (audioFormat == 3 && bitsPerSample == 32)
        if (!validFormat) {
            return Result.failure(IllegalArgumentException("Unsupported HRIR WAV encoding (format=$audioFormat, bits=$bitsPerSample)"))
        }

        val frameBytes = channels * bytesPerSample
        val rawFrames = dataSize / frameBytes
        if (rawFrames < 16) {
            return Result.failure(IllegalArgumentException("HRIR WAV too short ($rawFrames taps < 16 minimum)"))
        }

        val readFrames = min(rawFrames, 512)
        val left = FloatArray(readFrames)
        val right = FloatArray(readFrames)
        for (i in 0 until readFrames) {
            val fOff = dataOffset + i * frameBytes
            val l = readSample(wavBytes, buf, fOff, audioFormat, bitsPerSample)
            val r = readSample(wavBytes, buf, fOff + bytesPerSample, audioFormat, bitsPerSample)
            if (!l.isFinite() || !r.isFinite()) {
                return Result.failure(IllegalArgumentException("HRIR WAV contains non-finite samples"))
            }
            left[i] = l
            right[i] = r
        }
        return Result.success(ParsedRawWav(left, right, sampleRate))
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
            val b2 = raw[offset + 2].toInt()
            val v = (b2 shl 16) or (b1 shl 8) or b0
            v.toFloat() / 8388608f
        }
        else -> 0f
    }
}
