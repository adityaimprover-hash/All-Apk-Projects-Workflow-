package com.offline.musicplayer.ui.screens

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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.SpatialAudio
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.offline.musicplayer.core.audio.spatial.SpatialAudioParams
import com.offline.musicplayer.core.audio.spatial.SpatialParam
import com.offline.musicplayer.core.audio.spatial.SpatialPreset
import com.offline.musicplayer.ui.theme.AppWindowInsets
import com.offline.musicplayer.ui.viewmodel.SpatialAudioViewModel
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SpatialAudioScreen(
    viewModel: SpatialAudioViewModel = hiltViewModel(),
    onBack: () -> Unit
) {
    val params by viewModel.params.collectAsStateWithLifecycle()
    SpatialAudioContent(
        params = params,
        engineAvailable = viewModel.engineAvailable,
        engineVersion = viewModel.engineVersion,
        onBack = onBack,
        onToggleEnabled = viewModel::setEnabled,
        onParamChange = viewModel::setParam,
        onSelectPreset = viewModel::applyPreset,
        onReset = viewModel::resetToDefault
    )
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SpatialAudioContent(
    params: SpatialAudioParams,
    engineAvailable: Boolean,
    engineVersion: String,
    onBack: () -> Unit,
    onToggleEnabled: (Boolean) -> Unit,
    onParamChange: (SpatialParam, Float) -> Unit,
    onSelectPreset: (SpatialPreset) -> Unit,
    onReset: () -> Unit
) {
    val layoutDirection = LocalLayoutDirection.current

    Scaffold(
        contentWindowInsets = AppWindowInsets.screenContent,
        topBar = {
            TopAppBar(
                modifier = Modifier.testTag("spatial_top_bar"),
                windowInsets = AppWindowInsets.topBar,
                title = { Text("Spatial Audio") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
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
                .padding(bottom = padding.calculateBottomPadding())
                .testTag("spatial_content")
        ) {
            // ---- Master switch ------------------------------------------------
            ElevatedCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp)
                    .testTag("spatial_master_card")
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.SpatialAudio,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(start = 16.dp)
                    ) {
                        Text(
                            text = "Spatial Audio",
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = if (params.enabled) {
                                "Active — processing the live playback output"
                            } else {
                                "Off — original audio signal is passed through untouched"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = params.enabled,
                        onCheckedChange = onToggleEnabled,
                        enabled = engineAvailable,
                        modifier = Modifier.testTag("spatial_master_switch")
                    )
                }
            }

            if (!engineAvailable) {
                Text(
                    text = "The native spatial DSP engine is not available in this build. Controls are disabled.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier
                        .padding(horizontal = 16.dp, vertical = 4.dp)
                        .testTag("spatial_engine_unavailable")
                )
            }

            // ---- Presets ------------------------------------------------------
            SectionHeader("Presets")
            FlowRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .testTag("spatial_presets"),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                SpatialPreset.entries.forEach { preset ->
                    FilterChip(
                        selected = params.activePreset == preset,
                        onClick = { onSelectPreset(preset) },
                        enabled = engineAvailable,
                        label = { Text(preset.label) },
                        modifier = Modifier.testTag("spatial_preset_${preset.name}")
                    )
                }
            }
            val presetSummary = params.activePreset?.summary
                ?: "Custom — adjusted manually"
            Text(
                text = presetSummary,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
            )

            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

            // ---- Adjustments --------------------------------------------------
            SectionHeader("Adjustments")

            SpatialSlider(
                title = "Spatial Intensity",
                value = params.intensity,
                valueRange = 0f..1f,
                valueText = percent(params.intensity),
                caption = "Amount of HRTF 3D spatialisation applied to the sound stage",
                enabled = engineAvailable,
                testTag = "spatial_slider_intensity",
                onValueChange = { onParamChange(SpatialParam.INTENSITY, it) }
            )

            SpatialSlider(
                title = "Stereo Width",
                value = params.stereoWidth,
                valueRange = 0f..1f,
                valueText = widthText(params.stereoWidth),
                caption = "50% keeps the original stereo image; below narrows, above widens",
                enabled = engineAvailable,
                testTag = "spatial_slider_width",
                onValueChange = { onParamChange(SpatialParam.STEREO_WIDTH, it) }
            )

            SpatialSlider(
                title = "Surround Depth",
                value = params.surroundDepth,
                valueRange = 0f..1f,
                valueText = percent(params.surroundDepth),
                caption = "Virtual surround ambience and perceived depth",
                enabled = engineAvailable,
                testTag = "spatial_slider_depth",
                onValueChange = { onParamChange(SpatialParam.SURROUND_DEPTH, it) }
            )

            SpatialSlider(
                title = "Bass Enhancement",
                value = params.bassEnhance,
                valueRange = 0f..1f,
                valueText = percent(params.bassEnhance),
                caption = "Low-frequency reinforcement below ~110 Hz",
                enabled = engineAvailable,
                testTag = "spatial_slider_bass",
                onValueChange = { onParamChange(SpatialParam.BASS_ENHANCE, it) }
            )

            SpatialSlider(
                title = "Crossfeed",
                value = params.crossfeed,
                valueRange = 0f..1f,
                valueText = percent(params.crossfeed),
                caption = "Blends each channel into the opposite ear for a more natural headphone image",
                enabled = engineAvailable,
                testTag = "spatial_slider_crossfeed",
                onValueChange = { onParamChange(SpatialParam.CROSSFEED, it) }
            )

            SpatialSlider(
                title = "Sound Position",
                value = params.azimuthDeg,
                valueRange = -90f..90f,
                valueText = positionText(params.azimuthDeg),
                caption = "Dynamic spatial positioning — moves the virtual sound stage in real time",
                enabled = engineAvailable,
                testTag = "spatial_slider_position",
                onValueChange = { onParamChange(SpatialParam.AZIMUTH, it) }
            )

            OutlinedButton(
                onClick = onReset,
                enabled = engineAvailable,
                modifier = Modifier
                    .padding(horizontal = 16.dp, vertical = 8.dp)
                    .testTag("spatial_reset_button")
            ) {
                Text("Reset to Default")
            }

            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

            // ---- Engine info --------------------------------------------------
            SectionHeader("Engine")
            Text(
                text = "Independent Spatial Audio DSP engine (C++ / Android NDK) — " +
                    "ITD/ILD HRTF, stereo widening, surround ambience, bass management and crossfeed " +
                    "on the real PCM playback path. No resampling, no loudness boosting.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp)
            )
            Text(
                text = "Engine: $engineVersion",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .padding(horizontal = 16.dp, vertical = 4.dp)
                    .testTag("spatial_engine_version")
            )
            Text(
                text = "This is not Dolby Atmos and is not Dolby certified.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp)
            )

            Spacer(modifier = Modifier.height(24.dp))
        }
    }
}

@Composable
private fun SectionHeader(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
    )
}

@Composable
private fun SpatialSlider(
    title: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    valueText: String,
    caption: String,
    enabled: Boolean,
    testTag: String,
    onValueChange: (Float) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = valueText,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.primary,
                textAlign = TextAlign.End,
                modifier = Modifier.testTag("${testTag}_value")
            )
        }
        Slider(
            value = value,
            onValueChange = onValueChange,
            valueRange = valueRange,
            enabled = enabled,
            modifier = Modifier
                .fillMaxWidth()
                .testTag(testTag)
        )
        Text(
            text = caption,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

private fun percent(v: Float): String = "${(v * 100f).roundToInt()}%"

private fun widthText(v: Float): String = when {
    abs(v - 0.5f) < 0.005f -> "50% (neutral)"
    v < 0.5f -> "${(v * 100f).roundToInt()}% (narrow)"
    else -> "${(v * 100f).roundToInt()}% (wide)"
}

private fun positionText(deg: Float): String {
    val rounded = deg.roundToInt()
    return when {
        rounded == 0 -> "Centre"
        rounded < 0 -> String.format(Locale.US, "L %d°", -rounded)
        else -> String.format(Locale.US, "R %d°", rounded)
    }
}
