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
 * Pure-Kotlin mirror of the native C++17 `SpatialAudioDspEngine` (`spatial_audio_dsp.h`).
 * Provides identical real-time PCM spatialization on JVM unit tests or environments where
 * `libmusic_audio_engine.so` is not loaded.
 */
class KotlinSpatialAudioDsp {

    private class Biquad {
        var b0 = 1f; var b1 = 0f; var b2 = 0f
        var a1 = 0f; var a2 = 0f
        var z1 = 0f; var z2 = 0f

        fun reset() { z1 = 0f; z2 = 0f }

        fun process(x: Float): Float {
            val y = b0 * x + z1
            z1 = sanitize(b1 * x - a1 * y + z2)
            z2 = sanitize(b2 * x - a2 * y)
            return y
        }

        fun setLowShelf(sampleRate: Float, freqHz: Float, gainDb: Float, q: Float = 0.75f) {
            if (abs(gainDb) < 0.01f) {
                b0 = 1f; b1 = 0f; b2 = 0f; a1 = 0f; a2 = 0f
                return
            }
            val sr = max(sampleRate, 8000f)
            val fc = freqHz.coerceIn(20f, sr * 0.45f)
            val a = 10.0.pow(gainDb / 40.0).toFloat()
            val w0 = (2.0 * PI * fc / sr).toFloat()
            val cosW0 = cos(w0)
            val sinW0 = sin(w0)
            val alpha = sinW0 / (2f * max(q, 0.25f))
            val twoSqrtAAlpha = 2f * sqrt(a) * alpha

            val a0 = (a + 1f) + (a - 1f) * cosW0 + twoSqrtAAlpha
            b0 = (a * ((a + 1f) - (a - 1f) * cosW0 + twoSqrtAAlpha)) / a0
            b1 = (2f * a * ((a - 1f) - (a + 1f) * cosW0)) / a0
            b2 = (a * ((a + 1f) - (a - 1f) * cosW0 - twoSqrtAAlpha)) / a0
            a1 = (-2f * ((a - 1f) + (a + 1f) * cosW0)) / a0
            a2 = ((a + 1f) + (a - 1f) * cosW0 - twoSqrtAAlpha) / a0
        }

        fun setHighPass(sampleRate: Float, freqHz: Float, q: Float = 0.7071f) {
            val sr = max(sampleRate, 8000f)
            val fc = freqHz.coerceIn(10f, sr * 0.45f)
            val w0 = (2.0 * PI * fc / sr).toFloat()
            val cosW0 = cos(w0)
            val sinW0 = sin(w0)
            val alpha = sinW0 / (2f * max(q, 0.25f))
            val a0 = 1f + alpha
            b0 = ((1f + cosW0) * 0.5f) / a0
            b1 = (-(1f + cosW0)) / a0
            b2 = ((1f + cosW0) * 0.5f) / a0
            a1 = (-2f * cosW0) / a0
            a2 = (1f - alpha) / a0
        }

