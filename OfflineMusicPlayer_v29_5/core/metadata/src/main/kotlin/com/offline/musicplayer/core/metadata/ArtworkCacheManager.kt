package com.offline.musicplayer.core.metadata

import android.content.Context
import androidx.annotation.VisibleForTesting
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

data class ArtworkDirectoryMigrationResult(
    val migratedFilesCount: Int,
    val deduplicatedFilesCount: Int,
    val cleanedCorruptOrTempCount: Int
)

/**
 * Manages permanent embedded album artwork storage inside app-private persistent storage
 * (`context.filesDir/embedded_artwork`) so Android's "Clear cache" never deletes album artwork.
 *
 * Preserves SHA-256 content-addressed deduplication, per-hash locking, atomic temp-file writes,
 * and safe idempotent migration from the legacy `context.cacheDir/embedded_artwork` directory.
 */
@Singleton
class ArtworkCacheManager private constructor(
    private val persistentDirProvider: () -> File,
    private val legacyCacheDirProvider: () -> File,
    private val imageEncoder: (ByteArray, File) -> Boolean
) {
    @Inject
    constructor(@ApplicationContext context: Context) : this(
        persistentDirProvider = { File(context.filesDir, ARTWORK_DIR_NAME) },
        legacyCacheDirProvider = { File(context.cacheDir, ARTWORK_DIR_NAME) },
        imageEncoder = Companion::encodeDownscaledJpeg
    )

    val artworkDir: File
        get() = persistentDirProvider().apply { mkdirs() }

    val legacyCacheDir: File
        get() = legacyCacheDirProvider()

    // In-memory SHA-256 -> persistent file path cache avoids repeated disk checks and decodes
    // for tracks sharing the same album cover during concurrent progressive scanning.
    private val hashToPathCache = ConcurrentHashMap<String, String>()
    private val hashLocks = ConcurrentHashMap<String, Any>()

    /**
     * Thread-safe, content-addressed embedded album art saver backed by persistent internal storage.
     * Uses SHA-256 deduplication, per-hash locking, and atomic temp-file rename inside [artworkDir].
     */
    fun saveEmbeddedArtwork(rawBytes: ByteArray?): String? {
        if (rawBytes == null || rawBytes.isEmpty()) return null
        val hash = sha256Hex(rawBytes)
        val dir = artworkDir

        // Fast lock-free in-memory hit
        hashToPathCache[hash]?.let { cachedPath ->
            val cachedFile = File(cachedPath)
            if (isPersistentArtworkPath(cachedPath) && isValidArtworkFile(cachedFile)) {
                return cachedPath
            } else {
                hashToPathCache.remove(hash, cachedPath)
            }
        }

        val targetFile = File(dir, "$hash.jpg")
        if (isValidArtworkFile(targetFile)) {
            val path = targetFile.absolutePath
            hashToPathCache[hash] = path
            return path
        }

        val lock = hashLocks.computeIfAbsent(hash) { Any() }
        return synchronized(lock) {
            try {
                // Double-check inside lock in case another worker finished writing this exact artwork
                if (isValidArtworkFile(targetFile)) {
                    val path = targetFile.absolutePath
                    hashToPathCache[hash] = path
                    return@synchronized path
                }
                if (targetFile.exists()) {
                    targetFile.delete()
                }

                // Write temp file inside the SAME persistent directory for atomic same-filesystem rename
                val tempFile = File(dir, "$hash.${Thread.currentThread().id}.tmp")
                try {
                    val encoded = imageEncoder(rawBytes, tempFile)
                    if (!encoded || !isValidArtworkFile(tempFile)) {
                        tempFile.delete()
                        return@synchronized null
                    }
                    if (!moveAtomically(tempFile, targetFile)) {
                        tempFile.delete()
                        return@synchronized null
                    }
                    val path = targetFile.absolutePath
                    hashToPathCache[hash] = path
                    path
                } catch (_: Exception) {
                    tempFile.delete()
                    null
                }
            } finally {
                hashLocks.remove(hash, lock)
            }
        }
    }

    /**
     * Returns true if [path] resides inside the persistent `filesDir/embedded_artwork` directory
     * and NOT inside the volatile cache directory.
     */
    fun isPersistentArtworkPath(path: String?): Boolean {
        if (path.isNullOrBlank()) return false
        return isFileInsideDirectory(File(path), persistentDirProvider()) &&
            !isFileInsideDirectory(File(path), legacyCacheDirProvider())
    }

    /**
     * Returns true if [path] points into the legacy `cacheDir/embedded_artwork` location.
     */
    fun isLegacyCachePath(path: String?): Boolean {
        if (path.isNullOrBlank()) return false
        if (isFileInsideDirectory(File(path), legacyCacheDirProvider())) return true
        val normalized = path.replace('\\', '/')
        return normalized.contains("/cache/$ARTWORK_DIR_NAME/")
    }

    /**
     * Resolves an existing stored artwork path to a valid persistent path if the file already exists
     * in persistent storage or can be safely migrated from the legacy cache directory.
     *
     * Returns `null` when the artwork file is genuinely missing or corrupted and requires
     * targeted recovery from the source audio file's embedded metadata.
     */
    fun resolvePersistentPathIfAvailable(existingPath: String?): String? {
        if (existingPath.isNullOrBlank()) return null

        val existingFile = File(existingPath)
        if (isPersistentArtworkPath(existingPath)) {
            if (isValidArtworkFile(existingFile)) {
                registerInMemoryIfHashed(existingFile)
                return existingFile.absolutePath
            }
            // Remove corrupted file so subsequent recovery writes cleanly
            if (existingFile.exists()) {
                existingFile.delete()
            }
            return null
        }

        if (isLegacyCachePath(existingPath)) {
            val fileName = existingFile.name
            if (fileName.isBlank() || fileName.endsWith(".tmp")) return null

            val targetFile = File(artworkDir, fileName)
            if (isValidArtworkFile(targetFile)) {
                // Already migrated; remove leftover legacy copy if present
                if (existingFile.exists()) {
                    existingFile.delete()
                }
                registerInMemoryIfHashed(targetFile)
                return targetFile.absolutePath
            }

            if (isValidArtworkFile(existingFile)) {
                val migrated = migrateSingleLegacyFile(existingFile, targetFile)
                if (migrated && isValidArtworkFile(targetFile)) {
                    registerInMemoryIfHashed(targetFile)
                    return targetFile.absolutePath
                }
            }
            return null
        }

        // Non-managed path outside cacheDir: accept only if valid on disk
        return if (isValidArtworkFile(existingFile)) existingFile.absolutePath else null
    }

    /**
     * Safely migrates all valid artwork files still present in legacy `cacheDir/embedded_artwork`
     * into persistent `filesDir/embedded_artwork`, avoiding duplicates and cleaning up migrated
     * cache files. Idempotent and safe to call on every launch.
     */
    fun migrateLegacyCacheDirectory(): ArtworkDirectoryMigrationResult {
        val legacyDir = legacyCacheDirProvider()
        if (!legacyDir.exists() || !legacyDir.isDirectory) {
            return ArtworkDirectoryMigrationResult(0, 0, 0)
        }

        val files = legacyDir.listFiles() ?: return ArtworkDirectoryMigrationResult(0, 0, 0)
        val persistentDir = artworkDir

        var migratedCount = 0
        var deduplicatedCount = 0
        var cleanedCount = 0

        for (legacyFile in files) {
            if (!legacyFile.isFile) continue
            val name = legacyFile.name
            if (name.endsWith(".tmp") || !isValidArtworkFile(legacyFile)) {
                if (legacyFile.delete()) cleanedCount++
                continue
            }

            val targetFile = File(persistentDir, name)
            if (isValidArtworkFile(targetFile)) {
                // Persistent copy already exists (SHA-256 deduplicated); remove redundant cache file
                if (legacyFile.delete()) {
                    deduplicatedCount++
                }
                registerInMemoryIfHashed(targetFile)
            } else {
                if (migrateSingleLegacyFile(legacyFile, targetFile) && isValidArtworkFile(targetFile)) {
                    migratedCount++
                    registerInMemoryIfHashed(targetFile)
                }
            }
        }

        // Remove empty legacy directory if everything was migrated/cleaned
        val remaining = legacyDir.listFiles()
        if (remaining != null && remaining.isEmpty()) {
            legacyDir.delete()
        }

        return ArtworkDirectoryMigrationResult(
            migratedFilesCount = migratedCount,
            deduplicatedFilesCount = deduplicatedCount,
            cleanedCorruptOrTempCount = cleanedCount
        )
    }

    private fun migrateSingleLegacyFile(legacyFile: File, targetFile: File): Boolean {
        val lockKey = targetFile.nameWithoutExtension
        val lock = hashLocks.computeIfAbsent(lockKey) { Any() }
        return synchronized(lock) {
            try {
                if (isValidArtworkFile(targetFile)) {
                    legacyFile.delete()
                    return@synchronized true
                }
                if (targetFile.exists()) {
                    targetFile.delete()
                }
                val tempFile = File(targetFile.parentFile ?: artworkDir, "${targetFile.name}.${Thread.currentThread().id}.tmp")
                try {
                    legacyFile.copyTo(tempFile, overwrite = true)
                    if (!isValidArtworkFile(tempFile)) {
                        tempFile.delete()
                        return@synchronized false
                    }
                    if (!moveAtomically(tempFile, targetFile)) {
                        tempFile.delete()
                        return@synchronized false
                    }
                    legacyFile.delete()
                    true
                } catch (_: Exception) {
                    tempFile.delete()
                    false
                }
            } finally {
                hashLocks.remove(lockKey, lock)
            }
        }
    }

    private fun moveAtomically(tempFile: File, targetFile: File): Boolean {
        if (tempFile.renameTo(targetFile)) {
            return true
        }
        if (isValidArtworkFile(targetFile)) {
            tempFile.delete()
            return true
        }
        return try {
            tempFile.copyTo(targetFile, overwrite = true)
            tempFile.delete()
            isValidArtworkFile(targetFile)
        } catch (_: Exception) {
            false
        }
    }

    private fun registerInMemoryIfHashed(file: File) {
        val nameNoExt = file.nameWithoutExtension
        if (nameNoExt.length == 64 && nameNoExt.all { it in '0'..'9' || it in 'a'..'f' }) {
            hashToPathCache[nameNoExt] = file.absolutePath
        }
    }

    private fun isFileInsideDirectory(file: File, dir: File): Boolean {
        return try {
            val dirPath = dir.canonicalFile.path.trimEnd(File.separatorChar) + File.separatorChar
            val filePath = file.canonicalFile.path
            filePath.startsWith(dirPath)
        } catch (_: Exception) {
            val dirPath = dir.absolutePath.trimEnd(File.separatorChar) + File.separatorChar
            file.absolutePath.startsWith(dirPath)
        }
    }

    /**
     * Verifies that [file] exists, is non-empty, and starts with a valid raster image magic header
     * (JPEG, PNG, WebP, GIF, or BMP) so truncated or corrupted files are reliably detected.
     */
    fun isValidArtworkFile(file: File): Boolean {
        if (!file.exists() || !file.isFile || file.length() < 4L) return false
        return try {
            val header = ByteArray(12)
            val read = FileInputStream(file).use { it.read(header) }
            if (read < 4) return false
            hasValidImageHeader(header, read)
        } catch (_: Exception) {
            false
        }
    }

    companion object {
        const val ARTWORK_DIR_NAME = "embedded_artwork"

        private val HEX_CHARS = charArrayOf(
            '0', '1', '2', '3', '4', '5', '6', '7',
            '8', '9', 'a', 'b', 'c', 'd', 'e', 'f'
        )

        @VisibleForTesting
        fun createForTesting(
            persistentDir: File,
            legacyCacheDir: File,
            imageEncoder: (ByteArray, File) -> Boolean
        ): ArtworkCacheManager = ArtworkCacheManager(
            persistentDirProvider = { persistentDir },
            legacyCacheDirProvider = { legacyCacheDir },
            imageEncoder = imageEncoder
        )

        fun sha256Hex(bytes: ByteArray): String {
            val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
            val chars = CharArray(digest.size * 2)
            for (i in digest.indices) {
                val v = digest[i].toInt() and 0xFF
                chars[i * 2] = HEX_CHARS[v ushr 4]
                chars[i * 2 + 1] = HEX_CHARS[v and 0x0F]
            }
            return String(chars)
        }

        internal fun hasValidImageHeader(header: ByteArray, length: Int): Boolean {
            if (length < 4) return false
            val b0 = header[0].toInt() and 0xFF
            val b1 = header[1].toInt() and 0xFF
            val b2 = header[2].toInt() and 0xFF
            val b3 = header[3].toInt() and 0xFF

            // JPEG: FF D8 FF
            if (b0 == 0xFF && b1 == 0xD8 && b2 == 0xFF) return true
            // PNG: 89 50 4E 47
            if (b0 == 0x89 && b1 == 0x50 && b2 == 0x4E && b3 == 0x47) return true
            // GIF: 47 49 46 38
            if (b0 == 0x47 && b1 == 0x49 && b2 == 0x46 && b3 == 0x38) return true
            // BMP: 42 4D
            if (b0 == 0x42 && b1 == 0x4D) return true
            // WebP: RIFF....WEBP
            if (length >= 12 && b0 == 0x52 && b1 == 0x49 && b2 == 0x46 && b3 == 0x46) {
                val w0 = header[8].toInt() and 0xFF
                val w1 = header[9].toInt() and 0xFF
                val w2 = header[10].toInt() and 0xFF
                val w3 = header[11].toInt() and 0xFF
                if (w0 == 0x57 && w1 == 0x45 && w2 == 0x42 && w3 == 0x50) return true
            }
            return false
        }

        private fun encodeDownscaledJpeg(rawBytes: ByteArray, destination: File): Boolean {
            val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, options)
            if (options.outWidth <= 0 || options.outHeight <= 0) return false

            var sampleSize = 1
            val maxDim = 720
            while (options.outWidth / sampleSize > maxDim || options.outHeight / sampleSize > maxDim) {
                sampleSize *= 2
            }

            val decodeOptions = BitmapFactory.Options().apply { inSampleSize = sampleSize }
            val bitmap = BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, decodeOptions)
                ?: return false

            return try {
                FileOutputStream(destination).use { out ->
                    bitmap.compress(Bitmap.CompressFormat.JPEG, 88, out)
                }
            } finally {
                bitmap.recycle()
            }
        }
    }
}
