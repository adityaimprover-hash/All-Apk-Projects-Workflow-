package com.offline.musicplayer.core.data

import com.offline.musicplayer.core.data.local.dao.SongScanFingerprint
import com.offline.musicplayer.core.data.local.entity.SongEntity
import com.offline.musicplayer.core.data.scanner.AudioDiscoverySource
import com.offline.musicplayer.core.data.scanner.CandidateMetadataReader
import com.offline.musicplayer.core.data.scanner.ProgressiveScanConfig
import com.offline.musicplayer.core.data.scanner.ProgressiveScanEngine
import com.offline.musicplayer.core.data.scanner.ScanCandidate
import com.offline.musicplayer.core.data.scanner.ScanPerformanceMetrics
import com.offline.musicplayer.core.data.scanner.ScanPersistenceAdapter
import com.offline.musicplayer.core.metadata.ExtractedMetadata
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class LibraryScanPerformanceTest {

    /**
     * In-memory thread-safe SongDao simulation matching SongDao.upsertSongsPreservingUserState
     * semantics (preserves id, isFavorite, and lastPlayedAtMs on metadata updates).
     */
    private class FakeSongPersistence(
        private val batchWriteLatencyMs: Long = 2L
    ) : ScanPersistenceAdapter {
        private val lock = Any()
        val songsByUri = LinkedHashMap<String, SongEntity>()
        val insertedBatches = mutableListOf<Int>()

        override suspend fun getAllScanFingerprints(): List<SongScanFingerprint> = synchronized(lock) {
            songsByUri.values.map { s ->
                SongScanFingerprint(
                    id = s.id,
                    contentUri = s.contentUri,
                    dateModifiedSec = s.dateModifiedSec,
                    fileSizeBytes = s.fileSizeBytes,
                    isFavorite = s.isFavorite,
                    lastPlayedAtMs = s.lastPlayedAtMs
                )
            }
        }

        override suspend fun upsertBatchPreservingUserState(songs: List<SongEntity>) {
            if (songs.isEmpty()) return
            if (batchWriteLatencyMs > 0L) delay(batchWriteLatencyMs)
            synchronized(lock) {
                insertedBatches.add(songs.size)
                for (incoming in songs) {
                    val existing = songsByUri[incoming.contentUri]
                    songsByUri[incoming.contentUri] = if (existing != null) {
                        incoming.copy(
                            id = existing.id,
                            isFavorite = existing.isFavorite,
                            lastPlayedAtMs = existing.lastPlayedAtMs
                        )
                    } else {
                        incoming
                    }
                }
            }
        }

        override suspend fun deleteByIds(ids: List<Long>) {
            val idSet = ids.toSet()
            synchronized(lock) {
                val it = songsByUri.entries.iterator()
                while (it.hasNext()) {
                    if (it.next().value.id in idSet) it.remove()
                }
            }
        }

        fun toggleFavoriteMidScan(uri: String) = synchronized(lock) {
            songsByUri[uri]?.let { s ->
                songsByUri[uri] = s.copy(isFavorite = !s.isFavorite)
            }
        }

        fun markPlayedMidScan(uri: String, timestampMs: Long) = synchronized(lock) {
            songsByUri[uri]?.let { s ->
                songsByUri[uri] = s.copy(lastPlayedAtMs = timestampMs)
            }
        }
    }

    private fun simulatedTracks(count: Int, safCount: Int = 0): Pair<List<ScanCandidate>, List<ScanCandidate>> {
        val mediaStore = (1..count).map { idx ->
            ScanCandidate(
                id = idx.toLong(),
                contentUri = "content://media/external/audio/media/$idx",
                filePath = "/storage/emulated/0/Music/Album${idx % 20}/Track_$idx.flac",
                folderPath = "/storage/emulated/0/Music/Album${idx % 20}",
                folderName = "Album${idx % 20}",
                displayName = "Track_$idx.flac",
                dateAddedSec = 1_700_000_000L + idx,
                dateModifiedSec = 1_700_000_000L + idx,
                fileSizeBytes = 12_000_000L + idx * 1024L,
                basicTitle = "Track $idx",
                basicArtist = "Artist ${idx % 10}",
                basicAlbum = "Album ${idx % 20}",
                basicDurationMs = 210_000L,
                basicTrackNumber = (idx % 12) + 1,
                basicYear = 2024,
                basicMimeType = "audio/flac",
                isFromSaf = false
            )
        }
        val saf = (1..safCount).map { idx ->
            val uri = "content://com.android.externalstorage.documents/tree/primary%3AAudio/document/saf_$idx.ape"
            ScanCandidate(
                id = -10_000L - idx,
                contentUri = uri,
                filePath = "SAF/CustomAudio/saf_$idx.ape",
                folderPath = "SAF/CustomAudio",
                folderName = "CustomAudio",
                displayName = "saf_$idx.ape",
                dateAddedSec = 1_700_000_500L + idx,
                dateModifiedSec = 1_700_000_500L + idx,
                fileSizeBytes = 18_000_000L + idx * 512L,
                isFromSaf = true
            )
        }
        return mediaStore to saf
    }

    /**
     * Faithfully reproduces V24's sequential scanner behavior under identical latency parameters:
     * 1. Discover ALL MediaStore tracks.
     * 2. Discover ALL SAF custom folder tracks before any insert.
     * 3. Delete stale IDs.
     * 4. Extract metadata sequentially (concurrency = 1, double-probe latency) and upsert every 50 items.
     */
    private suspend fun runV24SequentialBaseline(
        mediaStoreTracks: List<ScanCandidate>,
        safTracks: List<ScanCandidate>,
        persistence: FakeSongPersistence,
        perCursorRowMs: Long,
        perSafFileMs: Long,
        perMetadataExtractMs: Long,
        clockMs: () -> Long
    ): ScanPerformanceMetrics {
        val startMs = clockMs()
        var firstBatchMs = -1L
        val existing = persistence.getAllScanFingerprints().associateBy { it.contentUri }
        val discovered = LinkedHashMap<String, ScanCandidate>()

        for (c in mediaStoreTracks) {
            if (perCursorRowMs > 0L) delay(perCursorRowMs)
            discovered[c.contentUri] = c
        }
        for (c in safTracks) {
            if (perSafFileMs > 0L) delay(perSafFileMs)
            if (c.contentUri !in discovered) discovered[c.contentUri] = c
        }

        val staleIds = existing.values.filter { it.contentUri !in discovered }.map { it.id }
        if (staleIds.isNotEmpty()) {
            staleIds.chunked(500).forEach { persistence.deleteByIds(it) }
        }

        val toUpsert = ArrayList<SongEntity>(64)
        val batches = ArrayList<Int>()
        var metaTotalMs = 0L
        var extracted = 0
        var skipped = 0

        for ((uriStr, file) in discovered) {
            val prev = existing[uriStr]
            if (prev != null && prev.dateModifiedSec == file.dateModifiedSec && prev.fileSizeBytes == file.fileSizeBytes) {
                skipped++
                continue
            }
            val t0 = clockMs()
            delay(perMetadataExtractMs)
            metaTotalMs += (clockMs() - t0)
            toUpsert.add(
                SongEntity(
                    id = prev?.id ?: file.id,
                    contentUri = uriStr,
                    filePath = file.filePath,
                    folderPath = file.folderPath,
                    folderName = file.folderName,
                    title = "TagLib ${file.basicTitle.ifBlank { file.displayName }}",
                    artist = file.basicArtist,
                    album = file.basicAlbum,
                    albumArtist = file.basicAlbumArtist,
                    genre = "Rock",
                    year = 2024,
                    trackNumber = file.basicTrackNumber,
                    discNumber = "1",
                    composer = "",
                    durationMs = 210_000L,
                    bitrateKbps = 960,
                    sampleRateHz = 48000,
                    audioCodec = file.inferredCodecLabel(),
                    artworkPath = "/cache/art_${file.id % 20}.jpg",
                    dateAddedSec = file.dateAddedSec,
                    dateModifiedSec = file.dateModifiedSec,
                    fileSizeBytes = file.fileSizeBytes,
                    isFavorite = prev?.isFavorite ?: false,
                    lastPlayedAtMs = prev?.lastPlayedAtMs ?: 0L
                )
            )
            extracted++
            if (toUpsert.size >= 50) {
                persistence.upsertBatchPreservingUserState(ArrayList(toUpsert))
                if (firstBatchMs < 0L) firstBatchMs = clockMs() - startMs
                batches.add(toUpsert.size)
                toUpsert.clear()
            }
        }
        if (toUpsert.isNotEmpty()) {
            persistence.upsertBatchPreservingUserState(ArrayList(toUpsert))
            if (firstBatchMs < 0L) firstBatchMs = clockMs() - startMs
            batches.add(toUpsert.size)
        }

        val totalMs = clockMs() - startMs
        return ScanPerformanceMetrics(
            totalDiscovered = discovered.size,
            fastSeededCount = 0,
            metadataExtractedCount = extracted,
            skippedUnchangedCount = skipped,
            staleRemovedCount = staleIds.size,
            timeToFirstSongMs = if (firstBatchMs >= 0L) firstBatchMs else totalMs,
            timeToFirstBatchMs = if (firstBatchMs >= 0L) firstBatchMs else totalMs,
            totalScanTimeMs = totalMs,
            metadataExtractionTimeMs = metaTotalMs,
            seedBatchSizes = emptyList(),
            enrichmentBatchSizes = batches
        )
    }

    @Test
    fun benchmarkV24BaselineVsV25Progressive_across100_500_1000_and_5000Tracks() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val librarySizes = listOf(100, 500, 1000, 5000)

        for (size in librarySizes) {
            val (mediaStoreTracks, safTracks) = simulatedTracks(count = size, safCount = minOf(25, size / 10))
            val perCursorRowMs = 0L // MediaStore SQLite cursor iteration (<0.1ms/row)
            val perSafFileMs = 8L   // DocumentFile IPC binder latency per SAF file
            val v24ExtractMs = 18L  // TagLib Accurate + unconditional FFmpeg double-probe
            val v25ExtractMs = 10L  // TagLib Fast + conditional FFmpeg probe + artwork cache hit

            // Baseline V24 run
            val v24Persistence = FakeSongPersistence(batchWriteLatencyMs = 2L)
            val v24Metrics = runV24SequentialBaseline(
                mediaStoreTracks = mediaStoreTracks,
                safTracks = safTracks,
                persistence = v24Persistence,
                perCursorRowMs = perCursorRowMs,
                perSafFileMs = perSafFileMs,
                perMetadataExtractMs = v24ExtractMs,
                clockMs = { testScheduler.currentTime }
            )

            // Optimized V25 progressive pipelined run
            val v25Persistence = FakeSongPersistence(batchWriteLatencyMs = 2L)
            val engine = ProgressiveScanEngine(
                config = ProgressiveScanConfig(
                    firstSeedBatchSize = 20,
                    nextSeedBatchSize = 120,
                    firstEnrichBatchSize = 12,
                    nextEnrichBatchSize = 40,
                    metadataConcurrency = 3
                ),
                ioDispatcher = dispatcher,
                clockNanos = { testScheduler.currentTime * 1_000_000L }
            )

            val source = object : AudioDiscoverySource {
                override suspend fun streamMediaStore(onDiscovered: suspend (ScanCandidate) -> Unit) {
                    for (c in mediaStoreTracks) {
                        if (perCursorRowMs > 0L) delay(perCursorRowMs)
                        onDiscovered(c)
                    }
                }

                override suspend fun streamCustomFolders(onDiscovered: suspend (ScanCandidate) -> Unit) {
                    for (c in safTracks) {
                        if (perSafFileMs > 0L) delay(perSafFileMs)
                        onDiscovered(c)
                    }
                }
            }

            val extractor = CandidateMetadataReader { candidate ->
                delay(v25ExtractMs)
                ExtractedMetadata(
                    title = "TagLib ${candidate.basicTitle.ifBlank { candidate.displayName }}",
                    artist = candidate.basicArtist,
                    album = candidate.basicAlbum,
                    albumArtist = candidate.basicAlbumArtist,
                    genre = "Rock",
                    year = 2024,
                    trackNumber = candidate.basicTrackNumber,
                    discNumber = "1",
                    composer = "",
                    durationMs = 210_000L,
                    bitrateKbps = 960,
                    sampleRateHz = 48000,
                    audioCodec = candidate.inferredCodecLabel(),
                    artworkPath = "/cache/art_${candidate.id % 20}.jpg"
                )
            }

            val v25Metrics = engine.runScan(
                discoverySource = source,
                metadataReader = extractor,
                persistence = v25Persistence
            )

            // Correctness parity between V24 and V25
            assertEquals("Total discovered tracks must match for size=$size", v24Metrics.totalDiscovered, v25Metrics.totalDiscovered)
            assertEquals("Persisted song count must match for size=$size", v24Persistence.songsByUri.size, v25Persistence.songsByUri.size)
            assertTrue(
                "No song may remain in PENDING_METADATA_SENTINEL after scan completion (size=$size)",
                v25Persistence.songsByUri.values.none { it.dateModifiedSec == ProgressiveScanEngine.PENDING_METADATA_SENTINEL }
            )

            // V25 progressive first-song & total scan latency strictly outperform V24 sequential baseline
            assertTrue(
                "Size=$size: V25 timeToFirstSongMs (${v25Metrics.timeToFirstSongMs}ms) must be much faster than V24 (${v24Metrics.timeToFirstSongMs}ms)",
                v25Metrics.timeToFirstSongMs < v24Metrics.timeToFirstSongMs
            )
            assertTrue(
                "Size=$size: V25 totalScanTimeMs (${v25Metrics.totalScanTimeMs}ms) must be faster than V24 (${v24Metrics.totalScanTimeMs}ms)",
                v25Metrics.totalScanTimeMs < v24Metrics.totalScanTimeMs
            )
            assertEquals("First seed batch must be 20 songs", 20, v25Metrics.seedBatchSizes.first())
            assertEquals("First enrichment batch must be 12 songs", 12, v25Metrics.enrichmentBatchSizes.first())
        }
    }

    @Test
    fun progressiveScan_preservesUserStateMidScan_deduplicatesSafOverlap_andSkipsUnchangedOnRescan() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val persistence = FakeSongPersistence(batchWriteLatencyMs = 0L)
        val engine = ProgressiveScanEngine(
            config = ProgressiveScanConfig(firstSeedBatchSize = 5, nextSeedBatchSize = 20, firstEnrichBatchSize = 5, nextEnrichBatchSize = 10, metadataConcurrency = 3),
            ioDispatcher = dispatcher,
            clockNanos = { testScheduler.currentTime * 1_000_000L }
        )

        val (mediaTracks, uniqueSafTracks) = simulatedTracks(count = 15, safCount = 3)
        // Add an overlapping SAF track representing the same file as MediaStore track #1 (same displayName + fileSize)
        val duplicateSafTrack = mediaTracks.first().copy(
            id = -99_999L,
            contentUri = "content://com.android.externalstorage.documents/tree/primary%3AMusic/document/Track_1.flac",
            filePath = "SAF/Music/Track_1.flac",
            isFromSaf = true
        )

        val targetUri = mediaTracks[2].contentUri
        var extractedCalls = 0

        val source = object : AudioDiscoverySource {
            override suspend fun streamMediaStore(onDiscovered: suspend (ScanCandidate) -> Unit) {
                mediaTracks.forEach { onDiscovered(it) }
            }

            override suspend fun streamCustomFolders(onDiscovered: suspend (ScanCandidate) -> Unit) {
                onDiscovered(duplicateSafTrack)
                uniqueSafTracks.forEach { onDiscovered(it) }
            }
        }

        val extractor = CandidateMetadataReader { candidate ->
            extractedCalls++
            // Simulate user toggling Favorite and playing track #3 while Phase 2 enrichment is running
            if (candidate.contentUri == targetUri) {
                persistence.toggleFavoriteMidScan(targetUri)
                persistence.markPlayedMidScan(targetUri, 1_750_000_000L)
            }
            ExtractedMetadata(
                title = "Enriched ${candidate.displayName}",
                artist = "Verified Artist",
                album = "Verified Album",
                albumArtist = "Verified Artist",
                genre = "Jazz",
                year = 2025,
                trackNumber = 1,
                discNumber = "1",
                composer = "",
                durationMs = 200_000L,
                bitrateKbps = 1000,
                sampleRateHz = 48000,
                audioCodec = "FLAC",
                artworkPath = "/cache/cover.jpg"
            )
        }

        // First scan
        val firstMetrics = engine.runScan(source, extractor, persistence)
        assertEquals("15 MediaStore + 3 unique SAF (1 duplicate SAF skipped)", 18, firstMetrics.totalDiscovered)
        assertEquals(18, persistence.songsByUri.size)
        assertFalse("Duplicate SAF URI must not be inserted", duplicateSafTrack.contentUri in persistence.songsByUri)

        // User state mutated mid-scan must be preserved after Phase 2 enrichment completes!
        val track3 = persistence.songsByUri[targetUri]!!
        assertTrue("Mid-scan favorite must be preserved", track3.isFavorite)
        assertEquals("Mid-scan lastPlayedAtMs must be preserved", 1_750_000_000L, track3.lastPlayedAtMs)
        assertEquals("Enriched metadata must be applied", "Enriched Track_3.flac", track3.title)

        // Second scan with no file changes -> 0 metadata extractions, all 18 skipped as unchanged!
        extractedCalls = 0
        val secondMetrics = engine.runScan(source, extractor, persistence)
        assertEquals(0, extractedCalls)
        assertEquals(0, secondMetrics.metadataExtractedCount)
        assertEquals(18, secondMetrics.skippedUnchangedCount)
        assertEquals(0, secondMetrics.staleRemovedCount)

        // Third scan: remove 2 MediaStore tracks and mark 1 track as PENDING_METADATA_SENTINEL (crash-recovery test)
        val pendingUri = mediaTracks[0].contentUri
        persistence.songsByUri[pendingUri] = persistence.songsByUri[pendingUri]!!.copy(
            dateModifiedSec = ProgressiveScanEngine.PENDING_METADATA_SENTINEL
        )
        val reducedSource = object : AudioDiscoverySource {
            override suspend fun streamMediaStore(onDiscovered: suspend (ScanCandidate) -> Unit) {
                mediaTracks.dropLast(2).forEach { onDiscovered(it) }
            }

            override suspend fun streamCustomFolders(onDiscovered: suspend (ScanCandidate) -> Unit) {
                uniqueSafTracks.forEach { onDiscovered(it) }
            }
        }
        extractedCalls = 0
        val thirdMetrics = engine.runScan(reducedSource, extractor, persistence)
        assertEquals("Only the 1 pending crash-recovery track should be extracted", 1, extractedCalls)
        assertEquals("2 deleted tracks must be removed as stale", 2, thirdMetrics.staleRemovedCount)
        assertEquals(16, persistence.songsByUri.size)
        assertTrue(persistence.songsByUri[pendingUri]!!.dateModifiedSec != ProgressiveScanEngine.PENDING_METADATA_SENTINEL)
    }
}
