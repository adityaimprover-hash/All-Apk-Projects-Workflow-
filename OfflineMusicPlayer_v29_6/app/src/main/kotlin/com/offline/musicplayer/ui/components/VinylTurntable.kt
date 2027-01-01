package com.offline.musicplayer.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsPropertyKey
import androidx.compose.ui.semantics.SemanticsPropertyReceiver
import androidx.compose.ui.semantics.semantics
import coil.compose.AsyncImage
import kotlinx.coroutines.isActive
import java.io.File
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

val VinylTonearmAngleKey = SemanticsPropertyKey<Float>("VinylTonearmAngle")
var SemanticsPropertyReceiver.vinylTonearmAngle by VinylTonearmAngleKey

val VinylDiscRotationKey = SemanticsPropertyKey<Float>("VinylDiscRotation")
var SemanticsPropertyReceiver.vinylDiscRotation by VinylDiscRotationKey

val VinylIsSpinningKey = SemanticsPropertyKey<Boolean>("VinylIsSpinning")
var SemanticsPropertyReceiver.vinylIsSpinning by VinylIsSpinningKey

/**
 * Pure-Kotlin turntable geometry and playback-synchronized kinematics.
 *
 * Geometry is parameterized in units of the vinyl disc radius `R` relative to the
 * horizontally centered vinyl disc center `(cx, cy)` so proportions stay identical across
 * compact phones, standard phones, tablets, landscape, and Theme Picker previews.
 */
object VinylTurntableMath {
    // Full-surface picture-disc radial zones (fractions of disc radius R)
    const val ARTWORK_RADIUS_FRACTION = 0.985f       // Full-bleed circular artwork to the outer vinyl lip
    const val GROOVE_INNER_RADIUS_FRACTION = 0.22f   // Innermost pressed groove outside the center hub
    const val GROOVE_OUTER_RADIUS_FRACTION = 0.968f  // Outermost pressed groove inside the beveled lip
    const val PLAYABLE_INNER_RADIUS_FRACTION = 0.62f // Innermost stylus tracking radius (keeps center art clear)
    const val PLAYABLE_OUTER_RADIUS_FRACTION = 0.94f // Outermost stylus tracking radius
    const val HUB_COLLAR_RADIUS_FRACTION = 0.142f    // Translucent smoked-acrylic center hub
    const val SPINDLE_HOLE_RADIUS_FRACTION = 0.044f  // Realistic central spindle hole

    // Responsive sizing ratios within available BoxWithConstraints bounds
    const val MAX_WIDTH_DIAMETER_RATIO = 0.87f
    const val MAX_HEIGHT_DIAMETER_RATIO = 0.86f
    const val DISC_VERTICAL_CENTER_RATIO = 0.515f

    // Upper-right tonearm gimbal pivot relative to disc center, in units of disc radius R.
    // Distance from center = hypot(0.86, -0.92) = 1.259 R (cleanly outside the 1.00 R vinyl rim).
    const val PIVOT_OFFSET_X_R = 0.86f
    const val PIVOT_OFFSET_Y_R = -0.92f

    // Stylus contact point relative to the pivot (units of R), at the tonearm's one natural
    // engaged position. Pivot (0.86, -0.92) + offset (-0.236, 0.296) = (0.624, -0.624) R, i.e.
    // radius 0.882 R on the OUTER PLAYABLE GROOVE at the upper-right of the record, so the arm
    // runs diagonally down-left from the pivot toward the spindle and the stylus always sits
    // on the vinyl surface - never floating and never outside the rim.
    const val STYLUS_LOCAL_X_R = -0.236f
    const val STYLUS_LOCAL_Y_R = 0.296f

    // The tonearm holds this single natural position for the whole track (playing, paused or
    // stopped). It never parks outside the vinyl rim and never sweeps while the record spins.
    const val STYLUS_ENGAGED_ANGLE_DEG = 0f

    const val ROTATION_PERIOD_MS = 12_000
    const val TONEARM_TRANSITION_MS = 520

