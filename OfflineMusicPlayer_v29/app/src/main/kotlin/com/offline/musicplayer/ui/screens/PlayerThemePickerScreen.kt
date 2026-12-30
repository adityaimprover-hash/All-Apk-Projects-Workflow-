package com.offline.musicplayer.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.offline.musicplayer.core.model.PlaybackState
import com.offline.musicplayer.core.model.RepeatMode
import com.offline.musicplayer.core.model.Song
import com.offline.musicplayer.ui.components.ArtworkPaletteExtractor
import com.offline.musicplayer.ui.components.ArtworkPaletteProvider
import com.offline.musicplayer.ui.components.rememberDynamicArtworkColors
import com.offline.musicplayer.ui.theme.AppWindowInsets
import com.offline.musicplayer.ui.theme.PlayerTheme
import kotlinx.coroutines.launch
import kotlin.math.abs

private val PickerAccentOrange = Color(0xFFFF9800)
private val PickerMidBackground = Color(0xFF14151B)

/**
 * Faithful recreation of the reference APK's Player Theme Picker (LD3/o2, LD3/m2, LD3/n2):
 * - Animated 3-stop vertical gradient background per theme
 * - Top bar with Back arrow and centered "Player theme" title
 * - HorizontalPager with live miniature previews of Minimal, Immersive Full, and Vinyl
 * - Scale (0.90 -> 1.0) & alpha (0.70 -> 1.0) page focus transform + 26.dp rounded bezel
 * - Top-right orange "ACTIVE" badge with checkmark on the currently applied theme
 * - Active theme label, orange pill/dot page indicator, and full-width orange APPLY / APPLIED pill button
 */
