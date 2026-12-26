package com.offline.musicplayer.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.offline.musicplayer.ui.motion.Motion3DExpandablePanel
import com.offline.musicplayer.ui.motion.Motion3DSwitch
import com.offline.musicplayer.ui.motion.MotionEntranceRegistry
import com.offline.musicplayer.ui.motion.PredictiveBack3DContainer
import com.offline.musicplayer.ui.motion.ProvideMotionConfig
import com.offline.musicplayer.ui.motion.backgroundDepthRecession
import com.offline.musicplayer.ui.motion.depth3DCardEntrance
import com.offline.musicplayer.ui.theme.MinimalTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

/**
 * Verifies V33's core Compose performance guarantee: draw-phase animations (entrance,
 * predictive back, background depth recession, 3D switches, expandable panels) must NOT
 * repeatedly recompose child screen/card trees on every animation frame.
 */
class MotionPerformanceRecompositionTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun predictiveBack3DContainer_entranceDoesNotRecomposeScreenContentPerFrame() {
        val contentRecompositions = AtomicInteger(0)

        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            ProvideMotionConfig(forceReducedMotion = false) {
                MinimalTheme {
                    PredictiveBack3DContainer(onBack = {}) {
                        SideEffect { contentRecompositions.incrementAndGet() }
                        Box(modifier = Modifier.fillMaxSize()) {
                            Text("Screen Body", modifier = Modifier.testTag("perf_screen_body"))
                        }
                    }
                }
            }
        }

        // Step across the full 360ms entrance animation in 16ms frame increments
        for (step in 0 until 26) {
            composeRule.mainClock.advanceTimeBy(16L)
        }
        composeRule.waitForIdle()

        assertEquals(
            "PredictiveBack3DContainer must run entrance in graphicsLayer with 0 extra content recompositions",
            1,
            contentRecompositions.get()
        )
    }

    @Test
    fun depth3DCardEntrance_andBackgroundRecession_doNotRecomposeChildrenPerFrame() {
        MotionEntranceRegistry.clear()
        val cardRecompositions = AtomicInteger(0)
        val homeRecompositions = AtomicInteger(0)
        var receded by mutableStateOf(false)

        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            ProvideMotionConfig(forceReducedMotion = false) {
                MinimalTheme {
                    Box(modifier = Modifier.fillMaxSize().backgroundDepthRecession(isReceded = receded)) {
                        SideEffect { homeRecompositions.incrementAndGet() }
                        Box(
                            modifier = Modifier
                                .size(120.dp)
                                .depth3DCardEntrance(key = "perf_test_card", staggerIndex = 0)
                        ) {
                            SideEffect { cardRecompositions.incrementAndGet() }
                            Text("Card")
                        }
                    }
                }
            }
        }

        // Advance through card entrance animation
        for (step in 0 until 24) {
            composeRule.mainClock.advanceTimeBy(16L)
        }
        composeRule.waitForIdle()
        assertEquals("depth3DCardEntrance must not recompose card per frame", 1, cardRecompositions.get())
        assertTrue("MotionEntranceRegistry must record completed entrance", MotionEntranceRegistry.hasEntered("perf_test_card"))

        // Trigger backgroundDepthRecession transition and advance 24 frames
        receded = true
        for (step in 0 until 24) {
            composeRule.mainClock.advanceTimeBy(16L)
        }
        composeRule.waitForIdle()
        assertTrue(
            "backgroundDepthRecession must animate in graphicsLayer without per-frame recompositions (count=${homeRecompositions.get()})",
            homeRecompositions.get() <= 2
        )
    }

    @Test
    fun motion3DSwitch_andExpandablePanel_doNotRecomposeContentPerAnimationFrame() {
        var checked by mutableStateOf(false)
        val panelContentRecompositions = AtomicInteger(0)

        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            ProvideMotionConfig(forceReducedMotion = false) {
                MinimalTheme {
                    Column {
                        Motion3DSwitch(
                            checked = checked,
                            onCheckedChange = { checked = it },
                            modifier = Modifier.testTag("perf_switch")
                        )
                        Motion3DExpandablePanel(visible = checked) {
                            SideEffect { panelContentRecompositions.incrementAndGet() }
                            Text("Panel Content")
                        }
                    }
                }
            }
        }

        composeRule.onNodeWithTag("perf_switch").performClick()
        for (step in 0 until 26) {
            composeRule.mainClock.advanceTimeBy(16L)
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("perf_switch").assertIsOn()
        assertTrue(
            "Motion3DExpandablePanel must not recompose inner controls across all 26 animation frames (count=${panelContentRecompositions.get()})",
            panelContentRecompositions.get() <= 2
        )
    }
}
