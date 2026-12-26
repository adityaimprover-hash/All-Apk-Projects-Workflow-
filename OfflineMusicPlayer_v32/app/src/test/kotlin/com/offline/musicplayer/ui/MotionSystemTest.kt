package com.offline.musicplayer.ui

import com.offline.musicplayer.ui.motion.Motion3DMath
import com.offline.musicplayer.ui.motion.MotionSpecs
import org.junit.Assert.assertEquals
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
    fun coverFlowTransform_centersAtZeroRotation_appliesInnerParallax_andHonorsReducedMotion() {
        val centered = Motion3DMath.computeCoverFlowTransform(signedPageOffset = 0f, reducedMotion = false)
        assertEquals(0f, centered.rotationY, 1e-5f)
        assertEquals(1f, centered.scale, 1e-5f)
        assertEquals(1f, centered.alpha, 1e-5f)
        assertEquals(0f, centered.innerParallaxFraction, 1e-5f)
        assertTrue(centered.elevationDp >= 15f)

        val rightCard = Motion3DMath.computeCoverFlowTransform(signedPageOffset = -1f, reducedMotion = false)
        val leftCard = Motion3DMath.computeCoverFlowTransform(signedPageOffset = 1f, reducedMotion = false)
        assertEquals(-rightCard.rotationY, leftCard.rotationY, 1e-5f)
        assertEquals(-rightCard.innerParallaxFraction, leftCard.innerParallaxFraction, 1e-5f)
        assertTrue(leftCard.rotationY > 10f)
        assertTrue(leftCard.scale < centered.scale)
        assertTrue(leftCard.elevationDp < centered.elevationDp)

        val reducedSide = Motion3DMath.computeCoverFlowTransform(signedPageOffset = 1f, reducedMotion = true)
        assertEquals(0f, reducedSide.rotationY, 1e-6f)
        assertEquals(0f, reducedSide.innerParallaxFraction, 1e-6f)
    }

    @Test
    fun predictiveBackTransform_respondsContinuouslyToProgressAndEdgeDirection() {
        val idle = Motion3DMath.computePredictiveBackTransform(progress = 0f, swipeFromLeftEdge = true)
        assertEquals(1f, idle.scale, 1e-6f)
        assertEquals(0f, idle.rotationY, 1e-6f)
        assertEquals(0f, idle.cornerRadiusDp, 1e-6f)

        val midLeft = Motion3DMath.computePredictiveBackTransform(progress = 0.5f, swipeFromLeftEdge = true)
        val fullLeft = Motion3DMath.computePredictiveBackTransform(progress = 1.0f, swipeFromLeftEdge = true)
        val midRight = Motion3DMath.computePredictiveBackTransform(progress = 0.5f, swipeFromLeftEdge = false)

        assertTrue(fullLeft.scale < midLeft.scale && midLeft.scale < 1f)
        assertTrue(fullLeft.cornerRadiusDp > midLeft.cornerRadiusDp)
        assertEquals(-midLeft.rotationY, midRight.rotationY, 1e-5f)
        assertEquals(-midLeft.translationXFraction, midRight.translationXFraction, 1e-5f)

        val reduced = Motion3DMath.computePredictiveBackTransform(progress = 0.8f, swipeFromLeftEdge = true, reducedMotion = true)
        assertEquals(0f, reduced.rotationY, 1e-6f)
        assertTrue(reduced.scale in 0.94f..0.99f)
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
