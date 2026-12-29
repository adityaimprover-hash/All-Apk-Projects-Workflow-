package com.offline.musicplayer.core.audio.spatial

import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tanh

class KotlinSpatialAudioDsp {

    private class Biquad {
        var b0 = 1f; var b1 = 0f; var b2 = 0f
        var a1 = 0f; var a2 = 0f
        var z1 = 0f; var z2 = 0f

        fun reset() { z1 = 0f; z2 = 0f }
        fun setBypass() { b0 = 1f; b1 = 0f; b2 = 0f; a1 = 0f; a2 = 0f }

        fun process(x: Float): Float {
            val y = b0 * x + z1
            z1 = sanitize(b1 * x - a1 * y + z2)
            z2 = sanitize(b2 * x - a2 * y)
            return y
        }

        fun setLowShelf(sampleRate: Float, freqHz: Float, gainDb: Float, q: Float = 0.72f) {
            if (abs(gainDb) < 0.01f) { setBypass(); return }
            val sr = max(sampleRate, 8000f)
            val fc = freqHz.coerceIn(20f, sr * 0.45f)
            val a = 10.0.pow(gainDb / 40.0).toFloat()
            val w0 = (2.0 * PI * fc / sr).toFloat()
            val cosW0 = cos(w0); val sinW0 = sin(w0)
            val alpha = sinW0 / (2f * max(q, 0.25f))
            val twoSqrtAAlpha = 2f * sqrt(a) * alpha
            val a0 = (a + 1f) + (a - 1f) * cosW0 + twoSqrtAAlpha
            b0 = (a * ((a + 1f) - (a - 1f) * cosW0 + twoSqrtAAlpha)) / a0
            b1 = (2f * a * ((a - 1f) - (a + 1f) * cosW0)) / a0
            b2 = (a * ((a + 1f) - (a - 1f) * cosW0 - twoSqrtAAlpha)) / a0
            a1 = (-2f * ((a - 1f) + (a + 1f) * cosW0)) / a0
            a2 = ((a + 1f) + (a - 1f) * cosW0 - twoSqrtAAlpha) / a0
        }

        fun setHighShelf(sampleRate: Float, freqHz: Float, gainDb: Float, q: Float = 0.7071f) {
            if (abs(gainDb) < 0.01f) { setBypass(); return }
            val sr = max(sampleRate, 8000f)
            val fc = freqHz.coerceIn(800f, sr * 0.45f)
            val a = 10.0.pow(gainDb / 40.0).toFloat()
            val w0 = (2.0 * PI * fc / sr).toFloat()
            val cosW0 = cos(w0); val sinW0 = sin(w0)
            val alpha = sinW0 / (2f * max(q, 0.25f))
            val twoSqrtAAlpha = 2f * sqrt(a) * alpha
            val a0 = (a + 1f) - (a - 1f) * cosW0 + twoSqrtAAlpha
            b0 = (a * ((a + 1f) + (a - 1f) * cosW0 + twoSqrtAAlpha)) / a0
            b1 = (-2f * a * ((a - 1f) + (a + 1f) * cosW0)) / a0
            b2 = (a * ((a + 1f) + (a - 1f) * cosW0 - twoSqrtAAlpha)) / a0
            a1 = (2f * ((a - 1f) - (a + 1f) * cosW0)) / a0
            a2 = ((a + 1f) - (a - 1f) * cosW0 - twoSqrtAAlpha) / a0
        }

        fun setLowPass(sampleRate: Float, freqHz: Float, q: Float = 0.7071f) {
            val sr = max(sampleRate, 8000f)
            val fc = freqHz.coerceIn(20f, sr * 0.45f)
            val w0 = (2.0 * PI * fc / sr).toFloat()
            val cosW0 = cos(w0); val sinW0 = sin(w0)
            val alpha = sinW0 / (2f * max(q, 0.25f))
            val a0 = 1f + alpha
            b0 = ((1f - cosW0) * 0.5f) / a0
            b1 = (1f - cosW0) / a0
            b2 = ((1f - cosW0) * 0.5f) / a0
            a1 = (-2f * cosW0) / a0
            a2 = (1f - alpha) / a0
        }

        fun setHighPass(sampleRate: Float, freqHz: Float, q: Float = 0.7071f) {
            val sr = max(sampleRate, 8000f)
            val fc = freqHz.coerceIn(10f, sr * 0.45f)
            val w0 = (2.0 * PI * fc / sr).toFloat()
            val cosW0 = cos(w0); val sinW0 = sin(w0)
            val alpha = sinW0 / (2f * max(q, 0.25f))
            val a0 = 1f + alpha
            b0 = ((1f + cosW0) * 0.5f) / a0
            b1 = (-(1f + cosW0)) / a0
            b2 = ((1f + cosW0) * 0.5f) / a0
            a1 = (-2f * cosW0) / a0
            a2 = (1f - alpha) / a0
        }

        fun setPeaking(sampleRate: Float, freqHz: Float, gainDb: Float, q: Float = 1.2f) {
            if (abs(gainDb) < 0.01f) { setBypass(); return }
            val sr = max(sampleRate, 8000f)
            val fc = freqHz.coerceIn(40f, sr * 0.45f)
            val a = 10.0.pow(gainDb / 40.0).toFloat()
            val w0 = (2.0 * PI * fc / sr).toFloat()
            val cosW0 = cos(w0); val sinW0 = sin(w0)
            val alpha = sinW0 / (2f * max(q, 0.25f))
            val a0 = 1f + alpha / a
            b0 = (1f + alpha * a) / a0
            b1 = (-2f * cosW0) / a0
            b2 = (1f - alpha * a) / a0
            a1 = (-2f * cosW0) / a0
            a2 = (1f - alpha / a) / a0
        }

        fun setAllpass(sampleRate: Float, freqHz: Float, q: Float = 0.7071f) {
            val sr = max(sampleRate, 8000f)
            val fc = freqHz.coerceIn(60f, sr * 0.45f)
            val w0 = (2.0 * PI * fc / sr).toFloat()
            val cosW0 = cos(w0); val sinW0 = sin(w0)
            val alpha = sinW0 / (2f * max(q, 0.25f))
            val a0 = 1f + alpha
            b0 = (1f - alpha) / a0
            b1 = (-2f * cosW0) / a0
            b2 = (1f + alpha) / a0
            a1 = (-2f * cosW0) / a0
            a2 = (1f - alpha) / a0
        }
    }

    private class OnePoleLP {
        var alpha = 0.2f; var state = 0f
        fun setCutoff(sampleRate: Float, cutoffHz: Float) {
            val sr = max(sampleRate, 8000f)
            val fc = cutoffHz.coerceIn(20f, sr * 0.45f)
            alpha = 1f - exp((-2.0 * PI * fc / sr).toFloat())
        }
        fun reset() { state = 0f }
        fun process(x: Float): Float { state = sanitize(state + alpha * (x - state)); return state }
    }

    private class OnePoleHP {
        val lp = OnePoleLP()
        fun setCutoff(sampleRate: Float, cutoffHz: Float) = lp.setCutoff(sampleRate, cutoffHz)
        fun reset() = lp.reset()
        fun process(x: Float): Float = x - lp.process(x)
    }

    private class DelayLine {
        var buf = FloatArray(64); var mask = 63; var writeIdx = 0
        fun init(maxSamples: Int) {
            var size = 64
            while (size < maxSamples + 8) size = size shl 1
            buf = FloatArray(size); mask = size - 1; writeIdx = 0
        }
        fun reset() { buf.fill(0f); writeIdx = 0 }
        fun push(x: Float) { buf[writeIdx] = x; writeIdx = (writeIdx + 1) and mask }
        fun readLinear(delaySamples: Float): Float {
            val d = delaySamples.coerceIn(0f, (mask - 2).toFloat())
            val dInt = d.toInt(); val frac = d - dInt
            val i0 = (writeIdx - 1 - dInt) and mask; val i1 = (i0 - 1) and mask
            return buf[i0] + frac * (buf[i1] - buf[i0])
        }
    }

    private class FirConvolver {
        val coeffs = FloatArray(MAX_HRIR_TAPS)
        val history = FloatArray(MAX_HRIR_TAPS * 2)
        var tapCount = 0; var activeTaps = 0; var writeIdx = 0

        fun reset() { history.fill(0f); writeIdx = 0 }

        fun setImpulse(ir: FloatArray?) {
            if (ir == null || ir.isEmpty()) { tapCount = 0; activeTaps = 0; reset(); return }
            setImpulseCount(ir, ir.size)
        }

        fun setImpulseCount(ir: FloatArray, count: Int) {
            tapCount = count.coerceIn(0, min(ir.size, MAX_HRIR_TAPS))
            var lastNz = 0
            for (i in 0 until tapCount) {
                val c = sanitize(ir[i])
                coeffs[i] = c
                if (abs(c) > 1e-7f) lastNz = i + 1
            }
            for (i in tapCount until MAX_HRIR_TAPS) coeffs[i] = 0f
            activeTaps = lastNz
            reset()
        }

        fun process(x: Float): Float {
            val n = activeTaps
            if (n <= 0) return 0f
            val w = writeIdx
            history[w] = x
            history[w + MAX_HRIR_TAPS] = x
            val base = w + MAX_HRIR_TAPS
            var acc = 0f
            for (i in 0 until n) acc += coeffs[i] * history[base - i]
            writeIdx = if (w + 1 >= MAX_HRIR_TAPS) 0 else w + 1
            return sanitize(acc)
        }
    }

    private class HrirDirectionEntry {
        var azimuthDeg = 0f
        var elevationDeg = 0f
        var ux = 0f; var uy = 1f; var uz = 0f
        val leftEar = FloatArray(MAX_HRIR_TAPS)
        val rightEar = FloatArray(MAX_HRIR_TAPS)
        var tapCount = 0
        var onsetL = 0f
        var onsetR = 0f

        fun copyFrom(other: HrirDirectionEntry) {
            azimuthDeg = other.azimuthDeg
            elevationDeg = other.elevationDeg
            ux = other.ux; uy = other.uy; uz = other.uz
            other.leftEar.copyInto(leftEar)
            other.rightEar.copyInto(rightEar)
            tapCount = other.tapCount
            onsetL = other.onsetL
            onsetR = other.onsetR
        }
    }

    private class HrirCoeffSlot {
        val dirs = Array(MAX_HRIR_DIRECTIONS) { HrirDirectionEntry() }
        private val sortTmp = HrirDirectionEntry()
        private val bestIdx = IntArray(3)
        private val bestAng = FloatArray(3)
        private val weights = FloatArray(3)
        var dirCount = 0
        var tapCount = 0
        var hasElevation = false
        var valid = false

        private fun wrapAzimuthDeg(az: Float): Float {
            var a = az
            while (a > 180f) a -= 360f
            while (a <= -180f) a += 360f
            return a
        }

        private fun clampElevationDeg(el: Float): Float = el.coerceIn(-45f, 90f)

        private fun setUnitSphere(entry: HrirDirectionEntry, azDeg: Float, elDeg: Float) {
            val azRad = (azDeg * PI / 180.0).toFloat()
            val elRad = (elDeg * PI / 180.0).toFloat()
            val cosEl = cos(elRad)
            entry.ux = cosEl * sin(azRad)
            entry.uy = cosEl * cos(azRad)
            entry.uz = sin(elRad)
        }

        private fun detectOnsetSample(ir: FloatArray, count: Int): Float {
            var peak = 0f; var peakIdx = 0
            for (i in 0 until count) {
                val a = abs(ir[i])
                if (a > peak) { peak = a; peakIdx = i }
            }
            if (peak < 1e-7f) return 0f
            val thresh = peak * 0.15f
            for (i in 0..peakIdx) {
                if (abs(ir[i]) >= thresh) return i.toFloat()
            }
            return peakIdx.toFloat()
        }

        fun clear() { dirCount = 0; tapCount = 0; hasElevation = false; valid = false }

        fun setStereoPair(ipsiIr: FloatArray?, contraIr: FloatArray?) {
            if (ipsiIr == null || contraIr == null || ipsiIr.isEmpty() || contraIr.isEmpty()) {
                clear(); return
            }
            val taps = min(min(ipsiIr.size, contraIr.size), MAX_HRIR_TAPS)
            dirCount = 2; tapCount = taps; hasElevation = false
            dirs[0].azimuthDeg = -32f; dirs[0].elevationDeg = 0f; dirs[0].tapCount = taps
            dirs[1].azimuthDeg = +32f; dirs[1].elevationDeg = 0f; dirs[1].tapCount = taps
            setUnitSphere(dirs[0], -32f, 0f); setUnitSphere(dirs[1], +32f, 0f)
            for (i in 0 until taps) {
                val ip = sanitize(ipsiIr[i]); val co = sanitize(contraIr[i])
                dirs[0].leftEar[i] = ip; dirs[0].rightEar[i] = co
                dirs[1].leftEar[i] = co; dirs[1].rightEar[i] = ip
            }
            for (i in taps until MAX_HRIR_TAPS) {
                dirs[0].leftEar[i] = 0f; dirs[0].rightEar[i] = 0f
                dirs[1].leftEar[i] = 0f; dirs[1].rightEar[i] = 0f
            }
            dirs[0].onsetL = detectOnsetSample(dirs[0].leftEar, taps)
            dirs[0].onsetR = detectOnsetSample(dirs[0].rightEar, taps)
            dirs[1].onsetL = detectOnsetSample(dirs[1].leftEar, taps)
            dirs[1].onsetR = detectOnsetSample(dirs[1].rightEar, taps)
            valid = true
        }

        fun setSpatialGrid(
            azimuthsDeg: FloatArray?,
            elevationsDeg: FloatArray?,
            leftIrsFlat: FloatArray?,
            rightIrsFlat: FloatArray?,
            numDirs: Int,
            tapsPerDir: Int
        ) {
            if (azimuthsDeg == null || leftIrsFlat == null || rightIrsFlat == null || numDirs <= 0 || tapsPerDir <= 0 ||
                azimuthsDeg.size < numDirs || (elevationsDeg != null && elevationsDeg.size < numDirs) ||
                leftIrsFlat.size < numDirs * tapsPerDir || rightIrsFlat.size < numDirs * tapsPerDir
            ) {
                clear(); return
            }
            val nDirs = min(numDirs, MAX_HRIR_DIRECTIONS)
            val taps = min(tapsPerDir, MAX_HRIR_TAPS)
            dirCount = nDirs; tapCount = taps
            var minEl = 999f; var maxEl = -999f
            for (d in 0 until nDirs) {
                val az = wrapAzimuthDeg(azimuthsDeg[d])
                val el = if (elevationsDeg != null) clampElevationDeg(elevationsDeg[d]) else 0f
                minEl = min(minEl, el); maxEl = max(maxEl, el)
                dirs[d].azimuthDeg = az; dirs[d].elevationDeg = el; dirs[d].tapCount = taps
                setUnitSphere(dirs[d], az, el)
                val base = d * tapsPerDir
                for (i in 0 until taps) {
                    dirs[d].leftEar[i] = sanitize(leftIrsFlat[base + i])
                    dirs[d].rightEar[i] = sanitize(rightIrsFlat[base + i])
                }
                for (i in taps until MAX_HRIR_TAPS) {
                    dirs[d].leftEar[i] = 0f; dirs[d].rightEar[i] = 0f
                }
                dirs[d].onsetL = detectOnsetSample(dirs[d].leftEar, taps)
                dirs[d].onsetR = detectOnsetSample(dirs[d].rightEar, taps)
            }
            hasElevation = (maxEl - minEl) > 1f
            for (i in 1 until dirCount) {
                sortTmp.copyFrom(dirs[i])
                var j = i - 1
                while (j >= 0 && (dirs[j].elevationDeg > sortTmp.elevationDeg ||
                        (abs(dirs[j].elevationDeg - sortTmp.elevationDeg) < 1e-3f && dirs[j].azimuthDeg > sortTmp.azimuthDeg))
                ) {
                    dirs[j + 1].copyFrom(dirs[j])
                    j--
                }
                dirs[j + 1].copyFrom(sortTmp)
            }
            valid = true
        }

