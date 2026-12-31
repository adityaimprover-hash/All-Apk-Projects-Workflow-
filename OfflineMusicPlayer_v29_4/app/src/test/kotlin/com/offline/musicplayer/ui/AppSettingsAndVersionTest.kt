package com.offline.musicplayer.ui

import com.offline.musicplayer.core.audio.controller.PlaybackSessionSnapshot
import com.offline.musicplayer.core.model.RepeatMode
import com.offline.musicplayer.ui.theme.AppSettings
import com.offline.musicplayer.ui.theme.AppThemeMode
import com.offline.musicplayer.ui.theme.AppVersion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AppSettingsAndVersionTest {

    @Test
    fun appVersion_isUpgradedToV29_4() {
        assertEquals("V29.4", AppVersion.VERSION_NAME)
        assertEquals(30, AppVersion.VERSION_CODE)
    }

    @Test
    fun appThemeMode_roundTripsStoredNamesAndFallsBackToSystem() {
        AppThemeMode.entries.forEach { mode ->
            assertEquals(mode, AppThemeMode.fromStoredName(mode.name))
        }
        assertEquals(AppThemeMode.SYSTEM, AppThemeMode.fromStoredName(null))
        assertEquals(AppThemeMode.SYSTEM, AppThemeMode.fromStoredName(""))
        assertEquals(AppThemeMode.SYSTEM, AppThemeMode.fromStoredName("INVALID_MODE"))
    }

    @Test
    fun appSettings_computesRestartThresholdMsAndExposesValidOptions() {
        val defaults = AppSettings()
        assertEquals(AppThemeMode.SYSTEM, defaults.themeMode)
        assertTrue(defaults.autoScanOnLaunch)
        assertTrue(defaults.restorePlaybackOnLaunch)
        assertEquals(3, defaults.restartTrackThresholdSec)
        assertEquals(3_000L, defaults.restartTrackThresholdMs)

        assertEquals(listOf(0, 3, 5), AppSettings.RESTART_THRESHOLD_OPTIONS)
        assertEquals(0L, defaults.copy(restartTrackThresholdSec = 0).restartTrackThresholdMs)
        assertEquals(5_000L, defaults.copy(restartTrackThresholdSec = 5).restartTrackThresholdMs)
    }

    @Test
    fun playbackSessionSnapshot_preservesQueueOrderAndPlaybackModes() {
        val snap = PlaybackSessionSnapshot(
            queueSongIds = listOf(10L, 20L, 30L),
            currentSongId = 20L,
            positionMs = 42_500L,
            shuffleEnabled = true,
            repeatMode = RepeatMode.ALL
        )
        assertEquals(listOf(10L, 20L, 30L), snap.queueSongIds)
        assertEquals(20L, snap.currentSongId)
        assertEquals(42_500L, snap.positionMs)
        assertTrue(snap.shuffleEnabled)
        assertEquals(RepeatMode.ALL, snap.repeatMode)
    }
}
