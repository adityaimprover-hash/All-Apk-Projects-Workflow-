package com.adityasingh.trcompanion.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.adityasingh.trcompanion.data.Balance
import com.adityasingh.trcompanion.data.BalanceReport
import com.adityasingh.trcompanion.data.SaveAnalyzer
import com.adityasingh.trcompanion.data.SaveScanner
import com.adityasingh.trcompanion.shell.RemoteFs
import com.adityasingh.trcompanion.ui.AppGraph
import com.adityasingh.trcompanion.ui.AppViewModel
import com.adityasingh.trcompanion.ui.Bullet
import com.adityasingh.trcompanion.ui.SectionCard
import kotlinx.coroutines.launch

@Composable
fun CashGoldScreen(vm: AppViewModel) {
    val shell by vm.shell.collectAsState()
    val scope = rememberCoroutineScope()

    var report by remember { mutableStateOf<BalanceReport?>(null) }
    var scanning by remember { mutableStateOf(false) }
    var scanKey by remember { mutableStateOf(0) }
    var note by remember { mutableStateOf<String?>(null) }
    var editTarget by remember { mutableStateOf<Balance?>(null) }

    LaunchedEffect(scanKey, shell.connected) {
        if (!shell.connected) {
            note = "Shizuku shell service is not connected. Connect it on the Status tab first."
            return@LaunchedEffect
        }
        scanning = true
        note = null
        try {
            val r = SaveScanner.scanBalances()
            report = r
            AppGraph.update {
                it.copy(cash = r.cash?.value?.toString(), gold = r.gold?.value?.toString())
            }
        } catch (t: Throwable) {
            note = "Scan failed: ${t.message ?: t.toString()}"
        } finally {
            scanning = false
        }
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
        Column(Modifier.fillMaxWidth().padding(14.dp)) {
            Text(
                "Cash & Gold",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.primary
            )
            Spacer(Modifier.height(4.dp))
            Text(
                "Reads bankCash and bankGold from the save files the shell service can reach, and lets you " +
                    "change them only where the value is stored as plain text.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { scanKey++ }, enabled = !scanning) { Text("Scan balances") }
            }
            if (scanning) {
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.Center) { CircularProgressIndicator() }
            }
            note?.let {
                Spacer(Modifier.height(8.dp))
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }
        }

        val r = report ?: return@Column

        BalanceCard(
            title = "Cash",
            key = "bankCash",
            balance = r.cash,
            onSet = { editTarget = it }
        )
        BalanceCard(
            title = "Gold",
            key = "bankGold",
            balance = r.gold,
            onSet = { editTarget = it }
        )

        if (r.blockedReasons.isNotEmpty()) {
            SectionCard("Why the value cannot be changed") {
                r.blockedReasons.forEach { Bullet(it) }
            }
        }

        SectionCard("Good to know") {
            r.notes.forEach { Bullet(it) }
        }
    }

    editTarget?.let { balance ->
        val label = if (balance.key == "bankGold") "Gold" else "Cash"
        var text by remember(balance) { mutableStateOf(balance.value.toString()) }
        AlertDialog(
            onDismissRequest = { editTarget = null },
            confirmButton = {
                TextButton(onClick = {
                    val newValue = text.trim().toLongOrNull()
                    if (newValue == null || newValue < 0) {
                        vm.message.value = "Enter a whole number, 0 or more"
                    } else {
                        editTarget = null
                        scope.launch {
                            vm.busy.value = "Setting $label to $newValue…"
                            val result = try {
                                applyBalance(vm, balance, newValue, label)
                            } catch (t: Throwable) {
                                "Could not set $label: ${t.message ?: t.toString()}"
                            } finally {
                                vm.busy.value = null
                            }
                            vm.message.value = result
                            scanKey++
                        }
                    }
                }) { Text("Apply") }
            },
            dismissButton = { TextButton(onClick = { editTarget = null }) { Text("Cancel") } },
            title = { Text("Set $label") },
            text = {
                Column {
                    Text("Current value: ${balance.value}", style = MaterialTheme.typography.bodySmall)
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = text,
                        onValueChange = { text = it.filter { ch -> ch.isDigit() } },
                        label = { Text("Desired $label") },
                        singleLine = true
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "What happens on Apply:\n" +
                            "1. A backup of the accessible game folders is written first.\n" +
                            "2. The file is re-read and its SHA-256 is compared with the scan.\n" +
                            "3. Only the number is replaced; the rest of the file is untouched.\n" +
                            "4. The file is read back and the new value is checked.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "Close Traffic Rider first. If the game keeps the balance in memory or loads a " +
                            "Play Games cloud save, it can put the old value back.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        )
    }
}

@Composable
private fun BalanceCard(
    title: String,
    key: String,
    balance: Balance?,
    onSet: (Balance) -> Unit
) {
    SectionCard(title) {
        if (balance == null) {
            Text(
                "Not available — no plain-text $key value was found.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error
            )
            Spacer(Modifier.height(4.dp))
            Text(
                "See the reasons below.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else {
            Text(
                "$key = ${balance.value}",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(Modifier.height(4.dp))
            Text(balance.filePath, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text("file SHA-256 ${balance.sha256.take(16)}…", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(8.dp))
            Button(onClick = { onSet(balance) }) { Text("Set $title") }
        }
    }
}

/**
 * Backs up, re-checks the file, replaces the single number, then reads the file back and
 * verifies the new value. Returns a message that says exactly what happened.
 */
private suspend fun applyBalance(vm: AppViewModel, balance: Balance, newValue: Long, label: String): String {
    val roots = vm.accessibleRoots()
    if (roots.isNotEmpty()) {
        vm.backupManager.createBackup(roots, "Auto backup before setting $label")
    }

    val bytes = RemoteFs.readBytes(balance.filePath)
    if (RemoteFs.sha256Hex(bytes) != balance.sha256) {
        return "The file changed since the scan. Scan again before setting $label."
    }
    val text = SaveAnalyzer.decodeText(bytes) ?: return "The file is not readable text any more."
    val field = SaveAnalyzer.findFields(text).firstOrNull { it.key == balance.key && it.value == balance.value }
        ?: return "The ${balance.key} field is no longer there. Scan again."

    val newText = SaveAnalyzer.applyEdit(text, field, newValue)
    RemoteFs.writeBytes(balance.filePath, newText.toByteArray(Charsets.UTF_8))

    val after = RemoteFs.readBytes(balance.filePath)
    val afterText = SaveAnalyzer.decodeText(after)
    val afterFields = if (afterText != null) SaveAnalyzer.findFields(afterText) else emptyList()
    val verified = afterFields.any { it.key == balance.key && it.value == newValue }
    return if (verified) {
        "$label set to $newValue. The file was read back and ${balance.key} = $newValue is verified."
    } else {
        "The write finished but reading the file back did not show $label = $newValue. " +
            "Restore the backup from the Backups tab."
    }
}
