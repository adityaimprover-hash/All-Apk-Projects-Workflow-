package com.offline.musicplayer.lyrics

import com.offline.musicplayer.core.audio.whisper.WhisperEngine
import com.offline.musicplayer.core.audio.whisper.WavPcm
import com.offline.musicplayer.core.model.LyricsLine
import com.offline.musicplayer.core.model.LyricsWord
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import javax.inject.Inject
import javax.inject.Singleton

/**
 * On-device Whisper transcription provider. Runs fully offline: no backend URL, no API key,
 * no audio leaves the phone. The model is downloaded once by [WhisperModelManager].
 */
@Singleton
class OnDeviceWhisperProvider @Inject constructor(
    private val modelManager: WhisperModelManager
) : HybridAIProvider {

    override val providerName: String = "on-device-whisper"

    private val mutex = Mutex()
    private var loadedHandle: Long = 0L
    private var loadedPath: String = ""

    override suspend fun transcribeChunk(wavBytes: ByteArray, language: String?): TranscriptionChunkResult? =
        withContext(Dispatchers.Default) {
            val model = modelManager.modelFile()
            if (!model.exists()) return@withContext null
            val pcm = WavPcm.toWhisperPcm(wavBytes) ?: return@withContext null
            if (pcm.isEmpty()) return@withContext null

            mutex.withLock {
                if (loadedHandle == 0L || loadedPath != model.absolutePath) {
                    if (loadedHandle != 0L) {
                        WhisperEngine.freeModel(loadedHandle)
                        loadedHandle = 0L
                    }
                    loadedHandle = WhisperEngine.loadModel(model.absolutePath)
                    loadedPath = model.absolutePath
                }
                if (loadedHandle == 0L) return@withContext null

                val threads = Runtime.getRuntime().availableProcessors().coerceIn(2, 4)
                val json = WhisperEngine.transcribe(loadedHandle, pcm, threads, language)
                if (json.isBlank()) return@withContext null
                parseResult(json)
            }
        }

    private fun parseResult(json: String): TranscriptionChunkResult? = runCatching {
        val root = JSONObject(json)
        val lang = root.optString("language").takeIf { it.isNotBlank() }
        val confidence = root.optDouble("confidence", 0.0).toFloat()
        val linesArray = root.optJSONArray("lines") ?: return@runCatching null
        val lines = ArrayList<LyricsLine>(linesArray.length())
        for (i in 0 until linesArray.length()) {
            val lineObj = linesArray.optJSONObject(i) ?: continue
            val text = lineObj.optString("text", "").trim()
            if (text.isEmpty()) continue
            val start = lineObj.optLong("startMs", 0L)
            val end = lineObj.optLong("endMs", start + 1L)
            val wordsArray = lineObj.optJSONArray("words")
            val words = ArrayList<LyricsWord>()
            if (wordsArray != null) {
                for (j in 0 until wordsArray.length()) {
                    val w = wordsArray.optJSONObject(j) ?: continue
                    val wt = w.optString("text", "").trim()
                    if (wt.isEmpty()) continue
                    val ws = w.optLong("startMs", start)
                    val we = w.optLong("endMs", ws + 1L)
                    words.add(LyricsWord(text = wt, startMs = ws, endMs = we))
                }
            }
            lines.add(LyricsLine(startMs = start, endMs = end, text = text, words = words))
        }
        TranscriptionChunkResult(language = lang, confidence = confidence, lines = lines)
    }.getOrNull()
}
