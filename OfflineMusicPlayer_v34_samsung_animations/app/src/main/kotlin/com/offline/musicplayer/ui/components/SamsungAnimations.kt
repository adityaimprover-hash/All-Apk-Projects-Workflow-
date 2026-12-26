package com.offline.musicplayer.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderColors
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import com.airbnb.lottie.LottieComposition
import com.airbnb.lottie.compose.LottieCompositionSpec
import com.airbnb.lottie.compose.rememberLottieComposition
import com.airbnb.lottie.compose.rememberLottiePainter
import com.offline.musicplayer.core.model.RepeatMode

/**
 * Samsung Music style player animations ported from the Samsung Music APK:
 * - play/pause, shuffle and repeat icon morphs (Lottie assets in assets/samsung_anim)
 * - button press bounce (1.0 -> 0.75 in 50 ms, back to 1.0 in 400 ms)
 * - favourite heart scale bounce (1.0 -> 0.75 in 150 ms, back in 250 ms)
 * - seekbar thumb press scale (grows while pressed/dragged, settles back in 100 ms)
 * - seek time bubble slide/fade (alpha 200 ms with 50 ms delay, translate 60% over 250 ms)
 */
private const val SAMSUNG_ANIM_DIR = "samsung_anim"

@Composable
fun SamsungMorphIcon(
    composition: LottieComposition?,
    progress: Float,
    tint: Color,
    modifier: Modifier = Modifier,
    contentDescription: String? = null,
) {
    val painter = rememberLottiePainter(composition = composition, progress = progress)
    Image(
        painter = painter,
        contentDescription = contentDescription,
        modifier = modifier,
        colorFilter = ColorFilter.tint(tint),
        contentScale = ContentScale.Fit,
    )
}

/** Samsung Music play <-> pause morph (play_to_pause, 12 frames @ 60 fps = 200 ms). */
@Composable
fun SamsungPlayPauseIcon(
    isPlaying: Boolean,
    tint: Color,
    modifier: Modifier = Modifier,
    contentDescription: String? = null,
) {
    val composition by rememberLottieComposition(
        LottieCompositionSpec.Asset("$SAMSUNG_ANIM_DIR/music_player_ic_control_play_to_pause.json")
    )
    val progress by animateFloatAsState(
        targetValue = if (isPlaying) 1f else 0f,
        animationSpec = tween(durationMillis = 200, easing = LinearEasing),
        label = "samsungPlayPauseMorph",
    )
    SamsungMorphIcon(composition, progress, tint, modifier, contentDescription)
}

/** Samsung Music shuffle off <-> on morph (shuffle_off_to_on, 12 frames @ 60 fps = 200 ms). */
@Composable
fun SamsungShuffleIcon(
    enabled: Boolean,
    tint: Color,
    modifier: Modifier = Modifier,
    contentDescription: String? = null,
) {
    val composition by rememberLottieComposition(
        LottieCompositionSpec.Asset("$SAMSUNG_ANIM_DIR/music_player_ic_shuffle_off_to_on.json")
    )
    val progress by animateFloatAsState(
        targetValue = if (enabled) 1f else 0f,
        animationSpec = tween(durationMillis = 200, easing = LinearEasing),
        label = "samsungShuffleMorph",
    )
    SamsungMorphIcon(composition, progress, tint, modifier, contentDescription)
}

/**
 * Samsung Music repeat none -> all -> once -> none morph (18 frames @ 60 fps = 300 ms).
 * The asset that ends on the current mode is shown at rest, and the same asset plays the
 * transition when the mode changes.
 */
