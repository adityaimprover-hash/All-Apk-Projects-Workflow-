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
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import com.offline.musicplayer.core.audio.effects.SoundEffectAbResult
import com.offline.musicplayer.core.audio.effects.SoundEffectType
import com.offline.musicplayer.core.audio.effects.SoundEffectsCompatibilityAnalyzer
import com.offline.musicplayer.core.audio.effects.SoundEffectsConfig
import com.offline.musicplayer.core.audio.effects.SoundEffectsDiagnostics
import com.offline.musicplayer.core.audio.spatial.SpatialAudioConfig
import com.offline.musicplayer.core.audio.spatial.SpatialAudioMode
import com.offline.musicplayer.ui.screens.SoundEffectsScreen
import com.offline.musicplayer.ui.theme.MinimalTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class SoundEffectsScreenTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun soundEffectsScreenV32_showsExactlyFiveEffects_excludesRemovedEffects_andSupportsAbAndResets() {
        var config by mutableStateOf(SoundEffectsConfig.DEFAULT)
        val spatialConfig = SpatialAudioConfig.forMode(SpatialAudioMode.CINEMA, enabled = true, spatialIntensity = 0.80f, bassEnhancement = 0.65f)
        var abClicks = 0
        var abResults by mutableStateOf<List<SoundEffectAbResult>>(emptyList())

        composeRule.setContent {
            MinimalTheme {
                val diag = SoundEffectsDiagnostics(
                    nativeLibraryLoaded = true, nativeHandleReady = true,
                    processorInitialized = true, processorConfigured = true,
                    receivingPcm = true, effectivelyBypassed = !config.isEffectivelyProcessing,
                    totalFramesProcessed = 48_000L, activeSampleRateHz = 48000,
                    inputChannelCount = 2, activeEncodingLabel = "PCM 16-bit Signed",
                    usingNativeDsp = true, nativeCallCount = 188L,
                    spatialAudioCoActive = spatialConfig.enabled,
                    compatibilityAdvisories = SoundEffectsCompatibilityAnalyzer.analyze(config, spatialConfig)
                )
                Box(modifier = Modifier.width(360.dp).height(780.dp)) {
                    SoundEffectsScreen(
                        config = config,
                        spatialConfig = spatialConfig,
                        diagnostics = diag,
                        onBack = {},
                        onMasterEnabledChange = { config = config.copy(masterEnabled = it, abBypassDry = false) },
                        onAbBypassDryChange = { config = config.copy(abBypassDry = it) },
                        onConcertHallEnabledChange = { config = config.copy(concertHallEnabled = it) },
                        onConcertHallIntensityChange = { config = config.copy(concertHallIntensity = it) },
                        onConcertHallDecayChange = { config = config.copy(concertHallDecay = it) },
                        onConcertHallRoomSizeChange = { config = config.copy(concertHallRoomSize = it) },
                        onConcertHallWetMixChange = { config = config.copy(concertHallWetMix = it) },
                        onStudioRoomEnabledChange = { config = config.copy(studioRoomEnabled = it) },
                        onStudioRoomIntensityChange = { config = config.copy(studioRoomIntensity = it) },
                        onStudioRoomAmbienceChange = { config = config.copy(studioRoomAmbience = it) },
                        onTubeAmpEnabledChange = { config = config.copy(tubeAmpEnabled = it) },
                        onTubeAmpIntensityChange = { config = config.copy(tubeAmpIntensity = it) },
                        onTubeAmpWarmthChange = { config = config.copy(tubeAmpWarmth = it) },
                        onClarityEnabledChange = { config = config.copy(clarityEnabled = it) },
                        onClarityIntensityChange = { config = config.copy(clarityIntensity = it) },
                        onClarityPresenceChange = { config = config.copy(clarityPresence = it) },
                        onBassBoostEnabledChange = { config = config.copy(bassBoostEnabled = it) },
                        onBassBoostIntensityChange = { config = config.copy(bassBoostIntensity = it) },
                        onBassBoostDepthChange = { config = config.copy(bassBoostDepth = it) },
                        onResetEffect = { config = config.resetEffect(it) },
                        onResetAll = { config = SoundEffectsConfig.DEFAULT.copy(masterEnabled = config.masterEnabled) },
                        abResults = abResults,
                        isRunningAbTest = false,
                        onRunAbVerification = {
                            abClicks++
                            abResults = listOf(
                                SoundEffectAbResult("Bypass (Dry)", -11.5f, -3.2f, -180f, 0f, 0f, 12L, true),
                                SoundEffectAbResult("Tube Amp", -11.2f, -3.1f, -12.4f, 1.2f, 0.5f, 45L, true)
                            )
                        }
                    )
                }
            }
        }

        // Removed effects + Equalizer + Dolby must NOT exist
        composeRule.onNodeWithText("Large Room", substring = true, ignoreCase = true).assertDoesNotExist()
        composeRule.onNodeWithText("Virtual Surround", substring = true, ignoreCase = true).assertDoesNotExist()
        composeRule.onNodeWithText("Equalizer", substring = true, ignoreCase = true).assertDoesNotExist()
        composeRule.onNodeWithText("Dolby", substring = true, ignoreCase = true).assertDoesNotExist()

        composeRule.onNodeWithTag("sound_effects_master_switch").assertIsOff().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("sound_effects_master_switch").assertIsOn()

        // Toggle all 5 remaining effects ON
        SoundEffectType.entries.forEach { effect ->
            composeRule.onNodeWithTag("sfx_switch_${effect.name.lowercase()}").performScrollTo().assertIsDisplayed().performClick()
            composeRule.waitForIdle()
        }
        assertEquals(5, config.activeEffects.size)

        // Live A/B Dry/Wet
        composeRule.onNodeWithTag("sfx_ab_dry_chip").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertTrue(config.abBypassDry); assertEquals(5, config.activeEffects.size)
        composeRule.onNodeWithTag("sfx_ab_wet_chip").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertFalse(config.abBypassDry)

        // Compatibility & A/B verifier
        composeRule.onNodeWithTag("sfx_spatial_compat_card").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("sound_effects_ab_verify_button").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals(1, abClicks)
        composeRule.onNodeWithTag("sound_effects_ab_results_card").performScrollTo().assertIsDisplayed()

        // Reset All
        composeRule.onNodeWithTag("sound_effects_reset_all_button").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals(0, config.activeEffects.size)
        assertTrue(config.masterEnabled)
    }
}
