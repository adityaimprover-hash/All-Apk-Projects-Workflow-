package com.offline.musicplayer.core.audio

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import com.offline.musicplayer.core.audio.effects.KotlinSoundEffectsDsp
import com.offline.musicplayer.core.audio.effects.SoundEffectsConfig
import com.offline.musicplayer.core.audio.spatial.HrirDatasetStatus
import com.offline.musicplayer.core.audio.spatial.HrirProvenance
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
import kotlin.math.sqrt

class SpatialAudioDspTest {

    @Test
    fun modesRoutesFiltersAndIndicators_matchNativeV31SpecExactly() {
        assertEquals(
            listOf("Wide Stereo", "3D Surround", "Immersive Cinema", "Deep Space"),
            SpatialAudioMode.entries.map { it.displayName }
        )
        assertEquals(3, SpatialAudioMode.DEEP_SPACE.modeId)
        assertEquals(SpatialAudioMode.DEEP_SPACE, SpatialAudioPreset.DEEP_SPACE.mode)

        assertEquals(0, SpatialOutputRoute.WIRED_HEADPHONES.profileId)
        assertEquals(28, SpatialOutputRoute.WIRED_HEADPHONES.hpFilterHz)
        assertEquals(2, SpatialOutputRoute.BUILT_IN_SPEAKER.profileId)
        assertEquals(58, SpatialOutputRoute.BUILT_IN_SPEAKER.hpFilterHz)
        assertEquals(3, SpatialOutputRoute.BLUETOOTH_SPEAKER.profileId)
        assertEquals(42, SpatialOutputRoute.BLUETOOTH_SPEAKER.hpFilterHz)
        assertEquals(4, SpatialOutputRoute.UNKNOWN.profileId)
        assertEquals(35, SpatialOutputRoute.UNKNOWN.hpFilterHz)

        assertTrue(SpatialOutputRoute.BUILT_IN_SPEAKER.activeFilterSummary(SpatialAudioMode.DEEP_SPACE).contains("58 Hz HPF"))
        assertTrue(SpatialOutputRoute.WIRED_HEADPHONES.activeFilterSummary(SpatialAudioMode.DEEP_SPACE).contains("68 Hz Shelf"))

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
    fun measuredHrirLoader_supportsUpTo256TapsAndRejectsInvalidInput() {
        fun buildFloatStereoWav(sr: Int, frames: Int, populate: (Int) -> Pair<Float, Float>): ByteArray {
            val dataSize = frames * 2 * 4
            val bb = ByteBuffer.allocate(44 + dataSize).order(ByteOrder.LITTLE_ENDIAN)
            bb.put("RIFF".toByteArray(Charsets.US_ASCII))
            bb.putInt(36 + dataSize)
            bb.put("WAVE".toByteArray(Charsets.US_ASCII))
            bb.put("fmt ".toByteArray(Charsets.US_ASCII))
            bb.putInt(16); bb.putShort(3); bb.putShort(2)
            bb.putInt(sr); bb.putInt(sr * 8); bb.putShort(8); bb.putShort(32)
            bb.put("data".toByteArray(Charsets.US_ASCII))
            bb.putInt(dataSize)
            for (i in 0 until frames) {
                val (l, r) = populate(i)
                bb.putFloat(l); bb.putFloat(r)
            }
            return bb.array()
        }

        val validWav256 = buildFloatStereoWav(48000, 256) { i ->
            val l = if (i == 0) 0.8f else if (i == 192) -0.05f else 0f
            val r = if (i == 4) 0.7f else if (i == 220) -0.04f else 0f
            l to r
        }
        val ok = MeasuredHrirLoader.parseStereoHrirWav(validWav256, 48000, "hrir/test256.wav", "SADIE II Apache-2.0")
        assertEquals(HrirDatasetStatus.LOADED, ok.status)
        assertNotNull(ok.dataset)
        assertEquals(256, ok.dataset!!.leftTaps.size)

        val wrongSr = MeasuredHrirLoader.parseStereoHrirWav(validWav256, 44100, "hrir/test256.wav", "SADIE II Apache-2.0")
        assertEquals(HrirDatasetStatus.INVALID_OR_UNLICENSED, wrongSr.status)
        assertNull(wrongSr.dataset)
    }

    @Test
    fun disabledBypass_isBitExact() {
        val dsp = KotlinSpatialAudioDsp()
        dsp.configure(48000)
        dsp.setParameters(SpatialAudioConfig.fromModeDefaults(SpatialAudioMode.DEEP_SPACE, enabled = false))
        dsp.resetState()

        val frames = 1024
        val input = FloatArray(frames * 2) { idx ->
            val f = idx / 2
            if (idx % 2 == 0) 0.5f * sin(2.0 * PI * 440.0 * f / 48000.0).toFloat()
            else 0.35f * sin(2.0 * PI * 660.0 * f / 48000.0).toFloat()
        }
        val output = FloatArray(frames * 2)
        dsp.processFloatArray(input, output, frames, 2)
        for (i in input.indices) assertEquals(input[i], output[i], 0f)
    }

    @Test
    fun loudnessMatchedAbVerifier_verifiesAllFourModesAt44100And48000Hz() {
        for (sr in listOf(44100, 48000)) {
            val results = SpatialAudioAbVerifier.runComparison(
                routeProfile = SpatialOutputRoute.WIRED_HEADPHONES.profileId,
                sampleRate = sr
            )
            assertEquals(5, results.size)
            val bypass = results[0]
            val wide = results[1]
            val surround3d = results[2]
            val cinema = results[3]
            val deepSpace = results[4]

            assertTrue("[$sr] Bypass must be bit-exact", bypass.loudnessMatchedDiffDb < -170f)
            listOf(wide, surround3d, cinema, deepSpace).forEach { r ->
                assertTrue("[$sr] ${r.modeName} must modify PCM cleanly (${r.loudnessMatchedDiffDb} dB)", r.loudnessMatchedDiffDb > -14f)
                assertTrue("[$sr] ${r.modeName} must stay loudness-matched", abs(r.rmsDbfs - bypass.rmsDbfs) < 1.5f)
                assertTrue("[$sr] ${r.modeName} must prevent clipping (peak=${r.peakDbfs})", r.peakDbfs <= -0.25f)
                assertTrue("[$sr] ${r.modeName} must preserve mono fold-down (${r.monoPhaseRetentionDb} dB)", r.monoPhaseRetentionDb > -4.5f)
            }
            assertTrue("[$sr] Wide Stereo must expand Side/Mid", wide.sideToMidRatio > bypass.sideToMidRatio * 1.40f)
            assertTrue("[$sr] 3D Surround must expand spatial separation", surround3d.sideToMidRatio > bypass.sideToMidRatio * 1.40f)
            assertTrue("[$sr] Deep Space must expand spatial field", deepSpace.sideToMidRatio > bypass.sideToMidRatio * 1.40f)
        }
    }

    @Test
    fun dualMonoInputAndAllFourModes_produceSpatialSeparationAndTruePeakSafety() {
        val sr = 48000
        val frames = 8192
        val dualMono = FloatArray(frames * 2) { idx ->
            val t = (idx / 2).toDouble() / sr
            (0.28 * sin(2.0 * PI * 220.0 * t) + 0.24 * sin(2.0 * PI * 950.0 * t) + 0.14 * sin(2.0 * PI * 3100.0 * t)).toFloat()
        }

        SpatialAudioMode.entries.forEach { mode ->
            val dsp = KotlinSpatialAudioDsp()
            dsp.configure(sr)
            dsp.setParameters(SpatialAudioConfig.fromModeDefaults(mode, enabled = true), SpatialOutputRoute.WIRED_HEADPHONES.profileId)
            dsp.resetState()

            val out = FloatArray(frames * 2)
            dsp.processFloatArray(dualMono, out, frames, 2)

            var mid2 = 0.0; var side2 = 0.0
            for (i in 2048 until frames) {
                val m = 0.5 * (out[i * 2] + out[i * 2 + 1])
                val s = 0.5 * (out[i * 2] - out[i * 2 + 1])
                mid2 += m * m; side2 += s * s
            }
            val sm = sqrt(side2 / mid2.coerceAtLeast(1e-12))
            val tp = KotlinSpatialAudioDsp.measureStereoTruePeak4x(out, frames, 2048)
            assertTrue("$mode must create real spatial width on 2ch dual-mono (S/M=$sm)", sm > 0.10)
            assertTrue("$mode must respect 4x true-peak ceiling (tp=$tp)", tp <= 0.972f)
        }
    }

    @Test
    fun chainedV31SpatialAndV30SoundEffects_remainTruePeakSafeAcrossTrackTransitions() {
        val sr = 48000
        val frames = 4096
        val input = FloatArray(frames * 2) { idx ->
            val t = (idx / 2).toDouble() / sr
            val s = 0.72f * sin(2.0 * PI * 80.0 * t).toFloat() + 0.30f * sin(2.0 * PI * 1200.0 * t).toFloat()
            if (idx % 2 == 0) s else s * 0.6f
        }
        val spatial = KotlinSpatialAudioDsp().apply {
            configure(sr)
            setParameters(SpatialAudioConfig.fromModeDefaults(SpatialAudioMode.DEEP_SPACE, enabled = true), SpatialOutputRoute.WIRED_HEADPHONES.profileId)
            resetState()
        }
        val sfx = KotlinSoundEffectsDsp().apply {
            configure(sr)
            setParameters(
                SoundEffectsConfig(masterEnabled = true, concertHallEnabled = true, tubeAmpEnabled = true, bassBoostEnabled = true),
                spatialAudioActive = true,
                spatialAudioMode = SpatialAudioMode.DEEP_SPACE.modeId
            )
            resetState()
        }

        val mid = FloatArray(frames * 2)
        val out = FloatArray(frames * 2)
        spatial.processFloatArray(input, mid, frames, 2)
        spatial.onTrackTransition()
        spatial.processFloatArray(input, mid, frames, 2)
        sfx.processFloatArray(mid, out, frames, 2)

        val tp = KotlinSpatialAudioDsp.measureStereoTruePeak4x(out, frames, 256)
        assertTrue("Chained V31 Deep Space + V30 Sound Effects must respect -0.25 dBTP (tp=$tp)", tp <= 0.972f)
    }

    @Test
    fun media3SpatialAudioProcessor_handlesTrackFlushWithoutResettingConfig() {
        val processor = SpatialAudioProcessor(connectToGlobalBridge = false)
        processor.updateParametersDirectly(
            SpatialAudioConfig.fromModeDefaults(SpatialAudioMode.SURROUND_3D, enabled = true),
            SpatialOutputRoute.WIRED_HEADPHONES.profileId
        )

        val fmt = processor.configure(AudioFormat(48000, 2, C.ENCODING_PCM_16BIT))
        assertEquals(48000, fmt.sampleRate)
        assertEquals(2, fmt.channelCount)
        processor.flush()

        val frames = 1024
        val in16 = ByteBuffer.allocate(frames * 4).order(ByteOrder.nativeOrder())
        for (i in 0 until frames) {
            in16.putShort((18000.0 * sin(2.0 * PI * 620.0 * i / 48000.0)).toInt().toShort())
            in16.putShort((9000.0 * sin(2.0 * PI * 940.0 * i / 48000.0)).toInt().toShort())
        }
        in16.flip()
        processor.queueInput(in16)
        assertEquals(frames * 4, processor.output.remaining())
        assertFalse(in16.hasRemaining())
        processor.release()
    }

    @Test
    fun omphMultiPositionPackParser_validatesHeaderProvenanceSampleRateAndRejectsInvalidPacks() {
        fun buildOmph(sr: Int, posCnt: Int, taps: Int, prov: Int, attr: String): ByteArray {
            val total = 128 + posCnt * (8 + taps * 2 * 4)
            val bb = ByteBuffer.allocate(total).order(ByteOrder.LITTLE_ENDIAN)
            bb.put("OMPH".toByteArray(Charsets.US_ASCII))
            bb.putShort(1)
            bb.putShort(prov.toShort())
            bb.putInt(sr)
            bb.putShort(posCnt.toShort())
            bb.putShort(taps.toShort())
            val nameB = "Test Dataset".toByteArray(Charsets.UTF_8).copyOf(48)
            val attrB = attr.toByteArray(Charsets.UTF_8).copyOf(64)
            bb.put(nameB); bb.put(attrB)
            for (p in 0 until posCnt) {
                bb.putFloat(30f * p); bb.putFloat(0f)
                for (k in 0 until taps) bb.putFloat(if (k == 4) 0.8f else 0f)
                for (k in 0 until taps) bb.putFloat(if (k == 12) 0.5f else 0f)
            }
            return bb.array()
        }

        val validMeasured = buildOmph(48000, 7, 256, HrirProvenance.MEASURED_HRTF.code, "SADIE II Apache-2.0 DOI:10.3390/app8112029")
        val ok = MeasuredHrirLoader.parseOmphPack(validMeasured, 48000, "test_48k.omph")
        assertEquals(HrirDatasetStatus.LOADED, ok.status)
        assertNotNull(ok.dataset)
        assertEquals(7, ok.dataset!!.positionCount)
        assertEquals(256, ok.dataset!!.tapCount)
        assertEquals(HrirProvenance.MEASURED_HRTF, ok.dataset!!.provenance)
        assertTrue(ok.dataset!!.isMultiPositionPack)

        // Synthetic provenance must remain explicitly tagged SYNTHETIC_TEST_ONLY
        val synPack = buildOmph(48000, 7, 256, HrirProvenance.SYNTHETIC_TEST_ONLY.code, "Synthetic test")
        val synRes = MeasuredHrirLoader.parseOmphPack(synPack, 48000, "syn.omph")
        assertEquals(HrirDatasetStatus.LOADED, synRes.status)
        assertEquals(HrirProvenance.SYNTHETIC_TEST_ONLY, synRes.dataset!!.provenance)

        // Missing attribution on measured pack must be rejected
        val noAttr = buildOmph(48000, 7, 256, HrirProvenance.MEASURED_HRTF.code, "")
        assertEquals(HrirDatasetStatus.INVALID_OR_UNLICENSED, MeasuredHrirLoader.parseOmphPack(noAttr, 48000, "noattr.omph").status)

        // Mismatched sample rate must be rejected
        assertEquals(HrirDatasetStatus.INVALID_OR_UNLICENSED, MeasuredHrirLoader.parseOmphPack(validMeasured, 44100, "wrongsr.omph").status)
    }
}
