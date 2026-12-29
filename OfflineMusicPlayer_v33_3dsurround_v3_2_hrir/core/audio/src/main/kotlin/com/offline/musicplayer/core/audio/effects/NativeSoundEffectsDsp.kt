package com.offline.musicplayer.core.audio.effects

import com.offline.musicplayer.core.audio.spatial.KotlinSpatialAudioDsp
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.min

class NativeSoundEffectsDsp {

    @Volatile private var nativeHandle: Long = 0L
    private val kotlinFallback = KotlinSoundEffectsDsp()
    private val directScratchIn: ByteBuffer = ByteBuffer.allocateDirect(DIRECT_SCRATCH_BYTES).order(ByteOrder.nativeOrder())
    private val directScratchOut: ByteBuffer = ByteBuffer.allocateDirect(DIRECT_SCRATCH_BYTES).order(ByteOrder.nativeOrder())

    private val nativeCalls = AtomicLong(0L)
    private val kotlinFallbackCalls = AtomicLong(0L)

    @Volatile var lastErrorOrFallbackReason: String? = null
        private set

    val isNativeLibraryLoaded: Boolean get() = isNativeLibraryAvailable()
    val isUsingNativeEngine: Boolean get() = nativeHandle != 0L
    val nativeCallCount: Long get() = nativeCalls.get()
    val kotlinFallbackCallCount: Long get() = kotlinFallbackCalls.get()

    init {
        if (ensureNativeLoaded()) {
            val result = runCatching { nativeCreate() }
            nativeHandle = result.getOrDefault(0L)
            if (nativeHandle == 0L) {
                lastErrorOrFallbackReason = result.exceptionOrNull()?.message
                    ?: "SoundEffects nativeCreate() returned 0; using Kotlin DSP fallback"
            }
        } else {
            lastErrorOrFallbackReason = loadErrorReason ?: "libmusic_audio_engine.so unavailable; using Kotlin DSP fallback"
        }
    }

    fun configure(sampleRateHz: Int) {
        kotlinFallback.configure(sampleRateHz)
        val handle = nativeHandle
        if (handle != 0L) nativeConfigure(handle, sampleRateHz)
    }

    fun reset() {
        kotlinFallback.resetState()
        val handle = nativeHandle
        if (handle != 0L) nativeReset(handle)
    }

    fun setParameters(
        config: SoundEffectsConfig,
        spatialAudioActive: Boolean = false,
        spatialAudioMode: Int = 0,
        routeProfile: Int = KotlinSpatialAudioDsp.ROUTE_UNKNOWN_SYSTEM
    ) {
        val c = config.clamped()
        kotlinFallback.setParameters(c, spatialAudioActive, spatialAudioMode, routeProfile)
        val handle = nativeHandle
        if (handle != 0L) {
            nativeSetParameters(
                handle, c.masterEnabled, c.abBypassDry,
                c.concertHallEnabled, c.concertHallIntensity, c.concertHallDecay, c.concertHallRoomSize, c.concertHallWetMix,
                c.studioRoomEnabled, c.studioRoomIntensity, c.studioRoomAmbience,
                c.tubeAmpEnabled, c.tubeAmpIntensity, c.tubeAmpWarmth,
                c.clarityEnabled, c.clarityIntensity, c.clarityPresence,
                c.bassBoostEnabled, c.bassBoostIntensity, c.bassBoostDepth,
                spatialAudioActive, spatialAudioMode, routeProfile
            )
        }
    }

