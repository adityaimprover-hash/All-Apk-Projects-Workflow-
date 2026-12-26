package com.offline.musicplayer.core.audio.spatial

import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

@OptIn(UnstableApi::class)
class SpatialAudioSinkTest {

    private fun format(sampleRate: Int, channels: Int, encoding: Int): Format =
        Format.Builder()
            .setSampleMimeType(MimeTypes.AUDIO_RAW)
            .setSampleRate(sampleRate)
            .setChannelCount(channels)
            .setPcmEncoding(encoding)
            .build()

    private fun floatBuffer(vararg samples: Float): ByteBuffer {
        val bytes = ByteBuffer.allocateDirect(samples.size * 4).order(ByteOrder.LITTLE_ENDIAN)
        samples.forEach { bytes.putFloat(it) }
        bytes.position(0)
        return bytes
    }

    private fun shortBuffer(vararg samples: Short): ByteBuffer {
        val bytes = ByteBuffer.allocateDirect(samples.size * 2).order(ByteOrder.LITTLE_ENDIAN)
        samples.forEach { bytes.putShort(it) }
        bytes.position(0)
        return bytes
    }

    @Test
    fun configure_stereoFormat_isForwardedUnchanged() {
        val delegate = FakeAudioSink()
        val dsp = FakeSpatialDsp()
        val processor = SpatialPcmProcessor(InMemorySpatialAudioStore(), dsp)
        val sink = SpatialAudioSink(delegate, processor)

        sink.configure(format(48000, 2, C.ENCODING_PCM_FLOAT), 0, null)

        assertEquals(1, delegate.configureCalls)
        assertEquals(2, delegate.configuredFormat!!.channelCount)
        assertEquals(48000, delegate.configuredFormat!!.sampleRate)
        assertEquals(2, dsp.configuredChannels)
    }

    @Test
    fun configure_monoFormat_isUpgradedToStereoForTheDelegateSink() {
        val delegate = FakeAudioSink()
        val dsp = FakeSpatialDsp()
        val processor = SpatialPcmProcessor(InMemorySpatialAudioStore(), dsp)
        val sink = SpatialAudioSink(delegate, processor)

        sink.configure(format(44100, 1, C.ENCODING_PCM_16BIT), 0, null)

        assertEquals("mono source must be rendered as stereo", 2, delegate.configuredFormat!!.channelCount)
        assertEquals("engine is configured with the real (mono) input", 1, dsp.configuredChannels)
        assertEquals(44100, dsp.configuredSampleRate)
    }

    @Test
    fun handleBuffer_whenEnabled_sendsProcessedSamplesToTheDelegate() {
        val store = InMemorySpatialAudioStore()
        store.setEnabled(true)
        val delegate = FakeAudioSink()
        val dsp = FakeSpatialDsp(gain = 2f)
        val processor = SpatialPcmProcessor(store, dsp)
        val sink = SpatialAudioSink(delegate, processor)
        sink.configure(format(48000, 2, C.ENCODING_PCM_FLOAT), 0, null)

        val input = floatBuffer(0.1f, 0.2f, 0.3f, 0.4f)
        val done = sink.handleBuffer(input, 1000L, 0)

        assertTrue(done)
        assertEquals(1, dsp.processCalls)
        assertEquals(1, delegate.receivedInstances.size)
        val received = ByteBuffer.wrap(delegate.receivedBytes[0]).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer()
        assertEquals(0.2f, received.get(0), 1e-6f)
        assertEquals(0.4f, received.get(1), 1e-6f)
        assertEquals(0.6f, received.get(2), 1e-6f)
        assertEquals(0.8f, received.get(3), 1e-6f)
    }

    @Test
    fun handleBuffer_whenBypassed_passesTheOriginalBufferInstance() {
        val store = InMemorySpatialAudioStore() // disabled by default
        val delegate = FakeAudioSink()
        val dsp = FakeSpatialDsp(bypass = true)
        val processor = SpatialPcmProcessor(store, dsp)
        val sink = SpatialAudioSink(delegate, processor)
        sink.configure(format(48000, 2, C.ENCODING_PCM_FLOAT), 0, null)

        val input = floatBuffer(0.1f, 0.2f, 0.3f, 0.4f)
        val done = sink.handleBuffer(input, 0L, 0)

        assertTrue(done)
        assertSame("bypass must not copy or replace the sink buffer", input, delegate.receivedInstances[0])
    }

