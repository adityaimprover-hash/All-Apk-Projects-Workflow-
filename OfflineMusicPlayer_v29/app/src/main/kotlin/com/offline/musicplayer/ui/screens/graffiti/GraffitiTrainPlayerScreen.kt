package com.offline.musicplayer.ui.screens.graffiti

import android.graphics.RenderEffect
import android.graphics.Shader
import android.os.Build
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.Checkroom
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.KeyboardArrowDown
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.offline.musicplayer.R
import com.offline.musicplayer.core.model.PlaybackState
import com.offline.musicplayer.core.model.RepeatMode
import com.offline.musicplayer.core.model.Song
import com.offline.musicplayer.ui.components.ConditionalMarqueeText
import com.offline.musicplayer.ui.components.formatDuration
import com.offline.musicplayer.ui.theme.AppWindowInsets
import kotlin.math.roundToInt

private val GraffitiTeal = Color(0xFF2ED3C6)
private val GraffitiOrange = Color(0xFFFF7A2F)
private val GraffitiNight = Color(0xFF0B0F1A)

private data class PathPairedArtwork(
    val path: String?,
    val bitmap: ImageBitmap?
)

@Composable
fun GraffitiTrainPlayerContent(
    playbackState: PlaybackState,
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
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val song = playbackState.currentSong
    val controlsEnabled = isInteractive && !isPreviewMode

    val engine = remember(scope) { GraffitiTrainAnimationEngine(scope) }
    var pendingDirection by remember { mutableStateOf<TrackChangeDirection?>(null) }
    var lastObservedQueueIndex by remember { mutableIntStateOf(playbackState.currentIndex) }
    var isDraggingSlider by remember { mutableStateOf(false) }
    var dragPositionMs by remember { mutableFloatStateOf(0f) }

    val assets by produceState<GraffitiThemeAssets?>(
        initialValue = GraffitiThemeAssets.getCachedOrNull(),
        context
    ) {
        value = GraffitiThemeAssets.load(
            resources = context.resources,
            backdropRes = R.drawable.graffiti_subway_backdrop,
            trainRes = R.drawable.graffiti_train_carriage,
            idleSheetRes = R.drawable.graffiti_dj_sheet_idle,
            actionSheetRes = R.drawable.graffiti_dj_sheet_action,
            vfxRes = R.drawable.graffiti_vfx_atlas
        )
    }

    // Path-paired artwork state guarantees a newly selected song NEVER briefly shows
    // the previous song's bitmap while decoding asynchronously or when artwork is missing.
    val artworkPath = song?.artworkPath
    var loadedArtwork by remember {
        mutableStateOf(
            PathPairedArtwork(
                path = artworkPath,
                bitmap = GraffitiArtworkBitmapCache.getCached(artworkPath)
            )
        )
    }

    LaunchedEffect(artworkPath) {
        val cached = GraffitiArtworkBitmapCache.getCached(artworkPath)
        loadedArtwork = PathPairedArtwork(path = artworkPath, bitmap = cached)
        if (!artworkPath.isNullOrBlank()) {
            val resolved = GraffitiArtworkBitmapCache.load(artworkPath)
            loadedArtwork = PathPairedArtwork(path = artworkPath, bitmap = resolved)
        }
    }

    val resolvedArtwork: ImageBitmap? = if (loadedArtwork.path == artworkPath) {
        loadedArtwork.bitmap
    } else {
        GraffitiArtworkBitmapCache.getCached(artworkPath)
    }

    // Lifecycle-aware loop management: pauses cleanly in background and disposes on screen exit.
    DisposableEffect(engine, lifecycleOwner, isPreviewMode) {
        if (!isPreviewMode && lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
            engine.startLoop()
        }
        val observer = LifecycleEventObserver { _, event ->
            if (isPreviewMode) return@LifecycleEventObserver
            when (event) {
                Lifecycle.Event.ON_RESUME -> engine.startLoop()
                Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP -> engine.stopLoop()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            engine.stopLoop()
        }
    }

    LaunchedEffect(playbackState.isPlaying) {
        engine.syncPlaybackState(playbackState.isPlaying)
    }

    LaunchedEffect(song?.id, resolvedArtwork, isPreviewMode) {
        val inferredDirection = pendingDirection ?: if (
            playbackState.currentIndex >= 0 &&
            lastObservedQueueIndex >= 0 &&
            playbackState.currentIndex < lastObservedQueueIndex
        ) {
            TrackChangeDirection.PREVIOUS
        } else {
            TrackChangeDirection.NEXT
        }

        if (song?.id != engine.currentSongKey) {
            pendingDirection = null
            lastObservedQueueIndex = playbackState.currentIndex
        }

        engine.bindInitialOrUpdatedArtwork(
            songKey = song?.id,
            artwork = resolvedArtwork,
            direction = inferredDirection,
            animateTransition = !isPreviewMode
        )
    }

    val triggerNext: () -> Unit = {
        if (controlsEnabled) {
            pendingDirection = TrackChangeDirection.NEXT
            onNext()
        }
    }
    val triggerPrevious: () -> Unit = {
        if (controlsEnabled) {
            pendingDirection = TrackChangeDirection.PREVIOUS
            onPrevious()
        }
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(GraffitiNight)
            .testTag("now_playing_graffiti_train")
    ) {
        val isCompactLandscape = maxWidth > maxHeight && maxHeight < 500.dp
        val isCompactPhone = maxWidth < 360.dp
        val horizontalPadding = if (isCompactPhone) 14.dp else 20.dp

        var cumulativeDragX by remember(song?.id) { mutableFloatStateOf(0f) }
        val stageModifier = if (!controlsEnabled) {
            Modifier.fillMaxSize()
        } else {
            Modifier
                .fillMaxSize()
                .pointerInput(song?.id, onNext, onPrevious) {
                    detectHorizontalDragGestures(
                        onDragStart = { cumulativeDragX = 0f },
                        onHorizontalDrag = { _, dragAmount -> cumulativeDragX += dragAmount },
                        onDragEnd = {
                            if (cumulativeDragX <= -84f) triggerNext()
                            else if (cumulativeDragX >= 84f) triggerPrevious()
                            cumulativeDragX = 0f
                        },
                        onDragCancel = { cumulativeDragX = 0f }
                    )
                }
        }

        // ANIMATED 4-LAYER STAGE (Backdrop -> Moving Train + Artwork -> VFX -> DJ Graffiti)
        Box(
            modifier = stageModifier.testTag("now_playing_artwork")
        ) {
            val loaded = assets
            if (loaded != null) {
                // LAYER 0: Twilight Urban Railway Environment Backdrop
                Canvas(
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            translationX = engine.backdropParallaxPx
                            scaleX = 1.06f
                            scaleY = 1.06f
                        }
                ) {
                    val (srcOff, srcSize) = computeCenterCropSrc(
                        bitmap = loaded.backdrop,
                        targetAspect = size.width / size.height.coerceAtLeast(1f)
                    )
                    drawImage(
                        image = loaded.backdrop,
                        srcOffset = srcOff,
                        srcSize = srcSize,
                        dstOffset = IntOffset.Zero,
                        dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt())
                    )
                }

                // LAYER 1: Independently Animated Subway Train Carriages + Dynamic Album Cover
                Canvas(
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            val blur = engine.trainBlurRadiusPx
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && blur > 0.75f) {
                                renderEffect = RenderEffect
                                    .createBlurEffect(blur, 0.5f, Shader.TileMode.DECAL)
                                    .asComposeRenderEffect()
                            }
                        }
                        .testTag("now_playing_artwork_content")
                ) {
                    val trainWidth = if (isCompactLandscape) size.width * 0.78f else size.width * 1.38f
                    val trainAspect = loaded.trainCarriage.width.toFloat() /
                        loaded.trainCarriage.height.toFloat()
                    val trainHeight = trainWidth / trainAspect
                    val baseLeft = if (isCompactLandscape) {
                        size.width * 0.04f
                    } else {
                        (size.width - trainWidth) / 2f
                    }
                    val trackTop = if (isCompactLandscape) size.height * 0.24f else size.height * 0.30f

                    val fallbackBlur = if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
                        engine.trainBlurRadiusPx / 26f
                    } else 0f

                    if (engine.isTrainTransitionActive) {
                        drawTrainCarriageWithArtwork(
                            trainBitmap = loaded.trainCarriage,
                            artwork = engine.outgoingArtwork,
                            left = baseLeft + engine.outgoingTrainOffsetX * size.width,
                            top = trackTop,
                            width = trainWidth,
                            height = trainHeight,
                            blurFallbackStrength = fallbackBlur
                        )
                    }

                    drawTrainCarriageWithArtwork(
                        trainBitmap = loaded.trainCarriage,
                        artwork = engine.currentArtwork,
                        left = baseLeft + engine.incomingTrainOffsetX * size.width,
                        top = trackTop,
                        width = trainWidth,
                        height = trainHeight,
                        blurFallbackStrength = fallbackBlur
                    )
                }

                // LAYER 2: Spray Mist, Splatter & Train Speed-Streak VFX Layer
                Canvas(modifier = Modifier.fillMaxSize()) {
                    @Suppress("UNUSED_VARIABLE")
                    val frameTick = engine.particleFrameTick
                    val cellW = loaded.vfxAtlas.width / GraffitiThemeAssets.VFX_COLS
                    val cellH = loaded.vfxAtlas.height / GraffitiThemeAssets.VFX_ROWS

                    for (p in engine.particles) {
                        if (!p.active) continue
                        val progress = (p.life / p.maxLife).coerceIn(0f, 1f)
                        val alpha = (1f - progress).coerceIn(0f, 1f)
                        val dstW = (size.width * 0.22f * p.scale).roundToInt().coerceAtLeast(1)
                        val dstH = (dstW * (cellH.toFloat() / cellW)).roundToInt().coerceAtLeast(1)
                        val cx = (p.x * size.width - dstW / 2f).roundToInt()
                        val cy = (p.y * size.height - dstH / 2f).roundToInt()

                        drawImage(
                            image = loaded.vfxAtlas,
                            srcOffset = IntOffset(p.vfxCol * cellW, p.vfxRow * cellH),
                            srcSize = IntSize(cellW, cellH),
                            dstOffset = IntOffset(cx, cy),
                            dstSize = IntSize(dstW, dstH),
                            alpha = alpha
                        )
                    }
                }

                // LAYER 3: Foreground DJ Graffiti Animated Sprite Layer (foot-anchored scaling)
                Canvas(
                    modifier = Modifier
                        .fillMaxSize()
                        .testTag("graffiti_dj_character_canvas")
                ) {
                    val cell = engine.activeSpriteCell
                    val sheet = if (cell.sheetIndex == 0) loaded.djIdleSheet else loaded.djActionSheet
                    val cellW = sheet.width / GraffitiThemeAssets.DJ_SHEET_COLS
                    val cellH = sheet.height / GraffitiThemeAssets.DJ_SHEET_ROWS

                    val baseHeight = if (isCompactLandscape) size.height * 0.52f else size.height * 0.32f
                    val baseWidth = baseHeight * (cellW.toFloat() / cellH.toFloat())
                    val footCenterX = size.width * 0.03f + baseWidth * 0.5f
                    val groundY = (if (isCompactLandscape) size.height * 0.42f else size.height * 0.40f) + baseHeight

                    // Ground contact shadow stays anchored to concrete platform regardless of jump/squash
                    val jumpLiftRatio = (-engine.characterJumpOffsetY / 130f).coerceIn(0f, 1f)
                    val shadowWidth = baseWidth * (0.52f - jumpLiftRatio * 0.24f)
                    val shadowHeight = baseHeight * 0.07f
                    drawOval(
                        color = Color.Black.copy(alpha = 0.44f * (1f - jumpLiftRatio * 0.65f)),
                        topLeft = Offset(
                            x = footCenterX - shadowWidth / 2f,
                            y = groundY - baseHeight * 0.09f
                        ),
                        size = Size(width = shadowWidth, height = shadowHeight)
                    )

                    // Foot-pivoted squash/stretch + vertical jump offset
                    val scaledW = (baseWidth * engine.characterScaleX).coerceAtLeast(1f)
                    val scaledH = (baseHeight * engine.characterScaleY).coerceAtLeast(1f)
                    val drawLeft = footCenterX - scaledW / 2f
                    val drawTop = groundY - scaledH + engine.characterJumpOffsetY

                    drawImage(
                        image = sheet,
                        srcOffset = IntOffset(cell.col * cellW, cell.row * cellH),
                        srcSize = IntSize(cellW, cellH),
                        dstOffset = IntOffset(drawLeft.roundToInt(), drawTop.roundToInt()),
                        dstSize = IntSize(scaledW.roundToInt().coerceAtLeast(1), scaledH.roundToInt().coerceAtLeast(1))
                    )
                }
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(Color(0xFF152542), GraffitiNight)
                            )
                        )
                        .testTag("now_playing_artwork_content")
                )
            }
        }

        // Readability scrim over top edge & dark lower concrete platform
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0.00f to Color(0x990A0E17),
                        0.16f to Color.Transparent,
                        0.58f to Color.Transparent,
                        0.76f to Color(0xCC0A0E17),
                        1.00f to Color(0xF5070A11)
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
                            onClick = { if (controlsEnabled) onShowSongInfo(song) },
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
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("No track selected", color = Color.White.copy(alpha = 0.72f))
                }
                return@Column
            }

            val controlsPanel: @Composable (Modifier) -> Unit = { panelModifier ->
                Column(
                    modifier = panelModifier
                        .padding(horizontal = horizontalPadding, vertical = if (isCompactLandscape) 4.dp else 12.dp),
                    verticalArrangement = Arrangement.Bottom
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("now_playing_song_info"),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            if (song.album.isNotBlank()) {
                                ConditionalMarqueeText(
                                    text = song.album.trim(),
                                    resetKey = song.id,
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                    color = GraffitiOrange,
                                    modifier = Modifier.testTag("now_playing_album_name")
                                )
                            }
                            ConditionalMarqueeText(
                                text = song.title,
                                resetKey = song.id,
                                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                                color = Color.White,
                                modifier = Modifier.testTag("now_playing_song_title")
                            )
                            ConditionalMarqueeText(
                                text = song.displayArtist,
                                resetKey = song.id,
                                style = MaterialTheme.typography.bodyMedium,
                                color = Color(0xFFB7EDE9),
                                modifier = Modifier.testTag("now_playing_song_artist")
                            )
                        }

                        Spacer(modifier = Modifier.width(4.dp))

                        IconButton(
                            onClick = { if (controlsEnabled) onToggleFavorite(song) },
                            enabled = controlsEnabled,
                            modifier = Modifier.testTag("now_playing_favorite_button")
                        ) {
                            Icon(
                                imageVector = if (song.isFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                                contentDescription = "Toggle Favorite",
                                tint = if (song.isFavorite) GraffitiOrange else Color.White.copy(alpha = 0.85f)
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(if (isCompactLandscape) 2.dp else 8.dp))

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
                            thumbColor = GraffitiOrange,
                            activeTrackColor = GraffitiTeal,
                            inactiveTrackColor = Color.White.copy(alpha = 0.25f)
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        val timeStyle = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum")
                        Text(
                            text = formatDuration(sliderValue.toLong()),
                            style = timeStyle,
                            color = Color.White.copy(alpha = 0.82f),
                            modifier = Modifier.testTag("now_playing_current_time")
                        )
                        Text(
                            text = formatDuration(playbackState.durationMs),
                            style = timeStyle,
                            color = Color.White.copy(alpha = 0.82f),
                            modifier = Modifier.testTag("now_playing_total_time")
                        )
                    }

                    Spacer(modifier = Modifier.height(if (isCompactLandscape) 2.dp else 10.dp))

                    val playButtonSize = if (isCompactLandscape || isCompactPhone) 52.dp else 62.dp
                    Row(
                        modifier = Modifier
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
                                tint = if (playbackState.shuffleEnabled) GraffitiTeal else Color.White.copy(alpha = 0.72f)
                            )
                        }

                        IconButton(
                            onClick = triggerPrevious,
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
                                containerColor = GraffitiTeal,
                                contentColor = GraffitiNight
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
                            onClick = triggerNext,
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
                                tint = if (playbackState.repeatMode != RepeatMode.OFF) GraffitiTeal else Color.White.copy(alpha = 0.72f)
                            )
                        }
                    }
                }
            }

            if (isCompactLandscape) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    verticalAlignment = Alignment.Bottom
                ) {
                    Spacer(modifier = Modifier.weight(0.45f))
                    controlsPanel(
                        Modifier
                            .weight(0.55f)
                            .fillMaxHeight()
                    )
                }
            } else {
                Spacer(modifier = Modifier.weight(1f))
                controlsPanel(Modifier.fillMaxWidth())
            }
        }
    }
}

