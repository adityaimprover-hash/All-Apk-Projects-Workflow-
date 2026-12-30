package com.offline.musicplayer.ui

import androidx.compose.ui.graphics.Color
import com.offline.musicplayer.ui.components.DynamicArtworkColorExtractor
import com.offline.musicplayer.ui.theme.PlayerTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerThemeLogicTest {

    @Test
    fun playerTheme_matchesReferencePickerOrderAndLabels() {
        assertEquals(
            listOf(
                PlayerTheme.MINIMAL,
                PlayerTheme.IMMERSIVE_ARTWORK,
                PlayerTheme.VINYL,
                PlayerTheme.GRAFFITI_TRAIN
            ),
            PlayerTheme.pickerOrder
        )
        assertEquals("Minimal", PlayerTheme.MINIMAL.label)
        assertEquals("Immersive Full", PlayerTheme.IMMERSIVE_ARTWORK.label)
        assertEquals("Vinyl", PlayerTheme.VINYL.label)
        assertEquals("Graffiti Train", PlayerTheme.GRAFFITI_TRAIN.label)
    }

    @Test
    fun playerTheme_roundTripsStoredNamesAndFallsBackSafely() {
        PlayerTheme.entries.forEach { theme ->
            assertEquals(theme, PlayerTheme.fromStoredName(theme.name))
        }
        assertEquals(PlayerTheme.MINIMAL, PlayerTheme.fromStoredName(null))
        assertEquals(PlayerTheme.MINIMAL, PlayerTheme.fromStoredName(""))
        assertEquals(PlayerTheme.MINIMAL, PlayerTheme.fromStoredName("UNKNOWN_THEME"))
    }

    @Test
    fun immersiveAlbumGradient_alwaysProducesMultiColourDistinctStops() {
        val fallbackPalette = DynamicArtworkColorExtractor.fallbackPalette()

        // Missing artwork -> still produces a 3-colour luminous gradient (never solid colour)
        val noArtworkStops = DynamicArtworkColorExtractor.resolveImmersiveAlbumGradientColors(
            artworkGradientColors = null,
            palette = fallbackPalette
        )
        assertEquals(3, noArtworkStops.size)
        assertTrue("Gradient stops must contain distinct colours", noArtworkStops.toSet().size >= 2)

        // Two-stop artwork palette -> smoothly expands to 3 stops preserving artwork endpoints
        val twoStops = listOf(Color(0xFFFF8A65), Color(0xFF4FC3F7))
        val expanded = DynamicArtworkColorExtractor.resolveImmersiveAlbumGradientColors(
            artworkGradientColors = twoStops,
            palette = fallbackPalette
        )
        assertEquals(3, expanded.size)
        assertEquals(twoStops[0], expanded.first())
        assertEquals(twoStops[1], expanded.last())

        // Three-stop artwork palette -> preserved directly
        val threeStops = listOf(Color(0xFFFF8A65), Color(0xFFFFD54F), Color(0xFF81D4FA))
        val preserved = DynamicArtworkColorExtractor.resolveImmersiveAlbumGradientColors(
            artworkGradientColors = threeStops,
            palette = fallbackPalette
        )
        assertEquals(threeStops, preserved)
    }
}
