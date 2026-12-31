package com.offline.musicplayer.core.audio.decoder

import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.ParcelFileDescriptor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.min
import kotlin.math.sqrt

data class NativeLibraryStatus(
    val libraryName: String,
    val loaded: Boolean,
    val errorDetail: String?
)

enum class DiagnosticTestStatus(val label: String) {
    NOT_TESTED("Not Tested"),
    RUNNING("Testing..."),
    PASSED("Passed"),
    FAILED("Failed")
}

sealed interface DiagnosticSampleSource {
    val label: String

    data class BundledAsset(
        val assetPath: String,
        override val label: String
    ) : DiagnosticSampleSource

    data class ContentUri(
        val uri: Uri,
        override val label: String
    ) : DiagnosticSampleSource
}

data class DiagnosticFormatSpec(
    val formatId: String,
    val displayName: String,
    val extensions: List<String>,
    val defaultAssetFileName: String,
    val expectedDemuxer: String,
    val expectedDecoder: String,
    val isMidi: Boolean = false
)

data class FormatDiagnosticResult(
    val spec: DiagnosticFormatSpec,
    val demuxerAvailable: Boolean,
    val decoderAvailable: Boolean,
    val registeredCodecName: String,
    val availableSample: DiagnosticSampleSource?,
    val testStatus: DiagnosticTestStatus = DiagnosticTestStatus.NOT_TESTED,
    val testedSourceLabel: String? = null,
    val decodedPcmBytes: Int = 0,
    val rmsAmplitude: Double = 0.0,
    val sampleRateHz: Int = 0,
    val channels: Int = 0,
    val bitDepthMode: String = "",
    val activeCodecName: String = "",
    val seekVerified: Boolean = false,
    val errorDetail: String? = null,
    val testedAtMs: Long? = null
)

data class DecoderAvailabilityReport(
    val devicePrimaryAbi: String,
    val supportedAbis: List<String>,
    val audioEngineLibStatus: NativeLibraryStatus,
    val ffmpegAvailable: Boolean,
    val ffmpegVersion: String,
    val ffmpegInitError: String?,
    val midiEngineAvailable: Boolean,
    val soundFontStatus: SoundFontLoadStatus,
    val soundFontAssetValid: Boolean,
    val silentSystemFallbackEnabled: Boolean,
    val formatCapabilities: List<NativeFormatCapability>
)

data class FormatPlaybackVerificationResult(
    val formatId: String,
    val sampleAssetName: String,
    val decoderAvailable: Boolean,
    val demuxerAvailable: Boolean,
    val decodedPcmBytes: Int,
    val playbackReadySucceeded: Boolean,
    val seekSucceeded: Boolean,
    val outputSampleRateHz: Int,
    val outputChannels: Int,
    val bitDepthMode: String,
    val activeCodecName: String,
    val usedSystemFallback: Boolean,
    val errorDetail: String?
)

object DecoderDiagnostics {

    const val DIAGNOSTIC_ASSETS_DIR = "diagnostic_samples"

