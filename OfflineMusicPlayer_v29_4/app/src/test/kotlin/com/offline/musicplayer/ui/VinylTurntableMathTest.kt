package com.offline.musicplayer.ui

import com.offline.musicplayer.ui.components.VinylTurntableMath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VinylTurntableMathTest {

    @Test
    fun tonearmAngle_parksOutsideVinylRimWhenPausedOrStopped() {
        val pausedAngle = VinylTurntableMath.computeTargetTonearmAngle(
            isPlaying = false,
            hasTrack = true,
            positionMs = 60_000L,
            durationMs = 200_000L
        )
        val stoppedAngle = VinylTurntableMath.computeTargetTonearmAngle(
            isPlaying = false,
            hasTrack = false,
            positionMs = 0L,
            durationMs = 0L
        )
        val playingNoTrack = VinylTurntableMath.computeTargetTonearmAngle(
            isPlaying = true,
            hasTrack = false,
            positionMs = 10_000L,
            durationMs = 200_000L
        )

        assertEquals(VinylTurntableMath.PARKED_ANGLE_DEG, pausedAngle, 0.001f)
        assertEquals(VinylTurntableMath.PARKED_ANGLE_DEG, stoppedAngle, 0.001f)
        assertEquals(VinylTurntableMath.PARKED_ANGLE_DEG, playingNoTrack, 0.001f)

        val parkedRadiusFraction = VinylTurntableMath.stylusRadiusFraction(pausedAngle)
        assertTrue(
            "Parked stylus must rest cleanly outside the vinyl rim (r=$parkedRadiusFraction R)",
            parkedRadiusFraction > 1.05f
        )
    }

    @Test
    fun tonearmAngle_tracksStrictlyOverPlayableBlackGroovesDuringPlayback() {
        val startAngle = VinylTurntableMath.computeTargetTonearmAngle(
            isPlaying = true,
            hasTrack = true,
            positionMs = 0L,
            durationMs = 240_000L
        )
        val midAngle = VinylTurntableMath.computeTargetTonearmAngle(
            isPlaying = true,
            hasTrack = true,
            positionMs = 120_000L,
            durationMs = 240_000L
        )
        val endAngle = VinylTurntableMath.computeTargetTonearmAngle(
            isPlaying = true,
            hasTrack = true,
            positionMs = 240_000L,
            durationMs = 240_000L
        )

        assertEquals(VinylTurntableMath.PLAYING_START_ANGLE_DEG, startAngle, 0.001f)
        assertTrue("Tonearm must advance inward monotonically", midAngle > startAngle && endAngle > midAngle)
        assertEquals(VinylTurntableMath.PLAYING_END_ANGLE_DEG, endAngle, 0.001f)

        // Check every 10% progress increment lands strictly inside the playable black groove zone
        for (pct in 0..100 step 10) {
            val angle = VinylTurntableMath.computeTargetTonearmAngle(
                isPlaying = true,
                hasTrack = true,
                positionMs = pct * 2_400L,
                durationMs = 240_000L
            )
            val rFrac = VinylTurntableMath.stylusRadiusFraction(angle)
            assertTrue(
                "Stylus at $pct% (angle=$angle, r=${rFrac}R) must stay outside center artwork label",
                rFrac >= VinylTurntableMath.GROOVE_INNER_RADIUS_FRACTION
            )
            assertTrue(
                "Stylus at $pct% (angle=$angle, r=${rFrac}R) must stay inside outer vinyl edge",
                rFrac <= VinylTurntableMath.GROOVE_OUTER_RADIUS_FRACTION
            )
        }
    }

    @Test
    fun tonearmAngle_clampsSafelyOnInvalidOrOutOfRangePositions() {
        val negativePos = VinylTurntableMath.computeTargetTonearmAngle(
            isPlaying = true,
            hasTrack = true,
            positionMs = -5_000L,
            durationMs = 180_000L
        )
        val beyondEnd = VinylTurntableMath.computeTargetTonearmAngle(
            isPlaying = true,
            hasTrack = true,
            positionMs = 500_000L,
            durationMs = 180_000L
        )
        val zeroDuration = VinylTurntableMath.computeTargetTonearmAngle(
            isPlaying = true,
            hasTrack = true,
            positionMs = 30_000L,
            durationMs = 0L
        )

        assertEquals(VinylTurntableMath.PLAYING_START_ANGLE_DEG, negativePos, 0.001f)
        assertEquals(VinylTurntableMath.PLAYING_END_ANGLE_DEG, beyondEnd, 0.001f)
        assertEquals(VinylTurntableMath.PLAYING_START_ANGLE_DEG, zeroDuration, 0.001f)
    }
}
