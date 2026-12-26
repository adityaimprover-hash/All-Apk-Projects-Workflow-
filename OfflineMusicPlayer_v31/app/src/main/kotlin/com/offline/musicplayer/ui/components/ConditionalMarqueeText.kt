package com.offline.musicplayer.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.BasicText
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.takeOrElse
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsPropertyKey
import androidx.compose.ui.semantics.SemanticsPropertyReceiver
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.offline.musicplayer.ui.motion.LocalMotionSettings
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlin.math.ceil
import kotlin.math.roundToInt

val MarqueeActiveKey = SemanticsPropertyKey<Boolean>("MarqueeActive")
var SemanticsPropertyReceiver.marqueeActive by MarqueeActiveKey

val MarqueeOffsetPxKey = SemanticsPropertyKey<Float>("MarqueeOffsetPx")
var SemanticsPropertyReceiver.marqueeOffsetPx by MarqueeOffsetPxKey

/**
 * Pure calculation helpers for [ConditionalMarqueeText] to ensure deterministic
 * overflow detection, seamless loop stride, and constant scrolling speed.
 */
object MarqueeMath {
    fun shouldScroll(textWidthPx: Int, availableWidthPx: Int): Boolean {
        return availableWidthPx > 0 && textWidthPx > availableWidthPx
    }

    fun cycleDistancePx(textWidthPx: Int, gapPx: Int): Float {
        if (textWidthPx <= 0) return 0f
        return (textWidthPx + gapPx.coerceAtLeast(0)).toFloat()
    }

    fun durationMillis(distancePx: Float, velocityPxPerSec: Float): Int {
        if (distancePx <= 0f || velocityPxPerSec <= 0f) return 0
        return ((distancePx / velocityPxPerSec) * 1000f).roundToInt().coerceAtLeast(1)
    }
}

/**
 * Single-line text that automatically measures its intrinsic width against the available
 * container width:
 * - Renders as lightweight static text when it fits completely.
 * - Continuously scrolls left in a seamless dual-copy loop (with [gap] spacing) when it overflows.
 * - Preserves [TextStyle.brush] (e.g., linear gradients) on both static and scrolling text copies.
 * - Cancels and resets cleanly whenever [resetKey] or [text] changes.
 * - Pauses automatically when the screen lifecycle is not RESUMED and resumes smoothly on return.
 */
