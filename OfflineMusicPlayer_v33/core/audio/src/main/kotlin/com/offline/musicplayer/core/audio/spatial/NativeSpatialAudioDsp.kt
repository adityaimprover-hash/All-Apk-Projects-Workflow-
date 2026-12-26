package com.offline.musicplayer.core.audio.spatial

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.min

/**
 * Unified V31 Spatial Audio DSP backend using the native C++17 engine (`libmusic_audio_engine.so`)
 * via zero-allocation DirectByteBuffer JNI, preallocated 16 KB direct staging for non-direct
 * buffers, and a 1:1 synchronized [KotlinSpatialAudioDsp] fallback.
 */
class NativeSpatialAudioDsp {

    private var nativeHandle: Long = 0L
    private val kotlinFallback = KotlinSpatialAudioDsp()
    private val directScratchIn: ByteBuffer = ByteBuffer.allocateDirect(DIRECT_SCRATCH_BYTES).order(ByteOrder.nativeOrder())
    private val directScratchOut: ByteBuffer = ByteBuffer.allocateDirect(DIRECT_SCRATCH_BYTES).order(ByteOrder.nativeOrder())

    private val nativeCalls = AtomicLong(0L)
    private val kotlinFallbackCalls = AtomicLong(0L)

    @Volatile
    var lastErrorOrFallbackReason: String? = null
        private set

    @Volatile
    var hasMeasuredHrir: Boolean = false
        private set

    @Volatile
    var hrirProvenance: HrirProvenance = HrirProvenance.NONE
        private set

    @Volatile
    var binauralPositionCount: Int = 0
        private set

