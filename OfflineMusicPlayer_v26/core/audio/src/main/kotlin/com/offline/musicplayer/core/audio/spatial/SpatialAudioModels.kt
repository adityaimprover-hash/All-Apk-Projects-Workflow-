package com.offline.musicplayer.core.audio.spatial

/**
 * Three genuinely independent Spatial Audio DSP engines (separate signal-processing graphs).
 */
enum class SpatialAudioMode(
    val modeId: Int,
    val displayName: String,
    val subtitle: String,
    val defaultIntensity: Float,
    val defaultWidth: Float,
    val defaultDepth: Float,
    val defaultFrontRear: Float,
    val defaultRoomSize: Float,
    val defaultEarlyReflection: Float,
    val defaultBass: Float,
    val defaultCrossfeed: Float
) {
    WIDE_STEREO(
        modeId = 0,
        displayName = "Wide Stereo",
        subtitle = "3-band Mid/Side expansion, center-vocal protection & mono-safe allpass decorrelation",
        defaultIntensity = 0.65f,
        defaultWidth = 0.78f,
        defaultDepth = 0.25f,
        defaultFrontRear = 0.35f,
        defaultRoomSize = 0.25f,
        defaultEarlyReflection = 0.20f,
        defaultBass = 0.22f,
        defaultCrossfeed = 0.20f
    ),
    SURROUND_3D(
        modeId = 1,
        displayName = "3D Surround",
        subtitle = "Binaural ITD/ILD, Front/Rear pinna filtering & virtual 4-channel surround",
        defaultIntensity = 0.80f,
        defaultWidth = 0.65f,
        defaultDepth = 0.70f,
        defaultFrontRear = 0.15f,
        defaultRoomSize = 0.55f,
        defaultEarlyReflection = 0.48f,
        defaultBass = 0.35f,
        defaultCrossfeed = 0.35f
    ),
    IMMERSIVE_CINEMA(
        modeId = 2,
        displayName = "Immersive Cinema",
        subtitle = "Dialogue-preserving L/C/R stage, 8-tap room acoustics, Hadamard FDN hall & sub-bass",
        defaultIntensity = 0.85f,
        defaultWidth = 0.72f,
        defaultDepth = 0.76f,
        defaultFrontRear = 0.10f,
        defaultRoomSize = 0.74f,
        defaultEarlyReflection = 0.60f,
        defaultBass = 0.65f,
        defaultCrossfeed = 0.28f
    );

    companion object {
        fun fromStoredName(name: String?): SpatialAudioMode =
            entries.firstOrNull { it.name == name } ?: WIDE_STEREO
    }
}

/**
 * Preserved quick presets mapped onto the three independent DSP engines.
 */
enum class SpatialAudioPreset(
    val displayName: String,
    val description: String,
    val mode: SpatialAudioMode,
    val spatialIntensity: Float,
    val stereoWidth: Float,
    val surroundDepth: Float,
    val frontRearPosition: Float,
    val roomSize: Float,
    val earlyReflection: Float,
    val bassEnhancement: Float,
    val crossfeed: Float
) {
    NATURAL(
        displayName = "Natural",
        description = "Balanced Wide Stereo stage with subtle crossfeed and clean low-end",
        mode = SpatialAudioMode.WIDE_STEREO,
        spatialIntensity = 0.45f,
        stereoWidth = 0.48f,
        surroundDepth = 0.25f,
        frontRearPosition = 0.40f,
        roomSize = 0.25f,
        earlyReflection = 0.20f,
        bassEnhancement = 0.20f,
        crossfeed = 0.32f
    ),
    WIDE_STEREO(
        displayName = "Wide Stereo",
        description = "Maximum mono-compatible Mid/Side width with crisp vocal focus",
        mode = SpatialAudioMode.WIDE_STEREO,
        spatialIntensity = 0.72f,
        stereoWidth = 0.88f,
        surroundDepth = 0.25f,
        frontRearPosition = 0.35f,
        roomSize = 0.30f,
        earlyReflection = 0.22f,
        bassEnhancement = 0.25f,
        crossfeed = 0.15f
    ),
    IMMERSIVE(
        displayName = "Immersive",
        description = "3D Surround binaural localization with front/rear externalization",
        mode = SpatialAudioMode.SURROUND_3D,
        spatialIntensity = 0.82f,
        stereoWidth = 0.68f,
        surroundDepth = 0.72f,
        frontRearPosition = 0.10f,
        roomSize = 0.58f,
        earlyReflection = 0.50f,
        bassEnhancement = 0.38f,
        crossfeed = 0.35f
    ),
    CINEMA(
        displayName = "Cinema",
        description = "Immersive Cinema room acoustics, Hadamard FDN hall & cinematic bass",
        mode = SpatialAudioMode.IMMERSIVE_CINEMA,
        spatialIntensity = 0.86f,
        stereoWidth = 0.74f,
        surroundDepth = 0.78f,
        frontRearPosition = 0.12f,
        roomSize = 0.76f,
        earlyReflection = 0.62f,
        bassEnhancement = 0.72f,
        crossfeed = 0.28f
    ),
    DEEP_SPACE(
        displayName = "Deep Space",
        description = "Expansive Cinema hall ambience with deep surround envelopment",
        mode = SpatialAudioMode.IMMERSIVE_CINEMA,
        spatialIntensity = 0.95f,
        stereoWidth = 0.86f,
        surroundDepth = 0.92f,
        frontRearPosition = -0.35f,
        roomSize = 0.94f,
        earlyReflection = 0.78f,
        bassEnhancement = 0.50f,
        crossfeed = 0.38f
    );

    companion object {
        fun fromStoredName(name: String?): SpatialAudioPreset? =
            entries.firstOrNull { it.name == name }
    }
}

