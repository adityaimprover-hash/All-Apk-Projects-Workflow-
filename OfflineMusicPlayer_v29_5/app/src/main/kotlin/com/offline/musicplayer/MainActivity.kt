package com.offline.musicplayer

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.offline.musicplayer.ui.navigation.MusicAppRoot
import com.offline.musicplayer.ui.theme.AppSettingsViewModel
import com.offline.musicplayer.ui.theme.MinimalTheme
import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val appSettingsViewModel: AppSettingsViewModel = hiltViewModel()
            val appSettings by appSettingsViewModel.settings.collectAsStateWithLifecycle()
            MinimalTheme(themeMode = appSettings.themeMode) {
                MusicAppRoot(appSettingsViewModel = appSettingsViewModel)
            }
        }
    }
}
