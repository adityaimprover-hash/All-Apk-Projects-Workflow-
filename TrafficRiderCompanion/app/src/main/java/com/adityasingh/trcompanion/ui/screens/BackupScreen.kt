package com.adityasingh.trcompanion.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.adityasingh.trcompanion.data.BackupRecord
import com.adityasingh.trcompanion.data.RestoreResult
import com.adityasingh.trcompanion.data.VerifyResult
import com.adityasingh.trcompanion.ui.AppViewModel
import com.adityasingh.trcompanion.ui.formatBytes
import com.adityasingh.trcompanion.ui.formatTime
import kotlinx.coroutines.launch

@Composable
fun BackupScreen(vm: AppViewModel) {
    val backups by vm.backups.collectAsState()
    val scope = rememberCoroutineScope()

    var verifyResult by remember { mutableStateOf<Pair<BackupRecord, List<VerifyResult>>?>(null) }
    var restoreTarget by remember { mutableStateOf<BackupRecord?>(null) }
    var deleteTarget by remember { mutableStateOf<BackupRecord?>(null) }
    var restoreResult by remember { mutableStateOf<List<RestoreResult>?>(null) }

    Column(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxWidth().padding(14.dp)) {
            Text("Backup history", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.height(4.dp))
            Text(
                "Backups are kept inside the app's own storage with the original folder structure " +
                    "and a SHA-256 for every file.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(10.dp))
            Button(onClick = {
                vm.runTask("Creating backup…") {
                    val roots = vm.accessibleRoots()
                    if (roots.isEmpty()) {
                        "No accessible game folder to back up. Connect the shell service on the Status tab."
                    } else {
                        val rec = vm.backupManager.createBackup(roots, "Manual backup")
                        "Backup saved: ${rec.fileCount} file(s), ${formatBytes(rec.totalBytes)}"
                    }
                }
            }) { Text("Create backup now") }
        }

        if (backups.isEmpty()) {
            Text(
                "No backups yet.",
                Modifier.padding(16.dp),
                style = MaterialTheme.typography.bodySmall
            )
        }

        LazyColumn(Modifier.fillMaxSize()) {
            items(backups, key = { it.id }) { rec ->
                Card(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)) {
                    Column(Modifier.padding(12.dp)) {
                        Text(rec.label, style = MaterialTheme.typography.bodyMedium)
                        Text(
                            "${formatTime(rec.createdAt)} · ${rec.fileCount} file(s) · ${formatBytes(rec.totalBytes)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            "manifest ${rec.manifestSha256.take(16)}…",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(6.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            TextButton(onClick = {
                                scope.launch {
                                    val res = vm.backupManager.verify(rec)
                                    verifyResult = rec to res
                                }
                            }) { Text("Verify") }
                            TextButton(onClick = { restoreTarget = rec }) { Text("Restore") }
                            TextButton(onClick = { deleteTarget = rec }) { Text("Delete") }
                        }
                    }
                }
            }
        }
    }

    verifyResult?.let { (rec, results) ->
        AlertDialog(
            onDismissRequest = { verifyResult = null },
            confirmButton = { TextButton(onClick = { verifyResult = null }) { Text("Close") } },
            title = { Text("SHA-256 verification") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text(rec.label, style = MaterialTheme.typography.bodySmall)
                    Spacer(Modifier.height(6.dp))
                    results.forEach { r ->
                        Text(
                            (if (r.ok) "OK  " else "BAD  ") + r.path + " — " + r.message,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (r.ok) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.error
                        )
                    }
                }
            }
        )
    }

    restoreTarget?.let { rec ->
        AlertDialog(
            onDismissRequest = { restoreTarget = null },
            confirmButton = {
                TextButton(onClick = {
                    restoreTarget = null
                    vm.runTask("Restoring backup…") {
                        val roots = vm.accessibleRoots()
                        if (roots.isNotEmpty()) {
                            vm.backupManager.createBackup(roots, "Pre-restore snapshot")
                        }
                        val res = vm.backupManager.restore(rec, overwriteChanged = true)
                        restoreResult = res
                        val restored = res.count { it.status == "restored" }
                        val failed = res.count { it.status == "failed" }
                        "Restore finished: $restored restored, $failed failed, ${res.size - restored - failed} unchanged"
                    }
                }) { Text("Restore and overwrite") }
            },
            dismissButton = { TextButton(onClick = { restoreTarget = null }) { Text("Cancel") } },
            title = { Text("Restore this backup?") },
            text = {
                Text(
                    "Every file in the backup is written back to its original path. Files that are currently " +
                        "different will be overwritten. A snapshot of the current files is taken first, and each " +
                        "restored file is checked against its SHA-256.\n\n" +
                        "Close Traffic Rider before restoring.",
                    style = MaterialTheme.typography.bodySmall
                )
            }
        )
    }

    deleteTarget?.let { rec ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            confirmButton = {
                TextButton(onClick = {
                    deleteTarget = null
                    vm.runTask("Deleting backup…") {
                        vm.backupManager.deleteBackup(rec)
                        "Backup deleted"
                    }
                }) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { deleteTarget = null }) { Text("Cancel") } },
            title = { Text("Delete this backup?") },
            text = { Text("${rec.label} · ${formatTime(rec.createdAt)}", style = MaterialTheme.typography.bodySmall) }
        )
    }

    restoreResult?.let { results ->
        AlertDialog(
            onDismissRequest = { restoreResult = null },
            confirmButton = { TextButton(onClick = { restoreResult = null }) { Text("Close") } },
            title = { Text("Restore report") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    results.forEach { r ->
                        Text(
                            "${r.status.uppercase()}  ${r.path}\n   ${r.message}",
                            style = MaterialTheme.typography.bodySmall,
                            color = if (r.status == "failed") MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }
        )
    }
}
