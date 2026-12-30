package com.offline.musicplayer.ui.screens

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode as AnimRepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.offline.musicplayer.core.model.PlaybackState
import com.offline.musicplayer.core.model.RepeatMode
import com.offline.musicplayer.core.model.Song
import com.offline.musicplayer.ui.components.ConditionalMarqueeText
import com.offline.musicplayer.ui.components.DynamicArtworkColorExtractor
import com.offline.musicplayer.ui.components.DynamicArtworkColors
import com.offline.musicplayer.ui.components.formatDuration
import com.offline.musicplayer.ui.theme.AppWindowInsets
import java.io.File
import java.util.Locale

/**
 * Faithful recreation of the reference APK's "Immersive Full" player theme (LC4/d;->b & LD3/R1;->h),
 * including full-bleed swipeable artwork, 5-stop vertical dark backdrop scrim, responsive padding,
 * 60.dp white circular Play/Pause control, tabular timestamps, and multi-colour gradient album typography.
 */
@Composable
fun ImmersiveFullPlayerContent(
    playbackState: PlaybackState,
    palette: DynamicArtworkColors,
    artworkGradientColors: List<Color>?,
    onBack: () -> Unit,
    onOpenThemePicker: (() -> Unit)?,
    onOpenQueue: (() -> Unit)? = null,
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    onSeek: (Long) -> Unit,
    onToggleShuffle: () -> Unit,
    onCycleRepeat: () -> Unit,
    onToggleFavorite: (Song) -> Unit,
    onShowSongInfo: (Song) -> Unit,
    isPreviewMode: Boolean = false,
    isInteractive: Boolean = true
) {
    val song = playbackState.currentSong
    val controlsEnabled = isInteractive && !isPreviewMode
    var isDraggingSlider by remember { mutableStateOf(false) }
    var dragPositionMs by remember { mutableFloatStateOf(0f) }

    val resolvedAlbumGradient = remember(artworkGradientColors, palette) {
        DynamicArtworkColorExtractor.resolveImmersiveAlbumGradientColors(artworkGradientColors, palette)
    }

    val gradientShift = if (isPreviewMode) {
        0f
    } else {
        val infiniteTransition = rememberInfiniteTransition(label = "immersive_album_gradient")
        val shift by infiniteTransition.animateFloat(
            initialValue = 0f,
            targetValue = 260f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 5200, easing = LinearEasing),
                repeatMode = AnimRepeatMode.Reverse
            ),
            label = "immersive_album_gradient_shift"
        )
        shift
    }

    val albumTextBrush = Brush.linearGradient(
        colors = resolvedAlbumGradient,
        start = Offset(gradientShift - 80f, 0f),
        end = Offset(gradientShift + 320f, 24f)
    )

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .testTag("now_playing_immersive_full")
    ) {
        val isTablet = maxWidth >= 600.dp
        val isCompactPhone = maxWidth < 360.dp
        val isCompactLandscape = maxWidth > maxHeight && maxHeight < 500.dp
        val horizontalPadding = when {
            isTablet -> 28.dp
            isCompactPhone -> 14.dp
            else -> 20.dp
        }
        val playButtonSize = if (isCompactPhone || isCompactLandscape) 52.dp else 60.dp

        // Full-bleed artwork or missing-artwork vertical gradient fallback (LD3/R1;->h)
        var cumulativeDragX by remember(song?.id) { mutableFloatStateOf(0f) }
        val swipeModifier = if (!controlsEnabled) {
            Modifier.fillMaxSize()
        } else {
            Modifier
                .fillMaxSize()
                .pointerInput(song?.id, onNext, onPrevious) {
                    detectHorizontalDragGestures(
                        onDragStart = { cumulativeDragX = 0f },
                        onHorizontalDrag = { _, dragAmount -> cumulativeDragX += dragAmount },
                        onDragEnd = {
                            if (cumulativeDragX <= -96f) {
                                onNext()
                            } else if (cumulativeDragX >= 96f) {
                                onPrevious()
                            }
                            cumulativeDragX = 0f
                        },
                        onDragCancel = { cumulativeDragX = 0f }
                    )
                }
        }

        Box(
            modifier = swipeModifier.testTag("now_playing_artwork")
        ) {
            if (!song?.artworkPath.isNullOrBlank()) {
                AsyncImage(
                    model = File(song!!.artworkPath!!),
                    contentDescription = "Album artwork for ${song.album}",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxSize()
                        .testTag("now_playing_artwork_content")
                )
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(
                                    palette.dominant.copy(alpha = 0.45f),
                                    Color.Black
                                )
                            )
                        )
                        .testTag("now_playing_artwork_content"),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.MusicNote,
                        contentDescription = null,
                        tint = Color.White.copy(alpha = 0.18f),
                        modifier = Modifier.size(if (isCompactLandscape) 64.dp else 96.dp)
                    )
                }
            }
        }

        // Exact 5-stop vertical gradient scrim from reference APK LC4/d;->b
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0.00f to palette.darkBackdrop.copy(alpha = 0.62f),
                        0.22f to Color.Transparent,
                        0.50f to Color.Transparent,
                        0.74f to palette.darkBackdrop.copy(alpha = 0.78f),
                        1.00f to Color.Black.copy(alpha = 0.96f)
                    )
                )
        )

        val insetsModifier = if (isPreviewMode) {
            Modifier.fillMaxSize()
        } else {
            Modifier
                .fillMaxSize()
                .windowInsetsPadding(AppWindowInsets.screenContent)
        }

        Column(modifier = insetsModifier) {
            // Top bar aligned on the standard 8.dp edge grid matching Minimal & Settings
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 4.dp)
                    .height(48.dp)
                    .testTag("now_playing_top_bar"),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = onBack,
                    enabled = controlsEnabled,
                    modifier = Modifier.testTag("now_playing_back_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.KeyboardArrowDown,
                        contentDescription = "Back",
                        tint = Color.White
                    )
                }

                Spacer(modifier = Modifier.weight(1f))

                Row(
                    modifier = Modifier.testTag("now_playing_actions"),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (onOpenQueue != null && playbackState.queue.isNotEmpty()) {
                        IconButton(
                            onClick = { if (controlsEnabled) onOpenQueue() },
                            enabled = controlsEnabled,
                            modifier = Modifier.testTag("now_playing_queue_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.QueueMusic,
                                contentDescription = "Playing Queue",
                                tint = Color.White
                            )
                        }
                    }
                    if (onOpenThemePicker != null) {
                        IconButton(
                            onClick = { if (controlsEnabled) onOpenThemePicker() },
                            enabled = controlsEnabled,
                            modifier = Modifier.testTag("now_playing_theme_picker_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Checkroom,
                                contentDescription = "Player theme",
                                tint = Color.White
                            )
                        }
                    }
                    if (song != null) {
                        IconButton(
                            onClick = { if (controlsEnabled) onToggleFavorite(song) },
                            enabled = controlsEnabled,
                            modifier = Modifier.testTag("now_playing_favorite_button")
                        ) {
                            Icon(
                                imageVector = if (song.isFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                                contentDescription = "Toggle Favorite",
                                tint = if (song.isFavorite) palette.vibrant else Color.White
                            )
                        }
                        IconButton(
                            onClick = {
                                if (controlsEnabled) {
                                    onShowSongInfo(song)
                                }
                            },
                            enabled = controlsEnabled,
                            modifier = Modifier.testTag("now_playing_info_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Info,
                                contentDescription = "Song Information",
                                tint = Color.White
                            )
                        }
                    }
                }
            }

            if (song == null) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    Text("No track selected", color = Color.White.copy(alpha = 0.72f))
                }
                return@Column
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = horizontalPadding)
            ) {
                Spacer(modifier = Modifier.weight(1f))

                // Metadata block anchored in lower third over dark backdrop scrim
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("now_playing_song_info"),
                    horizontalAlignment = Alignment.Start
                ) {
                    val albumName = song.album.trim()
                    if (albumName.isNotEmpty()) {
                        val albumDisplay = albumName.uppercase(Locale.ROOT)
                        val albumStyle = MaterialTheme.typography.labelMedium.copy(
                            brush = albumTextBrush,
                            fontSize = 11.5.sp,
                            lineHeight = 15.sp,
                            letterSpacing = 0.3.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        ConditionalMarqueeText(
                            text = albumDisplay,
                            resetKey = song.id,
                            style = albumStyle,
                            color = Color.Unspecified,
                            modifier = Modifier
                                .semantics {
                                    albumGradientActive = true
                                    this.albumGradientColors = resolvedAlbumGradient
                                }
                                .testTag("now_playing_album_name")
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                    }

                    val titleStyle = if (isCompactPhone || isCompactLandscape) {
                        MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.SemiBold)
                    } else {
                        MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.SemiBold)
                    }
                    ConditionalMarqueeText(
                        text = song.title,
                        resetKey = song.id,
                        style = titleStyle,
                        color = Color.White,
                        modifier = Modifier.testTag("now_playing_song_title")
                    )

                    Spacer(modifier = Modifier.height(2.dp))

                    ConditionalMarqueeText(
                        text = song.displayArtist,
                        resetKey = song.id,
                        style = MaterialTheme.typography.bodyLarge,
                        color = Color.White.copy(alpha = 0.84f),
                        modifier = Modifier.testTag("now_playing_song_artist")
                    )
                }

                Spacer(modifier = Modifier.height(if (isCompactLandscape) 6.dp else 12.dp))

                // Seek bar & tabular timestamps (LC4/d;->b + LE3/f;->a)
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
                        colors = SliderDefaults.colors(
                            thumbColor = Color.White,
                            activeTrackColor = Color.White,
                            inactiveTrackColor = Color.White.copy(alpha = 0.28f)
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("now_playing_seek_slider")
                    )

                    val timeStyle = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 12.sp,
                        lineHeight = 16.sp,
                        letterSpacing = 0.2.sp,
                        fontFeatureSettings = "tnum"
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = formatDuration(sliderValue.toLong()),
                            style = timeStyle,
                            color = Color.White.copy(alpha = 0.78f),
                            modifier = Modifier.testTag("now_playing_current_time")
                        )
                        Text(
                            text = formatDuration(playbackState.durationMs),
                            style = timeStyle,
                            color = Color.White.copy(alpha = 0.78f),
                            modifier = Modifier.testTag("now_playing_total_time")
                        )
                    }
                }

                Spacer(modifier = Modifier.height(if (isCompactLandscape) 4.dp else 8.dp))

                // Transport controls (Lq0/c;->b): Shuffle, Prev, 60.dp Play/Pause, Next, Repeat
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = if (isCompactLandscape) 6.dp else 16.dp)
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
                            tint = if (playbackState.shuffleEnabled) palette.vibrant else Color.White.copy(alpha = 0.72f)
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
                            tint = Color.White,
                            modifier = Modifier.size(34.dp)
                        )
                    }

                    FilledIconButton(
                        onClick = onPlayPause,
                        enabled = controlsEnabled,
                        shape = CircleShape,
                        colors = IconButtonDefaults.filledIconButtonColors(
                            containerColor = Color.White,
                            contentColor = Color.Black,
                            disabledContainerColor = Color.White,
                            disabledContentColor = Color.Black
                        ),
                        modifier = Modifier
                            .size(playButtonSize)
                            .testTag("now_playing_play_pause")
                    ) {
                        Icon(
                            imageVector = if (playbackState.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                            contentDescription = if (playbackState.isPlaying) "Pause" else "Play",
                            modifier = Modifier.size(32.dp)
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
                            tint = Color.White,
                            modifier = Modifier.size(34.dp)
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
                            tint = if (playbackState.repeatMode != RepeatMode.OFF) palette.vibrant else Color.White.copy(alpha = 0.72f)
                        )
                    }
                }
            }
        }
    }
}