    fun computeProgressFraction(positionMs: Long, durationMs: Long): Float {
        if (durationMs <= 0L) return 0f
        return (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
    }

    /**
     * Computes the deterministic target tonearm angle for the current playback state.
     * The stylus rests on the outer playable groove in every state (playing, paused, stopped,
     * no track), so the arm keeps its natural position while the record rotates underneath it.
     */
    fun computeTargetTonearmAngle(
        isPlaying: Boolean,
        hasTrack: Boolean,
        positionMs: Long,
        durationMs: Long
    ): Float = STYLUS_ENGAGED_ANGLE_DEG

    /**
     * Returns the stylus position `(dx, dy)` relative to the vinyl disc center in units of `R`
     * for a given clockwise tonearm rotation angle in degrees.
     */
    fun stylusOffsetInRadii(angleDeg: Float): Pair<Float, Float> {
        val rad = Math.toRadians(angleDeg.toDouble())
        val rx = (STYLUS_LOCAL_X_R * cos(rad) - STYLUS_LOCAL_Y_R * sin(rad)).toFloat()
        val ry = (STYLUS_LOCAL_X_R * sin(rad) + STYLUS_LOCAL_Y_R * cos(rad)).toFloat()
        return (PIVOT_OFFSET_X_R + rx) to (PIVOT_OFFSET_Y_R + ry)
    }

    /**
     * Returns the radial distance of the stylus from the disc center in units of `R`.
     */
    fun stylusRadiusFraction(angleDeg: Float): Float {
        val (dx, dy) = stylusOffsetInRadii(angleDeg)
        return hypot(dx, dy)
    }
}

/**
 * Premium full-artwork physical vinyl turntable platter and upper-right playback-synchronized tonearm.
 *
 * - Horizontally centered within the available artwork area and responsively enlarged.
 * - Renders the active song's album artwork across the entire circular vinyl surface with subtle
 *   pressed concentric vinyl grooves, stationary anisotropic reflections, smoked-acrylic hub collar,
 *   and recessed metallic spindle hole.
 * - Rotates artwork and pressed grooves smoothly together during playback, holds exact angle on pause,
 *   and resumes seamlessly without snapping.
 * - Mounts a refined physical turntable tonearm near the upper-right corner whose stylus rests
 *   naturally on the outer playable groove in every state (playing, paused, stopped); the arm keeps
 *   its position while the record spins and is never parked outside the vinyl rim.
 */
@Composable
fun VinylTurntable(
    artworkPath: String?,
    accentColor: Color,
    fallbackIconTint: Color,
    isPlaying: Boolean,
    hasTrack: Boolean,
    positionMs: Long,
    durationMs: Long,
    isPreviewMode: Boolean = false,
    modifier: Modifier = Modifier
) {
    val discRotation = remember { Animatable(0f) }

    LaunchedEffect(hasTrack) {
        if (!hasTrack) {
            discRotation.snapTo(0f)
        }
    }

    LaunchedEffect(isPlaying, hasTrack, isPreviewMode) {
        if (isPlaying && hasTrack && !isPreviewMode) {
            while (isActive) {
                val startAngle = ((discRotation.value % 360f) + 360f) % 360f
                discRotation.snapTo(startAngle)
                discRotation.animateTo(
                    targetValue = startAngle + 360f,
                    animationSpec = tween(
                        durationMillis = VinylTurntableMath.ROTATION_PERIOD_MS,
                        easing = LinearEasing
                    )
                )
            }
        }
    }

    val targetTonearmAngle = VinylTurntableMath.computeTargetTonearmAngle(
        isPlaying = isPlaying,
        hasTrack = hasTrack,
        positionMs = positionMs,
        durationMs = durationMs
    )

    val animatedTonearmAngle by animateFloatAsState(
        targetValue = targetTonearmAngle,
        animationSpec = tween(
            durationMillis = if (isPreviewMode) 0 else VinylTurntableMath.TONEARM_TRANSITION_MS,
            easing = FastOutSlowInEasing
        ),
        label = "vinylTonearmAngle"
    )
    val effectiveTonearmAngle = if (isPreviewMode) targetTonearmAngle else animatedTonearmAngle
    val effectiveDiscRotation = if (isPreviewMode) 0f else ((discRotation.value % 360f) + 360f) % 360f
    val isSpinningNow = isPlaying && hasTrack && !isPreviewMode

    BoxWithConstraints(
        modifier = modifier
            .semantics {
                vinylTonearmAngle = effectiveTonearmAngle
                vinylDiscRotation = effectiveDiscRotation
                vinylIsSpinning = isSpinningNow
            }
            .testTag("vinyl_turntable_stage")
    ) {
        val discDiameter = minOf(
            maxWidth * VinylTurntableMath.MAX_WIDTH_DIAMETER_RATIO,
            maxHeight * VinylTurntableMath.MAX_HEIGHT_DIAMETER_RATIO
        )
        val discRadiusDp = discDiameter / 2f

        // Exact horizontal center of the available artwork area
        val discCenterXDp = maxWidth / 2f
        val idealCenterYDp = maxHeight * VinylTurntableMath.DISC_VERTICAL_CENTER_RATIO
        val minCenterYDp = discRadiusDp * 1.12f
        val maxCenterYDp = (maxHeight - discRadiusDp * 1.04f).coerceAtLeast(minCenterYDp)
        val discCenterYDp = idealCenterYDp.coerceIn(minCenterYDp, maxCenterYDp)

        val discLeftOffset = discCenterXDp - discRadiusDp
        val discTopOffset = discCenterYDp - discRadiusDp
        val artworkDiameter = discDiameter * VinylTurntableMath.ARTWORK_RADIUS_FRACTION

        Box(modifier = Modifier.fillMaxSize()) {
            // Layer 1: Stationary ambient platter shadow and machined outer rim lip
            Canvas(modifier = Modifier.fillMaxSize()) {
                val discCenter = Offset(discCenterXDp.toPx(), discCenterYDp.toPx())
                val discRadius = discRadiusDp.toPx()

                drawCircle(
                    brush = Brush.radialGradient(
                        0.00f to Color.Black.copy(alpha = 0.58f),
                        0.78f to Color.Black.copy(alpha = 0.36f),
                        0.93f to Color.Black.copy(alpha = 0.12f),
                        1.00f to Color.Transparent,
                        center = Offset(discCenter.x, discCenter.y + discRadius * 0.045f),
                        radius = discRadius * 1.09f
                    ),
                    radius = discRadius * 1.09f,
                    center = Offset(discCenter.x, discCenter.y + discRadius * 0.045f)
                )

                drawCircle(
                    brush = Brush.linearGradient(
                        colors = listOf(
                            Color(0xFF3A3D46),
                            Color(0xFF14151A),
                            Color(0xFF474B55),
                            Color(0xFF121318)
                        ),
                        start = Offset(discCenter.x - discRadius, discCenter.y - discRadius),
                        end = Offset(discCenter.x + discRadius, discCenter.y + discRadius)
                    ),
                    radius = discRadius * 1.012f,
                    center = discCenter
                )
            }

            // Layer 2: Centered rotating full-artwork circular vinyl disc + pressed grooves + center hub & spindle
            Box(
                modifier = Modifier
                    .offset(x = discLeftOffset, y = discTopOffset)
                    .size(discDiameter)
                    .testTag("now_playing_artwork")
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer { rotationZ = effectiveDiscRotation }
                        .clip(CircleShape)
                        .background(Color(0xFF0C0C10)),
                    contentAlignment = Alignment.Center
                ) {
                    // Full-surface circular album artwork extending to the outer vinyl edge
                    Box(
                        modifier = Modifier
                            .size(artworkDiameter)
                            .clip(CircleShape)
                            .background(
                                Brush.radialGradient(
                                    colors = listOf(
                                        accentColor.copy(alpha = 0.72f),
                                        Color(0xFF1A1C22),
                                        Color(0xFF0D0E12)
                                    )
                                )
                            )
                            .testTag("vinyl_artwork_surface"),
                        contentAlignment = Alignment.Center
                    ) {
                        if (!artworkPath.isNullOrBlank()) {
                            AsyncImage(
                                model = File(artworkPath),
                                contentDescription = "Album Artwork",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .testTag("now_playing_artwork_content")
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Default.MusicNote,
                                contentDescription = null,
                                tint = fallbackIconTint.copy(alpha = 0.72f),
                                modifier = Modifier
                                    .size(discDiameter * 0.24f)
                                    .testTag("now_playing_artwork_content")
                            )
                        }
                    }

                    // Subtle realistic pressed vinyl grooves, outer lip bevel, smoked-acrylic hub & spindle hole
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        drawFullSurfaceVinylGroovesAndHub()
                    }
                }

                // Layer 3: Stationary studio reflections fixed in world space over the spinning vinyl
                Canvas(
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(CircleShape)
                ) {
                    drawStationaryVinylReflections()
                }
            }

            // Layer 4: Upper-right physical turntable tonearm assembly (pivots smoothly over grooves)
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("vinyl_tonearm")
            ) {
                drawUpperRightTonearm(
                    discCenter = Offset(discCenterXDp.toPx(), discCenterYDp.toPx()),
                    discRadius = discRadiusDp.toPx(),
                    angleDeg = effectiveTonearmAngle
                )
            }
        }
    }
}

