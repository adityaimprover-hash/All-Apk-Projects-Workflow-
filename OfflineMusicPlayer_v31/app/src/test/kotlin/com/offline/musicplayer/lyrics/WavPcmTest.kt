package com.offline.musicplayer.lyrics

import com.offline.musicplayer.core.audio.whisper.WavPcm
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WavPcmTest {

    @Test
    fun decode_parsesMono16WavAndResamplesTo16k() {
        val samples = FloatArray(8000) { 0.5f }
        val wav = WavPcm.encodeMono16(samples, 8000)
        val decoded = WavPcm.decode(wav)
        assertNotNull(decoded)
        assertEquals(8000, decoded!!.sampleRate)
        assertEquals(8000, decoded.samples.size)

        val pcm = WavPcm.toWhisperPcm(wav)
        assertNotNull(pcm)
        assertEquals(16000, pcm!!.size) // 1 second @ 16 kHz
        assertTrue(pcm[0] > 0.4f)
    }

    @Test
    fun decode_keeps16kAudioUnchanged() {
        val samples = FloatArray(16000) { 0.25f }
        val wav = WavPcm.encodeMono16(samples, 16000)
        val pcm = WavPcm.toWhisperPcm(wav)!!
        assertEquals(16000, pcm.size)
        assertEquals(0.25f, pcm[0], 0.01f)
    }

    @Test
    fun decode_rejectsNonWavAndTooShort() {
        assertNull(WavPcm.decode(ByteArray(10)))
        assertNull(WavPcm.decode("not a wav file at all, definitely not a wav".toByteArray()))
        assertNull(WavPcm.toWhisperPcm(ByteArray(0)))
    }
}