/**
 * Faithful companion Vinyl theme from reference APK LC4/d;->e with properly pivoted tonearm,
 * responsive portrait/landscape layout, and consistent header/control alignment.
 */
@Composable
fun VinylPlayerContent(
    playbackState: PlaybackState,
    palette: DynamicArtworkColors,
    onBack: () -> Unit,
    onOpenThemePicker: (() -> Unit)?,
    onOpenQueue: (() -> Unit)? = null,
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    onSeek: (Long) -> Unit,
    onToggleShuffle: () -> Unit,
    onCycleRepeat: () -> Unit,
    onToggleFavorite: (Song) -> Unit,
    onShowSongInfo: (Song) -> Unit,
    isPreviewMode: Boolean = false,
    isInteractive: Boolean = true
) {
    val song = playbackState.currentSong
    val controlsEnabled = isInteractive && !isPreviewMode
    var isDraggingSlider by remember { mutableStateOf(false) }
    var dragPositionMs by remember { mutableFloatStateOf(0f) }

    val primaryText = Color(0xFFF3F0EA)
    val secondaryText = Color(0xFFA09DA8)

    val discAngle = if (playbackState.isPlaying && !isPreviewMode) {
        val infinite = rememberInfiniteTransition(label = "vinylSpin")
        val angle by infinite.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 12000, easing = LinearEasing),
                repeatMode = AnimRepeatMode.Restart
            ),
            label = "spin"
        )
        angle
    } else {
        0f
    }

    val tonearmAngle by animateFloatAsState(
        targetValue = if (playbackState.isPlaying) 24f else 2f,
        animationSpec = tween(durationMillis = 420),
        label = "tonearm"
    )

    val insetsModifier = if (isPreviewMode) {
        Modifier.fillMaxSize()
    } else {
        Modifier
            .fillMaxSize()
            .windowInsetsPadding(AppWindowInsets.screenContent)
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        palette.darkBackdrop,
                        Color(0xFF0D0C10)
                    )
                )
            )
            .testTag("now_playing_vinyl")
    ) {
        val isTablet = maxWidth >= 600.dp
        val isCompactPhone = maxWidth < 360.dp
        val isCompactLandscape = maxWidth > maxHeight && maxHeight < 480.dp
        val horizontalPadding = when {
            isTablet -> 28.dp
            isCompactPhone -> 14.dp
            else -> 20.dp
        }
        val playButtonSize = if (isCompactPhone || isCompactLandscape) 52.dp else 60.dp

        Column(
            modifier = insetsModifier,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Top bar aligned on the standard 8.dp edge grid matching Minimal & Immersive Full
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 4.dp)
                    .height(48.dp)
                    .testTag("now_playing_top_bar"),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = onBack,
                    enabled = controlsEnabled,
                    modifier = Modifier.testTag("now_playing_back_button")
                ) {
                    Icon(Icons.Default.KeyboardArrowDown, contentDescription = "Back", tint = primaryText)
                }
                Spacer(modifier = Modifier.weight(1f))
                Row(
                    modifier = Modifier.testTag("now_playing_actions"),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (onOpenQueue != null && playbackState.queue.isNotEmpty()) {
                        IconButton(
                            onClick = { if (controlsEnabled) onOpenQueue() },
                            enabled = controlsEnabled,
                            modifier = Modifier.testTag("now_playing_queue_button")
                        ) {
                            Icon(Icons.AutoMirrored.Filled.QueueMusic, contentDescription = "Playing Queue", tint = primaryText)
                        }
                    }
                    if (onOpenThemePicker != null) {
                        IconButton(
                            onClick = { if (controlsEnabled) onOpenThemePicker() },
                            enabled = controlsEnabled,
                            modifier = Modifier.testTag("now_playing_theme_picker_button")
                        ) {
                            Icon(Icons.Default.Checkroom, contentDescription = "Player theme", tint = primaryText)
                        }
                    }
                    if (song != null) {
                        IconButton(
                            onClick = { if (controlsEnabled) onToggleFavorite(song) },
                            enabled = controlsEnabled,
                            modifier = Modifier.testTag("now_playing_favorite_button")
                        ) {
                            Icon(
                                imageVector = if (song.isFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                                contentDescription = "Toggle Favorite",
                                tint = if (song.isFavorite) palette.vibrant else primaryText
                            )
                        }
                        IconButton(
                            onClick = {
                                if (controlsEnabled) {
                                    onShowSongInfo(song)
                                }
                            },
                            enabled = controlsEnabled,
                            modifier = Modifier.testTag("now_playing_info_button")
                        ) {
                            Icon(Icons.Default.Info, contentDescription = "Song Information", tint = primaryText)
                        }
                    }
                }
            }

            if (song == null) {
                Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    Text("No track selected", color = secondaryText)
                }
                return@Column
            }

            val vinylPlatter: @Composable (Modifier) -> Unit = { platterModifier ->
                BoxWithConstraints(
                    modifier = platterModifier,
                    contentAlignment = Alignment.Center
                ) {
                    val discSize = minOf(maxWidth, maxHeight) * 0.84f
                    Box(
                        modifier = Modifier
                            .size(discSize)
                            .testTag("now_playing_artwork"),
                        contentAlignment = Alignment.Center
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer { rotationZ = discAngle }
                                .clip(CircleShape)
                                .background(Color(0xFF141418)),
                            contentAlignment = Alignment.Center
                        ) {
                            Canvas(modifier = Modifier.fillMaxSize()) {
                                val cx = size.width / 2f
                                val cy = size.height / 2f
                                val maxR = size.minDimension / 2f
                                for (step in 3..8) {
                                    drawCircle(
                                        color = Color.White.copy(alpha = 0.06f),
                                        radius = maxR * (step / 9.2f),
                                        center = Offset(cx, cy),
                                        style = Stroke(width = 1.5f)
                                    )
                                }
                            }
                            Box(
                                modifier = Modifier
                                    .fillMaxSize(0.46f)
                                    .clip(CircleShape)
                                    .background(palette.dominant.copy(alpha = 0.6f)),
                                contentAlignment = Alignment.Center
                            ) {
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
                                    Icon(
                                        imageVector = Icons.Default.MusicNote,
                                        contentDescription = null,
                                        tint = primaryText.copy(alpha = 0.7f),
                                        modifier = Modifier
                                            .size(36.dp)
                                            .testTag("now_playing_artwork_content")
                                    )
                                }
                                Box(
                                    modifier = Modifier
                                        .size(14.dp)
                                        .clip(CircleShape)
                                        .background(Color(0xFF0D0C10))
                                )
                            }
                        }

                        // Tonearm pivots cleanly around its mount base (0.78f, 0.22f)
                        Canvas(
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .size(discSize * 0.36f)
                                .graphicsLayer {
                                    transformOrigin = TransformOrigin(0.78f, 0.22f)
                                    rotationZ = tonearmAngle
                                }
                        ) {
                            drawCircle(
                                color = Color(0xFFD5D2CA),
                                radius = size.minDimension * 0.14f,
                                center = Offset(size.width * 0.78f, size.height * 0.22f)
                            )
                            drawLine(
                                color = Color(0xFFD5D2CA),
                                start = Offset(size.width * 0.78f, size.height * 0.22f),
                                end = Offset(size.width * 0.22f, size.height * 0.85f),
                                strokeWidth = 5f,
                                cap = StrokeCap.Round
                            )
                        }
                    }
                }
            }

            val vinylMetadataAndControls: @Composable (Modifier, Alignment.Horizontal) -> Unit = { mod, textAlign ->
                Column(
                    modifier = mod,
                    horizontalAlignment = textAlign,
                    verticalArrangement = Arrangement.SpaceEvenly
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("now_playing_song_info"),
                        horizontalAlignment = textAlign
                    ) {
                        ConditionalMarqueeText(
                            text = song.title,
                            resetKey = song.id,
                            style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = primaryText,
                            modifier = Modifier.testTag("now_playing_song_title")
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        ConditionalMarqueeText(
                            text = song.displayArtist,
                            resetKey = song.id,
                            style = MaterialTheme.typography.bodyLarge,
                            color = secondaryText,
                            modifier = Modifier.testTag("now_playing_song_artist")
                        )
                    }

                    Spacer(modifier = Modifier.height(if (isCompactLandscape) 8.dp else 14.dp))

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("now_playing_progress")
                    ) {
                        val safeDuration = playbackState.durationMs.coerceAtLeast(1L)
                        val sliderValue = if (isDraggingSlider) dragPositionMs else playbackState.positionMs.coerceIn(0L, safeDuration).toFloat()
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
                            colors = SliderDefaults.colors(
                                thumbColor = palette.vibrant,
                                activeTrackColor = palette.vibrant,
                                inactiveTrackColor = primaryText.copy(alpha = 0.22f)
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("now_playing_seek_slider")
                        )
                        val timeStyle = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 12.sp,
                            lineHeight = 16.sp,
                            letterSpacing = 0.2.sp,
                            fontFeatureSettings = "tnum"
                        )
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(
                                text = formatDuration(sliderValue.toLong()),
                                style = timeStyle,
                                color = secondaryText,
                                modifier = Modifier.testTag("now_playing_current_time")
                            )
                            Text(
                                text = formatDuration(playbackState.durationMs),
                                style = timeStyle,
                                color = secondaryText,
                                modifier = Modifier.testTag("now_playing_total_time")
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(if (isCompactLandscape) 6.dp else 10.dp))

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = if (isCompactLandscape) 6.dp else 16.dp)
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
                                tint = if (playbackState.shuffleEnabled) palette.vibrant else secondaryText
                            )
                        }
                        IconButton(
                            onClick = onPrevious,
                            enabled = controlsEnabled,
                            modifier = Modifier.testTag("now_playing_previous")
                        ) {
                            Icon(Icons.Default.SkipPrevious, contentDescription = "Previous", tint = primaryText, modifier = Modifier.size(34.dp))
                        }
                        FilledIconButton(
                            onClick = onPlayPause,
                            enabled = controlsEnabled,
                            shape = CircleShape,
                            colors = IconButtonDefaults.filledIconButtonColors(
                                containerColor = palette.vibrant,
                                contentColor = Color.Black,
                                disabledContainerColor = palette.vibrant,
                                disabledContentColor = Color.Black
                            ),
                            modifier = Modifier
                                .size(playButtonSize)
                                .testTag("now_playing_play_pause")
                        ) {
                            Icon(
                                imageVector = if (playbackState.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                contentDescription = if (playbackState.isPlaying) "Pause" else "Play",
                                modifier = Modifier.size(32.dp)
                            )
                        }
                        IconButton(
                            onClick = onNext,
                            enabled = controlsEnabled,
                            modifier = Modifier.testTag("now_playing_next")
                        ) {
                            Icon(Icons.Default.SkipNext, contentDescription = "Next", tint = primaryText, modifier = Modifier.size(34.dp))
                        }
                        IconButton(
                            onClick = onCycleRepeat,
                            enabled = controlsEnabled,
                            modifier = Modifier.testTag("now_playing_repeat")
                        ) {
                            val icon = if (playbackState.repeatMode == RepeatMode.ONE) Icons.Default.RepeatOne else Icons.Default.Repeat
                            Icon(
                                imageVector = icon,
                                contentDescription = "Repeat",
                                tint = if (playbackState.repeatMode != RepeatMode.OFF) palette.vibrant else secondaryText
                            )
                        }
                    }
                }
            }

            if (isCompactLandscape) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(horizontal = horizontalPadding),
                    horizontalArrangement = Arrangement.spacedBy(20.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    vinylPlatter(
                        Modifier
                            .weight(0.45f)
                            .fillMaxHeight()
                    )
                    vinylMetadataAndControls(
                        Modifier
                            .weight(0.55f)
                            .fillMaxHeight(),
                        Alignment.Start
                    )
                }
            } else {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(horizontal = horizontalPadding),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    vinylPlatter(
                        Modifier
                            .weight(1f)
                            .fillMaxWidth()
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    vinylMetadataAndControls(Modifier.fillMaxWidth(), Alignment.CenterHorizontally)
                }
            }
        }
    }
}