        private fun sampleCubic(ir: FloatArray, taps: Int, idx: Float): Float {
            if (idx < 0f || idx >= taps.toFloat()) return 0f
            val i1 = idx.toInt()
            val t = idx - i1.toFloat()
            val y0 = if (i1 - 1 >= 0) ir[i1 - 1] else 0f
            val y1 = ir[i1]
            val y2 = if (i1 + 1 < taps) ir[i1 + 1] else 0f
            val y3 = if (i1 + 2 < taps) ir[i1 + 2] else 0f
            val c0 = y1
            val c1 = 0.5f * (y2 - y0)
            val c2 = y0 - 2.5f * y1 + 2.0f * y2 - 0.5f * y3
            val c3 = 0.5f * (y3 - y0) + 1.5f * (y1 - y2)
            return ((c3 * t + c2) * t + c1) * t + c0
        }

        fun interpolateDirection(targetAzDeg: Float, targetElDeg: Float, outL: FloatArray, outR: FloatArray, maxOutTaps: Int): Int {
            if (!valid || dirCount <= 0 || tapCount <= 0 || maxOutTaps <= 0) return 0
            val outTaps = min(tapCount, min(maxOutTaps, MAX_HRIR_TAPS))
            val az = wrapAzimuthDeg(targetAzDeg)
            val el = clampElevationDeg(targetElDeg)
            if (dirCount == 1) {
                for (i in 0 until outTaps) { outL[i] = dirs[0].leftEar[i]; outR[i] = dirs[0].rightEar[i] }
                return outTaps
            }
            if (!hasElevation) {
                var idxA = dirCount - 1; var idxB = 0
                var span = (dirs[0].azimuthDeg + 360f) - dirs[dirCount - 1].azimuthDeg
                var dist = if (az >= dirs[dirCount - 1].azimuthDeg) az - dirs[dirCount - 1].azimuthDeg else (az + 360f) - dirs[dirCount - 1].azimuthDeg
                for (i in 0 until dirCount - 1) {
                    if (az >= dirs[i].azimuthDeg && az <= dirs[i + 1].azimuthDeg) {
                        idxA = i; idxB = i + 1
                        span = dirs[i + 1].azimuthDeg - dirs[i].azimuthDeg
                        dist = az - dirs[i].azimuthDeg
                        break
                    }
                }
                val alpha = if (span > 1e-4f) (dist / span).coerceIn(0f, 1f) else 0f
                val wA = 1f - alpha; val wB = alpha
                val a = dirs[idxA]; val b = dirs[idxB]
                val targetOnsetL = wA * a.onsetL + wB * b.onsetL
                val targetOnsetR = wA * a.onsetR + wB * b.onsetR
                for (n in 0 until outTaps) {
                    val fn = n.toFloat()
                    val lA = sampleCubic(a.leftEar, a.tapCount, fn - targetOnsetL + a.onsetL)
                    val lB = sampleCubic(b.leftEar, b.tapCount, fn - targetOnsetL + b.onsetL)
                    val rA = sampleCubic(a.rightEar, a.tapCount, fn - targetOnsetR + a.onsetR)
                    val rB = sampleCubic(b.rightEar, b.tapCount, fn - targetOnsetR + b.onsetR)
                    outL[n] = sanitize(wA * lA + wB * lB)
                    outR[n] = sanitize(wA * rA + wB * rB)
                }
                return outTaps
            }

            val azRad = (az * PI / 180.0).toFloat()
            val elRad = (el * PI / 180.0).toFloat()
            val cosEl = cos(elRad)
            val tx = cosEl * sin(azRad); val ty = cosEl * cos(azRad); val tz = sin(elRad)

            bestIdx[0] = -1; bestIdx[1] = -1; bestIdx[2] = -1
            bestAng[0] = 1e9f; bestAng[1] = 1e9f; bestAng[2] = 1e9f
            for (i in 0 until dirCount) {
                val dot = (tx * dirs[i].ux + ty * dirs[i].uy + tz * dirs[i].uz).coerceIn(-1f, 1f)
                val ang = acos(dot)
                if (ang < 1e-3f) {
                    for (n in 0 until outTaps) { outL[n] = dirs[i].leftEar[n]; outR[n] = dirs[i].rightEar[n] }
                    return outTaps
                }
                if (ang < bestAng[0]) {
                    bestAng[2] = bestAng[1]; bestIdx[2] = bestIdx[1]
                    bestAng[1] = bestAng[0]; bestIdx[1] = bestIdx[0]
                    bestAng[0] = ang;        bestIdx[0] = i
                } else if (ang < bestAng[1]) {
                    bestAng[2] = bestAng[1]; bestIdx[2] = bestIdx[1]
                    bestAng[1] = ang;        bestIdx[1] = i
                } else if (ang < bestAng[2]) {
                    bestAng[2] = ang;        bestIdx[2] = i
                }
            }
            val k = min(3, dirCount)
            var wSum = 0f
            for (j in 0 until k) {
                val inv = 1f / (bestAng[j] * bestAng[j] + 1e-5f)
                weights[j] = inv; wSum += inv
            }
            var targetOnsetL = 0f; var targetOnsetR = 0f
            for (j in 0 until k) {
                weights[j] /= wSum
                targetOnsetL += weights[j] * dirs[bestIdx[j]].onsetL
                targetOnsetR += weights[j] * dirs[bestIdx[j]].onsetR
            }
            for (n in 0 until outTaps) {
                val fn = n.toFloat()
                var accL = 0f; var accR = 0f
                for (j in 0 until k) {
                    val e = dirs[bestIdx[j]]
                    accL += weights[j] * sampleCubic(e.leftEar, e.tapCount, fn - targetOnsetL + e.onsetL)
                    accR += weights[j] * sampleCubic(e.rightEar, e.tapCount, fn - targetOnsetR + e.onsetR)
                }
                outL[n] = sanitize(accL)
                outR[n] = sanitize(accR)
            }
            return outTaps
        }
    }

    private class ResolvedHrirBankSlot {
        val cL = FloatArray(MAX_HRIR_TAPS); val cR = FloatArray(MAX_HRIR_TAPS)
        val flL = FloatArray(MAX_HRIR_TAPS); val flR = FloatArray(MAX_HRIR_TAPS)
        val frL = FloatArray(MAX_HRIR_TAPS); val frR = FloatArray(MAX_HRIR_TAPS)
        val slL = FloatArray(MAX_HRIR_TAPS); val slR = FloatArray(MAX_HRIR_TAPS)
        val srL = FloatArray(MAX_HRIR_TAPS); val srR = FloatArray(MAX_HRIR_TAPS)
        val rlL = FloatArray(MAX_HRIR_TAPS); val rlR = FloatArray(MAX_HRIR_TAPS)
        val rrL = FloatArray(MAX_HRIR_TAPS); val rrR = FloatArray(MAX_HRIR_TAPS)
        var tapCount = 0; var dirCount = 0; var sourceSampleRateHz = 0; var receiverCount = 0
        var centerDelaySamples = 0f; var frontDelayLSamples = 0f; var frontDelayRSamples = 0f
        var valid = false; var multiDir = false; var hasElevation = false; var isSadieMeasured = false

        private fun computeEnergyCentroid(ir: FloatArray, n: Int): Float {
            var num = 0.0; var den = 0.0
            for (i in 0 until n) {
                val e = ir[i].toDouble() * ir[i].toDouble()
                num += i.toDouble() * e
                den += e
            }
            return if (den > 1e-12) (num / den).toFloat() else 0f
        }

        fun clear() {
            tapCount = 0; dirCount = 0; sourceSampleRateHz = 0; receiverCount = 0
            centerDelaySamples = 0f; frontDelayLSamples = 0f; frontDelayRSamples = 0f
            valid = false; multiDir = false; hasElevation = false; isSadieMeasured = false
        }

        fun populateFromSadieDataset(ds: SadieD1LoadedBinary, targetSampleRateHz: Int) {
            clear()
            val sr = if (targetSampleRateHz > 0) targetSampleRateHz else ds.sampleRateHz
            val nC = ds.interpolateDirection(0f, 0f, cL, cR, MAX_HRIR_TAPS, sr)
            val nFL = ds.interpolateDirection(32f, 0f, flL, flR, MAX_HRIR_TAPS, sr)
            val nFR = ds.interpolateDirection(328f, 0f, frL, frR, MAX_HRIR_TAPS, sr)
            val nSL = ds.interpolateDirection(88f, 5f, slL, slR, MAX_HRIR_TAPS, sr)
            val nSR = ds.interpolateDirection(272f, 5f, srL, srR, MAX_HRIR_TAPS, sr)
            val nRL = ds.interpolateDirection(128f, 15f, rlL, rlR, MAX_HRIR_TAPS, sr)
            val nRR = ds.interpolateDirection(232f, 15f, rrL, rrR, MAX_HRIR_TAPS, sr)
            val n = minOf(nC, nFL, nFR, nSL, nSR, nRL, nRR)
            if (n <= 0) return
            for (i in 0 until n) {
                val cSym = 0.5f * (cL[i] + cR[i])
                cL[i] = cSym; cR[i] = cSym
            }
            val srScale = sr.toFloat() / 48000f
            centerDelaySamples = computeEnergyCentroid(cL, n) + 1.4f * srScale
            frontDelayLSamples = computeEnergyCentroid(flL, n) + 1.4f * srScale
            frontDelayRSamples = computeEnergyCentroid(frR, n) + 1.4f * srScale
            tapCount = n; dirCount = ds.measurementCount; sourceSampleRateHz = ds.sampleRateHz; receiverCount = ds.receiverCount
            valid = true; multiDir = true; hasElevation = ds.hasElevation; isSadieMeasured = true
        }

        fun populateFromLegacySlot(slot: HrirCoeffSlot, targetSampleRateHz: Int) {
            clear()
            if (!slot.valid || slot.dirCount <= 0 || slot.tapCount <= 0) return
            val nFL = slot.interpolateDirection(-32f, 0f, flL, flR, MAX_HRIR_TAPS)
            val nFR = slot.interpolateDirection(+32f, 0f, frL, frR, MAX_HRIR_TAPS)
            val n = min(nFL, nFR)
            if (slot.dirCount > 2) {
                slot.interpolateDirection(0f, 0f, cL, cR, MAX_HRIR_TAPS)
                slot.interpolateDirection(-88f, 5f, slL, slR, MAX_HRIR_TAPS)
                slot.interpolateDirection(+88f, 5f, srL, srR, MAX_HRIR_TAPS)
                slot.interpolateDirection(-128f, 15f, rlL, rlR, MAX_HRIR_TAPS)
                slot.interpolateDirection(+128f, 15f, rrL, rrR, MAX_HRIR_TAPS)
                multiDir = true
            } else {
                multiDir = false
            }
            tapCount = n; dirCount = slot.dirCount; sourceSampleRateHz = targetSampleRateHz; receiverCount = 2
            centerDelaySamples = 0f; frontDelayLSamples = 0f; frontDelayRSamples = 0f
            valid = n > 0; hasElevation = slot.hasElevation; isSadieMeasured = false
        }
    }

    private class MeasuredHrirState {
        val cL = FirConvolver(); val cR = FirConvolver()
        val flL = FirConvolver(); val flR = FirConvolver()
        val frL = FirConvolver(); val frR = FirConvolver()
        val slL = FirConvolver(); val slR = FirConvolver()
        val srL = FirConvolver(); val srR = FirConvolver()
        val rlL = FirConvolver(); val rlR = FirConvolver()
        val rrL = FirConvolver(); val rrR = FirConvolver()
        var valid = false
        var multiDir = false
        var hasElevation = false
        var isSadieMeasured = false
        var dirCount = 0
        var centerDelaySamples = 0f
        var frontDelayLSamples = 0f
        var frontDelayRSamples = 0f

        fun reset() {
            cL.reset(); cR.reset()
            flL.reset(); flR.reset(); frL.reset(); frR.reset()
            slL.reset(); slR.reset(); srL.reset(); srR.reset()
            rlL.reset(); rlR.reset(); rrL.reset(); rrR.reset()
        }

        fun applyResolvedSlot(slot: ResolvedHrirBankSlot) {
            if (!slot.valid || slot.tapCount <= 0) {
                cL.setImpulse(null); cR.setImpulse(null)
                flL.setImpulse(null); flR.setImpulse(null); frL.setImpulse(null); frR.setImpulse(null)
                slL.setImpulse(null); slR.setImpulse(null); srL.setImpulse(null); srR.setImpulse(null)
                rlL.setImpulse(null); rlR.setImpulse(null); rrL.setImpulse(null); rrR.setImpulse(null)
                valid = false; multiDir = false; hasElevation = false; isSadieMeasured = false; dirCount = 0; centerDelaySamples = 0f; frontDelayLSamples = 0f; frontDelayRSamples = 0f
                return
            }
            val n = slot.tapCount
            flL.setImpulseCount(slot.flL, n); flR.setImpulseCount(slot.flR, n)
            frL.setImpulseCount(slot.frL, n); frR.setImpulseCount(slot.frR, n)
            if (slot.multiDir) {
                cL.setImpulseCount(slot.cL, n); cR.setImpulseCount(slot.cR, n)
                slL.setImpulseCount(slot.slL, n); slR.setImpulseCount(slot.slR, n)
                srL.setImpulseCount(slot.srL, n); srR.setImpulseCount(slot.srR, n)
                rlL.setImpulseCount(slot.rlL, n); rlR.setImpulseCount(slot.rlR, n)
                rrL.setImpulseCount(slot.rrL, n); rrR.setImpulseCount(slot.rrR, n)
                multiDir = true
            } else {
                cL.setImpulse(null); cR.setImpulse(null)
                slL.setImpulse(null); slR.setImpulse(null); srL.setImpulse(null); srR.setImpulse(null)
                rlL.setImpulse(null); rlR.setImpulse(null); rrL.setImpulse(null); rrR.setImpulse(null)
                multiDir = false
            }
            valid = true; hasElevation = slot.hasElevation; isSadieMeasured = slot.isSadieMeasured
            dirCount = slot.dirCount; centerDelaySamples = slot.centerDelaySamples; frontDelayLSamples = slot.frontDelayLSamples; frontDelayRSamples = slot.frontDelayRSamples
        }

