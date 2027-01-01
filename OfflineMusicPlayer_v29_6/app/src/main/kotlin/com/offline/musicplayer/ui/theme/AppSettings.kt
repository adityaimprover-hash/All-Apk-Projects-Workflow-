package com.offline.musicplayer.ui.theme

import android.content.Context
import androidx.lifecycle.ViewModel
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

object AppVersion {
    const val VERSION_NAME: String = "V29.6"
    const val VERSION_CODE: Int = 32
}

enum class AppThemeMode(val label: String) {
    SYSTEM("System Default"),
    DARK("Dark"),
    LIGHT("Light");

    companion object {
        fun fromStoredName(stored: String?): AppThemeMode =
            entries.firstOrNull { it.name == stored } ?: SYSTEM
    }
}

data class AppSettings(
    val themeMode: AppThemeMode = AppThemeMode.SYSTEM,
    val autoScanOnLaunch: Boolean = true,
    val restorePlaybackOnLaunch: Boolean = true,
    val restartTrackThresholdSec: Int = 3
) {
    val restartTrackThresholdMs: Long get() = restartTrackThresholdSec * 1_000L

    companion object {
        val RESTART_THRESHOLD_OPTIONS: List<Int> = listOf(0, 3, 5)
    }
}

@Singleton
class AppSettingsStore @Inject constructor(
    @ApplicationContext context: Context
) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _settings = MutableStateFlow(loadSettings())
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()

    private fun loadSettings(): AppSettings {
        val theme = AppThemeMode.fromStoredName(prefs.getString(KEY_THEME_MODE, AppThemeMode.SYSTEM.name))
        val autoScan = prefs.getBoolean(KEY_AUTO_SCAN, true)
        val restorePlayback = prefs.getBoolean(KEY_RESTORE_PLAYBACK, true)
        val rawThreshold = prefs.getInt(KEY_RESTART_THRESHOLD_SEC, 3)
        val validThreshold = if (rawThreshold in AppSettings.RESTART_THRESHOLD_OPTIONS) rawThreshold else 3
        return AppSettings(
            themeMode = theme,
            autoScanOnLaunch = autoScan,
            restorePlaybackOnLaunch = restorePlayback,
            restartTrackThresholdSec = validThreshold
        )
    }

    fun setThemeMode(mode: AppThemeMode) {
        if (_settings.value.themeMode == mode) return
        _settings.value = _settings.value.copy(themeMode = mode)
        prefs.edit().putString(KEY_THEME_MODE, mode.name).apply()
    }

    fun setAutoScanOnLaunch(enabled: Boolean) {
        if (_settings.value.autoScanOnLaunch == enabled) return
        _settings.value = _settings.value.copy(autoScanOnLaunch = enabled)
        prefs.edit().putBoolean(KEY_AUTO_SCAN, enabled).apply()
    }

    fun setRestorePlaybackOnLaunch(enabled: Boolean) {
        if (_settings.value.restorePlaybackOnLaunch == enabled) return
        _settings.value = _settings.value.copy(restorePlaybackOnLaunch = enabled)
        prefs.edit().putBoolean(KEY_RESTORE_PLAYBACK, enabled).apply()
    }

    fun setRestartTrackThresholdSec(seconds: Int) {
        val clamped = if (seconds in AppSettings.RESTART_THRESHOLD_OPTIONS) seconds else 3
        if (_settings.value.restartTrackThresholdSec == clamped) return
        _settings.value = _settings.value.copy(restartTrackThresholdSec = clamped)
        prefs.edit().putInt(KEY_RESTART_THRESHOLD_SEC, clamped).apply()
    }

    companion object {
        const val PREFS_NAME = "offline_music_app_settings_prefs"
        private const val KEY_THEME_MODE = "app_theme_mode"
        private const val KEY_AUTO_SCAN = "auto_scan_on_launch"
        private const val KEY_RESTORE_PLAYBACK = "restore_playback_on_launch"
        private const val KEY_RESTART_THRESHOLD_SEC = "restart_track_threshold_sec"
    }
}

@HiltViewModel
class AppSettingsViewModel @Inject constructor(
    private val store: AppSettingsStore
) : ViewModel() {

    val settings: StateFlow<AppSettings> = store.settings

    fun setThemeMode(mode: AppThemeMode) = store.setThemeMode(mode)
    fun setAutoScanOnLaunch(enabled: Boolean) = store.setAutoScanOnLaunch(enabled)
    fun setRestorePlaybackOnLaunch(enabled: Boolean) = store.setRestorePlaybackOnLaunch(enabled)
    fun setRestartTrackThresholdSec(seconds: Int) = store.setRestartTrackThresholdSec(seconds)
}
