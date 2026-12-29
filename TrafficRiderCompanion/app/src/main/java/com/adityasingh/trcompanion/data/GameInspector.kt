package com.adityasingh.trcompanion.data

import android.content.Context
import android.content.pm.PackageManager
import java.io.File
import java.util.zip.ZipFile

data class GameInfo(
    val installed: Boolean = false,
    val packageName: String = GamePaths.PACKAGE,
    val versionName: String = "",
    val versionCode: Long = 0,
    val targetSdk: Int = 0,
    val minSdk: Int = 0,
    val installer: String = "",
    val apkPath: String = "",
    val splitApks: List<String> = emptyList(),
    val nativeLibraryDir: String = "",
    val firstInstallTime: Long = 0,
    val lastUpdateTime: Long = 0,
    val permissions: List<String> = emptyList(),
    val engineNotes: List<String> = emptyList(),
    val apkFindings: List<String> = emptyList(),
    val playGamesInstalled: Boolean = false,
    val playGamesSignals: List<String> = emptyList(),
    val error: String? = null
)

/**
 * Phase 1 on the device itself: what is installed, what the APK contains, whether
 * it is Unity with IL2CPP, and whether Google Play Games is in the picture.
 */
object GameInspector {

    fun inspect(context: Context): GameInfo {
        val pm = context.packageManager
        return try {
            @Suppress("DEPRECATION")
            val pi = pm.getPackageInfo(
                GamePaths.PACKAGE,
                PackageManager.GET_PERMISSIONS or PackageManager.GET_SERVICES or PackageManager.GET_META_DATA
            )
            val app = pi.applicationInfo ?: return GameInfo(
                installed = false,
                error = "Android returned no application info for ${GamePaths.PACKAGE}"
            )
            val splits = app.splitSourceDirs?.toList() ?: emptyList()
            val installer = try {
                @Suppress("DEPRECATION")
                pm.getInstallSourceInfo(GamePaths.PACKAGE).installingPackageName ?: "unknown"
            } catch (t: Throwable) {
                "unknown"
            }

            val zipFindings = ArrayList<String>()
            val names = readApkEntries(app.sourceDir)
            if (names.isNotEmpty()) {
                zipFindings.add("APK archive entries read: ${names.size}")
                if (names.any { it.endsWith("/libunity.so") }) zipFindings.add("libunity.so present: Unity engine")
                if (names.any { it.endsWith("/libil2cpp.so") }) zipFindings.add("libil2cpp.so present: IL2CPP scripting backend")
                if (names.any { it.startsWith("assets/bin/Data/Managed/") }) zipFindings.add("assets/bin/Data/Managed present: Mono scripting backend")
                if (names.any { it.contains("globalgamemanagers") }) zipFindings.add("globalgamemanagers present: Unity data files")
                if (names.any { it.contains("Addressables", ignoreCase = true) }) zipFindings.add("Addressables entries present: Unity Addressables content")
                if (names.any { it.contains("il2cpp") && it.endsWith(".so") && !it.endsWith("libil2cpp.so") }) zipFindings.add("Other IL2CPP shared library present")
                val abis = names.filter { it.startsWith("lib/") && it.endsWith(".so") }
                    .mapNotNull { it.split('/').getOrNull(1) }
                    .distinct()
                if (abis.isNotEmpty()) zipFindings.add("Native ABIs in APK: ${abis.joinToString(", ")}")
                if (names.any { it.endsWith("libil2cpp.so") }) {
                    zipFindings.add("IL2CPP means the game logic is native code; string and class names live in libil2cpp.so and global-metadata.dat")
                }
            } else {
                zipFindings.add("Could not read the APK archive")
            }

            val playGamesInstalled = try {
                pm.getPackageInfo("com.google.android.play.games", 0)
                true
            } catch (t: Throwable) {
                false
            }

            val signals = ArrayList<String>()
            val permissions = pi.requestedPermissions?.toList() ?: emptyList()
            permissions.filter { it.contains("games", ignoreCase = true) }
                .forEach { signals.add("Permission requested by the game: $it") }
            pi.services?.mapNotNull { it.name }?.filter { it.contains("games", ignoreCase = true) }
                ?.forEach { signals.add("Service declared: $it") }
            app.metaData?.keySet()?.filter { it.contains("games", ignoreCase = true) || it.contains("gms.ads") }
                ?.forEach { signals.add("Manifest meta-data: $it") }
            if (signals.isEmpty()) signals.add("No Play Games service, permission or meta-data found in the installed package")

            GameInfo(
                installed = true,
                packageName = GamePaths.PACKAGE,
                versionName = pi.versionName ?: "",
                versionCode = pi.longVersionCode,
                targetSdk = app.targetSdkVersion,
                minSdk = app.minSdkVersion,
                installer = installer,
                apkPath = app.sourceDir ?: "",
                splitApks = splits,
                nativeLibraryDir = app.nativeLibraryDir ?: "",
                firstInstallTime = pi.firstInstallTime,
                lastUpdateTime = pi.lastUpdateTime,
                permissions = permissions,
                engineNotes = zipFindings,
                apkFindings = zipFindings,
                playGamesInstalled = playGamesInstalled,
                playGamesSignals = signals
            )
        } catch (e: PackageManager.NameNotFoundException) {
            GameInfo(
                installed = false,
                error = "Traffic Rider (${GamePaths.PACKAGE}) is not installed on this device"
            )
        } catch (t: Throwable) {
            GameInfo(installed = false, error = t.toString())
        }
    }

    private fun readApkEntries(apkPath: String?): List<String> {
        if (apkPath == null) return emptyList()
        return try {
            val out = ArrayList<String>()
            ZipFile(File(apkPath)).use { zip ->
                val en = zip.entries()
                while (en.hasMoreElements() && out.size < 40000) {
                    out.add(en.nextElement().name)
                }
            }
            out
        } catch (t: Throwable) {
            emptyList()
        }
    }
}
