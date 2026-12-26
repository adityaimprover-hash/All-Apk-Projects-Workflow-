package com.offline.musicplayer.ui.motion

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.SemanticsPropertyKey
import androidx.compose.ui.semantics.SemanticsPropertyReceiver
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import kotlinx.coroutines.launch
import java.io.File

val PlayPauseMorphProgressKey = SemanticsPropertyKey<Float>("PlayPauseMorphProgress")
var SemanticsPropertyReceiver.playPauseMorphProgress by PlayPauseMorphProgressKey

@Composable
fun MorphingPlayPauseIcon(
    isPlaying: Boolean,
    modifier: Modifier = Modifier,
    size: Dp = 28.dp,
    tint: Color = LocalContentColor.current
) {
    val motion = LocalMotionSettings.current
    val progress by animateFloatAsState(
        targetValue = if (isPlaying) 1f else 0f,
        animationSpec = motion.tweenSpec(
            baseMs = MotionDurations.PLAY_PAUSE_MORPH,
            easing = MotionEasings.EmphasizedDecelerate
        ),
        label = "play_pause_morph"
    )

    val leftPath = remember { Path() }
    val rightPath = remember { Path() }

    Canvas(
        modifier = modifier
            .size(size)
            .semantics {
                contentDescription = if (isPlaying) "Pause" else "Play"
                playPauseMorphProgress = progress
            }
    ) {
        val w = this.size.width
        val h = this.size.height
        val (leftPts, rightPts) = MotionMath.computePlayPausePolygons(progress)

        leftPath.reset()
        leftPath.moveTo(leftPts[0] * w, leftPts[1] * h)
        leftPath.lineTo(leftPts[2] * w, leftPts[3] * h)
        leftPath.lineTo(leftPts[4] * w, leftPts[5] * h)
        leftPath.lineTo(leftPts[6] * w, leftPts[7] * h)
        leftPath.close()

        rightPath.reset()
        rightPath.moveTo(rightPts[0] * w, rightPts[1] * h)
        rightPath.lineTo(rightPts[2] * w, rightPts[3] * h)
        rightPath.lineTo(rightPts[4] * w, rightPts[5] * h)
        rightPath.lineTo(rightPts[6] * w, rightPts[7] * h)
        rightPath.close()

        drawPath(path = leftPath, color = tint)
        drawPath(path = rightPath, color = tint)
    }
}

fun Modifier.pressableScale(
    interactionSource: InteractionSource,
    pressedScale: Float = 0.96f,
    pressedAlpha: Float = 0.92f,
    enabled: Boolean = true
): Modifier = composed {
    val motion = LocalMotionSettings.current
    val isPressed by interactionSource.collectIsPressedAsState()
    val targetScale = if (enabled && isPressed && !motion.reducedMotion) pressedScale else 1f
    val targetAlpha = if (enabled && isPressed) pressedAlpha else 1f

    val scale by animateFloatAsState(
        targetValue = targetScale,
        animationSpec = motion.tactileSpec(),
        label = "pressable_scale"
    )
    val alpha by animateFloatAsState(
        targetValue = targetAlpha,
        animationSpec = motion.tweenSpec(MotionDurations.MICRO),
        label = "pressable_alpha"
    )

    this.graphicsLayer {
        scaleX = scale
        scaleY = scale
        this.alpha = alpha
    }
}

@Composable
fun TactileIconButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    pressedScale: Float = 0.88f,
    nudgeDpX: Float = 0f,
    content: @Composable () -> Unit
) {
    val motion = LocalMotionSettings.current
    val interactionSource = remember { MutableInteractionSource() }
    val scope = rememberCoroutineScope()
    val nudgeOffset = remember { Animatable(0f) }

    IconButton(
        onClick = {
            if (nudgeDpX != 0f && !motion.reducedMotion) {
                scope.launch {
                    nudgeOffset.snapTo(0f)
                    nudgeOffset.animateTo(
                        targetValue = nudgeDpX,
                        animationSpec = tween(motion.duration(90), easing = MotionEasings.EmphasizedDecelerate)
                    )
                    nudgeOffset.animateTo(
                        targetValue = 0f,
                        animationSpec = motion.tactileSpec()
                    )
                }
            }
            onClick()
        },
        enabled = enabled,
        interactionSource = interactionSource,
        modifier = modifier
            .pressableScale(interactionSource = interactionSource, pressedScale = pressedScale, enabled = enabled)
            .graphicsLayer {
                translationX = nudgeOffset.value * density
            }
    ) {
        content()
    }
}

