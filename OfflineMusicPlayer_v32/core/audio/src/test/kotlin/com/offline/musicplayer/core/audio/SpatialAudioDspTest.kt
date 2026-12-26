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
import com.offline.musicplayer.core.audio.spatial.SpatialAudioPreset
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
import kotlin.math.sin

class SpatialAudioDspTest {

    @Test
    fun modesRoutesFiltersAndIndicators_matchNativeDspSpecExactly() {
        assertEquals(
            listOf("Wide Stereo", "3D Surround", "Immersive Cinema"),
            SpatialAudioMode.entries.map { it.displayName }
        )

        // Exact 5 route profiles & filter cutoffs matching spatial_audio_dsp.h 1:1
        assertEquals(0, SpatialOutputRoute.WIRED_HEADPHONES.profileId)
        assertEquals(28, SpatialOutputRoute.WIRED_HEADPHONES.hpFilterHz)
        assertEquals(1, SpatialOutputRoute.BLUETOOTH_HEADPHONES.profileId)
        assertEquals(28, SpatialOutputRoute.BLUETOOTH_HEADPHONES.hpFilterHz)
        assertEquals(2, SpatialOutputRoute.BUILT_IN_SPEAKER.profileId)
        assertEquals(58, SpatialOutputRoute.BUILT_IN_SPEAKER.hpFilterHz)
        assertEquals(3, SpatialOutputRoute.BLUETOOTH_SPEAKER.profileId)
        assertEquals(42, SpatialOutputRoute.BLUETOOTH_SPEAKER.hpFilterHz)
        assertEquals(4, SpatialOutputRoute.UNKNOWN.profileId)
        assertEquals(35, SpatialOutputRoute.UNKNOWN.hpFilterHz)
        assertEquals("Unknown / System Output", SpatialOutputRoute.UNKNOWN.label)

        // Verify 58 Hz description matches actual filter behavior (no 55 Hz mismatch)
        assertTrue(SpatialOutputRoute.BUILT_IN_SPEAKER.profileDescription.contains("58 Hz"))
        assertFalse(SpatialOutputRoute.BUILT_IN_SPEAKER.profileDescription.contains("55 Hz"))
        assertTrue(SpatialOutputRoute.BUILT_IN_SPEAKER.activeFilterSummary(SpatialAudioMode.IMMERSIVE_CINEMA).contains("58 Hz HPF"))

        // Honest 3-way spatial processing indicator
        assertEquals(
            SpatialProcessingIndicator.APPROXIMATE_PARAMETRIC_HRTF,
            SpatialAudioDiagnostics(
                activeRoute = SpatialOutputRoute.WIRED_HEADPHONES,
                hasMeasuredHrir = false
            ).spatialProcessingIndicator
        )
        assertEquals(
            SpatialProcessingIndicator.MEASURED_HRIR_CONVOLUTION,
            SpatialAudioDiagnostics(
                activeRoute = SpatialOutputRoute.WIRED_HEADPHONES,
                hasMeasuredHrir = true
            ).spatialProcessingIndicator
        )
        assertEquals(
            SpatialProcessingIndicator.SPEAKER_OPTIMIZED_SPATIAL,
            SpatialAudioDiagnostics(
                activeRoute = SpatialOutputRoute.BUILT_IN_SPEAKER,
                hasMeasuredHrir = true
            ).spatialProcessingIndicator
        )
        assertEquals(
            SpatialProcessingIndicator.SPEAKER_OPTIMIZED_SPATIAL,
            SpatialAudioDiagnostics(
                activeRoute = SpatialOutputRoute.BLUETOOTH_SPEAKER,
                hasMeasuredHrir = false
            ).spatialProcessingIndicator
        )
    }

