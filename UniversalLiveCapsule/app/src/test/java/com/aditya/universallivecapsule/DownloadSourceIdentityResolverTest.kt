package com.aditya.universallivecapsule

import com.aditya.universallivecapsule.engine.DownloadSourceIdentityResolver
import com.aditya.universallivecapsule.engine.ResolvedDownloadOrigin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DownloadSourceIdentityResolverTest {

    private val hostPkg = "com.aditya.universallivecapsule"
    private val installed = setOf(
        hostPkg,
        "com.android.chrome",
        "org.mozilla.firefox",
        "org.telegram.messenger"
    )

    @Test
    fun resolvesChromeWhenExposedOrCorrelated() {
        val fromExposed = DownloadSourceIdentityResolver.resolve(
            downloadId = 10L,
            exposedNotificationPackage = "com.android.chrome",
            correlatedNotificationPackage = null,
            isDiagnosticSelfDownload = false,
            hostPackageName = hostPkg,
            isPackageInstalled = installed::contains
        )
        assertEquals(ResolvedDownloadOrigin.KnownApp("com.android.chrome"), fromExposed)

        val fromCorrelated = DownloadSourceIdentityResolver.resolve(
            downloadId = 11L,
            exposedNotificationPackage = null,
            correlatedNotificationPackage = "org.mozilla.firefox",
            isDiagnosticSelfDownload = false,
            hostPackageName = hostPkg,
            isPackageInstalled = installed::contains
        )
        assertEquals(ResolvedDownloadOrigin.KnownApp("org.mozilla.firefox"), fromCorrelated)
    }

    @Test
    fun fallsBackNeutrallyInsteadOfMisattributingToHostApp() {
        val resolved = DownloadSourceIdentityResolver.resolve(
            downloadId = 25L,
            exposedNotificationPackage = null,
            correlatedNotificationPackage = null,
            isDiagnosticSelfDownload = false,
            hostPackageName = hostPkg,
            isPackageInstalled = installed::contains
        )
        assertTrue(resolved is ResolvedDownloadOrigin.UnknownDownloadManagerSource)
    }

    @Test
    fun ignoresSystemDownloadProviderAndUninstalledPackages() {
        val resolved = DownloadSourceIdentityResolver.resolve(
            downloadId = 30L,
            exposedNotificationPackage = "com.android.providers.downloads",
            correlatedNotificationPackage = "com.fake.uninstalled.app",
            isDiagnosticSelfDownload = false,
            hostPackageName = hostPkg,
            isPackageInstalled = installed::contains
        )
        assertTrue(resolved is ResolvedDownloadOrigin.UnknownDownloadManagerSource)
    }

    @Test
    fun labelsExplicitDiagnosticSelfDownloadCleanly() {
        val resolved = DownloadSourceIdentityResolver.resolve(
            downloadId = 99L,
            exposedNotificationPackage = null,
            correlatedNotificationPackage = null,
            isDiagnosticSelfDownload = true,
            hostPackageName = hostPkg,
            isPackageInstalled = installed::contains
        )
        assertEquals(
            ResolvedDownloadOrigin.KnownApp(hostPkg, overrideLabel = "Download Test"),
            resolved
        )
    }
}
