package com.offline.musicplayer.core.data.scanner

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.documentfile.provider.DocumentFile
import com.offline.musicplayer.core.data.local.dao.FolderDao
import com.offline.musicplayer.core.data.local.dao.SongDao
import com.offline.musicplayer.core.data.local.dao.SongScanFingerprint
import com.offline.musicplayer.core.data.local.entity.SongEntity
import com.offline.musicplayer.core.metadata.MetadataExtractor
import com.offline.musicplayer.core.model.AudioFormatSupport
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.abs

@Singleton
class MusicLibraryScanner @Inject constructor(
    @ApplicationContext private val context: Context,
    private val songDao: SongDao,
    private val folderDao: FolderDao,
    private val metadataExtractor: MetadataExtractor,
    private val artworkPersistenceManager: ArtworkPersistenceManager
) {
    private val scanMutex = Mutex()
    private val scanEngine = ProgressiveScanEngine()
    private val prefs by lazy {
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }

    private val _scanProgress = MutableStateFlow(ScanProgress())
    val scanProgress: StateFlow<ScanProgress> = _scanProgress.asStateFlow()

    private val _lastScanMetrics = MutableStateFlow<ScanPerformanceMetrics?>(null)
    val lastScanMetrics: StateFlow<ScanPerformanceMetrics?> = _lastScanMetrics.asStateFlow()

    /**
     * Fast check used on app launch to determine whether a scan is required:
     * - First install (empty Room DB) -> true
     * - Interrupted first-install enrichment (pending sentinel rows) -> true
     * - Subsequent launch where MediaStore version/generation/aggregates and custom folders
     *   match the last completed scan -> false (instant Room display with zero rescan overhead)
     */
    suspend fun needsLaunchScan(): Boolean = withContext(Dispatchers.IO) {
        val songCount = songDao.getSongCount()
        if (songCount == 0) return@withContext true

        val pendingCount = songDao.getPendingMetadataCount(ProgressiveScanEngine.PENDING_METADATA_SENTINEL)
        if (pendingCount > 0) return@withContext true

        val savedSignature = prefs.getString(KEY_LAST_STORAGE_SIGNATURE, null)
            ?: return@withContext true
        val currentSignature = computeLightweightStorageSignature()
        currentSignature != savedSignature
    }

    /**
     * Runs a progressive scan on launch ONLY when necessary (first install, pending enrichment,
     * or detected MediaStore/custom-folder changes).
     */
    suspend fun scanLibraryIfNeeded(): Int {
        if (!needsLaunchScan()) return 0
        return scanLibrary()
    }

    /**
     * Executes a full progressive incremental scan (used on first install, detected changes,
     * custom folder addition, and explicit manual refresh).
     */
    suspend fun scanLibrary(): Int = scanMutex.withLock {
        val artMigration = artworkPersistenceManager.migrateExistingArtwork()
        if (artMigration.missingRecords.isNotEmpty()) {
            artworkPersistenceManager.recoverMissingArtwork(artMigration.missingRecords)
        }

        val discoverySource = object : AudioDiscoverySource {
            override suspend fun streamMediaStore(onDiscovered: suspend (ScanCandidate) -> Unit) {
                streamMediaStoreCandidates(onDiscovered)
            }

            override suspend fun streamCustomFolders(onDiscovered: suspend (ScanCandidate) -> Unit) {
                streamCustomFolderCandidates(onDiscovered)
            }
        }

        val metadataReader = CandidateMetadataReader { candidate ->
            metadataExtractor.extract(Uri.parse(candidate.contentUri), candidate.displayName)
        }

        val persistence = object : ScanPersistenceAdapter {
            override suspend fun getAllScanFingerprints(): List<SongScanFingerprint> =
                songDao.getAllScanFingerprints()

            override suspend fun upsertBatchPreservingUserState(songs: List<SongEntity>) {
                songDao.upsertSongsPreservingUserState(songs)
            }

            override suspend fun deleteByIds(ids: List<Long>) {
                songDao.deleteByIds(ids)
            }
        }

        val metrics = scanEngine.runScan(
            discoverySource = discoverySource,
            metadataReader = metadataReader,
            persistence = persistence,
            onProgress = { progress -> _scanProgress.value = progress }
        )

        _lastScanMetrics.value = metrics
        persistCurrentStorageSignature()
        metrics.metadataExtractedCount
    }

    private suspend fun streamMediaStoreCandidates(onDiscovered: suspend (ScanCandidate) -> Unit) {
        val collection = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        val projectionList = mutableListOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.DISPLAY_NAME,
            MediaStore.Audio.Media.RELATIVE_PATH,
            MediaStore.Audio.Media.DATA,
            MediaStore.Audio.Media.DATE_ADDED,
            MediaStore.Audio.Media.DATE_MODIFIED,
            MediaStore.Audio.Media.SIZE,
            MediaStore.Audio.Media.IS_MUSIC,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.ALBUM,
            MediaStore.Audio.Media.DURATION,
            MediaStore.Audio.Media.TRACK,
            MediaStore.Audio.Media.YEAR,
            MediaStore.Audio.Media.MIME_TYPE
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            projectionList.add(MediaStore.Audio.Media.ALBUM_ARTIST)
            projectionList.add(MediaStore.Audio.Media.BITRATE)
        }

        val selection = "${MediaStore.Audio.Media.SIZE} > 0"
        val sortOrder = "${MediaStore.Audio.Media.DATE_ADDED} DESC"

        context.contentResolver.query(
            collection,
            projectionList.toTypedArray(),
            selection,
            null,
            sortOrder
        )?.use { cursor ->
            val idCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
            val nameCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DISPLAY_NAME)
            val relPathCol = cursor.getColumnIndex(MediaStore.Audio.Media.RELATIVE_PATH)
            val dataCol = cursor.getColumnIndex(MediaStore.Audio.Media.DATA)
            val addedCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DATE_ADDED)
            val modCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DATE_MODIFIED)
            val sizeCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.SIZE)
            val isMusicCol = cursor.getColumnIndex(MediaStore.Audio.Media.IS_MUSIC)
            val titleCol = cursor.getColumnIndex(MediaStore.Audio.Media.TITLE)
            val artistCol = cursor.getColumnIndex(MediaStore.Audio.Media.ARTIST)
            val albumCol = cursor.getColumnIndex(MediaStore.Audio.Media.ALBUM)
            val durationCol = cursor.getColumnIndex(MediaStore.Audio.Media.DURATION)
            val trackCol = cursor.getColumnIndex(MediaStore.Audio.Media.TRACK)
            val yearCol = cursor.getColumnIndex(MediaStore.Audio.Media.YEAR)
            val mimeCol = cursor.getColumnIndex(MediaStore.Audio.Media.MIME_TYPE)
            val albumArtistCol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                cursor.getColumnIndex(MediaStore.Audio.Media.ALBUM_ARTIST)
            } else -1
            val bitrateCol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                cursor.getColumnIndex(MediaStore.Audio.Media.BITRATE)
            } else -1

            while (cursor.moveToNext()) {
                val displayName = cursor.getString(nameCol).orEmpty()
                val isMusic = if (isMusicCol >= 0) cursor.getInt(isMusicCol) != 0 else true
                if (!isMusic && !AudioFormatSupport.isSupportedDiscoveryFile(displayName)) {
                    continue
                }
                if (!AudioFormatSupport.isSupportedDiscoveryFile(displayName)) {
                    continue
                }

                val id = cursor.getLong(idCol)
                val contentUri = ContentUris.withAppendedId(collection, id)
                val rawDataPath = if (dataCol >= 0) cursor.getString(dataCol).orEmpty() else ""
                val relativePath = if (relPathCol >= 0) cursor.getString(relPathCol).orEmpty() else ""

                val folderPath = when {
                    rawDataPath.isNotBlank() -> File(rawDataPath).parent.orEmpty()
                    relativePath.isNotBlank() -> relativePath.trimEnd('/')
                    else -> "Internal Storage"
                }.ifBlank { "Internal Storage" }

                val folderName = folderPath.substringAfterLast('/').ifBlank { "Internal Storage" }
                val filePath = rawDataPath.ifBlank { "$folderPath/$displayName" }

                val rawTrack = if (trackCol >= 0) cursor.getInt(trackCol) else 0
                val trackNum = if (rawTrack >= 1000) rawTrack % 1000 else rawTrack
                val rawBitrateBps = if (bitrateCol >= 0) cursor.getInt(bitrateCol) else 0
                val bitrateKbps = if (rawBitrateBps > 0) rawBitrateBps / 1000 else 0

                onDiscovered(
                    ScanCandidate(
                        id = id,
                        contentUri = contentUri.toString(),
                        filePath = filePath,
                        folderPath = folderPath,
                        folderName = folderName,
                        displayName = displayName,
                        dateAddedSec = cursor.getLong(addedCol),
                        dateModifiedSec = cursor.getLong(modCol),
                        fileSizeBytes = cursor.getLong(sizeCol),
                        basicTitle = if (titleCol >= 0) cursor.getString(titleCol).orEmpty() else "",
                        basicArtist = if (artistCol >= 0) cursor.getString(artistCol).orEmpty() else "",
                        basicAlbum = if (albumCol >= 0) cursor.getString(albumCol).orEmpty() else "",
                        basicAlbumArtist = if (albumArtistCol >= 0) cursor.getString(albumArtistCol).orEmpty() else "",
                        basicDurationMs = if (durationCol >= 0) cursor.getLong(durationCol).coerceAtLeast(0L) else 0L,
                        basicTrackNumber = trackNum.coerceAtLeast(0),
                        basicYear = if (yearCol >= 0) cursor.getInt(yearCol).coerceAtLeast(0) else 0,
                        basicBitrateKbps = bitrateKbps,
                        basicMimeType = if (mimeCol >= 0) cursor.getString(mimeCol).orEmpty() else "",
                        isFromSaf = false
                    )
                )
            }
        }
    }

    private suspend fun streamCustomFolderCandidates(onDiscovered: suspend (ScanCandidate) -> Unit) {
        val customFolders = folderDao.getAllCustomScanFolders()
        for (custom in customFolders) {
            try {
                val treeUri = Uri.parse(custom.treeUri)
                val rootDoc = DocumentFile.fromTreeUri(context, treeUri) ?: continue
                if (!rootDoc.exists() || !rootDoc.isDirectory || !rootDoc.canRead()) continue
                val basePath = "SAF/${custom.displayName}"
                walkDocumentTree(rootDoc, basePath, custom.displayName, onDiscovered)
            } catch (_: SecurityException) {
                // Permission was revoked; skip safely without crashing or failing MediaStore scan
            } catch (_: Exception) {
                // Folder deleted or unavailable; skip safely
            }
        }
    }

    private suspend fun walkDocumentTree(
        dir: DocumentFile,
        folderPath: String,
        folderName: String,
        onDiscovered: suspend (ScanCandidate) -> Unit
    ) {
        val children = try {
            dir.listFiles()
        } catch (_: Exception) {
            return
        }

        for (child in children) {
            val childName = try {
                child.name.orEmpty()
            } catch (_: Exception) {
                continue
            }
            if (child.isDirectory) {
                if (!childName.startsWith(".")) {
                    walkDocumentTree(child, "$folderPath/$childName", childName, onDiscovered)
                }
            } else if (child.isFile && AudioFormatSupport.isSupportedDiscoveryFile(childName)) {
                val uriStr = child.uri.toString()
                val stableId = -abs(uriStr.hashCode().toLong()) - 10_000L
                val modifiedSec = child.lastModified() / 1000L
                onDiscovered(
                    ScanCandidate(
                        id = stableId,
                        contentUri = uriStr,
                        filePath = "$folderPath/$childName",
                        folderPath = folderPath,
                        folderName = folderName,
                        displayName = childName,
                        dateAddedSec = modifiedSec,
                        dateModifiedSec = modifiedSec,
                        fileSizeBytes = child.length(),
                        isFromSaf = true
                    )
                )
            }
        }
    }

    private suspend fun computeLightweightStorageSignature(): String {
        val mediaVersion = try {
            MediaStore.getVersion(context).orEmpty()
        } catch (_: Exception) {
            "unknown"
        }
        val mediaGeneration = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                MediaStore.getGeneration(context, MediaStore.VOLUME_EXTERNAL).toString()
            } catch (_: Exception) {
                "0"
            }
        } else {
            // On API 29, use fast cursor count + latest DATE_MODIFIED as lightweight delta signal
            queryMediaStoreQuickSummary()
        }

        val customFoldersSig = folderDao.getAllCustomScanFolders()
            .joinToString(";") { "${it.treeUri}@${it.addedAtMs}" }

        return "$mediaVersion|$mediaGeneration|$customFoldersSig"
    }

    private fun queryMediaStoreQuickSummary(): String {
        return try {
            val collection = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
            val projection = arrayOf(
                MediaStore.Audio.Media.DATE_MODIFIED,
                MediaStore.Audio.Media.DATE_ADDED
            )
            val selection = "${MediaStore.Audio.Media.SIZE} > 0"
            val sortOrder = "${MediaStore.Audio.Media.DATE_MODIFIED} DESC"
            context.contentResolver.query(collection, projection, selection, null, sortOrder)?.use { cursor ->
                val count = cursor.count
                val latestMod = if (cursor.moveToFirst()) cursor.getLong(0) else 0L
                val latestAdd = if (count > 0) cursor.getLong(1) else 0L
                "$count:$latestMod:$latestAdd"
            } ?: "0:0:0"
        } catch (_: Exception) {
            "err"
        }
    }

    private suspend fun persistCurrentStorageSignature() {
        val sig = computeLightweightStorageSignature()
        prefs.edit().putString(KEY_LAST_STORAGE_SIGNATURE, sig).apply()
    }

    companion object {
        private const val PREFS_NAME = "music_library_scan_state"
        private const val KEY_LAST_STORAGE_SIGNATURE = "last_storage_signature_v1"
    }
}