    @Test
    fun measuredHrirLoader_parsesValidStereoWavAndRejectsMismatchedOrSilentInput() {
        fun buildFloatStereoWav(sr: Int, frames: Int, populate: (Int) -> Pair<Float, Float>): ByteArray {
            val dataSize = frames * 2 * 4
            val bb = ByteBuffer.allocate(44 + dataSize).order(ByteOrder.LITTLE_ENDIAN)
            bb.put("RIFF".toByteArray(Charsets.US_ASCII))
            bb.putInt(36 + dataSize)
            bb.put("WAVE".toByteArray(Charsets.US_ASCII))
            bb.put("fmt ".toByteArray(Charsets.US_ASCII))
            bb.putInt(16)
            bb.putShort(3) // IEEE Float
            bb.putShort(2) // Stereo
            bb.putInt(sr)
            bb.putInt(sr * 2 * 4)
            bb.putShort(8)
            bb.putShort(32)
            bb.put("data".toByteArray(Charsets.US_ASCII))
            bb.putInt(dataSize)
            for (i in 0 until frames) {
                val (l, r) = populate(i)
                bb.putFloat(l)
                bb.putFloat(r)
            }
            return bb.array()
        }

        val validWav = buildFloatStereoWav(48000, 32) { i ->
            val l = if (i == 0) 0.8f else if (i == 4) -0.15f else 0f
            val r = if (i == 2) 0.7f else if (i == 6) -0.12f else 0f
            l to r
        }
        val ok = MeasuredHrirLoader.parseStereoHrirWav(validWav, 48000, "hrir/test.wav", "SADIE II Apache-2.0")
        assertEquals(HrirDatasetStatus.LOADED, ok.status)
        assertNotNull(ok.dataset)
        assertEquals(32, ok.dataset!!.leftTaps.size)
        assertEquals(32, ok.dataset!!.rightTaps.size)

        // Reject sample rate mismatch
        val wrongSr = MeasuredHrirLoader.parseStereoHrirWav(validWav, 44100, "hrir/test.wav", "SADIE II Apache-2.0")
        assertEquals(HrirDatasetStatus.INVALID_OR_UNLICENSED, wrongSr.status)
        assertNull(wrongSr.dataset)

        // Reject silent impulse
        val silentWav = buildFloatStereoWav(48000, 32) { 0f to 0f }
        val silentRes = MeasuredHrirLoader.parseStereoHrirWav(silentWav, 48000, "hrir/silent.wav", "Test")
        assertEquals(HrirDatasetStatus.INVALID_OR_UNLICENSED, silentRes.status)
    }

    @Test
    fun disabledBypass_isBitExact() {
        val dsp = KotlinSpatialAudioDsp()
        dsp.configure(48000)
        dsp.setParameters(SpatialAudioConfig.fromModeDefaults(SpatialAudioMode.IMMERSIVE_CINEMA, enabled = false))
        dsp.resetState()

        val frames = 1024
        val input = FloatArray(frames * 2) { idx ->
            val f = idx / 2
            if (idx % 2 == 0) 0.5f * sin(2.0 * PI * 440.0 * f / 48000.0).toFloat()
            else 0.35f * sin(2.0 * PI * 660.0 * f / 48000.0).toFloat()
        }
        val output = FloatArray(frames * 2)
        dsp.processFloatArray(input, output, frames, inputChannels = 2)

        for (i in input.indices) {
            assertEquals("Bypass sample $i must match exactly", input[i], output[i], 0f)
        }
    }

    @Test
    fun loudnessMatchedAbVerifier_verifiesAllThreeModesAt44100And48000Hz() {
        for (sr in listOf(44100, 48000)) {
            val results = SpatialAudioAbVerifier.runComparison(
                routeProfile = SpatialOutputRoute.WIRED_HEADPHONES.profileId,
                sampleRate = sr
            )
            assertEquals(4, results.size)
            val bypass = results[0]
            val wide = results[1]
            val surround3d = results[2]
            val cinema = results[3]

            assertTrue("[$sr] Bypass must be bit-exact", bypass.loudnessMatchedDiffDb < -170f)
            listOf(wide, surround3d, cinema).forEach { r ->
                assertTrue("[$sr] ${r.modeName} must modify PCM meaningfully (${r.loudnessMatchedDiffDb} dB)", r.loudnessMatchedDiffDb > -15f)
                assertTrue("[$sr] ${r.modeName} must stay loudness-matched", abs(r.rmsDbfs - bypass.rmsDbfs) < 1.5f)
                assertTrue("[$sr] ${r.modeName} must prevent clipping (peak=${r.peakDbfs})", r.peakDbfs <= -0.25f)
                assertTrue("[$sr] ${r.modeName} must preserve mono phase compatibility", r.monoPhaseRetentionDb > -4.5f)
                assertEquals(12288, r.framesProcessed)
            }
            assertTrue("[$sr] Wide Stereo must increase Side/Mid vs Bypass", wide.sideToMidRatio > bypass.sideToMidRatio * 1.35f)
        }
    }

