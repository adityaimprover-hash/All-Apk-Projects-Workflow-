package com.offline.musicplayer.ui.screens.graffiti

import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.annotation.DrawableRes
import androidx.compose.runtime.Immutable
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Runtime sprite-sheet and environment texture bundle for the Graffiti Train theme.
 *
 * Note: Runtime character animation uses the two 4x2 sprite sheets ([djIdleSheet], [djActionSheet])
 * combined with Compose Canvas transforms. The 13 separated PNG cutout layers and manifest under
 * `assets/graffiti_rig/` are non-runtime source assets for optional external Spine/Rive rigging.
 */
@Immutable
data class GraffitiThemeAssets(
    val backdrop: ImageBitmap,
    val trainCarriage: ImageBitmap,
    val djIdleSheet: ImageBitmap,
    val djActionSheet: ImageBitmap,
    val vfxAtlas: ImageBitmap
) {
    companion object {
        // Exact pixel-verified normalized interior bounds (inset 1px inside the matte dark panel
        // lip of the 1317x491 graffiti_train_carriage.png asset so artwork never bleeds onto the frame).
        val TRAIN_ARTWORK_SLOT = Rect(
            left = 0.4100f,
            top = 0.2200f,
            right = 0.5907f,
            bottom = 0.7026f
        )

        const val DJ_SHEET_COLS = 4
        const val DJ_SHEET_ROWS = 2
        const val VFX_COLS = 6
        const val VFX_ROWS = 4

        @Volatile
        private var cachedAssets: GraffitiThemeAssets? = null

        fun getCachedOrNull(): GraffitiThemeAssets? = cachedAssets

        suspend fun load(
            resources: Resources,
            @DrawableRes backdropRes: Int,
            @DrawableRes trainRes: Int,
            @DrawableRes idleSheetRes: Int,
            @DrawableRes actionSheetRes: Int,
            @DrawableRes vfxRes: Int
        ): GraffitiThemeAssets? {
            cachedAssets?.let { return it }
            return withContext(Dispatchers.IO) {
                cachedAssets?.let { return@withContext it }
                val opts = BitmapFactory.Options().apply {
                    inPreferredConfig = Bitmap.Config.ARGB_8888
                    inScaled = false
                }
                val backdropBmp = BitmapFactory.decodeResource(resources, backdropRes, opts) ?: return@withContext null
                val trainBmp = BitmapFactory.decodeResource(resources, trainRes, opts) ?: return@withContext null
                val idleBmp = BitmapFactory.decodeResource(resources, idleSheetRes, opts) ?: return@withContext null
                val actionBmp = BitmapFactory.decodeResource(resources, actionSheetRes, opts) ?: return@withContext null
                val vfxBmp = BitmapFactory.decodeResource(resources, vfxRes, opts) ?: return@withContext null

                val loaded = GraffitiThemeAssets(
                    backdrop = backdropBmp.asImageBitmap(),
                    trainCarriage = trainBmp.asImageBitmap(),
                    djIdleSheet = idleBmp.asImageBitmap(),
                    djActionSheet = actionBmp.asImageBitmap(),
                    vfxAtlas = vfxBmp.asImageBitmap()
                )
                cachedAssets = loaded
                loaded
            }
        }
    }
}

/**
 * Thread-safe, memory-aware LRU cache bounded by exact byte allocation size rather than entry count.
 * Evicts least-recently-used entries whenever [sizeBytes] exceeds [maxSizeBytes] and refuses to
 * retain single entries larger than [maxSizeBytes].
 */
class ByteSizedLruCache<K : Any, V : Any>(
    val maxSizeBytes: Int
) {
    init {
        require(maxSizeBytes > 0) { "maxSizeBytes must be > 0, was $maxSizeBytes" }
    }

    private data class SizedEntry<V>(
        val value: V,
        val byteSize: Int
    )

    private val lock = Any()
    private val map = LinkedHashMap<K, SizedEntry<V>>(16, 0.75f, true)
    private var currentBytes: Int = 0

    fun get(key: K): V? = synchronized(lock) {
        map[key]?.value
    }

    /**
     * Stores [value] charged at [byteSize] bytes. Returns true if retained in cache,
     * or false if [byteSize] exceeds [maxSizeBytes] (in which case any prior entry for [key] is removed).
     */
    fun put(key: K, value: V, byteSize: Int): Boolean {
        val safeBytes = byteSize.coerceAtLeast(1)
        synchronized(lock) {
            val previous = map.remove(key)
            if (previous != null) {
                currentBytes -= previous.byteSize
            }
            if (safeBytes > maxSizeBytes) {
                return false
            }
            map[key] = SizedEntry(value, safeBytes)
            currentBytes += safeBytes
            trimToSizeLocked()
            return true
        }
    }

    fun remove(key: K): V? = synchronized(lock) {
        val removed = map.remove(key) ?: return@synchronized null
        currentBytes -= removed.byteSize
        removed.value
    }

    fun clear() = synchronized(lock) {
        map.clear()
        currentBytes = 0
    }

    fun sizeBytes(): Int = synchronized(lock) { currentBytes }

    fun entryCount(): Int = synchronized(lock) { map.size }

    private fun trimToSizeLocked() {
        val iterator = map.entries.iterator()
        while (currentBytes > maxSizeBytes && iterator.hasNext()) {
            val eldest = iterator.next()
            currentBytes -= eldest.value.byteSize
            iterator.remove()
        }
        if (currentBytes < 0) {
            currentBytes = 0
        }
    }
}

