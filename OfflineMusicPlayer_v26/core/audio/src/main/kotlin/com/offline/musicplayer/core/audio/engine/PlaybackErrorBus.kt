package com.offline.musicplayer.core.audio.engine

import androidx.media3.common.PlaybackException
import com.offline.musicplayer.core.audio.decoder.NativeDecoderUnavailableException
import com.offline.musicplayer.core.audio.decoder.UnsupportedAudioCodecException
import com.offline.musicplayer.core.model.AudioPlaybackError
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

object PlaybackErrorBus {
    private val _errors = MutableSharedFlow<AudioPlaybackError>(extraBufferCapacity = 8)
    val errors: SharedFlow<AudioPlaybackError> = _errors.asSharedFlow()

    fun emit(error: AudioPlaybackError) {
        _errors.tryEmit(error)
    }

    fun mapPlaybackException(exception: PlaybackException, mediaUri: String? = null): AudioPlaybackError {
        val unavailableCause = findCause(exception, NativeDecoderUnavailableException::class.java)
        if (unavailableCause != null) {
            return AudioPlaybackError(
                message = unavailableCause.message
                    ?: "Independent native decoder is unavailable. System decoder fallback is disabled.",
                errorCode = "NATIVE_DECODER_UNAVAILABLE",
                mediaUri = mediaUri
            )
        }

        val unsupportedCause = findCause(exception, UnsupportedAudioCodecException::class.java)
        val message = when {
            unsupportedCause != null -> unsupportedCause.message ?: "Unsupported or corrupt audio codec."
            exception.errorCode == PlaybackException.ERROR_CODE_DECODING_FAILED ||
                exception.errorCode == PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED ->
                "Audio codec is unsupported or file is corrupted."
            exception.errorCode == PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND ->
                "Audio file could not be found on storage."
            exception.errorCode == PlaybackException.ERROR_CODE_IO_NO_PERMISSION ->
                "Storage permission required to play this audio file."
            else -> "Unable to play this track (${exception.errorCodeName})."
        }
        return AudioPlaybackError(
            message = message,
            errorCode = exception.errorCodeName,
            mediaUri = mediaUri
        )
    }

    private fun <T : Throwable> findCause(t: Throwable?, target: Class<T>): T? {
        var cur = t
        var depth = 0
        while (cur != null && depth < 10) {
            if (target.isInstance(cur)) return target.cast(cur)
            cur = cur.cause
            depth++
        }
        return null
    }
}
