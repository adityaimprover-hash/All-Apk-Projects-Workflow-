package com.offline.musicplayer.core.audio.whisper

import kotlin.math.roundToInt

/**
 * Minimal WAV (PCM16 mono) decoder → 16 kHz mono float samples for Whisper.
 * Pure Kotlin, unit-testable.
 */
object WavPcm {

    const val WHISPER_SAMPLE_RATE = 16000

    class Decoded(val samples: FloatArray, val sampleRate: Int)

    fun decode(wav: ByteArray): Decoded? {
        if (wav.size < 44) return null
        if (String(wav, 0, 4, Charsets.US_ASCII) != "RIFF") return null
        if (String(wav, 8, 4, Charsets.US_ASCII) != "WAVE") return null

        var pos = 12
        var sampleRate = 0
        var channels = 0
        var bitsPerSample = 0
        var dataOffset = -1
        var dataSize = 0

        while (pos + 8 <= wav.size) {
            val id = String(wav, pos, 4, Charsets.US_ASCII)
            val size = leInt(wav, pos + 4)
            val body = pos + 8
            when (id) {
                "fmt " -> {
                    if (body + 16 > wav.size) return null
                    val audioFormat = leShort(wav, body)
                    if (audioFormat != 1) return null // PCM only
                    channels = leShort(wav, body + 2)
                    sampleRate = leInt(wav, body + 4)
                    bitsPerSample = leShort(wav, body + 14)
                }
                "data" -> {
                    dataOffset = body
                    dataSize = size.coerceAtMost(wav.size - body)
                }
            }
            pos = body + size + (size and 1)
        }

        if (dataOffset < 0 || channels <= 0 || sampleRate <= 0 || bitsPerSample != 16) return null
        val frameBytes = channels * 2
        val frameCount = dataSize / frameBytes
        if (frameCount <= 0) return null

        val mono = FloatArray(frameCount)
        var p = dataOffset
        for (i in 0 until frameCount) {
            var sum = 0f
            for (c in 0 until channels) {
                val lo = wav[p].toInt() and 0xFF
                val hi = wav[p + 1].toInt()
                sum += ((hi shl 8) or lo).toShort().toFloat() / 32768f
                p += 2
            }
            mono[i] = sum / channels
        }
        return Decoded(mono, sampleRate)
    }

    /** Linear resample to [WHISPER_SAMPLE_RATE]; returns the input unchanged if already 16 kHz. */
    fun resampleTo16k(decoded: Decoded): FloatArray {
        if (decoded.sampleRate == WHISPER_SAMPLE_RATE) return decoded.samples
        val src = decoded.samples
        if (src.isEmpty()) return src
        val ratio = decoded.sampleRate.toDouble() / WHISPER_SAMPLE_RATE
        val outLen = (src.size / ratio).toInt().coerceAtLeast(1)
        val out = FloatArray(outLen)
        for (i in 0 until outLen) {
            val srcPos = i * ratio
            val i0 = srcPos.toInt().coerceIn(0, src.size - 1)
            val i1 = (i0 + 1).coerceAtMost(src.size - 1)
            val frac = (srcPos - i0).toFloat()
            out[i] = src[i0] + (src[i1] - src[i0]) * frac
        }
        return out
    }

    fun toWhisperPcm(wav: ByteArray): FloatArray? {
        val decoded = decode(wav) ?: return null
        return resampleTo16k(decoded)
    }

    private fun leShort(b: ByteArray, o: Int): Int =
        (b[o].toInt() and 0xFF) or (b[o + 1].toInt() shl 8)

    private fun leInt(b: ByteArray, o: Int): Int =
        (b[o].toInt() and 0xFF) or
            ((b[o + 1].toInt() and 0xFF) shl 8) or
            ((b[o + 2].toInt() and 0xFF) shl 16) or
            ((b[o + 3].toInt() and 0xFF) shl 24)

    /** Convenience for tests: build a 16-bit mono WAV around float samples. */
    fun encodeMono16(samples: FloatArray, sampleRate: Int): ByteArray {
        val dataSize = samples.size * 2
        val out = ByteArray(44 + dataSize)
        fun putStr(off: Int, t: String) { for (i in t.indices) out[off + i] = t[i].code.toByte() }
        fun putInt(off: Int, v: Int) {
            out[off] = (v and 0xFF).toByte(); out[off + 1] = ((v shr 8) and 0xFF).toByte()
            out[off + 2] = ((v shr 16) and 0xFF).toByte(); out[off + 3] = ((v shr 24) and 0xFF).toByte()
        }
        fun putShort(off: Int, v: Int) {
            out[off] = (v and 0xFF).toByte(); out[off + 1] = ((v shr 8) and 0xFF).toByte()
        }
        putStr(0, "RIFF"); putInt(4, 36 + dataSize); putStr(8, "WAVE"); putStr(12, "fmt ")
        putInt(16, 16); putShort(20, 1); putShort(22, 1); putInt(24, sampleRate)
        putInt(28, sampleRate * 2); putShort(32, 2); putShort(34, 16)
        putStr(36, "data"); putInt(40, dataSize)
        for (i in samples.indices) {
            val v = (samples[i].coerceIn(-1f, 1f) * 32767f).roundToInt()
            out[44 + i * 2] = (v and 0xFF).toByte()
            out[44 + i * 2 + 1] = ((v shr 8) and 0xFF).toByte()
        }
        return out
    }
}
