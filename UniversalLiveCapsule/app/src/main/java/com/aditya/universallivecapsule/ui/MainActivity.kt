package com.aditya.universallivecapsule.ui

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.aditya.universallivecapsule.UniversalLiveCapsuleApp
import com.aditya.universallivecapsule.model.AppPriorityTier
import com.aditya.universallivecapsule.model.CapsuleThemeMode
import com.aditya.universallivecapsule.model.LiveCapsuleUiState
import com.aditya.universallivecapsule.service.FloatingCapsuleOverlayService
import com.aditya.universallivecapsule.service.UniversalNotificationListenerService
import com.aditya.universallivecapsule.ui.capsule.ExpandedCapsuleCard
import com.aditya.universallivecapsule.ui.theme.UniversalLiveCapsuleTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : ComponentActivity() {

    private val postNotificationLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) {
        UniversalLiveCapsuleApp.instance.liveActivityRepository.refreshDiagnostics()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        setContent {
            val app = UniversalLiveCapsuleApp.instance
            val uiState by app.liveActivityRepository.uiState.collectAsStateWithLifecycle()

            UniversalLiveCapsuleTheme(themeMode = uiState.settings.themeMode) {
                UniversalCapsuleMainScreen(
                    uiState = uiState,
                    onRequestPostNotifications = {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            postNotificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        }
                    },
                    onOpenNotificationListenerSettings = {
                        startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                    },
                    onOpenOverlaySettings = {
                        startActivity(
                            Intent(
                                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                Uri.parse("package:$packageName")
                            )
                        )
                    },
                    onOpenPromotedSettings = {
                        runCatching {
                            startActivity(app.realmeBridge.createPromotionSettingsIntent())
                        }.onFailure {
                            startActivity(
                                Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                                    putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
                                }
                            )
                        }
                    },
                    onStartDiagnosticDownload = {
                        app.downloadManagerTracker.enqueueDiagnosticSampleDownload(
                            url = "https://speed.hetzner.de/10MB.bin",
                            fileName = "CapsuleTest_10MB.bin"
                        )
                    }
                )
            }
        }
    }
}

private data class InstalledAppEntry(
    val packageName: String,
    val label: String
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun UniversalCapsuleMainScreen(
    uiState: LiveCapsuleUiState,
    onRequestPostNotifications: () -> Unit,
    onOpenNotificationListenerSettings: () -> Unit,
    onOpenOverlaySettings: () -> Unit,
    onOpenPromotedSettings: () -> Unit,
    onStartDiagnosticDownload: () -> Unit
) {
    val context = LocalContext.current
    val app = UniversalLiveCapsuleApp.instance
    val lifecycleOwner = LocalLifecycleOwner.current

    var selectedTab by remember { mutableIntStateOf(0) }
    var hasListenerPerm by remember { mutableStateOf(isNotificationListenerEnabled(context)) }
    var hasOverlayPerm by remember { mutableStateOf(Settings.canDrawOverlays(context)) }
    var hasPostNotifPerm by remember { mutableStateOf(hasPostNotificationPermission(context)) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                hasListenerPerm = isNotificationListenerEnabled(context)
                hasOverlayPerm = Settings.canDrawOverlays(context)
                hasPostNotifPerm = hasPostNotificationPermission(context)
                app.liveActivityRepository.refreshDiagnostics()
                if (hasOverlayPerm && uiState.settings.overlayEnabled) {
                    FloatingCapsuleOverlayService.start(context)
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = "Universal Live Capsule",
                            fontWeight = FontWeight.Bold,
                            fontSize = 19.sp
                        )
                        Text(
                            text = if (uiState.isListenerConnected) {
                                "Listening to all installed apps • ${uiState.activeActivities.size} live"
                            } else {
                                "Notification access required"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            )
        },
        bottomBar = {
            NavigationBar {
                NavigationBarItem(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    icon = { Icon(Icons.Rounded.NotificationsActive, contentDescription = null) },
                    label = { Text("Live Hub") }
                )
                NavigationBarItem(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    icon = { Icon(Icons.Rounded.Apps, contentDescription = null) },
                    label = { Text("Apps") }
                )
                NavigationBarItem(
                    selected = selectedTab == 2,
                    onClick = { selectedTab = 2 },
                    icon = { Icon(Icons.Rounded.History, contentDescription = null) },
                    label = { Text("History") }
                )
                NavigationBarItem(
                    selected = selectedTab == 3,
                    onClick = { selectedTab = 3 },
                    icon = { Icon(Icons.Rounded.Settings, contentDescription = null) },
                    label = { Text("Setup") }
                )
            }
        }
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            when (selectedTab) {
                0 -> LiveHubTab(
                    uiState = uiState,
                    hasListenerPerm = hasListenerPerm,
                    hasOverlayPerm = hasOverlayPerm,
                    hasPostNotifPerm = hasPostNotifPerm,
                    onOpenListenerSettings = onOpenNotificationListenerSettings,
                    onOpenOverlaySettings = onOpenOverlaySettings,
                    onRequestPostNotifications = onRequestPostNotifications,
                    onOpenPromotedSettings = onOpenPromotedSettings,
                    onStartDiagnosticDownload = onStartDiagnosticDownload
                )
                1 -> InstalledAppsFilterTab(uiState = uiState)
                2 -> NotificationHistoryTab(uiState = uiState)
                3 -> AppearanceAndDiagnosticsTab(
                    uiState = uiState,
                    hasOverlayPerm = hasOverlayPerm,
                    onOpenOverlaySettings = onOpenOverlaySettings,
                    onOpenPromotedSettings = onOpenPromotedSettings
                )
            }
        }
    }
}

