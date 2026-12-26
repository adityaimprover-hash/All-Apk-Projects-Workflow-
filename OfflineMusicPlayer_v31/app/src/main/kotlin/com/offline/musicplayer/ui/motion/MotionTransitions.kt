package com.offline.musicplayer.ui.motion

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.TransformOrigin

@OptIn(ExperimentalSharedTransitionApi::class)
val LocalSharedTransitionScope = staticCompositionLocalOf<SharedTransitionScope?> { null }

val LocalNavAnimatedVisibilityScope = staticCompositionLocalOf<AnimatedVisibilityScope?> { null }

object AppNavTransitions {

    fun forwardEnter(motion: MotionSettings): EnterTransition {
        if (motion.reducedMotion) return fadeIn(tween(60))
        val dur = motion.duration(MotionDurations.NAV_PUSH_ENTER)
        return slideInHorizontally(
            animationSpec = tween(dur, easing = MotionEasings.EmphasizedDecelerate),
            initialOffsetX = { fullWidth -> (fullWidth * 0.26f).toInt() }
        ) + fadeIn(
            animationSpec = tween((dur * 0.72f).toInt().coerceAtLeast(1), easing = MotionEasings.Standard)
        )
    }

    fun forwardExit(motion: MotionSettings): ExitTransition {
        if (motion.reducedMotion) return fadeOut(tween(60))
        val dur = motion.duration(MotionDurations.NAV_PUSH_ENTER)
        return slideOutHorizontally(
            animationSpec = tween(dur, easing = MotionEasings.Standard),
            targetOffsetX = { fullWidth -> -(fullWidth * 0.10f).toInt() }
        ) + fadeOut(
            animationSpec = tween(dur, easing = MotionEasings.Standard),
            targetAlpha = 0.86f
        )
    }

    fun backEnter(motion: MotionSettings): EnterTransition {
        if (motion.reducedMotion) return fadeIn(tween(60))
        val dur = motion.duration(MotionDurations.NAV_PUSH_ENTER)
        return slideInHorizontally(
            animationSpec = tween(dur, easing = MotionEasings.EmphasizedDecelerate),
            initialOffsetX = { fullWidth -> -(fullWidth * 0.10f).toInt() }
        ) + fadeIn(
            animationSpec = tween(dur, easing = MotionEasings.Standard),
            initialAlpha = 0.86f
        )
    }

    fun backExit(motion: MotionSettings): ExitTransition {
        if (motion.reducedMotion) return fadeOut(tween(60))
        val dur = motion.duration(MotionDurations.NAV_POP_EXIT)
        return slideOutHorizontally(
            animationSpec = tween(dur, easing = MotionEasings.EmphasizedAccelerate),
            targetOffsetX = { fullWidth -> (fullWidth * 0.26f).toInt() }
        ) + fadeOut(
            animationSpec = tween((dur * 0.85f).toInt().coerceAtLeast(1), easing = MotionEasings.EmphasizedAccelerate)
        )
    }

    fun playerExpandEnter(motion: MotionSettings): EnterTransition {
        if (motion.reducedMotion) return fadeIn(tween(60))
        val dur = motion.duration(MotionDurations.PLAYER_EXPAND)
        return slideInVertically(
            animationSpec = tween(dur, easing = MotionEasings.EmphasizedDecelerate),
            initialOffsetY = { fullHeight -> fullHeight }
        ) + fadeIn(
            animationSpec = tween((dur * 0.55f).toInt().coerceAtLeast(1), easing = MotionEasings.Standard),
            initialAlpha = 0.72f
        )
    }

    fun playerExpandUnderlyingExit(motion: MotionSettings): ExitTransition {
        if (motion.reducedMotion) return fadeOut(tween(60))
        val dur = motion.duration(MotionDurations.PLAYER_EXPAND)
        return scaleOut(
            animationSpec = tween(dur, easing = MotionEasings.Standard),
            targetScale = 0.96f,
            transformOrigin = TransformOrigin.Center
        ) + fadeOut(
            animationSpec = tween(dur, easing = MotionEasings.Standard),
            targetAlpha = 0.86f
        )
    }

    fun playerCollapseUnderlyingEnter(motion: MotionSettings): EnterTransition {
        if (motion.reducedMotion) return fadeIn(tween(60))
        val dur = motion.duration(MotionDurations.PLAYER_COLLAPSE)
        return scaleIn(
            animationSpec = tween(dur, easing = MotionEasings.EmphasizedDecelerate),
            initialScale = 0.96f,
            transformOrigin = TransformOrigin.Center
        ) + fadeIn(
            animationSpec = tween(dur, easing = MotionEasings.Standard),
            initialAlpha = 0.86f
        )
    }

