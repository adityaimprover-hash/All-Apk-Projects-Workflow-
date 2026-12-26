package com.offline.musicplayer.lyrics

import javax.inject.Inject
import javax.inject.Singleton

/**
 * Picks the transcription engine automatically:
 *  1. On-device Whisper (if enabled and the model is downloaded) — fully offline, no setup.
 *  2. The user-configured cloud backend (only when consent + URL are set).
 */
@Singleton
class AutoLyricsTranscriptionProvider @Inject constructor(
    private val onDevice: OnDeviceWhisperProvider,
    private val cloud: BackendHybridAIProvider,
    private val modelManager: WhisperModelManager,
    private val apiClient: SecureLyricsApiClient
) : HybridAIProvider {

    override val providerName: String = "auto"

    fun isOnDeviceReady(): Boolean = modelManager.enabled && modelManager.isModelReady()

    fun isAnyEngineAvailable(): Boolean =
        isOnDeviceReady() || apiClient.isCloudTranscriptionAllowed()

    override suspend fun transcribeChunk(wavBytes: ByteArray, language: String?): TranscriptionChunkResult? {
        if (isOnDeviceReady()) {
            onDevice.transcribeChunk(wavBytes, language)?.let { return it }
        }
        if (apiClient.isCloudTranscriptionAllowed()) {
            return cloud.transcribeChunk(wavBytes, language)
        }
        return null
    }
}
