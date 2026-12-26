package com.offline.musicplayer.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Analytics
import androidx.compose.material.icons.filled.CompareArrows
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.offline.musicplayer.core.audio.effects.CompatibilitySeverity
import com.offline.musicplayer.core.audio.effects.SoundEffectAbResult
import com.offline.musicplayer.core.audio.effects.SoundEffectType
import com.offline.musicplayer.core.audio.effects.SoundEffectsConfig
import com.offline.musicplayer.core.audio.effects.SoundEffectsDiagnostics
import com.offline.musicplayer.core.audio.spatial.SpatialAudioConfig
import com.offline.musicplayer.ui.motion.LocalMotionSettings
import com.offline.musicplayer.ui.motion.MotionDurations
import com.offline.musicplayer.ui.motion.MotionEasings
import com.offline.musicplayer.ui.motion.TactileIconButton
import com.offline.musicplayer.ui.theme.AppWindowInsets
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SoundEffectsScreen(
    config: SoundEffectsConfig,
    spatialConfig: SpatialAudioConfig,
    diagnostics: SoundEffectsDiagnostics,
    onBack: () -> Unit,
    onMasterEnabledChange: (Boolean) -> Unit,
    onAbBypassDryChange: (Boolean) -> Unit,
    onConcertHallEnabledChange: (Boolean) -> Unit,
    onConcertHallIntensityChange: (Float) -> Unit,
    onConcertHallDecayChange: (Float) -> Unit,
    onConcertHallRoomSizeChange: (Float) -> Unit,
    onConcertHallWetMixChange: (Float) -> Unit,
    onStudioRoomEnabledChange: (Boolean) -> Unit,
    onStudioRoomIntensityChange: (Float) -> Unit,
    onStudioRoomAmbienceChange: (Float) -> Unit,
    onLargeRoomEnabledChange: (Boolean) -> Unit,
    onLargeRoomIntensityChange: (Float) -> Unit,
    onLargeRoomDimensionsChange: (Float) -> Unit,
    onLargeRoomDecayChange: (Float) -> Unit,
    onTubeAmpEnabledChange: (Boolean) -> Unit,
    onTubeAmpIntensityChange: (Float) -> Unit,
    onTubeAmpWarmthChange: (Float) -> Unit,
    onClarityEnabledChange: (Boolean) -> Unit,
    onClarityIntensityChange: (Float) -> Unit,
    onClarityPresenceChange: (Float) -> Unit,
    onBassBoostEnabledChange: (Boolean) -> Unit,
    onBassBoostIntensityChange: (Float) -> Unit,
    onBassBoostDepthChange: (Float) -> Unit,
    onVirtualSurroundEnabledChange: (Boolean) -> Unit,
    onVirtualSurroundIntensityChange: (Float) -> Unit,
    onVirtualSurroundWidthChange: (Float) -> Unit,
    onResetEffect: (SoundEffectType) -> Unit,
    onResetAll: () -> Unit,
    abResults: List<SoundEffectAbResult> = emptyList(),
    isRunningAbTest: Boolean = false,
    onRunAbVerification: () -> Unit = {}
) {
    val layoutDirection = LocalLayoutDirection.current
    val activeEffects = config.activeEffects

    Scaffold(
        contentWindowInsets = AppWindowInsets.screenContent,
        topBar = {
            TopAppBar(
                modifier = Modifier.testTag("sound_effects_top_bar"),
                windowInsets = AppWindowInsets.topBar,
                title = { Text("Sound Effects") },
                navigationIcon = {
                    TactileIconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("sound_effects_back_button")
                    ) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    TactileIconButton(
                        onClick = onResetAll,
                        modifier = Modifier.testTag("sound_effects_reset_all_icon")
                    ) {
                        Icon(Icons.Default.RestartAlt, contentDescription = "Reset All Sound Effects")
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(
                    top = padding.calculateTopPadding(),
                    start = padding.calculateStartPadding(layoutDirection),
                    end = padding.calculateEndPadding(layoutDirection)
                )
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(top = 8.dp, bottom = padding.calculateBottomPadding() + 24.dp)
                .testTag("sound_effects_content")
        ) {
            // Master Sound Effects Engine Card with smooth animated state color
            val sfxMotion = LocalMotionSettings.current
            val masterBg by animateColorAsState(
                targetValue = if (config.masterEnabled) {
                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                } else {
                    MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
                },
                animationSpec = sfxMotion.colorSpec(),
                label = "sfx_master_bg"
            )
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = masterBg),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("sound_effects_master_card")
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.GraphicEq,
                            contentDescription = null,
                            tint = if (config.masterEnabled) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(28.dp)
                        )
                        Spacer(modifier = Modifier.width(14.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Sound Effects Engine",
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            val subtitle = when {
                                !config.masterEnabled -> "Bypassed • Original PCM signal preserved"
                                config.abBypassDry -> "A/B Dry Preview • Effects temporarily bypassed"
                                activeEffects.isEmpty() -> "Enabled • Turn on one or more effects below"
                                diagnostics.isNativeDspActivelyProcessing ->
                                    "Native C++17 Active • ${activeEffects.size} effect(s) processing PCM"
                                diagnostics.receivingPcm && diagnostics.totalFramesProcessed > 0L ->
                                    "Kotlin Fallback Active • ${activeEffects.size} effect(s) processing PCM"
                                else -> "Armed (${activeEffects.size} active) • Play music to process PCM"
                            }
                            Text(
                                text = subtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.testTag("sound_effects_status_text")
                            )
                        }
                        Switch(
                            checked = config.masterEnabled,
                            onCheckedChange = onMasterEnabledChange,
                            modifier = Modifier.testTag("sound_effects_master_switch")
                        )
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        SfxStatusPill(
                            label = if (diagnostics.nativeLibraryLoaded && diagnostics.nativeHandleReady) {
                                "Backend: Native C++17"
                            } else {
                                "Backend: Kotlin Fallback"
                            },
                            highlighted = diagnostics.isNativeDspActivelyProcessing,
                            testTag = "sfx_status_backend"
                        )
                        SfxStatusPill(
                            label = when {
                                diagnostics.processorConfigured -> "Pipeline: Attached"
                                diagnostics.processorInitialized -> "Pipeline: Ready"
                                else -> "Pipeline: Detached"
                            },
                            highlighted = diagnostics.processorConfigured,
                            testTag = "sfx_status_pipeline"
                        )
                        SfxStatusPill(
                            label = "Active Effects: ${activeEffects.size}/7",
                            highlighted = config.isEffectivelyProcessing,
                            testTag = "sfx_status_count"
                        )
                    }
                }
            }

            // Active effects chip summary
            if (activeEffects.isNotEmpty()) {
                Spacer(modifier = Modifier.height(10.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("sfx_active_chips")
                ) {
                    activeEffects.forEach { effect ->
                        SfxStatusPill(
                            label = effect.displayName,
                            highlighted = config.isEffectivelyProcessing,
                            testTag = "sfx_active_chip_${effect.name.lowercase()}"
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            // Real-time A/B Comparison Switch (Live Dry vs Processed without stopping playback)
            Card(
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("sfx_live_ab_card")
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            imageVector = Icons.Default.CompareArrows,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Column {
                            Text(
                                text = "Real-Time A/B Compare",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = if (config.abBypassDry) "Listening to Original (Dry)" else "Listening to Processed (Wet)",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(
                            selected = config.abBypassDry,
                            enabled = config.masterEnabled,
                            onClick = { onAbBypassDryChange(true) },
                            label = { Text("A: Dry") },
                            modifier = Modifier.testTag("sfx_ab_dry_chip")
                        )
                        FilterChip(
                            selected = !config.abBypassDry,
                            enabled = config.masterEnabled,
                            onClick = { onAbBypassDryChange(false) },
                            label = { Text("B: FX") },
                            modifier = Modifier.testTag("sfx_ab_wet_chip")
                        )
                    }
                }
            }

            // Spatial Audio Compatibility Status & Advisories
            if (spatialConfig.enabled || diagnostics.compatibilityAdvisories.isNotEmpty()) {
                Spacer(modifier = Modifier.height(10.dp))
                Card(
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f)
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("sfx_spatial_compat_card")
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = if (diagnostics.compatibilityAdvisories.any { it.severity == CompatibilitySeverity.WARNING }) {
                                    Icons.Default.Warning
                                } else {
                                    Icons.Default.Info
                                },
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = if (spatialConfig.enabled) {
                                    "Chained with Spatial Audio (${spatialConfig.mode.displayName})"
                                } else {
                                    "Effect Stacking Diagnostics"
                                },
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        if (diagnostics.compatibilityAdvisories.isEmpty()) {
                            Text(
                                text = "Spatial Audio runs independently before Sound Effects with shared -0.3 dBFS anti-clipping protection.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        } else {
                            diagnostics.compatibilityAdvisories.forEach { adv ->
                                Text(
                                    text = "• ${adv.title}: ${adv.detail}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            // ==================== ACOUSTIC SPACE EFFECTS ====================
            SfxSectionHeader("Acoustic Space Simulation")

            EffectCard(
                type = SoundEffectType.CONCERT_HALL,
                masterEnabled = config.masterEnabled,
                enabled = config.concertHallEnabled,
                onToggle = onConcertHallEnabledChange,
                onReset = { onResetEffect(SoundEffectType.CONCERT_HALL) }
            ) {
                SfxSlider("Intensity", config.concertHallIntensity, "${pct(config.concertHallIntensity)}%", config.masterEnabled, "sfx_concert_intensity", onConcertHallIntensityChange)
                SfxSlider("Decay Time", config.concertHallDecay, "${"%.1f".format(0.8f + config.concertHallDecay * 2.4f)} s", config.masterEnabled, "sfx_concert_decay", onConcertHallDecayChange)
                SfxSlider("Room Size", config.concertHallRoomSize, "${pct(config.concertHallRoomSize)}%", config.masterEnabled, "sfx_concert_size", onConcertHallRoomSizeChange)
                SfxSlider("Wet / Dry Mix", config.concertHallWetMix, "${pct(config.concertHallWetMix)}%", config.masterEnabled, "sfx_concert_wet", onConcertHallWetMixChange)
            }

            Spacer(modifier = Modifier.height(10.dp))

            EffectCard(
                type = SoundEffectType.STUDIO_ROOM,
                masterEnabled = config.masterEnabled,
                enabled = config.studioRoomEnabled,
                onToggle = onStudioRoomEnabledChange,
                onReset = { onResetEffect(SoundEffectType.STUDIO_ROOM) }
            ) {
                SfxSlider("Intensity", config.studioRoomIntensity, "${pct(config.studioRoomIntensity)}%", config.masterEnabled, "sfx_studio_intensity", onStudioRoomIntensityChange)
                SfxSlider("Room Ambience", config.studioRoomAmbience, "${pct(config.studioRoomAmbience)}%", config.masterEnabled, "sfx_studio_ambience", onStudioRoomAmbienceChange)
            }

            Spacer(modifier = Modifier.height(10.dp))

            EffectCard(
                type = SoundEffectType.LARGE_ROOM,
                masterEnabled = config.masterEnabled,
                enabled = config.largeRoomEnabled,
                onToggle = onLargeRoomEnabledChange,
                onReset = { onResetEffect(SoundEffectType.LARGE_ROOM) }
            ) {
                SfxSlider("Intensity", config.largeRoomIntensity, "${pct(config.largeRoomIntensity)}%", config.masterEnabled, "sfx_large_intensity", onLargeRoomIntensityChange)
                SfxSlider("Room Dimensions", config.largeRoomDimensions, "${pct(config.largeRoomDimensions)}%", config.masterEnabled, "sfx_large_dimensions", onLargeRoomDimensionsChange)
                SfxSlider("Decay", config.largeRoomDecay, "${pct(config.largeRoomDecay)}%", config.masterEnabled, "sfx_large_decay", onLargeRoomDecayChange)
            }

            Spacer(modifier = Modifier.height(18.dp))

            // ==================== ANALOG & TONE EFFECTS ====================
            SfxSectionHeader("Analog Warmth & Clarity")

            EffectCard(
                type = SoundEffectType.TUBE_AMP,
                masterEnabled = config.masterEnabled,
                enabled = config.tubeAmpEnabled,
                onToggle = onTubeAmpEnabledChange,
                onReset = { onResetEffect(SoundEffectType.TUBE_AMP) }
            ) {
                SfxSlider("Saturation Intensity", config.tubeAmpIntensity, "${pct(config.tubeAmpIntensity)}%", config.masterEnabled, "sfx_tube_intensity", onTubeAmpIntensityChange)
                SfxSlider("Analog Warmth", config.tubeAmpWarmth, "${pct(config.tubeAmpWarmth)}%", config.masterEnabled, "sfx_tube_warmth", onTubeAmpWarmthChange)
            }

            Spacer(modifier = Modifier.height(10.dp))

            EffectCard(
                type = SoundEffectType.CLARITY,
                masterEnabled = config.masterEnabled,
                enabled = config.clarityEnabled,
                onToggle = onClarityEnabledChange,
                onReset = { onResetEffect(SoundEffectType.CLARITY) }
            ) {
                SfxSlider("Clarity Intensity", config.clarityIntensity, "${pct(config.clarityIntensity)}%", config.masterEnabled, "sfx_clarity_intensity", onClarityIntensityChange)
                SfxSlider("Vocal Presence", config.clarityPresence, "${pct(config.clarityPresence)}%", config.masterEnabled, "sfx_clarity_presence", onClarityPresenceChange)
            }

            Spacer(modifier = Modifier.height(10.dp))

            EffectCard(
                type = SoundEffectType.BASS_BOOST,
                masterEnabled = config.masterEnabled,
                enabled = config.bassBoostEnabled,
                onToggle = onBassBoostEnabledChange,
                onReset = { onResetEffect(SoundEffectType.BASS_BOOST) }
            ) {
                val shelfHz = (105f - config.bassBoostDepth * 40f).roundToInt()
                SfxSlider("Bass Intensity", config.bassBoostIntensity, "${pct(config.bassBoostIntensity)}%", config.masterEnabled, "sfx_bass_intensity", onBassBoostIntensityChange)
                SfxSlider("Sub-Bass Depth", config.bassBoostDepth, "$shelfHz Hz", config.masterEnabled, "sfx_bass_depth", onBassBoostDepthChange)
            }

            Spacer(modifier = Modifier.height(18.dp))

            // ==================== HEADPHONE STAGE EFFECT ====================
            SfxSectionHeader("Headphone Stereo Stage")

            EffectCard(
                type = SoundEffectType.VIRTUAL_SURROUND,
                masterEnabled = config.masterEnabled,
                enabled = config.virtualSurroundEnabled,
                onToggle = onVirtualSurroundEnabledChange,
                onReset = { onResetEffect(SoundEffectType.VIRTUAL_SURROUND) }
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(bottom = 4.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Headphones,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Optimized for stereo headphones • Mono-compatible Side decorrelation",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                SfxSlider("Intensity", config.virtualSurroundIntensity, "${pct(config.virtualSurroundIntensity)}%", config.masterEnabled, "sfx_vs_intensity", onVirtualSurroundIntensityChange)
                SfxSlider("Stereo Width", config.virtualSurroundWidth, "${pct(config.virtualSurroundWidth)}%", config.masterEnabled, "sfx_vs_width", onVirtualSurroundWidthChange)
            }

            Spacer(modifier = Modifier.height(16.dp))

            OutlinedButton(
                onClick = onResetAll,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("sound_effects_reset_all_button")
            ) {
                Icon(Icons.Default.RestartAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text("Reset All Sound Effects")
            }

            HorizontalDivider(modifier = Modifier.padding(vertical = 18.dp))

            // Developer DSP Diagnostics & Reproducible A/B PCM Verifier
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Icon(
                    imageVector = Icons.Default.Analytics,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Sound Effects DSP Diagnostics",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            Spacer(modifier = Modifier.height(8.dp))

            Card(
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("sound_effects_diagnostics_card")
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    SfxDiagRow("DSP Status", when {
                        diagnostics.isNativeDspActivelyProcessing -> "Native C++17 (Active)"
                        diagnostics.receivingPcm && diagnostics.effectivelyBypassed -> "Bypassed (Pass-through)"
                        diagnostics.receivingPcm -> "Kotlin Fallback (Active)"
                        diagnostics.nativeHandleReady -> "Native C++17 (Idle)"
                        else -> "Kotlin Fallback (Idle)"
                    })
                    SfxDiagRow("Pipeline Position", "Decoder -> Spatial -> Sound Effects -> Limiter")
                    SfxDiagRow("PCM Frames Processed", diagnostics.totalFramesProcessed.toString())
                    SfxDiagRow("Native / Fallback Calls", "${diagnostics.nativeCallCount} / ${diagnostics.kotlinFallbackCallCount}")
                    SfxDiagRow("Audio Format", if (diagnostics.activeSampleRateHz > 0) {
                        "${diagnostics.activeSampleRateHz} Hz • ${diagnostics.inputChannelCount}ch • ${diagnostics.activeEncodingLabel}"
                    } else "Waiting for track")
                    SfxDiagRow("Input RMS / Peak", "${"%.1f".format(diagnostics.inputRmsDbfs)} / ${"%.1f".format(diagnostics.inputPeakDbfs)} dBFS")
                    SfxDiagRow("Output RMS / Peak", "${"%.1f".format(diagnostics.outputRmsDbfs)} / ${"%.1f".format(diagnostics.outputPeakDbfs)} dBFS")
                    SfxDiagRow("Block Latency", "${diagnostics.lastProcessingLatencyUs} µs")
                    SfxDiagRow("Spatial Audio Co-Active", if (spatialConfig.enabled) "Yes (${spatialConfig.mode.displayName})" else "No")
                    SfxDiagRow("Output Limiter", "4x Oversampled True-Peak (-0.3 dBTP, 8-sample lookahead)")
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            OutlinedButton(
                onClick = onRunAbVerification,
                enabled = !isRunningAbTest,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("sound_effects_ab_verify_button")
            ) {
                Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text(if (isRunningAbTest) "Running PCM A/B Measurement..." else "Run Per-Effect PCM A/B Verification")
            }

            if (abResults.isNotEmpty()) {
                Spacer(modifier = Modifier.height(10.dp))
                Card(
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("sound_effects_ab_results_card")
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        val backend = if (abResults.first().usedNativeBackend) "Native C++17" else "Kotlin DSP"
                        Text(
                            text = "Measured PCM Output Comparison ($backend)",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.primary
                        )
                        abResults.forEach { r ->
                            Text(
                                text = "${r.label}: RMS ${"%.1f".format(r.rmsDbfs)}dB Pk ${"%.1f".format(r.peakDbfs)}dB | " +
                                    "Δ ${"%.1f".format(r.relDiffFromDryDb)}dB | S/M ${"%.2f".format(r.sideToMidRatio)} | " +
                                    "65Hz ${"%+.1f".format(r.low65HzGainDb)}dB | 2.8k ${"%+.1f".format(r.presence2800HzGainDb)}dB | ${r.processingLatencyUs}µs",
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SfxSectionHeader(title: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 8.dp)
    ) {
        Icon(
            imageVector = Icons.Default.Tune,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(16.dp)
        )
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary
        )
    }
}

@Composable
private fun EffectCard(
    type: SoundEffectType,
    masterEnabled: Boolean,
    enabled: Boolean,
    onToggle: (Boolean) -> Unit,
    onReset: () -> Unit,
    controls: @Composable () -> Unit
) {
    val active = masterEnabled && enabled
    val cardMotion = LocalMotionSettings.current
    val cardColor by animateColorAsState(
        targetValue = if (active) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
        } else {
            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
        },
        animationSpec = cardMotion.colorSpec(),
        label = "sfx_card_bg_${type.name}"
    )
    val cardBorder by animateColorAsState(
        targetValue = if (active) MaterialTheme.colorScheme.primary.copy(alpha = 0.65f)
        else MaterialTheme.colorScheme.outline.copy(alpha = 0.28f),
        animationSpec = cardMotion.colorSpec(),
        label = "sfx_card_border_${type.name}"
    )
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = cardColor,
        border = BorderStroke(
            width = if (active) 1.25.dp else 1.dp,
            color = cardBorder
        ),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("sfx_card_${type.name.lowercase()}")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = type.displayName,
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = if (masterEnabled) MaterialTheme.colorScheme.onSurface
                        else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f)
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = type.shortSummary,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = if (masterEnabled) 1f else 0.55f)
                    )
                }
                Spacer(modifier = Modifier.width(10.dp))
                Switch(
                    checked = enabled,
                    enabled = masterEnabled,
                    onCheckedChange = onToggle,
                    modifier = Modifier.testTag("sfx_switch_${type.name.lowercase()}")
                )
            }

            AnimatedVisibility(
                visible = enabled,
                enter = expandVertically(
                    animationSpec = tween(cardMotion.duration(MotionDurations.STANDARD), easing = MotionEasings.EmphasizedDecelerate)
                ) + fadeIn(tween(cardMotion.duration(MotionDurations.FAST))),
                exit = shrinkVertically(
                    animationSpec = tween(cardMotion.duration(MotionDurations.FAST), easing = MotionEasings.EmphasizedAccelerate)
                ) + fadeOut(tween(cardMotion.duration(MotionDurations.MICRO)))
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 10.dp)
                ) {
                    HorizontalDivider(modifier = Modifier.padding(bottom = 8.dp))
                    controls()
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End
                    ) {
                        TextButton(
                            onClick = onReset,
                            enabled = masterEnabled,
                            modifier = Modifier.testTag("sfx_reset_${type.name.lowercase()}")
                        ) {
                            Icon(Icons.Default.RestartAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Reset ${type.displayName}")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SfxSlider(
    label: String,
    value: Float,
    valueText: String,
    enabled: Boolean,
    tag: String,
    onValueChange: (Float) -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium,
                color = if (enabled) MaterialTheme.colorScheme.onSurface
                else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f)
            )
            Text(
                text = valueText,
                style = MaterialTheme.typography.labelMedium,
                color = if (enabled) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                modifier = Modifier.testTag("${tag}_value")
            )
        }
        val sliderMotion = LocalMotionSettings.current
        val animatedVal by animateFloatAsState(
            targetValue = value,
            animationSpec = sliderMotion.tweenSpec(baseMs = 90),
            label = "sfx_slider_val_$tag"
        )
        Slider(
            value = animatedVal,
            onValueChange = onValueChange,
            valueRange = 0f..1f,
            enabled = enabled,
            modifier = Modifier
                .fillMaxWidth()
                .testTag(tag)
        )
    }
}

@Composable
private fun SfxStatusPill(label: String, highlighted: Boolean, testTag: String) {
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = if (highlighted) MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
        else MaterialTheme.colorScheme.surface.copy(alpha = 0.7f),
        modifier = Modifier.testTag(testTag)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
            color = if (highlighted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
        )
    }
}

@Composable
private fun SfxDiagRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(text = label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Medium),
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

private fun pct(v: Float): Int = (v * 100f).roundToInt()
