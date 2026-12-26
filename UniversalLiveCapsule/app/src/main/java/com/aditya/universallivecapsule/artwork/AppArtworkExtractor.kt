package com.aditya.universallivecapsule.artwork

import android.app.Notification
import android.app.Person
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.Icon
import android.media.MediaMetadata
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Parcelable
import android.util.LruCache
import android.util.Size
import androidx.annotation.DrawableRes
import androidx.core.content.ContextCompat
import androidx.core.graphics.scale
import com.aditya.universallivecapsule.R
import com.aditya.universallivecapsule.model.AppVisualIdentity
import com.aditya.universallivecapsule.model.ArtworkSource
import java.util.Locale

/**
 * Dynamically extracts app name, icon, notification artwork (BigPicture, LargeIcon,
 * Messaging sender avatar, MediaMetadata art, DownloadManager file thumbnails) and derives
 * WCAG-verified palette colors for ANY installed Android app.
 *
 * Also provides an honest, file-type-aware fallback visual identity for Android DownloadManager
 * rows whose originating app package is not exposed by the OS—never misattributing unknown
 * downloads to Universal Live Capsule's own icon/identity.
 */
class AppArtworkExtractor(private val context: Context) {

    private val packageManager: PackageManager = context.packageManager

    // Memory-bounded LRU cache (~4 MB cap) for resolved app & fallback icons.
    private val iconCache = object : LruCache<String, Bitmap>(4 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int =
            (value.byteCount / 1024).coerceAtLeast(1)
    }

    private val paletteCache = LruCache<Long, ExtractedColors>(96)
    private val identityCache = LruCache<String, AppVisualIdentity>(64)
    private val appNameCache = LruCache<String, String>(200)

    fun isPackageInstalled(packageName: String): Boolean {
        if (packageName.isBlank()) return false
        return runCatching {
            packageManager.getApplicationInfo(packageName, 0)
            true
        }.getOrDefault(false)
    }

    fun getAppName(packageName: String): String {
        if (packageName.isBlank()) return "Download Manager"
        appNameCache.get(packageName)?.let { return it }
        val resolved = runCatching {
            val info = packageManager.getApplicationInfo(packageName, 0)
            packageManager.getApplicationLabel(info).toString()
        }.getOrElse {
            packageName.substringAfterLast('.').replaceFirstChar { c -> c.uppercase() }
        }
        appNameCache.put(packageName, resolved)
        return resolved
    }

    fun getAppIconBitmap(packageName: String): Bitmap? {
        if (packageName.isBlank()) return null
        iconCache.get(packageName)?.let { cached ->
            if (!cached.isRecycled) return cached
        }
        val bitmap = runCatching {
            val drawable = packageManager.getApplicationIcon(packageName)
            drawableToScaledBitmap(drawable, ICON_SIZE_PX)
        }.getOrNull()
        if (bitmap != null) {
            iconCache.put(packageName, bitmap)
        }
        return bitmap
    }

    fun getCachedIconOnly(packageName: String): Bitmap? {
        if (packageName.isBlank()) return null
        return iconCache.get(packageName)?.takeIf { !it.isRecycled }
    }

    fun clearIdentityCache(stableKey: String) {
        identityCache.remove(stableKey)
    }

    fun buildVisualIdentity(
        packageName: String,
        stableKey: String? = null,
        notification: Notification? = null,
        mediaMetadata: MediaMetadata? = null,
        localDownloadUri: Uri? = null,
        overrideDisplayName: String? = null
    ): AppVisualIdentity {
        val appName = overrideDisplayName?.takeIf { it.isNotBlank() } ?: getAppName(packageName)
        val appIcon = getAppIconBitmap(packageName)

        var artwork: Bitmap? = null
        var source = ArtworkSource.APP_ICON_FALLBACK

        if (notification != null) {
            extractBigPicture(notification)?.let {
                artwork = it
                source = ArtworkSource.BIG_PICTURE
            }
        }

        if (artwork == null && mediaMetadata != null) {
            extractMediaArtwork(mediaMetadata)?.let {
                artwork = it
                source = ArtworkSource.MEDIA_ARTWORK
            }
        }

        if (artwork == null && localDownloadUri != null) {
            extractDownloadThumbnail(localDownloadUri)?.let {
                artwork = it
                source = ArtworkSource.DOWNLOAD_THUMBNAIL
            }
        }

        if (artwork == null && notification != null) {
            extractMessagingAvatar(notification)?.let {
                artwork = it
                source = ArtworkSource.MESSAGING_AVATAR
            }
        }

        if (artwork == null && notification != null) {
            extractLargeIcon(notification)?.let {
                artwork = it
                source = ArtworkSource.LARGE_ICON
            }
        }

        return assembleAndCacheIdentity(
            stableKey = stableKey,
            packageName = packageName,
            appName = appName,
            appIcon = appIcon,
            primaryArtwork = artwork,
            source = source
        )
    }

