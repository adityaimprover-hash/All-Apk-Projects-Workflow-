package com.adityasingh.trcompanion.shell

import android.content.Context
import android.os.Process
import android.system.Os
import androidx.annotation.Keep
import com.adityasingh.trcompanion.IFileService
import java.io.File
import java.io.RandomAccessFile
import java.security.MessageDigest

/**
 * The class Shizuku loads into its own process. It implements IFileService and does
 * real file I/O as the shell user (uid 2000 over ADB, uid 0 when Shizuku runs as root).
 *
 * It is NOT an Android Service: Shizuku instantiates it directly by class name.
 */
class UserService : IFileService.Stub() {

    constructor() : super()

    @Keep
    constructor(context: Context) : super()

    override fun destroy() {
        System.exit(0)
    }

    override fun identity(): String {
        return "{\"uid\":${Process.myUid()},\"pid\":${Process.myPid()}}"
    }

    override fun listDirectory(path: String, recursive: Boolean): String {
        val dir = File(path)
        if (!dir.exists()) return error("NOT_FOUND", "No such path: $path")
        if (!dir.isDirectory) return error("NOT_DIRECTORY", "Not a directory: $path")
        if (!dir.canRead()) return error("PERMISSION_DENIED", "Permission denied: $path")

        val collected = ArrayList<File>()
        if (recursive) {
            collect(dir, collected, 0)
        } else {
            val children = dir.listFiles()
            if (children == null) return error("PERMISSION_DENIED", "Permission denied: $path")
            collected.addAll(children)
        }

        val sb = StringBuilder()
        sb.append("{\"ok\":true,\"path\":\"").append(esc(dir.absolutePath)).append("\",\"entries\":[")
        for (i in collected.indices) {
            if (i > 0) sb.append(',')
            appendEntry(sb, collected[i])
        }
        sb.append("]}")
        return sb.toString()
    }

    override fun stat(path: String): String {
        val f = File(path)
        val sb = StringBuilder()
        sb.append("{\"ok\":true,\"path\":\"").append(esc(f.absolutePath)).append("\"")
        sb.append(",\"exists\":").append(f.exists())
        sb.append(",\"isDirectory\":").append(f.isDirectory)
        sb.append(",\"size\":").append(if (f.isDirectory) 0L else f.length())
        sb.append(",\"lastModified\":").append(f.lastModified())
        sb.append(",\"canRead\":").append(f.canRead())
        sb.append(",\"canWrite\":").append(f.canWrite())
        sb.append(",\"canExecute\":").append(f.canExecute())
        sb.append(",\"mode\":\"").append(modeOf(f.absolutePath, f.isDirectory)).append("\"")
        sb.append("}")
        return sb.toString()
    }

    override fun fileLength(path: String): Long {
        val f = File(path)
        if (!f.exists() || f.isDirectory || !f.canRead()) return -1L
        return f.length()
    }

    override fun readChunk(path: String, offset: Long, length: Int): ByteArray {
        if (length <= 0) return ByteArray(0)
        RandomAccessFile(File(path), "r").use { raf ->
            raf.seek(offset)
            val buf = ByteArray(length)
            var read = 0
            while (read < length) {
                val n = raf.read(buf, read, length - read)
                if (n < 0) break
                read += n
            }
            return if (read == length) buf else buf.copyOf(read)
        }
    }

    override fun writeChunk(path: String, offset: Long, data: ByteArray) {
        val f = File(path)
        f.parentFile?.let { if (!it.exists()) it.mkdirs() }
        RandomAccessFile(f, "rw").use { raf ->
            raf.seek(offset)
            raf.write(data)
        }
    }

    override fun deletePath(path: String): Boolean {
        val f = File(path)
        return if (f.isDirectory) f.deleteRecursively() else f.delete()
    }

    override fun copyPath(src: String, dst: String): Boolean {
        val from = File(src)
        val to = File(dst)
        if (!from.exists()) return false
        if (from.isDirectory) return false
        to.parentFile?.let { if (!it.exists()) it.mkdirs() }
        from.inputStream().use { input ->
            to.outputStream().use { output -> input.copyTo(output) }
        }
        return true
    }

