package com.offline.musicplayer.core.audio.spatial

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * Unified real-time Spatial Audio DSP backend that uses the native C++17 engine
 * (`libmusic_audio_engine.so`) via direct-buffer JNI when available, copies any non-direct
 * input buffer into a reusable direct staging buffer so native processing is never silently
 * skipped, and keeps [KotlinSpatialAudioDsp] synchronized as a true fallback if the `.so`
 * is unavailable (e.g., JVM host unit tests).
 */
class NativeSpatialAudioDsp {

    private var nativeHandle: Long = 0L
    private val kotlinFallback = KotlinSpatialAudioDsp()
    private var directScratchIn: ByteBuffer = ByteBuffer.allocateDirect(0).order(ByteOrder.nativeOrder())

    private val nativeCalls = AtomicLong(0L)
    private val kotlinFallbackCalls = AtomicLong(0L)

    val isNativeLibraryLoaded: Boolean
        get() = isNativeLibraryAvailable()

    val isUsingNativeEngine: Boolean
        get() = nativeHandle != 0L

    val nativeCallCount: Long
        get() = nativeCalls.get()

    val kotlinFallbackCallCount: Long
        get() = kotlinFallbackCalls.get()

    init {
        if (ensureNativeLoaded()) {
            nativeHandle = runCatching { nativeCreate() }.getOrDefault(0L)
        }
    }

    fun configure(sampleRateHz: Int) {
        kotlinFallback.configure(sampleRateHz)
        val handle = nativeHandle
        if (handle != 0L) {
            nativeConfigure(handle, sampleRateHz)
        }
    }

    fun reset() {
        kotlinFallback.resetState()
        val handle = nativeHandle
        if (handle != 0L) {
            nativeReset(handle)
        }
    }

    fun setParameters(config: SpatialAudioConfig, routeProfile: Int = KotlinSpatialAudioDsp.ROUTE_HEADPHONES) {
        val c = config.clamped()
        kotlinFallback.setParameters(c, routeProfile)
        val handle = nativeHandle
        if (handle != 0L) {
            nativeSetParameters(
                handle,
                c.enabled,
                c.spatialIntensity,
                c.stereoWidth,
                c.surroundDepth,
                c.bassEnhancement,
                c.crossfeed,
                c.azimuthDegrees,
                routeProfile
            )
        }
    }

    fun processFloatBuffer(
        inputBuffer: ByteBuffer,
        outputBuffer: ByteBuffer,
        frameCount: Int,
        inputChannels: Int
    ): Boolean {
        val handle = nativeHandle
        if (handle != 0L && outputBuffer.isDirect) {
            val inBytes = frameCount * inputChannels * 4
            val directIn = ensureDirectInput(inputBuffer, inBytes)
            nativeProcessFloat(
                handle,
                directIn,
                directIn.position(),
                outputBuffer,
                frameCount,
                inputChannels
            )
            outputBuffer.position(frameCount * 2 * 4)
            nativeCalls.incrementAndGet()
            return true
        } else {
            kotlinFallback.processFloatBuffer(inputBuffer, outputBuffer, frameCount, inputChannels)
            kotlinFallbackCalls.incrementAndGet()
            return false
        }
    }

    fun processPcm16Buffer(
        inputBuffer: ByteBuffer,
        outputBuffer: ByteBuffer,
        frameCount: Int,
        inputChannels: Int
    ): Boolean {
        val handle = nativeHandle
        if (handle != 0L && outputBuffer.isDirect) {
            val inBytes = frameCount * inputChannels * 2
            val directIn = ensureDirectInput(inputBuffer, inBytes)
            nativeProcessPcm16(
                handle,
                directIn,
                directIn.position(),
                outputBuffer,
                frameCount,
                inputChannels
            )
            outputBuffer.position(frameCount * 2 * 2)
            nativeCalls.incrementAndGet()
            return true
        } else {
            kotlinFallback.processPcm16Buffer(inputBuffer, outputBuffer, frameCount, inputChannels)
            kotlinFallbackCalls.incrementAndGet()
            return false
        }
    }

    private fun ensureDirectInput(src: ByteBuffer, byteCount: Int): ByteBuffer {
        if (src.isDirect) return src
        if (directScratchIn.capacity() < byteCount) {
            directScratchIn = ByteBuffer.allocateDirect(byteCount).order(ByteOrder.nativeOrder())
        }
        directScratchIn.clear()
        val dup = src.duplicate()
        dup.limit(dup.position() + byteCount)
        directScratchIn.put(dup)
        directScratchIn.flip()
        return directScratchIn
    }

    fun release() {
        val handle = nativeHandle
        nativeHandle = 0L
        if (handle != 0L) {
            runCatching { nativeDestroy(handle) }
        }
    }

    private external fun nativeCreate(): Long
    private external fun nativeDestroy(handle: Long)
    private external fun nativeConfigure(handle: Long, sampleRateHz: Int)
    private external fun nativeReset(handle: Long)
    private external fun nativeSetParameters(
        handle: Long,
        enabled: Boolean,
        spatialIntensity: Float,
        stereoWidth: Float,
        surroundDepth: Float,
        bassEnhancement: Float,
        crossfeed: Float,
        azimuthDegrees: Float,
        routeProfile: Int
    )

    private external fun nativeProcessFloat(
        handle: Long,
        inputBuffer: ByteBuffer,
        inputOffsetBytes: Int,
        outputBuffer: ByteBuffer,
        frameCount: Int,
        inputChannels: Int
    )

    private external fun nativeProcessPcm16(
        handle: Long,
        inputBuffer: ByteBuffer,
        inputOffsetBytes: Int,
        outputBuffer: ByteBuffer,
        frameCount: Int,
        inputChannels: Int
    )

    companion object {
        private val loadAttempted = AtomicBoolean(false)
        @Volatile
        private var nativeAvailable: Boolean = false

        fun isNativeLibraryAvailable(): Boolean {
            ensureNativeLoaded()
            return nativeAvailable
        }

        private fun ensureNativeLoaded(): Boolean {
            if (loadAttempted.compareAndSet(false, true)) {
                nativeAvailable = try {
                    System.loadLibrary("music_audio_engine")
                    true
                } catch (_: UnsatisfiedLinkError) {
                    false
                } catch (_: SecurityException) {
                    false
                }
            }
            return nativeAvailable
        }
    }
}
