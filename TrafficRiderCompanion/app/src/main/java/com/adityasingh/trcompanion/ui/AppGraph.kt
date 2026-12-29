package com.adityasingh.trcompanion.ui

import kotlinx.coroutines.flow.MutableStateFlow

/** State shared between the app screens and the floating companion service. */
data class CompanionSnapshot(
    val gameInstalled: Boolean = false,
    val gameVersion: String = "",
    val cash: String? = null,
    val gold: String? = null,
    val lastBackupAt: Long? = null,
    val lastBackupLabel: String = "",
    val backupCount: Int = 0
)

object AppGraph {
    val snapshot = MutableStateFlow(CompanionSnapshot())

    fun update(transform: (CompanionSnapshot) -> CompanionSnapshot) {
        snapshot.value = transform(snapshot.value)
    }
}