    /**
     * Builds an honest visual identity for Android DownloadManager downloads whose originating
     * third-party package is not exposed by Android. Uses:
     * 1. Real file thumbnail (via ContentResolver.loadThumbnail) when accessible.
     * 2. File-type-specific neutral vector icon (video/audio/image/archive/apk/file) — NEVER
     *    Universal Live Capsule's own launcher icon and NEVER a fabricated third-party app brand.
     */
    fun buildDownloadFallbackVisualIdentity(
        stableKey: String,
        fileName: String,
        mimeType: String?,
        localDownloadUri: Uri?,
        displayLabel: String = "Download Manager"
    ): AppVisualIdentity {
        val thumbnail = localDownloadUri?.let { extractDownloadThumbnail(it) }
        val fallbackIconRes = resolveDownloadFallbackIconRes(fileName, mimeType)
        val fallbackIcon = getResourceDrawableBitmap(fallbackIconRes)
        val source = if (thumbnail != null) {
            ArtworkSource.DOWNLOAD_THUMBNAIL
        } else {
            ArtworkSource.DOWNLOAD_TYPE_FALLBACK
        }

        return assembleAndCacheIdentity(
            stableKey = stableKey,
            packageName = UNKNOWN_DOWNLOAD_SOURCE_KEY,
            appName = displayLabel,
            appIcon = fallbackIcon,
            primaryArtwork = thumbnail,
            source = source
        )
    }

    private fun assembleAndCacheIdentity(
        stableKey: String?,
        packageName: String,
        appName: String,
        appIcon: Bitmap?,
        primaryArtwork: Bitmap?,
        source: ArtworkSource
    ): AppVisualIdentity {
        val paletteBitmap = primaryArtwork ?: appIcon
        val fingerprint = computeBitmapFingerprint(paletteBitmap, "$packageName:$appName", source)

        if (stableKey != null) {
            val cached = identityCache.get(stableKey)
            if (cached != null &&
                cached.artworkFingerprint == fingerprint &&
                cached.packageName == packageName &&
                cached.appName == appName &&
                (cached.primaryArtwork == null || !cached.primaryArtwork.isRecycled) &&
                (cached.appIcon == null || !cached.appIcon.isRecycled)
            ) {
                return cached
            }
        }

        val colors = paletteCache.get(fingerprint) ?: DynamicPaletteEngine.extract(paletteBitmap).also {
            paletteCache.put(fingerprint, it)
        }

        val identity = AppVisualIdentity(
            packageName = packageName,
            appName = appName,
            appIcon = appIcon,
            primaryArtwork = primaryArtwork,
            artworkSource = source,
            artworkFingerprint = fingerprint,
            dominantColorArgb = colors.dominantArgb,
            vibrantColorArgb = colors.vibrantArgb,
            darkBackdropColorArgb = colors.darkBackdropArgb,
            accentColorArgb = colors.accentArgb,
            onBackdropColorArgb = colors.onBackdropArgb
        )

        if (stableKey != null) {
            identityCache.put(stableKey, identity)
        }
        return identity
    }

