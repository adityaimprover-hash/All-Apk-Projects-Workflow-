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
        val coeffs = FloatArray(128); val history = FloatArray(128)
        var tapCount = 0; var writeIdx = 0
        fun reset() { history.fill(0f); writeIdx = 0 }
        fun setImpulse(ir: FloatArray?) {
            if (ir == null || ir.isEmpty()) { tapCount = 0; reset(); return }
            tapCount = min(ir.size, 128)
            for (i in 0 until tapCount) coeffs[i] = sanitize(ir[i])
            reset()
        }
        fun process(x: Float): Float {
            if (tapCount <= 0) return x
            history[writeIdx] = x
            var acc = 0f; var idx = writeIdx
            for (i in 0 until tapCount) {
                acc += coeffs[i] * history[idx]
                idx = if (idx == 0) tapCount - 1 else idx - 1
            }
            writeIdx = if (writeIdx + 1 >= tapCount) 0 else writeIdx + 1
            return sanitize(acc)
        }
    }

    private var sampleRate = 48000f
    private var smoothCoeff = 0.001f
    private var limAttack = 0.04f; private var limRelease = 0.00025f; private var limEnv = 1f
    private var loudEnvCoeff = 0.0002f; private var loudGainCoeff = 0.0003f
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
    private val s3dIrL = FirConvolver(); private val s3dIrR = FirConvolver()
    private val s3dLowL = OnePoleLP(); private val s3dLowR = OnePoleLP()
    private val s3dVocalLp = OnePoleLP(); private val s3dVocalHp = OnePoleHP()
    private val s3dFrontItdL = DelayLine(); private val s3dFrontItdR = DelayLine()
    private val s3dRearItdL = DelayLine(); private val s3dRearItdR = DelayLine()
    private val s3dRearDelayL = DelayLine(); private val s3dRearDelayR = DelayLine()
    private val s3dCfDelayL = DelayLine(); private val s3dCfDelayR = DelayLine()
    private val s3dErDelayL = DelayLine(); private val s3dErDelayR = DelayLine()
    private val s3dFrontShL = OnePoleLP(); private val s3dFrontShR = OnePoleLP()
    private val s3dRearShL = OnePoleLP(); private val s3dRearShR = OnePoleLP()
    private val s3dCfLpL = OnePoleLP(); private val s3dCfLpR = OnePoleLP()
    private val s3dErDampL = OnePoleLP(); private val s3dErDampR = OnePoleLP()
    private val s3dFrontPeakL = Biquad(); private val s3dFrontPeakR = Biquad()
    private val s3dFrontNotchL = Biquad(); private val s3dFrontNotchR = Biquad()
    private val s3dRearShelfL = Biquad(); private val s3dRearShelfR = Biquad()
    private val s3dRearResL = Biquad(); private val s3dRearResR = Biquad()
    private val s3dElevL = Biquad(); private val s3dElevR = Biquad()
    private var s3dFrontItdSamples = 18.2f; private var s3dRearItdBase = 26.8f
    private var s3dRearDelayLBase = 427f; private var s3dRearDelayRBase = 561f
    private var s3dCfDelaySamples = 14.4f; private val s3dErTaps = FloatArray(6)
    private var s3dLfoPhase = 0f; private var s3dLfoInc = 0.000018f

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

        s3dLowL.setCutoff(sampleRate, 150f); s3dLowR.setCutoff(sampleRate, 150f)
        s3dVocalLp.setCutoff(sampleRate, 3200f); s3dVocalHp.setCutoff(sampleRate, 300f)
        val s3dItdMax = (sampleRate * 0.025f).toInt() + 16
        s3dFrontItdL.init(s3dItdMax); s3dFrontItdR.init(s3dItdMax)
        s3dRearItdL.init(s3dItdMax); s3dRearItdR.init(s3dItdMax)
        s3dRearDelayL.init(s3dItdMax); s3dRearDelayR.init(s3dItdMax)
        val cfMax = (sampleRate * 0.003f).toInt() + 8
        s3dCfDelayL.init(cfMax); s3dCfDelayR.init(cfMax)
        s3dFrontShL.setCutoff(sampleRate, 1450f); s3dFrontShR.setCutoff(sampleRate, 1450f)
        s3dRearShL.setCutoff(sampleRate, 980f); s3dRearShR.setCutoff(sampleRate, 980f)
        s3dCfLpL.setCutoff(sampleRate, 700f); s3dCfLpR.setCutoff(sampleRate, 700f)
        s3dFrontPeakL.setPeaking(sampleRate, 3600f, 3.4f, 1.4f); s3dFrontPeakR.setPeaking(sampleRate, 3600f, 3.4f, 1.4f)
        s3dFrontNotchL.setPeaking(sampleRate, 7800f, -3.6f, 2.2f); s3dFrontNotchR.setPeaking(sampleRate, 7800f, -3.6f, 2.2f)
        s3dRearShelfL.setHighShelf(sampleRate, 2200f, -6.5f, 0.7071f); s3dRearShelfR.setHighShelf(sampleRate, 2200f, -6.5f, 0.7071f)
        s3dRearResL.setPeaking(sampleRate, 1250f, 2.6f, 1.35f); s3dRearResR.setPeaking(sampleRate, 1250f, 2.6f, 1.35f)
        s3dElevL.setPeaking(sampleRate, 6400f, 2.0f, 1.6f); s3dElevR.setPeaking(sampleRate, 6400f, 2.0f, 1.6f)
        val s3dErMax = (sampleRate * 0.050f).toInt() + 16
        s3dErDelayL.init(s3dErMax); s3dErDelayR.init(s3dErMax)
        s3dErDampL.setCutoff(sampleRate, 4800f); s3dErDampR.setCutoff(sampleRate, 4800f)
        val s3dErMs = floatArrayOf(5.9f, 10.3f, 15.1f, 20.9f, 26.3f, 32.7f)
        for (i in 0 until 6) s3dErTaps[i] = sampleRate * s3dErMs[i] * 0.001f
        s3dFrontItdSamples = sampleRate * 0.00038f; s3dRearItdBase = sampleRate * 0.00056f
        s3dRearDelayLBase = sampleRate * 0.0089f; s3dRearDelayRBase = sampleRate * 0.0117f
        s3dCfDelaySamples = sampleRate * 0.00030f
        s3dLfoInc = (2.0 * PI * 0.14 / sampleRate).toFloat()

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
        s3dIrL.reset(); s3dIrR.reset(); s3dLowL.reset(); s3dLowR.reset(); s3dVocalLp.reset(); s3dVocalHp.reset()
        s3dFrontItdL.reset(); s3dFrontItdR.reset(); s3dRearItdL.reset(); s3dRearItdR.reset()
        s3dRearDelayL.reset(); s3dRearDelayR.reset(); s3dCfDelayL.reset(); s3dCfDelayR.reset()
        s3dErDelayL.reset(); s3dErDelayR.reset(); s3dFrontShL.reset(); s3dFrontShR.reset()
        s3dRearShL.reset(); s3dRearShR.reset(); s3dCfLpL.reset(); s3dCfLpR.reset()
        s3dErDampL.reset(); s3dErDampR.reset(); s3dFrontPeakL.reset(); s3dFrontPeakR.reset()
        s3dFrontNotchL.reset(); s3dFrontNotchR.reset(); s3dRearShelfL.reset(); s3dRearShelfR.reset()
        s3dRearResL.reset(); s3dRearResR.reset(); s3dElevL.reset(); s3dElevR.reset(); s3dLfoPhase = 0f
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

    fun loadMeasuredHrir(leftIr: FloatArray?, rightIr: FloatArray?): Boolean {
        if (leftIr != null && rightIr != null && leftIr.isNotEmpty() && rightIr.isNotEmpty()) {
            s3dIrL.setImpulse(leftIr); s3dIrR.setImpulse(rightIr); hasMeasuredHrir = true
        } else {
            s3dIrL.setImpulse(null); s3dIrR.setImpulse(null); hasMeasuredHrir = false
        }
        return hasMeasuredHrir
    }

    fun processFloatArray(input: FloatArray, output: FloatArray, frameCount: Int, inputChannels: Int) {
        if (frameCount <= 0 || (inputChannels != 1 && inputChannels != 2)) return
        val wantEnabled = targetEnabled
        val tgtWet = if (wantEnabled) 1f else 0f
        if (!wantEnabled && curWet < 1e-6f) {
            curWet = 0f
            if (inputChannels == 2) input.copyInto(output, 0, 0, frameCount * 2)
            else for (i in 0 until frameCount) { val m = input[i]; output[i * 2] = m; output[i * 2 + 1] = m }
            return
        }
        val tgtMode = targetMode
        if (tgtMode != activeMode) { prevMode = activeMode; activeMode = tgtMode; modeBlend = 0f }
        val tgtIntensity = targetIntensity; val tgtBass = targetBass; val routeProfile = targetRouteProfile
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
            dryPowerEnv += loudEnvCoeff * (refPow - dryPowerEnv); wetPowerEnv += loudEnvCoeff * (wetPow - wetPowerEnv)
            if (dryPowerEnv > 1e-6f && wetPowerEnv > 1e-6f) {
                loudnessMatchGain += loudGainCoeff * (sqrt(dryPowerEnv / wetPowerEnv).coerceIn(0.78f, 1.12f) - loudnessMatchGain)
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
        val isSpeaker = routeProfile == ROUTE_BUILT_IN_SPEAKER || routeProfile == ROUTE_BLUETOOTH_SPEAKER
        val amt = curIntensity.coerceIn(0f, 1f)
        s3dLfoPhase += s3dLfoInc
        if (s3dLfoPhase >= (2.0 * PI).toFloat()) s3dLfoPhase -= (2.0 * PI).toFloat()
        val moveSin = sin(s3dLfoPhase); val moveCos = cos(s3dLfoPhase)
        val hrtfScale = if (isSpeaker) 0.62f else if (routeProfile == ROUTE_BLUETOOTH_HEADPHONES) 0.94f else if (routeProfile == ROUTE_UNKNOWN_SYSTEM) 0.82f else 1.0f
        val effBinaural = (amt * hrtfScale).coerceIn(0f, 1f)
        var srcL = xL; var srcR = xR
        if (hasMeasuredHrir && !isSpeaker) {
            val mix = (effBinaural * 0.78f).coerceIn(0f, 0.85f)
            srcL = xL * (1f - mix) + s3dIrL.process(xL) * mix; srcR = xR * (1f - mix) + s3dIrR.process(xR) * mix
        }
        val lowL = s3dLowL.process(srcL); val lowR = s3dLowR.process(srcR); val hiL = srcL - lowL; val hiR = srcR - lowR
        val lowMid = 0.5f * (lowL + lowR); val lowSide = 0.5f * (lowL - lowR) * (1f - 0.75f * amt)
        val hiMid = 0.5f * (hiL + hiR); val hiSide = 0.5f * (hiL - hiR)
        val vocalCenter = s3dVocalHp.process(s3dVocalLp.process(hiMid)); val nonVocalMid = hiMid - vocalCenter
        val frontSideGain = 1f + amt * (if (isSpeaker) 1.25f else 1.05f)
        val frontLIn = nonVocalMid * (1f - 0.15f * amt) + hiSide * frontSideGain
        val frontRIn = nonVocalMid * (1f - 0.15f * amt) - hiSide * frontSideGain
        val ipsiFL = frontLIn * (1f - 0.82f * effBinaural) + s3dFrontNotchL.process(s3dFrontPeakL.process(frontLIn)) * (0.82f * effBinaural)
        val ipsiFR = frontRIn * (1f - 0.82f * effBinaural) + s3dFrontNotchR.process(s3dFrontPeakR.process(frontRIn)) * (0.82f * effBinaural)
        s3dFrontItdL.push(s3dFrontShL.process(frontLIn)); s3dFrontItdR.push(s3dFrontShR.process(frontRIn))
        val contraFront = if (isSpeaker) 0f else 0.30f * effBinaural
        val binFrontL = (ipsiFL + contraFront * s3dFrontItdR.readLinear(s3dFrontItdSamples)) / (1f + contraFront * 0.58f)
        val binFrontR = (ipsiFR + contraFront * s3dFrontItdL.readLinear(s3dFrontItdSamples)) / (1f + contraFront * 0.58f)

        val orbitBias = 0.14f * amt * moveCos
        val rearSeedL = if (isMono) nonVocalMid * 0.88f + vocalCenter * 0.25f else hiSide * (1.05f + orbitBias) + nonVocalMid * 0.42f
        val rearSeedR = if (isMono) -nonVocalMid * 0.88f - vocalCenter * 0.25f else -hiSide * (1.05f - orbitBias) + nonVocalMid * 0.42f
        s3dRearDelayL.push(s3dRearResL.process(s3dRearShelfL.process(rearSeedL)))
        s3dRearDelayR.push(s3dRearResR.process(s3dRearShelfR.process(rearSeedR)))
        val depthShift = sampleRate * 0.00085f * amt * moveSin
        val rL = s3dRearDelayL.readLinear(s3dRearDelayLBase + depthShift)
        val rR = s3dRearDelayR.readLinear(s3dRearDelayRBase - depthShift * 0.7f)
        s3dRearItdL.push(s3dRearShL.process(rL)); s3dRearItdR.push(s3dRearShR.process(rR))
        val rearItdDyn = s3dRearItdBase + sampleRate * 0.00006f * moveCos
        val contraRear = if (isSpeaker) 0.05f else 0.28f * effBinaural
        val binRearL = rL * 0.88f + contraRear * s3dRearItdR.readLinear(rearItdDyn)
        val binRearR = rR * 0.88f + contraRear * s3dRearItdL.readLinear(rearItdDyn)
        val elevL = s3dElevL.process(hiSide * 0.24f * amt); val elevR = s3dElevR.process(-hiSide * 0.24f * amt)
        val rearMix = (amt * (0.68f + 0.14f * moveSin)).coerceIn(0f, 0.82f)
        val stageNorm = 1f / sqrt(1f + rearMix * rearMix * 0.82f)
        val directL = (lowMid + lowSide) + vocalCenter + (binFrontL + binRearL * rearMix + elevL) * stageNorm
        val directR = (lowMid - lowSide) + vocalCenter + (binFrontR + binRearR * rearMix + elevR) * stageNorm

        s3dErDelayL.push(s3dErDampL.process(directL - vocalCenter * 0.35f * amt))
        s3dErDelayR.push(s3dErDampR.process(directR - vocalCenter * 0.35f * amt))
        val erL = 0.31f * s3dErDelayL.readLinear(s3dErTaps[0]) + 0.25f * s3dErDelayR.readLinear(s3dErTaps[1]) - 0.19f * s3dErDelayL.readLinear(s3dErTaps[2]) + 0.15f * s3dErDelayR.readLinear(s3dErTaps[3]) - 0.11f * s3dErDelayL.readLinear(s3dErTaps[4]) + 0.08f * s3dErDelayR.readLinear(s3dErTaps[5])
        val erR = 0.31f * s3dErDelayR.readLinear(s3dErTaps[0]) + 0.25f * s3dErDelayL.readLinear(s3dErTaps[1]) - 0.19f * s3dErDelayR.readLinear(s3dErTaps[2]) + 0.15f * s3dErDelayL.readLinear(s3dErTaps[3]) - 0.11f * s3dErDelayR.readLinear(s3dErTaps[4]) + 0.08f * s3dErDelayL.readLinear(s3dErTaps[5])
        val erMix = (amt * (if (isSpeaker) 0.26f else 0.34f)).coerceIn(0f, 0.40f)
        val erNorm = 1f / sqrt(1f + erMix * erMix)
        val sL = (directL + erL * erMix) * erNorm; val sR = (directR + erR * erMix) * erNorm

        s3dCfDelayL.push(s3dCfLpL.process(sL)); s3dCfDelayR.push(s3dCfLpR.process(sR))
        val cfRoute = if (isSpeaker) 0f else if (routeProfile == ROUTE_UNKNOWN_SYSTEM) 0.50f else 1f
        val cfAmt = amt * 0.16f * cfRoute; val cfNorm = 1f / (1f + cfAmt * 0.58f)
        out[0] = (sL + cfAmt * s3dCfDelayR.readLinear(s3dCfDelaySamples)) * cfNorm
        out[1] = (sR + cfAmt * s3dCfDelayL.readLinear(s3dCfDelaySamples)) * cfNorm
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
