package com.offline.musicplayer.core.audio.effects

import com.offline.musicplayer.core.audio.spatial.SpatialAudioConfig
import com.offline.musicplayer.core.audio.spatial.SpatialAudioMode

enum class SoundEffectType(
    val displayName: String,
    val shortSummary: String,
    val category: String
) {
    CONCERT_HALL(
        displayName = "Concert Hall",
        shortSummary = "Symphonic hall early reflections & smooth long FDN reverb tail",
        category = "Acoustic Space"
    ),
    STUDIO_ROOM(
        displayName = "Studio Room",
        shortSummary = "Tight damped studio ambience keeping vocals and instruments crisp",
        category = "Acoustic Space"
    ),
    LARGE_ROOM(
        displayName = "Large Room",
        shortSummary = "Wide acoustic hall reflections with adjustable dimensions & decay",
        category = "Acoustic Space"
    ),
    TUBE_AMP(
        displayName = "Tube Amp",
        shortSummary = "Analog triode harmonic saturation with warm coloration & soft clipping",
        category = "Analog & Tone"
    ),
    CLARITY(
        displayName = "Clarity",
        shortSummary = "Controlled vocal/instrument presence with dynamic anti-harshness guard",
        category = "Analog & Tone"
    ),
    BASS_BOOST(
        displayName = "Bass Boost",
        shortSummary = "Deep low-frequency shelf with anti-mud dip & headroom protection",
        category = "Analog & Tone"
    ),
    VIRTUAL_SURROUND(
        displayName = "Virtual Surround",
        shortSummary = "Stereo headphone width & mono-compatible decorrelation (not discrete multichannel)",
        category = "Headphone Stage"
    )
}

enum class CompatibilitySeverity { INFO, WARNING }

data class SoundEffectsCompatibilityAdvisory(
    val severity: CompatibilitySeverity,
    val title: String,
    val detail: String
)

