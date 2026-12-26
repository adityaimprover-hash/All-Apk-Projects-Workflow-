package com.offline.musicplayer.core.audio.spatial

import android.content.Context
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent

/**
 * Lets the playback service (which is not Hilt-injected) reach the same [SpatialAudioStore]
 * singleton instance that the Spatial Audio settings screen writes to.
 */
@EntryPoint
@InstallIn(SingletonComponent::class)
interface SpatialAudioEntryPoint {
    fun spatialAudioStore(): SpatialAudioStore

    companion object {
        fun get(context: Context): SpatialAudioStore? = try {
            EntryPointAccessors.fromApplication(context.applicationContext, SpatialAudioEntryPoint::class.java)
                .spatialAudioStore()
        } catch (t: Throwable) {
            null
        }
    }
}
