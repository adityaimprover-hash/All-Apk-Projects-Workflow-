package com.aditya.universallivecapsule.engine

import java.util.concurrent.ConcurrentHashMap

/**
 * Computes genuine transfer speed (bytes/sec) and ETA strictly from observed
 * byte progress deltas over real monotonic elapsed timestamps.
 * Never fabricates speed or remaining time when data is unavailable.
 */
class SpeedTracker {

    private data class Sample(
        val bytes: Long,
        val timestampMs: Long,
        val smoothedSpeedBps: Double?
    )

    private val samples = ConcurrentHashMap<String, Sample>()

    data class SpeedEstimate(
        val speedBytesPerSec: Long?,
        val etaSeconds: Long?
    )

    fun recordAndEstimate(
        key: String,
        downloadedBytes: Long?,
        totalBytes: Long?,
        nowMs: Long
    ): SpeedEstimate {
        if (downloadedBytes == null || downloadedBytes < 0L) {
            return SpeedEstimate(null, null)
        }

        val previous = samples[key]
        if (previous == null) {
            samples[key] = Sample(downloadedBytes, nowMs, null)
            return SpeedEstimate(null, null)
        }

        val deltaMs = nowMs - previous.timestampMs
        val deltaBytes = downloadedBytes - previous.bytes

        // Reset tracker cleanly if a new transfer starts under the same key (bytes dropped)
        if (deltaBytes < 0L) {
            samples[key] = Sample(downloadedBytes, nowMs, null)
            return SpeedEstimate(null, null)
        }

        if (deltaMs < MIN_WINDOW_MS) {
            val prevSpeed = previous.smoothedSpeedBps?.toLong()?.takeIf { it > 0L }
            return SpeedEstimate(prevSpeed, calculateEta(downloadedBytes, totalBytes, prevSpeed))
        }

        val instantBps = (deltaBytes.toDouble() * 1000.0) / deltaMs.toDouble()
        val smoothed = if (previous.smoothedSpeedBps == null) {
            instantBps
        } else {
            EMA_ALPHA * instantBps + (1.0 - EMA_ALPHA) * previous.smoothedSpeedBps
        }

        samples[key] = Sample(downloadedBytes, nowMs, smoothed)

        val speedBps = smoothed.toLong().takeIf { it > 0L }
        val eta = calculateEta(downloadedBytes, totalBytes, speedBps)
        return SpeedEstimate(speedBps, eta)
    }

    fun clear(key: String) {
        samples.remove(key)
    }

    fun clearAll() {
        samples.clear()
    }

    private fun calculateEta(downloaded: Long, total: Long?, speedBps: Long?): Long? {
        if (total == null || total <= 0L || speedBps == null || speedBps <= 0L) return null
        val remaining = (total - downloaded).coerceAtLeast(0L)
        return remaining / speedBps
    }

    companion object {
        private const val MIN_WINDOW_MS = 400L
        private const val EMA_ALPHA = 0.35
    }
}