    fun processFloatBuffer(inputBuffer: ByteBuffer, outputBuffer: ByteBuffer, frameCount: Int, inputChannels: Int): Boolean {
        if (frameCount <= 0 || (inputChannels != 1 && inputChannels != 2)) return isUsingNativeEngine
        val neededInBytes = frameCount * inputChannels * 4
        val neededOutBytes = frameCount * 2 * 4
        if (inputBuffer.remaining() < neededInBytes || outputBuffer.remaining() < neededOutBytes) {
            return isUsingNativeEngine
        }
        val handle = nativeHandle
        if (handle == 0L) {
            kotlinFallback.processFloatBuffer(inputBuffer, outputBuffer, frameCount, inputChannels)
            kotlinFallbackCalls.incrementAndGet()
            return false
        }
        val nativeOrder = ByteOrder.nativeOrder()
        if (inputBuffer.isDirect && outputBuffer.isDirect &&
            inputBuffer.order() == nativeOrder && outputBuffer.order() == nativeOrder
        ) {
            nativeProcessFloat(handle, inputBuffer, inputBuffer.position(), outputBuffer, outputBuffer.position(), frameCount, inputChannels)
            outputBuffer.position(outputBuffer.position() + neededOutBytes)
            nativeCalls.incrementAndGet()
            return true
        }
        val maxFramesPerChunk = DIRECT_SCRATCH_BYTES / (2 * 4)
        var inPos = inputBuffer.position(); var remaining = frameCount
        while (remaining > 0) {
            val chunk = min(remaining, maxFramesPerChunk)
            val inSamples = chunk * inputChannels; val outSamples = chunk * 2
            directScratchIn.clear(); for (s in 0 until inSamples) directScratchIn.putFloat(inputBuffer.getFloat(inPos + s * 4)); directScratchIn.flip()
            directScratchOut.clear(); nativeProcessFloat(handle, directScratchIn, 0, directScratchOut, 0, chunk, inputChannels)
            for (s in 0 until outSamples) outputBuffer.putFloat(directScratchOut.getFloat(s * 4))
            inPos += inSamples * 4; remaining -= chunk
        }
        nativeCalls.incrementAndGet()
        return true
    }

    fun processPcm16Buffer(inputBuffer: ByteBuffer, outputBuffer: ByteBuffer, frameCount: Int, inputChannels: Int): Boolean {
        if (frameCount <= 0 || (inputChannels != 1 && inputChannels != 2)) return isUsingNativeEngine
        val neededInBytes = frameCount * inputChannels * 2
        val neededOutBytes = frameCount * 2 * 2
        if (inputBuffer.remaining() < neededInBytes || outputBuffer.remaining() < neededOutBytes) {
            return isUsingNativeEngine
        }
        val handle = nativeHandle
        if (handle == 0L) {
            kotlinFallback.processPcm16Buffer(inputBuffer, outputBuffer, frameCount, inputChannels)
            kotlinFallbackCalls.incrementAndGet()
            return false
        }
        val nativeOrder = ByteOrder.nativeOrder()
        if (inputBuffer.isDirect && outputBuffer.isDirect &&
            inputBuffer.order() == nativeOrder && outputBuffer.order() == nativeOrder
        ) {
            nativeProcessPcm16(handle, inputBuffer, inputBuffer.position(), outputBuffer, outputBuffer.position(), frameCount, inputChannels)
            outputBuffer.position(outputBuffer.position() + neededOutBytes)
            nativeCalls.incrementAndGet()
            return true
        }
        val maxFramesPerChunk = DIRECT_SCRATCH_BYTES / (2 * 2)
        var inPos = inputBuffer.position(); var remaining = frameCount
        while (remaining > 0) {
            val chunk = min(remaining, maxFramesPerChunk)
            val inSamples = chunk * inputChannels; val outSamples = chunk * 2
            directScratchIn.clear(); for (s in 0 until inSamples) directScratchIn.putShort(inputBuffer.getShort(inPos + s * 2)); directScratchIn.flip()
            directScratchOut.clear(); nativeProcessPcm16(handle, directScratchIn, 0, directScratchOut, 0, chunk, inputChannels)
            for (s in 0 until outSamples) outputBuffer.putShort(directScratchOut.getShort(s * 2))
            inPos += inSamples * 2; remaining -= chunk
        }
        nativeCalls.incrementAndGet()
        return true
    }

