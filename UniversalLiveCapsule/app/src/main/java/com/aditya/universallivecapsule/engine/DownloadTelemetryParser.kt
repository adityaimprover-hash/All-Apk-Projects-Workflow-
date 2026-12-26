package com.aditya.universallivecapsule.engine

import com.aditya.universallivecapsule.model.DownloadStatus
import java.util.Locale

data class ParsedDownloadText(
    val fileName: String?,
    val downloadedBytes: Long?,
    val totalBytes: Long?,
    val remainingBytes: Long?,
    val parsedPercent: Int?,
    val speedBytesPerSec: Long?,
    val etaSeconds: Long?,
    val status: DownloadStatus?
)

/**
 * Pure Kotlin parser extracting real download/upload/install metrics from notification text/titles
 * without fabricating missing values or unsafe non-null assertions.
 * Handles Chrome, Firefox, Play Store, Telegram, and Android DownloadManager formats.
 */
object DownloadTelemetryParser {

    // Matches "670 MB / 1 GB", "42.5 MB of 120 MB", "850KB/2.4MB"
    private val byteFractionRegex = Regex(
        """(\d+(?:\.\d+)?)\s*(B|KB|KiB|MB|MiB|GB|GiB|TB)\s*(?:/|of)\s*(\d+(?:\.\d+)?)\s*(B|KB|KiB|MB|MiB|GB|GiB|TB)""",
        RegexOption.IGNORE_CASE
    )

    // Matches "8.5 MB/s", "420 KB/s", "1.2 GB/sec"
    private val speedRegex = Regex(
        """(\d+(?:\.\d+)?)\s*(B|KB|KiB|MB|MiB|GB|GiB)/(?:s|sec)""",
        RegexOption.IGNORE_CASE
    )

    // Matches "67%", "100 %"
    private val percentRegex = Regex("""(\d{1,3})\s*%""")

    // Matches "42 secs left", "1 min, 30 secs left", "3 min left", "1h 2m remaining"
    private val textEtaRegex = Regex(
        """(?:(\d+)\s*(?:h|hr|hrs|hour|hours)[\s,]*)?(?:(\d+)\s*(?:m|min|mins|minute|minutes)[\s,]*)?(?:(\d+)\s*(?:s|sec|secs|second|seconds)[\s,]*)?(?:left|remaining)\b""",
        RegexOption.IGNORE_CASE
    )

    // Matches duration-formatted ETAs like "00:42", "01:12:05", "ETA 02:15", "Remaining: 00:42"
    // Excludes wall-clock times like "at 14:30" or "10:15 AM".
    private val explicitEtaClockRegex = Regex(
        """(?:(?:eta|remaining|left)\s*[:\-]?\s*)(\d{1,2}):(\d{2})(?::(\d{2}))?\b""",
        RegexOption.IGNORE_CASE
    )
    private val durationClockRegex = Regex(
        """(?<!\bat\s)\b(0\d:\d{2}|\d{1,2}:\d{2}:\d{2})\b(?!\s*(?:am|pm)\b)""",
        RegexOption.IGNORE_CASE
    )

    // Leading action words that browsers like Firefox prepend to file titles (e.g. "Downloading ubuntu.iso")
    private val leadingTransferPrefixRegex = Regex(
        """^(?:downloading|uploading|downloaded|uploaded|saving|paused|installing)\s*[:\-]?\s+""",
        RegexOption.IGNORE_CASE
    )

    // Recognizes likely file names with extension
    private val fileNameRegex = Regex(
        """([A-Za-z0-9_\-. ()\[\]]+\.(?:mp4|mkv|webm|mp3|flac|wav|m4a|apk|apks|xapk|zip|rar|7z|tar|gz|pdf|docx?|xlsx?|pptx?|jpg|jpeg|png|webp|gif|iso|bin|exe|dmg|obb|json|csv|txt))""",
        RegexOption.IGNORE_CASE
    )

