package com.offline.musicplayer.core.audio.spatial

import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Unified real-time Spatial Audio DSP backend that uses the native C++17 engine
 * (`libmusic_audio_engine.so`) via direct-buffer JNI when available, and seamlessly falls back
 * to [KotlinSpatialAudioDsp] in JVM unit tests or environments without the native `.so`.
 */
class NativeSpatialAudioDsp {

    private var nativeHandle: Long = 0L
    private val kotlinFallback = KotlinSpatialAudioDsp()

    val isUsingNativeEngine: Boolean
        get() = nativeHandle != 0L

    init {
        if (ensureNativeLoaded()) {
            nativeHandle = runCatching { nativeCreate() }.getOrDefault(0L)
        }
    }

    fun configure(sampleRateHz: Int) {
        val handle = nativeHandle
        if (handle != 0L) {
            nativeConfigure(handle, sampleRateHz)
        } else {
            kotlinFallback.configure(sampleRateHz)
        }
    }

    fun reset() {
        val handle = nativeHandle
        if (handle != 0L) {
            nativeReset(handle)
        } else {
            kotlinFallback.resetState()
        }
    }

    fun setParameters(config: SpatialAudioConfig) {
        val c = config.clamped()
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
                c.azimuthDegrees
            )
        } else {
            kotlinFallback.setParameters(c)
        }
    }

    fun processFloatBuffer(
        inputBuffer: ByteBuffer,
        outputBuffer: ByteBuffer,
        frameCount: Int,
        inputChannels: Int
    ) {
        val handle = nativeHandle
        if (handle != 0L && inputBuffer.isDirect && outputBuffer.isDirect) {
            nativeProcessFloat(
                handle,
                inputBuffer,
                inputBuffer.position(),
                outputBuffer,
                frameCount,
                inputChannels
            )
            outputBuffer.position(frameCount * 2 * 4)
        } else {
            kotlinFallback.processFloatBuffer(inputBuffer, outputBuffer, frameCount, inputChannels)
        }
    }

    fun processPcm16Buffer(
        inputBuffer: ByteBuffer,
        outputBuffer: ByteBuffer,
        frameCount: Int,
        inputChannels: Int
    ) {
        val handle = nativeHandle
        if (handle != 0L && inputBuffer.isDirect && outputBuffer.isDirect) {
            nativeProcessPcm16(
                handle,
                inputBuffer,
                inputBuffer.position(),
                outputBuffer,
                frameCount,
                inputChannels
            )
            outputBuffer.position(frameCount * 2 * 2)
        } else {
            kotlinFallback.processPcm16Buffer(inputBuffer, outputBuffer, frameCount, inputChannels)
        }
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
        azimuthDegrees: Float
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
