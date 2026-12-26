package com.aditya.universallivecapsule.realme

import android.Manifest
import android.app.DownloadManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.aditya.universallivecapsule.R
import com.aditya.universallivecapsule.engine.DownloadTelemetryParser
import com.aditya.universallivecapsule.model.DownloadSource
import com.aditya.universallivecapsule.model.LiveActivityType
import com.aditya.universallivecapsule.model.LiveCapsuleActivity
import com.aditya.universallivecapsule.model.RealmeIntegrationDiagnostics
import com.aditya.universallivecapsule.ui.MainActivity

/**
 * Official Android 16 (API 36+) Promoted Ongoing Live Updates publisher.
 *
 * Technical Reality on Realme UI:
 * - Realme UI 5/6 (Android 14/15): No public 3rd-party Live Alerts / Fluid Cloud SDK exists.
 * - Realme UI 7.0 / ColorOS 16 (Android 16 / API 36.1+): SystemUI natively bridges standard
 *   public Android 16 Promoted Ongoing Live Updates (POST_PROMOTED_NOTIFICATIONS +
 *   setRequestPromotedOngoing + NotificationCompat.ProgressStyle) into Live Alerts.
 */
class RealmeLiveAlertsBridge(private val context: Context) {

    private val notificationManager =
        context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    private val compatManager = NotificationManagerCompat.from(context)

    @Volatile
    private var lastHasPromotableCharacteristics: Boolean = false

    @Volatile
    private var lastActuallyPromoted: Boolean = false

    init {
        ensureNotificationChannel()
    }