/**
 * Honest 3-way spatial processing model classification for Developer Diagnostics & UI disclosure.
 */
enum class SpatialProcessingIndicator(val label: String) {
    APPROXIMATE_PARAMETRIC_HRTF("Approximate Parametric HRTF"),
    MEASURED_HRIR_CONVOLUTION("Measured HRIR Convolution"),
    SPEAKER_OPTIMIZED_SPATIAL("Speaker-Optimized Spatial Processing")
}

/**
 * Licensing & availability status of an external measured HRIR dataset.
 */
enum class HrirDatasetStatus(val label: String) {
    NOT_BUNDLED("Not Bundled"),
    LOADED("Loaded (Licensed WAV)"),
    INVALID_OR_UNLICENSED("Rejected (Missing License / Invalid Format)")
}

/**
 * Output-specific acoustic profiles matched 1:1 with native C++ (`spatial_audio_dsp.h`) and
 * Kotlin fallback (`KotlinSpatialAudioDsp.kt`) filter parameters.
 */
enum class SpatialOutputRoute(
    val label: String,
    val profileId: Int,
    val hpFilterHz: Int,
    val bassShelfStandardHz: Int,
    val bassShelfCinemaHz: Int,
    val maxBassGainStandardDb: Float,
    val maxBassGainCinemaDb: Float,
    val peakCeilingDbfs: Float,
    val isSpeakerRoute: Boolean,
    val profileDescription: String
) {
    WIRED_HEADPHONES(
        label = "Wired Headphones",
        profileId = 0,
        hpFilterHz = 28,
        bassShelfStandardHz = 85,
        bassShelfCinemaHz = 68,
        maxBassGainStandardDb = 6.5f,
        maxBassGainCinemaDb = 8.0f,
        peakCeilingDbfs = -0.3f,
        isSpeakerRoute = false,
        profileDescription = "28 Hz subsonic HPF, full binaural processing, crossfeed enabled & -0.3 dBFS ceiling"
    ),
    USB_HEADPHONES(
        label = "USB Audio / DAC",
        profileId = 0,
        hpFilterHz = 28,
        bassShelfStandardHz = 85,
        bassShelfCinemaHz = 68,
        maxBassGainStandardDb = 6.5f,
        maxBassGainCinemaDb = 8.0f,
        peakCeilingDbfs = -0.3f,
        isSpeakerRoute = false,
        profileDescription = "28 Hz subsonic HPF, full binaural processing, crossfeed enabled & -0.3 dBFS ceiling"
    ),
    BLUETOOTH_HEADPHONES(
        label = "Bluetooth Headphones",
        profileId = 1,
        hpFilterHz = 28,
        bassShelfStandardHz = 85,
        bassShelfCinemaHz = 68,
        maxBassGainStandardDb = 6.5f,
        maxBassGainCinemaDb = 8.0f,
        peakCeilingDbfs = -0.7f,
        isSpeakerRoute = false,
        profileDescription = "28 Hz subsonic HPF, binaural processing (0.92x) & -0.7 dBFS A2DP/LE headroom cap"
    ),
    BUILT_IN_SPEAKER(
        label = "Built-in Speaker",
        profileId = 2,
        hpFilterHz = 58,
        bassShelfStandardHz = 115,
        bassShelfCinemaHz = 115,
        maxBassGainStandardDb = 4.2f,
        maxBassGainCinemaDb = 4.2f,
        peakCeilingDbfs = -0.3f,
        isSpeakerRoute = true,
        profileDescription = "58 Hz driver-protection HPF, 115 Hz shelf (+4.2 dB max) & binaural crossfeed off"
    ),
    BLUETOOTH_SPEAKER(
        label = "Bluetooth Speaker",
        profileId = 3,
        hpFilterHz = 42,
        bassShelfStandardHz = 85,
        bassShelfCinemaHz = 68,
        maxBassGainStandardDb = 6.5f,
        maxBassGainCinemaDb = 8.0f,
        peakCeilingDbfs = -0.3f,
        isSpeakerRoute = true,
        profileDescription = "42 Hz sub-bass HPF, speaker-optimized acoustic width & binaural crossfeed off"
    ),
    UNKNOWN(
        label = "Unknown / System Output",
        profileId = 4,
        hpFilterHz = 35,
        bassShelfStandardHz = 85,
        bassShelfCinemaHz = 68,
        maxBassGainStandardDb = 5.5f,
        maxBassGainCinemaDb = 6.5f,
        peakCeilingDbfs = -0.5f,
        isSpeakerRoute = false,
        profileDescription = "35 Hz neutral HPF, conservative spatial cues & -0.5 dBFS cap until route is verified"
    );

    fun activeFilterSummary(mode: SpatialAudioMode): String {
        val isCinema = mode == SpatialAudioMode.IMMERSIVE_CINEMA
        val shelfHz = if (isCinema) bassShelfCinemaHz else bassShelfStandardHz
        val maxDb = if (isCinema) maxBassGainCinemaDb else maxBassGainStandardDb
        return "${hpFilterHz} Hz HPF • ${shelfHz} Hz Shelf (+${"%.1f".format(maxDb)} dB max) • ${"%.1f".format(peakCeilingDbfs)} dBFS cap"
    }
}

