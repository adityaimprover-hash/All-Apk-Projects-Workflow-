package com.offline.musicplayer.core.audio.spatial

/**
 * Spatial Audio presets (V24). Every preset is a set of DSP parameters pushed straight into the
 * native Spatial Audio engine — none of them is a cosmetic/UI-only option.
 */
enum class SpatialPreset(
    val label: String,
    val summary: String,
    val intensity: Float,
    val stereoWidth: Float,
    val surroundDepth: Float,
    val bassEnhance: Float,
    val crossfeed: Float
) {
    NATURAL(
        label = "Natural",
        summary = "Light spatialisation with a gentle crossfeed",
        intensity = 0.25f,
        stereoWidth = 0.55f,
        surroundDepth = 0.15f,
        bassEnhance = 0.15f,
        crossfeed = 0.30f
    ),
    WIDE_STEREO(
        label = "Wide Stereo",
        summary = "Expanded stereo image with minimal crossfeed",
        intensity = 0.40f,
        stereoWidth = 0.85f,
        surroundDepth = 0.30f,
        bassEnhance = 0.20f,
        crossfeed = 0.05f
    ),
    IMMERSIVE(
        label = "Immersive",
        summary = "Strong HRTF 3D staging with ambient depth",
        intensity = 0.80f,
        stereoWidth = 0.65f,
        surroundDepth = 0.60f,
        bassEnhance = 0.40f,
        crossfeed = 0.25f
    ),
    CINEMA(
        label = "Cinema",
        summary = "Deep ambience with full crossfeed and bass weight",
        intensity = 0.65f,
        stereoWidth = 0.60f,
        surroundDepth = 0.85f,
        bassEnhance = 0.60f,
        crossfeed = 0.45f
    ),
    DEEP_SPACE(
        label = "Deep Space",
        summary = "Maximum 3D intensity, depth and bass reinforcement",
        intensity = 1.00f,
        stereoWidth = 0.75f,
        surroundDepth = 0.90f,
        bassEnhance = 0.70f,
        crossfeed = 0.15f
    )
}

/** Individual DSP parameters exposed to the UI. */
enum class SpatialParam {
    INTENSITY,
    STEREO_WIDTH,
    SURROUND_DEPTH,
    BASS_ENHANCE,
    CROSSFEED,
    AZIMUTH
}

/**
 * Complete Spatial Audio parameter set. All values are normalised 0..1 except [azimuthDeg]
 * (-90..+90). [activePreset] is null when the user has moved a slider away from a preset.
 */
data class SpatialAudioParams(
    val enabled: Boolean = false,
    val intensity: Float = DEFAULT_INTENSITY,
    val stereoWidth: Float = DEFAULT_STEREO_WIDTH,
    val surroundDepth: Float = DEFAULT_SURROUND_DEPTH,
    val bassEnhance: Float = DEFAULT_BASS_ENHANCE,
    val crossfeed: Float = DEFAULT_CROSSFEED,
    val azimuthDeg: Float = DEFAULT_AZIMUTH,
    val activePreset: SpatialPreset? = null
) {

    /** Clamps every value into its valid range (and replaces NaN with the default). */
    fun sanitized(): SpatialAudioParams = copy(
        intensity = sanitize(intensity, 0f, 1f, DEFAULT_INTENSITY),
        stereoWidth = sanitize(stereoWidth, 0f, 1f, DEFAULT_STEREO_WIDTH),
        surroundDepth = sanitize(surroundDepth, 0f, 1f, DEFAULT_SURROUND_DEPTH),
        bassEnhance = sanitize(bassEnhance, 0f, 1f, DEFAULT_BASS_ENHANCE),
        crossfeed = sanitize(crossfeed, 0f, 1f, DEFAULT_CROSSFEED),
        azimuthDeg = sanitize(azimuthDeg, -90f, 90f, DEFAULT_AZIMUTH)
    )

    /** Returns a copy with a single parameter changed; moving a slider leaves preset mode. */
    fun withParam(param: SpatialParam, value: Float): SpatialAudioParams {
        val updated = when (param) {
            SpatialParam.INTENSITY -> copy(intensity = value)
            SpatialParam.STEREO_WIDTH -> copy(stereoWidth = value)
            SpatialParam.SURROUND_DEPTH -> copy(surroundDepth = value)
            SpatialParam.BASS_ENHANCE -> copy(bassEnhance = value)
            SpatialParam.CROSSFEED -> copy(crossfeed = value)
            SpatialParam.AZIMUTH -> copy(azimuthDeg = value)
        }
        return updated.copy(activePreset = null).sanitized()
    }

    fun valueOf(param: SpatialParam): Float = when (param) {
        SpatialParam.INTENSITY -> intensity
        SpatialParam.STEREO_WIDTH -> stereoWidth
        SpatialParam.SURROUND_DEPTH -> surroundDepth
        SpatialParam.BASS_ENHANCE -> bassEnhance
        SpatialParam.CROSSFEED -> crossfeed
        SpatialParam.AZIMUTH -> azimuthDeg
    }

    companion object {
        const val DEFAULT_INTENSITY = 0.50f
        const val DEFAULT_STEREO_WIDTH = 0.50f
        const val DEFAULT_SURROUND_DEPTH = 0.30f
        const val DEFAULT_BASS_ENHANCE = 0.20f
        const val DEFAULT_CROSSFEED = 0.25f
        const val DEFAULT_AZIMUTH = 0.0f

        /** Spatial Audio is OFF by default so existing playback is untouched until enabled. */
        val DEFAULT = SpatialAudioParams()

        fun fromPreset(preset: SpatialPreset, enabled: Boolean = true): SpatialAudioParams =
            SpatialAudioParams(
                enabled = enabled,
                intensity = preset.intensity,
                stereoWidth = preset.stereoWidth,
                surroundDepth = preset.surroundDepth,
                bassEnhance = preset.bassEnhance,
                crossfeed = preset.crossfeed,
                azimuthDeg = DEFAULT_AZIMUTH,
                activePreset = preset
            ).sanitized()

        private fun sanitize(value: Float, min: Float, max: Float, fallback: Float): Float {
            if (value.isNaN()) return fallback
            return value.coerceIn(min, max)
        }
    }
}