data class SoundEffectsConfig(
    val masterEnabled: Boolean = false,
    val abBypassDry: Boolean = false,

    // A. Concert Hall
    val concertHallEnabled: Boolean = false,
    val concertHallIntensity: Float = 0.60f,
    val concertHallDecay: Float = 0.65f,
    val concertHallRoomSize: Float = 0.72f,
    val concertHallWetMix: Float = 0.45f,

    // B. Studio Room
    val studioRoomEnabled: Boolean = false,
    val studioRoomIntensity: Float = 0.55f,
    val studioRoomAmbience: Float = 0.45f,

    // C. Large Room
    val largeRoomEnabled: Boolean = false,
    val largeRoomIntensity: Float = 0.60f,
    val largeRoomDimensions: Float = 0.68f,
    val largeRoomDecay: Float = 0.55f,

    // D. Tube Amp
    val tubeAmpEnabled: Boolean = false,
    val tubeAmpIntensity: Float = 0.55f,
    val tubeAmpWarmth: Float = 0.50f,

    // E. Clarity
    val clarityEnabled: Boolean = false,
    val clarityIntensity: Float = 0.55f,
    val clarityPresence: Float = 0.50f,

    // F. Bass Boost
    val bassBoostEnabled: Boolean = false,
    val bassBoostIntensity: Float = 0.55f,
    val bassBoostDepth: Float = 0.50f,

    // G. Virtual Surround (Stereo headphone enhancement)
    val virtualSurroundEnabled: Boolean = false,
    val virtualSurroundIntensity: Float = 0.60f,
    val virtualSurroundWidth: Float = 0.65f
) {
    val activeEffects: List<SoundEffectType>
        get() = buildList {
            if (concertHallEnabled) add(SoundEffectType.CONCERT_HALL)
            if (studioRoomEnabled) add(SoundEffectType.STUDIO_ROOM)
            if (largeRoomEnabled) add(SoundEffectType.LARGE_ROOM)
            if (tubeAmpEnabled) add(SoundEffectType.TUBE_AMP)
            if (clarityEnabled) add(SoundEffectType.CLARITY)
            if (bassBoostEnabled) add(SoundEffectType.BASS_BOOST)
            if (virtualSurroundEnabled) add(SoundEffectType.VIRTUAL_SURROUND)
        }

    val isEffectivelyProcessing: Boolean
        get() = masterEnabled && !abBypassDry && activeEffects.isNotEmpty()

    fun clamped(): SoundEffectsConfig = copy(
        concertHallIntensity = concertHallIntensity.coerceIn(0f, 1f),
        concertHallDecay = concertHallDecay.coerceIn(0f, 1f),
        concertHallRoomSize = concertHallRoomSize.coerceIn(0f, 1f),
        concertHallWetMix = concertHallWetMix.coerceIn(0f, 1f),
        studioRoomIntensity = studioRoomIntensity.coerceIn(0f, 1f),
        studioRoomAmbience = studioRoomAmbience.coerceIn(0f, 1f),
        largeRoomIntensity = largeRoomIntensity.coerceIn(0f, 1f),
        largeRoomDimensions = largeRoomDimensions.coerceIn(0f, 1f),
        largeRoomDecay = largeRoomDecay.coerceIn(0f, 1f),
        tubeAmpIntensity = tubeAmpIntensity.coerceIn(0f, 1f),
        tubeAmpWarmth = tubeAmpWarmth.coerceIn(0f, 1f),
        clarityIntensity = clarityIntensity.coerceIn(0f, 1f),
        clarityPresence = clarityPresence.coerceIn(0f, 1f),
        bassBoostIntensity = bassBoostIntensity.coerceIn(0f, 1f),
        bassBoostDepth = bassBoostDepth.coerceIn(0f, 1f),
        virtualSurroundIntensity = virtualSurroundIntensity.coerceIn(0f, 1f),
        virtualSurroundWidth = virtualSurroundWidth.coerceIn(0f, 1f)
    )

    fun resetEffect(type: SoundEffectType): SoundEffectsConfig {
        val d = DEFAULT
        return when (type) {
            SoundEffectType.CONCERT_HALL -> copy(
                concertHallEnabled = d.concertHallEnabled,
                concertHallIntensity = d.concertHallIntensity,
                concertHallDecay = d.concertHallDecay,
                concertHallRoomSize = d.concertHallRoomSize,
                concertHallWetMix = d.concertHallWetMix
            )
            SoundEffectType.STUDIO_ROOM -> copy(
                studioRoomEnabled = d.studioRoomEnabled,
                studioRoomIntensity = d.studioRoomIntensity,
                studioRoomAmbience = d.studioRoomAmbience
            )
            SoundEffectType.LARGE_ROOM -> copy(
                largeRoomEnabled = d.largeRoomEnabled,
                largeRoomIntensity = d.largeRoomIntensity,
                largeRoomDimensions = d.largeRoomDimensions,
                largeRoomDecay = d.largeRoomDecay
            )
            SoundEffectType.TUBE_AMP -> copy(
                tubeAmpEnabled = d.tubeAmpEnabled,
                tubeAmpIntensity = d.tubeAmpIntensity,
                tubeAmpWarmth = d.tubeAmpWarmth
            )
            SoundEffectType.CLARITY -> copy(
                clarityEnabled = d.clarityEnabled,
                clarityIntensity = d.clarityIntensity,
                clarityPresence = d.clarityPresence
            )
            SoundEffectType.BASS_BOOST -> copy(
                bassBoostEnabled = d.bassBoostEnabled,
                bassBoostIntensity = d.bassBoostIntensity,
                bassBoostDepth = d.bassBoostDepth
            )
            SoundEffectType.VIRTUAL_SURROUND -> copy(
                virtualSurroundEnabled = d.virtualSurroundEnabled,
                virtualSurroundIntensity = d.virtualSurroundIntensity,
                virtualSurroundWidth = d.virtualSurroundWidth
            )
        }
    }

    companion object {
        val DEFAULT = SoundEffectsConfig()
    }
}

/**
 * Evaluates real-time compatibility between active Sound Effects and the independent Spatial Audio Engine.
 * Surfaces transparent advisories whenever stacked reverbs, double bass boost, or double stereo widening occur.
 */
