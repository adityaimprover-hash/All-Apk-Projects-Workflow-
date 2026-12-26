package com.offline.musicplayer

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.offline.musicplayer.ui.motion.ProvideMotionSettings
import com.offline.musicplayer.ui.navigation.MusicAppRoot
import com.offline.musicplayer.ui.theme.MinimalTheme
import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            ProvideMotionSettings {
                MinimalTheme {
                    MusicAppRoot()
                }
            }
        }
    }
}