    val TARGET_FORMATS: List<DiagnosticFormatSpec> = listOf(
        DiagnosticFormatSpec("MP3",  "MP3 (MPEG Layer III)", listOf("mp3"), "sample.mp3", "mp3", "mp3"),
        DiagnosticFormatSpec("FLAC", "FLAC (Lossless)", listOf("flac"), "sample.flac", "flac", "flac"),
        DiagnosticFormatSpec("WAV",  "WAV (RIFF PCM)", listOf("wav"), "sample.wav", "wav", "pcm_s16le"),
        DiagnosticFormatSpec("AAC",  "AAC (ADTS)", listOf("aac"), "sample.aac", "aac", "aac"),
        DiagnosticFormatSpec("M4A",  "M4A (MP4 Audio)", listOf("m4a"), "sample.m4a", "mov", "aac"),
        DiagnosticFormatSpec("OGG",  "OGG Vorbis", listOf("ogg"), "sample.ogg", "ogg", "vorbis"),
        DiagnosticFormatSpec("OPUS", "OPUS", listOf("opus"), "sample.opus", "ogg", "opus"),
        DiagnosticFormatSpec("WMA",  "WMA (Windows Media)", listOf("wma"), "sample.wma", "asf", "wmav2"),
        DiagnosticFormatSpec("AIFF", "AIFF (Big-Endian PCM)", listOf("aiff", "aif"), "sample.aiff", "aiff", "pcm_s16be"),
        DiagnosticFormatSpec("ALAC", "ALAC (Apple Lossless)", listOf("alac", "m4a"), "sample.alac.m4a", "mov", "alac"),
        DiagnosticFormatSpec("APE",  "APE (Monkey's Audio)", listOf("ape"), "sample.ape", "ape", "ape"),
        DiagnosticFormatSpec("AC3",  "AC3 (Dolby Digital)", listOf("ac3"), "sample.ac3", "ac3", "ac3"),
        DiagnosticFormatSpec("EAC3", "E-AC3 (Dolby Digital+)", listOf("eac3", "ec3"), "sample.eac3", "eac3", "eac3"),
        DiagnosticFormatSpec("DTS",  "DTS (DCA)", listOf("dts"), "sample.dts", "dts", "dca"),
        DiagnosticFormatSpec("AMR",  "AMR (Narrow/Wideband)", listOf("amr"), "sample.amr", "amr", "amrnb"),
        DiagnosticFormatSpec("MIDI", "MID / MIDI (TinySoundFont)", listOf("mid", "midi"), "sample.mid", "tml", "tsf", isMidi = true)
    )

    fun collectAvailability(context: Context): DecoderAvailabilityReport {
        val abis = Build.SUPPORTED_ABIS?.toList().orEmpty()
        val primaryAbi = abis.firstOrNull() ?: "unknown"
        val audioLibLoaded = NativeFfmpegDecoder.isLibraryLoaded()
        val audioLibError = NativeFfmpegDecoder.getLibraryLoadError()
        val ffmpegAvail = NativeFfmpegDecoder.isAvailable()
        val ffmpegInitError = when {
            !audioLibLoaded -> audioLibError ?: "libmusic_audio_engine.so failed to load"
            !ffmpegAvail -> "libmusic_audio_engine.so loaded, but FFmpeg 7.1 static libs were not linked (HAVE_FFMPEG=0)"
            else -> null
        }
        val sfStatus = NativeMidiDecoder.inspectSoundFont(context)

        return DecoderAvailabilityReport(
            devicePrimaryAbi = primaryAbi,
            supportedAbis = abis,
            audioEngineLibStatus = NativeLibraryStatus(
                libraryName = "libmusic_audio_engine.so",
                loaded = audioLibLoaded,
                errorDetail = audioLibError
            ),
            ffmpegAvailable = ffmpegAvail,
            ffmpegVersion = NativeFfmpegDecoder.getFfmpegVersion(),
            ffmpegInitError = ffmpegInitError,
            midiEngineAvailable = NativeMidiDecoder.isAvailable(),
            soundFontStatus = sfStatus,
            soundFontAssetValid = sfStatus.assetPresent && sfStatus.headerValid,
            silentSystemFallbackEnabled = false,
            formatCapabilities = NativeFfmpegDecoder.probeFormatCapabilities()
        )
    }

