package com.offline.musicplayer.core.data.scanner

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import androidx.documentfile.provider.DocumentFile
import com.offline.musicplayer.core.data.local.dao.FolderDao
import com.offline.musicplayer.core.data.local.dao.SongDao
import com.offline.musicplayer.core.data.local.dao.SongScanFingerprint
import com.offline.musicplayer.core.data.local.entity.SongEntity
import com.offline.musicplayer.core.metadata.ArtworkCacheManager
import com.offline.musicplayer.core.metadata.ArtworkExtractionOutcome
import com.offline.musicplayer.core.metadata.MetadataExtractor
import com.offline.musicplayer.core.model.AudioFormatSupport
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton

data class DiscoveredAudioFile(
    val id: Long,
    val contentUri: Uri,
    val filePath: String,
    val folderPath: String,
    val folderName: String,
    val displayName: String,
    val dateAddedSec: Long,
    val dateModifiedSec: Long,
    val fileSizeBytes: Long,
    val isMediaStore: Boolean
)

object LibraryScannerHelper {
    fun stableSafSongId(uriString: String): Long {
        val digest = MessageDigest.getInstance("SHA-256").digest(uriString.toByteArray(Charsets.UTF_8))
        val raw63 = ByteBuffer.wrap(digest, 0, 8).long and Long.MAX_VALUE
        val bounded = if (raw63 > Long.MAX_VALUE - 20_000L) raw63 - 20_000L else raw63
        return -(bounded + 10_000L)
    }

    fun dedupSignature(displayName: String, fileSizeBytes: Long): String {
        return "${displayName.trim().lowercase()}|$fileSizeBytes"
    }

    fun selectStaleIds(
        existing: Collection<SongScanFingerprint>,
        discoveredUris: Set<String>,
        mediaStoreSucceeded: Boolean,
        allSafAccessible: Boolean
    ): List<Long> = existing
        .filter { fp ->
            if (fp.contentUri in discoveredUris) return@filter false
            if (fp.id > 0L) mediaStoreSucceeded else allSafAccessible
        }
        .map { it.id }
}

