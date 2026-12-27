package com.offline.musicplayer.core.audio.spatial

import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

@OptIn(UnstableApi::class)
class SpatialPcmProcessorTest {

    private fun stereoFloatBuffer(samples: FloatArray): ByteBuffer {
        val bytes = ByteBuffer.allocateDirect(samples.size * 4).order(ByteOrder.LITTLE_ENDIAN)
        samples.forEach { bytes.putFloat(it) }
        bytes.position(0)
        return bytes
    }

    private fun stereo16Buffer(samples: ShortArray): ByteBuffer {
        val bytes = ByteBuffer.allocateDirect(samples.size * 2).order(ByteOrder.LITTLE_ENDIAN)
        samples.forEach { bytes.putShort(it) }
        bytes.position(0)
        return bytes
    }

    @Test
    fun configure_pushesFormatToEngine() {
        val dsp = FakeSpatialDsp()
        val processor = SpatialPcmProcessor(InMemorySpatialAudioStore(), dsp)

        assertTrue(processor.configure(44100, 2, C.ENCODING_PCM_16BIT))
        assertTrue(processor.isSupported)
        assertEquals(1, dsp.configureCalls)
        assertEquals(44100, dsp.configuredSampleRate)
        assertEquals(2, dsp.configuredChannels)
    }

    @Test
    fun unsupportedFormat_isPassedThroughUntouched() {
        val dsp = FakeSpatialDsp()
        val processor = SpatialPcmProcessor(InMemorySpatialAudioStore(), dsp)

        assertFalse("8-bit PCM is not supported by the spatial path", processor.configure(48000, 2, C.ENCODING_PCM_8BIT))
        assertEquals(0, dsp.configureCalls)

        val input = stereo16Buffer(shortArrayOf(1, 2, 3, 4))
        val out = processor.process(input)
        assertSame(input, out)
        assertEquals(0, dsp.processCalls)
    }

    @Test
    fun unsupportedChannelCountOrSampleRate_isPassedThrough() {
        val dsp = FakeSpatialDsp()
        val processor = SpatialPcmProcessor(InMemorySpatialAudioStore(), dsp)

        assertFalse(processor.configure(48000, 6, C.ENCODING_PCM_16BIT))
        assertFalse(processor.configure(4000, 2, C.ENCODING_PCM_16BIT))
        assertEquals(0, dsp.configureCalls)
    }

    @Test
    fun disabledEngine_returnsTheSameBufferInstanceWithoutCopy() {
        val store = InMemorySpatialAudioStore()
        val dsp = FakeSpatialDsp(bypass = true)
        val processor = SpatialPcmProcessor(store, dsp)
        processor.configure(48000, 2, C.ENCODING_PCM_FLOAT)

        val input = stereoFloatBuffer(floatArrayOf(0.1f, -0.1f, 0.2f, -0.2f))
        val out = processor.process(input)

        assertSame("Bypassed engine must hand the original buffer back", input, out)
        assertEquals(1, dsp.processCalls)
        assertEquals(0L, processor.processedFrames)
        assertEquals(2L, processor.bypassedFrames)
    }

    @Test
    fun floatStereo_isProcessedThroughEngineAndConvertedBack() {
        val store = InMemorySpatialAudioStore()
        val dsp = FakeSpatialDsp(gain = 2f)
        val processor = SpatialPcmProcessor(store, dsp)
        processor.configure(48000, 2, C.ENCODING_PCM_FLOAT)

        val input = stereoFloatBuffer(floatArrayOf(0.1f, -0.2f, 0.3f, -0.4f))
        val out = processor.process(input)

        assertEquals("output encoding must stay float32", 4 * 4, out.remaining())
        val floats = out.order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer()
        assertEquals(0.2f, floats.get(0), 1e-6f)
        assertEquals(-0.4f, floats.get(1), 1e-6f)
        assertEquals(0.6f, floats.get(2), 1e-6f)
        assertEquals(-0.8f, floats.get(3), 1e-6f)
        assertEquals(2, dsp.lastFrames)
        assertEquals(2L, processor.processedFrames)
    }

    @Test
    fun pcm16Stereo_isConvertedToFloatProcessedAndConvertedBack() {
        val store = InMemorySpatialAudioStore()
        val dsp = FakeSpatialDsp(gain = 1f)
        val processor = SpatialPcmProcessor(store, dsp)
        processor.configure(48000, 2, C.ENCODING_PCM_16BIT)

        val input = stereo16Buffer(shortArrayOf(16384, -16384, 8192, -8192))
        val out = processor.process(input)

        assertEquals("output encoding must stay 16-bit", 4 * 2, out.remaining())
        val shorts = out.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
        assertEquals(16384.toShort(), shorts.get(0))
        assertEquals((-16384).toShort(), shorts.get(1))
        assertEquals(8192.toShort(), shorts.get(2))
        assertEquals((-8192).toShort(), shorts.get(3))
    }

