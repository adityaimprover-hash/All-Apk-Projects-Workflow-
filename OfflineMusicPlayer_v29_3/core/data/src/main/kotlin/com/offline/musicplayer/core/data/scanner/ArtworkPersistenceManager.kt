package com.offline.musicplayer.core.data.scanner

import android.net.Uri
import com.offline.musicplayer.core.data.local.dao.SongArtworkRecord
import com.offline.musicplayer.core.data.local.dao.SongDao
import com.offline.musicplayer.core.metadata.ArtworkCacheManager
import com.offline.musicplayer.core.metadata.EmbeddedArtworkExtractionResult
import com.offline.musicplayer.core.metadata.MetadataExtractor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

data class ArtworkMigrationSummary(
    val migratedFilesCount: Int,
    val deduplicatedFilesCount: Int,
    val updatedDatabasePathsCount: Int,
    val missingRecords: List<SongArtworkRecord>
)

data class ArtworkRecoverySummary(
    val attemptedCount: Int,
    val recoveredCount: Int,
    val clearedMissingCount: Int,
    val unavailableSourceCount: Int
)

interface ArtworkRecordStore {
    suspend fun getSongsWithArtwork(): List<SongArtworkRecord>
    suspend fun updateArtworkPaths(updates: Map<Long, String?>)
}

fun interface EmbeddedArtworkRecoverer {
    suspend fun recoverArtwork(contentUri: String, displayName: String): EmbeddedArtworkExtractionResult
}

/**
 * Pure-Kotlin coordinator for migrating legacy cache-based embedded artwork to persistent
 * internal storage and performing targeted per-track recovery for missing or corrupted files
 * without triggering a full library rescan.
 */
