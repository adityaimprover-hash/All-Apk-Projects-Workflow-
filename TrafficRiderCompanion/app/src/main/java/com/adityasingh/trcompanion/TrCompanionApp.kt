package com.adityasingh.trcompanion

import android.app.Application
import com.adityasingh.trcompanion.shell.ShizukuShell

class TrCompanionApp : Application() {
    override fun onCreate() {
        super.onCreate()
        ShizukuShell.init(this)
    }
}
