package com.offline.musicplayer.ui.motion

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private class PressCoordHolder {
    @Volatile var normX: Float = 0f
    @Volatile var normY: Float = 0f
}

/**
 * Zero-recomposition 3D perspective press-down & spring-back modifier.
 *
 * Uses a single [Animatable] + plain non-snapshot coordinate holder driven directly inside
 * [pointerInput], with all state reads deferred into lambda-based [graphicsLayer].
 * Zero recompositions occur on touch-down, hold, or release.
 */
fun Modifier.press3DTilt(
    enabled: Boolean = true,
    maxAngleDeg: Float = 5.5f,
    pressedScale: Float = 0.965f,
    elevationLiftPx: Float = 0f
): Modifier = composed {
    if (!enabled) return@composed this

    val reducedMotion = LocalReducedMotion.current
    val coords = remember { PressCoordHolder() }
    val pressFactor = remember { Animatable(0f) }

    this
        .pointerInput(enabled, reducedMotion) {
            coroutineScope {
                var activeAnimJob: Job? = null
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    val w = size.width.toFloat().coerceAtLeast(1f)
                    val h = size.height.toFloat().coerceAtLeast(1f)
                    coords.normX = ((down.position.x / w) * 2f - 1f).coerceIn(-1f, 1f)
                    coords.normY = ((down.position.y / h) * 2f - 1f).coerceIn(-1f, 1f)
                    activeAnimJob?.cancel()
                    activeAnimJob = launch {
                        pressFactor.animateTo(
                            targetValue = 1f,
                            animationSpec = MotionSpecs.tactileFloatSpring(reducedMotion)
                        )
                    }
                    waitForUpOrCancellation(pass = PointerEventPass.Initial)
                    activeAnimJob?.cancel()
                    activeAnimJob = launch {
                        pressFactor.animateTo(
                            targetValue = 0f,
                            animationSpec = MotionSpecs.tactileFloatSpring(reducedMotion)
                        )
                    }
                }
            }
        }
        .graphicsLayer {
            val f = pressFactor.value
            if (f > 0.0005f) {
                cameraDistance = MotionSpecs.DEFAULT_CAMERA_DISTANCE_DP * density
                rotationX = Motion3DMath.pressRotationX(coords.normY, f, maxAngleDeg, reducedMotion)
                rotationY = Motion3DMath.pressRotationY(coords.normX, f, maxAngleDeg, reducedMotion)
                val sc = Motion3DMath.pressScale(f, pressedScale, reducedMotion)
                scaleX = sc
                scaleY = sc
                if (elevationLiftPx > 0.1f) {
                    shadowElevation = elevationLiftPx * f
                }
            }
        }
}

/**
 * Tactile 3D feedback tuned for icon buttons & transport controls (zero recompositions).
 */
fun Modifier.tactileButton3D(
    enabled: Boolean = true,
    pressedScale: Float = 0.90f,
    pitchDeg: Float = 7f
): Modifier = press3DTilt(
    enabled = enabled,
    maxAngleDeg = pitchDeg,
    pressedScale = pressedScale
)

/**
 * Ultra-lightweight, zero-recomposition press feedback designed for high-density scrolling
 * lists (`SongListItem`, Album/Folder/Playlist rows, menu items) — avoids perspective camera
 * matrix overhead on every list row while staying crisp and tactile at 120 Hz.
 */
fun Modifier.lightweightListPress(
    enabled: Boolean = true,
    pressedScale: Float = 0.985f
): Modifier = composed {
    if (!enabled) return@composed this
    val reducedMotion = LocalReducedMotion.current
    val pressFactor = remember { Animatable(0f) }

    this
        .pointerInput(enabled, reducedMotion) {
            coroutineScope {
                var activeAnimJob: Job? = null
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    activeAnimJob?.cancel()
                    activeAnimJob = launch {
                        pressFactor.animateTo(
                            targetValue = 1f,
                            animationSpec = MotionSpecs.tactileFloatSpring(reducedMotion)
                        )
                    }
                    waitForUpOrCancellation(pass = PointerEventPass.Initial)
                    activeAnimJob?.cancel()
                    activeAnimJob = launch {
                        pressFactor.animateTo(
                            targetValue = 0f,
                            animationSpec = MotionSpecs.tactileFloatSpring(reducedMotion)
                        )
                    }
                }
            }
        }
        .graphicsLayer {
            val f = pressFactor.value
            if (f > 0.0005f) {
                val sc = Motion3DMath.pressScale(f, pressedScale, reducedMotion)
                scaleX = sc
                scaleY = sc
            }
        }
}

/**
 * Zero-recomposition interactive 3D artwork tilt + drag parallax.
 *
 * Pointer drag updates are applied directly to draw-phase [Animatable]s without writing any
 * SnapshotState read during composition, sustaining smooth 120 Hz interaction without
 * invalidating the Now Playing screen tree.
 */