        fun processSources(
            vCenter: Float,
            vFrontL: Float, vFrontR: Float,
            vSideL: Float, vSideR: Float,
            vRearL: Float, vRearR: Float,
            sideW: Float, rearW: Float,
            out4: FloatArray // [centerL, centerR, stageL, stageR]
        ) {
            if (multiDir) {
                out4[0] = cL.process(vCenter)
                out4[1] = cR.process(vCenter)
                val hFL_L = flL.process(vFrontL); val hFL_R = flR.process(vFrontL)
                val hFR_L = frL.process(vFrontR); val hFR_R = frR.process(vFrontR)
                val hSL_L = slL.process(vSideL);  val hSL_R = slR.process(vSideL)
                val hSR_L = srL.process(vSideR);  val hSR_R = srR.process(vSideR)
                val hRL_L = rlL.process(vRearL);  val hRL_R = rlR.process(vRearL)
                val hRR_L = rrL.process(vRearR);  val hRR_R = rrR.process(vRearR)
                out4[2] = (hFL_L + hFR_L) + (hSL_L + hSR_L) * sideW + (hRL_L + hRR_L) * rearW
                out4[3] = (hFL_R + hFR_R) + (hSL_R + hSR_R) * sideW + (hRL_R + hRR_R) * rearW
            } else {
                out4[0] = vCenter; out4[1] = vCenter
                val busL = vFrontL + vSideL * sideW + vRearL * rearW
                val busR = vFrontR + vSideR * sideW + vRearR * rearW
                out4[2] = flL.process(busL) + frL.process(busR)
                out4[3] = flR.process(busL) + frR.process(busR)
            }
        }
    }

    private var sampleRate = 48000f
    private var smoothCoeff = 0.001f
    private var limAttack = 0.04f; private var limRelease = 0.00025f; private var limEnv = 1f
    private var loudEnvCoeff = 0.0002f; private var loudGainCoeff = 0.0003f
    private var loud3dEnvCoeff = 0.00014f; private var loud3dGainCoeff = 0.00019f
    private var dryPowerEnv = 1e-4f; private var wetPowerEnv = 1e-4f; private var loudnessMatchGain = 1f

    @Volatile private var targetEnabled = false
    @Volatile private var targetMode = MODE_WIDE_STEREO
    @Volatile private var targetIntensity = SpatialAudioConfig.DEFAULT_SPATIAL_INTENSITY
    @Volatile private var targetBass = SpatialAudioConfig.DEFAULT_BASS_ENHANCEMENT
    @Volatile private var targetRouteProfile = ROUTE_UNKNOWN_SYSTEM

    private var activeMode = MODE_WIDE_STEREO; private var prevMode = MODE_WIDE_STEREO; private var modeBlend = 1f
    private var curWet = 0f; private var curIntensity = SpatialAudioConfig.DEFAULT_SPATIAL_INTENSITY; private var curBass = SpatialAudioConfig.DEFAULT_BASS_ENHANCEMENT
    private var lastBassDb = -999f; private var lastRouteProfile = -1; private var lastModeForBass = -1

    private val dcHpL = Biquad(); private val dcHpR = Biquad()
    private val bassShelfL = Biquad(); private val bassShelfR = Biquad()
    private val bassMudDipL = Biquad(); private val bassMudDipR = Biquad()

    private val wsLowL = OnePoleLP(); private val wsLowR = OnePoleLP()
    private val wsVocalLp = OnePoleLP(); private val wsVocalHp = OnePoleHP()
    private val wsApA1 = Biquad(); private val wsApA2 = Biquad()
    private val wsApB1 = Biquad(); private val wsApB2 = Biquad()
    private val wsSideAir = Biquad(); private val wsSidePres = Biquad()
    private val wsMicroL = DelayLine(); private val wsMicroR = DelayLine()
    private var wsMicroSamples = 23f; private var wsEnvAlpha = 0.001f
    private var wsMidEnv = 0f; private var wsSideEnv = 0f

    @Volatile var hasMeasuredHrir: Boolean = false
        private set
    @Volatile var isSadieMeasuredActive: Boolean = false
        private set
    @Volatile var measuredHrirDirectionCount: Int = 0
        private set
    @Volatile var measuredHrirSampleRateHz: Int = 0
        private set
    @Volatile var measuredHrirTapCount: Int = 0
        private set
    @Volatile var measuredHrirReceiverCount: Int = 0
        private set
    @Volatile var measuredHrirMemoryBytes: Long = 0L
        private set
    @Volatile var hasElevationHrir: Boolean = false
        private set
    private val s3dMeasuredConvolvedBlocks = AtomicLong(0L)
    val measuredHrirConvolvedBlocks: Long get() = s3dMeasuredConvolvedBlocks.get()
    private val s3dHrirWriterLock = Any()
    @Volatile private var s3dSadieDataset: SadieD1LoadedBinary? = null
    private val s3dLegacySlot = HrirCoeffSlot()
    private val s3dResolvedSlots = arrayOf(ResolvedHrirBankSlot(), ResolvedHrirBankSlot(), ResolvedHrirBankSlot())
    private val s3dSubAlignL = DelayLine(); private val s3dSubAlignR = DelayLine()
    private val s3dDryAlignC = DelayLine(); private val s3dDryAlignL = DelayLine(); private val s3dDryAlignR = DelayLine()
    private var s3dHrirReadIdx = 0
    private var s3dHrirWriteIdx = 1
    private val s3dHrirMiddleAndDirty = AtomicInteger(2)
    private val s3dRtHrir = arrayOf(MeasuredHrirState(), MeasuredHrirState())
    private var s3dCurHrirBank = 0
    private var s3dPrevHrirBank = 0
    private var s3dHrirFade = 1f
    private var s3dHrirFadeStep = 0.0017f
    private val s3dBankScratchOld = FloatArray(4)
    private val s3dBankScratchNew = FloatArray(4)
    private val s3dMeasuredTmp = FloatArray(4)

    private val s3dLowLpL = Biquad(); private val s3dLowLpR = Biquad()
    private val s3dVocalHp = Biquad(); private val s3dVocalLp = Biquad()
    private val s3dVocalSideHp = Biquad(); private val s3dVocalSideLp = Biquad()
    private val s3dCenterPinnaPeak = Biquad(); private val s3dCenterPinnaNotch = Biquad()
    private val s3dSpkVocalFocus = Biquad()
    private var s3dCohAtk = 0.00065f; private var s3dCohRel = 0.00022f
    private var s3dIccSmooth = 0.00012f
    private var s3dTransFastAtk = 0.01f; private var s3dTransFastRel = 0.0015f; private var s3dTransSlow = 0.00045f
    private var s3dRouteSmooth = 0.0014f; private var s3dSpkMix = -1f
    private var s3dMidVEnv = 0f; private var s3dOutBandEnv = 0f; private var s3dSideVEnv = 0f; private var s3dVocalProbEnv = 0f
    private var s3dPLL = 1e-6f; private var s3dPRR = 1e-6f; private var s3dPLR = 0f
    private var s3dTransFastEnv = 0f; private var s3dTransSlowEnv = 1e-4f

    private val s3dInstDecorHp = OnePoleHP()
    private val s3dSideApL1 = Biquad(); private val s3dSideApL2 = Biquad()
    private val s3dSideApR1 = Biquad(); private val s3dSideApR2 = Biquad()
    private val s3dRearHpL = OnePoleHP(); private val s3dRearHpR = OnePoleHP()
    private val s3dRearApL1 = Biquad(); private val s3dRearApL2 = Biquad()
    private val s3dRearApR1 = Biquad(); private val s3dRearApR2 = Biquad()
    private val s3dSpkApL1 = Biquad(); private val s3dSpkApL2 = Biquad()
    private val s3dSpkApR1 = Biquad(); private val s3dSpkApR2 = Biquad()
    private val s3dSpkSideBand = Biquad(); private val s3dSpkSideAir = Biquad()
    private val s3dSpkDepthL = DelayLine(); private val s3dSpkDepthR = DelayLine()
    private val s3dSpkDepthDampL = OnePoleLP(); private val s3dSpkDepthDampR = OnePoleLP()
    private val s3dSpkDepthTaps = FloatArray(4)

    private val s3dItdFrontL = DelayLine(); private val s3dItdFrontR = DelayLine()
    private val s3dItdSideL = DelayLine(); private val s3dItdSideR = DelayLine()
    private val s3dItdRearL = DelayLine(); private val s3dItdRearR = DelayLine()
    private val s3dSpkMicroL = DelayLine(); private val s3dSpkMicroR = DelayLine()
    private var s3dItdFrontSamples = 7.7f; private var s3dItdSideSamples = 19.2f; private var s3dItdRearSamples = 15.8f
    private var s3dSpkMicroBuiltIn = 7.7f; private var s3dSpkMicroBt = 11.5f

    private val s3dFrontShL = Biquad(); private val s3dFrontShR = Biquad()
    private val s3dFrontShLpL = OnePoleLP(); private val s3dFrontShLpR = OnePoleLP()
    private val s3dSideShL = Biquad(); private val s3dSideShR = Biquad()
    private val s3dSideShLpL = OnePoleLP(); private val s3dSideShLpR = OnePoleLP()
    private val s3dRearShL = Biquad(); private val s3dRearShR = Biquad()
    private val s3dRearShLpL = OnePoleLP(); private val s3dRearShLpR = OnePoleLP()

    private val s3dFrontPeakL = Biquad(); private val s3dFrontPeakR = Biquad()
    private val s3dFrontNotchL = Biquad(); private val s3dFrontNotchR = Biquad()
    private val s3dSidePeakL = Biquad(); private val s3dSidePeakR = Biquad()
    private val s3dSideDipL = Biquad(); private val s3dSideDipR = Biquad()
    private val s3dRearShelfL = Biquad(); private val s3dRearShelfR = Biquad()
    private val s3dRearDipL = Biquad(); private val s3dRearDipR = Biquad()
    private val s3dRearBodyL = Biquad(); private val s3dRearBodyR = Biquad()

    private val s3dRearSepL = DelayLine(); private val s3dRearSepR = DelayLine()
    private var s3dRearSepLSamples = 278.4f; private var s3dRearSepRSamples = 340.8f
    private val s3dRearAirLpL = OnePoleLP(); private val s3dRearAirLpR = OnePoleLP()

    private val s3dErDelayL = DelayLine(); private val s3dErDelayR = DelayLine()
    private val s3dErHpL = OnePoleHP(); private val s3dErHpR = OnePoleHP()
    private val s3dErDampL = OnePoleLP(); private val s3dErDampR = OnePoleLP()
    private val s3dErRearDampL = OnePoleLP(); private val s3dErRearDampR = OnePoleLP()
    private val s3dErShadowL = OnePoleLP(); private val s3dErShadowR = OnePoleLP()
    private val s3dErTaps = FloatArray(4)
    private var s3dErFrontItd = 18.2f; private var s3dErRearItd = 24.0f

    private val immVocalLp = OnePoleLP(); private val immVocalHp = OnePoleHP()
    private val immCfDelayL = DelayLine(); private val immCfDelayR = DelayLine()
    private val immCfLpL = OnePoleLP(); private val immCfLpR = OnePoleLP()
    private var immCfDelaySamples = 13.4f
    private val immErDelayL = DelayLine(); private val immErDelayR = DelayLine()
    private val immErDampL = OnePoleLP(); private val immErDampR = OnePoleLP()
    private val immErBaseTaps = FloatArray(8)
    private val immPreL = DelayLine(); private val immPreR = DelayLine()
    private var immPreSamples = 528f
    private val immFdnLines = Array(4) { DelayLine() }
    private val immFdnDamp = Array(4) { OnePoleLP() }
    private val immFdnHp = Array(4) { OnePoleHP() }
    private val immFdnTaps = FloatArray(4)
    private val immApL = Biquad(); private val immApR = Biquad()

    private val cinDlgLp = OnePoleLP(); private val cinDlgHp = OnePoleHP()
    private val cinDlgPres = Biquad(); private val cinDlgBody = Biquad()
    private val cinCfLpL = OnePoleLP(); private val cinCfLpR = OnePoleLP()
    private val cinCfDelayL = DelayLine(); private val cinCfDelayR = DelayLine()
    private var cinCfDelaySamples = 13.4f
    private val cinErDelayL = DelayLine(); private val cinErDelayR = DelayLine()
    private val cinErDampL = OnePoleLP(); private val cinErDampR = OnePoleLP()
    private val cinErBaseTaps = FloatArray(8)
    private val cinPreL = DelayLine(); private val cinPreR = DelayLine()
    private var cinPreSamples = 864f
    private val cinFdnLines = Array(4) { DelayLine() }
    private val cinFdnDamp = Array(4) { OnePoleLP() }
    private val cinFdnMudHp = Array(4) { OnePoleHP() }
    private val cinFdnBaseTaps = FloatArray(4)
    private val cinWarmL = Biquad(); private val cinWarmR = Biquad()

    private val dsVocalLp = OnePoleLP(); private val dsVocalHp = OnePoleHP()
    private val dsLowL = OnePoleLP(); private val dsLowR = OnePoleLP()
    private val dsApA = Biquad(); private val dsApB = Biquad()
    private val dsAirL = Biquad(); private val dsAirR = Biquad()
    private val dsErDelayL = DelayLine(); private val dsErDelayR = DelayLine()
    private val dsErDampL = OnePoleLP(); private val dsErDampR = OnePoleLP()
    private val dsErTaps = FloatArray(8)
    private val dsPreL = DelayLine(); private val dsPreR = DelayLine()
    private var dsPreSamples = 1344f
    private val dsFdnLines = Array(4) { DelayLine() }
    private val dsFdnDamp = Array(4) { OnePoleLP() }
    private val dsFdnHp = Array(4) { OnePoleHP() }
    private val dsFdnTaps = FloatArray(4)

    private val frameOutA = FloatArray(2); private val frameOutB = FloatArray(2)
    private val chunkIn = FloatArray(PCM_CHUNK_FRAMES * 2); private val chunkOut = FloatArray(PCM_CHUNK_FRAMES * 2)

    init { configure(48000) }

