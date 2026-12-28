package com.offline.musicplayer.core.audio.engine

import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Build
import androidx.media3.common.C
import com.offline.musicplayer.core.audio.effects.SoundEffectsBridge
import com.offline.musicplayer.core.audio.spatial.SpatialAudioBridge

/**
 * Explicit runtime diagnostic states separating static device capability probing
 * from actual Media3/Android AudioTrack runtime initialization confirmation.
 */
enum class FloatOutputState(val code: String, val label: String) {
    AWAITING_STREAM("AWAITING_STREAM", "Awaiting Stream"),
    FLOAT32_SUPPORTED_PROBE(
        "FLOAT32_SUPPORTED_PROBE",
        "FLOAT32_SUPPORTED_PROBE (Capability OK — Playback Unconfirmed)"
    ),
    FLOAT32_PLAYBACK_CONFIRMED(
        "FLOAT32_PLAYBACK_CONFIRMED",
        "FLOAT32_PLAYBACK_CONFIRMED (AudioTrack Verified)"
    ),
    PCM16_FALLBACK(
        "PCM16_FALLBACK",
        "PCM16_FALLBACK (AudioTrack PCM 16-bit)"
    ),
    FLOAT32_UNAVAILABLE(
        "FLOAT32_UNAVAILABLE",
        "FLOAT32_UNAVAILABLE (Capability Probe Failed)"
    )
}

data class FloatOutputNegotiationResult(
    val floatSupported: Boolean,
    val state: FloatOutputState,
    val negotiatedStatusLabel: String,
    val detail: String,
    val fallbackReason: String? = null
) {
    // Secondary convenience constructor preserving compatibility with callers supplying (Boolean, String, String)
    constructor(
        floatSupported: Boolean,
        negotiatedStatusLabel: String,
        detail: String
    ) : this(
        floatSupported = floatSupported,
        state = if (floatSupported) FloatOutputState.FLOAT32_SUPPORTED_PROBE else FloatOutputState.FLOAT32_UNAVAILABLE,
        negotiatedStatusLabel = if (floatSupported) FloatOutputState.FLOAT32_SUPPORTED_PROBE.code else FloatOutputState.FLOAT32_UNAVAILABLE.code,
        detail = detail,
        fallbackReason = if (floatSupported) null else detail
    )
}

data class AudioTrackRuntimeConfirmation(
    val confirmed: Boolean = false,
    val encoding: Int = C.ENCODING_INVALID,
    val encodingLabel: String = "Unconfirmed (Awaiting AudioTrack)",
    val sampleRateHz: Int = 0,
    val channelConfig: Int = 0,
    val bufferSizeBytes: Int = 0,
    val state: FloatOutputState = FloatOutputState.AWAITING_STREAM,
    val fallbackReason: String? = null
)

/**
 * Probes Android AudioTrack capability for 32-bit IEEE Float PCM ([AudioFormat.ENCODING_PCM_FLOAT])
 * and tracks runtime AudioTrack initialization failures for automatic PCM16 fallback.
 *
 * IMPORTANT: A positive [AudioTrack.getMinBufferSize] result only yields
 * [FloatOutputState.FLOAT32_SUPPORTED_PROBE]. Confirmed playback
 * ([FloatOutputState.FLOAT32_PLAYBACK_CONFIRMED]) is ONLY set by [FloatOutputRuntimeVerifier]
 * after Media3's `AnalyticsListener.onAudioTrackInitialized` reports `encoding == C.ENCODING_PCM_FLOAT`.
 */
object FloatOutputNegotiator {

    @Volatile
    internal var testProbeOverride: ((Int) -> FloatOutputNegotiationResult?)? = null

    @Volatile
    private var runtimeFloatFailureReason: String? = null

    @Volatile
    private var lastAttemptedFloatSampleRateHz: Int = 0

    fun isRuntimeFloatFailureLatched(): Boolean = runtimeFloatFailureReason != null

    fun reportRuntimeFloatFailure(sampleRateHz: Int, reason: String) {
        runtimeFloatFailureReason = reason
        lastAttemptedFloatSampleRateHz = sampleRateHz
    }

    fun clearRuntimeFailureLatch() {
        runtimeFloatFailureReason = null
        lastAttemptedFloatSampleRateHz = 0
    }

