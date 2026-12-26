package com.offline.musicplayer.core.audio

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import com.offline.musicplayer.core.audio.spatial.KotlinSpatialAudioDsp
import com.offline.musicplayer.core.audio.spatial.SpatialAudioAbVerifier
import com.offline.musicplayer.core.audio.spatial.SpatialAudioConfig
import com.offline.musicplayer.core.audio.spatial.SpatialAudioPreset
import com.offline.musicplayer.core.audio.spatial.SpatialAudioProcessor
import com.offline.musicplayer.core.audio.spatial.SpatialOutputRoute
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.math.sqrt

class SpatialAudioDspTest {

    private fun rms(samples: FloatArray, channelOffset: Int, stride: Int = 2, startFrame: Int = 0): Float {
        var sum = 0.0
        var count = 0
        val totalFrames = samples.size / stride
        for (f in startFrame until totalFrames) {
            val v = samples[f * stride + channelOffset].toDouble()
            sum += v * v
            count++
        }
        return if (count > 0) sqrt(sum / count).toFloat() else 0f
    }

    @Test
    fun configClampingPresetsAndRoutes_areValid() {
        val raw = SpatialAudioConfig(
            enabled = true,
            spatialIntensity = 5f,
            stereoWidth = -2f,
            surroundDepth = 1.4f,
            bassEnhancement = -0.3f,
            crossfeed = 2.0f,
            azimuthDegrees = 180f
        ).clamped()

        assertEquals(1f, raw.spatialIntensity, 1e-6f)
        assertEquals(0f, raw.stereoWidth, 1e-6f)
        assertEquals(1f, raw.surroundDepth, 1e-6f)
        assertEquals(0f, raw.bassEnhancement, 1e-6f)
        assertEquals(1f, raw.crossfeed, 1e-6f)
        assertEquals(60f, raw.azimuthDegrees, 1e-6f)

        val expectedNames = listOf("Natural", "Wide Stereo", "Immersive", "Cinema", "Deep Space")
        assertEquals(expectedNames, SpatialAudioPreset.entries.map { it.displayName })
        assertEquals(0, SpatialOutputRoute.HEADPHONES.profileId)
        assertEquals(1, SpatialOutputRoute.BLUETOOTH.profileId)
        assertEquals(2, SpatialOutputRoute.SPEAKER.profileId)
    }

    @Test
    fun disabledBypass_preservesOriginalStereoSignalBitExactly() {
        val dsp = KotlinSpatialAudioDsp()
        dsp.configure(48000)
        dsp.setParameters(SpatialAudioConfig.fromPreset(SpatialAudioPreset.DEEP_SPACE, enabled = false))
        dsp.resetState()

        val frames = 1024
        val input = FloatArray(frames * 2) { idx ->
            val f = idx / 2
            if (idx % 2 == 0) 0.5f * sin(2.0 * PI * 440.0 * f / 48000.0).toFloat()
            else 0.3f * sin(2.0 * PI * 660.0 * f / 48000.0).toFloat()
        }
        val output = FloatArray(frames * 2)
        dsp.processFloatArray(input, output, frames, inputChannels = 2)

        for (i in input.indices) {
            assertEquals("Disabled DSP must bypass sample $i unmodified", input[i], output[i], 0f)
        }
    }

    @Test
    fun monoInput_upmixesAndSpatializesWithStereoDecorrelation() {
        val dsp = KotlinSpatialAudioDsp()
        dsp.configure(48000)
        dsp.setParameters(SpatialAudioConfig.fromPreset(SpatialAudioPreset.IMMERSIVE, enabled = true))
        dsp.resetState()

        val frames = 4096
        val mono = FloatArray(frames) { i ->
            0.45f * sin(2.0 * PI * 520.0 * i / 48000.0).toFloat() +
                0.25f * sin(2.0 * PI * 1850.0 * i / 48000.0).toFloat()
        }
        val stereo = FloatArray(frames * 2)
        dsp.processFloatArray(mono, stereo, frames, inputChannels = 1)

        var diffEnergy = 0.0
        for (i in 1024 until frames) {
            val d = (stereo[i * 2] - stereo[i * 2 + 1]).toDouble()
            diffEnergy += d * d
        }
        assertTrue("Mono input must acquire real L/R spatial decorrelation", diffEnergy > 1.0)
    }

    @Test
    fun reproducibleAbVerifier_showsDistinctMeasuredDifferencesAcrossAllSixModes() {
        val results = SpatialAudioAbVerifier.runComparison(SpatialOutputRoute.HEADPHONES.profileId)
        assertEquals(6, results.size)

        val disabled = results[0]
        val natural = results[1]
        val wideStereo = results[2]
        val deepSpace = results[5]

        assertTrue("Disabled must be bit-exact bypass (got ${disabled.diffFromDryDbfs})", disabled.diffFromDryDbfs < -170f)
        results.drop(1).forEach { r ->
            assertTrue("${r.modeName} must differ meaningfully from dry (got ${r.diffFromDryDbfs})", r.diffFromDryDbfs > -24f)
            assertTrue("${r.modeName} must not clip (peak=${r.peakDbfs})", r.peakDbfs <= -0.25f)
            assertTrue("${r.modeName} must not artificially inflate loudness", abs(r.rmsDbfs - disabled.rmsDbfs) < 3.0f)
        }
        assertTrue("Wide Stereo must have wider Side/Mid ratio than Natural", wideStereo.sideToMidRatio > natural.sideToMidRatio * 1.25f)
        assertTrue("Deep Space must deviate further from dry than Natural", deepSpace.diffFromDryDbfs > natural.diffFromDryDbfs + 3.0f)
    }

