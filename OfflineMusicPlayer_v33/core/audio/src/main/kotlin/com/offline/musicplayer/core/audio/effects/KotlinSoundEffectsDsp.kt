package com.offline.musicplayer.core.audio.effects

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
 * Pure-Kotlin 1:1 mirror of the V30 native C++17 `SoundEffectsDspEngine` (`sound_effects_dsp.h`):
 * - All 7 independent DSP effects with identical filter coefficients & delay geometries
 * - Exact 8-tap 4x oversampled polyphase FIR true-peak limiter (-0.3 dBTP, 8-sample lookahead)
 * - Fixed preallocated 512-frame chunk buffers for zero-allocation real-time PCM16/Float processing
 */
class KotlinSoundEffectsDsp {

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

    class TruePeakLimiter {
        private val delayL = FloatArray(BUF_SIZE)
        private val delayR = FloatArray(BUF_SIZE)
        private val peakRing = FloatArray(LOOKAHEAD_SAMPLES)
        private val hL = FloatArray(FIR_TAPS)
        private val hR = FloatArray(FIR_TAPS)
        private var writeIdx = 0
        private var peakRingIdx = 0
        private var attackCoeff = 0.2f
        private var releaseCoeff = 0.00025f
        private var holdSamples = 192
        private var holdCounter = 0
        private var gainEnv = 1f

        fun configure(sampleRate: Float) {
            val sr = max(sampleRate, 8000f)
            attackCoeff = 1f - exp(-1f / (0.00010f * sr))
            releaseCoeff = 1f - exp(-1f / (0.085f * sr))
            holdSamples = max(8, (sr * 0.004f).toInt())
            reset()
        }

        fun reset() {
            delayL.fill(0f)
            delayR.fill(0f)
            peakRing.fill(0f)
            writeIdx = 0
            peakRingIdx = 0
            gainEnv = 1f
            holdCounter = 0
        }

        fun processStereoSample(inL: Float, inR: Float, out: FloatArray) {
            delayL[writeIdx] = sanitize(inL)
            delayR[writeIdx] = sanitize(inR)

            for (m in 0 until FIR_TAPS) {
                val idx = (writeIdx - m) and BUF_MASK
                hL[m] = delayL[idx]
                hR[m] = delayR[idx]
            }

            val tpNow = max(detectChannelTruePeak4x(hL), detectChannelTruePeak4x(hR))
            peakRing[peakRingIdx] = tpNow
            peakRingIdx = (peakRingIdx + 1) % LOOKAHEAD_SAMPLES

            var windowPeak = tpNow
            for (i in 0 until LOOKAHEAD_SAMPLES) {
                if (peakRing[i] > windowPeak) windowPeak = peakRing[i]
            }

            val desiredGain = if (windowPeak > TARGET_CEILING) TARGET_CEILING / windowPeak else 1f
            if (desiredGain < gainEnv) {
                gainEnv += attackCoeff * (desiredGain - gainEnv)
                holdCounter = holdSamples
            } else if (holdCounter > 0) {
                holdCounter--
            } else {
                gainEnv += releaseCoeff * (desiredGain - gainEnv)
            }

            val outIdx = (writeIdx - LOOKAHEAD_SAMPLES) and BUF_MASK
            val dL = delayL[outIdx] * gainEnv
            val dR = delayR[outIdx] * gainEnv
            writeIdx = (writeIdx + 1) and BUF_MASK

            out[0] = softKneeCeiling(dL)
            out[1] = softKneeCeiling(dR)
        }

        companion object {
            const val FIR_TAPS = 8
            const val LOOKAHEAD_SAMPLES = 8
            const val BUF_SIZE = 16
            const val BUF_MASK = BUF_SIZE - 1

            const val TARGET_CEILING = 0.942f
            const val SOFT_KNEE_START = 0.930f
            const val HARD_CEILING = 0.966f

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
                val hL = FloatArray(FIR_TAPS)
                val hR = FloatArray(FIR_TAPS)
                var maxTp = 0f
                val start = max(startFrame, FIR_TAPS)
                for (n in start until frameCount) {
                    for (m in 0 until FIR_TAPS) {
                        hL[m] = stereo[(n - m) * 2]
                        hR[m] = stereo[(n - m) * 2 + 1]
                    }
                    maxTp = max(maxTp, max(detectChannelTruePeak4x(hL), detectChannelTruePeak4x(hR)))
                }
                return maxTp
            }