    fun playerCollapseExit(motion: MotionSettings): ExitTransition {
        if (motion.reducedMotion) return fadeOut(tween(60))
        val dur = motion.duration(MotionDurations.PLAYER_COLLAPSE)
        return slideOutVertically(
            animationSpec = tween(dur, easing = MotionEasings.EmphasizedAccelerate),
            targetOffsetY = { fullHeight -> fullHeight }
        ) + fadeOut(
            animationSpec = tween((dur * 0.85f).toInt().coerceAtLeast(1), easing = MotionEasings.EmphasizedAccelerate),
            targetAlpha = 0.75f
        )
    }

    fun modalEnter(motion: MotionSettings): EnterTransition {
        if (motion.reducedMotion) return fadeIn(tween(60))
        val dur = motion.duration(MotionDurations.MODAL_ENTER)
        return slideInVertically(
            animationSpec = tween(dur, easing = MotionEasings.EmphasizedDecelerate),
            initialOffsetY = { (it * 0.08f).toInt() }
        ) + scaleIn(
            animationSpec = tween(dur, easing = MotionEasings.EmphasizedDecelerate),
            initialScale = 0.94f
        ) + fadeIn(
            animationSpec = tween((dur * 0.75f).toInt().coerceAtLeast(1), easing = MotionEasings.Standard)
        )
    }

    fun modalExit(motion: MotionSettings): ExitTransition {
        if (motion.reducedMotion) return fadeOut(tween(60))
        val dur = motion.duration(MotionDurations.MODAL_EXIT)
        return slideOutVertically(
            animationSpec = tween(dur, easing = MotionEasings.EmphasizedAccelerate),
            targetOffsetY = { (it * 0.08f).toInt() }
        ) + scaleOut(
            animationSpec = tween(dur, easing = MotionEasings.EmphasizedAccelerate),
            targetScale = 0.95f
        ) + fadeOut(
            animationSpec = tween(dur, easing = MotionEasings.EmphasizedAccelerate)
        )
    }

    fun miniPlayerEnter(motion: MotionSettings): EnterTransition {
        if (motion.reducedMotion) return fadeIn(tween(50))
        val dur = motion.duration(MotionDurations.STANDARD)
        return slideInVertically(
            animationSpec = tween(dur, easing = MotionEasings.EmphasizedDecelerate),
            initialOffsetY = { it }
        ) + fadeIn(tween((dur * 0.7f).toInt().coerceAtLeast(1)))
    }

    fun miniPlayerExit(motion: MotionSettings): ExitTransition {
        if (motion.reducedMotion) return fadeOut(tween(50))
        val dur = motion.duration(MotionDurations.FAST)
        return slideOutVertically(
            animationSpec = tween(dur, easing = MotionEasings.EmphasizedAccelerate),
            targetOffsetY = { it }
        ) + fadeOut(tween(dur))
    }
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun Modifier.sharedPlayerArtwork(
    songId: Long,
    animatedVisibilityScope: AnimatedVisibilityScope? = LocalNavAnimatedVisibilityScope.current
): Modifier {
    val sharedScope = LocalSharedTransitionScope.current
    val motion = LocalMotionSettings.current
    if (sharedScope == null || animatedVisibilityScope == null || motion.reducedMotion) {
        return this
    }
    return with(sharedScope) {
        this@sharedPlayerArtwork.sharedElement(
            state = rememberSharedContentState(key = "player_artwork_$songId"),
            animatedVisibilityScope = animatedVisibilityScope,
            boundsTransform = { _, _ -> MotionSprings.sharedBounds() }
        )
    }
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun Modifier.sharedAlbumArtwork(
    albumName: String,
    animatedVisibilityScope: AnimatedVisibilityScope? = LocalNavAnimatedVisibilityScope.current
): Modifier {
    val sharedScope = LocalSharedTransitionScope.current
    val motion = LocalMotionSettings.current
    if (sharedScope == null || animatedVisibilityScope == null || motion.reducedMotion) {
        return this
    }
    return with(sharedScope) {
        this@sharedAlbumArtwork.sharedElement(
            state = rememberSharedContentState(key = "album_artwork_$albumName"),
            animatedVisibilityScope = animatedVisibilityScope,
            boundsTransform = { _, _ -> MotionSprings.sharedBounds() }
        )
    }
}
