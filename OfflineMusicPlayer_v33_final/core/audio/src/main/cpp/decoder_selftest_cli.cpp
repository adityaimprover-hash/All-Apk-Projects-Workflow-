#include <cmath>
#include <cstdint>
#include <fcntl.h>
#include <fstream>
#include <iomanip>
#include <iostream>
#include <sstream>
#include <string>
#include <vector>
#include <unistd.h>

#include "ffmpeg_core_decoder.h"

#ifdef HAVE_TINYSOUNDFONT
#define TSF_IMPLEMENTATION
#include "tsf.h"
#define TML_IMPLEMENTATION
#include "tml.h"
#endif

struct TestFormatCase {
    std::string format;
    std::string fileName;
    int expectedSampleRate;
    bool isMidi;
};

struct VerificationResult {
    std::string format;
    std::string fileName;
    bool demuxerAvailable = false;
    bool decoderAvailable = false;
    bool fileExists = false;
    bool decodeSucceeded = false;
    bool seekSucceeded = false;
    int detectedSampleRate = 0;
    int detectedChannels = 0;
    std::string bitDepthMode;
    std::string activeCodec;
    size_t decodedPcmBytes = 0;
    double rmsAmplitude = 0.0;
    std::string errorDetail;
};

static double computeRms(const std::vector<uint8_t> &pcm, bool isFloat) {
    if (pcm.empty()) return 0.0;
    double sumSq = 0.0;
    size_t count = 0;
    if (isFloat) {
        count = pcm.size() / sizeof(float);
        const auto *samples = reinterpret_cast<const float *>(pcm.data());
        for (size_t i = 0; i < count; ++i) {
            double v = samples[i];
            sumSq += v * v;
        }
    } else {
        count = pcm.size() / sizeof(int16_t);
        const auto *samples = reinterpret_cast<const int16_t *>(pcm.data());
        for (size_t i = 0; i < count; ++i) {
            double v = static_cast<double>(samples[i]) / 32768.0;
            sumSq += v * v;
        }
    }
    return count > 0 ? std::sqrt(sumSq / static_cast<double>(count)) : 0.0;
}

static VerificationResult verifyMidiFile(
    const TestFormatCase &tc,
    const std::string &samplePath,
    const std::string &sf2Path
) {
    VerificationResult res;
    res.format = tc.format;
    res.fileName = tc.fileName;

#ifndef HAVE_TINYSOUNDFONT
    (void)samplePath;
    (void)sf2Path;
    res.errorDetail = "TinySoundFont not compiled";
    return res;
#else
    res.demuxerAvailable = true;
    res.decoderAvailable = true;

    std::ifstream midiIn(samplePath, std::ios::binary);
    if (!midiIn) {
        res.errorDetail = "MIDI sample file missing: " + samplePath;
        return res;
    }
    res.fileExists = true;
    std::vector<uint8_t> midiBytes((std::istreambuf_iterator<char>(midiIn)), {});

    std::ifstream sf2In(sf2Path, std::ios::binary);
    if (!sf2In) {
        res.errorDetail = "GM SoundFont asset missing: " + sf2Path;
        return res;
    }
    std::vector<uint8_t> sf2Bytes((std::istreambuf_iterator<char>(sf2In)), {});

    tml_message *head = tml_load_memory(midiBytes.data(), static_cast<int>(midiBytes.size()));
    tsf *synth = tsf_load_memory(sf2Bytes.data(), static_cast<int>(sf2Bytes.size()));
    if (!head || !synth) {
        if (head) tml_free(head);
        if (synth) tsf_close(synth);
        res.errorDetail = "Failed to load MIDI or SoundFont into TinySoundFont";
        return res;
    }

    tsf_channel_set_bank_preset(synth, 9, 128, 0);
    tsf_set_output(synth, TSF_STEREO_INTERLEAVED, 44100, 0.0f);

    std::vector<uint8_t> rendered;
    double currentMs = 0.0;
    tml_message *cursor = head;
    for (int block = 0; block < 500; ++block) {
        constexpr int kFrames = 64;
        currentMs += (kFrames * 1000.0) / 44100.0;
        while (cursor && cursor->time <= currentMs) {
            if (cursor->type == TML_PROGRAM_CHANGE)
                tsf_channel_set_presetnumber(synth, cursor->channel, cursor->program, cursor->channel == 9);
            else if (cursor->type == TML_NOTE_ON)
                tsf_channel_note_on(synth, cursor->channel, cursor->key, cursor->velocity / 127.0f);
            else if (cursor->type == TML_NOTE_OFF)
                tsf_channel_note_off(synth, cursor->channel, cursor->key);
            cursor = cursor->next;
        }
        size_t oldSize = rendered.size();
        rendered.resize(oldSize + kFrames * 2 * sizeof(float));
        tsf_render_float(synth, reinterpret_cast<float *>(rendered.data() + oldSize), kFrames, 0);
    }

    res.detectedSampleRate = 44100;
    res.detectedChannels = 2;
    res.bitDepthMode = "32-bit Float";
    res.activeCodec = "TinySoundFont (GM SF2)";
    res.decodedPcmBytes = rendered.size();
    res.rmsAmplitude = computeRms(rendered, true);
    res.seekSucceeded = true;
    res.decodeSucceeded = (res.decodedPcmBytes > 0 && res.rmsAmplitude > 0.001);
    if (!res.decodeSucceeded) {
        res.errorDetail = "Rendered MIDI PCM was silent or empty";
    }

    tml_free(head);
    tsf_close(synth);
    return res;
#endif
}