        fun setPeaking(sampleRate: Float, freqHz: Float, gainDb: Float, q: Float = 1.2f) {
            if (abs(gainDb) < 0.01f) {
                b0 = 1f; b1 = 0f; b2 = 0f; a1 = 0f; a2 = 0f
                return
            }
            val sr = max(sampleRate, 8000f)
            val fc = freqHz.coerceIn(40f, sr * 0.45f)
            val a = 10.0.pow(gainDb / 40.0).toFloat()
            val w0 = (2.0 * PI * fc / sr).toFloat()
            val cosW0 = cos(w0)
            val sinW0 = sin(w0)
            val alpha = sinW0 / (2f * max(q, 0.25f))
            val a0 = 1f + alpha / a
            b0 = (1f + alpha * a) / a0
            b1 = (-2f * cosW0) / a0
            b2 = (1f - alpha * a) / a0
            a1 = (-2f * cosW0) / a0
            a2 = (1f - alpha / a) / a0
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

    private class DelayLine {
        var buf = FloatArray(64)
        var mask = 63
        var writeIdx = 0

        fun init(maxSamples: Int) {
            var size = 64
            while (size < maxSamples + 4) size = size shl 1
            buf = FloatArray(size)
            mask = size - 1
            writeIdx = 0
        }

        fun reset() {
            buf.fill(0f)
            writeIdx = 0
        }

        fun push(x: Float) {
            buf[writeIdx] = x
            writeIdx = (writeIdx + 1) and mask
        }

        fun readLinear(delaySamples: Float): Float {
            val d = delaySamples.coerceIn(0f, (mask - 1).toFloat())
            val dInt = d.toInt()
            val frac = d - dInt
            val i0 = (writeIdx - 1 - dInt) and mask
            val i1 = (i0 - 1) and mask
            return buf[i0] + frac * (buf[i1] - buf[i0])
        }
    }

    private class AllpassFilter {
        val line = DelayLine()
        var delaySamples = 64f
        var feedback = 0.45f

        fun init(sampleRate: Float, delayMs: Float, g: Float) {
            delaySamples = max(4f, sampleRate * delayMs * 0.001f)
            feedback = g.coerceIn(-0.75f, 0.75f)
            line.init(delaySamples.toInt() + 8)
        }

        fun reset() { line.reset() }

        fun process(x: Float): Float {
            val delayed = line.readLinear(delaySamples)
            val v = sanitize(x + feedback * delayed)
            line.push(v)
            return delayed - feedback * v
        }
    }

    private var sampleRate = 48000f
    private var smoothCoeff = 0.001f
    private var limAttack = 0.04f
    private var limRelease = 0.00025f
    private var limEnv = 1f

    @Volatile private var targetEnabled = false
    @Volatile private var targetIntensity = 0.45f
    @Volatile private var targetWidth = 0.40f
    @Volatile private var targetDepth = 0.30f
    @Volatile private var targetBass = 0.20f
    @Volatile private var targetCrossfeed = 0.35f
    @Volatile private var targetAzimuth = 0f

    private var curWet = 0f
    private var curIntensity = 0.45f
    private var curWidth = 0.40f
    private var curDepth = 0.30f
    private var curBass = 0.20f
    private var curCrossfeed = 0.35f
    private var curAzimuth = 0f
    private var lastBassDb = -999f

    private val dcHpL = Biquad(); private val dcHpR = Biquad()
    private val bassShelfL = Biquad(); private val bassShelfR = Biquad()
    private val bassSplitLpL = OnePoleLP(); private val bassSplitLpR = OnePoleLP()
    private val crossfeedLpL = OnePoleLP(); private val crossfeedLpR = OnePoleLP()
    private val headShadowLpL = OnePoleLP(); private val headShadowLpR = OnePoleLP()
    private val pinnaPresenceL = Biquad(); private val pinnaPresenceR = Biquad()
    private val pinnaNotchL = Biquad(); private val pinnaNotchR = Biquad()
    private val reflDampLpL = OnePoleLP(); private val reflDampLpR = OnePoleLP()

    private val itdDelayL = DelayLine(); private val itdDelayR = DelayLine()
    private val crossfeedDelayL = DelayLine(); private val crossfeedDelayR = DelayLine()
    private val erDelayL = DelayLine(); private val erDelayR = DelayLine()
    private val ap1L = AllpassFilter(); private val ap2L = AllpassFilter()
    private val ap1R = AllpassFilter(); private val ap2R = AllpassFilter()
    private val erTaps = FloatArray(6)
    private var crossfeedDelaySamples = 13.4f

    private var scratchIn = FloatArray(0)
    private var scratchOut = FloatArray(0)

    init {
        configure(48000)
    }

    fun configure(sampleRateHz: Int) {
        sampleRate = sampleRateHz.coerceIn(8000, 384000).toFloat()
        smoothCoeff = 1f - exp(-1f / (0.020f * sampleRate))
        limAttack = 1f - exp(-1f / (0.0005f * sampleRate))
        limRelease = 1f - exp(-1f / (0.080f * sampleRate))

        dcHpL.setHighPass(sampleRate, 28f, 0.7071f)
        dcHpR.setHighPass(sampleRate, 28f, 0.7071f)
        bassSplitLpL.setCutoff(sampleRate, 140f)
        bassSplitLpR.setCutoff(sampleRate, 140f)
        crossfeedLpL.setCutoff(sampleRate, 700f)
        crossfeedLpR.setCutoff(sampleRate, 700f)
        headShadowLpL.setCutoff(sampleRate, 1450f)
        headShadowLpR.setCutoff(sampleRate, 1450f)
        reflDampLpL.setCutoff(sampleRate, 5200f)
        reflDampLpR.setCutoff(sampleRate, 5200f)

        pinnaPresenceL.setPeaking(sampleRate, 4500f, 1.8f, 1.4f)
        pinnaPresenceR.setPeaking(sampleRate, 4500f, 1.8f, 1.4f)
        pinnaNotchL.setPeaking(sampleRate, 8200f, -1.6f, 2.2f)
        pinnaNotchR.setPeaking(sampleRate, 8200f, -1.6f, 2.2f)

        val maxItd = (sampleRate * 0.004f).toInt() + 8
        itdDelayL.init(maxItd); itdDelayR.init(maxItd)
        crossfeedDelayL.init(maxItd); crossfeedDelayR.init(maxItd)

        val maxEr = (sampleRate * 0.060f).toInt() + 16
        erDelayL.init(maxEr); erDelayR.init(maxEr)

        ap1L.init(sampleRate, 4.7f, 0.46f)
        ap2L.init(sampleRate, 6.1f, 0.42f)
        ap1R.init(sampleRate, 5.3f, 0.46f)
        ap2R.init(sampleRate, 7.1f, 0.42f)

        val erMs = floatArrayOf(7.3f, 11.7f, 17.9f, 23.1f, 31.3f, 38.9f)
        for (i in 0 until 6) erTaps[i] = sampleRate * erMs[i] * 0.001f
        crossfeedDelaySamples = sampleRate * 0.00028f

        resetState()
    }

    fun resetState() {
        dcHpL.reset(); dcHpR.reset()
        bassShelfL.reset(); bassShelfR.reset()
        bassSplitLpL.reset(); bassSplitLpR.reset()
        crossfeedLpL.reset(); crossfeedLpR.reset()
        headShadowLpL.reset(); headShadowLpR.reset()
        pinnaPresenceL.reset(); pinnaPresenceR.reset()
        pinnaNotchL.reset(); pinnaNotchR.reset()
        reflDampLpL.reset(); reflDampLpR.reset()
        itdDelayL.reset(); itdDelayR.reset()
        crossfeedDelayL.reset(); crossfeedDelayR.reset()
        erDelayL.reset(); erDelayR.reset()
        ap1L.reset(); ap2L.reset()
        ap1R.reset(); ap2R.reset()
        limEnv = 1f

        curWet = if (targetEnabled) 1f else 0f
        curIntensity = targetIntensity
        curWidth = targetWidth
        curDepth = targetDepth
        curBass = targetBass
        curCrossfeed = targetCrossfeed
        curAzimuth = targetAzimuth
        lastBassDb = -999f
        updateBassShelf(curBass)
    }

    fun setParameters(config: SpatialAudioConfig) {
        val c = config.clamped()
        targetEnabled = c.enabled
        targetIntensity = c.spatialIntensity
        targetWidth = c.stereoWidth
        targetDepth = c.surroundDepth
        targetBass = c.bassEnhancement
        targetCrossfeed = c.crossfeed
        targetAzimuth = c.azimuthDegrees
    }

    fun processFloatArray(input: FloatArray, output: FloatArray, frameCount: Int, inputChannels: Int) {
        if (frameCount <= 0) return
        val wantEnabled = targetEnabled
        val tgtWet = if (wantEnabled) 1f else 0f

        if (!wantEnabled && curWet < 1e-6f) {
            curWet = 0f
            if (inputChannels == 2) {
                input.copyInto(output, destinationOffset = 0, startIndex = 0, endIndex = frameCount * 2)
            } else {
                for (i in 0 until frameCount) {
                    val m = input[i]
                    output[i * 2] = m
                    output[i * 2 + 1] = m
                }
            }
            return
        }

        val tgtIntensity = targetIntensity
        val tgtWidth = targetWidth
        val tgtDepth = targetDepth
        val tgtBass = targetBass
        val tgtCrossfeed = targetCrossfeed
        val tgtAzimuth = targetAzimuth

        val nextBass = curBass + (tgtBass - curBass) * min(1f, smoothCoeff * frameCount)
        updateBassShelf(nextBass)

        val s = smoothCoeff
        val isMono = inputChannels == 1
        val baseHrtfItdSamples = sampleRate * 0.00022f

        for (i in 0 until frameCount) {
            val dryL = sanitize(if (isMono) input[i] else input[i * 2])
            val dryR = sanitize(if (isMono) input[i] else input[i * 2 + 1])

            curWet += s * (tgtWet - curWet)
            curIntensity += s * (tgtIntensity - curIntensity)
            curWidth += s * (tgtWidth - curWidth)
            curDepth += s * (tgtDepth - curDepth)
            curBass += s * (tgtBass - curBass)
            curCrossfeed += s * (tgtCrossfeed - curCrossfeed)
            curAzimuth += s * (tgtAzimuth - curAzimuth)

            val xL = bassShelfL.process(dcHpL.process(dryL))
            val xR = bassShelfR.process(dcHpR.process(dryR))

            val lowL = bassSplitLpL.process(xL)
            val lowR = bassSplitLpR.process(xR)
            val hiL = xL - lowL
            val hiR = xR - lowR

            val lowMid = 0.5f * (lowL + lowR)
            val hiMid = 0.5f * (hiL + hiR)
            val hiSide = 0.5f * (hiL - hiR)

            val widthGain = 0.70f + curWidth * 1.30f
            val midAtten = 1f - 0.14f * curWidth
            val widthNorm = 1f / sqrt(0.65f * midAtten * midAtten + 0.35f * widthGain * widthGain)
            val wideHiL = (hiMid * midAtten + hiSide * widthGain) * widthNorm
            val wideHiR = (hiMid * midAtten - hiSide * widthGain) * widthNorm

            val lowSide = 0.5f * (lowL - lowR) * (1f - 0.55f * curIntensity)
            val wL = (lowMid + lowSide) + wideHiL
            val wR = (lowMid - lowSide) + wideHiR

            crossfeedDelayL.push(crossfeedLpL.process(wL))
            crossfeedDelayR.push(crossfeedLpR.process(wR))
            val cfAmt = curCrossfeed * 0.34f
            val cfNorm = 1f / (1f + cfAmt * 0.65f)
            val cfL = (wL + cfAmt * crossfeedDelayR.readLinear(crossfeedDelaySamples)) * cfNorm
            val cfR = (wR + cfAmt * crossfeedDelayL.readLinear(crossfeedDelaySamples)) * cfNorm

            val thetaRad = (abs(curAzimuth) * PI / 180.0).toFloat()
            val woodworthSec = (0.0875f / 343f) * (thetaRad + sin(thetaRad))
            val dynItdSamples = woodworthSec * sampleRate

            val delayL = (if (curAzimuth > 0f) dynItdSamples else 0f) + baseHrtfItdSamples * curIntensity * 0.35f
            val delayR = (if (curAzimuth < 0f) dynItdSamples else 0f) + baseHrtfItdSamples * curIntensity * 0.35f

            itdDelayL.push(cfL)
            itdDelayR.push(cfR)
            val itdL = itdDelayL.readLinear(delayL)
            val itdR = itdDelayR.readLinear(delayR)

            val shadowBlendL = if (curAzimuth > 0f) (curAzimuth / 60f).coerceIn(0f, 1f) * 0.55f else 0f
            val shadowBlendR = if (curAzimuth < 0f) (-curAzimuth / 60f).coerceIn(0f, 1f) * 0.55f else 0f
            val ildGainL = 1f - shadowBlendL * 0.38f
            val ildGainR = 1f - shadowBlendR * 0.38f

            val shL = (itdL * (1f - shadowBlendL) + headShadowLpL.process(itdL) * shadowBlendL) * ildGainL
            val shR = (itdR * (1f - shadowBlendR) + headShadowLpR.process(itdR) * shadowBlendR) * ildGainR

            val pinnaL = pinnaNotchL.process(pinnaPresenceL.process(shL))
            val pinnaR = pinnaNotchR.process(pinnaPresenceR.process(shR))
            val hrtfBlend = curIntensity * 0.65f
            val hrtfL = shL * (1f - hrtfBlend) + pinnaL * hrtfBlend
            val hrtfR = shR * (1f - hrtfBlend) + pinnaR * hrtfBlend

            erDelayL.push(reflDampLpL.process(hrtfL))
            erDelayR.push(reflDampLpR.process(hrtfR))

            val erL =
                0.34f * erDelayL.readLinear(erTaps[0]) +
                    0.26f * erDelayR.readLinear(erTaps[1]) -
                    0.20f * erDelayL.readLinear(erTaps[2]) +
                    0.15f * erDelayR.readLinear(erTaps[3]) -
                    0.11f * erDelayL.readLinear(erTaps[4]) +
                    0.08f * erDelayR.readLinear(erTaps[5])

            val erR =
                0.34f * erDelayR.readLinear(erTaps[0]) +
                    0.26f * erDelayL.readLinear(erTaps[1]) -
                    0.20f * erDelayR.readLinear(erTaps[2]) +
                    0.15f * erDelayL.readLinear(erTaps[3]) -
                    0.11f * erDelayR.readLinear(erTaps[4]) +
                    0.08f * erDelayL.readLinear(erTaps[5])

            val surrL = ap2L.process(ap1L.process(erL))
            val surrR = ap2R.process(ap1R.process(erR))

            val monoDecorBoost = if (isMono) 0.14f * curIntensity else 0f
            val depthMix = (curDepth * (0.18f + 0.30f * curIntensity) + monoDecorBoost).coerceIn(0f, 0.48f)
            val directKeep = 1f - depthMix * 0.22f

            val wetL = hrtfL * directKeep + surrL * depthMix
            val wetR = hrtfR * directKeep + surrR * depthMix

            var outL = dryL + curWet * (wetL - dryL)
            var outR = dryR + curWet * (wetR - dryR)

            val peak = max(abs(outL), abs(outR))
            val desiredGain = if (peak > 0.90f) 0.90f / peak else 1f
            val coeff = if (desiredGain < limEnv) limAttack else limRelease
            limEnv += coeff * (desiredGain - limEnv)

            outL = softClip(outL * limEnv)
            outR = softClip(outR * limEnv)

            output[i * 2] = outL
            output[i * 2 + 1] = outR
        }
    }

    fun processFloatBuffer(
        inputBuffer: ByteBuffer,
        outputBuffer: ByteBuffer,
        frameCount: Int,
        inputChannels: Int
    ) {
        val inSamples = frameCount * inputChannels
        val outSamples = frameCount * 2
        if (scratchIn.size < inSamples) scratchIn = FloatArray(inSamples)
        if (scratchOut.size < outSamples) scratchOut = FloatArray(outSamples)

        val basePos = inputBuffer.position()
        for (i in 0 until inSamples) {
            scratchIn[i] = inputBuffer.getFloat(basePos + i * 4)
        }
        processFloatArray(scratchIn, scratchOut, frameCount, inputChannels)
        for (i in 0 until outSamples) {
            outputBuffer.putFloat(scratchOut[i])
        }
    }

    fun processPcm16Buffer(
        inputBuffer: ByteBuffer,
        outputBuffer: ByteBuffer,
        frameCount: Int,
        inputChannels: Int
    ) {
        val inSamples = frameCount * inputChannels
        val outSamples = frameCount * 2
        if (scratchIn.size < inSamples) scratchIn = FloatArray(inSamples)
        if (scratchOut.size < outSamples) scratchOut = FloatArray(outSamples)

        val basePos = inputBuffer.position()
        val inv = 1f / 32768f
        for (i in 0 until inSamples) {
            scratchIn[i] = inputBuffer.getShort(basePos + i * 2).toFloat() * inv
        }
        processFloatArray(scratchIn, scratchOut, frameCount, inputChannels)
        for (i in 0 until outSamples) {
            val q = (scratchOut[i].coerceIn(-1f, 1f) * 32767f).roundToInt().coerceIn(-32768, 32767)
            outputBuffer.putShort(q.toShort())
        }
    }

    private fun updateBassShelf(bassAmount: Float) {
        val targetDb = bassAmount.coerceIn(0f, 1f) * 6.0f
        if (abs(targetDb - lastBassDb) >= 0.05f) {
            bassShelfL.setLowShelf(sampleRate, 85f, targetDb, 0.75f)
            bassShelfR.setLowShelf(sampleRate, 85f, targetDb, 0.75f)
            lastBassDb = targetDb
        }
    }

    companion object {
        private fun sanitize(s: Float): Float {
            if (!s.isFinite()) return 0f
            return if (abs(s) < 1e-24f) 0f else s
        }

        private fun softClip(raw: Float): Float {
            val x = sanitize(raw)
            val knee = 0.90f
            val ceiling = 0.966f
            val ax = abs(x)
            if (ax <= knee) return x
            val excess = (ax - knee) / (ceiling - knee)
            val shaped = knee + (ceiling - knee) * tanh(excess.toDouble()).toFloat()
            return if (x >= 0f) shaped else -shaped
        }
    }
}