@Composable
fun ConditionalMarqueeText(
    text: String,
    resetKey: Any,
    modifier: Modifier = Modifier,
    style: TextStyle = LocalTextStyle.current,
    color: Color = Color.Unspecified,
    gap: Dp = 48.dp,
    velocityDpPerSecond: Dp = 36.dp,
    initialDelayMillis: Long = 800L
) {
    val density = LocalDensity.current
    val textMeasurer = rememberTextMeasurer()
    val mergedStyle = LocalTextStyle.current.merge(style)
    val hasBrush = mergedStyle.brush != null
    val resolvedColor = if (hasBrush) {
        Color.Unspecified
    } else {
        color.takeOrElse {
            mergedStyle.color.takeOrElse { LocalContentColor.current }
        }
    }

    // Measure text width using layout-relevant typography metrics only so dynamic colour/brush
    // updates (e.g. artwork palette resolution) never force re-measurement or interrupt scrolling.
    val measureStyle = remember(
        mergedStyle.fontSize,
        mergedStyle.fontWeight,
        mergedStyle.fontStyle,
        mergedStyle.fontFamily,
        mergedStyle.letterSpacing,
        mergedStyle.lineHeight
    ) {
        TextStyle(
            fontSize = mergedStyle.fontSize,
            fontWeight = mergedStyle.fontWeight,
            fontStyle = mergedStyle.fontStyle,
            fontFamily = mergedStyle.fontFamily,
            letterSpacing = mergedStyle.letterSpacing,
            lineHeight = mergedStyle.lineHeight
        )
    }

    val measuredInitialWidthPx = remember(text, measureStyle, density) {
        textMeasurer.measure(
            text = AnnotatedString(text),
            style = measureStyle,
            maxLines = 1,
            softWrap = false
        ).size.width
    }

    var actualTextWidthPx by remember(text, measureStyle, density) {
        mutableIntStateOf(measuredInitialWidthPx)
    }

    val availableWidthRef = remember { IntArray(1) }
    val offsetPx = remember(resetKey, text) { Animatable(0f) }

    val lifecycleOwner = LocalLifecycleOwner.current
    var isLifecycleResumed by remember(lifecycleOwner) {
        mutableStateOf(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> isLifecycleResumed = true
                Lifecycle.Event.ON_PAUSE,
                Lifecycle.Event.ON_STOP -> isLifecycleResumed = false
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    val reducedMotion = LocalMotionSettings.current.reducedMotion

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .semantics {
                marqueeActive = !reducedMotion && MarqueeMath.shouldScroll(actualTextWidthPx, availableWidthRef[0])
                marqueeOffsetPx = offsetPx.value
            }
    ) {
        val availableWidthPx = constraints.maxWidth
        availableWidthRef[0] = availableWidthPx

        // Reduced motion: keep the text static and ellipsised instead of scrolling it continuously.
        val shouldScroll = !reducedMotion && MarqueeMath.shouldScroll(actualTextWidthPx, availableWidthPx)
        val gapPxInt = remember(gap, density) { ceil(with(density) { gap.toPx() }).toInt() }
        val cycleDistancePx = MarqueeMath.cycleDistancePx(actualTextWidthPx, gapPxInt)
        val velocityPxPerSec = remember(velocityDpPerSecond, density) {
            with(density) { velocityDpPerSecond.toPx() }.coerceAtLeast(1f)
        }

        LaunchedEffect(resetKey, text, shouldScroll, cycleDistancePx, isLifecycleResumed) {
            if (!shouldScroll || cycleDistancePx <= 0f) {
                offsetPx.snapTo(0f)
                return@LaunchedEffect
            }
            if (!isLifecycleResumed) {
                return@LaunchedEffect
            }

            if (offsetPx.value == 0f && initialDelayMillis > 0L) {
                delay(initialDelayMillis)
            }

            while (isActive) {
                val current = offsetPx.value.coerceIn(0f, cycleDistancePx)
                val remaining = (cycleDistancePx - current).coerceAtLeast(0f)
                val durationMs = MarqueeMath.durationMillis(remaining, velocityPxPerSec)
                if (durationMs > 0) {
                    offsetPx.animateTo(
                        targetValue = cycleDistancePx,
                        animationSpec = tween(
                            durationMillis = durationMs,
                            easing = LinearEasing
                        )
                    )
                }
                // Copy 2 now aligns at x = 0; snapping back to 0f is visually seamless.
                offsetPx.snapTo(0f)
            }
        }

        if (!shouldScroll) {
            MarqueeTextGlyph(
                text = text,
                style = mergedStyle,
                color = resolvedColor,
                hasBrush = hasBrush,
                overflow = TextOverflow.Ellipsis
            )
        } else {
            Layout(
                modifier = Modifier
                    .fillMaxWidth()
                    .clipToBounds(),
                content = {
                    MarqueeTextGlyph(
                        text = text,
                        style = mergedStyle,
                        color = resolvedColor,
                        hasBrush = hasBrush,
                        overflow = TextOverflow.Clip
                    )
                    MarqueeTextGlyph(
                        text = text,
                        style = mergedStyle,
                        color = resolvedColor,
                        hasBrush = hasBrush,
                        overflow = TextOverflow.Clip,
                        modifier = Modifier.clearAndSetSemantics {}
                    )
                }
            ) { measurables, layoutConstraints ->
                val unconstrained = layoutConstraints.copy(
                    minWidth = 0,
                    maxWidth = Constraints.Infinity
                )
                val first = measurables[0].measure(unconstrained)
                val second = measurables[1].measure(unconstrained)

                if (first.width != actualTextWidthPx && first.width > 0) {
                    actualTextWidthPx = first.width
                }

                val layoutWidth = layoutConstraints.maxWidth
                val layoutHeight = maxOf(first.height, second.height)
                val stridePx = first.width + gapPxInt

                layout(layoutWidth, layoutHeight) {
                    first.placeWithLayer(0, 0) {
                        translationX = -offsetPx.value
                    }
                    second.placeWithLayer(stridePx, 0) {
                        translationX = -offsetPx.value
                    }
                }
            }
        }
    }
}

@Composable
private fun MarqueeTextGlyph(
    text: String,
    style: TextStyle,
    color: Color,
    hasBrush: Boolean,
    overflow: TextOverflow,
    modifier: Modifier = Modifier
) {
    if (hasBrush) {
        // BasicText preserves TextStyle.brush directly without Material3 solid-color override.
        BasicText(
            text = text,
            style = style,
            maxLines = 1,
            softWrap = false,
            overflow = overflow,
            modifier = modifier
        )
    } else {
        Text(
            text = text,
            style = style,
            color = color,
            maxLines = 1,
            softWrap = false,
            overflow = overflow,
            modifier = modifier
        )
    }
}
