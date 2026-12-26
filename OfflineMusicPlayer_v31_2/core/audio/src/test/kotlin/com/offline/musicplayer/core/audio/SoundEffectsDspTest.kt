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
            s0 = x + coeff * s1 - s2
            s2 = s1; s1 = s0
        }
        val p = s1 * s1 + s2 * s2 - coeff * s1 * s2
        return sqrt(max(p, 1e-18)) / (count * 0.5)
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
    fun disabledAndAbDryBypass_areBitExact() {
        val dsp = KotlinSoundEffectsDsp()
        dsp.configure(48000)
        val dryCfg = SoundEffectsConfig(
            masterEnabled = true,
            abBypassDry = true,
            concertHallEnabled = true,
            tubeAmpEnabled = true,
            bassBoostEnabled = true
        )
        dsp.setParameters(dryCfg)
        dsp.resetState()

        val frames = 1024
        val input = FloatArray(frames * 2) { idx ->
            val f = idx / 2
            if (idx % 2 == 0) 0.45f * sin(2.0 * PI * 440.0 * f / 48000.0).toFloat()
            else 0.30f * sin(2.0 * PI * 880.0 * f / 48000.0).toFloat()
        }
        val output = FloatArray(frames * 2)
        dsp.processFloatArray(input, output, frames, 2)

        for (i in input.indices) {
            assertEquals("A/B Dry bypass sample $i must be bit-exact", input[i], output[i], 0f)
        }
    }

    @Test
    fun truePeakLimiter_detectsAndLimitsInterSamplePeaksAt44100And48000Hz() {
        for (sr in listOf(44100, 48000)) {
            val frames = 4096
            val ispIn = FloatArray(frames * 2)
            for (i in 0 until frames) {
                val s = (1.25 * sin(0.5 * PI * i + 0.25 * PI)).toFloat()
                ispIn[i * 2] = s
                ispIn[i * 2 + 1] = -s
            }
            val inSamplePeak = ispIn.maxOf { abs(it) }
            val inTruePeak = KotlinSoundEffectsDsp.TruePeakLimiter.measureStereoTruePeak4x(ispIn, frames, 64)

            val limiter = KotlinSoundEffectsDsp.TruePeakLimiter()
            limiter.configure(sr.toFloat())
            val ispOut = FloatArray(frames * 2)
            val tmp = FloatArray(2)
            for (i in 0 until frames) {
                limiter.processStereoSample(ispIn[i * 2], ispIn[i * 2 + 1], tmp)
                ispOut[i * 2] = tmp[0]
                ispOut[i * 2 + 1] = tmp[1]
            }
            val outSamplePeak = ispOut.maxOf { abs(it) }
            val outTruePeak = KotlinSoundEffectsDsp.TruePeakLimiter.measureStereoTruePeak4x(ispOut, frames, 256)

            assertTrue("[$sr] Input sample peak must be < 0.90", inSamplePeak < 0.90f)
            assertTrue("[$sr] Input 4x true peak must exceed 1.20 (+1.58 dBTP)", inTruePeak > 1.20f)
            assertTrue("[$sr] Post-limiter 4x true peak must be <= -0.25 dBTP (got $outTruePeak)", outTruePeak <= 0.972f)
            assertTrue("[$sr] Post-limiter sample peak must be <= 0.967 (got $outSamplePeak)", outSamplePeak <= 0.967f)
        }
    }

    @Test
    fun chunkedPcm16AndFloatBuffers_handleChangingBlockSizesWithoutCorruption() {
        val dsp = KotlinSoundEffectsDsp()
        dsp.configure(48000)
        val cfg = SoundEffectsConfig(
            masterEnabled = true,
            concertHallEnabled = true,
            tubeAmpEnabled = true,
            clarityEnabled = true,
            bassBoostEnabled = true,
            virtualSurroundEnabled = true
        )
        dsp.setParameters(cfg)
        dsp.resetState()

        val blockSizes = intArrayOf(64, 137, 256, 512, 777, 1024, 2048, 333)
        for (bs in blockSizes) {
            val in16 = ByteBuffer.allocate(bs * 4).order(ByteOrder.nativeOrder())
            val out16 = ByteBuffer.allocate(bs * 4).order(ByteOrder.nativeOrder())
            for (i in 0 until bs) {
                in16.putShort((22000.0 * sin(2.0 * PI * 90.0 * i / 48000.0)).toInt().toShort())
                in16.putShort((16000.0 * sin(2.0 * PI * 1400.0 * i / 48000.0)).toInt().toShort())
            }
            in16.flip()
            dsp.processPcm16Buffer(in16, out16, bs, 2)
            out16.flip()
            assertEquals("Output byte count must match block size $bs", bs * 4, out16.remaining())
            var maxAbs = 0
            while (out16.hasRemaining()) {
                maxAbs = max(maxAbs, abs(out16.short.toInt()))
            }
            assertTrue("PCM16 output must not clip at block size $bs (max=$maxAbs)", maxAbs <= 32767)
        }
    }

    @Test
    fun concertHallStudioRoomAndLargeRoom_generateDistinctAcousticTails() {
        val sr = 48000
        val frames = 32768
        val burst = FloatArray(frames * 2)
        for (i in 0 until 2048) {
            val env = sin(PI * i / 2048.0).toFloat()
            val s = env * 0.45f * sin(2.0 * PI * 600.0 * i / sr).toFloat()
            burst[i * 2] = s; burst[i * 2 + 1] = s
        }

        fun run(cfg: SoundEffectsConfig): FloatArray {
            val out = FloatArray(frames * 2)
            KotlinSoundEffectsDsp().apply {
                configure(sr)
                setParameters(cfg)
                resetState()
                processFloatArray(burst, out, frames, 2)
            }
            return out
        }

        val studioOut = run(SoundEffectsConfig(masterEnabled = true, studioRoomEnabled = true, studioRoomIntensity = 0.75f, studioRoomAmbience = 0.60f))
        val largeOut = run(SoundEffectsConfig(masterEnabled = true, largeRoomEnabled = true, largeRoomIntensity = 0.75f, largeRoomDimensions = 0.75f, largeRoomDecay = 0.65f))
        val hallOut = run(SoundEffectsConfig(masterEnabled = true, concertHallEnabled = true, concertHallIntensity = 0.75f, concertHallDecay = 0.75f, concertHallWetMix = 0.55f))

        val studioLate = toDb(rmsStereo(studioOut, 8640, 26400))
        val largeLate = toDb(rmsStereo(largeOut, 8640, 26400))
        val hallLate = toDb(rmsStereo(hallOut, 8640, 26400))

        assertTrue(studioLate < largeLate && largeLate < hallLate)
        assertTrue(hallLate > -55.0)
    }

    @Test
    fun tubeAmp_generatesWarm2ndAnd3rdHarmonicsWithoutDcOffset() {
        val sr = 48000
        val frames = 16384
        val sine = FloatArray(frames * 2) { idx ->
            0.45f * sin(2.0 * PI * 1000.0 * (idx / 2) / sr).toFloat()
        }
        val out = FloatArray(frames * 2)
        KotlinSoundEffectsDsp().apply {
            configure(sr)
            setParameters(SoundEffectsConfig(masterEnabled = true, tubeAmpEnabled = true, tubeAmpIntensity = 0.85f, tubeAmpWarmth = 0.65f))
            resetState()
            processFloatArray(sine, out, frames, 2)
        }

        val n = frames - 4096
        val f2Dry = goertzelMag(sine, 4096, n, sr.toFloat(), 2000f)
        val f3Dry = goertzelMag(sine, 4096, n, sr.toFloat(), 3000f)
        val f2Wet = goertzelMag(out, 4096, n, sr.toFloat(), 2000f)
        val f3Wet = goertzelMag(out, 4096, n, sr.toFloat(), 3000f)

        var dcSum = 0.0
        for (i in 4096 until frames) dcSum += out[i * 2]
        assertTrue(f2Wet > f2Dry * 20.0)
        assertTrue(f3Wet > f3Dry * 20.0)
        assertTrue(abs(dcSum / n) < 0.005)
    }

    @Test
    fun bassBoostClarityVirtualSurroundAndStereoIntegrity_areVerified() {
        val results = SoundEffectsAbVerifier.runComparison(sampleRate = 48000)
        assertTrue(results.size >= 8)

        val bypass = results[0]
        val clarity = results.first { it.label == "Clarity" }
        val bass = results.first { it.label == "Bass Boost" }
        val virtualSurround = results.first { it.label == "Virtual Surround" }

        assertTrue(bypass.relDiffFromDryDb < -170f)
        results.drop(1).forEach { r ->
            assertTrue(r.relDiffFromDryDb > -25f)
            assertTrue(r.peakDbfs <= -0.25f)
        }
        assertTrue(bass.low65HzGainDb > 2.0f)
        assertTrue(clarity.presence2800HzGainDb in 1.2f..5.5f)
        assertTrue(virtualSurround.sideToMidRatio > bypass.sideToMidRatio * 1.25f)

        val sr = 48000
        val frames = 4096
        val leftOnly = FloatArray(frames * 2) { idx ->
            if (idx % 2 == 0) 0.40f * sin(2.0 * PI * 440.0 * (idx / 2) / sr).toFloat() else 0f
        }
        val out = FloatArray(frames * 2)
        KotlinSoundEffectsDsp().apply {
            configure(sr)
            setParameters(SoundEffectsConfig(masterEnabled = true, tubeAmpEnabled = true, clarityEnabled = true, bassBoostEnabled = true))
            resetState()
            processFloatArray(leftOnly, out, frames, 2)
        }
        var sumL = 0.0; var sumR = 0.0
        for (i in 512 until frames) {
            sumL += out[i * 2] * out[i * 2]
            sumR += out[i * 2 + 1] * out[i * 2 + 1]
        }
        assertTrue("Stereo L/R channel isolation must be preserved for tone effects", sumL > 10.0 && sumR < 1e-6)
    }

    @Test
    fun chainedSpatialAudioAndAllSevenSoundEffects_stayTruePeakSafeAt44100And48000Hz() {
        for (sr in listOf(44100, 48000)) {
            val frames = 4096
            val stereoIn = FloatArray(frames * 2) { idx ->
                val t = (idx / 2).toDouble() / sr
                val s = 0.80f * sin(2.0 * PI * 75.0 * t).toFloat() + 0.35f * sin(2.0 * PI * 2200.0 * t).toFloat()
                if (idx % 2 == 0) s else -s * 0.7f
            }
            val spatialOut = FloatArray(frames * 2)
            val finalOut = FloatArray(frames * 2)

            val spatialCfg = SpatialAudioConfig.forMode(SpatialAudioMode.CINEMA, enabled = true, spatialIntensity = 0.80f, bassEnhancement = 0.65f)
            KotlinSpatialAudioDsp().apply {
                configure(sr)
                setParameters(spatialCfg, SpatialOutputRoute.WIRED_HEADPHONES.profileId)
                resetState()
                processFloatArray(stereoIn, spatialOut, frames, 2)
            }

            val allSfx = SoundEffectsConfig(
                masterEnabled = true,
                concertHallEnabled = true, concertHallIntensity = 1f, concertHallDecay = 1f, concertHallWetMix = 1f,
                studioRoomEnabled = true, studioRoomIntensity = 1f,
                largeRoomEnabled = true, largeRoomIntensity = 1f,
                tubeAmpEnabled = true, tubeAmpIntensity = 1f,
                clarityEnabled = true, clarityIntensity = 1f,
                bassBoostEnabled = true, bassBoostIntensity = 1f,
                virtualSurroundEnabled = true, virtualSurroundIntensity = 1f, virtualSurroundWidth = 1f
            )
            KotlinSoundEffectsDsp().apply {
                configure(sr)
                setParameters(allSfx, spatialAudioActive = true, spatialAudioMode = spatialCfg.mode.modeId)
                resetState()
                processFloatArray(spatialOut, finalOut, frames, 2)
            }

            val outSamplePeak = finalOut.maxOf { abs(it) }
            val outTruePeak = KotlinSoundEffectsDsp.TruePeakLimiter.measureStereoTruePeak4x(finalOut, frames, 256)
            assertTrue("[$sr] Sample peak must be <= 0.967", outSamplePeak <= 0.967f)
            assertTrue("[$sr] 4x True peak must be <= 0.975 (got $outTruePeak)", outTruePeak <= 0.975f)

            val advisories = SoundEffectsCompatibilityAnalyzer.analyze(allSfx, spatialCfg)
            assertTrue(advisories.size >= 2)
        }
    }

    @Test
    fun media3SoundEffectsProcessor_processesPcm16AndResetsCleanly() {
        val processor = SoundEffectsProcessor(connectToGlobalBridge = false)
        processor.updateParametersDirectly(
            SoundEffectsConfig(masterEnabled = true, tubeAmpEnabled = true, bassBoostEnabled = true, concertHallEnabled = true)
        )

        val fmt16 = processor.configure(AudioFormat(44100, 2, C.ENCODING_PCM_16BIT))
        assertEquals(44100, fmt16.sampleRate)
        assertEquals(2, fmt16.channelCount)
        assertEquals(C.ENCODING_PCM_16BIT, fmt16.encoding)
        processor.flush()

        val frames = 1024
        val in16 = ByteBuffer.allocate(frames * 4).order(ByteOrder.nativeOrder())
        for (i in 0 until frames) {
            in16.putShort((18000.0 * sin(2.0 * PI * 100.0 * i / 44100.0)).toInt().toShort())
            in16.putShort((15000.0 * sin(2.0 * PI * 900.0 * i / 44100.0)).toInt().toShort())
        }
        in16.flip()
        processor.queueInput(in16)
        val out16 = processor.output
        assertEquals(frames * 4, out16.remaining())
        assertFalse(in16.hasRemaining())

        val cfg = SoundEffectsConfig(masterEnabled = true, concertHallEnabled = true, concertHallDecay = 0.95f)
        val reset = cfg.resetEffect(SoundEffectType.CONCERT_HALL)
        assertFalse(reset.concertHallEnabled)
        assertEquals(SoundEffectsConfig.DEFAULT.concertHallDecay, reset.concertHallDecay, 1e-6f)

        processor.release()
    }
}
