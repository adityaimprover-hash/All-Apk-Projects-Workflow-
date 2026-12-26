package com.offline.musicplayer.ui.motion

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

/**
 * V33 Draw-Phase Optimized 3D Spring-Physics Switch.
 *
 * Replaces 7 delegated composition animations + `Modifier.shadow()` + structural `if` branching
 * with just 2 non-delegated `State<Float>` animations read exclusively inside `drawBehind`,
 * `offset`, and `graphicsLayer`. Zero recompositions occur during toggle animations while
 * preserving smooth spring thumb travel, press squash/stretch, 3D track pitch, illuminated
 * indicator dot, dynamic elevation, and full `Role.Switch` accessibility semantics.
 */
@Composable
fun Motion3DSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    val reducedMotion = LocalReducedMotion.current
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()

    val thumbFractionState = animateFloatAsState(
        targetValue = if (checked) 1f else 0f,
        animationSpec = MotionSpecs.toggleFloatSpring(reducedMotion),
        label = "switch3d_fraction"
    )
    val pressFactorState = animateFloatAsState(
        targetValue = if (isPressed && enabled) 1f else 0f,
        animationSpec = MotionSpecs.tactileFloatSpring(reducedMotion),
        label = "switch3d_press"
    )

    val colors = MaterialTheme.colorScheme
    val offTrackColor = if (enabled) colors.surfaceVariant else colors.surfaceVariant.copy(alpha = 0.45f)
    val onTrackColor = if (enabled) colors.primary else colors.primary.copy(alpha = 0.40f)
    val offBorderColor = if (enabled) colors.outline.copy(alpha = 0.65f) else colors.outline.copy(alpha = 0.30f)
    val onBorderColor = if (enabled) colors.primary.copy(alpha = 0.85f) else colors.outline.copy(alpha = 0.30f)
    val offThumbColor = if (enabled) colors.outline else colors.outline.copy(alpha = 0.45f)
    val onThumbColor = if (enabled) colors.onPrimary else colors.onPrimary.copy(alpha = 0.65f)
    val indicatorColor = colors.onPrimary

    val trackWidth = 52.dp
    val trackHeight = 32.dp
    val thumbSize = 24.dp
    val horizontalInset = 4.dp
    val travelDp = trackWidth - thumbSize - horizontalInset * 2

    Box(
        modifier = modifier
            .size(width = trackWidth, height = trackHeight)
            .graphicsLayer {
                val pf = pressFactorState.value
                if (pf > 0.001f) {
                    cameraDistance = MotionSpecs.DEFAULT_CAMERA_DISTANCE_DP * density
                    if (!reducedMotion) {
                        val dir = if (checked) 1f else -1f
                        rotationY = dir * 7f * pf
                    }
                    val sc = 1f - 0.04f * pf
                    scaleX = sc
                    scaleY = sc
                }
            }
            .drawBehind {
                val frac = thumbFractionState.value.coerceIn(0f, 1f)
                val trackCol = lerp(offTrackColor, onTrackColor, frac)
                val borderCol = lerp(offBorderColor, onBorderColor, frac)
                val corner = CornerRadius(size.height * 0.5f, size.height * 0.5f)
                drawRoundRect(
                    brush = Brush.verticalGradient(
                        colors = listOf(
                            trackCol,
                            if (enabled && frac > 0.05f) trackCol.copy(alpha = 0.88f) else trackCol
                        )
                    ),
                    cornerRadius = corner
                )
                drawRoundRect(
                    color = borderCol,
                    cornerRadius = corner,
                    style = Stroke(width = 1.25.dp.toPx())
                )
                if (enabled && frac > 0.05f) {
                    drawCircle(
                        color = indicatorColor.copy(alpha = frac * 0.45f),
                        radius = 3.dp.toPx(),
                        center = Offset(13.dp.toPx(), size.height * 0.5f)
                    )
                }
            }
            .toggleable(
                value = checked,
                enabled = enabled,
                role = Role.Switch,
                interactionSource = interactionSource,
                indication = null,
                onValueChange = onCheckedChange
            )
            .padding(horizontal = horizontalInset),
        contentAlignment = Alignment.CenterStart
    ) {
        Box(
            modifier = Modifier
                .offset {
                    IntOffset(
                        x = (travelDp.toPx() * thumbFractionState.value).roundToInt(),
                        y = 0
                    )
                }
                .size(thumbSize)
                .graphicsLayer {
                    val frac = thumbFractionState.value.coerceIn(0f, 1f)
                    val pf = pressFactorState.value.coerceIn(0f, 1f)
                    val restStretch = 0.94f + 0.10f * frac
                    scaleX = restStretch + (1.18f - restStretch) * pf
                    scaleY = 1f - 0.06f * pf
                    shape = CircleShape
                    clip = true
                    if (enabled) {
                        val elevDp = (2f + 2f * frac) + 2f * pf
                        shadowElevation = elevDp * density
                    }
                }
                .drawBehind {
                    val frac = thumbFractionState.value.coerceIn(0f, 1f)
                    drawCircle(color = lerp(offThumbColor, onThumbColor, frac))
                }
        )
    }
}