    fun parse(
        title: String,
        body: String,
        subText: String = "",
        rawProgress: Int = -1,
        rawMax: Int = 0,
        indeterminate: Boolean = false,
        isUpload: Boolean = false
    ): ParsedDownloadText {
        val combined = listOf(title, body, subText).filter { it.isNotBlank() }.joinToString(" • ")

        // 1. Byte progress (null-safe immutable locals)
        val byteMatch = byteFractionRegex.find(combined)
        val dVal = byteMatch?.groupValues?.get(1)?.toDoubleOrNull()
        val dUnit = byteMatch?.groupValues?.get(2)
        val tVal = byteMatch?.groupValues?.get(3)?.toDoubleOrNull()
        val tUnit = byteMatch?.groupValues?.get(4)

        val downloadedBytes: Long? = if (dVal != null && dUnit != null && tVal != null && tUnit != null) {
            toBytes(dVal, dUnit)
        } else {
            null
        }
        val totalBytes: Long? = if (dVal != null && dUnit != null && tVal != null && tUnit != null) {
            toBytes(tVal, tUnit)
        } else {
            null
        }

        val remainingBytes: Long? = if (downloadedBytes != null && totalBytes != null && totalBytes >= downloadedBytes) {
            (totalBytes - downloadedBytes).coerceAtLeast(0L)
        } else {
            null
        }

        // 2. Speed
        val speedBps: Long? = speedRegex.find(combined)?.let { match ->
            val sVal = match.groupValues[1].toDoubleOrNull()
            val sUnit = match.groupValues[2]
            sVal?.let { toBytes(it, sUnit) }
        }

        // 3. Percent (prefer official notification extras when valid and not Int.MAX_VALUE sentinel)
        val extraPercent = computeProgressPercent(rawProgress, rawMax, indeterminate)
        val textPercent = percentRegex.find(combined)?.groupValues?.get(1)?.toIntOrNull()?.coerceIn(0, 100)
        val bytePercent = if (downloadedBytes != null && totalBytes != null && totalBytes > 0L) {
            ((downloadedBytes * 100L) / totalBytes).toInt().coerceIn(0, 100)
        } else {
            null
        }
        val finalPercent = extraPercent ?: textPercent ?: bytePercent

        // 4. ETA
        val parsedEta = parseEtaSeconds(combined) ?: run {
            if (remainingBytes != null && speedBps != null && speedBps > 0L) {
                remainingBytes / speedBps
            } else {
                null
            }
        }

        // 5. File name (strip leading action prefixes like "Downloading " before matching)
        val cleanedTitle = leadingTransferPrefixRegex.replace(title.trim(), "")
        val cleanedBody = leadingTransferPrefixRegex.replace(body.trim(), "")
        val fileName = fileNameRegex.find(cleanedTitle)?.groupValues?.get(1)?.trim()
            ?: fileNameRegex.find(cleanedBody)?.groupValues?.get(1)?.trim()
            ?: cleanedTitle.takeIf { it.isNotBlank() && !isGenericTransferHeader(it) }

        // 6. Status
        val status = inferStatus(combined, finalPercent, isUpload)

        return ParsedDownloadText(
            fileName = fileName,
            downloadedBytes = downloadedBytes,
            totalBytes = totalBytes,
            remainingBytes = remainingBytes,
            parsedPercent = finalPercent,
            speedBytesPerSec = speedBps,
            etaSeconds = parsedEta,
            status = status
        )
    }

    fun computeProgressPercent(progress: Int, max: Int, indeterminate: Boolean): Int? {
        if (indeterminate) return null
        if (max <= 0 || progress < 0) return null
        // Guard against apps like Google Drive posting Int.MAX_VALUE as indeterminate sentinel
        if (max == Int.MAX_VALUE || progress == Int.MAX_VALUE) return null
        return ((progress.toLong() * 100L) / max.toLong()).toInt().coerceIn(0, 100)
    }

    fun formatBytes(bytes: Long): String {
        val safe = bytes.coerceAtLeast(0L)
        if (safe < 1024L) return "$safe B"
        val kb = safe / 1024.0
        if (kb < 1024.0) return String.format(Locale.US, "%.1f KB", kb)
        val mb = kb / 1024.0
        if (mb < 1024.0) return String.format(Locale.US, "%.1f MB", mb)
        val gb = mb / 1024.0
        return String.format(Locale.US, "%.2f GB", gb)
    }