    /**
     * Builds initial per-format diagnostic entries.
     * IMPORTANT: testStatus is ALWAYS initialized to NOT_TESTED regardless of whether
     * a decoder is registered. Registration alone never marks a format as Passed.
     */
    fun buildInitialFormatResults(
        availability: DecoderAvailabilityReport,
        bundledAssetFiles: Set<String>,
        librarySamplesByFormat: Map<String, DiagnosticSampleSource> = emptyMap()
    ): List<FormatDiagnosticResult> {
        val capByFormat = availability.formatCapabilities.associateBy { it.formatId }
        return TARGET_FORMATS.map { spec ->
            val cap = capByFormat[spec.formatId]
            val demuxerOk = if (spec.isMidi) availability.midiEngineAvailable else (cap?.demuxerAvailable == true)
            val decoderOk = if (spec.isMidi) {
                availability.midiEngineAvailable && availability.soundFontStatus.nativeLoaded
            } else {
                cap?.decoderAvailable == true
            }
            val registeredCodec = if (spec.isMidi) {
                "TinySoundFont (tsf.h + tml.h)"
            } else {
                cap?.codecName ?: spec.expectedDecoder
            }

            val sampleSource = when {
                spec.defaultAssetFileName in bundledAssetFiles ->
                    DiagnosticSampleSource.BundledAsset(
                        assetPath = "$DIAGNOSTIC_ASSETS_DIR/${spec.defaultAssetFileName}",
                        label = "Bundled sample (${spec.defaultAssetFileName})"
                    )
                librarySamplesByFormat[spec.formatId] != null ->
                    librarySamplesByFormat[spec.formatId]
                else -> null
            }

            FormatDiagnosticResult(
                spec = spec,
                demuxerAvailable = demuxerOk,
                decoderAvailable = decoderOk,
                registeredCodecName = registeredCodec,
                availableSample = sampleSource,
                testStatus = DiagnosticTestStatus.NOT_TESTED
            )
        }
    }

    fun computePcmRms(pcmBytes: ByteArray, length: Int, isFloat: Boolean): Double {
        if (length <= 0) return 0.0
        val bb = ByteBuffer.wrap(pcmBytes, 0, length).order(ByteOrder.LITTLE_ENDIAN)
        var sumSq = 0.0
        var sampleCount = 0
        if (isFloat) {
            val count = length / 4
            for (i in 0 until count) {
                val v = bb.float.toDouble()
                if (!v.isNaN() && !v.isInfinite()) {
                    sumSq += v * v
                    sampleCount++
                }
            }
        } else {
            val count = length / 2
            for (i in 0 until count) {
                val v = bb.short.toDouble() / 32768.0
                sumSq += v * v
                sampleCount++
            }
        }
        return if (sampleCount > 0) sqrt(sumSq / sampleCount.toDouble()) else 0.0
    }
}

/**
 * Executes genuine, on-device independent decoding tests via NativeFfmpegDecoder / NativeMidiDecoder.
 * Never falls back to Android system MediaCodec and only marks PASSED when actual PCM output + seek succeed.
 */
object InAppDecoderTestRunner {

    private const val MAX_VERIFY_PCM_BYTES = 131_072 // 128 KB decoded PCM read window

