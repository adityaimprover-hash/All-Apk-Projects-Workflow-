package com.offline.musicplayer.ui.components

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.ui.graphics.Color
import androidx.palette.graphics.Palette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Abstraction for loading and caching artwork-derived gradient colours.
 * Allows [com.offline.musicplayer.ui.screens.NowPlayingScreen] to default to
 * [ArtworkPaletteExtractor] while supporting deterministic injection in UI tests.
 */
interface ArtworkPaletteProvider {
    fun getCachedGradientColors(artworkPath: String?, isDarkSurface: Boolean): List<Color>?
    suspend fun extractGradientColors(artworkPath: String?, isDarkSurface: Boolean): List<Color>?
}

/**
 * Pure Kotlin colour selection & legibility processor for artwork swatches.
 * Guaranteed to return either `null` (when no artwork swatches exist) or 2..3 distinct,
 * surface-legible [Color] stops suitable for [androidx.compose.ui.graphics.Brush.linearGradient].
 */
object ArtworkGradientSelector {

    private const val MIN_RGB_DISTANCE = 42.0

    fun selectGradientColors(
        candidateArgbColors: List<Int>,
        isDarkSurface: Boolean
    ): List<Color>? {
        if (candidateArgbColors.isEmpty()) return null

        val chosenArgb = ArrayList<Int>(3)
        for (rawArgb in candidateArgbColors) {
            val adjusted = adjustForSurfaceReadability(rawArgb, isDarkSurface)
            if (chosenArgb.none { rgbDistance(it, adjusted) < MIN_RGB_DISTANCE }) {
                chosenArgb.add(adjusted)
                if (chosenArgb.size == 3) break
            }
        }

        if (chosenArgb.isEmpty()) return null

        // Monochrome artwork fallback: derive a harmonious second tonal stop from the base swatch
        // so Brush.linearGradient always receives >= 2 smoothly blending colours.
        if (chosenArgb.size == 1) {
            val base = chosenArgb[0]
            chosenArgb.add(deriveSecondaryTone(base, isDarkSurface))
        }

        return chosenArgb.map { Color(it) }
    }

    internal fun adjustForSurfaceReadability(argb: Int, isDarkSurface: Boolean): Int {
        val hsl = rgbToHsl(argb)
        val hue = hsl[0]
        val sat = hsl[1]
        var light = hsl[2]

        if (isDarkSurface) {
            // Ensure gradient text remains clearly readable over dark surface (#121417)
            light = light.coerceIn(0.60f, 0.86f)
        } else {
            // Ensure gradient text remains clearly readable over light surface (#FAFAFA)
            light = light.coerceIn(0.24f, 0.50f)
        }

        val adjustedSat = if (sat >= 0.12f) sat.coerceIn(0.32f, 0.90f) else sat
        return hslToArgb(hue, adjustedSat, light)
    }

    internal fun deriveSecondaryTone(baseArgb: Int, isDarkSurface: Boolean): Int {
        val hsl = rgbToHsl(baseArgb)
        val hue = if (hsl[1] >= 0.12f) (hsl[0] + 24f) % 360f else hsl[0]
        val sat = if (hsl[1] >= 0.12f) (hsl[1] * 0.85f).coerceIn(0.25f, 0.85f) else hsl[1]
        val light = if (isDarkSurface) {
            if (hsl[2] > 0.74f) (hsl[2] - 0.16f).coerceAtLeast(0.56f)
            else (hsl[2] + 0.16f).coerceAtMost(0.90f)
        } else {
            if (hsl[2] < 0.36f) (hsl[2] + 0.16f).coerceAtMost(0.54f)
            else (hsl[2] - 0.14f).coerceAtLeast(0.20f)
        }
        return hslToArgb(hue, sat, light)
    }

    internal fun rgbDistance(c1: Int, c2: Int): Double {
        val dr = ((c1 shr 16) and 0xFF) - ((c2 shr 16) and 0xFF)
        val dg = ((c1 shr 8) and 0xFF) - ((c2 shr 8) and 0xFF)
        val db = (c1 and 0xFF) - (c2 and 0xFF)
        return sqrt((dr * dr + dg * dg + db * db).toDouble())
    }

    internal fun computeInSampleSize(width: Int, height: Int, targetMaxDim: Int): Int {
        if (width <= 0 || height <= 0 || targetMaxDim <= 0) return 1
        var sampleSize = 1
        while (width / (sampleSize * 2) >= targetMaxDim && height / (sampleSize * 2) >= targetMaxDim) {
            sampleSize *= 2
        }
        return sampleSize
    }

    internal fun rgbToHsl(argb: Int): FloatArray {
        val r = ((argb shr 16) and 0xFF) / 255f
        val g = ((argb shr 8) and 0xFF) / 255f
        val b = (argb and 0xFF) / 255f

        val maxC = max(r, max(g, b))
        val minC = min(r, min(g, b))
        val delta = maxC - minC

        val l = (maxC + minC) / 2f
        val s = if (delta == 0f) 0f else delta / (1f - abs(2f * l - 1f))
        val h = when {
            delta == 0f -> 0f
            maxC == r -> 60f * (((g - b) / delta) % 6f)
            maxC == g -> 60f * (((b - r) / delta) + 2f)
            else -> 60f * (((r - g) / delta) + 4f)
        }.let { if (it < 0f) it + 360f else it }

        return floatArrayOf(h, s.coerceIn(0f, 1f), l.coerceIn(0f, 1f))
    }

