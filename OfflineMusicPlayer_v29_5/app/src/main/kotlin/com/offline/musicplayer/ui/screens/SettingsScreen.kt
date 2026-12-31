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
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Info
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.offline.musicplayer.ui.theme.AppSettings
import com.offline.musicplayer.ui.theme.AppThemeMode
import com.offline.musicplayer.ui.theme.AppVersion
import com.offline.musicplayer.ui.theme.AppWindowInsets

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    appSettings: AppSettings = AppSettings(),
    onSelectAppThemeMode: (AppThemeMode) -> Unit = {},
    onSetAutoScanOnLaunch: (Boolean) -> Unit = {},
    onSetRestorePlaybackOnLaunch: (Boolean) -> Unit = {},
    onSetRestartTrackThresholdSec: (Int) -> Unit = {}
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
            SectionHeader("Appearance")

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

            SectionHeader("Library")

            SettingsToggleItem(
                icon = Icons.Default.Sync,
                title = "Auto-Scan on Launch",
                subtitle = "Detect added, modified, or deleted audio files when opening the app",
                checked = appSettings.autoScanOnLaunch,
                onCheckedChange = onSetAutoScanOnLaunch,
                modifier = Modifier.testTag("settings_auto_scan_row"),
                switchTag = "settings_auto_scan_switch"
            )

            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

            SectionHeader("About")

            SettingsRowItem(
                icon = Icons.Default.Info,
                title = "Offline Music Player",
                subtitle = "Version ${AppVersion.VERSION_NAME} (Build ${AppVersion.VERSION_CODE}) • Offline Audio Player",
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
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)?
) {
    val rowModifier = if (onClick != null) {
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
