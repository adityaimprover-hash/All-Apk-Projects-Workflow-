package com.adityasingh.trcompanion.data

import com.adityasingh.trcompanion.shell.RemoteFs
import java.nio.charset.StandardCharsets

data class IdentifierHit(
    val identifier: String,
    val offset: Int,
    val context: String
)

data class EditableField(
    val key: String,
    val value: Long,
    val start: Int,
    val end: Int,
    val preview: String,
    val pattern: String
)

data class SaveAnalysis(
    val path: String,
    val size: Int,
    val sha256: String,
    val format: String,
    val text: String?,
    val hits: List<IdentifierHit>,
    val fields: List<EditableField>,
    val summary: String
)

/**
 * Inspects the bytes of a candidate save file. It reports what is really in the file:
 * the identifiers it finds, the format, and any numeric fields that can be edited.
 * It never claims a key exists when it does not appear in the file.
 */
object SaveAnalyzer {

    fun analyze(path: String, bytes: ByteArray): SaveAnalysis {
        val text = decodeText(bytes)
        val hits = findHits(bytes)
        val fields = if (text != null) findFields(text) else emptyList()
        val format = classify(bytes, text, hits)
        val summary = buildString {
            append(if (text != null) "Readable text" else "Binary data")
            append(" · ").append(hits.size).append(" identifier hit(s)")
            if (fields.isNotEmpty()) append(" · ").append(fields.size).append(" editable numeric field(s)")
        }
        return SaveAnalysis(
            path = path,
            size = bytes.size,
            sha256 = RemoteFs.sha256Hex(bytes),
            format = format,
            text = text,
            hits = hits,
            fields = fields,
            summary = summary
        )
    }

    fun decodeText(bytes: ByteArray): String? {
        if (bytes.isEmpty()) return null
        if (bytes.any { it == 0.toByte() }) return null
        val s = String(bytes, StandardCharsets.UTF_8)
        return if (s.indexOf('\uFFFD') >= 0) null else s
    }

    private fun classify(bytes: ByteArray, text: String?, hits: List<IdentifierHit>): String {
        if (text != null) {
            val t = text.trimStart()
            return when {
                t.startsWith("{") || t.startsWith("[") -> "JSON"
                t.startsWith("<") -> if (t.contains("<map") || t.contains("name=\"")) "XML (SharedPreferences-style)" else "XML"
                else -> "Text"
            }
        }
        return if (hits.isEmpty()) "Binary - no plain-text identifiers (obscured or encrypted)"
        else "Binary - identifiers found as plain text"
    }

    fun findHits(bytes: ByteArray): List<IdentifierHit> {
        val out = ArrayList<IdentifierHit>()
        for (identifier in GamePaths.IDENTIFIERS) {
            val needle = identifier.toByteArray(StandardCharsets.US_ASCII)
            var from = 0
            var count = 0
            while (count < 20) {
                val idx = indexOf(bytes, needle, from)
                if (idx < 0) break
                out.add(IdentifierHit(identifier, idx, contextOf(bytes, idx, needle.size)))
                from = idx + needle.size
                count++
            }
        }
        return out.sortedBy { it.offset }
    }

    fun findFields(text: String): List<EditableField> {
        val out = ArrayList<EditableField>()
        for (key in GamePaths.NUMERIC_KEYS) {
            // {"bankCash": 12345} or {"bankCash": "12345"}
            Regex("\"$key\"\\s*:\\s*\"?(\\d+)\"?").findAll(text).forEach { m ->
                add(out, text, key, m, 1, "json")
            }
            // <int name="bankCash" value="12345" />
            Regex("name=\"$key\"[^>]*?value=\"(\\d+)\"").findAll(text).forEach { m ->
                add(out, text, key, m, 1, "xml-attribute")
            }
            // <long name="bankCash">12345</long>
            Regex("name=\"$key\"[^>]*>(\\d+)<").findAll(text).forEach { m ->
                add(out, text, key, m, 1, "xml-element")
            }
            // bankCash=12345  /  bankCash: 12345
            Regex("(?m)^\\s*\"?$key\"?\\s*[=:]\\s*(\\d+)\\s*$").findAll(text).forEach { m ->
                add(out, text, key, m, 1, "key-value")
            }
        }
        return out.sortedBy { it.start }
    }

    private fun add(out: MutableList<EditableField>, text: String, key: String, m: MatchResult, group: Int, pattern: String) {
        val g = m.groups[group] ?: return
        val raw = g.value
        val value = raw.toLongOrNull() ?: return
        out.add(
            EditableField(
                key = key,
                value = value,
                start = g.range.first,
                end = g.range.last + 1,
                preview = lineAround(text, m.range.first),
                pattern = pattern
            )
        )
    }

    /** Replaces the digits of one field and returns the new file text. */
    fun applyEdit(text: String, field: EditableField, newValue: Long): String {
        if (field.start < 0 || field.end > text.length || field.start >= field.end) {
            throw IllegalArgumentException("Field position is outside the file")
        }
        if (newValue < 0) throw IllegalArgumentException("Value must be 0 or more")
        return text.replaceRange(field.start, field.end, newValue.toString())
    }

    private fun lineAround(text: String, index: Int): String {
        val from = text.lastIndexOf('\n', (index - 1).coerceAtLeast(0)).let { if (it < 0) 0 else it + 1 }
        val to = text.indexOf('\n', index).let { if (it < 0) text.length else it }
        val line = text.substring(from, to).trim()
        return if (line.length > 160) line.substring(0, 160) + "…" else line
    }

    private fun contextOf(bytes: ByteArray, index: Int, length: Int): String {
        val from = (index - 48).coerceAtLeast(0)
        val to = (index + length + 48).coerceAtMost(bytes.size)
        val sb = StringBuilder()
        for (i in from until to) {
            val c = bytes[i].toInt() and 0xFF
            sb.append(if (c in 32..126) c.toChar() else '·')
        }
        return sb.toString()
    }

    private fun indexOf(haystack: ByteArray, needle: ByteArray, from: Int): Int {
        if (needle.isEmpty()) return -1
        val last = haystack.size - needle.size
        var i = from
        while (i <= last) {
            var j = 0
            while (j < needle.size && haystack[i + j] == needle[j]) j++
            if (j == needle.size) return i
            i++
        }
        return -1
    }
}
