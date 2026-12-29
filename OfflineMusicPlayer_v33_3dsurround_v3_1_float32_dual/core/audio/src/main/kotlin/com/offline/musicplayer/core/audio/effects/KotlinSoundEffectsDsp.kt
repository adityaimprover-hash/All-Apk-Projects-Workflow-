package com.offline.musicplayer.core.audio.effects

import com.offline.musicplayer.core.audio.spatial.KotlinSpatialAudioDsp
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

class KotlinSoundEffectsDsp {

    private class Biquad {
        var b0 = 1f; var b1 = 0f; var b2 = 0f; var a1 = 0f; var a2 = 0f; var z1 = 0f; var z2 = 0f
        fun reset() { z1 = 0f; z2 = 0f }
        fun setBypass() { b0 = 1f; b1 = 0f; b2 = 0f; a1 = 0f; a2 = 0f }
        fun process(x: Float): Float { val y = b0 * x + z1; z1 = sanitize(b1 * x - a1 * y + z2); z2 = sanitize(b2 * x - a2 * y); return y }

        fun setLowShelf(sampleRate: Float, freqHz: Float, gainDb: Float, q: Float = 0.72f) {
            if (abs(gainDb) < 0.01f) { setBypass(); return }
            val sr = max(sampleRate, 8000f); val fc = freqHz.coerceIn(20f, sr * 0.45f)
            val a = 10.0.pow(gainDb / 40.0).toFloat(); val w0 = (2.0 * PI * fc / sr).toFloat()
            val cosW0 = cos(w0); val alpha = sin(w0) / (2f * max(q, 0.25f)); val twoSqrtAAlpha = 2f * sqrt(a) * alpha
            val a0 = (a + 1f) + (a - 1f) * cosW0 + twoSqrtAAlpha
            b0 = (a * ((a + 1f) - (a - 1f) * cosW0 + twoSqrtAAlpha)) / a0
            b1 = (2f * a * ((a - 1f) - (a + 1f) * cosW0)) / a0
            b2 = (a * ((a + 1f) - (a - 1f) * cosW0 - twoSqrtAAlpha)) / a0
            a1 = (-2f * ((a - 1f) + (a + 1f) * cosW0)) / a0
            a2 = ((a + 1f) + (a - 1f) * cosW0 - twoSqrtAAlpha) / a0
        }

        fun setHighShelf(sampleRate: Float, freqHz: Float, gainDb: Float, q: Float = 0.7071f) {
            if (abs(gainDb) < 0.01f) { setBypass(); return }
            val sr = max(sampleRate, 8000f); val fc = freqHz.coerceIn(800f, sr * 0.45f)
            val a = 10.0.pow(gainDb / 40.0).toFloat(); val w0 = (2.0 * PI * fc / sr).toFloat()
            val cosW0 = cos(w0); val alpha = sin(w0) / (2f * max(q, 0.25f)); val twoSqrtAAlpha = 2f * sqrt(a) * alpha
            val a0 = (a + 1f) - (a - 1f) * cosW0 + twoSqrtAAlpha
            b0 = (a * ((a + 1f) + (a - 1f) * cosW0 + twoSqrtAAlpha)) / a0
            b1 = (-2f * a * ((a - 1f) + (a + 1f) * cosW0)) / a0
            b2 = (a * ((a + 1f) + (a - 1f) * cosW0 - twoSqrtAAlpha)) / a0
            a1 = (2f * ((a - 1f) - (a + 1f) * cosW0)) / a0
            a2 = ((a + 1f) - (a - 1f) * cosW0 - twoSqrtAAlpha) / a0
        }

        fun setPeaking(sampleRate: Float, freqHz: Float, gainDb: Float, q: Float = 1.2f) {
            if (abs(gainDb) < 0.01f) { setBypass(); return }
            val sr = max(sampleRate, 8000f); val fc = freqHz.coerceIn(40f, sr * 0.45f)
            val a = 10.0.pow(gainDb / 40.0).toFloat(); val w0 = (2.0 * PI * fc / sr).toFloat()
            val cosW0 = cos(w0); val alpha = sin(w0) / (2f * max(q, 0.25f)); val a0 = 1f + alpha / a
            b0 = (1f + alpha * a) / a0; b1 = (-2f * cosW0) / a0; b2 = (1f - alpha * a) / a0
            a1 = (-2f * cosW0) / a0; a2 = (1f - alpha / a) / a0
        }

