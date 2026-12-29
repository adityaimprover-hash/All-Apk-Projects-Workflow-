package com.adityasingh.trcompanion.overlay

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.adityasingh.trcompanion.ui.AppGraph
import com.adityasingh.trcompanion.ui.formatTime

@Composable
fun CompanionPanel(
    onDrag: (Float, Float) -> Unit,
    onOpenApp: () -> Unit,
    onBackup: () -> Unit,
    onStop: () -> Unit
) {
    val snapshot by AppGraph.snapshot.collectAsState()
    var expanded by remember { mutableStateOf(false) }

    if (!expanded) {
        Box(
            modifier = Modifier
                .size(58.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.primary)
                .pointerInput(Unit) {
                    detectDragGestures { change, dragAmount ->
                        change.consume()
                        onDrag(dragAmount.x, dragAmount.y)
                    }
                }
                .clickable { expanded = true },
            contentAlignment = Alignment.Center
        ) {
            Text(
                "TR",
                color = MaterialTheme.colorScheme.onPrimary,
                fontWeight = FontWeight.Bold
            )
        }
    } else {
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 6.dp,
            shadowElevation = 8.dp,
            modifier = Modifier.width(300.dp)
        ) {
            Column(Modifier.padding(14.dp)) {
                Row(
                    Modifier.fillMaxWidth().pointerInput(Unit) {
                        detectDragGestures { change, dragAmount ->
                            change.consume()
                            onDrag(dragAmount.x, dragAmount.y)
                        }
                    },
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "Traffic Rider companion",
                        Modifier.weight(1f),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                    TextButton(onClick = { expanded = false }) { Text("Hide") }
                }

                Spacer(Modifier.height(4.dp))
                PanelRow("Game", if (snapshot.gameInstalled) "Installed ${snapshot.gameVersion}" else "Not installed")
                PanelRow("Cash", snapshot.cash ?: "not available")
                PanelRow("Gold", snapshot.gold ?: "not available")
                PanelRow(
                    "Last backup",
                    snapshot.lastBackupAt?.let { "${formatTime(it)} · ${snapshot.lastBackupLabel}" } ?: "none yet"
                )
                PanelRow("Backups", snapshot.backupCount.toString())

                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Button(onClick = onBackup) { Text("Backup") }
                    OutlinedButton(onClick = onOpenApp) { Text("Open") }
                }
                Spacer(Modifier.height(4.dp))
                TextButton(onClick = onStop) { Text("Stop companion", color = Color(0xFFFF6B6B)) }
            }
        }
    }
}

@Composable
private fun PanelRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
        Text(
            label,
            Modifier.weight(0.35f),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(value, Modifier.weight(0.65f), style = MaterialTheme.typography.bodySmall)
    }
}
