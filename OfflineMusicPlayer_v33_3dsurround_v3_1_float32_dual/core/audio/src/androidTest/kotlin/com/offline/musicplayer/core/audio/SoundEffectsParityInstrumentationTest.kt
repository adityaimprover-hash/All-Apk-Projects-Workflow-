package com.offline.musicplayer.core.audio

import android.content.Context
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.offline.musicplayer.core.audio.effects.KotlinSoundEffectsDsp
import com.offline.musicplayer.core.audio.effects.NativeSoundEffectsDsp
import com.offline.musicplayer.core.audio.effects.SoundEffectsBridge
import com.offline.musicplayer.core.audio.effects.SoundEffectsConfig
import com.offline.musicplayer.core.audio.effects.SoundEffectsProcessor
import com.offline.musicplayer.core.audio.spatial.SpatialAudioConfig
import com.offline.musicplayer.core.audio.spatial.SpatialAudioMode
import com.offline.musicplayer.core.audio.spatial.SpatialAudioProcessor
import com.offline.musicplayer.core.audio.spatial.SpatialOutputRoute
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
class SoundEffectsParityInstrumentationTest {

    private fun buildStereoStimulus(sr: Int, frames: Int): FloatArray {
        val data = FloatArray(frames * 2)
        for (i in 0 until frames) {
            val t = i.toDouble() / sr
            val bass = 0.30 * sin(2.0 * PI * 75.0 * t)
            val vocal = 0.25 * sin(2.0 * PI * 1100.0 * t)
            val gL = 0.18 * sin(2.0 * PI * 680.0 * t)
            val gR = 0.18 * sin(2.0 * PI * 980.0 * t)
            val air = 0.12 * sin(2.0 * PI * 3400.0 * t)
            data[i * 2] = (bass + vocal + gL * 0.85 + gR * 0.20 + air * 0.7).toFloat()
            data[i * 2 + 1] = (bass + vocal + gL * 0.20 + gR * 0.85 + air * 0.5).toFloat()
        }
        return data
    }