        fun setHighPass(sampleRate: Float, freqHz: Float, q: Float = 0.7071f) {
            val sr = max(sampleRate, 8000f); val fc = freqHz.coerceIn(10f, sr * 0.45f)
            val w0 = (2.0 * PI * fc / sr).toFloat(); val cosW0 = cos(w0); val alpha = sin(w0) / (2f * max(q, 0.25f)); val a0 = 1f + alpha
            b0 = ((1f + cosW0) * 0.5f) / a0; b1 = (-(1f + cosW0)) / a0; b2 = ((1f + cosW0) * 0.5f) / a0
            a1 = (-2f * cosW0) / a0; a2 = (1f - alpha) / a0
        }
    }

    private class OnePoleLP {
        var alpha = 0.2f; var state = 0f
        fun setCutoff(sampleRate: Float, cutoffHz: Float) {
            val sr = max(sampleRate, 8000f); alpha = 1f - exp((-2.0 * PI * cutoffHz.coerceIn(20f, sr * 0.45f) / sr).toFloat())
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
        fun init(maxSamples: Int) { var size = 64; while (size < maxSamples + 8) size = size shl 1; buf = FloatArray(size); mask = size - 1; writeIdx = 0 }
        fun reset() { buf.fill(0f); writeIdx = 0 }
        fun push(x: Float) { buf[writeIdx] = x; writeIdx = (writeIdx + 1) and mask }
        fun readLinear(delaySamples: Float): Float {
            val d = delaySamples.coerceIn(0f, (mask - 2).toFloat()); val dInt = d.toInt(); val frac = d - dInt
            val i0 = (writeIdx - 1 - dInt) and mask; val i1 = (i0 - 1) and mask
            return buf[i0] + frac * (buf[i1] - buf[i0])
        }
    }

    class TruePeakLimiter {
        private val delayL = FloatArray(BUF_SIZE); private val delayR = FloatArray(BUF_SIZE)
        private val peakRing = FloatArray(LOOKAHEAD_SAMPLES); private val hL = FloatArray(FIR_TAPS); private val hR = FloatArray(FIR_TAPS)
        private var writeIdx = 0; private var peakRingIdx = 0; private var attackCoeff = 0.2f; private var releaseCoeff = 0.00025f
        private var holdSamples = 192; private var holdCounter = 0; private var gainEnv = 1f

        fun configure(sampleRate: Float) {
            val sr = max(sampleRate, 8000f)
            attackCoeff = 1f - exp(-1f / (0.00010f * sr)); releaseCoeff = 1f - exp(-1f / (0.085f * sr))
            holdSamples = max(8, (sr * 0.004f).toInt()); reset()
        }
        fun reset() { delayL.fill(0f); delayR.fill(0f); peakRing.fill(0f); writeIdx = 0; peakRingIdx = 0; gainEnv = 1f; holdCounter = 0 }

        fun processStereoSample(inL: Float, inR: Float, out: FloatArray) {
            delayL[writeIdx] = sanitize(inL); delayR[writeIdx] = sanitize(inR)
            for (m in 0 until FIR_TAPS) { val idx = (writeIdx - m) and BUF_MASK; hL[m] = delayL[idx]; hR[m] = delayR[idx] }
            val tpNow = max(detectChannelTruePeak4x(hL), detectChannelTruePeak4x(hR))
            peakRing[peakRingIdx] = tpNow; peakRingIdx = (peakRingIdx + 1) % LOOKAHEAD_SAMPLES
            var windowPeak = tpNow
            for (i in 0 until LOOKAHEAD_SAMPLES) if (peakRing[i] > windowPeak) windowPeak = peakRing[i]
            val desiredGain = if (windowPeak > TARGET_CEILING) TARGET_CEILING / windowPeak else 1f
            if (desiredGain < gainEnv) { gainEnv += attackCoeff * (desiredGain - gainEnv); holdCounter = holdSamples }
            else if (holdCounter > 0) holdCounter--
            else gainEnv += releaseCoeff * (desiredGain - gainEnv)
            val outIdx = (writeIdx - LOOKAHEAD_SAMPLES) and BUF_MASK
            val dL = delayL[outIdx] * gainEnv; val dR = delayR[outIdx] * gainEnv
            writeIdx = (writeIdx + 1) and BUF_MASK
            out[0] = softKneeCeiling(dL); out[1] = softKneeCeiling(dR)
        }

