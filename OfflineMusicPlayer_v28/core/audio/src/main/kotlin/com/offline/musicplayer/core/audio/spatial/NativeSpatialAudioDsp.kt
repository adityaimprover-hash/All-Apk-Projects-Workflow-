package com.offline.musicplayer.core.audio.spatial

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * Unified V26 Spatial Audio DSP backend using the native C++17 engine (`libmusic_audio_engine.so`)
 * via DirectByteBuffer JNI, with transparent direct staging for non-direct buffers and a 1:1
 * synchronized [KotlinSpatialAudioDsp] fallback if native loading fails.
 */
class NativeSpatialAudioDsp {

    private var nativeHandle: Long = 0L
    private val kotlinFallback = KotlinSpatialAudioDsp()
    private var directScratchIn: ByteBuffer = ByteBuffer.allocateDirect(0).order(ByteOrder.nativeOrder())

    private val nativeCalls = AtomicLong(0L)
    private val kotlinFallbackCalls = AtomicLong(0L)

    @Volatile
    var lastErrorOrFallbackReason: String? = null
        private set

    @Volatile
    var hasMeasuredHrir: Boolean = false
        private set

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
            val result = runCatching { nativeCreate() }
            nativeHandle = result.getOrDefault(0L)
            if (nativeHandle == 0L) {
                lastErrorOrFallbackReason = result.exceptionOrNull()?.message
                    ?: "nativeCreate() returned null handle; using Kotlin DSP fallback"
            }
        } else {
            lastErrorOrFallbackReason = loadErrorReason ?: "libmusic_audio_engine.so unavailable; using Kotlin DSP fallback"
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

    fun setParameters(config: SpatialAudioConfig, routeProfile: Int = KotlinSpatialAudioDsp.ROUTE_UNKNOWN_SYSTEM) {
        val c = config.clamped()
        kotlinFallback.setParameters(c, routeProfile)
        val handle = nativeHandle
        if (handle != 0L) {
            nativeSetParameters(
                handle,
                c.enabled,
                c.mode.modeId,
                c.spatialIntensity,
                c.stereoWidth,
                c.surroundDepth,
                c.frontRearPosition,
                c.roomSize,
                c.earlyReflection,
                c.bassEnhancement,
                c.crossfeed,
                routeProfile
            )
        }
    }

    fun loadMeasuredHrir(leftIr: FloatArray?, rightIr: FloatArray?): Boolean {
        val fallbackLoaded = kotlinFallback.loadMeasuredHrir(leftIr, rightIr)
        val handle = nativeHandle
        hasMeasuredHrir = if (handle != 0L) {
            runCatching { nativeLoadMeasuredHrir(handle, leftIr, rightIr) }.getOrDefault(false)
        } else {
            fallbackLoaded
        }
        return hasMeasuredHrir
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
            if (handle != 0L && !outputBuffer.isDirect) {
                lastErrorOrFallbackReason = "Non-direct output ByteBuffer; processed via Kotlin DSP fallback"
            }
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
            if (handle != 0L && !outputBuffer.isDirect) {
                lastErrorOrFallbackReason = "Non-direct PCM16 output ByteBuffer; processed via Kotlin DSP fallback"
            }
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
        mode: Int,
        spatialIntensity: Float,
        stereoWidth: Float,
        surroundDepth: Float,
        frontRearPosition: Float,
        roomSize: Float,
        earlyReflection: Float,
        bassEnhancement: Float,
        crossfeed: Float,
        routeProfile: Int
    )

    private external fun nativeLoadMeasuredHrir(
        handle: Long,
        leftIr: FloatArray?,
        rightIr: FloatArray?
    ): Boolean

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
        @Volatile
        private var loadErrorReason: String? = null

        fun isNativeLibraryAvailable(): Boolean {
            ensureNativeLoaded()
            return nativeAvailable
        }

        fun getLoadErrorReason(): String? {
            ensureNativeLoaded()
            return loadErrorReason
        }

        private fun ensureNativeLoaded(): Boolean {
            if (loadAttempted.compareAndSet(false, true)) {
                nativeAvailable = try {
                    System.loadLibrary("music_audio_engine")
                    loadErrorReason = null
                    true
                } catch (e: UnsatisfiedLinkError) {
                    loadErrorReason = e.message ?: "UnsatisfiedLinkError loading libmusic_audio_engine.so"
                    false
                } catch (e: SecurityException) {
                    loadErrorReason = e.message ?: "SecurityException loading libmusic_audio_engine.so"
                    false
                }
            }
            return nativeAvailable
        }
    }
}