fun Modifier.artworkParallax3D(
    enabled: Boolean = true,
    maxTiltDeg: Float = 8.5f,
    maxShiftDp: Float = 6f
): Modifier = composed {
    if (!enabled) return@composed this
    val reducedMotion = LocalReducedMotion.current
    val normXAnim = remember { Animatable(0f) }
    val normYAnim = remember { Animatable(0f) }
    val activeAnim = remember { Animatable(0f) }

    this
        .pointerInput(enabled, reducedMotion) {
            coroutineScope {
                var activeAnimJob: Job? = null
                var dragSnapJob: Job? = null
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val w = size.width.toFloat().coerceAtLeast(1f)
                    val h = size.height.toFloat().coerceAtLeast(1f)
                    val initX = ((down.position.x / w) * 2f - 1f).coerceIn(-1f, 1f)
                    val initY = ((down.position.y / h) * 2f - 1f).coerceIn(-1f, 1f)

                    activeAnimJob?.cancel()
                    activeAnimJob = launch {
                        launch { activeAnim.animateTo(1f, MotionSpecs.artworkFloatSpring(reducedMotion)) }
                        if (!reducedMotion) {
                            launch { normXAnim.animateTo(initX, MotionSpecs.tactileFloatSpring(false)) }
                            launch { normYAnim.animateTo(initY, MotionSpecs.tactileFloatSpring(false)) }
                        }
                    }

                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull() ?: break
                        if (!change.pressed) break
                        if (!reducedMotion) {
                            val nx = ((change.position.x / w) * 2f - 1f).coerceIn(-1f, 1f)
                            val ny = ((change.position.y / h) * 2f - 1f).coerceIn(-1f, 1f)
                            // Animatable.snapTo is a suspend function and cannot be called from the
                            // restricted AwaitPointerEventScope, so it runs on the outer coroutineScope.
                            dragSnapJob?.cancel()
                            dragSnapJob = launch {
                                normXAnim.snapTo(normXAnim.value + (nx - normXAnim.value) * 0.35f)
                                normYAnim.snapTo(normYAnim.value + (ny - normYAnim.value) * 0.35f)
                            }
                        }
                    }

                    activeAnimJob?.cancel()
                    activeAnimJob = launch {
                        val springSpec = MotionSpecs.artworkFloatSpring(reducedMotion)
                        launch { activeAnim.animateTo(0f, springSpec) }
                        if (!reducedMotion) {
                            launch { normXAnim.animateTo(0f, springSpec) }
                            launch { normYAnim.animateTo(0f, springSpec) }
                        }
                    }
                }
            }
        }
        .graphicsLayer {
            val act = activeAnim.value
            val nx = normXAnim.value
            val ny = normYAnim.value
            if (act > 0.0005f || kotlin.math.abs(nx) > 0.0005f || kotlin.math.abs(ny) > 0.0005f) {
                cameraDistance = 16f * density
                if (!reducedMotion) {
                    rotationX = (-ny * maxTiltDeg).coerceIn(-maxTiltDeg, maxTiltDeg)
                    rotationY = (nx * maxTiltDeg).coerceIn(-maxTiltDeg, maxTiltDeg)
                    translationX = nx * maxShiftDp * density
                    translationY = ny * maxShiftDp * density
                }
                val sc = 1f - 0.015f * act
                scaleX = sc
                scaleY = sc
            }
        }
}

/**
 * Zero-recomposition GPU 3D depth card entrance animation.
 *
 * Reads [Animatable.value] strictly inside [graphicsLayer] and consults [MotionEntranceRegistry]
 * so cards animate once on first reveal and never restart during scrolling or recomposition.
 */
fun Modifier.depth3DCardEntrance(
    key: Any = Unit,
    staggerIndex: Int = 0,
    enabled: Boolean = true,
    onlyOnce: Boolean = true
): Modifier = composed {
    if (!enabled) return@composed this
    val reducedMotion = LocalReducedMotion.current
    val alreadyEntered = remember(key, onlyOnce) {
        onlyOnce && key != Unit && MotionEntranceRegistry.hasEntered(key)
    }
    val progress = remember(key) {
        Animatable(if (reducedMotion || alreadyEntered) 1f else 0f)
    }

    LaunchedEffect(key, reducedMotion) {
        if (reducedMotion || alreadyEntered) {
            progress.snapTo(1f)
            if (onlyOnce && key != Unit) MotionEntranceRegistry.markEntered(key)
        } else if (progress.value < 1f) {
            val cappedDelay = (staggerIndex.coerceIn(0, 5) * 24L)
            if (cappedDelay > 0L) delay(cappedDelay)
            progress.animateTo(
                targetValue = 1f,
                animationSpec = tween(
                    durationMillis = MotionSpecs.CARD_MS,
                    easing = MotionSpecs.EmphasizedDecelerate
                )
            )
            if (onlyOnce && key != Unit) MotionEntranceRegistry.markEntered(key)
        }
    }

    this.graphicsLayer {
        val p = progress.value
        if (p < 0.9995f) {
            val inv = 1f - p
            cameraDistance = MotionSpecs.DEFAULT_CAMERA_DISTANCE_DP * density
            alpha = 0.25f + 0.75f * p
            val sc = 0.96f + 0.04f * p
            scaleX = sc
            scaleY = sc
            if (!reducedMotion) {
                rotationX = 5.5f * inv
                translationY = 14f * density * inv
            }
        }
    }
}

/**
 * Zero-recomposition coordinated Z-depth recession for an underlying screen when a child route
 * is pushed above it. Uses a single draw-phase [Animatable] so the underlying screen never
 * recomposes during navigation transitions.
 */
fun Modifier.backgroundDepthRecession(
    isReceded: Boolean
): Modifier = composed {
    val reducedMotion = LocalReducedMotion.current
    val recedeAnim = remember { Animatable(if (isReceded) 1f else 0f) }

    LaunchedEffect(isReceded, reducedMotion) {
        recedeAnim.animateTo(
            targetValue = if (isReceded) 1f else 0f,
            animationSpec = MotionSpecs.cardFloatSpring(reducedMotion)
        )
    }

    this.graphicsLayer {
        val f = recedeAnim.value
        if (f > 0.0005f) {
            cameraDistance = 16f * density
            val targetScale = if (reducedMotion) 0.98f else 0.945f
            val sc = 1f + (targetScale - 1f) * f
            scaleX = sc
            scaleY = sc
            if (!reducedMotion) {
                rotationY = -3.2f * f
            }
            val targetAlpha = if (reducedMotion) 0.92f else 0.86f
            alpha = 1f + (targetAlpha - 1f) * f
        }
    }
}
