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
        val p = s1 * s1 + s2 * s2 - coeff * s1 * s2
        val mag = sqrt(max(p, 1e-18)) / (count * 0.5)
        return 20.0 * log10(max(mag, 1e-9))
    }

    @Test
    fun fiveModesEnglishIntroductionsMigrationRoutesAndIndicators_matchV31SpecExactly() {
        assertEquals(
            listOf("Natural", "Wide Stereo", "Immersive", "Cinema", "Deep Space"),
            SpatialAudioMode.entries.map { it.displayName }
        )
        assertEquals(
            "Preserves the original stereo image while adding subtle spatial enhancement.",
            SpatialAudioMode.NATURAL.introduction
        )
        assertEquals(
            "Expands stereo width and improves instrument separation.",
            SpatialAudioMode.WIDE_STEREO.introduction
        )
        assertEquals(
            "Creates a deeper, more enveloping spatial listening experience.",
            SpatialAudioMode.IMMERSIVE.introduction
        )
        assertEquals(
            "Enhances front-stage depth, dialogue presence and cinematic ambience.",
            SpatialAudioMode.CINEMA.introduction
        )
        assertEquals(
            "Creates expansive atmospheric depth with immersive spatial ambience.",
            SpatialAudioMode.DEEP_SPACE.introduction
        )

        // Legacy stored mode migration
        assertEquals(SpatialAudioMode.IMMERSIVE, SpatialAudioMode.fromStoredName("SURROUND_3D"))
        assertEquals(SpatialAudioMode.CINEMA, SpatialAudioMode.fromStoredName("IMMERSIVE_CINEMA"))

        // Route profile IDs & filter cutoffs matching spatial_audio_dsp.h 1:1
        assertEquals(0, SpatialOutputRoute.WIRED_HEADPHONES.profileId)
        assertEquals(28, SpatialOutputRoute.WIRED_HEADPHONES.hpFilterHz)
        assertEquals(1, SpatialOutputRoute.BLUETOOTH_HEADPHONES.profileId)
        assertEquals(2, SpatialOutputRoute.BUILT_IN_SPEAKER.profileId)
        assertEquals(58, SpatialOutputRoute.BUILT_IN_SPEAKER.hpFilterHz)
        assertEquals(3, SpatialOutputRoute.BLUETOOTH_SPEAKER.profileId)
        assertEquals(42, SpatialOutputRoute.BLUETOOTH_SPEAKER.hpFilterHz)
        assertEquals(4, SpatialOutputRoute.UNKNOWN.profileId)
        assertEquals(35, SpatialOutputRoute.UNKNOWN.hpFilterHz)
        assertEquals("Unknown / System Output", SpatialOutputRoute.UNKNOWN.label)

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

        for (i in input.indices) {
            assertEquals("Bypass sample $i must match exactly", input[i], output[i], 0f)
        }
    }

    @Test
    fun allFiveModes_produceGenuinelyDistinctPcmOutputsAt44100And48000Hz() {
        for (sr in listOf(44100, 48000)) {
            val results = SpatialAudioAbVerifier.runComparison(
                routeProfile = SpatialOutputRoute.WIRED_HEADPHONES.profileId,
                sampleRate = sr,
                spatialIntensity = 0.75f,
                bassEnhancement = 0.30f
            )
            assertEquals(6, results.size) // Bypass + 5 Modes
            val bypass = results[0]
            val natural = results[1]
            val wide = results[2]
            val immersive = results[3]
            val cinema = results[4]
            val deepSpace = results[5]

            assertTrue("[$sr] Bypass must be bit-exact", bypass.loudnessMatchedDiffDb < -170f)
            listOf(natural, wide, immersive, cinema, deepSpace).forEach { r ->
                assertTrue("[$sr] ${r.modeName} must meaningfully transform PCM (${r.loudnessMatchedDiffDb} dB)", r.loudnessMatchedDiffDb > -24f)
                assertTrue("[$sr] ${r.modeName} must prevent clipping (peak=${r.peakDbfs})", r.peakDbfs <= -0.25f)
                assertTrue("[$sr] ${r.modeName} must preserve mono phase compatibility (${r.monoPhaseRetentionDb} dB)", r.monoPhaseRetentionDb > -5.5f)
                assertEquals(12288, r.framesProcessed)
            }
            // Wide Stereo expands Side/Mid noticeably more than Natural and Bypass
            assertTrue("[$sr] Wide Stereo S/M (${wide.sideToMidRatio}) must exceed Natural (${natural.sideToMidRatio})", wide.sideToMidRatio > natural.sideToMidRatio * 1.25f)
            assertTrue("[$sr] Wide Stereo S/M must exceed Bypass * 1.65", wide.sideToMidRatio > bypass.sideToMidRatio * 1.65f)
        }
    }

    @Test
    fun spatialIntensityAndBassEnhancement_independentlyModifyActualPcmOutput() {
        val sr = 48000
        val frames = 16384
        val dry = makeStimulus(sr, frames)

        fun runConfig(mode: SpatialAudioMode, intensity: Float, bass: Float): FloatArray {
            val out = FloatArray(frames * 2)
            KotlinSpatialAudioDsp().apply {
                configure(sr)
                setParameters(SpatialAudioConfig.forMode(mode, enabled = true, spatialIntensity = intensity, bassEnhancement = bass), SpatialOutputRoute.WIRED_HEADPHONES.profileId)
                resetState()
                processFloatArray(dry, out, frames, 2)
            }
            return out
        }

        fun sideToMid(buf: FloatArray): Double {
            var m2 = 0.0; var s2 = 0.0
            for (i in 4096 until frames) {
                val m = 0.5 * (buf[i * 2] + buf[i * 2 + 1])
                val s = 0.5 * (buf[i * 2] - buf[i * 2 + 1])
                m2 += m * m; s2 += s * s
            }
            return sqrt(s2 / max(m2, 1e-18))
        }

        // 1. Spatial Intensity control: 0% < 50% < 100%
        val sm0 = sideToMid(runConfig(SpatialAudioMode.WIDE_STEREO, 0f, 0f))
        val sm50 = sideToMid(runConfig(SpatialAudioMode.WIDE_STEREO, 0.5f, 0f))
        val sm100 = sideToMid(runConfig(SpatialAudioMode.WIDE_STEREO, 1f, 0f))
        assertTrue("Spatial Intensity must scale Side/Mid monotonically ($sm0 < $sm50 < $sm100)", sm0 < sm50 && sm50 < sm100)
        assertTrue("100% Spatial Intensity must expand Side/Mid strongly", sm100 > sm0 * 1.75)

        // 2. Bass Enhancement control operates independently even when Spatial Intensity = 0%
        val n = frames - 4096
        val b0 = runConfig(SpatialAudioMode.CINEMA, 0f, 0f)
        val b50 = runConfig(SpatialAudioMode.CINEMA, 0f, 0.5f)
        val b100 = runConfig(SpatialAudioMode.CINEMA, 0f, 1f)
        val rel0 = goertzelDb(b0, 4096, n, sr.toFloat(), 80f) - goertzelDb(b0, 4096, n, sr.toFloat(), 1000f)
        val rel50 = goertzelDb(b50, 4096, n, sr.toFloat(), 80f) - goertzelDb(b50, 4096, n, sr.toFloat(), 1000f)
        val rel100 = goertzelDb(b100, 4096, n, sr.toFloat(), 80f) - goertzelDb(b100, 4096, n, sr.toFloat(), 1000f)
        assertTrue("Bass Enhancement must lift 80 Hz monotonically ($rel0 < $rel50 < $rel100)", rel0 < rel50 && rel50 < rel100)
        assertTrue("100% Bass Enhancement must deliver > 4.5 dB relative bass lift", rel100 > rel0 + 4.5)
    }

    @Test
    fun allFiveModes_handleMonoInputMeasuredHrirAndRouteProfilesSafely() {
        val sr = 48000
        val frames = 4096
        val monoIn = FloatArray(frames) { i ->
            0.35f * sin(2.0 * PI * 520.0 * i / sr).toFloat() + 0.20f * sin(2.0 * PI * 2100.0 * i / sr).toFloat()
        }

        SpatialAudioMode.entries.forEach { mode ->
            val dsp = KotlinSpatialAudioDsp()
            dsp.configure(sr)
            dsp.setParameters(SpatialAudioConfig.forMode(mode, enabled = true, spatialIntensity = 0.80f, bassEnhancement = 0.35f), SpatialOutputRoute.WIRED_HEADPHONES.profileId)
            if (mode == SpatialAudioMode.IMMERSIVE) {
                val irL = FloatArray(32).apply { this[0] = 0.85f; this[5] = -0.18f }
                val irR = FloatArray(32).apply { this[3] = 0.72f; this[9] = -0.15f }
                assertTrue(dsp.loadMeasuredHrir(irL, irR))
                assertTrue(dsp.hasMeasuredHrir)
            }
            dsp.resetState()

            val out = FloatArray(frames * 2)
            dsp.processFloatArray(monoIn, out, frames, inputChannels = 1)
            var diffE = 0.0
            var peak = 0f
            for (i in 1024 until frames) {
                val d = (out[i * 2] - out[i * 2 + 1]).toDouble()
                diffE += d * d
                peak = maxOf(peak, abs(out[i * 2]), abs(out[i * 2 + 1]))
            }
            assertTrue("$mode mono->stereo must produce spatial decorrelation", diffE > 0.05)
            assertTrue("$mode must not clip (peak=$peak)", peak <= 0.967f)
        }

        // Route safety across all 5 output route profiles
        SpatialOutputRoute.entries.forEach { route ->
            val table = SpatialAudioAbVerifier.runComparison(route.profileId, 48000, 0.80f, 0.70f)
            table.drop(1).forEach { r ->
                assertTrue("${route.label}/${r.modeName} peak must stay <= -0.25 dBFS", r.peakDbfs <= -0.25f)
            }
        }
    }

    @Test
    fun measuredHrirLoader_parsesValidStereoWavAndRejectsMismatch() {
        fun buildFloatStereoWav(sr: Int, frames: Int, populate: (Int) -> Pair<Float, Float>): ByteArray {
            val dataSize = frames * 2 * 4
            val bb = ByteBuffer.allocate(44 + dataSize).order(ByteOrder.LITTLE_ENDIAN)
            bb.put("RIFF".toByteArray(Charsets.US_ASCII))
            bb.putInt(36 + dataSize)
            bb.put("WAVE".toByteArray(Charsets.US_ASCII))
            bb.put("fmt ".toByteArray(Charsets.US_ASCII))
            bb.putInt(16); bb.putShort(3); bb.putShort(2)
            bb.putInt(sr); bb.putInt(sr * 8); bb.putShort(8); bb.putShort(32)
            bb.put("data".toByteArray(Charsets.US_ASCII)); bb.putInt(dataSize)
            for (i in 0 until frames) {
                val (l, r) = populate(i)
                bb.putFloat(l); bb.putFloat(r)
            }
            return bb.array()
        }

        val wav = buildFloatStereoWav(48000, 32) { i ->
            (if (i == 0) 0.8f else 0f) to (if (i == 2) 0.7f else 0f)
        }
        val ok = MeasuredHrirLoader.parseStereoHrirWav(wav, 48000, "hrir/test.wav", "SADIE II Apache-2.0")
        assertEquals(HrirDatasetStatus.LOADED, ok.status)
        assertNotNull(ok.dataset)

        val mismatch = MeasuredHrirLoader.parseStereoHrirWav(wav, 44100, "hrir/test.wav", "SADIE II Apache-2.0")
        assertEquals(HrirDatasetStatus.INVALID_OR_UNLICENSED, mismatch.status)
        assertNull(mismatch.dataset)
    }

    @Test
    fun media3AudioProcessor_processesPcm16WithoutResamplingAcrossAllModes() {
        val processor = SpatialAudioProcessor(connectToGlobalBridge = false)
        processor.updateParametersDirectly(
            SpatialAudioConfig.forMode(SpatialAudioMode.DEEP_SPACE, enabled = true, spatialIntensity = 0.85f, bassEnhancement = 0.50f),
            SpatialOutputRoute.WIRED_HEADPHONES.profileId
        )

        val out16 = processor.configure(AudioFormat(44100, 2, C.ENCODING_PCM_16BIT))
        assertEquals(44100, out16.sampleRate)
        assertEquals(2, out16.channelCount)
        assertEquals(C.ENCODING_PCM_16BIT, out16.encoding)
        processor.flush()

        val frames = 1024
        val in16 = ByteBuffer.allocate(frames * 4).order(ByteOrder.nativeOrder())
        for (i in 0 until frames) {
            in16.putShort((18000.0 * sin(2.0 * PI * 620.0 * i / 44100.0)).toInt().toShort())
            in16.putShort((9000.0 * sin(2.0 * PI * 940.0 * i / 44100.0)).toInt().toShort())
        }
        in16.flip()
        processor.queueInput(in16)
        val outBuf = processor.output
        assertEquals(frames * 4, outBuf.remaining())
        assertFalse(in16.hasRemaining())

        var changed = 0
        for (i in 0 until frames * 2) {
            if (outBuf.getShort(i * 2) != in16.getShort(i * 2)) changed++
        }
        assertTrue("SpatialAudioProcessor must actively transform PCM16 frames", changed > frames)
        processor.release()
    }
}
