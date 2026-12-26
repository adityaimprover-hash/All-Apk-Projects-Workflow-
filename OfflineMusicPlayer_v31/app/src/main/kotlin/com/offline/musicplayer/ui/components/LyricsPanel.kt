package com.offline.musicplayer.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.offline.musicplayer.core.model.LyricsStatus
import com.offline.musicplayer.core.model.LyricsUiState

/**
 * Automatic lyrics view embedded into the player. Shows the highlighted current line and,
 * when word-level timestamps exist, highlights the current word. Scrolls smoothly to the
 * active line without any manual lyrics button.
 */
@Composable
fun LyricsPanel(
    state: LyricsUiState,
    modifier: Modifier = Modifier,
    listState: LazyListState = rememberLazyListState(),
    lineHeight: Int = 3
) {
    val activeColor = MaterialTheme.colorScheme.primary
    val idleColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f)

    if (state.status == LyricsStatus.LOADING) {
        Box(modifier = modifier.testTag("lyrics_panel"), contentAlignment = Alignment.Center) {
            Text(
                text = "Finding lyrics…",
                style = MaterialTheme.typography.labelMedium,
                color = idleColor,
                modifier = Modifier.testTag("lyrics_status_loading")
            )
        }
        return
    }

    if (state.lines.isEmpty()) return

    val currentIndex = state.currentLineIndex.coerceAtLeast(0)
    LaunchedEffect(currentIndex, state.lines.size) {
        if (state.lines.isNotEmpty()) {
            val target = (currentIndex - 1).coerceIn(0, state.lines.lastIndex)
            runCatching { listState.animateScrollToItem(target) }
        }
    }

    LazyColumn(
        state = listState,
        modifier = modifier
            .fillMaxWidth()
            .height((lineHeight * 30).dp)
            .testTag("lyrics_panel")
    ) {
        items(state.lines.size) { index ->
            val line = state.lines[index]
            val isActive = index == state.currentLineIndex
            val color by animateColorAsState(
                targetValue = if (isActive) activeColor else idleColor,
                animationSpec = tween(220),
                label = "lyrics_line_color"
            )
            val annotated: AnnotatedString = if (isActive && line.words.isNotEmpty()) {
                buildAnnotatedString {
                    line.words.forEachIndexed { wIndex, word ->
                        val isWord = wIndex == state.currentWordIndex
                        if (isWord) {
                            withStyle(SpanStyle(fontWeight = FontWeight.Bold, color = activeColor)) {
                                append(word.text)
                            }
                        } else {
                            append(word.text)
                        }
                        if (wIndex != line.words.lastIndex) append(" ")
                    }
                }
            } else {
                AnnotatedString(line.text)
            }
            Text(
                text = annotated,
                style = MaterialTheme.typography.bodyMedium,
                color = if (isActive && line.words.isEmpty()) color else if (isActive) Color.Unspecified else idleColor,
                fontWeight = if (isActive) FontWeight.SemiBold else FontWeight.Normal,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp)
                    .testTag("lyrics_line_$index")
            )
        }
    }
}
