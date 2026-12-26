package com.offline.musicplayer.ui.motion

import android.content.Context
import android.provider.Settings
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.TweenSpec
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalContext
import kotlin.math.roundToInt

/**
 * Pure-JVM testable mathematical utilities powering the centralized V31 Motion System:
 * - Reduced-motion / animation-scale duration computation
 * - Play triangle <-> Pause bars exact vertex interpolation (4-point left & right polygons)
 * - Tactile press scale and capped list stagger delays
 */
object MotionMath {
    const val MAX_STAGGER_ITEMS = 8
    const val STAGGER_STEP_MS = 28

    fun resolveEffectiveDurationMs(
        baseDurationMs: Int,
        reducedMotion: Boolean,
        durationScale: Float = 1f
    ): Int {
        if (baseDurationMs <= 0) return 0
        if (reducedMotion || durationScale <= 0.01f) return 0
        val clampedScale = durationScale.coerceIn(0.25f, 2.0f)
        return (baseDurationMs * clampedScale).roundToInt().coerceAtLeast(1)
    }

    fun lerp(start: Float, end: Float, fraction: Float): Float {
        val t = fraction.coerceIn(0f, 1f)
        return start + (end - start) * t
    }

    fun computeStaggerDelayMs(index: Int, reducedMotion: Boolean): Int {
        if (reducedMotion || index <= 0) return 0
        return index.coerceAtMost(MAX_STAGGER_ITEMS) * STAGGER_STEP_MS
    }

    /**
     * Computes normalized [0..1] 4-vertex polygons for both the left and right halves of the
     * Play/Pause glyph at morph progress [progress] in [0f = Play triangle, 1f = Pause bars].
     */
    fun computePlayPausePolygons(progress: Float): Pair<FloatArray, FloatArray> {
        val p = progress.coerceIn(0f, 1f)
        val playLeft = floatArrayOf(
            0.24f, 0.15f,
            0.56f, 0.325f,
            0.56f, 0.675f,
            0.24f, 0.85f
        )
        val pauseLeft = floatArrayOf(
            0.22f, 0.16f,
            0.41f, 0.16f,
            0.41f, 0.84f,
            0.22f, 0.84f
        )

        val playRight = floatArrayOf(
            0.555f, 0.322f,
            0.88f,  0.50f,
            0.88f,  0.50f,
            0.555f, 0.678f
        )
        val pauseRight = floatArrayOf(
            0.59f, 0.16f,
            0.78f, 0.16f,
            0.78f, 0.84f,
            0.59f, 0.84f
        )

        val leftOut = FloatArray(8) { idx -> lerp(playLeft[idx], pauseLeft[idx], p) }
        val rightOut = FloatArray(8) { idx -> lerp(playRight[idx], pauseRight[idx], p) }
        return leftOut to rightOut
    }
}

object MotionDurations {
    const val MICRO = 110
    const val FAST = 180
    const val PLAY_PAUSE_MORPH = 220
    const val STANDARD = 260
    const val NAV_POP_EXIT = 260
    const val NAV_PUSH_ENTER = 320
    const val ARTWORK_MORPH = 340
    const val PLAYER_EXPAND = 380
    const val PLAYER_COLLAPSE = 320
    const val MODAL_ENTER = 300
    const val MODAL_EXIT = 220
    const val DIALOG_ENTER = 240
    const val COLOR_TRANSITION = 260
}

object MotionEasings {
    val EmphasizedDecelerate: Easing = CubicBezierEasing(0.05f, 0.70f, 0.10f, 1.00f)
    val EmphasizedAccelerate: Easing = CubicBezierEasing(0.30f, 0.00f, 0.80f, 0.15f)
    val Standard: Easing = CubicBezierEasing(0.20f, 0.00f, 0.00f, 1.00f)
    val SmoothOut: Easing = CubicBezierEasing(0.22f, 1.00f, 0.36f, 1.00f)
}

object MotionSprings {
    fun <T> tactilePress(): FiniteAnimationSpec<T> = spring(
        dampingRatio = Spring.DampingRatioNoBouncy,
        stiffness = Spring.StiffnessMedium
    )

    fun <T> refinedToggle(): FiniteAnimationSpec<T> = spring(
        dampingRatio = 0.82f,
        stiffness = Spring.StiffnessMediumLow
    )

    fun <T> sharedBounds(): FiniteAnimationSpec<T> = spring(
        dampingRatio = 0.90f,
        stiffness = Spring.StiffnessMediumLow
    )
}

@Immutable
data class MotionSettings(
    val reducedMotion: Boolean = false,
    val animatorDurationScale: Float = 1f
) {
    fun duration(baseMs: Int): Int =
        MotionMath.resolveEffectiveDurationMs(baseMs, reducedMotion, animatorDurationScale)

    fun <T> tweenSpec(
        baseMs: Int,
        easing: Easing = MotionEasings.Standard,
        delayMs: Int = 0
    ): FiniteAnimationSpec<T> {
        val eff = duration(baseMs)
        return if (eff == 0) snap()
        else TweenSpec(
            durationMillis = eff,
            delay = if (reducedMotion) 0 else delayMs,
            easing = easing
        )
    }

    fun <T> tactileSpec(): FiniteAnimationSpec<T> =
        if (reducedMotion) snap() else MotionSprings.tactilePress()

    fun <T> toggleSpec(): FiniteAnimationSpec<T> =
        if (reducedMotion) snap() else MotionSprings.refinedToggle()

    fun <T> colorSpec(baseMs: Int = MotionDurations.COLOR_TRANSITION): FiniteAnimationSpec<T> =
        if (reducedMotion) snap() else tween(duration(baseMs), easing = MotionEasings.Standard)
}

val LocalMotionSettings = staticCompositionLocalOf { MotionSettings() }

fun readSystemMotionSettings(context: Context): MotionSettings {
    val scale = runCatching {
        Settings.Global.getFloat(
            context.contentResolver,
            Settings.Global.ANIMATOR_DURATION_SCALE,
            1f
        )
    }.getOrDefault(1f)
    return MotionSettings(
        reducedMotion = scale <= 0.01f,
        animatorDurationScale = scale.coerceIn(0f, 2f)
    )
}

@Composable
fun ProvideMotionSettings(
    overrideSettings: MotionSettings? = null,
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    val settings = overrideSettings ?: remember(context) { readSystemMotionSettings(context) }
    CompositionLocalProvider(LocalMotionSettings provides settings, content = content)
}
