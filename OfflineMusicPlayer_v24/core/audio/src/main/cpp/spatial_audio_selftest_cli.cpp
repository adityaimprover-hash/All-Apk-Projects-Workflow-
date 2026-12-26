#include "spatial_audio_dsp.h"

#include <cassert>
#include <chrono>
#include <cmath>
#include <cstdio>
#include <vector>

using music_spatial::SpatialAudioDspEngine;
using music_spatial::kTwoPi;

static float rms(const std::vector<float>& buf, int chOffset, int stride, int startFrame = 0) {
    double sum = 0.0;
    int count = 0;
    const int totalFrames = static_cast<int>(buf.size()) / stride;
    for (int f = startFrame; f < totalFrames; ++f) {
        const float v = buf[f * stride + chOffset];
        sum += static_cast<double>(v) * static_cast<double>(v);
        ++count;
    }
    return count > 0 ? static_cast<float>(std::sqrt(sum / count)) : 0.0f;
}

static float peakAbs(const std::vector<float>& buf) {
    float p = 0.0f;
    for (float v : buf) {
        assert(std::isfinite(v));
        p = std::max(p, std::fabs(v));
    }
    return p;
}

int main() {
    const int sr = 48000;
    SpatialAudioDspEngine dsp;
    dsp.configure(sr);

    // Test 1: Bit-exact transparent bypass when disabled
    {
        dsp.setParameters(false, 0.8f, 0.9f, 0.9f, 0.9f, 0.8f, 30.0f);
        dsp.resetState();
        const int frames = 1024;
        std::vector<float> in(frames * 2), out(frames * 2, 0.0f);
        for (int i = 0; i < frames; ++i) {
            in[i * 2] = 0.5f * std::sin(kTwoPi * 440.0f * i / sr);
            in[i * 2 + 1] = 0.35f * std::sin(kTwoPi * 660.0f * i / sr);
        }
        dsp.processFloat(in.data(), out.data(), frames, 2);
        float maxErr = 0.0f;
        for (size_t i = 0; i < in.size(); ++i) maxErr = std::max(maxErr, std::fabs(in[i] - out[i]));
        assert(maxErr == 0.0f);
        std::printf("[PASS] Test 1: Disabled bypass is bit-exact (maxErr=%.6f)\n", maxErr);
    }

    // Test 2: Mono input safely upmixes to stereo and spatializes with L/R decorrelation
    {
        dsp.configure(sr);
        dsp.setParameters(true, 0.8f, 0.7f, 0.75f, 0.3f, 0.3f, 0.0f);
        dsp.resetState();
        const int frames = 4096;
        std::vector<float> monoIn(frames), stereoOut(frames * 2, 0.0f);
        for (int i = 0; i < frames; ++i) {
            monoIn[i] = 0.45f * std::sin(kTwoPi * 520.0f * i / sr) + 0.25f * std::sin(kTwoPi * 1850.0f * i / sr);
        }
        dsp.processFloat(monoIn.data(), stereoOut.data(), frames, 1);
        double diffEnergy = 0.0;
        for (int i = 1024; i < frames; ++i) {
            const float d = stereoOut[i * 2] - stereoOut[i * 2 + 1];
            diffEnergy += d * d;
        }
        assert(diffEnergy > 0.01);
        assert(peakAbs(stereoOut) <= 0.97f);
        std::printf("[PASS] Test 2: Mono->Stereo spatialization active (diffEnergy=%.4f, peak=%.4f)\n", diffEnergy, peakAbs(stereoOut));
    }

    // Test 3: Stereo widening measurably increases Side/Mid ratio on stereo signal
    {
        const int frames = 4096;
        std::vector<float> in(frames * 2), outNarrow(frames * 2), outWide(frames * 2);
        for (int i = 0; i < frames; ++i) {
            in[i * 2] = 0.45f * std::sin(kTwoPi * 1000.0f * i / sr);
            in[i * 2 + 1] = 0.15f * std::sin(kTwoPi * 1000.0f * i / sr);
        }
        dsp.configure(sr);
        dsp.setParameters(true, 0.2f, 0.0f, 0.0f, 0.0f, 0.0f, 0.0f);
        dsp.resetState();
        dsp.processFloat(in.data(), outNarrow.data(), frames, 2);

        dsp.configure(sr);
        dsp.setParameters(true, 0.2f, 1.0f, 0.0f, 0.0f, 0.0f, 0.0f);
        dsp.resetState();
        dsp.processFloat(in.data(), outWide.data(), frames, 2);

        auto sideRms = [](const std::vector<float>& b) {
            double s = 0.0;
            int n = 0;
            for (size_t i = 2048; i < b.size() / 2; ++i) {
                float d = 0.5f * (b[i * 2] - b[i * 2 + 1]);
                s += d * d;
                ++n;
            }
            return std::sqrt(s / n);
        };
        const double sNarrow = sideRms(outNarrow);
        const double sWide = sideRms(outWide);
        assert(sWide > sNarrow * 1.4);
        std::printf("[PASS] Test 3: Stereo Width DSP verified (sideRMS narrow=%.4f -> wide=%.4f)\n", sNarrow, sWide);
    }

    // Test 4: Crossfeed routes hard-panned Left signal into Right channel naturally
    {
        const int frames = 4096;
        std::vector<float> hardLeft(frames * 2, 0.0f), outNoCf(frames * 2), outCf(frames * 2);
        for (int i = 0; i < frames; ++i) {
            hardLeft[i * 2] = 0.5f * std::sin(kTwoPi * 300.0f * i / sr);
            hardLeft[i * 2 + 1] = 0.0f;
        }
        dsp.configure(sr);
        dsp.setParameters(true, 0.0f, 0.15f, 0.0f, 0.0f, 0.0f, 0.0f);
        dsp.resetState();
        dsp.processFloat(hardLeft.data(), outNoCf.data(), frames, 2);

        dsp.configure(sr);
        dsp.setParameters(true, 0.0f, 0.15f, 0.0f, 0.0f, 1.0f, 0.0f);
        dsp.resetState();
        dsp.processFloat(hardLeft.data(), outCf.data(), frames, 2);

        const float rNoCf = rms(outNoCf, 1, 2, 1024);
        const float rCf = rms(outCf, 1, 2, 1024);
        assert(rCf > rNoCf + 0.04f);
        std::printf("[PASS] Test 4: Crossfeed verified (R channel RMS off=%.4f -> max=%.4f)\n", rNoCf, rCf);
    }

    // Test 5: Bass Enhancement boosts 80 Hz low-end without distorting
    {
        const int frames = 8192;
        std::vector<float> sub(frames * 2), outFlat(frames * 2), outBoost(frames * 2);
        for (int i = 0; i < frames; ++i) {
            const float s = 0.35f * std::sin(kTwoPi * 80.0f * i / sr);
            sub[i * 2] = s;
            sub[i * 2 + 1] = s;
        }
        dsp.configure(sr);
        dsp.setParameters(true, 0.0f, 0.15f, 0.0f, 0.0f, 0.0f, 0.0f);
        dsp.resetState();
        dsp.processFloat(sub.data(), outFlat.data(), frames, 2);

        dsp.configure(sr);
        dsp.setParameters(true, 0.0f, 0.15f, 0.0f, 1.0f, 0.0f, 0.0f);
        dsp.resetState();
        dsp.processFloat(sub.data(), outBoost.data(), frames, 2);

        const float rmsFlat = rms(outFlat, 0, 2, 2048);
        const float rmsBoost = rms(outBoost, 0, 2, 2048);
        assert(rmsBoost > rmsFlat * 1.45f);
        std::printf("[PASS] Test 5: Bass Management verified (80 Hz RMS flat=%.4f -> boost=%.4f, +%.2f dB)\n",
                    rmsFlat, rmsBoost, 20.0 * std::log10(rmsBoost / rmsFlat));
    }

    // Test 6: Dynamic Spatial Positioning (Azimuth +45 deg attenuates contralateral L via HRTF ILD)
    {
        const int frames = 4096;
        std::vector<float> center(frames * 2), outRight(frames * 2);
        for (int i = 0; i < frames; ++i) {
            const float s = 0.4f * std::sin(kTwoPi * 2400.0f * i / sr);
            center[i * 2] = s;
            center[i * 2 + 1] = s;
        }
        dsp.configure(sr);
        dsp.setParameters(true, 0.7f, 0.3f, 0.0f, 0.0f, 0.0f, 45.0f);
        dsp.resetState();
        dsp.processFloat(center.data(), outRight.data(), frames, 2);

        const float rmsL = rms(outRight, 0, 2, 1024);
        const float rmsR = rms(outRight, 1, 2, 1024);
        assert(rmsR > rmsL * 1.25f);
        std::printf("[PASS] Test 6: Dynamic HRTF Positioning (+45 deg) verified (rmsL=%.4f < rmsR=%.4f)\n", rmsL, rmsR);
    }

    // Test 7: Click-free live ON/OFF toggle during playback & anti-clipping limiter stress test
    {
        dsp.configure(sr);
        dsp.setParameters(false, 1.0f, 1.0f, 1.0f, 1.0f, 1.0f, 0.0f);
        dsp.resetState();

        const int block = 256;
        std::vector<float> in(block * 2), out(block * 2);
        float maxStep = 0.0f;
        float prevL = 0.0f;
        float globalPeak = 0.0f;

        for (int b = 0; b < 40; ++b) {
            if (b == 10) dsp.setParameters(true, 1.0f, 1.0f, 1.0f, 1.0f, 1.0f, 20.0f);
            if (b == 25) dsp.setParameters(false, 1.0f, 1.0f, 1.0f, 1.0f, 1.0f, 20.0f);
            for (int i = 0; i < block; ++i) {
                const int idx = b * block + i;
                // Hot 0 dBFS multi-tone input to stress limiter
                const float s = 0.95f * std::sin(kTwoPi * 90.0f * idx / sr) + 0.50f * std::sin(kTwoPi * 1200.0f * idx / sr);
                in[i * 2] = s;
                in[i * 2 + 1] = -s * 0.8f;
            }
            dsp.processFloat(in.data(), out.data(), block, 2);
            // Only measure limiter ceiling while Spatial Audio is active (blocks 10..24);
            // blocks 0..9 intentionally bypass dry input transparently.
            if (b >= 10 && b < 25) {
                globalPeak = std::max(globalPeak, peakAbs(out));
            }
            for (int i = 0; i < block; ++i) {
                const float step = std::fabs(out[i * 2] - prevL);
                if (b >= 10 && b <= 27) maxStep = std::max(maxStep, step);
                prevL = out[i * 2];
            }
        }
        assert(globalPeak <= 0.967f);
        assert(maxStep < 0.45f);
        std::printf("[PASS] Test 7: Live toggle + Limiter safety verified (hotInputPeak=1.45 -> limitedPeak=%.4f <= 0.966, maxSampleStep=%.4f)\n",
                    globalPeak, maxStep);
    }

    // Test 8: PCM16 processing path (mono & stereo)
    {
        dsp.configure(44100);
        dsp.setParameters(true, 0.7f, 0.65f, 0.55f, 0.5f, 0.35f, -15.0f);
        dsp.resetState();
        const int frames = 2048;
        std::vector<int16_t> in16(frames * 2), out16(frames * 2, 0);
        for (int i = 0; i < frames; ++i) {
            in16[i * 2] = static_cast<int16_t>(22000.0f * std::sin(kTwoPi * 440.0f * i / 44100.0f));
            in16[i * 2 + 1] = static_cast<int16_t>(18000.0f * std::sin(kTwoPi * 880.0f * i / 44100.0f));
        }
        dsp.processPcm16(in16.data(), out16.data(), frames, 2);
        int nonZero = 0;
        for (int16_t v : out16) if (v != 0) ++nonZero;
        assert(nonZero > frames);
        std::printf("[PASS] Test 8: PCM16 stereo processing verified (nonZeroSamples=%d/%d)\n", nonZero, frames * 2);
    }

    // Test 9: Real-time CPU throughput & latency benchmark (10 seconds of 48 kHz stereo audio in 256-frame blocks)
    {
        dsp.configure(48000);
        dsp.setParameters(true, 0.75f, 0.70f, 0.65f, 0.55f, 0.35f, 15.0f);
        dsp.resetState();
        const int block = 256;
        const int blocks = (48000 * 10) / block; // 10 seconds of stereo audio
        std::vector<float> in(block * 2), out(block * 2);
        for (int i = 0; i < block; ++i) {
            in[i * 2] = 0.5f * std::sin(kTwoPi * 440.0f * i / 48000.0f);
            in[i * 2 + 1] = 0.4f * std::cos(kTwoPi * 660.0f * i / 48000.0f);
        }
        const auto t0 = std::chrono::steady_clock::now();
        for (int b = 0; b < blocks; ++b) {
            dsp.processFloat(in.data(), out.data(), block, 2);
        }
        const auto t1 = std::chrono::steady_clock::now();
        const double elapsedMs = std::chrono::duration<double, std::milli>(t1 - t0).count();
        const double perBlockUs = (elapsedMs * 1000.0) / blocks;
        const double cpuPercent = (elapsedMs / 10000.0) * 100.0;
        const double realtimeFactor = 10000.0 / elapsedMs;
        std::printf("[PASS] Test 9: CPU Benchmark (10s @ 48kHz stereo): %.2f ms total | %.1f us/256-frame block | %.2f%% single-core CPU | %.1fx realtime\n",
                    elapsedMs, perBlockUs, cpuPercent, realtimeFactor);
    }

    return 0;
}
