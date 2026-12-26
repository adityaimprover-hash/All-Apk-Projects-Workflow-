package com.aditya.universallivecapsule

import androidx.core.app.NotificationCompat
import com.aditya.universallivecapsule.engine.ActivityClassifier
import com.aditya.universallivecapsule.engine.ClassificationInput
import com.aditya.universallivecapsule.model.LiveActivityType
import org.junit.Assert.assertEquals
import org.junit.Test

class ActivityClassifierTest {

    @Test
    fun classifiesDownloadsUploadsInstallsMediaAndTimersDynamically() {
        val dl = ActivityClassifier.classify(
            ClassificationInput(
                category = NotificationCompat.CATEGORY_PROGRESS,
                template = null,
                title = "archive.zip",
                body = "Downloading 42%",
                subText = "",
                hasMediaSession = false,
                hasProgress = true,
                isOngoing = true,
                usesChronometer = false,
                actionTitles = listOf("Pause", "Cancel")
            )
        )
        assertEquals(LiveActivityType.DOWNLOAD, dl)

        val upload = ActivityClassifier.classify(
            ClassificationInput(
                category = NotificationCompat.CATEGORY_PROGRESS,
                template = null,
                title = "vacation.mp4",
                body = "Uploading 15 MB / 60 MB",
                subText = "",
                hasMediaSession = false,
                hasProgress = true,
                isOngoing = true,
                usesChronometer = false,
                actionTitles = listOf("Cancel")
            )
        )
        assertEquals(LiveActivityType.UPLOAD, upload)

        val install = ActivityClassifier.classify(
            ClassificationInput(
                category = NotificationCompat.CATEGORY_PROGRESS,
                template = null,
                title = "App Update",
                body = "Installing...",
                subText = "",
                hasMediaSession = false,
                hasProgress = true,
                isOngoing = true,
                usesChronometer = false,
                actionTitles = emptyList()
            )
        )
        assertEquals(LiveActivityType.INSTALL, install)

        val media = ActivityClassifier.classify(
            ClassificationInput(
                category = NotificationCompat.CATEGORY_TRANSPORT,
                template = "android.app.Notification\$MediaStyle",
                title = "Track Name",
                body = "Artist",
                subText = "",
                hasMediaSession = true,
                hasProgress = false,
                isOngoing = true,
                usesChronometer = false,
                actionTitles = listOf("Pause", "Next")
            )
        )
        assertEquals(LiveActivityType.MEDIA, media)

        val timer = ActivityClassifier.classify(
            ClassificationInput(
                category = NotificationCompat.CATEGORY_STOPWATCH,
                template = null,
                title = "Stopwatch",
                body = "01:24",
                subText = "",
                hasMediaSession = false,
                hasProgress = false,
                isOngoing = true,
                usesChronometer = true,
                actionTitles = listOf("Pause", "Lap")
            )
        )
        assertEquals(LiveActivityType.TIMER_OR_CHRONO, timer)
    }
}
