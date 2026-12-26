package com.offline.musicplayer.ui.components

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.offline.musicplayer.core.model.PlaybackState
import com.offline.musicplayer.ui.motion.MorphingArtwork
import com.offline.musicplayer.ui.motion.MorphingPlayPauseIcon
import com.offline.musicplayer.ui.motion.TactileIconButton
import com.offline.musicplayer.ui.motion.TrackMetadataTransition
import com.offline.musicplayer.ui.motion.pressableScale
import com.offline.musicplayer.ui.motion.sharedPlayerArtwork
import com.offline.musicplayer.ui.theme.AppWindowInsets

@Composable
fun MiniPlayerBar(
    playbackState: PlaybackState,
    onOpenNowPlaying: () -> Unit,
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
    modifier: Modifier = Modifier,
    animatedVisibilityScope: AnimatedVisibilityScope? = null
) {
    val song = playbackState.currentSong ?: return
    val rowInteraction = remember { MutableInteractionSource() }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("mini_player_bar"),
        tonalElevation = 2.dp,
        color = MaterialTheme.colorScheme.surfaceVariant
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .windowInsetsPadding(AppWindowInsets.miniPlayer)
        ) {
            HorizontalDivider()
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .pressableScale(interactionSource = rowInteraction, pressedScale = 0.985f)
                    .clickable(
                        interactionSource = rowInteraction,
                        indication = androidx.compose.material3.ripple(),
                        onClick = onOpenNowPlaying
                    )
                    .padding(horizontal = 12.dp, vertical = 8.dp)
                    .testTag("mini_player_content"),
                verticalAlignment = Alignment.CenterVertically
            ) {
                MorphingArtwork(
                    artworkKey = "${song.id}|${song.artworkPath.orEmpty()}",
                    artworkPath = song.artworkPath,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(44.dp)
                        .sharedPlayerArtwork(songId = song.id, animatedVisibilityScope = animatedVisibilityScope)
                        .clip(RoundedCornerShape(6.dp))
                        .background(MaterialTheme.colorScheme.surface),
                    contentModifier = Modifier.fillMaxSize()
                ) {
                    Icon(
                        imageVector = Icons.Default.MusicNote,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Spacer(modifier = Modifier.width(12.dp))

                TrackMetadataTransition(
                    targetState = song,
                    contentKey = { it.id },
                    modifier = Modifier.weight(1f)
                ) { activeSong ->
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = activeSong.title,
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = activeSong.displayArtist,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                TactileIconButton(
                    onClick = onPlayPause,
                    modifier = Modifier.testTag("mini_player_play_pause")
                ) {
                    MorphingPlayPauseIcon(
                        isPlaying = playbackState.isPlaying,
                        size = 24.dp,
                        tint = MaterialTheme.colorScheme.onSurface
                    )
                }

                TactileIconButton(
                    onClick = onNext,
                    nudgeDpX = 4f,
                    modifier = Modifier.testTag("mini_player_next")
                ) {
                    Icon(
                        imageVector = Icons.Default.SkipNext,
                        contentDescription = "Next"
                    )
                }
            }
        }
    }
}
