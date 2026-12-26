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
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlin.math.roundToInt

enum class Screen3DEnterDirection {
    HORIZONTAL,
    VERTICAL_SHEET
}

private class BackGestureEdgeHolder {
    @Volatile var swipeFromLeft: Boolean = true
}

/**
 * Preallocated rounded corner shapes (0..28 dp) so predictive back graphicsLayer frames
 * allocate zero Shape objects on the 120 Hz draw path.
 */
private object PredictiveBackCornerCache {
    private val shapes: Array<Shape> = Array(29) { dpVal ->
        if (dpVal == 0) RectangleShape else RoundedCornerShape(dpVal.dp)
    }

    fun shapeForDp(dp: Float): Shape {
        val idx = dp.roundToInt().coerceIn(0, shapes.lastIndex)
        return shapes[idx]
    }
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
 * Zero-recomposition, finger-synchronized Android Predictive Back 3D container.
 *
 * V33 performance architecture:
 * - Neither [enterProgress] nor [backProgress] is read in the composable body — all reads happen
 *   exclusively inside lambda-based [Modifier.graphicsLayer], keeping child screen recompositions at 0
 *   throughout entrance animations and 120 Hz predictive back gesture drags.
 * - Swipe edge direction is stored in a non-snapshot holder and updated only when the edge changes.
 * - Corner shapes are retrieved from [PredictiveBackCornerCache] (zero per-frame object allocations).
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
    val edgeHolder = remember { BackGestureEdgeHolder() }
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
                val fromLeft = backEvent.swipeEdge == BackEventCompat.EDGE_LEFT
                if (edgeHolder.swipeFromLeft != fromLeft) {
                    edgeHolder.swipeFromLeft = fromLeft
                }
                backProgress.snapTo(backEvent.progress.coerceIn(0f, 1f))
            }
            if (!backDispatched) {
                backDispatched = true
                onBack()
            }
        } catch (_: CancellationException) {
            backProgress.animateTo(
                targetValue = 0f,
                animationSpec = MotionSpecs.cardFloatSpring(reducedMotion)
            )
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .graphicsLayer {
                val p = backProgress.value
                if (p > 0.0001f) {
                    val fromLeft = edgeHolder.swipeFromLeft
                    cameraDistance = 16f * density
                    val sc = Motion3DMath.predictiveBackScale(p, reducedMotion)
                    scaleX = sc
                    scaleY = sc
                    rotationY = Motion3DMath.predictiveBackRotationY(p, fromLeft, reducedMotion)
                    translationX = size.width * Motion3DMath.predictiveBackTxFraction(p, fromLeft, reducedMotion)
                    alpha = Motion3DMath.predictiveBackAlpha(p, reducedMotion)
                    shadowElevation = Motion3DMath.predictiveBackShadowDp(p, reducedMotion) * density
                    shape = PredictiveBackCornerCache.shapeForDp(Motion3DMath.predictiveBackCornerDp(p, reducedMotion))
                    clip = true
                } else {
                    val enterInv = 1f - enterProgress.value
                    if (!reducedMotion && enterInv > 0.001f) {
                        cameraDistance = 16f * density
                        when (enterDirection) {
                            Screen3DEnterDirection.HORIZONTAL -> rotationY = -5.5f * enterInv
                            Screen3DEnterDirection.VERTICAL_SHEET -> rotationX = 4.5f * enterInv
                        }
                    }
                }
            }
    ) {
        content()
    }
}