@Composable
fun SamsungRepeatIcon(
    repeatMode: RepeatMode,
    tint: Color,
    modifier: Modifier = Modifier,
    contentDescription: String? = null,
) {
    val noneToAll by rememberLottieComposition(
        LottieCompositionSpec.Asset("$SAMSUNG_ANIM_DIR/music_player_ic_repeat_none_to_all.json")
    )
    val allToOnce by rememberLottieComposition(
        LottieCompositionSpec.Asset("$SAMSUNG_ANIM_DIR/music_player_ic_repeat_all_to_once.json")
    )
    val onceToNone by rememberLottieComposition(
        LottieCompositionSpec.Asset("$SAMSUNG_ANIM_DIR/music_player_ic_repeat_once_to_none.json")
    )
    val composition = when (repeatMode) {
        RepeatMode.ALL -> noneToAll
        RepeatMode.ONE -> allToOnce
        RepeatMode.OFF -> onceToNone
    }
    val progress = remember { Animatable(1f) }
    var previousMode by remember { mutableStateOf(repeatMode) }
    LaunchedEffect(repeatMode) {
        if (repeatMode != previousMode) {
            previousMode = repeatMode
            progress.snapTo(0f)
            progress.animateTo(1f, tween(durationMillis = 300, easing = LinearEasing))
        }
    }
    SamsungMorphIcon(composition, progress.value, tint, modifier, contentDescription)
}

/** Samsung Music full player button bounce: press scales to 0.75 (50 ms), release springs back (400 ms). */
@Composable
fun Modifier.samsungPressBounce(interactionSource: InteractionSource): Modifier {
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.75f else 1f,
        animationSpec = tween(durationMillis = if (pressed) 50 else 400),
        label = "samsungPressBounce",
    )
    return graphicsLayer {
        scaleX = scale
        scaleY = scale
    }
}

/** Samsung Music favourite heart bounce: 1.0 -> 0.75 in 150 ms, then back to 1.0 in 250 ms. */
@Composable
fun rememberFavoriteBounceScale(isFavorite: Boolean): Float {
    val scale = remember { Animatable(1f) }
    var previousFavorite by remember { mutableStateOf(isFavorite) }
    LaunchedEffect(isFavorite) {
        if (isFavorite != previousFavorite) {
            previousFavorite = isFavorite
            scale.animateTo(0.75f, tween(durationMillis = 150))
            scale.animateTo(1f, tween(durationMillis = 250))
        }
    }
    return scale.value
}

/**
 * Samsung Music seek bar: same Material 3 slider, but the thumb grows while pressed/dragged
 * (thumb pressed animation, 300 ms in / 100 ms out) like the Samsung full player seek bar.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SamsungSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: () -> Unit,
    valueRange: ClosedFloatingPointRange<Float>,
    modifier: Modifier = Modifier,
    colors: SliderColors = SliderDefaults.colors(),
    enabled: Boolean = true,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val dragged by interactionSource.collectIsDraggedAsState()
    val active = pressed || dragged
    val thumbScale by animateFloatAsState(
        targetValue = if (active) 1.3f else 1f,
        animationSpec = tween(durationMillis = if (active) 300 else 100),
        label = "samsungSeekThumbScale",
    )
    Slider(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier,
        enabled = enabled,
        onValueChangeFinished = onValueChangeFinished,
        colors = colors,
        interactionSource = interactionSource,
        thumb = {
            Box(
                modifier = Modifier.graphicsLayer {
                    scaleX = thumbScale
                    scaleY = thumbScale
                }
            ) {
                SliderDefaults.Thumb(
                    interactionSource = interactionSource,
                    colors = colors,
                    enabled = enabled,
                )
            }
        },
        valueRange = valueRange,
    )
}

/**
 * Samsung Music seek bar time bubble: slides up from 60% below and fades in while the user
 * drags the seek bar (alpha 200 ms after 50 ms delay, translate 250 ms), and reverses on release.
 */
@Composable
fun SamsungSeekTimeBubble(
    visible: Boolean,
    text: String,
    modifier: Modifier = Modifier,
    containerColor: Color = Color(0xCC1C1C1E),
    contentColor: Color = Color.White,
) {
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(animationSpec = tween(durationMillis = 200, delayMillis = 50)) +
            slideInVertically(animationSpec = tween(durationMillis = 250)) { fullHeight ->
                (fullHeight * 0.6f).toInt()
            },
        exit = fadeOut(animationSpec = tween(durationMillis = 200, delayMillis = 50)) +
            slideOutVertically(animationSpec = tween(durationMillis = 250)) { fullHeight ->
                (fullHeight * 0.6f).toInt()
            },
        modifier = modifier,
    ) {
        Surface(shape = RoundedCornerShape(8.dp), color = containerColor, contentColor = contentColor) {
            Text(
                text = text,
                style = MaterialTheme.typography.labelMedium,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            )
        }
    }
}
