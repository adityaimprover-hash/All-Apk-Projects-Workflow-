package com.aditya.universallivecapsule.engine

import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.database.ContentObserver
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import com.aditya.universallivecapsule.artwork.AppArtworkExtractor
import com.aditya.universallivecapsule.data.SettingsRepository
import com.aditya.universallivecapsule.model.DownloadSource
import com.aditya.universallivecapsule.model.DownloadStatus
import com.aditya.universallivecapsule.model.DownloadTelemetry
import com.aditya.universallivecapsule.model.LiveActivityType
import com.aditya.universallivecapsule.model.LiveCapsuleActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

/**
 * Monitors Android's DownloadManager using a ContentObserver plus event-driven polling
 * that runs ONLY while active downloads exist (zero background loop when idle).
 *
 * Uses DownloadSourceIdentityResolver so downloads NEVER falsely display Universal Live
 * Capsule's own icon/package when the originating third-party app is unknown.
 */
class DownloadManagerTracker(
    private val context: Context,
    private val artworkExtractor: AppArtworkExtractor,
    private val settingsRepository: SettingsRepository,
    private val repository: LiveActivityRepository
) {
    private val downloadManager =
        context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val speedTracker = SpeedTracker()
    private val knownDownloadIds = ConcurrentHashMap.newKeySet<Long>()
    private val diagnosticDownloadIds = ConcurrentHashMap.newKeySet<Long>()
    private val terminalExpiryJobs = ConcurrentHashMap<String, Job>()

    @Volatile
    private var pollingJob: Job? = null

    private val contentObserver = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean) {
            scope.launch { refreshDownloads() }
        }
    }

    fun start() {
        runCatching {
            context.contentResolver.registerContentObserver(
                Uri.parse("content://downloads/my_downloads"),
                true,
                contentObserver
            )
        }
        scope.launch { refreshDownloads() }
    }

    fun stop() {
        runCatching {
            context.contentResolver.unregisterContentObserver(contentObserver)
        }
        pollingJob?.cancel()
        pollingJob = null
        terminalExpiryJobs.values.forEach { it.cancel() }
        terminalExpiryJobs.clear()
        speedTracker.clearAll()
    }

    fun cancelDownload(downloadId: Long): Boolean {
        return runCatching {
            val removed = downloadManager.remove(downloadId) > 0
            if (removed) {
                diagnosticDownloadIds.remove(downloadId)
                val key = stableKeyFor(downloadId)
                terminalExpiryJobs.remove(key)?.cancel()
                repository.removeByStableKey(key)
                speedTracker.clear(key)
                artworkExtractor.clearIdentityCache(key)
            }
            removed
        }.getOrDefault(false)
    }

    fun openDownload(downloadId: Long): Boolean {
        return runCatching {
            val uri = downloadManager.getUriForDownloadedFile(downloadId) ?: return false
            val mime = downloadManager.getMimeTypeForDownloadedFile(downloadId) ?: "*/*"
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, mime)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    /**
     * Triggers a genuine Android DownloadManager request (real network transfer)
     * so users can verify DownloadManager tracking, speed, ETA, and capsule UI end-to-end.
     */
    fun enqueueDiagnosticSampleDownload(url: String, fileName: String): Long? {
        return runCatching {
            val request = DownloadManager.Request(Uri.parse(url))
                .setTitle(fileName)
                .setDescription("Universal Live Capsule diagnostic download")
                .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                .setAllowedOverMetered(true)
                .setAllowedOverRoaming(true)
            val id = downloadManager.enqueue(request)
            diagnosticDownloadIds.add(id)
            scope.launch { refreshDownloads() }
            id
        }.getOrNull()
    }

    private fun refreshDownloads() {
        val query = DownloadManager.Query().setFilterByStatus(
            DownloadManager.STATUS_PENDING or
                DownloadManager.STATUS_RUNNING or
                DownloadManager.STATUS_PAUSED or
                DownloadManager.STATUS_SUCCESSFUL or
                DownloadManager.STATUS_FAILED
        )

        var hasActiveTransfer = false
        val seenThisPass = HashSet<Long>()
        val nowElapsed = SystemClock.elapsedRealtime()
        val nowWall = System.currentTimeMillis()
        val terminalWindowMs =
            (settingsRepository.settings.value.showCompletedDownloadsSec.coerceIn(4, 60)) * 1000L

        runCatching {
            downloadManager.query(query)?.use { cursor ->
                val idIdx = cursor.getColumnIndex(DownloadManager.COLUMN_ID)
                val titleIdx = cursor.getColumnIndex(DownloadManager.COLUMN_TITLE)
                val statusIdx = cursor.getColumnIndex(DownloadManager.COLUMN_STATUS)
                val downloadedIdx = cursor.getColumnIndex(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR)
                val totalIdx = cursor.getColumnIndex(DownloadManager.COLUMN_TOTAL_SIZE_BYTES)
                val localUriIdx = cursor.getColumnIndex(DownloadManager.COLUMN_LOCAL_URI)
                val mimeIdx = cursor.getColumnIndex(DownloadManager.COLUMN_MEDIA_TYPE)
                val lastModIdx = cursor.getColumnIndex(DownloadManager.COLUMN_LAST_MODIFIED_TIMESTAMP)
                // Optional column exposed on some builds; returns -1 on standard AOSP cursors
                val notifPkgIdx = cursor.getColumnIndex("notificationpackage")

                while (cursor.moveToNext()) {
                    if (idIdx < 0 || statusIdx < 0) continue
                    val id = cursor.getLong(idIdx)
                    val dmStatus = cursor.getInt(statusIdx)
                    val lastModified = if (lastModIdx >= 0) cursor.getLong(lastModIdx) else nowWall

                    val isTerminal = dmStatus == DownloadManager.STATUS_SUCCESSFUL ||
                        dmStatus == DownloadManager.STATUS_FAILED
                    val ageMs = (nowWall - lastModified).coerceAtLeast(0L)
                    if (isTerminal && ageMs > terminalWindowMs) {
                        continue
                    }

                    seenThisPass.add(id)
                    knownDownloadIds.add(id)

                    if (dmStatus == DownloadManager.STATUS_RUNNING || dmStatus == DownloadManager.STATUS_PENDING) {
                        hasActiveTransfer = true
                    }

                    val title = if (titleIdx >= 0) cursor.getString(titleIdx).orEmpty() else ""
                    val fileName = title.ifBlank { "Download_$id" }
                    val downloaded = if (downloadedIdx >= 0) cursor.getLong(downloadedIdx).coerceAtLeast(0L) else 0L
                    val totalRaw = if (totalIdx >= 0) cursor.getLong(totalIdx) else -1L
                    val total = totalRaw.takeIf { it > 0L }
                    val localUri = if (localUriIdx >= 0) {
                        cursor.getString(localUriIdx)?.let { Uri.parse(it) }
                    } else null
                    val mime = if (mimeIdx >= 0) cursor.getString(mimeIdx) else null
                    val exposedPkg = if (notifPkgIdx >= 0) cursor.getString(notifPkgIdx) else null

                    val key = stableKeyFor(id)
                    val slot = repository.allocateDownloadSlot(key)

                    val mappedStatus = when (dmStatus) {
                        DownloadManager.STATUS_PENDING -> DownloadStatus.QUEUED
                        DownloadManager.STATUS_RUNNING -> DownloadStatus.RUNNING
                        DownloadManager.STATUS_PAUSED -> DownloadStatus.PAUSED
                        DownloadManager.STATUS_SUCCESSFUL -> DownloadStatus.COMPLETED
                        DownloadManager.STATUS_FAILED -> DownloadStatus.FAILED
                        else -> DownloadStatus.RUNNING
                    }

                    val percent = when {
                        mappedStatus == DownloadStatus.COMPLETED -> 100
                        total != null && total > 0L -> ((downloaded * 100L) / total).toInt().coerceIn(0, 100)
                        else -> null
                    }

                    val speedEstimate = if (mappedStatus == DownloadStatus.RUNNING) {
                        speedTracker.recordAndEstimate(key, downloaded, total, nowElapsed)
                    } else {
                        speedTracker.clear(key)
                        SpeedTracker.SpeedEstimate(null, null)
                    }

                    // Resolve authentic source app identity without defaulting blindly to context.packageName
                    val correlatedPkg = repository.findCorrelatedSourcePackageForFile(
                        fileName = fileName,
                        hostPackageName = context.packageName
                    )
                    val origin = DownloadSourceIdentityResolver.resolve(
                        downloadId = id,
                        exposedNotificationPackage = exposedPkg,
                        correlatedNotificationPackage = correlatedPkg,
                        isDiagnosticSelfDownload = diagnosticDownloadIds.contains(id),
                        hostPackageName = context.packageName,
                        isPackageInstalled = artworkExtractor::isPackageInstalled
                    )

                    val thumbUri = if (mappedStatus == DownloadStatus.COMPLETED) localUri else null
                    val (resolvedPackageName, visual) = when (origin) {
                        is ResolvedDownloadOrigin.KnownApp -> {
                            val identity = artworkExtractor.buildVisualIdentity(
                                packageName = origin.packageName,
                                stableKey = key,
                                localDownloadUri = thumbUri,
                                overrideDisplayName = origin.overrideLabel
                            )
                            origin.packageName to identity
                        }
                        is ResolvedDownloadOrigin.UnknownDownloadManagerSource -> {
                            val identity = artworkExtractor.buildDownloadFallbackVisualIdentity(
                                stableKey = key,
                                fileName = fileName,
                                mimeType = mime,
                                localDownloadUri = thumbUri,
                                displayLabel = origin.fallbackLabel
                            )
                            AppArtworkExtractor.UNKNOWN_DOWNLOAD_SOURCE_KEY to identity
                        }
                    }

                    val telemetry = DownloadTelemetry(
                        downloadNumber = slot,
                        fileName = fileName,
                        downloadedBytes = downloaded,
                        totalBytes = total,
                        progressPercent = percent,
                        isIndeterminate = total == null && mappedStatus == DownloadStatus.RUNNING,
                        speedBytesPerSec = speedEstimate.speedBytesPerSec,
                        etaSeconds = speedEstimate.etaSeconds,
                        status = mappedStatus,
                        source = DownloadSource.DOWNLOAD_MANAGER,
                        downloadManagerId = id,
                        localUri = localUri,
                        mimeType = mime
                    )

                    val subtitleParts = buildList {
                        percent?.let { add("$it%") }
                        speedEstimate.speedBytesPerSec?.let { add(DownloadTelemetryParser.formatSpeed(it)) }
                        if (isEmpty()) add(mappedStatus.label)
                    }

                    val activity = LiveCapsuleActivity(
                        stableKey = key,
                        sourceNotificationKey = null,
                        groupKey = "download_manager",
                        packageName = resolvedPackageName,
                        type = LiveActivityType.DOWNLOAD,
                        title = fileName,
                        subtitle = subtitleParts.joinToString(" • "),
                        expandedText = buildExpandedSummary(telemetry),
                        timestampMs = lastModified,
                        isOngoing = !isTerminal,
                        isClearable = isTerminal,
                        priorityScore = LiveActivityType.DOWNLOAD.basePriority + if (isTerminal) 0 else 5,
                        visualIdentity = visual,
                        progressPercent = percent,
                        isIndeterminate = telemetry.isIndeterminate,
                        downloadTelemetry = telemetry
                    )
                    repository.upsertDownloadManagerActivity(activity)

                    if (isTerminal) {
                        scheduleTerminalCleanup(key, (terminalWindowMs - ageMs).coerceAtLeast(1000L))
                    } else {
                        terminalExpiryJobs.remove(key)?.cancel()
                    }
                }
            }
        }

        val disappeared = knownDownloadIds.filterNot { seenThisPass.contains(it) }
        disappeared.forEach { id ->
            knownDownloadIds.remove(id)
            diagnosticDownloadIds.remove(id)
            val key = stableKeyFor(id)
            terminalExpiryJobs.remove(key)?.cancel()
            speedTracker.clear(key)
            artworkExtractor.clearIdentityCache(key)
            repository.removeByStableKey(key)
        }

        if (hasActiveTransfer) {
            ensurePollingActive()
        } else {
            pollingJob?.cancel()
            pollingJob = null
        }
    }

    private fun scheduleTerminalCleanup(key: String, delayMs: Long) {
        if (terminalExpiryJobs.containsKey(key)) return
        terminalExpiryJobs[key] = scope.launch {
            delay(delayMs)
            terminalExpiryJobs.remove(key)
            speedTracker.clear(key)
            artworkExtractor.clearIdentityCache(key)
            repository.removeByStableKey(key)
        }
    }

    private fun ensurePollingActive() {
        if (pollingJob?.isActive == true) return
        pollingJob = scope.launch {
            while (isActive) {
                delay(1000L)
                refreshDownloads()
            }
        }
    }

    private fun buildExpandedSummary(t: DownloadTelemetry): String {
        val parts = mutableListOf<String>()
        if (t.downloadedBytes != null && t.totalBytes != null) {
            parts.add("${DownloadTelemetryParser.formatBytes(t.downloadedBytes)} / ${DownloadTelemetryParser.formatBytes(t.totalBytes)}")
        } else if (t.downloadedBytes != null && t.downloadedBytes > 0L) {
            parts.add(DownloadTelemetryParser.formatBytes(t.downloadedBytes))
        }
        t.remainingBytes?.takeIf { it > 0L }?.let {
            parts.add("${DownloadTelemetryParser.formatBytes(it)} left")
        }
        t.speedBytesPerSec?.let { parts.add(DownloadTelemetryParser.formatSpeed(it)) }
        t.etaSeconds?.let { parts.add("ETA ${DownloadTelemetryParser.formatDuration(it)}") }
        return parts.joinToString(" • ").ifBlank { t.status.label }
    }

    companion object {
        fun stableKeyFor(downloadId: Long): String = "dm:$downloadId"
    }
}
