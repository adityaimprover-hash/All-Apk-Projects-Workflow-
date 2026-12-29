package com.adityasingh.trcompanion.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.adityasingh.trcompanion.ui.screens.BackupScreen
import com.adityasingh.trcompanion.ui.screens.CashGoldScreen
import com.adityasingh.trcompanion.ui.screens.ExplorerScreen
import com.adityasingh.trcompanion.ui.screens.InspectorScreen
import com.adityasingh.trcompanion.ui.screens.SaveScreen
import com.adityasingh.trcompanion.ui.screens.StatusScreen

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { TrTheme { AppRoot() } }
    }
}

@Composable
fun AppRoot() {
    val vm: AppViewModel = viewModel()
    var tab by rememberSaveable { mutableStateOf(0) }
    val message by vm.message.collectAsState()
    val busy by vm.busy.collectAsState()

    Scaffold(
        bottomBar = {
            NavigationBar {
                val items = listOf(
                    Triple("Status", Icons.Default.Home, 0),
                    Triple("Files", Icons.Default.List, 1),
                    Triple("Save", Icons.Default.Edit, 2),
                    Triple("Cash", Icons.Default.Star, 3),
                    Triple("Backup", Icons.Default.Lock, 4),
                    Triple("Inspect", Icons.Default.Info, 5)
                )
                items.forEach { (label, icon, index) ->
                    NavigationBarItem(
                        selected = tab == index,
                        onClick = { tab = index },
                        icon = { Icon(icon, contentDescription = label) },
                        label = { Text(label) }
                    )
                }
            }
        }
    ) { padding ->
        Box(Modifier.padding(padding).fillMaxSize()) {
            when (tab) {
                0 -> StatusScreen(vm)
                1 -> ExplorerScreen(vm)
                2 -> SaveScreen(vm)
                3 -> CashGoldScreen(vm)
                4 -> BackupScreen(vm)
                else -> InspectorScreen(vm)
            }
            busy?.let { label ->
                Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant)) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    Text(label, Modifier.padding(8.dp), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }

    message?.let { text ->
        AlertDialog(
            onDismissRequest = { vm.message.value = null },
            confirmButton = {
                TextButton(onClick = { vm.message.value = null }) { Text("OK") }
            },
            title = { Text("Result") },
            text = {
                Text(
                    text,
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    style = MaterialTheme.typography.bodySmall
                )
            }
        )
    }
}