    @Test
    fun retry_afterPartialConsume_reusesTheSameProcessedBufferAndProcessesOnce() {
        val store = InMemorySpatialAudioStore()
        store.setEnabled(true)
        // Delegate only accepts 4 bytes per call -> several retries for a 16 byte buffer.
        val delegate = FakeAudioSink(maxBytesPerCall = 4)
        val dsp = FakeSpatialDsp(gain = 2f)
        val processor = SpatialPcmProcessor(store, dsp)
        val sink = SpatialAudioSink(delegate, processor)
        sink.configure(format(48000, 2, C.ENCODING_PCM_FLOAT), 0, null)

        val input = floatBuffer(0.1f, 0.2f, 0.3f, 0.4f)
        var calls = 0
        var done = false
        while (!done && calls < 10) {
            done = sink.handleBuffer(input, 0L, 0)
            calls++
        }

        assertTrue("buffer should be fully consumed after retries", done)
        assertEquals(4, calls)
        assertEquals("DSP must process the buffer exactly once", 1, dsp.processCalls)
        assertEquals("delegate must see a single buffer instance", 1, delegate.receivedInstances.size)
        assertEquals(16, delegate.receivedBytes[0].size)
    }

    @Test
    fun nextBuffer_afterCompleteDrain_isProcessedAgain() {
        val store = InMemorySpatialAudioStore()
        store.setEnabled(true)
        val delegate = FakeAudioSink()
        val dsp = FakeSpatialDsp(gain = 1f)
        val processor = SpatialPcmProcessor(store, dsp)
        val sink = SpatialAudioSink(delegate, processor)
        sink.configure(format(48000, 2, C.ENCODING_PCM_FLOAT), 0, null)

        assertTrue(sink.handleBuffer(floatBuffer(0.1f, 0.1f), 0L, 0))
        assertTrue(sink.handleBuffer(floatBuffer(0.2f, 0.2f), 1000L, 0))

        assertEquals(2, dsp.processCalls)
        assertEquals(2, delegate.receivedInstances.size)
        val second = ByteBuffer.wrap(delegate.receivedBytes[1]).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer()
        assertEquals(0.2f, second.get(0), 1e-6f)
    }

    @Test
    fun flush_clearsPendingBufferAndResetsTheEngine() {
        val store = InMemorySpatialAudioStore()
        store.setEnabled(true)
        val delegate = FakeAudioSink(maxBytesPerCall = 4)
        val dsp = FakeSpatialDsp(gain = 1f)
        val processor = SpatialPcmProcessor(store, dsp)
        val sink = SpatialAudioSink(delegate, processor)
        sink.configure(format(48000, 2, C.ENCODING_PCM_FLOAT), 0, null)

        // Partially drain the processed buffer so a pending buffer exists.
        assertTrue(!sink.handleBuffer(floatBuffer(0.1f, 0.2f, 0.3f, 0.4f), 0L, 0))
        assertEquals(1, dsp.processCalls)

        sink.flush()
        assertEquals(1, delegate.flushCalls)
        assertEquals(1, dsp.resetCalls)

        // After a flush the next buffer is processed afresh (no stale pending buffer).
        delegate.reset()
        delegate.maxBytesPerCall = Int.MAX_VALUE
        val fresh = floatBuffer(0.5f, 0.5f)
        assertTrue(sink.handleBuffer(fresh, 5000L, 0))
        assertEquals(2, dsp.processCalls)
        val afterFlush = ByteBuffer.wrap(delegate.receivedBytes[0]).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer()
        assertEquals(0.5f, afterFlush.get(0), 1e-6f)
        assertEquals(0.5f, afterFlush.get(1), 1e-6f)
    }

    @Test
    fun unsupportedFormat_isForwardedWithoutSpatialProcessing() {
        val store = InMemorySpatialAudioStore()
        store.setEnabled(true)
        val delegate = FakeAudioSink()
        val dsp = FakeSpatialDsp()
        val processor = SpatialPcmProcessor(store, dsp)
        val sink = SpatialAudioSink(delegate, processor)

        sink.configure(format(48000, 2, C.ENCODING_PCM_8BIT), 0, null)
        val input = shortBuffer(1, 2)
        assertTrue(sink.handleBuffer(input, 0L, 0))

        assertSame(input, delegate.receivedInstances[0])
        assertEquals(0, dsp.processCalls)
        assertEquals(2, delegate.configuredFormat!!.channelCount)
    }

    @Test
    fun monoSource_shortPcm_isProcessedAndUpmixedThroughTheSink() {
        val store = InMemorySpatialAudioStore()
        store.setEnabled(true)
        val delegate = FakeAudioSink()
        val dsp = FakeSpatialDsp(gain = 1f)
        val processor = SpatialPcmProcessor(store, dsp)
        val sink = SpatialAudioSink(delegate, processor)
        sink.configure(format(48000, 1, C.ENCODING_PCM_16BIT), 0, null)

        val input = shortBuffer(16384, -16384) // 2 mono frames
        assertTrue(sink.handleBuffer(input, 0L, 0))

        assertEquals(1, dsp.processCalls)
        assertEquals("2 mono frames -> 2 stereo frames", 2 * 2 * 2, delegate.receivedBytes[0].size)
        val out = ByteBuffer.wrap(delegate.receivedBytes[0]).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
        assertEquals(16384.toShort(), out.get(0))
        assertEquals(16384.toShort(), out.get(1))
    }
}