    @Test
    fun pcm16Output_isClampedToValidRange() {
        val store = InMemorySpatialAudioStore()
        val dsp = FakeSpatialDsp(gain = 4f)
        val processor = SpatialPcmProcessor(store, dsp)
        processor.configure(48000, 2, C.ENCODING_PCM_16BIT)

        val input = stereo16Buffer(shortArrayOf(30000, -30000))
        val out = processor.process(input)
        val shorts = out.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
        assertEquals(32767.toShort(), shorts.get(0))
        assertEquals((-32768).toShort(), shorts.get(1))
    }

    @Test
    fun monoInput_isUpmixedToStereoOutput() {
        val store = InMemorySpatialAudioStore()
        val dsp = FakeSpatialDsp(gain = 1f)
        val processor = SpatialPcmProcessor(store, dsp)
        processor.configure(48000, 1, C.ENCODING_PCM_16BIT)

        val input = stereo16Buffer(shortArrayOf(1000, -1000, 2000)) // 3 mono frames
        val out = processor.process(input)

        assertEquals(3 * 2 * 2, out.remaining())
        assertEquals(1, dsp.configuredChannels)
        assertEquals(3, dsp.lastFrames)
        val shorts = out.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
        assertEquals(shorts.get(0), shorts.get(1)) // frame 0 duplicated to L and R
        assertEquals(shorts.get(2), shorts.get(3))
    }

    @Test
    fun parameterChanges_arePushedToTheEngineOnTheNextBuffer() {
        val store = InMemorySpatialAudioStore()
        val dsp = FakeSpatialDsp()
        val processor = SpatialPcmProcessor(store, dsp)
        processor.configure(48000, 2, C.ENCODING_PCM_FLOAT)

        val input = stereoFloatBuffer(floatArrayOf(0.1f, 0.1f))
        processor.process(input)
        assertEquals(1, dsp.setParamsCalls)
        assertFalse(dsp.lastParams!!.enabled)

        store.setEnabled(true)
        store.setParam(SpatialParam.BASS_ENHANCE, 0.75f)
        processor.process(input)

        assertEquals(2, dsp.setParamsCalls)
        assertTrue(dsp.lastParams!!.enabled)
        assertEquals(0.75f, dsp.lastParams!!.bassEnhance, 0f)

        // Unchanged parameters must not be pushed again.
        processor.process(input)
        assertEquals(2, dsp.setParamsCalls)
    }

    @Test
    fun everySliderValueReachesTheEngine() {
        val store = InMemorySpatialAudioStore()
        val dsp = FakeSpatialDsp()
        val processor = SpatialPcmProcessor(store, dsp)
        processor.configure(48000, 2, C.ENCODING_PCM_FLOAT)
        val input = stereoFloatBuffer(floatArrayOf(0.1f, 0.1f))

        store.setEnabled(true)
        SpatialParam.entries.forEachIndexed { index, param ->
            val value = if (param == SpatialParam.AZIMUTH) -45f else 0.1f + index * 0.1f
            store.setParam(param, value)
            processor.process(input)
            assertEquals("value for $param did not reach the engine", value, dsp.lastParams!!.valueOf(param), 0f)
        }
    }

    @Test
    fun flush_resetsEngineDelayStateButKeepsParameters() {
        val store = InMemorySpatialAudioStore()
        val dsp = FakeSpatialDsp()
        val processor = SpatialPcmProcessor(store, dsp)
        processor.configure(48000, 2, C.ENCODING_PCM_FLOAT)
        store.setEnabled(true)
        val input = stereoFloatBuffer(floatArrayOf(0.1f, 0.1f))
        processor.process(input)

        processor.flush()
        assertEquals(1, dsp.resetCalls)

        processor.process(input)
        assertEquals("params are re-applied after flush", 2, dsp.setParamsCalls)
        assertTrue(dsp.lastParams!!.enabled)
    }

    @Test
    fun partialFrameTail_isNotProcessed() {
        val dsp = FakeSpatialDsp()
        val processor = SpatialPcmProcessor(InMemorySpatialAudioStore(), dsp)
        processor.configure(48000, 2, C.ENCODING_PCM_16BIT)

        val input = ByteBuffer.allocateDirect(3).order(ByteOrder.LITTLE_ENDIAN)
        input.position(0)
        val out = processor.process(input)
        assertSame(input, out)
        assertEquals(0, dsp.processCalls)
    }

    @Test
    fun nullEngine_neverClaimsSupport() {
        val processor = SpatialPcmProcessor(InMemorySpatialAudioStore(), null)
        assertFalse(processor.configure(48000, 2, C.ENCODING_PCM_FLOAT))
        assertFalse(processor.isSupported)
        val input = stereoFloatBuffer(floatArrayOf(0.1f, 0.1f))
        assertSame(input, processor.process(input))
    }
}
