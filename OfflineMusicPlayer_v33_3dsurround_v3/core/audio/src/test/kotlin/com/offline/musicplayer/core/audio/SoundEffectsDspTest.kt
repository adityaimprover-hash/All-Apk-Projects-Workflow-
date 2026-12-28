package com.offline.musicplayer.core.audio

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import com.offline.musicplayer.core.audio.effects.KotlinSoundEffectsDsp
import com.offline.musicplayer.core.audio.effects.SoundEffectType
import com.offline.musicplayer.core.audio.effects.SoundEffectsAbVerifier
import com.offline.musicplayer.core.audio.effects.SoundEffectsCompatibilityAnalyzer
import com.offline.musicplayer.core.audio.effects.SoundEffectsConfig
import com.offline.musicplayer.core.audio.effects.SoundEffectsProcessor
import com.offline.musicplayer.core.audio.spatial.KotlinSpatialAudioDsp
import com.offline.musicplayer.core.audio.spatial.SpatialAudioConfig
import com.offline.musicplayer.core.audio.spatial.SpatialAudioMode
import com.offline.musicplayer.core.audio.spatial.SpatialOutputRoute
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

class SoundEffectsDspTest {

    private fun goertzelMag(stereo: FloatArray, start: Int, count: Int, sr: Float, freqHz: Float): Double {
        val w = 2.0 * PI * freqHz / sr
        val coeff = 2.0 * cos(w)
        var s0 = 0.0; var s1 = 0.0; var s2 = 0.0
        for (i in 0 until count) {
            val x = 0.5 * (stereo[(start + i) * 2] + stereo[(start + i) * 2 + 1])
            s0 = x + coeff * s1 - s2; s2 = s1; s1 = s0
        }
        return sqrt(max(s1 * s1 + s2 * s2 - coeff * s1 * s2, 1e-18)) / (count * 0.5)
    }

    private fun rmsStereo(buf: FloatArray, start: Int, end: Int): Double {
        var sum = 0.0
        for (i in start until end) {
            val l = buf[i * 2].toDouble(); val r = buf[i * 2 + 1].toDouble()
            assertTrue(l.isFinite() && r.isFinite())
            sum += 0.5 * (l * l + r * r)
        }
        return sqrt(sum / max(end - start, 1))
    }

    private fun toDb(v: Double): Double = 20.0 * log10(max(v, 1e-9))

    @Test
    fun exactlyFiveEffectsExist_andAbDryBypassIsBitExact() {
        assertEquals(
            listOf("Concert Hall", "Studio Room", "Tube Amp", "Clarity", "Bass Boost"),
            SoundEffectType.entries.map { it.displayName }
        )
        val dsp = KotlinSoundEffectsDsp()
        dsp.configure(48000)
        dsp.setParameters(SoundEffectsConfig(masterEnabled = true, abBypassDry = true, concertHallEnabled = true, tubeAmpEnabled = true, bassBoostEnabled = true))
        dsp.resetState()

        val frames = 1024
        val input = FloatArray(frames * 2) { idx ->
            val f = idx / 2
            if (idx % 2 == 0) 0.45f * sin(2.0 * PI * 440.0 * f / 48000.0).toFloat()
            else 0.30f * sin(2.0 * PI * 880.0 * f / 48000.0).toFloat()
        }
        val output = FloatArray(frames * 2)
        dsp.processFloatArray(input, output, frames, 2)
        for (i in input.indices) assertEquals(input[i], output[i], 0f)
    }

    @Test
    fun truePeakLimiter_limitsInterSamplePeaksAt44100And48000Hz() {
        for (sr in listOf(44100, 48000)) {
            val frames = 4096
            val ispIn = FloatArray(frames * 2)
            for (i in 0 until frames) {
                val s = (1.25 * sin(0.5 * PI * i + 0.25 * PI)).toFloat()
                ispIn[i * 2] = s; ispIn[i * 2 + 1] = -s
            }
            val inSamplePeak = ispIn.maxOf { abs(it) }
            val inTruePeak = KotlinSoundEffectsDsp.TruePeakLimiter.measureStereoTruePeak4x(ispIn, frames, 64)
            val limiter = KotlinSoundEffectsDsp.TruePeakLimiter().apply { configure(sr.toFloat()) }
            val ispOut = FloatArray(frames * 2); val tmp = FloatArray(2)
            for (i in 0 until frames) { limiter.processStereoSample(ispIn[i * 2], ispIn[i * 2 + 1], tmp); ispOut[i * 2] = tmp[0]; ispOut[i * 2 + 1] = tmp[1] }
            val outTruePeak = KotlinSoundEffectsDsp.TruePeakLimiter.measureStereoTruePeak4x(ispOut, frames, 256)
            assertTrue(inSamplePeak < 0.90f && inTruePeak > 1.20f && outTruePeak <= 0.972f)
        }
    }