    suspend fun runFormatTest(
        context: Context,
        entry: FormatDiagnosticResult,
        overrideSource: DiagnosticSampleSource? = null
    ): FormatDiagnosticResult = withContext(Dispatchers.IO) {
        val source = overrideSource ?: entry.availableSample
        val now = System.currentTimeMillis()

        // 1. If native engine itself is unavailable, explicitly report FAILED with init error
        if (entry.spec.isMidi) {
            if (!NativeMidiDecoder.isAvailable()) {
                val reason = NativeMidiDecoder.getLibraryLoadError()
                    ?: "TinySoundFont native synthesizer is not compiled/loaded in libmusic_audio_engine.so"
                return@withContext entry.copy(
                    testStatus = DiagnosticTestStatus.FAILED,
                    testedSourceLabel = source?.label,
                    decodedPcmBytes = 0,
                    rmsAmplitude = 0.0,
                    seekVerified = false,
                    errorDetail = "MIDI engine unavailable: $reason (system fallback disabled)",
                    testedAtMs = now
                )
            }
        } else {
            if (!NativeFfmpegDecoder.isAvailable()) {
                val reason = NativeFfmpegDecoder.getLibraryLoadError()
                    ?: "FFmpeg 7.1 native libraries are not linked in libmusic_audio_engine.so"
                return@withContext entry.copy(
                    testStatus = DiagnosticTestStatus.FAILED,
                    testedSourceLabel = source?.label,
                    decodedPcmBytes = 0,
                    rmsAmplitude = 0.0,
                    seekVerified = false,
                    errorDetail = "FFmpeg decoder unavailable: $reason (system fallback disabled)",
                    testedAtMs = now
                )
            }
        }

        // 2. If no real test file is available, keep NOT_TESTED (never claim Passed without a real test!)
        if (source == null) {
            return@withContext entry.copy(
                testStatus = DiagnosticTestStatus.NOT_TESTED,
                testedSourceLabel = null,
                decodedPcmBytes = 0,
                rmsAmplitude = 0.0,
                seekVerified = false,
                errorDetail = "No sample file available for ${entry.spec.formatId}. Use 'Pick File' or add a ${entry.spec.formatId} track to library.",
                testedAtMs = null
            )
        }

        if (entry.spec.isMidi) {
            runMidiDecodeTest(context, entry, source, now)
        } else {
            runFfmpegDecodeTest(context, entry, source, now)
        }
    }

    private fun runMidiDecodeTest(
        context: Context,
        entry: FormatDiagnosticResult,
        source: DiagnosticSampleSource,
        timestampMs: Long
    ): FormatDiagnosticResult {
        return try {
            val midiBytes = when (source) {
                is DiagnosticSampleSource.BundledAsset ->
                    context.assets.open(source.assetPath).use { it.readBytes() }
                is DiagnosticSampleSource.ContentUri ->
                    context.contentResolver.openInputStream(source.uri)?.use { it.readBytes() }
                        ?: throw IllegalStateException("Cannot open MIDI URI: ${source.uri}")
            }

            if (!NativeMidiDecoder.isMidiHeader(midiBytes)) {
                return entry.copy(
                    testStatus = DiagnosticTestStatus.FAILED,
                    testedSourceLabel = source.label,
                    errorDetail = "File does not contain a valid Standard MIDI 'MThd' header.",
                    testedAtMs = timestampMs
                )
            }

            NativeMidiDecoder.open(context, midiBytes).use { decoder ->
                val outBuf = ByteArray(MAX_VERIFY_PCM_BYTES)
                var totalRead = 0
                val chunk = ByteArray(16_384)
                while (totalRead < outBuf.size) {
                    val toRead = min(chunk.size, outBuf.size - totalRead)
                    val n = decoder.readFloatPcm(chunk, 0, toRead)
                    if (n <= 0) break
                    System.arraycopy(chunk, 0, outBuf, totalRead, n)
                    totalRead += n
                }

                val rms = DecoderDiagnostics.computePcmRms(outBuf, totalRead, isFloat = true)
                decoder.seekToUs(250_000L)
                val postSeekRead = decoder.readFloatPcm(chunk, 0, chunk.size)
                val seekOk = postSeekRead > 0
                val passed = totalRead > 0 && rms > 0.0001 && seekOk

                entry.copy(
                    testStatus = if (passed) DiagnosticTestStatus.PASSED else DiagnosticTestStatus.FAILED,
                    testedSourceLabel = source.label,
                    decodedPcmBytes = totalRead,
                    rmsAmplitude = rms,
                    sampleRateHz = decoder.spec.sampleRate,
                    channels = decoder.spec.channels,
                    bitDepthMode = "32-bit Float",
                    activeCodecName = decoder.spec.codecName,
                    seekVerified = seekOk,
                    errorDetail = if (passed) null else "MIDI render check failed (bytes=$totalRead, rms=$rms, postSeek=$postSeekRead)",
                    testedAtMs = timestampMs
                )
            }
        } catch (e: Throwable) {
            entry.copy(
                testStatus = DiagnosticTestStatus.FAILED,
                testedSourceLabel = source.label,
                decodedPcmBytes = 0,
                rmsAmplitude = 0.0,
                seekVerified = false,
                errorDetail = e.message ?: e::class.java.simpleName,
                testedAtMs = timestampMs
            )
        }
    }

