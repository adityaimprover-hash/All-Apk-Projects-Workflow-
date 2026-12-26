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
 * Pure-Kotlin 1:1 mirror of the V31 native C++17 5-mode `SpatialAudioDspEngine` (`spatial_audio_dsp.h`).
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
                tapCount = 0; reset(); return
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
    @Volatile private var targetMode = MODE_NATURAL
    @Volatile private var targetIntensity = SpatialAudioConfig.DEFAULT_SPATIAL_INTENSITY
    @Volatile private var targetBass = SpatialAudioConfig.DEFAULT_BASS_ENHANCEMENT
    @Volatile private var targetRouteProfile = ROUTE_UNKNOWN_SYSTEM

    private var activeMode = MODE_NATURAL
    private var prevMode = MODE_NATURAL
    private var modeBlend = 1f

    private var curWet = 0f
    private var curIntensity = SpatialAudioConfig.DEFAULT_SPATIAL_INTENSITY
    private var curBass = SpatialAudioConfig.DEFAULT_BASS_ENHANCEMENT

    private var lastBassDb = -999f
    private var lastRouteProfile = -1
    private var lastModeForBass = -1

    private val dcHpL = Biquad(); private val dcHpR = Biquad()
    private val bassShelfL = Biquad(); private val bassShelfR = Biquad()
    private val bassMudDipL = Biquad(); private val bassMudDipR = Biquad()

    private val natLowL = OnePoleLP(); private val natLowR = OnePoleLP()
    private val natSideAir = Biquad()
    private val natCfLpL = OnePoleLP(); private val natCfLpR = OnePoleLP()
    private val natCfDelayL = DelayLine(); private val natCfDelayR = DelayLine()
    private var natCfDelaySamples = 13.4f
    private val natErDelayL = DelayLine(); private val natErDelayR = DelayLine()
    private val natErDampL = OnePoleLP(); private val natErDampR = OnePoleLP()
    private var natErTap1L = 254f; private var natErTap2L = 417f
    private var natErTap1R = 293f; private var natErTap2R = 475f

    private val wsLowL = OnePoleLP(); private val wsLowR = OnePoleLP()
    private val wsVocalLp = OnePoleLP(); private val wsVocalHp = OnePoleHP()
    private val wsApA1 = Biquad(); private val wsApA2 = Biquad()
    private val wsApB1 = Biquad(); private val wsApB2 = Biquad()
    private val wsSideAir = Biquad(); private val wsSidePres = Biquad()
    private val wsMicroL = DelayLine(); private val wsMicroR = DelayLine()
    private var wsMicroSamples = 20f
    private var wsEnvAlpha = 0.001f
    private var wsMidEnv = 0f; private var wsSideEnv = 0f

    @Volatile var hasMeasuredHrir: Boolean = false
        private set
    private val immIrL = FirConvolver(); private val immIrR = FirConvolver()
    private val immFrontItdL = DelayLine(); private val immFrontItdR = DelayLine()
    private val immRearDelayL = DelayLine(); private val immRearDelayR = DelayLine()
    private val immCfDelayL = DelayLine(); private val immCfDelayR = DelayLine()
    private val immErDelayL = DelayLine(); private val immErDelayR = DelayLine()
    private val immFrontShL = OnePoleLP(); private val immFrontShR = OnePoleLP()
    private val immRearShL = OnePoleLP(); private val immRearShR = OnePoleLP()
    private val immCfLpL = OnePoleLP(); private val immCfLpR = OnePoleLP()
    private val immErDampL = OnePoleLP(); private val immErDampR = OnePoleLP()
    private val immFrontPeakL = Biquad(); private val immFrontPeakR = Biquad()
    private val immFrontNotchL = Biquad(); private val immFrontNotchR = Biquad()
    private val immRearShelfL = Biquad(); private val immRearShelfR = Biquad()
    private val immRearResL = Biquad(); private val immRearResR = Biquad()
    private var immFrontItdSamples = 16.3f
    private var immRearDelayLSamples = 537f; private var immRearDelayRSamples = 676f
    private var immCfDelaySamples = 14.4f
    private val immErBaseTaps = FloatArray(6)
    private val immDiffL = DelayLine(); private val immDiffR = DelayLine()
    private val immDiffDampL = OnePoleLP(); private val immDiffDampR = OnePoleLP()
    private val immDiffHpL = OnePoleHP(); private val immDiffHpR = OnePoleHP()
    private var immDiffTapL = 1185f; private var immDiffTapR = 1502f

    private val cinDlgLp = OnePoleLP(); private val cinDlgHp = OnePoleHP()
    private val cinDlgPres = Biquad()
    private val cinCfLpL = OnePoleLP(); private val cinCfLpR = OnePoleLP()
    private val cinCfDelayL = DelayLine(); private val cinCfDelayR = DelayLine()
    private var cinCfDelaySamples = 13.4f
    private val cinErDelayL = DelayLine(); private val cinErDelayR = DelayLine()
    private val cinErDampL = OnePoleLP(); private val cinErDampR = OnePoleLP()
    private val cinErBaseTaps = FloatArray(8)
    private val cinPreL = DelayLine(); private val cinPreR = DelayLine()
    private var cinPreSamples = 768f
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

    private val frameOutA = FloatArray(2)
    private val frameOutB = FloatArray(2)
    private val chunkIn = FloatArray(PCM_CHUNK_FRAMES * 2)
    private val chunkOut = FloatArray(PCM_CHUNK_FRAMES * 2)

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

        natLowL.setCutoff(sampleRate, 150f); natLowR.setCutoff(sampleRate, 150f)
        natSideAir.setHighShelf(sampleRate, 5500f, 1.3f, 0.7071f)
        natCfLpL.setCutoff(sampleRate, 720f); natCfLpR.setCutoff(sampleRate, 720f)
        val natCfMax = (sampleRate * 0.002f).toInt() + 8
        natCfDelayL.init(natCfMax); natCfDelayR.init(natCfMax)
        natCfDelaySamples = sampleRate * 0.00028f
        val natErMax = (sampleRate * 0.015f).toInt() + 8
        natErDelayL.init(natErMax); natErDelayR.init(natErMax)
        natErDampL.setCutoff(sampleRate, 5200f); natErDampR.setCutoff(sampleRate, 5200f)
        natErTap1L = sampleRate * 0.0053f; natErTap2L = sampleRate * 0.0087f
        natErTap1R = sampleRate * 0.0061f; natErTap2R = sampleRate * 0.0099f

        wsLowL.setCutoff(sampleRate, 165f); wsLowR.setCutoff(sampleRate, 165f)
        wsVocalLp.setCutoff(sampleRate, 3200f); wsVocalHp.setCutoff(sampleRate, 300f)
        wsApA1.setAllpass(sampleRate, 520f, 0.7071f); wsApA2.setAllpass(sampleRate, 2350f, 0.7071f)
        wsApB1.setAllpass(sampleRate, 1180f, 0.7071f); wsApB2.setAllpass(sampleRate, 5100f, 0.7071f)
        wsSideAir.setHighShelf(sampleRate, 4000f, 3.0f, 0.7071f)
        wsSidePres.setPeaking(sampleRate, 1850f, 1.8f, 1.1f)
        val wsMicMax = (sampleRate * 0.004f).toInt() + 8
        wsMicroL.init(wsMicMax); wsMicroR.init(wsMicMax)
        wsMicroSamples = sampleRate * 0.00042f
        wsEnvAlpha = 1f - exp(-1f / (0.025f * sampleRate))

        val immItdMax = (sampleRate * 0.028f).toInt() + 16
        immFrontItdL.init(immItdMax); immFrontItdR.init(immItdMax)
        immRearDelayL.init(immItdMax); immRearDelayR.init(immItdMax)
        val cfMax = (sampleRate * 0.003f).toInt() + 8
        immCfDelayL.init(cfMax); immCfDelayR.init(cfMax)
        val immErMax = (sampleRate * 0.065f).toInt() + 16
        immErDelayL.init(immErMax); immErDelayR.init(immErMax)
        immFrontShL.setCutoff(sampleRate, 1550f); immFrontShR.setCutoff(sampleRate, 1550f)
        immRearShL.setCutoff(sampleRate, 1050f); immRearShR.setCutoff(sampleRate, 1050f)
        immCfLpL.setCutoff(sampleRate, 700f); immCfLpR.setCutoff(sampleRate, 700f)
        immErDampL.setCutoff(sampleRate, 4700f); immErDampR.setCutoff(sampleRate, 4700f)
        immFrontPeakL.setPeaking(sampleRate, 3500f, 3.2f, 1.35f); immFrontPeakR.setPeaking(sampleRate, 3500f, 3.2f, 1.35f)
        immFrontNotchL.setPeaking(sampleRate, 7800f, -3.4f, 2.2f); immFrontNotchR.setPeaking(sampleRate, 7800f, -3.4f, 2.2f)
        immRearShelfL.setHighShelf(sampleRate, 2300f, -6.2f, 0.7071f); immRearShelfR.setHighShelf(sampleRate, 2300f, -6.2f, 0.7071f)
        immRearResL.setPeaking(sampleRate, 1250f, 2.4f, 1.4f); immRearResR.setPeaking(sampleRate, 1250f, 2.4f, 1.4f)
        immFrontItdSamples = sampleRate * 0.000340f
        immRearDelayLSamples = sampleRate * 0.0112f
        immRearDelayRSamples = sampleRate * 0.0141f
        immCfDelaySamples = sampleRate * 0.00030f
        val immErMs = floatArrayOf(6.3f, 10.7f, 15.9f, 21.7f, 27.3f, 33.1f)
        for (i in 0 until 6) immErBaseTaps[i] = sampleRate * immErMs[i] * 0.001f
        val diffMax = (sampleRate * 0.045f).toInt() + 16
        immDiffL.init(diffMax); immDiffR.init(diffMax)
        immDiffTapL = sampleRate * 0.0247f; immDiffTapR = sampleRate * 0.0313f
        immDiffDampL.setCutoff(sampleRate, 4200f); immDiffDampR.setCutoff(sampleRate, 4200f)
        immDiffHpL.setCutoff(sampleRate, 210f); immDiffHpR.setCutoff(sampleRate, 210f)

        cinDlgLp.setCutoff(sampleRate, 3500f); cinDlgHp.setCutoff(sampleRate, 280f)
        cinDlgPres.setPeaking(sampleRate, 2900f, 1.8f, 1.3f)
        cinCfLpL.setCutoff(sampleRate, 700f); cinCfLpR.setCutoff(sampleRate, 700f)
        cinCfDelayL.init(cfMax); cinCfDelayR.init(cfMax)
        cinCfDelaySamples = sampleRate * 0.00028f
        val cinErMax = (sampleRate * 0.080f).toInt() + 16
        cinErDelayL.init(cinErMax); cinErDelayR.init(cinErMax)
        cinErDampL.setCutoff(sampleRate, 4500f); cinErDampR.setCutoff(sampleRate, 4500f)
        val cinErMs = floatArrayOf(8.3f, 12.7f, 17.9f, 23.3f, 29.1f, 35.3f, 41.7f, 47.3f)
        for (i in 0 until 8) cinErBaseTaps[i] = sampleRate * cinErMs[i] * 0.001f
        val cinFdnMs = floatArrayOf(29.3f, 37.1f, 43.9f, 53.3f)
        for (i in 0 until 4) {
            cinFdnBaseTaps[i] = sampleRate * cinFdnMs[i] * 0.001f
            cinFdnLines[i].init((cinFdnBaseTaps[i] * 1.4f).toInt() + 16)
            cinFdnDamp[i].setCutoff(sampleRate, 3800f)
            cinFdnMudHp[i].setCutoff(sampleRate, 185f)
        }
        val cinPreMax = (sampleRate * 0.030f).toInt() + 8
        cinPreL.init(cinPreMax); cinPreR.init(cinPreMax)
        cinPreSamples = sampleRate * 0.016f
        cinWarmL.setPeaking(sampleRate, 125f, 2.2f, 0.9f)
        cinWarmR.setPeaking(sampleRate, 125f, 2.2f, 0.9f)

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
        dsPreL.init(dsPreMax); dsPreR.init(dsPreMax)
        dsPreSamples = sampleRate * 0.028f
        val dsFdnMs = floatArrayOf(41.9f, 53.7f, 67.3f, 79.7f)
        for (i in 0 until 4) {
            dsFdnTaps[i] = sampleRate * dsFdnMs[i] * 0.001f
            dsFdnLines[i].init((dsFdnTaps[i] * 1.25f).toInt() + 16)
            dsFdnDamp[i].setCutoff(sampleRate, 4200f)
            dsFdnHp[i].setCutoff(sampleRate, 170f)
        }

        resetState()
    }

    fun resetState() {
        dcHpL.reset(); dcHpR.reset()
        bassShelfL.reset(); bassShelfR.reset()
        bassMudDipL.reset(); bassMudDipR.reset()

        natLowL.reset(); natLowR.reset(); natSideAir.reset()
        natCfLpL.reset(); natCfLpR.reset(); natCfDelayL.reset(); natCfDelayR.reset()
        natErDelayL.reset(); natErDelayR.reset(); natErDampL.reset(); natErDampR.reset()

        wsLowL.reset(); wsLowR.reset(); wsVocalLp.reset(); wsVocalHp.reset()
        wsApA1.reset(); wsApA2.reset(); wsApB1.reset(); wsApB2.reset()
        wsSideAir.reset(); wsSidePres.reset(); wsMicroL.reset(); wsMicroR.reset()
        wsMidEnv = 0f; wsSideEnv = 0f

        immIrL.reset(); immIrR.reset()
        immFrontItdL.reset(); immFrontItdR.reset(); immRearDelayL.reset(); immRearDelayR.reset()
        immCfDelayL.reset(); immCfDelayR.reset(); immErDelayL.reset(); immErDelayR.reset()
        immFrontShL.reset(); immFrontShR.reset(); immRearShL.reset(); immRearShR.reset()
        immCfLpL.reset(); immCfLpR.reset(); immErDampL.reset(); immErDampR.reset()
        immFrontPeakL.reset(); immFrontPeakR.reset(); immFrontNotchL.reset(); immFrontNotchR.reset()
        immRearShelfL.reset(); immRearShelfR.reset(); immRearResL.reset(); immRearResR.reset()
        immDiffL.reset(); immDiffR.reset(); immDiffDampL.reset(); immDiffDampR.reset()
        immDiffHpL.reset(); immDiffHpR.reset()

        cinDlgLp.reset(); cinDlgHp.reset(); cinDlgPres.reset()
        cinCfLpL.reset(); cinCfLpR.reset(); cinCfDelayL.reset(); cinCfDelayR.reset()
        cinErDelayL.reset(); cinErDelayR.reset(); cinErDampL.reset(); cinErDampR.reset()
        cinPreL.reset(); cinPreR.reset(); cinWarmL.reset(); cinWarmR.reset()
        for (i in 0 until 4) { cinFdnLines[i].reset(); cinFdnDamp[i].reset(); cinFdnMudHp[i].reset() }

        dsVocalLp.reset(); dsVocalHp.reset(); dsLowL.reset(); dsLowR.reset()
        dsApA.reset(); dsApB.reset(); dsAirL.reset(); dsAirR.reset()
        dsErDelayL.reset(); dsErDelayR.reset(); dsErDampL.reset(); dsErDampR.reset()
        dsPreL.reset(); dsPreR.reset()
        for (i in 0 until 4) { dsFdnLines[i].reset(); dsFdnDamp[i].reset(); dsFdnHp[i].reset() }

        limEnv = 1f
        dryPowerEnv = 1e-4f
        wetPowerEnv = 1e-4f
        loudnessMatchGain = 1f

        curWet = if (targetEnabled) 1f else 0f
        activeMode = targetMode
        prevMode = activeMode
        modeBlend = 1f
        curIntensity = targetIntensity
        curBass = targetBass

        lastBassDb = -999f
        lastRouteProfile = -1
        lastModeForBass = -1
        updateRouteAndBassFilters(curBass, targetRouteProfile, activeMode)
    }

    fun setParameters(config: SpatialAudioConfig, routeProfile: Int = ROUTE_UNKNOWN_SYSTEM) {
        val c = config.clamped()
        targetEnabled = c.enabled
        targetMode = c.mode.modeId.coerceIn(MODE_NATURAL, MODE_DEEP_SPACE)
        targetIntensity = c.spatialIntensity
        targetBass = c.bassEnhancement
        targetRouteProfile = routeProfile.coerceIn(ROUTE_WIRED_HEADPHONES, ROUTE_UNKNOWN_SYSTEM)
    }

    fun loadMeasuredHrir(leftIr: FloatArray?, rightIr: FloatArray?): Boolean {
        if (leftIr != null && rightIr != null && leftIr.isNotEmpty() && rightIr.isNotEmpty()) {
            immIrL.setImpulse(leftIr)
            immIrR.setImpulse(rightIr)
            hasMeasuredHrir = true
        } else {
            immIrL.setImpulse(null)
            immIrR.setImpulse(null)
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
        val tgtBass = targetBass
        val routeProfile = targetRouteProfile

        val nextBass = curBass + (tgtBass - curBass) * min(1f, smoothCoeff * frameCount)
        updateRouteAndBassFilters(nextBass, routeProfile, activeMode)

        val s = smoothCoeff
        val isMono = inputChannels == 1
        val ceiling = if (routeProfile == ROUTE_BLUETOOTH_HEADPHONES) 0.920f
        else if (routeProfile == ROUTE_UNKNOWN_SYSTEM) 0.944f else 0.966f
        val threshold = ceiling * 0.93f

        for (i in 0 until frameCount) {
            val dryL = sanitize(if (isMono) input[i] else input[i * 2])
            val dryR = sanitize(if (isMono) input[i] else input[i * 2 + 1])

            curWet += s * (tgtWet - curWet)
            curIntensity += s * (tgtIntensity - curIntensity)
            curBass += s * (tgtBass - curBass)

            val xL = bassMudDipL.process(bassShelfL.process(dcHpL.process(dryL)))
            val xR = bassMudDipR.process(bassShelfR.process(dcHpR.process(dryR)))

            var wetL = xL
            var wetR = xR
            if (curIntensity > 1e-4f) {
                runMode(activeMode, xL, xR, isMono, routeProfile, frameOutA)
                wetL = frameOutA[0]
                wetR = frameOutA[1]
                if (modeBlend < 0.9995f && prevMode != activeMode) {
                    runMode(prevMode, xL, xR, isMono, routeProfile, frameOutB)
                    modeBlend += s * (1f - modeBlend)
                    wetL = frameOutB[0] + modeBlend * (wetL - frameOutB[0])
                    wetR = frameOutB[1] + modeBlend * (wetR - frameOutB[1])
                } else {
                    modeBlend = 1f
                }
            } else {
                modeBlend = 1f
            }

            val refPow = 0.5f * (xL * xL + xR * xR)
            val wetPow = 0.5f * (wetL * wetL + wetR * wetR)
            dryPowerEnv += loudEnvCoeff * (refPow - dryPowerEnv)
            wetPowerEnv += loudEnvCoeff * (wetPow - wetPowerEnv)
            if (dryPowerEnv > 1e-6f && wetPowerEnv > 1e-6f) {
                val targetMatch = sqrt(dryPowerEnv / wetPowerEnv).coerceIn(0.78f, 1.12f)
                loudnessMatchGain += loudGainCoeff * (targetMatch - loudnessMatchGain)
            }
            val bassHeadroom = 1f / (1f + 0.14f * curBass)
            wetL *= loudnessMatchGain * bassHeadroom
            wetR *= loudnessMatchGain * bassHeadroom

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
            MODE_WIDE_STEREO -> processWideStereo(xL, xR, isMono, routeProfile, out)
            MODE_IMMERSIVE -> processImmersive(xL, xR, isMono, routeProfile, out)
            MODE_CINEMA -> processCinema(xL, xR, isMono, routeProfile, out)
            MODE_DEEP_SPACE -> processDeepSpace(xL, xR, isMono, routeProfile, out)
            else -> processNatural(xL, xR, isMono, routeProfile, out)
        }
    }

    private fun processNatural(xL: Float, xR: Float, isMono: Boolean, routeProfile: Int, out: FloatArray) {
        val isSpeaker = routeProfile == ROUTE_BUILT_IN_SPEAKER || routeProfile == ROUTE_BLUETOOTH_SPEAKER
        val amt = curIntensity.coerceIn(0f, 1f)

        val lowL = natLowL.process(xL); val lowR = natLowR.process(xR)
        val hiL = xL - lowL; val hiR = xR - lowR
        val lowMid = 0.5f * (lowL + lowR)
        val lowSide = 0.5f * (lowL - lowR) * (1f - 0.35f * amt)
        val hiMid = 0.5f * (hiL + hiR); val hiSide = 0.5f * (hiL - hiR)

        val sideGain = 1f + amt * (if (isSpeaker) 0.56f else 0.45f)
        val shapedSide = hiSide + amt * (natSideAir.process(hiSide * sideGain) - hiSide)
        val stageNorm = 1f / sqrt(0.92f + 0.08f * sideGain * sideGain)
        val sL = (lowMid + lowSide) + hiMid + shapedSide * stageNorm
        val sR = (lowMid - lowSide) + hiMid - shapedSide * stageNorm

        natErDelayL.push(natErDampL.process(sL)); natErDelayR.push(natErDampR.process(sR))
        val erL = 0.55f * natErDelayL.readLinear(natErTap1L) + 0.45f * natErDelayR.readLinear(natErTap2L)
        val erR = 0.55f * natErDelayR.readLinear(natErTap1R) - 0.45f * natErDelayL.readLinear(natErTap2R)
        val erMix = amt * (if (isMono) 0.12f else 0.07f)
        val erNorm = 1f / sqrt(1f + erMix * erMix)
        val rL = (sL + erL * erMix) * erNorm
        val rR = (sR + erR * erMix) * erNorm

        natCfDelayL.push(natCfLpL.process(rL)); natCfDelayR.push(natCfLpR.process(rR))
        val cfRoute = if (isSpeaker) 0f else if (routeProfile == ROUTE_UNKNOWN_SYSTEM) 0.50f else 1f
        val cfAmt = amt * 0.15f * cfRoute
        val cfNorm = 1f / (1f + cfAmt * 0.55f)
        out[0] = (rL + cfAmt * natCfDelayR.readLinear(natCfDelaySamples)) * cfNorm
        out[1] = (rR + cfAmt * natCfDelayL.readLinear(natCfDelaySamples)) * cfNorm
    }

    private fun processWideStereo(xL: Float, xR: Float, isMono: Boolean, routeProfile: Int, out: FloatArray) {
        val isSpeaker = routeProfile == ROUTE_BUILT_IN_SPEAKER || routeProfile == ROUTE_BLUETOOTH_SPEAKER
        val amt = curIntensity.coerceIn(0f, 1f)

        val lowL = wsLowL.process(xL); val lowR = wsLowR.process(xR)
        val hiL = xL - lowL; val hiR = xR - lowR
        val lowMid = 0.5f * (lowL + lowR)
        val lowSide = 0.5f * (lowL - lowR) * (1f - 0.80f * amt)
        val hiMid = 0.5f * (hiL + hiR); val hiSide = 0.5f * (hiL - hiR)
        val vocalMid = wsVocalHp.process(wsVocalLp.process(hiMid))
        val nonVocalMid = hiMid - vocalMid
        wsMidEnv += wsEnvAlpha * (abs(vocalMid) - wsMidEnv)
        wsSideEnv += wsEnvAlpha * (abs(hiSide) - wsSideEnv)
        val centerDom = wsMidEnv / (wsMidEnv + wsSideEnv + 1e-4f)

        val decA = wsApA2.process(wsApA1.process(nonVocalMid + hiSide * 0.42f))
        val decB = wsApB2.process(wsApB1.process(nonVocalMid - hiSide * 0.42f))
        val decorSide = 0.5f * (decA - decB)

        val spkBoost = if (isSpeaker) 1.16f else 1f
        val sideGain = 1f + amt * 2.55f * spkBoost * (1f - 0.10f * centerDom)
        val decorAmt = (if (isMono) 0.95f else 0.78f) * amt
        val enhancedSide = wsSideAir.process(wsSidePres.process(hiSide * sideGain)) + decorSide * decorAmt
        val keptMid = vocalMid * (1f - 0.02f * amt) + nonVocalMid * (1f - 0.22f * amt)
        val sideNorm = 1f / sqrt(0.94f + 0.06f * sideGain * sideGain)
        val finalSide = enhancedSide * sideNorm

        wsMicroL.push(finalSide); wsMicroR.push(-finalSide)
        val cueMix = amt * (if (isSpeaker) 0.22f else 0.18f)
        val sL = finalSide * (1f - cueMix) + wsMicroL.readLinear(wsMicroSamples) * cueMix
        val sR = -finalSide * (1f - cueMix) + wsMicroR.readLinear(wsMicroSamples) * cueMix

        out[0] = (lowMid + lowSide) + keptMid + sL
        out[1] = (lowMid - lowSide) + keptMid + sR
    }

    private fun processImmersive(xL: Float, xR: Float, isMono: Boolean, routeProfile: Int, out: FloatArray) {
        val isSpeaker = routeProfile == ROUTE_BUILT_IN_SPEAKER || routeProfile == ROUTE_BLUETOOTH_SPEAKER
        val amt = curIntensity.coerceIn(0f, 1f)
        val hrtfScale = if (isSpeaker) 0.55f else if (routeProfile == ROUTE_BLUETOOTH_HEADPHONES) 0.94f
        else if (routeProfile == ROUTE_UNKNOWN_SYSTEM) 0.80f else 1.0f
        val effInt = (amt * hrtfScale).coerceIn(0f, 1f)

        var srcL = xL; var srcR = xR
        if (hasMeasuredHrir && !isSpeaker) {
            val cL = immIrL.process(xL); val cR = immIrR.process(xR)
            val mix = (effInt * 0.78f).coerceIn(0f, 0.85f)
            srcL = xL * (1f - mix) + cL * mix
            srcR = xR * (1f - mix) + cR * mix
        }

        val mid = 0.5f * (srcL + srcR); val side = 0.5f * (srcL - srcR)
        val wBoost = 1f + amt * (if (isSpeaker) 1.05f else 0.92f)
        val fL = mid + side * wBoost; val fR = mid - side * wBoost

        val pFL = immFrontNotchL.process(immFrontPeakL.process(fL))
        val pFR = immFrontNotchR.process(immFrontPeakR.process(fR))
        val ipsiFL = fL * (1f - 0.78f * effInt) + pFL * (0.78f * effInt)
        val ipsiFR = fR * (1f - 0.78f * effInt) + pFR * (0.78f * effInt)

        immFrontItdL.push(immFrontShL.process(fL)); immFrontItdR.push(immFrontShR.process(fR))
        val contraScale = if (isSpeaker) 0f else 0.28f * effInt
        val binFrontL = (ipsiFL + contraScale * immFrontItdR.readLinear(immFrontItdSamples)) / (1f + contraScale * 0.58f)
        val binFrontR = (ipsiFR + contraScale * immFrontItdL.readLinear(immFrontItdSamples)) / (1f + contraScale * 0.58f)

        val rearSeedL = if (isMono) mid * 0.82f else side * 0.96f + mid * 0.36f
        val rearSeedR = if (isMono) -mid * 0.82f else -side * 0.96f + mid * 0.36f
        immRearDelayL.push(immRearResL.process(immRearShelfL.process(rearSeedL)))
        immRearDelayR.push(immRearResR.process(immRearShelfR.process(rearSeedR)))

        val rL = immRearDelayL.readLinear(immRearDelayLSamples)
        val rR = immRearDelayR.readLinear(immRearDelayRSamples)
        val binRearL = rL * 0.86f + immRearShR.process(rR) * (if (isSpeaker) 0.06f else 0.24f)
        val binRearR = rR * 0.86f + immRearShL.process(rL) * (if (isSpeaker) 0.06f else 0.24f)

        val rearMix = (amt * (0.58f + 0.14f * effInt)).coerceIn(0f, 0.72f)
        val stageNorm = 1f / sqrt(1f + rearMix * rearMix * 0.85f)
        val directL = (binFrontL + binRearL * rearMix) * stageNorm
        val directR = (binFrontR + binRearR * rearMix) * stageNorm

        immErDelayL.push(immErDampL.process(directL)); immErDelayR.push(immErDampR.process(directR))
        val erL =
            0.30f * immErDelayL.readLinear(immErBaseTaps[0]) +
                0.25f * immErDelayR.readLinear(immErBaseTaps[1]) -
                0.19f * immErDelayL.readLinear(immErBaseTaps[2]) +
                0.15f * immErDelayR.readLinear(immErBaseTaps[3]) -
                0.11f * immErDelayL.readLinear(immErBaseTaps[4]) +
                0.08f * immErDelayR.readLinear(immErBaseTaps[5])
        val erR =
            0.30f * immErDelayR.readLinear(immErBaseTaps[0]) +
                0.25f * immErDelayL.readLinear(immErBaseTaps[1]) -
                0.19f * immErDelayR.readLinear(immErBaseTaps[2]) +
                0.15f * immErDelayL.readLinear(immErBaseTaps[3]) -
                0.11f * immErDelayR.readLinear(immErBaseTaps[4]) +
                0.08f * immErDelayL.readLinear(immErBaseTaps[5])

        val dL = immDiffHpL.process(immDiffDampL.process(immDiffL.readLinear(immDiffTapL)))
        val dR = immDiffHpR.process(immDiffDampR.process(immDiffR.readLinear(immDiffTapR)))
        val fb = if (isSpeaker) 0.36f else 0.44f
        immDiffL.push(sanitize(directL * 0.45f + (dL - dR) * 0.5f * fb))
        immDiffR.push(sanitize(directR * 0.45f + (dR + dL) * 0.5f * fb))

        val erMix = (amt * (if (isSpeaker) 0.30f else 0.38f)).coerceIn(0f, 0.44f)
        val diffMix = (amt * (if (isSpeaker) 0.18f else 0.26f)).coerceIn(0f, 0.32f)
        val envNorm = 1f / sqrt(1f + erMix * erMix + diffMix * diffMix)
        val sL = (directL + erL * erMix + dL * diffMix) * envNorm
        val sR = (directR + erR * erMix + dR * diffMix) * envNorm

        immCfDelayL.push(immCfLpL.process(sL)); immCfDelayR.push(immCfLpR.process(sR))
        val cfRoute = if (isSpeaker) 0f else if (routeProfile == ROUTE_UNKNOWN_SYSTEM) 0.50f else 1f
        val cfAmt = amt * 0.18f * cfRoute
        val cfNorm = 1f / (1f + cfAmt * 0.60f)
        out[0] = (sL + cfAmt * immCfDelayR.readLinear(immCfDelaySamples)) * cfNorm
        out[1] = (sR + cfAmt * immCfDelayL.readLinear(immCfDelaySamples)) * cfNorm
    }

    private fun processCinema(xL: Float, xR: Float, isMono: Boolean, routeProfile: Int, out: FloatArray) {
        val isBuiltInSpeaker = routeProfile == ROUTE_BUILT_IN_SPEAKER
        val isAnySpeaker = isBuiltInSpeaker || routeProfile == ROUTE_BLUETOOTH_SPEAKER
        val amt = curIntensity.coerceIn(0f, 1f)

        val mid = 0.5f * (xL + xR); val side = 0.5f * (xL - xR)
        val rawDialogue = cinDlgHp.process(cinDlgLp.process(mid))
        val dialogue = rawDialogue + amt * 0.65f * (cinDlgPres.process(rawDialogue) - rawDialogue)
        val musicMid = mid - rawDialogue

        val widthGain = 1f + amt * (if (isAnySpeaker) 1.15f else 1.05f)
        val stageNorm = 1f / sqrt(0.80f + 0.20f * widthGain * widthGain)
        val frontL = (dialogue * (1f + 0.08f * amt) + musicMid * (1f - 0.10f * amt) + side * widthGain) * stageNorm
        val frontR = (dialogue * (1f + 0.08f * amt) + musicMid * (1f - 0.10f * amt) - side * widthGain) * stageNorm

        cinErDelayL.push(cinErDampL.process(frontL)); cinErDelayR.push(cinErDampR.process(frontR))
        val erL =
            0.29f * cinErDelayL.readLinear(cinErBaseTaps[0]) +
                0.24f * cinErDelayR.readLinear(cinErBaseTaps[1]) -
                0.19f * cinErDelayL.readLinear(cinErBaseTaps[2]) +
                0.16f * cinErDelayR.readLinear(cinErBaseTaps[3]) -
                0.13f * cinErDelayL.readLinear(cinErBaseTaps[4]) +
                0.10f * cinErDelayR.readLinear(cinErBaseTaps[5]) -
                0.08f * cinErDelayL.readLinear(cinErBaseTaps[6]) +
                0.06f * cinErDelayR.readLinear(cinErBaseTaps[7])
        val erR =
            0.29f * cinErDelayR.readLinear(cinErBaseTaps[0]) +
                0.24f * cinErDelayL.readLinear(cinErBaseTaps[1]) -
                0.19f * cinErDelayR.readLinear(cinErBaseTaps[2]) +
                0.16f * cinErDelayL.readLinear(cinErBaseTaps[3]) -
                0.13f * cinErDelayR.readLinear(cinErBaseTaps[4]) +
                0.10f * cinErDelayL.readLinear(cinErBaseTaps[5]) -
                0.08f * cinErDelayR.readLinear(cinErBaseTaps[6]) +
                0.06f * cinErDelayL.readLinear(cinErBaseTaps[7])

        cinPreL.push(frontL - dialogue * 0.22f * amt)
        cinPreR.push(frontR - dialogue * 0.22f * amt)
        val pdL = cinPreL.readLinear(cinPreSamples); val pdR = cinPreR.readLinear(cinPreSamples)

        val d0 = cinFdnMudHp[0].process(cinFdnDamp[0].process(cinFdnLines[0].readLinear(cinFdnBaseTaps[0])))
        val d1 = cinFdnMudHp[1].process(cinFdnDamp[1].process(cinFdnLines[1].readLinear(cinFdnBaseTaps[1])))
        val d2 = cinFdnMudHp[2].process(cinFdnDamp[2].process(cinFdnLines[2].readLinear(cinFdnBaseTaps[2])))
        val d3 = cinFdnMudHp[3].process(cinFdnDamp[3].process(cinFdnLines[3].readLinear(cinFdnBaseTaps[3])))

        val h0 = 0.5f * (d0 + d1 + d2 + d3)
        val h1 = 0.5f * (d0 - d1 + d2 - d3)
        val h2 = 0.5f * (d0 + d1 - d2 - d3)
        val h3 = 0.5f * (d0 - d1 - d2 + d3)

        val fb = if (isBuiltInSpeaker) 0.46f else 0.48f + 0.14f * amt
        val inGain = 0.56f
        cinFdnLines[0].push(sanitize(h0 * fb + pdL * inGain))
        cinFdnLines[1].push(sanitize(h1 * fb + pdR * inGain))
        cinFdnLines[2].push(sanitize(h2 * fb + (pdL - pdR) * 0.60f * inGain))
        cinFdnLines[3].push(sanitize(h3 * fb + (pdL + pdR) * 0.60f * inGain))

        val revL = 0.72f * (d0 + d2 - d1 * 0.38f)
        val revR = 0.72f * (d1 - d2 + d3 * 0.38f)

        val routeAmbScale = if (isBuiltInSpeaker) 0.78f else if (routeProfile == ROUTE_BLUETOOTH_HEADPHONES) 0.90f else 1f
        val erMix = (amt * 0.44f * routeAmbScale).coerceIn(0f, 0.48f)
        val revMix = ((amt * 0.46f + if (isMono) 0.12f * amt else 0f) * routeAmbScale).coerceIn(0f, 0.52f)
        val directKeep = 1f / sqrt(1f + erMix * erMix + revMix * revMix * 1.15f)
        val rawCL = frontL * directKeep + erL * erMix + revL * revMix
        val rawCR = frontR * directKeep + erR * erMix + revR * revMix
        val warmL = rawCL + amt * (cinWarmL.process(rawCL) - rawCL)
        val warmR = rawCR + amt * (cinWarmR.process(rawCR) - rawCR)

        cinCfDelayL.push(cinCfLpL.process(warmL)); cinCfDelayR.push(cinCfLpR.process(warmR))
        val cfRoute = if (isAnySpeaker) 0f else if (routeProfile == ROUTE_UNKNOWN_SYSTEM) 0.50f else 1f
        val cfAmt = amt * 0.16f * cfRoute
        val cfNorm = 1f / (1f + cfAmt * 0.60f)
        out[0] = (warmL + cfAmt * cinCfDelayR.readLinear(cinCfDelaySamples)) * cfNorm
        out[1] = (warmR + cfAmt * cinCfDelayL.readLinear(cinCfDelaySamples)) * cfNorm
    }

    private fun processDeepSpace(xL: Float, xR: Float, isMono: Boolean, routeProfile: Int, out: FloatArray) {
        val isBuiltInSpeaker = routeProfile == ROUTE_BUILT_IN_SPEAKER
        val amt = curIntensity.coerceIn(0f, 1f)

        val lowL = dsLowL.process(xL); val lowR = dsLowR.process(xR)
        val hiL = xL - lowL; val hiR = xR - lowR
        val lowMid = 0.5f * (lowL + lowR)
        val lowSide = 0.5f * (lowL - lowR) * (1f - 0.75f * amt)
        val hiMid = 0.5f * (hiL + hiR); val hiSide = 0.5f * (hiL - hiR)

        val vocal = dsVocalHp.process(dsVocalLp.process(hiMid))
        val nonVocalMid = hiMid - vocal
        val decor = 0.5f * (dsApA.process(nonVocalMid + hiSide * 0.4f) - dsApB.process(nonVocalMid - hiSide * 0.4f))
        val sideGain = 1f + amt * 1.45f
        val stageNorm = 1f / sqrt(0.84f + 0.16f * sideGain * sideGain)
        val expSide = (hiSide * sideGain + decor * amt * (if (isMono) 0.72f else 0.46f)) * stageNorm

        val coreL = (lowMid + lowSide) + vocal + nonVocalMid * (1f - 0.12f * amt) + expSide
        val coreR = (lowMid - lowSide) + vocal + nonVocalMid * (1f - 0.12f * amt) - expSide

        dsErDelayL.push(dsErDampL.process(coreL)); dsErDelayR.push(dsErDampR.process(coreR))
        val erL =
            0.27f * dsErDelayL.readLinear(dsErTaps[0]) +
                0.23f * dsErDelayR.readLinear(dsErTaps[1]) -
                0.19f * dsErDelayL.readLinear(dsErTaps[2]) +
                0.16f * dsErDelayR.readLinear(dsErTaps[3]) -
                0.13f * dsErDelayL.readLinear(dsErTaps[4]) +
                0.11f * dsErDelayR.readLinear(dsErTaps[5]) -
                0.09f * dsErDelayL.readLinear(dsErTaps[6]) +
                0.07f * dsErDelayR.readLinear(dsErTaps[7])
        val erR =
            0.27f * dsErDelayR.readLinear(dsErTaps[0]) +
                0.23f * dsErDelayL.readLinear(dsErTaps[1]) -
                0.19f * dsErDelayR.readLinear(dsErTaps[2]) +
                0.16f * dsErDelayL.readLinear(dsErTaps[3]) -
                0.13f * dsErDelayR.readLinear(dsErTaps[4]) +
                0.11f * dsErDelayL.readLinear(dsErTaps[5]) -
                0.09f * dsErDelayR.readLinear(dsErTaps[6]) +
                0.07f * dsErDelayL.readLinear(dsErTaps[7])

        dsPreL.push(coreL); dsPreR.push(coreR)
        val pdL = dsPreL.readLinear(dsPreSamples); val pdR = dsPreR.readLinear(dsPreSamples)

        val d0 = dsFdnHp[0].process(dsFdnDamp[0].process(dsFdnLines[0].readLinear(dsFdnTaps[0])))
        val d1 = dsFdnHp[1].process(dsFdnDamp[1].process(dsFdnLines[1].readLinear(dsFdnTaps[1])))
        val d2 = dsFdnHp[2].process(dsFdnDamp[2].process(dsFdnLines[2].readLinear(dsFdnTaps[2])))
        val d3 = dsFdnHp[3].process(dsFdnDamp[3].process(dsFdnLines[3].readLinear(dsFdnTaps[3])))

        val h0 = 0.5f * (d0 + d1 + d2 + d3)
        val h1 = 0.5f * (d0 - d1 + d2 - d3)
        val h2 = 0.5f * (d0 + d1 - d2 - d3)
        val h3 = 0.5f * (d0 - d1 - d2 + d3)

        val fb = if (isBuiltInSpeaker) 0.48f + 0.12f * amt else 0.58f + 0.20f * amt
        val inGain = 0.55f
        dsFdnLines[0].push(sanitize(h0 * fb + pdL * inGain))
        dsFdnLines[1].push(sanitize(h1 * fb + pdR * inGain))
        dsFdnLines[2].push(sanitize(h2 * fb + (pdL - pdR) * 0.65f * inGain))
        dsFdnLines[3].push(sanitize(h3 * fb + (pdL + pdR) * 0.65f * inGain))

        val haloL = dsAirL.process(0.75f * (d0 + d2 - 0.42f * d1))
        val haloR = dsAirR.process(0.75f * (d1 - d2 + 0.42f * d3))

        val routeScale = if (isBuiltInSpeaker) 0.78f else 1f
        val erMix = (amt * 0.36f * routeScale).coerceIn(0f, 0.42f)
        val revMix = (amt * (if (isMono) 0.66f else 0.58f) * routeScale).coerceIn(0f, 0.68f)
        val directKeep = 1f / sqrt(1f + erMix * erMix + revMix * revMix * 1.10f)
        out[0] = coreL * directKeep + erL * erMix + haloL * revMix
        out[1] = coreR * directKeep + erR * erMix + haloR * revMix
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
        val isCinemaOrDeep = mode == MODE_CINEMA || mode == MODE_DEEP_SPACE

        if (routeProfile != lastRouteProfile || mode != lastModeForBass) {
            val hpHz = if (isBuiltInSpeaker) 58f else if (isBtSpeaker) 42f else if (isUnknown) 35f else 28f
            dcHpL.setHighPass(sampleRate, hpHz, 0.7071f)
            dcHpR.setHighPass(sampleRate, hpHz, 0.7071f)
            lastRouteProfile = routeProfile
            lastModeForBass = mode
            lastBassDb = -999f
        }
        val shelfHz = if (isBuiltInSpeaker) 115f else if (isCinemaOrDeep) 95f else 105f
        val maxDb = if (isBuiltInSpeaker) 4.2f else if (isUnknown) (if (isCinemaOrDeep) 6.8f else 5.8f) else if (isCinemaOrDeep) 8.2f else 7.0f
        val amt = bassAmount.coerceIn(0f, 1f)
        val targetDb = amt * maxDb
        if (abs(targetDb - lastBassDb) >= 0.05f) {
            bassShelfL.setLowShelf(sampleRate, shelfHz, targetDb, 0.72f)
            bassShelfR.setLowShelf(sampleRate, shelfHz, targetDb, 0.72f)
            val mudDipDb = -1.6f * amt
            bassMudDipL.setPeaking(sampleRate, 250f, mudDipDb, 1.15f)
            bassMudDipR.setPeaking(sampleRate, 250f, mudDipDb, 1.15f)
            lastBassDb = targetDb
        }
    }

    companion object {
        const val PCM_CHUNK_FRAMES = 512

        const val MODE_NATURAL = 0
        const val MODE_WIDE_STEREO = 1
        const val MODE_IMMERSIVE = 2
        const val MODE_CINEMA = 3
        const val MODE_DEEP_SPACE = 4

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
