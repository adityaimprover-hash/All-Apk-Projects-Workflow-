package com.offline.musicplayer.ui.screens

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SpatialAudio
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.offline.musicplayer.ui.motion.LocalReducedMotion
import com.offline.musicplayer.ui.motion.Motion3DExpandablePanel
import com.offline.musicplayer.ui.motion.MotionSpecs
import com.offline.musicplayer.ui.motion.depth3DCardEntrance
import com.offline.musicplayer.ui.motion.press3DTilt
import com.offline.musicplayer.ui.motion.tactileButton3D
import com.offline.musicplayer.ui.theme.AppWindowInsets

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    isScanning: Boolean,
    onBack: () -> Unit,
    onRescanLibrary: () -> Unit,
    onAddCustomFolder: () -> Unit,
    onOpenDecoderDiagnostics: () -> Unit,
    onOpenSpatialAudio: () -> Unit = {},
    onOpenSoundEffects: () -> Unit = {}
) {
    val layoutDirection = LocalLayoutDirection.current
    val reducedMotion = LocalReducedMotion.current
    var aboutExpanded by rememberSaveable { mutableStateOf(false) }

    // V33: Keep State<Float> references and read .value ONLY inside graphicsLayer{} (zero 120Hz recompositions!)
    val scanRotationState: State<Float>? = if (isScanning && !reducedMotion) {
        val infiniteTransition = rememberInfiniteTransition(label = "settings_scan_spin")
        infiniteTransition.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1000, easing = LinearEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "settings_scan_angle"
        )
    } else {
        null
    }

    val aboutChevronState = animateFloatAsState(
        targetValue = if (aboutExpanded) 180f else 0f,
        animationSpec = MotionSpecs.tactileFloatSpring(reducedMotion),
        label = "settings_about_chevron"
    )

    Scaffold(
        contentWindowInsets = AppWindowInsets.screenContent,
        topBar = {
            TopAppBar(
                modifier = Modifier.testTag("settings_top_bar"),
                windowInsets = AppWindowInsets.topBar,
                title = { Text("Settings") },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.tactileButton3D()) {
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
                .padding(horizontal = 16.dp)
                .padding(top = 8.dp, bottom = padding.calculateBottomPadding() + 20.dp)
                .testTag("settings_content"),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Category 1: Library
            SettingsCategoryCard(
                title = "Library",
                staggerIndex = 0,
                testTag = "settings_category_library"
            ) {
                SettingsRowItem(
                    icon = Icons.Default.Refresh,
                    title = "Rescan Music Library",
                    subtitle = if (isScanning) "Scanning device storage..." else "Scan storage and update metadata cache",
                    enabled = !isScanning,
                    iconRotationState = scanRotationState,
                    onClick = onRescanLibrary
                )

                HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))

                SettingsRowItem(
                    icon = Icons.Default.CreateNewFolder,
                    title = "Add Music Folder",
                    subtitle = "Manually select a folder via Android Storage Access Framework",
                    onClick = onAddCustomFolder
                )
            }

            // Category 2: Audio Engine & Diagnostics
            SettingsCategoryCard(
                title = "Audio Engine & Diagnostics",
                staggerIndex = 1,
                testTag = "settings_category_audio"
            ) {
                SettingsRowItem(
                    icon = Icons.Default.SpatialAudio,
                    title = "Spatial Audio",
                    subtitle = "Real-time 3D HRTF, virtual surround, stereo width, bass & crossfeed DSP",
                    showChevron = true,
                    onClick = onOpenSpatialAudio
                )

                HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))

                SettingsRowItem(
                    icon = Icons.Default.GraphicEq,
                    title = "Sound Effects",
                    subtitle = "Concert Hall, Studio/Large Room, Tube Amp, Clarity, Bass Boost & Virtual Surround",
                    showChevron = true,
                    onClick = onOpenSoundEffects
                )

                HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))

                SettingsRowItem(
                    icon = Icons.Default.Build,
                    title = "Decoder Diagnostics",
                    subtitle = "Inspect FFmpeg, TagLib, native libraries, SoundFont & run format decoding tests",
                    showChevron = true,
                    onClick = onOpenDecoderDiagnostics
                )
            }

            // Category 3: Expandable About & Engine Architecture
            SettingsCategoryCard(
                title = "About",
                staggerIndex = 2,
                testTag = "settings_category_about"
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .press3DTilt(maxAngleDeg = 3.2f, pressedScale = 0.985f)
                        .clickable { aboutExpanded = !aboutExpanded }
                        .padding(horizontal = 16.dp, vertical = 14.dp)
                        .testTag("settings_about_expand_row"),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.Info,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Spacer(modifier = Modifier.width(16.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Offline Music Player",
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = "Version 1.0.0 • Independent FFmpeg 7.1 + TagLib 2.x + Media3",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Icon(
                        imageVector = Icons.Default.ExpandMore,
                        contentDescription = if (aboutExpanded) "Collapse engine details" else "Expand engine details",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.graphicsLayer { rotationZ = aboutChevronState.value }
                    )
                }

                Motion3DExpandablePanel(visible = aboutExpanded) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 16.dp, end = 16.dp, bottom = 14.dp)
                            .testTag("settings_about_details_panel"),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        HorizontalDivider(modifier = Modifier.padding(bottom = 6.dp))
                        EngineDetailLine("Audio Decoding", "Native FFmpeg 7.1 + TinySoundFont GM MIDI")
                        EngineDetailLine("DSP Pipeline", "Independent C++17 Spatial Audio + 7 Sound Effects + 4x True-Peak Limiter")
                        EngineDetailLine("Metadata & Artwork", "TagLib 2.x + Persistent internal artwork storage")
                        EngineDetailLine("Motion Engine", "3D Perspective GPU Motion + Predictive Back + Reduced Motion support")
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))
        }
    }
}

@Composable
private fun SettingsCategoryCard(
    title: String,
    staggerIndex: Int,
    testTag: String,
    content: @Composable () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .depth3DCardEntrance(key = testTag, staggerIndex = staggerIndex)
            .testTag(testTag)
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(start = 4.dp, bottom = 6.dp)
        )
        Card(
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.42f)
            ),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                content()
            }
        }
    }
}

@Composable
private fun EngineDetailLine(label: String, value: String) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.primary
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun SettingsRowItem(
    icon: ImageVector,
    title: String,
    subtitle: String,
    enabled: Boolean = true,
    showChevron: Boolean = false,
    iconRotationState: State<Float>? = null,
    onClick: (() -> Unit)?
) {
    val rowModifier = if (onClick != null && enabled) {
        Modifier
            .fillMaxWidth()
            .press3DTilt(maxAngleDeg = 3.5f, pressedScale = 0.982f)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp)
    } else {
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 14.dp)
    }

    Row(
        modifier = rowModifier,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (enabled) MaterialTheme.colorScheme.onSurfaceVariant
            else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f),
            modifier = Modifier.graphicsLayer { rotationZ = iconRotationState?.value ?: 0f }
        )
        Spacer(modifier = Modifier.width(16.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                color = if (enabled) MaterialTheme.colorScheme.onSurface
                else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f)
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        if (showChevron) {
            Icon(
                imageVector = Icons.Default.ChevronRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
