package com.offline.musicplayer.core.audio

import androidx.media3.common.PlaybackException
import com.offline.musicplayer.core.audio.decoder.NativeDecoderUnavailableException
import com.offline.musicplayer.core.audio.decoder.UnsupportedAudioCodecException
import com.offline.musicplayer.core.audio.engine.IndependentAudioDataSource
import com.offline.musicplayer.core.audio.engine.PlaybackErrorBus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class PlaybackErrorMappingTest {

    @Test
    fun wavHeaderEncodesFloatFormatAndOriginalSampleRateAccurately() {
        val header = IndependentAudioDataSource.buildWavHeader(
            sampleRate = 96000,
            channels = 2,
            isFloat = true,
            pcmDataBytes = 96000L * 2L * 4L
        )
        assertEquals(44, header.size)
        val bb = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN)
        val riff = ByteArray(4).also { bb.get(it) }.toString(Charsets.US_ASCII)
        assertEquals("RIFF", riff)
        bb.position(20)
        assertEquals(3.toShort(), bb.short) // WAVE_FORMAT_IEEE_FLOAT
        assertEquals(2.toShort(), bb.short) // Stereo
        assertEquals(96000, bb.int)         // Original 96kHz preserved
        bb.position(34)
        assertEquals(32.toShort(), bb.short) // 32-bit float
    }

    @Test
    fun nativeDecoderUnavailableIsReportedDistinctlyWithoutSilentFallback() {
        val cause = NativeDecoderUnavailableException(
            "Independent FFmpeg 7.1 native decoder is unavailable."
        )
        val ex = PlaybackException(
            "Native engine missing",
            cause,
            PlaybackException.ERROR_CODE_IO_UNSPECIFIED
        )
        val mapped = PlaybackErrorBus.mapPlaybackException(ex, "file:///music/test.flac")
        assertEquals("NATIVE_DECODER_UNAVAILABLE", mapped.errorCode)
        assertTrue(mapped.message.contains("unavailable"))
    }

    @Test
    fun unsupportedCodecErrorMapsToClearUserMessage() {
        val cause = UnsupportedAudioCodecException("Unsupported or corrupt audio codec: APE broken header")
        val ex = PlaybackException(
            "Decoder failure",
            cause,
            PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED
        )
        val mapped = PlaybackErrorBus.mapPlaybackException(ex, "file:///music/broken.ape")
        assertTrue(mapped.message.contains("APE broken header"))
        assertEquals("file:///music/broken.ape", mapped.mediaUri)
    }
}
