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

/**
 * Built-in player themes matching the reference application's exact theme set and display order.
 */
enum class PlayerTheme(val label: String) {
    MINIMAL("Minimal"),
    IMMERSIVE_ARTWORK("Immersive Full"),
    VINYL("Vinyl"),
    GRAFFITI_TRAIN("Graffiti Train");

    companion object {
        val pickerOrder: List<PlayerTheme> = listOf(MINIMAL, IMMERSIVE_ARTWORK, VINYL, GRAFFITI_TRAIN)

        fun fromStoredName(stored: String?): PlayerTheme =
            entries.firstOrNull { it.name == stored } ?: MINIMAL
    }
}

interface PlayerThemeStore {
    val selectedTheme: StateFlow<PlayerTheme>
    fun selectTheme(theme: PlayerTheme)
}

@Singleton
class SharedPreferencesPlayerThemeStore @Inject constructor(
    @ApplicationContext context: Context
) : PlayerThemeStore {

    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val _selectedTheme = MutableStateFlow(
        PlayerTheme.fromStoredName(prefs.getString(KEY_PLAYER_THEME, PlayerTheme.MINIMAL.name))
    )

    override val selectedTheme: StateFlow<PlayerTheme> = _selectedTheme.asStateFlow()

    override fun selectTheme(theme: PlayerTheme) {
        if (_selectedTheme.value == theme) return
        _selectedTheme.value = theme
        prefs.edit().putString(KEY_PLAYER_THEME, theme.name).apply()
    }

    companion object {
        const val PREFS_NAME = "music_player_theme_prefs"
        const val KEY_PLAYER_THEME = "player_theme_v2"
    }
}

@HiltViewModel
class PlayerThemeViewModel @Inject constructor(
    private val store: SharedPreferencesPlayerThemeStore
) : ViewModel() {

    val selectedTheme: StateFlow<PlayerTheme> = store.selectedTheme

    fun selectTheme(theme: PlayerTheme) {
        store.selectTheme(theme)
    }
}
