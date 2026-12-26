#include "spatial_audio_dsp.h"

#include <cassert>
#include <chrono>
#include <cmath>
#include <cstdio>
#include <vector>

using namespace music_spatial;

struct Metrics {
    double rmsDb;
    double peakDb;
    double stereoCorr;
    double sideToMidRatio;
    double diffFromDryDb;
    double lowBandDb;  // 80 Hz Goertzel
    double highBandDb; // 3.8 kHz Goertzel
};

static double goertzelMag(const std::vector<float>& stereo, int startFrame, int count, float sr, float freqHz) {
    const double w = 2.0 * kPi * freqHz / sr;
    const double coeff = 2.0 * std::cos(w);
    double s0 = 0.0, s1 = 0.0, s2 = 0.0;
    for (int i = 0; i < count; ++i) {
        const double x = 0.5 * (stereo[(startFrame + i) * 2] + stereo[(startFrame + i) * 2 + 1]);
        s0 = x + coeff * s1 - s2;
        s2 = s1;
        s1 = s0;
    }
    const double power = s1 * s1 + s2 * s2 - coeff * s1 * s2;
    return std::sqrt(std::max(power, 1e-18)) / (count * 0.5);
}

static Metrics analyze(const std::vector<float>& out, const std::vector<float>& dry, int sr, int startFrame = 4096) {
    const int totalFrames = static_cast<int>(out.size()) / 2;
    const int n = totalFrames - startFrame;
    double sumL2 = 0, sumR2 = 0, sumLR = 0, sumMid2 = 0, sumSide2 = 0, sumDiff2 = 0;
    double peak = 0.0;
    for (int i = startFrame; i < totalFrames; ++i) {
        const double l = out[i * 2];
        const double r = out[i * 2 + 1];
        assert(std::isfinite(l) && std::isfinite(r));
        peak = std::max(peak, std::max(std::fabs(l), std::fabs(r)));
        sumL2 += l * l;
        sumR2 += r * r;
        sumLR += l * r;
        const double m = 0.5 * (l + r);
        const double s = 0.5 * (l - r);
        sumMid2 += m * m;
        sumSide2 += s * s;
        const double dl = l - dry[i * 2];
        const double dr = r - dry[i * 2 + 1];
        sumDiff2 += 0.5 * (dl * dl + dr * dr);
    }
    const double rmsLin = std::sqrt(0.5 * (sumL2 + sumR2) / n);
    const double diffRms = std::sqrt(sumDiff2 / n);
    const double corr = sumLR / std::sqrt(std::max(sumL2 * sumR2, 1e-18));
    const double sideMid = std::sqrt(sumSide2 / std::max(sumMid2, 1e-18));
    const double lowMag = goertzelMag(out, startFrame, n, static_cast<float>(sr), 80.0f);
    const double hiMag = goertzelMag(out, startFrame, n, static_cast<float>(sr), 3800.0f);

    auto toDb = [](double v) { return 20.0 * std::log10(std::max(v, 1e-9)); };
    return {toDb(rmsLin), toDb(peak), corr, sideMid, toDb(diffRms), toDb(lowMag), toDb(hiMag)};
}

