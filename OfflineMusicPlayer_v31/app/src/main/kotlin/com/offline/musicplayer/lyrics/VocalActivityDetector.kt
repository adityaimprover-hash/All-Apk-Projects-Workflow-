package com.offline.musicplayer.lyrics

import kotlin.math.sqrt

/**
 * Lightweight energy-based vocal activity detector. Works either from raw mono PCM16 samples or
 * from a pre-computed frame RMS envelope (streaming analysis). Pure Kotlin — unit-testable.
 */
object VocalActivityDetector {

    fun computeRmsFrames(samples: ShortArray, frameSize: Int): FloatArray {
        if (samples.isEmpty() || frameSize <= 0) return FloatArray(0)
        val frameCount = samples.size / frameSize
        val rms = FloatArray(frameCount)
        for (f in 0 until frameCount) {
            var sum = 0.0
            val base = f * frameSize
            for (i in 0 until frameSize) {
                val v = samples[base + i].toDouble() / 32768.0
                sum += v * v
            }
            rms[f] = sqrt(sum / frameSize).toFloat()
        }
        return rms
    }

    fun detect(
        samples: ShortArray,
        sampleRate: Int,
        frameMs: Int = 50,
        thresholdRatio: Float = 0.12f,
        minSegmentMs: Long = 300L,
        maxGapMs: Long = 350L
    ): List<LongRange> {
        if (samples.isEmpty() || sampleRate <= 0) return emptyList()
        val frameSize = ((sampleRate * frameMs) / 1000).coerceAtLeast(1)
        val rms = computeRmsFrames(samples, frameSize)
        return detectFromRms(rms, frameMs, thresholdRatio, minSegmentMs, maxGapMs)
    }

    fun detectFromRms(
        rms: FloatArray,
        frameMs: Int,
        thresholdRatio: Float = 0.12f,
        minSegmentMs: Long = 300L,
        maxGapMs: Long = 350L
    ): List<LongRange> {
        if (rms.isEmpty()) return emptyList()
        var peak = 0f
        for (v in rms) if (v > peak) peak = v
        if (peak <= 1e-4f) return emptyList()
        val threshold = peak * thresholdRatio

        val rawSegments = ArrayList<LongRange>()
        var segStart = -1
        for (f in rms.indices) {
            val active = rms[f] >= threshold
            if (active && segStart < 0) segStart = f
            if (!active && segStart >= 0) {
                rawSegments.add(segStart.toLong() * frameMs..(f.toLong() * frameMs - 1L))
                segStart = -1
            }
        }
        if (segStart >= 0) {
            rawSegments.add(segStart.toLong() * frameMs..(rms.size.toLong() * frameMs - 1L))
        }

        val merged = ArrayList<LongRange>()
        for (seg in rawSegments) {
            if (merged.isNotEmpty() && seg.first - merged.last.last <= maxGapMs) {
                merged[merged.lastIndex] = merged.last().first..seg.last
            } else {
                merged.add(seg)
            }
        }
        return merged.filter { it.last - it.first >= minSegmentMs }
    }
}
