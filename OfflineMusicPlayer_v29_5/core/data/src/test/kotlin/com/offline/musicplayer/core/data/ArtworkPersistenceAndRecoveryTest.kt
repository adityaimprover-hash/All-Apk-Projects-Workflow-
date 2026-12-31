package com.offline.musicplayer.core.data

import com.offline.musicplayer.core.data.local.dao.SongArtworkRecord
import com.offline.musicplayer.core.data.scanner.ArtworkMigrationEngine
import com.offline.musicplayer.core.data.scanner.ArtworkRecordStore
import com.offline.musicplayer.core.data.scanner.EmbeddedArtworkRecoverer
import com.offline.musicplayer.core.metadata.ArtworkCacheManager
import com.offline.musicplayer.core.metadata.EmbeddedArtworkExtractionResult
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

@OptIn(ExperimentalCoroutinesApi::class)
class ArtworkPersistenceAndRecoveryTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun fakeJpeg(tag: String): ByteArray =
        byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte()) +
            tag.toByteArray() +
            byteArrayOf(0xFF.toByte(), 0xD9.toByte())

    private fun createArtworkManager(filesDir: File, cacheDir: File): ArtworkCacheManager =
        ArtworkCacheManager.createForTesting(
            persistentDir = File(filesDir, ArtworkCacheManager.ARTWORK_DIR_NAME),
            legacyCacheDir = File(cacheDir, ArtworkCacheManager.ARTWORK_DIR_NAME),
            imageEncoder = { bytes, dest ->
                dest.writeBytes(bytes)
                true
            }
        )

    private class InMemoryArtworkRecordStore(initial: List<SongArtworkRecord>) : ArtworkRecordStore {
        private val lock = Any()
        val recordsById = LinkedHashMap<Long, SongArtworkRecord>().apply {
            initial.forEach { put(it.id, it) }
        }
        val batchUpdateCalls = AtomicInteger(0)

        override suspend fun getSongsWithArtwork(): List<SongArtworkRecord> = synchronized(lock) {
            recordsById.values.filter { !it.artworkPath.isNullOrBlank() }
        }

        override suspend fun updateArtworkPaths(updates: Map<Long, String?>) {
            if (updates.isEmpty()) return
            batchUpdateCalls.incrementAndGet()
            synchronized(lock) {
                for ((id, newPath) in updates) {
                    val existing = recordsById[id] ?: continue
                    recordsById[id] = existing.copy(artworkPath = newPath)
                }
            }
        }
    }

    @Test
    fun migrateExistingArtwork_updatesDbPathsToPersistentStorage_andSurvivesClearCache() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val filesDir = tempFolder.newFolder("files_db_mig")
        val cacheDir = tempFolder.newFolder("cache_db_mig")
        val legacyDir = File(cacheDir, ArtworkCacheManager.ARTWORK_DIR_NAME).apply { mkdirs() }

        val coverBytes = fakeJpeg("shared-album-cover")
        val coverHash = ArtworkCacheManager.sha256Hex(coverBytes)
        val legacyFile = File(legacyDir, "$coverHash.jpg").apply { writeBytes(coverBytes) }

        val store = InMemoryArtworkRecordStore(
            listOf(
                SongArtworkRecord(1L, "content://media/1", "/Music/Track1.flac", legacyFile.absolutePath),
                SongArtworkRecord(2L, "content://media/2", "/Music/Track2.flac", legacyFile.absolutePath)
            )
        )

        val manager = createArtworkManager(filesDir, cacheDir)
        val engine = ArtworkMigrationEngine(ioDispatcher = dispatcher)
        val summary = engine.migrateExistingArtwork(manager, store)

        assertEquals(1, summary.migratedFilesCount)
        assertEquals(2, summary.updatedDatabasePathsCount)
        assertTrue("No songs should need audio re-extraction when legacy files exist", summary.missingRecords.isEmpty())

        val newPath1 = store.recordsById[1L]?.artworkPath
        val newPath2 = store.recordsById[2L]?.artworkPath
        assertNotNull(newPath1)
        assertEquals("Both tracks must share the same deduplicated persistent path", newPath1, newPath2)
        assertTrue(manager.isPersistentArtworkPath(newPath1))
        assertFalse(manager.isLegacyCachePath(newPath1))

        // Simulate Android Settings -> Clear cache
        cacheDir.deleteRecursively()
        assertTrue("Migrated artwork must remain valid after Clear cache", manager.isValidArtworkFile(File(newPath1!!)))
    }

    @Test
    fun recoverMissingArtwork_recoversOnlyMissingOrCorruptedTracks_withoutFullRescan() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val filesDir = tempFolder.newFolder("files_rec")
        val cacheDir = tempFolder.newFolder("cache_rec")
        val manager = createArtworkManager(filesDir, cacheDir)

        // Track 1 & 2: Already valid in persistent filesDir -> must NEVER be re-extracted
        val validArtPath = manager.saveEmbeddedArtwork(fakeJpeg("already-valid"))!!

        // Track 3 & 4: Legacy cache paths whose files were wiped by Android Clear Cache (share same album cover)
        val wipedPath1 = File(cacheDir, "${ArtworkCacheManager.ARTWORK_DIR_NAME}/wiped_a.jpg").absolutePath
        val wipedPath2 = File(cacheDir, "${ArtworkCacheManager.ARTWORK_DIR_NAME}/wiped_b.jpg").absolutePath

        // Track 5: Corrupted 0-byte persistent file -> must be recovered (readable source has no embedded art -> cleared to null)
        val corruptFile = File(manager.artworkDir, "corrupt.jpg").apply { writeBytes(ByteArray(0)) }

        // Track 6: Wiped path whose audio file is temporarily unavailable -> kept safely without crashing
        val unavailablePath = File(cacheDir, "${ArtworkCacheManager.ARTWORK_DIR_NAME}/unavail.jpg").absolutePath

        val store = InMemoryArtworkRecordStore(
            listOf(
                SongArtworkRecord(1L, "content://media/1", "/Music/Valid1.flac", validArtPath),
                SongArtworkRecord(2L, "content://media/2", "/Music/Valid2.flac", validArtPath),
                SongArtworkRecord(3L, "content://media/3", "/Music/AlbumX_1.flac", wipedPath1),
                SongArtworkRecord(4L, "content://media/4", "/Music/AlbumX_2.flac", wipedPath2),
                SongArtworkRecord(5L, "content://media/5", "/Music/NoArtNow.mp3", corruptFile.absolutePath),
                SongArtworkRecord(6L, "content://media/6", "/Music/Unmounted.flac", unavailablePath)
            )
        )

        val engine = ArtworkMigrationEngine(ioDispatcher = dispatcher, recoveryConcurrency = 2)
        val migration = engine.migrateExistingArtwork(manager, store)

        // Only the 4 missing/corrupted tracks (3, 4, 5, 6) are scheduled for targeted recovery
        assertEquals(setOf(3L, 4L, 5L, 6L), migration.missingRecords.map { it.id }.toSet())

        val recoveredAlbumCover = fakeJpeg("recovered-album-x")
        val extractionAttempts = AtomicInteger(0)
        val recoverer = EmbeddedArtworkRecoverer { uri, _ ->
            extractionAttempts.incrementAndGet()
            when (uri) {
                "content://media/3", "content://media/4" -> {
                    val saved = manager.saveEmbeddedArtwork(recoveredAlbumCover)!!
                    EmbeddedArtworkExtractionResult.Found(saved)
                }
                "content://media/5" -> EmbeddedArtworkExtractionResult.NoEmbeddedArtwork
                else -> EmbeddedArtworkExtractionResult.SourceUnavailable
            }
        }

        val recovery = engine.recoverMissingArtwork(migration.missingRecords, recoverer, store)
        assertEquals("Only missing/corrupted tracks must be extracted (not valid tracks 1 & 2)", 4, extractionAttempts.get())
        assertEquals(4, recovery.attemptedCount)
        assertEquals(2, recovery.recoveredCount)
        assertEquals(1, recovery.clearedMissingCount)
        assertEquals(1, recovery.unavailableSourceCount)

        // Tracks 1 & 2 remain untouched
        assertEquals(validArtPath, store.recordsById[1L]?.artworkPath)
        assertEquals(validArtPath, store.recordsById[2L]?.artworkPath)

        // Tracks 3 & 4 recovered to the exact same SHA-256 deduplicated persistent file
        val recPath3 = store.recordsById[3L]?.artworkPath
        val recPath4 = store.recordsById[4L]?.artworkPath
        assertNotNull(recPath3)
        assertEquals(recPath3, recPath4)
        assertTrue(manager.isPersistentArtworkPath(recPath3))
        assertTrue(manager.isValidArtworkFile(File(recPath3!!)))

        // Track 5 cleared safely to null since readable source has no embedded art
        assertNull(store.recordsById[5L]?.artworkPath)

        // Track 6 preserved safely so future recovery can retry when storage returns
        assertEquals(unavailablePath, store.recordsById[6L]?.artworkPath)

        // Clearing cacheDir afterward leaves all recovered & existing artwork intact
        cacheDir.deleteRecursively()
        assertTrue(manager.isValidArtworkFile(File(validArtPath)))
        assertTrue(manager.isValidArtworkFile(File(recPath3)))
    }
}
