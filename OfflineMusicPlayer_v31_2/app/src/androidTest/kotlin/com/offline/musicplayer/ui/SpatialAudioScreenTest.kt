package com.offline.musicplayer.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertDoesNotExist
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.dp
import com.offline.musicplayer.core.audio.spatial.HrirDatasetStatus
import com.offline.musicplayer.core.audio.spatial.SpatialAbModeResult
import com.offline.musicplayer.core.audio.spatial.SpatialAudioConfig
import com.offline.musicplayer.core.audio.spatial.SpatialAudioDiagnostics
import com.offline.musicplayer.core.audio.spatial.SpatialAudioMode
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
    fun spatialAudioScreenV31_showsFiveEnglishModes_twoRotaryKnobs_zeroPresets_andPreservesKnobValuesOnModeSwitch() {
        var config by mutableStateOf(SpatialAudioConfig.DEFAULT)
        var route by mutableStateOf(SpatialOutputRoute.UNKNOWN)
        var abClicks = 0
        var abResults by mutableStateOf<List<SpatialAbModeResult>>(emptyList())

        var diagnostics by mutableStateOf(
            SpatialAudioDiagnostics(
                activeMode = SpatialAudioMode.NATURAL,
                activeRoute = SpatialOutputRoute.UNKNOWN,
                routeDetectionSource = "Undetermined (awaiting active playback route)",
                nativeLibraryLoaded = true,
                nativeHandleReady = true,
                processorInitialized = true,
                processorConfigured = true,
                receivingPcm = false,
                dspBypassed = true,
                hasMeasuredHrir = false,
                hrirDatasetStatus = HrirDatasetStatus.NOT_BUNDLED,
                totalFramesProcessed = 0L,
                activeSampleRateHz = 48000,
                inputChannelCount = 2,
                activeEncodingLabel = "PCM 16-bit Signed",
                usingNativeDsp = true,
                nativeCallCount = 0L
            )
        )

        composeRule.setContent {
            MinimalTheme {
                Box(modifier = Modifier.width(360.dp).height(780.dp)) {
                    SpatialAudioScreen(
                        config = config,
                        outputRoute = route,
                        nativeEngineActive = true,
                        onBack = {},
                        onToggleEnabled = {
                            config = config.copy(enabled = it)
                            diagnostics = diagnostics.copy(dspBypassed = !it)
                        },
                        onSelectMode = { m ->
                            config = config.copy(mode = m)
                            diagnostics = diagnostics.copy(activeMode = m)
                        },
                        onSpatialIntensityChange = { config = config.copy(spatialIntensity = it) },
                        onBassEnhancementChange = { config = config.copy(bassEnhancement = it) },
                        onResetToDefault = {
                            config = SpatialAudioConfig.DEFAULT.copy(enabled = config.enabled, mode = config.mode)
                        },
                        diagnostics = diagnostics,
                        abResults = abResults,
                        isRunningAbTest = false,
                        onRunAbSelfTest = {
                            abClicks++
                            abResults = listOf(
                                SpatialAbModeResult("Original (Bypass)", -11.9f, -4.3f, -12.1f, -25.8f, 0.21f, 0.92f, 0.0f, -12f, -14f, -23f, -180f, 12L, 12288, true),
                                SpatialAbModeResult("Deep Space", -11.5f, -2.7f, -12.2f, -20.2f, 0.40f, 0.73f, -0.0f, -12f, -14f, -24f, -8.2f, 59L, 12288, true)
                            )
                        }
                    )
                }
            }
        }

        // Strict checks: no Dolby/Atmos, no Quick Presets, no old 3-mode entries, no removed sliders
        composeRule.onNodeWithText("Dolby", substring = true, ignoreCase = true).assertDoesNotExist()
        composeRule.onNodeWithText("Atmos", substring = true, ignoreCase = true).assertDoesNotExist()
        composeRule.onNodeWithText("Quick Presets", substring = true, ignoreCase = true).assertDoesNotExist()
        composeRule.onNodeWithText("3D Surround", substring = true).assertDoesNotExist()
        composeRule.onNodeWithText("Immersive Cinema", substring = true).assertDoesNotExist()
        composeRule.onNodeWithText("Surround Depth", substring = true).assertDoesNotExist()
        composeRule.onNodeWithText("Front / Rear Position", substring = true).assertDoesNotExist()
        composeRule.onNodeWithText("Room Size", substring = true).assertDoesNotExist()
        composeRule.onNodeWithText("Early Reflection", substring = true).assertDoesNotExist()
        composeRule.onNodeWithText("Crossfeed", substring = true).assertDoesNotExist()

        // Initial honest status
        composeRule.onNodeWithText("Unknown / System Output", substring = true).assertIsDisplayed()
        composeRule.onNodeWithText("Approximate Parametric HRTF").assertIsDisplayed()

        // Enable Master switch — must NOT claim "Native DSP Active" when 0 frames processed
        composeRule.onNodeWithTag("spatial_audio_master_switch").assertIsOff().performClick()
        composeRule.waitForIdle()
        assertTrue(config.enabled)
        composeRule.onNodeWithText("Native DSP Active", substring = true).assertDoesNotExist()

        // Simulate live Built-in Speaker playback -> Speaker-Optimized Spatial Processing + 58 Hz HPF
        composeRule.runOnUiThread {
            route = SpatialOutputRoute.BUILT_IN_SPEAKER
            diagnostics = diagnostics.copy(
                activeRoute = SpatialOutputRoute.BUILT_IN_SPEAKER,
                routeDetectionSource = "Active Playback Session (AudioPlaybackConfiguration)",
                receivingPcm = true,
                totalFramesProcessed = 96_000L,
                nativeCallCount = 375L,
                lastProcessingLatencyUs = 48L
            )
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Native DSP Active • Natural").assertIsDisplayed()
        composeRule.onNodeWithText("Speaker-Optimized Spatial Processing").assertIsDisplayed()
        composeRule.onNodeWithText("58 Hz", substring = true).assertIsDisplayed()

        // Verify all 5 English-only modes and their exact English introductions
        SpatialAudioMode.entries.forEach { mode ->
            composeRule.onNodeWithTag("spatial_mode_${mode.name.lowercase()}")
                .performScrollTo()
                .assertIsDisplayed()
            composeRule.onNodeWithText(mode.introduction).assertIsDisplayed()
        }

        // Adjust BOTH circular rotary knobs via semantics SetProgress action
        composeRule.onNodeWithTag("spatial_knob_intensity")
            .performScrollTo()
            .assertIsDisplayed()
            .assertIsEnabled()
            .performSemanticsAction(SemanticsActions.SetProgress) { it(0.85f) }
        composeRule.onNodeWithTag("spatial_knob_bass")
            .performScrollTo()
            .assertIsDisplayed()
            .assertIsEnabled()
            .performSemanticsAction(SemanticsActions.SetProgress) { it(0.60f) }
        composeRule.waitForIdle()

        assertEquals(0.85f, config.spatialIntensity, 1e-3f)
        assertEquals(0.60f, config.bassEnhancement, 1e-3f)
        composeRule.onNodeWithText("85%").assertIsDisplayed()
        composeRule.onNodeWithText("60%").assertIsDisplayed()

        // Switching to Deep Space preserves Spatial Intensity (85%) and Bass Enhancement (60%)!
        composeRule.onNodeWithTag("spatial_mode_deep_space").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals(SpatialAudioMode.DEEP_SPACE, config.mode)
        assertEquals(0.85f, config.spatialIntensity, 1e-3f)
        assertEquals(0.60f, config.bassEnhancement, 1e-3f)

        // Diagnostics & A/B runner
        composeRule.onNodeWithTag("spatial_audio_diagnostics_card").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("spatial_audio_ab_test_button").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals(1, abClicks)
        composeRule.onNodeWithTag("spatial_audio_ab_results_card").performScrollTo().assertIsDisplayed()

        // Turning Master OFF disables both rotary knobs cleanly
        composeRule.onNodeWithTag("spatial_audio_master_switch").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("spatial_knob_intensity").performScrollTo().assertIsNotEnabled()
        composeRule.onNodeWithTag("spatial_knob_bass").performScrollTo().assertIsNotEnabled()
    }
}