    fun probeFloatOutput(sampleRateHz: Int): FloatOutputNegotiationResult {
        val latchedReason = runtimeFloatFailureReason
        if (latchedReason != null) {
            return FloatOutputNegotiationResult(
                floatSupported = false,
                state = FloatOutputState.PCM16_FALLBACK,
                negotiatedStatusLabel = FloatOutputState.PCM16_FALLBACK.code,
                detail = "Runtime Float32 AudioTrack failure latched: $latchedReason",
                fallbackReason = latchedReason
            )
        }

        testProbeOverride?.invoke(sampleRateHz)?.let { return it }

        if (sampleRateHz <= 0) {
            val reason = "Invalid sample rate ($sampleRateHz Hz); using PCM 16-bit fallback"
            return FloatOutputNegotiationResult(
                floatSupported = false,
                state = FloatOutputState.FLOAT32_UNAVAILABLE,
                negotiatedStatusLabel = FloatOutputState.FLOAT32_UNAVAILABLE.code,
                detail = reason,
                fallbackReason = reason
            )
        }

        val minBufBytes = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                AudioTrack.getMinBufferSize(
                    sampleRateHz,
                    AudioFormat.CHANNEL_OUT_STEREO,
                    AudioFormat.ENCODING_PCM_FLOAT
                )
            } else {
                AudioTrack.ERROR_BAD_VALUE
            }
        }.getOrElse { err ->
            val reason = "AudioTrack Float32 probe unavailable (${err.javaClass.simpleName}); using PCM 16-bit fallback"
            return FloatOutputNegotiationResult(
                floatSupported = false,
                state = FloatOutputState.FLOAT32_UNAVAILABLE,
                negotiatedStatusLabel = FloatOutputState.FLOAT32_UNAVAILABLE.code,
                detail = reason,
                fallbackReason = reason
            )
        }

        return if (minBufBytes > 0) {
            lastAttemptedFloatSampleRateHz = sampleRateHz
            FloatOutputNegotiationResult(
                floatSupported = true,
                state = FloatOutputState.FLOAT32_SUPPORTED_PROBE,
                negotiatedStatusLabel = FloatOutputState.FLOAT32_SUPPORTED_PROBE.code,
                detail = "Capability probe OK at $sampleRateHz Hz (minBuf=$minBufBytes B); awaiting AudioTrack initialization",
                fallbackReason = null
            )
        } else {
            val reason = "AudioTrack ENCODING_PCM_FLOAT unsupported at $sampleRateHz Hz (code=$minBufBytes)"
            FloatOutputNegotiationResult(
                floatSupported = false,
                state = FloatOutputState.FLOAT32_UNAVAILABLE,
                negotiatedStatusLabel = FloatOutputState.FLOAT32_UNAVAILABLE.code,
                detail = reason,
                fallbackReason = reason
            )
        }
    }
}

/**
 * Runtime AudioTrack verification bridge fed by Media3's `AnalyticsListener` callbacks
 * (`onAudioTrackInitialized`, `onAudioTrackReleased`, `onAudioSinkError`).
 *
 * Strictly updates ONLY final AudioTrack confirmation state on [SpatialAudioBridge] and
 * [SoundEffectsBridge]; never overwrites `SpatialAudioProcessor`'s intermediate output format.
 */
object FloatOutputRuntimeVerifier {

    @Volatile
    var lastConfirmation: AudioTrackRuntimeConfirmation = AudioTrackRuntimeConfirmation()
        private set

    fun encodingToLabel(encoding: Int): String = when (encoding) {
        C.ENCODING_PCM_FLOAT -> "PCM Float32"
        C.ENCODING_PCM_16BIT -> "PCM 16-bit Signed"
        C.ENCODING_PCM_24BIT -> "PCM 24-bit"
        C.ENCODING_PCM_32BIT -> "PCM 32-bit Int"
        C.ENCODING_PCM_8BIT -> "PCM 8-bit"
        else -> "Encoding #$encoding"
    }

    fun onAudioTrackInitialized(
        encoding: Int,
        sampleRateHz: Int,
        channelConfig: Int,
        bufferSizeBytes: Int,
        publishToBridges: Boolean = true
    ): AudioTrackRuntimeConfirmation {
        val label = encodingToLabel(encoding)
        val isFloat = encoding == C.ENCODING_PCM_FLOAT
        val existingReason = SpatialAudioBridge.diagnostics.value.floatFallbackReason
            ?: SoundEffectsBridge.diagnostics.value.floatFallbackReason

        val newState = if (isFloat) {
            FloatOutputState.FLOAT32_PLAYBACK_CONFIRMED
        } else {
            FloatOutputState.PCM16_FALLBACK
        }
        val fallbackReason = if (isFloat) {
            null
        } else {
            existingReason ?: "AudioTrack initialized with $label instead of PCM Float32"
        }

        val confirmation = AudioTrackRuntimeConfirmation(
            confirmed = true,
            encoding = encoding,
            encodingLabel = "$label (${sampleRateHz} Hz, buf=${bufferSizeBytes} B)",
            sampleRateHz = sampleRateHz,
            channelConfig = channelConfig,
            bufferSizeBytes = bufferSizeBytes,
            state = newState,
            fallbackReason = fallbackReason
        )
        lastConfirmation = confirmation

        if (publishToBridges) {
            SpatialAudioBridge.updateDiagnostics { prev ->
                prev.copy(
                    floatOutputState = newState,
                    floatOutputNegotiated = isFloat,
                    floatOutputStatusLabel = newState.code,
                    pcm16FallbackActive = !isFloat,
                    audioTrackEncodingLabel = confirmation.encodingLabel,
                    floatFallbackReason = fallbackReason
                )
            }
            SoundEffectsBridge.updateDiagnostics { prev ->
                prev.copy(
                    floatOutputState = newState,
                    floatOutputNegotiated = isFloat,
                    floatOutputStatusLabel = newState.code,
                    pcm16FallbackActive = !isFloat,
                    audioTrackEncodingLabel = confirmation.encodingLabel,
                    floatFallbackReason = fallbackReason
                )
            }
        }
        return confirmation
    }

