package com.offline.musicplayer.ui

import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import com.offline.musicplayer.ui.navigation.AppNavTransitions
import com.offline.musicplayer.ui.navigation.shouldAcceptDestinationAction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SongInfoDialogStateTest {

    @Test
    fun navTransitions_doNotLeaveLingeringExitingOverlays() {
        assertEquals(ExitTransition.None, AppNavTransitions.exitTransition())
        assertEquals(EnterTransition.None, AppNavTransitions.popEnterTransition())
        assertEquals(ExitTransition.None, AppNavTransitions.popExitTransition())
    }

    @Test
    fun destinationActionGuard_onlyAcceptsActiveResumedEntry() {
        assertTrue(
            shouldAcceptDestinationAction(
                isResumed = true,
                entryId = "entry-now-playing",
                currentEntryId = "entry-now-playing"
            )
        )
        // Popped or transitioning-out entry drops below RESUMED -> must reject actions
        assertFalse(
            shouldAcceptDestinationAction(
                isResumed = false,
                entryId = "entry-now-playing",
                currentEntryId = "entry-now-playing"
            )
        )
        // Stale entry whose ID no longer matches current destination -> must reject actions
        assertFalse(
            shouldAcceptDestinationAction(
                isResumed = true,
                entryId = "entry-now-playing",
                currentEntryId = "entry-home"
            )
        )
        // Null current entry -> must reject actions
        assertFalse(
            shouldAcceptDestinationAction(
                isResumed = true,
                entryId = "entry-now-playing",
                currentEntryId = null
            )
        )
    }
}
