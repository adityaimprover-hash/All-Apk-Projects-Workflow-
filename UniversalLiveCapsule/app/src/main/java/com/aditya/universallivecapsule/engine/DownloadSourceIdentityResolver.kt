package com.aditya.universallivecapsule.engine

sealed class ResolvedDownloadOrigin {
    /** Originating app package was genuinely identified (via notification correlation, OS column, or explicit self-test). */
    data class KnownApp(
        val packageName: String,
        val overrideLabel: String? = null
    ) : ResolvedDownloadOrigin()

    /** Android DownloadManager did not expose the originating third-party app; use neutral Download Manager fallback. */
    data class UnknownDownloadManagerSource(
        val fallbackLabel: String = "Download Manager"
    ) : ResolvedDownloadOrigin()
}

/**
 * Resolves the authentic originating application for an Android DownloadManager entry without:
 * - misattributing every DownloadManager entry to Universal Live Capsule's own package, or
 * - fabricating/guessing an app identity when Android does not expose it.
 */
object DownloadSourceIdentityResolver {

    private const val SYSTEM_DOWNLOAD_PROVIDER = "com.android.providers.downloads"

    fun resolve(
        downloadId: Long,
        exposedNotificationPackage: String?,
        correlatedNotificationPackage: String?,
        isDiagnosticSelfDownload: Boolean,
        hostPackageName: String,
        isPackageInstalled: (String) -> Boolean
    ): ResolvedDownloadOrigin {
        // 1. Explicit self-initiated diagnostic download triggered from Universal Live Capsule's test button
        if (isDiagnosticSelfDownload) {
            return ResolvedDownloadOrigin.KnownApp(
                packageName = hostPackageName,
                overrideLabel = "Download Test"
            )
        }

        // 2. Real originating package exposed by DownloadProvider column (when accessible on OEM builds)
        val exposed = exposedNotificationPackage?.trim().orEmpty()
        if (exposed.isNotEmpty() &&
            exposed != hostPackageName &&
            exposed != SYSTEM_DOWNLOAD_PROVIDER &&
            isPackageInstalled(exposed)
        ) {
            return ResolvedDownloadOrigin.KnownApp(packageName = exposed)
        }

        // 3. Correlated active notification from another installed app (e.g., Chrome, Firefox, Telegram)
        val correlated = correlatedNotificationPackage?.trim().orEmpty()
        if (correlated.isNotEmpty() &&
            correlated != hostPackageName &&
            correlated != SYSTEM_DOWNLOAD_PROVIDER &&
            isPackageInstalled(correlated)
        ) {
            return ResolvedDownloadOrigin.KnownApp(packageName = correlated)
        }

        // 4. Honest fallback: Android did not expose the source app -> DO NOT assign hostPackageName
        return ResolvedDownloadOrigin.UnknownDownloadManagerSource()
    }
}
