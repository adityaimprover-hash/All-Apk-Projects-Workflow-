package com.offline.musicplayer.lyrics

import com.offline.musicplayer.core.model.Song
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Online lyrics discovery against public, legitimate lyrics providers (LRCLIB).
 * Search uses title, artist, album and duration; results are never fabricated.
 */
@Singleton
class LyricsDiscoveryEngine @Inject constructor() {

    suspend fun discover(song: Song): LyricsDiscoveryResult = withContext(Dispatchers.IO) {
        val title = song.title.trim()
        val artist = song.displayArtist.trim()
        if (title.isBlank()) return@withContext LyricsDiscoveryResult.NotFound

        val durationSec = (song.durationMs / 1000L).toInt()
        val exact = requestExact(title, artist, song.album.trim(), durationSec)
        if (exact != null) return@withContext exact

        val searched = requestSearch(title, artist, song.durationMs)
        if (searched != null) return@withContext searched

        LyricsDiscoveryResult.NotFound
    }

    private fun requestExact(
        title: String,
        artist: String,
        album: String,
        durationSec: Int
    ): LyricsDiscoveryResult? {
        val query = buildString {
            append("track_name=").append(enc(title))
            append("&artist_name=").append(enc(artist))
            if (album.isNotBlank()) append("&album_name=").append(enc(album))
            if (durationSec > 0) append("&duration=").append(durationSec)
        }
        val body = httpGet("https://lrclib.net/api/get?$query") ?: return null
        return parseGetResponse(body)
    }

    private fun requestSearch(title: String, artist: String, durationMs: Long): LyricsDiscoveryResult? {
        val body = httpGet(
            "https://lrclib.net/api/search?track_name=${enc(title)}&artist_name=${enc(artist)}"
        ) ?: return null
        val array = runCatching { org.json.JSONArray(body) }.getOrNull() ?: return null
        var bestSynced: LyricsDiscoveryResult.Synced? = null
        var bestPlain: LyricsDiscoveryResult.Plain? = null
        var bestScore = Long.MAX_VALUE
        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            val resultDurationMs = (obj.optDouble("duration", 0.0) * 1000.0).toLong()
            val score = if (durationMs > 0L && resultDurationMs > 0L) {
                kotlin.math.abs(durationMs - resultDurationMs)
            } else 0L
            if (score >= bestScore) continue
            val synced = obj.optString("syncedLyrics").takeIf { it.isNotBlank() }
            val plain = obj.optString("plainLyrics").takeIf { it.isNotBlank() }
            if (synced != null) {
                bestScore = score
                bestSynced = LyricsDiscoveryResult.Synced(synced, "LRCLIB")
                bestPlain = null
            } else if (plain != null && bestSynced == null) {
                bestScore = score
                bestPlain = LyricsDiscoveryResult.Plain(plain, "LRCLIB")
            }
        }
        return bestSynced ?: bestPlain
    }

    private fun parseGetResponse(body: String): LyricsDiscoveryResult? {
        val obj = runCatching { JSONObject(body) }.getOrNull() ?: return null
        val synced = obj.optString("syncedLyrics").takeIf { it.isNotBlank() }
        if (synced != null) return LyricsDiscoveryResult.Synced(synced, "LRCLIB")
        val plain = obj.optString("plainLyrics").takeIf { it.isNotBlank() }
        if (plain != null) return LyricsDiscoveryResult.Plain(plain, "LRCLIB")
        return null
    }

    private fun httpGet(url: String): String? {
        val connection = runCatching { URL(url).openConnection() as HttpURLConnection }.getOrNull()
            ?: return null
        return try {
            connection.requestMethod = "GET"
            connection.connectTimeout = 10_000
            connection.readTimeout = 15_000
            connection.setRequestProperty("Accept", "application/json")
            connection.setRequestProperty("User-Agent", "OfflineMusicPlayer/1.0 (lyrics-discovery)")
            if (connection.responseCode !in 200..299) return null
            connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } catch (_: Throwable) {
            null
        } finally {
            runCatching { connection.disconnect() }
        }
    }

    private fun enc(value: String): String = URLEncoder.encode(value, "UTF-8")
}