    private fun runFfmpegDecodeTest(
        context: Context,
        entry: FormatDiagnosticResult,
        source: DiagnosticSampleSource,
        timestampMs: Long
    ): FormatDiagnosticResult {
        var tempFile: File? = null
        var pfd: ParcelFileDescriptor? = null
        return try {
            pfd = when (source) {
                is DiagnosticSampleSource.BundledAsset -> {
                    val tmp = File.createTempFile("diag_${entry.spec.formatId}_", ".bin", context.cacheDir)
                    context.assets.open(source.assetPath).use { input ->
                        tmp.outputStream().use { output -> input.copyTo(output) }
                    }
                    tempFile = tmp
                    ParcelFileDescriptor.open(tmp, ParcelFileDescriptor.MODE_READ_ONLY)
                }
                is DiagnosticSampleSource.ContentUri -> {
                    when (source.uri.scheme) {
                        "file" -> {
                            val path = source.uri.path ?: throw IllegalStateException("Empty file path")
                            ParcelFileDescriptor.open(File(path), ParcelFileDescriptor.MODE_READ_ONLY)
                        }
                        else -> context.contentResolver.openFileDescriptor(source.uri, "r")
                            ?: throw IllegalStateException("Cannot open file descriptor for ${source.uri}")
                    }
                }
            }

            NativeFfmpegDecoder.openFd(pfd.fd).use { decoder ->
                val outBuf = ByteArray(MAX_VERIFY_PCM_BYTES)
                var totalRead = 0
                val chunk = ByteArray(16_384)
                while (totalRead < outBuf.size) {
                    val toRead = min(chunk.size, outBuf.size - totalRead)
                    val n = decoder.readPcm(chunk, 0, toRead)
                    if (n <= 0) break
                    System.arraycopy(chunk, 0, outBuf, totalRead, n)
                    totalRead += n
                }

                val rms = DecoderDiagnostics.computePcmRms(outBuf, totalRead, decoder.spec.isFloatOutput)
                val targetSeekUs = if (decoder.spec.durationUs > 1_000_000L) 500_000L else 0L
                val seekCallOk = decoder.seekToUs(targetSeekUs)
                val postSeekRead = if (seekCallOk) decoder.readPcm(chunk, 0, chunk.size) else -1
                val seekOk = seekCallOk && postSeekRead > 0
                val passed = totalRead > 0 && seekOk

                entry.copy(
                    testStatus = if (passed) DiagnosticTestStatus.PASSED else DiagnosticTestStatus.FAILED,
                    testedSourceLabel = source.label,
                    decodedPcmBytes = totalRead,
                    rmsAmplitude = rms,
                    sampleRateHz = decoder.spec.sampleRate,
                    channels = decoder.spec.channels,
                    bitDepthMode = if (decoder.spec.isFloatOutput) "32-bit Float" else "16-bit PCM",
                    activeCodecName = decoder.spec.codecName,
                    seekVerified = seekOk,
                    errorDetail = if (passed) null else "Decode or seek verification failed (pcmBytes=$totalRead, seekOk=$seekOk)",
                    testedAtMs = timestampMs
                )
            }
        } catch (e: Throwable) {
            entry.copy(
                testStatus = DiagnosticTestStatus.FAILED,
                testedSourceLabel = source.label,
                decodedPcmBytes = 0,
                rmsAmplitude = 0.0,
                seekVerified = false,
                errorDetail = e.message ?: e::class.java.simpleName,
                testedAtMs = timestampMs
            )
        } finally {
            try { pfd?.close() } catch (_: Exception) {}
            try { tempFile?.delete() } catch (_: Exception) {}
        }
    }
}
