package com.adityasingh.trcompanion.ui.screens

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.adityasingh.trcompanion.ui.AppViewModel
import com.adityasingh.trcompanion.ui.Bullet
import com.adityasingh.trcompanion.ui.InfoRow
import com.adityasingh.trcompanion.ui.SectionCard
import com.adityasingh.trcompanion.ui.formatTime

@Composable
fun InspectorScreen(vm: AppViewModel) {
    val info by vm.gameInfo.collectAsState()
    val g = info

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
        if (g == null) {
            Text("Reading the installed game…", Modifier.padding(16.dp), style = MaterialTheme.typography.bodySmall)
            return@Column
        }
        if (!g.installed) {
            SectionCard("Traffic Rider") {
                Text(
                    g.error ?: "Not installed",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }
            return@Column
        }

        SectionCard("Installed package") {
            InfoRow("Package", g.packageName)
            InfoRow("Version name", g.versionName)
            InfoRow("Version code", g.versionCode.toString())
            InfoRow("Min SDK", g.minSdk.toString())
            InfoRow("Target SDK", g.targetSdk.toString())
            InfoRow("Installed by", g.installer)
            InfoRow("First install", formatTime(g.firstInstallTime))
            InfoRow("Last update", formatTime(g.lastUpdateTime))
            InfoRow("APK path", g.apkPath)
            InfoRow("Native lib dir", g.nativeLibraryDir)
            InfoRow("Split APKs", g.splitApks.size.toString())
        }

        SectionCard("APK inspection") {
            g.engineNotes.forEach { Bullet(it) }
        }

        SectionCard("Declared permissions") {
            g.permissions.forEach { Bullet(it) }
        }

        SectionCard("Google Play Games") {
            InfoRow("Play Games app installed", if (g.playGamesInstalled) "Yes" else "No")
            g.playGamesSignals.forEach { Bullet(it) }
        }

        SectionCard("Local save vs cloud save") {
            Bullet("A local save is the file the game writes in its own storage on this phone. Editing or restoring it changes only this phone.")
            Bullet("A Google Play Games cloud save is a copy the game uploads to the player's Play Games account. It is not changed by anything this app does.")
            Bullet("When the game signs in and loads from the cloud, the cloud copy can replace local progress. The cloud copy can also be uploaded over your local edit.")
            Bullet("Turn off Play Games sign-in or disconnect the game from Play Games before editing if you want to keep the local change.")
            Bullet("The app does not sign in to Play Games, read cloud saves, or claim that a local change is synchronised.")
        }

        TextButton(
            onClick = { vm.refreshGameInfo() },
            modifier = Modifier.padding(horizontal = 12.dp)
        ) { Text("Re-read installed package") }
    }
}