        companion object {
            const val FIR_TAPS = 8; const val LOOKAHEAD_SAMPLES = 8; const val BUF_SIZE = 16; const val BUF_MASK = BUF_SIZE - 1
            const val TARGET_CEILING = 0.942f; const val SOFT_KNEE_START = 0.930f; const val HARD_CEILING = 0.966f
            private val PHASE1 = floatArrayOf(-0.0058264f, +0.0401948f, -0.1398249f, +0.8902301f, +0.2743742f, -0.0767304f, +0.0181583f, -0.0005757f)
            private val PHASE2 = floatArrayOf(-0.0034509f, +0.0391804f, -0.1462624f, +0.6105329f, +0.6105329f, -0.1462624f, +0.0391804f, -0.0034509f)
            private val PHASE3 = floatArrayOf(-0.0005757f, +0.0181583f, -0.0767304f, +0.2743742f, +0.8902301f, -0.1398249f, +0.0401948f, -0.0058264f)

            fun measureStereoTruePeak4x(stereo: FloatArray, frameCount: Int, startFrame: Int = 0): Float {
                if (frameCount <= startFrame) return 0f
                val hL = FloatArray(FIR_TAPS); val hR = FloatArray(FIR_TAPS); var maxTp = 0f
                for (n in max(startFrame, FIR_TAPS) until frameCount) {
                    for (m in 0 until FIR_TAPS) { hL[m] = stereo[(n - m) * 2]; hR[m] = stereo[(n - m) * 2 + 1] }
                    maxTp = max(maxTp, max(detectChannelTruePeak4x(hL), detectChannelTruePeak4x(hR)))
                }
                return maxTp
            }
            private fun detectChannelTruePeak4x(h: FloatArray): Float {
                var tp = abs(h[3]); var p1 = 0f; var p2 = 0f; var p3 = 0f
                for (m in 0 until FIR_TAPS) { val x = h[m]; p1 += PHASE1[m] * x; p2 += PHASE2[m] * x; p3 += PHASE3[m] * x }
                return max(tp, max(abs(p1), max(abs(p2), abs(p3))))
            }
            private fun softKneeCeiling(raw: Float): Float {
                val x = sanitize(raw); val ax = abs(x); if (ax <= SOFT_KNEE_START) return x
                val span = HARD_CEILING - SOFT_KNEE_START
                val shaped = SOFT_KNEE_START + span * tanh(((ax - SOFT_KNEE_START) / span).toDouble()).toFloat()
                return if (x >= 0f) shaped else -shaped
            }
        }
    }

    private data class RoomProfile(
        val preDelayMs: Float, val erTapsMs: FloatArray, val fdnMs: FloatArray,
        val erDampHz: Float, val fdnDampHz: Float, val mudHpHz: Float,
        val minFeedback: Float, val maxFeedback: Float, val erWeight: Float, val tailWeight: Float
    )

    private class AcousticSpaceUnit {
        private var prof = RoomProfile(10f, floatArrayOf(4f, 7f, 10f, 13f, 16f, 19f, 22f, 25f), floatArrayOf(15f, 19f, 23f, 29f), 5000f, 4500f, 200f, 0.3f, 0.6f, 0.5f, 0.5f)
        private var preDelayBase = 480f
        private val preL = DelayLine(); private val preR = DelayLine(); private val erL = DelayLine(); private val erR = DelayLine()
        private val erDampL = OnePoleLP(); private val erDampR = OnePoleLP(); private val erTaps = FloatArray(8)
        private val fdnLines = Array(4) { DelayLine() }; private val fdnDamp = Array(4) { OnePoleLP() }; private val fdnHp = Array(4) { OnePoleHP() }; private val fdnTaps = FloatArray(4)

        fun configure(sr: Float, profile: RoomProfile) {
            prof = profile; preDelayBase = sr * profile.preDelayMs * 0.001f
            val maxPre = (preDelayBase * 1.6f).toInt() + 16; preL.init(maxPre); preR.init(maxPre)
            var maxErMs = 0f; for (i in 0 until 8) { erTaps[i] = sr * profile.erTapsMs[i] * 0.001f; maxErMs = max(maxErMs, profile.erTapsMs[i]) }
            val maxErSamples = (sr * maxErMs * 0.001f * 1.55f).toInt() + 16; erL.init(maxErSamples); erR.init(maxErSamples)
            erDampL.setCutoff(sr, profile.erDampHz); erDampR.setCutoff(sr, profile.erDampHz)
            for (k in 0 until 4) {
                fdnTaps[k] = sr * profile.fdnMs[k] * 0.001f; fdnLines[k].init((fdnTaps[k] * 1.60f).toInt() + 16)
                fdnDamp[k].setCutoff(sr, profile.fdnDampHz); fdnHp[k].setCutoff(sr, profile.mudHpHz)
            }
            reset()
        }
        fun reset() { preL.reset(); preR.reset(); erL.reset(); erR.reset(); erDampL.reset(); erDampR.reset(); for (k in 0 until 4) { fdnLines[k].reset(); fdnDamp[k].reset(); fdnHp[k].reset() } }