    @DrawableRes
    private fun resolveDownloadFallbackIconRes(fileName: String, mimeType: String?): Int {
        val mime = mimeType.orEmpty().lowercase(Locale.ROOT)
        val ext = fileName.substringAfterLast('.', "").lowercase(Locale.ROOT)
        return when {
            mime.startsWith("video/") || ext in VIDEO_EXTS -> R.drawable.ic_download_video
            mime.startsWith("audio/") || ext in AUDIO_EXTS -> R.drawable.ic_download_audio
            mime.startsWith("image/") || ext in IMAGE_EXTS -> R.drawable.ic_download_image
            mime == "application/vnd.android.package-archive" || ext in APK_EXTS -> R.drawable.ic_download_apk
            mime.contains("zip") || mime.contains("rar") || mime.contains("tar") ||
                mime.contains("7z") || ext in ARCHIVE_EXTS -> R.drawable.ic_download_archive
            else -> R.drawable.ic_download_file
        }
    }

    private fun getResourceDrawableBitmap(@DrawableRes resId: Int): Bitmap? {
        val cacheKey = "res:$resId"
        iconCache.get(cacheKey)?.let { cached ->
            if (!cached.isRecycled) return cached
        }
        val bitmap = runCatching {
            val drawable = ContextCompat.getDrawable(context, resId) ?: return null
            drawableToScaledBitmap(drawable, ICON_SIZE_PX)
        }.getOrNull()
        if (bitmap != null) {
            iconCache.put(cacheKey, bitmap)
        }
        return bitmap
    }

    private fun computeBitmapFingerprint(
        bitmap: Bitmap?,
        identityTag: String,
        source: ArtworkSource
    ): Long {
        var hash = 1125899906842597L
        hash = 31L * hash + identityTag.hashCode()
        hash = 31L * hash + source.ordinal
        if (bitmap == null || bitmap.isRecycled || bitmap.width <= 0 || bitmap.height <= 0) {
            return hash
        }
        val safeBmp = toSoftwareArgb8888(bitmap) ?: return hash
        val w = safeBmp.width
        val h = safeBmp.height
        hash = 31L * hash + w
        hash = 31L * hash + h
        runCatching {
            for (gx in 0 until 4) {
                val x = ((w - 1) * gx) / 3
                for (gy in 0 until 4) {
                    val y = ((h - 1) * gy) / 3
                    hash = 31L * hash + safeBmp.getPixel(x, y)
                }
            }
        }
        return hash
    }

    private fun extractBigPicture(notification: Notification): Bitmap? {
        val extras = notification.extras ?: return null
        val pictureBitmap = getParcelableCompat(extras, Notification.EXTRA_PICTURE, Bitmap::class.java)
        if (pictureBitmap != null && !pictureBitmap.isRecycled) {
            return downsample(pictureBitmap, MAX_ARTWORK_PX)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val pictureIcon = getParcelableCompat(extras, Notification.EXTRA_PICTURE_ICON, Icon::class.java)
            if (pictureIcon != null) {
                return iconToScaledBitmap(pictureIcon, MAX_ARTWORK_PX)
            }
        }
        return null
    }

