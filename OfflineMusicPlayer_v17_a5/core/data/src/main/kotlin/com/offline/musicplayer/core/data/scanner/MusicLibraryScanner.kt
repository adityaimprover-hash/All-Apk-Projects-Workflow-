package com.offline.musicplayer.core.data.scanner

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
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
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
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

            // 1b. Android 5-9: MediaStore does not index every supported container
            // (.opus, .ape, .dts, .wma ...). Direct shared-storage access is allowed on
            // these versions, so walk the storage ourselves on every refresh.
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
                scanDirectStorage(discovered)
            }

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

            // 3. Remove tracks that no longer exist on storage.
            //    A track is only deleted when its file is really gone - NOT merely because
            //    this scan pass did not rediscover it (old MediaStore skips Opus/APE/DTS etc.,
            //    which used to wipe those tracks on every refresh).
            val staleIds = existingFingerprints.values
                .filter { it.contentUri !in discovered && !fileStillExists(it.contentUri) }
                .map { it.id }

            if (staleIds.isNotEmpty()) {
                staleIds.chunked(500).forEach { batch ->
                    songDao.deleteByIds(batch)
                }
            }

            // 4. Incremental metadata extraction: only parse new or modified files.
            //    Extraction runs in parallel (bounded) so a refresh no longer crawls
            //    through a large library one file at a time.
            val pending = discovered.entries.filter { (uriStr, file) ->
                val existing: SongScanFingerprint? = existingFingerprints[uriStr]
                existing == null ||
                    existing.dateModifiedSec != file.dateModifiedSec ||
                    existing.fileSizeBytes != file.fileSizeBytes
            }

            val gate = Semaphore(4)
            val entities: List<SongEntity> = coroutineScope {
                pending.map { (uriStr, file) ->
                    async(Dispatchers.IO) {
                        gate.withPermit {
                            val existing: SongScanFingerprint? = existingFingerprints[uriStr]
                            val meta = metadataExtractor.extract(file.contentUri, file.displayName)
                            SongEntity(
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
                        }
                    }
                }.awaitAll()
            }

            entities.chunked(50).forEach { batch -> songDao.upsertSongs(batch) }

            entities.size
        }
    }

    private fun scanMediaStore(out: MutableMap<String, DiscoveredAudioFile>) {
        val collection = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        // RELATIVE_PATH only exists from Android 10 (API 29); querying it on older devices
        // makes the whole MediaStore query fail with "no such column: relative_path".
        val supportsRelativePath = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
        val projection = buildList {
            add(MediaStore.Audio.Media._ID)
            add(MediaStore.Audio.Media.DISPLAY_NAME)
            if (supportsRelativePath) add(MediaStore.Audio.Media.RELATIVE_PATH)
            add(MediaStore.Audio.Media.DATA)
            add(MediaStore.Audio.Media.DATE_ADDED)
            add(MediaStore.Audio.Media.DATE_MODIFIED)
            add(MediaStore.Audio.Media.SIZE)
            add(MediaStore.Audio.Media.IS_MUSIC)
        }.toTypedArray()

        val selection = "${MediaStore.Audio.Media.SIZE} > 0"
        val sortOrder = "${MediaStore.Audio.Media.DATE_ADDED} DESC"

        context.contentResolver.query(collection, projection, selection, null, sortOrder)?.use { cursor ->
            val idCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
            val nameCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DISPLAY_NAME)
            val relPathCol = if (supportsRelativePath) cursor.getColumnIndex(MediaStore.Audio.Media.RELATIVE_PATH) else -1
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

    private fun fileStillExists(uriStr: String): Boolean {
        val uri = Uri.parse(uriStr)
        return try {
            when (uri.scheme) {
                "file" -> File(uri.path ?: return true).exists()
                "content" -> {
                    if (uriStr.startsWith("content://media/")) {
                        val id = uri.lastPathSegment?.toLongOrNull() ?: return true
                        context.contentResolver.query(
                            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                            arrayOf(MediaStore.Audio.Media._ID),
                            "${MediaStore.Audio.Media._ID} = ?",
                            arrayOf(id.toString()),
                            null
                        )?.use { it.moveToFirst() } ?: true
                    } else {
                        DocumentFile.fromSingleUri(context, uri)?.exists() ?: true
                    }
                }
                else -> true
            }
        } catch (_: Exception) {
            true
        }
    }

    /**
     * Android 5-9 only: walk shared storage directly and add files whose container
     * MediaStore does not index on these versions (Opus, APE, DTS, WMA, ...).
     */
    private fun scanDirectStorage(out: MutableMap<String, DiscoveredAudioFile>) {
        val root: File = try {
            Environment.getExternalStorageDirectory()
        } catch (_: Exception) {
            return
        } ?: return

        val knownPaths = HashSet<String>()
        for (d in out.values) {
            if (d.filePath.isNotBlank()) knownPaths.add(d.filePath)
        }

        val stack = ArrayDeque<Pair<File, Int>>()
        stack.addLast(root to 0)
        while (stack.isNotEmpty()) {
            val (dir, depth) = stack.removeLast()
            if (depth > 12) continue
            val children = try {
                dir.listFiles()
            } catch (_: Exception) {
                null
            } ?: continue

            for (child in children) {
                val name = child.name ?: continue
                if (child.isDirectory) {
                    if (name.startsWith(".")) continue
                    if (depth == 0 && (name.equals("Android", true) || name.equals("LOST.DIR", true))) continue
                    stack.addLast(child to depth + 1)
                } else if (child.isFile && child.length() > 0L &&
                    AudioFormatSupport.isSupportedDiscoveryFile(name)
                ) {
                    val path = child.absolutePath
                    if (path in knownPaths) continue
                    val uri = Uri.fromFile(child)
                    val uriStr = uri.toString()
                    if (uriStr in out) continue
                    val parent = child.parent ?: ""
                    val modifiedSec = child.lastModified() / 1000L
                    val stableId = -abs(uriStr.hashCode().toLong()) - 20_000L
                    out[uriStr] = DiscoveredAudioFile(
                        id = stableId,
                        contentUri = uri,
                        filePath = path,
                        folderPath = parent,
                        folderName = parent.substringAfterLast('/').ifBlank { "Internal Storage" },
                        displayName = name,
                        dateAddedSec = modifiedSec,
                        dateModifiedSec = modifiedSec,
                        fileSizeBytes = child.length()
                    )
                    knownPaths.add(path)
                }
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
