package com.offline.musicplayer.core.audio.spatial

import java.io.Closeable
import java.nio.FloatBuffer

/**
 * Audio-thread DSP engine handle. Implemented by [NativeSpatialDsp] (C++/NDK, JNI) in
 * production and by fakes in JVM unit tests.
 */
interface SpatialDsp : Closeable {

    /** True when the engine is in bit-exact bypass (feature disabled and fade-out finished). */
    val isBypassed: Boolean

    /** Algorithmic latency (inter-aural delay + crossfeed delay) in samples at the configured rate. */
    val latencySamples: Int

    /** Prepares the engine for a new PCM stream. Called from the audio thread. */
    fun configure(sampleRate: Int, inputChannels: Int)

    /** Pushes new parameters. Safe to call from the UI thread while [process] runs. */
    fun setParams(params: SpatialAudioParams)

    /**
     * Processes [frames] interleaved frames from [input] (inputChannels per frame) into
     * interleaved stereo [output] (2 floats per frame). Returns false when the engine is
     * bypassed and [output] was not written.
     */
    fun process(input: FloatBuffer, output: FloatBuffer, frames: Int): Boolean

    /** Clears delay lines / filter state (seek, flush). Parameters are kept. */
    fun reset()
}

/**
 * JNI binding to the native C++ Spatial Audio engine that lives in libmusic_audio_engine.so.
 */
class NativeSpatialDsp : SpatialDsp {

    private var handle: Long = nativeCreate()
    private var configured = false

    override val isBypassed: Boolean
        get() {
            val h = handle
            return h == 0L || nativeIsBypassed(h)
        }

    override val latencySamples: Int
        get() {
            val h = handle
            return if (h == 0L) 0 else nativeLatencySamples(h)
        }

    override fun configure(sampleRate: Int, inputChannels: Int) {
        val h = handle
        if (h == 0L) return
        nativeConfigure(h, sampleRate, inputChannels)
        configured = true
    }

    override fun setParams(params: SpatialAudioParams) {
        val h = handle
        if (h == 0L) return
        nativeSetParams(
            h,
            params.enabled,
            params.intensity,
            params.stereoWidth,
            params.surroundDepth,
            params.bassEnhance,
            params.crossfeed,
            params.azimuthDeg
        )
    }

    override fun process(input: FloatBuffer, output: FloatBuffer, frames: Int): Boolean {
        val h = handle
        if (h == 0L || !configured || frames <= 0) return false
        if (!input.isDirect || !output.isDirect) return false
        return nativeProcess(h, input, output, frames)
    }

    override fun reset() {
        val h = handle
        if (h != 0L) nativeReset(h)
    }

    override fun close() {
        val h = handle
        if (h != 0L) {
            handle = 0L
            configured = false
            nativeDestroy(h)
        }
    }

    private external fun nativeCreate(): Long
    private external fun nativeDestroy(handle: Long)
    private external fun nativeConfigure(handle: Long, sampleRate: Int, inputChannels: Int)
    private external fun nativeSetParams(
        handle: Long,
        enabled: Boolean,
        intensity: Float,
        stereoWidth: Float,
        surroundDepth: Float,
        bassEnhance: Float,
        crossfeed: Float,
        azimuthDeg: Float
    )

    private external fun nativeProcess(handle: Long, input: FloatBuffer, output: FloatBuffer, frames: Int): Boolean
    private external fun nativeReset(handle: Long)
    private external fun nativeIsBypassed(handle: Long): Boolean
    private external fun nativeLatencySamples(handle: Long): Int
    private external fun nativeEngineVersion(): String

    companion object {
        private val loadResult: Pair<Boolean, String?> = try {
            System.loadLibrary("music_audio_engine")
            true to null
        } catch (e: UnsatisfiedLinkError) {
            false to (e.message ?: "UnsatisfiedLinkError loading libmusic_audio_engine.so")
        } catch (e: SecurityException) {
            false to (e.message ?: "SecurityException loading libmusic_audio_engine.so")
        }

        fun isNativeAvailable(): Boolean = loadResult.first

        fun getLibraryLoadError(): String? = loadResult.second

        fun engineVersion(): String {
            if (!loadResult.first) return "UNAVAILABLE"
            return try {
                NativeSpatialDsp().use { it.nativeEngineVersion() }
            } catch (t: Throwable) {
                "UNAVAILABLE"
            }
        }
    }
}

/** Creates the production DSP engine, or null when the native library is not available. */
object SpatialDspProvider {
    fun create(): SpatialDsp? {
        if (!NativeSpatialDsp.isNativeAvailable()) return null
        return try {
            NativeSpatialDsp()
        } catch (t: Throwable) {
            null
        }
    }

    fun isAvailable(): Boolean = NativeSpatialDsp.isNativeAvailable()

    fun engineVersion(): String = NativeSpatialDsp.engineVersion()
}