private fun DrawScope.drawFullSurfaceVinylGroovesAndHub() {
    val cx = size.width / 2f
    val cy = size.height / 2f
    val radius = size.minDimension / 2f
    val center = Offset(cx, cy)

    // Subtle concentric pressed vinyl micro-grooves across the full artwork surface
    // (calibrated to preserve full artwork clarity while giving authentic tactile vinyl texture)
    val grooveCount = 46
    val innerR = radius * VinylTurntableMath.GROOVE_INNER_RADIUS_FRACTION
    val outerR = radius * VinylTurntableMath.GROOVE_OUTER_RADIUS_FRACTION
    val span = outerR - innerR

    for (i in 0..grooveCount) {
        val t = i.toFloat() / grooveCount.toFloat()
        val r = innerR + span * t

        val isTrackBreak = (i == 13 || i == 27 || i == 38)
        if (isTrackBreak) {
            drawCircle(
                color = Color.Black.copy(alpha = 0.28f),
                radius = r,
                center = center,
                style = Stroke(width = (radius * 0.0085f).coerceAtLeast(1.4f))
            )
            drawCircle(
                color = Color.White.copy(alpha = 0.075f),
                radius = r + 1.1f,
                center = center,
                style = Stroke(width = 0.8f)
            )
        } else {
            val darkAlpha = when {
                i % 6 == 0 -> 0.22f
                i % 2 == 0 -> 0.13f
                else -> 0.07f
            }
            val lightAlpha = when {
                i % 6 == 0 -> 0.065f
                i % 3 == 0 -> 0.035f
                else -> 0.018f
            }
            drawCircle(
                color = Color.Black.copy(alpha = darkAlpha),
                radius = r,
                center = center,
                style = Stroke(width = 0.95f)
            )
            drawCircle(
                color = Color.White.copy(alpha = lightAlpha),
                radius = r + 0.9f,
                center = center,
                style = Stroke(width = 0.75f)
            )
        }
    }

    // Subtle outer vignette edge + crisp physical dark vinyl perimeter rim (no wide black ring)
    drawCircle(
        brush = Brush.radialGradient(
            0.00f to Color.Transparent,
            0.91f to Color.Transparent,
            0.975f to Color.Black.copy(alpha = 0.30f),
            1.00f to Color.Black.copy(alpha = 0.88f),
            center = center,
            radius = radius
        ),
        radius = radius,
        center = center
    )
    drawCircle(
        color = Color.White.copy(alpha = 0.16f),
        radius = radius * 0.986f,
        center = center,
        style = Stroke(width = (radius * 0.007f).coerceAtLeast(1.0f))
    )
    drawCircle(
        color = Color.Black.copy(alpha = 0.90f),
        radius = radius * 0.996f,
        center = center,
        style = Stroke(width = (radius * 0.010f).coerceAtLeast(1.4f))
    )

    // Translucent smoked-acrylic center hub collar & recessed spindle hole (matching reference)
    val hubCollarR = radius * VinylTurntableMath.HUB_COLLAR_RADIUS_FRACTION
    val innerHubRingR = radius * 0.095f
    val spindleHoleR = radius * VinylTurntableMath.SPINDLE_HOLE_RADIUS_FRACTION

    drawCircle(
        brush = Brush.radialGradient(
            0.00f to Color(0xFF0A0A0D).copy(alpha = 0.72f),
            0.62f to Color(0xFF14151B).copy(alpha = 0.54f),
            0.88f to Color(0xFF20222A).copy(alpha = 0.42f),
            1.00f to Color(0xFF0A0A0D).copy(alpha = 0.58f),
            center = center,
            radius = hubCollarR
        ),
        radius = hubCollarR,
        center = center
    )
    drawCircle(
        color = Color.White.copy(alpha = 0.28f),
        radius = hubCollarR,
        center = center,
        style = Stroke(width = (radius * 0.007f).coerceAtLeast(1.0f))
    )
    drawCircle(
        color = Color.Black.copy(alpha = 0.45f),
        radius = hubCollarR + 1.1f,
        center = center,
        style = Stroke(width = 1.1f)
    )
    drawCircle(
        color = Color.White.copy(alpha = 0.18f),
        radius = innerHubRingR,
        center = center,
        style = Stroke(width = 0.9f)
    )

    // Metallic bevel ring + deep dark central spindle hole
    drawCircle(
        brush = Brush.linearGradient(
            colors = listOf(Color(0xFF9EA2AC), Color(0xFF2B2D35), Color(0xFF6B6F7A)),
            start = Offset(cx - spindleHoleR, cy - spindleHoleR),
            end = Offset(cx + spindleHoleR, cy + spindleHoleR)
        ),
        radius = spindleHoleR * 1.24f,
        center = center
    )
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(Color(0xFF060608), Color(0xFF16171E)),
            center = Offset(cx - spindleHoleR * 0.18f, cy - spindleHoleR * 0.18f),
            radius = spindleHoleR
        ),
        radius = spindleHoleR,
        center = center
    )
    drawCircle(
        color = Color.White.copy(alpha = 0.28f),
        radius = spindleHoleR,
        center = center,
        style = Stroke(width = 0.9f)
    )
}