    fun configure(sampleRateHz: Int) {
        sampleRate = sampleRateHz.coerceIn(8000, 384000).toFloat()
        smoothCoeff = 1f - exp(-1f / (0.020f * sampleRate))
        limAttack = 1f - exp(-1f / (0.0005f * sampleRate))
        limRelease = 1f - exp(-1f / (0.075f * sampleRate))
        loudEnvCoeff = 1f - exp(-1f / (0.120f * sampleRate))
        loudGainCoeff = 1f - exp(-1f / (0.080f * sampleRate))

        wsLowL.setCutoff(sampleRate, 165f); wsLowR.setCutoff(sampleRate, 165f)
        wsVocalLp.setCutoff(sampleRate, 3200f); wsVocalHp.setCutoff(sampleRate, 300f)
        wsApA1.setAllpass(sampleRate, 520f, 0.7071f); wsApA2.setAllpass(sampleRate, 2350f, 0.7071f)
        wsApB1.setAllpass(sampleRate, 1180f, 0.7071f); wsApB2.setAllpass(sampleRate, 5100f, 0.7071f)
        wsSideAir.setHighShelf(sampleRate, 3800f, 3.2f, 0.7071f)
        wsSidePres.setPeaking(sampleRate, 1800f, 2.2f, 1.1f)
        val wsMicMax = (sampleRate * 0.004f).toInt() + 8
        wsMicroL.init(wsMicMax); wsMicroR.init(wsMicMax)
        wsMicroSamples = sampleRate * 0.00048f
        wsEnvAlpha = 1f - exp(-1f / (0.025f * sampleRate))

        val cfMax = (sampleRate * 0.003f).toInt() + 8
        s3dLowLpL.setLowPass(sampleRate, 140f, 0.7071f); s3dLowLpR.setLowPass(sampleRate, 140f, 0.7071f)
        s3dVocalHp.setHighPass(sampleRate, 300f, 0.7071f); s3dVocalLp.setLowPass(sampleRate, 2800f, 0.7071f)
        s3dVocalSideHp.setHighPass(sampleRate, 300f, 0.7071f); s3dVocalSideLp.setLowPass(sampleRate, 2800f, 0.7071f)
        s3dCenterPinnaPeak.setPeaking(sampleRate, 2900f, 1.15f, 1.35f)
        s3dCenterPinnaNotch.setPeaking(sampleRate, 7800f, -1.10f, 2.50f)
        s3dSpkVocalFocus.setPeaking(sampleRate, 2200f, 1.35f, 1.25f)

        s3dCohAtk = 1f - exp(-1f / (0.032f * sampleRate))
        s3dCohRel = 1f - exp(-1f / (0.095f * sampleRate))
        s3dIccSmooth = 1f - exp(-1f / (0.180f * sampleRate))
        s3dTransFastAtk = 1f - exp(-1f / (0.002f * sampleRate))
        s3dTransFastRel = 1f - exp(-1f / (0.014f * sampleRate))
        s3dTransSlow = 1f - exp(-1f / (0.045f * sampleRate))
        s3dRouteSmooth = 1f - exp(-1f / (0.015f * sampleRate))
        s3dHrirFadeStep = 1f / max(1f, 0.012f * sampleRate)

        s3dInstDecorHp.setCutoff(sampleRate, 1350f)
        s3dSideApL1.setAllpass(sampleRate, 1550f, 0.7071f); s3dSideApL2.setAllpass(sampleRate, 3400f, 0.7071f)
        s3dSideApR1.setAllpass(sampleRate, 2250f, 0.7071f); s3dSideApR2.setAllpass(sampleRate, 5100f, 0.7071f)
        s3dRearHpL.setCutoff(sampleRate, 260f); s3dRearHpR.setCutoff(sampleRate, 260f)
        s3dRearApL1.setAllpass(sampleRate, 640f, 0.7071f); s3dRearApL2.setAllpass(sampleRate, 1920f, 0.7071f)
        s3dRearApR1.setAllpass(sampleRate, 970f, 0.7071f); s3dRearApR2.setAllpass(sampleRate, 2860f, 0.7071f)

        s3dSpkApL1.setAllpass(sampleRate, 340f, 0.7071f); s3dSpkApL2.setAllpass(sampleRate, 1280f, 0.7071f)
        s3dSpkApR1.setAllpass(sampleRate, 640f, 0.7071f); s3dSpkApR2.setAllpass(sampleRate, 2450f, 0.7071f)
        s3dSpkSideBand.setPeaking(sampleRate, 1600f, 2.8f, 0.85f)
        s3dSpkSideAir.setHighShelf(sampleRate, 4600f, 2.0f, 0.7071f)
        val s3dSpkDepthMax = (sampleRate * 0.025f).toInt() + 16
        s3dSpkDepthL.init(s3dSpkDepthMax); s3dSpkDepthR.init(s3dSpkDepthMax)
        s3dSpkDepthDampL.setCutoff(sampleRate, 3600f); s3dSpkDepthDampR.setCutoff(sampleRate, 3600f)
        val s3dSpkMs = floatArrayOf(4.3f, 8.7f, 13.1f, 17.9f)
        for (i in 0 until 4) s3dSpkDepthTaps[i] = sampleRate * s3dSpkMs[i] * 0.001f

        val s3dItdMax = (sampleRate * 0.003f).toInt() + 16
        s3dItdFrontL.init(s3dItdMax); s3dItdFrontR.init(s3dItdMax)
        s3dItdSideL.init(s3dItdMax); s3dItdSideR.init(s3dItdMax)
        s3dItdRearL.init(s3dItdMax); s3dItdRearR.init(s3dItdMax)
        s3dSpkMicroL.init(s3dItdMax); s3dSpkMicroR.init(s3dItdMax)
        s3dItdFrontSamples = sampleRate * 0.00016f
        s3dItdSideSamples = sampleRate * 0.00040f
        s3dItdRearSamples = sampleRate * 0.00033f
        s3dSpkMicroBuiltIn = sampleRate * 0.00016f
        s3dSpkMicroBt = sampleRate * 0.00024f

        s3dFrontShL.setHighShelf(sampleRate, 1050f, -9.8f, 0.7071f); s3dFrontShR.setHighShelf(sampleRate, 1050f, -9.8f, 0.7071f)
        s3dFrontShLpL.setCutoff(sampleRate, 2000f); s3dFrontShLpR.setCutoff(sampleRate, 2000f)
        s3dSideShL.setHighShelf(sampleRate, 900f, -16.5f, 0.7071f); s3dSideShR.setHighShelf(sampleRate, 900f, -16.5f, 0.7071f)
        s3dSideShLpL.setCutoff(sampleRate, 1550f); s3dSideShLpR.setCutoff(sampleRate, 1550f)
        s3dRearShL.setHighShelf(sampleRate, 1050f, -14.0f, 0.7071f); s3dRearShR.setHighShelf(sampleRate, 1050f, -14.0f, 0.7071f)
        s3dRearShLpL.setCutoff(sampleRate, 1850f); s3dRearShLpR.setCutoff(sampleRate, 1850f)

        s3dFrontPeakL.setPeaking(sampleRate, 3200f, 2.8f, 1.40f); s3dFrontPeakR.setPeaking(sampleRate, 3200f, 2.8f, 1.40f)
        s3dFrontNotchL.setPeaking(sampleRate, 7800f, -4.5f, 2.60f); s3dFrontNotchR.setPeaking(sampleRate, 7800f, -4.5f, 2.60f)
        s3dSidePeakL.setPeaking(sampleRate, 4600f, 3.5f, 1.50f); s3dSidePeakR.setPeaking(sampleRate, 4600f, 3.5f, 1.50f)
        s3dSideDipL.setPeaking(sampleRate, 9200f, -3.6f, 2.30f); s3dSideDipR.setPeaking(sampleRate, 9200f, -3.6f, 2.30f)
        s3dRearShelfL.setHighShelf(sampleRate, 2200f, -6.8f, 0.7071f); s3dRearShelfR.setHighShelf(sampleRate, 2200f, -6.8f, 0.7071f)
        s3dRearDipL.setPeaking(sampleRate, 6000f, -5.8f, 2.20f); s3dRearDipR.setPeaking(sampleRate, 6000f, -5.8f, 2.20f)
        s3dRearBodyL.setPeaking(sampleRate, 1050f, 3.0f, 1.35f); s3dRearBodyR.setPeaking(sampleRate, 1050f, 3.0f, 1.35f)

        val s3dRearMax = (sampleRate * 0.016f).toInt() + 16
        s3dRearSepL.init(s3dRearMax); s3dRearSepR.init(s3dRearMax)
        s3dRearSepLSamples = sampleRate * 0.0058f; s3dRearSepRSamples = sampleRate * 0.0071f
        s3dRearAirLpL.setCutoff(sampleRate, 3400f); s3dRearAirLpR.setCutoff(sampleRate, 3400f)

        val s3dErMax = (sampleRate * 0.035f).toInt() + 16
        s3dErDelayL.init(s3dErMax); s3dErDelayR.init(s3dErMax)
        s3dErHpL.setCutoff(sampleRate, 260f); s3dErHpR.setCutoff(sampleRate, 260f)
        s3dErDampL.setCutoff(sampleRate, 2800f); s3dErDampR.setCutoff(sampleRate, 2800f)
        s3dErRearDampL.setCutoff(sampleRate, 2200f); s3dErRearDampR.setCutoff(sampleRate, 2200f)
        s3dErShadowL.setCutoff(sampleRate, 1500f); s3dErShadowR.setCutoff(sampleRate, 1500f)
        s3dErTaps[0] = sampleRate * 0.0064f
        s3dErTaps[1] = sampleRate * 0.0083f
        s3dErTaps[2] = sampleRate * 0.0119f
        s3dErTaps[3] = sampleRate * 0.0148f
        s3dErFrontItd = sampleRate * 0.00038f
        s3dErRearItd = sampleRate * 0.00050f

        val maxAlign = (sampleRate * 0.012f).toInt() + 64
        s3dSubAlignL.init(maxAlign); s3dSubAlignR.init(maxAlign)
        s3dDryAlignC.init(maxAlign); s3dDryAlignL.init(maxAlign); s3dDryAlignR.init(maxAlign)
        s3dSadieDataset?.let { ds ->
            synchronized(s3dHrirWriterLock) {
                val slot = s3dResolvedSlots[s3dHrirWriteIdx]
                slot.populateFromSadieDataset(ds, sampleRate.toInt())
                publishHrirSlot(slot)
            }
        }

        immVocalLp.setCutoff(sampleRate, 3300f); immVocalHp.setCutoff(sampleRate, 300f)
        immCfDelayL.init(cfMax); immCfDelayR.init(cfMax)
        immCfLpL.setCutoff(sampleRate, 700f); immCfLpR.setCutoff(sampleRate, 700f)
        immCfDelaySamples = sampleRate * 0.00028f
        val immErMax = (sampleRate * 0.060f).toInt() + 16
        immErDelayL.init(immErMax); immErDelayR.init(immErMax)
        immErDampL.setCutoff(sampleRate, 4900f); immErDampR.setCutoff(sampleRate, 4900f)
        val immErMs = floatArrayOf(7.1f, 11.7f, 16.3f, 21.1f, 26.3f, 31.7f, 36.9f, 42.3f)
        for (i in 0 until 8) immErBaseTaps[i] = sampleRate * immErMs[i] * 0.001f
        val immPreMax = (sampleRate * 0.025f).toInt() + 8
        immPreL.init(immPreMax); immPreR.init(immPreMax)
        immPreSamples = sampleRate * 0.011f
        val immFdnMs = floatArrayOf(19.3f, 25.7f, 32.9f, 40.1f)
        for (k in 0 until 4) {
            immFdnTaps[k] = sampleRate * immFdnMs[k] * 0.001f
            immFdnLines[k].init((immFdnTaps[k] * 1.25f).toInt() + 16)
            immFdnDamp[k].setCutoff(sampleRate, 4400f); immFdnHp[k].setCutoff(sampleRate, 210f)
        }
        immApL.setAllpass(sampleRate, 820f, 0.7071f); immApR.setAllpass(sampleRate, 1640f, 0.7071f)

        cinDlgLp.setCutoff(sampleRate, 3600f); cinDlgHp.setCutoff(sampleRate, 260f)
        cinDlgPres.setPeaking(sampleRate, 2800f, 2.6f, 1.35f); cinDlgBody.setPeaking(sampleRate, 1550f, 1.2f, 1.4f)
        cinCfLpL.setCutoff(sampleRate, 700f); cinCfLpR.setCutoff(sampleRate, 700f)
        cinCfDelayL.init(cfMax); cinCfDelayR.init(cfMax); cinCfDelaySamples = sampleRate * 0.00028f
        val cinErMax = (sampleRate * 0.080f).toInt() + 16
        cinErDelayL.init(cinErMax); cinErDelayR.init(cinErMax)
        cinErDampL.setCutoff(sampleRate, 4400f); cinErDampR.setCutoff(sampleRate, 4400f)
        val cinErMs = floatArrayOf(8.3f, 12.7f, 17.9f, 23.3f, 29.1f, 35.3f, 41.7f, 47.3f)
        for (i in 0 until 8) cinErBaseTaps[i] = sampleRate * cinErMs[i] * 0.001f
        val cinFdnMs = floatArrayOf(29.3f, 37.1f, 43.9f, 53.3f)
        for (i in 0 until 4) {
            cinFdnBaseTaps[i] = sampleRate * cinFdnMs[i] * 0.001f
            cinFdnLines[i].init((cinFdnBaseTaps[i] * 1.4f).toInt() + 16)
            cinFdnDamp[i].setCutoff(sampleRate, 3700f); cinFdnMudHp[i].setCutoff(sampleRate, 185f)
        }
        val cinPreMax = (sampleRate * 0.032f).toInt() + 8
        cinPreL.init(cinPreMax); cinPreR.init(cinPreMax); cinPreSamples = sampleRate * 0.018f
        cinWarmL.setPeaking(sampleRate, 120f, 2.6f, 0.9f); cinWarmR.setPeaking(sampleRate, 120f, 2.6f, 0.9f)

        dsVocalLp.setCutoff(sampleRate, 3300f); dsVocalHp.setCutoff(sampleRate, 300f)
        dsLowL.setCutoff(sampleRate, 155f); dsLowR.setCutoff(sampleRate, 155f)
        dsApA.setAllpass(sampleRate, 680f, 0.7071f); dsApB.setAllpass(sampleRate, 1920f, 0.7071f)
        dsAirL.setHighShelf(sampleRate, 6200f, 2.0f, 0.7071f); dsAirR.setHighShelf(sampleRate, 6200f, 2.0f, 0.7071f)
        val dsErMax = (sampleRate * 0.085f).toInt() + 16
        dsErDelayL.init(dsErMax); dsErDelayR.init(dsErMax)
        dsErDampL.setCutoff(sampleRate, 5200f); dsErDampR.setCutoff(sampleRate, 5200f)
        val dsErMs = floatArrayOf(13.7f, 19.9f, 26.3f, 33.1f, 40.7f, 48.3f, 55.9f, 63.1f)
        for (i in 0 until 8) dsErTaps[i] = sampleRate * dsErMs[i] * 0.001f
        val dsPreMax = (sampleRate * 0.045f).toInt() + 16
        dsPreL.init(dsPreMax); dsPreR.init(dsPreMax); dsPreSamples = sampleRate * 0.028f
        val dsFdnMs = floatArrayOf(41.9f, 53.7f, 67.3f, 79.7f)
        for (i in 0 until 4) {
            dsFdnTaps[i] = sampleRate * dsFdnMs[i] * 0.001f
            dsFdnLines[i].init((dsFdnTaps[i] * 1.25f).toInt() + 16)
            dsFdnDamp[i].setCutoff(sampleRate, 4200f); dsFdnHp[i].setCutoff(sampleRate, 170f)
        }
        resetState()
    }

