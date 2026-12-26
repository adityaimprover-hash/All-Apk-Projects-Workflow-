package com.offline.musicplayer.core.audio.spatial

/**
 * Built-in presets for the independent Spatial Audio DSP engine.
 * Each preset configures all real-time DSP parameters without modifying system loudness or claiming third-party certifications.
 */
enum class SpatialAudioPreset(
    val displayName: String,
    val description: String,
    val spatialIntensity: Float,
    val stereoWidth: Float,
    val surroundDepth: Float,
    val bassEnhancement: Float,
    val crossfeed: Float,
    val azimuthDegrees: Float = 0f
) {
    NATURAL(
        displayName = "Natural",
        description = "Balanced near-field stage with subtle crossfeed and clean low-end",
        spatialIntensity = 0.45f,
        stereoWidth = 0.40f,
        surroundDepth = 0.30f,
        bassEnhancement = 0.20f,
        crossfeed = 0.35f
    ),
    WIDE_STEREO(
        displayName = "Wide Stereo",
        description = "Expanded stereo soundstage with anchored bass and airy separation",
        spatialIntensity = 0.60f,
        stereoWidth = 0.85f,
        surroundDepth = 0.35f,
        bassEnhancement = 0.25f,
        crossfeed = 0.15f
    ),
    IMMERSIVE(
        displayName = "Immersive",
        description = "3D binaural HRTF externalization with rich early reflections",
        spatialIntensity = 0.80f,
        stereoWidth = 0.65f,
        surroundDepth = 0.65f,
        bassEnhancement = 0.40f,
        crossfeed = 0.35f
    ),
    CINEMA(
        displayName = "Cinema",
        description = "Deep virtual surround room with punchy sub-bass management",
        spatialIntensity = 0.85f,
        stereoWidth = 0.72f,
        surroundDepth = 0.78f,
        bassEnhancement = 0.72f,
        crossfeed = 0.30f
    ),
    DEEP_SPACE(
        displayName = "Deep Space",
        description = "Expansive diffused ambience and maximum 3D spatial depth",
        spatialIntensity = 0.95f,
        stereoWidth = 0.88f,
        surroundDepth = 0.92f,
        bassEnhancement = 0.50f,
        crossfeed = 0.42f
    );

    companion object {
        fun fromStoredName(name: String?): SpatialAudioPreset? =
            entries.firstOrNull { it.name == name }
    }
}

enum class SpatialOutputRoute(
    val label: String,
    val profileId: Int,
    val profileDescription: String
) {
    HEADPHONES(
        label = "Wired Headphones",
        profileId = 0,
        profileDescription = "Full binaural HRTF, crossfeed & 28 Hz sub-bass range"
    ),
    BLUETOOTH(
        label = "Bluetooth Audio",
        profileId = 1,
        profileDescription = "Binaural HRTF tuned for wireless A2DP/LE headroom"
    ),
    USB(
        label = "USB Audio",
        profileId = 0,
        profileDescription = "Full binaural HRTF, crossfeed & 28 Hz sub-bass range"
    ),
    SPEAKER(
        label = "Device Speaker",
        profileId = 2,
        profileDescription = "Acoustic width & 55 Hz driver protection (non-binaural)"
    ),
    UNKNOWN(
        label = "System Output",
        profileId = 0,
        profileDescription = "Default stereo spatial DSP profile"
    )
}

data class SpatialAudioConfig(
    val enabled: Boolean = false,
    val preset: SpatialAudioPreset? = SpatialAudioPreset.NATURAL,
    val spatialIntensity: Float = SpatialAudioPreset.NATURAL.spatialIntensity,
    val stereoWidth: Float = SpatialAudioPreset.NATURAL.stereoWidth,
    val surroundDepth: Float = SpatialAudioPreset.NATURAL.surroundDepth,
    val bassEnhancement: Float = SpatialAudioPreset.NATURAL.bassEnhancement,
    val crossfeed: Float = SpatialAudioPreset.NATURAL.crossfeed,
    val azimuthDegrees: Float = SpatialAudioPreset.NATURAL.azimuthDegrees
) {
    fun clamped(): SpatialAudioConfig = copy(
        spatialIntensity = spatialIntensity.coerceIn(0f, 1f),
        stereoWidth = stereoWidth.coerceIn(0f, 1f),
        surroundDepth = surroundDepth.coerceIn(0f, 1f),
        bassEnhancement = bassEnhancement.coerceIn(0f, 1f),
        crossfeed = crossfeed.coerceIn(0f, 1f),
        azimuthDegrees = azimuthDegrees.coerceIn(-60f, 60f)
    )

    companion object {
        val DEFAULT = SpatialAudioConfig()

        fun fromPreset(preset: SpatialAudioPreset, enabled: Boolean): SpatialAudioConfig =
            SpatialAudioConfig(
                enabled = enabled,
                preset = preset,
                spatialIntensity = preset.spatialIntensity,
                stereoWidth = preset.stereoWidth,
                surroundDepth = preset.surroundDepth,
                bassEnhancement = preset.bassEnhancement,
                crossfeed = preset.crossfeed,
                azimuthDegrees = preset.azimuthDegrees
            )
    }
}

/**
 * Live runtime diagnostics reported directly by [SpatialAudioProcessor] and [NativeSpatialAudioDsp].
 * Never reports PCM processing as active unless actual PCM frames have passed through `queueInput()`.
 */
data class SpatialAudioDiagnostics(
    val nativeLibraryLoaded: Boolean = false,
    val nativeHandleReady: Boolean = false,
    val processorInitialized: Boolean = false,
    val processorConfigured: Boolean = false,
    val receivingPcm: Boolean = false,
    val totalFramesProcessed: Long = 0L,
    val activeSampleRateHz: Int = 0,
    val inputChannelCount: Int = 0,
    val activeEncodingLabel: String = "Not configured",
    val usingNativeDsp: Boolean = false,
    val nativeCallCount: Long = 0L,
    val kotlinFallbackCallCount: Long = 0L,
    val parameterSyncCount: Long = 0L,
    val inputRmsDbfs: Float = -96f,
    val outputRmsDbfs: Float = -96f,
    val inputPeakDbfs: Float = -96f,
    val outputPeakDbfs: Float = -96f,
    val lastProcessingLatencyUs: Long = 0L,
    val lastBufferDirect: Boolean = false
)

/**
 * Reproducible A/B comparison row executed through the active DSP backend on the same PCM stimulus.
 */
data class SpatialAbModeResult(
    val modeName: String,
    val rmsDbfs: Float,
    val peakDbfs: Float,
    val stereoCorrelation: Float,
    val sideToMidRatio: Float,
    val diffFromDryDbfs: Float,
    val usedNativeBackend: Boolean
)
