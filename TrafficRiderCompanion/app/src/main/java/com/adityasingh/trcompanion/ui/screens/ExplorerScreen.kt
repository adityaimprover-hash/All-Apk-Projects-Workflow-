package com.adityasingh.trcompanion.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.adityasingh.trcompanion.data.GamePaths
import com.adityasingh.trcompanion.shell.RemoteEntry
import com.adityasingh.trcompanion.shell.RemoteFs
import com.adityasingh.trcompanion.shell.RemoteListing
import com.adityasingh.trcompanion.ui.AppViewModel
import com.adityasingh.trcompanion.ui.formatBytes
import com.adityasingh.trcompanion.ui.formatTime

sealed interface ExplorerState {
    data object Idle : ExplorerState
    data object Loading : ExplorerState
    data class Loaded(val listing: RemoteListing) : ExplorerState
    data class Failed(val message: String) : ExplorerState
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExplorerScreen(vm: AppViewModel) {
    val shell by vm.shell.collectAsState()
    var path by remember { mutableStateOf(GamePaths.PRIVATE_DATA) }
    var state by remember { mutableStateOf<ExplorerState>(ExplorerState.Idle) }
    var selected by remember { mutableStateOf<RemoteEntry?>(null) }
    var reloadKey by remember { mutableStateOf(0) }

    LaunchedEffect(path, shell.connected, reloadKey) {
        if (!shell.connected) {
            state = ExplorerState.Failed(
                "Shizuku shell service is not connected. Connect it on the Status tab, then come back."
            )
            return@LaunchedEffect
        }
        state = ExplorerState.Loading
        state = try {
            ExplorerState.Loaded(RemoteFs.list(path))
        } catch (t: Throwable) {
            ExplorerState.Failed(t.message ?: t.toString())
        }
    }

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            GamePaths.ROOTS.forEach { root ->
                FilterChip(
                    selected = path == root.path,
                    onClick = { path = root.path },
                    label = { Text(root.label) }
                )
            }
        }

        Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp)) {
            Text(path, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(4.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = {
                    val parent = path.substringBeforeLast('/', "")
                    if (parent.isNotEmpty()) path = parent
                }) { Text("Up") }
                TextButton(onClick = { reloadKey++ }) { Text("Refresh") }
            }
        }

        when (val s = state) {
            is ExplorerState.Idle, is ExplorerState.Loading -> {
                Row(Modifier.fillMaxWidth().padding(24.dp), horizontalArrangement = Arrangement.Center) {
                    CircularProgressIndicator()
                }
            }
            is ExplorerState.Failed -> {
                Column(Modifier.padding(16.dp)) {
                    Text("Access blocked", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.error)
                    Spacer(Modifier.height(6.dp))
                    Text(s.message, style = MaterialTheme.typography.bodySmall)
                    Spacer(Modifier.height(10.dp))
                    Text(
                        "This is Android's own restriction, not a missing feature. The app reports it instead of " +
                            "showing files that were never read.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            is ExplorerState.Loaded -> {
                val entries = s.listing.entries
                if (entries.isEmpty()) {
                    Text(
                        "Folder is empty.",
                        Modifier.padding(16.dp),
                        style = MaterialTheme.typography.bodySmall
                    )
                } else {
                    LazyColumn(Modifier.fillMaxSize()) {
                        items(entries, key = { it.path }) { entry ->
                            Column(
                                Modifier.fillMaxWidth().clickable {
                                    if (entry.isDirectory) path = entry.path else selected = entry
                                }.padding(horizontal = 14.dp, vertical = 8.dp)
                            ) {
                                Text(
                                    if (entry.isDirectory) "${entry.name}/" else entry.name,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = if (entry.isDirectory) FontWeight.SemiBold else FontWeight.Normal
                                )
                                Text(
                                    buildString {
                                        append(if (entry.isDirectory) "dir" else formatBytes(entry.size))
                                        append(" · ").append(formatTime(entry.lastModified))
                                        append(" · ").append(entry.mode)
                                        append(" · ").append(if (entry.canRead) "read" else "no-read")
                                        append("/").append(if (entry.canWrite) "write" else "no-write")
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            HorizontalDivider()
                        }
                    }
                }
            }
        }
    }

    selected?.let { entry ->
        AlertDialog(
            onDismissRequest = { selected = null },
            confirmButton = { TextButton(onClick = { selected = null }) { Text("Close") } },
            title = { Text(entry.name) },
            text = {
                Column {
                    Text(entry.path, style = MaterialTheme.typography.bodySmall)
                    Spacer(Modifier.height(8.dp))
                    Text("Type: ${if (entry.isDirectory) "directory" else "file"}", style = MaterialTheme.typography.bodySmall)
                    Text("Size: ${formatBytes(entry.size)}", style = MaterialTheme.typography.bodySmall)
                    Text("Modified: ${formatTime(entry.lastModified)}", style = MaterialTheme.typography.bodySmall)
                    Text("Mode: ${entry.mode}", style = MaterialTheme.typography.bodySmall)
                    Text("Readable: ${entry.canRead} · Writable: ${entry.canWrite}", style = MaterialTheme.typography.bodySmall)
                }
            }
        )
    }
}
