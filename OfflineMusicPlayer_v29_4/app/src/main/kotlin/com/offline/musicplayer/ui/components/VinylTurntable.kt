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
 * All coordinates are normalized to a square stage [0f..1f] x [0f..1f].
 */
object VinylTurntableMath {
    const val DISC_CENTER_X = 0.440f
    const val DISC_CENTER_Y = 0.505f
    const val DISC_RADIUS = 0.415f

    // Radial zones as fractions of DISC_RADIUS
    const val LABEL_RADIUS_FRACTION = 0.545f
    const val GROOVE_INNER_RADIUS_FRACTION = 0.585f
    const val GROOVE_OUTER_RADIUS_FRACTION = 0.965f
    const val HUB_COLLAR_RADIUS_FRACTION = 0.155f
    const val SPINDLE_HOLE_RADIUS_FRACTION = 0.052f

    // Tonearm gimbal pivot mounted cleanly outside the upper-right rim of the vinyl disc
    const val PIVOT_X = 0.875f
    const val PIVOT_Y = 0.145f

    // Local stylus offset relative to pivot at 0° (parked resting position outside the vinyl rim)
    const val STYLUS_LOCAL_X = 0.015f
    const val STYLUS_LOCAL_Y = 0.535f

    // Calibrated sweep angles (degrees clockwise from parked rest)
    const val PARKED_ANGLE_DEG = 0f
    const val PLAYING_START_ANGLE_DEG = 13f   // ~0.89 R (outer playable vinyl groove)
    const val PLAYING_END_ANGLE_DEG = 24f     // ~0.64 R (inner playable vinyl groove, clear of center label)

    const val ROTATION_PERIOD_MS = 12_000
    const val TONEARM_TRANSITION_MS = 520

