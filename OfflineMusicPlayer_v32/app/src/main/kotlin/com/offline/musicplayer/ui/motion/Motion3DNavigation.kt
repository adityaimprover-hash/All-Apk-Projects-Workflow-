package com.offline.musicplayer.ui.motion

import androidx.activity.BackEventCompat
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow

enum class Screen3DEnterDirection {
    HORIZONTAL,
    VERTICAL_SHEET
}

@OptIn(ExperimentalSharedTransitionApi::class)
val LocalSharedTransitionScope = staticCompositionLocalOf<SharedTransitionScope?> { null }

val LocalNavAnimatedVisibilityScope = staticCompositionLocalOf<AnimatedVisibilityScope?> { null }

@OptIn(ExperimentalSharedTransitionApi::class)
fun Modifier.sharedPlayerArtwork(songId: Long?, enabled: Boolean = true): Modifier = composed {
    if (!enabled || songId == null || LocalReducedMotion.current) return@composed this
    val sharedScope = LocalSharedTransitionScope.current ?: return@composed this
    val visScope = LocalNavAnimatedVisibilityScope.current ?: return@composed this
    with(sharedScope) {
        this@composed.sharedElement(
            state = rememberSharedContentState(key = "player_artwork_$songId"),
            animatedVisibilityScope = visScope
        )
    }
}

@OptIn(ExperimentalSharedTransitionApi::class)
fun Modifier.sharedPlayerTitle(songId: Long?, enabled: Boolean = true): Modifier = composed {
    if (!enabled || songId == null || LocalReducedMotion.current) return@composed this
    val sharedScope = LocalSharedTransitionScope.current ?: return@composed this
    val visScope = LocalNavAnimatedVisibilityScope.current ?: return@composed this
    with(sharedScope) {
        this@composed.sharedBounds(
            sharedContentState = rememberSharedContentState(key = "player_title_$songId"),
            animatedVisibilityScope = visScope
        )
    }
}

object Motion3DNavTransitions {

    fun forwardEnter(reducedMotion: Boolean): EnterTransition =
        if (reducedMotion) {
            fadeIn(tween(MotionSpecs.REDUCED_MS))
        } else {
            slideInHorizontally(
                animationSpec = tween(MotionSpecs.SCREEN_MS, easing = MotionSpecs.EmphasizedDecelerate),
                initialOffsetX = { (it * 0.28f).toInt() }
            ) + scaleIn(
                animationSpec = tween(MotionSpecs.SCREEN_MS, easing = MotionSpecs.EmphasizedDecelerate),
                initialScale = 0.94f
            ) + fadeIn(tween(240))
        }

    fun forwardExit(reducedMotion: Boolean): ExitTransition =
        if (reducedMotion) {
            fadeOut(tween(MotionSpecs.REDUCED_MS))
        } else {
            slideOutHorizontally(
                animationSpec = tween(MotionSpecs.SCREEN_MS, easing = MotionSpecs.EmphasizedDecelerate),
                targetOffsetX = { -(it * 0.14f).toInt() }
            ) + scaleOut(
                animationSpec = tween(MotionSpecs.SCREEN_MS, easing = MotionSpecs.EmphasizedDecelerate),
                targetScale = 0.93f
            ) + fadeOut(tween(220), targetAlpha = 0.80f)
        }

    fun backPopEnter(reducedMotion: Boolean): EnterTransition =
        if (reducedMotion) {
            fadeIn(tween(MotionSpecs.REDUCED_MS))
        } else {
            slideInHorizontally(
                animationSpec = tween(MotionSpecs.SCREEN_MS, easing = MotionSpecs.EmphasizedDecelerate),
                initialOffsetX = { -(it * 0.14f).toInt() }
            ) + scaleIn(
                animationSpec = tween(MotionSpecs.SCREEN_MS, easing = MotionSpecs.EmphasizedDecelerate),
                initialScale = 0.93f
            ) + fadeIn(tween(240), initialAlpha = 0.82f)
        }

    fun backPopExit(reducedMotion: Boolean): ExitTransition =
        if (reducedMotion) {
            fadeOut(tween(MotionSpecs.REDUCED_MS))
        } else {
            slideOutHorizontally(
                animationSpec = tween(MotionSpecs.CARD_MS, easing = MotionSpecs.EmphasizedAccelerate),
                targetOffsetX = { (it * 0.28f).toInt() }
            ) + scaleOut(
                animationSpec = tween(MotionSpecs.CARD_MS, easing = MotionSpecs.EmphasizedAccelerate),
                targetScale = 0.92f
            ) + fadeOut(tween(200))
        }

