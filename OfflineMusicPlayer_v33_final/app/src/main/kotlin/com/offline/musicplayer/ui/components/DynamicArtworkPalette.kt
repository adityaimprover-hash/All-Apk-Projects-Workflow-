package com.offline.musicplayer.ui.components

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.max
import kotlin.math.min

/**
 * Dynamic artwork palette matching the reference APK's DynamicArtworkColors (dominant, vibrant,
 * darkBackdrop, lightBackdrop, isExtracted).
 */
@Immutable
data class DynamicArtworkColors(
    val dominant: Color,
    val vibrant: Color,
    val darkBackdrop: Color,
    val lightBackdrop: Color,
    val isExtracted: Boolean = false
)

object DynamicArtworkColorExtractor {

    private val cache = LruCache<String, DynamicArtworkColors>(48)

    fun defaultForAccent(accentColor: Color): DynamicArtworkColors {
        val hsv = FloatArray(3)
        android.graphics.Color.colorToHSV(accentColor.toArgb(), hsv)
        val darkHsv = floatArrayOf(hsv[0], min(hsv[1] * 0.55f, 0.35f), 0.14f)
        val lightHsv = floatArrayOf(hsv[0], min(hsv[1] * 0.18f, 0.12f), 0.95f)
        return DynamicArtworkColors(
            dominant = accentColor,
            vibrant = accentColor,
            darkBackdrop = Color(android.graphics.Color.HSVToColor(darkHsv)),
            lightBackdrop = Color(android.graphics.Color.HSVToColor(lightHsv)),
            isExtracted = false
        )
    }

    /**
     * Pure Kotlin HSV-safe default palette suitable for JVM unit tests (no android.graphics.Color dependency).
     */
    fun fallbackPalette(): DynamicArtworkColors = DynamicArtworkColors(
        dominant = Color(0xFF3A5A8C),
        vibrant = Color(0xFF64B5F6),
        darkBackdrop = Color(0xFF101926),
        lightBackdrop = Color(0xFFEAF0F7),
        isExtracted = false
    )

    fun clearCache() {
        cache.evictAll()
    }

    fun getCached(artworkPath: String?): DynamicArtworkColors? {
        if (artworkPath.isNullOrBlank()) return null
        return cache.get(artworkPath)
    }

    suspend fun extract(artworkPath: String?, fallbackAccent: Color): DynamicArtworkColors {
        if (artworkPath.isNullOrBlank()) return defaultForAccent(fallbackAccent)
        val fileExists = withContext(Dispatchers.IO) {
            val f = File(artworkPath)
            f.exists() && f.isFile && f.length() > 0L
        }
        if (!fileExists) {
            cache.remove(artworkPath)
            return defaultForAccent(fallbackAccent)
        }
        cache.get(artworkPath)?.let { return it }

        val extracted = withContext(Dispatchers.IO) {
            runCatching {
                val file = File(artworkPath)
                if (!file.exists() || !file.canRead()) return@runCatching null
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(artworkPath, bounds)
                if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null

                val opts = BitmapFactory.Options().apply {
                    inSampleSize = ArtworkGradientSelector.computeInSampleSize(
                        bounds.outWidth,
                        bounds.outHeight,
                        64
                    )
                    inPreferredConfig = Bitmap.Config.ARGB_8888
                }
                val bitmap = BitmapFactory.decodeFile(artworkPath, opts) ?: return@runCatching null
                try {
                    fromBitmap(bitmap, fallbackAccent)
                } finally {
                    bitmap.recycle()
                }
            }.getOrNull()
        } ?: defaultForAccent(fallbackAccent)

        if (extracted.isExtracted) {
            cache.put(artworkPath, extracted)
        }
        return extracted
    }

