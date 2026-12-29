package com.adityasingh.trcompanion.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.adityasingh.trcompanion.data.AppDatabase
import com.adityasingh.trcompanion.data.BackupManager
import com.adityasingh.trcompanion.data.BackupRecord
import com.adityasingh.trcompanion.data.GameInfo
import com.adityasingh.trcompanion.data.GameInspector
import com.adityasingh.trcompanion.data.GamePaths
import com.adityasingh.trcompanion.shell.RemoteFs
import com.adityasingh.trcompanion.shell.ShizukuShell
import com.adityasingh.trcompanion.shell.ShellState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class AppViewModel(app: Application) : AndroidViewModel(app) {

    val shell: StateFlow<ShellState> = ShizukuShell.state

    private val db = AppDatabase.get(app)
    val backupManager = BackupManager(app, db.backupDao())

    val backups: StateFlow<List<BackupRecord>> =
        db.backupDao().observeAll().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val gameInfo = MutableStateFlow<GameInfo?>(null)
    val busy = MutableStateFlow<String?>(null)
    val message = MutableStateFlow<String?>(null)

    init {
        refreshGameInfo()
        viewModelScope.launch {
            db.backupDao().latest()?.let { rec ->
                AppGraph.update { it.copy(lastBackupAt = rec.createdAt, lastBackupLabel = rec.label) }
            }
            backups.collect { list ->
                AppGraph.update {
                    it.copy(
                        backupCount = list.size,
                        lastBackupAt = list.firstOrNull()?.createdAt,
                        lastBackupLabel = list.firstOrNull()?.label ?: ""
                    )
                }
            }
        }
    }

    fun refreshGameInfo() {
        viewModelScope.launch {
            val info = withContext(Dispatchers.IO) { GameInspector.inspect(getApplication()) }
            gameInfo.value = info
            AppGraph.update {
                it.copy(gameInstalled = info.installed, gameVersion = info.versionName)
            }
        }
    }

    suspend fun accessibleRoots(): List<String> = RemoteFs.accessibleRoots(GamePaths.ALL_PATHS)

    /** Runs a suspending task with the busy indicator and reports the outcome in `message`. */
    fun runTask(label: String, block: suspend () -> String?) {
        viewModelScope.launch {
            busy.value = label
            try {
                val result = block()
                if (result != null) message.value = result
            } catch (t: Throwable) {
                message.value = "Error: ${t.message ?: t.toString()}"
            } finally {
                busy.value = null
            }
        }
    }
}