    private fun extractMediaArtwork(metadata: MediaMetadata): Bitmap? {
        val art = metadata.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
            ?: metadata.getBitmap(MediaMetadata.METADATA_KEY_ART)
            ?: metadata.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON)
        return art?.takeIf { !it.isRecycled }?.let { downsample(it, MAX_ARTWORK_PX) }
    }

    private fun extractDownloadThumbnail(uri: Uri): Bitmap? {
        return runCatching {
            val thumb = context.contentResolver.loadThumbnail(uri, Size(MAX_ARTWORK_PX, MAX_ARTWORK_PX), null)
            downsample(thumb, MAX_ARTWORK_PX)
        }.getOrNull()
    }

    private fun extractMessagingAvatar(notification: Notification): Bitmap? {
        val extras = notification.extras ?: return null
        val rawMessages = getParcelableArrayCompat(extras, Notification.EXTRA_MESSAGES)
        if (!rawMessages.isNullOrEmpty()) {
            val lastBundle = rawMessages.lastOrNull() as? Bundle
            val sender = lastBundle?.let {
                getParcelableCompat(it, "sender_person", Person::class.java)
            }
            sender?.icon?.let { icon ->
                return iconToScaledBitmap(icon, MAX_ARTWORK_PX)
            }
        }
        val person = getParcelableCompat(extras, Notification.EXTRA_MESSAGING_PERSON, Person::class.java)
        val personIcon = person?.icon
        if (personIcon != null) {
            return iconToScaledBitmap(personIcon, MAX_ARTWORK_PX)
        }
        return null
    }

    private fun extractLargeIcon(notification: Notification): Bitmap? {
        val largeIcon = notification.getLargeIcon()
        if (largeIcon != null) {
            return iconToScaledBitmap(largeIcon, MAX_ARTWORK_PX)
        }
        val extras = notification.extras ?: return null
        val legacyBitmap = getParcelableCompat(extras, Notification.EXTRA_LARGE_ICON, Bitmap::class.java)
        if (legacyBitmap != null && !legacyBitmap.isRecycled) {
            return downsample(legacyBitmap, MAX_ARTWORK_PX)
        }
        return null
    }

    private fun iconToScaledBitmap(icon: Icon, maxDim: Int): Bitmap? {
        return runCatching {
            val drawable = icon.loadDrawable(context) ?: return null
            drawableToScaledBitmap(drawable, maxDim)
        }.getOrNull()
    }

    private fun drawableToScaledBitmap(drawable: Drawable, maxDim: Int): Bitmap {
        if (drawable is BitmapDrawable && drawable.bitmap != null && !drawable.bitmap.isRecycled) {
            return downsample(drawable.bitmap, maxDim)
        }
        val intrinsicW = drawable.intrinsicWidth.takeIf { it > 0 } ?: maxDim
        val intrinsicH = drawable.intrinsicHeight.takeIf { it > 0 } ?: maxDim
        val scaleFactor = minOf(1f, maxDim.toFloat() / maxOf(intrinsicW, intrinsicH))
        val targetW = (intrinsicW * scaleFactor).toInt().coerceAtLeast(1)
        val targetH = (intrinsicH * scaleFactor).toInt().coerceAtLeast(1)
        val bitmap = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        drawable.setBounds(0, 0, canvas.width, canvas.height)
        drawable.draw(canvas)
        return bitmap
    }

    private fun downsample(source: Bitmap, maxDim: Int): Bitmap {
        val software = toSoftwareArgb8888(source) ?: source
        val w = software.width
        val h = software.height
        if (w <= maxDim && h <= maxDim) {
            return if (software === source) {
                runCatching { software.copy(Bitmap.Config.ARGB_8888, false) }.getOrNull() ?: software
            } else {
                software
            }
        }
        val ratio = maxDim.toFloat() / maxOf(w, h)
        val targetW = (w * ratio).toInt().coerceAtLeast(1)
        val targetH = (h * ratio).toInt().coerceAtLeast(1)
        return software.scale(targetW, targetH, filter = true)
    }

    private fun toSoftwareArgb8888(source: Bitmap): Bitmap? {
        if (source.isRecycled) return null
        val isHardware = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            source.config == Bitmap.Config.HARDWARE
        return if (isHardware) {
            runCatching { source.copy(Bitmap.Config.ARGB_8888, false) }.getOrNull()
        } else {
            source
        }
    }

    @Suppress("DEPRECATION")
    private fun <T> getParcelableCompat(bundle: Bundle, key: String, clazz: Class<T>): T? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            bundle.getParcelable(key, clazz)
        } else {
            bundle.getParcelable(key) as? T
        }
    }

    @Suppress("DEPRECATION")
    private fun getParcelableArrayCompat(bundle: Bundle, key: String): Array<Parcelable>? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            bundle.getParcelableArray(key, Parcelable::class.java)
        } else {
            bundle.getParcelableArray(key)
        }
    }

    companion object {
        const val UNKNOWN_DOWNLOAD_SOURCE_KEY = ""
        private const val ICON_SIZE_PX = 128
        private const val MAX_ARTWORK_PX = 320
        private val VIDEO_EXTS = setOf("mp4", "mkv", "webm", "mov", "avi", "m4v")
        private val AUDIO_EXTS = setOf("mp3", "flac", "wav", "m4a", "aac", "ogg", "opus")
        private val IMAGE_EXTS = setOf("jpg", "jpeg", "png", "webp", "gif", "heic", "bmp")
        private val ARCHIVE_EXTS = setOf("zip", "rar", "7z", "tar", "gz", "bz2", "xz")
        private val APK_EXTS = setOf("apk", "apks", "xapk", "aab")
    }
}
