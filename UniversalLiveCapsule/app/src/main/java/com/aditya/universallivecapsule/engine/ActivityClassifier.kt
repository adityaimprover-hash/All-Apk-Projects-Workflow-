package com.aditya.universallivecapsule.engine

import androidx.core.app.NotificationCompat
import com.aditya.universallivecapsule.model.LiveActivityType
import java.util.Locale

data class ClassificationInput(
    val category: String?,
    val template: String?,
    val title: String,
    val body: String,
    val subText: String,
    val hasMediaSession: Boolean,
    val hasProgress: Boolean,
    val isOngoing: Boolean,
    val usesChronometer: Boolean,
    val actionTitles: List<String>
)

/**
 * Dynamic, package-agnostic classifier for all installed Android apps.
 * Uses AndroidX NotificationCompat constants (safe on minSdk 29 through API 36)
 * without hardcoding app names.
 */
object ActivityClassifier {

    fun classify(input: ClassificationInput): LiveActivityType {
        val combined = listOf(input.title, input.body, input.subText)
            .joinToString(" ")
            .lowercase(Locale.ROOT)

        if (input.category == NotificationCompat.CATEGORY_CALL ||
            input.template?.contains("CallStyle", ignoreCase = true) == true
        ) {
            return LiveActivityType.CALL_OR_MEETING
        }

        if (input.hasMediaSession ||
            input.category == NotificationCompat.CATEGORY_TRANSPORT ||
            input.template?.contains("MediaStyle", ignoreCase = true) == true
        ) {
            return LiveActivityType.MEDIA
        }

        if (input.category == NotificationCompat.CATEGORY_NAVIGATION ||
            (input.isOngoing && containsAny(combined, NAV_KEYWORDS))
        ) {
            return LiveActivityType.NAVIGATION
        }

        if (containsAny(combined, INSTALL_KEYWORDS) && (input.hasProgress || input.isOngoing)) {
            return LiveActivityType.INSTALL
        }

        if (containsAny(combined, UPLOAD_KEYWORDS)) {
            return LiveActivityType.UPLOAD
        }

        if (containsAny(combined, DOWNLOAD_KEYWORDS) ||
            input.category == NotificationCompat.CATEGORY_PROGRESS
        ) {
            return LiveActivityType.DOWNLOAD
        }

        if (input.hasProgress) {
            return LiveActivityType.DOWNLOAD
        }

        if (input.usesChronometer ||
            input.category == NotificationCompat.CATEGORY_STOPWATCH ||
            input.category == NotificationCompat.CATEGORY_ALARM
        ) {
            return LiveActivityType.TIMER_OR_CHRONO
        }

        if (input.category == NotificationCompat.CATEGORY_MESSAGE ||
            input.template?.contains("MessagingStyle", ignoreCase = true) == true ||
            input.actionTitles.any { it.contains("reply", ignoreCase = true) }
        ) {
            return LiveActivityType.MESSAGE
        }

        if (input.category == NotificationCompat.CATEGORY_SYSTEM ||
            input.category == NotificationCompat.CATEGORY_SERVICE ||
            input.category == NotificationCompat.CATEGORY_STATUS
        ) {
            return if (input.isOngoing) LiveActivityType.BACKGROUND_TASK else LiveActivityType.SYSTEM
        }

        if (input.isOngoing) {
            return LiveActivityType.BACKGROUND_TASK
        }

        return LiveActivityType.NOTIFICATION
    }

    private fun containsAny(text: String, keywords: List<String>): Boolean {
        return keywords.any { text.contains(it) }
    }

    private val DOWNLOAD_KEYWORDS = listOf(
        "downloading", "download complete", "downloaded", "download failed",
        "download paused", "fetching file", "saving file", "receiving file", "transferring"
    )

    private val UPLOAD_KEYWORDS = listOf(
        "uploading", "upload complete", "uploaded", "backing up", "sending video", "sending file"
    )

    private val INSTALL_KEYWORDS = listOf(
        "installing", "updating app", "verifying app", "optimizing app", "preparing update"
    )

    private val NAV_KEYWORDS = listOf(
        "turn left", "turn right", "head north", "head south", "head east", "head west",
        "exit navigation", "arriving in", "eta ", "rerouting"
    )
}
