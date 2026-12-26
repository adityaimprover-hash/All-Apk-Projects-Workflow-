package com.offline.musicplayer.ui.screens

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.offline.musicplayer.ui.motion.LocalMotionSettings
import com.offline.musicplayer.ui.motion.MotionDurations
import com.offline.musicplayer.ui.motion.MotionEasings
import com.offline.musicplayer.ui.motion.MotionMath
import com.offline.musicplayer.ui.motion.pressableScale
import com.offline.musicplayer.ui.theme.AppWindowInsets

@Composable
fun PermissionScreen(
    onRequestPermission: () -> Unit
) {
    val motion = LocalMotionSettings.current
    val entrance = remember { Animatable(if (motion.reducedMotion) 1f else 0f) }
    val buttonInteraction = remember { MutableInteractionSource() }

    LaunchedEffect(motion.reducedMotion) {
        if (motion.reducedMotion) {
            entrance.snapTo(1f)
        } else {
            entrance.animateTo(
                targetValue = 1f,
                animationSpec = tween(
                    durationMillis = motion.duration(MotionDurations.STANDARD),
                    easing = MotionEasings.EmphasizedDecelerate
                )
            )
        }
    }

    Surface(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(AppWindowInsets.screenContent)
                .verticalScroll(rememberScrollState())
                .padding(32.dp)
                .graphicsLayer {
                    alpha = entrance.value
                    translationY = MotionMath.lerp(18f, 0f, entrance.value) * density
                }
                .testTag("permission_content"),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = "Audio Access Required",
                style = MaterialTheme.typography.headlineSmall,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(12.dp))
            Text(
                text = "Grant access to your device audio files so this offline player can scan folders, read music metadata, and play your library.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(24.dp))
            Button(
                onClick = onRequestPermission,
                interactionSource = buttonInteraction,
                modifier = Modifier.pressableScale(buttonInteraction, pressedScale = 0.96f)
            ) {
                Text("Grant Permission")
            }
        }
    }
}
