package com.offline.musicplayer.core.audio.whisper

/**
 * JNI bridge to the bundled whisper.cpp engine (libmusic_audio_engine.so).
 * Runs entirely on-device — no network, no audio leaves the phone.
 */
object WhisperEngine {

    private val loadResult: Pair<Boolean, String?> = try {
        System.loadLibrary("music_audio_engine")
        true to null
    } catch (e: UnsatisfiedLinkError) {
        false to (e.message ?: "UnsatisfiedLinkError loading libmusic_audio_engine.so")
    } catch (e: SecurityException) {
        false to (e.message ?: "SecurityException loading libmusic_audio_engine.so")
    }

    fun isAvailable(): Boolean = loadResult.first

    fun getLoadError(): String? = loadResult.second

    /** Loads a ggml whisper model; returns an opaque handle or 0 on failure. */
    fun loadModel(modelPath: String): Long = if (!loadResult.first) 0L else nativeInit(modelPath)

    fun freeModel(handle: Long) {
        if (handle != 0L) nativeFree(handle)
    }

    /**
     * Transcribes 16 kHz mono float PCM. Returns JSON (lines + words) or "" on failure.
     */
    fun transcribe(handle: Long, pcm: FloatArray, nThreads: Int = 4, language: String? = null): String {
        if (!loadResult.first || handle == 0L) return ""
        return nativeTranscribe(handle, pcm, nThreads, language)
    }

    @JvmStatic private external fun nativeInit(modelPath: String): Long
    @JvmStatic private external fun nativeFree(handle: Long)
    @JvmStatic private external fun nativeTranscribe(
        handle: Long,
        pcm: FloatArray,
        nThreads: Int,
        language: String?
    ): String
}