    override fun makeDirectories(path: String): Boolean {
        val f = File(path)
        return f.exists() || f.mkdirs()
    }

    override fun pathExists(path: String): Boolean = File(path).exists()

    override fun sha256(path: String): String {
        val md = MessageDigest.getInstance("SHA-256")
        File(path).inputStream().use { input ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n <= 0) break
                md.update(buf, 0, n)
            }
        }
        return hex(md.digest())
    }

    override fun renamePath(src: String, dst: String): Boolean {
        val from = File(src)
        val to = File(dst)
        if (!from.exists()) return false
        to.parentFile?.let { if (!it.exists()) it.mkdirs() }
        if (to.exists()) to.delete()
        return from.renameTo(to)
    }

    override fun runShell(command: String): String {
        return try {
            val p = Runtime.getRuntime().exec(arrayOf("sh", "-c", command))
            val out = p.inputStream.bufferedReader().readText()
            val err = p.errorStream.bufferedReader().readText()
            p.waitFor()
            "{\"ok\":true,\"exit\":${p.exitValue()},\"stdout\":\"${esc(out)}\",\"stderr\":\"${esc(err)}\"}"
        } catch (t: Throwable) {
            error("EXEC_FAILED", t.toString())
        }
    }

    // ---------------------------------------------------------------- helpers

    private fun collect(dir: File, out: MutableList<File>, depth: Int) {
        if (depth > 8 || out.size >= 4000) return
        val children = dir.listFiles() ?: return
        for (c in children) {
            if (out.size >= 4000) return
            out.add(c)
            if (c.isDirectory) collect(c, out, depth + 1)
        }
    }

    private fun appendEntry(sb: StringBuilder, f: File) {
        sb.append("{\"name\":\"").append(esc(f.name)).append("\"")
        sb.append(",\"path\":\"").append(esc(f.absolutePath)).append("\"")
        sb.append(",\"isDirectory\":").append(f.isDirectory)
        sb.append(",\"size\":").append(if (f.isDirectory) 0L else f.length())
        sb.append(",\"lastModified\":").append(f.lastModified())
        sb.append(",\"canRead\":").append(f.canRead())
        sb.append(",\"canWrite\":").append(f.canWrite())
        sb.append(",\"canExecute\":").append(f.canExecute())
        sb.append(",\"mode\":\"").append(modeOf(f.absolutePath, f.isDirectory)).append("\"")
        sb.append("}")
    }

    private fun modeOf(path: String, isDirectory: Boolean): String {
        return try {
            val st = Os.stat(path)
            val perms = st.st_mode and 0x1FF
            val sb = StringBuilder()
            sb.append(if (isDirectory) 'd' else '-')
            sb.append(if (perms and 0x100 != 0) 'r' else '-')
            sb.append(if (perms and 0x080 != 0) 'w' else '-')
            sb.append(if (perms and 0x040 != 0) 'x' else '-')
            sb.append(if (perms and 0x020 != 0) 'r' else '-')
            sb.append(if (perms and 0x010 != 0) 'w' else '-')
            sb.append(if (perms and 0x008 != 0) 'x' else '-')
            sb.append(if (perms and 0x004 != 0) 'r' else '-')
            sb.append(if (perms and 0x002 != 0) 'w' else '-')
            sb.append(if (perms and 0x001 != 0) 'x' else '-')
            sb.toString()
        } catch (t: Throwable) {
            "??????????"
        }
    }

    private fun error(code: String, message: String): String =
        "{\"ok\":false,\"error\":\"${esc(code)}\",\"message\":\"${esc(message)}\"}"

    private fun esc(s: String): String {
        val sb = StringBuilder(s.length + 8)
        for (c in s) {
            when (c) {
                '\\' -> sb.append("\\\\")
                '"' -> sb.append("\\\"")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                else -> if (c.code < 0x20) sb.append("\\u").append(String.format("%04x", c.code)) else sb.append(c)
            }
        }
        return sb.toString()
    }

    private fun hex(bytes: ByteArray): String {
        val sb = StringBuilder(bytes.size * 2)
        for (b in bytes) sb.append(String.format("%02x", b.toInt() and 0xFF))
        return sb.toString()
    }
}