        fun processWet(xL: Float, xR: Float, roomScaleParam: Float, decayParam: Float, out: FloatArray) {
            val sizeScale = 0.65f + roomScaleParam.coerceIn(0f, 1f) * 0.75f
            erL.push(erDampL.process(xL)); erR.push(erDampR.process(xR))
            val eL = 0.30f * erL.readLinear(erTaps[0] * sizeScale) + 0.25f * erR.readLinear(erTaps[1] * sizeScale) - 0.20f * erL.readLinear(erTaps[2] * sizeScale) + 0.16f * erR.readLinear(erTaps[3] * sizeScale) - 0.13f * erL.readLinear(erTaps[4] * sizeScale) + 0.10f * erR.readLinear(erTaps[5] * sizeScale) - 0.08f * erL.readLinear(erTaps[6] * sizeScale) + 0.06f * erR.readLinear(erTaps[7] * sizeScale)
            val eR = 0.30f * erR.readLinear(erTaps[0] * sizeScale) + 0.25f * erL.readLinear(erTaps[1] * sizeScale) - 0.20f * erR.readLinear(erTaps[2] * sizeScale) + 0.16f * erL.readLinear(erTaps[3] * sizeScale) - 0.13f * erR.readLinear(erTaps[4] * sizeScale) + 0.10f * erL.readLinear(erTaps[5] * sizeScale) - 0.08f * erR.readLinear(erTaps[6] * sizeScale) + 0.06f * erL.readLinear(erTaps[7] * sizeScale)
            preL.push(xL); preR.push(xR); val pdL = preL.readLinear(preDelayBase * sizeScale); val pdR = preR.readLinear(preDelayBase * sizeScale)
            val d0 = fdnHp[0].process(fdnDamp[0].process(fdnLines[0].readLinear(fdnTaps[0] * sizeScale)))
            val d1 = fdnHp[1].process(fdnDamp[1].process(fdnLines[1].readLinear(fdnTaps[1] * sizeScale)))
            val d2 = fdnHp[2].process(fdnDamp[2].process(fdnLines[2].readLinear(fdnTaps[2] * sizeScale)))
            val d3 = fdnHp[3].process(fdnDamp[3].process(fdnLines[3].readLinear(fdnTaps[3] * sizeScale)))
            val h0 = 0.5f * (d0 + d1 + d2 + d3); val h1 = 0.5f * (d0 - d1 + d2 - d3); val h2 = 0.5f * (d0 + d1 - d2 - d3); val h3 = 0.5f * (d0 - d1 - d2 + d3)
            val fb = prof.minFeedback + decayParam.coerceIn(0f, 1f) * (prof.maxFeedback - prof.minFeedback); val inGain = 0.48f
            fdnLines[0].push(sanitize(h0 * fb + pdL * inGain)); fdnLines[1].push(sanitize(h1 * fb + pdR * inGain))
            fdnLines[2].push(sanitize(h2 * fb + (pdL - pdR) * 0.58f * inGain)); fdnLines[3].push(sanitize(h3 * fb + (pdL + pdR) * 0.58f * inGain))
            out[0] = eL * prof.erWeight + 0.65f * (d0 + d2 - 0.36f * d1) * prof.tailWeight
            out[1] = eR * prof.erWeight + 0.65f * (d1 - d2 + 0.36f * d3) * prof.tailWeight
        }
    }

    private var sampleRate = 48000f; private var smoothCoeff = 0.001f; private var sibEnvCoeff = 0.002f; private var sibEnv = 0f
    @Volatile private var targetConfig = SoundEffectsConfig.DEFAULT
    @Volatile private var targetSpatialActive = false; @Volatile private var targetSpatialMode = 0
    @Volatile private var targetRouteProfile = KotlinSpatialAudioDsp.ROUTE_UNKNOWN_SYSTEM

    private var curMasterWet = 0f; private var curConcertOn = 0f; private var curStudioOn = 0f
    private var curTubeOn = 0f; private var curClarityOn = 0f; private var curBassOn = 0f
    private var curConcertInt = 0.60f; private var curConcertDecay = 0.65f; private var curConcertSize = 0.72f; private var curConcertWet = 0.45f
    private var curStudioInt = 0.55f; private var curStudioAmb = 0.45f; private var curTubeInt = 0.55f; private var curTubeWarmth = 0.50f
    private var curClarityInt = 0.55f; private var curClarityPres = 0.50f; private var curBassInt = 0.55f; private var curBassDepth = 0.50f
    private var lastRouteProfile = -1; private var lastBassDb = -999f; private var lastBassHz = -999f
    private var lastTubeWarmthDb = -999f; private var lastClarityPresDb = -999f; private var lastClarityAirDb = -999f