private fun DrawScope.drawTrainCarriageWithArtwork(
    trainBitmap: ImageBitmap,
    artwork: ImageBitmap?,
    left: Float,
    top: Float,
    width: Float,
    height: Float,
    blurFallbackStrength: Float
) {
    val dstOff = IntOffset(left.roundToInt(), top.roundToInt())
    val dstSize = IntSize(width.roundToInt().coerceAtLeast(1), height.roundToInt().coerceAtLeast(1))

    if (blurFallbackStrength > 0.1f) {
        val smearPx = (blurFallbackStrength * 28f).roundToInt()
        drawImage(
            image = trainBitmap,
            dstOffset = IntOffset(dstOff.x - smearPx, dstOff.y),
            dstSize = dstSize,
            alpha = 0.24f * blurFallbackStrength
        )
        drawImage(
            image = trainBitmap,
            dstOffset = IntOffset(dstOff.x + smearPx, dstOff.y),
            dstSize = dstSize,
            alpha = 0.24f * blurFallbackStrength
        )
    }

    drawImage(
        image = trainBitmap,
        dstOffset = dstOff,
        dstSize = dstSize
    )

    val slot = GraffitiThemeAssets.TRAIN_ARTWORK_SLOT
    val panelLeft = left + width * slot.left
    val panelTop = top + height * slot.top
    val panelW = width * (slot.right - slot.left)
    val panelH = height * (slot.bottom - slot.top)
    if (panelW < 1f || panelH < 1f) return

    // Strictly clip album cover & subtle inner vignette to the recessed train display panel bounds.
    clipRect(
        left = panelLeft,
        top = panelTop,
        right = panelLeft + panelW,
        bottom = panelTop + panelH
    ) {
        if (artwork != null) {
            val (srcOff, srcSize) = computeCenterCropSrc(
                bitmap = artwork,
                targetAspect = panelW / panelH
            )
            drawImage(
                image = artwork,
                srcOffset = srcOff,
                srcSize = srcSize,
                dstOffset = IntOffset(panelLeft.roundToInt(), panelTop.roundToInt()),
                dstSize = IntSize(panelW.roundToInt().coerceAtLeast(1), panelH.roundToInt().coerceAtLeast(1))
            )
            drawRect(
                brush = Brush.verticalGradient(
                    colors = listOf(
                        Color.Black.copy(alpha = 0.26f),
                        Color.Transparent,
                        Color.Black.copy(alpha = 0.26f)
                    ),
                    startY = panelTop,
                    endY = panelTop + panelH
                ),
                topLeft = Offset(panelLeft, panelTop),
                size = Size(panelW, panelH)
            )
        } else {
            drawRect(
                brush = Brush.linearGradient(
                    colors = listOf(Color(0xFF142433), Color(0xFF1D4E56), Color(0xFF421F3D)),
                    start = Offset(panelLeft, panelTop),
                    end = Offset(panelLeft + panelW, panelTop + panelH)
                ),
                topLeft = Offset(panelLeft, panelTop),
                size = Size(panelW, panelH)
            )
        }
    }
}
