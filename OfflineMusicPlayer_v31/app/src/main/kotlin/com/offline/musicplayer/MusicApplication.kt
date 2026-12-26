package com.offline.musicplayer

import android.app.Application
import com.offline.musicplayer.widget.WidgetEntryPointBridge
import dagger.hilt.android.HiltAndroidApp

@HiltAndroidApp
class MusicApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        // Keep the automatic lyrics pipeline and the home-screen widget live even when no
        // player screen is open.
        WidgetEntryPointBridge.startAll(this)
    }
}
