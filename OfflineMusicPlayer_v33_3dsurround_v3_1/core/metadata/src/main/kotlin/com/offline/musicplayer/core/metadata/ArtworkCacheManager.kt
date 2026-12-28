package com.offline.musicplayer.core.metadata

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Pure-JVM testable filesystem helpers for persistent artwork storage, validation, and race-safe orphan pruning.
 */
object ArtworkStorageHelper {
    const val PERSISTENT_ARTWORK_DIR_NAME = "artwork"
    const val LEGACY_CACHE_ARTWORK_DIR_NAME = "embedded_artwork"
    const val DEFAULT_PRUNE_GRACE_PERIOD_MS = 60_000L

    fun sha256Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return digest.joinToString("") { "%02x".format(it) }
    }

    /**
     * Returns true ONLY if [artworkPath] exists, is a non-empty regular file, and resides inside
     * the persistent [persistentDir] (never inside temporary cacheDir which Android Clear Cache wipes).
     */
    fun isPersistentArtworkValid(artworkPath: String?, persistentDir: File): Boolean {
        if (artworkPath.isNullOrBlank()) return false
        val file = File(artworkPath)
        if (!file.exists() || !file.isFile || file.length() <= 0L) return false
        return try {
            val canonicalFile = file.canonicalPath
            val canonicalDir = persistentDir.canonicalPath
            canonicalFile.startsWith("$canonicalDir${File.separator}")
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Atomically writes bytes to [targetFile] via a sibling `.tmp` file so interrupted writes
     * never leave half-written/corrupted JPEG images on disk.
     */
    fun writeFileAtomically(targetFile: File, writer: (FileOutputStream) -> Boolean): Boolean {
        targetFile.parentFile?.mkdirs()
        val tempFile = File(targetFile.parentFile, "${targetFile.name}.${Thread.currentThread().id}.tmp")
        return try {
            val ok = FileOutputStream(tempFile).use { out ->
                val result = writer(out)
                out.flush()
                result
            }
            if (!ok || tempFile.length() <= 0L) {
                tempFile.delete()
                return false
            }
            if (targetFile.exists()) {
                targetFile.delete()
            }
            if (tempFile.renameTo(targetFile)) {
                true
            } else {
                tempFile.copyTo(targetFile, overwrite = true)
                tempFile.delete()
                targetFile.exists() && targetFile.length() > 0L
            }
        } catch (_: Exception) {
            tempFile.delete()
            false
        }
    }

    /**
     * Removes unreferenced artwork files and stale `.tmp` files from [persistentDir] safely:
     * - Never deletes files present in [activePaths] or [protectedPaths] (in-flight DB writes).
     * - Never deletes newly written files or active `.tmp` files younger than [gracePeriodMs].
     */
    fun pruneOrphanedFiles(
        persistentDir: File,
        activePaths: Set<String>,
        protectedPaths: Set<String> = emptySet(),
        gracePeriodMs: Long = DEFAULT_PRUNE_GRACE_PERIOD_MS,
        nowMs: Long = System.currentTimeMillis()
    ): Int {
        if (!persistentDir.exists() || !persistentDir.isDirectory) return 0
        val canonicalKeep = HashSet<String>(activePaths.size + protectedPaths.size)
        for (path in activePaths) {
            runCatching { File(path).canonicalPath }.getOrNull()?.let { canonicalKeep.add(it) }
        }
        for (path in protectedPaths) {
            runCatching { File(path).canonicalPath }.getOrNull()?.let { canonicalKeep.add(it) }
        }

        var deleted = 0
        persistentDir.listFiles()?.forEach { file ->
            if (!file.isFile) return@forEach
            val ageMs = (nowMs - file.lastModified()).coerceAtLeast(0L)
            if (gracePeriodMs > 0L && ageMs < gracePeriodMs) {
                return@forEach
            }
            val isTemp = file.name.endsWith(".tmp")
            val canonical = runCatching { file.canonicalPath }.getOrNull()
            if (isTemp || (canonical != null && canonical !in canonicalKeep)) {
                if (file.delete()) deleted++
            }
        }
        return deleted
    }
}

@Singleton
class ArtworkCacheManager @Inject constructor(
    @ApplicationContext private val context: Context
) {
    /**
     * Persistent internal app storage (`filesDir/artwork`).
     * Preserved across Android Settings -> Clear Cache, app restarts, and device reboots.
     */
    val persistentArtworkDir: File by lazy {
        File(context.filesDir, ArtworkStorageHelper.PERSISTENT_ARTWORK_DIR_NAME).apply { mkdirs() }
    }

    // Tracks artwork files that have been written to disk while their DB rows are still being committed
    private val inFlightRefCounts = ConcurrentHashMap<String, Int>()

    fun markInFlight(artworkPath: String?) {
        if (artworkPath.isNullOrBlank()) return
        inFlightRefCounts.compute(artworkPath) { _, count -> (count ?: 0) + 1 }
    }

    fun unmarkInFlight(artworkPath: String?) {
        if (artworkPath.isNullOrBlank()) return
        inFlightRefCounts.compute(artworkPath) { _, count ->
            val next = (count ?: 0) - 1
            if (next <= 0) null else next
        }
    }

    fun getInFlightPathsSnapshot(): Set<String> = inFlightRefCounts.keys.toHashSet()

    fun isPersistentArtworkValid(artworkPath: String?): Boolean {
        return ArtworkStorageHelper.isPersistentArtworkValid(artworkPath, persistentArtworkDir)
    }

    fun saveEmbeddedArtwork(rawBytes: ByteArray?): String? {
        if (rawBytes == null || rawBytes.isEmpty()) return null
        val hash = ArtworkStorageHelper.sha256Hex(rawBytes)
        val targetFile = File(persistentArtworkDir, "$hash.jpg")
        if (targetFile.exists() && targetFile.length() > 0L) {
            return targetFile.absolutePath
        }

        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, options)
        if (options.outWidth <= 0 || options.outHeight <= 0) return null

        var sampleSize = 1
        val maxDim = 720
        while (options.outWidth / sampleSize > maxDim || options.outHeight / sampleSize > maxDim) {
            sampleSize *= 2
        }

        val decodeOptions = BitmapFactory.Options().apply { inSampleSize = sampleSize }
        val bitmap = try {
            BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, decodeOptions)
        } catch (_: OutOfMemoryError) {
            null
        } catch (_: Exception) {
            null
        } ?: return null

        return try {
            val saved = ArtworkStorageHelper.writeFileAtomically(targetFile) { out ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, 88, out)
            }
            if (saved) targetFile.absolutePath else null
        } finally {
            bitmap.recycle()
        }
    }

    fun saveBitmapArtwork(sourceKey: String, bitmap: Bitmap?): String? {
        if (bitmap == null || bitmap.isRecycled || bitmap.width <= 0 || bitmap.height <= 0) return null
        val hash = ArtworkStorageHelper.sha256Hex("ms_thumb:$sourceKey".toByteArray(Charsets.UTF_8))
        val targetFile = File(persistentArtworkDir, "$hash.jpg")
        if (targetFile.exists() && targetFile.length() > 0L) {
            return targetFile.absolutePath
        }
        val saved = ArtworkStorageHelper.writeFileAtomically(targetFile) { out ->
            bitmap.compress(Bitmap.CompressFormat.JPEG, 88, out)
        }
        return if (saved) targetFile.absolutePath else null
    }

    fun pruneOrphanedArtwork(
        activePaths: Set<String>,
        additionalProtectedPaths: Set<String> = emptySet(),
        gracePeriodMs: Long = ArtworkStorageHelper.DEFAULT_PRUNE_GRACE_PERIOD_MS
    ): Int {
        runCatching {
            val legacyDir = File(context.cacheDir, ArtworkStorageHelper.LEGACY_CACHE_ARTWORK_DIR_NAME)
            if (legacyDir.exists()) legacyDir.deleteRecursively()
        }
        val combinedProtected = getInFlightPathsSnapshot() + additionalProtectedPaths
        return ArtworkStorageHelper.pruneOrphanedFiles(
            persistentDir = persistentArtworkDir,
            activePaths = activePaths,
            protectedPaths = combinedProtected,
            gracePeriodMs = gracePeriodMs
        )
    }
}
