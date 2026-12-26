package com.offline.musicplayer.ui.motion

import android.content.Context
import android.provider.Settings
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalContext
import kotlin.math.abs

object MotionSpecs {
    const val MICRO_MS = 160
    const val BUTTON_MS = 200
    const val TOGGLE_MS = 240
    const val CARD_MS = 320
    const val SCREEN_MS = 360
    const val PLAYER_SHEET_MS = 400
    const val REDUCED_MS = 110

    const val DEFAULT_CAMERA_DISTANCE_DP = 14f

    val EmphasizedDecelerate = CubicBezierEasing(0.05f, 0.70f, 0.10f, 1.00f)
    val EmphasizedAccelerate = CubicBezierEasing(0.30f, 0.00f, 0.80f, 0.15f)
    val StandardFluid = CubicBezierEasing(0.20f, 0.00f, 0.00f, 1.00f)

    // Preallocated immutable spring specs so modifiers never allocate new SpringSpec objects on recomposition
    private val TactileSpringSpec: FiniteAnimationSpec<Float> = spring(dampingRatio = 0.62f, stiffness = 560f)
    private val ToggleSpringSpec: FiniteAnimationSpec<Float> = spring(dampingRatio = 0.68f, stiffness = 460f)
    private val CardSpringSpec: FiniteAnimationSpec<Float> = spring(dampingRatio = 0.76f, stiffness = 360f)
    private val ArtworkSpringSpec: FiniteAnimationSpec<Float> = spring(dampingRatio = 0.78f, stiffness = 300f)
    private val SubtleBounceSpringSpec: FiniteAnimationSpec<Float> =
        spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = 420f)
    private val ReducedTweenFloatSpec: FiniteAnimationSpec<Float> = tween(REDUCED_MS)

    fun tactileFloatSpring(reducedMotion: Boolean = false): FiniteAnimationSpec<Float> =
        if (reducedMotion) ReducedTweenFloatSpec else TactileSpringSpec

    fun toggleFloatSpring(reducedMotion: Boolean = false): FiniteAnimationSpec<Float> =
        if (reducedMotion) ReducedTweenFloatSpec else ToggleSpringSpec

    fun cardFloatSpring(reducedMotion: Boolean = false): FiniteAnimationSpec<Float> =
        if (reducedMotion) ReducedTweenFloatSpec else CardSpringSpec

    fun artworkFloatSpring(reducedMotion: Boolean = false): FiniteAnimationSpec<Float> =
        if (reducedMotion) ReducedTweenFloatSpec else ArtworkSpringSpec

    fun subtleBounceFloatSpring(reducedMotion: Boolean = false): FiniteAnimationSpec<Float> =
        if (reducedMotion) ReducedTweenFloatSpec else SubtleBounceSpringSpec

    fun <T> tactileSpring(reducedMotion: Boolean = false): FiniteAnimationSpec<T> =
        if (reducedMotion) tween(REDUCED_MS)
        else spring(dampingRatio = 0.62f, stiffness = 560f)

    fun <T> toggleSpring(reducedMotion: Boolean = false): FiniteAnimationSpec<T> =
        if (reducedMotion) tween(REDUCED_MS)
        else spring(dampingRatio = 0.68f, stiffness = 460f)

    fun <T> cardSpring(reducedMotion: Boolean = false): FiniteAnimationSpec<T> =
        if (reducedMotion) tween(REDUCED_MS)
        else spring(dampingRatio = 0.76f, stiffness = 360f)

    fun <T> artworkSpring(reducedMotion: Boolean = false): FiniteAnimationSpec<T> =
        if (reducedMotion) tween(REDUCED_MS)
        else spring(dampingRatio = 0.78f, stiffness = 300f)

    fun <T> subtleBounceSpring(reducedMotion: Boolean = false): FiniteAnimationSpec<T> =
        if (reducedMotion) tween(REDUCED_MS)
        else spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = 420f)
}

/**
 * Bounded LRU registry preventing entrance animations from replaying repeatedly during
 * scrolling or recomposition within a session.
 */
object MotionEntranceRegistry {
    private const val MAX_KEYS = 128
    private val lock = Any()
    private val seen = object : LinkedHashMap<Any, Boolean>(MAX_KEYS, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Any, Boolean>?): Boolean {
            return size > MAX_KEYS
        }
    }

    fun hasEntered(key: Any): Boolean = synchronized(lock) { seen.containsKey(key) }

    fun markEntered(key: Any) {
        synchronized(lock) { seen[key] = true }
    }

    fun clear() {
        synchronized(lock) { seen.clear() }
    }
}

object Motion3DMath {

    @Immutable
    data class Tilt3D(
        val rotationX: Float,
        val rotationY: Float,
        val scale: Float
    )

