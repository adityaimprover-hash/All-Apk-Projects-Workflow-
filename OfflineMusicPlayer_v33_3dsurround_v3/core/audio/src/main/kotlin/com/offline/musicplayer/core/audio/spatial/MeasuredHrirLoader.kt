package com.offline.musicplayer.core.audio.spatial

import android.content.Context
import java.io.File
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
    val elevationsDeg: FloatArray? = null,
    val directionCount: Int = 1,
    val tapsPerDirection: Int = leftTaps.size,
    val resampledFromHz: Int? = null,
    val hasElevationData: Boolean = false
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
 * V3 Measured HRIR Dataset Loader supporting:
 *  1. Documented external app-private directory loading (`<externalFilesDir>/hrir/` or `<filesDir>/hrir/`),
 *     allowing users to install legally licensed datasets (e.g. MIT KEMAR or University of York SADIE II)
 *     without bundling unlicensed binaries inside the APK.
 *  2. Bundled APK assets (`assets/hrir/`) when a dataset is explicitly packaged with attribution.
 *  3. 2D Azimuth + Elevation `manifest.txt` format (`<azimuthDeg> <wavFile>` or `<azimuthDeg> <elevationDeg> <wavFile>`)
 *     for up to 24 measured directions with separate Left-ear and Right-ear impulse responses.
 *  4. Blackman-windowed sinc sample-rate conversion (`44.1 <-> 48 <-> 96 kHz`) preserving arrival ITD.
 *
 * Strict policy:
 *  - Never fabricates synthetic impulse taps or labels parametric HRTF as measured HRIR.
 *  - Requires an accompanying non-empty `LICENSE.txt` (>= 20 chars) alongside any dataset before activation.
 *  - Safely rejects malformed WAVs, path traversal filenames, non-finite samples, and silent impulses.
 */
object MeasuredHrirLoader {

    private const val HRIR_ASSET_DIR = "hrir"
    private const val LICENSE_FILE = "$HRIR_ASSET_DIR/LICENSE.txt"
    private const val MANIFEST_FILE = "$HRIR_ASSET_DIR/manifest.txt"
    const val MAX_HRIR_TAPS = 256
    const val MAX_HRIR_DIRECTIONS = 24

    @Volatile
    private var cachedHrirAssetFiles: Set<String>? = null

    private data class ParsedRawWav(
        val left: FloatArray,
        val right: FloatArray,
        val sampleRateHz: Int
    )

    private data class ManifestEntry(
        val azimuthDeg: Float,
        val elevationDeg: Float,
        val fileName: String
    )

