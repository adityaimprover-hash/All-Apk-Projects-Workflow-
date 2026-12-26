package com.offline.musicplayer.lyrics

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Downloads and stores the on-device Whisper ggml model once (~32 MB, tiny multilingual q5_1).
 * After that, transcription is fully offline — no backend URL, no API key.
 */
@Singleton
class WhisperModelManager @Inject constructor(
    @ApplicationContext private val context: Context
) {

    sealed interface ModelState {
        data object NotDownloaded : ModelState
        data class Downloading(val percent: Int) : ModelState
        data object Ready : ModelState
        data class Failed(val message: String) : ModelState
    }

    private val _state = MutableStateFlow<ModelState>(
        if (modelFile().exists() && modelFile().length() > MIN_VALID_BYTES) ModelState.Ready
        else ModelState.NotDownloaded
    )
    val state: StateFlow<ModelState> = _state.asStateFlow()

    var enabled: Boolean
        get() = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getBoolean(KEY_ENABLED, true)
        set(value) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_ENABLED, value).apply()

    fun modelFile(): File = File(File(context.filesDir, "whisper"), MODEL_FILE_NAME)

    fun isModelReady(): Boolean = modelFile().exists() && modelFile().length() > MIN_VALID_BYTES

    /** Downloads the model if missing. Safe to call repeatedly. */
    suspend fun ensureModel(): Boolean = withContext(Dispatchers.IO) {
        if (isModelReady()) {
            _state.value = ModelState.Ready
            return@withContext true
        }
        if (_state.value is ModelState.Downloading) return@withContext false
        val target = modelFile()
        target.parentFile?.mkdirs()
        val temp = File(target.parentFile, "$MODEL_FILE_NAME.part")
        var connection: HttpURLConnection? = null
        try {
            _state.value = ModelState.Downloading(0)
            connection = (URL(MODEL_URL).openConnection() as HttpURLConnection).apply {
                connectTimeout = 15_000
                readTimeout = 60_000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "OfflineMusicPlayer/1.0")
            }
            if (connection.responseCode !in 200..299) {
                _state.value = ModelState.Failed("HTTP ${connection.responseCode}")
                return@withContext false
            }
            val total = connection.contentLengthLong
            connection.inputStream.use { input ->
                FileOutputStream(temp).use { out ->
                    val buf = ByteArray(64 * 1024)
                    var copied = 0L
                    var lastPercent = -1
                    while (true) {
                        val n = input.read(buf)
                        if (n <= 0) break
                        out.write(buf, 0, n)
                        copied += n
                        if (total > 0) {
                            val pct = ((copied * 100) / total).toInt()
                            if (pct != lastPercent && pct % 2 == 0) {
                                lastPercent = pct
                                _state.value = ModelState.Downloading(pct)
                            }
                        }
                    }
                }
            }
            if (temp.length() <= MIN_VALID_BYTES) {
                temp.delete()
                _state.value = ModelState.Failed("Downloaded model is invalid")
                return@withContext false
            }
            if (target.exists()) target.delete()
            val ok = temp.renameTo(target)
            if (!ok) {
                temp.copyTo(target, overwrite = true)
                temp.delete()
            }
            _state.value = ModelState.Ready
            true
        } catch (t: Throwable) {
            _state.value = ModelState.Failed(t.message ?: "Download failed")
            false
        } finally {
            runCatching { connection?.disconnect() }
        }
    }

    fun deleteModel() {
        modelFile().delete()
        _state.value = ModelState.NotDownloaded
    }

    companion object {
        const val PREFS = "lyrics_whisper_prefs"
        const val KEY_ENABLED = "on_device_whisper_enabled"
        const val MODEL_FILE_NAME = "ggml-tiny-q5_1.bin"
        const val MODEL_URL =
            "https://huggingface.co/ggerganov/whisper.cpp/resolve/main/ggml-tiny-q5_1.bin"
        private const val MIN_VALID_BYTES = 5L * 1024 * 1024
    }
}
