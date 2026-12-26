package com.offline.musicplayer.ui

import com.offline.musicplayer.ui.components.ArtworkGradientSelector
import com.offline.musicplayer.ui.components.MarqueeMath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NowPlayingLogicTest {

    @Test
    fun marqueeMath_detectsOverflowAccurately() {
        assertFalse("Short text must stay static", MarqueeMath.shouldScroll(textWidthPx = 220, availableWidthPx = 400))
        assertFalse("Exact-fit text must stay static", MarqueeMath.shouldScroll(textWidthPx = 400, availableWidthPx = 400))
        assertTrue("Overflowing text must scroll", MarqueeMath.shouldScroll(textWidthPx = 401, availableWidthPx = 400))
        assertFalse("Zero container width must not scroll", MarqueeMath.shouldScroll(textWidthPx = 400, availableWidthPx = 0))
    }

    @Test
    fun marqueeMath_computesSeamlessCycleDistanceAndDuration() {
        val cycle = MarqueeMath.cycleDistancePx(textWidthPx = 600, gapPx = 144)
        assertEquals(744f, cycle, 0.01f)

        val durationMs = MarqueeMath.durationMillis(distancePx = cycle, velocityPxPerSec = 100f)
        assertEquals(7440, durationMs)
        assertEquals(0, MarqueeMath.durationMillis(distancePx = 0f, velocityPxPerSec = 100f))
    }

    @Test
    fun artworkGradientSelector_returnsNullWhenNoCandidatesExist() {
        assertNull(ArtworkGradientSelector.selectGradientColors(emptyList(), isDarkSurface = true))
        assertNull(ArtworkGradientSelector.selectGradientColors(emptyList(), isDarkSurface = false))
    }

    @Test
    fun artworkGradientSelector_extractsTwoToThreeDistinctReadableColors() {
        val candidates = listOf(
            0xFFE53935.toInt(), // Red
            0xFF1E88E5.toInt(), // Blue
            0xFFFDD835.toInt(), // Yellow
            0xFF43A047.toInt()  // Green
        )

        val darkGradient = ArtworkGradientSelector.selectGradientColors(candidates, isDarkSurface = true)
        assertNotNull(darkGradient)
        assertEquals("Should select 3 distinct gradient stops", 3, darkGradient!!.size)

        // All dark-surface gradient colours must have elevated lightness for legibility
        darkGradient.forEach { color ->
            val argb = (0xFF shl 24) or
                ((color.red * 255f).toInt() shl 16) or
                ((color.green * 255f).toInt() shl 8) or
                (color.blue * 255f).toInt()
            val hsl = ArtworkGradientSelector.rgbToHsl(argb)
            assertTrue("Dark-theme gradient color too dark (L=${hsl[2]})", hsl[2] >= 0.55f)
        }

        val lightGradient = ArtworkGradientSelector.selectGradientColors(candidates, isDarkSurface = false)
        assertNotNull(lightGradient)
        assertEquals(3, lightGradient!!.size)
        lightGradient.forEach { color ->
            val argb = (0xFF shl 24) or
                ((color.red * 255f).toInt() shl 16) or
                ((color.green * 255f).toInt() shl 8) or
                (color.blue * 255f).toInt()
            val hsl = ArtworkGradientSelector.rgbToHsl(argb)
            assertTrue("Light-theme gradient color too bright (L=${hsl[2]})", hsl[2] <= 0.55f)
        }
    }

    @Test
    fun artworkGradientSelector_derivesHarmoniousTwoColorGradientForMonochromeArtwork() {
        val monochromeCandidates = listOf(0xFF222222.toInt(), 0xFF252525.toInt())
        val gradient = ArtworkGradientSelector.selectGradientColors(monochromeCandidates, isDarkSurface = true)
        assertNotNull(gradient)
        assertEquals("Monochrome artwork must still yield 2 valid gradient stops", 2, gradient!!.size)
        assertTrue("Secondary stop must differ from primary stop", gradient[0] != gradient[1])
    }

    @Test
    fun artworkGradientSelector_downsamplesLargeBitmapsToPowerOfTwo() {
        assertEquals(1, ArtworkGradientSelector.computeInSampleSize(112, 112, 112))
        assertEquals(4, ArtworkGradientSelector.computeInSampleSize(720, 720, 112))
        assertEquals(8, ArtworkGradientSelector.computeInSampleSize(1024, 1024, 112))
    }
}
