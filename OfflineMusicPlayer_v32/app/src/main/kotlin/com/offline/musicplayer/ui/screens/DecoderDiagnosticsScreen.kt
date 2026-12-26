package com.offline.musicplayer.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.offline.musicplayer.core.audio.decoder.DiagnosticTestStatus
import com.offline.musicplayer.core.audio.decoder.FormatDiagnosticResult
import com.offline.musicplayer.core.audio.decoder.NativeLibraryStatus
import com.offline.musicplayer.core.audio.decoder.SoundFontLoadStatus
import com.offline.musicplayer.ui.components.formatFileSize
import com.offline.musicplayer.ui.motion.MotionSpecs
import com.offline.musicplayer.ui.motion.depth3DCardEntrance
import com.offline.musicplayer.ui.motion.press3DTilt
import com.offline.musicplayer.ui.motion.tactileButton3D
import com.offline.musicplayer.ui.theme.AppWindowInsets
import com.offline.musicplayer.ui.viewmodel.DecoderDiagnosticsUiState
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DecoderDiagnosticsScreen(
    state: DecoderDiagnosticsUiState,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onClearResults: () -> Unit,
    onRunAllTests: () -> Unit,
    onRunSingleTest: (String) -> Unit,
    onRunSingleTestWithUri: (String, Uri) -> Unit
) {
    var pendingPickFormatId by remember { mutableStateOf<String?>(null) }

    val filePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        val fmt = pendingPickFormatId
        pendingPickFormatId = null
        if (uri != null && fmt != null) {
            onRunSingleTestWithUri(fmt, uri)
        }
    }

    val busy = state.isRunningAll || state.activeTestingFormatId != null
    val layoutDirection = LocalLayoutDirection.current

    Scaffold(
        contentWindowInsets = AppWindowInsets.screenContent,
        topBar = {
            TopAppBar(
                modifier = Modifier.testTag("diagnostics_top_bar"),
                windowInsets = AppWindowInsets.topBar,
                title = { Text("Decoder Diagnostics") },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.tactileButton3D()) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(onClick = onRefresh, enabled = !busy, modifier = Modifier.tactileButton3D(enabled = !busy)) {
                        Icon(Icons.Default.Refresh, contentDescription = "Refresh Diagnostics")
                    }
                    IconButton(onClick = onClearResults, enabled = !busy, modifier = Modifier.tactileButton3D(enabled = !busy)) {
                        Icon(Icons.Default.DeleteSweep, contentDescription = "Clear Test Results")
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(
                    top = padding.calculateTopPadding(),
                    start = padding.calculateStartPadding(layoutDirection),
                    end = padding.calculateEndPadding(layoutDirection)
                )
        ) {
            if (state.isRefreshing || state.isRunningAll) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }

            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("diagnostics_list"),
                contentPadding = PaddingValues(
                    start = 16.dp,
                    top = 16.dp,
                    end = 16.dp,
                    bottom = 16.dp + padding.calculateBottomPadding()
                ),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item(key = "engine_overview") {
                    EngineStatusCard(state = state)
                }

                item(key = "native_libraries") {
                    NativeLibrariesCard(libraries = state.nativeLibraries)
                }

                item(key = "soundfont_status") {
                    SoundFontStatusCard(
                        midiEngineAvailable = state.midiEngineAvailable,
                        soundFont = state.soundFontStatus
                    )
                }

                item(key = "controls") {
                    TestControlsCard(
                        state = state,
                        busy = busy,
                        onRunAllTests = onRunAllTests,
                        onClearResults = onClearResults,
                        onRefresh = onRefresh
                    )
                }

                item(key = "formats_header") {
                    Column {
                        Text(
                            text = "Supported Audio Formats (${state.formatResults.size})",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "Status is marked Passed only after actual native PCM decoding & seek succeed.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                items(state.formatResults, key = { it.spec.formatId }) { entry ->
                    FormatDiagnosticCard(
                        entry = entry,
                        controlsEnabled = !busy,
                        onRunTest = { onRunSingleTest(entry.spec.formatId) },
                        onPickFile = {
                            pendingPickFormatId = entry.spec.formatId
                            filePickerLauncher.launch(arrayOf("audio/*", "*/*"))
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun EngineStatusCard(state: DecoderDiagnosticsUiState) {
    ElevatedCard(modifier = Modifier.fillMaxWidth().depth3DCardEntrance(key = "diag_engine", staggerIndex = 0).press3DTilt(maxAngleDeg = 2.8f, pressedScale = 0.988f)) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = "Engine Status",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )

            KeyValueRow("Primary ABI", "${state.devicePrimaryAbi} (${state.supportedAbis.joinToString(", ")})")
            KeyValueRow(
                "System Decoder Fallback",
                if (state.silentSystemFallbackEnabled) "Enabled" else "Disabled (Strict Independent)"
            )

            HorizontalDivider()

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("FFmpeg Engine", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                AvailabilityBadge(available = state.ffmpegAvailable)
            }
            KeyValueRow("FFmpeg Version", state.ffmpegVersion)
            KeyValueRow("Registered Decoders", "${state.registeredDecodersCount} / ${state.formatResults.size} formats")
            if (!state.ffmpegInitError.isNullOrBlank()) {
                ErrorDetailBox(title = "FFmpeg Initialization Error", detail = state.ffmpegInitError)
            }

            HorizontalDivider()

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("TagLib Metadata Engine", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                AvailabilityBadge(available = state.tagLibAvailable)
            }
            KeyValueRow("TagLib Version", state.tagLibVersion)
            KeyValueRow(
                "Metadata Codec Probe (FFmpeg)",
                if (state.tagLibFfmpegProbeAvailable) "Available" else "Unavailable"
            )
            if (!state.tagLibInitError.isNullOrBlank()) {
                ErrorDetailBox(title = "TagLib Initialization Error", detail = state.tagLibInitError)
            }
        }
    }
}

@Composable
private fun NativeLibrariesCard(libraries: List<NativeLibraryStatus>) {
    ElevatedCard(modifier = Modifier.fillMaxWidth().depth3DCardEntrance(key = "diag_libs", staggerIndex = 1).press3DTilt(maxAngleDeg = 2.8f, pressedScale = 0.988f)) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = "Loaded Native Libraries",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )

            libraries.forEachIndexed { idx, lib ->
                if (idx > 0) HorizontalDivider()
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = lib.libraryName,
                        style = MaterialTheme.typography.bodyMedium,
                        fontFamily = FontFamily.Monospace
                    )
                    AvailabilityBadge(
                        available = lib.loaded,
                        positiveText = "Loaded",
                        negativeText = "Not Loaded"
                    )
                }
                val libraryError = lib.errorDetail
                if (!libraryError.isNullOrBlank()) {
                    ErrorDetailBox(title = "Library Load Error", detail = libraryError)
                }
            }
        }
    }
}