    private val subGuardL = Biquad(); private val subGuardR = Biquad()
    private val bassShelfL = Biquad(); private val bassShelfR = Biquad(); private val bassMudDipL = Biquad(); private val bassMudDipR = Biquad()
    private val tubeWarmthL = Biquad(); private val tubeWarmthR = Biquad(); private val tubeDcL = OnePoleHP(); private val tubeDcR = OnePoleHP()
    private val tubeSmoothLpL = OnePoleLP(); private val tubeSmoothLpR = OnePoleLP()
    private val clarityBoxDipL = Biquad(); private val clarityBoxDipR = Biquad()
    private val clarityPresL = Biquad(); private val clarityPresR = Biquad()
    private val clarityDetailL = Biquad(); private val clarityDetailR = Biquad()
    private val clarityAirL = Biquad(); private val clarityAirR = Biquad()
    private val sibSenseHpL = OnePoleHP(); private val sibSenseHpR = OnePoleHP()
    private val vocalProtectLp = OnePoleLP(); private val vocalProtectHp = OnePoleHP()
    private val studioDefL = Biquad(); private val studioDefR = Biquad()
    private val concertHall = AcousticSpaceUnit(); private val studioRoom = AcousticSpaceUnit()
    private val truePeakLimiter = TruePeakLimiter()
    private val wetScratch = FloatArray(2); private val limOutScratch = FloatArray(2)
    private val chunkIn = FloatArray(PCM_CHUNK_FRAMES * 2); private val chunkOut = FloatArray(PCM_CHUNK_FRAMES * 2)

    init { configure(48000) }

    fun configure(sampleRateHz: Int) {
        sampleRate = sampleRateHz.coerceIn(8000, 384000).toFloat()
        smoothCoeff = 1f - exp(-1f / (0.020f * sampleRate)); sibEnvCoeff = 1f - exp(-1f / (0.007f * sampleRate))
        tubeDcL.setCutoff(sampleRate, 18f); tubeDcR.setCutoff(sampleRate, 18f)
        tubeSmoothLpL.setCutoff(sampleRate, 9400f); tubeSmoothLpR.setCutoff(sampleRate, 9400f)
        sibSenseHpL.setCutoff(sampleRate, 5800f); sibSenseHpR.setCutoff(sampleRate, 5800f)
        vocalProtectLp.setCutoff(sampleRate, 3100f); vocalProtectHp.setCutoff(sampleRate, 320f)
        studioDefL.setPeaking(sampleRate, 2400f, 1.0f, 1.3f); studioDefR.setPeaking(sampleRate, 2400f, 1.0f, 1.3f)
        concertHall.configure(sampleRate, RoomProfile(24.0f, floatArrayOf(11.3f, 17.9f, 24.7f, 31.9f, 38.3f, 44.9f, 51.7f, 58.7f), floatArrayOf(37.3f, 46.7f, 57.1f, 68.3f), 4400f, 3600f, 185f, 0.54f, 0.82f, 0.44f, 0.80f))
        studioRoom.configure(sampleRate, RoomProfile(6.0f, floatArrayOf(3.9f, 6.3f, 8.9f, 11.3f, 13.9f, 16.7f, 19.1f, 21.7f), floatArrayOf(13.7f, 17.9f, 22.3f, 27.1f), 7000f, 6400f, 240f, 0.24f, 0.46f, 0.68f, 0.36f))
        truePeakLimiter.configure(sampleRate); invalidateFilters(); resetState()
    }

