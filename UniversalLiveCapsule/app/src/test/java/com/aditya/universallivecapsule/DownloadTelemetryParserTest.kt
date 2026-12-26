package com.aditya.universallivecapsule

import com.aditya.universallivecapsule.engine.DownloadTelemetryParser
import com.aditya.universallivecapsule.engine.SpeedTracker
import com.aditya.universallivecapsule.model.DownloadStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DownloadTelemetryParserTest {

    @Test
    fun parsesChromeDownloadBytesRemainingSpeedPercentAndEta() {
        val parsed = DownloadTelemetryParser.parse(
            title = "Video_4K.mp4",
            body = "670 MB / 1 GB • 8.5 MB/s • 00:42",
            rawProgress = 67,
            rawMax = 100,
            indeterminate = false
        )

        assertEquals("Video_4K.mp4", parsed.fileName)
        assertEquals(67, parsed.parsedPercent)
        assertEquals(42L, parsed.etaSeconds)
        assertTrue((parsed.downloadedBytes ?: 0L) > 600_000_000L)
        assertTrue((parsed.totalBytes ?: 0L) > 1_000_000_000L)
        assertTrue((parsed.remainingBytes ?: 0L) > 300_000_000L)
        assertTrue((parsed.speedBytesPerSec ?: 0L) > 8_000_000L)
    }

    @Test
    fun stripsFirefoxLeadingDownloadingPrefixAndParsesCommaEta() {
        val parsed = DownloadTelemetryParser.parse(
            title = "Downloading ubuntu-26.04.iso",
            body = "32.5 MB of 120 MB • 1 min, 30 secs left",
            rawProgress = 27,
            rawMax = 100,
            indeterminate = false
        )

        assertEquals("ubuntu-26.04.iso", parsed.fileName)
        assertEquals(27, parsed.parsedPercent)
        assertEquals(90L, parsed.etaSeconds)
        assertEquals(DownloadStatus.RUNNING, parsed.status)
    }

    @Test
    fun parsesUploadStatusCorrectlyInsteadOfLabelingAsDownloading() {
        val parsed = DownloadTelemetryParser.parse(
            title = "Backup_2026.zip",
            body = "Uploading 45 MB / 100 MB • 5.0 MB/s",
            rawProgress = 45,
            rawMax = 100,
            indeterminate = false,
            isUpload = true
        )

        assertEquals("Backup_2026.zip", parsed.fileName)
        assertEquals(45, parsed.parsedPercent)
        assertEquals(DownloadStatus.UPLOADING, parsed.status)
        assertTrue((parsed.remainingBytes ?: 0L) > 50_000_000L)
    }

    @Test
    fun ignoresWallClockTimestampsAsFakeEta() {
        val parsed = DownloadTelemetryParser.parse(
            title = "report.pdf",
            body = "Downloading started at 14:30",
            rawProgress = 25,
            rawMax = 100,
            indeterminate = false
        )

        assertEquals(25, parsed.parsedPercent)
        assertNull(parsed.etaSeconds)
    }

    @Test
    fun guardsAgainstIntMaxValueIndeterminateSentinel() {
        val pct = DownloadTelemetryParser.computeProgressPercent(
            progress = Int.MAX_VALUE,
            max = Int.MAX_VALUE,
            indeterminate = false
        )
        assertNull(pct)
    }

    @Test
    fun neverFabricatesMissingMetrics() {
        val parsed = DownloadTelemetryParser.parse(
            title = "Downloading file",
            body = "Please wait...",
            rawProgress = -1,
            rawMax = 0,
            indeterminate = true
        )

        assertNull(parsed.downloadedBytes)
        assertNull(parsed.totalBytes)
        assertNull(parsed.remainingBytes)
        assertNull(parsed.speedBytesPerSec)
        assertNull(parsed.etaSeconds)
        assertNull(parsed.parsedPercent)
        assertEquals(DownloadStatus.RUNNING, parsed.status)
    }

    @Test
    fun speedTrackerComputesRealByteDeltaSpeedEtaAndResetsOnNewTransfer() {
        val tracker = SpeedTracker()
        val first = tracker.recordAndEstimate("k1", 10_000_000L, 100_000_000L, 1000L)
        assertNull(first.speedBytesPerSec)
        assertNull(first.etaSeconds)

        val second = tracker.recordAndEstimate("k1", 20_000_000L, 100_000_000L, 2000L)
        assertEquals(10_000_000L, second.speedBytesPerSec)
        assertEquals(8L, second.etaSeconds)

        val restarted = tracker.recordAndEstimate("k1", 1_000_000L, 50_000_000L, 3000L)
        assertNull(restarted.speedBytesPerSec)
        assertNull(restarted.etaSeconds)
    }
}