@Composable
private fun SoundFontStatusCard(
    midiEngineAvailable: Boolean,
    soundFont: SoundFontLoadStatus
) {
    ElevatedCard(modifier = Modifier.fillMaxWidth().depth3DCardEntrance(key = "diag_sf2", staggerIndex = 2).press3DTilt(maxAngleDeg = 2.8f, pressedScale = 0.988f)) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "MIDI & GM SoundFont Status",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                AvailabilityBadge(
                    available = midiEngineAvailable && soundFont.nativeLoaded,
                    positiveText = "Loaded",
                    negativeText = "Unavailable"
                )
            }

            KeyValueRow("TinySoundFont Engine", if (midiEngineAvailable) "Available" else "Unavailable")
            KeyValueRow("SoundFont Asset", soundFont.assetPath)
            KeyValueRow(
                "Asset Present & Size",
                if (soundFont.assetPresent) "Yes (${formatFileSize(soundFont.fileSizeBytes)})" else "Missing"
            )
            KeyValueRow("SF2 Header (RIFF/sfbk)", if (soundFont.headerValid) "Valid" else "Invalid / Missing")
            KeyValueRow(
                "Native SoundFont Load",
                if (soundFont.nativeLoaded) "Loaded (${soundFont.presetCount} presets)" else "Not Loaded"
            )

            val soundFontError = soundFont.errorDetail
            if (!soundFontError.isNullOrBlank()) {
                ErrorDetailBox(title = "SoundFont Error", detail = soundFontError)
            }
        }
    }
}

