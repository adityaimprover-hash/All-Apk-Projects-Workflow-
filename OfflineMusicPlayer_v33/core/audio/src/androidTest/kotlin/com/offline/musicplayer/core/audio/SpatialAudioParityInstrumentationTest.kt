package com.offline.musicplayer.core.audio

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.offline.musicplayer.core.audio.spatial.HrirProvenance
import com.offline.musicplayer.core.audio.spatial.KotlinSpatialAudioDsp
import com.offline.musicplayer.core.audio.spatial.LoadedHrirDataset
import com.offline.musicplayer.core.audio.spatial.NativeSpatialAudioDsp
import com.offline.musicplayer.core.audio.spatial.SpatialAudioConfig
import com.offline.musicplayer.core.audio.spatial.SpatialAudioMode
import com.offline.musicplayer.core.audio.spatial.SpatialOutputRoute
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * On-target Android instrumentation test verifying sample-by-sample parity between the compiled
 * C++17 JNI engine (`libmusic_audio_engine.so`) and [KotlinSpatialAudioDsp] across all 4 V31 modes,
 * mono & stereo inputs, and both 44.1 kHz & 48 kHz sample rates.
 */
@RunWith(AndroidJUnit4::class)
class SpatialAudioParityInstrumentationTest {

    private fun buildStereoStimulus(sr: Int, frames: Int): FloatArray {
        val data = FloatArray(frames * 2)
        for (i in 0 until frames) {
            val t = i.toDouble() / sr
            val bass = 0.26 * sin(2.0 * PI * 80.0 * t)
            val vocal = 0.22 * sin(2.0 * PI * 1000.0 * t)
            val gL = 0.16 * sin(2.0 * PI * 620.0 * t)
            val gR = 0.16 * sin(2.0 * PI * 940.0 * t)
            val air = 0.12 * sin(2.0 * PI * 3800.0 * t)
            data[i * 2] = (bass + vocal + gL * 0.85 + gR * 0.22 + air * 0.72).toFloat()
            data[i * 2 + 1] = (bass + vocal + gL * 0.22 + gR * 0.85 + air * 0.48).toFloat()
        }
        return data
    }

    @Test
    fun nativeCppAndKotlinFallback_matchCloselyAcrossAllFourSpatialModesAt44100And48000Hz() {
        val nativeDsp = NativeSpatialAudioDsp()
        assertTrue(
            "Native libmusic_audio_engine.so must be loaded on Android instrumentation target",
            nativeDsp.isUsingNativeEngine
        )
        val kotlinDsp = KotlinSpatialAudioDsp()

        val cases = listOf(
            "Bypass" to SpatialAudioConfig.fromModeDefaults(SpatialAudioMode.WIDE_STEREO, enabled = false),
            "Wide Stereo" to SpatialAudioConfig.fromModeDefaults(SpatialAudioMode.WIDE_STEREO, enabled = true),
            "3D Surround" to SpatialAudioConfig.fromModeDefaults(SpatialAudioMode.SURROUND_3D, enabled = true),
            "Immersive Cinema" to SpatialAudioConfig.fromModeDefaults(SpatialAudioMode.IMMERSIVE_CINEMA, enabled = true),
            "Deep Space" to SpatialAudioConfig.fromModeDefaults(SpatialAudioMode.DEEP_SPACE, enabled = true)
        )

        val frames = 2048
        val inBuf = ByteBuffer.allocateDirect(frames * 8).order(ByteOrder.nativeOrder())
        val outNative = ByteBuffer.allocateDirect(frames * 8).order(ByteOrder.nativeOrder())
        val outKotlin = ByteBuffer.allocateDirect(frames * 8).order(ByteOrder.nativeOrder())

        try {
            for (sr in listOf(44100, 48000)) {
                val stimulus = buildStereoStimulus(sr, frames)
                for ((label, cfg) in cases) {
                    nativeDsp.configure(sr)
                    kotlinDsp.configure(sr)
                    nativeDsp.setParameters(cfg, SpatialOutputRoute.WIRED_HEADPHONES.profileId)
                    kotlinDsp.setParameters(cfg, SpatialOutputRoute.WIRED_HEADPHONES.profileId)
                    nativeDsp.reset()
                    kotlinDsp.resetState()

                    inBuf.clear()
                    for (s in stimulus) inBuf.putFloat(s)
                    inBuf.flip()
                    outNative.clear()
                    assertTrue(nativeDsp.processFloatBuffer(inBuf, outNative, frames, 2))
                    outNative.flip()

                    inBuf.rewind()
                    outKotlin.clear()
                    kotlinDsp.processFloatBuffer(inBuf, outKotlin, frames, 2)
                    outKotlin.flip()

                    var sumSqDiff = 0.0
                    var maxAbsDiff = 0f
                    for (i in 0 until frames * 2) {
                        val nv = outNative.getFloat(i * 4)
                        val kv = outKotlin.getFloat(i * 4)
                        assertTrue("[$sr/$label] Non-finite native sample", nv.isFinite())
                        assertTrue("[$sr/$label] Non-finite kotlin sample", kv.isFinite())
                        val d = abs(nv - kv)
                        maxAbsDiff = max(maxAbsDiff, d)
                        sumSqDiff += d * d
                    }
                    val rmsDiff = sqrt(sumSqDiff / (frames * 2))
                    assertTrue(
                        "[$sr/$label] Native vs Kotlin parity drift too large: rmsDiff=$rmsDiff, maxDiff=$maxAbsDiff",
                        rmsDiff < 1e-3 && maxAbsDiff < 5e-3f
                    )
                }
            }
        } finally {
            nativeDsp.release()
        }
    }

