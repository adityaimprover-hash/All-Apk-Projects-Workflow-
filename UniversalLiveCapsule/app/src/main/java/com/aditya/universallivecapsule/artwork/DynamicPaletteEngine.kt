package com.aditya.universallivecapsule.artwork

import android.graphics.Bitmap
import android.graphics.Color
import android.os.Build
import androidx.core.graphics.ColorUtils
import androidx.palette.graphics.Palette

data class ExtractedColors(
    val dominantArgb: Int,
    val vibrantArgb: Int,
    val darkBackdropArgb: Int,
    val accentArgb: Int,
    val onBackdropArgb: Int
)

object DynamicPaletteEngine {

    private const val DEFAULT_DOMINANT = 0xFF1E293B.toInt()
    private const val DEFAULT_VIBRANT = 0xFF38BDF8.toInt()
    private const val DEFAULT_DARK_BACKDROP = 0xFF0F172A.toInt()

    fun extract(bitmap: Bitmap?): ExtractedColors {
        if (bitmap == null || bitmap.isRecycled || bitmap.width <= 0 || bitmap.height <= 0) {
            return defaultColors()
        }

        // Guard against Config.HARDWARE bitmaps which crash Palette.generate() on Android 12-16
        val softwareBitmap = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            bitmap.config == Bitmap.Config.HARDWARE
        ) {
            runCatching { bitmap.copy(Bitmap.Config.ARGB_8888, false) }.getOrNull() ?: return defaultColors()
        } else {
            bitmap
        }

        val palette = runCatching {
            Palette.from(softwareBitmap)
                .maximumColorCount(12)
                .generate()
        }.getOrNull()

        val dominant = palette?.getDominantColor(DEFAULT_DOMINANT) ?: DEFAULT_DOMINANT
        val vibrant = palette?.getVibrantColor(
            palette.getLightVibrantColor(
                palette.getMutedColor(dominant)
            )
        ) ?: DEFAULT_VIBRANT
        val darkMuted = palette?.getDarkMutedColor(
            palette.getDarkVibrantColor(darkenColor(dominant, 0.35f))
        ) ?: darkenColor(dominant, 0.35f)

        val backdrop = ensureReadableDarkBackdrop(darkMuted)
        val accent = ensureReadableAccent(vibrant, backdrop)
        val contrastWhite = ColorUtils.calculateContrast(Color.WHITE, backdrop)
        val onBackdrop = if (contrastWhite >= 4.5) Color.WHITE else Color.BLACK

        return ExtractedColors(
            dominantArgb = dominant,
            vibrantArgb = vibrant,
            darkBackdropArgb = backdrop,
            accentArgb = accent,
            onBackdropArgb = onBackdrop
        )
    }

    private fun defaultColors(): ExtractedColors = ExtractedColors(
        dominantArgb = DEFAULT_DOMINANT,
        vibrantArgb = DEFAULT_VIBRANT,
        darkBackdropArgb = DEFAULT_DARK_BACKDROP,
        accentArgb = DEFAULT_VIBRANT,
        onBackdropArgb = Color.WHITE
    )

    private fun darkenColor(color: Int, factor: Float): Int {
        val hsl = FloatArray(3)
        ColorUtils.colorToHSL(color, hsl)
        hsl[2] = (hsl[2] * factor).coerceIn(0.08f, 0.24f)
        return ColorUtils.HSLToColor(hsl)
    }

    private fun ensureReadableDarkBackdrop(color: Int): Int {
        val hsl = FloatArray(3)
        ColorUtils.colorToHSL(color, hsl)
        hsl[1] = hsl[1].coerceAtMost(0.55f)
        hsl[2] = hsl[2].coerceIn(0.09f, 0.22f)
        return ColorUtils.HSLToColor(hsl)
    }

    private fun ensureReadableAccent(accent: Int, backdrop: Int): Int {
        if (ColorUtils.calculateContrast(accent, backdrop) >= 3.5) {
            return accent
        }
        val hsl = FloatArray(3)
        ColorUtils.colorToHSL(accent, hsl)
        hsl[1] = hsl[1].coerceAtLeast(0.65f)
        hsl[2] = hsl[2].coerceIn(0.60f, 0.78f)
        return ColorUtils.HSLToColor(hsl)
    }
}