    fun resetState() {
        subGuardL.reset(); subGuardR.reset(); bassShelfL.reset(); bassShelfR.reset(); bassMudDipL.reset(); bassMudDipR.reset()
        tubeWarmthL.reset(); tubeWarmthR.reset(); tubeDcL.reset(); tubeDcR.reset(); tubeSmoothLpL.reset(); tubeSmoothLpR.reset()
        clarityBoxDipL.reset(); clarityBoxDipR.reset(); clarityPresL.reset(); clarityPresR.reset(); clarityDetailL.reset(); clarityDetailR.reset()
        clarityAirL.reset(); clarityAirR.reset(); sibSenseHpL.reset(); sibSenseHpR.reset(); sibEnv = 0f
        vocalProtectLp.reset(); vocalProtectHp.reset(); studioDefL.reset(); studioDefR.reset()
        concertHall.reset(); studioRoom.reset(); truePeakLimiter.reset()
        val c = targetConfig
        curMasterWet = if (c.isEffectivelyProcessing) 1f else 0f
        curConcertOn = if (c.concertHallEnabled) 1f else 0f; curStudioOn = if (c.studioRoomEnabled) 1f else 0f
        curTubeOn = if (c.tubeAmpEnabled) 1f else 0f; curClarityOn = if (c.clarityEnabled) 1f else 0f; curBassOn = if (c.bassBoostEnabled) 1f else 0f
        curConcertInt = c.concertHallIntensity; curConcertDecay = c.concertHallDecay; curConcertSize = c.concertHallRoomSize; curConcertWet = c.concertHallWetMix
        curStudioInt = c.studioRoomIntensity; curStudioAmb = c.studioRoomAmbience; curTubeInt = c.tubeAmpIntensity; curTubeWarmth = c.tubeAmpWarmth
        curClarityInt = c.clarityIntensity; curClarityPres = c.clarityPresence; curBassInt = c.bassBoostIntensity; curBassDepth = c.bassBoostDepth
        invalidateFilters(); updateBlockFilters(c)
    }

    fun setParameters(config: SoundEffectsConfig, spatialAudioActive: Boolean = false, spatialAudioMode: Int = 0, routeProfile: Int = KotlinSpatialAudioDsp.ROUTE_UNKNOWN_SYSTEM) {
        targetConfig = config.clamped(); targetSpatialActive = spatialAudioActive; targetSpatialMode = spatialAudioMode
        targetRouteProfile = routeProfile.coerceIn(KotlinSpatialAudioDsp.ROUTE_WIRED_HEADPHONES, KotlinSpatialAudioDsp.ROUTE_UNKNOWN_SYSTEM)
    }

