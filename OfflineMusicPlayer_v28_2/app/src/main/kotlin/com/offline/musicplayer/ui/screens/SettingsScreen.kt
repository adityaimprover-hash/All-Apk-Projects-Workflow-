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
import androidx.compose.material.icons.filled.Checkroom
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.offline.musicplayer.core.model.CustomScanFolder
import com.offline.musicplayer.ui.theme.AppSettings
import com.offline.musicplayer.ui.theme.AppThemeMode
import com.offline.musicplayer.ui.theme.AppVersion
import com.offline.musicplayer.ui.theme.AppWindowInsets
import com.offline.musicplayer.ui.theme.PlayerTheme

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    isScanning: Boolean,
    onBack: () -> Unit,
    onRescanLibrary: () -> Unit,
    onAddCustomFolder: () -> Unit,
    onOpenDecoderDiagnostics: () -> Unit,
    appSettings: AppSettings = AppSettings(),
    selectedPlayerTheme: PlayerTheme = PlayerTheme.MINIMAL,
    customFolders: List<CustomScanFolder> = emptyList(),
    onSelectAppThemeMode: (AppThemeMode) -> Unit = {},
    onOpenPlayerThemePicker: (() -> Unit)? = null,
    onSetAutoScanOnLaunch: (Boolean) -> Unit = {},
    onSetRestorePlaybackOnLaunch: (Boolean) -> Unit = {},
    onSetRestartTrackThresholdSec: (Int) -> Unit = {},
    onRemoveCustomFolder: (String) -> Unit = {},
    onClearArtworkCache: () -> Unit = {}
) {
    val layoutDirection = LocalLayoutDirection.current

    Scaffold(
        contentWindowInsets = AppWindowInsets.screenContent,
        topBar = {
            TopAppBar(
                modifier = Modifier.testTag("settings_top_bar"),
                windowInsets = AppWindowInsets.topBar,
                title = {
                    Text(
                        text = "Settings",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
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
            SectionHeader("Library & Folders")

            SettingsRowItem(
                icon = Icons.Default.Refresh,
                title = "Rescan Music Library",
                subtitle = if (isScanning) "Scanning device storage..." else "Scan storage and update metadata cache",
                enabled = !isScanning,
                modifier = Modifier.testTag("settings_rescan_row"),
                onClick = onRescanLibrary
            )

            SettingsRowItem(
                icon = Icons.Default.CreateNewFolder,
                title = "Add Music Folder",
                subtitle = "Manually select a folder via Android Storage Access Framework",
                modifier = Modifier.testTag("settings_add_folder_row"),
                onClick = onAddCustomFolder
            )

            customFolders.forEach { folder ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp)
                        .testTag("settings_custom_folder_${folder.displayName}"),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.Folder,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Spacer(modifier = Modifier.width(16.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = folder.displayName,
                            style = MaterialTheme.typography.bodyLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "Custom SAF folder",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    IconButton(
                        onClick = { onRemoveCustomFolder(folder.treeUri) },
                        modifier = Modifier.testTag("settings_remove_custom_folder_${folder.displayName}")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Delete,
                            contentDescription = "Remove custom folder ${folder.displayName}"
                        )
                    }
                }
            }

            SettingsToggleItem(
                icon = Icons.Default.Sync,
                title = "Auto-Scan on Launch",
                subtitle = "Detect added, modified, or deleted audio files when opening the app",
                checked = appSettings.autoScanOnLaunch,
                onCheckedChange = onSetAutoScanOnLaunch,
                modifier = Modifier.testTag("settings_auto_scan_row"),
                switchTag = "settings_auto_scan_switch"
            )

            SettingsRowItem(
                icon = Icons.Default.CleaningServices,
                title = "Clear Artwork Cache",
                subtitle = "Remove cached album covers and re-extract fresh embedded artwork",
                modifier = Modifier.testTag("settings_clear_artwork_cache_row"),
                onClick = onClearArtworkCache
            )

            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

            SectionHeader("Audio Engine & Diagnostics")

            SettingsRowItem(
                icon = Icons.Default.Build,
                title = "Decoder Diagnostics",
                subtitle = "Inspect FFmpeg, TagLib, native libraries, SoundFont & run format decoding tests",
                showChevron = true,
                modifier = Modifier.testTag("settings_diagnostics_row"),
                onClick = onOpenDecoderDiagnostics
            )

            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

            SectionHeader("Appearance & Player")

            SettingsRowItem(
                icon = Icons.Default.DarkMode,
                title = "App Theme",
                subtitle = "${appSettings.themeMode.label} (tap to cycle)",
                modifier = Modifier.testTag("settings_app_theme_row"),
                onClick = {
                    val modes = AppThemeMode.entries
                    val next = modes[(modes.indexOf(appSettings.themeMode) + 1) % modes.size]
                    onSelectAppThemeMode(next)
                }
            )

            SettingsRowItem(
                icon = Icons.Default.Checkroom,
                title = "Now Playing Theme",
                subtitle = "Current: ${selectedPlayerTheme.label}",
                showChevron = onOpenPlayerThemePicker != null,
                modifier = Modifier.testTag("settings_player_theme_row"),
                onClick = onOpenPlayerThemePicker
            )

            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

            SectionHeader("Playback")

            SettingsToggleItem(
                icon = Icons.Default.History,
                title = "Restore Last Playback",
                subtitle = "Restore previous queue and track position paused on app launch",
                checked = appSettings.restorePlaybackOnLaunch,
                onCheckedChange = onSetRestorePlaybackOnLaunch,
                modifier = Modifier.testTag("settings_restore_playback_row"),
                switchTag = "settings_restore_playback_switch"
            )

            val thresholdSubtitle = if (appSettings.restartTrackThresholdSec == 0) {
                "Always skip to previous track"
            } else {
                "Restart current track after ${appSettings.restartTrackThresholdSec}s (tap to cycle)"
            }
            SettingsRowItem(
                icon = Icons.Default.SkipPrevious,
                title = "Previous Button Behaviour",
                subtitle = thresholdSubtitle,
                modifier = Modifier.testTag("settings_restart_threshold_row"),
                onClick = {
                    val options = AppSettings.RESTART_THRESHOLD_OPTIONS
                    val idx = options.indexOf(appSettings.restartTrackThresholdSec).coerceAtLeast(0)
                    onSetRestartTrackThresholdSec(options[(idx + 1) % options.size])
                }
            )

            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

            SectionHeader("About")

            SettingsRowItem(
                icon = Icons.Default.Info,
                title = "Offline Music Player",
                subtitle = "Version ${AppVersion.VERSION_NAME} (Build ${AppVersion.VERSION_CODE}) • Independent FFmpeg 7.1 + TagLib 2.x + Media3",
                modifier = Modifier.testTag("settings_about_row"),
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
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 6.dp)
    )
}

@Composable
private fun SettingsRowItem(
    icon: ImageVector,
    title: String,
    subtitle: String,
    enabled: Boolean = true,
    showChevron: Boolean = false,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)?
) {
    val contentAlpha = if (enabled) 1f else 0.38f
    val rowModifier = if (onClick != null && enabled) {
        modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp)
    } else {
        modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp)
    }

    Row(
        modifier = rowModifier.alpha(contentAlpha),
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
            Spacer(modifier = Modifier.width(8.dp))
            Icon(
                imageVector = Icons.Default.ChevronRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun SettingsToggleItem(
    icon: ImageVector,
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    switchTag: String
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(horizontal = 16.dp, vertical = 12.dp),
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
        Spacer(modifier = Modifier.width(12.dp))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(switchTag)
        )
    }
}