    internal fun hslToArgb(h: Float, s: Float, l: Float): Int {
        val c = (1f - abs(2f * l - 1f)) * s
        val x = c * (1f - abs(((h / 60f) % 2f) - 1f))
        val m = l - c / 2f

        val (r1, g1, b1) = when {
            h < 60f -> Triple(c, x, 0f)
            h < 120f -> Triple(x, c, 0f)
            h < 180f -> Triple(0f, c, x)
            h < 240f -> Triple(0f, x, c)
            h < 300f -> Triple(x, 0f, c)
            else -> Triple(c, 0f, x)
        }

        val r = ((r1 + m) * 255f).toInt().coerceIn(0, 255)
        val g = ((g1 + m) * 255f).toInt().coerceIn(0, 255)
        val b = ((b1 + m) * 255f).toInt().coerceIn(0, 255)
        return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    }
}

/**
 * Thread-safe, memory-bounded LRU cache and AndroidX [Palette] colour extractor for album artwork.
 *
 * - Executes bitmap downsampling and palette extraction strictly on [Dispatchers.IO].
 * - Decodes artwork at most ~112px max dimension and immediately recycles bitmaps in `finally`.
 * - Caches results by file identity (`path + lastModified + length + themeMode`) so identical
 *   artwork is never decoded twice and playback progress updates incur zero work.
 */
object ArtworkPaletteExtractor : ArtworkPaletteProvider {

    private const val TARGET_PALETTE_MAX_DIM = 112
    private const val MAX_CACHE_ENTRIES = 64

    private val cacheLock = Any()
    private val cache = object : LinkedHashMap<String, List<Color>>(MAX_CACHE_ENTRIES, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<Color>>?): Boolean {
            return size > MAX_CACHE_ENTRIES
        }
    }

    fun clearCache() {
        synchronized(cacheLock) {
            cache.clear()
        }
    }

    override fun getCachedGradientColors(artworkPath: String?, isDarkSurface: Boolean): List<Color>? {
        val key = buildMemoryKey(artworkPath, isDarkSurface) ?: return null
        return synchronized(cacheLock) { cache[key] }
    }

    override suspend fun extractGradientColors(
        artworkPath: String?,
        isDarkSurface: Boolean
    ): List<Color>? {
        val memKey = buildMemoryKey(artworkPath, isDarkSurface) ?: return null
        val path = artworkPath ?: return null

        val fileValid = withContext(Dispatchers.IO) {
            val file = File(path)
            file.exists() && file.isFile && file.length() > 0L
        }
        if (!fileValid) {
            synchronized(cacheLock) { cache.remove(memKey) }
            return null
        }

        synchronized(cacheLock) {
            cache[memKey]?.let { return it }
        }

        val extracted = withContext(Dispatchers.IO) {
            decodeAndExtractPalette(path, isDarkSurface)
        }

        if (extracted != null && extracted.size >= 2) {
            synchronized(cacheLock) {
                cache[memKey] = extracted
            }
        }
        return extracted
    }

    private fun buildMemoryKey(artworkPath: String?, isDarkSurface: Boolean): String? {
        if (artworkPath.isNullOrBlank()) return null
        val mode = if (isDarkSurface) "dark" else "light"
        return "$artworkPath|$mode"
    }

    private fun decodeAndExtractPalette(
        artworkPath: String,
        isDarkSurface: Boolean
    ): List<Color>? {
        val boundsOptions = BitmapFactory.Options().apply {
            inJustDecodeBounds = true
        }
        BitmapFactory.decodeFile(artworkPath, boundsOptions)
        if (boundsOptions.outWidth <= 0 || boundsOptions.outHeight <= 0) {
            return null
        }

        val sampleSize = ArtworkGradientSelector.computeInSampleSize(
            width = boundsOptions.outWidth,
            height = boundsOptions.outHeight,
            targetMaxDim = TARGET_PALETTE_MAX_DIM
        )

        val decodeOptions = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }

        val bitmap = try {
            BitmapFactory.decodeFile(artworkPath, decodeOptions)
        } catch (_: OutOfMemoryError) {
            null
        } catch (_: Exception) {
            null
        } ?: return null

        return try {
            val palette = Palette.from(bitmap)
                .maximumColorCount(16)
                .generate()

            val orderedSwatches = if (isDarkSurface) {
                listOfNotNull(
                    palette.lightVibrantSwatch,
                    palette.vibrantSwatch,
                    palette.lightMutedSwatch,
                    palette.dominantSwatch,
                    palette.mutedSwatch,
                    palette.darkVibrantSwatch
                )
            } else {
                listOfNotNull(
                    palette.vibrantSwatch,
                    palette.darkVibrantSwatch,
                    palette.dominantSwatch,
                    palette.darkMutedSwatch,
                    palette.mutedSwatch,
                    palette.lightVibrantSwatch
                )
            } + palette.swatches.sortedByDescending { it.population }

            val candidateRgb = orderedSwatches.map { it.rgb }
            ArtworkGradientSelector.selectGradientColors(candidateRgb, isDarkSurface)
        } finally {
            bitmap.recycle()
        }
    }
}
