package com.aditya.universallivecapsule

import android.app.Application
import com.aditya.universallivecapsule.artwork.AppArtworkExtractor
import com.aditya.universallivecapsule.data.SettingsRepository
import com.aditya.universallivecapsule.engine.DownloadManagerTracker
import com.aditya.universallivecapsule.engine.LiveActivityRepository
import com.aditya.universallivecapsule.realme.RealmeLiveAlertsBridge

class UniversalLiveCapsuleApp : Application() {

    lateinit var settingsRepository: SettingsRepository
        private set

    lateinit var artworkExtractor: AppArtworkExtractor
        private set

    lateinit var realmeBridge: RealmeLiveAlertsBridge
        private set

    lateinit var liveActivityRepository: LiveActivityRepository
        private set

    lateinit var downloadManagerTracker: DownloadManagerTracker
        private set

    override fun onCreate() {
        super.onCreate()
        instance = this
        settingsRepository = SettingsRepository(applicationContext)
        artworkExtractor = AppArtworkExtractor(applicationContext)
        realmeBridge = RealmeLiveAlertsBridge(applicationContext)
        liveActivityRepository = LiveActivityRepository(
            context = applicationContext,
            settingsRepository = settingsRepository,
            realmeBridge = realmeBridge
        )
        downloadManagerTracker = DownloadManagerTracker(
            context = applicationContext,
            artworkExtractor = artworkExtractor,
            settingsRepository = settingsRepository,
            repository = liveActivityRepository
        )
        downloadManagerTracker.start()
    }

    override fun onTerminate() {
        downloadManagerTracker.stop()
        super.onTerminate()
    }

    companion object {
        @Volatile
        lateinit var instance: UniversalLiveCapsuleApp
            private set
    }
}