    fun onAudioTrackReleased(publishToBridges: Boolean = true) {
        val probeState = if (FloatOutputNegotiator.isRuntimeFloatFailureLatched()) {
            FloatOutputState.PCM16_FALLBACK
        } else {
            val prevSfx = SoundEffectsBridge.diagnostics.value
            when (prevSfx.floatOutputState) {
                FloatOutputState.FLOAT32_PLAYBACK_CONFIRMED -> FloatOutputState.FLOAT32_SUPPORTED_PROBE
                else -> prevSfx.floatOutputState
            }
        }
        lastConfirmation = AudioTrackRuntimeConfirmation(
            confirmed = false,
            encodingLabel = "Not active (AudioTrack released)",
            state = probeState,
            fallbackReason = lastConfirmation.fallbackReason
        )
        if (publishToBridges) {
            SpatialAudioBridge.updateDiagnostics { prev ->
                prev.copy(
                    floatOutputState = probeState,
                    floatOutputNegotiated = false,
                    floatOutputStatusLabel = probeState.code,
                    audioTrackEncodingLabel = "Not active (AudioTrack released)"
                )
            }
            SoundEffectsBridge.updateDiagnostics { prev ->
                prev.copy(
                    floatOutputState = probeState,
                    floatOutputNegotiated = false,
                    floatOutputStatusLabel = probeState.code,
                    audioTrackEncodingLabel = "Not active (AudioTrack released)"
                )
            }
        }
    }

    fun onAudioSinkError(
        error: Throwable,
        sampleRateHz: Int = SoundEffectsBridge.diagnostics.value.activeSampleRateHz,
        publishToBridges: Boolean = true
    ) {
        val reason = "AudioSink error (${error.javaClass.simpleName}: ${error.message ?: "init/write failed"})"
        val sfxDiag = SoundEffectsBridge.diagnostics.value
        val wasAttemptingFloat = sfxDiag.soundEffectsOutputEncodingLabel == "PCM Float32" ||
            sfxDiag.floatOutputState == FloatOutputState.FLOAT32_SUPPORTED_PROBE ||
            sfxDiag.floatOutputState == FloatOutputState.FLOAT32_PLAYBACK_CONFIRMED

        if (wasAttemptingFloat) {
            FloatOutputNegotiator.reportRuntimeFloatFailure(sampleRateHz, reason)
        }

        lastConfirmation = AudioTrackRuntimeConfirmation(
            confirmed = false,
            encodingLabel = "Failed — PCM16 Fallback Latched",
            state = FloatOutputState.PCM16_FALLBACK,
            fallbackReason = reason
        )

        if (publishToBridges) {
            SpatialAudioBridge.updateDiagnostics { prev ->
                prev.copy(
                    floatOutputState = FloatOutputState.PCM16_FALLBACK,
                    floatOutputNegotiated = false,
                    floatOutputStatusLabel = FloatOutputState.PCM16_FALLBACK.code,
                    pcm16FallbackActive = true,
                    audioTrackEncodingLabel = "Failed — PCM16 Fallback Latched",
                    floatFallbackReason = reason,
                    lastErrorOrFallbackReason = reason
                )
            }
            SoundEffectsBridge.updateDiagnostics { prev ->
                prev.copy(
                    floatOutputState = FloatOutputState.PCM16_FALLBACK,
                    floatOutputNegotiated = false,
                    floatOutputStatusLabel = FloatOutputState.PCM16_FALLBACK.code,
                    pcm16FallbackActive = true,
                    audioTrackEncodingLabel = "Failed — PCM16 Fallback Latched",
                    floatFallbackReason = reason,
                    lastErrorOrFallbackReason = reason
                )
            }
        }
    }

    fun resetForTesting() {
        lastConfirmation = AudioTrackRuntimeConfirmation()
        FloatOutputNegotiator.clearRuntimeFailureLatch()
    }
}