private fun DrawScope.drawStationaryVinylReflections() {
    val cx = size.width / 2f
    val cy = size.height / 2f
    val radius = size.minDimension / 2f
    val center = Offset(cx, cy)

    // Subtle anisotropic dual-lobe vinyl reflection over the full grooved surface
    drawCircle(
        brush = Brush.sweepGradient(
            0.00f to Color.Transparent,
            0.09f to Color.White.copy(alpha = 0.025f),
            0.15f to Color.White.copy(alpha = 0.105f),
            0.21f to Color.White.copy(alpha = 0.025f),
            0.29f to Color.Transparent,
            0.50f to Color.Transparent,
            0.59f to Color.White.copy(alpha = 0.025f),
            0.65f to Color.White.copy(alpha = 0.095f),
            0.71f to Color.White.copy(alpha = 0.025f),
            0.79f to Color.Transparent,
            1.00f to Color.Transparent,
            center = center
        ),
        radius = radius * 0.57f,
        center = center,
        style = Stroke(width = radius * 0.80f)
    )

    // Delicate studio diagonal specular sheen across the pressed record face
    drawCircle(
        brush = Brush.linearGradient(
            0.00f to Color.White.copy(alpha = 0.07f),
            0.34f to Color.Transparent,
            0.66f to Color.Transparent,
            1.00f to Color.White.copy(alpha = 0.045f),
            start = Offset(0f, 0f),
            end = Offset(size.width, size.height)
        ),
        radius = radius,
        center = center
    )
}