    fun resetState() {
        dcHpL.reset(); dcHpR.reset(); bassShelfL.reset(); bassShelfR.reset(); bassMudDipL.reset(); bassMudDipR.reset()
        wsLowL.reset(); wsLowR.reset(); wsVocalLp.reset(); wsVocalHp.reset(); wsApA1.reset(); wsApA2.reset()
        wsApB1.reset(); wsApB2.reset(); wsSideAir.reset(); wsSidePres.reset(); wsMicroL.reset(); wsMicroR.reset()
        wsMidEnv = 0f; wsSideEnv = 0f
        syncPendingHrir(); s3dRtHrir[0].reset(); s3dRtHrir[1].reset(); s3dHrirFade = 1f
        s3dLowLpL.reset(); s3dLowLpR.reset(); s3dVocalHp.reset(); s3dVocalLp.reset()
        s3dVocalSideHp.reset(); s3dVocalSideLp.reset()
        s3dCenterPinnaPeak.reset(); s3dCenterPinnaNotch.reset(); s3dSpkVocalFocus.reset()
        s3dMidVEnv = 0f; s3dOutBandEnv = 0f; s3dSideVEnv = 0f; s3dVocalProbEnv = 0f
        s3dPLL = 1e-6f; s3dPRR = 1e-6f; s3dPLR = 0f
        s3dTransFastEnv = 0f; s3dTransSlowEnv = 1e-4f; s3dSpkMix = -1f
        s3dInstDecorHp.reset()
        s3dSideApL1.reset(); s3dSideApL2.reset(); s3dSideApR1.reset(); s3dSideApR2.reset()
        s3dRearHpL.reset(); s3dRearHpR.reset()
        s3dRearApL1.reset(); s3dRearApL2.reset(); s3dRearApR1.reset(); s3dRearApR2.reset()
        s3dSpkApL1.reset(); s3dSpkApL2.reset(); s3dSpkApR1.reset(); s3dSpkApR2.reset()
        s3dSpkSideBand.reset(); s3dSpkSideAir.reset(); s3dSpkDepthL.reset(); s3dSpkDepthR.reset()
        s3dSpkDepthDampL.reset(); s3dSpkDepthDampR.reset()
        s3dItdFrontL.reset(); s3dItdFrontR.reset(); s3dItdSideL.reset(); s3dItdSideR.reset()
        s3dItdRearL.reset(); s3dItdRearR.reset(); s3dSpkMicroL.reset(); s3dSpkMicroR.reset()
        s3dFrontShL.reset(); s3dFrontShR.reset(); s3dFrontShLpL.reset(); s3dFrontShLpR.reset()
        s3dSideShL.reset(); s3dSideShR.reset(); s3dSideShLpL.reset(); s3dSideShLpR.reset()
        s3dRearShL.reset(); s3dRearShR.reset(); s3dRearShLpL.reset(); s3dRearShLpR.reset()
        s3dFrontPeakL.reset(); s3dFrontPeakR.reset(); s3dFrontNotchL.reset(); s3dFrontNotchR.reset()
        s3dSidePeakL.reset(); s3dSidePeakR.reset(); s3dSideDipL.reset(); s3dSideDipR.reset()
        s3dRearShelfL.reset(); s3dRearShelfR.reset(); s3dRearDipL.reset(); s3dRearDipR.reset()
        s3dRearBodyL.reset(); s3dRearBodyR.reset()
        s3dRearSepL.reset(); s3dRearSepR.reset(); s3dRearAirLpL.reset(); s3dRearAirLpR.reset()
        s3dErDelayL.reset(); s3dErDelayR.reset(); s3dErHpL.reset(); s3dErHpR.reset()
        s3dErDampL.reset(); s3dErDampR.reset(); s3dErRearDampL.reset(); s3dErRearDampR.reset()
        s3dErShadowL.reset(); s3dErShadowR.reset()
        s3dSubAlignL.reset(); s3dSubAlignR.reset(); s3dDryAlignC.reset(); s3dDryAlignL.reset(); s3dDryAlignR.reset()
        immVocalLp.reset(); immVocalHp.reset(); immCfDelayL.reset(); immCfDelayR.reset()
        immCfLpL.reset(); immCfLpR.reset(); immErDelayL.reset(); immErDelayR.reset()
        immErDampL.reset(); immErDampR.reset(); immPreL.reset(); immPreR.reset(); immApL.reset(); immApR.reset()
        for (k in 0 until 4) { immFdnLines[k].reset(); immFdnDamp[k].reset(); immFdnHp[k].reset() }
        cinDlgLp.reset(); cinDlgHp.reset(); cinDlgPres.reset(); cinDlgBody.reset()
        cinCfLpL.reset(); cinCfLpR.reset(); cinCfDelayL.reset(); cinCfDelayR.reset()
        cinErDelayL.reset(); cinErDelayR.reset(); cinErDampL.reset(); cinErDampR.reset()
        cinPreL.reset(); cinPreR.reset(); cinWarmL.reset(); cinWarmR.reset()
        for (i in 0 until 4) { cinFdnLines[i].reset(); cinFdnDamp[i].reset(); cinFdnMudHp[i].reset() }
        dsVocalLp.reset(); dsVocalHp.reset(); dsLowL.reset(); dsLowR.reset()
        dsApA.reset(); dsApB.reset(); dsAirL.reset(); dsAirR.reset()
        dsErDelayL.reset(); dsErDelayR.reset(); dsErDampL.reset(); dsErDampR.reset(); dsPreL.reset(); dsPreR.reset()
        for (i in 0 until 4) { dsFdnLines[i].reset(); dsFdnDamp[i].reset(); dsFdnHp[i].reset() }

        limEnv = 1f; dryPowerEnv = 1e-4f; wetPowerEnv = 1e-4f; loudnessMatchGain = 1f
        curWet = if (targetEnabled) 1f else 0f
        activeMode = targetMode; prevMode = activeMode; modeBlend = 1f
        curIntensity = targetIntensity; curBass = targetBass
        lastBassDb = -999f; lastRouteProfile = -1; lastModeForBass = -1
        updateRouteAndBassFilters(curBass, targetRouteProfile, activeMode)
    }

    fun setParameters(config: SpatialAudioConfig, routeProfile: Int = ROUTE_UNKNOWN_SYSTEM) {
        val c = config.clamped()
        targetEnabled = c.enabled
        targetMode = c.mode.modeId.coerceIn(MODE_WIDE_STEREO, MODE_DEEP_SPACE)
        targetIntensity = c.spatialIntensity
        targetBass = c.bassEnhancement
        targetRouteProfile = routeProfile.coerceIn(ROUTE_WIRED_HEADPHONES, ROUTE_UNKNOWN_SYSTEM)
    }

    fun loadSadieDataset(dataset: SadieD1LoadedBinary?): Boolean {
        synchronized(s3dHrirWriterLock) {
            if (dataset == null) {
                s3dSadieDataset = null
                s3dLegacySlot.clear()
                val slot = s3dResolvedSlots[s3dHrirWriteIdx]
                slot.clear()
                measuredHrirMemoryBytes = 0L
                return publishHrirSlot(slot)
            }
            s3dSadieDataset = dataset
            s3dLegacySlot.clear()
            val slot = s3dResolvedSlots[s3dHrirWriteIdx]
            slot.populateFromSadieDataset(dataset, sampleRate.toInt())
            measuredHrirMemoryBytes = dataset.memoryUsageBytes
            return publishHrirSlot(slot)
        }
    }

    fun loadMeasuredHrir(leftIr: FloatArray?, rightIr: FloatArray?): Boolean {
        synchronized(s3dHrirWriterLock) {
            s3dSadieDataset = null
            s3dLegacySlot.setStereoPair(leftIr, rightIr)
            val slot = s3dResolvedSlots[s3dHrirWriteIdx]
            slot.populateFromLegacySlot(s3dLegacySlot, sampleRate.toInt())
            measuredHrirMemoryBytes = if (slot.valid) 28_672L else 0L
            return publishHrirSlot(slot)
        }
    }

    fun loadMultiDirectionHrir(
        azimuthsDeg: FloatArray?,
        leftIrsFlat: FloatArray?,
        rightIrsFlat: FloatArray?,
        dirCount: Int,
        tapCount: Int
    ): Boolean = loadSpatialHrirGrid(azimuthsDeg, null, leftIrsFlat, rightIrsFlat, dirCount, tapCount)

    fun loadSpatialHrirGrid(
        azimuthsDeg: FloatArray?,
        elevationsDeg: FloatArray?,
        leftIrsFlat: FloatArray?,
        rightIrsFlat: FloatArray?,
        dirCount: Int,
        tapCount: Int
    ): Boolean {
        synchronized(s3dHrirWriterLock) {
            s3dSadieDataset = null
            s3dLegacySlot.setSpatialGrid(azimuthsDeg, elevationsDeg, leftIrsFlat, rightIrsFlat, dirCount, tapCount)
            val slot = s3dResolvedSlots[s3dHrirWriteIdx]
            slot.populateFromLegacySlot(s3dLegacySlot, sampleRate.toInt())
            measuredHrirMemoryBytes = if (slot.valid) 28_672L else 0L
            return publishHrirSlot(slot)
        }
    }

    fun evaluateInterpolatedHrir(azimuthDeg: Float, outL: FloatArray, outR: FloatArray, maxTaps: Int): Int =
        evaluateInterpolatedHrir2D(azimuthDeg, 0f, outL, outR, maxTaps)

    fun evaluateInterpolatedHrir2D(azimuthDeg: Float, elevationDeg: Float, outL: FloatArray, outR: FloatArray, maxTaps: Int): Int {
        syncPendingHrir()
        val ds = s3dSadieDataset
        if (ds != null) return ds.interpolateDirection(azimuthDeg, elevationDeg, outL, outR, maxTaps, sampleRate.toInt())
        return s3dLegacySlot.interpolateDirection(azimuthDeg, elevationDeg, outL, outR, maxTaps)
    }

    private fun publishHrirSlot(slot: ResolvedHrirBankSlot): Boolean {
        val isValid = slot.valid
        val prev = s3dHrirMiddleAndDirty.getAndSet((s3dHrirWriteIdx and 0x03) or 0x04)
        s3dHrirWriteIdx = prev and 0x03
        measuredHrirDirectionCount = if (isValid) slot.dirCount else 0
        measuredHrirSampleRateHz = if (isValid) slot.sourceSampleRateHz else 0
        measuredHrirTapCount = if (isValid) slot.tapCount else 0
        measuredHrirReceiverCount = if (isValid) slot.receiverCount else 0
        hasElevationHrir = isValid && slot.hasElevation
        isSadieMeasuredActive = isValid && slot.isSadieMeasured
        hasMeasuredHrir = isValid
        return isValid
    }

    private fun syncPendingHrir() {
        if ((s3dHrirMiddleAndDirty.get() and 0x04) == 0) return
        val prev = s3dHrirMiddleAndDirty.getAndSet(s3dHrirReadIdx and 0x03)
        s3dHrirReadIdx = prev and 0x03
        val nextBank = 1 - s3dCurHrirBank
        s3dRtHrir[nextBank].applyResolvedSlot(s3dResolvedSlots[s3dHrirReadIdx])
        s3dPrevHrirBank = s3dCurHrirBank
        s3dCurHrirBank = nextBank
        s3dHrirFade = 0f
    }

    fun processFloatArray(input: FloatArray, output: FloatArray, frameCount: Int, inputChannels: Int) {
        if (frameCount <= 0 || (inputChannels != 1 && inputChannels != 2)) return
        val wantEnabled = targetEnabled
        val tgtWet = if (wantEnabled) 1f else 0f
        if (!wantEnabled && curWet < 1e-6f) {
            curWet = 0f
            if (inputChannels == 2) {
                for (i in 0 until frameCount * 2) { val v = input[i]; output[i] = if (v.isFinite()) v else 0f }
            } else {
                for (i in 0 until frameCount) { val m = if (input[i].isFinite()) input[i] else 0f; output[i * 2] = m; output[i * 2 + 1] = m }
            }
            return
        }
        val tgtMode = targetMode
        if (tgtMode != activeMode) { prevMode = activeMode; activeMode = tgtMode; modeBlend = 0f }
        val tgtIntensity = targetIntensity; val tgtBass = targetBass; val routeProfile = targetRouteProfile
        syncPendingHrir()
        if (activeMode == MODE_SURROUND_3D && wantEnabled && routeProfile != ROUTE_BUILT_IN_SPEAKER && routeProfile != ROUTE_BLUETOOTH_SPEAKER && s3dRtHrir[s3dCurHrirBank].valid) {
            s3dMeasuredConvolvedBlocks.incrementAndGet()
        }
        updateRouteAndBassFilters(curBass + (tgtBass - curBass) * min(1f, smoothCoeff * frameCount), routeProfile, activeMode)
        val s = smoothCoeff; val isMono = inputChannels == 1
        val ceiling = if (routeProfile == ROUTE_BLUETOOTH_HEADPHONES) 0.920f else if (routeProfile == ROUTE_UNKNOWN_SYSTEM) 0.944f else 0.966f
        val threshold = ceiling * 0.93f

        for (i in 0 until frameCount) {
            val dryL = sanitize(if (isMono) input[i] else input[i * 2])
            val dryR = sanitize(if (isMono) input[i] else input[i * 2 + 1])
            curWet += s * (tgtWet - curWet); curIntensity += s * (tgtIntensity - curIntensity); curBass += s * (tgtBass - curBass)
            val xL = bassMudDipL.process(bassShelfL.process(dcHpL.process(dryL)))
            val xR = bassMudDipR.process(bassShelfR.process(dcHpR.process(dryR)))
            var wetL = xL; var wetR = xR
            if (curIntensity > 1e-4f) {
                runMode(activeMode, xL, xR, isMono, routeProfile, frameOutA); wetL = frameOutA[0]; wetR = frameOutA[1]
                if (modeBlend < 0.9995f && prevMode != activeMode) {
                    runMode(prevMode, xL, xR, isMono, routeProfile, frameOutB)
                    modeBlend += s * (1f - modeBlend)
                    wetL = frameOutB[0] + modeBlend * (wetL - frameOutB[0])
                    wetR = frameOutB[1] + modeBlend * (wetR - frameOutB[1])
                } else modeBlend = 1f
            } else modeBlend = 1f

            val refPow = 0.5f * (xL * xL + xR * xR); val wetPow = 0.5f * (wetL * wetL + wetR * wetR)
            val is3dHp = activeMode == MODE_SURROUND_3D && routeProfile != ROUTE_BUILT_IN_SPEAKER && routeProfile != ROUTE_BLUETOOTH_SPEAKER
            val envC = if (is3dHp) loud3dEnvCoeff else loudEnvCoeff
            val gainC = if (is3dHp) loud3dGainCoeff else loudGainCoeff
            dryPowerEnv += envC * (refPow - dryPowerEnv); wetPowerEnv += envC * (wetPow - wetPowerEnv)
            if (dryPowerEnv > 1e-6f && wetPowerEnv > 1e-6f) {
                val loClamp = if (is3dHp) 0.80f else if (activeMode == MODE_SURROUND_3D) 0.65f else 0.78f
                val hiClamp = if (is3dHp) 1.18f else if (activeMode == MODE_SURROUND_3D) 1.28f else 1.12f
                loudnessMatchGain += gainC * (sqrt(dryPowerEnv / wetPowerEnv).coerceIn(loClamp, hiClamp) - loudnessMatchGain)
            }
            val bassHeadroom = 1f / (1f + 0.14f * curBass)
            wetL *= loudnessMatchGain * bassHeadroom; wetR *= loudnessMatchGain * bassHeadroom
            var outL = dryL + curWet * (wetL - dryL); var outR = dryR + curWet * (wetR - dryR)
            val peak = max(abs(outL), abs(outR))
            val desiredGain = if (peak > threshold) threshold / peak else 1f
            limEnv += (if (desiredGain < limEnv) limAttack else limRelease) * (desiredGain - limEnv)
            output[i * 2] = softClip(outL * limEnv, threshold, ceiling)
            output[i * 2 + 1] = softClip(outR * limEnv, threshold, ceiling)
        }
    }

    private fun runMode(mode: Int, xL: Float, xR: Float, isMono: Boolean, routeProfile: Int, out: FloatArray) {
        when (mode) {
            MODE_SURROUND_3D -> processSurround3D(xL, xR, isMono, routeProfile, out)
            MODE_IMMERSIVE -> processImmersive(xL, xR, isMono, routeProfile, out)
            MODE_CINEMA -> processCinema(xL, xR, isMono, routeProfile, out)
            MODE_DEEP_SPACE -> processDeepSpace(xL, xR, isMono, routeProfile, out)
            else -> processWideStereo(xL, xR, isMono, routeProfile, out)
        }
    }

