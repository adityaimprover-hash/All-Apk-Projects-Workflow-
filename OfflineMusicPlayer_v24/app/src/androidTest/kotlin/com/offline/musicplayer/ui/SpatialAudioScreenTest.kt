package com.offline.musicplayer.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertDoesNotExist
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import com.offline.musicplayer.core.audio.spatial.SpatialAudioConfig
import com.offline.musicplayer.core.audio.spatial.SpatialAudioPreset
import com.offline.musicplayer.core.audio.spatial.SpatialOutputRoute
import com.offline.musicplayer.ui.screens.SpatialAudioScreen
import com.offline.musicplayer.ui.theme.MinimalTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class SpatialAudioScreenTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun spatialAudioScreen_controlsConnectToConfig_presetsApply_andNoDolbyBrandingExists() {
        var config by mutableStateOf(SpatialAudioConfig.DEFAULT)

        composeRule.setContent {
            MinimalTheme {
                Box(modifier = Modifier.width(360.dp).height(780.dp)) {
                    SpatialAudioScreen(
                        config = config,
                        outputRoute = SpatialOutputRoute.HEADPHONES,
                        nativeEngineActive = true,
                        onBack = {},
                        onToggleEnabled = { config = config.copy(enabled = it) },
                        onSpatialIntensityChange = { config = config.copy(spatialIntensity = it, preset = null) },
                        onStereoWidthChange = { config = config.copy(stereoWidth = it, preset = null) },
                        onSurroundDepthChange = { config = config.copy(surroundDepth = it, preset = null) },
                        onBassEnhancementChange = { config = config.copy(bassEnhancement = it, preset = null) },
                        onCrossfeedChange = { config = config.copy(crossfeed = it, preset = null) },
                        onAzimuthChange = { config = config.copy(azimuthDegrees = it, preset = null) },
                        onSelectPreset = { p -> config = SpatialAudioConfig.fromPreset(p, enabled = config.enabled) },
                        onResetToDefault = { config = SpatialAudioConfig.fromPreset(SpatialAudioPreset.NATURAL, enabled = config.enabled) }
                    )
                }
            }
        }

        // Strict anti-Dolby branding check
        composeRule.onNodeWithText("Dolby", substring = true, ignoreCase = true).assertDoesNotExist()
        composeRule.onNodeWithText("Atmos", substring = true, ignoreCase = true).assertDoesNotExist()

        // Default OFF state: sliders disabled, bypass label shown
        composeRule.onNodeWithTag("spatial_audio_master_switch").assertIsOff()
        composeRule.onNodeWithText("Bypassed", substring = true).assertIsDisplayed()
        composeRule.onNodeWithTag("spatial_slider_intensity").assertIsNotEnabled()

        // Toggle Master ON -> sliders enabled and Active status displayed
        composeRule.onNodeWithTag("spatial_audio_master_switch").performClick()
        composeRule.waitForIdle()
        assertTrue(config.enabled)
        composeRule.onNodeWithTag("spatial_audio_master_switch").assertIsOn()
        composeRule.onNodeWithText("Active • Native C++17 DSP").assertIsDisplayed()
        composeRule.onNodeWithTag("spatial_slider_intensity").assertIsEnabled()

        // Verify all 5 required presets exist and update DSP parameters accurately
        SpatialAudioPreset.entries.forEach { preset ->
            composeRule.onNodeWithTag("spatial_preset_${preset.name.lowercase()}")
                .performScrollTo()
                .assertIsDisplayed()
                .performClick()
            composeRule.waitForIdle()
            assertEquals(preset, config.preset)
            assertEquals(preset.spatialIntensity, config.spatialIntensity, 1e-4f)
            assertEquals(preset.stereoWidth, config.stereoWidth, 1e-4f)
            assertEquals(preset.surroundDepth, config.surroundDepth, 1e-4f)
            assertEquals(preset.bassEnhancement, config.bassEnhancement, 1e-4f)
            assertEquals(preset.crossfeed, config.crossfeed, 1e-4f)
        }

        // Reset to Default restores Natural preset while keeping master ON state
        composeRule.onNodeWithTag("spatial_audio_reset_button")
            .performScrollTo()
            .performClick()
        composeRule.waitForIdle()
        assertEquals(SpatialAudioPreset.NATURAL, config.preset)
        assertTrue(config.enabled)
        assertEquals(SpatialAudioPreset.NATURAL.spatialIntensity, config.spatialIntensity, 1e-4f)
    }
}
