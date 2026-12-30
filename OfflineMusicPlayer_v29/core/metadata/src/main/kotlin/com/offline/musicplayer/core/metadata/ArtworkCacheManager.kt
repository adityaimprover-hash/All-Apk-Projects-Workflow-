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

@Singleton
class ArtworkCacheManager @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private val cacheDir: File by lazy {
        File(context.cacheDir, "embedded_artwork").apply { mkdirs() }
    }

    // In-memory SHA-256 -> file path cache avoids repeated disk checks and BitmapFactory decodes
    // for tracks sharing the same album cover during concurrent progressive scanning.
    private val hashToPathCache = ConcurrentHashMap<String, String>()
    private val hashLocks = ConcurrentHashMap<String, Any>()

    /**
     * Thread-safe, deduplicated embedded album art saver.
     * Uses SHA-256 content addressing, per-hash locking, and atomic temp-file rename so
     * concurrent metadata workers never corrupt or redundantly decode identical album artwork.
     */
    fun saveEmbeddedArtwork(rawBytes: ByteArray?): String? {
        if (rawBytes == null || rawBytes.isEmpty()) return null
        val hash = sha256Hex(rawBytes)

        // Fast lock-free in-memory cache hit
        hashToPathCache[hash]?.let { cachedPath ->
            if (File(cachedPath).exists()) {
                return cachedPath
            } else {
                hashToPathCache.remove(hash, cachedPath)
            }
        }

        val targetFile = File(cacheDir, "$hash.jpg")
        if (targetFile.exists() && targetFile.length() > 0L) {
            val path = targetFile.absolutePath
            hashToPathCache[hash] = path
            return path
        }

        val lock = hashLocks.computeIfAbsent(hash) { Any() }
        return synchronized(lock) {
            try {
                // Re-check inside lock in case another worker finished writing this exact artwork
                if (targetFile.exists() && targetFile.length() > 0L) {
                    val path = targetFile.absolutePath
                    hashToPathCache[hash] = path
                    return@synchronized path
                }

                val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, options)
                if (options.outWidth <= 0 || options.outHeight <= 0) return@synchronized null

                var sampleSize = 1
                val maxDim = 720
                while (options.outWidth / sampleSize > maxDim || options.outHeight / sampleSize > maxDim) {
                    sampleSize *= 2
                }

                val decodeOptions = BitmapFactory.Options().apply { inSampleSize = sampleSize }
                val bitmap = BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, decodeOptions)
                    ?: return@synchronized null

                val tempFile = File(cacheDir, "$hash.${Thread.currentThread().id}.tmp")
                try {
                    FileOutputStream(tempFile).use { out ->
                        bitmap.compress(Bitmap.CompressFormat.JPEG, 88, out)
                    }
                    if (!tempFile.renameTo(targetFile)) {
                        // Fallback if rename across existing file fails on some filesystems
                        if (targetFile.exists() && targetFile.length() > 0L) {
                            tempFile.delete()
                        } else {
                            tempFile.copyTo(targetFile, overwrite = true)
                            tempFile.delete()
                        }
                    }
                    val path = targetFile.absolutePath
                    hashToPathCache[hash] = path
                    path
                } catch (_: Exception) {
                    tempFile.delete()
                    null
                } finally {
                    bitmap.recycle()
                }
            } finally {
                hashLocks.remove(hash, lock)
            }
        }
    }

    /**
     * Removes all cached embedded artwork files and clears the in-memory hash cache.
     * Returns (deletedFileCount, freedBytes).
     */
    fun clearCache(): Pair<Int, Long> {
        hashToPathCache.clear()
        val files = cacheDir.listFiles() ?: return 0 to 0L
        var deletedCount = 0
        var freedBytes = 0L
        for (file in files) {
            if (file.isFile) {
                val len = file.length().coerceAtLeast(0L)
                if (file.delete()) {
                    deletedCount++
                    freedBytes += len
                }
            }
        }
        return deletedCount to freedBytes
    }

    companion object {
        private val HEX_CHARS = charArrayOf(
            '0', '1', '2', '3', '4', '5', '6', '7',
            '8', '9', 'a', 'b', 'c', 'd', 'e', 'f'
        )

        internal fun sha256Hex(bytes: ByteArray): String {
            val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
            val chars = CharArray(digest.size * 2)
            for (i in digest.indices) {
                val v = digest[i].toInt() and 0xFF
                chars[i * 2] = HEX_CHARS[v ushr 4]
                chars[i * 2 + 1] = HEX_CHARS[v and 0x0F]
            }
            return String(chars)
        }
    }
}
