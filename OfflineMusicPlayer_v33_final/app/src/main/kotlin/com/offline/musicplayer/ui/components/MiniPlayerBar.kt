package com.offline.musicplayer.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.offline.musicplayer.core.model.PlaybackState
import com.offline.musicplayer.ui.motion.Motion3DPlayPauseIcon
import com.offline.musicplayer.ui.motion.Motion3DTrackTextTransition
import com.offline.musicplayer.ui.motion.press3DTilt
import com.offline.musicplayer.ui.motion.sharedPlayerArtwork
import com.offline.musicplayer.ui.motion.sharedPlayerTitle
import com.offline.musicplayer.ui.motion.tactileButton3D
import com.offline.musicplayer.ui.theme.AppWindowInsets

@Composable
fun MiniPlayerBar(
    playbackState: PlaybackState,
    onOpenNowPlaying: () -> Unit,
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
    modifier: Modifier = Modifier
) {
    val song = playbackState.currentSong ?: return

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
                    .press3DTilt(maxAngleDeg = 3.0f, pressedScale = 0.985f)
                    .clickable(onClick = onOpenNowPlaying)
                    .padding(horizontal = 12.dp, vertical = 8.dp)
                    .testTag("mini_player_content"),
                verticalAlignment = Alignment.CenterVertically
            ) {
                SafeArtworkImage(
                    artworkPath = song.artworkPath,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    decodeSizePx = 160,
                    modifier = Modifier
                        .size(44.dp)
                        .sharedPlayerArtwork(song.id)
                        .clip(RoundedCornerShape(6.dp))
                        .background(MaterialTheme.colorScheme.surface),
                    imageModifier = Modifier.size(44.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.MusicNote,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Spacer(modifier = Modifier.width(12.dp))

                Motion3DTrackTextTransition(
                    state = Triple(song.id, song.title, song.displayArtist),
                    modifier = Modifier.weight(1f)
                ) { (_, title, artist) ->
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.sharedPlayerTitle(song.id)
                        )
                        Text(
                            text = artist,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                IconButton(
                    onClick = onPlayPause,
                    modifier = Modifier.tactileButton3D()
                ) {
                    Motion3DPlayPauseIcon(
                        isPlaying = playbackState.isPlaying,
                        tint = MaterialTheme.colorScheme.onSurface,
                        iconSize = 24.dp
                    )
                }

                IconButton(
                    onClick = onNext,
                    modifier = Modifier.tactileButton3D()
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
