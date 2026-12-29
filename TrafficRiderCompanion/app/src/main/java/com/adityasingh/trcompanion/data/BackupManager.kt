package com.adityasingh.trcompanion.data

import android.content.Context
import com.adityasingh.trcompanion.shell.RemoteFs
import com.adityasingh.trcompanion.shell.ShellException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class VerifyResult(val path: String, val ok: Boolean, val message: String)

data class RestoreResult(val path: String, val status: String, val message: String)

/**
 * Backups live in the app's own private folder (filesDir/backups/<folder>), with the
 * original directory structure kept under files/ and a manifest.json carrying a
 * SHA-256 per file. Reading and writing the game folder goes through Shizuku.
 */
class BackupManager(private val context: Context, private val dao: BackupDao) {

    private val root: File = File(context.filesDir, "backups").apply { mkdirs() }

    suspend fun createBackup(roots: List<String>, label: String, note: String = ""): BackupRecord =
        withContext(Dispatchers.IO) {
            if (roots.isEmpty()) throw ShellException("No accessible game folder to back up")
            val createdAt = System.currentTimeMillis()
            val folder = "b$createdAt"
            val dir = File(root, folder)
            val filesDir = File(dir, "files")
            filesDir.mkdirs()

            val entries = JSONArray()
            var total = 0L
            for ((rootIndex, rootPath) in roots.withIndex()) {
                val listing = RemoteFs.list(rootPath, recursive = true)
                for (e in listing.entries) {
                    if (e.isDirectory || !e.canRead) continue
                    if (e.size > MAX_FILE_BYTES) continue
                    val relative = e.path.removePrefix(rootPath).trimStart('/')
                    if (relative.isEmpty()) continue
                    val bytes = RemoteFs.readBytes(e.path, MAX_FILE_BYTES)
                    val sha = RemoteFs.sha256Hex(bytes)
                    val dest = File(filesDir, "$rootIndex/$relative")
                    dest.parentFile?.mkdirs()
                    dest.writeBytes(bytes)
                    total += bytes.size
                    entries.put(
                        JSONObject()
                            .put("root", rootPath)
                            .put("relative", relative)
                            .put("backup", "$rootIndex/$relative")
                            .put("size", bytes.size.toLong())
                            .put("sha256", sha)
                    )
                }
            }

            val manifest = JSONObject()
                .put("version", 1)
                .put("createdAt", createdAt)
                .put("label", label)
                .put("roots", JSONArray(roots))
                .put("entries", entries)
            val manifestFile = File(dir, "manifest.json")
            manifestFile.writeText(manifest.toString())

            val record = BackupRecord(
                createdAt = createdAt,
                label = label,
                note = note,
                rootsJson = JSONArray(roots).toString(),
                folder = folder,
                fileCount = entries.length(),
                totalBytes = total,
                manifestSha256 = RemoteFs.sha256Hex(manifestFile.readBytes())
            )
            val id = dao.insert(record)
            record.copy(id = id)
        }

    suspend fun verify(record: BackupRecord): List<VerifyResult> = withContext(Dispatchers.IO) {
        val dir = File(root, record.folder)
        val manifestFile = File(dir, "manifest.json")
        if (!manifestFile.exists()) return@withContext listOf(VerifyResult(record.folder, false, "Manifest missing"))
        val manifestSha = RemoteFs.sha256Hex(manifestFile.readBytes())
        val results = ArrayList<VerifyResult>()
        results.add(
            VerifyResult(
                "manifest.json",
                manifestSha == record.manifestSha256,
                if (manifestSha == record.manifestSha256) "Manifest SHA-256 matches the recorded value"
                else "Manifest SHA-256 changed since the backup was recorded"
            )
        )
        val entries = JSONObject(manifestFile.readText()).getJSONArray("entries")
        for (i in 0 until entries.length()) {
            val o = entries.getJSONObject(i)
            val relative = o.getString("relative")
            val f = File(File(dir, "files"), o.getString("backup"))
            if (!f.exists()) {
                results.add(VerifyResult(relative, false, "Backup copy is missing"))
                continue
            }
            val sha = RemoteFs.sha256Hex(f.readBytes())
            val ok = sha == o.getString("sha256")
            results.add(VerifyResult(relative, ok, if (ok) "SHA-256 matches" else "SHA-256 mismatch"))
        }
        results
    }

    suspend fun restore(record: BackupRecord, overwriteChanged: Boolean): List<RestoreResult> =
        withContext(Dispatchers.IO) {
            val dir = File(root, record.folder)
            val manifestFile = File(dir, "manifest.json")
            if (!manifestFile.exists()) throw ShellException("Backup manifest is missing")
            val entries = JSONObject(manifestFile.readText()).getJSONArray("entries")
            val results = ArrayList<RestoreResult>()
            for (i in 0 until entries.length()) {
                val o = entries.getJSONObject(i)
                val relative = o.getString("relative")
                val target = o.getString("root").trimEnd('/') + "/" + relative
                val backupFile = File(File(dir, "files"), o.getString("backup"))
                if (!backupFile.exists()) {
                    results.add(RestoreResult(target, "failed", "Backup copy is missing"))
                    continue
                }
                val bytes = backupFile.readBytes()
                val expected = o.getString("sha256")
                if (RemoteFs.sha256Hex(bytes) != expected) {
                    results.add(RestoreResult(target, "failed", "Backup copy is corrupted (SHA-256 mismatch)"))
                    continue
                }
                val current = try {
                    if (RemoteFs.exists(target)) RemoteFs.sha256(target) else null
                } catch (t: Throwable) {
                    null
                }
                if (current == expected) {
                    results.add(RestoreResult(target, "unchanged", "Already identical, nothing to do"))
                    continue
                }
                if (current != null && !overwriteChanged) {
                    results.add(RestoreResult(target, "conflict", "Current file differs from the backup, skipped"))
                    continue
                }
                try {
                    val tmp = "$target.trc-tmp"
                    RemoteFs.writeBytes(tmp, bytes)
                    RemoteFs.rename(tmp, target)
                    val after = RemoteFs.sha256(target)
                    if (after == expected) {
                        results.add(RestoreResult(target, "restored", "Restored and SHA-256 verified"))
                    } else {
                        results.add(RestoreResult(target, "failed", "SHA-256 mismatch after writing"))
                    }
                } catch (t: Throwable) {
                    results.add(RestoreResult(target, "failed", t.message ?: t.toString()))
                }
            }
            results
        }

    suspend fun deleteBackup(record: BackupRecord) = withContext(Dispatchers.IO) {
        File(root, record.folder).deleteRecursively()
        dao.delete(record)
    }

    fun backupDirectory(record: BackupRecord): File = File(root, record.folder)

    companion object {
        const val MAX_FILE_BYTES = 24L * 1024 * 1024
    }
}
