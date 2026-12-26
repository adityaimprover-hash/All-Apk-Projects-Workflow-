package com.offline.musicplayer.core.audio.spatial

/**
 * Four genuinely independent Spatial Audio DSP engines (separate signal-processing graphs):
 *   0 = Wide Stereo, 1 = 3D Surround (Virtual 5.0 Binaural), 2 = Immersive Cinema, 3 = Deep Space (Adaptive)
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
        subtitle = "Correlation-managed 4-zone M/S expansion, stable center vocals & mono-safe decorrelation",
        defaultIntensity = 0.72f,
        defaultWidth = 0.80f,
        defaultDepth = 0.25f,
        defaultFrontRear = 0.35f,
        defaultRoomSize = 0.25f,
        defaultEarlyReflection = 0.20f,
        defaultBass = 0.22f,
        defaultCrossfeed = 0.18f
    ),
    SURROUND_3D(
        modeId = 1,
        displayName = "3D Surround",
        subtitle = "Virtual 5.0 binaural ITD/ILD, Front/Rear pinna cues, 6-tap room reflections & optional 256-tap HRIR",
        defaultIntensity = 0.85f,
        defaultWidth = 0.72f,
        defaultDepth = 0.76f,
        defaultFrontRear = 0.10f,
        defaultRoomSize = 0.58f,
        defaultEarlyReflection = 0.52f,
        defaultBass = 0.30f,
        defaultCrossfeed = 0.22f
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
    ),
    DEEP_SPACE(
        modeId = 3,
        displayName = "Deep Space",
        subtitle = "PCM-adaptive spatial depth, dual-mono bloom, transient-preserving reflections & clean diffuse field",
        defaultIntensity = 0.88f,
        defaultWidth = 0.80f,
        defaultDepth = 0.82f,
        defaultFrontRear = -0.15f,
        defaultRoomSize = 0.78f,
        defaultEarlyReflection = 0.64f,
        defaultBass = 0.42f,
        defaultCrossfeed = 0.20f
    );

    companion object {
        fun fromStoredName(name: String?): SpatialAudioMode =
            entries.firstOrNull { it.name == name } ?: WIDE_STEREO
    }
}

/**
 * Preserved quick presets mapped onto the four independent V31 DSP engines.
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
        description = "Convincing correlation-managed stereo width with rock-solid center vocals",
        mode = SpatialAudioMode.WIDE_STEREO,
        spatialIntensity = 0.78f,
        stereoWidth = 0.88f,
        surroundDepth = 0.25f,
        frontRearPosition = 0.35f,
        roomSize = 0.30f,
        earlyReflection = 0.22f,
        bassEnhancement = 0.24f,
        crossfeed = 0.15f
    ),
    IMMERSIVE(
        displayName = "Immersive",
        description = "Virtual 5.0 3D Surround binaural localization with front/rear externalization",
        mode = SpatialAudioMode.SURROUND_3D,
        spatialIntensity = 0.86f,
        stereoWidth = 0.74f,
        surroundDepth = 0.78f,
        frontRearPosition = 0.08f,
        roomSize = 0.60f,
        earlyReflection = 0.54f,
        bassEnhancement = 0.32f,
        crossfeed = 0.22f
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
        description = "Responsive PCM-adaptive Deep Space depth across all recordings",
        mode = SpatialAudioMode.DEEP_SPACE,
        spatialIntensity = 0.90f,
        stereoWidth = 0.84f,
        surroundDepth = 0.86f,
        frontRearPosition = -0.20f,
        roomSize = 0.82f,
        earlyReflection = 0.68f,
        bassEnhancement = 0.45f,
        crossfeed = 0.20f
    );

    companion object {
        fun fromStoredName(name: String?): SpatialAudioPreset? =
            entries.firstOrNull { it.name == name }
    }
}

enum class SpatialProcessingIndicator(val label: String) {
    APPROXIMATE_PARAMETRIC_HRTF("Approximate Parametric HRTF"),
    MEASURED_HRIR_CONVOLUTION("Measured HRIR Convolution"),
    SYNTHETIC_HRIR_TEST_ONLY("Synthetic Test HRIR (Non-Measured)"),
    SPEAKER_OPTIMIZED_SPATIAL("Speaker-Optimized Spatial Processing")
}

enum class HrirDatasetStatus(val label: String) {
    NOT_BUNDLED("Not Bundled"),
    LOADED("Loaded (Licensed WAV)"),
    INVALID_OR_UNLICENSED("Rejected (Missing License / Invalid Format)")
}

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
        profileDescription = "28 Hz subsonic HPF, full binaural processing, crossfeed enabled & -0.3 dBTP ceiling"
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
        profileDescription = "28 Hz subsonic HPF, full binaural processing, crossfeed enabled & -0.3 dBTP ceiling"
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
        profileDescription = "28 Hz subsonic HPF, binaural processing (0.94x) & -0.7 dBTP A2DP/LE headroom cap"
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
        profileDescription = "35 Hz neutral HPF, balanced spatial cues & -0.5 dBTP cap until route is verified"
    );

    fun activeFilterSummary(mode: SpatialAudioMode): String {
        val isDeepLow = mode == SpatialAudioMode.IMMERSIVE_CINEMA || mode == SpatialAudioMode.DEEP_SPACE
        val shelfHz = if (isDeepLow) bassShelfCinemaHz else bassShelfStandardHz
        val maxDb = if (isDeepLow) maxBassGainCinemaDb else maxBassGainStandardDb
        return "${hpFilterHz} Hz HPF • ${shelfHz} Hz Shelf (+${"%.1f".format(maxDb)} dB max) • ${"%.1f".format(peakCeilingDbfs)} dBTP cap"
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
    val hrirProvenance: HrirProvenance = HrirProvenance.NONE,
    val binauralPositionCount: Int = 0,
    val binauralTapCount: Int = 0,
    val hrirLoadTimeUs: Long = 0L,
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

    val spatialProcessingIndicator: SpatialProcessingIndicator
        get() = when {
            activeRoute.isSpeakerRoute -> SpatialProcessingIndicator.SPEAKER_OPTIMIZED_SPATIAL
            hrirProvenance == HrirProvenance.SYNTHETIC_TEST_ONLY -> SpatialProcessingIndicator.SYNTHETIC_HRIR_TEST_ONLY
            hasMeasuredHrir -> SpatialProcessingIndicator.MEASURED_HRIR_CONVOLUTION
            else -> SpatialProcessingIndicator.APPROXIMATE_PARAMETRIC_HRTF
        }

    val hrtfModelLabel: String
        get() = spatialProcessingIndicator.label

    val activeProtectionFilterSummary: String
        get() = activeRoute.activeFilterSummary(activeMode)
}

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