    @Immutable
    data class CoverFlowTransform(
        val rotationY: Float,
        val scale: Float,
        val alpha: Float,
        val translationXFraction: Float,
        val innerParallaxFraction: Float,
        val elevationDp: Float
    )

    @Immutable
    data class PredictiveBackTransform(
        val scale: Float,
        val rotationY: Float,
        val translationXFraction: Float,
        val cornerRadiusDp: Float,
        val alpha: Float,
        val shadowElevationDp: Float
    )

    @Immutable
    data class ScrollHeaderParallax(
        val scale: Float,
        val rotationX: Float,
        val alpha: Float,
        val translationYDp: Float
    )

    @Immutable
    data class BackgroundRecession(
        val scale: Float,
        val rotationY: Float,
        val alpha: Float
    )

    // --- Zero-allocation scalar helpers for hot 120Hz graphicsLayer{} lambdas ---

    fun pressRotationX(normY: Float, factor: Float, maxAngleDeg: Float, reducedMotion: Boolean): Float =
        if (reducedMotion || factor <= 0.0001f) 0f
        else (-normY.coerceIn(-1f, 1f) * maxAngleDeg).coerceIn(-maxAngleDeg, maxAngleDeg) * factor

    fun pressRotationY(normX: Float, factor: Float, maxAngleDeg: Float, reducedMotion: Boolean): Float =
        if (reducedMotion || factor <= 0.0001f) 0f
        else (normX.coerceIn(-1f, 1f) * maxAngleDeg).coerceIn(-maxAngleDeg, maxAngleDeg) * factor

    fun pressScale(factor: Float, pressedScale: Float, reducedMotion: Boolean): Float {
        if (factor <= 0.0001f) return 1f
        val target = if (reducedMotion) 0.985f else pressedScale.coerceIn(0.88f, 1f)
        return 1f + (target - 1f) * factor
    }

    fun coverFlowScale(signedPageOffset: Float, reducedMotion: Boolean): Float {
        val focus = 1f - abs(signedPageOffset.coerceIn(-1.5f, 1.5f)).coerceIn(0f, 1f)
        return if (reducedMotion) 0.94f + 0.06f * focus else 0.88f + 0.12f * focus
    }

    fun coverFlowAlpha(signedPageOffset: Float): Float {
        val focus = 1f - abs(signedPageOffset.coerceIn(-1.5f, 1.5f)).coerceIn(0f, 1f)
        return 0.68f + 0.32f * focus
    }

    fun coverFlowRotationY(signedPageOffset: Float, reducedMotion: Boolean): Float =
        if (reducedMotion) 0f else (signedPageOffset.coerceIn(-1.5f, 1.5f) * 14f).coerceIn(-18f, 18f)

    fun coverFlowTxFraction(signedPageOffset: Float, reducedMotion: Boolean): Float =
        if (reducedMotion) 0f else signedPageOffset.coerceIn(-1.5f, 1.5f) * 0.04f

    fun coverFlowInnerParallax(signedPageOffset: Float, reducedMotion: Boolean): Float =
        if (reducedMotion) 0f else -signedPageOffset.coerceIn(-1.5f, 1.5f) * 0.08f

    fun coverFlowElevationDp(signedPageOffset: Float): Float {
        val focus = 1f - abs(signedPageOffset.coerceIn(-1.5f, 1.5f)).coerceIn(0f, 1f)
        return 2f + 14f * focus
    }

    fun predictiveBackScale(progress: Float, reducedMotion: Boolean): Float {
        val p = progress.coerceIn(0f, 1f)
        return if (p <= 0.0001f) 1f else if (reducedMotion) 1f - 0.04f * p else 1f - 0.11f * p
    }

    fun predictiveBackRotationY(progress: Float, swipeFromLeftEdge: Boolean, reducedMotion: Boolean): Float {
        val p = progress.coerceIn(0f, 1f)
        if (p <= 0.0001f || reducedMotion) return 0f
        return (if (swipeFromLeftEdge) 1f else -1f) * 8.5f * p
    }

    fun predictiveBackTxFraction(progress: Float, swipeFromLeftEdge: Boolean, reducedMotion: Boolean): Float {
        val p = progress.coerceIn(0f, 1f)
        if (p <= 0.0001f) return 0f
        val dir = if (swipeFromLeftEdge) 1f else -1f
        return dir * (if (reducedMotion) 0.04f else 0.09f) * p
    }

    fun predictiveBackCornerDp(progress: Float, reducedMotion: Boolean): Float {
        val p = progress.coerceIn(0f, 1f)
        return if (p <= 0.0001f) 0f else (if (reducedMotion) 16f else 28f) * p
    }

    fun predictiveBackAlpha(progress: Float, reducedMotion: Boolean): Float {
        val p = progress.coerceIn(0f, 1f)
        return if (p <= 0.0001f) 1f else 1f - (if (reducedMotion) 0.15f else 0.08f) * p
    }