    fun ensureNotificationChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Live Capsule Alerts",
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = "Promotes active downloads, uploads, and ongoing live activities into Android 16 / Realme UI Live Alerts"
            setShowBadge(false)
            setSound(null, null)
            enableVibration(false)
        }
        notificationManager.createNotificationChannel(channel)
    }

    fun canPostPromotedNotifications(): Boolean {
        if (Build.VERSION.SDK_INT < 36) return false
        return runCatching {
            compatManager.canPostPromotedNotifications()
        }.getOrDefault(false)
    }

    fun createPromotionSettingsIntent(): Intent {
        val action = if (Build.VERSION.SDK_INT >= 36) {
            Settings.ACTION_APP_NOTIFICATION_PROMOTION_SETTINGS
        } else {
            ACTION_PROMOTION_SETTINGS_FALLBACK
        }
        return Intent(action).apply {
            putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    fun publishPrimaryActivity(activity: LiveCapsuleActivity?) {
        if (activity == null) {
            cancelLiveAlert()
            return
        }
        if (!hasPostNotificationPermission()) return

        val openIntent = activity.contentIntent ?: buildFallbackOpenIntent(activity)
        val dismissIntent = PendingIntent.getBroadcast(
            context,
            activity.stableKey.hashCode(),
            Intent(context, LiveUpdateDismissReceiver::class.java).apply {
                action = LiveUpdateDismissReceiver.ACTION_DISMISSED
                putExtra(LiveUpdateDismissReceiver.EXTRA_STABLE_KEY, activity.stableKey)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val dl = activity.downloadTelemetry
        val isTerminalTransfer = dl?.status?.isTerminal == true
        val shouldBeOngoing = !isTerminalTransfer && (
            activity.isOngoing ||
                activity.type == LiveActivityType.DOWNLOAD ||
                activity.type == LiveActivityType.UPLOAD ||
                activity.type == LiveActivityType.INSTALL
            )

        val shortChipText = buildShortChipText(activity)
        val title = "${activity.visualIdentity.appName} • ${activity.title}".take(64)
        val contentText = activity.expandedText.ifBlank { activity.subtitle }

        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_capsule_status)
            .setContentTitle(title)
            .setContentText(contentText)
            .setSubText(dl?.status?.label ?: activity.type.displayLabel)
            .setOngoing(shouldBeOngoing)
            .setAutoCancel(isTerminalTransfer)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setColorized(false)
            .setContentIntent(openIntent)
            .setDeleteIntent(dismissIntent)
            .setCategory(mapCategory(activity.type))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)

        activity.visualIdentity.primaryArtwork?.takeIf { !it.isRecycled }?.let { art ->
            builder.setLargeIcon(art)
        } ?: activity.visualIdentity.appIcon?.takeIf { !it.isRecycled }?.let { icon ->
            builder.setLargeIcon(icon)
        }

        builder.setRequestPromotedOngoing(shouldBeOngoing)
        if (shouldBeOngoing && shortChipText.isNotBlank()) {
            builder.setShortCriticalText(shortChipText)
        }

        val pct = dl?.progressPercent ?: activity.progressPercent
        val indeterminate = dl?.isIndeterminate ?: activity.isIndeterminate
        val isTransfer = dl != null ||
            activity.type == LiveActivityType.DOWNLOAD ||
            activity.type == LiveActivityType.UPLOAD ||
            activity.type == LiveActivityType.INSTALL

        if (Build.VERSION.SDK_INT >= 36 && (pct != null || indeterminate || isTransfer)) {
            val progressValue = (pct ?: 0).coerceIn(0, 100)
            val accentColor = activity.visualIdentity.accentColorArgb
            val progressStyle = NotificationCompat.ProgressStyle()
                .setStyledByProgress(true)
                .setProgressIndeterminate(indeterminate)
                .setProgress(progressValue)
                .setProgressSegments(
                    listOf(
                        NotificationCompat.ProgressStyle.Segment(100)
                            .setColor(accentColor)
                    )
                )
            builder.setStyle(progressStyle)
        } else if (pct != null || indeterminate) {
            builder.setProgress(100, (pct ?: 0).coerceIn(0, 100), indeterminate)
            builder.setStyle(NotificationCompat.BigTextStyle().bigText(contentText))
        } else {
            builder.setStyle(NotificationCompat.BigTextStyle().bigText(contentText))
        }

        val notification = builder.build()

        if (Build.VERSION.SDK_INT >= 36) {
            lastHasPromotableCharacteristics = runCatching {
                notification.hasPromotableCharacteristics()
            }.getOrDefault(false)
        } else {
            lastHasPromotableCharacteristics = false
        }

        runCatching {
            compatManager.notify(LIVE_ALERT_NOTIFICATION_ID, notification)
        }

        if (Build.VERSION.SDK_INT >= 36) {
            lastActuallyPromoted = runCatching {
                val active = notificationManager.activeNotifications
                    .firstOrNull { it.id == LIVE_ALERT_NOTIFICATION_ID }
                val flags = active?.notification?.flags ?: 0
                (flags and Notification.FLAG_PROMOTED_ONGOING) != 0
            }.getOrDefault(false)
        } else {
            lastActuallyPromoted = false
        }
    }

    fun cancelLiveAlert() {
        runCatching {
            compatManager.cancel(LIVE_ALERT_NOTIFICATION_ID)
        }
        lastActuallyPromoted = false
    }

    fun collectDiagnostics(overlayEnabled: Boolean, nativeBridgeEnabled: Boolean): RealmeIntegrationDiagnostics {
        val sdk = Build.VERSION.SDK_INT
        val supportsA16 = sdk >= 36
        val canPromote = canPostPromotedNotifications()
        val oemUi = detectOemUiVersion()

        val mode = when {
            nativeBridgeEnabled && supportsA16 && canPromote && overlayEnabled ->
                "Dual Mode: Native Android 16 / Live Alerts + Floating Capsule Overlay"
            nativeBridgeEnabled && supportsA16 && canPromote ->
                "Native Android 16 Live Updates (Promoted Ongoing)"
            overlayEnabled ->
                "Floating Capsule Overlay + Persistent Progress Notification"
            else ->
                "Standard Notification Mirror Only"
        }

        val explanation = when {
            supportsA16 && canPromote ->
                "Android 16 Promoted Ongoing API is active. Realme UI 7.0 / ColorOS 16 SystemUI can render these standard ProgressStyle updates directly in the native Live Alerts capsule."
            supportsA16 && !canPromote ->
                "Device runs Android 16 (API $sdk), but Live Update promotion permission is not yet enabled in System Settings. Enable it below or use the Floating Capsule Overlay."
            else ->
                "Device runs Android ${Build.VERSION.RELEASE} (API $sdk). Realme UI 5/6 does not provide a public 3rd-party Live Alerts SDK; using the legitimate Floating Capsule Overlay and progress notification instead."
        }

        return RealmeIntegrationDiagnostics(
            manufacturer = Build.MANUFACTURER,
            brand = Build.BRAND,
            model = Build.MODEL,
            androidSdkInt = sdk,
            androidRelease = Build.VERSION.RELEASE ?: "Unknown",
            detectedOemUi = oemUi,
            supportsAndroid16PromotedUpdates = supportsA16,
            canPostPromotedNotifications = canPromote,
            lastNotificationHasPromotableCharacteristics = lastHasPromotableCharacteristics,
            lastNotificationActuallyPromoted = lastActuallyPromoted,
            activeDeliveryMode = mode,
            explanation = explanation
        )
    }

    private fun buildShortChipText(activity: LiveCapsuleActivity): String {
        val dl = activity.downloadTelemetry
        if (dl != null) {
            return when {
                dl.progressPercent != null -> "${dl.progressPercent}%"
                dl.speedBytesPerSec != null ->
                    DownloadTelemetryParser.formatSpeed(dl.speedBytesPerSec).replace(" ", "").take(7)
                else -> dl.formattedSlotNumber
            }
        }
        return when {
            activity.progressPercent != null -> "${activity.progressPercent}%"
            activity.type == LiveActivityType.MEDIA -> "Playing"
            activity.type == LiveActivityType.NAVIGATION -> "Nav"
            else -> activity.visualIdentity.appName.take(6)
        }
    }

    private fun mapCategory(type: LiveActivityType): String = when (type) {
        LiveActivityType.DOWNLOAD, LiveActivityType.UPLOAD, LiveActivityType.INSTALL ->
            NotificationCompat.CATEGORY_PROGRESS
        LiveActivityType.NAVIGATION -> NotificationCompat.CATEGORY_NAVIGATION
        LiveActivityType.MEDIA -> NotificationCompat.CATEGORY_TRANSPORT
        LiveActivityType.CALL_OR_MEETING -> NotificationCompat.CATEGORY_CALL
        LiveActivityType.MESSAGE -> NotificationCompat.CATEGORY_MESSAGE
        LiveActivityType.TIMER_OR_CHRONO -> NotificationCompat.CATEGORY_STOPWATCH
        else -> NotificationCompat.CATEGORY_STATUS
    }

    private fun buildFallbackOpenIntent(activity: LiveCapsuleActivity): PendingIntent {
        val launchIntent = if (activity.downloadTelemetry?.source == DownloadSource.DOWNLOAD_MANAGER ||
            activity.packageName.isBlank()
        ) {
            Intent(DownloadManager.ACTION_VIEW_DOWNLOADS)
        } else {
            context.packageManager.getLaunchIntentForPackage(activity.packageName)
                ?: Intent(context, MainActivity::class.java)
        }
        launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return PendingIntent.getActivity(
            context,
            activity.stableKey.hashCode(),
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun hasPostNotificationPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    private fun detectOemUiVersion(): String {
        val realmeProp = readSystemProperty("ro.build.version.realmeui")
        if (!realmeProp.isNullOrBlank()) return "Realme UI $realmeProp"
        val oplusProp = readSystemProperty("ro.build.version.oplusrom")
        if (!oplusProp.isNullOrBlank()) return "ColorOS / OplusROM $oplusProp"
        val miuiProp = readSystemProperty("ro.miui.ui.version.name")
        if (!miuiProp.isNullOrBlank()) return "HyperOS / MIUI $miuiProp"
        return "${Build.MANUFACTURER} Android ${Build.VERSION.RELEASE}"
    }

    private fun readSystemProperty(key: String): String? {
        return runCatching {
            val clazz = Class.forName("android.os.SystemProperties")
            val method = clazz.getMethod("get", String::class.java)
            (method.invoke(null, key) as? String)?.takeIf { it.isNotBlank() }
        }.getOrNull()
    }

    companion object {
        const val CHANNEL_ID = "universal_live_alerts_bridge"
        const val LIVE_ALERT_NOTIFICATION_ID = 4201
        private const val ACTION_PROMOTION_SETTINGS_FALLBACK =
            "android.settings.APP_NOTIFICATION_PROMOTION_SETTINGS"
    }
}
