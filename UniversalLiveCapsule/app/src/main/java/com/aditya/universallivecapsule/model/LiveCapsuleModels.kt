package com.aditya.universallivecapsule.model

import android.app.PendingIntent
import android.graphics.Bitmap
import android.net.Uri

enum class LiveActivityType(val displayLabel: String, val basePriority: Int) {
    CALL_OR_MEETING("Active Call", 100),
    DOWNLOAD("Downloading", 95),
    UPLOAD("Uploading", 90),
    INSTALL("Installing", 88),
    NAVIGATION("Navigation", 85),
    TIMER_OR_CHRONO("Timer", 82),
    MEDIA("Now Playing", 80),
    MESSAGE("Message", 70),
    BACKGROUND_TASK("Live Activity", 60),
    SYSTEM("System", 50),
    NOTIFICATION("Alert", 40)
}

enum class DownloadStatus(val label: String, val isTerminal: Boolean = false) {
    QUEUED("Queued"),
    RUNNING("Downloading"),
    UPLOADING("Uploading"),
    PAUSED("Paused"),
    INSTALLING("Installing"),
    COMPLETED("Completed", isTerminal = true),
    UPLOAD_COMPLETED("Uploaded", isTerminal = true),
    FAILED("Failed", isTerminal = true),
    CANCELLED("Cancelled", isTerminal = true)
}

enum class DownloadSource {
    DOWNLOAD_MANAGER,
    NOTIFICATION_PROGRESS,
    NOTIFICATION_TEXT_PARSED
}

enum class ArtworkSource {
    BIG_PICTURE,
    MEDIA_ARTWORK,
    DOWNLOAD_THUMBNAIL,
    MESSAGING_AVATAR,
    LARGE_ICON,
    APP_ICON_FALLBACK,
    DOWNLOAD_TYPE_FALLBACK
}

enum class AppPriorityTier(val label: String, val scoreBonus: Int) {
    HIGH("High", 30),
    NORMAL("Normal", 0),
    LOW("Low", -20)
}

enum class CapsuleThemeMode(val label: String) {
    ADAPTIVE("Adaptive"),
    DARK("Dark"),
    LIGHT("Light")
}

data class AppVisualIdentity(
    val packageName: String,
    val appName: String,
    val appIcon: Bitmap?,
    val primaryArtwork: Bitmap?,
    val artworkSource: ArtworkSource,
    val artworkFingerprint: Long = 0L,
    val dominantColorArgb: Int,
    val vibrantColorArgb: Int,
    val darkBackdropColorArgb: Int,
    val accentColorArgb: Int,
    val onBackdropColorArgb: Int
)

data class DownloadTelemetry(
    val downloadNumber: Int,
    val fileName: String,
    val downloadedBytes: Long? = null,
    val totalBytes: Long? = null,
    val progressPercent: Int? = null,
    val isIndeterminate: Boolean = false,
    val speedBytesPerSec: Long? = null,
    val etaSeconds: Long? = null,
    val status: DownloadStatus = DownloadStatus.RUNNING,
    val source: DownloadSource = DownloadSource.NOTIFICATION_PROGRESS,
    val downloadManagerId: Long? = null,
    val localUri: Uri? = null,
    val mimeType: String? = null
) {
    val formattedSlotNumber: String
        get() = "#%02d".format(downloadNumber)

    val remainingBytes: Long?
        get() {
            val done = downloadedBytes
            val total = totalBytes
            return if (done != null && total != null && total >= done) {
                (total - done).coerceAtLeast(0L)
            } else {
                null
            }
        }
}

data class MediaPlaybackInfo(
    val trackTitle: String?,
    val artist: String?,
    val album: String?,
    val isPlaying: Boolean,
    val positionMs: Long? = null,
    val durationMs: Long? = null
)

data class CapsuleAction(
    val id: String,
    val title: String,
    val pendingIntent: PendingIntent?,
    val isDestructive: Boolean = false
)

data class LiveCapsuleActivity(
    val stableKey: String,
    val sourceNotificationKey: String?,
    val groupKey: String?,
    val packageName: String,
    val type: LiveActivityType,
    val title: String,
    val subtitle: String,
    val expandedText: String,
    val timestampMs: Long,
    val isOngoing: Boolean,
    val isClearable: Boolean,
    val priorityScore: Int,
    val visualIdentity: AppVisualIdentity,
    val progressPercent: Int? = null,
    val isIndeterminate: Boolean = false,
    val downloadTelemetry: DownloadTelemetry? = null,
    val mediaPlaybackInfo: MediaPlaybackInfo? = null,
    val actions: List<CapsuleAction> = emptyList(),
    val contentIntent: PendingIntent? = null,
    val isSensitiveContent: Boolean = false,
    val whenTimestampMs: Long? = null,
    val usesChronometer: Boolean = false
)

data class NotificationHistoryEntry(
    val id: String,
    val packageName: String,
    val appName: String,
    val title: String,
    val body: String,
    val type: LiveActivityType,
    val timestampMs: Long
)

data class AppFilterRule(
    val packageName: String,
    val enabled: Boolean = true,
    val priority: AppPriorityTier = AppPriorityTier.NORMAL
)

data class CapsuleSettings(
    val overlayEnabled: Boolean = true,
    val nativeRealmeLiveAlertsEnabled: Boolean = true,
    val themeMode: CapsuleThemeMode = CapsuleThemeMode.ADAPTIVE,
    val blurRadiusDp: Float = 22f,
    val surfaceOpacity: Float = 0.86f,
    val topMarginDp: Int = 8,
    val horizontalOffsetDp: Int = 0,
    val hideSensitiveWhenLocked: Boolean = true,
    val autoCollapseDelaySec: Int = 8,
    val showCompletedDownloadsSec: Int = 12,
    val maxHistoryEntries: Int = 120,
    val appRules: Map<String, AppFilterRule> = emptyMap()
)

data class RealmeIntegrationDiagnostics(
    val manufacturer: String,
    val brand: String,
    val model: String,
    val androidSdkInt: Int,
    val androidRelease: String,
    val detectedOemUi: String,
    val supportsAndroid16PromotedUpdates: Boolean,
    val canPostPromotedNotifications: Boolean,
    val lastNotificationHasPromotableCharacteristics: Boolean,
    val lastNotificationActuallyPromoted: Boolean,
    val activeDeliveryMode: String,
    val explanation: String
)

data class LiveCapsuleUiState(
    val activeActivities: List<LiveCapsuleActivity> = emptyList(),
    val activeDownloads: List<LiveCapsuleActivity> = emptyList(),
    val history: List<NotificationHistoryEntry> = emptyList(),
    val selectedActivityKey: String? = null,
    val isListenerConnected: Boolean = false,
    val settings: CapsuleSettings = CapsuleSettings(),
    val diagnostics: RealmeIntegrationDiagnostics? = null
)