            private fun detectChannelTruePeak4x(h: FloatArray): Float {
                var tp = abs(h[3])
                var p1 = 0f; var p2 = 0f; var p3 = 0f
                for (m in 0 until FIR_TAPS) {
                    val x = h[m]
                    p1 += PHASE1[m] * x
                    p2 += PHASE2[m] * x
                    p3 += PHASE3[m] * x
                }
                tp = max(tp, abs(p1))
                tp = max(tp, abs(p2))
                tp = max(tp, abs(p3))
                return tp
            }

            private fun softKneeCeiling(raw: Float): Float {
                val x = sanitize(raw)
                val ax = abs(x)
                if (ax <= SOFT_KNEE_START) return x
                val span = HARD_CEILING - SOFT_KNEE_START
                val excess = (ax - SOFT_KNEE_START) / span
                val shaped = SOFT_KNEE_START + span * tanh(excess.toDouble()).toFloat()
                return if (x >= 0f) shaped else -shaped
            }
        }
    }

    private data class RoomProfile(
        val preDelayMs: Float,
        val erTapsMs: FloatArray,
        val fdnMs: FloatArray,
        val erDampHz: Float,
        val fdnDampHz: Float,
        val mudHpHz: Float,
        val minFeedback: Float,
        val maxFeedback: Float,
        val erWeight: Float,
        val tailWeight: Float
    )

    private class AcousticSpaceUnit {
        private var prof: RoomProfile = RoomProfile(
            10f, floatArrayOf(5f, 8f, 11f, 14f, 17f, 20f), floatArrayOf(15f, 19f, 23f, 29f),
            5000f, 4500f, 200f, 0.3f, 0.6f, 0.5f, 0.5f
        )
        private var preDelayBase = 480f
        private val preL = DelayLine(); private val preR = DelayLine()
        private val erL = DelayLine(); private val erR = DelayLine()
        private val erDampL = OnePoleLP(); private val erDampR = OnePoleLP()
        private val erTaps = FloatArray(6)
        private val fdnLines = Array(4) { DelayLine() }
        private val fdnDamp = Array(4) { OnePoleLP() }
        private val fdnHp = Array(4) { OnePoleHP() }
        private val fdnTaps = FloatArray(4)

        fun configure(sr: Float, profile: RoomProfile) {
            prof = profile
            preDelayBase = sr * profile.preDelayMs * 0.001f
            val maxPre = (preDelayBase * 1.6f).toInt() + 16
            preL.init(maxPre); preR.init(maxPre)

            var maxErMs = 0f
            for (i in 0 until 6) {
                erTaps[i] = sr * profile.erTapsMs[i] * 0.001f
                maxErMs = max(maxErMs, profile.erTapsMs[i])
            }
            val maxErSamples = (sr * maxErMs * 0.001f * 1.55f).toInt() + 16
            erL.init(maxErSamples); erR.init(maxErSamples)
            erDampL.setCutoff(sr, profile.erDampHz)
            erDampR.setCutoff(sr, profile.erDampHz)

            for (k in 0 until 4) {
                fdnTaps[k] = sr * profile.fdnMs[k] * 0.001f
                fdnLines[k].init((fdnTaps[k] * 1.60f).toInt() + 16)
                fdnDamp[k].setCutoff(sr, profile.fdnDampHz)
                fdnHp[k].setCutoff(sr, profile.mudHpHz)
            }
            reset()
        }

        fun reset() {
            preL.reset(); preR.reset()
            erL.reset(); erR.reset()
            erDampL.reset(); erDampR.reset()
            for (k in 0 until 4) {
                fdnLines[k].reset(); fdnDamp[k].reset(); fdnHp[k].reset()
            }
        }

        fun processWet(xL: Float, xR: Float, roomScaleParam: Float, decayParam: Float, out: FloatArray) {
            val sizeScale = 0.65f + roomScaleParam.coerceIn(0f, 1f) * 0.75f
            erL.push(erDampL.process(xL)); erR.push(erDampR.process(xR))

            val eL =
                0.34f * erL.readLinear(erTaps[0] * sizeScale) +
                    0.27f * erR.readLinear(erTaps[1] * sizeScale) -
                    0.21f * erL.readLinear(erTaps[2] * sizeScale) +
                    0.16f * erR.readLinear(erTaps[3] * sizeScale) -
                    0.12f * erL.readLinear(erTaps[4] * sizeScale) +
                    0.09f * erR.readLinear(erTaps[5] * sizeScale)
            val eR =
                0.34f * erR.readLinear(erTaps[0] * sizeScale) +
                    0.27f * erL.readLinear(erTaps[1] * sizeScale) -
                    0.21f * erR.readLinear(erTaps[2] * sizeScale) +
                    0.16f * erL.readLinear(erTaps[3] * sizeScale) -
                    0.12f * erR.readLinear(erTaps[4] * sizeScale) +
                    0.09f * erL.readLinear(erTaps[5] * sizeScale)

            preL.push(xL); preR.push(xR)
            val pdL = preL.readLinear(preDelayBase * sizeScale)
            val pdR = preR.readLinear(preDelayBase * sizeScale)

            val d0 = fdnHp[0].process(fdnDamp[0].process(fdnLines[0].readLinear(fdnTaps[0] * sizeScale)))
            val d1 = fdnHp[1].process(fdnDamp[1].process(fdnLines[1].readLinear(fdnTaps[1] * sizeScale)))
            val d2 = fdnHp[2].process(fdnDamp[2].process(fdnLines[2].readLinear(fdnTaps[2] * sizeScale)))
            val d3 = fdnHp[3].process(fdnDamp[3].process(fdnLines[3].readLinear(fdnTaps[3] * sizeScale)))

            val h0 = 0.5f * (d0 + d1 + d2 + d3)
            val h1 = 0.5f * (d0 - d1 + d2 - d3)
            val h2 = 0.5f * (d0 + d1 - d2 - d3)
            val h3 = 0.5f * (d0 - d1 - d2 + d3)

            val fb = prof.minFeedback + decayParam.coerceIn(0f, 1f) * (prof.maxFeedback - prof.minFeedback)
            val inGain = 0.45f
            fdnLines[0].push(sanitize(h0 * fb + pdL * inGain))
            fdnLines[1].push(sanitize(h1 * fb + pdR * inGain))
            fdnLines[2].push(sanitize(h2 * fb + (pdL - pdR) * 0.55f * inGain))
            fdnLines[3].push(sanitize(h3 * fb + (pdL + pdR) * 0.55f * inGain))

            val tL = 0.62f * (d0 + d2 - 0.35f * d1)
            val tR = 0.62f * (d1 - d2 + 0.35f * d3)
            out[0] = eL * prof.erWeight + tL * prof.tailWeight
            out[1] = eR * prof.erWeight + tR * prof.tailWeight
        }
    }

    private var sampleRate = 48000f
    private var smoothCoeff = 0.001f
    private var sibEnvCoeff = 0.002f
    private var sibEnv = 0f

    @Volatile private var targetConfig = SoundEffectsConfig.DEFAULT
    @Volatile private var targetSpatialActive = false
    @Volatile private var targetSpatialMode = 0

    private var curMasterWet = 0f
    private var curConcertOn = 0f; private var curStudioOn = 0f; private var curLargeOn = 0f
    private var curTubeOn = 0f; private var curClarityOn = 0f; private var curBassOn = 0f; private var curVsOn = 0f
    private var curConcertInt = 0.60f; private var curConcertDecay = 0.65f; private var curConcertSize = 0.72f; private var curConcertWet = 0.45f
    private var curStudioInt = 0.55f; private var curStudioAmb = 0.45f
    private var curLargeInt = 0.60f; private var curLargeDim = 0.68f; private var curLargeDecay = 0.55f
    private var curTubeInt = 0.55f; private var curTubeWarmth = 0.50f
    private var curClarityInt = 0.55f; private var curClarityPres = 0.50f
    private var curBassInt = 0.55f; private var curBassDepth = 0.50f
    private var curVsInt = 0.60f; private var curVsWidth = 0.65f

    private var lastBassDb = -999f; private var lastBassHz = -999f
    private var lastTubeWarmthDb = -999f
    private var lastClarityPresDb = -999f; private var lastClarityAirDb = -999f

    private val subGuardL = Biquad(); private val subGuardR = Biquad()
    private val bassShelfL = Biquad(); private val bassShelfR = Biquad()
    private val bassMudDipL = Biquad(); private val bassMudDipR = Biquad()
    private val tubeWarmthL = Biquad(); private val tubeWarmthR = Biquad()
    private val tubeDcL = OnePoleHP(); private val tubeDcR = OnePoleHP()
    private val tubeSmoothLpL = OnePoleLP(); private val tubeSmoothLpR = OnePoleLP()
    private val clarityPresL = Biquad(); private val clarityPresR = Biquad()
    private val clarityDetailL = Biquad(); private val clarityDetailR = Biquad()
    private val clarityAirL = Biquad(); private val clarityAirR = Biquad()
    private val sibSenseHpL = OnePoleHP(); private val sibSenseHpR = OnePoleHP()

    private val vsLowSplitL = OnePoleLP(); private val vsLowSplitR = OnePoleLP()
    private val vsApA1 = Biquad(); private val vsApA2 = Biquad()
    private val vsApB1 = Biquad(); private val vsApB2 = Biquad()
    private val vsMicroDelayL = DelayLine(); private val vsMicroDelayR = DelayLine()
    private var vsMicroDelaySamples = 10.5f

    private val concertHall = AcousticSpaceUnit()
    private val studioRoom = AcousticSpaceUnit()
    private val largeRoom = AcousticSpaceUnit()
    private val truePeakLimiter = TruePeakLimiter()
    private val wetScratch = FloatArray(2)
    private val limOutScratch = FloatArray(2)

    private val chunkIn = FloatArray(PCM_CHUNK_FRAMES * 2)
    private val chunkOut = FloatArray(PCM_CHUNK_FRAMES * 2)

    init {
        configure(48000)
    }

    fun configure(sampleRateHz: Int) {
        sampleRate = sampleRateHz.coerceIn(8000, 384000).toFloat()
        smoothCoeff = 1f - exp(-1f / (0.020f * sampleRate))
        sibEnvCoeff = 1f - exp(-1f / (0.008f * sampleRate))

        subGuardL.setHighPass(sampleRate, 25f, 0.7071f)
        subGuardR.setHighPass(sampleRate, 25f, 0.7071f)
        tubeDcL.setCutoff(sampleRate, 18f)
        tubeDcR.setCutoff(sampleRate, 18f)
        tubeSmoothLpL.setCutoff(sampleRate, 9800f)
        tubeSmoothLpR.setCutoff(sampleRate, 9800f)
        sibSenseHpL.setCutoff(sampleRate, 6500f)
        sibSenseHpR.setCutoff(sampleRate, 6500f)

        vsLowSplitL.setCutoff(sampleRate, 150f)
        vsLowSplitR.setCutoff(sampleRate, 150f)
        vsApA1.setAllpass(sampleRate, 580f, 0.7071f)
        vsApA2.setAllpass(sampleRate, 2400f, 0.7071f)
        vsApB1.setAllpass(sampleRate, 1180f, 0.7071f)
        vsApB2.setAllpass(sampleRate, 4900f, 0.7071f)
        val vsMax = (sampleRate * 0.002f).toInt() + 8
        vsMicroDelayL.init(vsMax); vsMicroDelayR.init(vsMax)
        vsMicroDelaySamples = sampleRate * 0.00022f

        concertHall.configure(
            sampleRate,
            RoomProfile(
                22.0f, floatArrayOf(11.3f, 17.9f, 25.1f, 33.7f, 42.3f, 51.9f),
                floatArrayOf(37.3f, 46.7f, 57.1f, 68.3f),
                4600f, 3800f, 180f, 0.52f, 0.80f, 0.42f, 0.78f
            )
        )
        studioRoom.configure(
            sampleRate,
            RoomProfile(
                5.0f, floatArrayOf(4.3f, 7.1f, 10.3f, 13.7f, 16.9f, 19.7f),
                floatArrayOf(13.7f, 17.9f, 22.3f, 27.1f),
                6800f, 6000f, 250f, 0.22f, 0.44f, 0.65f, 0.36f
            )
        )
        largeRoom.configure(
            sampleRate,
            RoomProfile(
                12.0f, floatArrayOf(8.3f, 13.1f, 18.7f, 23.9f, 29.3f, 34.1f),
                floatArrayOf(23.9f, 31.1f, 38.9f, 45.7f),
                5400f, 4600f, 200f, 0.38f, 0.66f, 0.52f, 0.58f
            )
        )
        truePeakLimiter.configure(sampleRate)
        invalidateFilters()
        resetState()
    }

    fun resetState() {
        subGuardL.reset(); subGuardR.reset()
        bassShelfL.reset(); bassShelfR.reset()
        bassMudDipL.reset(); bassMudDipR.reset()
        tubeWarmthL.reset(); tubeWarmthR.reset()
        tubeDcL.reset(); tubeDcR.reset()
        tubeSmoothLpL.reset(); tubeSmoothLpR.reset()
        clarityPresL.reset(); clarityPresR.reset()
        clarityDetailL.reset(); clarityDetailR.reset()
        clarityAirL.reset(); clarityAirR.reset()
        sibSenseHpL.reset(); sibSenseHpR.reset()
        sibEnv = 0f

        vsLowSplitL.reset(); vsLowSplitR.reset()
        vsApA1.reset(); vsApA2.reset()
        vsApB1.reset(); vsApB2.reset()
        vsMicroDelayL.reset(); vsMicroDelayR.reset()
        concertHall.reset(); studioRoom.reset(); largeRoom.reset()
        truePeakLimiter.reset()

        val c = targetConfig
        curMasterWet = if (c.isEffectivelyProcessing) 1f else 0f
        curConcertOn = if (c.concertHallEnabled) 1f else 0f
        curStudioOn = if (c.studioRoomEnabled) 1f else 0f
        curLargeOn = if (c.largeRoomEnabled) 1f else 0f
        curTubeOn = if (c.tubeAmpEnabled) 1f else 0f
        curClarityOn = if (c.clarityEnabled) 1f else 0f
        curBassOn = if (c.bassBoostEnabled) 1f else 0f
        curVsOn = if (c.virtualSurroundEnabled) 1f else 0f

        curConcertInt = c.concertHallIntensity; curConcertDecay = c.concertHallDecay
        curConcertSize = c.concertHallRoomSize; curConcertWet = c.concertHallWetMix
        curStudioInt = c.studioRoomIntensity; curStudioAmb = c.studioRoomAmbience
        curLargeInt = c.largeRoomIntensity; curLargeDim = c.largeRoomDimensions; curLargeDecay = c.largeRoomDecay
        curTubeInt = c.tubeAmpIntensity; curTubeWarmth = c.tubeAmpWarmth
        curClarityInt = c.clarityIntensity; curClarityPres = c.clarityPresence
        curBassInt = c.bassBoostIntensity; curBassDepth = c.bassBoostDepth
        curVsInt = c.virtualSurroundIntensity; curVsWidth = c.virtualSurroundWidth

        invalidateFilters()
        updateBlockFilters(c)
    }

    fun setParameters(config: SoundEffectsConfig, spatialAudioActive: Boolean = false, spatialAudioMode: Int = 0) {
        targetConfig = config.clamped()
        targetSpatialActive = spatialAudioActive
        targetSpatialMode = spatialAudioMode
    }

    fun processFloatArray(input: FloatArray, output: FloatArray, frameCount: Int, inputChannels: Int) {
        if (frameCount <= 0 || (inputChannels != 1 && inputChannels != 2)) return
        val cfg = targetConfig
        val activeNow = cfg.isEffectivelyProcessing
        val tgtMasterWet = if (activeNow) 1f else 0f

        if (!activeNow && curMasterWet < 1e-6f) {
            curMasterWet = 0f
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

        updateBlockFilters(cfg)
        val spatialActive = targetSpatialActive
        val spatialMode = targetSpatialMode
        val reverbSpatialGuard = if (spatialActive && spatialMode >= 1) 0.72f else 1.0f
        val widthSpatialGuard = if (spatialActive) 0.65f else 1.0f

        val tgtConcertOn = if (cfg.concertHallEnabled) 1f else 0f
        val tgtStudioOn = if (cfg.studioRoomEnabled) 1f else 0f
        val tgtLargeOn = if (cfg.largeRoomEnabled) 1f else 0f
        val tgtTubeOn = if (cfg.tubeAmpEnabled) 1f else 0f
        val tgtClarityOn = if (cfg.clarityEnabled) 1f else 0f
        val tgtBassOn = if (cfg.bassBoostEnabled) 1f else 0f
        val tgtVsOn = if (cfg.virtualSurroundEnabled) 1f else 0f

        val s = smoothCoeff
        val isMono = inputChannels == 1

        for (i in 0 until frameCount) {
            val dryL = sanitize(if (isMono) input[i] else input[i * 2])
            val dryR = sanitize(if (isMono) input[i] else input[i * 2 + 1])

            curMasterWet += s * (tgtMasterWet - curMasterWet)
            curConcertOn += s * (tgtConcertOn - curConcertOn)
            curStudioOn += s * (tgtStudioOn - curStudioOn)
            curLargeOn += s * (tgtLargeOn - curLargeOn)
            curTubeOn += s * (tgtTubeOn - curTubeOn)
            curClarityOn += s * (tgtClarityOn - curClarityOn)
            curBassOn += s * (tgtBassOn - curBassOn)
            curVsOn += s * (tgtVsOn - curVsOn)

            curConcertInt += s * (cfg.concertHallIntensity - curConcertInt)
            curConcertDecay += s * (cfg.concertHallDecay - curConcertDecay)
            curConcertSize += s * (cfg.concertHallRoomSize - curConcertSize)
            curConcertWet += s * (cfg.concertHallWetMix - curConcertWet)
            curStudioInt += s * (cfg.studioRoomIntensity - curStudioInt)
            curStudioAmb += s * (cfg.studioRoomAmbience - curStudioAmb)
            curLargeInt += s * (cfg.largeRoomIntensity - curLargeInt)
            curLargeDim += s * (cfg.largeRoomDimensions - curLargeDim)
            curLargeDecay += s * (cfg.largeRoomDecay - curLargeDecay)
            curTubeInt += s * (cfg.tubeAmpIntensity - curTubeInt)
            curTubeWarmth += s * (cfg.tubeAmpWarmth - curTubeWarmth)
            curClarityInt += s * (cfg.clarityIntensity - curClarityInt)
            curClarityPres += s * (cfg.clarityPresence - curClarityPres)
            curBassInt += s * (cfg.bassBoostIntensity - curBassInt)
            curBassDepth += s * (cfg.bassBoostDepth - curBassDepth)
            curVsInt += s * (cfg.virtualSurroundIntensity - curVsInt)
            curVsWidth += s * (cfg.virtualSurroundWidth - curVsWidth)

            var xL = subGuardL.process(dryL)
            var xR = subGuardR.process(dryR)

            // 1. Bass Boost
            if (curBassOn > 1e-4f) {
                val bL = bassMudDipL.process(bassShelfL.process(xL))
                val bR = bassMudDipR.process(bassShelfR.process(xR))
                val headroom = 1f / (1f + 0.22f * curBassOn * curBassInt)
                xL = (xL + curBassOn * (bL - xL)) * headroom
                xR = (xR + curBassOn * (bR - xR)) * headroom
            }

            // 2. Tube Amp
            if (curTubeOn > 1e-4f) {
                val wL = tubeWarmthL.process(xL)
                val wR = tubeWarmthR.process(xR)
                val drive = 1.15f + curTubeInt * 2.65f
                val asymBias = 0.08f + curTubeInt * 0.14f
                val normDiv = max(tanh((drive * 0.88f).toDouble()).toFloat(), 0.55f)
                val biasTanh = tanh(asymBias.toDouble()).toFloat()

                val dL = wL * drive
                val sL = ((tanh((dL + asymBias).toDouble()).toFloat() - biasTanh) / (1f + 0.18f * abs(dL))) / normDiv
                val dR = wR * drive
                val sR = ((tanh((dR + asymBias).toDouble()).toFloat() - biasTanh) / (1f + 0.18f * abs(dR))) / normDiv

                val satL = tubeSmoothLpL.process(tubeDcL.process(sL))
                val satR = tubeSmoothLpR.process(tubeDcR.process(sR))
                val blend = (curTubeOn * (0.45f + 0.50f * curTubeInt)).coerceIn(0f, 0.95f)
                xL = xL * (1f - blend) + satL * blend
                xR = xR * (1f - blend) + satR * blend
            }

            // 3. Clarity
            if (curClarityOn > 1e-4f) {
                val hiSense = 0.5f * (abs(sibSenseHpL.process(xL)) + abs(sibSenseHpR.process(xR)))
                sibEnv += sibEnvCoeff * (hiSense - sibEnv)
                val sibGuard = (1f - max(0f, sibEnv - 0.14f) * 2.6f).coerceIn(0.38f, 1f)
                val cL = clarityAirL.process(clarityDetailL.process(clarityPresL.process(xL)))
                val cR = clarityAirR.process(clarityDetailR.process(clarityPresR.process(xR)))
                val amt = curClarityOn * sibGuard
                val trim = 1f / (1f + 0.12f * amt * curClarityInt)
                xL = (xL + amt * (cL - xL)) * trim
                xR = (xR + amt * (cR - xR)) * trim
            }

            // 4. Virtual Surround
            if (curVsOn > 1e-4f) {
                val lowL = vsLowSplitL.process(xL); val lowR = vsLowSplitR.process(xR)
                val hiL = xL - lowL; val hiR = xR - lowR
                val lowMid = 0.5f * (lowL + lowR)
                val lowSide = 0.5f * (lowL - lowR) * (1f - 0.65f * curVsOn * curVsInt)
                val hiMid = 0.5f * (hiL + hiR); val hiSide = 0.5f * (hiL - hiR)

                val dA = vsApA2.process(vsApA1.process(hiMid + hiSide * 0.25f))
                val dB = vsApB2.process(vsApB1.process(hiMid - hiSide * 0.25f))
                val decorSide = 0.5f * (dA - dB)

                val effAmt = curVsOn * widthSpatialGuard
                val sideGain = 1f + effAmt * curVsWidth * (0.95f + 0.65f * curVsInt)
                val decorGain = effAmt * (if (isMono) 0.55f else 0.30f) * curVsInt * (0.45f + 0.55f * curVsWidth)
                val norm = 1f / sqrt(0.84f + 0.16f * sideGain * sideGain)
                val outSide = (hiSide * sideGain + decorSide * decorGain) * norm

                vsMicroDelayL.push(outSide); vsMicroDelayR.push(-outSide)
                val microCue = effAmt * curVsInt * 0.14f
                val sL = outSide * (1f - microCue) + vsMicroDelayL.readLinear(vsMicroDelaySamples) * microCue
                val sR = -outSide * (1f - microCue) + vsMicroDelayR.readLinear(vsMicroDelaySamples) * microCue

                xL = (lowMid + lowSide) + hiMid + sL
                xR = (lowMid - lowSide) + hiMid + sR
            }

            // 5. Independent Acoustic Spaces
            var revSumL = 0f; var revSumR = 0f; var totalWet = 0f
            if (curConcertOn > 1e-4f) {
                concertHall.processWet(xL, xR, curConcertSize, curConcertDecay, wetScratch)
                val g = curConcertOn * curConcertInt * (0.18f + 0.62f * curConcertWet) * reverbSpatialGuard
                revSumL += wetScratch[0] * g; revSumR += wetScratch[1] * g; totalWet += g
            }
            if (curStudioOn > 1e-4f) {
                studioRoom.processWet(xL, xR, 0.45f + 0.35f * curStudioAmb, curStudioAmb, wetScratch)
                val g = curStudioOn * curStudioInt * (0.16f + 0.44f * curStudioAmb) * reverbSpatialGuard
                revSumL += wetScratch[0] * g; revSumR += wetScratch[1] * g; totalWet += g
            }
            if (curLargeOn > 1e-4f) {
                largeRoom.processWet(xL, xR, curLargeDim, curLargeDecay, wetScratch)
                val g = curLargeOn * curLargeInt * (0.18f + 0.52f * curLargeDim) * reverbSpatialGuard
                revSumL += wetScratch[0] * g; revSumR += wetScratch[1] * g; totalWet += g
            }
            if (totalWet > 1e-5f) {
                val stackNorm = if (totalWet > 0.65f) 0.65f / totalWet else 1f
                val effWet = totalWet * stackNorm
                val directKeep = 1f / sqrt(1f + effWet * effWet * 0.90f)
                xL = xL * directKeep + revSumL * stackNorm
                xR = xR * directKeep + revSumR * stackNorm
            }

            // 6. Master Crossfade + 4x Oversampled Inter-Sample True-Peak Limiter (-0.3 dBTP)
            val preLimL = dryL + curMasterWet * (xL - dryL)
            val preLimR = dryR + curMasterWet * (xR - dryR)
            truePeakLimiter.processStereoSample(preLimL, preLimR, limOutScratch)
            output[i * 2] = limOutScratch[0]
            output[i * 2 + 1] = limOutScratch[1]
        }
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

    private fun invalidateFilters() {
        lastBassDb = -999f; lastBassHz = -999f
        lastTubeWarmthDb = -999f
        lastClarityPresDb = -999f; lastClarityAirDb = -999f
    }

    private fun updateBlockFilters(cfg: SoundEffectsConfig) {
        val bassDb = cfg.bassBoostIntensity.coerceIn(0f, 1f) * 8.5f
        val bassHz = 105f - cfg.bassBoostDepth.coerceIn(0f, 1f) * 40f
        if (abs(bassDb - lastBassDb) >= 0.05f || abs(bassHz - lastBassHz) >= 0.5f) {
            bassShelfL.setLowShelf(sampleRate, bassHz, bassDb, 0.72f)
            bassShelfR.setLowShelf(sampleRate, bassHz, bassDb, 0.72f)
            val mudDipDb = -1.8f * cfg.bassBoostIntensity.coerceIn(0f, 1f)
            bassMudDipL.setPeaking(sampleRate, 260f, mudDipDb, 1.1f)
            bassMudDipR.setPeaking(sampleRate, 260f, mudDipDb, 1.1f)
            lastBassDb = bassDb; lastBassHz = bassHz
        }
        val warmthDb = cfg.tubeAmpWarmth.coerceIn(0f, 1f) * 3.2f
        if (abs(warmthDb - lastTubeWarmthDb) >= 0.05f) {
            tubeWarmthL.setLowShelf(sampleRate, 190f, warmthDb, 0.70f)
            tubeWarmthR.setLowShelf(sampleRate, 190f, warmthDb, 0.70f)
            lastTubeWarmthDb = warmthDb
        }
        val cInt = cfg.clarityIntensity.coerceIn(0f, 1f)
        val cPres = cfg.clarityPresence.coerceIn(0f, 1f)
        val presDb = cInt * (2.2f + 2.6f * cPres)
        val detailDb = cInt * (1.8f + 1.4f * cPres)
        val airDb = cInt * 2.2f
        if (abs(presDb - lastClarityPresDb) >= 0.05f || abs(airDb - lastClarityAirDb) >= 0.05f) {
            clarityPresL.setPeaking(sampleRate, 2800f, presDb, 1.25f)
            clarityPresR.setPeaking(sampleRate, 2800f, presDb, 1.25f)
            clarityDetailL.setPeaking(sampleRate, 6200f, detailDb, 1.6f)
            clarityDetailR.setPeaking(sampleRate, 6200f, detailDb, 1.6f)
            clarityAirL.setHighShelf(sampleRate, 11500f, airDb, 0.7071f)
            clarityAirR.setHighShelf(sampleRate, 11500f, airDb, 0.7071f)
            lastClarityPresDb = presDb; lastClarityAirDb = airDb
        }
    }

    companion object {
        const val PCM_CHUNK_FRAMES = 512

        private fun sanitize(s: Float): Float {
            if (!s.isFinite()) return 0f
            return if (abs(s) < 1e-24f) 0f else s
        }
    }
}
