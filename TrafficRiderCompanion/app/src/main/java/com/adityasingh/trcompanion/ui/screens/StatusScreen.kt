package com.adityasingh.trcompanion.ui.screens

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.adityasingh.trcompanion.overlay.FloatingCompanionService
import com.adityasingh.trcompanion.shell.ShizukuShell
import com.adityasingh.trcompanion.ui.AppViewModel
import com.adityasingh.trcompanion.ui.Bullet
import com.adityasingh.trcompanion.ui.InfoRow
import com.adityasingh.trcompanion.ui.SectionCard
import com.adityasingh.trcompanion.ui.formatTime
import kotlinx.coroutines.delay

@Composable
fun StatusScreen(vm: AppViewModel) {
    val shell by vm.shell.collectAsState()
    val info by vm.gameInfo.collectAsState()
    val context = LocalContext.current
    var overlayAllowed by remember { mutableStateOf(Settings.canDrawOverlays(context)) }

    LaunchedEffect(Unit) {
        while (true) {
            ShizukuShell.refresh()
            overlayAllowed = Settings.canDrawOverlays(context)
            delay(2000)
        }
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {

        SectionCard("Shizuku") {
            InfoRow(
                "Shizuku app",
                if (shell.binderAlive) "Running, service v${shell.shizukuVersion}" else "Not running"
            )
            InfoRow("Permission", if (shell.permissionGranted) "Granted" else "Not granted")
            InfoRow(
                "Identity (uid)",
                when {
                    shell.uid == 0 -> "0 · root"
                    shell.uid == 2000 -> "2000 · shell (ADB mode)"
                    shell.uid > 0 -> "${shell.uid}"
                    else -> "not connected"
                }
            )
            InfoRow("Shell service", if (shell.connected) "Connected" else "Not connected")
            shell.error?.let {
                Text(
                    "Last error: $it",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                when {
                    !shell.binderAlive -> Button(onClick = { ShizukuShell.refresh() }) { Text("Check again") }
                    !shell.permissionGranted -> Button(onClick = { ShizukuShell.requestPermission() }) {
                        Text("Grant permission")
                    }
                    !shell.connected -> Button(onClick = { ShizukuShell.bind() }) { Text("Connect shell service") }
                    else -> OutlinedButton(onClick = { ShizukuShell.unbind() }) { Text("Disconnect") }
                }
                TextButton(onClick = { ShizukuShell.refresh() }) { Text("Re-check") }
            }
            Spacer(Modifier.height(6.dp))
            Text(
                "Shizuku started over ADB runs as uid 2000 (shell). It can read Android/data and " +
                    "Android/obb but not another app's /data/data folder. Root mode (uid 0) is shown " +
                    "when Shizuku was started as root.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        SectionCard("Traffic Rider") {
            val g = info
            if (g == null) {
                Text("Checking the installed game…", style = MaterialTheme.typography.bodySmall)
            } else if (!g.installed) {
                Text(
                    g.error ?: "Traffic Rider is not installed",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            } else {
                InfoRow("Version", "${g.versionName} (code ${g.versionCode})")
                InfoRow("Min / target SDK", "${g.minSdk} / ${g.targetSdk}")
                InfoRow("Installed by", g.installer)
                InfoRow("Last update", formatTime(g.lastUpdateTime))
                InfoRow("APK path", g.apkPath)
                if (g.splitApks.isNotEmpty()) InfoRow("Split APKs", "${g.splitApks.size}")
                g.engineNotes.take(4).forEach { Bullet(it) }
            }
            Spacer(Modifier.height(8.dp))
            TextButton(onClick = { vm.refreshGameInfo() }) { Text("Re-read game info") }
        }

        SectionCard("Floating companion") {
            InfoRow("Overlay permission", if (overlayAllowed) "Granted" else "Not granted")
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!overlayAllowed) {
                    Button(onClick = {
                        context.startActivity(
                            Intent(
                                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                Uri.parse("package:${context.packageName}")
                            )
                        )
                    }) { Text("Grant overlay permission") }
                } else {
                    Button(onClick = {
                        ContextCompat.startForegroundService(
                            context,
                            Intent(context, FloatingCompanionService::class.java)
                        )
                    }) { Text("Start floating companion") }
                    OutlinedButton(onClick = {
                        context.stopService(Intent(context, FloatingCompanionService::class.java))
                    }) { Text("Stop") }
                }
            }
        }

        SectionCard("What this app cannot do") {
            Bullet("It cannot read /data/data/com.skgames.trafficrider unless Shizuku is running as root (uid 0). In ADB mode the shell uid is blocked there by Android.")
            Bullet("It does not decrypt obscured or encrypted save values (for example CodeStage ObscuredPrefs). Files with no readable identifiers are reported as such.")
            Bullet("It does not touch the game's memory, anti-cheat or Google Play Games cloud saves.")
            Bullet("A local save edit stays local. Google Play Games cloud saves are not changed and may overwrite local progress on the next sync.")
        }
    }
}
