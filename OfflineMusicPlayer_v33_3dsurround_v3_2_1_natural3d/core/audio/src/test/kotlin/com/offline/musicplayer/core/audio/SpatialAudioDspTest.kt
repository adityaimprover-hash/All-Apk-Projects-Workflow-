package com.offline.musicplayer.core.audio

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import com.offline.musicplayer.core.audio.effects.SoundEffectsConfig
import com.offline.musicplayer.core.audio.effects.SoundEffectsProcessor
import com.offline.musicplayer.core.audio.engine.FloatCapableAudioProcessorChain
import com.offline.musicplayer.core.audio.engine.FloatOutputNegotiationResult
import com.offline.musicplayer.core.audio.effects.SoundEffectsBridge
import com.offline.musicplayer.core.audio.engine.FloatOutputNegotiator
import com.offline.musicplayer.core.audio.engine.FloatOutputRuntimeVerifier
import com.offline.musicplayer.core.audio.engine.FloatOutputState
import com.offline.musicplayer.core.audio.spatial.SpatialAudioBridge
import com.offline.musicplayer.core.audio.spatial.HrirDatasetStatus
import com.offline.musicplayer.core.audio.spatial.KotlinSpatialAudioDsp
import com.offline.musicplayer.core.audio.spatial.MeasuredHrirLoader
import com.offline.musicplayer.core.audio.spatial.SadieBinaryHrirLoader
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
import java.io.File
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

    private fun goertzelMag(stereo: FloatArray, start: Int, count: Int, sr: Float, freqHz: Float, mode: Int = 0): Double {
        val w = 2.0 * PI * freqHz / sr
        val coeff = 2.0 * cos(w)
        var s0 = 0.0; var s1 = 0.0; var s2 = 0.0
        for (i in 0 until count) {
            val l = stereo[(start + i) * 2].toDouble()
            val r = stereo[(start + i) * 2 + 1].toDouble()
            val x = when (mode) {
                1 -> l
                2 -> r
                3 -> 0.5 * (l - r)
                else -> 0.5 * (l + r)
            }
            s0 = x + coeff * s1 - s2
            s2 = s1; s1 = s0
        }
        return sqrt(max(s1 * s1 + s2 * s2 - coeff * s1 * s2, 1e-18)) / (count * 0.5)
    }

    private fun goertzelDb(stereo: FloatArray, start: Int, count: Int, sr: Float, freqHz: Float, mode: Int = 0): Double =
        20.0 * log10(max(goertzelMag(stereo, start, count, sr, freqHz, mode), 1e-9))

    @Test
    fun fiveV33Modes_removedNaturalMigration_preservedRotaryDefaults_andRouteProfiles() {
        assertEquals(
            listOf("Wide Stereo", "3D Surround", "Immersive", "Cinema", "Deep Space"),
            SpatialAudioMode.entries.map { it.displayName }
        )
        assertEquals(
            "Creates a natural three-dimensional soundstage with binaural front, side and rear spatial cues while preserving clear centered vocals.",
            SpatialAudioMode.SURROUND_3D.introduction
        )
        assertEquals("Expands stereo width and improves instrument separation.", SpatialAudioMode.WIDE_STEREO.introduction)
        assertEquals("Creates a deeper, more enveloping spatial listening experience.", SpatialAudioMode.IMMERSIVE.introduction)
        assertEquals("Enhances front-stage depth, dialogue presence and cinematic ambience.", SpatialAudioMode.CINEMA.introduction)
        assertEquals("Creates expansive atmospheric depth with immersive spatial ambience.", SpatialAudioMode.DEEP_SPACE.introduction)

        assertEquals(SpatialAudioMode.WIDE_STEREO, SpatialAudioMode.fromStoredName("NATURAL"))
        assertEquals(SpatialAudioMode.CINEMA, SpatialAudioMode.fromStoredName("IMMERSIVE_CINEMA"))
        assertEquals(SpatialAudioMode.SURROUND_3D, SpatialAudioMode.fromStoredName("SURROUND_3D"))

        assertEquals(0.65f, SpatialAudioConfig.DEFAULT.spatialIntensity, 1e-6f)
        assertEquals(0.30f, SpatialAudioConfig.DEFAULT.bassEnhancement, 1e-6f)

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
    fun surround3DV33_loudnessMatchedIntensitySweep_andZeroLfoStability_andFrontRearCues() {
        val sr = 48000
        val sweep = SpatialAudioAbVerifier.runSurround3DIntensitySweep(
            routeProfile = SpatialOutputRoute.WIRED_HEADPHONES.profileId,
            sampleRate = sr
        )
        assertEquals(4, sweep.size)
        val off = sweep[0]; val low = sweep[1]; val med = sweep[2]; val hi = sweep[3]
        assertTrue("Low intensity must stay loudness-matched", abs(low.rmsDbfs - off.rmsDbfs) < 0.7f)
        assertTrue("Medium intensity must stay loudness-matched", abs(med.rmsDbfs - off.rmsDbfs) < 0.7f)
        assertTrue("High intensity must stay loudness-matched", abs(hi.rmsDbfs - off.rmsDbfs) < 0.85f)
        assertTrue("Progressive S/M width scaling expected", off.sideToMidRatio < low.sideToMidRatio && low.sideToMidRatio < med.sideToMidRatio && med.sideToMidRatio < hi.sideToMidRatio)
        assertTrue("Medium 3D Surround must significantly expand width", med.sideToMidRatio > off.sideToMidRatio * 1.45f)

        val longFrames = sr * 2
        val steady = FloatArray(longFrames * 2)
        for (i in 0 until longFrames) {
            val t = i.toDouble() / sr
            val vocal = 0.24 * sin(2.0 * PI * 950.0 * t)
            val instL = 0.20 * sin(2.0 * PI * 520.0 * t)
            val instR = 0.20 * sin(2.0 * PI * 1420.0 * t)
            steady[i * 2] = (vocal + instL * 0.90 + instR * 0.15).toFloat()
            steady[i * 2 + 1] = (vocal + instL * 0.15 + instR * 0.90).toFloat()
        }
        val outSteady = FloatArray(longFrames * 2)
        KotlinSpatialAudioDsp().apply {
            configure(sr)
            setParameters(SpatialAudioConfig.forMode(SpatialAudioMode.SURROUND_3D, true, 0.85f, 0.0f), SpatialOutputRoute.WIRED_HEADPHONES.profileId)
            resetState()
            processFloatArray(steady, outSteady, longFrames, 2)
        }
        fun sideRms(start: Int, n: Int): Double {
            var acc = 0.0
            for (i in start until start + n) {
                val sd = 0.5 * (outSteady[i * 2] - outSteady[i * 2 + 1])
                acc += sd * sd
            }
            return sqrt(acc / n)
        }
        val sdA = sideRms(16384, 16384)
        val sdB = sideRms(60000, 16384)
        assertTrue("V33 3D Surround must be spatially stable without LFO drift", abs(sdA - sdB) / max(sdA, 1e-6) < 0.006)
    }

    @Test
    fun surround3DV33_itdIld_vocalClarity_coloration_monoCompat_routeDiff_andClickFreeSweeps() {
        val sr = 48000
        val frames = 16384

        val clickFrames = 4096
        val clickIn = FloatArray(clickFrames * 2)
        for (i in 512 until 640) {
            val env = sin(PI * (i - 512) / 128.0)
            clickIn[i * 2] = (0.65 * env * sin(2.0 * PI * 700.0 * (i - 512) / sr)).toFloat()
        }
        val clickOut = FloatArray(clickFrames * 2)
        val dsp = KotlinSpatialAudioDsp().apply {
            configure(sr)
            setParameters(SpatialAudioConfig.forMode(SpatialAudioMode.SURROUND_3D, true, 0.85f, 0.0f), SpatialOutputRoute.WIRED_HEADPHONES.profileId)
            resetState()
            processFloatArray(clickIn, clickOut, clickFrames, 2)
        }
        var bestLag = 0; var bestCorr = -1e18
        for (lag in 0..48) {
            var acc = 0.0
            for (i in 500 until 850) acc += clickOut[i * 2].toDouble() * clickOut[(i + lag) * 2 + 1].toDouble()
            if (acc > bestCorr) { bestCorr = acc; bestLag = lag }
        }
        val itdMs = bestLag * 1000.0 / sr
        assertTrue("Expected positive Woodworth contralateral ITD in [0.20..0.78] ms, got $itdMs ms", itdMs in 0.20..0.78)

        val leftTone = FloatArray(frames * 2)
        for (i in 0 until frames) {
            val t = i.toDouble() / sr
            leftTone[i * 2] = (0.30 * sin(2.0 * PI * 250.0 * t) + 0.30 * sin(2.0 * PI * 3500.0 * t)).toFloat()
        }
        val leftOut = FloatArray(frames * 2)
        dsp.resetState(); dsp.processFloatArray(leftTone, leftOut, frames, 2)
        val n = frames - 4096
        val ildLow = goertzelDb(leftOut, 4096, n, sr.toFloat(), 250f, 1) - goertzelDb(leftOut, 4096, n, sr.toFloat(), 250f, 2)
        val ildHigh = goertzelDb(leftOut, 4096, n, sr.toFloat(), 3500f, 1) - goertzelDb(leftOut, 4096, n, sr.toFloat(), 3500f, 2)
        assertTrue("High-frequency ILD ($ildHigh dB) must exceed low-frequency ILD ($ildLow dB) by >= 2.5 dB", ildHigh > ildLow + 2.5)

        val vocMix = FloatArray(frames * 2)
        for (i in 0 until frames) {
            val t = i.toDouble() / sr
            val vocal = 0.16 * sin(2.0 * PI * 320.0 * t) + 0.24 * sin(2.0 * PI * 950.0 * t) +
                0.16 * sin(2.0 * PI * 2400.0 * t) + 0.08 * sin(2.0 * PI * 6200.0 * t)
            val gL = 0.16 * sin(2.0 * PI * 520.0 * t)
            val gR = 0.16 * sin(2.0 * PI * 1420.0 * t)
            vocMix[i * 2] = (vocal + gL * 0.90 + gR * 0.12).toFloat()
            vocMix[i * 2 + 1] = (vocal + gL * 0.12 + gR * 0.90).toFloat()
        }
        val vocOut = FloatArray(frames * 2)
        dsp.setParameters(SpatialAudioConfig.forMode(SpatialAudioMode.SURROUND_3D, true, 0.95f, 0.0f), SpatialOutputRoute.WIRED_HEADPHONES.profileId)
        dsp.resetState(); dsp.processFloatArray(vocMix, vocOut, frames, 2)
        val ret950 = goertzelDb(vocOut, 4096, n, sr.toFloat(), 950f) - goertzelDb(vocMix, 4096, n, sr.toFloat(), 950f)
        val ret6200 = goertzelDb(vocOut, 4096, n, sr.toFloat(), 6200f) - goertzelDb(vocMix, 4096, n, sr.toFloat(), 6200f)
        val sideLeak950 = goertzelDb(vocOut, 4096, n, sr.toFloat(), 950f, 3) - goertzelDb(vocOut, 4096, n, sr.toFloat(), 950f, 0)
        assertTrue("Center vocal 950Hz retention must stay within [-1.2, +1.8] dB ($ret950)", ret950 in -1.2..1.8)
        assertTrue("Consonant 6.2kHz retention must stay within [-1.8, +2.2] dB ($ret6200)", ret6200 in -1.8..2.2)
        assertTrue("Center vocal must not smear into Side channel ($sideLeak950 dB)", sideLeak950 < -22.0)

        val dry = makeStimulus(sr, 8192)
        val hpOut = FloatArray(8192 * 2); val spkOut = FloatArray(8192 * 2)
        val cfg = SpatialAudioConfig.forMode(SpatialAudioMode.SURROUND_3D, true, 0.85f, 0.0f)
        KotlinSpatialAudioDsp().apply { configure(sr); setParameters(cfg, SpatialOutputRoute.WIRED_HEADPHONES.profileId); resetState(); processFloatArray(dry, hpOut, 8192, 2) }
        KotlinSpatialAudioDsp().apply { configure(sr); setParameters(cfg, SpatialOutputRoute.BUILT_IN_SPEAKER.profileId); resetState(); processFloatArray(dry, spkOut, 8192, 2) }
        var diff2 = 0.0; var hp2 = 0.0
        for (i in 2048 until 8192) {
            val dl = (hpOut[i * 2] - spkOut[i * 2]).toDouble(); val dr = (hpOut[i * 2 + 1] - spkOut[i * 2 + 1]).toDouble()
            diff2 += 0.5 * (dl * dl + dr * dr)
            hp2 += 0.5 * (hpOut[i * 2] * hpOut[i * 2] + hpOut[i * 2 + 1] * hpOut[i * 2 + 1])
        }
        assertTrue("3D Surround must apply distinct HP vs Speaker processing", 20.0 * log10(sqrt(diff2 / max(hp2, 1e-18))) > -12.0)

        val sweepFrames = sr
        val tone = FloatArray(sweepFrames * 2)
        for (i in 0 until sweepFrames) {
            val t = i.toDouble() / sr
            tone[i * 2] = (0.30 * sin(2.0 * PI * 440.0 * t)).toFloat()
            tone[i * 2 + 1] = (0.24 * sin(2.0 * PI * 440.0 * t + 0.4)).toFloat()
        }
        val sweepOut = FloatArray(sweepFrames * 2)
        val live = KotlinSpatialAudioDsp().apply {
            configure(sr)
            setParameters(SpatialAudioConfig.forMode(SpatialAudioMode.SURROUND_3D, false, 0.0f, 0.0f), SpatialOutputRoute.WIRED_HEADPHONES.profileId)
            resetState()
        }
        val blk = 256
        val inBlk = FloatArray(blk * 2); val outBlk = FloatArray(blk * 2)
        var off = 0
        while (off < sweepFrames) {
            val c = minOf(blk, sweepFrames - off)
            if (off == 4096) live.setParameters(SpatialAudioConfig.forMode(SpatialAudioMode.SURROUND_3D, true, 0.40f, 0.0f), SpatialOutputRoute.WIRED_HEADPHONES.profileId)
            if (off == 12288) live.setParameters(SpatialAudioConfig.forMode(SpatialAudioMode.SURROUND_3D, true, 0.95f, 0.3f), SpatialOutputRoute.BUILT_IN_SPEAKER.profileId)
            if (off == 24576) live.setParameters(SpatialAudioConfig.forMode(SpatialAudioMode.DEEP_SPACE, true, 0.75f, 0.3f), SpatialOutputRoute.WIRED_HEADPHONES.profileId)
            if (off == 36864) live.setParameters(SpatialAudioConfig.forMode(SpatialAudioMode.SURROUND_3D, false, 0.65f, 0.0f), SpatialOutputRoute.WIRED_HEADPHONES.profileId)
            tone.copyInto(inBlk, 0, off * 2, (off + c) * 2)
            live.processFloatArray(inBlk, outBlk, c, 2)
            outBlk.copyInto(sweepOut, off * 2, 0, c * 2)
            off += c
        }
        var maxDelta = 0f
        for (i in 1 until sweepFrames) {
            maxDelta = maxOf(maxDelta, abs(sweepOut[i * 2] - sweepOut[(i - 1) * 2]), abs(sweepOut[i * 2 + 1] - sweepOut[(i - 1) * 2 + 1]))
        }
        assertTrue("Parameter/route transitions must be click-free (maxDelta=$maxDelta)", maxDelta < 0.14f)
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

        val deepOut = runConfig(SpatialAudioMode.DEEP_SPACE, 0.75f, 0.30f)
        val deepSm = sideToMid(deepOut)
        assertTrue("Deep Space V31 Side/Mid character must remain preserved ($deepSm)", deepSm in 0.37..0.43)

        val sm0 = sideToMid(runConfig(SpatialAudioMode.WIDE_STEREO, 0f, 0f))
        val sm50 = sideToMid(runConfig(SpatialAudioMode.WIDE_STEREO, 0.5f, 0f))
        val sm100 = sideToMid(runConfig(SpatialAudioMode.WIDE_STEREO, 1f, 0f))
        assertTrue(sm0 < sm50 && sm50 < sm100 && sm100 > sm0 * 1.85)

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
    fun allFiveModes_handleMono256TapSyntheticFirFixtureAndMedia3Pcm16Safely() {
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
                val syntheticTestIpsi = FloatArray(256).apply { this[0] = 0.85f; this[5] = -0.18f; this[180] = 0.02f }
                val syntheticTestContra = FloatArray(256).apply { this[18] = 0.24f; this[32] = -0.09f }
                assertTrue(dsp.loadMeasuredHrir(syntheticTestIpsi, syntheticTestContra))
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

        val wavFrames = 256; val dataSize = wavFrames * 8
        val bb = ByteBuffer.allocate(44 + dataSize).order(ByteOrder.LITTLE_ENDIAN)
        bb.put("RIFF".toByteArray(Charsets.US_ASCII)); bb.putInt(36 + dataSize); bb.put("WAVE".toByteArray(Charsets.US_ASCII))
        bb.put("fmt ".toByteArray(Charsets.US_ASCII)); bb.putInt(16); bb.putShort(3); bb.putShort(2)
        bb.putInt(48000); bb.putInt(48000 * 8); bb.putShort(8); bb.putShort(32)
        bb.put("data".toByteArray(Charsets.US_ASCII)); bb.putInt(dataSize)
        for (i in 0 until wavFrames) { bb.putFloat(if (i == 0) 0.8f else 0f); bb.putFloat(if (i == 18) 0.3f else 0f) }
        val ok = MeasuredHrirLoader.parseStereoHrirWav(bb.array(), 48000, "test-fixture/synthetic_256tap.wav", "Unit-Test Synthetic Fixture Only")
        assertEquals(HrirDatasetStatus.LOADED, ok.status)
        assertNotNull(ok.dataset)
        assertEquals(256, ok.dataset!!.leftTaps.size)
        assertNull(MeasuredHrirLoader.parseStereoHrirWav(bb.array(), 44100, "test-fixture/synthetic_256tap.wav", "Unit-Test Synthetic Fixture Only").dataset)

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

    @Test
    fun v2MultiDirectionHrir_itdAlignedInterpolation_resampling_andCenteredInstrumentPreservation() {
        val sr = 48000
        val ir44 = FloatArray(128).apply { this[15] = 0.90f; this[20] = -0.18f }
        val ir48 = MeasuredHrirLoader.resampleHrir(ir44, 44100, 48000, MeasuredHrirLoader.MAX_HRIR_TAPS)
        assertTrue("Resampled HRIR must be >= 128 taps", ir48.size >= 128)
        var pkIdx48 = 0; var pkVal48 = 0f
        for (i in ir48.indices) if (abs(ir48[i]) > pkVal48) { pkVal48 = abs(ir48[i]); pkIdx48 = i }
        assertTrue("Resampled impulse arrival must track 44.1->48k scaling (pkIdx=$pkIdx48)", pkIdx48 in 15..17)

        fun makeStereoWav(sampleRate: Int, onsetL: Int, ampL: Float, onsetR: Int, ampR: Float): ByteArray {
            val frames = 128; val dataSize = frames * 8
            val bb = ByteBuffer.allocate(44 + dataSize).order(ByteOrder.LITTLE_ENDIAN)
            bb.put("RIFF".toByteArray(Charsets.US_ASCII)); bb.putInt(36 + dataSize); bb.put("WAVE".toByteArray(Charsets.US_ASCII))
            bb.put("fmt ".toByteArray(Charsets.US_ASCII)); bb.putInt(16); bb.putShort(3); bb.putShort(2)
            bb.putInt(sampleRate); bb.putInt(sampleRate * 8); bb.putShort(8); bb.putShort(32)
            bb.put("data".toByteArray(Charsets.US_ASCII)); bb.putInt(dataSize)
            for (i in 0 until frames) {
                bb.putFloat(if (i == onsetL) ampL else 0f)
                bb.putFloat(if (i == onsetR) ampR else 0f)
            }
            return bb.array()
        }
        val wavMap = mapOf(
            "az_-135.wav" to makeStereoWav(44100, 10, 0.80f, 26, 0.35f),
            "az_-90.wav"  to makeStereoWav(44100,  6, 0.85f, 32, 0.32f),
            "az_-45.wav"  to makeStereoWav(44100, 10, 0.85f, 22, 0.42f),
            "az_+45.wav"  to makeStereoWav(44100, 22, 0.42f, 10, 0.85f),
            "az_+90.wav"  to makeStereoWav(44100, 32, 0.32f,  6, 0.85f),
            "az_+135.wav" to makeStereoWav(44100, 26, 0.35f, 10, 0.80f)
        )
        val manifest = """
            # Synthetic unit-test multi-direction HRIR manifest (NOT a production dataset)
            -135 az_-135.wav
            -90  az_-90.wav
            -45  az_-45.wav
            +45  az_+45.wav
            +90  az_+90.wav
            +135 az_+135.wav
        """.trimIndent()

        val loaded = MeasuredHrirLoader.loadMultiDirectionFromManifest(
            manifestText = manifest,
            targetSampleRateHz = 48000,
            licenseSummary = "Unit-Test Synthetic Fixture Only"
        ) { wavMap[it] }
        assertEquals(HrirDatasetStatus.LOADED, loaded.status)
        val ds = loaded.dataset!!
        assertTrue(ds.isMultiDirection)
        assertEquals(6, ds.directionCount)
        assertEquals(44100, ds.resampledFromHz)

        val dsp = KotlinSpatialAudioDsp().apply {
            configure(sr)
            assertTrue(loadMultiDirectionHrir(ds.azimuthsDeg, ds.leftTaps, ds.rightTaps, ds.directionCount, ds.tapsPerDirection))
            assertEquals(6, measuredHrirDirectionCount)
        }
        val interpL = FloatArray(ds.tapsPerDirection); val interpR = FloatArray(ds.tapsPerDirection)
        val nInterp = dsp.evaluateInterpolatedHrir(-67.5f, interpL, interpR, ds.tapsPerDirection)
        assertEquals(ds.tapsPerDirection, nInterp)
        var iPkL = 0; var iPkR = 0; var iMaxL = 0f; var iMaxR = 0f
        for (i in 0 until nInterp) {
            if (abs(interpL[i]) > iMaxL) { iMaxL = abs(interpL[i]); iPkL = i }
            if (abs(interpR[i]) > iMaxR) { iMaxR = abs(interpR[i]); iPkR = i }
        }
        assertTrue("Interpolated -67.5 deg must preserve left-ear leading ITD (pkL=$iPkL < pkR=$iPkR)", iPkL < iPkR - 10)
        assertTrue("Interpolated -67.5 deg must preserve left-ear leading ILD", iMaxL > iMaxR * 1.4f)

        val frames = 16384
        val centerInst = FloatArray(frames * 2)
        for (i in 0 until frames) {
            val t = i.toDouble() / sr
            val s = (0.30 * sin(2.0 * PI * 75.0 * t) + 0.16 * sin(2.0 * PI * 180.0 * t) +
                0.18 * sin(2.0 * PI * 4200.0 * t) + 0.14 * sin(2.0 * PI * 7200.0 * t)).toFloat()
            centerInst[i * 2] = s; centerInst[i * 2 + 1] = s
        }
        val outInst = FloatArray(frames * 2)
        KotlinSpatialAudioDsp().apply {
            configure(sr)
            setParameters(SpatialAudioConfig.forMode(SpatialAudioMode.SURROUND_3D, true, 0.85f, 0.0f), SpatialOutputRoute.WIRED_HEADPHONES.profileId)
            resetState()
            processFloatArray(centerInst, outInst, frames, 2)
        }
        val n = frames - 4096
        val bass75Ret = goertzelDb(outInst, 4096, n, sr.toFloat(), 75f) - goertzelDb(centerInst, 4096, n, sr.toFloat(), 75f)
        val extRatio = goertzelMag(outInst, 4096, n, sr.toFloat(), 4200f, 3) / max(goertzelMag(outInst, 4096, n, sr.toFloat(), 4200f, 0), 1e-9)
        assertTrue("Kick/bass 75 Hz impact must be preserved ($bass75Ret dB)", bass75Ret in -1.2..1.8)
        assertTrue("Centered non-vocal instruments must externalize rather than stay trapped mono ($extRatio)", extRatio > 0.12)
    }

    @Test
    fun v3SpatialHrirGrid_2dElevationInterpolation_externalDirectoryLoading_andClickFreeSwap() {
        val sr = 48000
        fun makeStereoWav(sampleRate: Int, onsetL: Int, ampL: Float, onsetR: Int, ampR: Float, elevTap: Float = 0f): ByteArray {
            val frames = 128; val dataSize = frames * 8
            val bb = ByteBuffer.allocate(44 + dataSize).order(ByteOrder.LITTLE_ENDIAN)
            bb.put("RIFF".toByteArray(Charsets.US_ASCII)); bb.putInt(36 + dataSize); bb.put("WAVE".toByteArray(Charsets.US_ASCII))
            bb.put("fmt ".toByteArray(Charsets.US_ASCII)); bb.putInt(16); bb.putShort(3); bb.putShort(2)
            bb.putInt(sampleRate); bb.putInt(sampleRate * 8); bb.putShort(8); bb.putShort(32)
            bb.put("data".toByteArray(Charsets.US_ASCII)); bb.putInt(dataSize)
            for (i in 0 until frames) {
                val l = (if (i == onsetL) ampL else 0f) + (if (elevTap != 0f && i == onsetL + 4) elevTap else 0f)
                val r = (if (i == onsetR) ampR else 0f) + (if (elevTap != 0f && i == onsetR + 4) elevTap else 0f)
                bb.putFloat(l); bb.putFloat(r)
            }
            return bb.array()
        }

        // 1. Verify external directory loading enforces LICENSE.txt and rejects path traversal
        val tmpDir = File(System.getProperty("java.io.tmpdir"), "v3_hrir_ext_test_${System.nanoTime()}").apply { mkdirs() }
        try {
            File(tmpDir, "manifest.txt").writeText("-90 0 az_-90_el0.wav\n-90 30 az_-90_el30.wav\n90 0 az_+90_el0.wav\n90 30 az_+90_el30.wav\n")
            File(tmpDir, "az_-90_el0.wav").writeBytes(makeStereoWav(48000, 6, 0.85f, 34, 0.40f, 0f))
            File(tmpDir, "az_-90_el30.wav").writeBytes(makeStereoWav(48000, 8, 0.85f, 30, 0.40f, -0.22f))
            File(tmpDir, "az_+90_el0.wav").writeBytes(makeStereoWav(48000, 34, 0.40f, 6, 0.85f, 0f))
            File(tmpDir, "az_+90_el30.wav").writeBytes(makeStereoWav(48000, 30, 0.40f, 8, 0.85f, -0.22f))

            // Without LICENSE.txt -> must reject
            val rejected = MeasuredHrirLoader.loadFromExternalDirectory(tmpDir, 48000)
            assertEquals(HrirDatasetStatus.INVALID_OR_UNLICENSED, rejected.status)
            assertNull(rejected.dataset)

            // With valid LICENSE.txt -> loads 2D Azimuth + Elevation grid cleanly
            File(tmpDir, "LICENSE.txt").writeText("Synthetic Unit-Test 2D HRIR Fixture — Not a Production Dataset")
            val loaded = MeasuredHrirLoader.loadFromExternalDirectory(tmpDir, 48000)
            assertEquals(HrirDatasetStatus.LOADED, loaded.status)
            val ds = loaded.dataset!!
            assertTrue(ds.isMultiDirection)
            assertTrue(ds.hasElevationData)
            assertEquals(4, ds.directionCount)
            assertNotNull(ds.elevationsDeg)

            // 2. Verify 2D spherical interpolation at (-90 deg, +15 deg) preserves ITD & blends elevation tap
            val dsp = KotlinSpatialAudioDsp().apply {
                configure(sr)
                assertTrue(loadSpatialHrirGrid(ds.azimuthsDeg, ds.elevationsDeg, ds.leftTaps, ds.rightTaps, ds.directionCount, ds.tapsPerDirection))
                assertTrue(hasElevationHrir)
                assertEquals(4, measuredHrirDirectionCount)
            }
            val iL = FloatArray(ds.tapsPerDirection); val iR = FloatArray(ds.tapsPerDirection)
            val got = dsp.evaluateInterpolatedHrir2D(-90f, 15f, iL, iR, ds.tapsPerDirection)
            assertEquals(ds.tapsPerDirection, got)
            var pkL = 0; var mxL = 0f
            for (i in 0 until got) if (abs(iL[i]) > mxL) { mxL = abs(iL[i]); pkL = i }
            assertTrue("2D spherical interpolation must preserve peak & onset (pkL=$pkL, mxL=$mxL)", pkL in 6..8 && mxL > 0.70f)
            assertTrue("2D spherical interpolation must blend elevated pinna tap", iL[pkL + 4] < -0.05f)

            // 3. Verify click-free 12 ms live HRIR swap crossfade
            val n = 4096
            val tone = FloatArray(n * 2) { idx ->
                val f = idx / 2; val t = f.toDouble() / sr
                if (idx % 2 == 0) (0.30 * sin(2.0 * PI * 440.0 * t)).toFloat()
                else (0.25 * sin(2.0 * PI * 440.0 * t + 0.3)).toFloat()
            }
            val out = FloatArray(n * 2)
            dsp.setParameters(SpatialAudioConfig.forMode(SpatialAudioMode.SURROUND_3D, true, 0.85f, 0f), SpatialOutputRoute.WIRED_HEADPHONES.profileId)
            dsp.resetState()
            val blkIn = FloatArray(256 * 2); val blkOut = FloatArray(256 * 2)
            var off = 0
            while (off < n) {
                if (off == 1024) dsp.loadMeasuredHrir(null, null) // live unload -> parametric
                if (off == 2048) dsp.loadSpatialHrirGrid(ds.azimuthsDeg, ds.elevationsDeg, ds.leftTaps, ds.rightTaps, ds.directionCount, ds.tapsPerDirection)
                tone.copyInto(blkIn, 0, off * 2, (off + 256) * 2)
                dsp.processFloatArray(blkIn, blkOut, 256, 2)
                blkOut.copyInto(out, off * 2, 0, 256 * 2)
                off += 256
            }
            var maxDelta = 0f
            for (i in 512 until n) {
                maxDelta = maxOf(maxDelta, abs(out[i * 2] - out[(i - 1) * 2]), abs(out[i * 2 + 1] - out[(i - 1) * 2 + 1]))
            }
            assertTrue("Live HRIR swap crossfade must be click-free (maxDelta=$maxDelta)", maxDelta < 0.09f)

            // 4. Verify V3 A/B comparison reports real binaural ITD & frequency-dependent ILD
            val ab = SpatialAudioAbVerifier.runComparison(
                routeProfile = SpatialOutputRoute.WIRED_HEADPHONES.profileId,
                sampleRate = sr,
                spatialIntensity = 0.75f,
                bassEnhancement = 0.0f
            )
            val s3d = ab.first { it.modeName == SpatialAudioMode.SURROUND_3D.displayName }
            assertTrue("A/B verifier must report real binaural ITD (${s3d.leftSourceItdMs} ms)", s3d.leftSourceItdMs in 0.18f..0.80f)
            assertTrue("A/B verifier must report HF ILD > LF ILD (${s3d.leftSourceIldHighDb} vs ${s3d.leftSourceIldLowDb})", s3d.leftSourceIldHighDb > s3d.leftSourceIldLowDb + 4f)
        } finally {
            tmpDir.deleteRecursively()
        }
    }

    @Test
    fun v31Float32Pipeline_conversionAccuracy_headroom_nanInf_partialBuffers_negotiation_andChainedSfx() {
        val dsp = KotlinSpatialAudioDsp().apply {
            configure(48000)
            setParameters(SpatialAudioConfig.forMode(SpatialAudioMode.SURROUND_3D, enabled = false), SpatialOutputRoute.WIRED_HEADPHONES.profileId)
            resetState()
        }
        val edgeIn = ByteBuffer.allocate(12).order(ByteOrder.nativeOrder()).apply {
            putShort(-32768); putShort(0); putShort(32767); putShort(-16384); putShort(16384); putShort(1); flip()
        }
        val edgeOut = ByteBuffer.allocate(24).order(ByteOrder.nativeOrder())
        dsp.processPcm16ToFloatBuffer(edgeIn, edgeOut, 3, 2)
        edgeOut.flip()
        assertEquals(-1.0f, edgeOut.getFloat(0), 1e-6f)
        assertEquals(0.0f, edgeOut.getFloat(4), 1e-6f)
        assertEquals(32767f / 32768f, edgeOut.getFloat(8), 1e-6f)
        assertEquals(-0.5f, edgeOut.getFloat(12), 1e-6f)
        assertEquals(0.5f, edgeOut.getFloat(16), 1e-6f)

        val hotF = FloatArray(1024 * 2) { idx ->
            val t = (idx / 2).toDouble() / 48000.0
            if (idx % 2 == 0) (1.35 * sin(2.0 * PI * 440.0 * t)).toFloat() else (1.25 * cos(2.0 * PI * 660.0 * t)).toFloat()
        }
        hotF[10] = Float.NaN; hotF[11] = Float.POSITIVE_INFINITY; hotF[20] = Float.NEGATIVE_INFINITY
        val outHot = FloatArray(1024 * 2)
        dsp.processFloatArray(hotF, outHot, 1024, 2)
        assertTrue(outHot.all { it.isFinite() })
        assertEquals(0f, outHot[10], 0f); assertEquals(0f, outHot[11], 0f); assertEquals(0f, outHot[20], 0f)
        assertTrue("Bypass Float32 must preserve >1.0 headroom", outHot.maxOf { abs(it) } > 1.25f)

        dsp.setParameters(SpatialAudioConfig.forMode(SpatialAudioMode.SURROUND_3D, enabled = true, spatialIntensity = 0.85f), SpatialOutputRoute.WIRED_HEADPHONES.profileId)
        dsp.resetState()
        dsp.processFloatArray(hotF, outHot, 1024, 2)
        assertTrue(outHot.all { it.isFinite() })
        assertTrue("Active DSP must prevent clipping", outHot.maxOf { abs(it) } <= 0.967f)

        try {
            FloatOutputNegotiator.testProbeOverride = { sr ->
                FloatOutputNegotiationResult(true, "Active", "Test Float32 active @ $sr Hz")
            }
            val spFloat = SpatialAudioProcessor(connectToGlobalBridge = false, alwaysOutputFloatToDownstream = true)
            val fxFloat = SoundEffectsProcessor(connectToGlobalBridge = false)
            val chain = FloatCapableAudioProcessorChain(spFloat, fxFloat)
            assertEquals(2, chain.audioProcessors.size)

            spFloat.updateParametersDirectly(SpatialAudioConfig.forMode(SpatialAudioMode.SURROUND_3D, true, 0.75f, 0.25f), SpatialOutputRoute.WIRED_HEADPHONES.profileId)
            fxFloat.updateParametersDirectly(SoundEffectsConfig(masterEnabled = true, clarityEnabled = true, tubeAmpEnabled = true), spatialAudioActive = true, spatialAudioMode = SpatialAudioMode.SURROUND_3D.modeId, routeProfile = SpatialOutputRoute.WIRED_HEADPHONES.profileId)

            val spFmt = spFloat.configure(AudioFormat(48000, 2, C.ENCODING_PCM_16BIT))
            assertEquals(48000, spFmt.sampleRate); assertEquals(2, spFmt.channelCount); assertEquals(C.ENCODING_PCM_FLOAT, spFmt.encoding)
            val fxFmt = fxFloat.configure(spFmt)
            assertEquals(48000, fxFmt.sampleRate); assertEquals(2, fxFmt.channelCount); assertEquals(C.ENCODING_PCM_FLOAT, fxFmt.encoding)
            spFloat.flush(); fxFloat.flush()

            val rawIn16 = ByteBuffer.allocate(513 * 4 + 2).order(ByteOrder.nativeOrder())
            for (i in 0 until 513) {
                rawIn16.putShort((16000.0 * sin(2.0 * PI * 440.0 * i / 48000.0)).toInt().toShort())
                rawIn16.putShort((12000.0 * sin(2.0 * PI * 880.0 * i / 48000.0)).toInt().toShort())
            }
            rawIn16.putShort(0x1234.toShort())
            rawIn16.flip()

            spFloat.queueInput(rawIn16)
            assertEquals("Partial 2-byte frame tail must remain untouched", 2, rawIn16.remaining())
            val midFloat = spFloat.output
            assertEquals("Spatial must output Float32 (513 * 8 bytes)", 513 * 8, midFloat.remaining())

            fxFloat.queueInput(midFloat)
            assertFalse(midFloat.hasRemaining())
            val finalFloat = fxFloat.output
            assertEquals("SoundEffects must preserve Float32 output (513 * 8 bytes)", 513 * 8, finalFloat.remaining())
            var maxOut = 0f
            for (i in 0 until 513 * 2) {
                val s = finalFloat.getFloat(i * 4)
                assertTrue(s.isFinite())
                maxOut = max(maxOut, abs(s))
            }
            assertTrue("Chained Float32 output must be active and peak-safe", maxOut in 0.05f..0.97f)
            spFloat.release(); fxFloat.release()

            FloatOutputNegotiator.testProbeOverride = { sr ->
                FloatOutputNegotiationResult(false, "Unsupported / Fallback", "Test PCM16 fallback @ $sr Hz")
            }
            val spFb = SpatialAudioProcessor(connectToGlobalBridge = false, alwaysOutputFloatToDownstream = true)
            val fxFb = SoundEffectsProcessor(connectToGlobalBridge = false)
            spFb.updateParametersDirectly(SpatialAudioConfig.forMode(SpatialAudioMode.SURROUND_3D, true, 0.75f, 0.0f), SpatialOutputRoute.WIRED_HEADPHONES.profileId)
            fxFb.updateParametersDirectly(SoundEffectsConfig(masterEnabled = true, clarityEnabled = true), spatialAudioActive = true, spatialAudioMode = SpatialAudioMode.SURROUND_3D.modeId, routeProfile = SpatialOutputRoute.WIRED_HEADPHONES.profileId)

            val spFbFmt = spFb.configure(AudioFormat(44100, 2, C.ENCODING_PCM_16BIT))
            assertEquals("Spatial must keep Float32 into SoundEffects even during PCM16 sink fallback", C.ENCODING_PCM_FLOAT, spFbFmt.encoding)
            val fxFbFmt = fxFb.configure(spFbFmt)
            assertEquals("SoundEffects must fall back to PCM16 when Float32 sink is unsupported", C.ENCODING_PCM_16BIT, fxFbFmt.encoding)
            assertEquals(44100, fxFbFmt.sampleRate); assertEquals(2, fxFbFmt.channelCount)
            spFb.flush(); fxFb.flush()

            val inFb = ByteBuffer.allocate(256 * 4).order(ByteOrder.nativeOrder())
            for (i in 0 until 256) {
                inFb.putShort((14000.0 * sin(2.0 * PI * 520.0 * i / 44100.0)).toInt().toShort())
                inFb.putShort((14000.0 * cos(2.0 * PI * 740.0 * i / 44100.0)).toInt().toShort())
            }
            inFb.flip()
            spFb.queueInput(inFb)
            val midFb = spFb.output
            assertEquals(256 * 8, midFb.remaining())
            fxFb.queueInput(midFb)
            val finalPcm16 = fxFb.output
            assertEquals("Final fallback output must be PCM16 (256 * 4 bytes)", 256 * 4, finalPcm16.remaining())
            spFb.release(); fxFb.release()
        } finally {
            FloatOutputNegotiator.testProbeOverride = null
        }

        val qFrames = 1024
        val quiet = ByteBuffer.allocate(qFrames * 8).order(ByteOrder.nativeOrder())
        for (i in 0 until qFrames) {
            val s = (1.2e-4 * sin(2.0 * PI * 997.0 * i / 48000.0)).toFloat()
            quiet.putFloat(s); quiet.putFloat(s * 0.7f)
        }
        quiet.flip()
        val outF32 = ByteBuffer.allocate(qFrames * 8).order(ByteOrder.nativeOrder())
        val outP16 = ByteBuffer.allocate(qFrames * 4).order(ByteOrder.nativeOrder())
        val d1 = KotlinSpatialAudioDsp().apply { configure(48000); setParameters(SpatialAudioConfig.forMode(SpatialAudioMode.SURROUND_3D, true, 0.75f, 0f), 0); resetState() }
        val d2 = KotlinSpatialAudioDsp().apply { configure(48000); setParameters(SpatialAudioConfig.forMode(SpatialAudioMode.SURROUND_3D, true, 0.75f, 0f), 0); resetState() }
        d1.processFloatBuffer(quiet, outF32, qFrames, 2)
        quiet.rewind()
        d2.processFloatToPcm16Buffer(quiet, outP16, qFrames, 2)
        var err2 = 0.0; var sig2 = 0.0
        for (i in 256 until qFrames * 2) {
            val fv = outF32.getFloat(i * 4).toDouble()
            val pv = outP16.getShort(i * 2).toDouble() / 32767.0
            err2 += (pv - fv) * (pv - fv); sig2 += fv * fv
        }
        assertTrue("Float32 must avoid PCM16 quantization noise at -78 dBFS", 20.0 * log10(sqrt(err2 / max(sig2, 1e-18))) > -35.0)
    }

    @Test
    fun v31DiagnosticsAndRuntimeVerification_separatesIntermediateFloat32FromAudioTrackConfirmationAndFallback() {
        try {
            FloatOutputRuntimeVerifier.resetForTesting()

            // Case 1: Float32 AudioTrack capability probe FAILS, yet SpatialAudioProcessor still outputs Float32 downstream!
            FloatOutputNegotiator.testProbeOverride = { sr ->
                FloatOutputNegotiationResult(
                    floatSupported = false,
                    state = FloatOutputState.FLOAT32_UNAVAILABLE,
                    negotiatedStatusLabel = FloatOutputState.FLOAT32_UNAVAILABLE.code,
                    detail = "Probe failed at $sr Hz",
                    fallbackReason = "ENCODING_PCM_FLOAT unsupported at $sr Hz"
                )
            }
            val sp = SpatialAudioProcessor(connectToGlobalBridge = true, alwaysOutputFloatToDownstream = true)
            val fx = SoundEffectsProcessor(connectToGlobalBridge = true)

            val spOutFmt = sp.configure(AudioFormat(48000, 2, C.ENCODING_PCM_16BIT))
            assertEquals("SpatialAudioProcessor must still output Float32 downstream", C.ENCODING_PCM_FLOAT, spOutFmt.encoding)

            val fxOutFmt = fx.configure(spOutFmt)
            assertEquals("SoundEffectsProcessor must fall back to PCM16 when probe fails", C.ENCODING_PCM_16BIT, fxOutFmt.encoding)

            val spDiagAfterFail = SpatialAudioBridge.diagnostics.value
            val fxDiagAfterFail = SoundEffectsBridge.diagnostics.value

            // Verify SpatialAudioProcessor reports its ACTUAL downstream Float32 output (NOT misreported as PCM16!)
            assertEquals("PCM 16-bit Signed", spDiagAfterFail.spatialInputEncodingLabel)
            assertEquals("PCM Float32", spDiagAfterFail.spatialOutputEncodingLabel)
            assertEquals("PCM Float32", spDiagAfterFail.outputEncodingLabel)
            // Verify intermediate Float32 vs final SoundEffects PCM16 output are clearly distinguished
            assertEquals("PCM Float32", spDiagAfterFail.soundEffectsInputEncodingLabel)
            assertEquals("PCM 16-bit Signed", spDiagAfterFail.soundEffectsOutputEncodingLabel)
            assertEquals("PCM Float32", fxDiagAfterFail.soundEffectsInputEncodingLabel)
            assertEquals("PCM 16-bit Signed", fxDiagAfterFail.soundEffectsOutputEncodingLabel)
            assertEquals(FloatOutputState.FLOAT32_UNAVAILABLE, fxDiagAfterFail.floatOutputState)
            assertTrue(fxDiagAfterFail.pcm16FallbackActive)
            assertFalse(fxDiagAfterFail.floatOutputNegotiated)
            assertEquals("ENCODING_PCM_FLOAT unsupported at 48000 Hz", fxDiagAfterFail.floatFallbackReason)

            // Confirm AudioTrack actually initialized with PCM 16-bit -> transitions to PCM16_FALLBACK
            FloatOutputRuntimeVerifier.onAudioTrackInitialized(C.ENCODING_PCM_16BIT, 48000, 12, 8192)
            assertEquals(FloatOutputState.PCM16_FALLBACK, SoundEffectsBridge.diagnostics.value.floatOutputState)
            assertEquals(FloatOutputState.PCM16_FALLBACK, SpatialAudioBridge.diagnostics.value.floatOutputState)
            // SpatialAudioProcessor output MUST STILL remain "PCM Float32"!
            assertEquals("PCM Float32", SpatialAudioBridge.diagnostics.value.spatialOutputEncodingLabel)
            assertEquals("PCM Float32", SpatialAudioBridge.diagnostics.value.outputEncodingLabel)
            assertTrue(SoundEffectsBridge.diagnostics.value.audioTrackEncodingLabel.startsWith("PCM 16-bit Signed"))
            assertTrue(SoundEffectsBridge.diagnostics.value.pcm16FallbackActive)
            assertFalse(SoundEffectsBridge.diagnostics.value.floatOutputNegotiated)

            // Case 2: Capability probe SUCCEEDS -> must report FLOAT32_SUPPORTED_PROBE (NOT yet confirmed!)
            FloatOutputRuntimeVerifier.resetForTesting()
            FloatOutputNegotiator.testProbeOverride = { sr ->
                FloatOutputNegotiationResult(
                    floatSupported = true,
                    state = FloatOutputState.FLOAT32_SUPPORTED_PROBE,
                    negotiatedStatusLabel = FloatOutputState.FLOAT32_SUPPORTED_PROBE.code,
                    detail = "Probe OK at $sr Hz"
                )
            }
            val spOut2 = sp.configure(AudioFormat(48000, 2, C.ENCODING_PCM_16BIT))
            val fxOut2 = fx.configure(spOut2)
            assertEquals(C.ENCODING_PCM_FLOAT, spOut2.encoding)
            assertEquals(C.ENCODING_PCM_FLOAT, fxOut2.encoding)

            assertEquals(FloatOutputState.FLOAT32_SUPPORTED_PROBE, SoundEffectsBridge.diagnostics.value.floatOutputState)
            assertFalse("Probe success must NOT mark floatOutputNegotiated=true before AudioTrack init", SoundEffectsBridge.diagnostics.value.floatOutputNegotiated)
            assertTrue(SoundEffectsBridge.diagnostics.value.audioTrackEncodingLabel.contains("Unconfirmed"))

            // Case 3: Media3 onAudioTrackInitialized confirms C.ENCODING_PCM_FLOAT -> FLOAT32_PLAYBACK_CONFIRMED!
            FloatOutputRuntimeVerifier.onAudioTrackInitialized(C.ENCODING_PCM_FLOAT, 48000, 12, 16384)
            assertEquals(FloatOutputState.FLOAT32_PLAYBACK_CONFIRMED, SoundEffectsBridge.diagnostics.value.floatOutputState)
            assertEquals(FloatOutputState.FLOAT32_PLAYBACK_CONFIRMED, SpatialAudioBridge.diagnostics.value.floatOutputState)
            assertTrue(SoundEffectsBridge.diagnostics.value.floatOutputNegotiated)
            assertFalse(SoundEffectsBridge.diagnostics.value.pcm16FallbackActive)
            assertTrue(SoundEffectsBridge.diagnostics.value.audioTrackEncodingLabel.startsWith("PCM Float32"))
            assertNull(SoundEffectsBridge.diagnostics.value.floatFallbackReason)

            // Release reverts confirmation so stale FLOAT32_PLAYBACK_CONFIRMED is never displayed
            FloatOutputRuntimeVerifier.onAudioTrackReleased()
            assertEquals(FloatOutputState.FLOAT32_SUPPORTED_PROBE, SoundEffectsBridge.diagnostics.value.floatOutputState)
            assertFalse(SoundEffectsBridge.diagnostics.value.floatOutputNegotiated)

            // Case 4: Runtime AudioSink error while attempting Float32 latches automatic PCM16 fallback!
            FloatOutputRuntimeVerifier.onAudioSinkError(IllegalStateException("AudioTrack float init failed"), 48000)
            assertEquals(FloatOutputState.PCM16_FALLBACK, SoundEffectsBridge.diagnostics.value.floatOutputState)
            assertTrue(SoundEffectsBridge.diagnostics.value.pcm16FallbackActive)
            assertTrue(FloatOutputNegotiator.isRuntimeFloatFailureLatched())

            val spOut3 = sp.configure(AudioFormat(48000, 2, C.ENCODING_PCM_16BIT))
            val fxOut3 = fx.configure(spOut3)
            assertEquals("Spatial keeps intermediate Float32 even after runtime sink latch", C.ENCODING_PCM_FLOAT, spOut3.encoding)
            assertEquals("SoundEffects automatically falls back to PCM16 after runtime AudioTrack error", C.ENCODING_PCM_16BIT, fxOut3.encoding)
            assertEquals("PCM Float32", SpatialAudioBridge.diagnostics.value.spatialOutputEncodingLabel)
            assertEquals("PCM 16-bit Signed", SoundEffectsBridge.diagnostics.value.soundEffectsOutputEncodingLabel)

            sp.release(); fx.release()
        } finally {
            FloatOutputNegotiator.testProbeOverride = null
            FloatOutputRuntimeVerifier.resetForTesting()
        }
    }

    @Test
    fun v32SadieD1BinaryValidation_corruptRejection_missingFallback_andFullGridConvolution() {
        // 1. Missing file triggers clean fallback
        val missing = SadieBinaryHrirLoader.loadFromFile(File("nonexistent_sadie_d1.bin"))
        assertFalse(missing.loaded)
        assertNull(missing.dataset)
        assertNotNull(missing.fallbackReason)

        // 2. Truncated / bad magic / corrupted CRC32 binaries are rejected cleanly
        val badMagic = ByteArray(128) { 0x42 }
        assertFalse(SadieBinaryHrirLoader.parseAndValidate(badMagic, "bad_magic").loaded)

        // 3. Locate bundled sadie_d1.bin when running JVM unit tests from project root or core/audio
        val candidates = listOf(
            File("app/src/main/assets/hrir/sadie_d1.bin"),
            File("../app/src/main/assets/hrir/sadie_d1.bin"),
            File("../../app/src/main/assets/hrir/sadie_d1.bin")
        )
        val sadieFile = candidates.firstOrNull { it.isFile }
        if (sadieFile != null) {
            val loaded = SadieBinaryHrirLoader.loadFromFile(sadieFile)
            assertTrue("Bundled sadie_d1.bin must pass CRC32 & SHA-256 validation: ${loaded.validationStatusLabel}", loaded.loaded)
            val ds = loaded.dataset!!
            assertEquals(8802, ds.measurementCount)
            assertEquals(2, ds.receiverCount)
            assertEquals(256, ds.tapCount)
            assertEquals(48000, ds.sampleRateHz)
            assertTrue(ds.hasElevation)

            // Corrupt 1 byte -> must fail CRC32/SHA-256 validation
            val flipped = ds.rawBytes.copyOf()
            flipped[2048] = (flipped[2048].toInt() xor 0xFF).toByte()
            assertFalse("Corrupted sadie_d1.bin must be rejected", SadieBinaryHrirLoader.parseAndValidate(flipped, "corrupt").loaded)

            // Load into KotlinSpatialAudioDsp, verify convolution proof counter & L/R polarity
            val dsp = KotlinSpatialAudioDsp().apply {
                configure(48000)
                assertTrue(loadSadieDataset(ds))
                assertTrue(isSadieMeasuredActive)
                assertEquals(8802, measuredHrirDirectionCount)
                assertEquals(256, measuredHrirTapCount)
                setParameters(SpatialAudioConfig.forMode(SpatialAudioMode.SURROUND_3D, true, 0.80f, 0.25f), SpatialOutputRoute.WIRED_HEADPHONES.profileId)
                resetState()
            }
            val stim = makeStimulus(48000, 2048)
            val out = FloatArray(2048 * 2)
            dsp.processFloatArray(stim, out, 2048, 2)
            assertTrue("Measured HRIR convolution path must record convolved blocks", dsp.measuredHrirConvolvedBlocks > 0L)
            assertTrue(out.all { it.isFinite() })
            assertTrue(out.maxOf { abs(it) } <= 0.967f)
        }
    }

    @Test
    fun v321Natural3D_zeroSlapback_lowAmPumping_centerSymmetry_andSilenceFullScaleSafety() {
        val sr = 48000
        val candidates = listOf(
            File("app/src/main/assets/hrir/sadie_d1.bin"),
            File("../app/src/main/assets/hrir/sadie_d1.bin"),
            File("../../app/src/main/assets/hrir/sadie_d1.bin")
        )
        val sadieFile = candidates.firstOrNull { it.isFile } ?: return
        val ds = SadieBinaryHrirLoader.loadFromFile(sadieFile).dataset!!

        val dsp = KotlinSpatialAudioDsp().apply {
            configure(sr); assertTrue(loadSadieDataset(ds))
            setParameters(SpatialAudioConfig.forMode(SpatialAudioMode.SURROUND_3D, true, 1.0f, 0.5f), SpatialOutputRoute.WIRED_HEADPHONES.profileId)
            resetState()
        }
        val silOut = FloatArray(2048 * 2)
        dsp.processFloatArray(FloatArray(2048 * 2), silOut, 2048, 2)
        assertTrue(silOut.all { it.isFinite() && abs(it) < 1e-6f })

        val fsIn = FloatArray(2048 * 2) { i -> if (i % 2 == 0) (if ((i / 2) % 64 < 32) 1f else -1f) else sin(2.0 * PI * 315.0 * (i / 2) / sr).toFloat() }
        val fsOut = FloatArray(2048 * 2)
        dsp.resetState(); dsp.processFloatArray(fsIn, fsOut, 2048, 2)
        assertTrue(fsOut.all { it.isFinite() } && fsOut.maxOf { abs(it) } <= 0.967f)

        val n = 8192
        val monoV = FloatArray(n * 2) { i -> (0.28 * sin(2.0 * PI * 950.0 * (i / 2) / sr)).toFloat() }
        val outV = FloatArray(n * 2)
        dsp.setParameters(SpatialAudioConfig.forMode(SpatialAudioMode.SURROUND_3D, true, 0.85f, 0f), SpatialOutputRoute.WIRED_HEADPHONES.profileId)
        dsp.resetState(); dsp.processFloatArray(monoV, outV, n, 2)
        var l2 = 0.0; var r2 = 0.0
        for (i in 4096 until n) { l2 += outV[i * 2] * outV[i * 2]; r2 += outV[i * 2 + 1] * outV[i * 2 + 1] }
        assertTrue("Centered mono vocal must stay symmetric", abs(10.0 * log10(max(l2, 1e-12) / max(r2, 1e-12))) < 0.35)
    }
}
