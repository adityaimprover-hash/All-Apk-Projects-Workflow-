package com.offline.musicplayer.core.audio.spatial

import android.content.Context
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.util.zip.CRC32
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

data class SadieD1LoadedBinary(
    val rawBytes: ByteArray,
    val measurementCount: Int,
    val receiverCount: Int,
    val tapCount: Int,
    val sampleRateHz: Int,
    val payloadCrc32Hex: String,
    val payloadSha256Hex: String,
    val hasElevation: Boolean,
    val azimuthDeg: FloatArray,
    val elevationDeg: FloatArray,
    val ux: FloatArray,
    val uy: FloatArray,
    val uz: FloatArray,
    val onsetL: FloatArray,
    val onsetR: FloatArray,
    val irInterleaved: FloatArray,
    val centerDelaySamples: Float,
    val sourceLabel: String
) {
    val memoryUsageBytes: Long
        get() = (azimuthDeg.size.toLong() + elevationDeg.size + ux.size + uy.size + uz.size +
            onsetL.size + onsetR.size + irInterleaved.size) * 4L

    fun interpolateDirection(
        sofaAzDeg: Float,
        elDeg: Float,
        outL: FloatArray,
        outR: FloatArray,
        maxOutTaps: Int,
        targetSampleRateHz: Int = sampleRateHz
    ): Int {
        if (measurementCount <= 0 || tapCount <= 0 || maxOutTaps <= 0) return 0
        val nativeTaps = min(tapCount, min(maxOutTaps, KotlinSpatialAudioDsp.MAX_HRIR_TAPS))
        val azR = (sofaAzDeg * PI / 180.0).toFloat()
        val elR = (elDeg * PI / 180.0).toFloat()
        val cEl = cos(elR)
        val tx = cEl * cos(azR)
        val ty = cEl * sin(azR)
        val tz = sin(elR)

        val bestIdx = IntArray(3)
        val bestDot = floatArrayOf(-2f, -2f, -2f)
        for (i in 0 until measurementCount) {
            val dot = tx * ux[i] + ty * uy[i] + tz * uz[i]
            if (dot > bestDot[0]) {
                bestDot[2] = bestDot[1]; bestIdx[2] = bestIdx[1]
                bestDot[1] = bestDot[0]; bestIdx[1] = bestIdx[0]
                bestDot[0] = dot;        bestIdx[0] = i
            } else if (dot > bestDot[1]) {
                bestDot[2] = bestDot[1]; bestIdx[2] = bestIdx[1]
                bestDot[1] = dot;        bestIdx[1] = i
            } else if (dot > bestDot[2]) {
                bestDot[2] = dot;        bestIdx[2] = i
            }
        }

        val rawL = FloatArray(nativeTaps)
        val rawR = FloatArray(nativeTaps)
        val ang0 = acos(bestDot[0].coerceIn(-1f, 1f))
        if (ang0 < 1e-3f || measurementCount == 1) {
            val lOff = bestIdx[0] * 2 * tapCount
            val rOff = lOff + tapCount
            irInterleaved.copyInto(rawL, 0, lOff, lOff + nativeTaps)
            irInterleaved.copyInto(rawR, 0, rOff, rOff + nativeTaps)
        } else {
            val k = min(3, measurementCount)
            val w = FloatArray(3)
            var wSum = 0f
            for (j in 0 until k) {
                val ang = acos(bestDot[j].coerceIn(-1f, 1f))
                val inv = 1f / (ang * ang + 1e-6f)
                w[j] = inv; wSum += inv
            }
            var targetOnL = 0f; var targetOnR = 0f
            for (j in 0 until k) {
                w[j] /= wSum
                targetOnL += w[j] * onsetL[bestIdx[j]]
                targetOnR += w[j] * onsetR[bestIdx[j]]
            }
            for (n in 0 until nativeTaps) {
                val fn = n.toFloat()
                var accL = 0f; var accR = 0f
                for (j in 0 until k) {
                    val idx = bestIdx[j]
                    val lOff = idx * 2 * tapCount
                    val rOff = lOff + tapCount
                    accL += w[j] * sampleCubicAt(irInterleaved, lOff, nativeTaps, fn - targetOnL + onsetL[idx])
                    accR += w[j] * sampleCubicAt(irInterleaved, rOff, nativeTaps, fn - targetOnR + onsetR[idx])
                }
                rawL[n] = if (accL.isFinite()) accL else 0f
                rawR[n] = if (accR.isFinite()) accR else 0f
            }
        }

        val dstSr = if (targetSampleRateHz > 0) targetSampleRateHz else sampleRateHz
        if (dstSr == sampleRateHz) {
            rawL.copyInto(outL, 0, 0, nativeTaps)
            rawR.copyInto(outR, 0, 0, nativeTaps)
            return nativeTaps
        }
        val resL = MeasuredHrirLoader.resampleHrir(rawL, sampleRateHz, dstSr, maxOutTaps)
        val resR = MeasuredHrirLoader.resampleHrir(rawR, sampleRateHz, dstSr, maxOutTaps)
        val cnt = min(min(resL.size, resR.size), maxOutTaps)
        resL.copyInto(outL, 0, 0, cnt)
        resR.copyInto(outR, 0, 0, cnt)
        return cnt
    }

    companion object {
        private fun sampleCubicAt(arr: FloatArray, baseOff: Int, taps: Int, idx: Float): Float {
            if (idx < 0f || idx >= taps.toFloat()) return 0f
            val i1 = idx.toInt()
            val t = idx - i1.toFloat()
            val y0 = if (i1 - 1 >= 0) arr[baseOff + i1 - 1] else 0f
            val y1 = arr[baseOff + i1]
            val y2 = if (i1 + 1 < taps) arr[baseOff + i1 + 1] else 0f
            val y3 = if (i1 + 2 < taps) arr[baseOff + i1 + 2] else 0f
            val c0 = y1
            val c1 = 0.5f * (y2 - y0)
            val c2 = y0 - 2.5f * y1 + 2.0f * y2 - 0.5f * y3
            val c3 = 0.5f * (y3 - y0) + 1.5f * (y1 - y2)
            return ((c3 * t + c2) * t + c1) * t + c0
        }
    }
}