@Composable
fun PlayerThemePickerScreen(
    selectedTheme: PlayerTheme,
    playbackState: PlaybackState,
    onApplyTheme: (PlayerTheme) -> Unit,
    onBack: () -> Unit,
    paletteProvider: ArtworkPaletteProvider = ArtworkPaletteExtractor
) {
    val themes = PlayerTheme.pickerOrder
    val initialPage = remember(selectedTheme) {
        themes.indexOf(selectedTheme).coerceAtLeast(0)
    }
    val pagerState = rememberPagerState(initialPage = initialPage, pageCount = { themes.size })
    val scope = rememberCoroutineScope()

    val focusedIndex = pagerState.currentPage.coerceIn(0, themes.lastIndex)
    val focusedTheme = themes[focusedIndex]
    val isFocusedThemeApplied = focusedTheme == selectedTheme

    // Preview playback state falls back gracefully when no song is currently active
    val previewPlaybackState = remember(playbackState) {
        if (playbackState.currentSong != null) {
            playbackState
        } else {
            PlaybackState(
                currentSong = Song(
                    id = 1L,
                    contentUri = "",
                    filePath = "",
                    folderPath = "",
                    folderName = "Music",
                    title = "No songs playing",
                    artist = "Play a track to preview artwork",
                    album = "Music",
                    albumArtist = "",
                    genre = "",
                    year = 0,
                    trackNumber = 1,
                    discNumber = "1",
                    composer = "",
                    durationMs = 240_000L,
                    bitrateKbps = 320,
                    sampleRateHz = 48000,
                    audioCodec = "FLAC",
                    artworkPath = null,
                    dateAddedSec = 0L,
                    dateModifiedSec = 0L,
                    fileSizeBytes = 0L,
                    isFavorite = false,
                    lastPlayedAtMs = 0L
                ),
                isPlaying = true,
                positionMs = 80_000L,
                durationMs = 240_000L,
                shuffleEnabled = false,
                repeatMode = RepeatMode.OFF
            )
        }
    }

    val palette = rememberDynamicArtworkColors(
        artworkPath = previewPlaybackState.currentSong?.artworkPath,
        fallbackAccent = MaterialTheme.colorScheme.primary
    )

    // Exact per-theme top/bottom background colors from reference APK LD3/o2
    val (targetBgTop, targetBgBottom) = when (focusedTheme) {
        PlayerTheme.MINIMAL -> palette.darkBackdrop to Color(0xFF0E0E12)
        PlayerTheme.IMMERSIVE_ARTWORK -> Color(0xFF10203A) to Color(0xFF242632)
        PlayerTheme.VINYL -> Color(0xFF28203B) to Color(0xFF472A1D)
        PlayerTheme.GRAFFITI_TRAIN -> Color(0xFF152542) to Color(0xFF2B1835)
    }

    val themeBgTop by animateColorAsState(
        targetValue = targetBgTop,
        animationSpec = tween(durationMillis = 320),
        label = "themeBgTop"
    )
    val themeBgBottom by animateColorAsState(
        targetValue = targetBgBottom,
        animationSpec = tween(durationMillis = 320),
        label = "themeBgBottom"
    )

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    0.00f to themeBgTop,
                    0.55f to PickerMidBackground,
                    1.00f to themeBgBottom
                )
            )
            .windowInsetsPadding(AppWindowInsets.screenContent)
            .testTag("player_theme_picker_screen")
    ) {
        val isTablet = maxWidth >= 600.dp
        val isLandscape = maxWidth > maxHeight
        val isCompactPhone = maxWidth < 360.dp
        val pagerHorizontalPadding = when {
            isTablet -> 150.dp
            isLandscape -> (maxWidth * 0.24f).coerceIn(96.dp, 180.dp)
            isCompactPhone -> 40.dp
            else -> 54.dp
        }

        Column(
            modifier = Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Top bar matching LD3/o2 (Back icon + centered "Player theme" title + 48.dp balance spacer)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 8.dp)
                    .testTag("player_theme_picker_top_bar"),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("player_theme_picker_back")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Back",
                        tint = Color.White
                    )
                }

                Text(
                    text = "Player theme",
                    style = MaterialTheme.typography.titleLarge.copy(
                        fontSize = 20.sp,
                        fontWeight = FontWeight.SemiBold
                    ),
                    color = Color.White,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("player_theme_picker_title")
                )

                Spacer(modifier = Modifier.width(48.dp))
            }

            Spacer(modifier = Modifier.height(8.dp))

            // HorizontalPager live theme previews (LD3/m2)
            HorizontalPager(
                state = pagerState,
                contentPadding = PaddingValues(horizontal = pagerHorizontalPadding),
                pageSpacing = 18.dp,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .testTag("player_theme_picker_pager")
            ) { page ->
                val theme = themes[page]
                val pageOffset = abs((pagerState.currentPage - page) + pagerState.currentPageOffsetFraction)
                    .coerceIn(0f, 1f)
                val focusFraction = 1f - pageOffset
                val cardScale = 0.90f + 0.10f * focusFraction
                val cardAlpha = 0.70f + 0.30f * focusFraction
                val isCentered = pageOffset < 0.25f
                val isThemeActive = theme == selectedTheme

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(vertical = 8.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .fillMaxHeight(0.94f)
                            .graphicsLayer {
                                scaleX = cardScale
                                scaleY = cardScale
                                alpha = cardAlpha
                            }
                            .clip(RoundedCornerShape(26.dp))
                            .border(
                                width = if (isCentered) 1.dp else 0.75.dp,
                                color = Color.White.copy(alpha = if (isCentered) 0.22f else 0.08f),
                                shape = RoundedCornerShape(26.dp)
                            )
                            .testTag("theme_preview_card_${theme.name.lowercase()}")
                    ) {
                        // Actual live theme preview (non-interactive so horizontal swipe stays smooth)
                        NowPlayingScreen(
                            playbackState = previewPlaybackState,
                            onBack = {},
                            onPlayPause = {},
                            onNext = {},
                            onPrevious = {},
                            onSeek = {},
                            onToggleShuffle = {},
                            onCycleRepeat = {},
                            onToggleFavorite = {},
                            onShowSongInfo = {},
                            paletteProvider = paletteProvider,
                            selectedTheme = theme,
                            onOpenThemePicker = null,
                            isPreviewMode = true
                        )

                        // Active badge matching reference APK LD3/m2 (top-end orange pill: Check + "ACTIVE")
                        if (isThemeActive) {
                            Row(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(10.dp)
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(PickerAccentOrange)
                                    .padding(horizontal = 8.dp, vertical = 3.dp)
                                    .testTag("theme_active_badge_${theme.name.lowercase()}"),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Check,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(11.dp)
                                )
                                Spacer(modifier = Modifier.width(3.dp))
                                Text(
                                    text = "ACTIVE",
                                    fontSize = 9.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White
                                )
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            // Focused theme name
            Text(
                text = focusedTheme.label,
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                color = Color.White,
                modifier = Modifier.testTag("player_theme_focused_label")
            )

            Spacer(modifier = Modifier.height(6.dp))

            // Page indicator dots (active: 16.dp x 5.dp orange pill, inactive: 5.dp x 5.dp translucent white)
            Row(
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.testTag("player_theme_picker_dots")
            ) {
                themes.forEachIndexed { index, theme ->
                    val isCurrent = index == focusedIndex
                    Box(
                        modifier = Modifier
                            .sizeIn(minWidth = 32.dp, minHeight = 32.dp)
                            .clip(CircleShape)
                            .clickable {
                                scope.launch { pagerState.animateScrollToPage(index) }
                            }
                            .testTag("theme_picker_dot_${theme.name.lowercase()}"),
                        contentAlignment = Alignment.Center
                    ) {
                        Box(
                            modifier = Modifier
                                .size(width = if (isCurrent) 16.dp else 5.dp, height = 5.dp)
                                .clip(CircleShape)
                                .background(
                                    if (isCurrent) PickerAccentOrange else Color.White.copy(alpha = 0.28f)
                                )
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            // Full-width orange pill button: APPLY / APPLIED (LD3/o2 + LD3/n2)
            Button(
                onClick = { onApplyTheme(focusedTheme) },
                shape = RoundedCornerShape(999.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = PickerAccentOrange,
                    contentColor = Color.White
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .height(54.dp)
                    .testTag("player_theme_apply_button")
            ) {
                Text(
                    text = if (isFocusedThemeApplied) "APPLIED" else "APPLY",
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.sp
                )
            }

            Spacer(modifier = Modifier.height(12.dp))
        }
    }
}