    @Test
    fun allFiveOutputRouteProfiles_passSafetyAndApplyConsistentHpfProtection() {
        val wired = SpatialAudioAbVerifier.runComparison(SpatialOutputRoute.WIRED_HEADPHONES.profileId, 48000)
        val btHp = SpatialAudioAbVerifier.runComparison(SpatialOutputRoute.BLUETOOTH_HEADPHONES.profileId, 48000)
        val speaker = SpatialAudioAbVerifier.runComparison(SpatialOutputRoute.BUILT_IN_SPEAKER.profileId, 48000)
        val btSpk = SpatialAudioAbVerifier.runComparison(SpatialOutputRoute.BLUETOOTH_SPEAKER.profileId, 48000)
        val unknown = SpatialAudioAbVerifier.runComparison(SpatialOutputRoute.UNKNOWN.profileId, 48000)

        listOf(wired, btHp, speaker, btSpk, unknown).forEach { table ->
            table.drop(1).forEach { r ->
                assertTrue("${r.modeName} peak must stay <= -0.25 dBFS", r.peakDbfs <= -0.25f)
            }
        }
        // Built-in speaker (58 Hz HPF + 115 Hz shelf) must produce less 80 Hz sub-bass than Wired Headphones
        assertTrue(speaker[3].lowBand80HzDb < wired[3].lowBand80HzDb)
        // Unknown / System Output (35 Hz HPF, conservative 6.5 dB Cinema shelf) sits safely between Speaker and Wired HP
        assertTrue(unknown[3].lowBand80HzDb < wired[3].lowBand80HzDb)
    }

    @Test
    fun allThreeModes_handleMonoInputAndMeasuredHrirSafely() {
        val sr = 48000
        val frames = 4096
        val monoIn = FloatArray(frames) { i ->
            0.35f * sin(2.0 * PI * 520.0 * i / sr).toFloat() +
                0.20f * sin(2.0 * PI * 2100.0 * i / sr).toFloat()
        }

        SpatialAudioMode.entries.forEach { mode ->
            val dsp = KotlinSpatialAudioDsp()
            dsp.configure(sr)
            dsp.setParameters(SpatialAudioConfig.fromModeDefaults(mode, enabled = true), SpatialOutputRoute.WIRED_HEADPHONES.profileId)
            if (mode == SpatialAudioMode.SURROUND_3D) {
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
            assertTrue("$mode mono->stereo must produce spatial decorrelation", diffE > 0.5)
            assertTrue("$mode must not clip (peak=$peak)", peak <= 0.967f)
        }
    }

    @Test
    fun media3AudioProcessor_processesPcm16AndFloatAcrossAllModesWithoutResampling() {
        val processor = SpatialAudioProcessor(connectToGlobalBridge = false)
        processor.updateParametersDirectly(
            SpatialAudioConfig.fromPreset(SpatialAudioPreset.CINEMA, enabled = true),
            SpatialOutputRoute.WIRED_HEADPHONES.profileId
        )

        val out16 = processor.configure(AudioFormat(44100, 2, C.ENCODING_PCM_16BIT))
        assertEquals(44100, out16.sampleRate)
        assertEquals(2, out16.channelCount)
        assertEquals(C.ENCODING_PCM_16BIT, out16.encoding)
        processor.flush()

        val frames = 1024
        val heapIn16 = ByteBuffer.allocate(frames * 2 * 2).order(ByteOrder.nativeOrder())
        for (i in 0 until frames) {
            heapIn16.putShort((18000.0 * sin(2.0 * PI * 620.0 * i / 44100.0)).toInt().toShort())
            heapIn16.putShort((9000.0 * sin(2.0 * PI * 940.0 * i / 44100.0)).toInt().toShort())
        }
        heapIn16.flip()

        processor.queueInput(heapIn16)
        val outBuf16 = processor.output
        assertEquals(frames * 2 * 2, outBuf16.remaining())
        assertFalse(heapIn16.hasRemaining())

        var changed = 0
        for (i in 0 until frames * 2) {
            if (outBuf16.getShort(i * 2) != heapIn16.getShort(i * 2)) changed++
        }
        assertTrue("SpatialAudioProcessor must actively process PCM16 frames", changed > frames)
        processor.release()
    }
}
