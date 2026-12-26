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
import coil.compose.AsyncImage
import java.io.File

/**
 * Renders local persistent artwork safely:
 * - Shows [placeholder] cleanly whenever [artworkPath] is null/blank or Coil reports a decode/missing-file error.
 * - Invokes [onLoadError] at most once per [artworkPath] so the caller can trigger background artwork recovery.
 */
@Composable
fun SafeArtworkImage(
    artworkPath: String?,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    imageModifier: Modifier = Modifier.fillMaxSize(),
    contentScale: ContentScale = ContentScale.Crop,
    onLoadError: (() -> Unit)? = null,
    placeholder: @Composable () -> Unit
) {
    var loadFailed by remember(artworkPath) { mutableStateOf(false) }

    Box(
        modifier = modifier,
        contentAlignment = Alignment.Center
    ) {
        if (!artworkPath.isNullOrBlank() && !loadFailed) {
            AsyncImage(
                model = File(artworkPath),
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
