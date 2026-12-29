package com.offline.musicplayer.core.audio

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.offline.musicplayer.core.audio.spatial.SadieBinaryHrirLoader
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
    fun nativeCppAndKotlinFallback_matchAcrossAllFiveV33ModesRoutesAndHrir() {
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
                for (route in listOf(SpatialOutputRoute.WIRED_HEADPHONES, SpatialOutputRoute.BLUETOOTH_HEADPHONES, SpatialOutputRoute.BUILT_IN_SPEAKER, SpatialOutputRoute.BLUETOOTH_SPEAKER)) {
                    for (mode in SpatialAudioMode.entries) {
                        val cfg = SpatialAudioConfig.forMode(mode, enabled = true, spatialIntensity = 0.78f, bassEnhancement = 0.45f)
                        nativeDsp.configure(sr); kotlinDsp.configure(sr)
                        nativeDsp.setParameters(cfg, route.profileId); kotlinDsp.setParameters(cfg, route.profileId)
                        nativeDsp.reset(); kotlinDsp.resetState()

                        inBuf.clear(); for (s in stimulus) inBuf.putFloat(s); inBuf.flip()
                        outNative.clear(); assertTrue(nativeDsp.processFloatBuffer(inBuf, outNative, frames, 2)); outNative.flip()

                        inBuf.rewind(); outKotlin.clear(); kotlinDsp.processFloatBuffer(inBuf, outKotlin, frames, 2); outKotlin.flip()

                        var sumSq = 0.0; var maxDiff = 0f
                        for (i in 0 until frames * 2) {
                            val nv = outNative.getFloat(i * 4); val kv = outKotlin.getFloat(i * 4)
                            assertTrue(nv.isFinite() && kv.isFinite())
                            val d = abs(nv - kv); maxDiff = max(maxDiff, d); sumSq += d * d
                        }
                        val rmsDiff = sqrt(sumSq / (frames * 2))
                        assertTrue("[$sr/${route.label}/${mode.displayName}] Parity drift too large: rms=$rmsDiff, max=$maxDiff", rmsDiff < 1e-3 && maxDiff < 5e-3f)
                    }
                }
            }
            // Verify 256-tap 2x2 measured HRIR convolver parity between C++ and Kotlin
            val ipsi = FloatArray(256).apply { this[0] = 0.86f; this[8] = -0.14f; this[180] = 0.02f }
            val contra = FloatArray(256).apply { this[18] = 0.24f; this[32] = -0.08f }
            assertTrue(nativeDsp.loadMeasuredHrir(ipsi, contra))
            assertTrue(kotlinDsp.loadMeasuredHrir(ipsi, contra))
            val stim48 = buildStimulus(48000, frames)
            val cfgHrir = SpatialAudioConfig.forMode(SpatialAudioMode.SURROUND_3D, enabled = true, spatialIntensity = 0.80f, bassEnhancement = 0.0f)
            nativeDsp.configure(48000); kotlinDsp.configure(48000)
            nativeDsp.setParameters(cfgHrir, SpatialOutputRoute.WIRED_HEADPHONES.profileId)
            kotlinDsp.setParameters(cfgHrir, SpatialOutputRoute.WIRED_HEADPHONES.profileId)
            nativeDsp.reset(); kotlinDsp.resetState()
            inBuf.clear(); for (s in stim48) inBuf.putFloat(s); inBuf.flip()
            outNative.clear(); assertTrue(nativeDsp.processFloatBuffer(inBuf, outNative, frames, 2)); outNative.flip()
            inBuf.rewind(); outKotlin.clear(); kotlinDsp.processFloatBuffer(inBuf, outKotlin, frames, 2); outKotlin.flip()
            var hSumSq = 0.0; var hMaxDiff = 0f
            for (i in 0 until frames * 2) {
                val d = abs(outNative.getFloat(i * 4) - outKotlin.getFloat(i * 4))
                hMaxDiff = max(hMaxDiff, d); hSumSq += d * d
            }
            assertTrue("256-tap HRIR parity drift too large", sqrt(hSumSq / (frames * 2)) < 1e-3 && hMaxDiff < 5e-3f)
            nativeDsp.loadMeasuredHrir(null, null); kotlinDsp.loadMeasuredHrir(null, null)

            // Verify 6-direction multi-azimuth HRIR + ITD-aligned interpolation parity between C++ and Kotlin
            val mTaps = 128
            val mAzs = floatArrayOf(-135f, -90f, -45f, 45f, 90f, 135f)
            val mOnL = intArrayOf(10, 6, 10, 24, 34, 28)
            val mOnR = intArrayOf(28, 34, 24, 10, 6, 10)
            val mFlatL = FloatArray(6 * mTaps); val mFlatR = FloatArray(6 * mTaps)
            for (d in 0 until 6) {
                mFlatL[d * mTaps + mOnL[d]] = if (mAzs[d] < 0f) 0.85f else 0.40f
                mFlatR[d * mTaps + mOnR[d]] = if (mAzs[d] > 0f) 0.85f else 0.40f
            }
            assertTrue(nativeDsp.loadMultiDirectionHrir(mAzs, mFlatL, mFlatR, 6, mTaps))
            assertTrue(kotlinDsp.loadMultiDirectionHrir(mAzs, mFlatL, mFlatR, 6, mTaps))
            assertEquals(6, nativeDsp.measuredHrirDirectionCount)
            assertEquals(6, kotlinDsp.measuredHrirDirectionCount)
            nativeDsp.reset(); kotlinDsp.resetState()
            inBuf.clear(); for (s in stim48) inBuf.putFloat(s); inBuf.flip()
            outNative.clear(); assertTrue(nativeDsp.processFloatBuffer(inBuf, outNative, frames, 2)); outNative.flip()
            inBuf.rewind(); outKotlin.clear(); kotlinDsp.processFloatBuffer(inBuf, outKotlin, frames, 2); outKotlin.flip()
            var mhSumSq = 0.0; var mhMaxDiff = 0f
            for (i in 0 until frames * 2) {
                val d = abs(outNative.getFloat(i * 4) - outKotlin.getFloat(i * 4))
                mhMaxDiff = max(mhMaxDiff, d); mhSumSq += d * d
            }
            assertTrue("6-direction HRIR parity drift too large", sqrt(mhSumSq / (frames * 2)) < 1e-3 && mhMaxDiff < 5e-3f)

            // Verify V3 2D Azimuth+Elevation (12-direction) spherical HRIR grid parity between C++ and Kotlin
            val eDirs = 12
            val eAzs = floatArrayOf(-135f, -90f, -35f, 35f, 90f, 135f, -135f, -90f, -35f, 35f, 90f, 135f)
            val eEls = floatArrayOf(0f, 0f, 0f, 0f, 0f, 0f, 30f, 30f, 30f, 30f, 30f, 30f)
            val eOnL = intArrayOf(10, 6, 10, 24, 34, 28, 11, 8, 11, 22, 30, 25)
            val eOnR = intArrayOf(28, 34, 24, 10, 6, 10, 25, 30, 22, 11, 8, 11)
            val eFlatL = FloatArray(eDirs * mTaps); val eFlatR = FloatArray(eDirs * mTaps)
            for (d in 0 until eDirs) {
                eFlatL[d * mTaps + eOnL[d]] = if (eAzs[d] < 0f) 0.85f else 0.42f
                eFlatR[d * mTaps + eOnR[d]] = if (eAzs[d] > 0f) 0.85f else 0.42f
            }
            assertTrue(nativeDsp.loadSpatialHrirGrid(eAzs, eEls, eFlatL, eFlatR, eDirs, mTaps))
            assertTrue(kotlinDsp.loadSpatialHrirGrid(eAzs, eEls, eFlatL, eFlatR, eDirs, mTaps))
            assertTrue(nativeDsp.hasElevationHrir && kotlinDsp.hasElevationHrir)
            nativeDsp.reset(); kotlinDsp.resetState()
            inBuf.clear(); for (s in stim48) inBuf.putFloat(s); inBuf.flip()
            outNative.clear(); assertTrue(nativeDsp.processFloatBuffer(inBuf, outNative, frames, 2)); outNative.flip()
            inBuf.rewind(); outKotlin.clear(); kotlinDsp.processFloatBuffer(inBuf, outKotlin, frames, 2); outKotlin.flip()
            var ehSumSq = 0.0; var ehMaxDiff = 0f
            for (i in 0 until frames * 2) {
                val d = abs(outNative.getFloat(i * 4) - outKotlin.getFloat(i * 4))
                ehMaxDiff = max(ehMaxDiff, d); ehSumSq += d * d
            }
            assertTrue("2D Az+El HRIR parity drift too large", sqrt(ehSumSq / (frames * 2)) < 1e-3 && ehMaxDiff < 5e-3f)
            nativeDsp.loadMeasuredHrir(null, null); kotlinDsp.loadMeasuredHrir(null, null)

            // Verify non-zero DirectByteBuffer input/output offsets in JNI match Kotlin 1:1
            val offFrames = 256
            val padBytes = 64 // 8 stereo float frames prefix
            val offIn = ByteBuffer.allocateDirect(padBytes + offFrames * 8).order(ByteOrder.nativeOrder())
            val offOutNat = ByteBuffer.allocateDirect(padBytes + offFrames * 8).order(ByteOrder.nativeOrder())
            val offOutKt = ByteBuffer.allocateDirect(padBytes + offFrames * 8).order(ByteOrder.nativeOrder())
            for (i in 0 until padBytes) { offIn.put(i, 0x5A); offOutNat.put(i, 0x3C); offOutKt.put(i, 0x3C) }
            offIn.position(padBytes)
            val offStim = buildStimulus(48000, offFrames)
            for (s in offStim) offIn.putFloat(s)
            offIn.position(padBytes); offIn.limit(padBytes + offFrames * 8)
            offOutNat.position(padBytes); offOutKt.position(padBytes)
            val offCfg = SpatialAudioConfig.forMode(SpatialAudioMode.SURROUND_3D, enabled = true, spatialIntensity = 0.75f, bassEnhancement = 0.25f)
            nativeDsp.configure(48000); kotlinDsp.configure(48000)
            nativeDsp.setParameters(offCfg, SpatialOutputRoute.WIRED_HEADPHONES.profileId)
            kotlinDsp.setParameters(offCfg, SpatialOutputRoute.WIRED_HEADPHONES.profileId)
            nativeDsp.reset(); kotlinDsp.resetState()
            assertTrue(nativeDsp.processFloatBuffer(offIn, offOutNat, offFrames, 2))
            kotlinDsp.processFloatBuffer(offIn, offOutKt, offFrames, 2)
            assertEquals(padBytes + offFrames * 8, offOutNat.position())
            assertEquals(padBytes + offFrames * 8, offOutKt.position())
            for (i in 0 until padBytes) {
                assertEquals("Prefix sentinel byte $i must not be overwritten by JNI", 0x3C.toByte(), offOutNat.get(i))
            }
            for (i in 0 until offFrames * 2) {
                val d = abs(offOutNat.getFloat(padBytes + i * 4) - offOutKt.getFloat(padBytes + i * 4))
                assertTrue("Offset JNI parity drift at sample $i: $d", d < 5e-3f)
            }
            // Verify V3.1 cross-format JNI parity (PCM16 -> Float32)
            val xfFrames = 256
            val xfIn16 = ByteBuffer.allocateDirect(xfFrames * 4).order(ByteOrder.nativeOrder())
            for (i in 0 until xfFrames) {
                xfIn16.putShort((16000.0 * sin(2.0 * PI * 440.0 * i / 48000.0)).toInt().toShort())
                xfIn16.putShort((12000.0 * sin(2.0 * PI * 880.0 * i / 48000.0)).toInt().toShort())
            }
            xfIn16.flip()
            val xfOutNatF = ByteBuffer.allocateDirect(xfFrames * 8).order(ByteOrder.nativeOrder())
            val xfOutKtF = ByteBuffer.allocateDirect(xfFrames * 8).order(ByteOrder.nativeOrder())
            nativeDsp.configure(48000); kotlinDsp.configure(48000)
            nativeDsp.setParameters(offCfg, SpatialOutputRoute.WIRED_HEADPHONES.profileId)
            kotlinDsp.setParameters(offCfg, SpatialOutputRoute.WIRED_HEADPHONES.profileId)
            nativeDsp.reset(); kotlinDsp.resetState()
            assertTrue(nativeDsp.processPcm16ToFloatBuffer(xfIn16, xfOutNatF, xfFrames, 2))
            kotlinDsp.processPcm16ToFloatBuffer(xfIn16, xfOutKtF, xfFrames, 2)
            for (i in 0 until xfFrames * 2) {
                assertTrue(abs(xfOutNatF.getFloat(i * 4) - xfOutKtF.getFloat(i * 4)) < 5e-3f)
            }
            // Verify V3.2 bundled SADIE II D1 (8,802-dir KU100) native C++ vs Kotlin parity & runtime convolution counter
            // The dataset lives in the app module assets; the library test APK gets the same asset directory
            // wired through the androidTest assets source set, so fall back to the test APK context.
            val instr = InstrumentationRegistry.getInstrumentation()
            var sadieAttempt = SadieBinaryHrirLoader.loadBundledOnce(instr.targetContext)
            if (!sadieAttempt.loaded) {
                SadieBinaryHrirLoader.clearCacheForTesting()
                sadieAttempt = SadieBinaryHrirLoader.loadBundledOnce(instr.context)
            }
            assertTrue(
                "Bundled SADIE II D1 sadie_d1.bin must load and validate in the instrumentation runtime " +
                    "(status: ${sadieAttempt.loadStatusLabel} / ${sadieAttempt.validationStatusLabel})",
                sadieAttempt.loaded && sadieAttempt.dataset != null
            )
            run {
                assertTrue(nativeDsp.loadSadieDataset(sadieAttempt.dataset))
                assertTrue(kotlinDsp.loadSadieDataset(sadieAttempt.dataset))
                assertTrue(nativeDsp.isSadieMeasuredActive && kotlinDsp.isSadieMeasuredActive)
                assertEquals(8802, nativeDsp.measuredHrirDirectionCount)
                assertEquals(8802, kotlinDsp.measuredHrirDirectionCount)
                nativeDsp.configure(48000); kotlinDsp.configure(48000)
                nativeDsp.setParameters(offCfg, SpatialOutputRoute.WIRED_HEADPHONES.profileId)
                kotlinDsp.setParameters(offCfg, SpatialOutputRoute.WIRED_HEADPHONES.profileId)
                nativeDsp.reset(); kotlinDsp.resetState()
                inBuf.clear(); for (s in stim48) inBuf.putFloat(s); inBuf.flip()
                outNative.clear(); assertTrue(nativeDsp.processFloatBuffer(inBuf, outNative, frames, 2)); outNative.flip()
                inBuf.rewind(); outKotlin.clear(); kotlinDsp.processFloatBuffer(inBuf, outKotlin, frames, 2); outKotlin.flip()
                assertTrue(nativeDsp.measuredHrirConvolvedBlocks > 0L)
                var d1SumSq = 0.0; var d1MaxDiff = 0f
                for (i in 0 until frames * 2) {
                    val d = abs(outNative.getFloat(i * 4) - outKotlin.getFloat(i * 4))
                    d1MaxDiff = max(d1MaxDiff, d); d1SumSq += d * d
                }
                assertTrue("SADIE II D1 C++ vs Kotlin parity drift too large", sqrt(d1SumSq / (frames * 2)) < 2e-3 && d1MaxDiff < 1e-2f)
            }
        } finally {
            nativeDsp.release()
        }
    }

    @Test
    fun removedNaturalPreference_migratesCleanly_andRotaryKnobsPersistAcrossModeSwitch() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val sp = context.getSharedPreferences("spatial_audio_engine_prefs", Context.MODE_PRIVATE)

        // Seed removed V31 "NATURAL" preference + custom rotary knob values
        sp.edit()
            .putBoolean("spatial_enabled", true)
            .putString("spatial_mode_v31", "NATURAL")
            .putFloat("spatial_intensity", 0.84f)
            .putFloat("spatial_bass", 0.58f)
            .commit()

        val migrated = SpatialAudioBridge.reloadFromStorage(context)
        assertEquals(SpatialAudioMode.WIDE_STEREO, migrated.mode)
        assertEquals("WIDE_STEREO", sp.getString("spatial_mode_v31", null))
        assertEquals(0.84f, migrated.spatialIntensity, 1e-3f)
        assertEquals(0.58f, migrated.bassEnhancement, 1e-3f)

        val engine = SpatialAudioEngine(context)
        engine.selectMode(SpatialAudioMode.SURROUND_3D)
        val restored = SpatialAudioBridge.reloadFromStorage(context)
        assertTrue(restored.enabled)
        assertEquals(SpatialAudioMode.SURROUND_3D, restored.mode)
        assertEquals(0.84f, restored.spatialIntensity, 1e-3f)
        assertEquals(0.58f, restored.bassEnhancement, 1e-3f)

        SpatialAudioBridge.updateConfig(SpatialAudioConfig.DEFAULT)
    }
}
