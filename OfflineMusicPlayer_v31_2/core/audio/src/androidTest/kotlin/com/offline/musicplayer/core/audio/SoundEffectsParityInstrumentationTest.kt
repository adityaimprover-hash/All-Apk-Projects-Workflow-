package com.offline.musicplayer.core.audio

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.offline.musicplayer.core.audio.effects.KotlinSoundEffectsDsp
import com.offline.musicplayer.core.audio.effects.NativeSoundEffectsDsp
import com.offline.musicplayer.core.audio.effects.SoundEffectsConfig
import com.offline.musicplayer.core.audio.effects.SoundEffectsProcessor
import com.offline.musicplayer.core.audio.spatial.SpatialAudioConfig
import com.offline.musicplayer.core.audio.spatial.SpatialAudioMode
import com.offline.musicplayer.core.audio.spatial.SpatialAudioProcessor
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
    fun nativeCppAndKotlinFallback_matchCloselyAcrossAllSevenEffectsAndSampleRates() {
        val nativeDsp = NativeSoundEffectsDsp()
        assertTrue(
            "Native libmusic_audio_engine.so must be loaded on Android instrumentation target",
            nativeDsp.isUsingNativeEngine
        )
        val kotlinDsp = KotlinSoundEffectsDsp()

        val configs = listOf(
            "Bypass" to SoundEffectsConfig(masterEnabled = false),
            "Concert Hall" to SoundEffectsConfig(masterEnabled = true, concertHallEnabled = true),
            "Studio Room" to SoundEffectsConfig(masterEnabled = true, studioRoomEnabled = true),
            "Large Room" to SoundEffectsConfig(masterEnabled = true, largeRoomEnabled = true),
            "Tube Amp" to SoundEffectsConfig(masterEnabled = true, tubeAmpEnabled = true),
            "Clarity" to SoundEffectsConfig(masterEnabled = true, clarityEnabled = true),
            "Bass Boost" to SoundEffectsConfig(masterEnabled = true, bassBoostEnabled = true),
            "Virtual Surround" to SoundEffectsConfig(masterEnabled = true, virtualSurroundEnabled = true),
            "All 7 Combined" to SoundEffectsConfig(
                masterEnabled = true,
                concertHallEnabled = true, studioRoomEnabled = true, largeRoomEnabled = true,
                tubeAmpEnabled = true, clarityEnabled = true, bassBoostEnabled = true,
                virtualSurroundEnabled = true
            )
        )

        val frames = 2048
        val inBuf = ByteBuffer.allocateDirect(frames * 8).order(ByteOrder.nativeOrder())
        val outNative = ByteBuffer.allocateDirect(frames * 8).order(ByteOrder.nativeOrder())
        val outKotlin = ByteBuffer.allocateDirect(frames * 8).order(ByteOrder.nativeOrder())

        try {
            for (sr in listOf(44100, 48000)) {
                val stimulus = buildStereoStimulus(sr, frames)
                for ((label, cfg) in configs) {
                    nativeDsp.configure(sr)
                    kotlinDsp.configure(sr)
                    nativeDsp.setParameters(cfg)
                    kotlinDsp.setParameters(cfg)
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
    fun chainedSpatialAndSoundEffectsProcessors_streamContinuousPcm16WhileTogglingEffectsLive() {
        val spatialProc = SpatialAudioProcessor(connectToGlobalBridge = false)
        val sfxProc = SoundEffectsProcessor(connectToGlobalBridge = false)

        try {
            val spatialCfg = SpatialAudioConfig.forMode(SpatialAudioMode.CINEMA, enabled = true, spatialIntensity = 0.80f, bassEnhancement = 0.65f)
            spatialProc.updateParametersDirectly(spatialCfg, SpatialOutputRoute.WIRED_HEADPHONES.profileId)

            val fmt1 = spatialProc.configure(AudioFormat(48000, 2, C.ENCODING_PCM_16BIT))
            val fmt2 = sfxProc.configure(fmt1)
            assertEquals(48000, fmt2.sampleRate)
            assertEquals(2, fmt2.channelCount)
            spatialProc.flush()
            sfxProc.flush()

            val blockFrames = 512
            val in16 = ByteBuffer.allocateDirect(blockFrames * 4).order(ByteOrder.nativeOrder())
            val sfxStages = listOf(
                SoundEffectsConfig(masterEnabled = false),
                SoundEffectsConfig(masterEnabled = true, concertHallEnabled = true, tubeAmpEnabled = true),
                SoundEffectsConfig(masterEnabled = true, concertHallEnabled = true, tubeAmpEnabled = true, abBypassDry = true),
                SoundEffectsConfig(masterEnabled = true, bassBoostEnabled = true, clarityEnabled = true, virtualSurroundEnabled = true),
                SoundEffectsConfig(masterEnabled = true, studioRoomEnabled = true, largeRoomEnabled = true)
            )

            var totalOutBytes = 0
            for (b in 0 until 20) {
                val cfg = sfxStages[b % sfxStages.size]
                sfxProc.updateParametersDirectly(cfg, spatialAudioActive = true, spatialAudioMode = spatialCfg.mode.modeId)

                in16.clear()
                for (i in 0 until blockFrames) {
                    val idx = b * blockFrames + i
                    val l = (24000.0 * sin(2.0 * PI * 80.0 * idx / 48000.0) + 6000.0 * sin(2.0 * PI * 2200.0 * idx / 48000.0)).toInt().toShort()
                    val r = (24000.0 * sin(2.0 * PI * 80.0 * idx / 48000.0) + 5000.0 * sin(2.0 * PI * 1400.0 * idx / 48000.0)).toInt().toShort()
                    in16.putShort(l); in16.putShort(r)
                }
                in16.flip()

                spatialProc.queueInput(in16)
                val midOut = spatialProc.output
                assertEquals(blockFrames * 4, midOut.remaining())

                sfxProc.queueInput(midOut)
                val finalOut = sfxProc.output
                assertEquals(blockFrames * 4, finalOut.remaining())
                totalOutBytes += finalOut.remaining()
            }
            assertEquals(20 * blockFrames * 4, totalOutBytes)
        } finally {
            spatialProc.release()
            sfxProc.release()
        }
    }
}
