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
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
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
    fun spatialAudioScreen_showsHonestProcessingIndicators_routeFilters_andControls() {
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
                            config = SpatialAudioConfig.fromModeDefaults(m, enabled = config.enabled)
                            diagnostics = diagnostics.copy(activeMode = m)
                        },
                        onSpatialIntensityChange = { config = config.copy(spatialIntensity = it, preset = null) },
                        onStereoWidthChange = { config = config.copy(stereoWidth = it, preset = null) },
                        onSurroundDepthChange = { config = config.copy(surroundDepth = it, preset = null) },
                        onFrontRearPositionChange = { config = config.copy(frontRearPosition = it, preset = null) },
                        onRoomSizeChange = { config = config.copy(roomSize = it, preset = null) },
                        onEarlyReflectionChange = { config = config.copy(earlyReflection = it, preset = null) },
                        onBassEnhancementChange = { config = config.copy(bassEnhancement = it, preset = null) },
                        onCrossfeedChange = { config = config.copy(crossfeed = it, preset = null) },
                        onSelectPreset = { p -> config = SpatialAudioConfig.fromPreset(p, enabled = config.enabled) },
                        onResetToDefault = { config = SpatialAudioConfig.fromModeDefaults(config.mode, enabled = config.enabled) },
                        diagnostics = diagnostics,
                        abResults = abResults,
                        isRunningAbTest = false,
                        onRunAbSelfTest = {
                            abClicks++
                            abResults = listOf(
                                SpatialAbModeResult("Original (Bypass)", -11.9f, -4.3f, -12.1f, -25.8f, 0.21f, 0.92f, 0.0f, -12f, -14f, -23f, -180f, 12L, 12288, true),
                                SpatialAbModeResult("Wide Stereo", -11.8f, -4.3f, -12.4f, -21.4f, 0.35f, 0.78f, -0.2f, -11f, -16f, -24f, -11.5f, 48L, 12288, true)
                            )
                        }
                    )
                }
            }
        }

        // Strict anti-Dolby branding check & initial Unknown / System Output honesty
        composeRule.onNodeWithText("Dolby", substring = true, ignoreCase = true).assertDoesNotExist()
        composeRule.onNodeWithText("Atmos", substring = true, ignoreCase = true).assertDoesNotExist()
        composeRule.onNodeWithText("Unknown / System Output", substring = true).assertIsDisplayed()
        composeRule.onNodeWithText("Approximate Parametric HRTF").assertIsDisplayed()

        // Must NOT claim "Native DSP Active" when 0 frames processed
        composeRule.onNodeWithTag("spatial_audio_master_switch").assertIsOff().performClick()
        composeRule.waitForIdle()
        assertTrue(config.enabled)
        composeRule.onNodeWithText("Native DSP Active", substring = true).assertDoesNotExist()

        // Switch to Built-in Speaker with live PCM -> shows Speaker-Optimized Spatial Processing & 58 Hz HPF
        composeRule.runOnUiThread {
            route = SpatialOutputRoute.BUILT_IN_SPEAKER
            diagnostics = diagnostics.copy(
                activeRoute = SpatialOutputRoute.BUILT_IN_SPEAKER,
                routeDetectionSource = "Active Playback Session (AudioPlaybackConfiguration)",
                receivingPcm = true,
                totalFramesProcessed = 96_000L,
                nativeCallCount = 375L,
                lastProcessingLatencyUs = 47L
            )
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Native DSP Active • Wide Stereo").assertIsDisplayed()
        composeRule.onNodeWithText("Speaker-Optimized Spatial Processing").assertIsDisplayed()
        composeRule.onNodeWithText("58 Hz", substring = true).assertIsDisplayed()

        // Switch to Wired Headphones + licensed Measured HRIR -> shows Measured HRIR Convolution
        composeRule.runOnUiThread {
            route = SpatialOutputRoute.WIRED_HEADPHONES
            diagnostics = diagnostics.copy(
                activeRoute = SpatialOutputRoute.WIRED_HEADPHONES,
                hasMeasuredHrir = true,
                hrirDatasetStatus = HrirDatasetStatus.LOADED
            )
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Measured HRIR Convolution").assertIsDisplayed()

        // Verify all 3 modes & all 8 sliders
        SpatialAudioMode.entries.forEach { mode ->
            composeRule.onNodeWithTag("spatial_mode_${mode.name.lowercase()}")
                .performScrollTo()
                .assertIsDisplayed()
                .performClick()
            composeRule.waitForIdle()
            assertEquals(mode, config.mode)
        }
        listOf(
            "spatial_slider_intensity",
            "spatial_slider_width",
            "spatial_slider_depth",
            "spatial_slider_front_rear",
            "spatial_slider_room_size",
            "spatial_slider_early_reflection",
            "spatial_slider_bass",
            "spatial_slider_crossfeed"
        ).forEach { tag ->
            composeRule.onNodeWithTag(tag).performScrollTo().assertIsDisplayed().assertIsEnabled()
        }

        // Verify Import HRIR (.omph) SAF button is displayed
        composeRule.onNodeWithTag("spatial_audio_import_hrir_button").performScrollTo().assertIsDisplayed()

        // Verify Developer Diagnostics & A/B PCM verification
        composeRule.onNodeWithTag("spatial_audio_diagnostics_card").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("spatial_audio_ab_test_button").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals(1, abClicks)
        composeRule.onNodeWithTag("spatial_audio_ab_results_card").performScrollTo().assertIsDisplayed()

        composeRule.onNodeWithTag("spatial_audio_master_switch").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("spatial_slider_intensity").performScrollTo().assertIsNotEnabled()
    }
}
