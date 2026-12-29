package com.offline.musicplayer.core.audio.spatial

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.min

/**
 * Unified V33 Spatial Audio DSP backend using the native C++17 engine (`libmusic_audio_engine.so`)
 * via DirectByteBuffer JNI with preallocated 16 KB staging buffers and a 1:1 synchronized
 * [KotlinSpatialAudioDsp] fallback.
 */
class NativeSpatialAudioDsp {

    @Volatile private var nativeHandle: Long = 0L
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
    var measuredHrirDirectionCount: Int = 0
        private set

    @Volatile
    var hasElevationHrir: Boolean = false
        private set

    @Volatile
    var isSadieMeasuredActive: Boolean = false
        private set

    @Volatile
    var measuredHrirSampleRateHz: Int = 0
        private set

    @Volatile
    var measuredHrirTapCount: Int = 0
        private set

    @Volatile
    var measuredHrirReceiverCount: Int = 0
        private set

    @Volatile
    var measuredHrirMemoryBytes: Long = 0L
        private set

    val measuredHrirConvolvedBlocks: Long
        get() {
            val handle = nativeHandle
            return if (handle != 0L) {
                runCatching { nativeGetMeasuredHrirConvolvedBlocks(handle) }.getOrDefault(0L)
            } else {
                kotlinFallback.measuredHrirConvolvedBlocks
            }
        }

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
                c.bassEnhancement,
                routeProfile
            )
        }
    }

    fun loadSadieDataset(dataset: SadieD1LoadedBinary?): Boolean {
        val fallbackLoaded = kotlinFallback.loadSadieDataset(dataset)
        val handle = nativeHandle
        hasMeasuredHrir = if (handle != 0L) {
            if (dataset == null) {
                runCatching { nativeLoadSadieBinary(handle, null) }.getOrDefault(false)
            } else {
                runCatching { nativeLoadSadieBinary(handle, dataset.rawBytes) }.getOrDefault(false)
            }
        } else {
            fallbackLoaded
        }
        syncMeasuredMetadataFromBackend(handle)
        return hasMeasuredHrir
    }

    private fun syncMeasuredMetadataFromBackend(handle: Long) {
        if (handle != 0L && hasMeasuredHrir) {
            isSadieMeasuredActive = runCatching { nativeIsSadieMeasuredActive(handle) }.getOrDefault(false)
            measuredHrirDirectionCount = runCatching { nativeGetMeasuredHrirDirectionCount(handle) }.getOrDefault(0)
            measuredHrirSampleRateHz = runCatching { nativeGetMeasuredHrirSampleRate(handle) }.getOrDefault(0)
            measuredHrirTapCount = runCatching { nativeGetMeasuredHrirTapCount(handle) }.getOrDefault(0)
            measuredHrirReceiverCount = runCatching { nativeGetMeasuredHrirReceiverCount(handle) }.getOrDefault(0)
            measuredHrirMemoryBytes = runCatching { nativeGetMeasuredHrirMemoryBytes(handle) }.getOrDefault(0L)
            hasElevationHrir = runCatching { nativeHasElevationHrir(handle) }.getOrDefault(false)
        } else {
            isSadieMeasuredActive = kotlinFallback.isSadieMeasuredActive
            measuredHrirDirectionCount = kotlinFallback.measuredHrirDirectionCount
            measuredHrirSampleRateHz = kotlinFallback.measuredHrirSampleRateHz
            measuredHrirTapCount = kotlinFallback.measuredHrirTapCount
            measuredHrirReceiverCount = kotlinFallback.measuredHrirReceiverCount
            measuredHrirMemoryBytes = kotlinFallback.measuredHrirMemoryBytes
            hasElevationHrir = kotlinFallback.hasElevationHrir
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
        measuredHrirDirectionCount = if (handle != 0L && hasMeasuredHrir) {
            runCatching { nativeGetMeasuredHrirDirectionCount(handle) }.getOrDefault(if (hasMeasuredHrir) 2 else 0)
        } else {
            kotlinFallback.measuredHrirDirectionCount
        }
        return hasMeasuredHrir
    }

    fun loadMultiDirectionHrir(
        azimuthsDeg: FloatArray?,
        leftIrsFlat: FloatArray?,
        rightIrsFlat: FloatArray?,
        dirCount: Int,
        tapCount: Int
    ): Boolean = loadSpatialHrirGrid(azimuthsDeg, null, leftIrsFlat, rightIrsFlat, dirCount, tapCount)

    fun loadSpatialHrirGrid(
        azimuthsDeg: FloatArray?,
        elevationsDeg: FloatArray?,
        leftIrsFlat: FloatArray?,
        rightIrsFlat: FloatArray?,
        dirCount: Int,
        tapCount: Int
    ): Boolean {
        val fallbackLoaded = kotlinFallback.loadSpatialHrirGrid(
            azimuthsDeg, elevationsDeg, leftIrsFlat, rightIrsFlat, dirCount, tapCount
        )
        val handle = nativeHandle
        hasMeasuredHrir = if (handle != 0L) {
            runCatching {
                if (elevationsDeg != null) {
                    nativeLoadSpatialHrirGrid(handle, azimuthsDeg, elevationsDeg, leftIrsFlat, rightIrsFlat, dirCount, tapCount)
                } else {
                    nativeLoadMultiDirectionHrir(handle, azimuthsDeg, leftIrsFlat, rightIrsFlat, dirCount, tapCount)
                }
            }.getOrDefault(false)
        } else {
            fallbackLoaded
        }
        measuredHrirDirectionCount = if (handle != 0L && hasMeasuredHrir) {
            runCatching { nativeGetMeasuredHrirDirectionCount(handle) }.getOrDefault(dirCount)
        } else {
            kotlinFallback.measuredHrirDirectionCount
        }
        hasElevationHrir = if (handle != 0L && hasMeasuredHrir) {
            runCatching { nativeHasElevationHrir(handle) }.getOrDefault(kotlinFallback.hasElevationHrir)
        } else {
            kotlinFallback.hasElevationHrir
        }
        return hasMeasuredHrir
    }

    fun processFloatBuffer(
        inputBuffer: ByteBuffer,
        outputBuffer: ByteBuffer,
        frameCount: Int,
        inputChannels: Int
    ): Boolean {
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
        var inPos = inputBuffer.position()
        var remaining = frameCount
        while (remaining > 0) {
            val chunk = min(remaining, maxFramesPerChunk)
            val inSamples = chunk * inputChannels
            val outSamples = chunk * 2

            directScratchIn.clear()
            for (s in 0 until inSamples) directScratchIn.putFloat(inputBuffer.getFloat(inPos + s * 4))
            directScratchIn.flip()

            directScratchOut.clear()
            nativeProcessFloat(handle, directScratchIn, 0, directScratchOut, 0, chunk, inputChannels)
            for (s in 0 until outSamples) outputBuffer.putFloat(directScratchOut.getFloat(s * 4))

            inPos += inSamples * 4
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
        var inPos = inputBuffer.position()
        var remaining = frameCount
        while (remaining > 0) {
            val chunk = min(remaining, maxFramesPerChunk)
            val inSamples = chunk * inputChannels
            val outSamples = chunk * 2

            directScratchIn.clear()
            for (s in 0 until inSamples) directScratchIn.putShort(inputBuffer.getShort(inPos + s * 2))
            directScratchIn.flip()

            directScratchOut.clear()
            nativeProcessPcm16(handle, directScratchIn, 0, directScratchOut, 0, chunk, inputChannels)
            for (s in 0 until outSamples) outputBuffer.putShort(directScratchOut.getShort(s * 2))

            inPos += inSamples * 2
            remaining -= chunk
        }
        nativeCalls.incrementAndGet()
        return true
    }

    fun processPcm16ToFloatBuffer(
        inputBuffer: ByteBuffer,
        outputBuffer: ByteBuffer,
        frameCount: Int,
        inputChannels: Int
    ): Boolean {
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
        var inPos = inputBuffer.position()
        var remaining = frameCount
        while (remaining > 0) {
            val chunk = min(remaining, maxFramesPerChunk)
            val inSamples = chunk * inputChannels
            val outSamples = chunk * 2

            directScratchIn.clear()
            for (s in 0 until inSamples) directScratchIn.putShort(inputBuffer.getShort(inPos + s * 2))
            directScratchIn.flip()

            directScratchOut.clear()
            nativeProcessPcm16ToFloat(handle, directScratchIn, 0, directScratchOut, 0, chunk, inputChannels)
            for (s in 0 until outSamples) outputBuffer.putFloat(directScratchOut.getFloat(s * 4))

            inPos += inSamples * 2
            remaining -= chunk
        }
        nativeCalls.incrementAndGet()
        return true
    }

    fun processFloatToPcm16Buffer(
        inputBuffer: ByteBuffer,
        outputBuffer: ByteBuffer,
        frameCount: Int,
        inputChannels: Int
    ): Boolean {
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
        var inPos = inputBuffer.position()
        var remaining = frameCount
        while (remaining > 0) {
            val chunk = min(remaining, maxFramesPerChunk)
            val inSamples = chunk * inputChannels
            val outSamples = chunk * 2

            directScratchIn.clear()
            for (s in 0 until inSamples) directScratchIn.putFloat(inputBuffer.getFloat(inPos + s * 4))
            directScratchIn.flip()

            directScratchOut.clear()
            nativeProcessFloatToPcm16(handle, directScratchIn, 0, directScratchOut, 0, chunk, inputChannels)
            for (s in 0 until outSamples) outputBuffer.putShort(directScratchOut.getShort(s * 2))

            inPos += inSamples * 4
            remaining -= chunk
        }
        nativeCalls.incrementAndGet()
        return true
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
        bassEnhancement: Float,
        routeProfile: Int
    )

    private external fun nativeLoadMeasuredHrir(
        handle: Long,
        leftIr: FloatArray?,
        rightIr: FloatArray?
    ): Boolean

    private external fun nativeLoadMultiDirectionHrir(
        handle: Long,
        azimuthsDeg: FloatArray?,
        leftIrsFlat: FloatArray?,
        rightIrsFlat: FloatArray?,
        dirCount: Int,
        tapCount: Int
    ): Boolean

    private external fun nativeLoadSpatialHrirGrid(
        handle: Long,
        azimuthsDeg: FloatArray?,
        elevationsDeg: FloatArray?,
        leftIrsFlat: FloatArray?,
        rightIrsFlat: FloatArray?,
        dirCount: Int,
        tapCount: Int
    ): Boolean

    private external fun nativeGetMeasuredHrirDirectionCount(handle: Long): Int

    private external fun nativeHasElevationHrir(handle: Long): Boolean
    private external fun nativeLoadSadieBinary(handle: Long, binaryBytes: ByteArray?): Boolean
    private external fun nativeIsSadieMeasuredActive(handle: Long): Boolean
    private external fun nativeGetMeasuredHrirSampleRate(handle: Long): Int
    private external fun nativeGetMeasuredHrirTapCount(handle: Long): Int
    private external fun nativeGetMeasuredHrirReceiverCount(handle: Long): Int
    private external fun nativeGetMeasuredHrirMemoryBytes(handle: Long): Long
    private external fun nativeGetMeasuredHrirConvolvedBlocks(handle: Long): Long

    private external fun nativeProcessFloat(
        handle: Long,
        inputBuffer: ByteBuffer,
        inputOffsetBytes: Int,
        outputBuffer: ByteBuffer,
        outputOffsetBytes: Int,
        frameCount: Int,
        inputChannels: Int
    )

    private external fun nativeProcessPcm16(
        handle: Long,
        inputBuffer: ByteBuffer,
        inputOffsetBytes: Int,
        outputBuffer: ByteBuffer,
        outputOffsetBytes: Int,
        frameCount: Int,
        inputChannels: Int
    )

    private external fun nativeProcessPcm16ToFloat(
        handle: Long,
        inputBuffer: ByteBuffer,
        inputOffsetBytes: Int,
        outputBuffer: ByteBuffer,
        outputOffsetBytes: Int,
        frameCount: Int,
        inputChannels: Int
    )

    private external fun nativeProcessFloatToPcm16(
        handle: Long,
        inputBuffer: ByteBuffer,
        inputOffsetBytes: Int,
        outputBuffer: ByteBuffer,
        outputOffsetBytes: Int,
        frameCount: Int,
        inputChannels: Int
    )

    companion object {
        private const val DIRECT_SCRATCH_BYTES = 16 * 1024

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