    fun processPcm16ToFloatBuffer(inputBuffer: ByteBuffer, outputBuffer: ByteBuffer, frameCount: Int, inputChannels: Int): Boolean {
        if (frameCount <= 0 || (inputChannels != 1 && inputChannels != 2)) return isUsingNativeEngine
        val neededInBytes = frameCount * inputChannels * 2
        val neededOutBytes = frameCount * 2 * 4
        if (inputBuffer.remaining() < neededInBytes || outputBuffer.remaining() < neededOutBytes) {
            return isUsingNativeEngine
        }
        val handle = nativeHandle
        if (handle == 0L) {
            kotlinFallback.processPcm16ToFloatBuffer(inputBuffer, outputBuffer, frameCount, inputChannels)
            kotlinFallbackCalls.incrementAndGet()
            return false
        }
        val nativeOrder = ByteOrder.nativeOrder()
        if (inputBuffer.isDirect && outputBuffer.isDirect &&
            inputBuffer.order() == nativeOrder && outputBuffer.order() == nativeOrder
        ) {
            nativeProcessPcm16ToFloat(handle, inputBuffer, inputBuffer.position(), outputBuffer, outputBuffer.position(), frameCount, inputChannels)
            outputBuffer.position(outputBuffer.position() + neededOutBytes)
            nativeCalls.incrementAndGet()
            return true
        }
        val maxFramesPerChunk = DIRECT_SCRATCH_BYTES / (2 * 4)
        var inPos = inputBuffer.position(); var remaining = frameCount
        while (remaining > 0) {
            val chunk = min(remaining, maxFramesPerChunk)
            val inSamples = chunk * inputChannels; val outSamples = chunk * 2
            directScratchIn.clear(); for (s in 0 until inSamples) directScratchIn.putShort(inputBuffer.getShort(inPos + s * 2)); directScratchIn.flip()
            directScratchOut.clear(); nativeProcessPcm16ToFloat(handle, directScratchIn, 0, directScratchOut, 0, chunk, inputChannels)
            for (s in 0 until outSamples) outputBuffer.putFloat(directScratchOut.getFloat(s * 4))
            inPos += inSamples * 2; remaining -= chunk
        }
        nativeCalls.incrementAndGet()
        return true
    }

    fun processFloatToPcm16Buffer(inputBuffer: ByteBuffer, outputBuffer: ByteBuffer, frameCount: Int, inputChannels: Int): Boolean {
        if (frameCount <= 0 || (inputChannels != 1 && inputChannels != 2)) return isUsingNativeEngine
        val neededInBytes = frameCount * inputChannels * 4
        val neededOutBytes = frameCount * 2 * 2
        if (inputBuffer.remaining() < neededInBytes || outputBuffer.remaining() < neededOutBytes) {
            return isUsingNativeEngine
        }
        val handle = nativeHandle
        if (handle == 0L) {
            kotlinFallback.processFloatToPcm16Buffer(inputBuffer, outputBuffer, frameCount, inputChannels)
            kotlinFallbackCalls.incrementAndGet()
            return false
        }
        val nativeOrder = ByteOrder.nativeOrder()
        if (inputBuffer.isDirect && outputBuffer.isDirect &&
            inputBuffer.order() == nativeOrder && outputBuffer.order() == nativeOrder
        ) {
            nativeProcessFloatToPcm16(handle, inputBuffer, inputBuffer.position(), outputBuffer, outputBuffer.position(), frameCount, inputChannels)
            outputBuffer.position(outputBuffer.position() + neededOutBytes)
            nativeCalls.incrementAndGet()
            return true
        }
        val maxFramesPerChunk = DIRECT_SCRATCH_BYTES / (2 * 4)
        var inPos = inputBuffer.position(); var remaining = frameCount
        while (remaining > 0) {
            val chunk = min(remaining, maxFramesPerChunk)
            val inSamples = chunk * inputChannels; val outSamples = chunk * 2
            directScratchIn.clear(); for (s in 0 until inSamples) directScratchIn.putFloat(inputBuffer.getFloat(inPos + s * 4)); directScratchIn.flip()
            directScratchOut.clear(); nativeProcessFloatToPcm16(handle, directScratchIn, 0, directScratchOut, 0, chunk, inputChannels)
            for (s in 0 until outSamples) outputBuffer.putShort(directScratchOut.getShort(s * 2))
            inPos += inSamples * 4; remaining -= chunk
        }
        nativeCalls.incrementAndGet()
        return true
    }

