package com.adityasingh.trcompanion.shell

import android.os.RemoteException
import com.adityasingh.trcompanion.IFileService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest

class ShellException(message: String) : Exception(message)

data class RemoteEntry(
    val name: String,
    val path: String,
    val isDirectory: Boolean,
    val size: Long,
    val lastModified: Long,
    val canRead: Boolean,
    val canWrite: Boolean,
    val canExecute: Boolean,
    val mode: String
)

data class RemoteStat(
    val path: String,
    val exists: Boolean,
    val isDirectory: Boolean,
    val size: Long,
    val lastModified: Long,
    val canRead: Boolean,
    val canWrite: Boolean,
    val mode: String
)

data class RemoteListing(val path: String, val entries: List<RemoteEntry>)

/**
 * Coroutine wrapper around IFileService. All calls run on the IO dispatcher because
 * they cross a binder into the Shizuku process.
 */
object RemoteFs {

    private const val CHUNK = 256 * 1024

    private fun svc(): IFileService =
        ShizukuShell.service() ?: throw ShellException(
            "Shizuku shell service is not connected. Open the Status tab, grant permission and connect the service."
        )

    suspend fun list(path: String, recursive: Boolean = false): RemoteListing = withContext(Dispatchers.IO) {
        val raw = try {
            svc().listDirectory(path, recursive)
        } catch (e: RemoteException) {
            throw ShellException("Binder error: ${e.message}")
        }
        val json = JSONObject(raw)
        if (!json.optBoolean("ok")) {
            throw ShellException("${json.optString("error")}: ${json.optString("message")}")
        }
        val arr = json.optJSONArray("entries") ?: JSONArray()
        val out = ArrayList<RemoteEntry>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            out.add(
                RemoteEntry(
                    name = o.optString("name"),
                    path = o.optString("path"),
                    isDirectory = o.optBoolean("isDirectory"),
                    size = o.optLong("size"),
                    lastModified = o.optLong("lastModified"),
                    canRead = o.optBoolean("canRead"),
                    canWrite = o.optBoolean("canWrite"),
                    canExecute = o.optBoolean("canExecute"),
                    mode = o.optString("mode")
                )
            )
        }
        RemoteListing(json.optString("path"), out)
    }

    suspend fun stat(path: String): RemoteStat = withContext(Dispatchers.IO) {
        val raw = try {
            svc().stat(path)
        } catch (e: RemoteException) {
            throw ShellException("Binder error: ${e.message}")
        }
        val json = JSONObject(raw)
        if (!json.optBoolean("ok")) {
            throw ShellException("${json.optString("error")}: ${json.optString("message")}")
        }
        RemoteStat(
            path = json.optString("path"),
            exists = json.optBoolean("exists"),
            isDirectory = json.optBoolean("isDirectory"),
            size = json.optLong("size"),
            lastModified = json.optLong("lastModified"),
            canRead = json.optBoolean("canRead"),
            canWrite = json.optBoolean("canWrite"),
            mode = json.optString("mode")
        )
    }

    suspend fun exists(path: String): Boolean = withContext(Dispatchers.IO) {
        try {
            svc().pathExists(path)
        } catch (e: RemoteException) {
            throw ShellException("Binder error: ${e.message}")
        }
    }

    suspend fun sha256(path: String): String = withContext(Dispatchers.IO) {
        try {
            svc().sha256(path)
        } catch (e: RemoteException) {
            throw ShellException("Binder error: ${e.message}")
        }
    }

    suspend fun readBytes(path: String, maxBytes: Long = 32L * 1024 * 1024): ByteArray =
        withContext(Dispatchers.IO) {
            val length = try {
                svc().fileLength(path)
            } catch (e: RemoteException) {
                throw ShellException("Binder error: ${e.message}")
            }
            if (length < 0) throw ShellException("Cannot read $path (missing or not readable)")
            if (length > maxBytes) throw ShellException("File is too large to read here: $length bytes")
            val out = ByteArray(length.toInt())
            var offset = 0
            while (offset < out.size) {
                val want = minOf(CHUNK, out.size - offset)
                val chunk = try {
                    svc().readChunk(path, offset.toLong(), want)
                } catch (e: RemoteException) {
                    throw ShellException("Binder error: ${e.message}")
                }
                if (chunk.isEmpty()) break
                System.arraycopy(chunk, 0, out, offset, chunk.size)
                offset += chunk.size
            }
            if (offset == out.size) out else out.copyOf(offset)
        }

    suspend fun writeBytes(path: String, data: ByteArray) = withContext(Dispatchers.IO) {
        var offset = 0
        while (offset < data.size) {
            val len = minOf(CHUNK, data.size - offset)
            val chunk = data.copyOfRange(offset, offset + len)
            try {
                svc().writeChunk(path, offset.toLong(), chunk)
            } catch (e: RemoteException) {
                throw ShellException("Binder error: ${e.message}")
            }
            offset += len
        }
        if (data.isEmpty()) {
            try {
                svc().writeChunk(path, 0L, ByteArray(0))
            } catch (e: RemoteException) {
                throw ShellException("Binder error: ${e.message}")
            }
        }
    }

    suspend fun copy(src: String, dst: String): Boolean = withContext(Dispatchers.IO) {
        try {
            svc().copyPath(src, dst)
        } catch (e: RemoteException) {
            throw ShellException("Binder error: ${e.message}")
        }
    }

    suspend fun rename(src: String, dst: String): Boolean = withContext(Dispatchers.IO) {
        try {
            svc().renamePath(src, dst)
        } catch (e: RemoteException) {
            throw ShellException("Binder error: ${e.message}")
        }
    }

    suspend fun delete(path: String): Boolean = withContext(Dispatchers.IO) {
        try {
            svc().deletePath(path)
        } catch (e: RemoteException) {
            throw ShellException("Binder error: ${e.message}")
        }
    }

    suspend fun makeDirectories(path: String): Boolean = withContext(Dispatchers.IO) {
        try {
            svc().makeDirectories(path)
        } catch (e: RemoteException) {
            throw ShellException("Binder error: ${e.message}")
        }
    }

    suspend fun identity(): String = withContext(Dispatchers.IO) {
        try {
            svc().identity()
        } catch (e: RemoteException) {
            throw ShellException("Binder error: ${e.message}")
        }
    }

    /** Which of the candidate roots can actually be listed with the current identity. */
    suspend fun accessibleRoots(candidates: List<String>): List<String> {
        val out = ArrayList<String>()
        for (c in candidates) {
            try {
                list(c)
                out.add(c)
            } catch (_: Exception) {
                // not accessible with the current uid - reported by the caller
            }
        }
        return out
    }

    fun sha256Hex(bytes: ByteArray): String {
        val md = MessageDigest.getInstance("SHA-256")
        md.update(bytes)
        val sb = StringBuilder()
        for (b in md.digest()) sb.append(String.format("%02x", b.toInt() and 0xFF))
        return sb.toString()
    }
}
