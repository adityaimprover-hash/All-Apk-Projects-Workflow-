package com.offline.musicplayer.core.audio

import android.content.Context
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.offline.musicplayer.core.audio.spatial.HrirDatasetStatus
import com.offline.musicplayer.core.audio.spatial.HrirProvenance
import com.offline.musicplayer.core.audio.spatial.KotlinSpatialAudioDsp
import com.offline.musicplayer.core.audio.spatial.MeasuredHrirLoader
import com.offline.musicplayer.core.audio.spatial.NativeSpatialAudioDsp
import com.offline.musicplayer.core.audio.spatial.SpatialAudioConfig
import com.offline.musicplayer.core.audio.spatial.SpatialAudioMode
import com.offline.musicplayer.core.audio.spatial.SpatialAudioProcessor
import com.offline.musicplayer.core.audio.spatial.SpatialOutputRoute
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

/**
 * Real Android runtime verification of the bundled SADIE II measured HRIR dataset (`OMPH` v1).
 *
 * Strictly separated from synthetic HRIR tests:
 *  - Uses `assumeTrue` when actual measured `.omph` assets are not bundled so this test is
 *    reported as SKIPPED (never falsely PASSED!) without genuine measured files.
 *  - When bundled (e.g., via `./scripts/fetch_sadie2_hrtf.sh` or CI), verifies actual file
 *    integrity, license attribution, 7 independent virtual positions (distinct L != R ears),
 *    native C++17 UPOLS FFT loading & processing at 44.1 kHz and 48 kHz (mono & stereo),
 *    and separate Kotlin fallback execution.
 */
@RunWith(AndroidJUnit4::class)
class MeasuredHrirRuntimeInstrumentationTest {

    @Test
    fun bundledMeasuredSadie2Hrir_loadsVerifiesAllSevenPositionsAndProcessesAudioAt44100And48000Hz() {
        val context: Context = ApplicationProvider.getApplicationContext()
        MeasuredHrirLoader.clearCache()

        for (sr in listOf(44100, 48000)) {
            val attempt = MeasuredHrirLoader.loadLicensedAssetForSampleRate(context, sr)
            assumeTrue(
                "Actual measured SADIE II .omph asset not bundled for $sr Hz (${attempt.detail}); skipping measured test rather than faking a pass.",
                attempt.status == HrirDatasetStatus.LOADED && attempt.dataset?.provenance == HrirProvenance.MEASURED_HRTF
            )

            val ds = attempt.dataset
            assertNotNull(ds)
            ds!!
            assertEquals(HrirProvenance.MEASURED_HRTF, ds.provenance)
            assertTrue("Expected multi-position OMPH pack", ds.isMultiPositionPack)
            assertEquals("Expected 7 virtual speaker positions", 7, ds.positionCount)
            assertTrue("Expected 128..256 taps", ds.tapCount in 128..256)
            assertEquals(sr, ds.sampleRateHz)

            // Verify every off-center virtual position has genuinely independent Left-ear vs Right-ear HRIRs
            for (pos in 0 until ds.positionCount) {
                var eL = 0.0; var eR = 0.0; var lrDiff = 0.0
                for (k in 0 until ds.tapCount) {
                    val l = ds.leftTaps[pos * ds.tapCount + k]
                    val r = ds.rightTaps[pos * ds.tapCount + k]
                    assertTrue(l.isFinite() && r.isFinite())
                    eL += l * l; eR += r * r
                    lrDiff += (l - r) * (l - r)
                }
                assertTrue("Position $pos must have non-zero ear energy", eL > 1e-6 && eR > 1e-6)
                if (pos != 0) {
                    assertTrue("Off-center position $pos must have independent L != R ear HRIRs", lrDiff > 1e-5)
                }
            }

            // 1. Verify Native C++17 engine actually loads & activates the measured 7-pos UPOLS bank
            val nativeDsp = NativeSpatialAudioDsp()
            assertTrue("libmusic_audio_engine.so must be loaded on Android target", nativeDsp.isUsingNativeEngine)
            val processor = SpatialAudioProcessor(
                dsp = nativeDsp,
                connectToGlobalBridge = false,
                appContext = context
            )
            try {
                processor.updateParametersDirectly(
                    SpatialAudioConfig.fromModeDefaults(SpatialAudioMode.SURROUND_3D, enabled = true),
                    SpatialOutputRoute.WIRED_HEADPHONES.profileId
                )

                for (inChannels in listOf(1, 2)) {
                    val fmt = processor.configure(AudioFormat(sr, inChannels, C.ENCODING_PCM_16BIT))
                    assertEquals(sr, fmt.sampleRate)
                    assertEquals(2, fmt.channelCount)
                    assertTrue("Native DSP must report hasMeasuredHrir=true after configuring $sr Hz", nativeDsp.hasMeasuredHrir)
                    assertEquals(HrirProvenance.MEASURED_HRTF, nativeDsp.hrirProvenance)
                    assertEquals(7, nativeDsp.binauralPositionCount)
                    assertEquals(ds.tapCount, nativeDsp.binauralTapCount)
                    processor.flush()

                    val frames = 1024
                    val inBuf = ByteBuffer.allocateDirect(frames * inChannels * 2).order(ByteOrder.nativeOrder())
                    for (i in 0 until frames) {
                        val sL = (18000.0 * sin(2.0 * PI * 740.0 * i / sr)).toInt().toShort()
                        val sR = (11000.0 * sin(2.0 * PI * 1240.0 * i / sr)).toInt().toShort()
                        inBuf.putShort(sL)
                        if (inChannels == 2) inBuf.putShort(sR)
                    }
                    inBuf.flip()
                    processor.queueInput(inBuf)
                    val outBuf = processor.output
                    assertEquals(frames * 4, outBuf.remaining())
                    assertFalse(inBuf.hasRemaining())

                    var maxAbs = 0
                    var lrEnergyDiff = 0.0
                    for (i in 0 until frames) {
                        val l = outBuf.getShort(i * 4).toInt()
                        val r = outBuf.getShort(i * 4 + 2).toInt()
                        maxAbs = maxOf(maxAbs, abs(l), abs(r))
                        val d = (l - r).toDouble()
                        lrEnergyDiff += d * d
                    }
                    assertTrue("Measured binaural output must be non-silent & stereo-separated", lrEnergyDiff > 1e5)
                    assertTrue("Measured binaural output must stay below clipping (max=$maxAbs)", maxAbs <= 32767)
                }
            } finally {
                processor.release()
            }

            // 2. Separately verify Kotlin fallback runs cleanly on identical stimulus (parametric fallback path)
            val kotlinDsp = KotlinSpatialAudioDsp().apply {
                configure(sr)
                setParameters(
                    SpatialAudioConfig.fromModeDefaults(SpatialAudioMode.SURROUND_3D, enabled = true),
                    SpatialOutputRoute.WIRED_HEADPHONES.profileId
                )
                resetState()
            }
            val frames = 1024
            val fIn = FloatArray(frames * 2) { idx ->
                val i = idx / 2
                if (idx % 2 == 0) (0.45 * sin(2.0 * PI * 740.0 * i / sr)).toFloat()
                else (0.28 * sin(2.0 * PI * 1240.0 * i / sr)).toFloat()
            }
            val fOut = FloatArray(frames * 2)
            kotlinDsp.processFloatArray(fIn, fOut, frames, 2)
            assertTrue("Kotlin fallback output must remain finite & peak-safe", fOut.all { it.isFinite() && abs(it) <= 0.967f })
        }
    }
}