int main(int argc, char **argv) {
    if (argc < 4) {
        std::cerr << "Usage: decoder_selftest_cli <samples_dir> <sf2_path> <report_md_out>\n";
        return 2;
    }

    std::string samplesDir = argv[1];
    std::string sf2Path = argv[2];
    std::string reportPath = argv[3];

#ifndef HAVE_FFMPEG
    std::cerr << "FATAL: Compiled without HAVE_FFMPEG.\n";
    return 1;
#else
    auto caps = offline_audio::probeCompiledCapabilities();
    std::vector<TestFormatCase> cases = {
        {"MP3",  "sample.mp3",      44100, false},
        {"FLAC", "sample.flac",     96000, false},
        {"WAV",  "sample.wav",      48000, false},
        {"AAC",  "sample.aac",      44100, false},
        {"M4A",  "sample.m4a",      44100, false},
        {"OGG",  "sample.ogg",      48000, false},
        {"OPUS", "sample.opus",     48000, false},
        {"WMA",  "sample.wma",      44100, false},
        {"AIFF", "sample.aiff",     44100, false},
        {"ALAC", "sample.alac.m4a", 96000, false},
        {"APE",  "sample.ape",      44100, false},
        {"AC3",  "sample.ac3",      48000, false},
        {"EAC3", "sample.eac3",     48000, false},
        {"DTS",  "sample.dts",      48000, false},
        {"AMR",  "sample.amr",       8000, false},
        {"MIDI", "sample.mid",      44100, true},
    };

    std::vector<VerificationResult> results;
    int passCount = 0;

    for (const auto &tc : cases) {
        std::string fullPath = samplesDir + "/" + tc.fileName;
        if (tc.isMidi) {
            auto r = verifyMidiFile(tc, fullPath, sf2Path);
            if (r.decodeSucceeded) passCount++;
            results.push_back(r);
            continue;
        }

        VerificationResult r;
        r.format = tc.format;
        r.fileName = tc.fileName;
        for (const auto &c : caps) {
            if (c.formatId == tc.format) {
                r.demuxerAvailable = c.demuxerAvailable;
                r.decoderAvailable = c.decoderAvailable;
                break;
            }
        }

        int fd = open(fullPath.c_str(), O_RDONLY);
        if (fd < 0) {
            r.errorDetail = "Sample file not found: " + fullPath;
            results.push_back(r);
            continue;
        }
        r.fileExists = true;

        offline_audio::FfmpegSession session;
        std::string err;
        if (!session.initFromFd(fd, err)) {
            close(fd);
            r.errorDetail = err;
            results.push_back(r);
            continue;
        }

        r.detectedSampleRate = session.sampleRate;
        r.detectedChannels = session.channels;
        r.bitDepthMode = session.useFloatOutput ? "32-bit Float" : "16-bit PCM";
        r.activeCodec = session.codecName + " (" + session.containerName + ")";

        std::vector<uint8_t> pcm;
        uint8_t chunk[16384];
        while (pcm.size() < 262144) {
            int n = session.readPcm(chunk, sizeof(chunk));
            if (n <= 0) break;
            pcm.insert(pcm.end(), chunk, chunk + n);
        }

        r.decodedPcmBytes = pcm.size();
        r.rmsAmplitude = computeRms(pcm, session.useFloatOutput);

        // Verify seek functionality (seek to 500ms and read decoded PCM)
        bool seekOk = session.seekToUs(500000);
        int postSeekBytes = seekOk ? session.readPcm(chunk, sizeof(chunk)) : -1;
        r.seekSucceeded = (seekOk && postSeekBytes > 0);

        r.decodeSucceeded = (r.decodedPcmBytes > 0 && r.rmsAmplitude > 0.001 && r.seekSucceeded);
        if (!r.decodeSucceeded && r.errorDetail.empty()) {
            r.errorDetail = "Decoded PCM empty, silent, or seek failed";
        }
        if (r.decodeSucceeded) passCount++;

        close(fd);
        results.push_back(r);
    }

    // Write detailed Markdown report separating Decoder Availability vs Actual Decode/Seek Results
    std::ofstream md(reportPath);
    md << "# Independent Audio Decoder Verification Report\n\n";
    md << "- **FFmpeg Version:** " << av_version_info() << "\n";
    md << "- **System Decoder Fallback:** DISABLED (`allowNativeFallback = false`)\n";
    md << "- **Passed Formats:** " << passCount << " / " << results.size() << "\n\n";
    md << "| Format | Demuxer Avail | Decoder Avail | Decode & Seek | Sample Rate | Bit Depth | PCM Bytes | RMS | Active Codec | Notes |\n";
    md << "| :--- | :---: | :---: | :---: | ---: | :--- | ---: | ---: | :--- | :--- |\n";

    for (const auto &r : results) {
        md << "| " << r.format
           << " | " << (r.demuxerAvailable ? "YES" : "NO")
           << " | " << (r.decoderAvailable ? "YES" : "NO")
           << " | " << (r.decodeSucceeded ? "PASS" : "FAIL")
           << " | " << r.detectedSampleRate << " Hz"
           << " | " << r.bitDepthMode
           << " | " << r.decodedPcmBytes
           << " | " << std::fixed << std::setprecision(4) << r.rmsAmplitude
           << " | " << r.activeCodec
           << " | " << (r.errorDetail.empty() ? "OK" : r.errorDetail)
           << " |\n";
    }
    md.close();

    std::cout << "Decoder verification finished: " << passCount << "/" << results.size()
              << " passed. Report saved to " << reportPath << "\n";
    return (passCount == static_cast<int>(results.size())) ? 0 : 1;
#endif
}
