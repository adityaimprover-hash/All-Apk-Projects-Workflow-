package com.offline.musicplayer.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.SpatialAudio
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.offline.musicplayer.core.audio.spatial.SpatialAbModeResult
import com.offline.musicplayer.core.audio.spatial.SpatialAudioConfig
import com.offline.musicplayer.core.audio.spatial.SpatialAudioDiagnostics
import com.offline.musicplayer.core.audio.spatial.SpatialAudioMode
import com.offline.musicplayer.core.audio.spatial.SpatialAudioPreset
import com.offline.musicplayer.core.audio.spatial.SpatialOutputRoute
import com.offline.musicplayer.ui.theme.AppWindowInsets
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SpatialAudioScreen(
    config: SpatialAudioConfig,
    outputRoute: SpatialOutputRoute,
    nativeEngineActive: Boolean,
    onBack: () -> Unit,
    onToggleEnabled: (Boolean) -> Unit,
    onSelectMode: (SpatialAudioMode) -> Unit,
    onSpatialIntensityChange: (Float) -> Unit,
    onStereoWidthChange: (Float) -> Unit,
    onSurroundDepthChange: (Float) -> Unit,
    onFrontRearPositionChange: (Float) -> Unit,
    onRoomSizeChange: (Float) -> Unit,
    onEarlyReflectionChange: (Float) -> Unit,
    onBassEnhancementChange: (Float) -> Unit,
    onCrossfeedChange: (Float) -> Unit,
    onSelectPreset: (SpatialAudioPreset) -> Unit,
    onResetToDefault: () -> Unit,
    diagnostics: SpatialAudioDiagnostics = SpatialAudioDiagnostics(
        activeMode = config.mode,
        activeRoute = outputRoute,
        nativeLibraryLoaded = nativeEngineActive,
        nativeHandleReady = nativeEngineActive,
        usingNativeDsp = nativeEngineActive,
        dspBypassed = !config.enabled
    ),
    abResults: List<SpatialAbModeResult> = emptyList(),
    isRunningAbTest: Boolean = false,
    onRunAbSelfTest: () -> Unit = {},
    hasImportedHrir: Boolean = false,
    hrirImportMessage: String? = null,
    onImportMeasuredHrir: () -> Unit = {},
    onClearImportedHrir: () -> Unit = {}
) {
    val layoutDirection = LocalLayoutDirection.current

    Scaffold(
        contentWindowInsets = AppWindowInsets.screenContent,
        topBar = {
            TopAppBar(
                modifier = Modifier.testTag("spatial_audio_top_bar"),
                windowInsets = AppWindowInsets.topBar,
                title = { Text("Spatial Audio") },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("spatial_audio_back_button")
                    ) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(
                        onClick = onResetToDefault,
                        modifier = Modifier.testTag("spatial_audio_reset_icon_button")
                    ) {
                        Icon(Icons.Default.RestartAlt, contentDescription = "Reset to Default")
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
                .testTag("spatial_audio_content")
        ) {
            // Master ON/OFF Control Card with strictly honest status reporting
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(
                    containerColor = if (config.enabled) {
                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                    } else {
                        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
                    }
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("spatial_audio_master_card")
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
                            imageVector = Icons.Default.SpatialAudio,
                            contentDescription = null,
                            tint = if (config.enabled) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            modifier = Modifier.size(28.dp)
                        )
                        Spacer(modifier = Modifier.width(14.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Spatial Audio Engine",
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            // Never claims "Native DSP Active" unless native calls > 0 AND PCM frames are flowing
                            val statusSubtitle = when {
                                !config.enabled -> "Bypassed • Original audio signal preserved"
                                diagnostics.isNativeDspActivelyProcessing ->
                                    "Native DSP Active • ${config.mode.displayName}"
                                diagnostics.receivingPcm && diagnostics.totalFramesProcessed > 0L ->
                                    "Kotlin Fallback Active • ${config.mode.displayName}"
                                diagnostics.processorConfigured ->
                                    "Armed (${config.mode.displayName}) • Play audio to stream PCM"
                                else ->
                                    "Armed (${config.mode.displayName}) • Waiting for AudioSink attachment"
                            }
                            Text(
                                text = statusSubtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.testTag("spatial_audio_status_text")
                            )
                        }
                        Switch(
                            checked = config.enabled,
                            onCheckedChange = onToggleEnabled,
                            modifier = Modifier.testTag("spatial_audio_master_switch")
                        )
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        StatusPill(
                            label = if (diagnostics.nativeLibraryLoaded && diagnostics.nativeHandleReady) {
                                "Backend: Native C++17"
                            } else {
                                "Backend: Kotlin Fallback"
                            },
                            highlighted = diagnostics.isNativeDspActivelyProcessing,
                            testTag = "spatial_status_library"
                        )
                        StatusPill(
                            label = when {
                                diagnostics.processorConfigured -> "Pipeline: Attached"
                                diagnostics.processorInitialized -> "Pipeline: Ready"
                                else -> "Pipeline: Detached"
                            },
                            highlighted = diagnostics.processorConfigured,
                            testTag = "spatial_status_pipeline"
                        )
                        StatusPill(
                            label = when {
                                diagnostics.receivingPcm && config.enabled -> "PCM: Processing"
                                diagnostics.receivingPcm -> "PCM: Bypassed"
                                else -> "PCM: Idle"
                            },
                            highlighted = diagnostics.receivingPcm && config.enabled,
                            testTag = "spatial_status_pcm"
                        )
                        StatusPill(
                            label = diagnostics.spatialProcessingIndicator.label,
                            highlighted = config.enabled,
                            testTag = "spatial_status_processing_model"
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Active Output Route & Acoustic Profile
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Default.Headphones,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "Active Output: ${outputRoute.label} • ${outputRoute.profileDescription}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag("spatial_audio_route_text")
                )
            }

            Spacer(modifier = Modifier.height(18.dp))

            // 3 Independent Spatial Audio DSP Modes
            Text(
                text = "Spatial Audio Engine Mode",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary
            )
            Spacer(modifier = Modifier.height(8.dp))

            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("spatial_audio_modes_column")
            ) {
                SpatialAudioMode.entries.forEach { mode ->
                    val isSelected = config.mode == mode
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = if (isSelected) {
                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f)
                        } else {
                            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
                        },
                        border = BorderStroke(
                            width = if (isSelected) 1.5.dp else 1.dp,
                            color = if (isSelected) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)
                            }
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSelectMode(mode) }
                            .testTag("spatial_mode_${mode.name.lowercase()}")
                    ) {
                        Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = mode.displayName,
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = if (isSelected) {
                                        MaterialTheme.colorScheme.onPrimaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.onSurface
                                    }
                                )
                                if (mode == SpatialAudioMode.SURROUND_3D) {
                                    Text(
                                        text = diagnostics.hrtfModelLabel,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.testTag("spatial_hrtf_disclosure")
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = mode.subtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            // Quick Presets
            Text(
                text = "Quick Presets",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary
            )
            Spacer(modifier = Modifier.height(8.dp))

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("spatial_audio_presets_row")
            ) {
                SpatialAudioPreset.entries.forEach { preset ->
                    FilterChip(
                        selected = config.preset == preset,
                        onClick = { onSelectPreset(preset) },
                        label = { Text(preset.displayName) },
                        modifier = Modifier.testTag("spatial_preset_${preset.name.lowercase()}")
                    )
                }
            }

            HorizontalDivider(modifier = Modifier.padding(vertical = 16.dp))

            // All 8 Independent Real-Time DSP Controls
            Text(
                text = "Real-Time DSP Controls",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary
            )
            Spacer(modifier = Modifier.height(8.dp))

            SpatialSliderControl(
                title = "Spatial Intensity",
                subtitle = "Master spatial cue strength for the active DSP engine",
                value = config.spatialIntensity,
                valueLabel = "${(config.spatialIntensity * 100f).roundToInt()}%",
                enabled = config.enabled,
                testTag = "spatial_slider_intensity",
                onValueChange = onSpatialIntensityChange
            )

            SpatialSliderControl(
                title = "Stereo Width",
                subtitle = "Mid/Side separation with mono-anchored bass and vocal protection",
                value = config.stereoWidth,
                valueLabel = "${(config.stereoWidth * 100f).roundToInt()}%",
                enabled = config.enabled,
                testTag = "spatial_slider_width",
                onValueChange = onStereoWidthChange
            )

            SpatialSliderControl(
                title = "Surround Depth",
                subtitle = "Virtual rear surround field and acoustic ambience depth",
                value = config.surroundDepth,
                valueLabel = "${(config.surroundDepth * 100f).roundToInt()}%",
                enabled = config.enabled,
                testTag = "spatial_slider_depth",
                onValueChange = onSurroundDepthChange
            )

            val frPct = (config.frontRearPosition * 100f).roundToInt()
            val frLabel = when {
                frPct > 3 -> "Front +$frPct%"
                frPct < -3 -> "Rear ${-frPct}%"
                else -> "Center (0%)"
            }
            SpatialSliderControl(
                title = "Front / Rear Position",
                subtitle = "Virtual front-stage vs rear-hemisphere pinna positioning",
                value = config.frontRearPosition,
                valueRange = -1f..1f,
                valueLabel = frLabel,
                enabled = config.enabled,
                testTag = "spatial_slider_front_rear",
                onValueChange = onFrontRearPositionChange
            )

            SpatialSliderControl(
                title = "Room Size",
                subtitle = "Acoustic room dimensions scaling early reflections & FDN hall delays",
                value = config.roomSize,
                valueLabel = "${(config.roomSize * 100f).roundToInt()}%",
                enabled = config.enabled,
                testTag = "spatial_slider_room_size",
                onValueChange = onRoomSizeChange
            )

            SpatialSliderControl(
                title = "Early Reflection",
                subtitle = "Controlled room wall reflection cues for spatial distance",
                value = config.earlyReflection,
                valueLabel = "${(config.earlyReflection * 100f).roundToInt()}%",
                enabled = config.enabled,
                testTag = "spatial_slider_early_reflection",
                onValueChange = onEarlyReflectionChange
            )

            SpatialSliderControl(
                title = "Bass Enhancement",
                subtitle = "Clean low-shelf bass management with route-aware subsonic guard",
                value = config.bassEnhancement,
                valueLabel = "${(config.bassEnhancement * 100f).roundToInt()}%",
                enabled = config.enabled,
                testTag = "spatial_slider_bass",
                onValueChange = onBassEnhancementChange
            )

            SpatialSliderControl(
                title = "Crossfeed",
                subtitle = "Bauer headphone interaural blending (disabled automatically on speakers)",
                value = config.crossfeed,
                valueLabel = "${(config.crossfeed * 100f).roundToInt()}%",
                enabled = config.enabled,
                testTag = "spatial_slider_crossfeed",
                onValueChange = onCrossfeedChange
            )

            Spacer(modifier = Modifier.height(14.dp))

            OutlinedButton(
                onClick = onResetToDefault,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("spatial_audio_reset_button")
            ) {
                Icon(Icons.Default.RestartAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text("Reset Mode to Default")
            }

            HorizontalDivider(modifier = Modifier.padding(vertical = 18.dp))

            // Developer Diagnostics Panel
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(
                    imageVector = Icons.Default.Analytics,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Developer Diagnostics",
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
                    .testTag("spatial_audio_diagnostics_card")
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    DiagnosticRow("Active DSP Mode", config.mode.displayName)
                    DiagnosticRow("Spatial Processing Model", diagnostics.spatialProcessingIndicator.label)
                    DiagnosticRow("Active Output Profile", "${outputRoute.label} (#${outputRoute.profileId})")
                    DiagnosticRow("Route Detection Source", diagnostics.routeDetectionSource)
                    DiagnosticRow("Active Filter Profile", outputRoute.activeFilterSummary(config.mode))
                    DiagnosticRow("Output Protection", "4x Oversampled True-Peak Limiter (8-sample lookahead)")
                    DiagnosticRow(
                        "DSP Execution Status",
                        when {
                            diagnostics.isNativeDspActivelyProcessing -> "Native C++17 (Active)"
                            diagnostics.receivingPcm && !config.enabled -> "DSP Bypassed (Pass-through)"
                            diagnostics.receivingPcm -> "Kotlin Fallback (Active)"
                            diagnostics.nativeHandleReady -> "Native C++17 (Idle - 0 frames)"
                            else -> "Kotlin Fallback (Idle)"
                        }
                    )
                    DiagnosticRow("Measured HRIR Dataset", "${diagnostics.hrirDatasetStatus.label} — ${diagnostics.hrirDatasetDetail}")
                    DiagnosticRow("Binaural Convolution Bank", if (diagnostics.binauralPositionCount > 0) "${diagnostics.binauralPositionCount} positions x 2 ears x ${diagnostics.binauralTapCount} taps (${diagnostics.hrirProvenance.label})" else "Inactive (Parametric Virtual 5.0 Fallback)")
                    if (diagnostics.hrirLoadTimeUs > 0L) {
                        DiagnosticRow("HRIR Load Time", "${diagnostics.hrirLoadTimeUs} µs (cached)")
                    }
                    DiagnosticRow(
                        "Processor Attachment",
                        when {
                            diagnostics.processorConfigured -> "Attached & Configured"
                            diagnostics.processorInitialized -> "Initialized (Awaiting Stream)"
                            else -> "Not Attached"
                        }
                    )
                    DiagnosticRow("DSP Bypass Status", if (!config.enabled) "Bypassed (Dry)" else "Engaged (Wet)")
                    DiagnosticRow("PCM Frames Processed", diagnostics.totalFramesProcessed.toString())
                    DiagnosticRow(
                        "Native / Fallback Calls",
                        "${diagnostics.nativeCallCount} / ${diagnostics.kotlinFallbackCallCount}"
                    )
                    DiagnosticRow(
                        "Audio Format",
                        if (diagnostics.activeSampleRateHz > 0) {
                            "${diagnostics.activeSampleRateHz} Hz • ${diagnostics.inputChannelCount}ch • ${diagnostics.activeEncodingLabel}"
                        } else {
                            "Waiting for track"
                        }
                    )
                    DiagnosticRow(
                        "Input RMS / Peak",
                        "${"%.1f".format(diagnostics.inputRmsDbfs)} / ${"%.1f".format(diagnostics.inputPeakDbfs)} dBFS"
                    )
                    DiagnosticRow(
                        "Output RMS / Peak",
                        "${"%.1f".format(diagnostics.outputRmsDbfs)} / ${"%.1f".format(diagnostics.outputPeakDbfs)} dBFS"
                    )
                    DiagnosticRow("Processing Latency", "${diagnostics.lastProcessingLatencyUs} µs / block")
                    DiagnosticRow(
                        "Errors / Fallback",
                        diagnostics.lastErrorOrFallbackReason ?: "None"
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            // Measured HRTF Pack Import (Android SAF .omph loader)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = onImportMeasuredHrir,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("spatial_audio_import_hrir_button")
                ) {
                    Icon(Icons.Default.FileOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Import HRIR (.omph)")
                }
                if (hasImportedHrir) {
                    OutlinedButton(
                        onClick = onClearImportedHrir,
                        modifier = Modifier.testTag("spatial_audio_clear_hrir_button")
                    ) {
                        Text("Clear")
                    }
                }
            }

            if (!hrirImportMessage.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = hrirImportMessage,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.testTag("spatial_audio_hrir_import_message")
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Loudness-Matched A/B PCM Verification
            OutlinedButton(
                onClick = onRunAbSelfTest,
                enabled = !isRunningAbTest,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("spatial_audio_ab_test_button")
            ) {
                Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text(if (isRunningAbTest) "Running Loudness-Matched A/B..." else "Run Loudness-Matched A/B Verification")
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
                        .testTag("spatial_audio_ab_results_card")
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        val backendLabel = if (abResults.first().usedNativeBackend) "Native C++17" else "Kotlin DSP"
                        Text(
                            text = "A/B PCM Results ($backendLabel • ${outputRoute.label} • ${abResults.first().framesProcessed} frames)",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.primary
                        )
                        abResults.forEach { r ->
                            Text(
                                text = "${r.modeName}: RMS ${"%.1f".format(r.rmsDbfs)}dB Pk ${"%.1f".format(r.peakDbfs)}dB | " +
                                    "M/S ${"%.1f".format(r.midEnergyDbfs)}/${"%.1f".format(r.sideEnergyDbfs)}dB (S/M ${"%.2f".format(r.sideToMidRatio)}) | " +
                                    "Corr ${"%.2f".format(r.stereoCorrelation)} | MonoPh ${"%+.1f".format(r.monoPhaseRetentionDb)}dB | " +
                                    "80/1k/3.8k ${"%.0f".format(r.lowBand80HzDb)}/${"%.0f".format(r.midBand1kHzDb)}/${"%.0f".format(r.highBand38kHzDb)}dB | " +
                                    "Δ ${"%.1f".format(r.loudnessMatchedDiffDb)}dB | ${r.processingLatencyUs}µs",
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            Text(
                text = "Active route protection: ${outputRoute.activeFilterSummary(config.mode)}. Automatic RMS loudness matching and smooth 20 ms parameter transitions prevent artificial volume boosts, clicks, and clipping.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.testTag("spatial_audio_filter_summary_note")
            )
        }
    }
}

@Composable
private fun StatusPill(
    label: String,
    highlighted: Boolean,
    testTag: String
) {
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = if (highlighted) {
            MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
        } else {
            MaterialTheme.colorScheme.surface.copy(alpha = 0.7f)
        },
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
private fun DiagnosticRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall.copy(
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Medium
            ),
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

@Composable
private fun SpatialSliderControl(
    title: String,
    subtitle: String,
    value: Float,
    valueLabel: String,
    enabled: Boolean,
    testTag: String,
    valueRange: ClosedFloatingPointRange<Float> = 0f..1f,
    onValueChange: (Float) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                color = if (enabled) MaterialTheme.colorScheme.onSurface
                else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f)
            )
            Text(
                text = valueLabel,
                style = MaterialTheme.typography.labelLarge,
                color = if (enabled) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                modifier = Modifier.testTag("${testTag}_value")
            )
        }
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = if (enabled) 1f else 0.5f)
        )
        Slider(
            value = value,
            onValueChange = onValueChange,
            valueRange = valueRange,
            enabled = enabled,
            modifier = Modifier
                .fillMaxWidth()
                .testTag(testTag)
        )
    }
}