    /**
     * Loads a licensed measured HRIR dataset for [targetSampleRateHz]:
     * checks external user-installed HRIR directories first, then APK `assets/hrir/`.
     * Never called inside the real-time audio callback (runs only in `onConfigure`).
     */
    fun loadLicensedAssetForSampleRate(context: Context, targetSampleRateHz: Int): HrirLoadAttempt {
        // 1. Check documented external dataset locations (<externalFilesDir>/hrir, then <filesDir>/hrir)
        val externalCandidates = listOfNotNull(
            runCatching { context.getExternalFilesDir(null)?.let { File(it, HRIR_ASSET_DIR) } }.getOrNull(),
            runCatching { File(context.filesDir, HRIR_ASSET_DIR) }.getOrNull()
        )
        for (dir in externalCandidates) {
            if (dir.isDirectory) {
                val extAttempt = loadFromExternalDirectory(dir, targetSampleRateHz)
                if (extAttempt.status != HrirDatasetStatus.NOT_BUNDLED) {
                    return extAttempt
                }
            }
        }

        // 2. Check bundled APK assets/hrir/
        val assetFiles = cachedHrirAssetFiles ?: synchronized(this) {
            cachedHrirAssetFiles ?: runCatching { context.assets.list(HRIR_ASSET_DIR)?.toSet().orEmpty() }
                .getOrDefault(emptySet())
                .also { cachedHrirAssetFiles = it }
        }

        if (assetFiles.isEmpty()) {
            return HrirLoadAttempt(
                status = HrirDatasetStatus.NOT_BUNDLED,
                detail = "No licensed measured HRIR/SOFA dataset installed or bundled for ${targetSampleRateHz} Hz (using Approximate Parametric HRTF)"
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
                licenseSummary = licenseSummary,
                sourceLabel = MANIFEST_FILE
            ) { fileName ->
                runCatching { context.assets.open("$HRIR_ASSET_DIR/$fileName").use { it.readBytes() } }.getOrNull()
            }
        }

        val matchedFile = findBestSingleWavName(assetFiles, targetSampleRateHz)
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

    /**
     * Loads a user-installed licensed measured HRIR dataset from an external filesystem directory
     * (pure JVM/Android File API — directly unit-testable without Android Context).
     */
    fun loadFromExternalDirectory(directory: File, targetSampleRateHz: Int): HrirLoadAttempt {
        if (!directory.exists() || !directory.isDirectory) {
            return HrirLoadAttempt(
                status = HrirDatasetStatus.NOT_BUNDLED,
                detail = "External HRIR directory not present: ${directory.path}"
            )
        }
        val names = directory.list()?.toSet().orEmpty()
        if (names.isEmpty()) {
            return HrirLoadAttempt(
                status = HrirDatasetStatus.NOT_BUNDLED,
                detail = "External HRIR directory is empty: ${directory.path}"
            )
        }

        val licenseFile = File(directory, "LICENSE.txt")
        val licenseText = runCatching {
            if (licenseFile.isFile) licenseFile.readText(Charsets.UTF_8).trim() else null
        }.getOrNull()

        val manifestFile = File(directory, "manifest.txt")
        if (manifestFile.isFile) {
            if (licenseText.isNullOrBlank() || licenseText.length < 20) {
                return HrirLoadAttempt(
                    status = HrirDatasetStatus.INVALID_OR_UNLICENSED,
                    detail = "Rejected external HRIR (${directory.name}/manifest.txt): missing valid LICENSE.txt attribution"
                )
            }
            val manifestText = runCatching { manifestFile.readText(Charsets.UTF_8) }.getOrNull().orEmpty()
            val licenseSummary = licenseText.lineSequence().firstOrNull().orEmpty().take(96)
            return loadMultiDirectionFromManifest(
                manifestText = manifestText,
                targetSampleRateHz = targetSampleRateHz,
                licenseSummary = licenseSummary,
                sourceLabel = "external:${directory.name}/manifest.txt"
            ) { fileName ->
                if (!isSafeRelativeWavName(fileName)) null
                else runCatching {
                    val f = File(directory, fileName)
                    if (f.isFile && f.canonicalPath.startsWith(directory.canonicalPath)) f.readBytes() else null
                }.getOrNull()
            }
        }

        val matchedWav = findBestSingleWavName(names, targetSampleRateHz)
            ?: return HrirLoadAttempt(
                status = HrirDatasetStatus.NOT_BUNDLED,
                detail = "No HRIR manifest or WAV files in ${directory.path}"
            )

        if (licenseText.isNullOrBlank() || licenseText.length < 20) {
            return HrirLoadAttempt(
                status = HrirDatasetStatus.INVALID_OR_UNLICENSED,
                detail = "Rejected external HRIR (${directory.name}/$matchedWav): missing valid LICENSE.txt attribution"
            )
        }
        val wavBytes = runCatching { File(directory, matchedWav).readBytes() }.getOrNull()
            ?: return HrirLoadAttempt(
                status = HrirDatasetStatus.INVALID_OR_UNLICENSED,
                detail = "Could not read external HRIR file: $matchedWav"
            )

        return parseStereoHrirWav(
            wavBytes = wavBytes,
            expectedSampleRateHz = targetSampleRateHz,
            sourceAsset = "external:${directory.name}/$matchedWav",
            licenseSummary = licenseText.lineSequence().firstOrNull().orEmpty().take(96),
            allowResample = true
        )
    }

    /**
     * Pure-Kotlin 2D Azimuth + Elevation manifest loader.
     * Supported non-comment line formats:
     *   - Horizontal-only: `<azimuthDeg> <filename.wav>` (elevation defaults to 0 deg)
     *   - 2D Azimuth + Elevation: `<azimuthDeg> <elevationDeg> <filename.wav>`
     */
    fun loadMultiDirectionFromManifest(
        manifestText: String,
        targetSampleRateHz: Int,
        licenseSummary: String,
        sourceLabel: String = MANIFEST_FILE,
        readFileBytes: (String) -> ByteArray?
    ): HrirLoadAttempt {
        val entries = manifestText.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("#") }
            .mapNotNull { line ->
                val parts = line.split(Regex("\\s+"))
                when {
                    parts.size >= 3 && parts[0].toFloatOrNull() != null && parts[1].toFloatOrNull() != null -> {
                        val az = parts[0].toFloat()
                        val el = parts[1].toFloat().coerceIn(-45f, 90f)
                        val fn = parts[2]
                        if (isSafeRelativeWavName(fn)) ManifestEntry(az, el, fn) else null
                    }
                    parts.size >= 2 && parts[0].toFloatOrNull() != null -> {
                        val az = parts[0].toFloat()
                        val fn = parts[1]
                        if (isSafeRelativeWavName(fn)) ManifestEntry(az, 0f, fn) else null
                    }
                    else -> null
                }
            }
            .take(MAX_HRIR_DIRECTIONS)
            .toList()

        if (entries.isEmpty()) {
            return HrirLoadAttempt(
                status = HrirDatasetStatus.INVALID_OR_UNLICENSED,
                detail = "HRIR manifest contains no valid '<azimuthDeg> [elevationDeg] <wavFile>' entries"
            )
        }

        val parsedDirs = ArrayList<Pair<ManifestEntry, Pair<FloatArray, FloatArray>>>(entries.size)
        var sourceRate = 0
        var maxEnergy = 0.0
        var targetTapCount = 0
        var minEl = 999f
        var maxEl = -999f

        for (entry in entries) {
            val raw = readFileBytes(entry.fileName) ?: return HrirLoadAttempt(
                status = HrirDatasetStatus.INVALID_OR_UNLICENSED,
                detail = "Missing or unsafe HRIR WAV '${entry.fileName}' referenced in manifest"
            )
            val parsed = decodeStereoWavRaw(raw, entry.fileName).getOrElse { err ->
                return HrirLoadAttempt(
                    status = HrirDatasetStatus.INVALID_OR_UNLICENSED,
                    detail = err.message ?: "Invalid HRIR WAV: ${entry.fileName}"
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
                    detail = "HRIR '${entry.fileName}' too short after resampling ($taps taps < 16)"
                )
            }
            targetTapCount = max(targetTapCount, taps)
            minEl = min(minEl, entry.elevationDeg)
            maxEl = max(maxEl, entry.elevationDeg)
            var eL = 0.0; var eR = 0.0
            for (i in 0 until taps) {
                eL += resampledL[i] * resampledL[i]
                eR += resampledR[i] * resampledR[i]
            }
            maxEnergy = max(maxEnergy, max(eL, eR))
            parsedDirs.add(entry to (resampledL to resampledR))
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
        val elArray = FloatArray(dirCount)
        val flatL = FloatArray(dirCount * targetTapCount)
        val flatR = FloatArray(dirCount * targetTapCount)

        for (d in 0 until dirCount) {
            val (entry, pair) = parsedDirs[d]
            val (lArr, rArr) = pair
            azArray[d] = entry.azimuthDeg
            elArray[d] = entry.elevationDeg
            val base = d * targetTapCount
            val n = min(targetTapCount, min(lArr.size, rArr.size))
            for (i in 0 until n) {
                flatL[base + i] = lArr[i] * globalNorm
                flatR[base + i] = rArr[i] * globalNorm
            }
        }

        val hasElevation = (maxEl - minEl) > 1f
        val resampledFrom = if (sourceRate != targetSampleRateHz) sourceRate else null
        val rateNote = if (resampledFrom != null) "${targetSampleRateHz} Hz (resampled from ${resampledFrom} Hz)" else "${targetSampleRateHz} Hz"
        val dimNote = if (hasElevation) "2D Az+El" else "Horizontal"
        return HrirLoadAttempt(
            status = HrirDatasetStatus.LOADED,
            detail = "Loaded $dirCount-dir ($dimNote) $targetTapCount-tap measured HRIR ($rateNote) • $licenseSummary",
            dataset = LoadedHrirDataset(
                leftTaps = flatL,
                rightTaps = flatR,
                sampleRateHz = targetSampleRateHz,
                sourceAsset = sourceLabel,
                licenseSummary = licenseSummary,
                azimuthsDeg = azArray,
                elevationsDeg = if (hasElevation) elArray else null,
                directionCount = dirCount,
                tapsPerDirection = targetTapCount,
                resampledFromHz = resampledFrom,
                hasElevationData = hasElevation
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
                resampledFromHz = resampledFrom,
                hasElevationData = false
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

    private fun isSafeRelativeWavName(fileName: String): Boolean {
        if (fileName.isBlank() || fileName.contains("..") || fileName.contains("/") || fileName.contains("\\")) {
            return false
        }
        return fileName.endsWith(".wav", ignoreCase = true)
    }

    private fun findBestSingleWavName(available: Set<String>, targetSampleRateHz: Int): String? {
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
        return exactCandidates.firstOrNull { it in available }
            ?: anyRateCandidates.firstOrNull { it in available }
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
