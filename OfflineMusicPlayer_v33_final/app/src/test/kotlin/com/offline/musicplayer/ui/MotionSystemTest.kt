package com.offline.musicplayer.ui

import com.offline.musicplayer.ui.motion.Motion3DMath
import com.offline.musicplayer.ui.motion.MotionEntranceRegistry
import com.offline.musicplayer.ui.motion.MotionSpecs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MotionSystemTest {

    @Test
    fun pressTilt3D_producesDirectionalAnglesWhenPressed_andFlattensOnReleaseOrReducedMotion() {
        val rest = Motion3DMath.computePressTilt(normX = 0.9f, normY = -0.8f, pressed = false)
        assertEquals(0f, rest.rotationX, 1e-6f)
        assertEquals(0f, rest.rotationY, 1e-6f)
        assertEquals(1f, rest.scale, 1e-6f)

        val topRight = Motion3DMath.computePressTilt(normX = 1f, normY = -1f, pressed = true, maxAngleDeg = 6f, pressedScale = 0.96f)
        assertEquals(6f, topRight.rotationX, 1e-4f)
        assertEquals(6f, topRight.rotationY, 1e-4f)
        assertEquals(0.96f, topRight.scale, 1e-4f)

        val bottomLeft = Motion3DMath.computePressTilt(normX = -1f, normY = 1f, pressed = true, maxAngleDeg = 6f, pressedScale = 0.96f)
        assertEquals(-6f, bottomLeft.rotationX, 1e-4f)
        assertEquals(-6f, bottomLeft.rotationY, 1e-4f)

        val reduced = Motion3DMath.computePressTilt(normX = 1f, normY = -1f, pressed = true, reducedMotion = true)
        assertEquals(0f, reduced.rotationX, 1e-6f)
        assertEquals(0f, reduced.rotationY, 1e-6f)
        assertTrue(reduced.scale in 0.97f..0.995f)
    }

    @Test
    fun zeroAllocScalarHelpers_matchStructuredTransformOutputsExactly() {
        for (reduced in listOf(false, true)) {
            for (offset in listOf(-1.2f, -0.5f, 0f, 0.5f, 1.0f)) {
                val cf = Motion3DMath.computeCoverFlowTransform(offset, reduced)
                assertEquals(cf.scale, Motion3DMath.coverFlowScale(offset, reduced), 1e-6f)
                assertEquals(cf.rotationY, Motion3DMath.coverFlowRotationY(offset, reduced), 1e-6f)
                assertEquals(cf.alpha, Motion3DMath.coverFlowAlpha(offset), 1e-6f)
                assertEquals(cf.translationXFraction, Motion3DMath.coverFlowTxFraction(offset, reduced), 1e-6f)
                assertEquals(cf.innerParallaxFraction, Motion3DMath.coverFlowInnerParallax(offset, reduced), 1e-6f)
                assertEquals(cf.elevationDp, Motion3DMath.coverFlowElevationDp(offset), 1e-6f)
            }
            for (p in listOf(0f, 0.25f, 0.7f, 1f)) {
                for (left in listOf(true, false)) {
                    val pb = Motion3DMath.computePredictiveBackTransform(p, left, reduced)
                    assertEquals(pb.scale, Motion3DMath.predictiveBackScale(p, reduced), 1e-6f)
                    assertEquals(pb.rotationY, Motion3DMath.predictiveBackRotationY(p, left, reduced), 1e-6f)
                    assertEquals(pb.translationXFraction, Motion3DMath.predictiveBackTxFraction(p, left, reduced), 1e-6f)
                    assertEquals(pb.cornerRadiusDp, Motion3DMath.predictiveBackCornerDp(p, reduced), 1e-6f)
                    assertEquals(pb.alpha, Motion3DMath.predictiveBackAlpha(p, reduced), 1e-6f)
                    assertEquals(pb.shadowElevationDp, Motion3DMath.predictiveBackShadowDp(p, reduced), 1e-6f)
                }
            }
        }
    }

    @Test
    fun motionEntranceRegistry_marksKeysOnceAndBoundsMemory() {
        MotionEntranceRegistry.clear()
        assertFalse(MotionEntranceRegistry.hasEntered("card_a"))
        MotionEntranceRegistry.markEntered("card_a")
        assertTrue(MotionEntranceRegistry.hasEntered("card_a"))

        // Evict oldest keys cleanly beyond bounded LRU capacity (128)
        for (i in 0 until 200) {
            MotionEntranceRegistry.markEntered("bulk_$i")
        }
        assertFalse("Oldest entry should be evicted by bounded LRU cache", MotionEntranceRegistry.hasEntered("card_a"))
        assertTrue("Most recent entry should remain cached", MotionEntranceRegistry.hasEntered("bulk_199"))
        MotionEntranceRegistry.clear()
    }

    @Test
    fun scrollHeaderParallaxAndBackgroundRecession_behaveSmoothlyAndHonorReducedMotion() {
        val expanded = Motion3DMath.computeScrollHeaderParallax(collapseFraction = 0f)
        val collapsed = Motion3DMath.computeScrollHeaderParallax(collapseFraction = 1f)
        assertEquals(1f, expanded.scale, 1e-6f)
        assertEquals(0f, expanded.rotationX, 1e-6f)
        assertTrue(collapsed.scale < expanded.scale)
        assertTrue(collapsed.rotationX < -5f)
        assertTrue(collapsed.translationYDp < 0f)

        val reducedCollapsed = Motion3DMath.computeScrollHeaderParallax(collapseFraction = 1f, reducedMotion = true)
        assertEquals(0f, reducedCollapsed.rotationX, 1e-6f)
        assertEquals(0f, reducedCollapsed.translationYDp, 1e-6f)

        val fg = Motion3DMath.computeBackgroundRecession(isReceded = false)
        val bg = Motion3DMath.computeBackgroundRecession(isReceded = true)
        val bgReduced = Motion3DMath.computeBackgroundRecession(isReceded = true, reducedMotion = true)
        assertEquals(1f, fg.scale, 1e-6f)
        assertTrue(bg.scale < 0.96f && bg.rotationY < -1f)
        assertEquals(0f, bgReduced.rotationY, 1e-6f)
    }

    @Test
    fun motionTimingTiers_remainWithinResponsiveFlagshipRanges() {
        assertTrue(MotionSpecs.MICRO_MS in 120..220)
        assertTrue(MotionSpecs.BUTTON_MS in 150..250)
        assertTrue(MotionSpecs.TOGGLE_MS in 180..300)
        assertTrue(MotionSpecs.CARD_MS in 250..400)
        assertTrue(MotionSpecs.SCREEN_MS in 300..500)
        assertTrue(MotionSpecs.PLAYER_SHEET_MS in 300..500)
        assertTrue(MotionSpecs.REDUCED_MS <= 150)
    }
}
