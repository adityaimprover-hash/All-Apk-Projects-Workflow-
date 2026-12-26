package com.offline.musicplayer.ui.motion

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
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
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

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

    val thumbFraction by animateFloatAsState(
        targetValue = if (checked) 1f else 0f,
        animationSpec = MotionSpecs.toggleSpring(reducedMotion),
        label = "switch3d_fraction"
    )
    val thumbStretch by animateFloatAsState(
        targetValue = if (isPressed && enabled) 1.18f else if (checked) 1.04f else 0.94f,
        animationSpec = MotionSpecs.tactileSpring(reducedMotion),
        label = "switch3d_stretch"
    )
    val trackTiltY by animateFloatAsState(
        targetValue = when {
            reducedMotion -> 0f
            isPressed -> if (checked) 7f else -7f
            else -> 0f
        },
        animationSpec = MotionSpecs.tactileSpring(reducedMotion),
        label = "switch3d_tiltY"
    )
    val thumbElevation by animateDpAsState(
        targetValue = when {
            !enabled -> 0.dp
            isPressed -> 6.dp
            checked -> 4.dp
            else -> 2.dp
        },
        animationSpec = MotionSpecs.toggleSpring(reducedMotion),
        label = "switch3d_elev"
    )

    val trackColor by animateColorAsState(
        targetValue = when {
            checked && enabled -> MaterialTheme.colorScheme.primary
            checked -> MaterialTheme.colorScheme.primary.copy(alpha = 0.40f)
            enabled -> MaterialTheme.colorScheme.surfaceVariant
            else -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
        },
        animationSpec = tween(if (reducedMotion) MotionSpecs.REDUCED_MS else MotionSpecs.TOGGLE_MS),
        label = "switch3d_trackColor"
    )
    val trackBorder by animateColorAsState(
        targetValue = when {
            checked && enabled -> MaterialTheme.colorScheme.primary.copy(alpha = 0.85f)
            enabled -> MaterialTheme.colorScheme.outline.copy(alpha = 0.65f)
            else -> MaterialTheme.colorScheme.outline.copy(alpha = 0.30f)
        },
        animationSpec = tween(if (reducedMotion) MotionSpecs.REDUCED_MS else MotionSpecs.TOGGLE_MS),
        label = "switch3d_border"
    )
    val thumbColor by animateColorAsState(
        targetValue = when {
            checked && enabled -> MaterialTheme.colorScheme.onPrimary
            checked -> MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.65f)
            enabled -> MaterialTheme.colorScheme.outline
            else -> MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)
        },
        animationSpec = tween(if (reducedMotion) MotionSpecs.REDUCED_MS else MotionSpecs.TOGGLE_MS),
        label = "switch3d_thumbColor"
    )

    val trackWidth = 52.dp
    val trackHeight = 32.dp
    val thumbSize = 24.dp
    val horizontalInset = 4.dp
    val travelDp = trackWidth - thumbSize - horizontalInset * 2

    Box(
        modifier = modifier
            .size(width = trackWidth, height = trackHeight)
            .graphicsLayer {
                cameraDistance = MotionSpecs.DEFAULT_CAMERA_DISTANCE_DP * density
                rotationY = trackTiltY
                val sc = if (isPressed && enabled) 0.96f else 1f
                scaleX = sc
                scaleY = sc
            }
            .clip(RoundedCornerShape(999.dp))
            .background(
                brush = Brush.verticalGradient(
                    colors = listOf(
                        trackColor,
                        if (checked && enabled) trackColor.copy(alpha = 0.88f) else trackColor
                    )
                )
            )
            .border(width = 1.25.dp, color = trackBorder, shape = RoundedCornerShape(999.dp))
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
        if (thumbFraction > 0.05f && enabled) {
            Box(
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .padding(start = 6.dp)
                    .size(width = 6.dp, height = 6.dp)
                    .graphicsLayer { alpha = thumbFraction * 0.45f }
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.onPrimary)
            )
        }

        Box(
            modifier = Modifier
                .offset {
                    IntOffset(
                        x = (travelDp.toPx() * thumbFraction).roundToInt(),
                        y = 0
                    )
                }
                .size(thumbSize)
                .graphicsLayer {
                    scaleX = thumbStretch
                    scaleY = if (isPressed && enabled) 0.94f else 1f
                }
                .shadow(elevation = thumbElevation, shape = CircleShape, clip = false)
                .clip(CircleShape)
                .background(thumbColor)
        )
    }
}

@Composable
fun Motion3DExpandablePanel(
    visible: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    val reducedMotion = LocalReducedMotion.current
    val unfoldProgress by animateFloatAsState(
        targetValue = if (visible) 1f else 0f,
        animationSpec = MotionSpecs.cardSpring(reducedMotion),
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
                    cameraDistance = MotionSpecs.DEFAULT_CAMERA_DISTANCE_DP * density
                    rotationX = -10f * (1f - unfoldProgress)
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
                (fadeIn(tween(170)) + scaleIn(initialScale = 0.68f, animationSpec = MotionSpecs.tactileSpring())) togetherWith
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
                    animationSpec = MotionSpecs.artworkSpring()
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
                enterAnim.animateTo(1f, animationSpec = MotionSpecs.artworkSpring())
            }
        }
        val inv = 1f - enterAnim.value
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    if (!reducedMotion) {
                        cameraDistance = 16f * density
                        rotationY = 12f * inv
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
            anim.animateTo(1f, animationSpec = MotionSpecs.cardSpring())
        }
    }
    val p = anim.value
    val inv = 1f - p
    Box(
        modifier = modifier.graphicsLayer {
            cameraDistance = MotionSpecs.DEFAULT_CAMERA_DISTANCE_DP * density
            alpha = p.coerceIn(0f, 1f)
            scaleX = 0.92f + 0.08f * p
            scaleY = 0.92f + 0.08f * p
            if (!reducedMotion) {
                rotationX = 6f * inv
                translationY = 12f * density * inv
            }
        }
    ) {
        content()
    }
}