private fun DrawScope.drawUpperRightTonearm(
    discCenter: Offset,
    discRadius: Float,
    angleDeg: Float
) {
    val r = discRadius
    val pivot = Offset(
        discCenter.x + r * VinylTurntableMath.PIVOT_OFFSET_X_R,
        discCenter.y + r * VinylTurntableMath.PIVOT_OFFSET_Y_R
    )

    // 1. Stationary multi-ring anodized aluminum gimbal mounting base (compact & refined)
    drawCircle(
        brush = Brush.radialGradient(
            0.0f to Color.Black.copy(alpha = 0.54f),
            0.7f to Color.Black.copy(alpha = 0.22f),
            1.0f to Color.Transparent,
            center = Offset(pivot.x + r * 0.016f, pivot.y + r * 0.026f),
            radius = r * 0.195f
        ),
        radius = r * 0.195f,
        center = Offset(pivot.x + r * 0.016f, pivot.y + r * 0.026f)
    )
    drawCircle(
        brush = Brush.linearGradient(
            colors = listOf(Color(0xFF424651), Color(0xFF17181E), Color(0xFF2D303A)),
            start = Offset(pivot.x - r * 0.155f, pivot.y - r * 0.155f),
            end = Offset(pivot.x + r * 0.155f, pivot.y + r * 0.155f)
        ),
        radius = r * 0.155f,
        center = pivot
    )
    drawCircle(
        color = Color.White.copy(alpha = 0.18f),
        radius = r * 0.155f,
        center = pivot,
        style = Stroke(width = 1.1f)
    )
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(Color(0xFF22242C), Color(0xFF3D404B), Color(0xFF18191F)),
            center = Offset(pivot.x - r * 0.022f, pivot.y - r * 0.022f),
            radius = r * 0.118f
        ),
        radius = r * 0.118f,
        center = pivot
    )
    drawCircle(
        color = Color.White.copy(alpha = 0.22f),
        radius = r * 0.118f,
        center = pivot,
        style = Stroke(width = 0.95f)
    )

    // 2. Rotating physical tonearm rigidly pivoted around the gimbal center
    withTransform({
        rotate(degrees = angleDeg, pivot = pivot)
    }) {
        // Stylus contact point: the outer playable groove at the upper-right of the record
        val stylusPos = Offset(
            pivot.x + r * VinylTurntableMath.STYLUS_LOCAL_X_R,
            pivot.y + r * VinylTurntableMath.STYLUS_LOCAL_Y_R
        )
        // Arm axis: pivot -> stylus runs diagonally down-left toward the spindle
        val axisX = stylusPos.x - pivot.x
        val axisY = stylusPos.y - pivot.y
        val armLen = hypot(axisX, axisY).coerceAtLeast(1f)
        val ux = axisX / armLen
        val uy = axisY / armLen
        val armRestAngleDeg = Math.toDegrees(atan2(uy.toDouble(), ux.toDouble())).toFloat()

        // Headshell collar sits 0.20 R behind the stylus tip along the same arm axis
        val collarPos = Offset(stylusPos.x - ux * r * 0.20f, stylusPos.y - uy * r * 0.20f)
        val tailEnd = Offset(pivot.x - ux * r * 0.175f, pivot.y - uy * r * 0.175f)

        val wandPath = Path().apply {
            moveTo(tailEnd.x, tailEnd.y)
            lineTo(pivot.x, pivot.y)
            lineTo(collarPos.x, collarPos.y)
        }

        // Soft realistic drop shadow cast by the tonearm wand and headshell onto the record
        val shadowOffset = Offset(r * 0.028f, r * 0.038f)
        withTransform({ translate(shadowOffset.x, shadowOffset.y) }) {
            drawPath(
                path = wandPath,
                color = Color.Black.copy(alpha = 0.38f),
                style = Stroke(width = r * 0.034f, cap = StrokeCap.Round, join = StrokeJoin.Round)
            )
            drawHeadshellAndCartridge(
                collarPos = collarPos,
                stylusPos = stylusPos,
                discRadius = r,
                shadowOnly = true
            )
        }

        // Counterweight cylinder and brushed-aluminum wand drawn in an arm-aligned frame
        // (the arm runs along +x from the gimbal pivot in this frame)
        withTransform({ rotate(degrees = armRestAngleDeg, pivot = pivot) }) {
            val cwWidth = r * 0.105f
            val cwHeight = r * 0.082f
            val cwTopLeft = Offset(pivot.x - r * 0.185f, pivot.y - cwHeight / 2f)
            drawRoundRect(
                brush = Brush.verticalGradient(
                    colors = listOf(Color(0xFF2B2D35), Color(0xFF818694), Color(0xFF40444F), Color(0xFF1D1F25)),
                    startY = cwTopLeft.y,
                    endY = cwTopLeft.y + cwHeight
                ),
                topLeft = cwTopLeft,
                size = Size(cwWidth, cwHeight),
                cornerRadius = CornerRadius(r * 0.014f, r * 0.014f)
            )
            drawLine(
                color = Color(0xFFD8DCE6).copy(alpha = 0.78f),
                start = Offset(cwTopLeft.x + cwWidth * 0.12f, cwTopLeft.y + cwHeight * 0.78f),
                end = Offset(cwTopLeft.x + cwWidth * 0.88f, cwTopLeft.y + cwHeight * 0.78f),
                strokeWidth = (r * 0.009f).coerceAtLeast(1.3f)
            )

            // Slim cylindrical brushed-aluminum arm wand (3-pass metallic shading)
            drawPath(
                path = wandPath,
                color = Color(0xFF454954),
                style = Stroke(width = r * 0.032f, cap = StrokeCap.Round, join = StrokeJoin.Round)
            )
            drawPath(
                path = wandPath,
                brush = Brush.verticalGradient(
                    colors = listOf(Color(0xFF9EA3AE), Color(0xFFE7EAF2), Color(0xFF7B808C)),
                    startY = pivot.y - r * 0.020f,
                    endY = pivot.y + r * 0.020f
                ),
                style = Stroke(width = r * 0.022f, cap = StrokeCap.Round, join = StrokeJoin.Round)
            )
            drawPath(
                path = wandPath,
                color = Color.White.copy(alpha = 0.58f),
                style = Stroke(width = (r * 0.0065f).coerceAtLeast(1.0f), cap = StrokeCap.Round, join = StrokeJoin.Round)
            )
        }

        // Brushed aluminum gimbal bearing cap
        drawCircle(
            brush = Brush.linearGradient(
                colors = listOf(Color(0xFFE6E9F0), Color(0xFF848996), Color(0xFFC5C9D3)),
                start = Offset(pivot.x - r * 0.070f, pivot.y - r * 0.070f),
                end = Offset(pivot.x + r * 0.070f, pivot.y + r * 0.070f)
            ),
            radius = r * 0.070f,
            center = pivot
        )
        drawCircle(
            color = Color(0xFF202229),
            radius = r * 0.030f,
            center = pivot
        )
        drawCircle(
            color = Color.White.copy(alpha = 0.65f),
            radius = r * 0.013f,
            center = Offset(pivot.x - r * 0.006f, pivot.y - r * 0.006f)
        )

        // SME locking collar + sleek headshell + finger lift + cartridge + diamond stylus
        drawHeadshellAndCartridge(
            collarPos = collarPos,
            stylusPos = stylusPos,
            discRadius = r,
            shadowOnly = false
        )
    }
}