    fun playerSheetEnter(reducedMotion: Boolean): EnterTransition =
        if (reducedMotion) {
            fadeIn(tween(MotionSpecs.REDUCED_MS))
        } else {
            slideInVertically(
                animationSpec = tween(MotionSpecs.PLAYER_SHEET_MS, easing = MotionSpecs.EmphasizedDecelerate),
                initialOffsetY = { (it * 0.22f).toInt() }
            ) + scaleIn(
                animationSpec = tween(MotionSpecs.PLAYER_SHEET_MS, easing = MotionSpecs.EmphasizedDecelerate),
                initialScale = 0.94f
            ) + fadeIn(tween(260))
        }

    fun playerSheetExit(reducedMotion: Boolean): ExitTransition =
        if (reducedMotion) {
            fadeOut(tween(MotionSpecs.REDUCED_MS))
        } else {
            slideOutVertically(
                animationSpec = tween(MotionSpecs.CARD_MS, easing = MotionSpecs.EmphasizedAccelerate),
                targetOffsetY = { (it * 0.22f).toInt() }
            ) + scaleOut(
                animationSpec = tween(MotionSpecs.CARD_MS, easing = MotionSpecs.EmphasizedAccelerate),
                targetScale = 0.93f
            ) + fadeOut(tween(220))
        }
}

/**
 * Finger-responsive Android Predictive Back container + coordinated 3D perspective screen entrance.
 *
 * - On mount: smoothly settles subtle 3D perspective tilt (`rotationY` for horizontal push routes,
 *   `rotationX` for vertical player sheet) into flat 0 deg with zero delay to user input.
 * - During predictive Back gesture: finger progress drives real-time `rotationY`, Z-depth `scale`,
 *   horizontal translation, dynamic rounded corners (`0 -> 28 dp`), and elevation shadow.
 * - On gesture cancel: springs smoothly back to full screen without breaking state.
 * - Rapid-gesture safe: guards against duplicate back commits while remaining immediately interruptible.
 */
@Composable
fun PredictiveBack3DContainer(
    enabled: Boolean = true,
    enterDirection: Screen3DEnterDirection = Screen3DEnterDirection.HORIZONTAL,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    val reducedMotion = LocalReducedMotion.current
    val enterProgress = remember { Animatable(if (reducedMotion) 1f else 0f) }
    val backProgress = remember { Animatable(0f) }
    var swipeFromLeft by remember { mutableStateOf(true) }
    var backDispatched by remember { mutableStateOf(false) }

    LaunchedEffect(reducedMotion) {
        if (reducedMotion) {
            enterProgress.snapTo(1f)
        } else if (enterProgress.value < 1f) {
            enterProgress.animateTo(
                targetValue = 1f,
                animationSpec = tween(
                    durationMillis = MotionSpecs.SCREEN_MS,
                    easing = MotionSpecs.EmphasizedDecelerate
                )
            )
        }
    }

    PredictiveBackHandler(enabled = enabled && !backDispatched) { progressFlow: Flow<BackEventCompat> ->
        try {
            progressFlow.collect { backEvent ->
                swipeFromLeft = backEvent.swipeEdge == BackEventCompat.EDGE_LEFT
                backProgress.snapTo(backEvent.progress.coerceIn(0f, 1f))
            }
            if (!backDispatched) {
                backDispatched = true
                onBack()
            }
        } catch (_: CancellationException) {
            backProgress.animateTo(
                targetValue = 0f,
                animationSpec = MotionSpecs.cardSpring(reducedMotion)
            )
        }
    }

    val p = backProgress.value
    val enterInv = 1f - enterProgress.value
    val backTf = Motion3DMath.computePredictiveBackTransform(
        progress = p,
        swipeFromLeftEdge = swipeFromLeft,
        reducedMotion = reducedMotion
    )

    Box(
        modifier = modifier
            .fillMaxSize()
            .graphicsLayer {
                if (p > 0.0001f) {
                    cameraDistance = 16f * density
                    scaleX = backTf.scale
                    scaleY = backTf.scale
                    rotationY = backTf.rotationY
                    translationX = size.width * backTf.translationXFraction
                    alpha = backTf.alpha
                    shadowElevation = backTf.shadowElevationDp * density
                    shape = RoundedCornerShape(backTf.cornerRadiusDp.dp)
                    clip = true
                } else if (!reducedMotion && enterInv > 0.001f) {
                    cameraDistance = 16f * density
                    when (enterDirection) {
                        Screen3DEnterDirection.HORIZONTAL -> {
                            rotationY = -5.5f * enterInv
                        }
                        Screen3DEnterDirection.VERTICAL_SHEET -> {
                            rotationX = 4.5f * enterInv
                        }
                    }
                }
            }
    ) {
        content()
    }
}
