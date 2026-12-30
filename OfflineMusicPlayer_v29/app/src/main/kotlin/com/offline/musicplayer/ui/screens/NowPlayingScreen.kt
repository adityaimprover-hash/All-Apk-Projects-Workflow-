package com.offline.musicplayer.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.Checkroom
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsPropertyKey
import androidx.compose.ui.semantics.SemanticsPropertyReceiver
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.offline.musicplayer.core.model.PlaybackState
import com.offline.musicplayer.core.model.RepeatMode
import com.offline.musicplayer.core.model.Song
import com.offline.musicplayer.ui.components.ArtworkPaletteExtractor
import com.offline.musicplayer.ui.components.ArtworkPaletteProvider
import com.offline.musicplayer.ui.components.ConditionalMarqueeText
import com.offline.musicplayer.ui.components.formatDuration
import com.offline.musicplayer.ui.components.rememberDynamicArtworkColors
import com.offline.musicplayer.ui.theme.AppWindowInsets
import com.offline.musicplayer.ui.screens.graffiti.GraffitiTrainPlayerContent
import com.offline.musicplayer.ui.theme.PlayerTheme
import java.io.File

val AlbumGradientActiveKey = SemanticsPropertyKey<Boolean>("AlbumGradientActive")
var SemanticsPropertyReceiver.albumGradientActive by AlbumGradientActiveKey

val AlbumGradientColorsKey = SemanticsPropertyKey<List<Color>>("AlbumGradientColors")
var SemanticsPropertyReceiver.albumGradientColors by AlbumGradientColorsKey

@Composable
fun NowPlayingScreen(
    playbackState: PlaybackState,
    onBack: () -> Unit,
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    onSeek: (Long) -> Unit,
    onToggleShuffle: () -> Unit,
    onCycleRepeat: () -> Unit,
    onToggleFavorite: (Song) -> Unit,
    onShowSongInfo: (Song) -> Unit,
    paletteProvider: ArtworkPaletteProvider = ArtworkPaletteExtractor,
    selectedTheme: PlayerTheme = PlayerTheme.MINIMAL,
    onOpenThemePicker: (() -> Unit)? = null,
    onOpenQueue: (() -> Unit)? = null,
    isPreviewMode: Boolean = false,
    isInteractive: Boolean = true
) {
    val song = playbackState.currentSong
    val isDarkSurface = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val effectiveDarkSurface = isDarkSurface || selectedTheme != PlayerTheme.MINIMAL
    val artworkPath = song?.artworkPath
    val hasAlbumName = !song?.album.isNullOrBlank()

    // Keyed strictly on (artworkPath, hasAlbumName, effectiveDarkSurface, paletteProvider) — never on positionMs.
    var albumGradientColors by remember(artworkPath, hasAlbumName, effectiveDarkSurface, paletteProvider) {
        mutableStateOf(
            if (hasAlbumName) paletteProvider.getCachedGradientColors(artworkPath, effectiveDarkSurface)
            else null
        )
    }

    LaunchedEffect(artworkPath, hasAlbumName, effectiveDarkSurface, paletteProvider) {
        if (!hasAlbumName || artworkPath.isNullOrBlank()) {
            albumGradientColors = null
            return@LaunchedEffect
        }
        val cached = paletteProvider.getCachedGradientColors(artworkPath, effectiveDarkSurface)
        if (cached != null) {
            albumGradientColors = cached
            return@LaunchedEffect
        }
        albumGradientColors = paletteProvider.extractGradientColors(artworkPath, effectiveDarkSurface)
    }

    val dynamicPalette = rememberDynamicArtworkColors(
        artworkPath = artworkPath,
        fallbackAccent = MaterialTheme.colorScheme.primary,
        animate = !isPreviewMode
    )

    AnimatedContent(
        targetState = selectedTheme,
        transitionSpec = {
            fadeIn(animationSpec = tween(240)) togetherWith fadeOut(animationSpec = tween(200))
        },
        label = "playerThemeSwitch",
        modifier = Modifier.fillMaxSize()
    ) { activeTheme ->
        when (activeTheme) {
            PlayerTheme.MINIMAL -> MinimalNowPlayingContent(
                playbackState = playbackState,
                albumGradientColors = albumGradientColors,
                onBack = onBack,
                onOpenThemePicker = onOpenThemePicker,
                onOpenQueue = onOpenQueue,
                onPlayPause = onPlayPause,
                onNext = onNext,
                onPrevious = onPrevious,
                onSeek = onSeek,
                onToggleShuffle = onToggleShuffle,
                onCycleRepeat = onCycleRepeat,
                onToggleFavorite = onToggleFavorite,
                onShowSongInfo = onShowSongInfo,
                isPreviewMode = isPreviewMode,
                isInteractive = isInteractive
            )
            PlayerTheme.IMMERSIVE_ARTWORK -> ImmersiveFullPlayerContent(
                playbackState = playbackState,
                palette = dynamicPalette,
                artworkGradientColors = albumGradientColors,
                onBack = onBack,
                onOpenThemePicker = onOpenThemePicker,
                onOpenQueue = onOpenQueue,
                onPlayPause = onPlayPause,
                onNext = onNext,
                onPrevious = onPrevious,
                onSeek = onSeek,
                onToggleShuffle = onToggleShuffle,
                onCycleRepeat = onCycleRepeat,
                onToggleFavorite = onToggleFavorite,
                onShowSongInfo = onShowSongInfo,
                isPreviewMode = isPreviewMode,
                isInteractive = isInteractive
            )
            PlayerTheme.VINYL -> VinylPlayerContent(
                playbackState = playbackState,
                palette = dynamicPalette,
                onBack = onBack,
                onOpenThemePicker = onOpenThemePicker,
                onOpenQueue = onOpenQueue,
                onPlayPause = onPlayPause,
                onNext = onNext,
                onPrevious = onPrevious,
                onSeek = onSeek,
                onToggleShuffle = onToggleShuffle,
                onCycleRepeat = onCycleRepeat,
                onToggleFavorite = onToggleFavorite,
                onShowSongInfo = onShowSongInfo,
                isPreviewMode = isPreviewMode,
                isInteractive = isInteractive
            )
            PlayerTheme.GRAFFITI_TRAIN -> GraffitiTrainPlayerContent(
                playbackState = playbackState,
                onBack = onBack,
                onOpenThemePicker = onOpenThemePicker,
                onOpenQueue = onOpenQueue,
                onPlayPause = onPlayPause,
                onNext = onNext,
                onPrevious = onPrevious,
                onSeek = onSeek,
                onToggleShuffle = onToggleShuffle,
                onCycleRepeat = onCycleRepeat,
                onToggleFavorite = onToggleFavorite,
                onShowSongInfo = onShowSongInfo,
                isPreviewMode = isPreviewMode,
                isInteractive = isInteractive
            )
        }
    }
}

