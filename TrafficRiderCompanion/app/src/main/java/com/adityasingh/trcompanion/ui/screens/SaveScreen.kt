package com.adityasingh.trcompanion.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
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
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.adityasingh.trcompanion.data.EditableField
import com.adityasingh.trcompanion.data.GamePaths
import com.adityasingh.trcompanion.data.SaveAnalysis
import com.adityasingh.trcompanion.data.SaveAnalyzer
import com.adityasingh.trcompanion.shell.RemoteEntry
import com.adityasingh.trcompanion.shell.RemoteFs
import com.adityasingh.trcompanion.ui.AppGraph
import com.adityasingh.trcompanion.ui.AppViewModel
import com.adityasingh.trcompanion.ui.formatBytes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class SaveCandidate(
    val entry: RemoteEntry,
    val analysis: SaveAnalysis?,
    val error: String? = null
)

private const val MAX_CANDIDATES = 60
private const val MAX_CANDIDATE_BYTES = 8L * 1024 * 1024

@Composable
fun SaveScreen(vm: AppViewModel) {
    val shell by vm.shell.collectAsState()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var candidates by remember { mutableStateOf<List<SaveCandidate>>(emptyList()) }
    var scanning by remember { mutableStateOf(false) }
    var scanNote by remember { mutableStateOf<String?>(null) }
    var detail by remember { mutableStateOf<SaveCandidate?>(null) }
    var editTarget by remember { mutableStateOf<Pair<SaveCandidate, EditableField>?>(null) }
    var scanKey by remember { mutableStateOf(0) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            scope.launch {
                try {
                    val bytes = withContext(Dispatchers.IO) {
                        context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                    }
                    if (bytes == null) {
                        scanNote = "Could not open the picked file"
                    } else {
                        val name = uri.lastPathSegment ?: "picked file"
                        val analysis = SaveAnalyzer.analyze(name, bytes)
                        detail = SaveCandidate(
                            entry = RemoteEntry(
                                name = name,
                                path = uri.toString(),
                                isDirectory = false,
                                size = bytes.size.toLong(),
                                lastModified = 0L,
                                canRead = true,
                                canWrite = false,
                                canExecute = false,
                                mode = "saf"
                            ),
                            analysis = analysis
                        )
                    }
                } catch (t: Throwable) {
                    scanNote = "Could not read the picked file: ${t.message}"
                }
            }
        }
    }

    LaunchedEffect(scanKey) {
        if (scanKey == 0) return@LaunchedEffect
        if (!shell.connected) {
            scanNote = "Shizuku shell service is not connected. Connect it on the Status tab first."
            return@LaunchedEffect
        }
        scanning = true
        scanNote = null
        try {
            val result = withContext(Dispatchers.IO) {
                val roots = RemoteFs.accessibleRoots(GamePaths.ALL_PATHS)
                val found = ArrayList<RemoteEntry>()
                for (r in roots) {
                    try {
                        val listing = RemoteFs.list(r, recursive = true)
                        for (e in listing.entries) {
                            if (e.isDirectory || !e.canRead) continue
                            if (e.size <= 0L || e.size > MAX_CANDIDATE_BYTES) continue
                            found.add(e)
                        }
                    } catch (_: Throwable) {
                    }
                }
                found.sortBy { it.size }
                val picked = found.take(MAX_CANDIDATES)
                val analysed = ArrayList<SaveCandidate>()
                for (e in picked) {
                    try {
                        val bytes = RemoteFs.readBytes(e.path, MAX_CANDIDATE_BYTES)
                        analysed.add(SaveCandidate(e, SaveAnalyzer.analyze(e.path, bytes)))
                    } catch (t: Throwable) {
                        analysed.add(SaveCandidate(e, null, t.message))
                    }
                }
                analysed
            }
            candidates = result
            scanNote = if (result.isEmpty()) {
                "No readable files found in the accessible folders. Android/data and Android/obb are the only places the shell uid can reach."
            } else {
                "Analysed ${result.size} file(s) from accessible folders."
            }
            val cash = result.firstNotNullOfOrNull { c -> c.analysis?.fields?.firstOrNull { it.key == "bankCash" }?.value }
            val gold = result.firstNotNullOfOrNull { c -> c.analysis?.fields?.firstOrNull { it.key == "bankGold" }?.value }
            AppGraph.update { it.copy(cash = cash?.toString(), gold = gold?.toString()) }
        } catch (t: Throwable) {
            scanNote = "Scan failed: ${t.message}"
        } finally {
            scanning = false
        }
    }

    Column(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxWidth().padding(14.dp)) {
            Text(
                "Save data analysis",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.primary
            )
            Spacer(Modifier.height(4.dp))
            Text(
                "Searches the accessible game folders for ${GamePaths.IDENTIFIERS.joinToString(", ")}.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { scanKey++ }, enabled = !scanning) { Text("Scan accessible folders") }
                OutlinedButton(onClick = { picker.launch(arrayOf("*/*")) }) { Text("Open a file copy") }
            }
            if (scanning) {
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.Center) { CircularProgressIndicator() }
            }
            scanNote?.let {
                Spacer(Modifier.height(8.dp))
                Text(it, style = MaterialTheme.typography.bodySmall)
            }
        }

        LazyColumn(Modifier.fillMaxSize()) {
            items(candidates, key = { it.entry.path }) { c ->
                Column(
                    Modifier.fillMaxWidth().clickable { detail = c }.padding(horizontal = 14.dp, vertical = 8.dp)
                ) {
                    Text(c.entry.name, style = MaterialTheme.typography.bodyMedium)
                    Text(c.entry.path, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    val a = c.analysis
                    if (a != null) {
                        Text(
                            "${formatBytes(a.size.toLong())} · ${a.format} · ${a.hits.size} identifier hit(s) · ${a.fields.size} editable field(s)",
                            style = MaterialTheme.typography.bodySmall,
                            color = if (a.hits.isNotEmpty() || a.fields.isNotEmpty()) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        Text("Not analysed: ${c.error ?: "unknown error"}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    }
                }
                HorizontalDivider()
            }
        }
    }

    detail?.let { c ->
        val a = c.analysis
        AlertDialog(
            onDismissRequest = { detail = null },
            confirmButton = { TextButton(onClick = { detail = null }) { Text("Close") } },
            title = { Text(c.entry.name) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text(c.entry.path, style = MaterialTheme.typography.bodySmall)
                    Spacer(Modifier.height(6.dp))
                    if (a == null) {
                        Text("Could not analyse: ${c.error ?: "unknown error"}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    } else {
                        Text("Format: ${a.format}", style = MaterialTheme.typography.bodySmall)
                        Text("Size: ${formatBytes(a.size.toLong())}", style = MaterialTheme.typography.bodySmall)
                        Text("SHA-256: ${a.sha256}", style = MaterialTheme.typography.bodySmall)
                        Spacer(Modifier.height(8.dp))
                        Text("Identifier hits", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                        if (a.hits.isEmpty()) {
                            Text("None of the identifiers appear in this file.", style = MaterialTheme.typography.bodySmall)
                        } else {
                            a.hits.take(20).forEach { h ->
                                Text("${h.identifier} @ byte ${h.offset}: ${h.context}", style = MaterialTheme.typography.bodySmall)
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        Text("Editable numeric fields", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                        if (a.fields.isEmpty()) {
                            Text(
                                "No plain-text bankCash/bankGold/lifetimeCash/lifetimeGold value found. " +
                                    "If this file is obscured or encrypted, its values cannot be edited here.",
                                style = MaterialTheme.typography.bodySmall
                            )
                        } else {
                            a.fields.forEach { f ->
                                Row(
                                    Modifier.fillMaxWidth().padding(vertical = 2.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Column(Modifier.weight(1f)) {
                                        Text("${f.key} = ${f.value}", style = MaterialTheme.typography.bodySmall)
                                        Text(f.pattern + " · " + f.preview, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                    TextButton(onClick = { editTarget = c to f }) { Text("Edit") }
                                }
                            }
                        }
                    }
                }
            }
        )
    }

    editTarget?.let { (c, f) ->
        var text by remember(f) { mutableStateOf(f.value.toString()) }
        AlertDialog(
            onDismissRequest = { editTarget = null },
            confirmButton = {
                TextButton(onClick = {
                    val newValue = text.trim().toLongOrNull()
                    if (newValue == null || newValue < 0) {
                        vm.message.value = "Enter a whole number, 0 or more"
                    } else {
                        editTarget = null
                        applyEdit(vm, context, scope, c, f, newValue) { detail = null; scanKey++ }
                    }
                }) { Text("Apply") }
            },
            dismissButton = { TextButton(onClick = { editTarget = null }) { Text("Cancel") } },
            title = { Text("Edit ${f.key}") },
            text = {
                Column {
                    Text("Current value: ${f.value}", style = MaterialTheme.typography.bodySmall)
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = text,
                        onValueChange = { text = it.filter { ch -> ch.isDigit() } },
                        label = { Text("New value") },
                        singleLine = true
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "A backup is written first. The file is re-read, the value is replaced, " +
                            "then the SHA-256 of the new file is checked.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "Close the game before editing. If the game keeps its save in memory it can overwrite this change.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        )
    }
}

private fun applyEdit(
    vm: AppViewModel,
    context: android.content.Context,
    scope: kotlinx.coroutines.CoroutineScope,
    candidate: SaveCandidate,
    field: EditableField,
    newValue: Long,
    onDone: () -> Unit
) {
    scope.launch {
        vm.busy.value = "Editing ${field.key}…"
        try {
            val path = candidate.entry.path
            if (path.startsWith("content://")) {
                vm.message.value = "This is a read-only copy opened through the system file picker. Edits are only written to files the shell service can reach."
                return@launch
            }
            val analysis = candidate.analysis ?: run {
                vm.message.value = "This file was not analysed"
                return@launch
            }
            val text = analysis.text ?: run {
                vm.message.value = "This file is binary; only text files can be edited here"
                return@launch
            }

            val roots = vm.accessibleRoots()
            if (roots.isNotEmpty()) {
                vm.backupManager.createBackup(roots, "Auto backup before editing ${field.key}")
            }

            val current = RemoteFs.readBytes(path)
            if (RemoteFs.sha256Hex(current) != analysis.sha256) {
                vm.message.value = "The file changed since it was scanned. Scan again before editing."
                return@launch
            }

            val newText = SaveAnalyzer.applyEdit(text, field, newValue)
            val newBytes = newText.toByteArray(Charsets.UTF_8)
            RemoteFs.writeBytes(path, newBytes)
            val after = RemoteFs.sha256(path)
            val expected = RemoteFs.sha256Hex(newBytes)
            vm.message.value = if (after == expected) {
                "${field.key} set to $newValue. Written and SHA-256 verified."
            } else {
                "Write finished but the SHA-256 does not match. Restore the backup if the game misbehaves."
            }
            onDone()
        } catch (t: Throwable) {
            vm.message.value = "Edit failed: ${t.message ?: t.toString()}"
        } finally {
            vm.busy.value = null
        }
    }
}
