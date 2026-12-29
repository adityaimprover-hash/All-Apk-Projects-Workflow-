package com.offline.musicplayer.core.audio.effects

import com.offline.musicplayer.core.audio.engine.FloatOutputState

import com.offline.musicplayer.core.audio.spatial.SpatialAudioConfig

enum class SoundEffectType(
    val displayName: String,
    val shortSummary: String,
    val category: String
) {
    CONCERT_HALL(
        displayName = "Concert Hall",
        shortSummary = "Realistic 8-tap hall reflections & smooth vocal-protected FDN reverb tail",
        category = "Acoustic Space"
    ),
    STUDIO_ROOM(
        displayName = "Studio Room",
        shortSummary = "Tight damped studio ambience with crisp transients and clear vocals",
        category = "Acoustic Space"
    ),
    TUBE_AMP(
        displayName = "Tube Amp",
        shortSummary = "Analog triode harmonic saturation with warm coloration & smooth soft clipping",
        category = "Analog & Tone"
    ),
    CLARITY(
        displayName = "Clarity",
        shortSummary = "Vocal/instrument presence & detail with dynamic anti-harshness protection",
        category = "Analog & Tone"
    ),
    BASS_BOOST(
        displayName = "Bass Boost",
        shortSummary = "Route-aware deep low-frequency shelf with anti-mud dip & headroom protection",
        category = "Analog & Tone"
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
    val concertHallEnabled: Boolean = false,
    val concertHallIntensity: Float = 0.60f,
    val concertHallDecay: Float = 0.65f,
    val concertHallRoomSize: Float = 0.72f,
    val concertHallWetMix: Float = 0.45f,
    val studioRoomEnabled: Boolean = false,
    val studioRoomIntensity: Float = 0.55f,
    val studioRoomAmbience: Float = 0.45f,
    val tubeAmpEnabled: Boolean = false,
    val tubeAmpIntensity: Float = 0.55f,
    val tubeAmpWarmth: Float = 0.50f,
    val clarityEnabled: Boolean = false,
    val clarityIntensity: Float = 0.55f,
    val clarityPresence: Float = 0.50f,
    val bassBoostEnabled: Boolean = false,
    val bassBoostIntensity: Float = 0.55f,
    val bassBoostDepth: Float = 0.50f
) {
    val activeEffects: List<SoundEffectType>
        get() = buildList {
            if (concertHallEnabled) add(SoundEffectType.CONCERT_HALL)
            if (studioRoomEnabled) add(SoundEffectType.STUDIO_ROOM)
            if (tubeAmpEnabled) add(SoundEffectType.TUBE_AMP)
            if (clarityEnabled) add(SoundEffectType.CLARITY)
            if (bassBoostEnabled) add(SoundEffectType.BASS_BOOST)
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
        tubeAmpIntensity = tubeAmpIntensity.coerceIn(0f, 1f),
        tubeAmpWarmth = tubeAmpWarmth.coerceIn(0f, 1f),
        clarityIntensity = clarityIntensity.coerceIn(0f, 1f),
        clarityPresence = clarityPresence.coerceIn(0f, 1f),
        bassBoostIntensity = bassBoostIntensity.coerceIn(0f, 1f),
        bassBoostDepth = bassBoostDepth.coerceIn(0f, 1f)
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
        }
    }

    companion object {
        val DEFAULT = SoundEffectsConfig()
    }
}

object SoundEffectsCompatibilityAnalyzer {
    fun analyze(
        sfx: SoundEffectsConfig,
        spatial: SpatialAudioConfig
    ): List<SoundEffectsCompatibilityAdvisory> {
        if (!sfx.isEffectivelyProcessing) return emptyList()
        val advisories = mutableListOf<SoundEffectsCompatibilityAdvisory>()
        val activeRooms = listOf(
            sfx.concertHallEnabled to "Concert Hall",
            sfx.studioRoomEnabled to "Studio Room"
        ).filter { it.first }.map { it.second }

        if (activeRooms.size >= 2) {
            advisories.add(
                SoundEffectsCompatibilityAdvisory(
                    severity = CompatibilitySeverity.INFO,
                    title = "Both Acoustic Spaces Stacked (${activeRooms.joinToString(" + ")})",
                    detail = "Wet-sum energy normalization is active to prevent reverb overload; using one room at a time yields the clearest acoustic space."
                )
            )
        }
        if (spatial.enabled) {
            if (activeRooms.isNotEmpty() && spatial.mode.hasAcousticAmbience) {
                advisories.add(
                    SoundEffectsCompatibilityAdvisory(
                        severity = CompatibilitySeverity.WARNING,
                        title = "Stacked Reverb: Spatial ${spatial.mode.displayName} + ${activeRooms.joinToString(", ")}",
                        detail = "Sound Effects reverb wet mix is automatically moderated (0.72x) with vocal-band protection to prevent muddy reflections."
                    )
                )
            }
            if (sfx.bassBoostEnabled && spatial.bassEnhancement >= 0.55f && sfx.bassBoostIntensity >= 0.65f) {
                advisories.add(
                    SoundEffectsCompatibilityAdvisory(
                        severity = CompatibilitySeverity.INFO,
                        title = "Dual Low-End Boost Active",
                        detail = "Both Spatial Bass and Bass Boost are high; route-aware HPF, 255 Hz anti-mud dip, and 4x true-peak limiter are protecting headroom."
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
    val activeRouteLabel: String = "Unknown / System Output",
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
    val low65HzGainDb: Float,
    val presence2700HzGainDb: Float,
    val processingLatencyUs: Long,
    val usedNativeBackend: Boolean
)