object SoundEffectsCompatibilityAnalyzer {
    fun analyze(
        sfx: SoundEffectsConfig,
        spatial: SpatialAudioConfig
    ): List<SoundEffectsCompatibilityAdvisory> {
        if (!sfx.isEffectivelyProcessing) return emptyList()
        val advisories = mutableListOf<SoundEffectsCompatibilityAdvisory>()

        val activeRooms = listOf(
            sfx.concertHallEnabled to "Concert Hall",
            sfx.studioRoomEnabled to "Studio Room",
            sfx.largeRoomEnabled to "Large Room"
        ).filter { it.first }.map { it.second }

        if (activeRooms.size >= 2) {
            advisories.add(
                SoundEffectsCompatibilityAdvisory(
                    severity = CompatibilitySeverity.INFO,
                    title = "Multiple Acoustic Rooms Stacked (${activeRooms.joinToString(" + ")})",
                    detail = "Wet-sum energy normalization is active to prevent reverb overload; using one room at a time yields the clearest acoustic space."
                )
            )
        }

        if (spatial.enabled) {
            if (activeRooms.isNotEmpty() && spatial.mode != SpatialAudioMode.WIDE_STEREO) {
                advisories.add(
                    SoundEffectsCompatibilityAdvisory(
                        severity = CompatibilitySeverity.WARNING,
                        title = "Stacked Reverb: Spatial ${spatial.mode.displayName} + ${activeRooms.joinToString(", ")}",
                        detail = "Sound Effects reverb wet mix is automatically moderated (0.72x) to prevent muddy reflections."
                    )
                )
            }
            if (sfx.virtualSurroundEnabled) {
                advisories.add(
                    SoundEffectsCompatibilityAdvisory(
                        severity = CompatibilitySeverity.WARNING,
                        title = "Stacked Stereo Widening: Spatial ${spatial.mode.displayName} + Virtual Surround",
                        detail = "Virtual Surround stereo expansion is moderated (0.65x) with mono-safe Side decorrelation to prevent phase cancellation."
                    )
                )
            }
            if (sfx.bassBoostEnabled && spatial.bassEnhancement >= 0.55f && sfx.bassBoostIntensity >= 0.65f) {
                advisories.add(
                    SoundEffectsCompatibilityAdvisory(
                        severity = CompatibilitySeverity.INFO,
                        title = "Dual Low-End Boost Active",
                        detail = "Both Spatial Bass and Bass Boost are high; anti-mud 260 Hz dip and -0.3 dBFS soft-knee limiter are protecting headroom."
                    )
                )
            }
        }
        return advisories
    }
}

data class SoundEffectsDiagnostics(
    val nativeLibraryLoaded: Boolean = false,
    val nativeHandleReady: Boolean = false,
    val processorInitialized: Boolean = false,
    val processorConfigured: Boolean = false,
    val receivingPcm: Boolean = false,
    val effectivelyBypassed: Boolean = true,
    val totalFramesProcessed: Long = 0L,
    val activeSampleRateHz: Int = 0,
    val inputChannelCount: Int = 0,
    val activeEncodingLabel: String = "Not configured",
    val usingNativeDsp: Boolean = false,
    val nativeCallCount: Long = 0L,
    val kotlinFallbackCallCount: Long = 0L,
    val inputRmsDbfs: Float = -96f,
    val outputRmsDbfs: Float = -96f,
    val inputPeakDbfs: Float = -96f,
    val outputPeakDbfs: Float = -96f,
    val lastProcessingLatencyUs: Long = 0L,
    val spatialAudioCoActive: Boolean = false,
    val compatibilityAdvisories: List<SoundEffectsCompatibilityAdvisory> = emptyList(),
    val lastErrorOrFallbackReason: String? = null
) {
    val isNativeDspActivelyProcessing: Boolean
        get() = usingNativeDsp && receivingPcm && totalFramesProcessed > 0L && nativeCallCount > 0L && !effectivelyBypassed
}

data class SoundEffectAbResult(
    val label: String,
    val rmsDbfs: Float,
    val peakDbfs: Float,
    val relDiffFromDryDb: Float,
    val sideToMidRatio: Float,
    val low65HzGainDb: Float,
    val presence2800HzGainDb: Float,
    val processingLatencyUs: Long,
    val usedNativeBackend: Boolean
)
