package com.offline.musicplayer.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Pure-Kotlin geometry math for the 270-degree circular rotary dial (135 deg = 0%, 405 deg = 100%).
 */
object CircularKnobMath {
    const val START_ANGLE_DEG = 135f
    const val SWEEP_ANGLE_DEG = 270f

    fun valueToSweepDegrees(value: Float): Float =
        value.coerceIn(0f, 1f) * SWEEP_ANGLE_DEG

    fun valueToPointerAngleDeg(value: Float): Float =
        START_ANGLE_DEG + valueToSweepDegrees(value)

    /**
     * Converts a touch position (dx, dy) relative to knob center into a normalized [0f..1f] value
     * along the 270-degree sweep, snapping cleanly to 0% or 100% inside the bottom dead zone.
     */
    fun pointToNormalizedValue(dx: Float, dy: Float): Float {
        // Screen coordinates: +x right (0 deg), +y down (90 deg), -x left (180 deg), -y up (270 deg)
        val rawDeg = (atan2(dy.toDouble(), dx.toDouble()) * 180.0 / PI).toFloat()
        val angleDeg = ((rawDeg % 360f) + 360f) % 360f
        // Shift so START_ANGLE_DEG (135 deg, bottom-left) maps to 0 deg
        val shifted = ((angleDeg - START_ANGLE_DEG) % 360f + 360f) % 360f
        return when {
            shifted <= SWEEP_ANGLE_DEG -> (shifted / SWEEP_ANGLE_DEG).coerceIn(0f, 1f)
            // Bottom 90-degree dead zone (shifted in 270..360): snap to nearest endpoint
            shifted < 315f -> 1f
            else -> 0f
        }
    }

    fun formatPercent(value: Float): String = "${(value.coerceIn(0f, 1f) * 100f).roundToInt()}%"
}

/**
 * Premium circular rotary dial control for V31 Spatial Audio DSP parameters.
 *
 * Supports:
 * - Direct circular rotation around the dial perimeter
 * - Vertical fine-drag when touching near the center
 * - Smooth visual sweep animation & immediate DSP callbacks
 * - Subtle haptic tick feedback on every 5% detent
 * - Full TalkBack / Compose accessibility (`progressBarRangeInfo` + `setProgress`)
 */