    private fun processWideStereo(xL: Float, xR: Float, isMono: Boolean, routeProfile: Int, out: FloatArray) {
        val isSpeaker = routeProfile == ROUTE_BUILT_IN_SPEAKER || routeProfile == ROUTE_BLUETOOTH_SPEAKER
        val amt = curIntensity.coerceIn(0f, 1f)
        val lowL = wsLowL.process(xL); val lowR = wsLowR.process(xR); val hiL = xL - lowL; val hiR = xR - lowR
        val lowMid = 0.5f * (lowL + lowR); val lowSide = 0.5f * (lowL - lowR) * (1f - 0.85f * amt)
        val hiMid = 0.5f * (hiL + hiR); val hiSide = 0.5f * (hiL - hiR)
        val vocalMid = wsVocalHp.process(wsVocalLp.process(hiMid)); val nonVocalMid = hiMid - vocalMid
        wsMidEnv += wsEnvAlpha * (abs(vocalMid) - wsMidEnv); wsSideEnv += wsEnvAlpha * (abs(hiSide) - wsSideEnv)
        val centerDom = wsMidEnv / (wsMidEnv + wsSideEnv + 1e-4f)
        val decorSide = 0.5f * (wsApA2.process(wsApA1.process(nonVocalMid + hiSide * 0.45f)) - wsApB2.process(wsApB1.process(nonVocalMid - hiSide * 0.45f)))
        val sideGain = 1f + amt * 2.95f * (if (isSpeaker) 1.18f else 1f) * (1f - 0.10f * centerDom)
        val enhancedSide = wsSideAir.process(wsSidePres.process(hiSide * sideGain)) + decorSide * (if (isMono) 1.05f else 0.88f) * amt
        val keptMid = vocalMid * (1f - 0.01f * amt) + nonVocalMid * (1f - 0.24f * amt)
        val finalSide = enhancedSide / sqrt(0.95f + 0.05f * sideGain * sideGain)
        wsMicroL.push(finalSide); wsMicroR.push(-finalSide)
        val cueMix = amt * (if (isSpeaker) 0.24f else 0.20f)
        out[0] = (lowMid + lowSide) + keptMid + finalSide * (1f - cueMix) + wsMicroL.readLinear(wsMicroSamples) * cueMix
        out[1] = (lowMid - lowSide) + keptMid - finalSide * (1f - cueMix) + wsMicroR.readLinear(wsMicroSamples) * cueMix
    }

    private fun processSurround3D(xL: Float, xR: Float, isMono: Boolean, routeProfile: Int, out: FloatArray) {
        val isBuiltInSpk = routeProfile == ROUTE_BUILT_IN_SPEAKER
        val isBtSpk = routeProfile == ROUTE_BLUETOOTH_SPEAKER
        val isSpeaker = isBuiltInSpk || isBtSpk
        val isBtHp = routeProfile == ROUTE_BLUETOOTH_HEADPHONES

        val rawAmt = curIntensity.coerceIn(0f, 1f)
        val amt = rawAmt * (0.68f + 0.32f * rawAmt)

        val lowL = s3dLowLpL.process(xL); val lowR = s3dLowLpR.process(xR)
        val hiL = xL - lowL; val hiR = xR - lowR
        val lowMid = 0.5f * (lowL + lowR)
        val lowSide = 0.5f * (lowL - lowR) * (1f - (if (isSpeaker) 0.90f else 0.78f) * rawAmt)

        val hiMid = 0.5f * (hiL + hiR); val hiSide = 0.5f * (hiL - hiR)
        s3dPLL += s3dIccSmooth * (hiL * hiL - s3dPLL)
        s3dPRR += s3dIccSmooth * (hiR * hiR - s3dPRR)
        s3dPLR += s3dIccSmooth * (hiL * hiR - s3dPLR)
        val rmsL = sqrt(s3dPLL + 1e-10f)
        val rmsR = sqrt(s3dPRR + 1e-10f)
        val icc = (s3dPLR / (rmsL * rmsR + 1e-8f)).coerceIn(-1f, 1f)
        val diffuseScore = if (isMono) 0.45f else (1f - max(0f, icc)).coerceIn(0f, 1f)
        val slowStereoBal = if (isMono) 1f else (2f * min(rmsL, rmsR) / (rmsL + rmsR + 1e-6f)).coerceIn(0f, 1f)

        val detMidV = s3dVocalLp.process(s3dVocalHp.process(hiMid))
        val detOutMid = hiMid - detMidV
        val detSideV = s3dVocalSideLp.process(s3dVocalSideHp.process(hiSide))

        val aMidV = abs(detMidV); val aOutMid = abs(detOutMid); val aSideV = abs(detSideV)
        s3dMidVEnv += (if (aMidV > s3dMidVEnv) s3dCohAtk else s3dCohRel) * (aMidV - s3dMidVEnv)
        s3dOutBandEnv += (if (aOutMid > s3dOutBandEnv) s3dCohAtk else s3dCohRel) * (aOutMid - s3dOutBandEnv)
        s3dSideVEnv += (if (aSideV > s3dSideVEnv) s3dCohAtk else s3dCohRel) * (aSideV - s3dSideVEnv)

        val aMid = abs(hiMid)
        s3dTransFastEnv += (if (aMid > s3dTransFastEnv) s3dTransFastAtk else s3dTransFastRel) * (aMid - s3dTransFastEnv)
        s3dTransSlowEnv += s3dTransSlow * (aMid - s3dTransSlowEnv)
        val transRatio = ((s3dTransFastEnv / (s3dTransSlowEnv + 1e-4f) - 1.20f) / 0.90f).coerceIn(0f, 1f)

        val centerDom = s3dMidVEnv / (s3dMidVEnv + s3dSideVEnv + 1e-5f)
        val formantDom = s3dMidVEnv / (s3dMidVEnv + s3dOutBandEnv + 1e-5f)
        val centerScore = ((centerDom - 0.54f) / 0.20f).coerceIn(0f, 1f)
        val formantScore = ((formantDom - 0.36f) / 0.30f).coerceIn(0f, 1f)
        val rawVocalProb = centerScore * (0.18f + 0.82f * formantScore)
        s3dVocalProbEnv += (if (rawVocalProb > s3dVocalProbEnv) s3dCohAtk else s3dCohRel) * (rawVocalProb - s3dVocalProbEnv)

        val vocalProtect = if (isMono) 0.48f else (s3dVocalProbEnv * 0.82f).coerceIn(0f, 0.82f)
        val vocalAnchor = hiMid * vocalProtect
        val remMid = hiMid - vocalAnchor
        val centerSpatialInst = remMid

        val targetSpk = if (isSpeaker) 1f else 0f
        if (s3dSpkMix < 0f) s3dSpkMix = targetSpk else s3dSpkMix += s3dRouteSmooth * (targetSpk - s3dSpkMix)
        if (s3dSpkMix < 1e-4f) s3dSpkMix = 0f else if (s3dSpkMix > 0.9999f) s3dSpkMix = 1f

        var spkOutL = 0f; var spkOutR = 0f
        if (s3dSpkMix > 0f) {
            val spkScale = if (isBuiltInSpk) 0.92f else 1f
            val spkInst = centerSpatialInst * (1f - transRatio)
            val dL = s3dSpkApL2.process(s3dSpkApL1.process(spkInst + hiSide * 0.62f))
            val dR = s3dSpkApR2.process(s3dSpkApR1.process(spkInst - hiSide * 0.62f))
            val decorSide = 0.5f * (dL - dR)

            val sideBoost = 1f + amt * (if (isBuiltInSpk) 1.30f else 1.85f) * (1f - 0.10f * vocalProtect)
            val shapedSide = s3dSpkSideAir.process(s3dSpkSideBand.process(hiSide * sideBoost)) +
                decorSide * (if (isMono) 0.90f else 0.62f) * amt * spkScale
            val sideNorm = 1f / sqrt(0.84f + 0.16f * sideBoost * sideBoost)
            val safeSide = shapedSide * sideNorm

            s3dSpkMicroL.push(safeSide); s3dSpkMicroR.push(-safeSide)
            val microD = if (isBuiltInSpk) s3dSpkMicroBuiltIn else s3dSpkMicroBt
            val microMix = amt * (if (isBuiltInSpk) 0.18f else 0.24f)
            val widL = safeSide * (1f - microMix) + s3dSpkMicroL.readLinear(microD) * microMix
            val widR = -safeSide * (1f - microMix) + s3dSpkMicroR.readLinear(microD) * microMix

            val depthFeedL = s3dSpkDepthDampL.process(centerSpatialInst * 0.30f + safeSide * 1.05f)
            val depthFeedR = s3dSpkDepthDampR.process(centerSpatialInst * 0.30f - safeSide * 1.05f)
            s3dSpkDepthL.push(depthFeedL); s3dSpkDepthR.push(depthFeedR)
            val depL = 0.38f * s3dSpkDepthL.readLinear(s3dSpkDepthTaps[0]) -
                0.30f * s3dSpkDepthR.readLinear(s3dSpkDepthTaps[1]) +
                0.22f * s3dSpkDepthL.readLinear(s3dSpkDepthTaps[2]) -
                0.16f * s3dSpkDepthR.readLinear(s3dSpkDepthTaps[3])
            val depR = 0.38f * s3dSpkDepthR.readLinear(s3dSpkDepthTaps[0]) -
                0.30f * s3dSpkDepthL.readLinear(s3dSpkDepthTaps[1]) +
                0.22f * s3dSpkDepthR.readLinear(s3dSpkDepthTaps[2]) -
                0.16f * s3dSpkDepthL.readLinear(s3dSpkDepthTaps[3])
            val depMix = amt * (if (isBuiltInSpk) 0.48f else 0.62f)

            val focusAmt = rawAmt * (if (isBuiltInSpk) 0.72f else 0.42f)
            val focusedVocal = vocalAnchor + focusAmt * (s3dSpkVocalFocus.process(vocalAnchor) - vocalAnchor)

            spkOutL = (lowMid + lowSide) + focusedVocal + centerSpatialInst + widL + depL * depMix
            spkOutR = (lowMid - lowSide) + focusedVocal + centerSpatialInst + widR + depR * depMix
            if (s3dSpkMix >= 1f) {
                out[0] = spkOutL; out[1] = spkOutR
                return
            }
        }

        val routeScale = if (isBtHp) 0.94f else if (routeProfile == ROUTE_UNKNOWN_SYSTEM) 0.84f else 1f
        val eff = (amt * routeScale).coerceIn(0f, 1f)

        val nonVocL = remMid + hiSide
        val nonVocR = remMid - hiSide

        val corrPos = icc.coerceIn(0f, 1f)
        val widthGate = slowStereoBal * (0.20f + 0.80f * corrPos)

        val frontWidth = 1f + 0.82f * eff * widthGate
        val vFrontL = remMid + hiSide * frontWidth
        val vFrontR = remMid - hiSide * frontWidth

        val instHi = s3dInstDecorHp.process(centerSpatialInst)
        val instDecorAmt = if (isMono) 0.95f else (1f - s3dVocalProbEnv) * 0.85f * widthGate
        val instDecorL = s3dSideApL2.process(s3dSideApL1.process(instHi)) * instDecorAmt
        val instDecorR = -s3dSideApR2.process(s3dSideApR1.process(instHi)) * instDecorAmt

        val latGain = 0.68f * eff
        val latWide = 0.44f * eff * widthGate
        val vSideL = if (isMono) instDecorL * eff else nonVocL * latGain + hiSide * latWide + instDecorL * eff * 0.85f
        val vSideR = if (isMono) instDecorR * eff else nonVocR * latGain - hiSide * latWide + instDecorR * eff * 0.85f

        val rearTransGuard = 1f - 0.30f * transRatio
        val rearAmbScale = (0.36f + 0.36f * diffuseScore) * eff * rearTransGuard
        val rearSrcL = if (isMono) centerSpatialInst * 0.65f else nonVocL * 0.72f + hiSide * 0.32f * slowStereoBal + instDecorL * 0.30f
        val rearSrcR = if (isMono) -centerSpatialInst * 0.65f else nonVocR * 0.72f - hiSide * 0.32f * slowStereoBal + instDecorR * 0.30f
        val rearInL = s3dRearAirLpL.process(s3dRearHpL.process(s3dRearApL2.process(s3dRearApL1.process(rearSrcL))))
        val rearInR = s3dRearAirLpR.process(s3dRearHpR.process(s3dRearApR2.process(s3dRearApR1.process(rearSrcR))))
        s3dRearSepL.push(rearInL); s3dRearSepR.push(rearInR)
        val vRearL = s3dRearSepL.readLinear(s3dRearSepLSamples) * rearAmbScale
        val vRearR = s3dRearSepR.readLinear(s3dRearSepRSamples) * rearAmbScale

        val sideW = 0.78f; val rearW = 0.36f
        val stageNorm = 1f / sqrt(1f + (sideW * sideW * 0.40f + rearW * rearW * 0.22f) * eff * eff)

        s3dSubAlignL.push(lowMid + lowSide); s3dSubAlignR.push(lowMid - lowSide)
        s3dDryAlignC.push(vocalAnchor); s3dDryAlignL.push(nonVocL); s3dDryAlignR.push(nonVocR)

        fun renderParametric(dst: FloatArray) {
            val fIpsiL = vFrontL * (1f - 0.85f * eff) + s3dFrontNotchL.process(s3dFrontPeakL.process(vFrontL)) * (0.85f * eff)
            val fIpsiR = vFrontR * (1f - 0.85f * eff) + s3dFrontNotchR.process(s3dFrontPeakR.process(vFrontR)) * (0.85f * eff)
            s3dItdFrontL.push(s3dFrontShLpL.process(s3dFrontShL.process(vFrontL)))
            s3dItdFrontR.push(s3dFrontShLpR.process(s3dFrontShR.process(vFrontR)))
            val fContra = 0.36f * eff
            val fNorm = 1f / (1f + fContra * 0.16f)
            val binFL = (fIpsiL + fContra * s3dItdFrontR.readLinear(s3dItdFrontSamples)) * fNorm
            val binFR = (fIpsiR + fContra * s3dItdFrontL.readLinear(s3dItdFrontSamples)) * fNorm

            val sIpsiL = s3dSideDipL.process(s3dSidePeakL.process(vSideL))
            val sIpsiR = s3dSideDipR.process(s3dSidePeakR.process(vSideR))
            s3dItdSideL.push(s3dSideShLpL.process(s3dSideShL.process(vSideL)))
            s3dItdSideR.push(s3dSideShLpR.process(s3dSideShR.process(vSideR)))
            val sContra = 0.26f * eff
            val sNorm = 1f / (1f + sContra * 0.22f)
            val binSL = (sIpsiL + sContra * s3dItdSideR.readLinear(s3dItdSideSamples)) * sNorm
            val binSR = (sIpsiR + sContra * s3dItdSideL.readLinear(s3dItdSideSamples)) * sNorm

            val rIpsiL = s3dRearBodyL.process(s3dRearDipL.process(s3dRearShelfL.process(vRearL)))
            val rIpsiR = s3dRearBodyR.process(s3dRearDipR.process(s3dRearShelfR.process(vRearR)))
            s3dItdRearL.push(s3dRearShLpL.process(s3dRearShL.process(vRearL)))
            s3dItdRearR.push(s3dRearShLpR.process(s3dRearShR.process(vRearR)))
            val rContra = 0.30f * eff
            val rNorm = 1f / (1f + rContra * 0.24f)
            val binRL = (rIpsiL + rContra * s3dItdRearR.readLinear(s3dItdRearSamples)) * rNorm
            val binRR = (rIpsiR + rContra * s3dItdRearL.readLinear(s3dItdRearSamples)) * rNorm

            val vocPinna = s3dCenterPinnaNotch.process(s3dCenterPinnaPeak.process(vocalAnchor))
            val vocComp = 1f + 0.14f * eff
            val extVocal = (vocalAnchor + eff * 0.35f * (vocPinna - vocalAnchor)) * vocComp

            dst[0] = extVocal; dst[1] = extVocal
            dst[2] = (binFL + binSL * sideW + binRL * rearW) * stageNorm
            dst[3] = (binFR + binSR * sideW + binRR * rearW) * stageNorm
        }

        fun renderMeasuredBank(bank: MeasuredHrirState, dst: FloatArray) {
            bank.processSources(
                vocalAnchor, vFrontL, vFrontR, vSideL, vSideR, vRearL, vRearR,
                sideW, rearW, s3dMeasuredTmp
            )
            val hMixC = (0.18f + eff * 0.48f).coerceIn(0f, 0.68f)
            val hMixS = (0.24f + eff * 0.56f).coerceIn(0f, 0.80f)
            val vocComp = if (bank.isSadieMeasured) (1f + 0.24f * hMixC) else (1f + 0.18f * eff)
            val dC = if (bank.centerDelaySamples > 0.5f) s3dDryAlignC.readLinear(bank.centerDelaySamples) else vocalAnchor
            val dL = if (bank.frontDelayLSamples > 0.5f) s3dDryAlignL.readLinear(bank.frontDelayLSamples)
                     else if (bank.centerDelaySamples > 0.5f) s3dDryAlignL.readLinear(bank.centerDelaySamples) else nonVocL
            val dR = if (bank.frontDelayRSamples > 0.5f) s3dDryAlignR.readLinear(bank.frontDelayRSamples)
                     else if (bank.centerDelaySamples > 0.5f) s3dDryAlignR.readLinear(bank.centerDelaySamples) else nonVocR
            dst[0] = (dC * (1f - hMixC) + s3dMeasuredTmp[0] * hMixC) * vocComp
            dst[1] = (dC * (1f - hMixC) + s3dMeasuredTmp[1] * hMixC) * vocComp
            dst[2] = (dL * (1f - hMixS) + s3dMeasuredTmp[2] * hMixS) * stageNorm
            dst[3] = (dR * (1f - hMixS) + s3dMeasuredTmp[3] * hMixS) * stageNorm
        }

        val centerBinL: Float; val centerBinR: Float
        val binStageL: Float; val binStageR: Float
        val curBank = s3dRtHrir[s3dCurHrirBank]
        if (s3dHrirFade >= 1f) {
            if (curBank.valid) renderMeasuredBank(curBank, s3dBankScratchNew)
            else renderParametric(s3dBankScratchNew)
            centerBinL = s3dBankScratchNew[0]; centerBinR = s3dBankScratchNew[1]
            binStageL = s3dBankScratchNew[2]; binStageR = s3dBankScratchNew[3]
        } else {
            val prevBank = s3dRtHrir[s3dPrevHrirBank]
            if (prevBank.valid) renderMeasuredBank(prevBank, s3dBankScratchOld)
            else renderParametric(s3dBankScratchOld)

            if (curBank.valid) renderMeasuredBank(curBank, s3dBankScratchNew)
            else if (prevBank.valid) renderParametric(s3dBankScratchNew)
            else s3dBankScratchOld.copyInto(s3dBankScratchNew)

            s3dHrirFade = min(1f, s3dHrirFade + s3dHrirFadeStep)
            centerBinL = s3dBankScratchOld[0] + s3dHrirFade * (s3dBankScratchNew[0] - s3dBankScratchOld[0])
            centerBinR = s3dBankScratchOld[1] + s3dHrirFade * (s3dBankScratchNew[1] - s3dBankScratchOld[1])
            binStageL = s3dBankScratchOld[2] + s3dHrirFade * (s3dBankScratchNew[2] - s3dBankScratchOld[2])
            binStageR = s3dBankScratchOld[3] + s3dHrirFade * (s3dBankScratchNew[3] - s3dBankScratchOld[3])
        }

        val erAlign = if (curBank.valid) {
            if (curBank.frontDelayLSamples > 0.5f) 0.5f * (curBank.frontDelayLSamples + curBank.frontDelayRSamples) else curBank.centerDelaySamples
        } else 0f
        val erFeedL = s3dErDampL.process(s3dErHpL.process((vFrontL * 0.55f + vSideL * 0.45f) * (1f - 0.45f * transRatio)))
        val erFeedR = s3dErDampR.process(s3dErHpR.process((vFrontR * 0.55f + vSideR * 0.45f) * (1f - 0.45f * transRatio)))
        s3dErDelayL.push(erFeedL); s3dErDelayR.push(erFeedR)

        val flWall = s3dErDelayL.readLinear(s3dErTaps[0] + erAlign)
        val frWall = s3dErDelayR.readLinear(s3dErTaps[1] + erAlign)
        val flWallContra = s3dErShadowL.process(s3dErDelayL.readLinear(s3dErTaps[0] + erAlign + s3dErFrontItd))
        val frWallContra = s3dErShadowR.process(s3dErDelayR.readLinear(s3dErTaps[1] + erAlign + s3dErFrontItd))

        val rlWall = s3dErRearDampL.process(s3dErDelayL.readLinear(s3dErTaps[2] + erAlign))
        val rrWall = s3dErRearDampR.process(s3dErDelayR.readLinear(s3dErTaps[3] + erAlign))
        val rlWallContra = s3dErDelayL.readLinear(s3dErTaps[2] + erAlign + s3dErRearItd) * 0.25f
        val rrWallContra = s3dErDelayR.readLinear(s3dErTaps[3] + erAlign + s3dErRearItd) * 0.25f

        val erL = 0.34f * flWall + 0.14f * frWallContra - 0.22f * rlWall + 0.12f * rrWallContra
        val erR = 0.34f * frWall + 0.14f * flWallContra - 0.22f * rrWall + 0.12f * rlWallContra

        val erMix = (eff * 0.10f * slowStereoBal).coerceIn(0f, 0.11f)
        val erNorm = 1f / sqrt(1f + erMix * erMix)
        val extStageL = (binStageL + erL * erMix) * erNorm
        val extStageR = (binStageR + erR * erMix) * erNorm

        val subAlign = if (curBank.valid) {
            if (curBank.frontDelayLSamples > 0.5f) 0.5f * (curBank.centerDelaySamples + 0.5f * (curBank.frontDelayLSamples + curBank.frontDelayRSamples)) else curBank.centerDelaySamples
        } else 0f
        val subL = if (subAlign > 0.5f) s3dSubAlignL.readLinear(subAlign) else (lowMid + lowSide)
        val subR = if (subAlign > 0.5f) s3dSubAlignR.readLinear(subAlign) else (lowMid - lowSide)
        val hpOutL = subL + centerBinL + extStageL
        val hpOutR = subR + centerBinR + extStageR

        out[0] = hpOutL + s3dSpkMix * (spkOutL - hpOutL)
        out[1] = hpOutR + s3dSpkMix * (spkOutR - hpOutR)
    }