    fun processFloatArray(input: FloatArray, output: FloatArray, frameCount: Int, inputChannels: Int) {
        if (frameCount <= 0 || (inputChannels != 1 && inputChannels != 2)) return
        val cfg = targetConfig; val activeNow = cfg.isEffectivelyProcessing; val tgtMasterWet = if (activeNow) 1f else 0f
        if (!activeNow && curMasterWet < 1e-6f) {
            curMasterWet = 0f
            if (inputChannels == 2) {
                for (i in 0 until frameCount * 2) { val v = input[i]; output[i] = if (v.isFinite()) v else 0f }
            } else {
                for (i in 0 until frameCount) { val m = if (input[i].isFinite()) input[i] else 0f; output[i * 2] = m; output[i * 2 + 1] = m }
            }
            return
        }
        updateBlockFilters(cfg)
        val reverbSpatialGuard = if (targetSpatialActive && targetSpatialMode >= 2) 0.72f else 1.0f
        val tgtConcertOn = if (cfg.concertHallEnabled) 1f else 0f; val tgtStudioOn = if (cfg.studioRoomEnabled) 1f else 0f
        val tgtTubeOn = if (cfg.tubeAmpEnabled) 1f else 0f; val tgtClarityOn = if (cfg.clarityEnabled) 1f else 0f; val tgtBassOn = if (cfg.bassBoostEnabled) 1f else 0f
        val s = smoothCoeff; val isMono = inputChannels == 1

        for (i in 0 until frameCount) {
            val dryL = sanitize(if (isMono) input[i] else input[i * 2])
            val dryR = sanitize(if (isMono) input[i] else input[i * 2 + 1])
            curMasterWet += s * (tgtMasterWet - curMasterWet); curConcertOn += s * (tgtConcertOn - curConcertOn); curStudioOn += s * (tgtStudioOn - curStudioOn)
            curTubeOn += s * (tgtTubeOn - curTubeOn); curClarityOn += s * (tgtClarityOn - curClarityOn); curBassOn += s * (tgtBassOn - curBassOn)
            curConcertInt += s * (cfg.concertHallIntensity - curConcertInt); curConcertDecay += s * (cfg.concertHallDecay - curConcertDecay)
            curConcertSize += s * (cfg.concertHallRoomSize - curConcertSize); curConcertWet += s * (cfg.concertHallWetMix - curConcertWet)
            curStudioInt += s * (cfg.studioRoomIntensity - curStudioInt); curStudioAmb += s * (cfg.studioRoomAmbience - curStudioAmb)
            curTubeInt += s * (cfg.tubeAmpIntensity - curTubeInt); curTubeWarmth += s * (cfg.tubeAmpWarmth - curTubeWarmth)
            curClarityInt += s * (cfg.clarityIntensity - curClarityInt); curClarityPres += s * (cfg.clarityPresence - curClarityPres)
            curBassInt += s * (cfg.bassBoostIntensity - curBassInt); curBassDepth += s * (cfg.bassBoostDepth - curBassDepth)

            var xL = subGuardL.process(dryL); var xR = subGuardR.process(dryR)
            if (curBassOn > 1e-4f) {
                val bL = bassMudDipL.process(bassShelfL.process(xL)); val bR = bassMudDipR.process(bassShelfR.process(xR))
                val headroom = 1f / (1f + 0.24f * curBassOn * curBassInt)
                xL = (xL + curBassOn * (bL - xL)) * headroom; xR = (xR + curBassOn * (bR - xR)) * headroom
            }
            if (curTubeOn > 1e-4f) {
                val wL = tubeWarmthL.process(xL); val wR = tubeWarmthR.process(xR)
                val drive = 1.25f + curTubeInt * 2.95f; val asymBias = 0.09f + curTubeInt * 0.16f
                val normDiv = max(tanh((drive * 0.88f).toDouble()).toFloat(), 0.55f); val biasTanh = tanh(asymBias.toDouble()).toFloat()
                val dL = wL * drive; val sL = ((tanh((dL + asymBias).toDouble()).toFloat() - biasTanh) / (1f + 0.20f * abs(dL))) / normDiv
                val dR = wR * drive; val sR = ((tanh((dR + asymBias).toDouble()).toFloat() - biasTanh) / (1f + 0.20f * abs(dR))) / normDiv
                val satL = tubeSmoothLpL.process(tubeDcL.process(sL)); val satR = tubeSmoothLpR.process(tubeDcR.process(sR))
                val blend = (curTubeOn * (0.48f + 0.48f * curTubeInt)).coerceIn(0f, 0.96f)
                xL = xL * (1f - blend) + satL * blend; xR = xR * (1f - blend) + satR * blend
            }
            if (curClarityOn > 1e-4f) {
                val hiSense = 0.5f * (abs(sibSenseHpL.process(xL)) + abs(sibSenseHpR.process(xR)))
                sibEnv += sibEnvCoeff * (hiSense - sibEnv)
                val sibGuard = (1f - max(0f, sibEnv - 0.09f) * 4.2f).coerceIn(0.22f, 1f)
                val cL = clarityAirL.process(clarityDetailL.process(clarityPresL.process(clarityBoxDipL.process(xL))))
                val cR = clarityAirR.process(clarityDetailR.process(clarityPresR.process(clarityBoxDipR.process(xR))))
                val amt = curClarityOn * sibGuard; val trim = 1f / (1f + 0.13f * curClarityOn * curClarityInt)
                xL = (xL + amt * (cL - xL)) * trim; xR = (xR + amt * (cR - xR)) * trim
            }
            var revSumL = 0f; var revSumR = 0f; var totalWet = 0f
            if (curConcertOn > 1e-4f || curStudioOn > 1e-4f) {
                val vocalBand = vocalProtectHp.process(vocalProtectLp.process(0.5f * (xL + xR)))
                val feedL = xL - vocalBand * 0.22f; val feedR = xR - vocalBand * 0.22f
                if (curConcertOn > 1e-4f) {
                    concertHall.processWet(feedL, feedR, curConcertSize, curConcertDecay, wetScratch)
                    val g = curConcertOn * curConcertInt * (0.20f + 0.65f * curConcertWet) * reverbSpatialGuard
                    revSumL += wetScratch[0] * g; revSumR += wetScratch[1] * g; totalWet += g
                }
                if (curStudioOn > 1e-4f) {
                    studioRoom.processWet(feedL, feedR, 0.45f + 0.35f * curStudioAmb, curStudioAmb, wetScratch)
                    val g = curStudioOn * curStudioInt * (0.18f + 0.48f * curStudioAmb) * reverbSpatialGuard
                    revSumL += wetScratch[0] * g; revSumR += wetScratch[1] * g; totalWet += g
                    val defAmt = curStudioOn * curStudioInt * 0.45f
                    xL += defAmt * (studioDefL.process(xL) - xL); xR += defAmt * (studioDefR.process(xR) - xR)
                }
            }
            if (totalWet > 1e-5f) {
                val stackNorm = if (totalWet > 0.68f) 0.68f / totalWet else 1f
                val effWet = totalWet * stackNorm
                val directKeep = 1f / sqrt(1f + effWet * effWet * 0.90f)
                xL = xL * directKeep + revSumL * stackNorm; xR = xR * directKeep + revSumR * stackNorm
            }
            truePeakLimiter.processStereoSample(dryL + curMasterWet * (xL - dryL), dryR + curMasterWet * (xR - dryR), limOutScratch)
            output[i * 2] = limOutScratch[0]; output[i * 2 + 1] = limOutScratch[1]
        }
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

    private fun invalidateFilters() { lastRouteProfile = -1; lastBassDb = -999f; lastBassHz = -999f; lastTubeWarmthDb = -999f; lastClarityPresDb = -999f; lastClarityAirDb = -999f }

    private fun updateBlockFilters(cfg: SoundEffectsConfig) {
        val route = targetRouteProfile
        val isBuiltInSpeaker = route == KotlinSpatialAudioDsp.ROUTE_BUILT_IN_SPEAKER
        val isBtSpeaker = route == KotlinSpatialAudioDsp.ROUTE_BLUETOOTH_SPEAKER
        val isUnknown = route == KotlinSpatialAudioDsp.ROUTE_UNKNOWN_SYSTEM
        if (route != lastRouteProfile) {
            val hpHz = if (isBuiltInSpeaker) 58f else if (isBtSpeaker) 42f else if (isUnknown) 35f else 26f
            subGuardL.setHighPass(sampleRate, hpHz, 0.7071f); subGuardR.setHighPass(sampleRate, hpHz, 0.7071f)
            lastRouteProfile = route; lastBassDb = -999f
        }
        val bassInt = cfg.bassBoostIntensity.coerceIn(0f, 1f); val bassDepth = cfg.bassBoostDepth.coerceIn(0f, 1f)
        val bassDb = bassInt * (if (isBuiltInSpeaker) 5.0f else if (isBtSpeaker) 7.8f else 9.5f)
        val bassHz = if (isBuiltInSpeaker) 112f else 102f - bassDepth * 40f
        if (abs(bassDb - lastBassDb) >= 0.05f || abs(bassHz - lastBassHz) >= 0.5f) {
            bassShelfL.setLowShelf(sampleRate, bassHz, bassDb, 0.72f); bassShelfR.setLowShelf(sampleRate, bassHz, bassDb, 0.72f)
            bassMudDipL.setPeaking(sampleRate, 255f, -2.2f * bassInt, 1.15f); bassMudDipR.setPeaking(sampleRate, 255f, -2.2f * bassInt, 1.15f)
            lastBassDb = bassDb; lastBassHz = bassHz
        }
        val warmthDb = cfg.tubeAmpWarmth.coerceIn(0f, 1f) * 3.8f
        if (abs(warmthDb - lastTubeWarmthDb) >= 0.05f) {
            tubeWarmthL.setLowShelf(sampleRate, 185f, warmthDb, 0.70f); tubeWarmthR.setLowShelf(sampleRate, 185f, warmthDb, 0.70f)
            lastTubeWarmthDb = warmthDb
        }
        val cInt = cfg.clarityIntensity.coerceIn(0f, 1f); val cPres = cfg.clarityPresence.coerceIn(0f, 1f)
        val presDb = cInt * (2.6f + 2.6f * cPres); val detailDb = cInt * (2.0f + 1.6f * cPres); val airDb = cInt * 2.2f
        if (abs(presDb - lastClarityPresDb) >= 0.05f || abs(airDb - lastClarityAirDb) >= 0.05f) {
            clarityBoxDipL.setPeaking(sampleRate, 320f, -1.2f * cInt, 1.2f); clarityBoxDipR.setPeaking(sampleRate, 320f, -1.2f * cInt, 1.2f)
            clarityPresL.setPeaking(sampleRate, 2700f, presDb, 1.25f); clarityPresR.setPeaking(sampleRate, 2700f, presDb, 1.25f)
            clarityDetailL.setPeaking(sampleRate, 5600f, detailDb, 1.6f); clarityDetailR.setPeaking(sampleRate, 5600f, detailDb, 1.6f)
            clarityAirL.setHighShelf(sampleRate, 11500f, airDb, 0.7071f); clarityAirR.setHighShelf(sampleRate, 11500f, airDb, 0.7071f)
            lastClarityPresDb = presDb; lastClarityAirDb = airDb
        }
    }

    companion object {
        const val PCM_CHUNK_FRAMES = 512
        private fun sanitize(s: Float): Float = if (!s.isFinite() || abs(s) < 1e-24f) 0f else s
    }
}
