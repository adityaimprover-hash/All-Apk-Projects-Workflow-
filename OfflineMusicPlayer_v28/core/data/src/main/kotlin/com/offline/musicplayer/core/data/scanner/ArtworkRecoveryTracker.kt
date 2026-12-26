package com.offline.musicplayer.core.data.scanner

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

enum class ArtworkRecoveryAction {
    SKIP_VALID,
    SKIP_CONFIRMED_NO_ARTWORK,
    SKIP_SESSION_INACCESSIBLE,
    RECOVER_INVALID_PATH,
    RECOVER_NULL_PATH
}

/**
 * Pure-JVM testable policy governing artwork recovery for BOTH invalid non-null paths
 * and null artwork paths without repeatedly re-extracting tracks confirmed to have no art.
 */
object ArtworkRecoveryPolicy {

    fun fingerprint(dateModifiedSec: Long, fileSizeBytes: Long): String =
        "$dateModifiedSec:$fileSizeBytes"

    fun evaluate(
        artworkPath: String?,
        dateModifiedSec: Long,
        fileSizeBytes: Long,
        isPersistentArtworkValid: Boolean,
        confirmedNoArtworkFingerprint: String?,
        isSessionInaccessible: Boolean
    ): ArtworkRecoveryAction {
        if (isPersistentArtworkValid) {
            return ArtworkRecoveryAction.SKIP_VALID
        }
        // Invalid non-null path (e.g., deleted file, corrupted zero-byte file, or legacy cacheDir path):
        // ALWAYS attempt recovery so missing/wiped artwork is regenerated into persistent filesDir.
        if (!artworkPath.isNullOrBlank()) {
            return if (isSessionInaccessible) {
                ArtworkRecoveryAction.SKIP_SESSION_INACCESSIBLE
            } else {
                ArtworkRecoveryAction.RECOVER_INVALID_PATH
            }
        }
        // Null/blank artwork path: recover once per file version (dateModifiedSec:fileSizeBytes).
        // If a previous check confirmed no embedded artwork exists for this exact version, skip on resume.
        val currentFp = fingerprint(dateModifiedSec, fileSizeBytes)
        if (confirmedNoArtworkFingerprint == currentFp) {
            return ArtworkRecoveryAction.SKIP_CONFIRMED_NO_ARTWORK
        }
        if (isSessionInaccessible) {
            return ArtworkRecoveryAction.SKIP_SESSION_INACCESSIBLE
        }
        return ArtworkRecoveryAction.RECOVER_NULL_PATH
    }
}

/**
 * Persists confirmed no-artwork track fingerprints in app SharedPreferences (not cacheDir, so it
 * survives Clear Cache and restarts) while tracking transiently inaccessible tracks per session.
 */
@Singleton
class ArtworkRecoveryTracker @Inject constructor(
    @ApplicationContext context: Context
) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val sessionInaccessible = ConcurrentHashMap.newKeySet<String>()

    fun evaluate(
        songId: Long,
        artworkPath: String?,
        dateModifiedSec: Long,
        fileSizeBytes: Long,
        isPersistentArtworkValid: Boolean
    ): ArtworkRecoveryAction {
        val key = prefKey(songId)
        val fp = ArtworkRecoveryPolicy.fingerprint(dateModifiedSec, fileSizeBytes)
        val confirmed = prefs.getString(key, null)
        val inaccessible = sessionInaccessible.contains("$songId:$fp")
        return ArtworkRecoveryPolicy.evaluate(
            artworkPath = artworkPath,
            dateModifiedSec = dateModifiedSec,
            fileSizeBytes = fileSizeBytes,
            isPersistentArtworkValid = isPersistentArtworkValid,
            confirmedNoArtworkFingerprint = confirmed,
            isSessionInaccessible = inaccessible
        )
    }

    fun markRecovered(songId: Long) {
        val key = prefKey(songId)
        if (prefs.contains(key)) {
            prefs.edit().remove(key).apply()
        }
        sessionInaccessible.removeIf { it.startsWith("$songId:") }
    }

    fun markConfirmedNoArtwork(songId: Long, dateModifiedSec: Long, fileSizeBytes: Long) {
        val fp = ArtworkRecoveryPolicy.fingerprint(dateModifiedSec, fileSizeBytes)
        prefs.edit().putString(prefKey(songId), fp).apply()
        sessionInaccessible.removeIf { it.startsWith("$songId:") }
    }

    fun markSessionInaccessible(songId: Long, dateModifiedSec: Long, fileSizeBytes: Long) {
        val fp = ArtworkRecoveryPolicy.fingerprint(dateModifiedSec, fileSizeBytes)
        sessionInaccessible.add("$songId:$fp")
    }

    fun clearSessionInaccessible() {
        sessionInaccessible.clear()
    }

    fun pruneRemovedSongs(activeSongIds: Set<Long>) {
        val staleKeys = prefs.all.keys.filter { key ->
            val id = key.removePrefix(KEY_PREFIX).toLongOrNull()
            id != null && id !in activeSongIds
        }
        if (staleKeys.isNotEmpty()) {
            val editor = prefs.edit()
            staleKeys.forEach { editor.remove(it) }
            editor.apply()
        }
    }

    private fun prefKey(songId: Long): String = "$KEY_PREFIX$songId"

    companion object {
        private const val PREFS_NAME = "artwork_recovery_tracker_prefs"
        private const val KEY_PREFIX = "no_art_"
    }
}
