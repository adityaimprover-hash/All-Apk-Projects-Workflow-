package com.adityasingh.trcompanion.data

import com.adityasingh.trcompanion.shell.RemoteEntry
import com.adityasingh.trcompanion.shell.RemoteFs

data class ScanCandidate(
    val entry: RemoteEntry,
    val analysis: SaveAnalysis?,
    val error: String? = null
)

data class RootAccess(
    val path: String,
    val label: String,
    val accessible: Boolean,
    val message: String
)

data class ScanResult(
    val roots: List<RootAccess>,
    val candidates: List<ScanCandidate>
) {
    val accessibleRoots: List<String> get() = roots.filter { it.accessible }.map { it.path }
    val blockedRoots: List<RootAccess> get() = roots.filter { !it.accessible }
}

/** A plain-text balance value found in a save file, with the SHA-256 of the file it came from. */
data class Balance(
    val key: String,
    val value: Long,
    val filePath: String,
    val sha256: String
)

data class BalanceReport(
    val cash: Balance?,
    val gold: Balance?,
    val scan: ScanResult,
    val blockedReasons: List<String>,
    val notes: List<String>
)

/**
 * Shared scanning logic for the Save and Cash & Gold screens. Everything it reports
 * comes from bytes actually read through the Shizuku shell service.
 */
object SaveScanner {

    private const val MAX_CANDIDATES = 60
    private const val MAX_CANDIDATE_BYTES = 8L * 1024 * 1024

    suspend fun scan(): ScanResult {
        val roots = ArrayList<RootAccess>()
        val files = ArrayList<RemoteEntry>()

        for (root in GamePaths.ROOTS) {
            try {
                RemoteFs.list(root.path)
                roots.add(RootAccess(root.path, root.label, true, "Accessible"))
                val listing = RemoteFs.list(root.path, recursive = true)
                for (e in listing.entries) {
                    if (e.isDirectory || !e.canRead) continue
                    if (e.size <= 0L || e.size > MAX_CANDIDATE_BYTES) continue
                    files.add(e)
                }
            } catch (t: Throwable) {
                roots.add(RootAccess(root.path, root.label, false, t.message ?: t.toString()))
            }
        }

        files.sortBy { it.size }
        val candidates = ArrayList<ScanCandidate>()
        for (e in files.take(MAX_CANDIDATES)) {
            try {
                val bytes = RemoteFs.readBytes(e.path, MAX_CANDIDATE_BYTES)
                candidates.add(ScanCandidate(e, SaveAnalyzer.analyze(e.path, bytes)))
            } catch (t: Throwable) {
                candidates.add(ScanCandidate(e, null, t.message))
            }
        }
        return ScanResult(roots, candidates)
    }

    suspend fun scanBalances(): BalanceReport {
        val result = scan()
        var cash: Balance? = null
        var gold: Balance? = null
        for (c in result.candidates) {
            val a = c.analysis ?: continue
            for (f in a.fields) {
                if (f.key == "bankCash" && cash == null) {
                    cash = Balance(f.key, f.value, c.entry.path, a.sha256)
                }
                if (f.key == "bankGold" && gold == null) {
                    gold = Balance(f.key, f.value, c.entry.path, a.sha256)
                }
            }
        }

        val reasons = ArrayList<String>()
        if (result.blockedRoots.isNotEmpty()) {
            for (b in result.blockedRoots) {
                reasons.add(
                    "Android sandbox: ${b.path} is blocked for the shell uid — ${b.message}. " +
                        "Android only lets the game's own uid or root read that folder."
                )
            }
        }
        if (cash == null && gold == null) {
            if (result.candidates.isEmpty()) {
                reasons.add("No readable save file was found in the accessible folders (Android/data, Android/obb).")
            } else {
                val withHits = result.candidates.count { it.analysis?.hits?.isNotEmpty() == true }
                val anyFields = result.candidates.any { it.analysis?.fields?.isNotEmpty() == true }
                if (!anyFields) {
                    reasons.add(
                        "Encryption or obfuscation: ${result.candidates.size} file(s) were read, " +
                            "${result.candidates.count { it.analysis?.text == null }} of them are binary, and none " +
                            "contains a plain-text bankCash/bankGold number" +
                            (if (withHits > 0) " (identifier names were found but not their values)." else " (no identifier names either).") +
                            " Values stored by ObscuredPrefs / ObscuredFilePrefs are not decrypted here."
                    )
                }
            }
        }

        val notes = ArrayList<String>()
        notes.add("A local edit only changes the file on this phone. A Google Play Games cloud save is not touched and can overwrite the local value on the next sync.")
        notes.add("Close Traffic Rider before changing a value. If the game keeps the balance in memory it can write the old number back over the file.")
        if (cash != null || gold != null) {
            notes.add("The value was read from a plain-text field the game itself wrote. The app can change the number and verify the file; whether the game accepts it depends on the game.")
        }

        return BalanceReport(cash, gold, result, reasons, notes)
    }
}
