package com.offline.musicplayer.core.data.scanner

import com.offline.musicplayer.core.data.local.dao.SongScanFingerprint
import com.offline.musicplayer.core.data.local.entity.SongEntity
import com.offline.musicplayer.core.metadata.ExtractedMetadata
import com.offline.musicplayer.core.model.AudioFormatSupport
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicLong

data class ProgressiveScanConfig(
    val firstSeedBatchSize: Int = 20,
    val nextSeedBatchSize: Int = 120,
    val firstEnrichBatchSize: Int = 12,
    val nextEnrichBatchSize: Int = 40,
    val metadataConcurrency: Int = 3,
    val staleDeleteChunkSize: Int = 500
)

fun interface CandidateMetadataReader {
    suspend fun extract(candidate: ScanCandidate): ExtractedMetadata
}

interface ScanPersistenceAdapter {
    suspend fun getAllScanFingerprints(): List<SongScanFingerprint>
    suspend fun upsertBatchPreservingUserState(songs: List<SongEntity>)
    suspend fun deleteByIds(ids: List<Long>)
}

interface AudioDiscoverySource {
    suspend fun streamMediaStore(onDiscovered: suspend (ScanCandidate) -> Unit)
    suspend fun streamCustomFolders(onDiscovered: suspend (ScanCandidate) -> Unit)
}

/**
 * Pure-Kotlin progressive scanning & pipelined metadata enrichment engine.
 *
 * Stage 1: Streams MediaStore rows and immediately inserts newly discovered songs in a small
 *          first batch (default 20, then 120) with a PENDING_METADATA_SENTINEL dateModifiedSec
 *          so the user sees and can play songs almost instantaneously on first install.
 * Stage 2: Enriches new/modified/pending MediaStore tracks using bounded concurrency (default 3)
 *          over a coroutine Channel, flushing progressive batches (first 12, then 40) while
 *          preserving user state (favorites, lastPlayedAtMs, IDs).
 * Stage 3: Walks SAF custom folders non-blockingly after MediaStore, deduplicating against
 *          already-discovered URIs and (displayName, fileSize) pairs before enriching & upserting.
 * Stage 4: Deletes stale songs that no longer exist on storage in 500-row batches.
 */