/**
 * Zero-recomposition 3D expandable panel — defers `unfoldProgressState.value` into [graphicsLayer].
 */
@Composable
fun Motion3DExpandablePanel(
    visible: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    val reducedMotion = LocalReducedMotion.current
    val unfoldProgressState = animateFloatAsState(
        targetValue = if (visible) 1f else 0f,
        animationSpec = MotionSpecs.cardFloatSpring(reducedMotion),
        label = "expand3d_progress"
    )

    AnimatedVisibility(
        visible = visible,
        modifier = modifier,
        enter = expandVertically(
            animationSpec = MotionSpecs.cardSpring(reducedMotion)
        ) + fadeIn(tween(if (reducedMotion) MotionSpecs.REDUCED_MS else 220)),
        exit = shrinkVertically(
            animationSpec = MotionSpecs.cardSpring(reducedMotion)
        ) + fadeOut(tween(if (reducedMotion) MotionSpecs.REDUCED_MS else 180))
    ) {
        Box(
            modifier = Modifier.graphicsLayer {
                if (!reducedMotion) {
                    val p = unfoldProgressState.value
                    if (p < 0.999f) {
                        cameraDistance = MotionSpecs.DEFAULT_CAMERA_DISTANCE_DP * density
                        rotationX = -10f * (1f - p)
                    }
                }
            }
        ) {
            content()
        }
    }
}

@Composable
fun Motion3DPlayPauseIcon(
    isPlaying: Boolean,
    tint: Color,
    iconSize: Dp,
    modifier: Modifier = Modifier
) {
    val reducedMotion = LocalReducedMotion.current
    AnimatedContent(
        targetState = isPlaying,
        transitionSpec = {
            if (reducedMotion) {
                fadeIn(tween(MotionSpecs.REDUCED_MS)) togetherWith fadeOut(tween(MotionSpecs.REDUCED_MS))
            } else {
                (fadeIn(tween(170)) + scaleIn(initialScale = 0.68f, animationSpec = MotionSpecs.tactileFloatSpring(false))) togetherWith
                    (fadeOut(tween(130)) + scaleOut(targetScale = 0.68f, animationSpec = tween(130)))
            }
        },
        label = "play_pause_morph",
        modifier = modifier
    ) { playing ->
        Icon(
            imageVector = if (playing) Icons.Default.Pause else Icons.Default.PlayArrow,
            contentDescription = if (playing) "Pause" else "Play",
            tint = tint,
            modifier = Modifier.size(iconSize)
        )
    }
}

/**
 * Zero-recomposition 3D song-switching artwork transition — defers `enterAnim.value` into [graphicsLayer].
 */
