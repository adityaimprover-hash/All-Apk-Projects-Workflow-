package com.offline.musicplayer.core.audio.spatial

import com.offline.musicplayer.core.audio.engine.FloatOutputState

/**
 * Five genuinely independent Spatial Audio DSP modes (V33).
 * Natural has been completely removed and replaced with 3D Surround.
 * Deep Space is preserved 100% unchanged from V31.
 */
enum class SpatialAudioMode(
    val modeId: Int,
    val displayName: String,
    val introduction: String,
    val hasAcousticAmbience: Boolean,
    val supportsMeasuredHrir: Boolean
) {
    WIDE_STEREO(
        modeId = 0,
        displayName = "Wide Stereo",
        introduction = "Expands stereo width and improves instrument separation.",
        hasAcousticAmbience = false,
        supportsMeasuredHrir = false
    ),
    SURROUND_3D(
        modeId = 1,
        displayName = "3D Surround",
        introduction = "Creates a natural three-dimensional soundstage with binaural front, side and rear spatial cues while preserving clear centered vocals.",
        hasAcousticAmbience = false,
        supportsMeasuredHrir = true
    ),
    IMMERSIVE(
        modeId = 2,
        displayName = "Immersive",
        introduction = "Creates a deeper, more enveloping spatial listening experience.",
        hasAcousticAmbience = true,
        supportsMeasuredHrir = false
    ),
    CINEMA(
        modeId = 3,
        displayName = "Cinema",
        introduction = "Enhances front-stage depth, dialogue presence and cinematic ambience.",
        hasAcousticAmbience = true,
        supportsMeasuredHrir = false
    ),
    DEEP_SPACE(
        modeId = 4,
        displayName = "Deep Space",
        introduction = "Creates expansive atmospheric depth with immersive spatial ambience.",
        hasAcousticAmbience = true,
        supportsMeasuredHrir = false
    );

    companion object {
        fun fromStoredName(name: String?): SpatialAudioMode = when (name) {
            "IMMERSIVE_CINEMA" -> CINEMA
            "NATURAL" -> WIDE_STEREO
            else -> entries.firstOrNull { it.name == name } ?: WIDE_STEREO
        }
    }
}

enum class SpatialProcessingIndicator(val label: String) {
    APPROXIMATE_PARAMETRIC_HRTF("Approximate Parametric HRTF"),
    MEASURED_HRIR_CONVOLUTION("Measured HRIR Convolution"),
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
        bassShelfStandardHz = 105,
        bassShelfCinemaHz = 95,
        maxBassGainStandardDb = 7.0f,
        maxBassGainCinemaDb = 8.2f,
        peakCeilingDbfs = -0.3f,
        isSpeakerRoute = false,
        profileDescription = "28 Hz subsonic HPF, full binaural HRTF rendering & -0.3 dBFS ceiling"
    ),
    USB_HEADPHONES(
        label = "USB Audio / DAC",
        profileId = 0,
        hpFilterHz = 28,
        bassShelfStandardHz = 105,
        bassShelfCinemaHz = 95,
        maxBassGainStandardDb = 7.0f,
        maxBassGainCinemaDb = 8.2f,
        peakCeilingDbfs = -0.3f,
        isSpeakerRoute = false,
        profileDescription = "28 Hz subsonic HPF, full binaural HRTF rendering & -0.3 dBFS ceiling"
    ),
    BLUETOOTH_HEADPHONES(
        label = "Bluetooth Headphones",
        profileId = 1,
        hpFilterHz = 28,
        bassShelfStandardHz = 105,
        bassShelfCinemaHz = 95,
        maxBassGainStandardDb = 7.0f,
        maxBassGainCinemaDb = 8.2f,
        peakCeilingDbfs = -0.7f,
        isSpeakerRoute = false,
        profileDescription = "28 Hz subsonic HPF, binaural processing (0.94x) & -0.7 dBFS A2DP/LE headroom cap"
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
        profileDescription = "58 Hz driver-protection HPF, 115 Hz shelf (+4.2 dB max) & speaker-optimized spatial stage"
    ),
    BLUETOOTH_SPEAKER(
        label = "Bluetooth Speaker",
        profileId = 3,
        hpFilterHz = 42,
        bassShelfStandardHz = 105,
        bassShelfCinemaHz = 95,
        maxBassGainStandardDb = 7.0f,
        maxBassGainCinemaDb = 8.2f,
        peakCeilingDbfs = -0.3f,
        isSpeakerRoute = true,
        profileDescription = "42 Hz sub-bass HPF, speaker-optimized spatial width/depth & mono-safe phase guard"
    ),
    UNKNOWN(
        label = "Unknown / System Output",
        profileId = 4,
        hpFilterHz = 35,
        bassShelfStandardHz = 105,
        bassShelfCinemaHz = 95,
        maxBassGainStandardDb = 5.8f,
        maxBassGainCinemaDb = 6.8f,
        peakCeilingDbfs = -0.5f,
        isSpeakerRoute = false,
        profileDescription = "35 Hz neutral HPF, balanced spatial cues & -0.5 dBFS cap until active route is verified"
    );

    fun activeFilterSummary(mode: SpatialAudioMode): String {
        val isCinemaOrDeep = mode == SpatialAudioMode.CINEMA || mode == SpatialAudioMode.DEEP_SPACE
        val shelfHz = if (isCinemaOrDeep) bassShelfCinemaHz else bassShelfStandardHz
        val maxDb = if (isCinemaOrDeep) maxBassGainCinemaDb else maxBassGainStandardDb
        return "${hpFilterHz} Hz HPF • ${shelfHz} Hz Shelf (+${"%.1f".format(maxDb)} dB max) • ${"%.1f".format(peakCeilingDbfs)} dBFS cap"
    }
}

