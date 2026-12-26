package com.offline.musicplayer.ui

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.test.core.app.ApplicationProvider
import com.offline.musicplayer.core.audio.effects.SoundEffectType
import com.offline.musicplayer.core.audio.effects.SoundEffectsBridge
import com.offline.musicplayer.core.audio.effects.SoundEffectsConfig
import com.offline.musicplayer.core.audio.effects.SoundEffectsEngine
import com.offline.musicplayer.core.audio.spatial.SpatialAudioBridge
import com.offline.musicplayer.core.audio.spatial.SpatialAudioConfig
import com.offline.musicplayer.core.audio.spatial.SpatialAudioMode
import com.offline.musicplayer.ui.screens.SettingsScreen
import com.offline.musicplayer.ui.screens.SoundEffectsScreen
import com.offline.musicplayer.ui.theme.MinimalTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

class SoundEffectsIntegrationTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private lateinit var appContext: Context
    private lateinit var sfxEngine: SoundEffectsEngine

    @Before
    fun setUp() {
        appContext = ApplicationProvider.getApplicationContext()
        SpatialAudioBridge.initialize(appContext)
        SoundEffectsBridge.initialize(appContext)
        SpatialAudioBridge.updateConfig(SpatialAudioConfig.DEFAULT)
        SoundEffectsBridge.updateConfig(SoundEffectsConfig.DEFAULT)
        sfxEngine = SoundEffectsEngine(appContext)
    }

    @Test
    fun settingsNavigation_persistenceAcrossReload_andSpatialCoexistence_workEndToEnd() {
        SpatialAudioBridge.updateConfig(
            SpatialAudioConfig.forMode(SpatialAudioMode.CINEMA, enabled = true, spatialIntensity = 0.80f, bassEnhancement = 0.65f)
        )

        composeRule.setContent {
            MinimalTheme {
                val nav = rememberNavController()
                val cfg by sfxEngine.config.collectAsStateWithLifecycle()
                val diag by sfxEngine.diagnostics.collectAsStateWithLifecycle()
                val spatialCfg by SpatialAudioBridge.config.collectAsStateWithLifecycle()

                NavHost(navController = nav, startDestination = "settings") {
                    composable("settings") {
                        SettingsScreen(
                            isScanning = false,
                            onBack = {},
                            onRescanLibrary = {},
                            onAddCustomFolder = {},
                            onOpenDecoderDiagnostics = {},
                            onOpenSpatialAudio = {},
                            onOpenSoundEffects = { nav.navigate("settings/sound_effects") }
                        )
                    }
                    composable("settings/sound_effects") {
                        SoundEffectsScreen(
                            config = cfg,
                            spatialConfig = spatialCfg,
                            diagnostics = diag,
                            onBack = { nav.popBackStack() },
                            onMasterEnabledChange = sfxEngine::setMasterEnabled,
                            onAbBypassDryChange = sfxEngine::setAbBypassDry,
                            onConcertHallEnabledChange = sfxEngine::setConcertHallEnabled,
                            onConcertHallIntensityChange = sfxEngine::setConcertHallIntensity,
                            onConcertHallDecayChange = sfxEngine::setConcertHallDecay,
                            onConcertHallRoomSizeChange = sfxEngine::setConcertHallRoomSize,
                            onConcertHallWetMixChange = sfxEngine::setConcertHallWetMix,
                            onStudioRoomEnabledChange = sfxEngine::setStudioRoomEnabled,
                            onStudioRoomIntensityChange = sfxEngine::setStudioRoomIntensity,
                            onStudioRoomAmbienceChange = sfxEngine::setStudioRoomAmbience,
                            onLargeRoomEnabledChange = sfxEngine::setLargeRoomEnabled,
                            onLargeRoomIntensityChange = sfxEngine::setLargeRoomIntensity,
                            onLargeRoomDimensionsChange = sfxEngine::setLargeRoomDimensions,
                            onLargeRoomDecayChange = sfxEngine::setLargeRoomDecay,
                            onTubeAmpEnabledChange = sfxEngine::setTubeAmpEnabled,
                            onTubeAmpIntensityChange = sfxEngine::setTubeAmpIntensity,
                            onTubeAmpWarmthChange = sfxEngine::setTubeAmpWarmth,
                            onClarityEnabledChange = sfxEngine::setClarityEnabled,
                            onClarityIntensityChange = sfxEngine::setClarityIntensity,
                            onClarityPresenceChange = sfxEngine::setClarityPresence,
                            onBassBoostEnabledChange = sfxEngine::setBassBoostEnabled,
                            onBassBoostIntensityChange = sfxEngine::setBassBoostIntensity,
                            onBassBoostDepthChange = sfxEngine::setBassBoostDepth,
                            onVirtualSurroundEnabledChange = sfxEngine::setVirtualSurroundEnabled,
                            onVirtualSurroundIntensityChange = sfxEngine::setVirtualSurroundIntensity,
                            onVirtualSurroundWidthChange = sfxEngine::setVirtualSurroundWidth,
                            onResetEffect = sfxEngine::resetEffect,
                            onResetAll = sfxEngine::resetAll
                        )
                    }
                }
            }
        }

        // 1. Open Sound Effects screen from Settings
        composeRule.onNodeWithText("Sound Effects").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("sound_effects_top_bar").assertIsDisplayed()

        // 2. Enable Master + Concert Hall + Tube Amp + Bass Boost & adjust parameters
        composeRule.onNodeWithTag("sound_effects_master_switch").performClick()
        composeRule.onNodeWithTag("sound_effects_master_switch").assertIsOn()
        composeRule.onNodeWithTag("sfx_switch_concert_hall").performScrollTo().performClick()
        composeRule.onNodeWithTag("sfx_switch_tube_amp").performScrollTo().performClick()
        composeRule.onNodeWithTag("sfx_switch_bass_boost").performScrollTo().performClick()
        composeRule.runOnUiThread {
            sfxEngine.setConcertHallDecay(0.88f)
            sfxEngine.setTubeAmpIntensity(0.77f)
            sfxEngine.setBassBoostDepth(0.82f)
        }
        composeRule.waitForIdle()

        // 3. Verify live Spatial Audio co-existence diagnostic card is displayed
        composeRule.onNodeWithTag("sfx_spatial_compat_card").performScrollTo().assertIsDisplayed()

        // 4. Verify live A/B Dry/Wet preserves individual effect selections
        composeRule.onNodeWithTag("sfx_ab_dry_chip").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertTrue(sfxEngine.config.value.abBypassDry)
        assertTrue(sfxEngine.config.value.concertHallEnabled)
        composeRule.onNodeWithTag("sfx_ab_wet_chip").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertFalse(sfxEngine.config.value.abBypassDry)

        // 5. Verify SharedPreferences persistence across fresh reload
        val reloaded = SoundEffectsBridge.reloadFromStorage(appContext)
        assertTrue(reloaded.masterEnabled)
        assertTrue(reloaded.concertHallEnabled)
        assertTrue(reloaded.tubeAmpEnabled)
        assertTrue(reloaded.bassBoostEnabled)
        assertEquals(0.88f, reloaded.concertHallDecay, 1e-3f)
        assertEquals(0.77f, reloaded.tubeAmpIntensity, 1e-3f)
        assertEquals(0.82f, reloaded.bassBoostDepth, 1e-3f)

        // 6. Real Activity recreation (configuration change) preserves persisted state
        composeRule.activityRule.scenario.recreate()
        val afterRecreate = SoundEffectsBridge.reloadFromStorage(appContext)
        assertTrue(afterRecreate.masterEnabled)
        assertTrue(afterRecreate.concertHallEnabled)
        assertEquals(0.88f, afterRecreate.concertHallDecay, 1e-3f)

        // 7. Reset single effect & Reset All
        sfxEngine.resetEffect(SoundEffectType.CONCERT_HALL)
        assertFalse(sfxEngine.config.value.concertHallEnabled)
        assertTrue(sfxEngine.config.value.tubeAmpEnabled)
        sfxEngine.resetAll()
        assertTrue(sfxEngine.config.value.activeEffects.isEmpty())
    }
}
