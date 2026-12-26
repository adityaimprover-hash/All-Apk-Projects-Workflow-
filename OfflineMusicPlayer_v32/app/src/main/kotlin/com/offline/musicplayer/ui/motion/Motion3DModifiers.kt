package com.offline.musicplayer.ui.motion

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import kotlinx.coroutines.delay

fun Modifier.press3DTilt(
    enabled: Boolean = true,
    maxAngleDeg: Float = 5.5f,
    pressedScale: Float = 0.965f,
    elevationLiftPx: Float = 0f
): Modifier = composed {
    if (!enabled) return@composed this

    val reducedMotion = LocalReducedMotion.current
    var isPressed by remember { mutableStateOf(false) }
    var normX by remember { mutableFloatStateOf(0f) }
    var normY by remember { mutableFloatStateOf(0f) }

    val target = Motion3DMath.computePressTilt(
        normX = normX,
        normY = normY,
        pressed = isPressed,
        maxAngleDeg = maxAngleDeg,
        pressedScale = pressedScale,
        reducedMotion = reducedMotion
    )

    val animRotX by animateFloatAsState(
        targetValue = target.rotationX,
        animationSpec = MotionSpecs.tactileSpring(reducedMotion),
        label = "press3d_rotX"
    )
    val animRotY by animateFloatAsState(
        targetValue = target.rotationY,
        animationSpec = MotionSpecs.tactileSpring(reducedMotion),
        label = "press3d_rotY"
    )
    val animScale by animateFloatAsState(
        targetValue = target.scale,
        animationSpec = MotionSpecs.tactileSpring(reducedMotion),
        label = "press3d_scale"
    )
    val animShadow by animateFloatAsState(
        targetValue = if (isPressed) elevationLiftPx else 0f,
        animationSpec = MotionSpecs.tactileSpring(reducedMotion),
        label = "press3d_shadow"
    )

    this
        .pointerInput(enabled) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                val w = size.width.toFloat().coerceAtLeast(1f)
                val h = size.height.toFloat().coerceAtLeast(1f)
                normX = ((down.position.x / w) * 2f - 1f).coerceIn(-1f, 1f)
                normY = ((down.position.y / h) * 2f - 1f).coerceIn(-1f, 1f)
                isPressed = true
                waitForUpOrCancellation(pass = PointerEventPass.Initial)
                isPressed = false
            }
        }
        .graphicsLayer {
            cameraDistance = MotionSpecs.DEFAULT_CAMERA_DISTANCE_DP * density
            rotationX = animRotX
            rotationY = animRotY
            scaleX = animScale
            scaleY = animScale
            if (animShadow > 0.1f) {
                shadowElevation = animShadow
            }
        }
}

fun Modifier.tactileButton3D(
    enabled: Boolean = true,
    pressedScale: Float = 0.90f,
    pitchDeg: Float = 7f
): Modifier = press3DTilt(
    enabled = enabled,
    maxAngleDeg = pitchDeg,
    pressedScale = pressedScale
)