data class SpatialAudioConfig(
    val enabled: Boolean = false,
    val mode: SpatialAudioMode = SpatialAudioMode.WIDE_STEREO,
    val spatialIntensity: Float = DEFAULT_SPATIAL_INTENSITY,
    val bassEnhancement: Float = DEFAULT_BASS_ENHANCEMENT
) {
    fun clamped(): SpatialAudioConfig = copy(
        spatialIntensity = spatialIntensity.coerceIn(0f, 1f),
        bassEnhancement = bassEnhancement.coerceIn(0f, 1f)
    )

    companion object {
        // PRESERVED UNCHANGED FROM V31
        const val DEFAULT_SPATIAL_INTENSITY = 0.65f
        const val DEFAULT_BASS_ENHANCEMENT = 0.30f

        val DEFAULT = SpatialAudioConfig()

        fun forMode(
            mode: SpatialAudioMode,
            enabled: Boolean = true,
            spatialIntensity: Float = DEFAULT_SPATIAL_INTENSITY,
            bassEnhancement: Float = DEFAULT_BASS_ENHANCEMENT
        ): SpatialAudioConfig = SpatialAudioConfig(
            enabled = enabled,
            mode = mode,
            spatialIntensity = spatialIntensity,
            bassEnhancement = bassEnhancement
        ).clamped()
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
    val hrirDatasetName: String = "None (Fallback)",
    val hrirDatasetType: String = "Parametric Fallback",
    val hrirLoadStatus: String = "Not Loaded",
    val hrirValidationStatus: String = "Pending",
    val hrirDirectionCount: Int = 0,
    val hrirTapCount: Int = 0,
    val hrirSampleRateHz: Int = 0,
    val hrirReceiverCount: Int = 0,
    val hrirHasElevation: Boolean = false,
    val hrirInterpolationMethod: String = "Approximate Parametric HRTF",
    val hrirMemoryUsageBytes: Long = 0L,
    val hrirMeasuredConvolvedBlocks: Long = 0L,
    val hrirFallbackActive: Boolean = true,
    val hrirFallbackReason: String? = "No measured HRIR loaded yet",
    val totalFramesProcessed: Long = 0L,
    val activeSampleRateHz: Int = 0,
    val inputChannelCount: Int = 0,
    val activeEncodingLabel: String = "Not configured",
    val inputEncodingLabel: String = "Not configured",
    val internalDspPrecisionLabel: String = "Float32",
    val outputEncodingLabel: String = "Not configured",
    val spatialInputEncodingLabel: String = "Not configured",
    val spatialOutputEncodingLabel: String = "Not configured",
    val soundEffectsInputEncodingLabel: String = "Not configured",
    val soundEffectsOutputEncodingLabel: String = "Not configured",
    val audioTrackEncodingLabel: String = "Unconfirmed (Awaiting AudioTrack)",
    val floatOutputState: FloatOutputState = FloatOutputState.AWAITING_STREAM,
    val floatOutputNegotiated: Boolean = false,
    val pcm16FallbackActive: Boolean = false,
    val floatOutputStatusLabel: String = FloatOutputState.AWAITING_STREAM.code,
    val floatFallbackReason: String? = null,
    val pcmConversionCount: Long = 0L,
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
    val usedNativeBackend: Boolean,
    val leftSourceIldLowDb: Float = 0f,
    val leftSourceIldHighDb: Float = 0f,
    val leftSourceItdMs: Float = 0f
)