    @Volatile
    var binauralTapCount: Int = 0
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
        if (handle != 0L) nativeConfigure(handle, sampleRateHz)
    }

    fun reset() {
        kotlinFallback.resetState()
        val handle = nativeHandle
        if (handle != 0L) nativeReset(handle)
    }

    fun onTrackTransition() {
        kotlinFallback.onTrackTransition()
        val handle = nativeHandle
        if (handle != 0L) nativeOnTrackTransition(handle)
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

    /**
     * Loads a true multi-position UPOLS FFT binaural HRIR bank (up to 7 virtual speakers x 2 ears x 256 taps)
     * into the native C++17 engine. Explicitly reports limitation if only the Kotlin fallback is active
     * (never silently reports Kotlin fallback as full native 7-position measured-HRTF UPOLS convolution).
     */
    fun loadMultiPositionHrir(dataset: LoadedHrirDataset?): Boolean {
        val handle = nativeHandle
        if (dataset == null) {
            if (handle != 0L) {
                runCatching { nativeLoadMultiPositionHrir(handle, 0, 0, HrirProvenance.NONE.code, null, null) }
            }
            kotlinFallback.loadMeasuredHrir(null, null)
            hasMeasuredHrir = false
            hrirProvenance = HrirProvenance.NONE
            binauralPositionCount = 0
            binauralTapCount = 0
            return false
        }
        if (handle == 0L) {
            // Honest Kotlin fallback limitation: multi-position 7x2x256 UPOLS FFT requires native C++17 library
            lastErrorOrFallbackReason = "Kotlin fallback active: 7-position UPOLS measured-HRTF binaural rendering requires native libmusic_audio_engine.so; using parametric HRTF fallback"
            hasMeasuredHrir = false
            hrirProvenance = HrirProvenance.NONE
            binauralPositionCount = 0
            binauralTapCount = 0
            return false
        }
        val ok = runCatching {
            nativeLoadMultiPositionHrir(
                handle,
                dataset.positionCount,
                dataset.tapCount,
                dataset.provenance.code,
                dataset.leftTaps,
                dataset.rightTaps
            )
        }.getOrDefault(false)
        if (ok) {
            hrirProvenance = dataset.provenance
            hasMeasuredHrir = (dataset.provenance == HrirProvenance.MEASURED_HRTF)
            binauralPositionCount = dataset.positionCount
            binauralTapCount = dataset.tapCount
        } else {
            hrirProvenance = HrirProvenance.NONE
            hasMeasuredHrir = false
            binauralPositionCount = 0
            binauralTapCount = 0
        }
        return ok
    }

    fun loadMeasuredHrir(leftIr: FloatArray?, rightIr: FloatArray?): Boolean {
        val fallbackLoaded = kotlinFallback.loadMeasuredHrir(leftIr, rightIr)
        val handle = nativeHandle
        hasMeasuredHrir = if (handle != 0L) {
            runCatching { nativeLoadMeasuredHrir(handle, leftIr, rightIr) }.getOrDefault(false)
        } else {
            fallbackLoaded
        }
        hrirProvenance = if (hasMeasuredHrir) HrirProvenance.MEASURED_HRTF else HrirProvenance.NONE
        binauralPositionCount = if (hasMeasuredHrir) 1 else 0
        binauralTapCount = if (hasMeasuredHrir) (leftIr?.size ?: 0) else 0
        return hasMeasuredHrir
    }

    fun processFloatBuffer(
        inputBuffer: ByteBuffer,
        outputBuffer: ByteBuffer,
        frameCount: Int,
        inputChannels: Int
    ): Boolean {
        if (frameCount <= 0 || (inputChannels != 1 && inputChannels != 2)) return isUsingNativeEngine
        val handle = nativeHandle
        if (handle == 0L) {
            kotlinFallback.processFloatBuffer(inputBuffer, outputBuffer, frameCount, inputChannels)
            kotlinFallbackCalls.incrementAndGet()
            return false
        }

        if (inputBuffer.isDirect && outputBuffer.isDirect) {
            nativeProcessFloat(handle, inputBuffer, inputBuffer.position(), outputBuffer, frameCount, inputChannels)
            outputBuffer.position(outputBuffer.position() + frameCount * 2 * 4)
            nativeCalls.incrementAndGet()
            return true
        }

        val maxFramesPerChunk = DIRECT_SCRATCH_BYTES / (2 * 4)
        var inPos = inputBuffer.position()
        var remaining = frameCount
        while (remaining > 0) {
            val chunk = min(remaining, maxFramesPerChunk)
            val inBytes = chunk * inputChannels * 4
            val outBytes = chunk * 2 * 4

            directScratchIn.clear()
            for (b in 0 until inBytes) directScratchIn.put(inputBuffer.get(inPos + b))
            directScratchIn.flip()

            directScratchOut.clear()
            nativeProcessFloat(handle, directScratchIn, 0, directScratchOut, chunk, inputChannels)
            directScratchOut.limit(outBytes)
            outputBuffer.put(directScratchOut)

            inPos += inBytes
            remaining -= chunk
        }
        nativeCalls.incrementAndGet()
        return true
    }

    fun processPcm16Buffer(
        inputBuffer: ByteBuffer,
        outputBuffer: ByteBuffer,
        frameCount: Int,
        inputChannels: Int
    ): Boolean {
        if (frameCount <= 0 || (inputChannels != 1 && inputChannels != 2)) return isUsingNativeEngine
        val handle = nativeHandle
        if (handle == 0L) {
            kotlinFallback.processPcm16Buffer(inputBuffer, outputBuffer, frameCount, inputChannels)
            kotlinFallbackCalls.incrementAndGet()
            return false
        }

        if (inputBuffer.isDirect && outputBuffer.isDirect) {
            nativeProcessPcm16(handle, inputBuffer, inputBuffer.position(), outputBuffer, frameCount, inputChannels)
            outputBuffer.position(outputBuffer.position() + frameCount * 2 * 2)
            nativeCalls.incrementAndGet()
            return true
        }

        val maxFramesPerChunk = DIRECT_SCRATCH_BYTES / (2 * 2)
        var inPos = inputBuffer.position()
        var remaining = frameCount
        while (remaining > 0) {
            val chunk = min(remaining, maxFramesPerChunk)
            val inBytes = chunk * inputChannels * 2
            val outBytes = chunk * 2 * 2

            directScratchIn.clear()
            for (b in 0 until inBytes) directScratchIn.put(inputBuffer.get(inPos + b))
            directScratchIn.flip()

            directScratchOut.clear()
            nativeProcessPcm16(handle, directScratchIn, 0, directScratchOut, chunk, inputChannels)
            directScratchOut.limit(outBytes)
            outputBuffer.put(directScratchOut)

            inPos += inBytes
            remaining -= chunk
        }
        nativeCalls.incrementAndGet()
        return true
    }

    fun release() {
        val handle = nativeHandle
        nativeHandle = 0L
        if (handle != 0L) runCatching { nativeDestroy(handle) }
    }

    private external fun nativeCreate(): Long
    private external fun nativeDestroy(handle: Long)
    private external fun nativeConfigure(handle: Long, sampleRateHz: Int)
    private external fun nativeReset(handle: Long)
    private external fun nativeOnTrackTransition(handle: Long)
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

    private external fun nativeLoadMultiPositionHrir(
        handle: Long,
        positionCount: Int,
        tapCount: Int,
        provenance: Int,
        leftTapsFlat: FloatArray?,
        rightTapsFlat: FloatArray?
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
        private const val DIRECT_SCRATCH_BYTES = 16 * 1024

        private val loadAttempted = AtomicBoolean(false)
        @Volatile private var nativeAvailable: Boolean = false
        @Volatile private var loadErrorReason: String? = null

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
