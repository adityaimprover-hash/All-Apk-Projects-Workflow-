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
import com.offline.musicplayer.core.metadata.MetadataExtractor
import com.offline.musicplayer.core.model.AudioFormatSupport
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.abs

data class DiscoveredAudioFile(
    val id: Long,
    val contentUri: Uri,
    val filePath: String,
    val folderPath: String,
    val folderName: String,
    val displayName: String,
    val dateAddedSec: Long,
    val dateModifiedSec: Long,
    val fileSizeBytes: Long
)

@Singleton
class MusicLibraryScanner @Inject constructor(
    @ApplicationContext private val context: Context,
    private val songDao: SongDao,
    private val folderDao: FolderDao,
    private val metadataExtractor: MetadataExtractor
) {
    private val scanMutex = Mutex()

    suspend fun scanLibrary(): Int = scanMutex.withLock {
        withContext(Dispatchers.IO) {
            val existingFingerprints = songDao.getAllScanFingerprints()
                .associateBy { it.contentUri }

            val discovered = LinkedHashMap<String, DiscoveredAudioFile>()

            // 1. Scan Android MediaStore Audio collection
            scanMediaStore(discovered)

            // 2. Scan manually selected SAF folders (covers APE, DTS, MIDI, WMA, custom directories)
            val customFolders = folderDao.getAllCustomScanFolders()
            for (custom in customFolders) {
                val treeUri = Uri.parse(custom.treeUri)
                val rootDoc = DocumentFile.fromTreeUri(context, treeUri) ?: continue
                if (rootDoc.exists() && rootDoc.isDirectory) {
                    val basePath = "SAF/${custom.displayName}"
                    walkDocumentTree(rootDoc, basePath, custom.displayName, discovered)
                }
            }

            // 3. Remove tracks that no longer exist on storage
            val staleIds = existingFingerprints.values
                .filter { it.contentUri !in discovered }
                .map { it.id }

            if (staleIds.isNotEmpty()) {
                staleIds.chunked(500).forEach { batch ->
                    songDao.deleteByIds(batch)
                }
            }

            // 4. Incremental metadata extraction: only parse new or modified files
            val toUpsert = ArrayList<SongEntity>(64)
            var processedNewCount = 0

            for ((uriStr, file) in discovered) {
                val existing: SongScanFingerprint? = existingFingerprints[uriStr]
                val unchanged = existing != null &&
                    existing.dateModifiedSec == file.dateModifiedSec &&
                    existing.fileSizeBytes == file.fileSizeBytes

                if (unchanged) continue

                val meta = metadataExtractor.extract(file.contentUri, file.displayName)
                val entity = SongEntity(
                    id = existing?.id ?: file.id,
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
                processedNewCount++

                if (toUpsert.size >= 50) {
                    songDao.upsertSongs(toUpsert)
                    toUpsert.clear()
                }
            }

            if (toUpsert.isNotEmpty()) {
                songDao.upsertSongs(toUpsert)
            }

            processedNewCount
        }
    }

    private fun scanMediaStore(out: MutableMap<String, DiscoveredAudioFile>) {
        val collection = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        val projection = arrayOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.DISPLAY_NAME,
            MediaStore.Audio.Media.RELATIVE_PATH,
            MediaStore.Audio.Media.DATA,
            MediaStore.Audio.Media.DATE_ADDED,
            MediaStore.Audio.Media.DATE_MODIFIED,
            MediaStore.Audio.Media.SIZE,
            MediaStore.Audio.Media.IS_MUSIC
        )

        val selection = "${MediaStore.Audio.Media.SIZE} > 0"
        val sortOrder = "${MediaStore.Audio.Media.DATE_ADDED} DESC"

        context.contentResolver.query(collection, projection, selection, null, sortOrder)?.use { cursor ->
            val idCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
            val nameCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DISPLAY_NAME)
            val relPathCol = cursor.getColumnIndex(MediaStore.Audio.Media.RELATIVE_PATH)
            val dataCol = cursor.getColumnIndex(MediaStore.Audio.Media.DATA)
            val addedCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DATE_ADDED)
            val modCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DATE_MODIFIED)
            val sizeCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.SIZE)
            val isMusicCol = cursor.getColumnIndex(MediaStore.Audio.Media.IS_MUSIC)

            while (cursor.moveToNext()) {
                val id = cursor.getLong(idCol)
                val displayName = cursor.getString(nameCol).orEmpty()
                val isMusic = if (isMusicCol >= 0) cursor.getInt(isMusicCol) != 0 else true
                if (!isMusic && !AudioFormatSupport.isSupportedDiscoveryFile(displayName)) {
                    continue
                }
                if (!AudioFormatSupport.isSupportedDiscoveryFile(displayName)) {
                    continue
                }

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

                out[contentUri.toString()] = DiscoveredAudioFile(
                    id = id,
                    contentUri = contentUri,
                    filePath = filePath,
                    folderPath = folderPath,
                    folderName = folderName,
                    displayName = displayName,
                    dateAddedSec = cursor.getLong(addedCol),
                    dateModifiedSec = cursor.getLong(modCol),
                    fileSizeBytes = cursor.getLong(sizeCol)
                )
            }
        }
    }

    private fun walkDocumentTree(
        dir: DocumentFile,
        folderPath: String,
        folderName: String,
        out: MutableMap<String, DiscoveredAudioFile>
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
                    walkDocumentTree(child, "$folderPath/$childName", childName, out)
                }
            } else if (child.isFile && AudioFormatSupport.isSupportedDiscoveryFile(childName)) {
                val uriStr = child.uri.toString()
                if (uriStr in out) continue
                val stableId = -abs(uriStr.hashCode().toLong()) - 10_000L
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
                    fileSizeBytes = child.length()
                )
            }
        }
    }
}
