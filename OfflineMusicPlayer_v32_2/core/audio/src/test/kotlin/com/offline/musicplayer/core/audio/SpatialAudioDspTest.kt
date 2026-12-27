package com.offline.musicplayer.core.audio

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import com.offline.musicplayer.core.audio.spatial.HrirDatasetStatus
import com.offline.musicplayer.core.audio.spatial.KotlinSpatialAudioDsp
import com.offline.musicplayer.core.audio.spatial.MeasuredHrirLoader
import com.offline.musicplayer.core.audio.spatial.SpatialAudioAbVerifier
import com.offline.musicplayer.core.audio.spatial.SpatialAudioConfig
import com.offline.musicplayer.core.audio.spatial.SpatialAudioDiagnostics
import com.offline.musicplayer.core.audio.spatial.SpatialAudioMode
import com.offline.musicplayer.core.audio.spatial.SpatialAudioProcessor
import com.offline.musicplayer.core.audio.spatial.SpatialOutputRoute
import com.offline.musicplayer.core.audio.spatial.SpatialProcessingIndicator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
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

class SpatialAudioDspTest {

    private fun makeStimulus(sr: Int, frames: Int): FloatArray {
        val dry = FloatArray(frames * 2)
        val twoPi = 2.0 * PI
        for (i in 0 until frames) {
            val t = i.toDouble() / sr
            val bass = 0.25 * sin(twoPi * 80.0 * t)
            val vocal = 0.20 * sin(twoPi * 1000.0 * t)
            val gtrL = 0.16 * sin(twoPi * 620.0 * t)
            val gtrR = 0.16 * sin(twoPi * 940.0 * t)
            val air = 0.12 * sin(twoPi * 3800.0 * t)
            dry[i * 2] = (bass + vocal + gtrL * 0.85 + gtrR * 0.22 + air * 0.72).toFloat()
            dry[i * 2 + 1] = (bass + vocal + gtrL * 0.22 + gtrR * 0.85 + air * 0.48).toFloat()
        }
        return dry
    }

    private fun goertzelDb(stereo: FloatArray, start: Int, count: Int, sr: Float, freqHz: Float): Double {
        val w = 2.0 * PI * freqHz / sr
        val coeff = 2.0 * cos(w)
        var s0 = 0.0; var s1 = 0.0; var s2 = 0.0
        for (i in 0 until count) {
            val x = 0.5 * (stereo[(start + i) * 2] + stereo[(start + i) * 2 + 1])
            s0 = x + coeff * s1 - s2
            s2 = s1; s1 = s0
        }
        val mag = sqrt(max(s1 * s1 + s2 * s2 - coeff * s1 * s2, 1e-18)) / (count * 0.5)
        return 20.0 * log10(max(mag, 1e-9))
    }

    @Test
    fun fiveV32Modes_removedNaturalMigration_preservedRotaryDefaults_andRouteProfiles() {
        assertEquals(
            listOf("Wide Stereo", "3D Surround", "Immersive", "Cinema", "Deep Space"),
            SpatialAudioMode.entries.map { it.displayName }
        )
        assertEquals(
            "Creates a three-dimensional listening experience with enhanced directional perception, spatial depth, front-to-rear movement cues and immersive virtual surround.",
            SpatialAudioMode.SURROUND_3D.introduction
        )
        assertEquals("Expands stereo width and improves instrument separation.", SpatialAudioMode.WIDE_STEREO.introduction)
        assertEquals("Creates a deeper, more enveloping spatial listening experience.", SpatialAudioMode.IMMERSIVE.introduction)
        assertEquals("Enhances front-stage depth, dialogue presence and cinematic ambience.", SpatialAudioMode.CINEMA.introduction)
        assertEquals("Creates expansive atmospheric depth with immersive spatial ambience.", SpatialAudioMode.DEEP_SPACE.introduction)

        // Removed NATURAL and legacy IMMERSIVE_CINEMA can never reappear
        assertEquals(SpatialAudioMode.WIDE_STEREO, SpatialAudioMode.fromStoredName("NATURAL"))
        assertEquals(SpatialAudioMode.CINEMA, SpatialAudioMode.fromStoredName("IMMERSIVE_CINEMA"))
        assertEquals(SpatialAudioMode.SURROUND_3D, SpatialAudioMode.fromStoredName("SURROUND_3D"))

        // Preserved V31 rotary knob defaults
        assertEquals(0.65f, SpatialAudioConfig.DEFAULT.spatialIntensity, 1e-6f)
        assertEquals(0.30f, SpatialAudioConfig.DEFAULT.bassEnhancement, 1e-6f)

        // Honest 3-way spatial processing indicator
        assertEquals(
            SpatialProcessingIndicator.APPROXIMATE_PARAMETRIC_HRTF,
            SpatialAudioDiagnostics(activeRoute = SpatialOutputRoute.WIRED_HEADPHONES, hasMeasuredHrir = false).spatialProcessingIndicator
        )
        assertEquals(
            SpatialProcessingIndicator.MEASURED_HRIR_CONVOLUTION,
            SpatialAudioDiagnostics(activeRoute = SpatialOutputRoute.WIRED_HEADPHONES, hasMeasuredHrir = true).spatialProcessingIndicator
        )
        assertEquals(
            SpatialProcessingIndicator.SPEAKER_OPTIMIZED_SPATIAL,
            SpatialAudioDiagnostics(activeRoute = SpatialOutputRoute.BUILT_IN_SPEAKER, hasMeasuredHrir = true).spatialProcessingIndicator
        )
    }