    fun computeProgressFraction(positionMs: Long, durationMs: Long): Float {
        if (durationMs <= 0L) return 0f
        return (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
    }

    /**
     * Computes the deterministic target tonearm angle synchronized with playback state:
     * - Playing with an active track: smoothly tracks across playable grooves (13° -> 24°).
     * - Paused or stopped / no track: smoothly parks outside the vinyl rim at 0° on the arm rest.
     */
    fun computeTargetTonearmAngle(
        isPlaying: Boolean,
        hasTrack: Boolean,
        positionMs: Long,
        durationMs: Long
    ): Float {
        if (!hasTrack || !isPlaying) return PARKED_ANGLE_DEG
        val progress = computeProgressFraction(positionMs, durationMs)
        return PLAYING_START_ANGLE_DEG + (PLAYING_END_ANGLE_DEG - PLAYING_START_ANGLE_DEG) * progress
    }

    /**
     * Computes the normalized (x, y) stylus position and radial distance from the disc center
     * (in units of DISC_RADIUS) for a given clockwise tonearm rotation angle in degrees.
     */
    fun stylusNormalizedPosition(angleDeg: Float): Pair<Float, Float> {
        val rad = Math.toRadians(angleDeg.toDouble())
        val rx = (STYLUS_LOCAL_X * cos(rad) - STYLUS_LOCAL_Y * sin(rad)).toFloat()
        val ry = (STYLUS_LOCAL_X * sin(rad) + STYLUS_LOCAL_Y * cos(rad)).toFloat()
        return (PIVOT_X + rx) to (PIVOT_Y + ry)
    }

    fun stylusRadiusFraction(angleDeg: Float): Float {
        val (sx, sy) = stylusNormalizedPosition(angleDeg)
        return hypot(sx - DISC_CENTER_X, sy - DISC_CENTER_Y) / DISC_RADIUS
    }
}

/**
 * Premium physical vinyl turntable platter and playback-synchronized J-shaped tonearm.
 *
 * - Renders a realistic glossy black grooved LP with stationary anisotropic specular sheen,
 *   centered circular album artwork label, smoked-acrylic hub collar, and metallic spindle hole.
 * - Preserves exact disc angle when paused and resumes seamlessly from that angle when playing.
 * - Renders a multi-layered physical tonearm (counterweight, gimbal base, tubular wand,
 *   SME locking collar, angled headshell, finger lift, cartridge, and stylus) that smoothly
 *   tracks across the playable black vinyl grooves during playback and parks cleanly on pause/stop.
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
    // Persistent disc rotation Animatable: holds its exact angle when paused and resumes cleanly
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
        modifier = modifier,
        contentAlignment = Alignment.Center
    ) {
        val stageSize = minOf(maxWidth, maxHeight) * 0.96f
        val discDiameter = stageSize * (VinylTurntableMath.DISC_RADIUS * 2f)
        val discLeftOffset = stageSize * (VinylTurntableMath.DISC_CENTER_X - VinylTurntableMath.DISC_RADIUS)
        val discTopOffset = stageSize * (VinylTurntableMath.DISC_CENTER_Y - VinylTurntableMath.DISC_RADIUS)
        val labelDiameter = discDiameter * VinylTurntableMath.LABEL_RADIUS_FRACTION

        Box(
            modifier = Modifier
                .size(stageSize)
                .semantics {
                    vinylTonearmAngle = effectiveTonearmAngle
                    vinylDiscRotation = effectiveDiscRotation
                    vinylIsSpinning = isSpinningNow
                }
                .testTag("vinyl_turntable_stage")
        ) {
            // Layer 1: Stationary platter drop shadow, brushed platter rim, and tonearm rest post
            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = size.minDimension
                val discCenter = Offset(
                    w * VinylTurntableMath.DISC_CENTER_X,
                    w * VinylTurntableMath.DISC_CENTER_Y
                )
                val discRadius = w * VinylTurntableMath.DISC_RADIUS

                // Ambient cast shadow beneath the vinyl platter
                drawCircle(
                    brush = Brush.radialGradient(
                        0.00f to Color.Black.copy(alpha = 0.62f),
                        0.76f to Color.Black.copy(alpha = 0.42f),
                        0.92f to Color.Black.copy(alpha = 0.14f),
                        1.00f to Color.Transparent,
                        center = Offset(discCenter.x, discCenter.y + discRadius * 0.045f),
                        radius = discRadius * 1.10f
                    ),
                    radius = discRadius * 1.10f,
                    center = Offset(discCenter.x, discCenter.y + discRadius * 0.045f)
                )

                // Subtle machined platter lip peeking beneath the vinyl edge
                drawCircle(
                    brush = Brush.linearGradient(
                        colors = listOf(
                            Color(0xFF3E414A),
                            Color(0xFF1D1E24),
                            Color(0xFF4B4F5A),
                            Color(0xFF191A1F)
                        ),
                        start = Offset(discCenter.x - discRadius, discCenter.y - discRadius),
                        end = Offset(discCenter.x + discRadius, discCenter.y + discRadius)
                    ),
                    radius = discRadius * 1.016f,
                    center = discCenter
                )

                // Tonearm rest cradle post on the right (catches the tonearm at 0° parked angle)
                val restCenter = Offset(w * 0.902f, w * 0.565f)
                drawCircle(
                    color = Color.Black.copy(alpha = 0.45f),
                    radius = w * 0.028f,
                    center = Offset(restCenter.x + 2f, restCenter.y + 3f)
                )
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(Color(0xFF484B54), Color(0xFF1D1E24)),
                        center = restCenter,
                        radius = w * 0.026f
                    ),
                    radius = w * 0.024f,
                    center = restCenter
                )
                drawCircle(
                    color = Color(0xFF7D818D).copy(alpha = 0.45f),
                    radius = w * 0.024f,
                    center = restCenter,
                    style = Stroke(width = 1.2f)
                )
            }

            // Layer 2: Rotating vinyl disc + pressed grooves + circular center album artwork + hub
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
                        .clip(CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    // Base obsidian vinyl body & realistic concentric pressed grooves
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        drawVinylDiscBaseAndGrooves()
                    }

                    // Circularly cropped center album artwork label (rotates 1:1 with vinyl)
                    Box(
                        modifier = Modifier
                            .size(labelDiameter)
                            .clip(CircleShape)
                            .background(
                                Brush.radialGradient(
                                    colors = listOf(
                                        accentColor.copy(alpha = 0.72f),
                                        Color(0xFF1A1C22)
                                    )
                                )
                            )
                            .testTag("vinyl_center_label"),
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
                                tint = fallbackIconTint.copy(alpha = 0.75f),
                                modifier = Modifier
                                    .size(labelDiameter * 0.34f)
                                    .testTag("now_playing_artwork_content")
                            )
                        }
                    }

                    // Pressed label border, smoked-acrylic center hub collar & spindle hole (inspired by reference)
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        drawVinylCenterHubAndSpindle()
                    }
                }

                // Layer 3: Stationary anisotropic vinyl specular sheen (light reflection stays fixed in world space)
                Canvas(
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(CircleShape)
                ) {
                    drawStationaryVinylReflections()
                }
            }

            // Layer 4: Stationary gimbal base + pivoting physical tonearm (counterweight, wand, headshell, cartridge, stylus)
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("vinyl_tonearm")
            ) {
                drawTonearmBaseAndPivotAssembly(
                    angleDeg = effectiveTonearmAngle
                )
            }
        }
    }
}

private fun DrawScope.drawVinylDiscBaseAndGrooves() {
    val cx = size.width / 2f
    val cy = size.height / 2f
    val radius = size.minDimension / 2f
    val center = Offset(cx, cy)

    // Deep glossy black vinyl substrate with subtle radial depth
    drawCircle(
        brush = Brush.radialGradient(
            0.00f to Color(0xFF141419),
            0.54f to Color(0xFF0A0A0D),
            0.72f to Color(0xFF14151A),
            0.88f to Color(0xFF0B0B0F),
            0.97f to Color(0xFF17181E),
            1.00f to Color(0xFF070709),
            center = center,
            radius = radius
        ),
        radius = radius,
        center = center
    )

    // Fine pressed concentric micro-grooves across playable vinyl surface (0.585 R .. 0.965 R)
    val grooveCount = 34
    val innerR = radius * VinylTurntableMath.GROOVE_INNER_RADIUS_FRACTION
    val outerR = radius * VinylTurntableMath.GROOVE_OUTER_RADIUS_FRACTION
    val span = outerR - innerR

    for (i in 0..grooveCount) {
        val t = i.toFloat() / grooveCount.toFloat()
        val r = innerR + span * t

        // Track-break smooth spacer bands (mimics real pressed album tracks)
        val isTrackDivider = (i == 9 || i == 19 || i == 27)
        if (isTrackDivider) {
            drawCircle(
                color = Color.Black.copy(alpha = 0.55f),
                radius = r,
                center = center,
                style = Stroke(width = (radius * 0.011f).coerceAtLeast(1.8f))
            )
            drawCircle(
                color = Color.White.copy(alpha = 0.055f),
                radius = r + (radius * 0.005f),
                center = center,
                style = Stroke(width = 0.8f)
            )
        } else {
            // Alternating dark etched groove + micro-ridge catchlight
            val ridgeAlpha = when {
                i % 5 == 0 -> 0.075f
                i % 2 == 0 -> 0.042f
                else -> 0.024f
            }
            drawCircle(
                color = Color.White.copy(alpha = ridgeAlpha),
                radius = r,
                center = center,
                style = Stroke(width = 0.9f)
            )
            drawCircle(
                color = Color.Black.copy(alpha = 0.42f),
                radius = r - 0.9f,
                center = center,
                style = Stroke(width = 1.0f)
            )
        }
    }

    // Lead-out / dead-wax smooth band surrounding the center label
    val deadWaxMidR = radius * ((VinylTurntableMath.LABEL_RADIUS_FRACTION + VinylTurntableMath.GROOVE_INNER_RADIUS_FRACTION) / 2f)
    drawCircle(
        color = Color(0xFF1A1B22).copy(alpha = 0.55f),
        radius = deadWaxMidR,
        center = center,
        style = Stroke(width = radius * (VinylTurntableMath.GROOVE_INNER_RADIUS_FRACTION - VinylTurntableMath.LABEL_RADIUS_FRACTION))
    )

    // Outer raised vinyl rim bevel
    drawCircle(
        color = Color.White.copy(alpha = 0.14f),
        radius = radius * 0.988f,
        center = center,
        style = Stroke(width = (radius * 0.010f).coerceAtLeast(1.2f))
    )
    drawCircle(
        color = Color.Black.copy(alpha = 0.85f),
        radius = radius * 0.996f,
        center = center,
        style = Stroke(width = (radius * 0.012f).coerceAtLeast(1.5f))
    )
}

private fun DrawScope.drawVinylCenterHubAndSpindle() {
    val cx = size.width / 2f
    val cy = size.height / 2f
    val radius = size.minDimension / 2f
    val center = Offset(cx, cy)

    val labelR = radius * VinylTurntableMath.LABEL_RADIUS_FRACTION
    val hubCollarR = radius * VinylTurntableMath.HUB_COLLAR_RADIUS_FRACTION
    val innerRingR = radius * 0.105f
    val spindleHoleR = radius * VinylTurntableMath.SPINDLE_HOLE_RADIUS_FRACTION

    // Subtle recessed groove ring framing the circular album artwork label
    drawCircle(
        color = Color.Black.copy(alpha = 0.72f),
        radius = labelR,
        center = center,
        style = Stroke(width = (radius * 0.016f).coerceAtLeast(2.0f))
    )
    drawCircle(
        color = Color.White.copy(alpha = 0.14f),
        radius = labelR - (radius * 0.008f),
        center = center,
        style = Stroke(width = 1.0f)
    )

    // Faint concentric pressing rings on outer margin of artwork label for physical unity
    drawCircle(
        color = Color.Black.copy(alpha = 0.12f),
        radius = labelR * 0.92f,
        center = center,
        style = Stroke(width = 1.0f)
    )
    drawCircle(
        color = Color.White.copy(alpha = 0.05f),
        radius = labelR * 0.84f,
        center = center,
        style = Stroke(width = 0.8f)
    )

    // Reference-inspired translucent smoked-acrylic center hub collar
    drawCircle(
        brush = Brush.radialGradient(
            0.00f to Color(0xFF0A0A0D).copy(alpha = 0.72f),
            0.62f to Color(0xFF121318).copy(alpha = 0.56f),
            0.88f to Color(0xFF1E2028).copy(alpha = 0.44f),
            1.00f to Color(0xFF0A0A0D).copy(alpha = 0.60f),
            center = center,
            radius = hubCollarR
        ),
        radius = hubCollarR,
        center = center
    )
    drawCircle(
        color = Color.White.copy(alpha = 0.24f),
        radius = hubCollarR,
        center = center,
        style = Stroke(width = (radius * 0.009f).coerceAtLeast(1.1f))
    )
    drawCircle(
        color = Color.Black.copy(alpha = 0.55f),
        radius = hubCollarR + 1.2f,
        center = center,
        style = Stroke(width = 1.2f)
    )

    // Secondary concentric acrylic ring
    drawCircle(
        color = Color.White.copy(alpha = 0.16f),
        radius = innerRingR,
        center = center,
        style = Stroke(width = 1.0f)
    )

    // Recessed metallic-rimmed central spindle hole
    drawCircle(
        brush = Brush.linearGradient(
            colors = listOf(Color(0xFF9EA2AC), Color(0xFF2B2D35), Color(0xFF6B6F7A)),
            start = Offset(cx - spindleHoleR, cy - spindleHoleR),
            end = Offset(cx + spindleHoleR, cy + spindleHoleR)
        ),
        radius = spindleHoleR * 1.22f,
        center = center
    )
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(Color(0xFF07070A), Color(0xFF181920)),
            center = Offset(cx - spindleHoleR * 0.2f, cy - spindleHoleR * 0.2f),
            radius = spindleHoleR
        ),
        radius = spindleHoleR,
        center = center
    )
    drawCircle(
        color = Color.White.copy(alpha = 0.26f),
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

    // Anisotropic dual-lobe specular reflection across black vinyl grooves (bow-tie LP sheen)
    val grooveMidR = radius * 0.775f
    val grooveBandWidth = radius * 0.43f
    drawCircle(
        brush = Brush.sweepGradient(
            0.00f to Color.Transparent,
            0.08f to Color.White.copy(alpha = 0.03f),
            0.14f to Color.White.copy(alpha = 0.14f),
            0.19f to Color.White.copy(alpha = 0.04f),
            0.27f to Color.Transparent,
            0.50f to Color.Transparent,
            0.58f to Color.White.copy(alpha = 0.03f),
            0.64f to Color.White.copy(alpha = 0.13f),
            0.69f to Color.White.copy(alpha = 0.04f),
            0.77f to Color.Transparent,
            1.00f to Color.Transparent,
            center = center
        ),
        radius = grooveMidR,
        center = center,
        style = Stroke(width = grooveBandWidth)
    )

    // Subtle overall diagonal studio gloss across the full record face
    drawCircle(
        brush = Brush.linearGradient(
            0.00f to Color.White.copy(alpha = 0.07f),
            0.35f to Color.Transparent,
            0.65f to Color.Transparent,
            1.00f to Color.White.copy(alpha = 0.05f),
            start = Offset(0f, 0f),
            end = Offset(size.width, size.height)
        ),
        radius = radius,
        center = center
    )
}

private fun DrawScope.drawTonearmBaseAndPivotAssembly(angleDeg: Float) {
    val w = size.minDimension
    val pivot = Offset(w * VinylTurntableMath.PIVOT_X, w * VinylTurntableMath.PIVOT_Y)

    // 1. Stationary multi-ring anodized aluminum gimbal mounting base
    drawCircle(
        brush = Brush.radialGradient(
            0.0f to Color.Black.copy(alpha = 0.58f),
            0.7f to Color.Black.copy(alpha = 0.25f),
            1.0f to Color.Transparent,
            center = Offset(pivot.x + w * 0.008f, pivot.y + w * 0.014f),
            radius = w * 0.105f
        ),
        radius = w * 0.105f,
        center = Offset(pivot.x + w * 0.008f, pivot.y + w * 0.014f)
    )
    // Outer mounting plinth flange
    drawCircle(
        brush = Brush.linearGradient(
            colors = listOf(Color(0xFF3E414B), Color(0xFF17181E), Color(0xFF2B2D36)),
            start = Offset(pivot.x - w * 0.082f, pivot.y - w * 0.082f),
            end = Offset(pivot.x + w * 0.082f, pivot.y + w * 0.082f)
        ),
        radius = w * 0.082f,
        center = pivot
    )
    drawCircle(
        color = Color.White.copy(alpha = 0.16f),
        radius = w * 0.082f,
        center = pivot,
        style = Stroke(width = 1.2f)
    )
    // Mid brushed gunmetal gimbal collar
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(Color(0xFF22242B), Color(0xFF3A3D47), Color(0xFF18191F)),
            center = Offset(pivot.x - w * 0.012f, pivot.y - w * 0.012f),
            radius = w * 0.062f
        ),
        radius = w * 0.062f,
        center = pivot
    )
    drawCircle(
        color = Color.White.copy(alpha = 0.22f),
        radius = w * 0.062f,
        center = pivot,
        style = Stroke(width = 1.0f)
    )

    // 2. Rotating tonearm assembly rigidly pivoted around exact gimbal center
    withTransform({
        rotate(degrees = angleDeg, pivot = pivot)
    }) {
        val tailEnd = Offset(pivot.x + w * 0.002f, pivot.y - w * 0.088f)
        val bendCtrl1 = Offset(pivot.x + w * 0.022f, pivot.y + w * 0.180f)
        val bendCtrl2 = Offset(pivot.x + w * 0.062f, pivot.y + w * 0.375f)
        val collarPos = Offset(pivot.x + w * 0.042f, pivot.y + w * 0.460f)
        val stylusPos = Offset(
            pivot.x + w * VinylTurntableMath.STYLUS_LOCAL_X,
            pivot.y + w * VinylTurntableMath.STYLUS_LOCAL_Y
        )

        val wandPath = Path().apply {
            moveTo(tailEnd.x, tailEnd.y)
            lineTo(pivot.x, pivot.y)
            cubicTo(
                bendCtrl1.x, bendCtrl1.y,
                bendCtrl2.x, bendCtrl2.y,
                collarPos.x, collarPos.y
            )
        }

        // Cast drop shadow of arm wand + headshell onto the vinyl below
        val shadowOffset = Offset(w * 0.016f, w * 0.022f)
        withTransform({ translate(shadowOffset.x, shadowOffset.y) }) {
            drawPath(
                path = wandPath,
                color = Color.Black.copy(alpha = 0.42f),
                style = Stroke(width = w * 0.020f, cap = StrokeCap.Round, join = StrokeJoin.Round)
            )
            drawHeadshellAndCartridge(
                collarPos = collarPos,
                stylusPos = stylusPos,
                scale = w,
                shadowOnly = true
            )
        }

        // Counterweight cylinder behind the gimbal
        val cwWidth = w * 0.050f
        val cwHeight = w * 0.046f
        val cwTopLeft = Offset(pivot.x - cwWidth / 2f + w * 0.002f, pivot.y - w * 0.096f)
        drawRoundRect(
            brush = Brush.horizontalGradient(
                colors = listOf(Color(0xFF2B2D35), Color(0xFF7B808C), Color(0xFF3E414B), Color(0xFF1D1F25)),
                startX = cwTopLeft.x,
                endX = cwTopLeft.x + cwWidth
            ),
            topLeft = cwTopLeft,
            size = Size(cwWidth, cwHeight),
            cornerRadius = CornerRadius(w * 0.008f, w * 0.008f)
        )
        // Calibration tracking-force ring on counterweight
        drawLine(
            color = Color(0xFFD5D9E2).copy(alpha = 0.78f),
            start = Offset(cwTopLeft.x + 1.5f, cwTopLeft.y + cwHeight * 0.74f),
            end = Offset(cwTopLeft.x + cwWidth - 1.5f, cwTopLeft.y + cwHeight * 0.74f),
            strokeWidth = (w * 0.005f).coerceAtLeast(1.4f)
        )

        // Metallic tubular J-shaped tonearm wand (3-pass cylindrical shading)
        drawPath(
            path = wandPath,
            color = Color(0xFF474B56),
            style = Stroke(width = w * 0.0185f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
        drawPath(
            path = wandPath,
            brush = Brush.horizontalGradient(
                colors = listOf(Color(0xFF9EA3AE), Color(0xFFE4E7EE), Color(0xFF7C818D)),
                startX = pivot.x - w * 0.02f,
                endX = pivot.x + w * 0.07f
            ),
            style = Stroke(width = w * 0.013f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
        drawPath(
            path = wandPath,
            color = Color.White.copy(alpha = 0.58f),
            style = Stroke(width = (w * 0.0038f).coerceAtLeast(1.0f), cap = StrokeCap.Round, join = StrokeJoin.Round)
        )

        // Gimbal bearing housing & top brushed-aluminum pivot cap
        drawCircle(
            brush = Brush.linearGradient(
                colors = listOf(Color(0xFFE4E7EE), Color(0xFF838894), Color(0xFFC5C9D3)),
                start = Offset(pivot.x - w * 0.038f, pivot.y - w * 0.038f),
                end = Offset(pivot.x + w * 0.038f, pivot.y + w * 0.038f)
            ),
            radius = w * 0.038f,
            center = pivot
        )
        drawCircle(
            color = Color(0xFF202229),
            radius = w * 0.016f,
            center = pivot
        )
        drawCircle(
            color = Color.White.copy(alpha = 0.65f),
            radius = w * 0.007f,
            center = Offset(pivot.x - w * 0.003f, pivot.y - w * 0.003f)
        )

        // SME locking collar + angled headshell + finger lift + phono cartridge + stylus
        drawHeadshellAndCartridge(
            collarPos = collarPos,
            stylusPos = stylusPos,
            scale = w,
            shadowOnly = false
        )
    }
}

private fun DrawScope.drawHeadshellAndCartridge(
    collarPos: Offset,
    stylusPos: Offset,
    scale: Float,
    shadowOnly: Boolean
) {
    val dx = stylusPos.x - collarPos.x
    val dy = stylusPos.y - collarPos.y
    val len = hypot(dx, dy).coerceAtLeast(1f)
    val ux = dx / len
    val uy = dy / len
    // Perpendicular unit vector pointing outward-right of the headshell
    val px = uy
    val py = -ux

    // SME knurled locking collar at wand-to-headshell junction
    val collarHalfW = scale * 0.013f
    val collarStart = Offset(collarPos.x - ux * scale * 0.012f, collarPos.y - uy * scale * 0.012f)
    val collarEnd = Offset(collarPos.x + ux * scale * 0.008f, collarPos.y + uy * scale * 0.008f)

    // Tapered machined headshell polygon
    val hsRearHalfW = scale * 0.018f
    val hsFrontHalfW = scale * 0.024f
    val hsStart = collarEnd
    val hsFront = Offset(collarPos.x + ux * (len * 0.84f), collarPos.y + uy * (len * 0.84f))

    val headshellPath = Path().apply {
        moveTo(hsStart.x - px * hsRearHalfW, hsStart.y - py * hsRearHalfW)
        lineTo(hsStart.x + px * hsRearHalfW, hsStart.y + py * hsRearHalfW)
        lineTo(hsFront.x + px * hsFrontHalfW, hsFront.y + py * hsFrontHalfW)
        lineTo(hsFront.x - px * hsFrontHalfW, hsFront.y - py * hsFrontHalfW)
        close()
    }

    // Curved finger lift tab protruding cleanly to the outer-right side of the headshell
    val liftBase = Offset(
        hsStart.x + ux * (len * 0.36f) + px * hsFrontHalfW * 0.85f,
        hsStart.y + uy * (len * 0.36f) + py * hsFrontHalfW * 0.85f
    )
    val liftTip = Offset(
        liftBase.x + px * scale * 0.036f - ux * scale * 0.010f,
        liftBase.y + py * scale * 0.036f - uy * scale * 0.010f
    )

    if (shadowOnly) {
        drawPath(path = headshellPath, color = Color.Black.copy(alpha = 0.45f))
        drawLine(
            color = Color.Black.copy(alpha = 0.35f),
            start = liftBase,
            end = liftTip,
            strokeWidth = scale * 0.008f,
            cap = StrokeCap.Round
        )
        return
    }

    // Draw finger lift lever
    drawLine(
        color = Color(0xFFB5BAC5),
        start = liftBase,
        end = liftTip,
        strokeWidth = (scale * 0.007f).coerceAtLeast(1.8f),
        cap = StrokeCap.Round
    )
    drawLine(
        color = Color.White.copy(alpha = 0.55f),
        start = liftBase,
        end = liftTip,
        strokeWidth = (scale * 0.0024f).coerceAtLeast(0.8f),
        cap = StrokeCap.Round
    )

    // Draw SME locking collar
    drawLine(
        color = Color(0xFF8C919D),
        start = collarStart,
        end = collarEnd,
        strokeWidth = collarHalfW * 1.9f,
        cap = StrokeCap.Butt
    )
    drawLine(
        color = Color(0xFFE0E3EB),
        start = collarStart,
        end = collarEnd,
        strokeWidth = collarHalfW * 0.8f,
        cap = StrokeCap.Butt
    )

    // Draw machined dark-titanium headshell body
    drawPath(
        path = headshellPath,
        brush = Brush.linearGradient(
            colors = listOf(Color(0xFF3E424D), Color(0xFF1F2128), Color(0xFF121318)),
            start = Offset(hsStart.x - px * hsRearHalfW, hsStart.y - py * hsRearHalfW),
            end = Offset(hsFront.x + px * hsFrontHalfW, hsFront.y + py * hsFrontHalfW)
        )
    )
    drawPath(
        path = headshellPath,
        color = Color.White.copy(alpha = 0.24f),
        style = Stroke(width = 1.1f, join = StrokeJoin.Round)
    )

    // Cartridge mounting bolts on headshell top
    val boltRowCenter = Offset(hsStart.x + ux * (len * 0.44f), hsStart.y + uy * (len * 0.44f))
    val boltSpread = scale * 0.0095f
    for (sign in listOf(-1f, 1f)) {
        val bolt = Offset(boltRowCenter.x + px * boltSpread * sign, boltRowCenter.y + py * boltSpread * sign)
        drawCircle(color = Color(0xFF0E0F13), radius = scale * 0.0046f, center = bolt)
        drawCircle(color = Color(0xFFD2D6DF), radius = scale * 0.0032f, center = bolt)
    }

    // Cartridge nose & stylus cantilever tip
    val noseHalfW = scale * 0.015f
    val cartRear = Offset(hsFront.x - ux * scale * 0.004f, hsFront.y - uy * scale * 0.004f)
    val cartNose = Offset(collarPos.x + ux * (len * 0.94f), collarPos.y + uy * (len * 0.94f))
    val cartridgePath = Path().apply {
        moveTo(cartRear.x - px * noseHalfW, cartRear.y - py * noseHalfW)
        lineTo(cartRear.x + px * noseHalfW, cartRear.y + py * noseHalfW)
        lineTo(cartNose.x + px * (noseHalfW * 0.65f), cartNose.y + py * (noseHalfW * 0.65f))
        lineTo(cartNose.x - px * (noseHalfW * 0.65f), cartNose.y - py * (noseHalfW * 0.65f))
        close()
    }
    drawPath(path = cartridgePath, color = Color(0xFF282B34))
    // Subtle warm champagne/brass cartridge accent stripe
    drawLine(
        color = Color(0xFFC8A97E),
        start = Offset(cartRear.x - px * noseHalfW * 0.85f, cartRear.y - py * noseHalfW * 0.85f),
        end = Offset(cartRear.x + px * noseHalfW * 0.85f, cartRear.y + py * noseHalfW * 0.85f),
        strokeWidth = (scale * 0.0045f).coerceAtLeast(1.2f)
    )

    // Precision cantilever & diamond stylus tip
    drawLine(
        color = Color(0xFFE6E9F0),
        start = cartNose,
        end = stylusPos,
        strokeWidth = (scale * 0.0042f).coerceAtLeast(1.3f),
        cap = StrokeCap.Round
    )
    drawCircle(
        color = Color.White,
        radius = (scale * 0.0036f).coerceAtLeast(1.4f),
        center = stylusPos
    )
}
