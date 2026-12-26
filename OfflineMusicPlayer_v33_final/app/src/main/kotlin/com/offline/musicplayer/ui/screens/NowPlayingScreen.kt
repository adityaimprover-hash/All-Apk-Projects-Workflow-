package com.offline.musicplayer.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsPropertyKey
import androidx.compose.ui.semantics.SemanticsPropertyReceiver
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.offline.musicplayer.core.model.PlaybackState
import com.offline.musicplayer.core.model.RepeatMode
import com.offline.musicplayer.core.model.Song
import com.offline.musicplayer.ui.components.ArtworkPaletteExtractor
import com.offline.musicplayer.ui.components.ArtworkPaletteProvider
import com.offline.musicplayer.ui.components.ConditionalMarqueeText
import com.offline.musicplayer.ui.components.formatDuration
import com.offline.musicplayer.ui.components.rememberDynamicArtworkColors
import com.offline.musicplayer.ui.motion.LocalReducedMotion
import com.offline.musicplayer.ui.motion.Motion3DPlayPauseIcon
import com.offline.musicplayer.ui.motion.Motion3DTrackArtworkTransition
import com.offline.musicplayer.ui.motion.Motion3DTrackTextTransition
import com.offline.musicplayer.ui.motion.MotionSpecs
import com.offline.musicplayer.ui.motion.artworkParallax3D
import com.offline.musicplayer.ui.motion.sharedPlayerArtwork
import com.offline.musicplayer.ui.motion.sharedPlayerTitle
import com.offline.musicplayer.ui.motion.tactileButton3D
import com.offline.musicplayer.ui.theme.AppWindowInsets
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
    isPreviewMode: Boolean = false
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

    val reducedMotion = LocalReducedMotion.current
    AnimatedContent(
        targetState = selectedTheme,
        transitionSpec = {
            if (reducedMotion || isPreviewMode) {
                fadeIn(animationSpec = tween(160)) togetherWith fadeOut(animationSpec = tween(140))
            } else {
                (scaleIn(initialScale = 0.94f, animationSpec = MotionSpecs.cardFloatSpring()) + fadeIn(tween(260))) togetherWith
                    (scaleOut(targetScale = 1.04f, animationSpec = tween(220)) + fadeOut(tween(200)))
            }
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
                isPreviewMode = isPreviewMode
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
                isPreviewMode = isPreviewMode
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
                isPreviewMode = isPreviewMode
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
    isPreviewMode: Boolean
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
                val reducedMotion = LocalReducedMotion.current
                IconButton(
                    onClick = onBack,
                    enabled = !isPreviewMode,
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .tactileButton3D(enabled = !isPreviewMode)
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
                        IconButton(
                            onClick = onOpenThemePicker,
                            enabled = !isPreviewMode,
                            modifier = Modifier
                                .tactileButton3D(enabled = !isPreviewMode)
                                .testTag("now_playing_theme_picker_button")
                        ) {
                            Icon(Icons.Default.Checkroom, contentDescription = "Player theme")
                        }
                    }
                    if (song != null) {
                        val favScaleState = animateFloatAsState(
                            targetValue = if (song.isFavorite) 1.15f else 1.0f,
                            animationSpec = MotionSpecs.subtleBounceFloatSpring(reducedMotion),
                            label = "minimal_fav_scale"
                        )
                        val favTint by animateColorAsState(
                            targetValue = if (song.isFavorite) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurfaceVariant,
                            animationSpec = tween(MotionSpecs.BUTTON_MS),
                            label = "minimal_fav_tint"
                        )
                        IconButton(
                            onClick = { onToggleFavorite(song) },
                            enabled = !isPreviewMode,
                            modifier = Modifier.tactileButton3D(enabled = !isPreviewMode)
                        ) {
                            Icon(
                                imageVector = if (song.isFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                                contentDescription = "Toggle Favorite",
                                tint = favTint,
                                modifier = Modifier.graphicsLayer {
                                    val s = favScaleState.value
                                    scaleX = s
                                    scaleY = s
                                }
                            )
                        }
                        IconButton(
                            onClick = { onShowSongInfo(song) },
                            enabled = !isPreviewMode,
                            modifier = Modifier.tactileButton3D(enabled = !isPreviewMode)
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
                    val reducedMotionArt = LocalReducedMotion.current
                    val maxSquareWidth = maxHeight
                    val playingArtScaleState = animateFloatAsState(
                        targetValue = if (playbackState.isPlaying || isPreviewMode) 1.0f else 0.94f,
                        animationSpec = MotionSpecs.artworkFloatSpring(reducedMotionArt),
                        label = "minimal_art_play_scale"
                    )
                    Box(
                        modifier = Modifier
                            .widthIn(max = maxSquareWidth)
                            .fillMaxWidth()
                            .aspectRatio(1f)
                            .sharedPlayerArtwork(song.id, enabled = !isPreviewMode)
                            .artworkParallax3D(enabled = !isPreviewMode)
                            .graphicsLayer {
                                if (!reducedMotionArt && !isPreviewMode) {
                                    val sc = playingArtScaleState.value
                                    scaleX = sc
                                    scaleY = sc
                                }
                            }
                            .clip(RoundedCornerShape(12.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                            .testTag("now_playing_artwork"),
                        contentAlignment = Alignment.Center
                    ) {
                        Motion3DTrackArtworkTransition(
                            trackKey = song.id to song.artworkPath,
                            animate = !isPreviewMode,
                            modifier = Modifier.fillMaxSize()
                        ) { (_, targetArtPath) ->
                            var artworkLoadFailed by remember(targetArtPath) { mutableStateOf(false) }
                            if (!targetArtPath.isNullOrBlank() && !artworkLoadFailed) {
                                val artContext = LocalContext.current
                                val artRequest = remember(targetArtPath) {
                                    ImageRequest.Builder(artContext)
                                        .data(File(targetArtPath))
                                        .memoryCacheKey(targetArtPath)
                                        .diskCacheKey(targetArtPath)
                                        .allowHardware(true)
                                        .build()
                                }
                                AsyncImage(
                                    model = artRequest,
                                    contentDescription = "Album Artwork",
                                    contentScale = ContentScale.Crop,
                                    onError = { artworkLoadFailed = true },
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
                    }
                }

                Spacer(modifier = Modifier.height(artworkToInfoSpacing))

                // Song Information Section:
                // Album Name (artwork-derived dynamic gradient) -> Song Title (marquee) -> Artist Name (marquee)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("now_playing_song_info"),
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

                    Motion3DTrackTextTransition(
                        state = Triple(song.id, song.title, song.displayArtist),
                        animate = !isPreviewMode,
                        modifier = Modifier.fillMaxWidth()
                    ) { (sId, titleText, artistText) ->
                        Column(modifier = Modifier.fillMaxWidth()) {
                            ConditionalMarqueeText(
                                text = titleText,
                                resetKey = sId,
                                style = MaterialTheme.typography.headlineSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier
                                    .sharedPlayerTitle(sId, enabled = !isPreviewMode)
                                    .testTag("now_playing_song_title")
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            ConditionalMarqueeText(
                                text = artistText,
                                resetKey = sId,
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.testTag("now_playing_song_artist")
                            )
                        }
                    }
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
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = controlsBottomPadding)
                        .testTag("now_playing_controls"),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val reducedMotionCtrl = LocalReducedMotion.current
                    val shuffleScaleState = animateFloatAsState(
                        targetValue = if (playbackState.shuffleEnabled) 1.14f else 1.0f,
                        animationSpec = MotionSpecs.subtleBounceFloatSpring(reducedMotionCtrl),
                        label = "minimal_shuffle_scale"
                    )
                    val shuffleTint by animateColorAsState(
                        targetValue = if (playbackState.shuffleEnabled) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                        animationSpec = tween(MotionSpecs.BUTTON_MS),
                        label = "minimal_shuffle_tint"
                    )
                    IconButton(
                        onClick = onToggleShuffle,
                        enabled = !isPreviewMode,
                        modifier = Modifier.tactileButton3D(enabled = !isPreviewMode)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Shuffle,
                            contentDescription = "Shuffle",
                            tint = shuffleTint,
                            modifier = Modifier.graphicsLayer {
                                val sc = shuffleScaleState.value
                                scaleX = sc
                                scaleY = sc
                            }
                        )
                    }

                    IconButton(
                        onClick = onPrevious,
                        enabled = !isPreviewMode,
                        modifier = Modifier.tactileButton3D(enabled = !isPreviewMode, pressedScale = 0.86f)
                    ) {
                        Icon(
                            imageVector = Icons.Default.SkipPrevious,
                            contentDescription = "Previous",
                            modifier = Modifier.size(36.dp)
                        )
                    }

                    FilledIconButton(
                        onClick = onPlayPause,
                        enabled = !isPreviewMode,
                        modifier = Modifier
                            .size(64.dp)
                            .tactileButton3D(enabled = !isPreviewMode, pressedScale = 0.88f, pitchDeg = 9f)
                            .testTag("now_playing_play_pause")
                    ) {
                        Motion3DPlayPauseIcon(
                            isPlaying = playbackState.isPlaying,
                            tint = MaterialTheme.colorScheme.onPrimary,
                            iconSize = 34.dp
                        )
                    }

                    IconButton(
                        onClick = onNext,
                        enabled = !isPreviewMode,
                        modifier = Modifier.tactileButton3D(enabled = !isPreviewMode, pressedScale = 0.86f)
                    ) {
                        Icon(
                            imageVector = Icons.Default.SkipNext,
                            contentDescription = "Next",
                            modifier = Modifier.size(36.dp)
                        )
                    }

                    val repeatActive = playbackState.repeatMode != RepeatMode.OFF
                    val repeatScaleState = animateFloatAsState(
                        targetValue = if (repeatActive) 1.14f else 1.0f,
                        animationSpec = MotionSpecs.subtleBounceFloatSpring(reducedMotionCtrl),
                        label = "minimal_repeat_scale"
                    )
                    val repeatTint by animateColorAsState(
                        targetValue = if (repeatActive) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                        animationSpec = tween(MotionSpecs.BUTTON_MS),
                        label = "minimal_repeat_tint"
                    )
                    IconButton(
                        onClick = onCycleRepeat,
                        enabled = !isPreviewMode,
                        modifier = Modifier.tactileButton3D(enabled = !isPreviewMode)
                    ) {
                        val icon = if (playbackState.repeatMode == RepeatMode.ONE) {
                            Icons.Default.RepeatOne
                        } else {
                            Icons.Default.Repeat
                        }
                        Icon(
                            imageVector = icon,
                            contentDescription = "Repeat",
                            tint = repeatTint,
                            modifier = Modifier.graphicsLayer {
                                val sc = repeatScaleState.value
                                scaleX = sc
                                scaleY = sc
                            }
                        )
                    }
                }
            }
        }
    }
}