@Composable
fun <T> Motion3DTrackArtworkTransition(
    trackKey: T,
    animate: Boolean = true,
    modifier: Modifier = Modifier,
    content: @Composable (T) -> Unit
) {
    val reducedMotion = LocalReducedMotion.current
    if (!animate) {
        Box(modifier = modifier) { content(trackKey) }
        return
    }

    AnimatedContent(
        targetState = trackKey,
        transitionSpec = {
            if (reducedMotion) {
                fadeIn(tween(MotionSpecs.REDUCED_MS)) togetherWith fadeOut(tween(MotionSpecs.REDUCED_MS))
            } else {
                (slideInHorizontally(
                    animationSpec = tween(MotionSpecs.CARD_MS, easing = MotionSpecs.EmphasizedDecelerate),
                    initialOffsetX = { it / 5 }
                ) + scaleIn(
                    initialScale = 0.90f,
                    animationSpec = MotionSpecs.artworkFloatSpring(false)
                ) + fadeIn(tween(240))) togetherWith
                    (slideOutHorizontally(
                        animationSpec = tween(260, easing = MotionSpecs.EmphasizedAccelerate),
                        targetOffsetX = { -it / 5 }
                    ) + scaleOut(
                        targetScale = 0.90f,
                        animationSpec = tween(240)
                    ) + fadeOut(tween(200)))
            }
        },
        label = "track_artwork_3d_transition",
        modifier = modifier
    ) { target ->
        val enterAnim = remember(target) { Animatable(if (reducedMotion) 1f else 0f) }
        LaunchedEffect(target, reducedMotion) {
            if (reducedMotion) {
                enterAnim.snapTo(1f)
            } else {
                enterAnim.animateTo(1f, animationSpec = MotionSpecs.artworkFloatSpring(false))
            }
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    if (!reducedMotion) {
                        val inv = 1f - enterAnim.value
                        if (inv > 0.001f) {
                            cameraDistance = 16f * density
                            rotationY = 12f * inv
                        }
                    }
                }
        ) {
            content(target)
        }
    }
}

@Composable
fun <T> Motion3DTrackTextTransition(
    state: T,
    animate: Boolean = true,
    modifier: Modifier = Modifier,
    content: @Composable (T) -> Unit
) {
    val reducedMotion = LocalReducedMotion.current
    if (!animate) {
        Box(modifier = modifier) { content(state) }
        return
    }
    AnimatedContent(
        targetState = state,
        transitionSpec = {
            if (reducedMotion) {
                fadeIn(tween(MotionSpecs.REDUCED_MS)) togetherWith fadeOut(tween(MotionSpecs.REDUCED_MS))
            } else {
                (slideInVertically(tween(240, easing = MotionSpecs.EmphasizedDecelerate)) { it / 3 } +
                    fadeIn(tween(220))) togetherWith
                    (slideOutVertically(tween(180, easing = MotionSpecs.EmphasizedAccelerate)) { -it / 3 } +
                        fadeOut(tween(160))) using SizeTransform(clip = false)
            }
        },
        label = "track_text_transition",
        modifier = modifier
    ) { target ->
        content(target)
    }
}

/**
 * Zero-recomposition 3D dialog pop-in entrance — reads `anim.value` strictly inside [graphicsLayer].
 */
@Composable
fun Motion3DDialogEntrance(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    val reducedMotion = LocalReducedMotion.current
    val anim = remember { Animatable(if (reducedMotion) 1f else 0f) }
    LaunchedEffect(reducedMotion) {
        if (reducedMotion) {
            anim.snapTo(1f)
        } else {
            anim.animateTo(1f, animationSpec = MotionSpecs.cardFloatSpring(false))
        }
    }
    Box(
        modifier = modifier.graphicsLayer {
            val p = anim.value
            if (p < 0.9995f) {
                val inv = 1f - p
                cameraDistance = MotionSpecs.DEFAULT_CAMERA_DISTANCE_DP * density
                alpha = p.coerceIn(0f, 1f)
                val sc = 0.92f + 0.08f * p
                scaleX = sc
                scaleY = sc
                if (!reducedMotion) {
                    rotationX = 6f * inv
                    translationY = 12f * density * inv
                }
            }
        }
    ) {
        content()
    }
}
