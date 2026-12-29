package com.offline.musicplayer.core.metadata

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class ArtworkStoragePersistenceTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun persistentArtwork_survivesCacheDirClear_andRejectsLegacyCachePaths() {
        val fakeFilesDir = tempFolder.newFolder("files")
        val fakeCacheDir = tempFolder.newFolder("cache")
        val persistentDir = File(fakeFilesDir, ArtworkStorageHelper.PERSISTENT_ARTWORK_DIR_NAME).apply { mkdirs() }
        val legacyCacheDir = File(fakeCacheDir, ArtworkStorageHelper.LEGACY_CACHE_ARTWORK_DIR_NAME).apply { mkdirs() }

        val persistentArt = File(persistentDir, "cover_a.jpg")
        val legacyCacheArt = File(legacyCacheDir, "cover_legacy.jpg")

        assertTrue(ArtworkStorageHelper.writeFileAtomically(persistentArt) { out ->
            out.write(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0x01, 0x02, 0xFF.toByte(), 0xD9.toByte()))
            true
        })
        legacyCacheArt.writeBytes(byteArrayOf(1, 2, 3, 4))

        assertFalse(ArtworkStorageHelper.isPersistentArtworkValid(legacyCacheArt.absolutePath, persistentDir))
        assertTrue(ArtworkStorageHelper.isPersistentArtworkValid(persistentArt.absolutePath, persistentDir))

        // Simulate Android Settings -> App Storage -> Clear Cache
        assertTrue(fakeCacheDir.deleteRecursively())
        assertFalse(legacyCacheArt.exists())

        assertTrue(persistentArt.exists())
        assertTrue(ArtworkStorageHelper.isPersistentArtworkValid(persistentArt.absolutePath, persistentDir))
    }

    @Test
    fun atomicWrite_rejectsFailedOrEmptyWritesWithoutLeavingCorruptFiles() {
        val persistentDir = tempFolder.newFolder("artwork_atomic")
        val target = File(persistentDir, "broken.jpg")

        val emptyOk = ArtworkStorageHelper.writeFileAtomically(target) { true }
        assertFalse("Zero-byte write must fail", emptyOk)
        assertFalse("Zero-byte file must not remain", target.exists())

        val failedOk = ArtworkStorageHelper.writeFileAtomically(target) { out ->
            out.write(byteArrayOf(1, 2, 3))
            false
        }
        assertFalse("Failed compressor write must return false", failedOk)
        assertFalse("Target file must not exist after failed write", target.exists())
        assertEquals("No stale .tmp files should remain", 0, persistentDir.listFiles()?.size ?: 0)
    }

    @Test
    fun orphanPruning_neverDeletesInFlightOrRecentFilesWhileDbUpdatesAreInProgress() {
        val persistentDir = tempFolder.newFolder("artwork_prune_race_safe")
        val nowMs = 1_750_000_000_000L
        val oldTimestamp = nowMs - 120_000L // 2 minutes old (past 60s grace window)
        val freshTimestamp = nowMs - 5_000L  // 5 seconds old (inside 60s grace window)

        val committedActive = File(persistentDir, "active.jpg").apply {
            writeBytes(byteArrayOf(1, 2, 3))
            setLastModified(oldTimestamp)
        }
        // Written to disk by an in-flight DB update (NOT in activePaths yet, old mtime, but in protectedPaths!)
        val inFlightProtected = File(persistentDir, "inflight.jpg").apply {
            writeBytes(byteArrayOf(4, 5, 6))
            setLastModified(oldTimestamp)
        }
        // Newly written file still within grace window (e.g., concurrent write)
        val freshFile = File(persistentDir, "fresh.jpg").apply {
            writeBytes(byteArrayOf(7, 8, 9))
            setLastModified(freshTimestamp)
        }
        val activeTmp = File(persistentDir, "writing.jpg.1.tmp").apply {
            writeBytes(byteArrayOf(10, 11))
            setLastModified(freshTimestamp)
        }
        // Truly stale unreferenced orphan and stale abandoned .tmp file
        val staleOrphan = File(persistentDir, "stale_orphan.jpg").apply {
            writeBytes(byteArrayOf(12, 13))
            setLastModified(oldTimestamp)
        }
        val staleTmp = File(persistentDir, "abandoned.jpg.2.tmp").apply {
            writeBytes(byteArrayOf(14, 15))
            setLastModified(oldTimestamp)
        }

        val deleted = ArtworkStorageHelper.pruneOrphanedFiles(
            persistentDir = persistentDir,
            activePaths = setOf(committedActive.absolutePath),
            protectedPaths = setOf(inFlightProtected.absolutePath),
            gracePeriodMs = ArtworkStorageHelper.DEFAULT_PRUNE_GRACE_PERIOD_MS,
            nowMs = nowMs
        )

        assertEquals("Only staleOrphan and staleTmp should be pruned", 2, deleted)
        assertTrue("Active DB file must remain", committedActive.exists())
        assertTrue("In-flight protected file must NOT be pruned during DB update", inFlightProtected.exists())
        assertTrue("Freshly written file inside grace window must NOT be pruned", freshFile.exists())
        assertTrue("Active .tmp file inside grace window must NOT be pruned", activeTmp.exists())
        assertFalse("Stale unreferenced orphan must be pruned", staleOrphan.exists())
        assertFalse("Abandoned old .tmp file must be pruned", staleTmp.exists())
    }
}