    private fun fromBitmap(bitmap: Bitmap, fallbackAccent: Color): DynamicArtworkColors {
        val width = bitmap.width
        val height = bitmap.height
        val pixels = IntArray(width * height)
        bitmap.getPixels(pixels, 0, width, 0, 0, width, height)

        val step = max(1, (width * height) / 400)
        val hsv = FloatArray(3)
        var domR = 0L
        var domG = 0L
        var domB = 0L
        var domCount = 0L

        val hueBins = IntArray(24)
        val binR = LongArray(24)
        val binG = LongArray(24)
        val binB = LongArray(24)

        var i = 0
        while (i < pixels.size) {
            val px = pixels[i]
            val r = (px shr 16) and 0xFF
            val g = (px shr 8) and 0xFF
            val b = px and 0xFF
            android.graphics.Color.RGBToHSV(r, g, b, hsv)
            if (hsv[2] in 0.14f..0.95f) {
                domR += r
                domG += g
                domB += b
                domCount++
                if (hsv[1] >= 0.16f) {
                    val bin = (hsv[0] / 15f).toInt().coerceIn(0, 23)
                    hueBins[bin]++
                    binR[bin] += r
                    binG[bin] += g
                    binB[bin] += b
                }
            }
            i += step
        }

        if (domCount == 0L) return defaultForAccent(fallbackAccent)

        val avgDom = android.graphics.Color.rgb(
            (domR / domCount).toInt(),
            (domG / domCount).toInt(),
            (domB / domCount).toInt()
        )

        var bestBin = -1
        var bestCount = 0
        for (b in 0 until 24) {
            if (hueBins[b] > bestCount) {
                bestCount = hueBins[b]
                bestBin = b
            }
        }
        val rawVib = if (bestBin >= 0 && bestCount > 0) {
            android.graphics.Color.rgb(
                (binR[bestBin] / bestCount).toInt(),
                (binG[bestBin] / bestCount).toInt(),
                (binB[bestBin] / bestCount).toInt()
            )
        } else {
            avgDom
        }

        val domHsv = FloatArray(3)
        val vibHsv = FloatArray(3)
        android.graphics.Color.colorToHSV(avgDom, domHsv)
        android.graphics.Color.colorToHSV(rawVib, vibHsv)

        // Exact HSV clamping ranges from reference APK LE3/c;->a
        val finalVib = Color(
            android.graphics.Color.HSVToColor(
                floatArrayOf(
                    vibHsv[0],
                    vibHsv[1].coerceIn(0.32f, 0.78f),
                    vibHsv[2].coerceIn(0.66f, 0.90f)
                )
            )
        )
        val finalDom = Color(
            android.graphics.Color.HSVToColor(
                floatArrayOf(
                    domHsv[0],
                    domHsv[1].coerceIn(0.20f, 0.65f),
                    domHsv[2].coerceIn(0.34f, 0.62f)
                )
            )
        )
        val finalDark = Color(
            android.graphics.Color.HSVToColor(
                floatArrayOf(
                    domHsv[0],
                    domHsv[1].coerceIn(0.18f, 0.50f),
                    0.16f
                )
            )
        )
        val finalLight = Color(
            android.graphics.Color.HSVToColor(
                floatArrayOf(
                    domHsv[0],
                    domHsv[1].coerceIn(0.05f, 0.16f),
                    0.95f
                )
            )
        )

        return DynamicArtworkColors(
            dominant = finalDom,
            vibrant = finalVib,
            darkBackdrop = finalDark,
            lightBackdrop = finalLight,
            isExtracted = true
        )
    }

    /**
     * Resolves a readable, multi-colour gradient stop list (always >= 2 distinct bright stops)
     * for the Immersive Full album title text over the dark artwork scrim.
     */
    fun resolveImmersiveAlbumGradientColors(
        artworkGradientColors: List<Color>?,
        palette: DynamicArtworkColors
    ): List<Color> {
        val extracted = artworkGradientColors?.filter { it != Color.Unspecified }.orEmpty()
        if (extracted.size >= 3) {
            return extracted.take(3)
        }
        if (extracted.size == 2) {
            val midHighlight = lerp(extracted[0], Color.White, 0.35f)
            return listOf(extracted[0], midHighlight, extracted[1])
        }
        val lead = lerp(palette.vibrant, Color.White, 0.18f)
        val warmMid = lerp(palette.vibrant, Color(0xFFFFD180), 0.45f)
        val roseTail = lerp(palette.dominant, Color(0xFFF48FB1), 0.58f)
        return listOf(lead, warmMid, roseTail)
    }
}

private val PaletteColorAnimSpec: FiniteAnimationSpec<Color> = tween(durationMillis = 320)

@Composable
fun rememberDynamicArtworkColors(
    artworkPath: String?,
    fallbackAccent: Color,
    animate: Boolean = true
): DynamicArtworkColors {
    var rawPalette by remember(artworkPath, fallbackAccent) {
        mutableStateOf(
            DynamicArtworkColorExtractor.getCached(artworkPath)
                ?: DynamicArtworkColorExtractor.defaultForAccent(fallbackAccent)
        )
    }

    LaunchedEffect(artworkPath, fallbackAccent) {
        rawPalette = DynamicArtworkColorExtractor.extract(artworkPath, fallbackAccent)
    }

    if (!animate) return rawPalette

    val dominant by animateColorAsState(rawPalette.dominant, PaletteColorAnimSpec, label = "palDom")
    val vibrant by animateColorAsState(rawPalette.vibrant, PaletteColorAnimSpec, label = "palVib")
    val darkBackdrop by animateColorAsState(rawPalette.darkBackdrop, PaletteColorAnimSpec, label = "palDark")
    val lightBackdrop by animateColorAsState(rawPalette.lightBackdrop, PaletteColorAnimSpec, label = "palLight")

    return DynamicArtworkColors(
        dominant = dominant,
        vibrant = vibrant,
        darkBackdrop = darkBackdrop,
        lightBackdrop = lightBackdrop,
        isExtracted = rawPalette.isExtracted
    )
}