data class SadieD1LoadAttempt(
    val loaded: Boolean,
    val loadStatusLabel: String,
    val validationStatusLabel: String,
    val fallbackReason: String?,
    val dataset: SadieD1LoadedBinary? = null
)

/**
 * Loads and cryptographically validates the bundled genuine SADIE II D1 (KU100) `sadie_d1.bin`
 * measured HRIR dataset once and retains it in memory (zero RT audio-thread file I/O).
 */
object SadieBinaryHrirLoader {

    const val ASSET_PATH = "hrir/sadie_d1.bin"
    const val HEADER_BYTES = 64
    const val FORMAT_VERSION = 1

    @Volatile
    private var cachedAttempt: SadieD1LoadAttempt? = null

    fun clearCacheForTesting() {
        cachedAttempt = null
    }

    fun loadBundledOnce(context: Context): SadieD1LoadAttempt {
        cachedAttempt?.let { return it }
        synchronized(this) {
            cachedAttempt?.let { return it }
            val bytes = runCatching {
                context.applicationContext.assets.open(ASSET_PATH).use { it.readBytes() }
            }.getOrNull()
            val attempt = if (bytes == null) {
                SadieD1LoadAttempt(
                    loaded = false,
                    loadStatusLabel = "Missing Asset",
                    validationStatusLabel = "Failed (assets/$ASSET_PATH not found)",
                    fallbackReason = "Bundled $ASSET_PATH asset missing"
                )
            } else {
                parseAndValidate(bytes, "assets/$ASSET_PATH")
            }
            cachedAttempt = attempt
            return attempt
        }
    }

    fun loadFromFile(file: File): SadieD1LoadAttempt {
        if (!file.isFile) {
            return SadieD1LoadAttempt(
                loaded = false,
                loadStatusLabel = "Missing File",
                validationStatusLabel = "Failed (${file.name} not found)",
                fallbackReason = "File not found: ${file.path}"
            )
        }
        val bytes = runCatching { file.readBytes() }.getOrElse { err ->
            return SadieD1LoadAttempt(
                loaded = false,
                loadStatusLabel = "Read Error",
                validationStatusLabel = "Failed (${err.javaClass.simpleName})",
                fallbackReason = err.message ?: "Unable to read ${file.name}"
            )
        }
        return parseAndValidate(bytes, file.path)
    }