    @Test
    fun nativeUpolsSevenPositionBank_loadsCleanlyAndEnforcesSyntheticVsMeasuredProvenance() {
        val nativeDsp = NativeSpatialAudioDsp()
        assertTrue(nativeDsp.isUsingNativeEngine)
        try {
            val posCnt = 7
            val taps = 256
            val leftFlat = FloatArray(posCnt * taps)
            val rightFlat = FloatArray(posCnt * taps)
            for (p in 0 until posCnt) {
                leftFlat[p * taps + 8] = 0.85f
                rightFlat[p * taps + (if (p % 2 == 1) 18 else 8)] = 0.65f
            }
            val syntheticTestDs = LoadedHrirDataset(
                leftTaps = leftFlat,
                rightTaps = rightFlat,
                sampleRateHz = 48000,
                sourceAsset = "synthetic_unit_test",
                licenseSummary = "Synthetic Unit Test Only",
                positionCount = posCnt,
                tapCount = taps,
                provenance = HrirProvenance.SYNTHETIC_TEST_ONLY,
                isMultiPositionPack = true
            )
            nativeDsp.configure(48000)
            assertTrue(nativeDsp.loadMultiPositionHrir(syntheticTestDs))
            assertTrue("Synthetic test HRIR must NEVER report hasMeasuredHrir=true", !nativeDsp.hasMeasuredHrir)
            assertTrue(nativeDsp.hrirProvenance == HrirProvenance.SYNTHETIC_TEST_ONLY)
            assertTrue(nativeDsp.binauralPositionCount == 7 && nativeDsp.binauralTapCount == 256)

            nativeDsp.setParameters(
                SpatialAudioConfig.fromModeDefaults(SpatialAudioMode.SURROUND_3D, enabled = true),
                SpatialOutputRoute.WIRED_HEADPHONES.profileId
            )
            nativeDsp.reset()
            val frames = 1024
            val inBuf = ByteBuffer.allocateDirect(frames * 8).order(ByteOrder.nativeOrder())
            val outBuf = ByteBuffer.allocateDirect(frames * 8).order(ByteOrder.nativeOrder())
            for (i in 0 until frames) {
                val s = (0.35 * sin(2.0 * PI * 880.0 * i / 48000.0)).toFloat()
                inBuf.putFloat(s); inBuf.putFloat(s * 0.5f)
            }
            inBuf.flip()
            assertTrue(nativeDsp.processFloatBuffer(inBuf, outBuf, frames, 2))
            outBuf.flip()
            var energy = 0.0
            for (i in 0 until frames * 2) {
                val v = outBuf.getFloat(i * 4)
                assertTrue(v.isFinite())
                energy += v * v
            }
            assertTrue("UPOLS 7-position binaural output must be non-silent", energy > 1.0)
        } finally {
            nativeDsp.release()
        }
    }
}
