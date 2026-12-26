package com.offline.musicplayer.lyrics

import android.content.Context
import android.content.SharedPreferences
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Talks to the user-configured lyrics AI backend. No API secrets are embedded in the APK —
 * the base URL is entered by the user in Settings and stored locally.
 */
@Singleton
class SecureLyricsApiClient @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private val prefs: SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    var baseUrl: String
        get() = prefs.getString(KEY_BASE_URL, "").orEmpty()
        set(value) = prefs.edit().putString(KEY_BASE_URL, value.trim()).apply()

    var cloudConsent: Boolean
        get() = prefs.getBoolean(KEY_CLOUD_CONSENT, false)
        set(value) = prefs.edit().putBoolean(KEY_CLOUD_CONSENT, value).apply()

    /** Shared secret issued by the backend owner (LYRICS_BACKEND_API_KEY). Never shipped in APK. */
    var apiKey: String
        get() = prefs.getString(KEY_API_KEY, "").orEmpty()
        set(value) = prefs.edit().putString(KEY_API_KEY, value.trim()).apply()

    fun isConfigured(): Boolean = baseUrl.isNotBlank()

    fun isCloudTranscriptionAllowed(): Boolean = cloudConsent && isConfigured()

    /**
     * Health probe against GET {baseUrl}/health. Returns a human-readable status string.
     */
    suspend fun checkHealth(): String = withContext(Dispatchers.IO) {
        if (baseUrl.isBlank()) return@withContext "No backend URL configured"
        val endpoint = baseUrl.trimEnd('/') + "/health"
        val connection = runCatching { URL(endpoint).openConnection() as HttpURLConnection }.getOrNull()
            ?: return@withContext "Could not open connection"
        try {
            connection.requestMethod = "GET"
            connection.connectTimeout = 8_000
            connection.readTimeout = 8_000
            connection.setRequestProperty("Accept", "application/json")
            if (connection.responseCode !in 200..299) {
                return@withContext "Backend unhealthy (HTTP ${connection.responseCode})"
            }
            val body = connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            val root = runCatching { JSONObject(body) }.getOrNull()
                ?: return@withContext "Backend returned invalid JSON"
            val status = root.optString("status", "")
            val provider = root.optString("provider", "")
            val configured = root.optBoolean("provider_configured", false)
            val authRequired = root.optBoolean("auth_required", false)
            when {
                status != "ok" -> "Backend status: $status"
                !configured -> "Backend reachable, provider key not configured"
                authRequired && apiKey.isBlank() -> "Backend reachable • API key required (set it below)"
                else -> "Backend healthy • provider: $provider"
            }
        } catch (_: Throwable) {
            "Backend unreachable"
        } finally {
            runCatching { connection.disconnect() }
        }
    }

    suspend fun transcribeChunk(
        wavBytes: ByteArray,
        language: String?
    ): TranscriptionChunkResult? = withContext(Dispatchers.IO) {
        if (!isCloudTranscriptionAllowed()) return@withContext null
        val endpoint = baseUrl.trimEnd('/') + "/v1/lyrics/transcribe"
        val connection = runCatching { URL(endpoint).openConnection() as HttpURLConnection }.getOrNull()
            ?: return@withContext null
        try {
            connection.requestMethod = "POST"
            connection.connectTimeout = 15_000
            connection.readTimeout = 45_000
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            connection.setRequestProperty("Accept", "application/json")
            if (apiKey.isNotBlank()) {
                connection.setRequestProperty("X-API-Key", apiKey)
            }
            val payload = JSONObject().apply {
                put("language", language ?: JSONObject.NULL)
                put("audioBase64", android.util.Base64.encodeToString(wavBytes, android.util.Base64.NO_WRAP))
            }
            OutputStreamWriter(connection.outputStream, Charsets.UTF_8).use { it.write(payload.toString()) }
            if (connection.responseCode !in 200..299) return@withContext null
            val body = connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            parseChunkResponse(body)
        } catch (_: Throwable) {
            null
        } finally {
            runCatching { connection.disconnect() }
        }
    }

    private fun parseChunkResponse(body: String): TranscriptionChunkResult? {
        return runCatching {
            val root = JSONObject(body)
            val language = root.optString("language").takeIf { it.isNotBlank() && it != "null" }
            val confidence = root.optDouble("confidence", 0.0).toFloat()
            val linesArray = root.optJSONArray("lines") ?: return@runCatching null
            val lines = ArrayList<com.offline.musicplayer.core.model.LyricsLine>(linesArray.length())
            for (i in 0 until linesArray.length()) {
                val lineObj = linesArray.optJSONObject(i) ?: continue
                val start = lineObj.optLong("startMs", 0L)
                val end = lineObj.optLong("endMs", start + 1L)
                val text = lineObj.optString("text", "").trim()
                if (text.isEmpty()) continue
                val wordsArray = lineObj.optJSONArray("words")
                val words = ArrayList<com.offline.musicplayer.core.model.LyricsWord>()
                if (wordsArray != null) {
                    for (j in 0 until wordsArray.length()) {
                        val wordObj = wordsArray.optJSONObject(j) ?: continue
                        val wt = wordObj.optString("text", "").trim()
                        if (wt.isEmpty()) continue
                        val ws = wordObj.optLong("startMs", start)
                        val we = wordObj.optLong("endMs", ws + 1L)
                        words.add(com.offline.musicplayer.core.model.LyricsWord(text = wt, startMs = ws, endMs = we))
                    }
                }
                lines.add(com.offline.musicplayer.core.model.LyricsLine(startMs = start, endMs = end, text = text, words = words))
            }
            TranscriptionChunkResult(language = language, confidence = confidence, lines = lines)
        }.getOrNull()
    }

    companion object {
        const val PREFS_NAME = "lyrics_ai_prefs"
        const val KEY_BASE_URL = "lyrics_ai_base_url"
        const val KEY_CLOUD_CONSENT = "lyrics_ai_cloud_consent"
        const val KEY_API_KEY = "lyrics_ai_api_key"
    }
}