class ProgressiveScanEngine(
    private val config: ProgressiveScanConfig = ProgressiveScanConfig(),
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val clockNanos: () -> Long = { System.nanoTime() }
) {
    suspend fun runScan(
        discoverySource: AudioDiscoverySource,
        metadataReader: CandidateMetadataReader,
        persistence: ScanPersistenceAdapter,
        onProgress: (ScanProgress) -> Unit = {}
    ): ScanPerformanceMetrics = withContext(ioDispatcher) {
        val scanStartNs = clockNanos()
        var firstBatchCommittedNs = -1L

        val existingFingerprints = persistence.getAllScanFingerprints()
            .associateBy { it.contentUri }

        val discoveredUris = HashSet<String>(maxOf(existingFingerprints.size, 128))
        val discoveredNameSizeKeys = HashSet<String>(maxOf(existingFingerprints.size, 128))

        val seedBatchSizes = ArrayList<Int>()
        val enrichmentBatchSizes = ArrayList<Int>()

        var totalDiscovered = 0
        var fastSeededCount = 0
        var skippedUnchangedCount = 0
        var metadataExtractedCount = 0
        val metadataExtractTotalNs = AtomicLong(0L)

        val mediaStoreToEnrich = ArrayList<ScanCandidate>()
        val seedBuffer = ArrayList<ScanEntity>(config.nextSeedBatchSize)
        var currentSeedTarget = config.firstSeedBatchSize

        suspend fun flushSeedBuffer() {
            if (seedBuffer.isEmpty()) return
            val batch = ArrayList(seedBuffer)
            seedBuffer.clear()
            persistence.upsertBatchPreservingUserState(batch)
            if (firstBatchCommittedNs < 0L) {
                firstBatchCommittedNs = clockNanos()
            }
            seedBatchSizes.add(batch.size)
            fastSeededCount += batch.size
            onProgress(
                ScanProgress(
                    isScanning = true,
                    phase = ScanPhase.DISCOVERING,
                    discoveredCount = totalDiscovered,
                    enrichedCount = metadataExtractedCount,
                    totalToEnrich = mediaStoreToEnrich.size
                )
            )
        }

        // Stage 1: Streaming MediaStore discovery + immediate progressive fast-seeding
        onProgress(ScanProgress(isScanning = true, phase = ScanPhase.DISCOVERING))
        discoverySource.streamMediaStore { candidate ->
            if (!discoveredUris.add(candidate.contentUri)) return@streamMediaStore
            totalDiscovered++
            if (candidate.fileSizeBytes > 0L) {
                discoveredNameSizeKeys.add(dedupNameSizeKey(candidate.displayName, candidate.fileSizeBytes))
            }

            val existing = existingFingerprints[candidate.contentUri]
            val unchanged = isUnchanged(existing, candidate)
            if (unchanged) {
                skippedUnchangedCount++
                return@streamMediaStore
            }

            mediaStoreToEnrich.add(candidate)

            // Only fast-seed songs not yet in Room so first-install displays immediately
            // without overwriting already-enriched metadata on modified tracks.
            if (existing == null) {
                seedBuffer.add(buildFastSeedEntity(candidate))
                if (seedBuffer.size >= currentSeedTarget) {
                    flushSeedBuffer()
                    currentSeedTarget = config.nextSeedBatchSize
                }
            }
        }
        flushSeedBuffer()

        // Helper for controlled-concurrency pipelined metadata extraction + progressive Room upserts
        suspend fun enrichCandidates(
            candidates: List<ScanCandidate>,
            phase: ScanPhase,
            totalExpected: Int
        ) {
            if (candidates.isEmpty()) return
            onProgress(
                ScanProgress(
                    isScanning = true,
                    phase = phase,
                    discoveredCount = totalDiscovered,
                    enrichedCount = metadataExtractedCount,
                    totalToEnrich = totalExpected
                )
            )

            val concurrency = config.metadataConcurrency.coerceAtLeast(1)
            val semaphore = Semaphore(concurrency)
            val enrichedChannel = Channel<SongEntity>(capacity = maxOf(config.nextEnrichBatchSize, 32))

            coroutineScope {
                val producer = launch(ioDispatcher) {
                    try {
                        coroutineScope {
                            for (candidate in candidates) {
                                semaphore.acquire()
                                launch(ioDispatcher) {
                                    try {
                                        val existing = existingFingerprints[candidate.contentUri]
                                        val extractStartNs = clockNanos()
                                        val meta = try {
                                            metadataReader.extract(candidate)
                                        } catch (e: CancellationException) {
                                            throw e
                                        } catch (_: Exception) {
                                            fallbackExtractedMetadata(candidate)
                                        }
                                        metadataExtractTotalNs.addAndGet(clockNanos() - extractStartNs)
                                        enrichedChannel.send(buildEnrichedEntity(candidate, meta, existing))
                                    } finally {
                                        semaphore.release()
                                    }
                                }
                            }
                        }
                    } finally {
                        enrichedChannel.close()
                    }
                }

                val enrichBuffer = ArrayList<SongEntity>(config.nextEnrichBatchSize)
                var currentEnrichTarget = if (enrichmentBatchSizes.isEmpty()) {
                    config.firstEnrichBatchSize
                } else {
                    config.nextEnrichBatchSize
                }

                suspend fun flushEnrichBuffer() {
                    if (enrichBuffer.isEmpty()) return
                    val batch = ArrayList(enrichBuffer)
                    enrichBuffer.clear()
                    persistence.upsertBatchPreservingUserState(batch)
                    if (firstBatchCommittedNs < 0L) {
                        firstBatchCommittedNs = clockNanos()
                    }
                    enrichmentBatchSizes.add(batch.size)
                    metadataExtractedCount += batch.size
                    onProgress(
                        ScanProgress(
                            isScanning = true,
                            phase = phase,
                            discoveredCount = totalDiscovered,
                            enrichedCount = metadataExtractedCount,
                            totalToEnrich = totalExpected
                        )
                    )
                }

                for (entity in enrichedChannel) {
                    enrichBuffer.add(entity)
                    if (enrichBuffer.size >= currentEnrichTarget) {
                        flushEnrichBuffer()
                        currentEnrichTarget = config.nextEnrichBatchSize
                    }
                }
                flushEnrichBuffer()
                producer.join()
            }
        }

        // Stage 2: Controlled-concurrency progressive metadata enrichment for MediaStore tracks
        enrichCandidates(
            candidates = mediaStoreToEnrich,
            phase = ScanPhase.ENRICHING,
            totalExpected = mediaStoreToEnrich.size
        )

        // Stage 3: Non-blocking SAF custom-folder discovery, deduplication, and progressive enrichment
        onProgress(
            ScanProgress(
                isScanning = true,
                phase = ScanPhase.SCANNING_CUSTOM_FOLDERS,
                discoveredCount = totalDiscovered,
                enrichedCount = metadataExtractedCount,
                totalToEnrich = mediaStoreToEnrich.size
            )
        )
        val safToEnrich = ArrayList<ScanCandidate>()
        discoverySource.streamCustomFolders { candidate ->
            if (candidate.contentUri in discoveredUris) return@streamCustomFolders
            if (candidate.fileSizeBytes > 0L &&
                dedupNameSizeKey(candidate.displayName, candidate.fileSizeBytes) in discoveredNameSizeKeys
            ) {
                // Already indexed via MediaStore; prevent duplicate song entry.
                return@streamCustomFolders
            }
            discoveredUris.add(candidate.contentUri)
            if (candidate.fileSizeBytes > 0L) {
                discoveredNameSizeKeys.add(dedupNameSizeKey(candidate.displayName, candidate.fileSizeBytes))
            }
            totalDiscovered++

            val existing = existingFingerprints[candidate.contentUri]
            if (isUnchanged(existing, candidate)) {
                skippedUnchangedCount++
                return@streamCustomFolders
            }

            safToEnrich.add(candidate)
            if (existing == null) {
                seedBuffer.add(buildFastSeedEntity(candidate))
                if (seedBuffer.size >= config.firstSeedBatchSize) {
                    flushSeedBuffer()
                }
            }
        }
        flushSeedBuffer()

        enrichCandidates(
            candidates = safToEnrich,
            phase = ScanPhase.SCANNING_CUSTOM_FOLDERS,
            totalExpected = mediaStoreToEnrich.size + safToEnrich.size
        )

        // Stage 4: Stale song removal
        onProgress(
            ScanProgress(
                isScanning = true,
                phase = ScanPhase.CLEANING_UP,
                discoveredCount = totalDiscovered,
                enrichedCount = metadataExtractedCount,
                totalToEnrich = mediaStoreToEnrich.size + safToEnrich.size
            )
        )
        val staleIds = existingFingerprints.values
            .filter { it.contentUri !in discoveredUris }
            .map { it.id }

        if (staleIds.isNotEmpty()) {
            staleIds.chunked(config.staleDeleteChunkSize.coerceAtLeast(1)).forEach { batch ->
                persistence.deleteByIds(batch)
            }
        }

        val scanEndNs = clockNanos()
        val totalMs = nanosToMs(scanEndNs - scanStartNs)
        val firstBatchMs = if (firstBatchCommittedNs >= 0L) {
            nanosToMs(firstBatchCommittedNs - scanStartNs)
        } else {
            totalMs
        }

        onProgress(
            ScanProgress(
                isScanning = false,
                phase = ScanPhase.COMPLETED,
                discoveredCount = totalDiscovered,
                enrichedCount = metadataExtractedCount,
                totalToEnrich = mediaStoreToEnrich.size + safToEnrich.size
            )
        )

        ScanPerformanceMetrics(
            totalDiscovered = totalDiscovered,
            fastSeededCount = fastSeededCount,
            metadataExtractedCount = metadataExtractedCount,
            skippedUnchangedCount = skippedUnchangedCount,
            staleRemovedCount = staleIds.size,
            timeToFirstSongMs = firstBatchMs,
            timeToFirstBatchMs = firstBatchMs,
            totalScanTimeMs = totalMs,
            metadataExtractionTimeMs = nanosToMs(metadataExtractTotalNs.get()),
            seedBatchSizes = seedBatchSizes,
            enrichmentBatchSizes = enrichmentBatchSizes
        )
    }

    private fun isUnchanged(existing: SongScanFingerprint?, candidate: ScanCandidate): Boolean {
        if (existing == null) return false
        if (existing.dateModifiedSec == PENDING_METADATA_SENTINEL) return false
        return existing.dateModifiedSec == candidate.dateModifiedSec &&
            existing.fileSizeBytes == candidate.fileSizeBytes
    }

    private fun buildFastSeedEntity(candidate: ScanCandidate): SongEntity {
        val fallbackTitle = AudioFormatSupport.fallbackTitleFromFileName(candidate.displayName)
        val cleanArtist = candidate.basicArtist.takeUnless { it.equals("<unknown>", ignoreCase = true) }.orEmpty()
        val cleanAlbum = candidate.basicAlbum.takeUnless { it.equals("<unknown>", ignoreCase = true) }.orEmpty()
        return SongEntity(
            id = candidate.id,
            contentUri = candidate.contentUri,
            filePath = candidate.filePath,
            folderPath = candidate.folderPath,
            folderName = candidate.folderName,
            title = candidate.basicTitle.ifBlank { fallbackTitle },
            artist = cleanArtist,
            album = cleanAlbum,
            albumArtist = candidate.basicAlbumArtist,
            genre = "",
            year = candidate.basicYear,
            trackNumber = candidate.basicTrackNumber,
            discNumber = "",
            composer = "",
            durationMs = candidate.basicDurationMs.coerceAtLeast(0L),
            bitrateKbps = candidate.basicBitrateKbps.coerceAtLeast(0),
            sampleRateHz = 0,
            audioCodec = candidate.inferredCodecLabel(),
            artworkPath = null,
            dateAddedSec = candidate.dateAddedSec,
            dateModifiedSec = PENDING_METADATA_SENTINEL,
            fileSizeBytes = candidate.fileSizeBytes,
            isFavorite = false,
            lastPlayedAtMs = 0L
        )
    }

    private fun buildEnrichedEntity(
        candidate: ScanCandidate,
        meta: ExtractedMetadata,
        existing: SongScanFingerprint?
    ): SongEntity {
        val fallbackTitle = AudioFormatSupport.fallbackTitleFromFileName(candidate.displayName)
        return SongEntity(
            id = existing?.id ?: candidate.id,
            contentUri = candidate.contentUri,
            filePath = candidate.filePath,
            folderPath = candidate.folderPath,
            folderName = candidate.folderName,
            title = meta.title.ifBlank { candidate.basicTitle.ifBlank { fallbackTitle } },
            artist = meta.artist.ifBlank { candidate.basicArtist.takeUnless { it.equals("<unknown>", ignoreCase = true) }.orEmpty() },
            album = meta.album.ifBlank { candidate.basicAlbum.takeUnless { it.equals("<unknown>", ignoreCase = true) }.orEmpty() },
            albumArtist = meta.albumArtist.ifBlank { candidate.basicAlbumArtist },
            genre = meta.genre,
            year = if (meta.year > 0) meta.year else candidate.basicYear,
            trackNumber = if (meta.trackNumber > 0) meta.trackNumber else candidate.basicTrackNumber,
            discNumber = meta.discNumber,
            composer = meta.composer,
            durationMs = if (meta.durationMs > 0L) meta.durationMs else candidate.basicDurationMs,
            bitrateKbps = if (meta.bitrateKbps > 0) meta.bitrateKbps else candidate.basicBitrateKbps,
            sampleRateHz = meta.sampleRateHz,
            audioCodec = meta.audioCodec.ifBlank { candidate.inferredCodecLabel() },
            artworkPath = meta.artworkPath,
            dateAddedSec = candidate.dateAddedSec,
            dateModifiedSec = candidate.dateModifiedSec,
            fileSizeBytes = candidate.fileSizeBytes,
            isFavorite = existing?.isFavorite ?: false,
            lastPlayedAtMs = existing?.lastPlayedAtMs ?: 0L
        )
    }

    private fun fallbackExtractedMetadata(candidate: ScanCandidate): ExtractedMetadata {
        val fallbackTitle = AudioFormatSupport.fallbackTitleFromFileName(candidate.displayName)
        return ExtractedMetadata(
            title = candidate.basicTitle.ifBlank { fallbackTitle },
            artist = candidate.basicArtist.takeUnless { it.equals("<unknown>", ignoreCase = true) }.orEmpty(),
            album = candidate.basicAlbum.takeUnless { it.equals("<unknown>", ignoreCase = true) }.orEmpty(),
            albumArtist = candidate.basicAlbumArtist,
            genre = "",
            year = candidate.basicYear,
            trackNumber = candidate.basicTrackNumber,
            discNumber = "",
            composer = "",
            durationMs = candidate.basicDurationMs,
            bitrateKbps = candidate.basicBitrateKbps,
            sampleRateHz = 0,
            audioCodec = candidate.inferredCodecLabel(),
            artworkPath = null
        )
    }

    private fun dedupNameSizeKey(displayName: String, fileSizeBytes: Long): String =
        "${displayName.lowercase()}|$fileSizeBytes"

    private fun nanosToMs(nanos: Long): Long = (nanos.coerceAtLeast(0L)) / 1_000_000L

    companion object {
        /**
         * Stored as dateModifiedSec on Phase-1 fast-seeded rows until full TagLib/FFmpeg
         * metadata + artwork extraction completes, guaranteeing automatic crash-recovery
         * enrichment without altering the Room database schema.
         */
        const val PENDING_METADATA_SENTINEL: Long = -1L
    }
}