data class SpatialAudioConfig(
    val enabled: Boolean = false,
    val mode: SpatialAudioMode = SpatialAudioMode.WIDE_STEREO,
    val preset: SpatialAudioPreset? = SpatialAudioPreset.NATURAL,
    val spatialIntensity: Float = SpatialAudioPreset.NATURAL.spatialIntensity,
    val stereoWidth: Float = SpatialAudioPreset.NATURAL.stereoWidth,
    val surroundDepth: Float = SpatialAudioPreset.NATURAL.surroundDepth,
    val frontRearPosition: Float = SpatialAudioPreset.NATURAL.frontRearPosition,
    val roomSize: Float = SpatialAudioPreset.NATURAL.roomSize,
    val earlyReflection: Float = SpatialAudioPreset.NATURAL.earlyReflection,
    val bassEnhancement: Float = SpatialAudioPreset.NATURAL.bassEnhancement,
    val crossfeed: Float = SpatialAudioPreset.NATURAL.crossfeed
) {
    fun clamped(): SpatialAudioConfig = copy(
        spatialIntensity = spatialIntensity.coerceIn(0f, 1f),
        stereoWidth = stereoWidth.coerceIn(0f, 1f),
        surroundDepth = surroundDepth.coerceIn(0f, 1f),
        frontRearPosition = frontRearPosition.coerceIn(-1f, 1f),
        roomSize = roomSize.coerceIn(0f, 1f),
        earlyReflection = earlyReflection.coerceIn(0f, 1f),
        bassEnhancement = bassEnhancement.coerceIn(0f, 1f),
        crossfeed = crossfeed.coerceIn(0f, 1f)
    )

    companion object {
        val DEFAULT = SpatialAudioConfig()

        fun fromModeDefaults(mode: SpatialAudioMode, enabled: Boolean): SpatialAudioConfig =
            SpatialAudioConfig(
                enabled = enabled,
                mode = mode,
                preset = null,
                spatialIntensity = mode.defaultIntensity,
                stereoWidth = mode.defaultWidth,
                surroundDepth = mode.defaultDepth,
                frontRearPosition = mode.defaultFrontRear,
                roomSize = mode.defaultRoomSize,
                earlyReflection = mode.defaultEarlyReflection,
                bassEnhancement = mode.defaultBass,
                crossfeed = mode.defaultCrossfeed
            )

        fun fromPreset(preset: SpatialAudioPreset, enabled: Boolean): SpatialAudioConfig =
            SpatialAudioConfig(
                enabled = enabled,
                mode = preset.mode,
                preset = preset,
                spatialIntensity = preset.spatialIntensity,
                stereoWidth = preset.stereoWidth,
                surroundDepth = preset.surroundDepth,
                frontRearPosition = preset.frontRearPosition,
                roomSize = preset.roomSize,
                earlyReflection = preset.earlyReflection,
                bassEnhancement = preset.bassEnhancement,
                crossfeed = preset.crossfeed
            )
    }
}