    fun predictiveBackShadowDp(progress: Float, reducedMotion: Boolean): Float {
        val p = progress.coerceIn(0f, 1f)
        return if (p <= 0.0001f) 0f else (if (reducedMotion) 6f else 18f) * p
    }

    fun scrollHeaderScale(collapseFraction: Float, reducedMotion: Boolean): Float {
        val f = collapseFraction.coerceIn(0f, 1f)
        return 1f - (if (reducedMotion) 0.03f else 0.08f) * f
    }

    fun scrollHeaderRotationX(collapseFraction: Float, reducedMotion: Boolean): Float =
        if (reducedMotion) 0f else -9f * collapseFraction.coerceIn(0f, 1f)

    fun scrollHeaderAlpha(collapseFraction: Float, reducedMotion: Boolean): Float {
        val f = collapseFraction.coerceIn(0f, 1f)
        return 1f - (if (reducedMotion) 0.25f else 0.28f) * f
    }

    fun scrollHeaderTyDp(collapseFraction: Float, reducedMotion: Boolean): Float =
        if (reducedMotion) 0f else -10f * collapseFraction.coerceIn(0f, 1f)

    // --- Structured compute*() helpers (backed by identical scalar equations) ---

    fun computePressTilt(
        normX: Float,
        normY: Float,
        pressed: Boolean,
        maxAngleDeg: Float = 6.5f,
        pressedScale: Float = 0.965f,
        reducedMotion: Boolean = false
    ): Tilt3D {
        val f = if (pressed) 1f else 0f
        return Tilt3D(
            rotationX = pressRotationX(normY, f, maxAngleDeg, reducedMotion),
            rotationY = pressRotationY(normX, f, maxAngleDeg, reducedMotion),
            scale = pressScale(f, pressedScale, reducedMotion)
        )
    }

    fun computeCoverFlowTransform(
        signedPageOffset: Float,
        reducedMotion: Boolean = false
    ): CoverFlowTransform = CoverFlowTransform(
        rotationY = coverFlowRotationY(signedPageOffset, reducedMotion),
        scale = coverFlowScale(signedPageOffset, reducedMotion),
        alpha = coverFlowAlpha(signedPageOffset),
        translationXFraction = coverFlowTxFraction(signedPageOffset, reducedMotion),
        innerParallaxFraction = coverFlowInnerParallax(signedPageOffset, reducedMotion),
        elevationDp = coverFlowElevationDp(signedPageOffset)
    )

    fun computePredictiveBackTransform(
        progress: Float,
        swipeFromLeftEdge: Boolean,
        reducedMotion: Boolean = false
    ): PredictiveBackTransform = PredictiveBackTransform(
        scale = predictiveBackScale(progress, reducedMotion),
        rotationY = predictiveBackRotationY(progress, swipeFromLeftEdge, reducedMotion),
        translationXFraction = predictiveBackTxFraction(progress, swipeFromLeftEdge, reducedMotion),
        cornerRadiusDp = predictiveBackCornerDp(progress, reducedMotion),
        alpha = predictiveBackAlpha(progress, reducedMotion),
        shadowElevationDp = predictiveBackShadowDp(progress, reducedMotion)
    )

    fun computeScrollHeaderParallax(
        collapseFraction: Float,
        reducedMotion: Boolean = false
    ): ScrollHeaderParallax = ScrollHeaderParallax(
        scale = scrollHeaderScale(collapseFraction, reducedMotion),
        rotationX = scrollHeaderRotationX(collapseFraction, reducedMotion),
        alpha = scrollHeaderAlpha(collapseFraction, reducedMotion),
        translationYDp = scrollHeaderTyDp(collapseFraction, reducedMotion)
    )

    fun computeBackgroundRecession(
        isReceded: Boolean,
        reducedMotion: Boolean = false
    ): BackgroundRecession {
        if (!isReceded) return BackgroundRecession(scale = 1f, rotationY = 0f, alpha = 1f)
        if (reducedMotion) return BackgroundRecession(scale = 0.98f, rotationY = 0f, alpha = 0.92f)
        return BackgroundRecession(scale = 0.945f, rotationY = -3.2f, alpha = 0.86f)
    }
}

val LocalReducedMotion = staticCompositionLocalOf { false }

fun isSystemReducedMotionEnabled(context: Context): Boolean {
    return try {
        val scale = Settings.Global.getFloat(
            context.contentResolver,
            Settings.Global.ANIMATOR_DURATION_SCALE,
            1f
        )
        scale <= 0.01f
    } catch (_: Exception) {
        false
    }
}

@Composable
fun ProvideMotionConfig(
    forceReducedMotion: Boolean? = null,
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    val reduced = forceReducedMotion ?: remember(context) { isSystemReducedMotionEnabled(context) }
    CompositionLocalProvider(LocalReducedMotion provides reduced) {
        content()
    }
}
