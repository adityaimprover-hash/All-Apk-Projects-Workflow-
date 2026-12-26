package com.offline.musicplayer.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Album
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.offline.musicplayer.core.model.Song
import com.offline.musicplayer.ui.components.SafeArtworkImage
import com.offline.musicplayer.ui.components.SongListItem
import com.offline.musicplayer.ui.components.formatDuration
import com.offline.musicplayer.ui.motion.LocalReducedMotion
import com.offline.musicplayer.ui.motion.Motion3DMath
import com.offline.musicplayer.ui.motion.MotionSpecs
import com.offline.musicplayer.ui.motion.artworkParallax3D
import com.offline.musicplayer.ui.motion.depth3DCardEntrance
import com.offline.musicplayer.ui.motion.press3DTilt
import com.offline.musicplayer.ui.motion.tactileButton3D
import com.offline.musicplayer.ui.theme.AppWindowInsets

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CollectionDetailScreen(
    title: String,
    subtitle: String?,
    songs: List<Song>,
    currentSongId: Long?,
    onBack: () -> Unit,
    onPlaySongs: (List<Song>, Int) -> Unit,
    onToggleFavorite: (Song) -> Unit,
    onAddToPlaylist: (Song) -> Unit,
    onShowInfo: (Song) -> Unit,
    onShare: (Song) -> Unit,
    onDelete: (Song) -> Unit,
    onRemoveFromPlaylist: ((Song) -> Unit)? = null
) {
    val layoutDirection = LocalLayoutDirection.current
    val reducedMotion = LocalReducedMotion.current
    val listState = rememberLazyListState()

    val heroArtworkPath = remember(songs) {
        songs.firstOrNull { !it.artworkPath.isNullOrBlank() }?.artworkPath
    }
    val totalDurationMs = remember(songs) {
        songs.sumOf { it.durationMs.coerceAtLeast(0L) }
    }

    // Smooth scroll-linked 3D parallax collapse fraction driven by LazyListState
    val headerCollapseFraction by remember {
        derivedStateOf {
            when {
                listState.firstVisibleItemIndex > 0 -> 1f
                else -> (listState.firstVisibleItemScrollOffset / 240f).coerceIn(0f, 1f)
            }
        }
    }
    val headerParallax = Motion3DMath.computeScrollHeaderParallax(
        collapseFraction = headerCollapseFraction,
        reducedMotion = reducedMotion
    )

    Scaffold(
        contentWindowInsets = AppWindowInsets.screenContent,
        topBar = {
            TopAppBar(
                modifier = Modifier.testTag("collection_top_bar"),
                windowInsets = AppWindowInsets.topBar,
                title = {
                    Text(
                        text = title,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.tactileButton3D()) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    if (songs.isNotEmpty()) {
                        IconButton(onClick = { onPlaySongs(songs, 0) }, modifier = Modifier.tactileButton3D()) {
                            Icon(Icons.Default.PlayArrow, contentDescription = "Play All")
                        }
                    }
                }
            )
        }
    ) { padding ->
        if (songs.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .depth3DCardEntrance(key = "collection_empty"),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = subtitle ?: "No songs found.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(
                        top = padding.calculateTopPadding(),
                        start = padding.calculateStartPadding(layoutDirection),
                        end = padding.calculateEndPadding(layoutDirection)
                    )
            ) {
                // 3D Depth Parallax Collection Header (stays outside LazyColumn so song indices 0..lastIndex never shift)
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                        .depth3DCardEntrance(key = "collection_header_$title", staggerIndex = 0)
                        .graphicsLayer {
                            cameraDistance = MotionSpecs.DEFAULT_CAMERA_DISTANCE_DP * density
                            scaleX = headerParallax.scale
                            scaleY = headerParallax.scale
                            rotationX = headerParallax.rotationX
                            alpha = headerParallax.alpha
                            translationY = headerParallax.translationYDp * density
                        }
                        .testTag("collection_3d_header")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        SafeArtworkImage(
                            artworkPath = heroArtworkPath,
                            contentDescription = "Collection artwork",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(68.dp)
                                .artworkParallax3D(maxTiltDeg = 7.5f, maxShiftDp = 3f)
                                .clip(RoundedCornerShape(12.dp))
                                .background(MaterialTheme.colorScheme.surface)
                                .testTag("collection_header_artwork"),
                            imageModifier = Modifier.size(68.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Album,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(32.dp)
                            )
                        }

                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = title,
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${songs.size} tracks • ${formatDuration(totalDurationMs)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        FilledTonalButton(
                            onClick = { onPlaySongs(songs, 0) },
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                            modifier = Modifier
                                .press3DTilt(maxAngleDeg = 4.5f, pressedScale = 0.94f)
                                .testTag("collection_play_all_button")
                        ) {
                            Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Play")
                        }
                    }
                }

                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .testTag("collection_songs_list"),
                    contentPadding = PaddingValues(bottom = padding.calculateBottomPadding())
                ) {
                    itemsIndexed(songs, key = { _, song -> song.id }) { index, song ->
                        Box(
                            modifier = Modifier.depth3DCardEntrance(
                                key = song.id,
                                staggerIndex = index.coerceAtMost(6)
                            )
                        ) {
                            SongListItem(
                                song = song,
                                isCurrentSong = song.id == currentSongId,
                                onClick = { onPlaySongs(songs, index) },
                                onToggleFavorite = { onToggleFavorite(song) },
                                onAddToPlaylist = { onAddToPlaylist(song) },
                                onShowInfo = { onShowInfo(song) },
                                onShare = { onShare(song) },
                                onDelete = { onDelete(song) },
                                onRemoveFromPlaylist = onRemoveFromPlaylist?.let { cb -> { cb(song) } }
                            )
                        }
                    }
                }
            }
        }
    }
}