fun Modifier.artworkParallax3D(
    enabled: Boolean = true,
    maxTiltDeg: Float = 8.5f,
    maxShiftDp: Float = 6f
): Modifier = composed {
    if (!enabled) return@composed this
    val reducedMotion = LocalReducedMotion.current
    var active by remember { mutableStateOf(false) }
    var normX by remember { mutableFloatStateOf(0f) }
    var normY by remember { mutableFloatStateOf(0f) }

    val target = Motion3DMath.computePressTilt(
        normX = normX,
        normY = normY,
        pressed = active,
        maxAngleDeg = maxTiltDeg,
        pressedScale = 0.985f,
        reducedMotion = reducedMotion
    )

    val rotX by animateFloatAsState(
        targetValue = target.rotationX,
        animationSpec = MotionSpecs.artworkSpring(reducedMotion),
        label = "art3d_rotX"
    )
    val rotY by animateFloatAsState(
        targetValue = target.rotationY,
        animationSpec = MotionSpecs.artworkSpring(reducedMotion),
        label = "art3d_rotY"
    )
    val scale by animateFloatAsState(
        targetValue = target.scale,
        animationSpec = MotionSpecs.artworkSpring(reducedMotion),
        label = "art3d_scale"
    )
    val shiftX by animateFloatAsState(
        targetValue = if (active && !reducedMotion) normX * maxShiftDp else 0f,
        animationSpec = MotionSpecs.artworkSpring(reducedMotion),
        label = "art3d_shiftX"
    )
    val shiftY by animateFloatAsState(
        targetValue = if (active && !reducedMotion) normY * maxShiftDp else 0f,
        animationSpec = MotionSpecs.artworkSpring(reducedMotion),
        label = "art3d_shiftY"
    )

    this
        .pointerInput(enabled, reducedMotion) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                val w = size.width.toFloat().coerceAtLeast(1f)
                val h = size.height.toFloat().coerceAtLeast(1f)
                normX = ((down.position.x / w) * 2f - 1f).coerceIn(-1f, 1f)
                normY = ((down.position.y / h) * 2f - 1f).coerceIn(-1f, 1f)
                active = true
                while (true) {
                    val event = awaitPointerEvent()
                    val change = event.changes.firstOrNull() ?: break
                    if (!change.pressed) break
                    normX = ((change.position.x / w) * 2f - 1f).coerceIn(-1f, 1f)
                    normY = ((change.position.y / h) * 2f - 1f).coerceIn(-1f, 1f)
                }
                active = false
            }
        }
        .graphicsLayer {
            cameraDistance = 16f * density
            rotationX = rotX
            rotationY = rotY
            scaleX = scale
            scaleY = scale
            translationX = shiftX * density
            translationY = shiftY * density
        }
}

fun Modifier.depth3DCardEntrance(
    key: Any = Unit,
    staggerIndex: Int = 0,
    enabled: Boolean = true
): Modifier = composed {
    if (!enabled) return@composed this
    val reducedMotion = LocalReducedMotion.current
    val progress = remember(key) { Animatable(if (reducedMotion) 1f else 0f) }

    LaunchedEffect(key, reducedMotion) {
        if (reducedMotion) {
            progress.snapTo(1f)
        } else if (progress.value < 1f) {
            val cappedDelay = (staggerIndex.coerceIn(0, 6) * 28L)
            if (cappedDelay > 0L) delay(cappedDelay)
            progress.animateTo(
                targetValue = 1f,
                animationSpec = tween(
                    durationMillis = MotionSpecs.CARD_MS,
                    easing = MotionSpecs.EmphasizedDecelerate
                )
            )
        }
    }

    val p = progress.value
    val inv = 1f - p
    this.graphicsLayer {
        cameraDistance = MotionSpecs.DEFAULT_CAMERA_DISTANCE_DP * density
        alpha = 0.25f + 0.75f * p
        scaleX = 0.96f + 0.04f * p
        scaleY = 0.96f + 0.04f * p
        rotationX = 5.5f * inv
        translationY = 14f * density * inv
    }
}

/**
 * Smoothly recedes an underlying screen along the Z-axis (`scale` + subtle `rotationY` + `alpha`)
 * when a child route or player sheet is presented above it, then springs back on Back navigation.
 */
fun Modifier.backgroundDepthRecession(
    isReceded: Boolean
): Modifier = composed {
    val reducedMotion = LocalReducedMotion.current
    val target = Motion3DMath.computeBackgroundRecession(
        isReceded = isReceded,
        reducedMotion = reducedMotion
    )
    val scale by animateFloatAsState(
        targetValue = target.scale,
        animationSpec = MotionSpecs.cardSpring(reducedMotion),
        label = "bg_recede_scale"
    )
    val rotY by animateFloatAsState(
        targetValue = target.rotationY,
        animationSpec = MotionSpecs.cardSpring(reducedMotion),
        label = "bg_recede_rotY"
    )
    val alphaVal by animateFloatAsState(
        targetValue = target.alpha,
        animationSpec = tween(if (reducedMotion) MotionSpecs.REDUCED_MS else MotionSpecs.CARD_MS),
        label = "bg_recede_alpha"
    )

    this.graphicsLayer {
        if (scale < 0.999f || rotY != 0f || alphaVal < 0.999f) {
            cameraDistance = 16f * density
            scaleX = scale
            scaleY = scale
            rotationY = rotY
            alpha = alphaVal
        }
    }
}
