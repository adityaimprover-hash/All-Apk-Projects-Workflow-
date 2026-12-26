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
 * Pure-Kotlin 1:1 mirror of the V26 native C++17 multi-engine `SpatialAudioDspEngine` (`spatial_audio_dsp.h`):
 *   - Mode 0: Wide Stereo (3-band M/S, vocal center preservation, mono-safe allpass decorrelation)
 *   - Mode 1: 3D Surround (Measured HRIR FIR or Parametric HRTF ITD/ILD + Front/Rear pinna EQ + 4-tap ER)
 *   - Mode 2: Immersive Cinema (Dialogue L/C/R stage, 8-tap room ER, 4-ch Hadamard FDN hall reverb)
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

    private class FirConvolver {
        val coeffs = FloatArray(128)
        val history = FloatArray(128)
        var tapCount = 0
        var writeIdx = 0

        fun reset() { history.fill(0f); writeIdx = 0 }
        fun setImpulse(ir: FloatArray?) {
            if (ir == null || ir.isEmpty()) {
                tapCount = 0
                reset()
                return
            }
            tapCount = min(ir.size, 128)
            for (i in 0 until tapCount) coeffs[i] = sanitize(ir[i])
            reset()
        }
        fun process(x: Float): Float {
            if (tapCount <= 0) return x
            history[writeIdx] = x
            var acc = 0f
            var idx = writeIdx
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
    private var limAttack = 0.04f
    private var limRelease = 0.00025f
    private var limEnv = 1f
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

    // Shared front-end filters
    private val dcHpL = Biquad(); private val dcHpR = Biquad()
    private val bassShelfL = Biquad(); private val bassShelfR = Biquad()

    // Mode A: Wide Stereo state
    private val wsLowL = OnePoleLP(); private val wsLowR = OnePoleLP()
    private val wsVocalLp = OnePoleLP(); private val wsVocalHp = OnePoleHP()
    private val wsApA1 = Biquad(); private val wsApA2 = Biquad()
    private val wsApB1 = Biquad(); private val wsApB2 = Biquad()
    private val wsSideAir = Biquad()
    private val wsCfLpL = OnePoleLP(); private val wsCfLpR = OnePoleLP()
    private val wsCfDelayL = DelayLine(); private val wsCfDelayR = DelayLine()
    private var wsCfDelaySamples = 13.4f
    private var wsEnvAlpha = 0.001f
    private var wsMidEnv = 0f; private var wsSideEnv = 0f

    // Mode B: 3D Surround HRTF state
    @Volatile var hasMeasuredHrir: Boolean = false
        private set
    private val s3dIrL = FirConvolver(); private val s3dIrR = FirConvolver()
    private val s3dFrontItdL = DelayLine(); private val s3dFrontItdR = DelayLine()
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
    private var s3dFrontItdSamples = 14.5f
    private var s3dRearDelayLSamples = 504f; private var s3dRearDelayRSamples = 614f
    private var s3dCfDelaySamples = 14.4f
    private val s3dErBaseTaps = FloatArray(4)

    // Mode C: Immersive Cinema state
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

    private val frameOutA = FloatArray(2)
    private val frameOutB = FloatArray(2)
    private val scratchIn = FloatArray(PCM_CHUNK_FRAMES * 2)
    private val scratchOut = FloatArray(PCM_CHUNK_FRAMES * 2)

    init {
        configure(48000)
    }

    fun configure(sampleRateHz: Int) {
        sampleRate = sampleRateHz.coerceIn(8000, 384000).toFloat()
        smoothCoeff = 1f - exp(-1f / (0.020f * sampleRate))
        limAttack = 1f - exp(-1f / (0.0005f * sampleRate))
        limRelease = 1f - exp(-1f / (0.075f * sampleRate))
        loudEnvCoeff = 1f - exp(-1f / (0.120f * sampleRate))
        loudGainCoeff = 1f - exp(-1f / (0.080f * sampleRate))

        // Mode A
        wsLowL.setCutoff(sampleRate, 160f); wsLowR.setCutoff(sampleRate, 160f)
        wsVocalLp.setCutoff(sampleRate, 3200f); wsVocalHp.setCutoff(sampleRate, 300f)
        wsApA1.setAllpass(sampleRate, 650f, 0.7071f); wsApA2.setAllpass(sampleRate, 2800f, 0.7071f)
        wsApB1.setAllpass(sampleRate, 1350f, 0.7071f); wsApB2.setAllpass(sampleRate, 5400f, 0.7071f)
        wsSideAir.setHighShelf(sampleRate, 4500f, 2.2f, 0.7071f)
        wsCfLpL.setCutoff(sampleRate, 700f); wsCfLpR.setCutoff(sampleRate, 700f)
        val wsCfMax = (sampleRate * 0.002f).toInt() + 8
        wsCfDelayL.init(wsCfMax); wsCfDelayR.init(wsCfMax)
        wsCfDelaySamples = sampleRate * 0.00028f
        wsEnvAlpha = 1f - exp(-1f / (0.030f * sampleRate))

        // Mode B
        val s3dItdMax = (sampleRate * 0.025f).toInt() + 16
        s3dFrontItdL.init(s3dItdMax); s3dFrontItdR.init(s3dItdMax)
        s3dRearDelayL.init(s3dItdMax); s3dRearDelayR.init(s3dItdMax)
        val s3dCfMax = (sampleRate * 0.003f).toInt() + 8
        s3dCfDelayL.init(s3dCfMax); s3dCfDelayR.init(s3dCfMax)
        val s3dErMax = (sampleRate * 0.065f).toInt() + 16
        s3dErDelayL.init(s3dErMax); s3dErDelayR.init(s3dErMax)
        s3dFrontShL.setCutoff(sampleRate, 1650f); s3dFrontShR.setCutoff(sampleRate, 1650f)
        s3dRearShL.setCutoff(sampleRate, 1150f); s3dRearShR.setCutoff(sampleRate, 1150f)
        s3dCfLpL.setCutoff(sampleRate, 700f); s3dCfLpR.setCutoff(sampleRate, 700f)
        s3dErDampL.setCutoff(sampleRate, 4800f); s3dErDampR.setCutoff(sampleRate, 4800f)
        s3dFrontPeakL.setPeaking(sampleRate, 3400f, 3.0f, 1.3f); s3dFrontPeakR.setPeaking(sampleRate, 3400f, 3.0f, 1.3f)
        s3dFrontNotchL.setPeaking(sampleRate, 7600f, -3.2f, 2.1f); s3dFrontNotchR.setPeaking(sampleRate, 7600f, -3.2f, 2.1f)
        s3dRearShelfL.setHighShelf(sampleRate, 2400f, -6.0f, 0.7071f); s3dRearShelfR.setHighShelf(sampleRate, 2400f, -6.0f, 0.7071f)
        s3dRearResL.setPeaking(sampleRate, 1300f, 2.0f, 1.5f); s3dRearResR.setPeaking(sampleRate, 1300f, 2.0f, 1.5f)
        s3dFrontItdSamples = sampleRate * 0.000302f
        s3dRearDelayLSamples = sampleRate * 0.0105f
        s3dRearDelayRSamples = sampleRate * 0.0128f
        s3dCfDelaySamples = sampleRate * 0.00030f
        val s3dMs = floatArrayOf(6.7f, 11.3f, 16.9f, 23.7f)
        for (i in 0 until 4) s3dErBaseTaps[i] = sampleRate * s3dMs[i] * 0.001f

        // Mode C
        cinDlgLp.setCutoff(sampleRate, 3400f); cinDlgHp.setCutoff(sampleRate, 280f)
        cinCfLpL.setCutoff(sampleRate, 700f); cinCfLpR.setCutoff(sampleRate, 700f)
        cinCfDelayL.init(s3dCfMax); cinCfDelayR.init(s3dCfMax)
        cinCfDelaySamples = sampleRate * 0.00030f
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
        cinPreL.init(cinPreMax); cinPreR.init(cinPreMax)
        cinPreBase = sampleRate * 0.014f
        cinAirL.setPeaking(sampleRate, 130f, 2.4f, 0.9f)
        cinAirR.setPeaking(sampleRate, 130f, 2.4f, 0.9f)

        resetState()
    }

    fun resetState() {
        dcHpL.reset(); dcHpR.reset()
        bassShelfL.reset(); bassShelfR.reset()
        wsLowL.reset(); wsLowR.reset(); wsVocalLp.reset(); wsVocalHp.reset()
        wsApA1.reset(); wsApA2.reset(); wsApB1.reset(); wsApB2.reset()
        wsSideAir.reset(); wsCfLpL.reset(); wsCfLpR.reset(); wsCfDelayL.reset(); wsCfDelayR.reset()
        wsMidEnv = 0f; wsSideEnv = 0f

        s3dIrL.reset(); s3dIrR.reset()
        s3dFrontItdL.reset(); s3dFrontItdR.reset(); s3dRearDelayL.reset(); s3dRearDelayR.reset()
        s3dCfDelayL.reset(); s3dCfDelayR.reset(); s3dErDelayL.reset(); s3dErDelayR.reset()
        s3dFrontShL.reset(); s3dFrontShR.reset(); s3dRearShL.reset(); s3dRearShR.reset()
        s3dCfLpL.reset(); s3dCfLpR.reset(); s3dErDampL.reset(); s3dErDampR.reset()
        s3dFrontPeakL.reset(); s3dFrontPeakR.reset(); s3dFrontNotchL.reset(); s3dFrontNotchR.reset()
        s3dRearShelfL.reset(); s3dRearShelfR.reset(); s3dRearResL.reset(); s3dRearResR.reset()

        cinDlgLp.reset(); cinDlgHp.reset(); cinCfLpL.reset(); cinCfLpR.reset()
        cinCfDelayL.reset(); cinCfDelayR.reset(); cinErDelayL.reset(); cinErDelayR.reset()
        cinErDampL.reset(); cinErDampR.reset(); cinPreL.reset(); cinPreR.reset()
        cinAirL.reset(); cinAirR.reset()
        for (i in 0 until 4) {
            cinFdnLines[i].reset(); cinFdnDamp[i].reset(); cinFdnMudHp[i].reset()
        }

        limEnv = 1f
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
        targetMode = c.mode.modeId.coerceIn(MODE_WIDE_STEREO, MODE_IMMERSIVE_CINEMA)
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
        if (frameCount <= 0) return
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
        val threshold = ceiling * 0.93f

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

            runMode(activeMode, xL, xR, isMono, routeProfile, frameOutA)
            var wetL = frameOutA[0]
            var wetR = frameOutA[1]

            if (modeBlend < 0.9995f && prevMode != activeMode) {
                runMode(prevMode, xL, xR, isMono, routeProfile, frameOutB)
                modeBlend += s * (1f - modeBlend)
                wetL = frameOutB[0] + modeBlend * (wetL - frameOutB[0])
                wetR = frameOutB[1] + modeBlend * (wetR - frameOutB[1])
            } else {
                modeBlend = 1f
            }

            // Automatic Loudness-Matching Servo
            val dryPow = 0.5f * (dryL * dryL + dryR * dryR)
            val wetPow = 0.5f * (wetL * wetL + wetR * wetR)
            dryPowerEnv += loudEnvCoeff * (dryPow - dryPowerEnv)
            wetPowerEnv += loudEnvCoeff * (wetPow - wetPowerEnv)
            if (dryPowerEnv > 1e-6f && wetPowerEnv > 1e-6f) {
                val targetMatch = sqrt(dryPowerEnv / wetPowerEnv).coerceIn(0.72f, 1.18f)
                loudnessMatchGain += loudGainCoeff * (targetMatch - loudnessMatchGain)
            }
            wetL *= loudnessMatchGain
            wetR *= loudnessMatchGain

            var outL = dryL + curWet * (wetL - dryL)
            var outR = dryR + curWet * (wetR - dryR)

            val peak = max(abs(outL), abs(outR))
            val desiredGain = if (peak > threshold) threshold / peak else 1f
            val coeff = if (desiredGain < limEnv) limAttack else limRelease
            limEnv += coeff * (desiredGain - limEnv)

            outL = softClip(outL * limEnv, threshold, ceiling)
            outR = softClip(outR * limEnv, threshold, ceiling)

            output[i * 2] = outL
            output[i * 2 + 1] = outR
        }
    }

    private fun runMode(mode: Int, xL: Float, xR: Float, isMono: Boolean, routeProfile: Int, out: FloatArray) {
        when (mode) {
            MODE_SURROUND_3D -> processSurround3D(xL, xR, isMono, routeProfile, out)
            MODE_IMMERSIVE_CINEMA -> processCinema(xL, xR, isMono, routeProfile, out)
            else -> processWideStereo(xL, xR, isMono, routeProfile, out)
        }
    }

    private fun processWideStereo(xL: Float, xR: Float, isMono: Boolean, routeProfile: Int, out: FloatArray) {
        val isSpeaker = routeProfile == ROUTE_BUILT_IN_SPEAKER || routeProfile == ROUTE_BLUETOOTH_SPEAKER
        val lowL = wsLowL.process(xL); val lowR = wsLowR.process(xR)
        val hiL = xL - lowL; val hiR = xR - lowR
        val lowMid = 0.5f * (lowL + lowR)
        val lowSide = 0.5f * (lowL - lowR) * (1f - 0.70f * curIntensity)
        val hiMid = 0.5f * (hiL + hiR); val hiSide = 0.5f * (hiL - hiR)
        val vocalMid = wsVocalHp.process(wsVocalLp.process(hiMid))
        val nonVocalMid = hiMid - vocalMid
        wsMidEnv += wsEnvAlpha * (abs(vocalMid) - wsMidEnv)
        wsSideEnv += wsEnvAlpha * (abs(hiSide) - wsSideEnv)
        val centerDom = wsMidEnv / (wsMidEnv + wsSideEnv + 1e-4f)

        val decA = wsApA2.process(wsApA1.process(nonVocalMid + hiSide * 0.35f))
        val decB = wsApB2.process(wsApB1.process(nonVocalMid - hiSide * 0.35f))
        val decorSide = 0.5f * (decA - decB)

        val effWidth = (curWidth * if (isSpeaker) 1.15f else 1f).coerceIn(0f, 1.15f)
        val sideGain = 0.75f + effWidth * (1.75f + 0.60f * curIntensity) * (1f - 0.10f * centerDom)
        val decorAmt = (if (isMono) 0.72f else 0.48f) * effWidth * (0.50f + 0.50f * curIntensity)
        val shapedSide = wsSideAir.process(hiSide * sideGain) + decorSide * decorAmt
        val keptMid = vocalMid * (1f - 0.04f * effWidth) + nonVocalMid * (1f - 0.16f * effWidth)
        val sideNorm = 1f / sqrt(0.90f + 0.10f * sideGain * sideGain)
        val finalSide = shapedSide * sideNorm

        val wL = (lowMid + lowSide) + keptMid + finalSide
        val wR = (lowMid - lowSide) + keptMid - finalSide

        wsCfDelayL.push(wsCfLpL.process(wL)); wsCfDelayR.push(wsCfLpR.process(wR))
        val cfRouteScale = if (isSpeaker) 0f else if (routeProfile == ROUTE_UNKNOWN_SYSTEM) 0.50f else 1.0f
        val cfAmt = curCrossfeed * 0.22f * cfRouteScale
        val cfNorm = 1f / (1f + cfAmt * 0.60f)
        out[0] = (wL + cfAmt * wsCfDelayR.readLinear(wsCfDelaySamples)) * cfNorm
        out[1] = (wR + cfAmt * wsCfDelayL.readLinear(wsCfDelaySamples)) * cfNorm
    }

    private fun processSurround3D(xL: Float, xR: Float, isMono: Boolean, routeProfile: Int, out: FloatArray) {
        val isSpeaker = routeProfile == ROUTE_BUILT_IN_SPEAKER || routeProfile == ROUTE_BLUETOOTH_SPEAKER
        val hrtfScale = if (isSpeaker) 0.35f else if (routeProfile == ROUTE_BLUETOOTH_HEADPHONES) 0.92f else if (routeProfile == ROUTE_UNKNOWN_SYSTEM) 0.72f else 1.0f
        val effInt = (curIntensity * hrtfScale).coerceIn(0f, 1f)

        var srcL = xL; var srcR = xR
        if (hasMeasuredHrir && !isSpeaker) {
            val cL = s3dIrL.process(xL); val cR = s3dIrR.process(xR)
            val mix = (effInt * 0.75f).coerceIn(0f, 0.85f)
            srcL = xL * (1f - mix) + cL * mix
            srcR = xR * (1f - mix) + cR * mix
        }

        val mid = 0.5f * (srcL + srcR); val side = 0.5f * (srcL - srcR)
        val wBoost = 0.85f + curWidth * 0.95f
        val fL = mid + side * wBoost; val fR = mid - side * wBoost

        val frNorm = curFrontRear.coerceIn(-1f, 1f)
        val rearWeight = (0.50f - 0.46f * frNorm).coerceIn(0.04f, 0.96f)
        val frontWeight = (0.50f + 0.46f * frNorm).coerceIn(0.04f, 0.96f)

        val pFL = s3dFrontNotchL.process(s3dFrontPeakL.process(fL))
        val pFR = s3dFrontNotchR.process(s3dFrontPeakR.process(fR))
        val ipsiFL = fL * (1f - 0.75f * effInt) + pFL * (0.75f * effInt)
        val ipsiFR = fR * (1f - 0.75f * effInt) + pFR * (0.75f * effInt)

        s3dFrontItdL.push(s3dFrontShL.process(fL)); s3dFrontItdR.push(s3dFrontShR.process(fR))
        val contraScale = if (isSpeaker) 0f else 0.28f * effInt
        val binFrontL = (ipsiFL + contraScale * s3dFrontItdR.readLinear(s3dFrontItdSamples)) / (1f + contraScale * 0.6f)
        val binFrontR = (ipsiFR + contraScale * s3dFrontItdL.readLinear(s3dFrontItdSamples)) / (1f + contraScale * 0.6f)

        val rearSeedL = if (isMono) mid * 0.75f else side * 0.90f + mid * 0.35f
        val rearSeedR = if (isMono) -mid * 0.75f else -side * 0.90f + mid * 0.35f
        s3dRearDelayL.push(s3dRearResL.process(s3dRearShelfL.process(rearSeedL)))
        s3dRearDelayR.push(s3dRearResR.process(s3dRearShelfR.process(rearSeedR)))

        val roomScale = 0.65f + curRoomSize * 0.75f
        val rL = s3dRearDelayL.readLinear(s3dRearDelayLSamples * roomScale)
        val rR = s3dRearDelayR.readLinear(s3dRearDelayRSamples * roomScale)
        val binRearL = rL * 0.85f + s3dRearShR.process(rR) * (if (isSpeaker) 0.08f else 0.24f)
        val binRearR = rR * 0.85f + s3dRearShL.process(rL) * (if (isSpeaker) 0.08f else 0.24f)

        val rearMix = ((0.20f + 0.80f * curDepth) * rearWeight * (0.45f + 0.55f * effInt)).coerceIn(0f, 0.95f)
        val frontGain = (0.32f + 0.73f * frontWeight).coerceIn(0.32f, 1.05f)
        val stageNorm = 1f / sqrt(frontGain * frontGain + rearMix * rearMix * 0.85f)
        val directL = (binFrontL * frontGain + binRearL * rearMix) * stageNorm
        val directR = (binFrontR * frontGain + binRearR * rearMix) * stageNorm

        s3dErDelayL.push(s3dErDampL.process(directL)); s3dErDelayR.push(s3dErDampR.process(directR))
        val erL =
            0.36f * s3dErDelayL.readLinear(s3dErBaseTaps[0] * roomScale) +
                0.28f * s3dErDelayR.readLinear(s3dErBaseTaps[1] * roomScale) -
                0.21f * s3dErDelayL.readLinear(s3dErBaseTaps[2] * roomScale) +
                0.15f * s3dErDelayR.readLinear(s3dErBaseTaps[3] * roomScale)
        val erR =
            0.36f * s3dErDelayR.readLinear(s3dErBaseTaps[0] * roomScale) +
                0.28f * s3dErDelayL.readLinear(s3dErBaseTaps[1] * roomScale) -
                0.21f * s3dErDelayR.readLinear(s3dErBaseTaps[2] * roomScale) +
                0.15f * s3dErDelayL.readLinear(s3dErBaseTaps[3] * roomScale)

        val erMix = (curEarlyRefl * (0.24f + 0.22f * curDepth) * (if (isSpeaker) 0.70f else 1f)).coerceIn(0f, 0.45f)
        val erNorm = 1f / sqrt(1f + erMix * erMix)
        val sL = (directL + erL * erMix) * erNorm
        val sR = (directR + erR * erMix) * erNorm

        s3dCfDelayL.push(s3dCfLpL.process(sL)); s3dCfDelayR.push(s3dCfLpR.process(sR))
        val cfRouteScale = if (isSpeaker) 0f else if (routeProfile == ROUTE_UNKNOWN_SYSTEM) 0.50f else 1.0f
        val cfAmt = curCrossfeed * 0.42f * cfRouteScale
        val cfNorm = 1f / (1f + cfAmt * 0.62f)
        out[0] = (sL + cfAmt * s3dCfDelayR.readLinear(s3dCfDelaySamples)) * cfNorm
        out[1] = (sR + cfAmt * s3dCfDelayL.readLinear(s3dCfDelaySamples)) * cfNorm
    }

    private fun processCinema(xL: Float, xR: Float, isMono: Boolean, routeProfile: Int, out: FloatArray) {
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
        val revMix = ((curDepth * (0.38f + 0.34f * curIntensity) + if (isMono) 0.14f else 0f) * seatBias * routeAmbScale).coerceIn(0f, 0.62f)

        val directKeep = 1f / sqrt(1f + erMix * erMix + revMix * revMix * 1.15f)
        val cL = cinAirL.process(frontL * directKeep + erL * erMix + revL * revMix)
        val cR = cinAirR.process(frontR * directKeep + erR * erMix + revR * revMix)

        cinCfDelayL.push(cinCfLpL.process(cL)); cinCfDelayR.push(cinCfLpR.process(cR))
        val cfRouteScale = if (isAnySpeaker) 0f else if (routeProfile == ROUTE_UNKNOWN_SYSTEM) 0.50f else 1.0f
        val cfAmt = curCrossfeed * 0.34f * cfRouteScale
        val cfNorm = 1f / (1f + cfAmt * 0.60f)
        out[0] = (cL + cfAmt * cinCfDelayR.readLinear(cinCfDelaySamples)) * cfNorm
        out[1] = (cR + cfAmt * cinCfDelayL.readLinear(cinCfDelaySamples)) * cfNorm
    }

    fun processFloatBuffer(inputBuffer: ByteBuffer, outputBuffer: ByteBuffer, frameCount: Int, inputChannels: Int) {
        if (frameCount <= 0 || (inputChannels != 1 && inputChannels != 2)) return
        var basePos = inputBuffer.position()
        var remaining = frameCount
        while (remaining > 0) {
            val chunk = min(remaining, PCM_CHUNK_FRAMES)
            val inSamples = chunk * inputChannels
            val outSamples = chunk * 2
            for (i in 0 until inSamples) scratchIn[i] = inputBuffer.getFloat(basePos + i * 4)
            processFloatArray(scratchIn, scratchOut, chunk, inputChannels)
            for (i in 0 until outSamples) outputBuffer.putFloat(scratchOut[i])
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
            for (i in 0 until inSamples) scratchIn[i] = inputBuffer.getShort(basePos + i * 2).toFloat() * inv
            processFloatArray(scratchIn, scratchOut, chunk, inputChannels)
            for (i in 0 until outSamples) {
                val q = (scratchOut[i].coerceIn(-1f, 1f) * 32767f).roundToInt().coerceIn(-32768, 32767)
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
        val isCinema = mode == MODE_IMMERSIVE_CINEMA

        if (routeProfile != lastRouteProfile || mode != lastModeForBass) {
            val hpHz = if (isBuiltInSpeaker) 58f else if (isBtSpeaker) 42f else if (isUnknown) 35f else 28f
            dcHpL.setHighPass(sampleRate, hpHz, 0.7071f)
            dcHpR.setHighPass(sampleRate, hpHz, 0.7071f)
            lastRouteProfile = routeProfile
            lastModeForBass = mode
            lastBassDb = -999f
        }
        val shelfHz = if (isBuiltInSpeaker) 115f else if (isCinema) 68f else 85f
        val maxDb = if (isBuiltInSpeaker) 4.2f else if (isUnknown) (if (isCinema) 6.5f else 5.5f) else if (isCinema) 8.0f else 6.5f
        val targetDb = bassAmount.coerceIn(0f, 1f) * maxDb
        if (abs(targetDb - lastBassDb) >= 0.05f) {
            bassShelfL.setLowShelf(sampleRate, shelfHz, targetDb, 0.72f)
            bassShelfR.setLowShelf(sampleRate, shelfHz, targetDb, 0.72f)
            lastBassDb = targetDb
        }
    }

    companion object {
        const val PCM_CHUNK_FRAMES = 512
        const val MODE_WIDE_STEREO = 0
        const val MODE_SURROUND_3D = 1
        const val MODE_IMMERSIVE_CINEMA = 2

        const val ROUTE_WIRED_HEADPHONES = 0
        const val ROUTE_BLUETOOTH_HEADPHONES = 1
        const val ROUTE_BUILT_IN_SPEAKER = 2
        const val ROUTE_BLUETOOTH_SPEAKER = 3
        const val ROUTE_UNKNOWN_SYSTEM = 4

        private fun sanitize(s: Float): Float {
            if (!s.isFinite()) return 0f
            return if (abs(s) < 1e-24f) 0f else s
        }

        private fun softClip(raw: Float, knee: Float, ceiling: Float): Float {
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
