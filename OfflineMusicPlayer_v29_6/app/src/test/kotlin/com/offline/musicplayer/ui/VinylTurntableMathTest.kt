package com.offline.musicplayer.ui

import com.offline.musicplayer.ui.components.VinylTurntableMath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.hypot

class VinylTurntableMathTest {

    @Test
    fun fullSurfaceArtwork_coversEntireVinylDiscWithUpperRightPivot() {
        assertTrue(
            "Album artwork must cover full vinyl surface (>= 98% of disc diameter)",
            VinylTurntableMath.ARTWORK_RADIUS_FRACTION >= 0.98f
        )
        assertTrue("Tonearm pivot must be in upper-right quadrant (x > 0)", VinylTurntableMath.PIVOT_OFFSET_X_R > 0f)
        assertTrue("Tonearm pivot must be in upper-right quadrant (y < 0)", VinylTurntableMath.PIVOT_OFFSET_Y_R < 0f)
        val pivotDist = hypot(VinylTurntableMath.PIVOT_OFFSET_X_R, VinylTurntableMath.PIVOT_OFFSET_Y_R)
        assertTrue("Tonearm pivot must sit cleanly outside the vinyl rim ($pivotDist R)", pivotDist > 1.15f)
    }

    @Test
    fun stylus_alwaysRestsOnTheOuterPlayableGrooveInEveryPlaybackState() {
        val angles = listOf(
            VinylTurntableMath.computeTargetTonearmAngle(isPlaying = false, hasTrack = true, positionMs = 60_000L, durationMs = 200_000L),
            VinylTurntableMath.computeTargetTonearmAngle(isPlaying = false, hasTrack = false, positionMs = 0L, durationMs = 0L),
            VinylTurntableMath.computeTargetTonearmAngle(isPlaying = true, hasTrack = false, positionMs = 10_000L, durationMs = 200_000L),
            VinylTurntableMath.computeTargetTonearmAngle(isPlaying = true, hasTrack = true, positionMs = 0L, durationMs = 240_000L),
            VinylTurntableMath.computeTargetTonearmAngle(isPlaying = true, hasTrack = true, positionMs = 120_000L, durationMs = 240_000L),
            VinylTurntableMath.computeTargetTonearmAngle(isPlaying = true, hasTrack = true, positionMs = 240_000L, durationMs = 240_000L)
        )

        for (angle in angles) {
            assertEquals(VinylTurntableMath.STYLUS_ENGAGED_ANGLE_DEG, angle, 0.001f)
            val rFrac = VinylTurntableMath.stylusRadiusFraction(angle)
            assertTrue(
                "Stylus (r=${rFrac}R) must sit on the vinyl surface, never outside the rim",
                rFrac <= VinylTurntableMath.GROOVE_OUTER_RADIUS_FRACTION
            )
            assertTrue(
                "Stylus (r=${rFrac}R) must rest on the outer playable groove band",
                rFrac >= 0.80f && rFrac <= VinylTurntableMath.PLAYABLE_OUTER_RADIUS_FRACTION
            )
        }
    }

    @Test
    fun tonearm_keepsItsNaturalPositionWhileTheVinylRotates() {
        val atStart = VinylTurntableMath.computeTargetTonearmAngle(isPlaying = true, hasTrack = true, positionMs = 0L, durationMs = 240_000L)
        val atMid = VinylTurntableMath.computeTargetTonearmAngle(isPlaying = true, hasTrack = true, positionMs = 120_000L, durationMs = 240_000L)
        val atEnd = VinylTurntableMath.computeTargetTonearmAngle(isPlaying = true, hasTrack = true, positionMs = 240_000L, durationMs = 240_000L)
        val paused = VinylTurntableMath.computeTargetTonearmAngle(isPlaying = false, hasTrack = true, positionMs = 120_000L, durationMs = 240_000L)

        assertEquals("Tonearm must not sweep as the track progresses", atStart, atMid, 0.001f)
        assertEquals(atMid, atEnd, 0.001f)
        assertEquals("Tonearm must hold the same natural position when paused", atStart, paused, 0.001f)
    }

    @Test
    fun tonearm_armRunsDiagonallyFromTheUpperRightPivotToTheStylusOnTheRecord() {
        val angle = VinylTurntableMath.STYLUS_ENGAGED_ANGLE_DEG
        val (stylusX, stylusY) = VinylTurntableMath.stylusOffsetInRadii(angle)

        // Stylus sits in the upper-right quadrant of the record (inside the rim)
        assertTrue("Stylus must be right of the disc center", stylusX > 0f)
        assertTrue("Stylus must be above the disc center", stylusY < 0f)

        // Arm vector from the pivot to the stylus points diagonally down-left toward the spindle
        val armX = stylusX - VinylTurntableMath.PIVOT_OFFSET_X_R
        val armY = stylusY - VinylTurntableMath.PIVOT_OFFSET_Y_R
        assertTrue("Arm must extend leftwards from the pivot ($armX R)", armX < 0f)
        assertTrue("Arm must extend downwards from the pivot ($armY R)", armY > 0f)

        val armLen = hypot(armX, armY)
        assertTrue("Arm length must stay compact and realistic ($armLen R)", armLen in 0.25f..0.60f)
        assertTrue(
            "Arm must run diagonally (not vertically or horizontally) toward the vinyl",
            kotlin.math.abs(armX) > 0.35f * armLen && kotlin.math.abs(armY) > 0.35f * armLen
        )
    }
}