    fun formatSpeed(bytesPerSec: Long): String = "${formatBytes(bytesPerSec)}/s"

    fun formatDuration(seconds: Long): String {
        val safe = seconds.coerceAtLeast(0L)
        val h = safe / 3600L
        val m = (safe % 3600L) / 60L
        val s = safe % 60L
        return if (h > 0L) {
            String.format(Locale.US, "%02d:%02d:%02d", h, m, s)
        } else {
            String.format(Locale.US, "%02d:%02d", m, s)
        }
    }

    private fun parseEtaSeconds(text: String): Long? {
        textEtaRegex.find(text)?.let { m ->
            val h = m.groupValues[1].toLongOrNull() ?: 0L
            val min = m.groupValues[2].toLongOrNull() ?: 0L
            val s = m.groupValues[3].toLongOrNull() ?: 0L
            val total = h * 3600L + min * 60L + s
            if (total > 0L) return total
        }
        explicitEtaClockRegex.find(text)?.let { m ->
            val p1 = m.groupValues[1].toLongOrNull() ?: return null
            val p2 = m.groupValues[2].toLongOrNull() ?: return null
            val p3 = m.groupValues[3].toLongOrNull()
            return if (p3 != null) p1 * 3600L + p2 * 60L + p3 else p1 * 60L + p2
        }
        durationClockRegex.find(text)?.let { m ->
            val parts = m.groupValues[1].split(":")
            return when (parts.size) {
                2 -> {
                    val mins = parts[0].toLongOrNull() ?: return null
                    val secs = parts[1].toLongOrNull() ?: return null
                    mins * 60L + secs
                }
                3 -> {
                    val hrs = parts[0].toLongOrNull() ?: return null
                    val mins = parts[1].toLongOrNull() ?: return null
                    val secs = parts[2].toLongOrNull() ?: return null
                    hrs * 3600L + mins * 60L + secs
                }
                else -> null
            }
        }
        return null
    }

    private fun inferStatus(text: String, percent: Int?, isUpload: Boolean): DownloadStatus? {
        val lower = text.lowercase(Locale.ROOT)
        return when {
            lower.contains("installing") || lower.contains("updating") -> DownloadStatus.INSTALLING
            lower.contains("paused") || lower.contains("pause") -> DownloadStatus.PAUSED
            lower.contains("failed") || lower.contains("unsuccessful") || lower.contains("error") -> DownloadStatus.FAILED
            lower.contains("cancelled") || lower.contains("canceled") -> DownloadStatus.CANCELLED
            lower.contains("upload complete") || lower.contains("uploaded") ||
                (isUpload && (lower.contains("completed") || percent == 100)) -> DownloadStatus.UPLOAD_COMPLETED
            lower.contains("uploading") || lower.contains("backing up") || isUpload -> DownloadStatus.UPLOADING
            lower.contains("downloaded") || lower.contains("download complete") ||
                lower.contains("completed") || percent == 100 -> DownloadStatus.COMPLETED
            lower.contains("queued") || lower.contains("pending") || lower.contains("waiting") -> DownloadStatus.QUEUED
            lower.contains("downloading") -> DownloadStatus.RUNNING
            else -> null
        }
    }

    private fun isGenericTransferHeader(title: String): Boolean {
        val lower = title.trim().lowercase(Locale.ROOT)
        return lower == "downloading" ||
            lower == "uploading" ||
            lower == "download manager" ||
            lower == "download complete" ||
            lower == "upload complete"
    }

    private fun toBytes(value: Double, unit: String): Long {
        val multiplier = when (unit.uppercase(Locale.ROOT)) {
            "B" -> 1.0
            "KB", "KIB" -> 1024.0
            "MB", "MIB" -> 1024.0 * 1024.0
            "GB", "GIB" -> 1024.0 * 1024.0 * 1024.0
            "TB" -> 1024.0 * 1024.0 * 1024.0 * 1024.0
            else -> 1.0
        }
        return (value * multiplier).toLong()
    }
}