    @Test
    fun outputRouteProfiles_tailorSpeakerVsHeadphonesSafely() {
        val hpResults = SpatialAudioAbVerifier.runComparison(SpatialOutputRoute.HEADPHONES.profileId)
        val btResults = SpatialAudioAbVerifier.runComparison(SpatialOutputRoute.BLUETOOTH.profileId)
        val spkResults = SpatialAudioAbVerifier.runComparison(SpatialOutputRoute.SPEAKER.profileId)

        // All 3 routes must remain non-clipping and differ from disabled bypass
        listOf(hpResults, btResults, spkResults).forEach { modeList ->
            assertTrue(modeList[3].diffFromDryDbfs > -24f)
            assertTrue(modeList[3].peakDbfs <= -0.25f)
        }
        // Speaker profile adjusts crossfeed & bass shelf differently from Headphones
        assertTrue(
            "Speaker profile should differ acoustically from Headphones",
            abs(spkResults[3].stereoCorrelation - hpResults[3].stereoCorrelation) > 0.01f
        )
    }

    @Test
    fun media3AudioProcessor_processesPcm16AndFloatAndNonDirectBuffersWithoutResampling() {
        val processor = SpatialAudioProcessor(connectToGlobalBridge = false)
        processor.updateParametersDirectly(
            SpatialAudioConfig.fromPreset(SpatialAudioPreset.CINEMA, enabled = true),
            SpatialOutputRoute.HEADPHONES.profileId
        )

        // 1. PCM 16-bit Stereo (actual format delivered by DefaultAudioSink with enableFloatOutput=false!)
        val out16 = processor.configure(AudioFormat(44100, 2, C.ENCODING_PCM_16BIT))
        assertEquals(44100, out16.sampleRate)
        assertEquals(2, out16.channelCount)
        assertEquals(C.ENCODING_PCM_16BIT, out16.encoding)
        processor.flush()

        val frames = 1024
        val heapIn16 = ByteBuffer.allocate(frames * 2 * 2).order(ByteOrder.nativeOrder())
        for (i in 0 until frames) {
            val l = (18000.0 * sin(2.0 * PI * 660.0 * i / 44100.0)).toInt().toShort()
            val r = (9000.0 * sin(2.0 * PI * 990.0 * i / 44100.0)).toInt().toShort()
            heapIn16.putShort(l)
            heapIn16.putShort(r)
        }
        heapIn16.flip()

        processor.queueInput(heapIn16)
        val outBuf16 = processor.output
        assertEquals(frames * 2 * 2, outBuf16.remaining())
        assertFalse(heapIn16.hasRemaining())

        var changedSamples = 0
        for (i in 0 until frames * 2) {
            if (outBuf16.getShort(i * 2) != heapIn16.getShort(i * 2)) {
                changedSamples++
            }
        }
        assertTrue("Enabled PCM16 SpatialAudioProcessor must actively modify audio samples", changedSamples > frames)

        // 2. PCM Float Mono -> Stereo upmix
        val outFloat = processor.configure(AudioFormat(48000, 1, C.ENCODING_PCM_FLOAT))
        assertEquals(48000, outFloat.sampleRate)
        assertEquals(2, outFloat.channelCount)
        assertEquals(C.ENCODING_PCM_FLOAT, outFloat.encoding)
        processor.flush()

        val directInFloat = ByteBuffer.allocateDirect(frames * 4).order(ByteOrder.nativeOrder())
        for (i in 0 until frames) {
            directInFloat.putFloat(0.4f * sin(2.0 * PI * 440.0 * i / 48000.0).toFloat())
        }
        directInFloat.flip()

        processor.queueInput(directInFloat)
        assertEquals(frames * 2 * 4, processor.output.remaining())

        processor.release()
    }

    @Test
    fun azimuthPositioningAndLimiter_workAccurately() {
        val sr = 48000
        val frames = 4096
        val centerIn = FloatArray(frames * 2) { idx ->
            0.40f * sin(2.0 * PI * 1800.0 * (idx / 2) / sr).toFloat()
        }
        val rightOut = FloatArray(frames * 2)
        KotlinSpatialAudioDsp().apply {
            configure(sr)
            setParameters(
                SpatialAudioConfig(
                    enabled = true,
                    spatialIntensity = 0.75f,
                    stereoWidth = 0.45f,
                    surroundDepth = 0.40f,
                    bassEnhancement = 0.25f,
                    crossfeed = 0.25f,
                    azimuthDegrees = 45f
                ),
                SpatialOutputRoute.HEADPHONES.profileId
            )
            resetState()
            processFloatArray(centerIn, rightOut, frames, 2)
        }
        assertTrue("Azimuth +45 deg must shift energy cleanly to R", rms(rightOut, 1, 2, 1024) > rms(rightOut, 0, 2, 1024) * 1.35f)
    }
}