private fun DrawScope.drawHeadshellAndCartridge(
    collarPos: Offset,
    stylusPos: Offset,
    discRadius: Float,
    shadowOnly: Boolean
) {
    val r = discRadius
    val dx = stylusPos.x - collarPos.x
    val dy = stylusPos.y - collarPos.y
    val len = hypot(dx, dy).coerceAtLeast(1f)
    val ux = dx / len
    val uy = dy / len
    // Perpendicular unit vector pointing outward-right of headshell
    val px = uy
    val py = -ux

    val collarHalfW = r * 0.022f
    val collarStart = Offset(collarPos.x - ux * r * 0.022f, collarPos.y - uy * r * 0.022f)
    val collarEnd = Offset(collarPos.x + ux * r * 0.014f, collarPos.y + uy * r * 0.014f)

    // Sleek, proportionate dark-titanium headshell (compact so it never obscures the artwork)
    val hsRearHalfW = r * 0.030f
    val hsFrontHalfW = r * 0.040f
    val hsStart = collarEnd
    val hsFront = Offset(collarPos.x + ux * (len * 0.82f), collarPos.y + uy * (len * 0.82f))

    val headshellPath = Path().apply {
        moveTo(hsStart.x - px * hsRearHalfW, hsStart.y - py * hsRearHalfW)
        lineTo(hsStart.x + px * hsRearHalfW, hsStart.y + py * hsRearHalfW)
        lineTo(hsFront.x + px * hsFrontHalfW, hsFront.y + py * hsFrontHalfW)
        lineTo(hsFront.x - px * hsFrontHalfW, hsFront.y - py * hsFrontHalfW)
        close()
    }

    val liftBase = Offset(
        hsStart.x + ux * (len * 0.36f) + px * hsFrontHalfW * 0.85f,
        hsStart.y + uy * (len * 0.36f) + py * hsFrontHalfW * 0.85f
    )
    val liftTip = Offset(
        liftBase.x + px * r * 0.062f - ux * r * 0.018f,
        liftBase.y + py * r * 0.062f - uy * r * 0.018f
    )

    if (shadowOnly) {
        drawPath(path = headshellPath, color = Color.Black.copy(alpha = 0.42f))
        drawLine(
            color = Color.Black.copy(alpha = 0.32f),
            start = liftBase,
            end = liftTip,
            strokeWidth = r * 0.014f,
            cap = StrokeCap.Round
        )
        return
    }

    // Finger lift lever
    drawLine(
        color = Color(0xFFB8BDC8),
        start = liftBase,
        end = liftTip,
        strokeWidth = (r * 0.012f).coerceAtLeast(1.6f),
        cap = StrokeCap.Round
    )
    drawLine(
        color = Color.White.copy(alpha = 0.55f),
        start = liftBase,
        end = liftTip,
        strokeWidth = (r * 0.0042f).coerceAtLeast(0.8f),
        cap = StrokeCap.Round
    )

    // SME locking collar
    drawLine(
        color = Color(0xFF8C919D),
        start = collarStart,
        end = collarEnd,
        strokeWidth = collarHalfW * 1.9f,
        cap = StrokeCap.Butt
    )
    drawLine(
        color = Color(0xFFE2E5ED),
        start = collarStart,
        end = collarEnd,
        strokeWidth = collarHalfW * 0.8f,
        cap = StrokeCap.Butt
    )

    // Machined dark-titanium headshell
    drawPath(
        path = headshellPath,
        brush = Brush.linearGradient(
            colors = listOf(Color(0xFF424652), Color(0xFF21232B), Color(0xFF131419)),
            start = Offset(hsStart.x - px * hsRearHalfW, hsStart.y - py * hsRearHalfW),
            end = Offset(hsFront.x + px * hsFrontHalfW, hsFront.y + py * hsFrontHalfW)
        )
    )
    drawPath(
        path = headshellPath,
        color = Color.White.copy(alpha = 0.25f),
        style = Stroke(width = 1.0f, join = StrokeJoin.Round)
    )

    // Cartridge mounting bolts
    val boltRowCenter = Offset(hsStart.x + ux * (len * 0.44f), hsStart.y + uy * (len * 0.44f))
    val boltSpread = r * 0.016f
    for (sign in listOf(-1f, 1f)) {
        val bolt = Offset(boltRowCenter.x + px * boltSpread * sign, boltRowCenter.y + py * boltSpread * sign)
        drawCircle(color = Color(0xFF0E0F13), radius = r * 0.0080f, center = bolt)
        drawCircle(color = Color(0xFFD5D9E2), radius = r * 0.0056f, center = bolt)
    }

    // Phono cartridge nose + champagne accent stripe
    val noseHalfW = r * 0.025f
    val cartRear = Offset(hsFront.x - ux * r * 0.006f, hsFront.y - uy * r * 0.006f)
    val cartNose = Offset(collarPos.x + ux * (len * 0.93f), collarPos.y + uy * (len * 0.93f))
    val cartridgePath = Path().apply {
        moveTo(cartRear.x - px * noseHalfW, cartRear.y - py * noseHalfW)
        lineTo(cartRear.x + px * noseHalfW, cartRear.y + py * noseHalfW)
        lineTo(cartNose.x + px * (noseHalfW * 0.65f), cartNose.y + py * (noseHalfW * 0.65f))
        lineTo(cartNose.x - px * (noseHalfW * 0.65f), cartNose.y - py * (noseHalfW * 0.65f))
        close()
    }
    drawPath(path = cartridgePath, color = Color(0xFF282B34))
    drawLine(
        color = Color(0xFFC8A97E),
        start = Offset(cartRear.x - px * noseHalfW * 0.85f, cartRear.y - py * noseHalfW * 0.85f),
        end = Offset(cartRear.x + px * noseHalfW * 0.85f, cartRear.y + py * noseHalfW * 0.85f),
        strokeWidth = (r * 0.0075f).coerceAtLeast(1.2f)
    )

    // Precision cantilever & diamond stylus tip
    drawLine(
        color = Color(0xFFE8EBF2),
        start = cartNose,
        end = stylusPos,
        strokeWidth = (r * 0.0072f).coerceAtLeast(1.2f),
        cap = StrokeCap.Round
    )
    drawCircle(
        color = Color.White,
        radius = (r * 0.0062f).coerceAtLeast(1.4f),
        center = stylusPos
    )
}
