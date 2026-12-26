package com.offline.musicplayer.ui

import com.offline.musicplayer.ui.motion.MotionDurations
import com.offline.musicplayer.ui.motion.MotionMath
import com.offline.musicplayer.ui.motion.MotionSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MotionSystemUnitTest {

    @Test
    fun playPausePolygonMorph_producesValidTriangleAtZero_barsAtOne_andSmoothMidpoint() {
        val (playL, playR) = MotionMath.computePlayPausePolygons(0f)
        val (midL, midR) = MotionMath.computePlayPausePolygons(0.5f)
        val (pauseL, pauseR) = MotionMath.computePlayPausePolygons(1f)

        assertEquals(8, playL.size)
        assertEquals(8, playR.size)
        assertEquals(8, pauseL.size)
        assertEquals(8, pauseR.size)

        assertEquals(playR[2], playR[4], 1e-5f)
        assertEquals(playR[3], playR[5], 1e-5f)
        assertEquals(0.50f, playR[3], 1e-5f)

        assertEquals(pauseL[1], pauseL[3], 1e-5f)
        assertEquals(pauseL[5], pauseL[7], 1e-5f)
        assertEquals(pauseR[1], pauseR[3], 1e-5f)
        assertEquals(pauseR[5], pauseR[7], 1e-5f)
        assertTrue("Pause bars must have clear center gap", pauseR[0] > pauseL[2] + 0.10f)

        for (i in 0 until 8) {
            assertEquals((playL[i] + pauseL[i]) * 0.5f, midL[i], 1e-5f)
            assertEquals((playR[i] + pauseR[i]) * 0.5f, midR[i], 1e-5f)
            assertTrue(midL[i] in 0f..1f)
            assertTrue(midR[i] in 0f..1f)
        }
    }

    @Test
    fun reducedMotionAndDurationScale_areRespectedAcrossMotionSettings() {
        val normal = MotionSettings(reducedMotion = false, animatorDurationScale = 1.0f)
        val fast = MotionSettings(reducedMotion = false, animatorDurationScale = 0.5f)
        val reduced = MotionSettings(reducedMotion = true, animatorDurationScale = 0.0f)

        assertEquals(MotionDurations.PLAYER_EXPAND, normal.duration(MotionDurations.PLAYER_EXPAND))
        assertEquals(MotionDurations.PLAYER_EXPAND / 2, fast.duration(MotionDurations.PLAYER_EXPAND))
        assertEquals(0, reduced.duration(MotionDurations.PLAYER_EXPAND))
        assertEquals(0, reduced.duration(MotionDurations.PLAY_PAUSE_MORPH))
        assertEquals(0, MotionMath.computeStaggerDelayMs(5, reducedMotion = true))
        assertEquals(
            MotionMath.MAX_STAGGER_ITEMS * MotionMath.STAGGER_STEP_MS,
            MotionMath.computeStaggerDelayMs(50, reducedMotion = false)
        )
    }
}
