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
import com.offline.musicplayer.core.audio.spatial.SpatialAbModeResult
import com.offline.musicplayer.core.audio.spatial.SpatialAudioConfig
import com.offline.musicplayer.core.audio.spatial.SpatialAudioDiagnostics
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
    fun spatialAudioScreen_showsHonestThreeStageStatus_diagnosticsPanel_andPresetControls() {
        var config by mutableStateOf(SpatialAudioConfig.DEFAULT)
        var abClicks = 0
        var abResults by mutableStateOf<List<SpatialAbModeResult>>(emptyList())

        val liveDiagnostics = SpatialAudioDiagnostics(
            nativeLibraryLoaded = true,
            nativeHandleReady = true,
            processorInitialized = true,
            processorConfigured = true,
            receivingPcm = true,
            totalFramesProcessed = 96_000L,
            activeSampleRateHz = 48000,
            inputChannelCount = 2,
            activeEncodingLabel = "PCM 16-bit Signed",
            usingNativeDsp = true,
            nativeCallCount = 375L,
            kotlinFallbackCallCount = 0L,
            parameterSyncCount = 3L,
            inputRmsDbfs = -14.2f,
            outputRmsDbfs = -13.9f,
            inputPeakDbfs = -3.1f,
            outputPeakDbfs = -2.4f,
            lastProcessingLatencyUs = 48L,
            lastBufferDirect = true
        )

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
                        onResetToDefault = { config = SpatialAudioConfig.fromPreset(SpatialAudioPreset.NATURAL, enabled = config.enabled) },
                        diagnostics = liveDiagnostics,
                        abResults = abResults,
                        isRunningAbTest = false,
                        onRunAbSelfTest = {
                            abClicks++
                            abResults = listOf(
                                SpatialAbModeResult("Disabled (Bypass)", -11.0f, -2.7f, 0.92f, 0.20f, -180.0f, true),
                                SpatialAbModeResult("Wide Stereo", -11.5f, -3.4f, 0.78f, 0.35f, -19.9f, true)
                            )
                        }
                    )
                }
            }
        }

        // Strict anti-Dolby branding check
        composeRule.onNodeWithText("Dolby", substring = true, ignoreCase = true).assertDoesNotExist()
        composeRule.onNodeWithText("Atmos", substring = true, ignoreCase = true).assertDoesNotExist()

        // Separate honest status badges visible
        composeRule.onNodeWithTag("spatial_status_library").assertIsDisplayed()
        composeRule.onNodeWithTag("spatial_status_pipeline").assertIsDisplayed()
        composeRule.onNodeWithTag("spatial_status_pcm").assertIsDisplayed()
        composeRule.onNodeWithText("PCM: Bypassing").assertIsDisplayed()

        // Default OFF state
        composeRule.onNodeWithTag("spatial_audio_master_switch").assertIsOff()
        composeRule.onNodeWithTag("spatial_slider_intensity").assertIsNotEnabled()

        // Toggle Master ON -> Processing PCM shown
        composeRule.onNodeWithTag("spatial_audio_master_switch").performClick()
        composeRule.waitForIdle()
        assertTrue(config.enabled)
        composeRule.onNodeWithTag("spatial_audio_master_switch").assertIsOn()
        composeRule.onNodeWithText("Processing PCM • Native C++17 DSP").assertIsDisplayed()
        composeRule.onNodeWithText("PCM: Processing").assertIsDisplayed()
        composeRule.onNodeWithTag("spatial_slider_intensity").assertIsEnabled()

        // Verify all 5 presets
        SpatialAudioPreset.entries.forEach { preset ->
            composeRule.onNodeWithTag("spatial_preset_${preset.name.lowercase()}")
                .performScrollTo()
                .assertIsDisplayed()
                .performClick()
            composeRule.waitForIdle()
            assertEquals(preset, config.preset)
        }

        // Verify Runtime Diagnostics panel & A/B PCM Verification button
        composeRule.onNodeWithTag("spatial_audio_diagnostics_card").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("96000").assertIsDisplayed()
        composeRule.onNodeWithText("48 µs").assertIsDisplayed()

        composeRule.onNodeWithTag("spatial_audio_ab_test_button").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals(1, abClicks)
        composeRule.onNodeWithTag("spatial_audio_ab_results_card").performScrollTo().assertIsDisplayed()
    }
}