/**
 * Live developer diagnostics reported directly by [SpatialAudioProcessor] & [NativeSpatialAudioDsp].
 * Never reports "Native DSP Active" unless native calls > 0 and live PCM frames are flowing.
 */
data class SpatialAudioDiagnostics(
    val activeMode: SpatialAudioMode = SpatialAudioMode.WIDE_STEREO,
    val activeRoute: SpatialOutputRoute = SpatialOutputRoute.UNKNOWN,
    val routeDetectionSource: String = "Undetermined (awaiting active playback route)",
    val nativeLibraryLoaded: Boolean = false,
    val nativeHandleReady: Boolean = false,
    val processorInitialized: Boolean = false,
    val processorConfigured: Boolean = false,
    val receivingPcm: Boolean = false,
    val dspBypassed: Boolean = true,
    val hasMeasuredHrir: Boolean = false,
    val hrirDatasetStatus: HrirDatasetStatus = HrirDatasetStatus.NOT_BUNDLED,
    val hrirDatasetDetail: String = "No licensed measured HRIR/SOFA dataset bundled",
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
    val lastErrorOrFallbackReason: String? = null
) {
    val isNativeDspActivelyProcessing: Boolean
        get() = usingNativeDsp && receivingPcm && totalFramesProcessed > 0L && nativeCallCount > 0L && !dspBypassed

    /**
     * Honest 3-way spatial processing indicator:
     *   - Built-in / Bluetooth Speaker -> Speaker-Optimized Spatial Processing
     *   - Licensed measured HRIR loaded on headphone/system route -> Measured HRIR Convolution
     *   - Otherwise -> Approximate Parametric HRTF
     */
    val spatialProcessingIndicator: SpatialProcessingIndicator
        get() = when {
            activeRoute.isSpeakerRoute -> SpatialProcessingIndicator.SPEAKER_OPTIMIZED_SPATIAL
            hasMeasuredHrir -> SpatialProcessingIndicator.MEASURED_HRIR_CONVOLUTION
            else -> SpatialProcessingIndicator.APPROXIMATE_PARAMETRIC_HRTF
        }

    val hrtfModelLabel: String
        get() = spatialProcessingIndicator.label

    val activeProtectionFilterSummary: String
        get() = activeRoute.activeFilterSummary(activeMode)
}

/**
 * Loudness-matched A/B comparison result for one mode on an identical PCM stimulus.
 */
data class SpatialAbModeResult(
    val modeName: String,
    val rmsDbfs: Float,
    val peakDbfs: Float,
    val midEnergyDbfs: Float,
    val sideEnergyDbfs: Float,
    val sideToMidRatio: Float,
    val stereoCorrelation: Float,
    val monoPhaseRetentionDb: Float,
    val lowBand80HzDb: Float,
    val midBand1kHzDb: Float,
    val highBand38kHzDb: Float,
    val loudnessMatchedDiffDb: Float,
    val processingLatencyUs: Long,
    val framesProcessed: Int,
    val usedNativeBackend: Boolean
)