@Composable
fun MorphingArtwork(
    artworkKey: Any,
    artworkPath: String?,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    contentModifier: Modifier = Modifier.fillMaxSize(),
    contentScale: ContentScale = ContentScale.Crop,
    animate: Boolean = true,
    placeholder: @Composable () -> Unit
) {
    val motion = LocalMotionSettings.current
    val context = LocalContext.current
    val effectiveAnimate = animate && !motion.reducedMotion

    AnimatedContent(
        targetState = artworkKey to artworkPath,
        transitionSpec = {
            if (!effectiveAnimate) {
                fadeIn(tween(1)) togetherWith fadeOut(tween(1))
            } else {
                val dur = motion.duration(MotionDurations.ARTWORK_MORPH)
                (fadeIn(tween(dur, easing = MotionEasings.EmphasizedDecelerate)) +
                    scaleIn(
                        initialScale = 0.95f,
                        animationSpec = tween(dur, easing = MotionEasings.EmphasizedDecelerate)
                    )) togetherWith
                    (fadeOut(tween((dur * 0.8f).toInt().coerceAtLeast(1), easing = MotionEasings.Standard)) +
                        scaleOut(
                            targetScale = 1.03f,
                            animationSpec = tween(dur, easing = MotionEasings.Standard)
                        ))
            }.using(SizeTransform(clip = true))
        },
        contentKey = { it.first },
        label = "morphing_artwork",
        modifier = modifier
    ) { (_, targetPath) ->
        var loadFailed by remember(targetPath) { mutableStateOf(false) }
        if (!targetPath.isNullOrBlank() && !loadFailed) {
            val request = remember(context, targetPath) {
                ImageRequest.Builder(context)
                    .data(File(targetPath))
                    .memoryCacheKey(targetPath)
                    .placeholderMemoryCacheKey(targetPath)
                    .crossfade(false)
                    .build()
            }
            AsyncImage(
                model = request,
                contentDescription = contentDescription,
                contentScale = contentScale,
                onError = { loadFailed = true },
                modifier = contentModifier
            )
        } else {
            Box(
                modifier = contentModifier,
                contentAlignment = Alignment.Center
            ) {
                placeholder()
            }
        }
    }
}

@Composable
fun <T> TrackMetadataTransition(
    targetState: T,
    contentKey: (T) -> Any,
    modifier: Modifier = Modifier,
    animate: Boolean = true,
    content: @Composable (T) -> Unit
) {
    val motion = LocalMotionSettings.current
    val effectiveAnimate = animate && !motion.reducedMotion

    AnimatedContent(
        targetState = targetState,
        transitionSpec = {
            if (!effectiveAnimate) {
                fadeIn(tween(1)) togetherWith fadeOut(tween(1))
            } else {
                val dur = motion.duration(MotionDurations.STANDARD)
                val enter = fadeIn(tween(dur, easing = MotionEasings.EmphasizedDecelerate)) +
                    slideInVertically(
                        animationSpec = tween(dur, easing = MotionEasings.EmphasizedDecelerate),
                        initialOffsetY = { (it * 0.22f).toInt() }
                    )
                val exit = fadeOut(tween((dur * 0.65f).toInt().coerceAtLeast(1), easing = MotionEasings.EmphasizedAccelerate)) +
                    slideOutVertically(
                        animationSpec = tween((dur * 0.75f).toInt().coerceAtLeast(1), easing = MotionEasings.EmphasizedAccelerate),
                        targetOffsetY = { -(it * 0.18f).toInt() }
                    )
                ContentTransform(enter, exit, sizeTransform = SizeTransform(clip = false))
            }
        },
        contentKey = contentKey,
        label = "track_metadata_transition",
        modifier = modifier
    ) { state ->
        content(state)
    }
}

@Composable
fun MotionDialogContent(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    val motion = LocalMotionSettings.current
    val progress = remember { Animatable(if (motion.reducedMotion) 1f else 0f) }

    LaunchedEffect(motion.reducedMotion) {
        if (motion.reducedMotion) {
            progress.snapTo(1f)
        } else {
            progress.animateTo(
                targetValue = 1f,
                animationSpec = tween(
                    durationMillis = motion.duration(MotionDurations.DIALOG_ENTER),
                    easing = MotionEasings.EmphasizedDecelerate
                )
            )
        }
    }

    Box(
        modifier = modifier.graphicsLayer {
            val p = progress.value
            alpha = p
            val s = MotionMath.lerp(0.93f, 1f, p)
            scaleX = s
            scaleY = s
            translationY = MotionMath.lerp(14f, 0f, p) * density
        }
    ) {
        content()
    }
}
