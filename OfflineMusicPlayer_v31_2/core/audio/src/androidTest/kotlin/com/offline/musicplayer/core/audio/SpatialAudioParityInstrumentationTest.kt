package com.offline.musicplayer.core.audio

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.offline.musicplayer.core.audio.spatial.KotlinSpatialAudioDsp
import com.offline.musicplayer.core.audio.spatial.NativeSpatialAudioDsp
import com.offline.musicplayer.core.audio.spatial.SpatialAudioBridge
import com.offline.musicplayer.core.audio.spatial.SpatialAudioConfig
import com.offline.musicplayer.core.audio.spatial.SpatialAudioEngine
import com.offline.musicplayer.core.audio.spatial.SpatialAudioMode
import com.offline.musicplayer.core.audio.spatial.SpatialOutputRoute
import org.junit.Assert.assertEquals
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
 * Real Android instrumentation parity & persistence test verifying:
 * 1. Compiled C++17 JNI engine (`libmusic_audio_engine.so`) matches [KotlinSpatialAudioDsp] across
 *    Bypass and all 5 V31 modes (Natural, Wide Stereo, Immersive, Cinema, Deep Space) at 44.1 & 48 kHz.
 * 2. Mode switching preserves Spatial Intensity and Bass Enhancement and persists across storage reload.
 */
@RunWith(AndroidJUnit4::class)
class SpatialAudioParityInstrumentationTest {

    private fun buildStimulus(sr: Int, frames: Int): FloatArray {
        val data = FloatArray(frames * 2)
        for (i in 0 until frames) {
            val t = i.toDouble() / sr
            val bass = 0.25 * sin(2.0 * PI * 80.0 * t)
            val vocal = 0.20 * sin(2.0 * PI * 1000.0 * t)
            val gL = 0.16 * sin(2.0 * PI * 620.0 * t)
            val gR = 0.16 * sin(2.0 * PI * 940.0 * t)
            val air = 0.12 * sin(2.0 * PI * 3800.0 * t)
            data[i * 2] = (bass + vocal + gL * 0.85 + gR * 0.22 + air * 0.72).toFloat()
            data[i * 2 + 1] = (bass + vocal + gL * 0.22 + gR * 0.85 + air * 0.48).toFloat()
        }
        return data
    }

    @Test
    fun nativeCppAndKotlinFallback_matchAcrossAllFiveModesAndRoutes() {
        val nativeDsp = NativeSpatialAudioDsp()
        assertTrue("Native libmusic_audio_engine.so must be loaded on Android target", nativeDsp.isUsingNativeEngine)
        val kotlinDsp = KotlinSpatialAudioDsp()

        val frames = 2048
        val inBuf = ByteBuffer.allocateDirect(frames * 8).order(ByteOrder.nativeOrder())
        val outNative = ByteBuffer.allocateDirect(frames * 8).order(ByteOrder.nativeOrder())
        val outKotlin = ByteBuffer.allocateDirect(frames * 8).order(ByteOrder.nativeOrder())

        try {
            for (sr in listOf(44100, 48000)) {
                val stimulus = buildStimulus(sr, frames)
                for (route in listOf(SpatialOutputRoute.WIRED_HEADPHONES, SpatialOutputRoute.BUILT_IN_SPEAKER)) {
                    for (mode in SpatialAudioMode.entries) {
                        val cfg = SpatialAudioConfig.forMode(mode, enabled = true, spatialIntensity = 0.78f, bassEnhancement = 0.45f)
                        nativeDsp.configure(sr)
                        kotlinDsp.configure(sr)
                        nativeDsp.setParameters(cfg, route.profileId)
                        kotlinDsp.setParameters(cfg, route.profileId)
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

                        var sumSq = 0.0
                        var maxDiff = 0f
                        for (i in 0 until frames * 2) {
                            val nv = outNative.getFloat(i * 4)
                            val kv = outKotlin.getFloat(i * 4)
                            assertTrue(nv.isFinite() && kv.isFinite())
                            val d = abs(nv - kv)
                            maxDiff = max(maxDiff, d)
                            sumSq += d * d
                        }
                        val rmsDiff = sqrt(sumSq / (frames * 2))
                        assertTrue(
                            "[$sr/${route.label}/${mode.displayName}] Parity drift too large: rms=$rmsDiff, max=$maxDiff",
                            rmsDiff < 1e-3 && maxDiff < 5e-3f
                        )
                    }
                }
            }
        } finally {
            nativeDsp.release()
        }
    }

    @Test
    fun modeSwitching_preservesRotaryControls_andPersistsAcrossStorageReload() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        SpatialAudioBridge.initialize(context)
        val engine = SpatialAudioEngine(context)

        engine.setEnabled(true)
        engine.selectMode(SpatialAudioMode.WIDE_STEREO)
        engine.setSpatialIntensity(0.84f)
        engine.setBassEnhancement(0.58f)

        // Switching mode to Deep Space MUST preserve Spatial Intensity & Bass Enhancement!
        engine.selectMode(SpatialAudioMode.DEEP_SPACE)
        assertEquals(SpatialAudioMode.DEEP_SPACE, engine.config.value.mode)
        assertEquals(0.84f, engine.config.value.spatialIntensity, 1e-3f)
        assertEquals(0.58f, engine.config.value.bassEnhancement, 1e-3f)

        // Reload directly from SharedPreferences to verify persistent storage
        val restored = SpatialAudioBridge.reloadFromStorage(context)
        assertTrue(restored.enabled)
        assertEquals(SpatialAudioMode.DEEP_SPACE, restored.mode)
        assertEquals(0.84f, restored.spatialIntensity, 1e-3f)
        assertEquals(0.58f, restored.bassEnhancement, 1e-3f)

        // Reset clean state
        SpatialAudioBridge.updateConfig(SpatialAudioConfig.DEFAULT)
    }
}
