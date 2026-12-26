package com.offline.musicplayer.lyrics

import javax.inject.Inject

/**
 * Provider-independent contract for cloud transcription. The Android playback system only
 * depends on this interface, so a different AI provider can be swapped in without touching
 * playback code.
 */
interface HybridAIProvider {
    val providerName: String

    /** Returns null when the provider is not configured / not consented for this request. */
    suspend fun transcribeChunk(wavBytes: ByteArray, language: String?): TranscriptionChunkResult?
}

/** Default provider: the user-configured lyrics AI backend (no secrets in the APK). */
class BackendHybridAIProvider @Inject constructor(
    private val client: SecureLyricsApiClient
) : HybridAIProvider {
    override val providerName: String = "lyrics-ai-backend"

    override suspend fun transcribeChunk(wavBytes: ByteArray, language: String?): TranscriptionChunkResult? =
        client.transcribeChunk(wavBytes, language)
}