    @Test
    fun nativeCppAndKotlinFallback_matchAcrossAllFiveV32EffectsAndRoutes() {
        val nativeDsp = NativeSoundEffectsDsp()
        assertTrue("Native libmusic_audio_engine.so must be loaded on Android target", nativeDsp.isUsingNativeEngine)
        val kotlinDsp = KotlinSoundEffectsDsp()

        val configs = listOf(
            "Bypass" to SoundEffectsConfig(masterEnabled = false),
            "Concert Hall" to SoundEffectsConfig(masterEnabled = true, concertHallEnabled = true),
            "Studio Room" to SoundEffectsConfig(masterEnabled = true, studioRoomEnabled = true),
            "Tube Amp" to SoundEffectsConfig(masterEnabled = true, tubeAmpEnabled = true),
            "Clarity" to SoundEffectsConfig(masterEnabled = true, clarityEnabled = true),
            "Bass Boost" to SoundEffectsConfig(masterEnabled = true, bassBoostEnabled = true),
            "All 5 Combined" to SoundEffectsConfig(
                masterEnabled = true, concertHallEnabled = true, studioRoomEnabled = true,
                tubeAmpEnabled = true, clarityEnabled = true, bassBoostEnabled = true
            )
        )

        val frames = 2048
        val inBuf = ByteBuffer.allocateDirect(frames * 8).order(ByteOrder.nativeOrder())
        val outNative = ByteBuffer.allocateDirect(frames * 8).order(ByteOrder.nativeOrder())
        val outKotlin = ByteBuffer.allocateDirect(frames * 8).order(ByteOrder.nativeOrder())

        try {
            for (sr in listOf(44100, 48000)) {
                val stimulus = buildStereoStimulus(sr, frames)
                for (route in listOf(SpatialOutputRoute.WIRED_HEADPHONES, SpatialOutputRoute.BUILT_IN_SPEAKER)) {
                    for ((label, cfg) in configs) {
                        nativeDsp.configure(sr); kotlinDsp.configure(sr)
                        nativeDsp.setParameters(cfg, routeProfile = route.profileId)
                        kotlinDsp.setParameters(cfg, routeProfile = route.profileId)
                        nativeDsp.reset(); kotlinDsp.resetState()

                        inBuf.clear(); for (s in stimulus) inBuf.putFloat(s); inBuf.flip()
                        outNative.clear(); assertTrue(nativeDsp.processFloatBuffer(inBuf, outNative, frames, 2)); outNative.flip()
                        inBuf.rewind(); outKotlin.clear(); kotlinDsp.processFloatBuffer(inBuf, outKotlin, frames, 2); outKotlin.flip()

                        var sumSqDiff = 0.0; var maxAbsDiff = 0f
                        for (i in 0 until frames * 2) {
                            val nv = outNative.getFloat(i * 4); val kv = outKotlin.getFloat(i * 4)
                            assertTrue(nv.isFinite() && kv.isFinite())
                            val d = abs(nv - kv); maxAbsDiff = max(maxAbsDiff, d); sumSqDiff += d * d
                        }
                        val rmsDiff = sqrt(sumSqDiff / (frames * 2))
                        assertTrue("[$sr/${route.label}/$label] Parity drift too large: rms=$rmsDiff, max=$maxAbsDiff", rmsDiff < 1e-3 && maxAbsDiff < 5e-3f)
                    }
                }
            }
            // Verify non-zero DirectByteBuffer input/output offsets in SoundEffects JNI match Kotlin 1:1
            val offFrames = 256
            val padBytes = 64
            val offIn = ByteBuffer.allocateDirect(padBytes + offFrames * 8).order(ByteOrder.nativeOrder())
            val offOutNat = ByteBuffer.allocateDirect(padBytes + offFrames * 8).order(ByteOrder.nativeOrder())
            val offOutKt = ByteBuffer.allocateDirect(padBytes + offFrames * 8).order(ByteOrder.nativeOrder())
            for (i in 0 until padBytes) { offIn.put(i, 0x5A); offOutNat.put(i, 0x3C); offOutKt.put(i, 0x3C) }
            offIn.position(padBytes)
            val offStim = buildStereoStimulus(48000, offFrames)
            for (s in offStim) offIn.putFloat(s)
            offIn.position(padBytes); offIn.limit(padBytes + offFrames * 8)
            offOutNat.position(padBytes); offOutKt.position(padBytes)
            val offCfg = SoundEffectsConfig(masterEnabled = true, tubeAmpEnabled = true, clarityEnabled = true)
            nativeDsp.configure(48000); kotlinDsp.configure(48000)
            nativeDsp.setParameters(offCfg, routeProfile = SpatialOutputRoute.WIRED_HEADPHONES.profileId)
            kotlinDsp.setParameters(offCfg, routeProfile = SpatialOutputRoute.WIRED_HEADPHONES.profileId)
            nativeDsp.reset(); kotlinDsp.resetState()
            assertTrue(nativeDsp.processFloatBuffer(offIn, offOutNat, offFrames, 2))
            kotlinDsp.processFloatBuffer(offIn, offOutKt, offFrames, 2)
            assertEquals(padBytes + offFrames * 8, offOutNat.position())
            assertEquals(padBytes + offFrames * 8, offOutKt.position())
            for (i in 0 until padBytes) {
                assertEquals("Prefix sentinel byte $i must not be overwritten by SFX JNI", 0x3C.toByte(), offOutNat.get(i))
            }
            for (i in 0 until offFrames * 2) {
                val d = abs(offOutNat.getFloat(padBytes + i * 4) - offOutKt.getFloat(padBytes + i * 4))
                assertTrue("Offset SFX JNI parity drift at sample $i: $d", d < 5e-3f)
            }
            // Verify V3.1 cross-format SFX JNI parity (Float32 -> PCM16 fallback)
            val xfFrames = 256
            val xfInF = ByteBuffer.allocateDirect(xfFrames * 8).order(ByteOrder.nativeOrder())
            val xfStim = buildStereoStimulus(48000, xfFrames)
            for (s in xfStim) xfInF.putFloat(s)
            xfInF.flip()
            val xfOutNat16 = ByteBuffer.allocateDirect(xfFrames * 4).order(ByteOrder.nativeOrder())
            val xfOutKt16 = ByteBuffer.allocateDirect(xfFrames * 4).order(ByteOrder.nativeOrder())
            nativeDsp.configure(48000); kotlinDsp.configure(48000)
            nativeDsp.setParameters(offCfg, routeProfile = SpatialOutputRoute.WIRED_HEADPHONES.profileId)
            kotlinDsp.setParameters(offCfg, routeProfile = SpatialOutputRoute.WIRED_HEADPHONES.profileId)
            nativeDsp.reset(); kotlinDsp.resetState()
            assertTrue(nativeDsp.processFloatToPcm16Buffer(xfInF, xfOutNat16, xfFrames, 2))
            kotlinDsp.processFloatToPcm16Buffer(xfInF, xfOutKt16, xfFrames, 2)
            for (i in 0 until xfFrames * 2) {
                assertTrue(abs(xfOutNat16.getShort(i * 2).toInt() - xfOutKt16.getShort(i * 2).toInt()) <= 20)
            }
        } finally {
            nativeDsp.release()
        }
    }