/**
 * Thread-safe, memory-bounded LRU cache for decoded album cover [ImageBitmap]s read from
 * OfflineMusicPlayer's existing cached `Song.artworkPath` files.
 *
 * Capacity is measured in decoded Android [Bitmap.allocationByteCount] bytes (4 MiB to 16 MiB,
 * scaled to 1/16 of JVM max heap).
 */
object GraffitiArtworkBitmapCache {
    private const val MIN_CACHE_BYTES = 4 * 1024 * 1024   // 4 MiB
    private const val MAX_CACHE_BYTES = 16 * 1024 * 1024  // 16 MiB
    private const val MAX_EDGE_PX = 512

    private val defaultMaxBytes: Int = run {
        val sixteenthHeap = (Runtime.getRuntime().maxMemory() / 16L)
            .coerceIn(MIN_CACHE_BYTES.toLong(), MAX_CACHE_BYTES.toLong())
        sixteenthHeap.toInt()
    }

    private val cache = ByteSizedLruCache<String, ImageBitmap>(defaultMaxBytes)

    fun maxSizeBytes(): Int = cache.maxSizeBytes
    fun sizeBytes(): Int = cache.sizeBytes()
    fun clear() = cache.clear()

    fun getCached(artworkPath: String?): ImageBitmap? {
        if (artworkPath.isNullOrBlank()) return null
        return cache.get(artworkPath)
    }

    suspend fun load(artworkPath: String?): ImageBitmap? {
        if (artworkPath.isNullOrBlank()) return null

        return withContext(Dispatchers.IO) {
            val file = File(artworkPath)
            if (!file.exists() || !file.isFile) {
                cache.remove(artworkPath)
                return@withContext null
            }

            cache.get(artworkPath)?.let { return@withContext it }

            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@withContext null

            var sampleSize = 1
            while (
                (bounds.outWidth / (sampleSize * 2)) >= MAX_EDGE_PX &&
                (bounds.outHeight / (sampleSize * 2)) >= MAX_EDGE_PX
            ) {
                sampleSize *= 2
            }

            val decodeOpts = BitmapFactory.Options().apply {
                inSampleSize = sampleSize
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            val decoded = BitmapFactory.decodeFile(file.absolutePath, decodeOpts)
                ?: return@withContext null
            val allocationBytes = decoded.allocationByteCount
                .takeIf { it > 0 }
                ?: decoded.byteCount.coerceAtLeast(decoded.width * decoded.height * 4)
            val imageBitmap = decoded.asImageBitmap()
            cache.put(artworkPath, imageBitmap, allocationBytes)
            imageBitmap
        }
    }
}

/**
 * Pure center-crop calculator preserving aspect ratio with zero stretching.
 */
fun computeCenterCropSrc(
    srcWidth: Int,
    srcHeight: Int,
    targetAspect: Float
): Pair<IntOffset, IntSize> {
    if (srcWidth <= 0 || srcHeight <= 0 || targetAspect <= 0f) {
        return IntOffset.Zero to IntSize(srcWidth.coerceAtLeast(1), srcHeight.coerceAtLeast(1))
    }
    val srcW = srcWidth.toFloat()
    val srcH = srcHeight.toFloat()
    val srcAspect = srcW / srcH

    return if (srcAspect > targetAspect) {
        val cropW = (srcH * targetAspect).toInt().coerceIn(1, srcWidth)
        val offsetX = ((srcWidth - cropW) / 2).coerceAtLeast(0)
        IntOffset(offsetX, 0) to IntSize(cropW, srcHeight)
    } else {
        val cropH = (srcW / targetAspect).toInt().coerceIn(1, srcHeight)
        val offsetY = ((srcHeight - cropH) / 2).coerceAtLeast(0)
        IntOffset(0, offsetY) to IntSize(srcWidth, cropH)
    }
}

fun computeCenterCropSrc(
    bitmap: ImageBitmap,
    targetAspect: Float
): Pair<IntOffset, IntSize> = computeCenterCropSrc(bitmap.width, bitmap.height, targetAspect)