    @Test
    fun concertHallStudioRoomTubeAmpClarityAndRouteAwareBassBoost_allProduceMeasurableSafePcm() {
        val sr = 48000
        // 1. Concert Hall vs Studio Room acoustic separation
        val burstFrames = 32768
        val burst = FloatArray(burstFrames * 2)
        for (i in 0 until 2048) {
            val s = sin(PI * i / 2048.0).toFloat() * 0.45f * sin(2.0 * PI * 600.0 * i / sr).toFloat()
            burst[i * 2] = s; burst[i * 2 + 1] = s
        }
        fun runBurst(cfg: SoundEffectsConfig): FloatArray = FloatArray(burstFrames * 2).also { out ->
            KotlinSoundEffectsDsp().apply { configure(sr); setParameters(cfg); resetState(); processFloatArray(burst, out, burstFrames, 2) }
        }
        val studioOut = runBurst(SoundEffectsConfig(masterEnabled = true, studioRoomEnabled = true, studioRoomIntensity = 0.80f, studioRoomAmbience = 0.60f))
        val hallOut = runBurst(SoundEffectsConfig(masterEnabled = true, concertHallEnabled = true, concertHallIntensity = 0.80f, concertHallDecay = 0.80f, concertHallWetMix = 0.60f))
        assertTrue(toDb(rmsStereo(studioOut, 8640, 26400)) < toDb(rmsStereo(hallOut, 8640, 26400)) - 20.0)
        assertTrue(toDb(rmsStereo(hallOut, 8640, 26400)) > -55.0)

        // 2. Tube Amp harmonics without DC offset
        val frames = 16384
        val sine = FloatArray(frames * 2) { idx -> 0.45f * sin(2.0 * PI * 1000.0 * (idx / 2) / sr).toFloat() }
        val tubeOut = FloatArray(frames * 2)
        KotlinSoundEffectsDsp().apply {
            configure(sr); setParameters(SoundEffectsConfig(masterEnabled = true, tubeAmpEnabled = true, tubeAmpIntensity = 0.85f, tubeAmpWarmth = 0.65f))
            resetState(); processFloatArray(sine, tubeOut, frames, 2)
        }
        val n = frames - 4096
        assertTrue(goertzelMag(tubeOut, 4096, n, sr.toFloat(), 2000f) > goertzelMag(sine, 4096, n, sr.toFloat(), 2000f) * 20.0)
        assertTrue(goertzelMag(tubeOut, 4096, n, sr.toFloat(), 3000f) > goertzelMag(sine, 4096, n, sr.toFloat(), 3000f) * 20.0)

        // 3. Per-effect A/B verifier + route-aware Bass Boost protection
        val results = SoundEffectsAbVerifier.runComparison(sampleRate = sr, routeProfile = SpatialOutputRoute.WIRED_HEADPHONES.profileId)
        assertEquals(6, results.size) // Bypass + 5 effects
        assertTrue(results[0].relDiffFromDryDb < -170f)
        results.drop(1).forEach { r ->
            assertTrue("${r.label} must modify PCM", r.relDiffFromDryDb > -25f)
            assertTrue("${r.label} must not clip", r.peakDbfs <= -0.25f)
        }
        assertTrue(results.first { it.label == "Bass Boost" }.low65HzGainDb > 2.2f)
        assertTrue(results.first { it.label == "Clarity" }.presence2700HzGainDb in 1.5f..5.8f)

        // Built-in Speaker 40 Hz driver-protection check for Bass Boost
        val sub40 = FloatArray(frames * 2) { idx -> 0.30f * sin(2.0 * PI * 40.0 * (idx / 2) / sr).toFloat() }
        val hpBass = FloatArray(frames * 2); val spkBass = FloatArray(frames * 2)
        val bassCfg = SoundEffectsConfig(masterEnabled = true, bassBoostEnabled = true, bassBoostIntensity = 0.85f, bassBoostDepth = 0.70f)
        KotlinSoundEffectsDsp().apply { configure(sr); setParameters(bassCfg, routeProfile = SpatialOutputRoute.WIRED_HEADPHONES.profileId); resetState(); processFloatArray(sub40, hpBass, frames, 2) }
        KotlinSoundEffectsDsp().apply { configure(sr); setParameters(bassCfg, routeProfile = SpatialOutputRoute.BUILT_IN_SPEAKER.profileId); resetState(); processFloatArray(sub40, spkBass, frames, 2) }
        assertTrue("Built-in Speaker must attenuate 40 Hz sub-bass relative to Headphones",
            toDb(goertzelMag(spkBass, 4096, n, sr.toFloat(), 40f)) < toDb(goertzelMag(hpBass, 4096, n, sr.toFloat(), 40f)) - 4.0)
    }