class ArtworkMigrationEngine(
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val recoveryConcurrency: Int = 3,
    private val firstRecoveryBatchSize: Int = 12,
    private val nextRecoveryBatchSize: Int = 30
) {
    /**
     * Phase 1 (fast, non-destructive):
     * - Migrates any existing files in `cacheDir/embedded_artwork` to `filesDir/embedded_artwork`.
     * - Updates Room `artworkPath` references to their persistent paths in batched transactions.
     * - Identifies only songs whose artwork file is genuinely missing or corrupted on disk.
     */
    suspend fun migrateExistingArtwork(
        artworkCacheManager: ArtworkCacheManager,
        recordStore: ArtworkRecordStore
    ): ArtworkMigrationSummary = withContext(ioDispatcher) {
        val dirMigration = artworkCacheManager.migrateLegacyCacheDirectory()
        val records = recordStore.getSongsWithArtwork()
        if (records.isEmpty()) {
            return@withContext ArtworkMigrationSummary(
                migratedFilesCount = dirMigration.migratedFilesCount,
                deduplicatedFilesCount = dirMigration.deduplicatedFilesCount,
                updatedDatabasePathsCount = 0,
                missingRecords = emptyList()
            )
        }

        val pathUpdates = LinkedHashMap<Long, String?>()
        val missingRecords = ArrayList<SongArtworkRecord>()

        for (record in records) {
            val currentPath = record.artworkPath
            if (currentPath.isNullOrBlank()) continue

            val persistentPath = artworkCacheManager.resolvePersistentPathIfAvailable(currentPath)
            if (persistentPath != null) {
                if (persistentPath != currentPath) {
                    pathUpdates[record.id] = persistentPath
                }
            } else {
                missingRecords.add(record)
            }
        }

        if (pathUpdates.isNotEmpty()) {
            val entries = pathUpdates.entries.toList()
            entries.chunked(500).forEach { chunk ->
                val batch = LinkedHashMap<Long, String?>(chunk.size)
                for (entry in chunk) {
                    batch[entry.key] = entry.value
                }
                recordStore.updateArtworkPaths(batch)
            }
        }

        ArtworkMigrationSummary(
            migratedFilesCount = dirMigration.migratedFilesCount,
            deduplicatedFilesCount = dirMigration.deduplicatedFilesCount,
            updatedDatabasePathsCount = pathUpdates.size,
            missingRecords = missingRecords
        )
    }

    /**
     * Phase 2 (targeted background recovery):
     * Re-extracts embedded artwork ONLY for [missingRecords] from their original audio files,
     * saving deduplicated SHA-256 files into persistent storage and updating Room progressively.
     */
    suspend fun recoverMissingArtwork(
        missingRecords: List<SongArtworkRecord>,
        recoverer: EmbeddedArtworkRecoverer,
        recordStore: ArtworkRecordStore
    ): ArtworkRecoverySummary = withContext(ioDispatcher) {
        if (missingRecords.isEmpty()) {
            return@withContext ArtworkRecoverySummary(0, 0, 0, 0)
        }

        val semaphore = Semaphore(recoveryConcurrency.coerceAtLeast(1))
        val resultsChannel = Channel<Pair<Long, EmbeddedArtworkExtractionResult>>(
            capacity = maxOf(nextRecoveryBatchSize, 16)
        )

        var recoveredCount = 0
        var clearedMissingCount = 0
        var unavailableSourceCount = 0

        coroutineScope {
            val producer = launch(ioDispatcher) {
                try {
                    coroutineScope {
                        for (record in missingRecords) {
                            semaphore.acquire()
                            launch(ioDispatcher) {
                                try {
                                    val displayName = record.filePath.substringAfterLast('/').ifBlank { "audio" }
                                    val outcome = try {
                                        recoverer.recoverArtwork(record.contentUri, displayName)
                                    } catch (e: CancellationException) {
                                        throw e
                                    } catch (_: Exception) {
                                        EmbeddedArtworkExtractionResult.SourceUnavailable
                                    }
                                    resultsChannel.send(record.id to outcome)
                                } finally {
                                    semaphore.release()
                                }
                            }
                        }
                    }
                } finally {
                    resultsChannel.close()
                }
            }

            val pendingDbUpdates = LinkedHashMap<Long, String?>(nextRecoveryBatchSize)
            var currentBatchTarget = firstRecoveryBatchSize

            suspend fun flushUpdates() {
                if (pendingDbUpdates.isEmpty()) return
                val snapshot = LinkedHashMap(pendingDbUpdates)
                pendingDbUpdates.clear()
                recordStore.updateArtworkPaths(snapshot)
            }

            for ((songId, outcome) in resultsChannel) {
                when (outcome) {
                    is EmbeddedArtworkExtractionResult.Found -> {
                        pendingDbUpdates[songId] = outcome.artworkPath
                        recoveredCount++
                    }
                    is EmbeddedArtworkExtractionResult.NoEmbeddedArtwork -> {
                        pendingDbUpdates[songId] = null
                        clearedMissingCount++
                    }
                    is EmbeddedArtworkExtractionResult.SourceUnavailable -> {
                        unavailableSourceCount++
                    }
                }
                if (pendingDbUpdates.size >= currentBatchTarget) {
                    flushUpdates()
                    currentBatchTarget = nextRecoveryBatchSize
                }
            }
            flushUpdates()
            producer.join()
        }

        ArtworkRecoverySummary(
            attemptedCount = missingRecords.size,
            recoveredCount = recoveredCount,
            clearedMissingCount = clearedMissingCount,
            unavailableSourceCount = unavailableSourceCount
        )
    }
}

@Singleton
class ArtworkPersistenceManager @Inject constructor(
    private val artworkCacheManager: ArtworkCacheManager,
    private val songDao: SongDao,
    private val metadataExtractor: MetadataExtractor
) {
    private val migrationMutex = Mutex()
    private val recoveryMutex = Mutex()
    private val engine = ArtworkMigrationEngine()

    private val recordStore = object : ArtworkRecordStore {
        override suspend fun getSongsWithArtwork(): List<SongArtworkRecord> =
            songDao.getSongsWithArtwork()

        override suspend fun updateArtworkPaths(updates: Map<Long, String?>) {
            songDao.updateArtworkPaths(updates)
        }
    }

    private val recoverer = EmbeddedArtworkRecoverer { contentUri, displayName ->
        metadataExtractor.extractEmbeddedArtwork(Uri.parse(contentUri), displayName)
    }

    suspend fun migrateExistingArtwork(): ArtworkMigrationSummary = migrationMutex.withLock {
        engine.migrateExistingArtwork(artworkCacheManager, recordStore)
    }

    suspend fun recoverMissingArtwork(missingRecords: List<SongArtworkRecord>): ArtworkRecoverySummary =
        recoveryMutex.withLock {
            engine.recoverMissingArtwork(missingRecords, recoverer, recordStore)
        }
}
