package com.offline.musicplayer.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.offline.musicplayer.ui.motion.LocalReducedMotion
import java.io.File

/**
 * Renders local persistent artwork asynchronously with GPU hardware bitmaps, explicit cache keys,
 * and optional thumbnail decode sizing so high-resolution album art is never over-decoded for
 * small list thumbnails or copied unnecessarily during animations.
 */
@Composable
fun SafeArtworkImage(
    artworkPath: String?,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    imageModifier: Modifier = Modifier.fillMaxSize(),
    contentScale: ContentScale = ContentScale.Crop,
    decodeSizePx: Int? = null,
    onLoadError: (() -> Unit)? = null,
    placeholder: @Composable () -> Unit
) {
    val context = LocalContext.current
    val reducedMotion = LocalReducedMotion.current
    var loadFailed by remember(artworkPath) { mutableStateOf(false) }

    Box(
        modifier = modifier,
        contentAlignment = Alignment.Center
    ) {
        if (!artworkPath.isNullOrBlank() && !loadFailed) {
            val request = remember(artworkPath, reducedMotion, decodeSizePx) {
                val cacheKey = if (decodeSizePx != null) "${artworkPath}_$decodeSizePx" else artworkPath
                ImageRequest.Builder(context)
                    .data(File(artworkPath))
                    .memoryCacheKey(cacheKey)
                    .diskCacheKey(cacheKey)
                    .allowHardware(true)
                    .crossfade(if (reducedMotion) 0 else 180)
                    .apply {
                        if (decodeSizePx != null && decodeSizePx > 0) {
                            size(decodeSizePx, decodeSizePx)
                        }
                    }
                    .build()
            }
            AsyncImage(
                model = request,
                contentDescription = contentDescription,
                contentScale = contentScale,
                onError = {
                    if (!loadFailed) {
                        loadFailed = true
                        onLoadError?.invoke()
                    }
                },
                modifier = imageModifier
            )
        } else {
            placeholder()
        }
    }
}
