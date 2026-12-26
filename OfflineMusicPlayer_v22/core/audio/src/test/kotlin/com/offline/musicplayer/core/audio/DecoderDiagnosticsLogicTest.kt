package com.offline.musicplayer.core.audio

import com.offline.musicplayer.core.audio.decoder.DecoderAvailabilityReport
import com.offline.musicplayer.core.audio.decoder.DecoderDiagnostics
import com.offline.musicplayer.core.audio.decoder.DiagnosticTestStatus
import com.offline.musicplayer.core.audio.decoder.NativeFormatCapability
import com.offline.musicplayer.core.audio.decoder.NativeLibraryStatus
import com.offline.musicplayer.core.audio.decoder.SoundFontLoadStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.sin

class DecoderDiagnosticsLogicTest {

    @Test
    fun registeredDecodersStartAsNotTestedAndNeverPassedWithoutRealExecution() {
        val fakeAvailability = DecoderAvailabilityReport(
            devicePrimaryAbi = "arm64-v8a",
            supportedAbis = listOf("arm64-v8a"),
            audioEngineLibStatus = NativeLibraryStatus("libmusic_audio_engine.so", true, null),
            ffmpegAvailable = true,
            ffmpegVersion = "7.1",
            ffmpegInitError = null,
            midiEngineAvailable = true,
            soundFontStatus = SoundFontLoadStatus("soundfont/gm_compact.sf2", true, 55910L, true, true, 129, null),
            soundFontAssetValid = true,
            silentSystemFallbackEnabled = false,
            formatCapabilities = DecoderDiagnostics.TARGET_FORMATS
                .filterNot { it.isMidi }
                .map {
                    NativeFormatCapability(
                        formatId = it.formatId,
                        demuxerName = it.expectedDemuxer,
                        demuxerAvailable = true,
                        codecName = it.expectedDecoder,
                        decoderAvailable = true
                    )
                }
        )

        val entries = DecoderDiagnostics.buildInitialFormatResults(
            availability = fakeAvailability,
            bundledAssetFiles = setOf("sample.wav", "sample.aiff", "sample.mid")
        )

        assertEquals(DecoderDiagnostics.TARGET_FORMATS.size, entries.size)
        entries.forEach { entry ->
            assertTrue("Expected decoder registered for ${entry.spec.formatId}", entry.decoderAvailable)
            assertEquals(
                "Registered decoder must remain NOT_TESTED until real decoding test executes",
                DiagnosticTestStatus.NOT_TESTED,
                entry.testStatus
            )
        }
    }

    @Test
    fun computePcmRmsDetectsSignalFor16BitAnd32BitFloat() {
        val sampleCount = 1000
        val pcm16 = ByteBuffer.allocate(sampleCount * 2).order(ByteOrder.LITTLE_ENDIAN)
        val pcmFloat = ByteBuffer.allocate(sampleCount * 4).order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until sampleCount) {
            val s = 0.5 * sin(2.0 * Math.PI * i / 50.0)
            pcm16.putShort((s * 32767.0).toInt().toShort())
            pcmFloat.putFloat(s.toFloat())
        }

        val rms16 = DecoderDiagnostics.computePcmRms(pcm16.array(), pcm16.array().size, isFloat = false)
        val rmsFloat = DecoderDiagnostics.computePcmRms(pcmFloat.array(), pcmFloat.array().size, isFloat = true)
        val rmsSilent = DecoderDiagnostics.computePcmRms(ByteArray(1000), 1000, isFloat = false)

        assertTrue("Expected ~0.353 RMS for 16-bit sine, got $rms16", rms16 in 0.30..0.40)
        assertTrue("Expected ~0.353 RMS for 32-bit float sine, got $rmsFloat", rmsFloat in 0.30..0.40)
        assertEquals(0.0, rmsSilent, 0.0001)
    }
}
