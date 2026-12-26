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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Headphones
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
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.offline.musicplayer.core.audio.spatial.SpatialAudioConfig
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
    onSpatialIntensityChange: (Float) -> Unit,
    onStereoWidthChange: (Float) -> Unit,
    onSurroundDepthChange: (Float) -> Unit,
    onBassEnhancementChange: (Float) -> Unit,
    onCrossfeedChange: (Float) -> Unit,
    onAzimuthChange: (Float) -> Unit,
    onSelectPreset: (SpatialAudioPreset) -> Unit,
    onResetToDefault: () -> Unit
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
            // Master ON/OFF Control Card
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
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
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
                        val statusSubtitle = if (config.enabled) {
                            val backend = if (nativeEngineActive) "Native C++17 DSP" else "Real-Time PCM DSP"
                            "Active • $backend"
                        } else {
                            "Bypassed • Original audio signal preserved"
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
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Active Output Route indicator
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
                    text = "Output: ${outputRoute.label} • Independent 3D HRTF & Virtual Surround DSP",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Spacer(modifier = Modifier.height(18.dp))

            // Presets Section
            Text(
                text = "Presets",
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

            config.preset?.let { activePreset ->
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = activePreset.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            HorizontalDivider(modifier = Modifier.padding(vertical = 16.dp))

            // Real-time DSP Parameter Sliders
            Text(
                text = "Real-Time DSP Controls",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary
            )
            Spacer(modifier = Modifier.height(8.dp))

            SpatialSliderControl(
                title = "Spatial Intensity",
                subtitle = "3D HRTF binaural cues and externalization strength",
                value = config.spatialIntensity,
                valueLabel = "${(config.spatialIntensity * 100f).roundToInt()}%",
                enabled = config.enabled,
                testTag = "spatial_slider_intensity",
                onValueChange = onSpatialIntensityChange
            )

            SpatialSliderControl(
                title = "Stereo Width",
                subtitle = "Frequency-selective Mid/Side expansion with mono-anchored bass",
                value = config.stereoWidth,
                valueLabel = "${(config.stereoWidth * 100f).roundToInt()}%",
                enabled = config.enabled,
                testTag = "spatial_slider_width",
                onValueChange = onStereoWidthChange
            )

            SpatialSliderControl(
                title = "Surround Depth",
                subtitle = "Early acoustic reflections and allpass virtual surround envelopment",
                value = config.surroundDepth,
                valueLabel = "${(config.surroundDepth * 100f).roundToInt()}%",
                enabled = config.enabled,
                testTag = "spatial_slider_depth",
                onValueChange = onSurroundDepthChange
            )

            SpatialSliderControl(
                title = "Bass Enhancement",
                subtitle = "Clean 85 Hz low-shelf bass management with 28 Hz subsonic guard",
                value = config.bassEnhancement,
                valueLabel = "${(config.bassEnhancement * 100f).roundToInt()}%",
                enabled = config.enabled,
                testTag = "spatial_slider_bass",
                onValueChange = onBassEnhancementChange
            )

            SpatialSliderControl(
                title = "Crossfeed",
                subtitle = "Natural headphone interaural blending (700 Hz LPF + 0.28 ms ITD)",
                value = config.crossfeed,
                valueLabel = "${(config.crossfeed * 100f).roundToInt()}%",
                enabled = config.enabled,
                testTag = "spatial_slider_crossfeed",
                onValueChange = onCrossfeedChange
            )

            // Dynamic Spatial Positioning (Azimuth)
            val azRounded = config.azimuthDegrees.roundToInt()
            val azLabel = when {
                azRounded < 0 -> "${-azRounded}° L"
                azRounded > 0 -> "${azRounded}° R"
                else -> "Center (0°)"
            }
            SpatialSliderControl(
                title = "Dynamic Sound Position",
                subtitle = "Real-time Woodworth ITD & head-shadowing horizontal stage angle",
                value = config.azimuthDegrees,
                valueRange = -60f..60f,
                valueLabel = azLabel,
                enabled = config.enabled,
                testTag = "spatial_slider_azimuth",
                onValueChange = onAzimuthChange
            )

            Spacer(modifier = Modifier.height(16.dp))

            OutlinedButton(
                onClick = onResetToDefault,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("spatial_audio_reset_button")
            ) {
                Icon(
                    imageVector = Icons.Default.RestartAlt,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text("Reset to Default")
            }

            Spacer(modifier = Modifier.height(12.dp))

            Text(
                text = "Includes true-peak soft-knee limiting (-0.3 dBFS) and 20 ms parameter smoothing to prevent clipping and clicks during live adjustment.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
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
