package com.offline.musicplayer.core.audio

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import com.offline.musicplayer.core.audio.spatial.KotlinSpatialAudioDsp
import com.offline.musicplayer.core.audio.spatial.SpatialAudioConfig
import com.offline.musicplayer.core.audio.spatial.SpatialAudioPreset
import com.offline.musicplayer.core.audio.spatial.SpatialAudioProcessor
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
    fun configClampingAndPresets_areValidAndDistinct() {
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
        assertTrue("Mono input must acquire real L/R spatial decorrelation", diffEnergy > 0.01)
    }

    @Test
    fun stereoWidthCrossfeedBassAndAzimuth_allMeasurablyTransformAudio() {
        val sr = 48000
        val frames = 4096

        // 1. Stereo Width
        val stereoIn = FloatArray(frames * 2)
        for (i in 0 until frames) {
            stereoIn[i * 2] = 0.45f * sin(2.0 * PI * 1000.0 * i / sr).toFloat()
            stereoIn[i * 2 + 1] = 0.15f * sin(2.0 * PI * 1000.0 * i / sr).toFloat()
        }
        val narrowOut = FloatArray(frames * 2)
        val wideOut = FloatArray(frames * 2)
        KotlinSpatialAudioDsp().apply {
            configure(sr)
            setParameters(SpatialAudioConfig(enabled = true, spatialIntensity = 0.2f, stereoWidth = 0f, surroundDepth = 0f, bassEnhancement = 0f, crossfeed = 0f))
            resetState()
            processFloatArray(stereoIn, narrowOut, frames, 2)
        }
        KotlinSpatialAudioDsp().apply {
            configure(sr)
            setParameters(SpatialAudioConfig(enabled = true, spatialIntensity = 0.2f, stereoWidth = 1f, surroundDepth = 0f, bassEnhancement = 0f, crossfeed = 0f))
            resetState()
            processFloatArray(stereoIn, wideOut, frames, 2)
        }
        val sideNarrow = sqrt((2048 until frames).map { i ->
            val s = 0.5 * (narrowOut[i * 2] - narrowOut[i * 2 + 1]); s * s
        }.average())
        val sideWide = sqrt((2048 until frames).map { i ->
            val s = 0.5 * (wideOut[i * 2] - wideOut[i * 2 + 1]); s * s
        }.average())
        assertTrue("Wide stereo must increase side RMS (narrow=$sideNarrow, wide=$sideWide)", sideWide > sideNarrow * 1.4)

        // 2. Crossfeed
        val leftOnly = FloatArray(frames * 2)
        for (i in 0 until frames) {
            leftOnly[i * 2] = 0.5f * sin(2.0 * PI * 300.0 * i / sr).toFloat()
        }
        val cfOff = FloatArray(frames * 2)
        val cfMax = FloatArray(frames * 2)
        KotlinSpatialAudioDsp().apply {
            configure(sr)
            setParameters(SpatialAudioConfig(enabled = true, spatialIntensity = 0f, stereoWidth = 0.15f, surroundDepth = 0f, bassEnhancement = 0f, crossfeed = 0f))
            resetState()
            processFloatArray(leftOnly, cfOff, frames, 2)
        }
        KotlinSpatialAudioDsp().apply {
            configure(sr)
            setParameters(SpatialAudioConfig(enabled = true, spatialIntensity = 0f, stereoWidth = 0.15f, surroundDepth = 0f, bassEnhancement = 0f, crossfeed = 1f))
            resetState()
            processFloatArray(leftOnly, cfMax, frames, 2)
        }
        assertTrue("Crossfeed must bleed low-pass L signal into R", rms(cfMax, 1, 2, 1024) > rms(cfOff, 1, 2, 1024) + 0.04f)

        // 3. Bass Enhancement (80 Hz)
        val subFrames = 8192
        val subIn = FloatArray(subFrames * 2)
        for (i in 0 until subFrames) {
            val s = 0.35f * sin(2.0 * PI * 80.0 * i / sr).toFloat()
            subIn[i * 2] = s
            subIn[i * 2 + 1] = s
        }
        val flatOut = FloatArray(subFrames * 2)
        val bassOut = FloatArray(subFrames * 2)
        KotlinSpatialAudioDsp().apply {
            configure(sr)
            setParameters(SpatialAudioConfig(enabled = true, spatialIntensity = 0f, stereoWidth = 0.15f, surroundDepth = 0f, bassEnhancement = 0f, crossfeed = 0f))
            resetState()
            processFloatArray(subIn, flatOut, subFrames, 2)
        }
        KotlinSpatialAudioDsp().apply {
            configure(sr)
            setParameters(SpatialAudioConfig(enabled = true, spatialIntensity = 0f, stereoWidth = 0.15f, surroundDepth = 0f, bassEnhancement = 1f, crossfeed = 0f))
            resetState()
            processFloatArray(subIn, bassOut, subFrames, 2)
        }
        assertTrue("Bass boost must raise 80 Hz RMS", rms(bassOut, 0, 2, 2048) > rms(flatOut, 0, 2, 2048) * 1.45f)

        // 4. Dynamic Spatial Positioning (+45 deg right)
        val highCenter = FloatArray(frames * 2)
        for (i in 0 until frames) {
            val s = 0.4f * sin(2.0 * PI * 2400.0 * i / sr).toFloat()
            highCenter[i * 2] = s
            highCenter[i * 2 + 1] = s
        }
        val azOut = FloatArray(frames * 2)
        KotlinSpatialAudioDsp().apply {
            configure(sr)
            setParameters(SpatialAudioConfig(enabled = true, spatialIntensity = 0.7f, stereoWidth = 0.3f, surroundDepth = 0f, bassEnhancement = 0f, crossfeed = 0f, azimuthDegrees = 45f))
            resetState()
            processFloatArray(highCenter, azOut, frames, 2)
        }
        assertTrue("Azimuth +45 deg must make R louder than head-shadowed L", rms(azOut, 1, 2, 1024) > rms(azOut, 0, 2, 1024) * 1.25f)
    }

    @Test
    fun limiterPreventsClippingUnderExtremeHotSignalAndLiveToggle() {
        val dsp = KotlinSpatialAudioDsp()
        dsp.configure(48000)
        dsp.setParameters(SpatialAudioConfig(enabled = true, spatialIntensity = 1f, stereoWidth = 1f, surroundDepth = 1f, bassEnhancement = 1f, crossfeed = 1f))
        dsp.resetState()

        val frames = 2048
        val hotIn = FloatArray(frames * 2) { idx ->
            val f = idx / 2
            val s = 0.95f * sin(2.0 * PI * 90.0 * f / 48000.0).toFloat() +
                0.50f * sin(2.0 * PI * 1200.0 * f / 48000.0).toFloat()
            if (idx % 2 == 0) s else -s * 0.8f
        }
        val out = FloatArray(frames * 2)
        dsp.processFloatArray(hotIn, out, frames, 2)

        var maxPeak = 0f
        for (v in out) {
            assertTrue("Output must remain finite", v.isFinite())
            maxPeak = maxOf(maxPeak, abs(v))
        }
        assertTrue("True-peak limiter must hold ceiling <= 0.967 (got $maxPeak)", maxPeak <= 0.967f)
    }

    @Test
    fun media3AudioProcessor_handlesMonoAndStereoPcmFloatWithoutResampling() {
        val processor = SpatialAudioProcessor(connectToGlobalBridge = false)
        processor.updateParametersDirectly(SpatialAudioConfig.fromPreset(SpatialAudioPreset.CINEMA, enabled = true))

        val outFormat = processor.configure(AudioFormat(44100, 1, C.ENCODING_PCM_FLOAT))
        assertEquals("Native sample rate must be preserved without resampling", 44100, outFormat.sampleRate)
        assertEquals("Mono input must upmix to stereo output", 2, outFormat.channelCount)
        assertEquals(C.ENCODING_PCM_FLOAT, outFormat.encoding)
        processor.flush()

        val frames = 512
        val inBuf = ByteBuffer.allocateDirect(frames * 4).order(ByteOrder.nativeOrder())
        for (i in 0 until frames) {
            inBuf.putFloat(0.4f * sin(2.0 * PI * 440.0 * i / 44100.0).toFloat())
        }
        inBuf.flip()

        processor.queueInput(inBuf)
        val outBuf = processor.output
        assertEquals("Output must contain 512 stereo float frames", frames * 2 * 4, outBuf.remaining())
        assertFalse("Input buffer must be fully consumed", inBuf.hasRemaining())

        processor.release()
    }
}