    @Test
    fun disabledBypass_isBitExact() {
        val dsp = KotlinSpatialAudioDsp()
        dsp.configure(48000)
        dsp.setParameters(SpatialAudioConfig.forMode(SpatialAudioMode.DEEP_SPACE, enabled = false), SpatialOutputRoute.WIRED_HEADPHONES.profileId)
        dsp.resetState()

        val frames = 1024
        val input = makeStimulus(48000, frames)
        val output = FloatArray(frames * 2)
        dsp.processFloatArray(input, output, frames, inputChannels = 2)
        for (i in input.indices) assertEquals(input[i], output[i], 0f)
    }

    @Test
    fun allFiveModes_produceDistinctSafePcmOutputsAt44100And48000Hz() {
        for (sr in listOf(44100, 48000)) {
            val results = SpatialAudioAbVerifier.runComparison(
                routeProfile = SpatialOutputRoute.WIRED_HEADPHONES.profileId,
                sampleRate = sr,
                spatialIntensity = 0.75f,
                bassEnhancement = 0.30f
            )
            assertEquals(6, results.size)
            val bypass = results[0]
            val wide = results[1]
            assertTrue(bypass.loudnessMatchedDiffDb < -170f)
            results.drop(1).forEach { r ->
                assertTrue("[$sr] ${r.modeName} must transform PCM (${r.loudnessMatchedDiffDb} dB)", r.loudnessMatchedDiffDb > -20f)
                assertTrue("[$sr] ${r.modeName} must not clip (peak=${r.peakDbfs})", r.peakDbfs <= -0.25f)
                assertTrue("[$sr] ${r.modeName} must preserve mono phase (${r.monoPhaseRetentionDb} dB)", r.monoPhaseRetentionDb > -5.5f)
            }
            assertTrue("[$sr] Wide Stereo must strongly expand Side/Mid", wide.sideToMidRatio > bypass.sideToMidRatio * 1.75f)
        }
    }

    @Test
    fun surround3D_hasDirectionalMovementAndSeparateHeadphoneVsSpeakerProcessing() {
        val sr = 48000
        val longFrames = sr * 4
        val vocIn = FloatArray(longFrames * 2)
        for (i in 0 until longFrames) {
            val t = i.toDouble() / sr
            val vocal = 0.32 * sin(2.0 * PI * 950.0 * t)
            val instL = 0.22 * sin(2.0 * PI * 520.0 * t)
            val instR = 0.22 * sin(2.0 * PI * 1420.0 * t)
            vocIn[i * 2] = (vocal + instL * 0.90 + instR * 0.15).toFloat()
            vocIn[i * 2 + 1] = (vocal + instL * 0.15 + instR * 0.90).toFloat()
        }
        val out3d = FloatArray(longFrames * 2)
        KotlinSpatialAudioDsp().apply {
            configure(sr)
            setParameters(SpatialAudioConfig.forMode(SpatialAudioMode.SURROUND_3D, true, 0.85f, 0.30f), SpatialOutputRoute.WIRED_HEADPHONES.profileId)
            resetState()
            processFloatArray(vocIn, out3d, longFrames, 2)
        }

        fun sideRms(start: Int, n: Int): Double {
            var acc = 0.0
            for (i in start until start + n) {
                val sd = 0.5 * (out3d[i * 2] - out3d[i * 2 + 1])
                acc += sd * sd
            }
            return sqrt(acc / n)
        }
        val sdA = sideRms(24000, 16384)
        val sdB = sideRms(110000, 16384)
        val vocalRetDb = goertzelDb(out3d, 24000, 16384, sr.toFloat(), 950f) - goertzelDb(vocIn, 24000, 16384, sr.toFloat(), 950f)
        assertTrue("3D Surround must show smooth directional surround movement beyond static widening", abs(sdA - sdB) / max(sdA, 1e-6) > 0.015)
        assertTrue("3D Surround must preserve center vocal clarity ($vocalRetDb dB)", vocalRetDb > -2.5)

        // Separate headphone vs speaker path
        val shortFrames = 8192
        val dry = makeStimulus(sr, shortFrames)
        val hpOut = FloatArray(shortFrames * 2)
        val spkOut = FloatArray(shortFrames * 2)
        val cfg = SpatialAudioConfig.forMode(SpatialAudioMode.SURROUND_3D, true, 0.85f, 0.30f)
        KotlinSpatialAudioDsp().apply { configure(sr); setParameters(cfg, SpatialOutputRoute.WIRED_HEADPHONES.profileId); resetState(); processFloatArray(dry, hpOut, shortFrames, 2) }
        KotlinSpatialAudioDsp().apply { configure(sr); setParameters(cfg, SpatialOutputRoute.BUILT_IN_SPEAKER.profileId); resetState(); processFloatArray(dry, spkOut, shortFrames, 2) }
        var diff2 = 0.0; var hp2 = 0.0
        for (i in 2048 until shortFrames) {
            val dl = (hpOut[i * 2] - spkOut[i * 2]).toDouble(); val dr = (hpOut[i * 2 + 1] - spkOut[i * 2 + 1]).toDouble()
            diff2 += 0.5 * (dl * dl + dr * dr)
            hp2 += 0.5 * (hpOut[i * 2] * hpOut[i * 2] + hpOut[i * 2 + 1] * hpOut[i * 2 + 1])
        }
        assertTrue("3D Surround must apply distinct binaural HP vs speaker processing", 20.0 * log10(sqrt(diff2 / max(hp2, 1e-18))) > -14.0)
    }

