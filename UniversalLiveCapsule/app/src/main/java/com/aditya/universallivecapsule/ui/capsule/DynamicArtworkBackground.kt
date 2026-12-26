package com.aditya.universallivecapsule.ui.capsule

import android.os.Build
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.aditya.universallivecapsule.model.AppVisualIdentity

/**
 * Renders an app-specific dynamic glassmorphic capsule background using extracted artwork
 * (BigPicture / Media art / Download thumbnail / Messaging avatar / App icon fallback),
 * keyed by artworkFingerprint so rapid progress updates never trigger Crossfade flicker.
 */
@Composable
fun DynamicArtworkCapsuleSurface(
    visual: AppVisualIdentity,
    cornerRadius: Dp,
    blurRadiusDp: Float,
    surfaceOpacity: Float,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    val shape = RoundedCornerShape(cornerRadius)
    val darkBackdrop = Color(visual.darkBackdropColorArgb)
    val dominant = Color(visual.dominantColorArgb)
    val accent = Color(visual.accentColorArgb)

    Box(
        modifier = modifier
            .shadow(
                elevation = 16.dp,
                shape = shape,
                ambientColor = accent.copy(alpha = 0.35f),
                spotColor = darkBackdrop.copy(alpha = 0.85f)
            )
            .clip(shape)
            .background(darkBackdrop.copy(alpha = surfaceOpacity.coerceIn(0.72f, 0.98f)))
    ) {
        // Layer 1: Crossfade keyed by artworkFingerprint to prevent flicker on progress ticks
        Crossfade(
            targetState = visual.artworkFingerprint,
            animationSpec = tween(durationMillis = 320),
            label = "capsuleArtworkCrossfade",
            modifier = Modifier.matchParentSize()
        ) { _ ->
            val bitmap = visual.primaryArtwork ?: visual.appIcon
            if (bitmap != null && !bitmap.isRecycled) {
                val imageBitmap = remember(visual.artworkFingerprint, bitmap) {
                    bitmap.asImageBitmap()
                }
                val blurMod = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    Modifier.blur(blurRadiusDp.coerceIn(4f, 36f).dp)
                } else {
                    Modifier
                }
                Image(
                    bitmap = imageBitmap,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    alpha = if (visual.primaryArtwork != null) 0.55f else 0.30f,
                    modifier = Modifier
                        .fillMaxSize()
                        .then(blurMod)
                )
            }
        }

        // Layer 2: Dynamic radial lighting sheen
        Box(
            modifier = Modifier
                .matchParentSize()
                .background(
                    Brush.radialGradient(
                        colors = listOf(
                            accent.copy(alpha = 0.28f),
                            dominant.copy(alpha = 0.16f),
                            Color.Transparent
                        ),
                        center = Offset(120f, 40f),
                        radius = 520f
                    )
                )
        )

        // Layer 3: Contrast-safe vertical gradient scrim ensuring crisp typography
        Box(
            modifier = Modifier
                .matchParentSize()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            darkBackdrop.copy(alpha = 0.52f),
                            darkBackdrop.copy(alpha = 0.84f)
                        )
                    )
                )
        )

        // Layer 4: Subtle specular glass rim highlight
        Box(
            modifier = Modifier
                .matchParentSize()
                .border(
                    width = 1.dp,
                    brush = Brush.linearGradient(
                        colors = listOf(
                            Color.White.copy(alpha = 0.28f),
                            accent.copy(alpha = 0.22f),
                            Color.White.copy(alpha = 0.08f)
                        )
                    ),
                    shape = shape
                )
        )

        content()
    }
}
