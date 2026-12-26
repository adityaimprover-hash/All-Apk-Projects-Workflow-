package com.aditya.universallivecapsule.realme

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.aditya.universallivecapsule.UniversalLiveCapsuleApp

/**
 * Tracks when the user explicitly dismisses a promoted Live Update notification
 * so the app respects the dismissal and does not immediately re-post it.
 */
class LiveUpdateDismissReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val stableKey = intent.getStringExtra(EXTRA_STABLE_KEY) ?: return
        UniversalLiveCapsuleApp.instance.liveActivityRepository.markUserDismissed(stableKey)
    }

    companion object {
        const val ACTION_DISMISSED = "com.aditya.universallivecapsule.ACTION_LIVE_UPDATE_DISMISSED"
        const val EXTRA_STABLE_KEY = "extra_stable_key"
    }
}