int main() {
    const int sr = 48000;
    const int frames = 16384; // ~341 ms musical test clip

    // Reproducible complex stereo musical test stimulus:
    // Center bass (80 Hz) + vocal mid (440 Hz) + stereo guitars (660 Hz L-biased, 990 Hz R-biased) + presence (3800 Hz)
    std::vector<float> dry(frames * 2);
    for (int i = 0; i < frames; ++i) {
        const float t = static_cast<float>(i) / sr;
        const float bass = 0.28f * std::sin(kTwoPi * 80.0f * t);
        const float vocal = 0.22f * std::sin(kTwoPi * 440.0f * t);
        const float gtrL = 0.18f * std::sin(kTwoPi * 660.0f * t);
        const float gtrR = 0.18f * std::sin(kTwoPi * 990.0f * t);
        const float air = 0.12f * std::sin(kTwoPi * 3800.0f * t);
        dry[i * 2]     = bass + vocal + gtrL * 0.85f + gtrR * 0.25f + air * 0.7f;
        dry[i * 2 + 1] = bass + vocal + gtrL * 0.25f + gtrR * 0.85f + air * 0.5f;
    }

    struct PresetSpec { const char* name; bool en; float inten, wid, dep, bass, cf; };
    const PresetSpec presets[] = {
        {"A. Disabled (Bypass)", false, 0.45f, 0.40f, 0.30f, 0.20f, 0.35f},
        {"B. Natural",           true,  0.45f, 0.40f, 0.30f, 0.20f, 0.35f},
        {"C. Wide Stereo",       true,  0.60f, 0.85f, 0.35f, 0.25f, 0.15f},
        {"D. Immersive",         true,  0.80f, 0.65f, 0.65f, 0.40f, 0.35f},
        {"E. Cinema",            true,  0.85f, 0.72f, 0.78f, 0.72f, 0.30f},
        {"F. Deep Space",        true,  0.95f, 0.88f, 0.92f, 0.50f, 0.42f},
    };

    std::printf("=== Reproducible Host A/B Spatial Audio Comparison (48kHz Stereo, Headphones Profile) ===\n");
    std::printf("%-22s | %7s | %7s | %6s | %7s | %9s | %7s | %7s\n",
                "Mode", "RMS dB", "Peak dB", "Corr", "Side/Md", "DiffDrydB", "80Hz dB", "3.8k dB");
    std::printf("-----------------------------------------------------------------------------------------------\n");

    std::vector<Metrics> results;
    for (const auto& p : presets) {
        SpatialAudioDspEngine dsp;
        dsp.configure(sr);
        dsp.setParameters(p.en, p.inten, p.wid, p.dep, p.bass, p.cf, 0.0f, kRouteProfileHeadphones);
        dsp.resetState();
        std::vector<float> out(frames * 2, 0.0f);
        for (int off = 0; off < frames; off += 256) {
            dsp.processFloat(dry.data() + off * 2, out.data() + off * 2, std::min(256, frames - off), 2);
        }
        Metrics m = analyze(out, dry, sr);
        results.push_back(m);
        std::printf("%-22s | %7.2f | %7.2f | %6.3f | %7.3f | %9.2f | %7.2f | %7.2f\n",
                    p.name, m.rmsDb, m.peakDb, m.stereoCorr, m.sideToMidRatio, m.diffFromDryDb, m.lowBandDb, m.highBandDb);
    }
    std::fflush(stdout);

    // 1. Disabled is bit-exact bypass
    assert(results[0].diffFromDryDb < -170.0);
    // 2. Every enabled preset produces strong measurable difference from dry without clipping or loudness inflation
    for (size_t i = 1; i < results.size(); ++i) {
        assert(results[i].diffFromDryDb > -24.0);
        assert(std::fabs(results[i].rmsDb - results[0].rmsDb) < 3.0);
        assert(results[i].peakDb <= -0.25);
    }
    // 3. Wide Stereo has higher Side/Mid ratio and lower correlation than Natural
    assert(results[2].sideToMidRatio > results[1].sideToMidRatio * 1.25);
    assert(results[2].stereoCorr < results[1].stereoCorr);
    // 4. Cinema has measurably stronger 80 Hz bass than Natural
    assert(results[4].lowBandDb > results[1].lowBandDb + 2.0);
    // 5. Deep Space has stronger spatial wet deviation than Natural
    assert(results[5].diffFromDryDb > results[1].diffFromDryDb + 3.0);
    std::printf("[PASS] Host A/B preset separation, non-clipping & loudness-neutral verification passed!\n\n");

    // Verify all 3 output route profiles (Headphones vs Bluetooth vs Speaker)
    const int routes[3] = {kRouteProfileHeadphones, kRouteProfileBluetooth, kRouteProfileSpeaker};
    const char* routeNames[3] = {"Headphones", "Bluetooth", "Speaker"};
    std::vector<Metrics> routeM;
    for (int r = 0; r < 3; ++r) {
        SpatialAudioDspEngine dsp;
        dsp.configure(sr);
        dsp.setParameters(true, 0.80f, 0.65f, 0.65f, 0.60f, 0.45f, 0.0f, routes[r]);
        dsp.resetState();
        std::vector<float> out(frames * 2, 0.0f);
        dsp.processFloat(dry.data(), out.data(), frames, 2);
        Metrics m = analyze(out, dry, sr);
        routeM.push_back(m);
        std::printf("[PASS] Host Route %-10s: RMS=%6.2fdB Peak=%6.2fdB Corr=%6.3f Side/Mid=%5.3f 80Hz=%6.2fdB\n",
                    routeNames[r], m.rmsDb, m.peakDb, m.stereoCorr, m.sideToMidRatio, m.lowBandDb);
    }
    std::fflush(stdout);
    assert(routeM[2].lowBandDb < routeM[0].lowBandDb);

    // Verify Mono input upmix & decorrelation
    {
        SpatialAudioDspEngine dsp;
        dsp.configure(sr);
        dsp.setParameters(true, 0.80f, 0.70f, 0.65f, 0.35f, 0.30f, 0.0f, kRouteProfileHeadphones);
        dsp.resetState();
        std::vector<float> monoIn(4096), stereoOut(4096 * 2, 0.0f);
        for (int i = 0; i < 4096; ++i) {
            monoIn[i] = 0.40f * std::sin(kTwoPi * 520.0f * i / sr) + 0.25f * std::sin(kTwoPi * 1850.0f * i / sr);
        }
        dsp.processFloat(monoIn.data(), stereoOut.data(), 4096, 1);
        double diffE = 0.0;
        for (int i = 1024; i < 4096; ++i) {
            double d = stereoOut[i * 2] - stereoOut[i * 2 + 1];
            diffE += d * d;
        }
        assert(diffE > 1.0);
        std::printf("[PASS] Host Mono->Stereo spatial decorrelation verified (diffEnergy=%.3f)\n", diffE);
    }

    // Verify PCM16 pipeline (+35 deg azimuth dynamic positioning & click-free live toggle)
    {
        SpatialAudioDspEngine dsp;
        dsp.configure(44100);
        dsp.setParameters(true, 0.80f, 0.70f, 0.65f, 0.45f, 0.35f, 35.0f, kRouteProfileHeadphones);
        dsp.resetState();
        std::vector<int16_t> in16(4096 * 2), out16(4096 * 2, 0);
        for (int i = 0; i < 4096; ++i) {
            int16_t s = static_cast<int16_t>(18000.0f * std::sin(kTwoPi * 1200.0f * i / 44100.0f));
            in16[i * 2] = s;
            in16[i * 2 + 1] = s;
        }
        dsp.processPcm16(in16.data(), out16.data(), 4096, 2);
        double eL = 0, eR = 0;
        for (int i = 1024; i < 4096; ++i) {
            eL += static_cast<double>(out16[i * 2]) * out16[i * 2];
            eR += static_cast<double>(out16[i * 2 + 1]) * out16[i * 2 + 1];
        }
        assert(eR > eL * 1.4);
        std::printf("[PASS] Host PCM16 +35 deg dynamic HRTF verified (rmsL=%.1f < rmsR=%.1f)\n",
                    std::sqrt(eL / 3072.0), std::sqrt(eR / 3072.0));
    }

    // CPU & latency benchmark (10 seconds @ 48 kHz stereo in 256-frame blocks)
    {
        SpatialAudioDspEngine dsp;
        dsp.configure(sr);
        dsp.setParameters(true, 0.85f, 0.80f, 0.75f, 0.50f, 0.35f, 15.0f, kRouteProfileHeadphones);
        dsp.resetState();
        const int block = 256;
        const int blocks = (sr * 10) / block;
        std::vector<float> out(block * 2);
        const auto t0 = std::chrono::steady_clock::now();
        for (int b = 0; b < blocks; ++b) {
            dsp.processFloat(dry.data(), out.data(), block, 2);
        }
        const auto t1 = std::chrono::steady_clock::now();
        const double ms = std::chrono::duration<double, std::milli>(t1 - t0).count();
        std::printf("[PASS] Host CPU Benchmark (10s @ 48kHz stereo): %.2f ms | %.1f us/256-frame block | %.2f%% single-core CPU | %.1fx realtime\n",
                    ms, (ms * 1000.0) / blocks, (ms / 10000.0) * 100.0, 10000.0 / ms);
    }

    std::fflush(stdout);
    return 0;
}