    @Test
    fun deepSpaceBehavior_andBothRotaryControls_remainPreservedAndIndependent() {
        val sr = 48000
        val frames = 16384
        val dry = makeStimulus(sr, frames)

        fun runConfig(mode: SpatialAudioMode, intensity: Float, bass: Float): FloatArray {
            val out = FloatArray(frames * 2)
            KotlinSpatialAudioDsp().apply {
                configure(sr)
                setParameters(SpatialAudioConfig.forMode(mode, true, intensity, bass), SpatialOutputRoute.WIRED_HEADPHONES.profileId)
                resetState()
                processFloatArray(dry, out, frames, 2)
            }
            return out
        }

        fun sideToMid(buf: FloatArray): Double {
            var m2 = 0.0; var s2 = 0.0
            for (i in 4096 until frames) {
                val m = 0.5 * (buf[i * 2] + buf[i * 2 + 1]); val s = 0.5 * (buf[i * 2] - buf[i * 2 + 1])
                m2 += m * m; s2 += s * s
            }
            return sqrt(s2 / max(m2, 1e-18))
        }

        // Deep Space atmospheric signature matches V31 (RMS ~ -11.54 dB, S/M ~ 0.398)
        val deepOut = runConfig(SpatialAudioMode.DEEP_SPACE, 0.75f, 0.30f)
        val deepSm = sideToMid(deepOut)
        assertTrue("Deep Space V31 Side/Mid character must remain preserved ($deepSm)", deepSm in 0.37..0.43)

        // Spatial Intensity knob
        val sm0 = sideToMid(runConfig(SpatialAudioMode.WIDE_STEREO, 0f, 0f))
        val sm50 = sideToMid(runConfig(SpatialAudioMode.WIDE_STEREO, 0.5f, 0f))
        val sm100 = sideToMid(runConfig(SpatialAudioMode.WIDE_STEREO, 1f, 0f))
        assertTrue(sm0 < sm50 && sm50 < sm100 && sm100 > sm0 * 1.85)

        // Independent Bass Enhancement knob
        val n = frames - 4096
        val b0 = runConfig(SpatialAudioMode.CINEMA, 0f, 0f)
        val b50 = runConfig(SpatialAudioMode.CINEMA, 0f, 0.5f)
        val b100 = runConfig(SpatialAudioMode.CINEMA, 0f, 1f)
        val rel0 = goertzelDb(b0, 4096, n, sr.toFloat(), 80f) - goertzelDb(b0, 4096, n, sr.toFloat(), 1000f)
        val rel50 = goertzelDb(b50, 4096, n, sr.toFloat(), 80f) - goertzelDb(b50, 4096, n, sr.toFloat(), 1000f)
        val rel100 = goertzelDb(b100, 4096, n, sr.toFloat(), 80f) - goertzelDb(b100, 4096, n, sr.toFloat(), 1000f)
        assertTrue(rel0 < rel50 && rel50 < rel100 && rel100 > rel0 + 4.5)
    }

