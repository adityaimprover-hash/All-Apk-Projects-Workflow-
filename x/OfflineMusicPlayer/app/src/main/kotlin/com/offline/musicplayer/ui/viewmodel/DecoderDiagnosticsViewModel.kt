package com.offline.musicplayer.ui.viewmodel

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.offline.musicplayer.core.audio.decoder.DecoderDiagnostics
import com.offline.musicplayer.core.audio.decoder.DiagnosticSampleSource
import com.offline.musicplayer.core.audio.decoder.DiagnosticTestStatus
import com.offline.musicplayer.core.audio.decoder.FormatDiagnosticResult
import com.offline.musicplayer.core.audio.decoder.InAppDecoderTestRunner
import com.offline.musicplayer.core.audio.decoder.NativeLibraryStatus
import com.offline.musicplayer.core.audio.decoder.SoundFontLoadStatus
import com.offline.musicplayer.core.data.repository.MusicRepository
import com.offline.musicplayer.core.metadata.TagLibMetadataReader
import com.offline.musicplayer.core.model.Song
import com.offline.musicplayer.core.model.SortDirection
import com.offline.musicplayer.core.model.SortOrder
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

data class DecoderDiagnosticsUiState(
    val devicePrimaryAbi: String = "unknown",
    val supportedAbis: List<String> = emptyList(),
    val nativeLibraries: List<NativeLibraryStatus> = emptyList(),
    val ffmpegAvailable: Boolean = false,
    val ffmpegVersion: String = "CHECKING...",
    val ffmpegInitError: String? = null,
    val tagLibAvailable: Boolean = false,
    val tagLibVersion: String = "CHECKING...",
    val tagLibFfmpegProbeAvailable: Boolean = false,
    val tagLibInitError: String? = null,
    val midiEngineAvailable: Boolean = false,
    val soundFontStatus: SoundFontLoadStatus = SoundFontLoadStatus(
        assetPath = "soundfont/gm_compact.sf2",
        assetPresent = false,
        fileSizeBytes = 0L,
        headerValid = false,
        nativeLoaded = false,
        presetCount = 0,
        errorDetail = null
    ),
    val silentSystemFallbackEnabled: Boolean = false,
    val formatResults: List<FormatDiagnosticResult> = emptyList(),
    val isRefreshing: Boolean = false,
    val isRunningAll: Boolean = false,
    val activeTestingFormatId: String? = null,
    val lastUpdatedMs: Long = 0L
) {
    val passedCount: Int get() = formatResults.count { it.testStatus == DiagnosticTestStatus.PASSED }
    val failedCount: Int get() = formatResults.count { it.testStatus == DiagnosticTestStatus.FAILED }
    val notTestedCount: Int get() = formatResults.count { it.testStatus == DiagnosticTestStatus.NOT_TESTED }
    val registeredDecodersCount: Int get() = formatResults.count { it.decoderAvailable && it.demuxerAvailable }
}