    @Test
    fun removedLegacyEffectsPrefsArePurged_andChainedSpatialPlusSfxStreamsPcm16() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val sp = ctx.getSharedPreferences("sound_effects_engine_prefs", Context.MODE_PRIVATE)
        sp.edit().putBoolean("sfx_lg_on", true).putBoolean("sfx_vs_on", true).putBoolean("sfx_tb_on", true).commit()
        val reloaded = SoundEffectsBridge.reloadFromStorage(ctx)
        assertTrue(reloaded.tubeAmpEnabled)
        assertFalse(sp.contains("sfx_lg_on"))
        assertFalse(sp.contains("sfx_vs_on"))

        val spatialProc = SpatialAudioProcessor(connectToGlobalBridge = false)
        val sfxProc = SoundEffectsProcessor(connectToGlobalBridge = false)
        try {
            val spatialCfg = SpatialAudioConfig.forMode(SpatialAudioMode.SURROUND_3D, true, 0.80f, 0.65f)
            spatialProc.updateParametersDirectly(spatialCfg, SpatialOutputRoute.WIRED_HEADPHONES.profileId)
            val fmt1 = spatialProc.configure(AudioFormat(48000, 2, C.ENCODING_PCM_16BIT))
            val fmt2 = sfxProc.configure(fmt1)
            assertEquals(48000, fmt2.sampleRate); assertEquals(2, fmt2.channelCount)
            spatialProc.flush(); sfxProc.flush()

            val blockFrames = 512
            val in16 = ByteBuffer.allocateDirect(blockFrames * 4).order(ByteOrder.nativeOrder())
            val stages = listOf(
                SoundEffectsConfig(masterEnabled = false),
                SoundEffectsConfig(masterEnabled = true, concertHallEnabled = true, tubeAmpEnabled = true),
                SoundEffectsConfig(masterEnabled = true, concertHallEnabled = true, tubeAmpEnabled = true, abBypassDry = true),
                SoundEffectsConfig(masterEnabled = true, bassBoostEnabled = true, clarityEnabled = true, studioRoomEnabled = true)
            )
            var totalBytes = 0
            for (b in 0 until 16) {
                sfxProc.updateParametersDirectly(stages[b % stages.size], spatialAudioActive = true, spatialAudioMode = spatialCfg.mode.modeId, routeProfile = SpatialOutputRoute.WIRED_HEADPHONES.profileId)
                in16.clear()
                for (i in 0 until blockFrames) {
                    val idx = b * blockFrames + i
                    in16.putShort((24000.0 * sin(2.0 * PI * 80.0 * idx / 48000.0)).toInt().toShort())
                    in16.putShort((20000.0 * sin(2.0 * PI * 1400.0 * idx / 48000.0)).toInt().toShort())
                }
                in16.flip()
                spatialProc.queueInput(in16)
                val mid = spatialProc.output; assertEquals(blockFrames * 4, mid.remaining())
                sfxProc.queueInput(mid)
                val out = sfxProc.output; assertEquals(blockFrames * 4, out.remaining())
                totalBytes += out.remaining()
            }
            assertEquals(16 * blockFrames * 4, totalBytes)
        } finally {
            spatialProc.release(); sfxProc.release()
        }
    }
}