    private fun processImmersive(xL: Float, xR: Float, isMono: Boolean, routeProfile: Int, out: FloatArray) {
        val isSpeaker = routeProfile == ROUTE_BUILT_IN_SPEAKER || routeProfile == ROUTE_BLUETOOTH_SPEAKER
        val amt = curIntensity.coerceIn(0f, 1f)
        val mid = 0.5f * (xL + xR); val side = 0.5f * (xL - xR)
        val vocal = immVocalHp.process(immVocalLp.process(mid)); val nonVocalMid = mid - vocal
        val spread = 0.5f * (immApL.process(nonVocalMid + side * 0.35f) - immApR.process(nonVocalMid - side * 0.35f))
        val sideGain = 1f + amt * (if (isSpeaker) 1.35f else 1.25f)
        val expSide = (side * sideGain + spread * amt * (if (isMono) 0.65f else 0.38f)) / sqrt(0.84f + 0.16f * sideGain * sideGain)
        val directL = vocal + nonVocalMid * (1f - 0.10f * amt) + expSide
        val directR = vocal + nonVocalMid * (1f - 0.10f * amt) - expSide

        immErDelayL.push(immErDampL.process(directL - vocal * 0.20f * amt))
        immErDelayR.push(immErDampR.process(directR - vocal * 0.20f * amt))
        val erL = 0.29f * immErDelayL.readLinear(immErBaseTaps[0]) + 0.24f * immErDelayR.readLinear(immErBaseTaps[1]) - 0.19f * immErDelayL.readLinear(immErBaseTaps[2]) + 0.16f * immErDelayR.readLinear(immErBaseTaps[3]) - 0.13f * immErDelayL.readLinear(immErBaseTaps[4]) + 0.10f * immErDelayR.readLinear(immErBaseTaps[5]) - 0.08f * immErDelayL.readLinear(immErBaseTaps[6]) + 0.06f * immErDelayR.readLinear(immErBaseTaps[7])
        val erR = 0.29f * immErDelayR.readLinear(immErBaseTaps[0]) + 0.24f * immErDelayL.readLinear(immErBaseTaps[1]) - 0.19f * immErDelayR.readLinear(immErBaseTaps[2]) + 0.16f * immErDelayL.readLinear(immErBaseTaps[3]) - 0.13f * immErDelayR.readLinear(immErBaseTaps[4]) + 0.10f * immErDelayL.readLinear(immErBaseTaps[5]) - 0.08f * immErDelayR.readLinear(immErBaseTaps[6]) + 0.06f * immErDelayL.readLinear(immErBaseTaps[7])

        immPreL.push(directL - vocal * 0.28f * amt); immPreR.push(directR - vocal * 0.28f * amt)
        val pdL = immPreL.readLinear(immPreSamples); val pdR = immPreR.readLinear(immPreSamples)
        val d0 = immFdnHp[0].process(immFdnDamp[0].process(immFdnLines[0].readLinear(immFdnTaps[0])))
        val d1 = immFdnHp[1].process(immFdnDamp[1].process(immFdnLines[1].readLinear(immFdnTaps[1])))
        val d2 = immFdnHp[2].process(immFdnDamp[2].process(immFdnLines[2].readLinear(immFdnTaps[2])))
        val d3 = immFdnHp[3].process(immFdnDamp[3].process(immFdnLines[3].readLinear(immFdnTaps[3])))
        val h0 = 0.5f * (d0 + d1 + d2 + d3); val h1 = 0.5f * (d0 - d1 + d2 - d3)
        val h2 = 0.5f * (d0 + d1 - d2 - d3); val h3 = 0.5f * (d0 - d1 - d2 + d3)
        val fb = if (isSpeaker) 0.44f else 0.46f + 0.12f * amt; val inGain = 0.54f
        immFdnLines[0].push(sanitize(h0 * fb + pdL * inGain)); immFdnLines[1].push(sanitize(h1 * fb + pdR * inGain))
        immFdnLines[2].push(sanitize(h2 * fb + (pdL - pdR) * 0.60f * inGain)); immFdnLines[3].push(sanitize(h3 * fb + (pdL + pdR) * 0.60f * inGain))
        val diffL = 0.72f * (d0 + d2 - 0.36f * d1); val diffR = 0.72f * (d1 - d2 + 0.36f * d3)

        val routeScale = if (isSpeaker) 0.86f else 1f
        val erMix = (amt * 0.46f * routeScale).coerceIn(0f, 0.52f)
        val diffMix = (amt * (if (isMono) 0.46f else 0.40f) * routeScale).coerceIn(0f, 0.48f)
        val envNorm = 1f / sqrt(1f + erMix * erMix + diffMix * diffMix)
        val sL = (directL + erL * erMix + diffL * diffMix) * envNorm; val sR = (directR + erR * erMix + diffR * diffMix) * envNorm
        immCfDelayL.push(immCfLpL.process(sL)); immCfDelayR.push(immCfLpR.process(sR))
        val cfRoute = if (isSpeaker) 0f else if (routeProfile == ROUTE_UNKNOWN_SYSTEM) 0.50f else 1f
        val cfAmt = amt * 0.16f * cfRoute; val cfNorm = 1f / (1f + cfAmt * 0.58f)
        out[0] = (sL + cfAmt * immCfDelayR.readLinear(immCfDelaySamples)) * cfNorm
        out[1] = (sR + cfAmt * immCfDelayL.readLinear(immCfDelaySamples)) * cfNorm
    }