@HiltViewModel
class DecoderDiagnosticsViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val tagLibMetadataReader: TagLibMetadataReader,
    private val musicRepository: MusicRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow(DecoderDiagnosticsUiState())
    val uiState: StateFlow<DecoderDiagnosticsUiState> = _uiState.asStateFlow()

    init {
        refreshEnvironment()
    }

    fun refreshEnvironment() {
        if (_uiState.value.isRunningAll) return
        viewModelScope.launch {
            _uiState.update { it.copy(isRefreshing = true) }

            val snapshot = withContext(Dispatchers.IO) {
                val availability = DecoderDiagnostics.collectAvailability(context)

                val metaLibLoaded = tagLibMetadataReader.isLibraryLoaded
                val metaLibError = tagLibMetadataReader.libraryLoadError
                val tagLibAvail = tagLibMetadataReader.isNativeTagLibReady()
                val tagLibVer = tagLibMetadataReader.getTagLibVersion()
                val tagLibFfmpegProbe = tagLibMetadataReader.isFfmpegProbeReady()
                val tagLibInitError = when {
                    !metaLibLoaded -> metaLibError ?: "libmusic_metadata.so failed to load"
                    !tagLibAvail -> "libmusic_metadata.so loaded, but TagLib 2.x was not linked (HAVE_TAGLIB2=0)"
                    else -> null
                }

                val bundledAssets = try {
                    context.assets.list(DecoderDiagnostics.DIAGNOSTIC_ASSETS_DIR).orEmpty().toSet()
                } catch (_: Exception) {
                    emptySet()
                }

                val librarySongs = try {
                    musicRepository.observeSongs(SortOrder.TITLE, SortDirection.ASC).first()
                } catch (_: Exception) {
                    emptyList()
                }

                val librarySampleMap = buildLibrarySamplesByFormat(librarySongs)
                val initialFormats = DecoderDiagnostics.buildInitialFormatResults(
                    availability = availability,
                    bundledAssetFiles = bundledAssets,
                    librarySamplesByFormat = librarySampleMap
                )

                // Preserve existing test statuses across refreshes if user already ran tests
                val previousByFormat = _uiState.value.formatResults.associateBy { it.spec.formatId }
                val mergedFormats = initialFormats.map { fresh ->
                    val prev = previousByFormat[fresh.spec.formatId]
                    if (prev != null && prev.testStatus != DiagnosticTestStatus.NOT_TESTED) {
                        fresh.copy(
                            testStatus = prev.testStatus,
                            testedSourceLabel = prev.testedSourceLabel,
                            decodedPcmBytes = prev.decodedPcmBytes,
                            rmsAmplitude = prev.rmsAmplitude,
                            sampleRateHz = prev.sampleRateHz,
                            channels = prev.channels,
                            bitDepthMode = prev.bitDepthMode,
                            activeCodecName = prev.activeCodecName,
                            seekVerified = prev.seekVerified,
                            errorDetail = prev.errorDetail,
                            testedAtMs = prev.testedAtMs
                        )
                    } else {
                        fresh
                    }
                }

                val libs = listOf(
                    availability.audioEngineLibStatus,
                    NativeLibraryStatus(
                        libraryName = "libmusic_metadata.so",
                        loaded = metaLibLoaded,
                        errorDetail = metaLibError
                    )
                )

                DecoderDiagnosticsUiState(
                    devicePrimaryAbi = availability.devicePrimaryAbi,
                    supportedAbis = availability.supportedAbis,
                    nativeLibraries = libs,
                    ffmpegAvailable = availability.ffmpegAvailable,
                    ffmpegVersion = availability.ffmpegVersion,
                    ffmpegInitError = availability.ffmpegInitError,
                    tagLibAvailable = tagLibAvail,
                    tagLibVersion = tagLibVer,
                    tagLibFfmpegProbeAvailable = tagLibFfmpegProbe,
                    tagLibInitError = tagLibInitError,
                    midiEngineAvailable = availability.midiEngineAvailable,
                    soundFontStatus = availability.soundFontStatus,
                    silentSystemFallbackEnabled = availability.silentSystemFallbackEnabled,
                    formatResults = mergedFormats,
                    isRefreshing = false,
                    isRunningAll = false,
                    activeTestingFormatId = null,
                    lastUpdatedMs = System.currentTimeMillis()
                )
            }

            _uiState.value = snapshot
        }
    }

    fun clearResults() {
        if (_uiState.value.isRunningAll) return
        _uiState.update { state ->
            state.copy(
                formatResults = state.formatResults.map { entry ->
                    entry.copy(
                        testStatus = DiagnosticTestStatus.NOT_TESTED,
                        testedSourceLabel = null,
                        decodedPcmBytes = 0,
                        rmsAmplitude = 0.0,
                        sampleRateHz = 0,
                        channels = 0,
                        bitDepthMode = "",
                        activeCodecName = "",
                        seekVerified = false,
                        errorDetail = null,
                        testedAtMs = null
                    )
                },
                lastUpdatedMs = System.currentTimeMillis()
            )
        }
    }

    fun runSingleFormatTest(formatId: String) {
        if (_uiState.value.isRunningAll || _uiState.value.activeTestingFormatId != null) return
        val target = _uiState.value.formatResults.firstOrNull { it.spec.formatId == formatId } ?: return
        viewModelScope.launch {
            executeSingleTest(target, overrideSource = null)
        }
    }

    fun runSingleFormatTestWithFile(formatId: String, uri: Uri) {
        if (_uiState.value.isRunningAll || _uiState.value.activeTestingFormatId != null) return
        val target = _uiState.value.formatResults.firstOrNull { it.spec.formatId == formatId } ?: return
        viewModelScope.launch {
            val fileName = resolveDisplayName(uri)
            val customSource = DiagnosticSampleSource.ContentUri(
                uri = uri,
                label = "Selected file ($fileName)"
            )
            executeSingleTest(target, overrideSource = customSource)
        }
    }

    fun runAllTests() {
        if (_uiState.value.isRunningAll || _uiState.value.activeTestingFormatId != null) return
        viewModelScope.launch {
            _uiState.update { it.copy(isRunningAll = true) }
            try {
                val snapshot = _uiState.value.formatResults
                for (entry in snapshot) {
                    executeSingleTest(entry, overrideSource = null)
                }
            } finally {
                _uiState.update {
                    it.copy(
                        isRunningAll = false,
                        activeTestingFormatId = null,
                        lastUpdatedMs = System.currentTimeMillis()
                    )
                }
            }
        }
    }

    private suspend fun executeSingleTest(
        target: FormatDiagnosticResult,
        overrideSource: DiagnosticSampleSource?
    ) {
        val formatId = target.spec.formatId
        _uiState.update { state ->
            state.copy(
                activeTestingFormatId = formatId,
                formatResults = state.formatResults.map { item ->
                    if (item.spec.formatId == formatId) {
                        item.copy(
                            testStatus = DiagnosticTestStatus.RUNNING,
                            errorDetail = null
                        )
                    } else item
                }
            )
        }

        val updated = InAppDecoderTestRunner.runFormatTest(
            context = context,
            entry = target,
            overrideSource = overrideSource
        )

        _uiState.update { state ->
            state.copy(
                activeTestingFormatId = null,
                formatResults = state.formatResults.map { item ->
                    if (item.spec.formatId == formatId) updated else item
                },
                lastUpdatedMs = System.currentTimeMillis()
            )
        }
    }

    private fun buildLibrarySamplesByFormat(songs: List<Song>): Map<String, DiagnosticSampleSource> {
        val out = LinkedHashMap<String, DiagnosticSampleSource>()
        for (spec in DecoderDiagnostics.TARGET_FORMATS) {
            val match = songs.firstOrNull { song ->
                val ext = song.filePath.substringAfterLast('.', "").lowercase()
                val codec = song.audioCodec.uppercase()
                when (spec.formatId) {
                    "ALAC" -> ext == "alac" || codec.contains("ALAC")
                    "M4A" -> ext == "m4a" && !codec.contains("ALAC")
                    else -> ext in spec.extensions
                }
            }
            if (match != null) {
                val shortName = match.filePath.substringAfterLast('/').ifBlank { match.title }
                out[spec.formatId] = DiagnosticSampleSource.ContentUri(
                    uri = Uri.parse(match.contentUri),
                    label = "Library track ($shortName)"
                )
            }
        }
        return out
    }

    private fun resolveDisplayName(uri: Uri): String {
        return try {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        if (idx >= 0) cursor.getString(idx) else null
                    } else null
                } ?: uri.lastPathSegment?.substringAfterLast('/') ?: "audio_file"
        } catch (_: Exception) {
            uri.lastPathSegment?.substringAfterLast('/') ?: "audio_file"
        }
    }
}