@Composable
fun CircularRotaryKnob(
    label: String,
    subtitle: String,
    value: Float,
    enabled: Boolean,
    testTag: String,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    knobSize: Dp = 128.dp
) {
    val clampedValue = value.coerceIn(0f, 1f)
    val percentText = CircularKnobMath.formatPercent(clampedValue)
    val haptic = LocalHapticFeedback.current
    val latestValue by rememberUpdatedState(clampedValue)
    val latestEnabled by rememberUpdatedState(enabled)
    val latestOnValueChange by rememberUpdatedState(onValueChange)

    var lastHapticNotch by remember { mutableIntStateOf((clampedValue * 20f).roundToInt()) }

    val animatedValue by animateFloatAsState(
        targetValue = clampedValue,
        animationSpec = tween(durationMillis = 75),
        label = "${testTag}_sweep"
    )

    val primaryAccent = MaterialTheme.colorScheme.primary
    val purpleAccent = Color(0xFF7C4DFF)
    val indigoAccent = Color(0xFF536DFE)
    val trackColor = MaterialTheme.colorScheme.onSurface.copy(alpha = if (enabled) 0.14f else 0.07f)
    val dialSurfaceColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = if (enabled) 0.92f else 0.45f)
    val dialRingColor = if (enabled) {
        primaryAccent.copy(alpha = 0.28f)
    } else {
        MaterialTheme.colorScheme.outline.copy(alpha = 0.16f)
    }
    val inactiveTickColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = if (enabled) 0.30f else 0.12f)
    val activeIndicatorColor = if (enabled) primaryAccent else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.38f)

    fun emitValue(nextRaw: Float) {
        val next = nextRaw.coerceIn(0f, 1f)
        val notch = (next * 20f).roundToInt() // 5% haptic detents
        if (notch != lastHapticNotch) {
            lastHapticNotch = notch
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        }
        latestOnValueChange(next)
    }

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
        modifier = modifier.padding(vertical = 4.dp)
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(knobSize)
                .semantics(mergeDescendants = true) {
                    contentDescription = "$label rotary control"
                    stateDescription = percentText
                    // Role.ValuePicker needs Compose UI 1.8+; this project uses BOM 2024.12.01 (UI 1.7.x)
                    progressBarRangeInfo = ProgressBarRangeInfo(
                        current = clampedValue,
                        range = 0f..1f
                    )
                    if (!enabled) {
                        disabled()
                    } else {
                        setProgress { target ->
                            emitValue(target)
                            true
                        }
                    }
                }
                .pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        if (!latestEnabled) return@awaitEachGesture

                        val centerX = size.width / 2f
                        val centerY = size.height / 2f
                        val minTouchRadius = size.width * 0.16f

                        var dragStartY = down.position.y
                        var dragStartValue = latestValue
                        val initialDist = hypot(down.position.x - centerX, down.position.y - centerY)
                        val useRadial = initialDist >= minTouchRadius

                        if (useRadial) {
                            down.consume()
                            emitValue(
                                CircularKnobMath.pointToNormalizedValue(
                                    down.position.x - centerX,
                                    down.position.y - centerY
                                )
                            )
                        }

                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull() ?: break
                            if (!change.pressed) break
                            if (!latestEnabled) break

                            change.consume()
                            val pos = change.position
                            val dist = hypot(pos.x - centerX, pos.y - centerY)
                            if (useRadial && dist >= minTouchRadius * 0.7f) {
                                emitValue(
                                    CircularKnobMath.pointToNormalizedValue(
                                        pos.x - centerX,
                                        pos.y - centerY
                                    )
                                )
                                dragStartY = pos.y
                                dragStartValue = latestValue
                            } else {
                                // Smooth vertical drag fallback near center
                                val deltaY = dragStartY - pos.y
                                val sensitivityPx = size.height.coerceAtLeast(120) * 1.15f
                                emitValue(dragStartValue + deltaY / sensitivityPx)
                            }
                        }
                    }
                }
                .testTag(testTag)
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val strokePx = 9.dp.toPx()
                val outerPad = strokePx * 1.15f
                val arcSize = Size(size.width - outerPad * 2f, size.height - outerPad * 2f)
                val arcTopLeft = Offset(outerPad, outerPad)
                val center = Offset(size.width / 2f, size.height / 2f)
                val outerRadius = size.minDimension / 2f

                // 11 subtle perimeter tick notches (0%, 10%, ..., 100%)
                val tickCount = 11
                for (i in 0 until tickCount) {
                    val frac = i / (tickCount - 1).toFloat()
                    val deg = CircularKnobMath.valueToPointerAngleDeg(frac)
                    val rad = deg * PI.toFloat() / 180f
                    val isLit = enabled && frac <= animatedValue + 0.01f
                    val innerR = outerRadius - 3.dp.toPx()
                    val outerR = outerRadius
                    drawLine(
                        color = if (isLit) primaryAccent else inactiveTickColor,
                        start = Offset(center.x + cos(rad) * innerR, center.y + sin(rad) * innerR),
                        end = Offset(center.x + cos(rad) * outerR, center.y + sin(rad) * outerR),
                        strokeWidth = if (i % 5 == 0) 2.2.dp.toPx() else 1.4.dp.toPx(),
                        cap = StrokeCap.Round
                    )
                }

                // Background track arc (270 degrees)
                drawArc(
                    color = trackColor,
                    startAngle = CircularKnobMath.START_ANGLE_DEG,
                    sweepAngle = CircularKnobMath.SWEEP_ANGLE_DEG,
                    useCenter = false,
                    topLeft = arcTopLeft,
                    size = arcSize,
                    style = Stroke(width = strokePx, cap = StrokeCap.Round)
                )

                // Active purple/blue gradient progress arc
                val activeSweep = CircularKnobMath.valueToSweepDegrees(animatedValue)
                if (activeSweep > 0.5f) {
                    val activeBrush = if (enabled) {
                        Brush.sweepGradient(
                            colorStops = arrayOf(
                                0.0f to indigoAccent,
                                0.35f to primaryAccent,
                                0.70f to purpleAccent,
                                1.0f to indigoAccent
                            ),
                            center = center
                        )
                    } else {
                        Brush.linearGradient(
                            colors = listOf(
                                primaryAccent.copy(alpha = 0.35f),
                                purpleAccent.copy(alpha = 0.35f)
                            )
                        )
                    }
                    drawArc(
                        brush = activeBrush,
                        startAngle = CircularKnobMath.START_ANGLE_DEG,
                        sweepAngle = activeSweep,
                        useCenter = false,
                        topLeft = arcTopLeft,
                        size = arcSize,
                        style = Stroke(width = strokePx, cap = StrokeCap.Round)
                    )
                }

                // Inner rotary dial cap
                val dialRadius = (arcSize.minDimension / 2f) - strokePx * 1.15f
                drawCircle(
                    color = dialSurfaceColor,
                    radius = dialRadius,
                    center = center
                )
                drawCircle(
                    color = dialRingColor,
                    radius = dialRadius,
                    center = center,
                    style = Stroke(width = 1.5.dp.toPx())
                )

                // Pointer marker on inner dial showing exact rotational position
                val pointerRad = CircularKnobMath.valueToPointerAngleDeg(animatedValue) * PI.toFloat() / 180f
                val markerRadius = dialRadius - 9.dp.toPx()
                val markerPos = Offset(
                    x = center.x + cos(pointerRad) * markerRadius,
                    y = center.y + sin(pointerRad) * markerRadius
                )
                drawCircle(
                    color = activeIndicatorColor,
                    radius = 4.dp.toPx(),
                    center = markerPos
                )
            }

            // Center numeric percentage readout
            Text(
                text = percentText,
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                color = if (enabled) MaterialTheme.colorScheme.onSurface
                else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                modifier = Modifier.testTag("${testTag}_value")
            )
        }

        Spacer(modifier = Modifier.height(6.dp))

        Text(
            text = label,
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
            color = if (enabled) MaterialTheme.colorScheme.onSurface
            else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f),
            textAlign = TextAlign.Center
        )

        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = if (enabled) 0.9f else 0.5f),
            textAlign = TextAlign.Center
        )
    }
}