    @Test
    fun chainedSpatialAndAllFiveSoundEffects_plusChunkedPcm16AndMedia3Processor_staySafe() {
        for (sr in listOf(44100, 48000)) {
            val frames = 4096
            val stereoIn = FloatArray(frames * 2) { idx ->
                val t = (idx / 2).toDouble() / sr
                val s = 0.80f * sin(2.0 * PI * 75.0 * t).toFloat() + 0.35f * sin(2.0 * PI * 2200.0 * t).toFloat()
                if (idx % 2 == 0) s else -s * 0.7f
            }
            val spatialOut = FloatArray(frames * 2); val finalOut = FloatArray(frames * 2)
            val spatialCfg = SpatialAudioConfig.forMode(SpatialAudioMode.CINEMA, enabled = true, spatialIntensity = 0.80f, bassEnhancement = 0.65f)
            KotlinSpatialAudioDsp().apply {
                configure(sr); setParameters(spatialCfg, SpatialOutputRoute.WIRED_HEADPHONES.profileId); resetState()
                processFloatArray(stereoIn, spatialOut, frames, 2)
            }
            val allFive = SoundEffectsConfig(
                masterEnabled = true, concertHallEnabled = true, concertHallIntensity = 1f, concertHallDecay = 1f, concertHallWetMix = 1f,
                studioRoomEnabled = true, studioRoomIntensity = 1f, tubeAmpEnabled = true, tubeAmpIntensity = 1f,
                clarityEnabled = true, clarityIntensity = 1f, bassBoostEnabled = true, bassBoostIntensity = 1f
            )
            KotlinSoundEffectsDsp().apply {
                configure(sr); setParameters(allFive, spatialAudioActive = true, spatialAudioMode = spatialCfg.mode.modeId, routeProfile = SpatialOutputRoute.WIRED_HEADPHONES.profileId)
                resetState(); processFloatArray(spatialOut, finalOut, frames, 2)
            }
            assertTrue(finalOut.maxOf { abs(it) } <= 0.967f)
            assertTrue(KotlinSoundEffectsDsp.TruePeakLimiter.measureStereoTruePeak4x(finalOut, frames, 256) <= 0.975f)
            assertTrue(SoundEffectsCompatibilityAnalyzer.analyze(allFive, spatialCfg).size >= 2)
        }

        val processor = SoundEffectsProcessor(connectToGlobalBridge = false)
        processor.updateParametersDirectly(SoundEffectsConfig(masterEnabled = true, tubeAmpEnabled = true, bassBoostEnabled = true, concertHallEnabled = true))
        val fmt16 = processor.configure(AudioFormat(44100, 2, C.ENCODING_PCM_16BIT))
        assertEquals(44100, fmt16.sampleRate); assertEquals(2, fmt16.channelCount)
        processor.flush()
        val in16 = ByteBuffer.allocate(1024 * 4).order(ByteOrder.nativeOrder())
        for (i in 0 until 1024) {
            in16.putShort((18000.0 * sin(2.0 * PI * 100.0 * i / 44100.0)).toInt().toShort())
            in16.putShort((15000.0 * sin(2.0 * PI * 900.0 * i / 44100.0)).toInt().toShort())
        }
        in16.flip(); processor.queueInput(in16)
        assertEquals(1024 * 4, processor.output.remaining()); assertFalse(in16.hasRemaining())
        val reset = SoundEffectsConfig(masterEnabled = true, concertHallEnabled = true, concertHallDecay = 0.95f).resetEffect(SoundEffectType.CONCERT_HALL)
        assertFalse(reset.concertHallEnabled)
        assertEquals(SoundEffectsConfig.DEFAULT.concertHallDecay, reset.concertHallDecay, 1e-6f)
        processor.release()
    }
}
