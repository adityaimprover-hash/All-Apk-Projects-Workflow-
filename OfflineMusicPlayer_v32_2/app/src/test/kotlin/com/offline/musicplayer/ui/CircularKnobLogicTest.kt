package com.offline.musicplayer.ui

import com.offline.musicplayer.ui.components.CircularKnobMath
import org.junit.Assert.assertEquals
import org.junit.Test

class CircularKnobLogicTest {

    @Test
    fun valueToSweepAndAngle_coverExact270DegreeArc() {
        assertEquals(0f, CircularKnobMath.valueToSweepDegrees(0f), 1e-4f)
        assertEquals(135f, CircularKnobMath.valueToSweepDegrees(0.5f), 1e-4f)
        assertEquals(270f, CircularKnobMath.valueToSweepDegrees(1f), 1e-4f)

        assertEquals(135f, CircularKnobMath.valueToPointerAngleDeg(0f), 1e-4f)
        assertEquals(270f, CircularKnobMath.valueToPointerAngleDeg(0.5f), 1e-4f)
        assertEquals(405f, CircularKnobMath.valueToPointerAngleDeg(1f), 1e-4f)
    }

    @Test
    fun pointToNormalizedValue_mapsCompassDirectionsAndDeadZoneCleanly() {
        // Bottom-left (135 deg: dx = -1, dy = +1) -> 0%
        assertEquals(0.0f, CircularKnobMath.pointToNormalizedValue(-100f, 100f), 1e-3f)
        // Top (270 deg: dx = 0, dy = -1) -> 50%
        assertEquals(0.5f, CircularKnobMath.pointToNormalizedValue(0f, -100f), 1e-3f)
        // Bottom-right (45 deg: dx = +1, dy = +1) -> 100%
        assertEquals(1.0f, CircularKnobMath.pointToNormalizedValue(100f, 100f), 1e-3f)
        // Dead-zone right of bottom center -> snaps to 100%
        assertEquals(1.0f, CircularKnobMath.pointToNormalizedValue(10f, 100f), 1e-3f)
        // Dead-zone left of bottom center -> snaps to 0%
        assertEquals(0.0f, CircularKnobMath.pointToNormalizedValue(-10f, 100f), 1e-3f)
    }

    @Test
    fun formatPercent_clampsOutOfRangeValues() {
        assertEquals("0%", CircularKnobMath.formatPercent(-0.25f))
        assertEquals("65%", CircularKnobMath.formatPercent(0.65f))
        assertEquals("100%", CircularKnobMath.formatPercent(1.4f))
    }
}
