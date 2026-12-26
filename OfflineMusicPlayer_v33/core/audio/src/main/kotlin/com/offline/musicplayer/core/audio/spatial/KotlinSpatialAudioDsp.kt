package com.offline.musicplayer.core.audio.spatial

import java.nio.ByteBuffer
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tanh

/**
 * Pure-Kotlin 1:1 mirror of the V31 native C++17 `SpatialAudioDspEngine` (`spatial_audio_dsp.h`):
 *   - Real-time lock-free SignalAnalyzer (L/R correlation, Mid/Side, dual-mono, transients, 3-band balance)
 *   - Mode 0: Wide Stereo (correlation-managed 4-zone M/S, vocal anchor, mono-safe decorrelation)
 *   - Mode 1: 3D Surround (Virtual 5.0 binaural ITD/ILD, Front/Rear pinna cues, 6-tap room ER, 256-tap partitioned HRIR)
 *   - Mode 2: Immersive Cinema (Dialogue L/C/R stage, 8-tap room ER, 4-ch Hadamard FDN hall)
 *   - Mode 3: Deep Space (PCM-adaptive spatial depth, dual-mono bloom, transient-preserving reflections & diffuse FDN)
 *   - 4x Oversampled Inter-Sample True-Peak Limiter (8-sample lookahead) + fixed 512-frame zero-alloc chunking
 */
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
        var alpha = 0.2f
        var state = 0f
        fun setCutoff(sampleRate: Float, cutoffHz: Float) {
            val sr = max(sampleRate, 8000f)
            val fc = cutoffHz.coerceIn(20f, sr * 0.45f)
            alpha = 1f - exp((-2.0 * PI * fc / sr).toFloat())
        }
        fun reset() { state = 0f }
        fun process(x: Float): Float {
            state = sanitize(state + alpha * (x - state))
            return state
        }
    }

    private class OnePoleHP {
        val lp = OnePoleLP()
        fun setCutoff(sampleRate: Float, cutoffHz: Float) = lp.setCutoff(sampleRate, cutoffHz)
        fun reset() = lp.reset()
        fun process(x: Float): Float = x - lp.process(x)
    }

    private class DelayLine {
        var buf = FloatArray(64)
        var mask = 63
        var writeIdx = 0
        fun init(maxSamples: Int) {
            var size = 64
            while (size < maxSamples + 8) size = size shl 1
            buf = FloatArray(size)
            mask = size - 1
            writeIdx = 0
        }
        fun reset() { buf.fill(0f); writeIdx = 0 }
        fun push(x: Float) {
            buf[writeIdx] = x
            writeIdx = (writeIdx + 1) and mask
        }
        fun readLinear(delaySamples: Float): Float {
            val d = delaySamples.coerceIn(0f, (mask - 2).toFloat())
            val dInt = d.toInt()
            val frac = d - dInt
            val i0 = (writeIdx - 1 - dInt) and mask
            val i1 = (i0 - 1) and mask
            return buf[i0] + frac * (buf[i1] - buf[i0])
        }
    }

    private class PartitionedFirConvolver {
        val coeffs = FloatArray(256)
        val ring = FloatArray(256)
        var activePartitions = 0
        var tapCount = 0
        var writeIdx = 0

        fun reset() { ring.fill(0f); writeIdx = 0 }
        fun setImpulse(ir: FloatArray?) {
            coeffs.fill(0f)
            if (ir == null || ir.isEmpty()) {
                tapCount = 0
                activePartitions = 0
                reset()
                return
            }
            tapCount = min(ir.size, 256)
            for (i in 0 until tapCount) coeffs[i] = sanitize(ir[i])
            activePartitions = (tapCount + 63) / 64
            reset()
        }

        fun process(x: Float): Float {
            if (tapCount <= 0) return x
            ring[writeIdx] = x
            var acc = 0f
            for (p in 0 until activePartitions) {
                val base = p * 64
                val end = min(base + 64, tapCount)
                var partAcc = 0f
                for (k in base until end) {
                    partAcc += coeffs[k] * ring[(writeIdx - k) and 255]
                }
                acc += partAcc
            }
            writeIdx = (writeIdx + 1) and 255
            return sanitize(acc)
        }
    }

    private class SignalAnalyzer {
        var corrAlpha = 0.0003f; var fastEnvAlpha = 0.007f; var slowEnvAlpha = 0.0004f; var bandAlpha = 0.0002f
        val lowLp = OnePoleLP(); val highLp = OnePoleLP()
        var powL = 1e-5f; var powR = 1e-5f; var crossLR = 0.75e-5f
        var powMid = 1e-5f; var powSide = 1e-6f
        var fastEnv = 1e-4f; var slowEnv = 1e-4f
        var powLow = 1e-5f; var powMidBand = 1e-5f; var powHigh = 1e-5f

        var correlation = 0.75f
        var sideRatio = 0.25f
        var dualMonoFactor = 0f
        var transientActivity = 0f
        var lowBandRatio = 0.33f
        var compressionFactor = 0f
        var peakDecayAlpha = 0.00013f
        var peakHoldEnv = 1e-4f

        fun configure(sr: Float) {
            corrAlpha = 1f - exp(-1f / (0.085f * sr))
            fastEnvAlpha = 1f - exp(-1f / (0.003f * sr))
            slowEnvAlpha = 1f - exp(-1f / (0.055f * sr))
            bandAlpha = 1f - exp(-1f / (0.100f * sr))
            peakDecayAlpha = 1f - exp(-1f / (0.160f * sr))
            lowLp.setCutoff(sr, 200f)
            highLp.setCutoff(sr, 3200f)
            reset()
        }

        fun reset() {
            lowLp.reset(); highLp.reset()
            powL = 1e-5f; powR = 1e-5f; crossLR = 0.75e-5f
            powMid = 1e-5f; powSide = 1e-6f
            fastEnv = 1e-4f; slowEnv = 1e-4f; peakHoldEnv = 1e-4f
            powLow = 1e-5f; powMidBand = 1e-5f; powHigh = 1e-5f
            correlation = 0.75f; sideRatio = 0.25f; dualMonoFactor = 0f; transientActivity = 0f; lowBandRatio = 0.33f; compressionFactor = 0f
        }

        fun analyze(xL: Float, xR: Float, isMonoInput: Boolean) {
            val mid = 0.5f * (xL + xR)
            val side = 0.5f * (xL - xR)
            powL += corrAlpha * (xL * xL - powL)
            powR += corrAlpha * (xR * xR - powR)
            crossLR += corrAlpha * (xL * xR - crossLR)
            powMid += corrAlpha * (mid * mid - powMid)
            powSide += corrAlpha * (side * side - powSide)

            val denom = sqrt(max(powL * powR, 1e-12f))
            val corr = if (isMonoInput) 1f else (crossLR / denom).coerceIn(-1f, 1f)
            val rmsM = sqrt(max(powMid, 1e-12f))
            val rmsS = sqrt(max(powSide, 1e-12f))
            val sRatio = if (isMonoInput) 0f else (rmsS / (rmsM + rmsS + 1e-6f)).coerceIn(0f, 1f)

            val corrMono = ((corr - 0.86f) / 0.13f).coerceIn(0f, 1f)
            val sideMono = ((0.14f - sRatio) / 0.12f).coerceIn(0f, 1f)
            val dualMono = if (isMonoInput) 1f else max(corrMono, sideMono)

            val instAbs = 0.5f * (abs(xL) + abs(xR))
            fastEnv += fastEnvAlpha * (instAbs - fastEnv)
            slowEnv += slowEnvAlpha * (instAbs - slowEnv)
            val trans = (((fastEnv - slowEnv) / (slowEnv + 0.015f)) * 1.4f).coerceIn(0f, 1f)

            val low = lowLp.process(mid)
            val notHigh = highLp.process(mid)
            val midBand = notHigh - low
            val high = mid - notHigh
            powLow += bandAlpha * (low * low - powLow)
            powMidBand += bandAlpha * (midBand * midBand - powMidBand)
            powHigh += bandAlpha * (high * high - powHigh)
            val bandTot = powLow + powMidBand + powHigh + 1e-10f

            correlation = corr
            sideRatio = sRatio
            dualMonoFactor = dualMono
            transientActivity = trans
            val instPeak = max(abs(xL), abs(xR))
            peakHoldEnv = if (instPeak > peakHoldEnv) instPeak else peakHoldEnv + peakDecayAlpha * (instPeak - peakHoldEnv)
            val rmsTot = sqrt(max(0.5f * (powL + powR), 1e-10f))
            val crest = peakHoldEnv / max(rmsTot, 1e-4f)
            compressionFactor = ((4.6f - crest) / 2.6f).coerceIn(0f, 1f)
            lowBandRatio = powLow / bandTot
        }
    }

    private class SpatialTruePeakLimiter {
        private val delayL = FloatArray(16)
        private val delayR = FloatArray(16)
        private val peakRing = FloatArray(TRUE_PEAK_LOOKAHEAD_SAMPLES)
        private val hL = FloatArray(8)
        private val hR = FloatArray(8)
        private var writeIdx = 0
        private var peakRingIdx = 0
        private var attackCoeff = 0.2f
        private var releaseCoeff = 0.00025f
        private var holdSamples = 192
        private var holdCounter = 0
        private var gainEnv = 1f

        fun configure(sr: Float) {
            val s = max(sr, 8000f)
            attackCoeff = 1f - exp(-1f / (0.00010f * s))
            releaseCoeff = 1f - exp(-1f / (0.085f * s))
            holdSamples = max(8, (s * 0.004f).toInt())
            reset()
        }

        fun reset() {
            delayL.fill(0f); delayR.fill(0f); peakRing.fill(0f)
            writeIdx = 0; peakRingIdx = 0; gainEnv = 1f; holdCounter = 0
        }

        fun processStereoSample(inL: Float, inR: Float, hardCeiling: Float, out: FloatArray) {
            delayL[writeIdx] = sanitize(inL)
            delayR[writeIdx] = sanitize(inR)

            for (m in 0 until 8) {
                val idx = (writeIdx - m) and 15
                hL[m] = delayL[idx]
                hR[m] = delayR[idx]
            }

            val tpNow = max(detectChannel4x(hL), detectChannel4x(hR))
            peakRing[peakRingIdx] = tpNow
            peakRingIdx = (peakRingIdx + 1) % TRUE_PEAK_LOOKAHEAD_SAMPLES

            var windowPeak = tpNow
            for (i in 0 until TRUE_PEAK_LOOKAHEAD_SAMPLES) {
                if (peakRing[i] > windowPeak) windowPeak = peakRing[i]
            }

            val targetCeiling = hardCeiling * 0.975f
            val softKneeStart = hardCeiling * 0.962f
            val desiredGain = if (windowPeak > targetCeiling) targetCeiling / windowPeak else 1f
            if (desiredGain < gainEnv) {
                gainEnv += attackCoeff * (desiredGain - gainEnv)
                holdCounter = holdSamples
            } else if (holdCounter > 0) {
                holdCounter--
            } else {
                gainEnv += releaseCoeff * (desiredGain - gainEnv)
            }

            val outIdx = (writeIdx - TRUE_PEAK_LOOKAHEAD_SAMPLES) and 15
            val dL = delayL[outIdx] * gainEnv
            val dR = delayR[outIdx] * gainEnv
            writeIdx = (writeIdx + 1) and 15

            out[0] = softKnee(dL, softKneeStart, hardCeiling)
            out[1] = softKnee(dR, softKneeStart, hardCeiling)
        }

        companion object {
            private val PHASE1 = floatArrayOf(
                -0.0058264f, +0.0401948f, -0.1398249f, +0.8902301f,
                +0.2743742f, -0.0767304f, +0.0181583f, -0.0005757f
            )
            private val PHASE2 = floatArrayOf(
                -0.0034509f, +0.0391804f, -0.1462624f, +0.6105329f,
                +0.6105329f, -0.1462624f, +0.0391804f, -0.0034509f
            )
            private val PHASE3 = floatArrayOf(
                -0.0005757f, +0.0181583f, -0.0767304f, +0.2743742f,
                +0.8902301f, -0.1398249f, +0.0401948f, -0.0058264f
            )

            fun measureStereoTruePeak4x(stereo: FloatArray, frameCount: Int, startFrame: Int = 0): Float {
                if (frameCount <= startFrame) return 0f
                val hL = FloatArray(8); val hR = FloatArray(8)
                var maxTp = 0f
                for (n in max(startFrame, 8) until frameCount) {
                    for (m in 0 until 8) {
                        hL[m] = stereo[(n - m) * 2]
                        hR[m] = stereo[(n - m) * 2 + 1]
                    }
                    maxTp = max(maxTp, max(detectChannel4x(hL), detectChannel4x(hR)))
                }
                return maxTp
            }

            private fun detectChannel4x(h: FloatArray): Float {
                var tp = abs(h[3])
                var p1 = 0f; var p2 = 0f; var p3 = 0f
                for (m in 0 until 8) {
                    val x = h[m]
                    p1 += PHASE1[m] * x; p2 += PHASE2[m] * x; p3 += PHASE3[m] * x
                }
                tp = max(tp, abs(p1)); tp = max(tp, abs(p2)); tp = max(tp, abs(p3))
                return tp
            }

            private fun softKnee(raw: Float, knee: Float, ceiling: Float): Float {
                val x = sanitize(raw)
                val ax = abs(x)
                if (ax <= knee) return x
                val span = max(ceiling - knee, 0.01f)
                val excess = (ax - knee) / span
                val shaped = knee + span * tanh(excess.toDouble()).toFloat()
                return if (x >= 0f) shaped else -shaped
            }
        }
    }

    private var sampleRate = 48000f
    private var smoothCoeff = 0.001f
    private var loudEnvCoeff = 0.0002f
    private var loudGainCoeff = 0.0003f
    private var dryPowerEnv = 1e-4f
    private var wetPowerEnv = 1e-4f
    private var loudnessMatchGain = 1f

    @Volatile private var targetEnabled = false
    @Volatile private var targetMode = MODE_WIDE_STEREO
    @Volatile private var targetIntensity = 0.45f
    @Volatile private var targetWidth = 0.48f
    @Volatile private var targetDepth = 0.25f
    @Volatile private var targetFrontRear = 0.40f
    @Volatile private var targetRoomSize = 0.25f
    @Volatile private var targetEarlyRefl = 0.20f
    @Volatile private var targetBass = 0.20f
    @Volatile private var targetCrossfeed = 0.32f
    @Volatile private var targetRouteProfile = ROUTE_UNKNOWN_SYSTEM

    private var activeMode = MODE_WIDE_STEREO
    private var prevMode = MODE_WIDE_STEREO
    private var modeBlend = 1f

    private var curWet = 0f
    private var curIntensity = 0.45f
    private var curWidth = 0.48f
    private var curDepth = 0.25f
    private var curFrontRear = 0.40f
    private var curRoomSize = 0.25f
    private var curEarlyRefl = 0.20f
    private var curBass = 0.20f
    private var curCrossfeed = 0.32f

    private var lastBassDb = -999f
    private var lastRouteProfile = -1
    private var lastModeForBass = -1

    private val dcHpL = Biquad(); private val dcHpR = Biquad()
    private val bassShelfL = Biquad(); private val bassShelfR = Biquad()
    private val analyzer = SignalAnalyzer()
    private val truePeakLimiter = SpatialTruePeakLimiter()

    // Mode 0: Wide Stereo
    private val wsLowL = OnePoleLP(); private val wsLowR = OnePoleLP()
    private val wsVocalLp = OnePoleLP(); private val wsVocalHp = OnePoleHP()
    private val wsSidePres = Biquad(); private val wsSideAir = Biquad()
    private val wsApA1 = Biquad(); private val wsApA2 = Biquad()
    private val wsApB1 = Biquad(); private val wsApB2 = Biquad()
    private val wsShimL = DelayLine(); private val wsShimR = DelayLine()
    private var wsShimSamples = 13.4f
    private val wsCfLpL = OnePoleLP(); private val wsCfLpR = OnePoleLP()
    private val wsCfDelayL = DelayLine(); private val wsCfDelayR = DelayLine()
    private var wsCfDelaySamples = 12.5f

    // Mode 1: 3D Surround (Virtual 5.0 Binaural)
    @Volatile var hasMeasuredHrir: Boolean = false
        private set
    private val s3dIrL = PartitionedFirConvolver(); private val s3dIrR = PartitionedFirConvolver()
    private val s3dLowL = OnePoleLP(); private val s3dLowR = OnePoleLP()
    private val s3dVocalLp = OnePoleLP(); private val s3dVocalHp = OnePoleHP()
    private val s3dApA1 = Biquad(); private val s3dApA2 = Biquad()
    private val s3dApB1 = Biquad(); private val s3dApB2 = Biquad()
    private val s3dFrontItdL = DelayLine(); private val s3dFrontItdR = DelayLine()
    private val s3dSurrItdL = DelayLine(); private val s3dSurrItdR = DelayLine()
    private val s3dSurrPreL = DelayLine(); private val s3dSurrPreR = DelayLine()
    private val s3dFrontShL = OnePoleLP(); private val s3dFrontShR = OnePoleLP()
    private val s3dSurrShL = OnePoleLP(); private val s3dSurrShR = OnePoleLP()
    private val s3dCenterPeak = Biquad()
    private val s3dFrontPeakL = Biquad(); private val s3dFrontPeakR = Biquad()
    private val s3dFrontNotchL = Biquad(); private val s3dFrontNotchR = Biquad()
    private val s3dRearShelfL = Biquad(); private val s3dRearShelfR = Biquad()
    private val s3dRearResL = Biquad(); private val s3dRearResR = Biquad()
    private val s3dRearNotchL = Biquad(); private val s3dRearNotchR = Biquad()
    private val s3dErDelayL = DelayLine(); private val s3dErDelayR = DelayLine()
    private val s3dErDampL = OnePoleLP(); private val s3dErDampR = OnePoleLP()
    private val s3dErMudHpL = OnePoleHP(); private val s3dErMudHpR = OnePoleHP()
    private val s3dErTapsL = FloatArray(6); private val s3dErTapsR = FloatArray(6)
    private val s3dCfLpL = OnePoleLP(); private val s3dCfLpR = OnePoleLP()
    private val s3dCfDelayL = DelayLine(); private val s3dCfDelayR = DelayLine()
    private var s3dFrontItdSamples = 14.9f; private var s3dSurrItdSamples = 29.8f
    private var s3dSurrPreLSamples = 374f; private var s3dSurrPreRSamples = 451f
    private var s3dCfDelaySamples = 13.4f

    // Mode 2: Immersive Cinema
    private val cinDlgLp = OnePoleLP(); private val cinDlgHp = OnePoleHP()
    private val cinCfLpL = OnePoleLP(); private val cinCfLpR = OnePoleLP()
    private val cinCfDelayL = DelayLine(); private val cinCfDelayR = DelayLine()
    private var cinCfDelaySamples = 14.4f
    private val cinErDelayL = DelayLine(); private val cinErDelayR = DelayLine()
    private val cinErDampL = OnePoleLP(); private val cinErDampR = OnePoleLP()
    private val cinErBaseTaps = FloatArray(8)
    private val cinPreL = DelayLine(); private val cinPreR = DelayLine()
    private var cinPreBase = 672f
    private val cinFdnLines = Array(4) { DelayLine() }
    private val cinFdnDamp = Array(4) { OnePoleLP() }
    private val cinFdnMudHp = Array(4) { OnePoleHP() }
    private val cinFdnBaseTaps = FloatArray(4)
    private val cinAirL = Biquad(); private val cinAirR = Biquad()

    // Mode 3: Deep Space (Adaptive)
    private val dsLowL = OnePoleLP(); private val dsLowR = OnePoleLP()
    private val dsVocalLp = OnePoleLP(); private val dsVocalHp = OnePoleHP()
    private val dsApA1 = Biquad(); private val dsApA2 = Biquad()
    private val dsApB1 = Biquad(); private val dsApB2 = Biquad()
    private val dsFrontPres = Biquad()
    private val dsDepthShelfL = Biquad(); private val dsDepthShelfR = Biquad()
    private val dsAirL = Biquad(); private val dsAirR = Biquad()
    private val dsItdL = DelayLine(); private val dsItdR = DelayLine()
    private val dsItdShL = OnePoleLP(); private val dsItdShR = OnePoleLP()
    private var dsItdSamples = 20.1f
    private val dsErL = DelayLine(); private val dsErR = DelayLine()
    private val dsErDampL = OnePoleLP(); private val dsErDampR = OnePoleLP()
    private val dsErHpL = OnePoleHP(); private val dsErHpR = OnePoleHP()
    private val dsErTapsL = FloatArray(6); private val dsErTapsR = FloatArray(6)
    private val dsPreL = DelayLine(); private val dsPreR = DelayLine()
    private var dsPreBase = 528f
    private val dsFdnLines = Array(4) { DelayLine() }
    private val dsFdnDamp = Array(4) { OnePoleLP() }
    private val dsFdnHp = Array(4) { OnePoleHP() }
    private val dsFdnTaps = FloatArray(4)

    private val frameOutA = FloatArray(2)
    private val frameOutB = FloatArray(2)
    private val limOutScratch = FloatArray(2)
    private val chunkIn = FloatArray(PCM_CHUNK_FRAMES * 2)
    private val chunkOut = FloatArray(PCM_CHUNK_FRAMES * 2)

    init {
        configure(48000)
    }

    fun configure(sampleRateHz: Int) {
        sampleRate = sampleRateHz.coerceIn(8000, 384000).toFloat()
        smoothCoeff = 1f - exp(-1f / (0.020f * sampleRate))
        loudEnvCoeff = 1f - exp(-1f / (0.120f * sampleRate))
        loudGainCoeff = 1f - exp(-1f / (0.080f * sampleRate))

        analyzer.configure(sampleRate)
        truePeakLimiter.configure(sampleRate)

        // Mode 0: Wide Stereo
        wsLowL.setCutoff(sampleRate, 150f); wsLowR.setCutoff(sampleRate, 150f)
        wsVocalLp.setCutoff(sampleRate, 3000f); wsVocalHp.setCutoff(sampleRate, 300f)
        wsSidePres.setPeaking(sampleRate, 2200f, 1.8f, 0.9f)
        wsSideAir.setHighShelf(sampleRate, 4800f, 2.5f, 0.7071f)
        wsApA1.setAllpass(sampleRate, 480f, 0.7071f); wsApA2.setAllpass(sampleRate, 2150f, 0.7071f)
        wsApB1.setAllpass(sampleRate, 1050f, 0.7071f); wsApB2.setAllpass(sampleRate, 4600f, 0.7071f)
        val wsSmall = (sampleRate * 0.002f).toInt() + 8
        wsShimL.init(wsSmall); wsShimR.init(wsSmall); wsShimSamples = sampleRate * 0.00028f
        wsCfLpL.setCutoff(sampleRate, 650f); wsCfLpR.setCutoff(sampleRate, 650f)
        wsCfDelayL.init(wsSmall); wsCfDelayR.init(wsSmall); wsCfDelaySamples = sampleRate * 0.00026f

        // Mode 1: 3D Surround
        s3dLowL.setCutoff(sampleRate, 150f); s3dLowR.setCutoff(sampleRate, 150f)
        s3dVocalLp.setCutoff(sampleRate, 3000f); s3dVocalHp.setCutoff(sampleRate, 280f)
        s3dApA1.setAllpass(sampleRate, 410f, 0.7071f); s3dApA2.setAllpass(sampleRate, 1920f, 0.7071f)
        s3dApB1.setAllpass(sampleRate, 890f, 0.7071f); s3dApB2.setAllpass(sampleRate, 4150f, 0.7071f)
        val s3dMaxItd = (sampleRate * 0.030f).toInt() + 16
        s3dFrontItdL.init(s3dMaxItd); s3dFrontItdR.init(s3dMaxItd)
        s3dSurrItdL.init(s3dMaxItd); s3dSurrItdR.init(s3dMaxItd)
        s3dSurrPreL.init(s3dMaxItd); s3dSurrPreR.init(s3dMaxItd)
        s3dFrontShL.setCutoff(sampleRate, 1500f); s3dFrontShR.setCutoff(sampleRate, 1500f)
        s3dSurrShL.setCutoff(sampleRate, 1050f); s3dSurrShR.setCutoff(sampleRate, 1050f)
        s3dCenterPeak.setPeaking(sampleRate, 3100f, 2.2f, 1.3f)
        s3dFrontPeakL.setPeaking(sampleRate, 3300f, 3.0f, 1.25f); s3dFrontPeakR.setPeaking(sampleRate, 3300f, 3.0f, 1.25f)
        s3dFrontNotchL.setPeaking(sampleRate, 7800f, -3.6f, 2.0f); s3dFrontNotchR.setPeaking(sampleRate, 7800f, -3.6f, 2.0f)
        s3dRearShelfL.setHighShelf(sampleRate, 2200f, -6.5f, 0.7071f); s3dRearShelfR.setHighShelf(sampleRate, 2200f, -6.5f, 0.7071f)
        s3dRearResL.setPeaking(sampleRate, 1250f, 2.6f, 1.4f); s3dRearResR.setPeaking(sampleRate, 1250f, 2.6f, 1.4f)
        s3dRearNotchL.setPeaking(sampleRate, 4800f, -4.5f, 2.2f); s3dRearNotchR.setPeaking(sampleRate, 4800f, -4.5f, 2.2f)
        s3dFrontItdSamples = sampleRate * 0.000310f
        s3dSurrItdSamples = sampleRate * 0.000620f
        s3dSurrPreLSamples = sampleRate * 0.0078f
        s3dSurrPreRSamples = sampleRate * 0.0094f
        val s3dMaxEr = (sampleRate * 0.065f).toInt() + 16
        s3dErDelayL.init(s3dMaxEr); s3dErDelayR.init(s3dMaxEr)
        s3dErDampL.setCutoff(sampleRate, 4500f); s3dErDampR.setCutoff(sampleRate, 4500f)
        s3dErMudHpL.setCutoff(sampleRate, 175f); s3dErMudHpR.setCutoff(sampleRate, 175f)
        val erLMs = floatArrayOf(5.3f, 8.9f, 13.7f, 18.1f, 22.9f, 27.3f)
        val erRMs = floatArrayOf(6.1f, 10.3f, 14.9f, 19.7f, 24.1f, 28.9f)
        for (i in 0 until 6) {
            s3dErTapsL[i] = sampleRate * erLMs[i] * 0.001f
            s3dErTapsR[i] = sampleRate * erRMs[i] * 0.001f
        }
        s3dCfLpL.setCutoff(sampleRate, 600f); s3dCfLpR.setCutoff(sampleRate, 600f)
        s3dCfDelayL.init(wsSmall); s3dCfDelayR.init(wsSmall); s3dCfDelaySamples = sampleRate * 0.00028f

        // Mode 2: Immersive Cinema
        cinDlgLp.setCutoff(sampleRate, 3400f); cinDlgHp.setCutoff(sampleRate, 280f)
        cinCfLpL.setCutoff(sampleRate, 700f); cinCfLpR.setCutoff(sampleRate, 700f)
        val cinCfMax = (sampleRate * 0.003f).toInt() + 8
        cinCfDelayL.init(cinCfMax); cinCfDelayR.init(cinCfMax); cinCfDelaySamples = sampleRate * 0.00030f
        val cinErMax = (sampleRate * 0.095f).toInt() + 16
        cinErDelayL.init(cinErMax); cinErDelayR.init(cinErMax)
        cinErDampL.setCutoff(sampleRate, 4400f); cinErDampR.setCutoff(sampleRate, 4400f)
        val cinErMs = floatArrayOf(7.9f, 12.3f, 17.1f, 22.7f, 28.3f, 34.7f, 40.9f, 46.7f)
        for (i in 0 until 8) cinErBaseTaps[i] = sampleRate * cinErMs[i] * 0.001f
        val cinFdnMs = floatArrayOf(29.3f, 37.1f, 43.9f, 53.3f)
        for (i in 0 until 4) {
            cinFdnBaseTaps[i] = sampleRate * cinFdnMs[i] * 0.001f
            cinFdnLines[i].init((cinFdnBaseTaps[i] * 1.6f).toInt() + 16)
            cinFdnDamp[i].setCutoff(sampleRate, 3600f)
            cinFdnMudHp[i].setCutoff(sampleRate, 190f)
        }
        val cinPreMax = (sampleRate * 0.035f).toInt() + 8
        cinPreL.init(cinPreMax); cinPreR.init(cinPreMax); cinPreBase = sampleRate * 0.014f
        cinAirL.setPeaking(sampleRate, 130f, 2.4f, 0.9f); cinAirR.setPeaking(sampleRate, 130f, 2.4f, 0.9f)

        // Mode 3: Deep Space
        dsLowL.setCutoff(sampleRate, 150f); dsLowR.setCutoff(sampleRate, 150f)
        dsVocalLp.setCutoff(sampleRate, 3000f); dsVocalHp.setCutoff(sampleRate, 280f)
        dsApA1.setAllpass(sampleRate, 370f, 0.7071f); dsApA2.setAllpass(sampleRate, 1780f, 0.7071f)
        dsApB1.setAllpass(sampleRate, 820f, 0.7071f); dsApB2.setAllpass(sampleRate, 3900f, 0.7071f)
        dsFrontPres.setPeaking(sampleRate, 2900f, 1.8f, 1.3f)
        dsDepthShelfL.setHighShelf(sampleRate, 3800f, -2.6f, 0.7071f); dsDepthShelfR.setHighShelf(sampleRate, 3800f, -2.6f, 0.7071f)
        dsAirL.setHighShelf(sampleRate, 8200f, 1.8f, 0.7071f); dsAirR.setHighShelf(sampleRate, 8200f, 1.8f, 0.7071f)
        val dsItdMax = (sampleRate * 0.004f).toInt() + 8
        dsItdL.init(dsItdMax); dsItdR.init(dsItdMax); dsItdSamples = sampleRate * 0.00042f
        dsItdShL.setCutoff(sampleRate, 1800f); dsItdShR.setCutoff(sampleRate, 1800f)
        val dsErMax = (sampleRate * 0.080f).toInt() + 16
        dsErL.init(dsErMax); dsErR.init(dsErMax)
        dsErDampL.setCutoff(sampleRate, 4800f); dsErDampR.setCutoff(sampleRate, 4800f)
        dsErHpL.setCutoff(sampleRate, 200f); dsErHpR.setCutoff(sampleRate, 200f)
        val dsErLMs = floatArrayOf(6.3f, 11.7f, 17.3f, 22.9f, 28.7f, 34.3f)
        val dsErRMs = floatArrayOf(7.1f, 12.9f, 18.7f, 24.7f, 30.3f, 36.1f)
        for (i in 0 until 6) {
            dsErTapsL[i] = sampleRate * dsErLMs[i] * 0.001f
            dsErTapsR[i] = sampleRate * dsErRMs[i] * 0.001f
        }
        val dsPreMax = (sampleRate * 0.032f).toInt() + 8
        dsPreL.init(dsPreMax); dsPreR.init(dsPreMax); dsPreBase = sampleRate * 0.011f
        val dsFdnMs = floatArrayOf(31.7f, 41.3f, 52.1f, 64.7f)
        for (k in 0 until 4) {
            dsFdnTaps[k] = sampleRate * dsFdnMs[k] * 0.001f
            dsFdnLines[k].init((dsFdnTaps[k] * 1.55f).toInt() + 16)
            dsFdnDamp[k].setCutoff(sampleRate, 4200f)
            dsFdnHp[k].setCutoff(sampleRate, 220f)
        }

        resetState()
    }

    fun onTrackTransition() {
        resetDelayAndFilterMemory()
        truePeakLimiter.reset()
    }

    private fun resetDelayAndFilterMemory() {
        dcHpL.reset(); dcHpR.reset(); bassShelfL.reset(); bassShelfR.reset()
        wsLowL.reset(); wsLowR.reset(); wsVocalLp.reset(); wsVocalHp.reset()
        wsSidePres.reset(); wsSideAir.reset()
        wsApA1.reset(); wsApA2.reset(); wsApB1.reset(); wsApB2.reset()
        wsShimL.reset(); wsShimR.reset(); wsCfLpL.reset(); wsCfLpR.reset(); wsCfDelayL.reset(); wsCfDelayR.reset()

        s3dIrL.reset(); s3dIrR.reset()
        s3dLowL.reset(); s3dLowR.reset(); s3dVocalLp.reset(); s3dVocalHp.reset()
        s3dApA1.reset(); s3dApA2.reset(); s3dApB1.reset(); s3dApB2.reset()
        s3dFrontItdL.reset(); s3dFrontItdR.reset(); s3dSurrItdL.reset(); s3dSurrItdR.reset()
        s3dSurrPreL.reset(); s3dSurrPreR.reset(); s3dFrontShL.reset(); s3dFrontShR.reset()
        s3dSurrShL.reset(); s3dSurrShR.reset(); s3dCenterPeak.reset()
        s3dFrontPeakL.reset(); s3dFrontPeakR.reset(); s3dFrontNotchL.reset(); s3dFrontNotchR.reset()
        s3dRearShelfL.reset(); s3dRearShelfR.reset(); s3dRearResL.reset(); s3dRearResR.reset()
        s3dRearNotchL.reset(); s3dRearNotchR.reset()
        s3dErDelayL.reset(); s3dErDelayR.reset(); s3dErDampL.reset(); s3dErDampR.reset()
        s3dErMudHpL.reset(); s3dErMudHpR.reset()
        s3dCfLpL.reset(); s3dCfLpR.reset(); s3dCfDelayL.reset(); s3dCfDelayR.reset()

        cinDlgLp.reset(); cinDlgHp.reset(); cinCfLpL.reset(); cinCfLpR.reset()
        cinCfDelayL.reset(); cinCfDelayR.reset(); cinErDelayL.reset(); cinErDelayR.reset()
        cinErDampL.reset(); cinErDampR.reset(); cinPreL.reset(); cinPreR.reset()
        cinAirL.reset(); cinAirR.reset()
        for (i in 0 until 4) { cinFdnLines[i].reset(); cinFdnDamp[i].reset(); cinFdnMudHp[i].reset() }

        dsLowL.reset(); dsLowR.reset(); dsVocalLp.reset(); dsVocalHp.reset()
        dsApA1.reset(); dsApA2.reset(); dsApB1.reset(); dsApB2.reset()
        dsFrontPres.reset(); dsDepthShelfL.reset(); dsDepthShelfR.reset(); dsAirL.reset(); dsAirR.reset()
        dsItdL.reset(); dsItdR.reset(); dsItdShL.reset(); dsItdShR.reset()
        dsErL.reset(); dsErR.reset(); dsErDampL.reset(); dsErDampR.reset(); dsErHpL.reset(); dsErHpR.reset()
        dsPreL.reset(); dsPreR.reset()
        for (i in 0 until 4) { dsFdnLines[i].reset(); dsFdnDamp[i].reset(); dsFdnHp[i].reset() }
    }

    fun resetState() {
        resetDelayAndFilterMemory()
        analyzer.reset()
        truePeakLimiter.reset()
        dryPowerEnv = 1e-4f
        wetPowerEnv = 1e-4f
        loudnessMatchGain = 1f

        curWet = if (targetEnabled) 1f else 0f
        activeMode = targetMode
        prevMode = activeMode
        modeBlend = 1f

        curIntensity = targetIntensity
        curWidth = targetWidth
        curDepth = targetDepth
        curFrontRear = targetFrontRear
        curRoomSize = targetRoomSize
        curEarlyRefl = targetEarlyRefl
        curBass = targetBass
        curCrossfeed = targetCrossfeed
        lastBassDb = -999f
        lastRouteProfile = -1
        lastModeForBass = -1
        updateRouteAndBassFilters(curBass, targetRouteProfile, activeMode)
    }

    fun setParameters(config: SpatialAudioConfig, routeProfile: Int = ROUTE_UNKNOWN_SYSTEM) {
        val c = config.clamped()
        targetEnabled = c.enabled
        targetMode = c.mode.modeId.coerceIn(MODE_WIDE_STEREO, MODE_DEEP_SPACE)
        targetIntensity = c.spatialIntensity
        targetWidth = c.stereoWidth
        targetDepth = c.surroundDepth
        targetFrontRear = c.frontRearPosition
        targetRoomSize = c.roomSize
        targetEarlyRefl = c.earlyReflection
        targetBass = c.bassEnhancement
        targetCrossfeed = c.crossfeed
        targetRouteProfile = routeProfile.coerceIn(ROUTE_WIRED_HEADPHONES, ROUTE_UNKNOWN_SYSTEM)
    }

    fun loadMeasuredHrir(leftIr: FloatArray?, rightIr: FloatArray?): Boolean {
        if (leftIr != null && rightIr != null && leftIr.isNotEmpty() && rightIr.isNotEmpty()) {
            s3dIrL.setImpulse(leftIr)
            s3dIrR.setImpulse(rightIr)
            hasMeasuredHrir = true
        } else {
            s3dIrL.setImpulse(null)
            s3dIrR.setImpulse(null)
            hasMeasuredHrir = false
        }
        return hasMeasuredHrir
    }

    fun processFloatArray(input: FloatArray, output: FloatArray, frameCount: Int, inputChannels: Int) {
        if (frameCount <= 0 || (inputChannels != 1 && inputChannels != 2)) return
        val wantEnabled = targetEnabled
        val tgtWet = if (wantEnabled) 1f else 0f

        if (!wantEnabled && curWet < 1e-6f) {
            curWet = 0f
            if (inputChannels == 2) {
                input.copyInto(output, 0, 0, frameCount * 2)
            } else {
                for (i in 0 until frameCount) {
                    val m = input[i]
                    output[i * 2] = m
                    output[i * 2 + 1] = m
                }
            }
            return
        }

        val tgtMode = targetMode
        if (tgtMode != activeMode) {
            prevMode = activeMode
            activeMode = tgtMode
            modeBlend = 0f
        }

        val tgtIntensity = targetIntensity
        val tgtWidth = targetWidth
        val tgtDepth = targetDepth
        val tgtFrontRear = targetFrontRear
        val tgtRoomSize = targetRoomSize
        val tgtEarlyRefl = targetEarlyRefl
        val tgtBass = targetBass
        val tgtCrossfeed = targetCrossfeed
        val routeProfile = targetRouteProfile

        val nextBass = curBass + (tgtBass - curBass) * min(1f, smoothCoeff * frameCount)
        updateRouteAndBassFilters(nextBass, routeProfile, activeMode)

        val s = smoothCoeff
        val isMono = inputChannels == 1
        val ceiling = if (routeProfile == ROUTE_BLUETOOTH_HEADPHONES) 0.920f else if (routeProfile == ROUTE_UNKNOWN_SYSTEM) 0.944f else 0.966f

        for (i in 0 until frameCount) {
            val dryL = sanitize(if (isMono) input[i] else input[i * 2])
            val dryR = sanitize(if (isMono) input[i] else input[i * 2 + 1])

            curWet += s * (tgtWet - curWet)
            curIntensity += s * (tgtIntensity - curIntensity)
            curWidth += s * (tgtWidth - curWidth)
            curDepth += s * (tgtDepth - curDepth)
            curFrontRear += s * (tgtFrontRear - curFrontRear)
            curRoomSize += s * (tgtRoomSize - curRoomSize)
            curEarlyRefl += s * (tgtEarlyRefl - curEarlyRefl)
            curBass += s * (tgtBass - curBass)
            curCrossfeed += s * (tgtCrossfeed - curCrossfeed)

            val xL = bassShelfL.process(dcHpL.process(dryL))
            val xR = bassShelfR.process(dcHpR.process(dryR))

            analyzer.analyze(dryL, dryR, isMono)

            runMode(activeMode, xL, xR, routeProfile, frameOutA)
            var wetL = frameOutA[0]
            var wetR = frameOutA[1]

            if (modeBlend < 0.9995f && prevMode != activeMode) {
                runMode(prevMode, xL, xR, routeProfile, frameOutB)
                modeBlend += s * (1f - modeBlend)
                wetL = frameOutB[0] + modeBlend * (wetL - frameOutB[0])
                wetR = frameOutB[1] + modeBlend * (wetR - frameOutB[1])
            } else {
                modeBlend = 1f
            }

            val dryPow = 0.5f * (dryL * dryL + dryR * dryR)
            val wetPow = 0.5f * (wetL * wetL + wetR * wetR)
            dryPowerEnv += loudEnvCoeff * (dryPow - dryPowerEnv)
            wetPowerEnv += loudEnvCoeff * (wetPow - wetPowerEnv)
            if (dryPowerEnv > 1e-6f && wetPowerEnv > 1e-6f) {
                val targetMatch = sqrt(dryPowerEnv / wetPowerEnv).coerceIn(0.70f, 1.22f)
                loudnessMatchGain += loudGainCoeff * (targetMatch - loudnessMatchGain)
            }
            wetL *= loudnessMatchGain
            wetR *= loudnessMatchGain

            val preLimL = dryL + curWet * (wetL - dryL)
            val preLimR = dryR + curWet * (wetR - dryR)
            truePeakLimiter.processStereoSample(preLimL, preLimR, ceiling, limOutScratch)
            output[i * 2] = limOutScratch[0]
            output[i * 2 + 1] = limOutScratch[1]
        }
    }

    private fun runMode(mode: Int, xL: Float, xR: Float, routeProfile: Int, out: FloatArray) {
        when (mode) {
            MODE_SURROUND_3D -> processSurround3D(xL, xR, routeProfile, out)
            MODE_IMMERSIVE_CINEMA -> processCinema(xL, xR, routeProfile, out)
            MODE_DEEP_SPACE -> processDeepSpace(xL, xR, routeProfile, out)
            else -> processWideStereo(xL, xR, routeProfile, out)
        }
    }

    private fun processWideStereo(xL: Float, xR: Float, routeProfile: Int, out: FloatArray) {
        val isSpeaker = routeProfile == ROUTE_BUILT_IN_SPEAKER || routeProfile == ROUTE_BLUETOOTH_SPEAKER
        val lowL = wsLowL.process(xL); val lowR = wsLowR.process(xR)
        val hiL = xL - lowL; val hiR = xR - lowR
        val lowMid = 0.5f * (lowL + lowR)
        val lowSide = 0.5f * (lowL - lowR) * (1f - 0.78f * curIntensity.coerceIn(0f, 1f))
        val hiMid = 0.5f * (hiL + hiR); val hiSide = 0.5f * (hiL - hiR)
        val vocalMid = wsVocalHp.process(wsVocalLp.process(hiMid))
        val nonVocalMid = hiMid - vocalMid

        val corrGuard = ((analyzer.correlation - 0.05f) / 0.55f).coerceIn(0.15f, 1f)
        val narrowAssist = (0.42f + 0.78f * analyzer.dualMonoFactor + (0.28f - analyzer.sideRatio) * 1.0f).coerceIn(0.30f, 1.45f)
        val effInt = curIntensity.coerceIn(0f, 1f)
        val effWidth = (curWidth * if (isSpeaker) 1.12f else 1f).coerceIn(0f, 1.12f)

        val sideGain = 1f + effWidth * (1.35f + 1.25f * effInt) * corrGuard
        val vocalDecFeed = 0.22f + 0.50f * analyzer.dualMonoFactor
        val decA = wsApA2.process(wsApA1.process(nonVocalMid + vocalMid * vocalDecFeed + hiSide * 0.25f))
        val decB = wsApB2.process(wsApB1.process(nonVocalMid + vocalMid * vocalDecFeed - hiSide * 0.25f))
        val decorSide = 0.5f * (decA - decB)
        val decorAmt = (0.46f * narrowAssist) * effWidth * (0.18f + 0.82f * effInt)

        val rawSide = hiSide * sideGain + decorSide * decorAmt
        val shapedSide = rawSide * (1f - 0.65f * effInt) + wsSideAir.process(wsSidePres.process(rawSide)) * (0.65f * effInt)
        val sideNorm = 1f / sqrt(0.86f + 0.14f * sideGain * sideGain)
        val cleanSide = shapedSide * sideNorm

        wsShimL.push(cleanSide); wsShimR.push(-cleanSide)
        val shimAmt = if (isSpeaker) 0f else 0.15f * effWidth * effInt
        val sL = cleanSide * (1f - shimAmt) + wsShimL.readLinear(wsShimSamples) * shimAmt
        val sR = -cleanSide * (1f - shimAmt) + wsShimR.readLinear(wsShimSamples) * shimAmt

        val keptMid = vocalMid * (1f - 0.02f * effWidth) + nonVocalMid * (1f - 0.14f * effWidth)
        val wL = (lowMid + lowSide) + keptMid + sL
        val wR = (lowMid - lowSide) + keptMid + sR

        wsCfDelayL.push(wsCfLpL.process(wL)); wsCfDelayR.push(wsCfLpR.process(wR))
        val cfRouteScale = if (isSpeaker) 0f else if (routeProfile == ROUTE_UNKNOWN_SYSTEM) 0.45f else 1f
        val cfAmt = curCrossfeed * 0.14f * cfRouteScale
        val cfNorm = 1f / (1f + cfAmt * 0.55f)
        out[0] = (wL + cfAmt * wsCfDelayR.readLinear(wsCfDelaySamples)) * cfNorm
        out[1] = (wR + cfAmt * wsCfDelayL.readLinear(wsCfDelaySamples)) * cfNorm
    }

    private fun processSurround3D(xL: Float, xR: Float, routeProfile: Int, out: FloatArray) {
        val isSpeaker = routeProfile == ROUTE_BUILT_IN_SPEAKER || routeProfile == ROUTE_BLUETOOTH_SPEAKER
        val routeScale = if (isSpeaker) 0.42f else if (routeProfile == ROUTE_BLUETOOTH_HEADPHONES) 0.94f else if (routeProfile == ROUTE_UNKNOWN_SYSTEM) 0.85f else 1f
        val effInt = (curIntensity * routeScale).coerceIn(0f, 1f)

        var srcL = xL; var srcR = xR
        if (hasMeasuredHrir && !isSpeaker) {
            val cL = s3dIrL.process(xL); val cR = s3dIrR.process(xR)
            val mix = (effInt * 0.78f).coerceIn(0f, 0.88f)
            srcL = xL * (1f - mix) + cL * mix
            srcR = xR * (1f - mix) + cR * mix
        }

        val lowL = s3dLowL.process(srcL); val lowR = s3dLowR.process(srcR)
        val lowMid = 0.5f * (lowL + lowR); val lowSide = 0.5f * (lowL - lowR) * 0.35f
        val hiL = srcL - lowL; val hiR = srcR - lowR
        val mid = 0.5f * (hiL + hiR); val side = 0.5f * (hiL - hiR)

        val centerVocal = s3dVocalHp.process(s3dVocalLp.process(mid))
        val nonVocalMid = mid - centerVocal

        val vocalSurrFeed = 0.28f + 0.52f * analyzer.dualMonoFactor
        val decA = s3dApA2.process(s3dApA1.process(nonVocalMid + centerVocal * vocalSurrFeed + side * 0.35f))
        val decB = s3dApB2.process(s3dApB1.process(nonVocalMid + centerVocal * vocalSurrFeed - side * 0.35f))
        val orthoSide = 0.5f * (decA - decB)

        val corrGuard = ((analyzer.correlation - 0.02f) / 0.58f).coerceIn(0.25f, 1f)
        val monoAssist = (0.35f + 0.80f * analyzer.dualMonoFactor + (0.28f - analyzer.sideRatio) * 0.90f).coerceIn(0.28f, 1.35f)

        val frontSideBoost = (1f + curWidth * (1.10f + 0.75f * effInt)) * corrGuard
        val flStem = nonVocalMid * (1f - 0.22f * effInt) + side * frontSideBoost + orthoSide * (0.30f * monoAssist * effInt)
        val frStem = nonVocalMid * (1f - 0.22f * effInt) - side * frontSideBoost - orthoSide * (0.30f * monoAssist * effInt)
        val centerRendered = centerVocal * (1f - 0.35f * effInt) + s3dCenterPeak.process(centerVocal) * (0.35f * effInt)

        val surrSide = side * (1.38f * corrGuard) + orthoSide * (0.88f * monoAssist)
        val surrBaseL = surrSide + nonVocalMid * 0.26f
        val surrBaseR = -surrSide + nonVocalMid * 0.26f

        val pFL = s3dFrontNotchL.process(s3dFrontPeakL.process(flStem))
        val pFR = s3dFrontNotchR.process(s3dFrontPeakR.process(frStem))
        val ipsiFL = flStem * (1f - 0.82f * effInt) + pFL * (0.82f * effInt)
        val ipsiFR = frStem * (1f - 0.82f * effInt) + pFR * (0.82f * effInt)

        s3dFrontItdL.push(s3dFrontShL.process(flStem)); s3dFrontItdR.push(s3dFrontShR.process(frStem))
        val frontContra = if (isSpeaker) 0f else 0.24f * effInt
        val binFrontL = ipsiFL + frontContra * s3dFrontItdR.readLinear(s3dFrontItdSamples)
        val binFrontR = ipsiFR + frontContra * s3dFrontItdL.readLinear(s3dFrontItdSamples)

        val rPinnaL = s3dRearNotchL.process(s3dRearResL.process(s3dRearShelfL.process(surrBaseL)))
        val rPinnaR = s3dRearNotchR.process(s3dRearResR.process(s3dRearShelfR.process(surrBaseR)))
        val roomScale = 0.65f + curRoomSize * 0.75f
        s3dSurrPreL.push(rPinnaL); s3dSurrPreR.push(rPinnaR)
        val sPreL = s3dSurrPreL.readLinear(s3dSurrPreLSamples * roomScale)
        val sPreR = s3dSurrPreR.readLinear(s3dSurrPreRSamples * roomScale)

        s3dSurrItdL.push(s3dSurrShL.process(sPreL)); s3dSurrItdR.push(s3dSurrShR.process(sPreR))
        val surrContra = if (isSpeaker) 0f else 0.16f * effInt
        val binSurrL = sPreL * 0.92f + surrContra * s3dSurrItdR.readLinear(s3dSurrItdSamples)
        val binSurrR = sPreR * 0.92f + surrContra * s3dSurrItdL.readLinear(s3dSurrItdSamples)

        val frNorm = curFrontRear.coerceIn(-1f, 1f)
        val rearWeight = (0.55f - 0.45f * frNorm).coerceIn(0.10f, 0.98f)
        val frontWeight = (0.55f + 0.45f * frNorm).coerceIn(0.14f, 1f)

        val surrMix = ((0.25f + 0.85f * curDepth) * rearWeight * (0.12f + 1.00f * effInt)).coerceIn(0f, 1.12f)
        val frontGain = (0.45f + 0.58f * frontWeight).coerceIn(0.45f, 1.02f)
        val centerGain = (0.72f + 0.28f * frontWeight).coerceIn(0.60f, 1f)
        val stageNorm = 1f / sqrt(frontGain * frontGain + surrMix * surrMix * 0.62f)
        val directL = (centerRendered * centerGain + binFrontL * frontGain + binSurrL * surrMix) * stageNorm
        val directR = (centerRendered * centerGain + binFrontR * frontGain + binSurrR * surrMix) * stageNorm

        s3dErDelayL.push(s3dErMudHpL.process(s3dErDampL.process(directL + binSurrL * 0.35f)))
        s3dErDelayR.push(s3dErMudHpR.process(s3dErDampR.process(directR + binSurrR * 0.35f)))
        val erL =
            0.34f * s3dErDelayL.readLinear(s3dErTapsL[0] * roomScale) +
                0.27f * s3dErDelayR.readLinear(s3dErTapsR[1] * roomScale) -
                0.21f * s3dErDelayL.readLinear(s3dErTapsL[2] * roomScale) +
                0.16f * s3dErDelayR.readLinear(s3dErTapsR[3] * roomScale) -
                0.12f * s3dErDelayL.readLinear(s3dErTapsL[4] * roomScale) +
                0.09f * s3dErDelayR.readLinear(s3dErTapsR[5] * roomScale)
        val erR =
            0.34f * s3dErDelayR.readLinear(s3dErTapsR[0] * roomScale) +
                0.27f * s3dErDelayL.readLinear(s3dErTapsL[1] * roomScale) -
                0.21f * s3dErDelayR.readLinear(s3dErTapsR[2] * roomScale) +
                0.16f * s3dErDelayL.readLinear(s3dErTapsL[3] * roomScale) -
                0.12f * s3dErDelayR.readLinear(s3dErTapsR[4] * roomScale) +
                0.09f * s3dErDelayL.readLinear(s3dErTapsL[5] * roomScale)

        val transErDuck = 1f - 0.18f * analyzer.transientActivity
        val erMix = (curEarlyRefl * (0.20f + 0.45f * curDepth) * (0.15f + 0.85f * effInt) * transErDuck * (if (isSpeaker) 0.65f else 1f)).coerceIn(0f, 0.54f)
        val erNorm = 1f / sqrt(1f + erMix * erMix)
        val sL = (lowMid + lowSide) + (directL + erL * erMix) * erNorm
        val sR = (lowMid - lowSide) + (directR + erR * erMix) * erNorm

        s3dCfDelayL.push(s3dCfLpL.process(sL)); s3dCfDelayR.push(s3dCfLpR.process(sR))
        val cfRouteScale = if (isSpeaker) 0f else if (routeProfile == ROUTE_UNKNOWN_SYSTEM) 0.45f else 1f
        val cfAmt = curCrossfeed * 0.14f * cfRouteScale
        val cfNorm = 1f / (1f + cfAmt * 0.55f)
        out[0] = (sL + cfAmt * s3dCfDelayR.readLinear(s3dCfDelaySamples)) * cfNorm
        out[1] = (sR + cfAmt * s3dCfDelayL.readLinear(s3dCfDelaySamples)) * cfNorm
    }

    private fun processCinema(xL: Float, xR: Float, routeProfile: Int, out: FloatArray) {
        val isBuiltInSpeaker = routeProfile == ROUTE_BUILT_IN_SPEAKER
        val isAnySpeaker = isBuiltInSpeaker || routeProfile == ROUTE_BLUETOOTH_SPEAKER

        val mid = 0.5f * (xL + xR); val side = 0.5f * (xL - xR)
        val dialogue = cinDlgHp.process(cinDlgLp.process(mid))
        val musicMid = mid - dialogue

        val widthGain = 0.85f + curWidth * (1.05f + 0.25f * curIntensity)
        val stageNorm = 1f / sqrt(0.75f + 0.25f * widthGain * widthGain)
        val frontL = (dialogue * 1.02f + musicMid * (1f - 0.12f * curWidth) + side * widthGain) * stageNorm
        val frontR = (dialogue * 1.02f + musicMid * (1f - 0.12f * curWidth) - side * widthGain) * stageNorm

        val roomScale = 0.55f + curRoomSize * 0.90f
        cinErDelayL.push(cinErDampL.process(frontL)); cinErDelayR.push(cinErDampR.process(frontR))
        val erL =
            0.29f * cinErDelayL.readLinear(cinErBaseTaps[0] * roomScale) +
                0.24f * cinErDelayR.readLinear(cinErBaseTaps[1] * roomScale) -
                0.19f * cinErDelayL.readLinear(cinErBaseTaps[2] * roomScale) +
                0.16f * cinErDelayR.readLinear(cinErBaseTaps[3] * roomScale) -
                0.13f * cinErDelayL.readLinear(cinErBaseTaps[4] * roomScale) +
                0.10f * cinErDelayR.readLinear(cinErBaseTaps[5] * roomScale) -
                0.08f * cinErDelayL.readLinear(cinErBaseTaps[6] * roomScale) +
                0.06f * cinErDelayR.readLinear(cinErBaseTaps[7] * roomScale)
        val erR =
            0.29f * cinErDelayR.readLinear(cinErBaseTaps[0] * roomScale) +
                0.24f * cinErDelayL.readLinear(cinErBaseTaps[1] * roomScale) -
                0.19f * cinErDelayR.readLinear(cinErBaseTaps[2] * roomScale) +
                0.16f * cinErDelayL.readLinear(cinErBaseTaps[3] * roomScale) -
                0.13f * cinErDelayR.readLinear(cinErBaseTaps[4] * roomScale) +
                0.10f * cinErDelayL.readLinear(cinErBaseTaps[5] * roomScale) -
                0.08f * cinErDelayR.readLinear(cinErBaseTaps[6] * roomScale) +
                0.06f * cinErDelayL.readLinear(cinErBaseTaps[7] * roomScale)

        cinPreL.push(frontL); cinPreR.push(frontR)
        val preTap = cinPreBase * (0.75f + 0.70f * curRoomSize)
        val pdL = cinPreL.readLinear(preTap); val pdR = cinPreR.readLinear(preTap)

        val d0 = cinFdnMudHp[0].process(cinFdnDamp[0].process(cinFdnLines[0].readLinear(cinFdnBaseTaps[0] * roomScale)))
        val d1 = cinFdnMudHp[1].process(cinFdnDamp[1].process(cinFdnLines[1].readLinear(cinFdnBaseTaps[1] * roomScale)))
        val d2 = cinFdnMudHp[2].process(cinFdnDamp[2].process(cinFdnLines[2].readLinear(cinFdnBaseTaps[2] * roomScale)))
        val d3 = cinFdnMudHp[3].process(cinFdnDamp[3].process(cinFdnLines[3].readLinear(cinFdnBaseTaps[3] * roomScale)))

        val h0 = 0.5f * (d0 + d1 + d2 + d3)
        val h1 = 0.5f * (d0 - d1 + d2 - d3)
        val h2 = 0.5f * (d0 + d1 - d2 - d3)
        val h3 = 0.5f * (d0 - d1 - d2 + d3)

        val maxFb = if (isBuiltInSpeaker) 0.48f else 0.66f
        val fb = (0.36f + 0.24f * curRoomSize + 0.14f * curDepth).coerceIn(0.26f, maxFb)
        val inGain = 0.58f
        cinFdnLines[0].push(sanitize(h0 * fb + pdL * inGain))
        cinFdnLines[1].push(sanitize(h1 * fb + pdR * inGain))
        cinFdnLines[2].push(sanitize(h2 * fb + (pdL - pdR) * 0.6f * inGain))
        cinFdnLines[3].push(sanitize(h3 * fb + (pdL + pdR) * 0.6f * inGain))

        val revL = 0.76f * (d0 + d2 - d1 * 0.40f)
        val revR = 0.76f * (d1 - d2 + d3 * 0.40f)

        val seatBias = 1f - 0.30f * curFrontRear.coerceIn(-1f, 1f)
        val routeAmbScale = if (isBuiltInSpeaker) 0.72f else if (routeProfile == ROUTE_BLUETOOTH_HEADPHONES) 0.88f else if (routeProfile == ROUTE_UNKNOWN_SYSTEM) 0.90f else 1f
        val erMix = (curEarlyRefl * (0.42f + 0.24f * curIntensity) * seatBias * routeAmbScale).coerceIn(0f, 0.58f)
        val revMix = ((curDepth * (0.38f + 0.34f * curIntensity) + 0.14f * analyzer.dualMonoFactor) * seatBias * routeAmbScale).coerceIn(0f, 0.62f)

        val directKeep = 1f / sqrt(1f + erMix * erMix + revMix * revMix * 1.15f)
        val cL = cinAirL.process(frontL * directKeep + erL * erMix + revL * revMix)
        val cR = cinAirR.process(frontR * directKeep + erR * erMix + revR * revMix)

        cinCfDelayL.push(cinCfLpL.process(cL)); cinCfDelayR.push(cinCfLpR.process(cR))
        val cfRouteScale = if (isAnySpeaker) 0f else if (routeProfile == ROUTE_UNKNOWN_SYSTEM) 0.50f else 1f
        val cfAmt = curCrossfeed * 0.34f * cfRouteScale
        val cfNorm = 1f / (1f + cfAmt * 0.60f)
        out[0] = (cL + cfAmt * cinCfDelayR.readLinear(cinCfDelaySamples)) * cfNorm
        out[1] = (cR + cfAmt * cinCfDelayL.readLinear(cinCfDelaySamples)) * cfNorm
    }

    private fun processDeepSpace(xL: Float, xR: Float, routeProfile: Int, out: FloatArray) {
        val isBuiltInSpeaker = routeProfile == ROUTE_BUILT_IN_SPEAKER
        val isAnySpeaker = isBuiltInSpeaker || routeProfile == ROUTE_BLUETOOTH_SPEAKER

        val lowL = dsLowL.process(xL); val lowR = dsLowR.process(xR)
        val lowMid = 0.5f * (lowL + lowR); val lowSide = 0.5f * (lowL - lowR) * 0.25f
        val hiL = xL - lowL; val hiR = xR - lowR
        val mid = 0.5f * (hiL + hiR); val side = 0.5f * (hiL - hiR)

        val vocalMid = dsVocalHp.process(dsVocalLp.process(mid))
        val nonVocalMid = mid - vocalMid

        val narrowNeed = ((0.42f - analyzer.sideRatio) / 0.42f).coerceIn(0f, 1f)
        val compAssist = 1f + 0.18f * analyzer.compressionFactor
        val adaptiveBoost = (0.82f + 0.58f * max(narrowNeed, analyzer.dualMonoFactor)) * compAssist
        val corrGuard = ((analyzer.correlation - 0.02f) / 0.58f).coerceIn(0.25f, 1f)
        val transientDuck = 1f - 0.28f * analyzer.transientActivity
        val spectralClean = (1.08f - 0.35f * analyzer.lowBandRatio).coerceIn(0.80f, 1.05f)

        val effInt = curIntensity.coerceIn(0f, 1f)
        val effWidth = curWidth.coerceIn(0f, 1f)

        val vocalFeed = 0.28f + 0.42f * analyzer.dualMonoFactor
        val decA = dsApA2.process(dsApA1.process(nonVocalMid + vocalMid * vocalFeed + side * 0.35f))
        val decB = dsApB2.process(dsApB1.process(nonVocalMid + vocalMid * vocalFeed - side * 0.35f))
        val orthoSide = 0.5f * (decA - decB)

        val sideGain = (1f + effWidth * (1.20f + 1.25f * effInt)) * corrGuard
        val orthoGain = (0.14f + 0.88f * effInt) * adaptiveBoost * (0.35f + 0.65f * effWidth)
        val sideNorm = 1f / sqrt(0.86f + 0.14f * sideGain * sideGain)
        val spatialSide = (side * sideGain + orthoSide * orthoGain) * sideNorm

        val clearVocal = vocalMid * (1f - 0.30f * effInt) + dsFrontPres.process(vocalMid) * (0.30f * effInt)
        val stageL = clearVocal * 0.96f + nonVocalMid * (1f - 0.12f * effWidth) + spatialSide
        val stageR = clearVocal * 0.96f + nonVocalMid * (1f - 0.12f * effWidth) - spatialSide

        dsItdL.push(dsItdShL.process(spatialSide)); dsItdR.push(dsItdShR.process(-spatialSide))
        val itdAmt = if (isAnySpeaker) 0f else 0.18f * effInt
        val frontL = stageL + itdAmt * dsItdR.readLinear(dsItdSamples)
        val frontR = stageR + itdAmt * dsItdL.readLinear(dsItdSamples)

        val spaceScale = 0.65f + curRoomSize * 0.75f
        val depthSeedL = dsDepthShelfL.process(nonVocalMid * 0.65f + spatialSide * 1.10f)
        val depthSeedR = dsDepthShelfR.process(nonVocalMid * 0.65f - spatialSide * 1.10f)

        dsErL.push(dsErHpL.process(dsErDampL.process(depthSeedL)))
        dsErR.push(dsErHpR.process(dsErDampR.process(depthSeedR)))
        val erOutL =
            0.33f * dsErL.readLinear(dsErTapsL[0] * spaceScale) +
                0.27f * dsErR.readLinear(dsErTapsR[1] * spaceScale) -
                0.21f * dsErL.readLinear(dsErTapsL[2] * spaceScale) +
                0.16f * dsErR.readLinear(dsErTapsR[3] * spaceScale) -
                0.12f * dsErL.readLinear(dsErTapsL[4] * spaceScale) +
                0.09f * dsErR.readLinear(dsErTapsR[5] * spaceScale)
        val erOutR =
            0.33f * dsErR.readLinear(dsErTapsR[0] * spaceScale) +
                0.27f * dsErL.readLinear(dsErTapsL[1] * spaceScale) -
                0.21f * dsErR.readLinear(dsErTapsR[2] * spaceScale) +
                0.16f * dsErL.readLinear(dsErTapsL[3] * spaceScale) -
                0.12f * dsErR.readLinear(dsErTapsR[4] * spaceScale) +
                0.09f * dsErL.readLinear(dsErTapsL[5] * spaceScale)

        dsPreL.push(depthSeedL); dsPreR.push(depthSeedR)
        val pdL = dsPreL.readLinear(dsPreBase * spaceScale)
        val pdR = dsPreR.readLinear(dsPreBase * spaceScale)

        val d0 = dsFdnHp[0].process(dsFdnDamp[0].process(dsFdnLines[0].readLinear(dsFdnTaps[0] * spaceScale)))
        val d1 = dsFdnHp[1].process(dsFdnDamp[1].process(dsFdnLines[1].readLinear(dsFdnTaps[1] * spaceScale)))
        val d2 = dsFdnHp[2].process(dsFdnDamp[2].process(dsFdnLines[2].readLinear(dsFdnTaps[2] * spaceScale)))
        val d3 = dsFdnHp[3].process(dsFdnDamp[3].process(dsFdnLines[3].readLinear(dsFdnTaps[3] * spaceScale)))
        val h0 = 0.5f * (d0 + d1 + d2 + d3)
        val h1 = 0.5f * (d0 - d1 + d2 - d3)
        val h2 = 0.5f * (d0 + d1 - d2 - d3)
        val h3 = 0.5f * (d0 - d1 - d2 + d3)

        val maxFb = if (isBuiltInSpeaker) 0.44f else 0.58f
        val fb = (0.32f + 0.16f * curRoomSize + 0.12f * curDepth).coerceIn(0.24f, maxFb)
        val inGain = 0.48f
        dsFdnLines[0].push(sanitize(h0 * fb + pdL * inGain))
        dsFdnLines[1].push(sanitize(h1 * fb + pdR * inGain))
        dsFdnLines[2].push(sanitize(h2 * fb + (pdL - pdR) * 0.65f * inGain))
        dsFdnLines[3].push(sanitize(h3 * fb + (pdL + pdR) * 0.45f * inGain))

        val fieldL = 0.68f * (d0 + d2 - 0.35f * d1)
        val fieldR = 0.68f * (d1 - d2 + 0.35f * d3)

        val depthBias = 1f - 0.28f * curFrontRear.coerceIn(-1f, 1f)
        val routeScale = if (isBuiltInSpeaker) 0.68f else if (routeProfile == ROUTE_BLUETOOTH_HEADPHONES) 0.90f else 1f
        val erMix = ((0.12f + 0.54f * curEarlyRefl) * (0.15f + 0.85f * effInt) * adaptiveBoost * depthBias * routeScale).coerceIn(0f, 0.56f)
        val fieldMix = ((0.12f + 0.58f * curDepth) * (0.15f + 0.85f * effInt) * transientDuck * spectralClean * depthBias * routeScale).coerceIn(0f, 0.58f)

        val directKeep = 1f / sqrt(1f + erMix * erMix + fieldMix * fieldMix)
        val rawHiL = frontL * directKeep + erOutL * erMix + fieldL * fieldMix
        val rawHiR = frontR * directKeep + erOutR * erMix + fieldR * fieldMix
        val hiOutL = rawHiL * (1f - 0.65f * effInt) + dsAirL.process(rawHiL) * (0.65f * effInt)
        val hiOutR = rawHiR * (1f - 0.65f * effInt) + dsAirR.process(rawHiR) * (0.65f * effInt)

        out[0] = (lowMid + lowSide) + hiOutL
        out[1] = (lowMid - lowSide) + hiOutR
    }

    fun processFloatBuffer(inputBuffer: ByteBuffer, outputBuffer: ByteBuffer, frameCount: Int, inputChannels: Int) {
        if (frameCount <= 0 || (inputChannels != 1 && inputChannels != 2)) return
        var basePos = inputBuffer.position()
        var remaining = frameCount
        while (remaining > 0) {
            val chunk = min(remaining, PCM_CHUNK_FRAMES)
            val inSamples = chunk * inputChannels
            val outSamples = chunk * 2
            for (i in 0 until inSamples) chunkIn[i] = inputBuffer.getFloat(basePos + i * 4)
            processFloatArray(chunkIn, chunkOut, chunk, inputChannels)
            for (i in 0 until outSamples) outputBuffer.putFloat(chunkOut[i])
            basePos += inSamples * 4
            remaining -= chunk
        }
    }

    fun processPcm16Buffer(inputBuffer: ByteBuffer, outputBuffer: ByteBuffer, frameCount: Int, inputChannels: Int) {
        if (frameCount <= 0 || (inputChannels != 1 && inputChannels != 2)) return
        var basePos = inputBuffer.position()
        var remaining = frameCount
        val inv = 1f / 32768f
        while (remaining > 0) {
            val chunk = min(remaining, PCM_CHUNK_FRAMES)
            val inSamples = chunk * inputChannels
            val outSamples = chunk * 2
            for (i in 0 until inSamples) chunkIn[i] = inputBuffer.getShort(basePos + i * 2).toFloat() * inv
            processFloatArray(chunkIn, chunkOut, chunk, inputChannels)
            for (i in 0 until outSamples) {
                val q = (chunkOut[i].coerceIn(-1f, 1f) * 32767f).roundToInt().coerceIn(-32768, 32767)
                outputBuffer.putShort(q.toShort())
            }
            basePos += inSamples * 2
            remaining -= chunk
        }
    }

    private fun updateRouteAndBassFilters(bassAmount: Float, routeProfile: Int, mode: Int) {
        val isBuiltInSpeaker = routeProfile == ROUTE_BUILT_IN_SPEAKER
        val isBtSpeaker = routeProfile == ROUTE_BLUETOOTH_SPEAKER
        val isUnknown = routeProfile == ROUTE_UNKNOWN_SYSTEM
        val isDeepLow = mode == MODE_IMMERSIVE_CINEMA || mode == MODE_DEEP_SPACE

        if (routeProfile != lastRouteProfile || mode != lastModeForBass) {
            val hpHz = if (isBuiltInSpeaker) 58f else if (isBtSpeaker) 42f else if (isUnknown) 35f else 28f
            dcHpL.setHighPass(sampleRate, hpHz, 0.7071f)
            dcHpR.setHighPass(sampleRate, hpHz, 0.7071f)
            lastRouteProfile = routeProfile
            lastModeForBass = mode
            lastBassDb = -999f
        }
        val shelfHz = if (isBuiltInSpeaker) 115f else if (isDeepLow) 68f else 85f
        val maxDb = if (isBuiltInSpeaker) 4.2f else if (isUnknown) (if (isDeepLow) 6.5f else 5.5f) else if (isDeepLow) 8.0f else 6.5f
        val targetDb = bassAmount.coerceIn(0f, 1f) * maxDb
        if (abs(targetDb - lastBassDb) >= 0.05f) {
            bassShelfL.setLowShelf(sampleRate, shelfHz, targetDb, 0.72f)
            bassShelfR.setLowShelf(sampleRate, shelfHz, targetDb, 0.72f)
            lastBassDb = targetDb
        }
    }

    companion object {
        const val MODE_WIDE_STEREO = 0
        const val MODE_SURROUND_3D = 1
        const val MODE_IMMERSIVE_CINEMA = 2
        const val MODE_DEEP_SPACE = 3

        const val ROUTE_WIRED_HEADPHONES = 0
        const val ROUTE_BLUETOOTH_HEADPHONES = 1
        const val ROUTE_BUILT_IN_SPEAKER = 2
        const val ROUTE_BLUETOOTH_SPEAKER = 3
        const val ROUTE_UNKNOWN_SYSTEM = 4

        const val PCM_CHUNK_FRAMES = 512
        const val TRUE_PEAK_LOOKAHEAD_SAMPLES = 8

        fun measureStereoTruePeak4x(stereo: FloatArray, frameCount: Int, startFrame: Int = 0): Float =
            SpatialTruePeakLimiter.measureStereoTruePeak4x(stereo, frameCount, startFrame)

        private fun sanitize(s: Float): Float {
            if (!s.isFinite()) return 0f
            return if (abs(s) < 1e-24f) 0f else s
        }
    }
}
