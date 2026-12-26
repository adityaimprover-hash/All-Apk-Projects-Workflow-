package com.aditya.universallivecapsule.service

import android.app.Notification
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.aditya.universallivecapsule.UniversalLiveCapsuleApp
import com.aditya.universallivecapsule.engine.ActivityClassifier
import com.aditya.universallivecapsule.engine.ClassificationInput
import com.aditya.universallivecapsule.engine.DownloadTelemetryParser
import com.aditya.universallivecapsule.engine.SpeedTracker
import com.aditya.universallivecapsule.model.CapsuleAction
import com.aditya.universallivecapsule.model.DownloadSource
import com.aditya.universallivecapsule.model.DownloadStatus
import com.aditya.universallivecapsule.model.DownloadTelemetry
import com.aditya.universallivecapsule.model.LiveActivityType
import com.aditya.universallivecapsule.model.LiveCapsuleActivity
import com.aditya.universallivecapsule.model.MediaPlaybackInfo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

/**
 * Listens dynamically to notifications from ALL installed Android applications.
 * Uses thread-safe trailing-edge coalescing so high-frequency progress ticks stay
 * battery-efficient WITHOUT ever dropping final 100% / completion updates.
 */
class UniversalNotificationListenerService : NotificationListenerService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val speedTracker = SpeedTracker()
    private val lastProcessedMs = ConcurrentHashMap<String, Long>()
    private val pendingTrailingJobs = ConcurrentHashMap<String, Job>()

    private val app: UniversalLiveCapsuleApp
        get() = UniversalLiveCapsuleApp.instance

    override fun onListenerConnected() {
        super.onListenerConnected()
        app.liveActivityRepository.setListenerConnected(true)
        app.liveActivityRepository.registerNotificationDismissCallback { sbnKey ->
            runCatching { cancelNotification(sbnKey) }
        }
        serviceScope.launch {
            val active = runCatching { activeNotifications }.getOrNull().orEmpty()
            val activeKeys = active.filter { it.packageName != packageName }.map { it.key }.toSet()
            app.liveActivityRepository.retainOnlyActiveNotificationKeys(activeKeys)
            active.forEach { sbn ->
                if (sbn.packageName != packageName) {
                    processNotification(sbn, recordHistory = false)
                }
            }
        }
    }

    override fun onListenerDisconnected() {
        super.onListenerDisconnected()
        pendingTrailingJobs.values.forEach { it.cancel() }
        pendingTrailingJobs.clear()
        lastProcessedMs.clear()
        speedTracker.clearAll()
        app.liveActivityRepository.setListenerConnected(false)
        app.liveActivityRepository.registerNotificationDismissCallback(null)
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (sbn.packageName == packageName) return
        val now = SystemClock.elapsedRealtime()
        val prev = lastProcessedMs[sbn.key] ?: 0L
        val elapsed = now - prev

        val extras = sbn.notification?.extras
        val rawProgress = extras?.getInt(Notification.EXTRA_PROGRESS, -1) ?: -1
        val rawMax = extras?.getInt(Notification.EXTRA_PROGRESS_MAX, 0) ?: 0
        val isFinalProgress = rawMax > 0 && rawMax != Int.MAX_VALUE && rawProgress >= rawMax

        if (!sbn.isOngoing || isFinalProgress || elapsed >= THROTTLE_WINDOW_MS) {
            pendingTrailingJobs.remove(sbn.key)?.cancel()
            lastProcessedMs[sbn.key] = now
            serviceScope.launch {
                processNotification(sbn, recordHistory = true)
            }
        } else {
            val remainingDelay = (THROTTLE_WINDOW_MS - elapsed).coerceAtLeast(30L)
            pendingTrailingJobs.remove(sbn.key)?.cancel()
            pendingTrailingJobs[sbn.key] = serviceScope.launch {
                delay(remainingDelay)
                pendingTrailingJobs.remove(sbn.key)
                lastProcessedMs[sbn.key] = SystemClock.elapsedRealtime()
                processNotification(sbn, recordHistory = true)
            }
        }
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        if (sbn.packageName == packageName) return
        pendingTrailingJobs.remove(sbn.key)?.cancel()
        lastProcessedMs.remove(sbn.key)
        val stableKey = stableKeyFor(sbn)
        speedTracker.clear(stableKey)
        app.artworkExtractor.clearIdentityCache(stableKey)
        serviceScope.launch {
            app.liveActivityRepository.removeByNotificationKey(sbn.key)
        }
    }

    override fun onDestroy() {
        pendingTrailingJobs.values.forEach { it.cancel() }
        pendingTrailingJobs.clear()
        lastProcessedMs.clear()
        speedTracker.clearAll()
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun processNotification(sbn: StatusBarNotification, recordHistory: Boolean) {
        val notification = sbn.notification ?: return
        if ((notification.flags and Notification.FLAG_GROUP_SUMMARY) != 0) return

        val extras = notification.extras ?: Bundle.EMPTY
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
        val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim().orEmpty()
        val bigText = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()?.trim().orEmpty()
        val subText = extras.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString()?.trim().orEmpty()

        if (title.isBlank() && text.isBlank() && bigText.isBlank()) return

        val rawProgress = extras.getInt(Notification.EXTRA_PROGRESS, -1)
        val rawMax = extras.getInt(Notification.EXTRA_PROGRESS_MAX, 0)
        val indeterminate = extras.getBoolean(Notification.EXTRA_PROGRESS_INDETERMINATE, false)
        val hasProgress = rawMax > 0 || indeterminate
        val usesChronometer = extras.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER, false)
        val template = extras.getString(Notification.EXTRA_TEMPLATE)

        val mediaToken = getParcelableCompat(extras, Notification.EXTRA_MEDIA_SESSION, MediaSession.Token::class.java)
        var mediaMetadata: MediaMetadata? = null
        var mediaPlaybackInfo: MediaPlaybackInfo? = null
        if (mediaToken != null) {
            runCatching {
                val controller = MediaController(this, mediaToken)
                mediaMetadata = controller.metadata
                val pbState = controller.playbackState
                val isPlaying = pbState?.state == PlaybackState.STATE_PLAYING
                mediaPlaybackInfo = MediaPlaybackInfo(
                    trackTitle = mediaMetadata?.getString(MediaMetadata.METADATA_KEY_TITLE) ?: title,
                    artist = mediaMetadata?.getString(MediaMetadata.METADATA_KEY_ARTIST) ?: text,
                    album = mediaMetadata?.getString(MediaMetadata.METADATA_KEY_ALBUM),
                    isPlaying = isPlaying,
                    positionMs = pbState?.position?.takeIf { it >= 0L },
                    durationMs = mediaMetadata?.getLong(MediaMetadata.METADATA_KEY_DURATION)?.takeIf { it > 0L }
                )
            }
        }

        val actions = notification.actions.orEmpty().mapIndexedNotNull { idx, action ->
            val actionTitle = action.title?.toString()?.trim().orEmpty()
            if (actionTitle.isBlank()) return@mapIndexedNotNull null
            CapsuleAction(
                id = "${sbn.key}_act_$idx",
                title = actionTitle,
                pendingIntent = action.actionIntent,
                isDestructive = actionTitle.contains("cancel", ignoreCase = true) ||
                    actionTitle.contains("stop", ignoreCase = true)
            )
        }

        val activityType = ActivityClassifier.classify(
            ClassificationInput(
                category = notification.category,
                template = template,
                title = title,
                body = bigText.ifBlank { text },
                subText = subText,
                hasMediaSession = mediaToken != null,
                hasProgress = hasProgress,
                isOngoing = sbn.isOngoing,
                usesChronometer = usesChronometer,
                actionTitles = actions.map { it.title }
            )
        )

        val stableKey = stableKeyFor(sbn)
        val visual = app.artworkExtractor.buildVisualIdentity(
            packageName = sbn.packageName,
            stableKey = stableKey,
            notification = notification,
            mediaMetadata = mediaMetadata
        )

        val isTransferLike = activityType == LiveActivityType.DOWNLOAD ||
            activityType == LiveActivityType.UPLOAD ||
            activityType == LiveActivityType.INSTALL

        var downloadTelemetry: DownloadTelemetry? = null
        var computedPercent = DownloadTelemetryParser.computeProgressPercent(rawProgress, rawMax, indeterminate)

        if (isTransferLike) {
            val isUpload = activityType == LiveActivityType.UPLOAD
            val parsed = DownloadTelemetryParser.parse(
                title = title,
                body = bigText.ifBlank { text },
                subText = subText,
                rawProgress = rawProgress,
                rawMax = rawMax,
                indeterminate = indeterminate,
                isUpload = isUpload
            )
            computedPercent = parsed.parsedPercent ?: computedPercent
            val slot = app.liveActivityRepository.allocateDownloadSlot(stableKey)

            val calculated = speedTracker.recordAndEstimate(
                key = stableKey,
                downloadedBytes = parsed.downloadedBytes,
                totalBytes = parsed.totalBytes,
                nowMs = SystemClock.elapsedRealtime()
            )
            val finalSpeed = parsed.speedBytesPerSec ?: calculated.speedBytesPerSec
            val finalEta = parsed.etaSeconds ?: calculated.etaSeconds

            val status = parsed.status ?: when (activityType) {
                LiveActivityType.INSTALL -> DownloadStatus.INSTALLING
                LiveActivityType.UPLOAD -> if (computedPercent == 100) DownloadStatus.UPLOAD_COMPLETED else DownloadStatus.UPLOADING
                else -> if (computedPercent == 100) DownloadStatus.COMPLETED else DownloadStatus.RUNNING
            }

            if (status.isTerminal) {
                speedTracker.clear(stableKey)
            }

            downloadTelemetry = DownloadTelemetry(
                downloadNumber = slot,
                fileName = parsed.fileName ?: title.ifBlank { visual.appName },
                downloadedBytes = parsed.downloadedBytes,
                totalBytes = parsed.totalBytes,
                progressPercent = computedPercent,
                isIndeterminate = indeterminate && computedPercent == null,
                speedBytesPerSec = if (status.isTerminal) null else finalSpeed,
                etaSeconds = if (status.isTerminal) null else finalEta,
                status = status,
                source = if (hasProgress) DownloadSource.NOTIFICATION_PROGRESS else DownloadSource.NOTIFICATION_TEXT_PARSED
            )
        }

        val subtitle = when {
            downloadTelemetry != null -> buildList {
                downloadTelemetry.progressPercent?.let { add("$it%") }
                downloadTelemetry.speedBytesPerSec?.let { add(DownloadTelemetryParser.formatSpeed(it)) }
                if (isEmpty()) add(downloadTelemetry.status.label)
            }.joinToString(" • ")
            mediaPlaybackInfo != null -> listOfNotNull(
                mediaPlaybackInfo.artist?.takeIf { it.isNotBlank() },
                if (mediaPlaybackInfo.isPlaying) "Playing" else "Paused"
            ).joinToString(" • ")
            else -> text.ifBlank { subText.ifBlank { activityType.displayLabel } }
        }

        val isSensitive = notification.visibility == Notification.VISIBILITY_PRIVATE ||
            notification.visibility == Notification.VISIBILITY_SECRET ||
            activityType == LiveActivityType.MESSAGE

        val isTerminal = downloadTelemetry?.status?.isTerminal == true

        val activity = LiveCapsuleActivity(
            stableKey = stableKey,
            sourceNotificationKey = sbn.key,
            groupKey = sbn.groupKey,
            packageName = sbn.packageName,
            type = activityType,
            title = downloadTelemetry?.fileName ?: title.ifBlank { visual.appName },
            subtitle = subtitle,
            expandedText = bigText.ifBlank { text.ifBlank { subtitle } },
            timestampMs = sbn.postTime,
            isOngoing = sbn.isOngoing && !isTerminal,
            isClearable = sbn.isClearable || isTerminal,
            priorityScore = activityType.basePriority + if (sbn.isOngoing && !isTerminal) 10 else 0,
            visualIdentity = visual,
            progressPercent = computedPercent,
            isIndeterminate = indeterminate && computedPercent == null,
            downloadTelemetry = downloadTelemetry,
            mediaPlaybackInfo = mediaPlaybackInfo,
            actions = actions,
            contentIntent = notification.contentIntent,
            isSensitiveContent = isSensitive,
            whenTimestampMs = notification.`when`.takeIf { it > 0L },
            usesChronometer = usesChronometer
        )

        app.liveActivityRepository.upsertNotificationActivity(activity, recordHistory)
    }

    private fun stableKeyFor(sbn: StatusBarNotification): String {
        return "sbn:${sbn.packageName}:${sbn.tag.orEmpty()}:${sbn.id}"
    }

    @Suppress("DEPRECATION")
    private fun <T> getParcelableCompat(bundle: Bundle, key: String, clazz: Class<T>): T? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            bundle.getParcelable(key, clazz)
        } else {
            bundle.getParcelable(key) as? T
        }
    }

    companion object {
        private const val THROTTLE_WINDOW_MS = 250L
    }
}
