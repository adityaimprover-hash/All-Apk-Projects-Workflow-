package com.offline.musicplayer.ui.screens

import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.SpatialAudio
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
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

    Scaffold(
        contentWindowInsets = AppWindowInsets.screenContent,
        topBar = {
            TopAppBar(
                modifier = Modifier.testTag("settings_top_bar"),
                windowInsets = AppWindowInsets.topBar,
                title = { Text("Settings") },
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
                .testTag("settings_content")
        ) {
            SectionHeader("Library")

            SettingsRowItem(
                icon = Icons.Default.Refresh,
                title = "Rescan Music Library",
                subtitle = if (isScanning) "Scanning device storage..." else "Scan storage and update metadata cache",
                enabled = !isScanning,
                onClick = onRescanLibrary
            )

            SettingsRowItem(
                icon = Icons.Default.CreateNewFolder,
                title = "Add Music Folder",
                subtitle = "Manually select a folder via Android Storage Access Framework",
                onClick = onAddCustomFolder
            )

            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

            SectionHeader("Audio Engine & Diagnostics")

            SettingsRowItem(
                icon = Icons.Default.SpatialAudio,
                title = "Spatial Audio",
                subtitle = "5 spatial modes (Natural, Wide Stereo, Immersive, Cinema, Deep Space) with rotary controls",
                showChevron = true,
                onClick = onOpenSpatialAudio
            )

            SettingsRowItem(
                icon = Icons.Default.GraphicEq,
                title = "Sound Effects",
                subtitle = "Concert Hall, Studio/Large Room, Tube Amp, Clarity, Bass Boost & Virtual Surround",
                showChevron = true,
                onClick = onOpenSoundEffects
            )

            SettingsRowItem(
                icon = Icons.Default.Build,
                title = "Decoder Diagnostics",
                subtitle = "Inspect FFmpeg, TagLib, native libraries, SoundFont & run format decoding tests",
                showChevron = true,
                onClick = onOpenDecoderDiagnostics
            )

            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

            SectionHeader("About")

            SettingsRowItem(
                icon = Icons.Default.Info,
                title = "Offline Music Player",
                subtitle = "Version 1.0.0 • Independent FFmpeg 7.1 + TagLib 2.x + Media3",
                onClick = null
            )

            Spacer(modifier = Modifier.height(16.dp))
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
private fun SettingsRowItem(
    icon: ImageVector,
    title: String,
    subtitle: String,
    enabled: Boolean = true,
    showChevron: Boolean = false,
    onClick: (() -> Unit)?
) {
    val rowModifier = if (onClick != null && enabled) {
        Modifier
            .fillMaxWidth()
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
            tint = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.width(16.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface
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
