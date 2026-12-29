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
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.SpatialAudio
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.offline.musicplayer.core.audio.spatial.SpatialAbModeResult
import com.offline.musicplayer.core.audio.spatial.SpatialAudioConfig
import com.offline.musicplayer.core.audio.spatial.SpatialAudioDiagnostics
import com.offline.musicplayer.core.audio.spatial.SpatialAudioMode
import com.offline.musicplayer.core.audio.spatial.SpatialOutputRoute
import com.offline.musicplayer.ui.components.CircularRotaryKnob
import com.offline.musicplayer.ui.theme.AppWindowInsets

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
    onBassEnhancementChange: (Float) -> Unit,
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
    onRunAbSelfTest: () -> Unit = {}
) {
    val layoutDirection = LocalLayoutDirection.current
    val modeAccentPurple = Color(0xFF7C4DFF)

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
                        Icon(Icons.Default.RestartAlt, contentDescription = "Reset Controls to Default")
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
            // Master ON/OFF Control Card with strictly honest DSP status reporting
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

            // Active Output Route & Acoustic Profile Banner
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

            // V31 Unified Spatial Audio Engine Mode — Exactly 5 English-only Selectable Cards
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
                        shape = RoundedCornerShape(14.dp),
                        color = if (isSelected) {
                            modeAccentPurple.copy(alpha = 0.14f)
                        } else {
                            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
                        },
                        border = BorderStroke(
                            width = if (isSelected) 1.5.dp else 1.dp,
                            color = if (isSelected) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.outline.copy(alpha = 0.32f)
                            }
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .semantics { selected = isSelected }
                            .clickable(role = Role.RadioButton) { onSelectMode(mode) }
                            .testTag("spatial_mode_${mode.name.lowercase()}")
                    ) {
                        Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = mode.displayName,
                                        style = MaterialTheme.typography.titleSmall.copy(
                                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.SemiBold
                                        ),
                                        color = if (isSelected) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.onSurface
                                        }
                                    )
                                    if (isSelected) {
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Icon(
                                            imageVector = Icons.Default.CheckCircle,
                                            contentDescription = "Selected",
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                }
                                if (mode.supportsMeasuredHrir) {
                                    Text(
                                        text = diagnostics.hrtfModelLabel,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.testTag("spatial_hrtf_disclosure")
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = mode.introduction,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            HorizontalDivider(modifier = Modifier.padding(vertical = 18.dp))

            // V31 Real-Time DSP Controls — Exactly Two Circular Rotary Knobs (Spatial Intensity & Bass Enhancement)
            Text(
                text = "Real-Time DSP Controls",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary
            )
            Spacer(modifier = Modifier.height(10.dp))

            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.40f)
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("spatial_rotary_controls_card")
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 16.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.Top
                ) {
                    CircularRotaryKnob(
                        label = "Spatial Intensity",
                        subtitle = "Master spatial strength",
                        value = config.spatialIntensity,
                        enabled = config.enabled,
                        testTag = "spatial_knob_intensity",
                        onValueChange = onSpatialIntensityChange,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    CircularRotaryKnob(
                        label = "Bass Enhancement",
                        subtitle = "Clean low-end contour",
                        value = config.bassEnhancement,
                        enabled = config.enabled,
                        testTag = "spatial_knob_bass",
                        onValueChange = onBassEnhancementChange,
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            OutlinedButton(
                onClick = onResetToDefault,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("spatial_audio_reset_button")
            ) {
                Icon(Icons.Default.RestartAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text("Reset Controls to Default")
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
                    DiagnosticRow("HRIR Dataset Name", diagnostics.hrirDatasetName)
                    DiagnosticRow("HRIR Dataset Type", diagnostics.hrirDatasetType)
                    DiagnosticRow("Dataset Load Status", diagnostics.hrirLoadStatus)
                    DiagnosticRow("Dataset Validation Status", diagnostics.hrirValidationStatus)
                    DiagnosticRow("Measurement / Tap Count", "${diagnostics.hrirDirectionCount} dirs • ${diagnostics.hrirTapCount} taps • ${diagnostics.hrirReceiverCount} rx @ ${diagnostics.hrirSampleRateHz} Hz")
                    DiagnosticRow("Active HRTF Profile", diagnostics.spatialProcessingIndicator.label)
                    DiagnosticRow("Interpolation Method", diagnostics.hrirInterpolationMethod)
                    DiagnosticRow("HRIR Memory Usage", "${"%.2f".format(diagnostics.hrirMemoryUsageBytes / (1024.0 * 1024.0))} MB")
                    DiagnosticRow("HRIR Convolved Blocks", diagnostics.hrirMeasuredConvolvedBlocks.toString())
                    DiagnosticRow("HRIR Fallback Active", if (diagnostics.hrirFallbackActive) "Yes" else "No")
                    DiagnosticRow("HRIR Fallback Reason", diagnostics.hrirFallbackReason ?: "None")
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
                            "${diagnostics.activeSampleRateHz} Hz • ${diagnostics.inputChannelCount}ch • ${diagnostics.outputEncodingLabel}"
                        } else {
                            "Waiting for track"
                        }
                    )
                    DiagnosticRow("Spatial Input PCM", diagnostics.spatialInputEncodingLabel)
                    DiagnosticRow("Internal DSP", diagnostics.internalDspPrecisionLabel)
                    DiagnosticRow("Spatial Output PCM", diagnostics.spatialOutputEncodingLabel)
                    DiagnosticRow("Sound Effects Input PCM", diagnostics.soundEffectsInputEncodingLabel)
                    DiagnosticRow("Sound Effects Output PCM", diagnostics.soundEffectsOutputEncodingLabel)
                    DiagnosticRow("AudioTrack Confirmed", diagnostics.audioTrackEncodingLabel)
                    DiagnosticRow("Float32 State", diagnostics.floatOutputState.code)
                    DiagnosticRow("PCM16 Fallback", if (diagnostics.pcm16FallbackActive) "Yes" else "No")
                    DiagnosticRow("Fallback Reason", diagnostics.floatFallbackReason ?: "None")
                    DiagnosticRow("PCM Conversions", "${diagnostics.pcmConversionCount} frames")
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

            OutlinedButton(
                onClick = onRunAbSelfTest,
                enabled = !isRunningAbTest,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("spatial_audio_ab_test_button")
            ) {
                Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text(if (isRunningAbTest) "Running 5-Mode PCM A/B..." else "Run Loudness-Matched A/B Verification")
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
