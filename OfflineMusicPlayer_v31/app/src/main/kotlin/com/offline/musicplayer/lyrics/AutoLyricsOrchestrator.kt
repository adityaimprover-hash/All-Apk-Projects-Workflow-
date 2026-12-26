package com.offline.musicplayer.lyrics

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.offline.musicplayer.core.model.LyricsDocument
import com.offline.musicplayer.core.model.LyricsLine
import com.offline.musicplayer.core.model.LyricsSource
import com.offline.musicplayer.core.model.LyricsUiState
import com.offline.musicplayer.core.model.LyricsWord
import com.offline.musicplayer.core.model.Song
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Automatic background lyrics pipeline. Order of resolution:
 *   1. local cache (Room)
 *   2. online synchronized LRC
 *   3. online plain lyrics → alignment engine (on-device vocal activity analysis)
 *   4. cloud AI transcription (only when user consented and a backend is configured)
 */
@Singleton
class AutoLyricsOrchestrator @Inject constructor(
    @ApplicationContext private val context: Context,
    private val cacheManager: LyricsCacheManager,
    private val discoveryEngine: LyricsDiscoveryEngine,
    private val analysisProcessor: AudioAnalysisProcessor,
    private val transcriptionEngine: AILyricsTranscriptionEngine,
    private val taskManager: LyricsTaskManager,
    private val apiClient: SecureLyricsApiClient,
    private val transcriptionProvider: AutoLyricsTranscriptionProvider,
    private val whisperModelManager: WhisperModelManager
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _state = MutableStateFlow(LyricsUiState())
    val state: StateFlow<LyricsUiState> = _state.asStateFlow()

    private var currentSongId: Long? = null
    private var currentSong: Song? = null
    private var currentJob: Job? = null

    fun onSongChanged(song: Song?) {
        if (song == null) {
            currentSongId = null
            currentSong = null
            currentJob?.cancel()
            currentJob = null
            _state.value = LyricsUiState()
            return
        }
        if (currentSongId == song.id) return
        currentSongId = song.id
        currentSong = song
        currentJob?.cancel()
        // TaskManager guarantees a single in-flight job per song (no duplicate transcription).
        currentJob = taskManager.launch(scope, song.id) { resolve(song) }
    }

    /**
     * Re-runs resolution for the song that is playing right now. Called when the user enables
     * cloud transcription consent or sets/changes the backend URL or API key, so the feature
     * takes effect immediately instead of waiting for the next track change.
     */
    fun retryCurrentSong() {
        val song = currentSong ?: return
        currentJob?.cancel()
        taskManager.cancel(song.id)
        currentSongId = song.id
        currentJob = taskManager.launch(scope, song.id) { resolve(song) }
    }

    fun onPosition(positionMs: Long) {
        val snapshot = _state.value
        if (snapshot.lines.isEmpty()) return
        val lineIndex = SmartLyricsSyncEngine.currentLineIndex(snapshot.lines, positionMs)
        if (lineIndex == snapshot.currentLineIndex) {
            val line = snapshot.lines.getOrNull(lineIndex)
            val wordIndex = SmartLyricsSyncEngine.currentWordIndex(line, positionMs)
            if (wordIndex != snapshot.currentWordIndex) {
                _state.update { it.copy(currentWordIndex = wordIndex) }
            }
            return
        }
        val line = snapshot.lines.getOrNull(lineIndex)
        val wordIndex = SmartLyricsSyncEngine.currentWordIndex(line, positionMs)
        _state.update { it.copy(currentLineIndex = lineIndex, currentWordIndex = wordIndex) }
    }

    private suspend fun resolve(song: Song) {
        _state.value = LyricsUiState(songId = song.id, status = com.offline.musicplayer.core.model.LyricsStatus.LOADING)

        // 1. Local cache
        val cached = cacheManager.get(song.id)
        if (cached != null && cached.lines.isNotEmpty()) {
            publish(song.id, cached, com.offline.musicplayer.core.model.LyricsStatus.READY)
            return
        }

        if (!isNetworkAvailable()) {
            _state.value = LyricsUiState(songId = song.id, status = com.offline.musicplayer.core.model.LyricsStatus.UNAVAILABLE)
            return
        }

        // 2/3. Online discovery
        when (val result = discoveryEngine.discover(song)) {
            is LyricsDiscoveryResult.Synced -> {
                val lines = LrcParser.parse(result.lrc)
                if (lines.isNotEmpty()) {
                    val doc = LyricsDocument(
                        songId = song.id,
                        lines = lines,
                        plainText = lines.joinToString("\n") { it.text },
                        source = LyricsSource.ONLINE_SYNCED,
                        confidence = 1f,
                        synced = true,
                        title = song.title,
                        artist = song.displayArtist,
                        album = song.displayAlbum
                    )
                    cacheManager.put(doc)
                    publish(song.id, doc, com.offline.musicplayer.core.model.LyricsStatus.READY)
                    return
                }
            }
            is LyricsDiscoveryResult.Plain -> {
                val aligned = alignPlainLyrics(song, result.text)
                if (aligned != null) {
                    val doc = LyricsDocument(
                        songId = song.id,
                        lines = aligned.lines,
                        plainText = result.text,
                        source = LyricsSource.ONLINE_PLAIN,
                        confidence = 0.7f,
                        synced = true,
                        fingerprint = aligned.fingerprint,
                        title = song.title,
                        artist = song.displayArtist,
                        album = song.displayAlbum
                    )
                    cacheManager.put(doc)
                    publish(song.id, doc, com.offline.musicplayer.core.model.LyricsStatus.READY)
                    return
                }
            }
            is LyricsDiscoveryResult.NotFound, is LyricsDiscoveryResult.Failed -> Unit
        }

        // 4. AI transcription — on-device Whisper (automatic, offline) or the cloud backend.
        if (whisperModelManager.enabled && !whisperModelManager.isModelReady()) {
            // First run: fetch the on-device model once (~32 MB), then retry this song.
            val downloaded = whisperModelManager.ensureModel()
            if (downloaded && currentSongId == song.id) {
                resolve(song)
                return
            }
        }
        if (transcriptionProvider.isAnyEngineAvailable()) {
            val analysis = analysisProcessor.analyze(song)
            if (analysis != null) {
                when (val transcription = transcriptionEngine.transcribe(song, analysis)) {
                    is TranscriptionResult.Success -> {
                        val doc = LyricsDocument(
                            songId = song.id,
                            lines = transcription.lines,
                            plainText = transcription.lines.joinToString("\n") { it.text },
                            language = transcription.language,
                            source = LyricsSource.AI_TRANSCRIPTION,
                            confidence = transcription.confidence,
                            synced = true,
                            fingerprint = analysis.fingerprint,
                            title = song.title,
                            artist = song.displayArtist,
                            album = song.displayAlbum
                        )
                        cacheManager.put(doc)
                        publish(song.id, doc, com.offline.musicplayer.core.model.LyricsStatus.READY)
                        return
                    }
                    is TranscriptionResult.Failure -> Unit
                }
            }
        }

        _state.value = LyricsUiState(songId = song.id, status = com.offline.musicplayer.core.model.LyricsStatus.UNAVAILABLE)
    }

    private data class Aligned(val lines: List<LyricsLine>, val fingerprint: String)

    private suspend fun alignPlainLyrics(song: Song, plainText: String): Aligned? {
        val plainLines = LrcParser.splitPlainLines(plainText)
        if (plainLines.isEmpty()) return null
        val analysis = analysisProcessor.analyze(song)
        val duration = analysis?.durationMs?.takeIf { it > 0L } ?: song.durationMs
        val segments = analysis?.vocalSegments.orEmpty()
        val lines = LyricsAlignmentEngine.align(plainLines, segments, duration)
        if (lines.isEmpty()) return null
        return Aligned(lines = lines, fingerprint = analysis?.fingerprint.orEmpty())
    }

    private fun publish(songId: Long, doc: LyricsDocument, status: com.offline.musicplayer.core.model.LyricsStatus) {
        _state.value = LyricsUiState(
            songId = songId,
            status = status,
            lines = doc.lines,
            source = doc.source,
            language = doc.language,
            confidence = doc.confidence,
            synced = doc.synced,
            currentLineIndex = -1,
            currentWordIndex = -1
        )
    }

    private fun isNetworkAvailable(): Boolean {
        return try {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                ?: return false
            val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        } catch (_: Throwable) {
            false
        }
    }
}