    private fun processCinema(xL: Float, xR: Float, isMono: Boolean, routeProfile: Int, out: FloatArray) {
        val isBuiltInSpeaker = routeProfile == ROUTE_BUILT_IN_SPEAKER
        val isAnySpeaker = isBuiltInSpeaker || routeProfile == ROUTE_BLUETOOTH_SPEAKER
        val amt = curIntensity.coerceIn(0f, 1f)
        val mid = 0.5f * (xL + xR); val side = 0.5f * (xL - xR)
        val rawDialogue = cinDlgHp.process(cinDlgLp.process(mid))
        val dialogue = rawDialogue + amt * 0.72f * (cinDlgBody.process(cinDlgPres.process(rawDialogue)) - rawDialogue)
        val musicMid = mid - rawDialogue
        val widthGain = 1f + amt * (if (isAnySpeaker) 1.32f else 1.22f)
        val stageNorm = 1f / sqrt(0.80f + 0.20f * widthGain * widthGain)
        val frontL = (dialogue * (1f + 0.14f * amt) + musicMid * (1f - 0.10f * amt) + side * widthGain) * stageNorm
        val frontR = (dialogue * (1f + 0.14f * amt) + musicMid * (1f - 0.10f * amt) - side * widthGain) * stageNorm

        cinErDelayL.push(cinErDampL.process(frontL - dialogue * 0.25f * amt)); cinErDelayR.push(cinErDampR.process(frontR - dialogue * 0.25f * amt))
        val erL = 0.29f * cinErDelayL.readLinear(cinErBaseTaps[0]) + 0.24f * cinErDelayR.readLinear(cinErBaseTaps[1]) - 0.19f * cinErDelayL.readLinear(cinErBaseTaps[2]) + 0.16f * cinErDelayR.readLinear(cinErBaseTaps[3]) - 0.13f * cinErDelayL.readLinear(cinErBaseTaps[4]) + 0.10f * cinErDelayR.readLinear(cinErBaseTaps[5]) - 0.08f * cinErDelayL.readLinear(cinErBaseTaps[6]) + 0.06f * cinErDelayR.readLinear(cinErBaseTaps[7])
        val erR = 0.29f * cinErDelayR.readLinear(cinErBaseTaps[0]) + 0.24f * cinErDelayL.readLinear(cinErBaseTaps[1]) - 0.19f * cinErDelayR.readLinear(cinErBaseTaps[2]) + 0.16f * cinErDelayL.readLinear(cinErBaseTaps[3]) - 0.13f * cinErDelayR.readLinear(cinErBaseTaps[4]) + 0.10f * cinErDelayL.readLinear(cinErBaseTaps[5]) - 0.08f * cinErDelayR.readLinear(cinErBaseTaps[6]) + 0.06f * cinErDelayL.readLinear(cinErBaseTaps[7])

        cinPreL.push(frontL - dialogue * 0.30f * amt); cinPreR.push(frontR - dialogue * 0.30f * amt)
        val pdL = cinPreL.readLinear(cinPreSamples); val pdR = cinPreR.readLinear(cinPreSamples)
        val d0 = cinFdnMudHp[0].process(cinFdnDamp[0].process(cinFdnLines[0].readLinear(cinFdnBaseTaps[0])))
        val d1 = cinFdnMudHp[1].process(cinFdnDamp[1].process(cinFdnLines[1].readLinear(cinFdnBaseTaps[1])))
        val d2 = cinFdnMudHp[2].process(cinFdnDamp[2].process(cinFdnLines[2].readLinear(cinFdnBaseTaps[2])))
        val d3 = cinFdnMudHp[3].process(cinFdnDamp[3].process(cinFdnLines[3].readLinear(cinFdnBaseTaps[3])))
        val h0 = 0.5f * (d0 + d1 + d2 + d3); val h1 = 0.5f * (d0 - d1 + d2 - d3)
        val h2 = 0.5f * (d0 + d1 - d2 - d3); val h3 = 0.5f * (d0 - d1 - d2 + d3)
        val fb = if (isBuiltInSpeaker) 0.48f else 0.50f + 0.16f * amt; val inGain = 0.58f
        cinFdnLines[0].push(sanitize(h0 * fb + pdL * inGain)); cinFdnLines[1].push(sanitize(h1 * fb + pdR * inGain))
        cinFdnLines[2].push(sanitize(h2 * fb + (pdL - pdR) * 0.62f * inGain)); cinFdnLines[3].push(sanitize(h3 * fb + (pdL + pdR) * 0.62f * inGain))
        val revL = 0.74f * (d0 + d2 - d1 * 0.38f); val revR = 0.74f * (d1 - d2 + d3 * 0.38f)

        val routeAmbScale = if (isBuiltInSpeaker) 0.78f else if (routeProfile == ROUTE_BLUETOOTH_HEADPHONES) 0.90f else 1f
        val erMix = (amt * 0.46f * routeAmbScale).coerceIn(0f, 0.50f)
        val revMix = ((amt * 0.48f + if (isMono) 0.12f * amt else 0f) * routeAmbScale).coerceIn(0f, 0.54f)
        val directKeep = 1f / sqrt(1f + erMix * erMix + revMix * revMix * 1.15f)
        val rawCL = frontL * directKeep + erL * erMix + revL * revMix
        val rawCR = frontR * directKeep + erR * erMix + revR * revMix
        val warmL = rawCL + amt * (cinWarmL.process(rawCL) - rawCL); val warmR = rawCR + amt * (cinWarmR.process(rawCR) - rawCR)
        cinCfDelayL.push(cinCfLpL.process(warmL)); cinCfDelayR.push(cinCfLpR.process(warmR))
        val cfRoute = if (isAnySpeaker) 0f else if (routeProfile == ROUTE_UNKNOWN_SYSTEM) 0.50f else 1f
        val cfAmt = amt * 0.16f * cfRoute; val cfNorm = 1f / (1f + cfAmt * 0.60f)
        out[0] = (warmL + cfAmt * cinCfDelayR.readLinear(cinCfDelaySamples)) * cfNorm
        out[1] = (warmR + cfAmt * cinCfDelayL.readLinear(cinCfDelaySamples)) * cfNorm
    }

    // PRESERVED 100% UNCHANGED FROM V31!
    private fun processDeepSpace(xL: Float, xR: Float, isMono: Boolean, routeProfile: Int, out: FloatArray) {
        val isBuiltInSpeaker = routeProfile == ROUTE_BUILT_IN_SPEAKER
        val amt = curIntensity.coerceIn(0f, 1f)
        val lowL = dsLowL.process(xL); val lowR = dsLowR.process(xR); val hiL = xL - lowL; val hiR = xR - lowR
        val lowMid = 0.5f * (lowL + lowR); val lowSide = 0.5f * (lowL - lowR) * (1f - 0.75f * amt)
        val hiMid = 0.5f * (hiL + hiR); val hiSide = 0.5f * (hiL - hiR)
        val vocal = dsVocalHp.process(dsVocalLp.process(hiMid)); val nonVocalMid = hiMid - vocal
        val decor = 0.5f * (dsApA.process(nonVocalMid + hiSide * 0.4f) - dsApB.process(nonVocalMid - hiSide * 0.4f))
        val sideGain = 1f + amt * 1.45f
        val expSide = (hiSide * sideGain + decor * amt * (if (isMono) 0.72f else 0.46f)) / sqrt(0.84f + 0.16f * sideGain * sideGain)
        val coreL = (lowMid + lowSide) + vocal + nonVocalMid * (1f - 0.12f * amt) + expSide
        val coreR = (lowMid - lowSide) + vocal + nonVocalMid * (1f - 0.12f * amt) - expSide

        dsErDelayL.push(dsErDampL.process(coreL)); dsErDelayR.push(dsErDampR.process(coreR))
        val erL = 0.27f * dsErDelayL.readLinear(dsErTaps[0]) + 0.23f * dsErDelayR.readLinear(dsErTaps[1]) - 0.19f * dsErDelayL.readLinear(dsErTaps[2]) + 0.16f * dsErDelayR.readLinear(dsErTaps[3]) - 0.13f * dsErDelayL.readLinear(dsErTaps[4]) + 0.11f * dsErDelayR.readLinear(dsErTaps[5]) - 0.09f * dsErDelayL.readLinear(dsErTaps[6]) + 0.07f * dsErDelayR.readLinear(dsErTaps[7])
        val erR = 0.27f * dsErDelayR.readLinear(dsErTaps[0]) + 0.23f * dsErDelayL.readLinear(dsErTaps[1]) - 0.19f * dsErDelayR.readLinear(dsErTaps[2]) + 0.16f * dsErDelayL.readLinear(dsErTaps[3]) - 0.13f * dsErDelayR.readLinear(dsErTaps[4]) + 0.11f * dsErDelayL.readLinear(dsErTaps[5]) - 0.09f * dsErDelayR.readLinear(dsErTaps[6]) + 0.07f * dsErDelayL.readLinear(dsErTaps[7])

        dsPreL.push(coreL); dsPreR.push(coreR)
        val pdL = dsPreL.readLinear(dsPreSamples); val pdR = dsPreR.readLinear(dsPreSamples)
        val d0 = dsFdnHp[0].process(dsFdnDamp[0].process(dsFdnLines[0].readLinear(dsFdnTaps[0])))
        val d1 = dsFdnHp[1].process(dsFdnDamp[1].process(dsFdnLines[1].readLinear(dsFdnTaps[1])))
        val d2 = dsFdnHp[2].process(dsFdnDamp[2].process(dsFdnLines[2].readLinear(dsFdnTaps[2])))
        val d3 = dsFdnHp[3].process(dsFdnDamp[3].process(dsFdnLines[3].readLinear(dsFdnTaps[3])))
        val h0 = 0.5f * (d0 + d1 + d2 + d3); val h1 = 0.5f * (d0 - d1 + d2 - d3)
        val h2 = 0.5f * (d0 + d1 - d2 - d3); val h3 = 0.5f * (d0 - d1 - d2 + d3)
        val fb = if (isBuiltInSpeaker) 0.48f + 0.12f * amt else 0.58f + 0.20f * amt; val inGain = 0.55f
        dsFdnLines[0].push(sanitize(h0 * fb + pdL * inGain)); dsFdnLines[1].push(sanitize(h1 * fb + pdR * inGain))
        dsFdnLines[2].push(sanitize(h2 * fb + (pdL - pdR) * 0.65f * inGain)); dsFdnLines[3].push(sanitize(h3 * fb + (pdL + pdR) * 0.65f * inGain))
        val haloL = dsAirL.process(0.75f * (d0 + d2 - 0.42f * d1)); val haloR = dsAirR.process(0.75f * (d1 - d2 + 0.42f * d3))

        val routeScale = if (isBuiltInSpeaker) 0.78f else 1f
        val erMix = (amt * 0.36f * routeScale).coerceIn(0f, 0.42f)
        val revMix = (amt * (if (isMono) 0.66f else 0.58f) * routeScale).coerceIn(0f, 0.68f)
        val directKeep = 1f / sqrt(1f + erMix * erMix + revMix * revMix * 1.10f)
        out[0] = coreL * directKeep + erL * erMix + haloL * revMix
        out[1] = coreR * directKeep + erR * erMix + haloR * revMix
    }

    fun processFloatBuffer(inputBuffer: ByteBuffer, outputBuffer: ByteBuffer, frameCount: Int, inputChannels: Int) {
        if (frameCount <= 0 || (inputChannels != 1 && inputChannels != 2)) return
        var basePos = inputBuffer.position(); var remaining = frameCount
        while (remaining > 0) {
            val chunk = min(remaining, PCM_CHUNK_FRAMES)
            for (i in 0 until chunk * inputChannels) chunkIn[i] = inputBuffer.getFloat(basePos + i * 4)
            processFloatArray(chunkIn, chunkOut, chunk, inputChannels)
            for (i in 0 until chunk * 2) outputBuffer.putFloat(chunkOut[i])
            basePos += chunk * inputChannels * 4; remaining -= chunk
        }
    }

    fun processPcm16Buffer(inputBuffer: ByteBuffer, outputBuffer: ByteBuffer, frameCount: Int, inputChannels: Int) {
        if (frameCount <= 0 || (inputChannels != 1 && inputChannels != 2)) return
        var basePos = inputBuffer.position(); var remaining = frameCount; val inv = 1f / 32768f
        while (remaining > 0) {
            val chunk = min(remaining, PCM_CHUNK_FRAMES)
            for (i in 0 until chunk * inputChannels) chunkIn[i] = inputBuffer.getShort(basePos + i * 2).toFloat() * inv
            processFloatArray(chunkIn, chunkOut, chunk, inputChannels)
            for (i in 0 until chunk * 2) outputBuffer.putShort((chunkOut[i].coerceIn(-1f, 1f) * 32767f).roundToInt().coerceIn(-32768, 32767).toShort())
            basePos += chunk * inputChannels * 2; remaining -= chunk
        }
    }

    fun processPcm16ToFloatBuffer(inputBuffer: ByteBuffer, outputBuffer: ByteBuffer, frameCount: Int, inputChannels: Int) {
        if (frameCount <= 0 || (inputChannels != 1 && inputChannels != 2)) return
        var basePos = inputBuffer.position(); var remaining = frameCount; val inv = 1f / 32768f
        while (remaining > 0) {
            val chunk = min(remaining, PCM_CHUNK_FRAMES)
            for (i in 0 until chunk * inputChannels) chunkIn[i] = inputBuffer.getShort(basePos + i * 2).toFloat() * inv
            processFloatArray(chunkIn, chunkOut, chunk, inputChannels)
            for (i in 0 until chunk * 2) outputBuffer.putFloat(chunkOut[i])
            basePos += chunk * inputChannels * 2; remaining -= chunk
        }
    }

    fun processFloatToPcm16Buffer(inputBuffer: ByteBuffer, outputBuffer: ByteBuffer, frameCount: Int, inputChannels: Int) {
        if (frameCount <= 0 || (inputChannels != 1 && inputChannels != 2)) return
        var basePos = inputBuffer.position(); var remaining = frameCount
        while (remaining > 0) {
            val chunk = min(remaining, PCM_CHUNK_FRAMES)
            for (i in 0 until chunk * inputChannels) chunkIn[i] = inputBuffer.getFloat(basePos + i * 4)
            processFloatArray(chunkIn, chunkOut, chunk, inputChannels)
            for (i in 0 until chunk * 2) {
                val safe = if (chunkOut[i].isFinite()) chunkOut[i].coerceIn(-1f, 1f) else 0f
                outputBuffer.putShort((safe * 32767f).roundToInt().coerceIn(-32768, 32767).toShort())
            }
            basePos += chunk * inputChannels * 4; remaining -= chunk
        }
    }

    private fun updateRouteAndBassFilters(bassAmount: Float, routeProfile: Int, mode: Int) {
        val isBuiltInSpeaker = routeProfile == ROUTE_BUILT_IN_SPEAKER
        val isBtSpeaker = routeProfile == ROUTE_BLUETOOTH_SPEAKER
        val isUnknown = routeProfile == ROUTE_UNKNOWN_SYSTEM
        val isCinemaOrDeep = mode == MODE_CINEMA || mode == MODE_DEEP_SPACE
        if (routeProfile != lastRouteProfile || mode != lastModeForBass) {
            val hpHz = if (isBuiltInSpeaker) 58f else if (isBtSpeaker) 42f else if (isUnknown) 35f else 28f
            dcHpL.setHighPass(sampleRate, hpHz, 0.7071f); dcHpR.setHighPass(sampleRate, hpHz, 0.7071f)
            lastRouteProfile = routeProfile; lastModeForBass = mode; lastBassDb = -999f
        }
        val shelfHz = if (isBuiltInSpeaker) 115f else if (isCinemaOrDeep) 95f else 105f
        val maxDb = if (isBuiltInSpeaker) 4.2f else if (isUnknown) (if (isCinemaOrDeep) 6.8f else 5.8f) else if (isCinemaOrDeep) 8.2f else 7.0f
        val amt = bassAmount.coerceIn(0f, 1f); val targetDb = amt * maxDb
        if (abs(targetDb - lastBassDb) >= 0.05f) {
            bassShelfL.setLowShelf(sampleRate, shelfHz, targetDb, 0.72f); bassShelfR.setLowShelf(sampleRate, shelfHz, targetDb, 0.72f)
            bassMudDipL.setPeaking(sampleRate, 250f, -1.6f * amt, 1.15f); bassMudDipR.setPeaking(sampleRate, 250f, -1.6f * amt, 1.15f)
            lastBassDb = targetDb
        }
    }

    companion object {
        const val PCM_CHUNK_FRAMES = 512
        const val MAX_HRIR_TAPS = 256
        const val MAX_HRIR_DIRECTIONS = 24
        const val MODE_WIDE_STEREO = 0
        const val MODE_SURROUND_3D = 1
        const val MODE_IMMERSIVE = 2
        const val MODE_CINEMA = 3
        const val MODE_DEEP_SPACE = 4
        const val ROUTE_WIRED_HEADPHONES = 0
        const val ROUTE_BLUETOOTH_HEADPHONES = 1
        const val ROUTE_BUILT_IN_SPEAKER = 2
        const val ROUTE_BLUETOOTH_SPEAKER = 3
        const val ROUTE_UNKNOWN_SYSTEM = 4
        private fun sanitize(s: Float): Float = if (!s.isFinite() || abs(s) < 1e-24f) 0f else s
        private fun softClip(raw: Float, knee: Float, ceiling: Float): Float {
            val x = sanitize(raw); val ax = abs(x)
            if (ax <= knee) return x
            val span = max(ceiling - knee, 0.01f)
            val shaped = knee + span * tanh(((ax - knee) / span).toDouble()).toFloat()
            return if (x >= 0f) shaped else -shaped
        }
    }
}