    fun release() {
        val handle = nativeHandle; nativeHandle = 0L
        if (handle != 0L) runCatching { nativeDestroy(handle) }
    }

    private external fun nativeCreate(): Long
    private external fun nativeDestroy(handle: Long)
    private external fun nativeConfigure(handle: Long, sampleRateHz: Int)
    private external fun nativeReset(handle: Long)
    private external fun nativeSetParameters(
        handle: Long,
        masterEnabled: Boolean, abBypassDry: Boolean,
        concertHallEnabled: Boolean, concertHallIntensity: Float, concertHallDecay: Float, concertHallRoomSize: Float, concertHallWetMix: Float,
        studioRoomEnabled: Boolean, studioRoomIntensity: Float, studioRoomAmbience: Float,
        tubeAmpEnabled: Boolean, tubeAmpIntensity: Float, tubeAmpWarmth: Float,
        clarityEnabled: Boolean, clarityIntensity: Float, clarityPresence: Float,
        bassBoostEnabled: Boolean, bassBoostIntensity: Float, bassBoostDepth: Float,
        spatialAudioActive: Boolean, spatialAudioMode: Int, routeProfile: Int
    )
    private external fun nativeProcessFloat(handle: Long, inputBuffer: ByteBuffer, inputOffsetBytes: Int, outputBuffer: ByteBuffer, outputOffsetBytes: Int, frameCount: Int, inputChannels: Int)
    private external fun nativeProcessPcm16(handle: Long, inputBuffer: ByteBuffer, inputOffsetBytes: Int, outputBuffer: ByteBuffer, outputOffsetBytes: Int, frameCount: Int, inputChannels: Int)
    private external fun nativeProcessPcm16ToFloat(handle: Long, inputBuffer: ByteBuffer, inputOffsetBytes: Int, outputBuffer: ByteBuffer, outputOffsetBytes: Int, frameCount: Int, inputChannels: Int)
    private external fun nativeProcessFloatToPcm16(handle: Long, inputBuffer: ByteBuffer, inputOffsetBytes: Int, outputBuffer: ByteBuffer, outputOffsetBytes: Int, frameCount: Int, inputChannels: Int)

    companion object {
        private const val DIRECT_SCRATCH_BYTES = 16 * 1024
        private val loadAttempted = AtomicBoolean(false)
        @Volatile private var nativeAvailable: Boolean = false
        @Volatile private var loadErrorReason: String? = null

        fun isNativeLibraryAvailable(): Boolean { ensureNativeLoaded(); return nativeAvailable }
        fun getLoadErrorReason(): String? { ensureNativeLoaded(); return loadErrorReason }

        private fun ensureNativeLoaded(): Boolean {
            if (loadAttempted.compareAndSet(false, true)) {
                nativeAvailable = try {
                    System.loadLibrary("music_audio_engine"); loadErrorReason = null; true
                } catch (e: UnsatisfiedLinkError) {
                    loadErrorReason = e.message ?: "UnsatisfiedLinkError loading libmusic_audio_engine.so"; false
                } catch (e: SecurityException) {
                    loadErrorReason = e.message ?: "SecurityException loading libmusic_audio_engine.so"; false
                }
            }
            return nativeAvailable
        }
    }
}
