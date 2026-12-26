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

object Motion3DMath {

    data class Tilt3D(
        val rotationX: Float,
        val rotationY: Float,
        val scale: Float
    )

    data class CoverFlowTransform(
        val rotationY: Float,
        val scale: Float,
        val alpha: Float,
        val translationXFraction: Float,
        val innerParallaxFraction: Float,
        val elevationDp: Float
    )

    data class PredictiveBackTransform(
        val scale: Float,
        val rotationY: Float,
        val translationXFraction: Float,
        val cornerRadiusDp: Float,
        val alpha: Float,
        val shadowElevationDp: Float
    )

    data class ScrollHeaderParallax(
        val scale: Float,
        val rotationX: Float,
        val alpha: Float,
        val translationYDp: Float
    )

    data class BackgroundRecession(
        val scale: Float,
        val rotationY: Float,
        val alpha: Float
    )

    fun computePressTilt(
        normX: Float,
        normY: Float,
        pressed: Boolean,
        maxAngleDeg: Float = 6.5f,
        pressedScale: Float = 0.965f,
        reducedMotion: Boolean = false
    ): Tilt3D {
        if (!pressed) return Tilt3D(0f, 0f, 1f)
        if (reducedMotion) return Tilt3D(0f, 0f, 0.985f)
        val cx = normX.coerceIn(-1f, 1f)
        val cy = normY.coerceIn(-1f, 1f)
        return Tilt3D(
            rotationX = (-cy * maxAngleDeg).coerceIn(-maxAngleDeg, maxAngleDeg),
            rotationY = (cx * maxAngleDeg).coerceIn(-maxAngleDeg, maxAngleDeg),
            scale = pressedScale.coerceIn(0.88f, 1f)
        )
    }

    fun computeCoverFlowTransform(
        signedPageOffset: Float,
        reducedMotion: Boolean = false
    ): CoverFlowTransform {
        val clampedSigned = signedPageOffset.coerceIn(-1.5f, 1.5f)
        val absOffset = abs(clampedSigned).coerceIn(0f, 1f)
        val focus = 1f - absOffset

        val scale = 0.88f + 0.12f * focus
        val alpha = 0.68f + 0.32f * focus
        val elevation = 2f + 14f * focus

        if (reducedMotion) {
            return CoverFlowTransform(
                rotationY = 0f,
                scale = 0.94f + 0.06f * focus,
                alpha = alpha,
                translationXFraction = 0f,
                innerParallaxFraction = 0f,
                elevationDp = elevation
            )
        }

        val rotationY = (clampedSigned * 14f).coerceIn(-18f, 18f)
        val tx = clampedSigned * 0.04f
        val innerParallax = -clampedSigned * 0.08f
        return CoverFlowTransform(
            rotationY = rotationY,
            scale = scale,
            alpha = alpha,
            translationXFraction = tx,
            innerParallaxFraction = innerParallax,
            elevationDp = elevation
        )
    }

    fun computePredictiveBackTransform(
        progress: Float,
        swipeFromLeftEdge: Boolean,
        reducedMotion: Boolean = false
    ): PredictiveBackTransform {
        val p = progress.coerceIn(0f, 1f)
        if (p <= 0.0001f) {
            return PredictiveBackTransform(
                scale = 1f,
                rotationY = 0f,
                translationXFraction = 0f,
                cornerRadiusDp = 0f,
                alpha = 1f,
                shadowElevationDp = 0f
            )
        }
        val dir = if (swipeFromLeftEdge) 1f else -1f
        if (reducedMotion) {
            return PredictiveBackTransform(
                scale = 1f - 0.04f * p,
                rotationY = 0f,
                translationXFraction = dir * 0.04f * p,
                cornerRadiusDp = 16f * p,
                alpha = 1f - 0.15f * p,
                shadowElevationDp = 6f * p
            )
        }
        return PredictiveBackTransform(
            scale = 1f - 0.11f * p,
            rotationY = dir * 8.5f * p,
            translationXFraction = dir * 0.09f * p,
            cornerRadiusDp = 28f * p,
            alpha = 1f - 0.08f * p,
            shadowElevationDp = 18f * p
        )
    }

    /**
     * Computes scroll-linked 3D depth parallax for collection headers (`collapseFraction` in [0f, 1f]).
     */
    fun computeScrollHeaderParallax(
        collapseFraction: Float,
        reducedMotion: Boolean = false
    ): ScrollHeaderParallax {
        val f = collapseFraction.coerceIn(0f, 1f)
        if (reducedMotion) {
            return ScrollHeaderParallax(
                scale = 1f - 0.03f * f,
                rotationX = 0f,
                alpha = 1f - 0.25f * f,
                translationYDp = 0f
            )
        }
        return ScrollHeaderParallax(
            scale = 1f - 0.08f * f,
            rotationX = -9f * f,
            alpha = 1f - 0.28f * f,
            translationYDp = -10f * f
        )
    }

    /**
     * Computes coordinated Z-depth recession for an underlying screen when a child route is open.
     */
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