@Composable
private fun MinimalNowPlayingContent(
    playbackState: PlaybackState,
    albumGradientColors: List<Color>?,
    onBack: () -> Unit,
    onOpenThemePicker: (() -> Unit)?,
    onOpenQueue: (() -> Unit)?,
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    onSeek: (Long) -> Unit,
    onToggleShuffle: () -> Unit,
    onCycleRepeat: () -> Unit,
    onToggleFavorite: (Song) -> Unit,
    onShowSongInfo: (Song) -> Unit,
    isPreviewMode: Boolean,
    isInteractive: Boolean
) {
    val song = playbackState.currentSong
    val controlsEnabled = isInteractive && !isPreviewMode
    var isDraggingSlider by remember { mutableStateOf(false) }
    var dragPositionMs by remember { mutableFloatStateOf(0f) }

    // Top bar keeps at most 2 trailing actions (Theme Picker + Song Info = 96.dp max) so the
    // centered "Now Playing" title is mathematically guaranteed to never collide on any width.
    val endActionCount = (if (onOpenThemePicker != null) 1 else 0) + (if (song != null) 1 else 0)
    val titleSymmetricClearance = if (endActionCount <= 1) 56.dp else 104.dp

    Scaffold(
        contentWindowInsets = if (isPreviewMode) WindowInsets(0, 0, 0, 0) else AppWindowInsets.screenContent,
        topBar = {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(if (isPreviewMode) Modifier else Modifier.windowInsetsPadding(AppWindowInsets.topBar))
                    .padding(horizontal = 8.dp, vertical = 4.dp)
                    .testTag("now_playing_top_bar")
            ) {
                IconButton(
                    onClick = onBack,
                    enabled = controlsEnabled,
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .testTag("now_playing_back_button")
                ) {
                    Icon(Icons.Default.KeyboardArrowDown, contentDescription = "Back")
                }

                Text(
                    text = "Now Playing",
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(horizontal = titleSymmetricClearance)
                        .testTag("now_playing_title")
                )

                Row(
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .testTag("now_playing_actions"),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (onOpenThemePicker != null) {
                        IconButton(
                            onClick = { if (controlsEnabled) onOpenThemePicker() },
                            enabled = controlsEnabled,
                            modifier = Modifier.testTag("now_playing_theme_picker_button")
                        ) {
                            Icon(Icons.Default.Checkroom, contentDescription = "Player theme")
                        }
                    }
                    if (song != null) {
                        IconButton(
                            onClick = {
                                if (controlsEnabled) {
                                    onShowSongInfo(song)
                                }
                            },
                            enabled = controlsEnabled,
                            modifier = Modifier.testTag("now_playing_info_button")
                        ) {
                            Icon(Icons.Default.Info, contentDescription = "Song Information")
                        }
                    }
                }
            }
        }
    ) { padding ->
        if (song == null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
                contentAlignment = Alignment.Center
            ) {
                Text("No track selected", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            return@Scaffold
        }

        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 24.dp)
        ) {
            val isCompactLandscape = maxWidth > maxHeight && maxHeight < 480.dp
            val isCompactHeight = maxHeight < 600.dp

            val songInfoBlock: @Composable () -> Unit = {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("now_playing_song_info"),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        horizontalAlignment = Alignment.Start
                    ) {
                        val albumName = song.album.trim()
                        if (albumName.isNotEmpty()) {
                            val activeColors = albumGradientColors?.takeIf { it.size >= 2 }
                            val baseAlbumStyle = MaterialTheme.typography.labelLarge
                            val albumTextStyle = if (activeColors != null) {
                                baseAlbumStyle.copy(brush = Brush.linearGradient(colors = activeColors))
                            } else {
                                baseAlbumStyle.copy(color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }

                            ConditionalMarqueeText(
                                text = albumName,
                                resetKey = song.id,
                                style = albumTextStyle,
                                color = if (activeColors != null) Color.Unspecified
                                else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier
                                    .semantics {
                                        albumGradientActive = activeColors != null
                                        this.albumGradientColors = activeColors.orEmpty()
                                    }
                                    .testTag("now_playing_album_name")
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                        }

                        ConditionalMarqueeText(
                            text = song.title,
                            resetKey = song.id,
                            style = MaterialTheme.typography.headlineSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.testTag("now_playing_song_title")
                        )

                        Spacer(modifier = Modifier.height(6.dp))

                        ConditionalMarqueeText(
                            text = song.displayArtist,
                            resetKey = song.id,
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.testTag("now_playing_song_artist")
                        )
                    }

                    Spacer(modifier = Modifier.width(4.dp))

                    // Contextual track actions grouped cleanly beside metadata (zero header crowding)
                    Row(
                        modifier = Modifier.testTag("now_playing_track_actions"),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(
                            onClick = { if (controlsEnabled) onToggleFavorite(song) },
                            enabled = controlsEnabled,
                            modifier = Modifier.testTag("now_playing_favorite_button")
                        ) {
                            Icon(
                                imageVector = if (song.isFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                                contentDescription = "Toggle Favorite",
                                tint = if (song.isFavorite) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (onOpenQueue != null && playbackState.queue.isNotEmpty()) {
                            IconButton(
                                onClick = { if (controlsEnabled) onOpenQueue() },
                                enabled = controlsEnabled,
                                modifier = Modifier.testTag("now_playing_queue_button")
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.QueueMusic,
                                    contentDescription = "Playing Queue",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }

            val progressBlock: @Composable () -> Unit = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("now_playing_progress")
                ) {
                    val safeDuration = playbackState.durationMs.coerceAtLeast(1L)
                    val sliderValue = if (isDraggingSlider) {
                        dragPositionMs
                    } else {
                        playbackState.positionMs.coerceIn(0L, safeDuration).toFloat()
                    }

                    Slider(
                        value = sliderValue,
                        onValueChange = {
                            if (controlsEnabled) {
                                isDraggingSlider = true
                                dragPositionMs = it
                            }
                        },
                        onValueChangeFinished = {
                            if (controlsEnabled) {
                                isDraggingSlider = false
                                onSeek(dragPositionMs.toLong())
                            }
                        },
                        valueRange = 0f..safeDuration.toFloat(),
                        modifier = Modifier.fillMaxWidth()
                    )

                    val timeStyle = MaterialTheme.typography.labelMedium.copy(
                        fontFeatureSettings = "tnum"
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = formatDuration(sliderValue.toLong()),
                            style = timeStyle,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.testTag("now_playing_current_time")
                        )
                        Text(
                            text = formatDuration(playbackState.durationMs),
                            style = timeStyle,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.testTag("now_playing_total_time")
                        )
                    }
                }
            }

            val controlsBlock: @Composable (Modifier) -> Unit = { controlsModifier ->
                val playSize = if (isCompactLandscape) 54.dp else 64.dp
                Row(
                    modifier = controlsModifier
                        .fillMaxWidth()
                        .testTag("now_playing_controls"),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = onToggleShuffle,
                        enabled = controlsEnabled,
                        modifier = Modifier.testTag("now_playing_shuffle")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Shuffle,
                            contentDescription = "Shuffle",
                            tint = if (playbackState.shuffleEnabled) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    IconButton(
                        onClick = onPrevious,
                        enabled = controlsEnabled,
                        modifier = Modifier.testTag("now_playing_previous")
                    ) {
                        Icon(
                            imageVector = Icons.Default.SkipPrevious,
                            contentDescription = "Previous",
                            modifier = Modifier.size(36.dp)
                        )
                    }

                    FilledIconButton(
                        onClick = onPlayPause,
                        enabled = controlsEnabled,
                        modifier = Modifier
                            .size(playSize)
                            .testTag("now_playing_play_pause")
                    ) {
                        Icon(
                            imageVector = if (playbackState.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                            contentDescription = if (playbackState.isPlaying) "Pause" else "Play",
                            modifier = Modifier.size(34.dp)
                        )
                    }

                    IconButton(
                        onClick = onNext,
                        enabled = controlsEnabled,
                        modifier = Modifier.testTag("now_playing_next")
                    ) {
                        Icon(
                            imageVector = Icons.Default.SkipNext,
                            contentDescription = "Next",
                            modifier = Modifier.size(36.dp)
                        )
                    }

                    IconButton(
                        onClick = onCycleRepeat,
                        enabled = controlsEnabled,
                        modifier = Modifier.testTag("now_playing_repeat")
                    ) {
                        val icon = if (playbackState.repeatMode == RepeatMode.ONE) {
                            Icons.Default.RepeatOne
                        } else {
                            Icons.Default.Repeat
                        }
                        Icon(
                            imageVector = icon,
                            contentDescription = "Repeat",
                            tint = if (playbackState.repeatMode != RepeatMode.OFF) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            if (isCompactLandscape) {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(24.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxHeight()
                            .aspectRatio(1f)
                            .clip(RoundedCornerShape(12.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                            .testTag("now_playing_artwork"),
                        contentAlignment = Alignment.Center
                    ) {
                        MinimalArtworkContent(song = song)
                    }

                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                        verticalArrangement = Arrangement.SpaceEvenly
                    ) {
                        songInfoBlock()
                        progressBlock()
                        controlsBlock(Modifier)
                    }
                }
            } else {
                val topSectionPadding = if (isCompactHeight) 8.dp else 12.dp
                val artworkToInfoSpacing = if (isCompactHeight) 12.dp else 20.dp
                val infoToProgressSpacing = if (isCompactHeight) 16.dp else 44.dp
                val progressToControlsSpacing = if (isCompactHeight) 14.dp else 28.dp
                val controlsBottomPadding = if (isCompactHeight) 12.dp else 20.dp

                Column(
                    modifier = Modifier.fillMaxSize(),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Spacer(modifier = Modifier.height(topSectionPadding))

                    // Responsive Artwork Container (1:1 square centered at 50% width)
                    BoxWithConstraints(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .testTag("now_playing_artwork_zone"),
                        contentAlignment = Alignment.Center
                    ) {
                        val maxSquareWidth = maxHeight
                        Box(
                            modifier = Modifier
                                .widthIn(max = maxSquareWidth)
                                .fillMaxWidth()
                                .aspectRatio(1f)
                                .clip(RoundedCornerShape(12.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant)
                                .testTag("now_playing_artwork"),
                            contentAlignment = Alignment.Center
                        ) {
                            MinimalArtworkContent(song = song)
                        }
                    }

                    Spacer(modifier = Modifier.height(artworkToInfoSpacing))
                    songInfoBlock()
                    Spacer(modifier = Modifier.height(infoToProgressSpacing))
                    progressBlock()
                    Spacer(modifier = Modifier.height(progressToControlsSpacing))
                    controlsBlock(Modifier.padding(bottom = controlsBottomPadding))
                }
            }
        }
    }
}

@Composable
private fun MinimalArtworkContent(song: Song) {
    if (!song.artworkPath.isNullOrBlank()) {
        AsyncImage(
            model = File(song.artworkPath!!),
            contentDescription = "Album Artwork",
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .fillMaxSize()
                .testTag("now_playing_artwork_content")
        )
    } else {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .testTag("now_playing_artwork_content"),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Default.MusicNote,
                contentDescription = null,
                modifier = Modifier.size(72.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
