package com.offline.musicplayer.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Checkroom
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsPropertyKey
import androidx.compose.ui.semantics.SemanticsPropertyReceiver
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.offline.musicplayer.core.model.LyricsUiState
import com.offline.musicplayer.core.model.PlaybackState
import com.offline.musicplayer.core.model.RepeatMode
import com.offline.musicplayer.core.model.Song
import com.offline.musicplayer.ui.components.ArtworkPaletteExtractor
import com.offline.musicplayer.ui.components.ArtworkPaletteProvider
import com.offline.musicplayer.ui.components.ConditionalMarqueeText
import com.offline.musicplayer.ui.components.LyricsPanel
import com.offline.musicplayer.ui.components.formatDuration
import com.offline.musicplayer.ui.components.rememberDynamicArtworkColors
import com.offline.musicplayer.ui.motion.LocalMotionSettings
import com.offline.musicplayer.ui.motion.MorphingArtwork
import com.offline.musicplayer.ui.motion.MorphingPlayPauseIcon
import com.offline.musicplayer.ui.motion.MotionDurations
import com.offline.musicplayer.ui.motion.MotionEasings
import com.offline.musicplayer.ui.motion.TactileIconButton
import com.offline.musicplayer.ui.motion.TrackMetadataTransition
import com.offline.musicplayer.ui.motion.pressableScale
import com.offline.musicplayer.ui.motion.sharedPlayerArtwork
import com.offline.musicplayer.ui.theme.AppWindowInsets
import com.offline.musicplayer.ui.theme.PlayerTheme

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
    isPreviewMode: Boolean = false,
    lyricsState: LyricsUiState = LyricsUiState()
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

    val motion = LocalMotionSettings.current
    AnimatedContent(
        targetState = selectedTheme,
        transitionSpec = {
            val dur = motion.duration(MotionDurations.STANDARD)
            fadeIn(animationSpec = tween(dur, easing = MotionEasings.EmphasizedDecelerate)) togetherWith
                fadeOut(animationSpec = tween((dur * 0.8f).toInt().coerceAtLeast(1)))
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
                onPlayPause = onPlayPause,
                onNext = onNext,
                onPrevious = onPrevious,
                onSeek = onSeek,
                onToggleShuffle = onToggleShuffle,
                onCycleRepeat = onCycleRepeat,
                onToggleFavorite = onToggleFavorite,
                onShowSongInfo = onShowSongInfo,
                isPreviewMode = isPreviewMode,
                lyricsState = lyricsState
            )
            PlayerTheme.IMMERSIVE_ARTWORK -> ImmersiveFullPlayerContent(
                playbackState = playbackState,
                palette = dynamicPalette,
                artworkGradientColors = albumGradientColors,
                onBack = onBack,
                onOpenThemePicker = onOpenThemePicker,
                onPlayPause = onPlayPause,
                onNext = onNext,
                onPrevious = onPrevious,
                onSeek = onSeek,
                onToggleShuffle = onToggleShuffle,
                onCycleRepeat = onCycleRepeat,
                onToggleFavorite = onToggleFavorite,
                onShowSongInfo = onShowSongInfo,
                isPreviewMode = isPreviewMode,
                lyricsState = lyricsState
            )
            PlayerTheme.VINYL -> VinylPlayerContent(
                playbackState = playbackState,
                palette = dynamicPalette,
                onBack = onBack,
                onOpenThemePicker = onOpenThemePicker,
                onPlayPause = onPlayPause,
                onNext = onNext,
                onPrevious = onPrevious,
                onSeek = onSeek,
                onToggleShuffle = onToggleShuffle,
                onCycleRepeat = onCycleRepeat,
                onToggleFavorite = onToggleFavorite,
                onShowSongInfo = onShowSongInfo,
                isPreviewMode = isPreviewMode,
                lyricsState = lyricsState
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
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    onSeek: (Long) -> Unit,
    onToggleShuffle: () -> Unit,
    onCycleRepeat: () -> Unit,
    onToggleFavorite: (Song) -> Unit,
    onShowSongInfo: (Song) -> Unit,
    isPreviewMode: Boolean,
    lyricsState: LyricsUiState = LyricsUiState()
) {
    val song = playbackState.currentSong
    var isDraggingSlider by remember { mutableStateOf(false) }
    var dragPositionMs by remember { mutableFloatStateOf(0f) }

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
                val motion = LocalMotionSettings.current
                TactileIconButton(
                    onClick = onBack,
                    enabled = !isPreviewMode,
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
                        .padding(horizontal = 96.dp)
                        .testTag("now_playing_title")
                )

                Row(
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .testTag("now_playing_actions"),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (onOpenThemePicker != null) {
                        TactileIconButton(
                            onClick = onOpenThemePicker,
                            enabled = !isPreviewMode,
                            modifier = Modifier.testTag("now_playing_theme_picker_button")
                        ) {
                            Icon(Icons.Default.Checkroom, contentDescription = "Player theme")
                        }
                    }
                    if (song != null) {
                        val favScale by animateFloatAsState(
                            targetValue = if (song.isFavorite) 1.08f else 1.0f,
                            animationSpec = motion.toggleSpec(),
                            label = "minimal_fav_scale"
                        )
                        val favTint by animateColorAsState(
                            targetValue = if (song.isFavorite) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurface,
                            animationSpec = motion.colorSpec(),
                            label = "minimal_fav_tint"
                        )
                        TactileIconButton(
                            onClick = { onToggleFavorite(song) },
                            enabled = !isPreviewMode
                        ) {
                            Icon(
                                imageVector = if (song.isFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                                contentDescription = "Toggle Favorite",
                                tint = favTint,
                                modifier = Modifier.graphicsLayer {
                                    scaleX = favScale
                                    scaleY = favScale
                                }
                            )
                        }
                        TactileIconButton(
                            onClick = { onShowSongInfo(song) },
                            enabled = !isPreviewMode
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
            val isCompactHeight = maxHeight < 600.dp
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

                // Responsive Artwork Container (V8 preserved identically)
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
                            .then(if (isPreviewMode) Modifier else Modifier.sharedPlayerArtwork(song.id))
                            .clip(RoundedCornerShape(12.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                            .testTag("now_playing_artwork"),
                        contentAlignment = Alignment.Center
                    ) {
                        MorphingArtwork(
                            artworkKey = "${song.id}|${song.artworkPath.orEmpty()}",
                            artworkPath = song.artworkPath,
                            contentDescription = "Album Artwork",
                            contentScale = ContentScale.Crop,
                            animate = !isPreviewMode,
                            modifier = Modifier.fillMaxSize(),
                            contentModifier = Modifier
                                .fillMaxSize()
                                .testTag("now_playing_artwork_content")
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

                Spacer(modifier = Modifier.height(artworkToInfoSpacing))

                // Song Information Section:
                // Album Name (artwork-derived dynamic gradient) -> Song Title (marquee) -> Artist Name (marquee)
                TrackMetadataTransition(
                    targetState = song to albumGradientColors,
                    contentKey = { it.first.id },
                    animate = !isPreviewMode,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("now_playing_song_info")
                ) { (activeSong, activeGrad) ->
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.Start
                    ) {
                        val albumName = activeSong.album.trim()
                        if (albumName.isNotEmpty()) {
                            val activeColors = activeGrad?.takeIf { it.size >= 2 }
                            val baseAlbumStyle = MaterialTheme.typography.labelLarge
                            val albumTextStyle = if (activeColors != null) {
                                baseAlbumStyle.copy(brush = Brush.linearGradient(colors = activeColors))
                            } else {
                                baseAlbumStyle.copy(color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }

                            ConditionalMarqueeText(
                                text = albumName,
                                resetKey = activeSong.id,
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
                            text = activeSong.title,
                            resetKey = activeSong.id,
                            style = MaterialTheme.typography.headlineSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.testTag("now_playing_song_title")
                        )

                        Spacer(modifier = Modifier.height(6.dp))

                        ConditionalMarqueeText(
                            text = activeSong.displayArtist,
                            resetKey = activeSong.id,
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.testTag("now_playing_song_artist")
                        )
                    }
                }

                // Automatic lyrics — appears by itself when available, never a manual search button.
                if (!isPreviewMode && lyricsState.lines.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(6.dp))
                    LyricsPanel(
                        state = lyricsState,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("now_playing_lyrics")
                    )
                }

                Spacer(modifier = Modifier.height(infoToProgressSpacing))

                // Progress Section (Slider + left/right timestamps)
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
                            if (!isPreviewMode) {
                                isDraggingSlider = true
                                dragPositionMs = it
                            }
                        },
                        onValueChangeFinished = {
                            if (!isPreviewMode) {
                                isDraggingSlider = false
                                onSeek(dragPositionMs.toLong())
                            }
                        },
                        valueRange = 0f..safeDuration.toFloat(),
                        modifier = Modifier.fillMaxWidth()
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = formatDuration(sliderValue.toLong()),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.testTag("now_playing_current_time")
                        )
                        Text(
                            text = formatDuration(playbackState.durationMs),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.testTag("now_playing_total_time")
                        )
                    }
                }

                Spacer(modifier = Modifier.height(progressToControlsSpacing))

                // Playback Controls (Play/Pause centered, equal spacing across all 5 controls)
                val controlsMotion = LocalMotionSettings.current
                val playInteraction = remember { MutableInteractionSource() }
                val shuffleTint by animateColorAsState(
                    targetValue = if (playbackState.shuffleEnabled) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                    animationSpec = controlsMotion.colorSpec(),
                    label = "minimal_shuffle_tint"
                )
                val repeatTint by animateColorAsState(
                    targetValue = if (playbackState.repeatMode != RepeatMode.OFF) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                    animationSpec = controlsMotion.colorSpec(),
                    label = "minimal_repeat_tint"
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = controlsBottomPadding)
                        .testTag("now_playing_controls"),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TactileIconButton(onClick = onToggleShuffle, enabled = !isPreviewMode) {
                        Icon(
                            imageVector = Icons.Default.Shuffle,
                            contentDescription = "Shuffle",
                            tint = shuffleTint
                        )
                    }

                    TactileIconButton(onClick = onPrevious, enabled = !isPreviewMode, nudgeDpX = -5f) {
                        Icon(
                            imageVector = Icons.Default.SkipPrevious,
                            contentDescription = "Previous",
                            modifier = Modifier.size(36.dp)
                        )
                    }

                    FilledIconButton(
                        onClick = onPlayPause,
                        enabled = !isPreviewMode,
                        interactionSource = playInteraction,
                        modifier = Modifier
                            .size(64.dp)
                            .pressableScale(playInteraction, pressedScale = 0.91f, enabled = !isPreviewMode)
                            .testTag("now_playing_play_pause")
                    ) {
                        MorphingPlayPauseIcon(
                            isPlaying = playbackState.isPlaying,
                            size = 30.dp,
                            tint = MaterialTheme.colorScheme.onPrimary
                        )
                    }

                    TactileIconButton(onClick = onNext, enabled = !isPreviewMode, nudgeDpX = 5f) {
                        Icon(
                            imageVector = Icons.Default.SkipNext,
                            contentDescription = "Next",
                            modifier = Modifier.size(36.dp)
                        )
                    }

                    TactileIconButton(onClick = onCycleRepeat, enabled = !isPreviewMode) {
                        val icon = if (playbackState.repeatMode == RepeatMode.ONE) {
                            Icons.Default.RepeatOne
                        } else {
                            Icons.Default.Repeat
                        }
                        Icon(
                            imageVector = icon,
                            contentDescription = "Repeat",
                            tint = repeatTint
                        )
                    }
                }
            }
        }
    }
}