    @Test
    fun allFiveModes_handleMonoSyntheticFirFixtureAndMedia3Pcm16Safely() {
        val sr = 48000
        val frames = 4096
        val monoIn = FloatArray(frames) { i ->
            0.35f * sin(2.0 * PI * 520.0 * i / sr).toFloat() + 0.20f * sin(2.0 * PI * 2100.0 * i / sr).toFloat()
        }
        SpatialAudioMode.entries.forEach { mode ->
            val dsp = KotlinSpatialAudioDsp()
            dsp.configure(sr)
            dsp.setParameters(SpatialAudioConfig.forMode(mode, true, 0.80f, 0.35f), SpatialOutputRoute.WIRED_HEADPHONES.profileId)
            if (mode == SpatialAudioMode.SURROUND_3D) {
                // Synthetic test-only FIR taps to verify convolver plumbing (NOT a real measured HRIR dataset)
                val syntheticTestIrL = FloatArray(32).apply { this[0] = 0.85f; this[5] = -0.18f }
                val syntheticTestIrR = FloatArray(32).apply { this[3] = 0.72f; this[9] = -0.15f }
                assertTrue(dsp.loadMeasuredHrir(syntheticTestIrL, syntheticTestIrR))
            }
            dsp.resetState()
            val out = FloatArray(frames * 2)
            dsp.processFloatArray(monoIn, out, frames, 1)
            var diffE = 0.0; var peak = 0f
            for (i in 1024 until frames) {
                val d = (out[i * 2] - out[i * 2 + 1]).toDouble(); diffE += d * d
                peak = maxOf(peak, abs(out[i * 2]), abs(out[i * 2 + 1]))
            }
            assertTrue("$mode mono->stereo must produce spatial decorrelation", diffE > 0.05)
            assertTrue("$mode must not clip", peak <= 0.967f)
        }

        // MeasuredHrirLoader WAV parser unit test using a synthetic WAV fixture (NOT a real measured production dataset)
        val wavFrames = 32; val dataSize = wavFrames * 8
        val bb = ByteBuffer.allocate(44 + dataSize).order(ByteOrder.LITTLE_ENDIAN)
        bb.put("RIFF".toByteArray(Charsets.US_ASCII)); bb.putInt(36 + dataSize); bb.put("WAVE".toByteArray(Charsets.US_ASCII))
        bb.put("fmt ".toByteArray(Charsets.US_ASCII)); bb.putInt(16); bb.putShort(3); bb.putShort(2)
        bb.putInt(48000); bb.putInt(48000 * 8); bb.putShort(8); bb.putShort(32)
        bb.put("data".toByteArray(Charsets.US_ASCII)); bb.putInt(dataSize)
        for (i in 0 until wavFrames) { bb.putFloat(if (i == 0) 0.8f else 0f); bb.putFloat(if (i == 2) 0.7f else 0f) }
        val ok = MeasuredHrirLoader.parseStereoHrirWav(bb.array(), 48000, "test-fixture/synthetic_32tap.wav", "Unit-Test Synthetic Fixture Only")
        assertEquals(HrirDatasetStatus.LOADED, ok.status); assertNotNull(ok.dataset)
        assertNull(MeasuredHrirLoader.parseStereoHrirWav(bb.array(), 44100, "test-fixture/synthetic_32tap.wav", "Unit-Test Synthetic Fixture Only").dataset)

        // Media3 SpatialAudioProcessor PCM16 check
        val processor = SpatialAudioProcessor(connectToGlobalBridge = false)
        processor.updateParametersDirectly(SpatialAudioConfig.forMode(SpatialAudioMode.SURROUND_3D, true, 0.85f, 0.50f), SpatialOutputRoute.WIRED_HEADPHONES.profileId)
        val out16 = processor.configure(AudioFormat(44100, 2, C.ENCODING_PCM_16BIT))
        assertEquals(44100, out16.sampleRate); assertEquals(2, out16.channelCount)
        processor.flush()
        val in16 = ByteBuffer.allocate(1024 * 4).order(ByteOrder.nativeOrder())
        for (i in 0 until 1024) {
            in16.putShort((18000.0 * sin(2.0 * PI * 620.0 * i / 44100.0)).toInt().toShort())
            in16.putShort((9000.0 * sin(2.0 * PI * 940.0 * i / 44100.0)).toInt().toShort())
        }
        in16.flip(); processor.queueInput(in16)
        assertEquals(1024 * 4, processor.output.remaining()); assertFalse(in16.hasRemaining())
        processor.release()
    }
}