    fun parseAndValidate(rawBytes: ByteArray, sourceLabel: String = ASSET_PATH): SadieD1LoadAttempt {
        fun fail(loadStatus: String, reason: String) = SadieD1LoadAttempt(
            loaded = false,
            loadStatusLabel = loadStatus,
            validationStatusLabel = "Rejected ($reason)",
            fallbackReason = reason,
            dataset = null
        )

        if (rawBytes.size < HEADER_BYTES) {
            return fail("Invalid Binary", "Binary smaller than 64-byte SDHR header")
        }
        if (rawBytes[0] != 'S'.code.toByte() || rawBytes[1] != 'D'.code.toByte() ||
            rawBytes[2] != 'H'.code.toByte() || rawBytes[3] != 'R'.code.toByte()
        ) {
            return fail("Invalid Binary", "Invalid SDHR magic header")
        }

        val hdr = ByteBuffer.wrap(rawBytes, 0, HEADER_BYTES).order(ByteOrder.LITTLE_ENDIAN)
        hdr.position(4)
        val version = hdr.int
        @Suppress("UNUSED_VARIABLE") val flags = hdr.int
        val mCount = hdr.int
        val rCount = hdr.int
        val tapCount = hdr.int
        val srHz = hdr.int
        val hdrCrc32 = hdr.int.toLong() and 0xFFFF_FFFFL
        val hdrSha256 = ByteArray(32)
        hdr.get(hdrSha256)

        if (version != FORMAT_VERSION) return fail("Incompatible Version", "Unsupported SDHR version $version")
        if (mCount <= 0 || mCount > 100_000) return fail("Invalid Metadata", "Invalid measurementCount=$mCount")
        if (rCount != 2) return fail("Invalid Metadata", "Invalid receiverCount=$rCount (expected 2)")
        if (tapCount < 16 || tapCount > KotlinSpatialAudioDsp.MAX_HRIR_TAPS) return fail("Invalid Metadata", "Invalid tapCount=$tapCount")
        if (srHz < 8000 || srHz > 384000) return fail("Invalid Metadata", "Invalid sampleRateHz=$srHz")

        val coordBytes = mCount.toLong() * 3L * 4L
        val irBytes = mCount.toLong() * rCount.toLong() * tapCount.toLong() * 4L
        val expectedPayload = coordBytes + irBytes
        val actualPayloadLen = (rawBytes.size - HEADER_BYTES).toLong()
        if (actualPayloadLen != expectedPayload) {
            return fail("Corrupted Binary", "Payload size mismatch ($actualPayloadLen != $expectedPayload)")
        }

        val crc = CRC32().apply { update(rawBytes, HEADER_BYTES, actualPayloadLen.toInt()) }.value
        if (crc != hdrCrc32) {
            return fail("Corrupted Binary", "CRC32 checksum mismatch")
        }

        val sha = MessageDigest.getInstance("SHA-256").apply {
            update(rawBytes, HEADER_BYTES, actualPayloadLen.toInt())
        }.digest()
        if (!sha.contentEquals(hdrSha256)) {
            return fail("Corrupted Binary", "SHA-256 digest mismatch")
        }

        val fb = ByteBuffer.wrap(rawBytes, HEADER_BYTES, actualPayloadLen.toInt())
            .order(ByteOrder.LITTLE_ENDIAN)
            .asFloatBuffer()
        val az = FloatArray(mCount); fb.get(az)
        val el = FloatArray(mCount); fb.get(el)
        val rad = FloatArray(mCount); fb.get(rad)
        val irs = FloatArray(mCount * 2 * tapCount); fb.get(irs)

        val ux = FloatArray(mCount); val uy = FloatArray(mCount); val uz = FloatArray(mCount)
        val onsetL = FloatArray(mCount); val onsetR = FloatArray(mCount)
        var minEl = 999f; var maxEl = -999f
        var energyAcc = 0.0
        var centerIdx = 0; var bestCenterDot = -2f

        for (m in 0 until mCount) {
            val a = az[m]; val e = el[m]; val r = rad[m]
            if (!a.isFinite() || !e.isFinite() || !r.isFinite()) {
                return fail("Corrupted Binary", "Non-finite coordinate at index $m")
            }
            minEl = min(minEl, e); maxEl = max(maxEl, e)
            val azR = (a * PI / 180.0).toFloat()
            val elR = (e * PI / 180.0).toFloat()
            val cEl = cos(elR)
            val vx = cEl * cos(azR); val vy = cEl * sin(azR); val vz = sin(elR)
            ux[m] = vx; uy[m] = vy; uz[m] = vz
            if (vx > bestCenterDot) { bestCenterDot = vx; centerIdx = m }

            val lBase = m * 2 * tapCount
            val rBase = lBase + tapCount
            var pkL = 0f; var pkLIdx = 0; var pkR = 0f; var pkRIdx = 0
            for (n in 0 until tapCount) {
                val lv = irs[lBase + n]; val rv = irs[rBase + n]
                if (!lv.isFinite() || !rv.isFinite()) {
                    return fail("Corrupted Binary", "Non-finite IR coefficient at m=$m, n=$n")
                }
                energyAcc += lv * lv + rv * rv
                if (abs(lv) > pkL) { pkL = abs(lv); pkLIdx = n }
                if (abs(rv) > pkR) { pkR = abs(rv); pkRIdx = n }
            }
            onsetL[m] = pkLIdx.toFloat(); onsetR[m] = pkRIdx.toFloat()
        }
        if (energyAcc < 1e-6) {
            return fail("Corrupted Binary", "Dataset impulse responses are silent")
        }

        val shaHex = sha.joinToString("") { "%02x".format(it) }
        val crcHex = "%08x".format(crc)
        val centerDelay = 0.5f * (onsetL[centerIdx] + onsetR[centerIdx])
        val ds = SadieD1LoadedBinary(
            rawBytes = rawBytes,
            measurementCount = mCount,
            receiverCount = rCount,
            tapCount = tapCount,
            sampleRateHz = srHz,
            payloadCrc32Hex = crcHex,
            payloadSha256Hex = shaHex,
            hasElevation = (maxEl - minEl) > 1f,
            azimuthDeg = az,
            elevationDeg = el,
            ux = ux,
            uy = uy,
            uz = uz,
            onsetL = onsetL,
            onsetR = onsetR,
            irInterleaved = irs,
            centerDelaySamples = centerDelay,
            sourceLabel = sourceLabel
        )
        return SadieD1LoadAttempt(
            loaded = true,
            loadStatusLabel = "Loaded (Bundled Offline Binary)",
            validationStatusLabel = "Verified (SDHR v1 • CRC32=$crcHex • SHA-256 OK)",
            fallbackReason = null,
            dataset = ds
        )
    }
}