@Composable
private fun LiveHubTab(
    uiState: LiveCapsuleUiState,
    hasListenerPerm: Boolean,
    hasOverlayPerm: Boolean,
    hasPostNotifPerm: Boolean,
    onOpenListenerSettings: () -> Unit,
    onOpenOverlaySettings: () -> Unit,
    onRequestPostNotifications: () -> Unit,
    onOpenPromotedSettings: () -> Unit,
    onStartDiagnosticDownload: () -> Unit
) {
    val app = UniversalLiveCapsuleApp.instance

    // Partition downloads/transfers vs other live activities so LazyColumn never receives duplicate keys
    val nonTransferActivities = remember(uiState.activeActivities) {
        uiState.activeActivities.filter { it.downloadTelemetry == null }
    }

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        if (!hasListenerPerm || !hasOverlayPerm || !hasPostNotifPerm) {
            item(key = "perm_banner") {
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.45f)
                    ),
                    shape = RoundedCornerShape(20.dp)
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.WarningAmber, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text("Required Permissions", fontWeight = FontWeight.Bold)
                        }
                        Spacer(Modifier.height(8.dp))
                        if (!hasListenerPerm) {
                            Button(onClick = onOpenListenerSettings, modifier = Modifier.fillMaxWidth()) {
                                Text("1. Enable Notification Access (All Apps)")
                            }
                            Spacer(Modifier.height(6.dp))
                        }
                        if (!hasPostNotifPerm) {
                            OutlinedButton(onClick = onRequestPostNotifications, modifier = Modifier.fillMaxWidth()) {
                                Text("2. Allow Post Notifications (Live Alerts Bridge)")
                            }
                            Spacer(Modifier.height(6.dp))
                        }
                        if (!hasOverlayPerm) {
                            OutlinedButton(onClick = onOpenOverlaySettings, modifier = Modifier.fillMaxWidth()) {
                                Text("3. Allow Display Over Other Apps (Floating Capsule)")
                            }
                        }
                    }
                }
            }
        }

        uiState.diagnostics?.let { diag ->
            item(key = "realme_diag_card") {
                Card(shape = RoundedCornerShape(20.dp)) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text(
                            text = "Realme UI / Android 16 Integration Status",
                            fontWeight = FontWeight.Bold,
                            style = MaterialTheme.typography.titleSmall
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = "${diag.detectedOemUi} • Android ${diag.androidRelease} (API ${diag.androidSdkInt})",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = diag.activeDeliveryMode,
                            fontWeight = FontWeight.SemiBold,
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = diag.explanation,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (diag.supportsAndroid16PromotedUpdates && !diag.canPostPromotedNotifications) {
                            Spacer(Modifier.height(10.dp))
                            Button(onClick = onOpenPromotedSettings) {
                                Text("Enable Live Updates Promotion in Settings")
                            }
                        }
                    }
                }
            }
        }

        item(key = "transfers_header") {
            Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "Active Downloads & Transfers (${uiState.activeDownloads.size})",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                OutlinedButton(onClick = onStartDiagnosticDownload) {
                    Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Real Download Test", fontSize = 12.sp)
                }
            }
        }

        if (uiState.activeDownloads.isNotEmpty()) {
            items(uiState.activeDownloads, key = { "dl_${it.stableKey}" }) { dlActivity ->
                ExpandedCapsuleCard(
                    activity = dlActivity,
                    allActivities = uiState.activeActivities,
                    allDownloads = uiState.activeDownloads,
                    hideSensitive = false,
                    blurRadiusDp = uiState.settings.blurRadiusDp,
                    surfaceOpacity = uiState.settings.surfaceOpacity,
                    onCollapse = null,
                    onSelectActivity = { app.liveActivityRepository.selectActivity(it) },
                    onOpenApp = { app.liveActivityRepository.openSourceApp(dlActivity) },
                    onOpenDownload = { app.downloadManagerTracker.openDownload(it) },
                    onCancelDownload = { app.downloadManagerTracker.cancelDownload(it) },
                    onDismiss = { app.liveActivityRepository.markUserDismissed(dlActivity.stableKey, true) }
                )
            }
        }

        if (nonTransferActivities.isNotEmpty()) {
            item(key = "other_activities_header") {
                Text(
                    text = "Other Live Activities (${nonTransferActivities.size})",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            }
            items(nonTransferActivities, key = { "act_${it.stableKey}" }) { item ->
                ExpandedCapsuleCard(
                    activity = item,
                    allActivities = uiState.activeActivities,
                    allDownloads = uiState.activeDownloads,
                    hideSensitive = false,
                    blurRadiusDp = uiState.settings.blurRadiusDp,
                    surfaceOpacity = uiState.settings.surfaceOpacity,
                    onCollapse = null,
                    onSelectActivity = { app.liveActivityRepository.selectActivity(it) },
                    onOpenApp = { app.liveActivityRepository.openSourceApp(item) },
                    onOpenDownload = { app.downloadManagerTracker.openDownload(it) },
                    onCancelDownload = { app.downloadManagerTracker.cancelDownload(it) },
                    onDismiss = { app.liveActivityRepository.markUserDismissed(item.stableKey, true) }
                )
            }
        }

        if (uiState.activeActivities.isEmpty()) {
            item(key = "empty_live_card") {
                Card(shape = RoundedCornerShape(20.dp)) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(24.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.CheckCircle,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(36.dp)
                        )
                        Spacer(Modifier.height(10.dp))
                        Text("No Active Live Alerts Right Now", fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "Start a download or upload in Chrome, Telegram, Drive, or Play Store, play music, or receive any notification — it will appear here and in the capsule automatically.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun InstalledAppsFilterTab(uiState: LiveCapsuleUiState) {
    val context = LocalContext.current
    val app = UniversalLiveCapsuleApp.instance
    var searchQuery by remember { mutableStateOf("") }
    var installedApps by remember { mutableStateOf<List<InstalledAppEntry>>(emptyList()) }

    LaunchedEffect(Unit) {
        installedApps = withContext(Dispatchers.IO) {
            val pm = context.packageManager
            pm.getInstalledApplications(PackageManager.GET_META_DATA)
                .filter { it.packageName != context.packageName }
                .map { info ->
                    InstalledAppEntry(
                        packageName = info.packageName,
                        label = pm.getApplicationLabel(info).toString()
                    )
                }
                .sortedBy { it.label.lowercase(Locale.ROOT) }
        }
    }

    val filtered = remember(installedApps, searchQuery) {
        if (searchQuery.isBlank()) installedApps
        else installedApps.filter {
            it.label.contains(searchQuery, ignoreCase = true) ||
                it.packageName.contains(searchQuery, ignoreCase = true)
        }
    }

    Column(modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        OutlinedTextField(
            value = searchQuery,
            onValueChange = { searchQuery = it },
            placeholder = { Text("Search ${installedApps.size} installed apps...") },
            singleLine = true,
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 8.dp)
        )

        LazyColumn(
            verticalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(bottom = 16.dp)
        ) {
            items(filtered, key = { it.packageName }) { entry ->
                val rule = uiState.settings.appRules[entry.packageName]
                val enabled = rule?.enabled ?: true
                val priority = rule?.priority ?: AppPriorityTier.NORMAL

                // Offload icon decoding to Dispatchers.IO so scrolling 150+ apps stays 60/120fps smooth
                val iconBitmap by produceState<Bitmap?>(
                    initialValue = app.artworkExtractor.getCachedIconOnly(entry.packageName),
                    key1 = entry.packageName
                ) {
                    if (value == null || value?.isRecycled == true) {
                        value = withContext(Dispatchers.IO) {
                            app.artworkExtractor.getAppIconBitmap(entry.packageName)
                        }
                    }
                }

                Card(shape = RoundedCornerShape(16.dp)) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            val bmp = iconBitmap
                            if (bmp != null && !bmp.isRecycled) {
                                Image(
                                    bitmap = bmp.asImageBitmap(),
                                    contentDescription = entry.label,
                                    modifier = Modifier
                                        .size(36.dp)
                                        .clip(CircleShape)
                                )
                            } else {
                                Box(
                                    modifier = Modifier
                                        .size(36.dp)
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.surfaceVariant)
                                )
                            }
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(entry.label, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    entry.packageName,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Switch(
                                checked = enabled,
                                onCheckedChange = { app.settingsRepository.setAppEnabled(entry.packageName, it) }
                            )
                        }
                        if (enabled) {
                            Spacer(Modifier.height(6.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                AppPriorityTier.entries.forEach { tier ->
                                    FilterChip(
                                        selected = priority == tier,
                                        onClick = { app.settingsRepository.setAppPriority(entry.packageName, tier) },
                                        label = { Text(tier.label, fontSize = 11.sp) }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun NotificationHistoryTab(uiState: LiveCapsuleUiState) {
    val app = UniversalLiveCapsuleApp.instance
    val formatter = remember { SimpleDateFormat("HH:mm:ss", Locale.getDefault()) }

    Column(modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Row(
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)
        ) {
            Text(
                text = "Captured Activity History (${uiState.history.size})",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
            IconButton(onClick = { app.liveActivityRepository.clearHistory() }) {
                Icon(Icons.Rounded.DeleteSweep, contentDescription = "Clear history")
            }
        }

        LazyColumn(
            verticalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(bottom = 16.dp)
        ) {
            items(uiState.history, key = { it.id }) { entry ->
                Card(shape = RoundedCornerShape(16.dp)) {
                    Column(modifier = Modifier.fillMaxWidth().padding(12.dp)) {
                        Row(
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "${entry.appName} • ${entry.type.displayLabel}",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = formatter.format(Date(entry.timestampMs)),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(entry.title, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (entry.body.isNotBlank()) {
                            Text(
                                entry.body,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AppearanceAndDiagnosticsTab(
    uiState: LiveCapsuleUiState,
    hasOverlayPerm: Boolean,
    onOpenOverlaySettings: () -> Unit,
    onOpenPromotedSettings: () -> Unit
) {
    val context = LocalContext.current
    val app = UniversalLiveCapsuleApp.instance
    val s = uiState.settings

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        item(key = "delivery_engines") {
            Card(shape = RoundedCornerShape(20.dp)) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text("Delivery Engines", fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(10.dp))
                    SettingSwitchRow(
                        title = "Floating Capsule Overlay",
                        subtitle = "Dynamic artwork glass capsule over status bar / cutout",
                        checked = s.overlayEnabled,
                        onCheckedChange = { enabled ->
                            app.settingsRepository.update { it.copy(overlayEnabled = enabled) }
                            if (enabled) {
                                if (hasOverlayPerm) FloatingCapsuleOverlayService.start(context)
                                else onOpenOverlaySettings()
                            } else {
                                FloatingCapsuleOverlayService.stop(context)
                            }
                        }
                    )
                    Spacer(Modifier.height(8.dp))
                    SettingSwitchRow(
                        title = "Realme UI 7 / Android 16 Native Bridge",
                        subtitle = "Publishes ProgressStyle Promoted Ongoing Live Updates when OS allows",
                        checked = s.nativeRealmeLiveAlertsEnabled,
                        onCheckedChange = { enabled ->
                            app.settingsRepository.update { it.copy(nativeRealmeLiveAlertsEnabled = enabled) }
                        }
                    )
                    Spacer(Modifier.height(8.dp))
                    SettingSwitchRow(
                        title = "Privacy Lock-Screen Redaction",
                        subtitle = "Mask sensitive message content when device is locked",
                        checked = s.hideSensitiveWhenLocked,
                        onCheckedChange = { enabled ->
                            app.settingsRepository.update { it.copy(hideSensitiveWhenLocked = enabled) }
                        }
                    )
                }
            }
        }

        item(key = "glass_appearance") {
            Card(shape = RoundedCornerShape(20.dp)) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text("Capsule Theme & Glass Appearance", fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        CapsuleThemeMode.entries.forEach { mode ->
                            FilterChip(
                                selected = s.themeMode == mode,
                                onClick = { app.settingsRepository.update { it.copy(themeMode = mode) } },
                                label = { Text(mode.label) }
                            )
                        }
                    }

                    Spacer(Modifier.height(12.dp))
                    Text("Artwork Background Blur: ${s.blurRadiusDp.toInt()} dp", style = MaterialTheme.typography.bodySmall)
                    Slider(
                        value = s.blurRadiusDp,
                        onValueChange = { v -> app.settingsRepository.update { it.copy(blurRadiusDp = v) } },
                        valueRange = 4f..36f
                    )

                    Text("Glass Surface Opacity: ${(s.surfaceOpacity * 100).toInt()}%", style = MaterialTheme.typography.bodySmall)
                    Slider(
                        value = s.surfaceOpacity,
                        onValueChange = { v -> app.settingsRepository.update { it.copy(surfaceOpacity = v) } },
                        valueRange = 0.72f..0.98f
                    )

                    Text("Top Cutout Offset: ${s.topMarginDp} dp", style = MaterialTheme.typography.bodySmall)
                    Slider(
                        value = s.topMarginDp.toFloat(),
                        onValueChange = { v -> app.settingsRepository.update { it.copy(topMarginDp = v.toInt()) } },
                        valueRange = 0f..48f
                    )

                    Text("Horizontal Offset: ${s.horizontalOffsetDp} dp", style = MaterialTheme.typography.bodySmall)
                    Slider(
                        value = s.horizontalOffsetDp.toFloat(),
                        onValueChange = { v -> app.settingsRepository.update { it.copy(horizontalOffsetDp = v.toInt()) } },
                        valueRange = -48f..48f
                    )

                    Text("Auto-Collapse Expanded Capsule: ${s.autoCollapseDelaySec}s", style = MaterialTheme.typography.bodySmall)
                    Slider(
                        value = s.autoCollapseDelaySec.toFloat(),
                        onValueChange = { v -> app.settingsRepository.update { it.copy(autoCollapseDelaySec = v.toInt()) } },
                        valueRange = 0f..30f
                    )

                    Text("Completed Download Visibility: ${s.showCompletedDownloadsSec}s", style = MaterialTheme.typography.bodySmall)
                    Slider(
                        value = s.showCompletedDownloadsSec.toFloat(),
                        onValueChange = { v -> app.settingsRepository.update { it.copy(showCompletedDownloadsSec = v.toInt()) } },
                        valueRange = 4f..60f
                    )
                }
            }
        }

        uiState.diagnostics?.let { diag ->
            item(key = "live_diagnostics") {
                Card(shape = RoundedCornerShape(20.dp)) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text("Live Promotion Diagnostics", fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(6.dp))
                        Text("Device: ${diag.manufacturer} ${diag.model}", style = MaterialTheme.typography.bodySmall)
                        Text("OS UI: ${diag.detectedOemUi} (API ${diag.androidSdkInt})", style = MaterialTheme.typography.bodySmall)
                        Text("canPostPromotedNotifications(): ${diag.canPostPromotedNotifications}", style = MaterialTheme.typography.bodySmall)
                        Text("hasPromotableCharacteristics(): ${diag.lastNotificationHasPromotableCharacteristics}", style = MaterialTheme.typography.bodySmall)
                        Text("FLAG_PROMOTED_ONGOING active: ${diag.lastNotificationActuallyPromoted}", style = MaterialTheme.typography.bodySmall)
                        Spacer(Modifier.height(8.dp))
                        OutlinedButton(onClick = onOpenPromotedSettings) {
                            Text("Open System Promotion Settings")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.Medium)
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(Modifier.width(12.dp))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

private fun isNotificationListenerEnabled(context: Context): Boolean {
    val flat = Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners")
        ?: return false
    val cn = ComponentName(context, UniversalNotificationListenerService::class.java)
    return flat.contains(cn.flattenToString()) || flat.contains(cn.flattenToShortString())
}

private fun hasPostNotificationPermission(context: Context): Boolean {
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED
    } else {
        true
    }
}