@Singleton
class MusicLibraryScanner @Inject constructor(
    @ApplicationContext private val context: Context,
    private val songDao: SongDao,
    private val folderDao: FolderDao,
    private val metadataExtractor: MetadataExtractor,
    private val artworkCacheManager: ArtworkCacheManager,
    private val artworkRecoveryTracker: ArtworkRecoveryTracker
) {
    /**
     * Single shared mutex serializing library scans, DB upserts, artwork repair, and orphan pruning
     * so orphan pruning can NEVER delete a freshly extracted artwork file before Room commits it.
     */
    private val libraryMutationMutex = Mutex()

    suspend fun scanLibrary(): Int = libraryMutationMutex.withLock {
        withContext(Dispatchers.IO) {
            artworkRecoveryTracker.clearSessionInaccessible()

            val existingFingerprints = songDao.getAllScanFingerprints()
                .associateBy { it.contentUri }

            val discovered = LinkedHashMap<String, DiscoveredAudioFile>()
            val mediaStoreSignatures = HashSet<String>()

            val mediaStoreSucceeded = scanMediaStore(discovered, mediaStoreSignatures)

            val customFolders = folderDao.getAllCustomScanFolders()
            var allSafAccessible = true
            for (custom in customFolders) {
                val treeUri = Uri.parse(custom.treeUri)
                val rootDoc = runCatching { DocumentFile.fromTreeUri(context, treeUri) }.getOrNull()
                if (rootDoc != null && rootDoc.exists() && rootDoc.isDirectory) {
                    val basePath = "SAF/${custom.displayName}"
                    walkDocumentTree(rootDoc, basePath, custom.displayName, discovered, mediaStoreSignatures)
                } else {
                    allSafAccessible = false
                }
            }

            val staleIds = LibraryScannerHelper.selectStaleIds(
                existing = existingFingerprints.values,
                discoveredUris = discovered.keys,
                mediaStoreSucceeded = mediaStoreSucceeded,
                allSafAccessible = allSafAccessible
            )
            if (staleIds.isNotEmpty()) {
                staleIds.chunked(500).forEach { batch ->
                    songDao.deleteByIds(batch)
                }
            }

            val toUpsert = ArrayList<SongEntity>(64)
            val batchProtectedPaths = ArrayList<String>(64)
            var processedCount = 0

            try {
                for ((uriStr, file) in discovered) {
                    val existing: SongScanFingerprint? = existingFingerprints[uriStr]
                    val fileUnchanged = existing != null &&
                        existing.dateModifiedSec == file.dateModifiedSec &&
                        existing.fileSizeBytes == file.fileSizeBytes

                    if (fileUnchanged && existing != null) {
                        val action = artworkRecoveryTracker.evaluate(
                            songId = existing.id,
                            artworkPath = existing.artworkPath,
                            dateModifiedSec = existing.dateModifiedSec,
                            fileSizeBytes = existing.fileSizeBytes,
                            isPersistentArtworkValid = artworkCacheManager.isPersistentArtworkValid(existing.artworkPath)
                        )
                        if (action == ArtworkRecoveryAction.RECOVER_INVALID_PATH ||
                            action == ArtworkRecoveryAction.RECOVER_NULL_PATH
                        ) {
                            val outcome = metadataExtractor.extractArtworkDetailed(file.contentUri, file.displayName)
                            if (applyArtworkOutcome(existing.id, existing.artworkPath, existing.dateModifiedSec, existing.fileSizeBytes, outcome)) {
                                processedCount++
                            }
                        }
                        continue
                    }

                    val meta = metadataExtractor.extract(file.contentUri, file.displayName)
                    val songId = existing?.id ?: file.id
                    val extractedArtPath = meta.artworkPath
                    if (!extractedArtPath.isNullOrBlank()) {
                        artworkCacheManager.markInFlight(extractedArtPath)
                        batchProtectedPaths.add(extractedArtPath)
                        artworkRecoveryTracker.markRecovered(songId)
                    } else {
                        artworkRecoveryTracker.markConfirmedNoArtwork(songId, file.dateModifiedSec, file.fileSizeBytes)
                    }

                    val entity = SongEntity(
                        id = songId,
                        contentUri = uriStr,
                        filePath = file.filePath,
                        folderPath = file.folderPath,
                        folderName = file.folderName,
                        title = meta.title,
                        artist = meta.artist,
                        album = meta.album,
                        albumArtist = meta.albumArtist,
                        genre = meta.genre,
                        year = meta.year,
                        trackNumber = meta.trackNumber,
                        discNumber = meta.discNumber,
                        composer = meta.composer,
                        durationMs = meta.durationMs,
                        bitrateKbps = meta.bitrateKbps,
                        sampleRateHz = meta.sampleRateHz,
                        audioCodec = meta.audioCodec,
                        artworkPath = meta.artworkPath,
                        dateAddedSec = file.dateAddedSec,
                        dateModifiedSec = file.dateModifiedSec,
                        fileSizeBytes = file.fileSizeBytes,
                        isFavorite = existing?.isFavorite ?: false,
                        lastPlayedAtMs = existing?.lastPlayedAtMs ?: 0L
                    )
                    toUpsert.add(entity)
                    processedCount++

                    if (toUpsert.size >= 50) {
                        songDao.upsertSongs(toUpsert)
                        toUpsert.clear()
                        batchProtectedPaths.forEach { artworkCacheManager.unmarkInFlight(it) }
                        batchProtectedPaths.clear()
                    }
                }

                if (toUpsert.isNotEmpty()) {
                    songDao.upsertSongs(toUpsert)
                    toUpsert.clear()
                }
            } finally {
                batchProtectedPaths.forEach { artworkCacheManager.unmarkInFlight(it) }
                batchProtectedPaths.clear()
            }

            if (mediaStoreSucceeded && allSafAccessible) {
                val activePaths = songDao.getAllReferencedArtworkPaths().toHashSet()
                artworkCacheManager.pruneOrphanedArtwork(activePaths)
                val activeIds = songDao.getAllScanFingerprints().map { it.id }.toHashSet()
                artworkRecoveryTracker.pruneRemovedSongs(activeIds)
            }

            processedCount
        }
    }

    /**
     * Checks both invalid non-null artwork paths AND unchecked null artwork paths, recovering any
     * missing artwork into persistent `filesDir/artwork` while skipping tracks already confirmed to
     * have no embedded artwork (preventing repeated extraction on every resume).
     */
    suspend fun repairMissingArtwork(): Map<Long, String?> = libraryMutationMutex.withLock {
        withContext(Dispatchers.IO) {
            val repaired = LinkedHashMap<Long, String?>()
            val allSongs = songDao.getAllSongsSnapshot()
            for (song in allSongs) {
                val action = artworkRecoveryTracker.evaluate(
                    songId = song.id,
                    artworkPath = song.artworkPath,
                    dateModifiedSec = song.dateModifiedSec,
                    fileSizeBytes = song.fileSizeBytes,
                    isPersistentArtworkValid = artworkCacheManager.isPersistentArtworkValid(song.artworkPath)
                )
                if (action != ArtworkRecoveryAction.RECOVER_INVALID_PATH &&
                    action != ArtworkRecoveryAction.RECOVER_NULL_PATH
                ) {
                    continue
                }

                val displayName = File(song.filePath).name.ifBlank { song.title }
                val outcome = metadataExtractor.extractArtworkDetailed(Uri.parse(song.contentUri), displayName)
                val changed = applyArtworkOutcome(
                    songId = song.id,
                    previousArtworkPath = song.artworkPath,
                    dateModifiedSec = song.dateModifiedSec,
                    fileSizeBytes = song.fileSizeBytes,
                    outcome = outcome
                )
                if (changed) {
                    repaired[song.id] = (outcome as? ArtworkExtractionOutcome.Found)?.artworkPath
                }
            }
            repaired
        }
    }

    suspend fun repairSongArtwork(songId: Long): String? = libraryMutationMutex.withLock {
        withContext(Dispatchers.IO) {
            val song = songDao.getSongById(songId) ?: return@withContext null
            if (artworkCacheManager.isPersistentArtworkValid(song.artworkPath)) {
                return@withContext song.artworkPath
            }
            val displayName = File(song.filePath).name.ifBlank { song.title }
            val outcome = metadataExtractor.extractArtworkDetailed(Uri.parse(song.contentUri), displayName)
            applyArtworkOutcome(
                songId = song.id,
                previousArtworkPath = song.artworkPath,
                dateModifiedSec = song.dateModifiedSec,
                fileSizeBytes = song.fileSizeBytes,
                outcome = outcome
            )
            (outcome as? ArtworkExtractionOutcome.Found)?.artworkPath
        }
    }

    private suspend fun applyArtworkOutcome(
        songId: Long,
        previousArtworkPath: String?,
        dateModifiedSec: Long,
        fileSizeBytes: Long,
        outcome: ArtworkExtractionOutcome
    ): Boolean {
        return when (outcome) {
            is ArtworkExtractionOutcome.Found -> {
                artworkCacheManager.markInFlight(outcome.artworkPath)
                try {
                    songDao.updateArtworkPath(songId, outcome.artworkPath)
                    artworkRecoveryTracker.markRecovered(songId)
                    true
                } finally {
                    artworkCacheManager.unmarkInFlight(outcome.artworkPath)
                }
            }
            ArtworkExtractionOutcome.NotPresent -> {
                artworkRecoveryTracker.markConfirmedNoArtwork(songId, dateModifiedSec, fileSizeBytes)
                if (!previousArtworkPath.isNullOrBlank()) {
                    songDao.updateArtworkPath(songId, null)
                    true
                } else {
                    false
                }
            }
            ArtworkExtractionOutcome.Inaccessible -> {
                artworkRecoveryTracker.markSessionInaccessible(songId, dateModifiedSec, fileSizeBytes)
                false
            }
        }
    }

    private fun scanMediaStore(
        out: MutableMap<String, DiscoveredAudioFile>,
        signatures: MutableSet<String>
    ): Boolean {
        val collection = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        val projection = arrayOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.DISPLAY_NAME,
            MediaStore.Audio.Media.RELATIVE_PATH,
            MediaStore.Audio.Media.DATA,
            MediaStore.Audio.Media.DATE_ADDED,
            MediaStore.Audio.Media.DATE_MODIFIED,
            MediaStore.Audio.Media.SIZE,
            MediaStore.Audio.Media.IS_RINGTONE,
            MediaStore.Audio.Media.IS_ALARM,
            MediaStore.Audio.Media.IS_NOTIFICATION
        )

        val selection = "${MediaStore.Audio.Media.SIZE} > 0"
        val sortOrder = "${MediaStore.Audio.Media.DATE_ADDED} DESC"

        val cursor = try {
            context.contentResolver.query(collection, projection, selection, null, sortOrder)
        } catch (_: SecurityException) {
            return false
        } catch (_: Exception) {
            return false
        } ?: return false

        cursor.use { c ->
            val idCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
            val nameCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DISPLAY_NAME)
            val relPathCol = c.getColumnIndex(MediaStore.Audio.Media.RELATIVE_PATH)
            val dataCol = c.getColumnIndex(MediaStore.Audio.Media.DATA)
            val addedCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DATE_ADDED)
            val modCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DATE_MODIFIED)
            val sizeCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.SIZE)
            val ringtoneCol = c.getColumnIndex(MediaStore.Audio.Media.IS_RINGTONE)
            val alarmCol = c.getColumnIndex(MediaStore.Audio.Media.IS_ALARM)
            val notifCol = c.getColumnIndex(MediaStore.Audio.Media.IS_NOTIFICATION)

            while (c.moveToNext()) {
                val isRingtone = ringtoneCol >= 0 && c.getInt(ringtoneCol) != 0
                val isAlarm = alarmCol >= 0 && c.getInt(alarmCol) != 0
                val isNotif = notifCol >= 0 && c.getInt(notifCol) != 0
                if (isRingtone || isAlarm || isNotif) continue

                val id = c.getLong(idCol)
                val displayName = c.getString(nameCol).orEmpty()
                if (!AudioFormatSupport.isSupportedDiscoveryFile(displayName)) {
                    continue
                }

                val contentUri = ContentUris.withAppendedId(collection, id)
                val rawDataPath = if (dataCol >= 0) c.getString(dataCol).orEmpty() else ""
                val relativePath = if (relPathCol >= 0) c.getString(relPathCol).orEmpty() else ""

                val folderPath = when {
                    rawDataPath.isNotBlank() -> File(rawDataPath).parent.orEmpty()
                    relativePath.isNotBlank() -> relativePath.trimEnd('/')
                    else -> "Internal Storage"
                }.ifBlank { "Internal Storage" }

                val folderName = folderPath.substringAfterLast('/').ifBlank { "Internal Storage" }
                val filePath = rawDataPath.ifBlank { "$folderPath/$displayName" }
                val sizeBytes = c.getLong(sizeCol)

                signatures.add(LibraryScannerHelper.dedupSignature(displayName, sizeBytes))
                out[contentUri.toString()] = DiscoveredAudioFile(
                    id = id,
                    contentUri = contentUri,
                    filePath = filePath,
                    folderPath = folderPath,
                    folderName = folderName,
                    displayName = displayName,
                    dateAddedSec = c.getLong(addedCol),
                    dateModifiedSec = c.getLong(modCol),
                    fileSizeBytes = sizeBytes,
                    isMediaStore = true
                )
            }
        }
        return true
    }

    private fun walkDocumentTree(
        dir: DocumentFile,
        folderPath: String,
        folderName: String,
        out: MutableMap<String, DiscoveredAudioFile>,
        mediaStoreSignatures: Set<String>
    ) {
        val children = try {
            dir.listFiles()
        } catch (_: Exception) {
            return
        }

        for (child in children) {
            val childName = child.name.orEmpty()
            if (child.isDirectory) {
                if (!childName.startsWith(".")) {
                    walkDocumentTree(child, "$folderPath/$childName", childName, out, mediaStoreSignatures)
                }
            } else if (child.isFile && AudioFormatSupport.isSupportedDiscoveryFile(childName)) {
                val uriStr = child.uri.toString()
                if (uriStr in out) continue
                val sizeBytes = child.length()
                if (sizeBytes <= 0L) continue
                if (LibraryScannerHelper.dedupSignature(childName, sizeBytes) in mediaStoreSignatures) {
                    continue
                }
                val stableId = LibraryScannerHelper.stableSafSongId(uriStr)
                val modifiedSec = child.lastModified() / 1000L
                out[uriStr] = DiscoveredAudioFile(
                    id = stableId,
                    contentUri = child.uri,
                    filePath = "$folderPath/$childName",
                    folderPath = folderPath,
                    folderName = folderName,
                    displayName = childName,
                    dateAddedSec = modifiedSec,
                    dateModifiedSec = modifiedSec,
                    fileSizeBytes = sizeBytes,
                    isMediaStore = false
                )
            }
        }
    }
}
