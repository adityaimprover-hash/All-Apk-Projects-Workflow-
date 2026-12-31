package com.offline.musicplayer.core.metadata

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.Callable
import java.util.concurrent.Executors

class ArtworkCacheThreadSafetyTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun fakeJpegBytes(seed: String): ByteArray {
        val header = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte())
        val footer = byteArrayOf(0xFF.toByte(), 0xD9.toByte())
        return header + seed.toByteArray() + footer
    }

    private fun createManager(filesDir: File, cacheDir: File): ArtworkCacheManager {
        return ArtworkCacheManager.createForTesting(
            persistentDir = File(filesDir, ArtworkCacheManager.ARTWORK_DIR_NAME),
            legacyCacheDir = File(cacheDir, ArtworkCacheManager.ARTWORK_DIR_NAME),
            imageEncoder = { bytes, destination ->
                destination.writeBytes(bytes)
                true
            }
        )
    }

    @Test
    fun sha256Hex_isDeterministicUniqueAndThreadSafe() {
        val sampleA = "album-artwork-bytes-A".toByteArray()
        val sampleB = "album-artwork-bytes-B".toByteArray()

        val hashA = ArtworkCacheManager.sha256Hex(sampleA)
        val hashB = ArtworkCacheManager.sha256Hex(sampleB)

        assertEquals(64, hashA.length)
        assertEquals(64, hashB.length)
        assertNotEquals(hashA, hashB)
        assertEquals(hashA, hashA.lowercase())

        val pool = Executors.newFixedThreadPool(4)
        try {
            val tasks = (1..32).map { idx ->
                Callable {
                    if (idx % 2 == 0) ArtworkCacheManager.sha256Hex(sampleA)
                    else ArtworkCacheManager.sha256Hex(sampleB)
                }
            }
            val results = pool.invokeAll(tasks).map { it.get() }
            results.forEachIndexed { idx, value ->
                val expected = if ((idx + 1) % 2 == 0) hashA else hashB
                assertEquals(expected, value)
            }
        } finally {
            pool.shutdownNow()
        }
    }

    @Test
    fun saveEmbeddedArtwork_storesInPersistentFilesDirOutsideCacheDir_andSurvivesClearCache() {
        val filesDir = tempFolder.newFolder("files")
        val cacheDir = tempFolder.newFolder("cache")
        val manager = createManager(filesDir, cacheDir)

        val jpegA = fakeJpegBytes("cover-art-alpha")
        val savedPath = manager.saveEmbeddedArtwork(jpegA)
        assertNotNull(savedPath)

        val savedFile = File(savedPath!!)
        assertTrue("Artwork file must exist on disk", savedFile.exists())
        assertTrue("Artwork must reside in persistent filesDir", manager.isPersistentArtworkPath(savedPath))
        assertFalse("Artwork must never reside in cacheDir", manager.isLegacyCachePath(savedPath))
        assertTrue(
            "Saved path must start with filesDir/embedded_artwork",
            savedFile.canonicalPath.startsWith(File(filesDir, "embedded_artwork").canonicalPath)
        )

        // Simulate Android Settings -> Clear cache (deletes everything inside cacheDir)
        assertTrue(cacheDir.deleteRecursively())
        assertFalse(cacheDir.exists())

        // Permanent artwork in filesDir must remain completely untouched
        assertTrue("Artwork must survive cacheDir deletion", savedFile.exists())
        assertTrue("Artwork must remain valid after Clear cache", manager.isValidArtworkFile(savedFile))
        assertArrayEquals(jpegA, savedFile.readBytes())
        assertEquals(savedPath, manager.resolvePersistentPathIfAvailable(savedPath))
    }

    @Test
    fun saveEmbeddedArtwork_deduplicatesIdenticalArtworkAcrossConcurrentThreads() {
        val filesDir = tempFolder.newFolder("files_dedup")
        val cacheDir = tempFolder.newFolder("cache_dedup")
        val manager = createManager(filesDir, cacheDir)

        val albumCoverA = fakeJpegBytes("shared-album-cover-A")
        val albumCoverB = fakeJpegBytes("shared-album-cover-B")

        val pool = Executors.newFixedThreadPool(6)
        try {
            val tasks = (1..24).map { idx ->
                Callable {
                    manager.saveEmbeddedArtwork(if (idx % 2 == 0) albumCoverA else albumCoverB)
                }
            }
            val paths = pool.invokeAll(tasks).map { it.get() }
            val distinctPaths = paths.filterNotNull().toSet()
            assertEquals("24 tracks sharing 2 covers must produce exactly 2 deduplicated files", 2, distinctPaths.size)

            val filesOnDisk = File(filesDir, ArtworkCacheManager.ARTWORK_DIR_NAME).listFiles().orEmpty()
            assertEquals("No leftover .tmp or duplicate files allowed", 2, filesOnDisk.size)
            assertTrue(filesOnDisk.all { it.name.endsWith(".jpg") && manager.isValidArtworkFile(it) })
        } finally {
            pool.shutdownNow()
        }
    }

    @Test
    fun migrateLegacyCacheDirectory_movesValidArtwork_deduplicates_andCleansCorruptFiles() {
        val filesDir = tempFolder.newFolder("files_mig")
        val cacheDir = tempFolder.newFolder("cache_mig")
        val legacyDir = File(cacheDir, ArtworkCacheManager.ARTWORK_DIR_NAME).apply { mkdirs() }
        val persistentDir = File(filesDir, ArtworkCacheManager.ARTWORK_DIR_NAME).apply { mkdirs() }

        val jpeg1 = fakeJpegBytes("legacy-cover-1")
        val hash1 = ArtworkCacheManager.sha256Hex(jpeg1)
        val legacyFile1 = File(legacyDir, "$hash1.jpg").apply { writeBytes(jpeg1) }

        val jpeg2 = fakeJpegBytes("already-persistent-cover-2")
        val hash2 = ArtworkCacheManager.sha256Hex(jpeg2)
        val legacyFile2 = File(legacyDir, "$hash2.jpg").apply { writeBytes(jpeg2) }
        val existingPersistent2 = File(persistentDir, "$hash2.jpg").apply { writeBytes(jpeg2) }

        val corruptLegacy = File(legacyDir, "deadbeef.jpg").apply { writeBytes(byteArrayOf(0x00, 0x01)) }
        val leftoverTemp = File(legacyDir, "partial.12.tmp").apply { writeBytes(jpeg1) }

        val manager = createManager(filesDir, cacheDir)
        val result = manager.migrateLegacyCacheDirectory()

        assertEquals(1, result.migratedFilesCount)
        assertEquals(1, result.deduplicatedFilesCount)
        assertEquals(2, result.cleanedCorruptOrTempCount)

        val migratedFile1 = File(persistentDir, "$hash1.jpg")
        assertTrue(migratedFile1.exists())
        assertArrayEquals(jpeg1, migratedFile1.readBytes())
        assertTrue(existingPersistent2.exists())

        // Old cache copies and corrupt/tmp files must be removed
        assertFalse(legacyFile1.exists())
        assertFalse(legacyFile2.exists())
        assertFalse(corruptLegacy.exists())
        assertFalse(leftoverTemp.exists())

        // Resolving the old legacy path now returns the migrated persistent path
        assertEquals(migratedFile1.absolutePath, manager.resolvePersistentPathIfAvailable(legacyFile1.absolutePath))
        assertEquals(existingPersistent2.absolutePath, manager.resolvePersistentPathIfAvailable(legacyFile2.absolutePath))

        // Clearing cacheDir afterward keeps all migrated artwork intact
        cacheDir.deleteRecursively()
        assertTrue(manager.isValidArtworkFile(migratedFile1))
        assertTrue(manager.isValidArtworkFile(existingPersistent2))
    }

    @Test
    fun resolvePersistentPathIfAvailable_returnsNullForMissingOrCorruptedArtwork() {
        val filesDir = tempFolder.newFolder("files_corrupt")
        val cacheDir = tempFolder.newFolder("cache_corrupt")
        val manager = createManager(filesDir, cacheDir)

        val missingLegacy = File(cacheDir, "${ArtworkCacheManager.ARTWORK_DIR_NAME}/missing_hash.jpg").absolutePath
        assertNull(manager.resolvePersistentPathIfAvailable(missingLegacy))

        val corruptPersistent = File(manager.artworkDir, "corrupt_hash.jpg").apply {
            writeBytes(byteArrayOf(0x11, 0x22, 0x33, 0x44)) // Invalid magic header
        }
        assertNull(manager.resolvePersistentPathIfAvailable(corruptPersistent.absolutePath))
        assertFalse("Corrupted persistent file should be cleaned up to allow clean recovery", corruptPersistent.exists())
    }
}