@Composable
private fun TestControlsCard(
    state: DecoderDiagnosticsUiState,
    busy: Boolean,
    onRunAllTests: () -> Unit,
    onClearResults: () -> Unit,
    onRefresh: () -> Unit
) {
    ElevatedCard(modifier = Modifier.fillMaxWidth().depth3DCardEntrance(key = "diag_controls", staggerIndex = 3).press3DTilt(maxAngleDeg = 2.8f, pressedScale = 0.988f)) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = onRunAllTests,
                    enabled = !busy,
                    modifier = Modifier.weight(1f).press3DTilt(enabled = !busy, maxAngleDeg = 4f, pressedScale = 0.96f)
                ) {
                    if (state.isRunningAll) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Running...")
                    } else {
                        Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Run All Tests")
                    }
                }

                OutlinedButton(
                    onClick = onClearResults,
                    enabled = !busy,
                    modifier = Modifier.press3DTilt(enabled = !busy, maxAngleDeg = 4f, pressedScale = 0.96f)
                ) {
                    Text("Clear")
                }

                OutlinedButton(
                    onClick = onRefresh,
                    enabled = !busy,
                    modifier = Modifier.press3DTilt(enabled = !busy, maxAngleDeg = 4f, pressedScale = 0.96f)
                ) {
                    Text("Refresh")
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Passed: ${state.passedCount}",
                    style = MaterialTheme.typography.labelMedium,
                    color = Color(0xFF2E7D32)
                )
                Text(
                    text = "Failed: ${state.failedCount}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.error
                )
                Text(
                    text = "Not Tested: ${state.notTestedCount}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun FormatDiagnosticCard(
    entry: FormatDiagnosticResult,
    controlsEnabled: Boolean,
    onRunTest: () -> Unit,
    onPickFile: () -> Unit
) {
    ElevatedCard(modifier = Modifier.fillMaxWidth().depth3DCardEntrance(key = "diag_fmt_${entry.spec.formatId}", staggerIndex = 4).press3DTilt(maxAngleDeg = 2.8f, pressedScale = 0.988f)) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "${entry.spec.formatId}  •  ${entry.spec.displayName}",
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "Demuxer: ${if (entry.demuxerAvailable) "OK" else "Missing"} (${entry.spec.expectedDemuxer})  •  " +
                            "Decoder: ${if (entry.decoderAvailable) "OK" else "Missing"} (${entry.registeredCodecName})",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                TestStatusBadge(status = entry.testStatus)
            }

            Text(
                text = entry.testedSourceLabel
                    ?: entry.availableSample?.label
                    ?: "No sample file found — tap Pick File to test a real ${entry.spec.formatId} file",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            if (entry.testStatus == DiagnosticTestStatus.PASSED) {
                val rmsFormatted = String.format(Locale.US, "%.4f", entry.rmsAmplitude)
                Text(
                    text = "Codec: ${entry.activeCodecName}  •  ${entry.sampleRateHz} Hz, ${entry.channels}ch, ${entry.bitDepthMode}\n" +
                        "Decoded PCM: ${entry.decodedPcmBytes} bytes  •  RMS: $rmsFormatted  •  Seek: ${if (entry.seekVerified) "OK" else "Failed"}",
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }

            val entryError = entry.errorDetail
            if (!entryError.isNullOrBlank()) {
                ErrorDetailBox(
                    title = if (entry.testStatus == DiagnosticTestStatus.FAILED) "Decoding / Init Error" else "Test Note",
                    detail = entryError,
                    isError = entry.testStatus == DiagnosticTestStatus.FAILED
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(
                    onClick = onPickFile,
                    enabled = controlsEnabled,
                    modifier = Modifier.tactileButton3D(enabled = controlsEnabled)
                ) {
                    Icon(Icons.Default.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Pick File")
                }

                Spacer(modifier = Modifier.width(6.dp))

                OutlinedButton(
                    onClick = onRunTest,
                    enabled = controlsEnabled,
                    modifier = Modifier.press3DTilt(enabled = controlsEnabled, maxAngleDeg = 4f, pressedScale = 0.95f)
                ) {
                    if (entry.testStatus == DiagnosticTestStatus.RUNNING) {
                        CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Testing")
                    } else {
                        Text("Test")
                    }
                }
            }
        }
    }
}

@Composable
private fun KeyValueRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Top
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(0.45f)
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(0.55f)
        )
    }
}

@Composable
private fun AvailabilityBadge(
    available: Boolean,
    positiveText: String = "Available",
    negativeText: String = "Unavailable"
) {
    val bg = if (available) Color(0xFF1B5E20).copy(alpha = 0.16f)
    else MaterialTheme.colorScheme.errorContainer
    val fg = if (available) Color(0xFF2E7D32)
    else MaterialTheme.colorScheme.onErrorContainer

    Surface(color = bg, shape = RoundedCornerShape(6.dp)) {
        Text(
            text = if (available) positiveText else negativeText,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = fg,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
        )
    }
}

@Composable
private fun TestStatusBadge(status: DiagnosticTestStatus) {
    val (bg, fg) = when (status) {
        DiagnosticTestStatus.PASSED ->
            Color(0xFF1B5E20).copy(alpha = 0.16f) to Color(0xFF2E7D32)
        DiagnosticTestStatus.FAILED ->
            MaterialTheme.colorScheme.errorContainer to MaterialTheme.colorScheme.onErrorContainer
        DiagnosticTestStatus.RUNNING ->
            MaterialTheme.colorScheme.primaryContainer to MaterialTheme.colorScheme.onPrimaryContainer
        DiagnosticTestStatus.NOT_TESTED ->
            MaterialTheme.colorScheme.surfaceVariant to MaterialTheme.colorScheme.onSurfaceVariant
    }

    AnimatedContent(
        targetState = status,
        transitionSpec = {
            (scaleIn(initialScale = 0.84f, animationSpec = MotionSpecs.tactileSpring()) + fadeIn(tween(160))) togetherWith
                (scaleOut(targetScale = 0.84f, animationSpec = tween(120)) + fadeOut(tween(120)))
        },
        label = "diag_status_badge_morph"
    ) { st ->
        Surface(color = bg, shape = RoundedCornerShape(6.dp)) {
            Text(
                text = st.label,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = fg,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
            )
        }
    }
}

@Composable
private fun ErrorDetailBox(
    title: String,
    detail: String,
    isError: Boolean = true
) {
    val bg = if (isError) MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f)
    else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f)
    val fg = if (isError) MaterialTheme.colorScheme.onErrorContainer
    else MaterialTheme.colorScheme.onSurfaceVariant

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .background(bg, RoundedCornerShape(6.dp))
            .padding(8.dp)
    ) {
        Column {
            Text(
                text = title,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = fg
            )
            Text(
                text = detail,
                style = MaterialTheme.typography.bodySmall,
                fontFamily = FontFamily.Monospace,
                color = fg
            )
        }
    }
}
