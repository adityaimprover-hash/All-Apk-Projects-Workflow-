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
    fun spatialAudioScreenV32_replacesNaturalWith3DSurround_preservesTwoRotaryKnobs_andModeSwitchRetainsValues() {
        var config by mutableStateOf(SpatialAudioConfig.DEFAULT)
        var route by mutableStateOf(SpatialOutputRoute.UNKNOWN)
        var abClicks = 0
        var abResults by mutableStateOf<List<SpatialAbModeResult>>(emptyList())

        var diagnostics by mutableStateOf(
            SpatialAudioDiagnostics(
                activeMode = SpatialAudioMode.WIDE_STEREO,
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
                                SpatialAbModeResult("3D Surround", -11.7f, -3.7f, -12.2f, -21.4f, 0.35f, 0.78f, -0.1f, -11f, -15f, -24f, -7.2f, 55L, 12288, true)
                            )
                        }
                    )
                }
            }
        }

        // Strict V32 removals: Natural, Quick Presets, Dolby/Atmos, removed sliders must NOT exist
        composeRule.onNodeWithText("Natural", ignoreCase = true).assertDoesNotExist()
        composeRule.onNodeWithText("Quick Presets", substring = true, ignoreCase = true).assertDoesNotExist()
        composeRule.onNodeWithText("Dolby", substring = true, ignoreCase = true).assertDoesNotExist()
        composeRule.onNodeWithText("Immersive Cinema", substring = true).assertDoesNotExist()
        composeRule.onNodeWithText("Surround Depth", substring = true).assertDoesNotExist()
        composeRule.onNodeWithText("Crossfeed", substring = true).assertDoesNotExist()

        // Enable Master switch
        composeRule.onNodeWithTag("spatial_audio_master_switch").assertIsOff().performClick()
        composeRule.waitForIdle()
        assertTrue(config.enabled)

        // Simulate Built-in Speaker live playback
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
        composeRule.onNodeWithText("Native DSP Active • Wide Stereo").assertIsDisplayed()
        composeRule.onNodeWithText("Speaker-Optimized Spatial Processing").assertIsDisplayed()

        // Verify exact 5 V32 modes & English-only introductions
        SpatialAudioMode.entries.forEach { mode ->
            composeRule.onNodeWithTag("spatial_mode_${mode.name.lowercase()}").performScrollTo().assertIsDisplayed()
            composeRule.onNodeWithText(mode.introduction).assertIsDisplayed()
        }

        // Verify untouched Circular Rotary Knobs defaults (65% and 30%) and real-time adjustments
        composeRule.onNodeWithTag("spatial_knob_intensity").performScrollTo().assertIsDisplayed().assertIsEnabled()
        composeRule.onNodeWithText("65%").assertIsDisplayed()
        composeRule.onNodeWithText("30%").assertIsDisplayed()

        composeRule.onNodeWithTag("spatial_knob_intensity").performSemanticsAction(SemanticsActions.SetProgress) { it(0.85f) }
        composeRule.onNodeWithTag("spatial_knob_bass").performScrollTo().performSemanticsAction(SemanticsActions.SetProgress) { it(0.60f) }
        composeRule.waitForIdle()
        assertEquals(0.85f, config.spatialIntensity, 1e-3f)
        assertEquals(0.60f, config.bassEnhancement, 1e-3f)

        // Switching to 3D Surround and Deep Space preserves both rotary knob values!
        composeRule.onNodeWithTag("spatial_mode_surround_3d").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals(SpatialAudioMode.SURROUND_3D, config.mode)
        assertEquals(0.85f, config.spatialIntensity, 1e-3f)
        assertEquals(0.60f, config.bassEnhancement, 1e-3f)

        composeRule.onNodeWithTag("spatial_mode_deep_space").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals(SpatialAudioMode.DEEP_SPACE, config.mode)
        assertEquals(0.85f, config.spatialIntensity, 1e-3f)
        assertEquals(0.60f, config.bassEnhancement, 1e-3f)

        // A/B verification runner
        composeRule.onNodeWithTag("spatial_audio_ab_test_button").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals(1, abClicks)
        composeRule.onNodeWithTag("spatial_audio_ab_results_card").performScrollTo().assertIsDisplayed()

        // Master OFF disables both knobs cleanly
        composeRule.onNodeWithTag("spatial_audio_master_switch").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("spatial_knob_intensity").performScrollTo().assertIsNotEnabled()
        composeRule.onNodeWithTag("spatial_knob_bass").performScrollTo().assertIsNotEnabled()
    }
}
