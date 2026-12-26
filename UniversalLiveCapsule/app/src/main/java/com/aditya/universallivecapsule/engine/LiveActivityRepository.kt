package com.aditya.universallivecapsule.engine

import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import com.aditya.universallivecapsule.data.SettingsRepository
import com.aditya.universallivecapsule.model.CapsuleSettings
import com.aditya.universallivecapsule.model.DownloadSource
import com.aditya.universallivecapsule.model.LiveActivityType
import com.aditya.universallivecapsule.model.LiveCapsuleActivity
import com.aditya.universallivecapsule.model.LiveCapsuleUiState
import com.aditya.universallivecapsule.model.NotificationHistoryEntry
import com.aditya.universallivecapsule.realme.RealmeLiveAlertsBridge
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

/**
 * Single source of truth for all active live activities, numbered simultaneous downloads/uploads,
 * notification history, bounded dismissal tracking, and native Realme/Android 16 bridge syncing.
 */
class LiveActivityRepository(
    private val context: Context,
    private val settingsRepository: SettingsRepository,
    private val realmeBridge: RealmeLiveAlertsBridge
) {
    private data class DismissalRecord(
        val dismissedAtMs: Long,
        val lastTitle: String
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val activitiesMap = ConcurrentHashMap<String, LiveCapsuleActivity>()
    private val dismissedKeys = ConcurrentHashMap<String, DismissalRecord>()
    private val slotAllocator = DownloadSlotAllocator()
    private val historyLock = Any()
    private val historyBuffer = ArrayDeque<NotificationHistoryEntry>()

    @Volatile
    private var dismissNotificationCallback: ((String) -> Unit)? = null

    private val _uiState = MutableStateFlow(
        LiveCapsuleUiState(
            settings = settingsRepository.settings.value,
            diagnostics = realmeBridge.collectDiagnostics(
                overlayEnabled = settingsRepository.settings.value.overlayEnabled,
                nativeBridgeEnabled = settingsRepository.settings.value.nativeRealmeLiveAlertsEnabled
            )
        )
    )
    val uiState: StateFlow<LiveCapsuleUiState> = _uiState.asStateFlow()

    init {
        scope.launch {
            settingsRepository.settings.collect { newSettings ->
                recomputeAndEmit(newSettings)
            }
        }
    }

    fun registerNotificationDismissCallback(callback: ((String) -> Unit)?) {
        dismissNotificationCallback = callback
    }

    fun setListenerConnected(connected: Boolean) {
        _uiState.value = _uiState.value.copy(isListenerConnected = connected)
        refreshDiagnostics()
    }

    fun allocateDownloadSlot(stableKey: String): Int = slotAllocator.getOrAssignSlot(stableKey)

    /**
     * Checks if another installed app (e.g. Chrome, Firefox, Telegram) currently has an active
     * notification referencing the exact same file name, so DownloadManager entries can inherit
     * the real originating app identity without guessing.
     */
    fun findCorrelatedSourcePackageForFile(fileName: String, hostPackageName: String): String? {
        if (fileName.isBlank()) return null
        return activitiesMap.values
            .firstOrNull { existing ->
                existing.sourceNotificationKey != null &&
                    existing.packageName.isNotBlank() &&
                    existing.packageName != hostPackageName &&
                    existing.packageName != SYSTEM_DOWNLOAD_PROVIDER &&
                    (existing.downloadTelemetry?.fileName.equals(fileName, ignoreCase = true) ||
                        existing.title.equals(fileName, ignoreCase = true))
            }?.packageName
    }

    /**
     * Removes any stale listener-backed activities that disappeared while NotificationListenerService
     * was temporarily disconnected.
     */
    fun retainOnlyActiveNotificationKeys(activeSbnKeys: Set<String>) {
        var changed = false
        val iterator = activitiesMap.entries.iterator()
        while (iterator.hasNext()) {
            val entry = iterator.next()
            val sbnKey = entry.value.sourceNotificationKey
            if (sbnKey != null && !activeSbnKeys.contains(sbnKey)) {
                iterator.remove()
                if (entry.value.downloadTelemetry != null) {
                    slotAllocator.releaseSlot(entry.key)
                }
                changed = true
            }
        }
        if (changed) {
            recomputeAndEmit()
        }
    }

    fun upsertNotificationActivity(activity: LiveCapsuleActivity, recordHistory: Boolean = true) {
        if (!settingsRepository.isAppEnabled(activity.packageName)) return

        // Avoid duplicating Android system DownloadProvider notifications if DownloadManager already tracks the same file
        if (activity.packageName == SYSTEM_DOWNLOAD_PROVIDER) {
            val dmAlreadyHasSameFile = activitiesMap.values.any { existing ->
                existing.stableKey.startsWith("dm:") &&
                    existing.downloadTelemetry?.fileName.equals(activity.downloadTelemetry?.fileName, ignoreCase = true)
            }
            if (dmAlreadyHasSameFile) return
        }

        if (shouldSuppressDismissed(activity.stableKey, activity.title, activity.timestampMs)) {
            return
        }

        val bonus = settingsRepository.getAppPriority(activity.packageName).scoreBonus
        val adjusted = activity.copy(priorityScore = activity.priorityScore + bonus)
        val previous = activitiesMap.put(adjusted.stableKey, adjusted)

        if (recordHistory && (previous == null || previous.title != adjusted.title || previous.subtitle != adjusted.subtitle)) {
            appendHistory(adjusted)
        }

        recomputeAndEmit()
    }

    fun upsertDownloadManagerActivity(activity: LiveCapsuleActivity) {
        if (activity.packageName.isNotBlank() && !settingsRepository.isAppEnabled(activity.packageName)) {
            return
        }
        if (shouldSuppressDismissed(activity.stableKey, activity.title, activity.timestampMs)) {
            return
        }

        // Bidirectional dedup: remove duplicate system DownloadProvider notification for the same file
        val dmFileName = activity.downloadTelemetry?.fileName
        if (!dmFileName.isNullOrBlank()) {
            activitiesMap.values
                .filter { existing ->
                    existing.packageName == SYSTEM_DOWNLOAD_PROVIDER &&
                        existing.downloadTelemetry?.fileName.equals(dmFileName, ignoreCase = true)
                }
                .forEach { dup ->
                    activitiesMap.remove(dup.stableKey)
                    slotAllocator.releaseSlot(dup.stableKey)
                }
        }

        val previous = activitiesMap.put(activity.stableKey, activity)
        if (previous == null) {
            appendHistory(activity)
        }
        recomputeAndEmit()
    }

    fun removeByStableKey(stableKey: String) {
        val removed = activitiesMap.remove(stableKey)
        if (removed?.downloadTelemetry != null) {
            slotAllocator.releaseSlot(stableKey)
        }
        recomputeAndEmit()
    }

    fun removeByNotificationKey(sbnKey: String) {
        val matching = activitiesMap.values.filter { it.sourceNotificationKey == sbnKey }
        matching.forEach { item ->
            activitiesMap.remove(item.stableKey)
            if (item.downloadTelemetry != null) {
                slotAllocator.releaseSlot(item.stableKey)
            }
        }
        recomputeAndEmit()
    }

    fun markUserDismissed(stableKey: String, alsoCancelSource: Boolean = false) {
        val removed = activitiesMap.remove(stableKey)
        dismissedKeys[stableKey] = DismissalRecord(
            dismissedAtMs = System.currentTimeMillis(),
            lastTitle = removed?.title.orEmpty()
        )
        pruneStaleDismissals()
        if (removed?.downloadTelemetry != null) {
            slotAllocator.releaseSlot(stableKey)
        }
        if (alsoCancelSource && removed?.sourceNotificationKey != null && removed.isClearable) {
            dismissNotificationCallback?.invoke(removed.sourceNotificationKey)
        }
        recomputeAndEmit()
    }

    fun selectActivity(stableKey: String?) {
        _uiState.value = _uiState.value.copy(selectedActivityKey = stableKey)
    }

    fun clearHistory() {
        synchronized(historyLock) {
            historyBuffer.clear()
        }
        recomputeAndEmit()
    }

    fun openSourceApp(activity: LiveCapsuleActivity): Boolean {
        activity.contentIntent?.let { pi ->
            val sent = runCatching {
                pi.send()
                true
            }.getOrDefault(false)
            if (sent) return true
        }
        if (activity.downloadTelemetry?.source == DownloadSource.DOWNLOAD_MANAGER ||
            activity.packageName.isBlank()
        ) {
            val openedDownloads = runCatching {
                val intent = Intent(DownloadManager.ACTION_VIEW_DOWNLOADS).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(intent)
                true
            }.getOrDefault(false)
            if (openedDownloads) return true
        }
        if (activity.packageName.isBlank()) return false
        return runCatching {
            val intent = context.packageManager.getLaunchIntentForPackage(activity.packageName)
                ?: return false
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    fun refreshDiagnostics() {
        val s = settingsRepository.settings.value
        val diag = realmeBridge.collectDiagnostics(
            overlayEnabled = s.overlayEnabled,
            nativeBridgeEnabled = s.nativeRealmeLiveAlertsEnabled
        )
        _uiState.value = _uiState.value.copy(diagnostics = diag)
    }

    private fun shouldSuppressDismissed(stableKey: String, title: String, timestampMs: Long): Boolean {
        val record = dismissedKeys[stableKey] ?: return false
        val isNewContent = record.lastTitle.isNotBlank() && !record.lastTitle.equals(title, ignoreCase = true)
        val isNewerTimestamp = timestampMs > record.dismissedAtMs
        if (isNewContent || isNewerTimestamp) {
            dismissedKeys.remove(stableKey)
            return false
        }
        return true
    }

    private fun pruneStaleDismissals() {
        if (dismissedKeys.size <= MAX_DISMISSED_CACHE) return
        val cutoff = System.currentTimeMillis() - DISMISSAL_TTL_MS
        dismissedKeys.entries.removeIf { it.value.dismissedAtMs < cutoff }
    }

    private fun appendHistory(activity: LiveCapsuleActivity) {
        val maxSize = settingsRepository.settings.value.maxHistoryEntries.coerceIn(20, 500)
        synchronized(historyLock) {
            historyBuffer.addFirst(
                NotificationHistoryEntry(
                    id = "${activity.stableKey}_${activity.timestampMs}_${System.nanoTime()}",
                    packageName = activity.packageName,
                    appName = activity.visualIdentity.appName,
                    title = activity.title,
                    body = activity.expandedText.ifBlank { activity.subtitle },
                    type = activity.type,
                    timestampMs = activity.timestampMs
                )
            )
            while (historyBuffer.size > maxSize) {
                historyBuffer.removeLast()
            }
        }
    }

    private fun recomputeAndEmit(
        settings: CapsuleSettings = settingsRepository.settings.value
    ) {
        val activeList = activitiesMap.values
            .filter { it.packageName.isBlank() || (settings.appRules[it.packageName]?.enabled ?: true) }
            .sortedWith(
                compareByDescending<LiveCapsuleActivity> { it.priorityScore }
                    .thenByDescending { it.isOngoing }
                    .thenByDescending { it.timestampMs }
            )

        val downloads = activeList
            .filter { it.downloadTelemetry != null }
            .sortedBy { it.downloadTelemetry?.downloadNumber ?: Int.MAX_VALUE }

        val historySnapshot = synchronized(historyLock) { historyBuffer.toList() }

        // Publish ONLY genuine live/ongoing activities or recently completed transfers to Android 16 /
        // Realme UI 7 Native Live Alerts bridge (do not duplicate one-shot regular notifications in shade).
        if (settings.nativeRealmeLiveAlertsEnabled) {
            val nativeCandidate = activeList.firstOrNull {
                it.type == LiveActivityType.DOWNLOAD ||
                    it.type == LiveActivityType.UPLOAD ||
                    it.type == LiveActivityType.INSTALL ||
                    it.type == LiveActivityType.NAVIGATION ||
                    it.type == LiveActivityType.CALL_OR_MEETING ||
                    it.type == LiveActivityType.TIMER_OR_CHRONO ||
                    it.type == LiveActivityType.MEDIA ||
                    it.isOngoing
            }
            realmeBridge.publishPrimaryActivity(nativeCandidate)
        } else {
            realmeBridge.cancelLiveAlert()
        }

        val currentSelected = _uiState.value.selectedActivityKey
        val validSelected = if (activeList.any { it.stableKey == currentSelected }) {
            currentSelected
        } else {
            activeList.firstOrNull()?.stableKey
        }

        val diag = realmeBridge.collectDiagnostics(
            overlayEnabled = settings.overlayEnabled,
            nativeBridgeEnabled = settings.nativeRealmeLiveAlertsEnabled
        )

        _uiState.value = _uiState.value.copy(
            activeActivities = activeList,
            activeDownloads = downloads,
            history = historySnapshot,
            selectedActivityKey = validSelected,
            settings = settings,
            diagnostics = diag
        )
    }

    companion object {
        private const val SYSTEM_DOWNLOAD_PROVIDER = "com.android.providers.downloads"
        private const val MAX_DISMISSED_CACHE = 100
        private const val DISMISSAL_TTL_MS = 30 * 60 * 1000L
    }
}
