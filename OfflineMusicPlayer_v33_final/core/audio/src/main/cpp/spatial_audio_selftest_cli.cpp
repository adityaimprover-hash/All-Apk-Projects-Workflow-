#include "spatial_audio_dsp.h"

#include <cassert>
#include <chrono>
#include <cmath>
#include <cstdio>
#include <vector>

using namespace music_spatial;

struct ModeMetrics {
    double rmsDb;
    double peakDb;
    double midDb;
    double sideDb;
    double sideToMid;
    double stereoCorr;
    double monoRetentionDb;
    double low80Db;
    double mid1kDb;
    double high38kDb;
    double diffMatchedDb; // Relative dB vs dry after exact RMS loudness matching
    double latencyUsPer256;
    int framesProcessed;
};

static double goertzelBand(const std::vector<float>& stereo, int start, int n, float sr, float freqHz) {
    const double w = 2.0 * kPi * freqHz / sr;
    const double coeff = 2.0 * std::cos(w);
    double s0 = 0, s1 = 0, s2 = 0;
    for (int i = 0; i < n; ++i) {
        const double x = 0.5 * (stereo[(start + i) * 2] + stereo[(start + i) * 2 + 1]);
        s0 = x + coeff * s1 - s2;
        s2 = s1;
        s1 = s0;
    }
    const double p = s1 * s1 + s2 * s2 - coeff * s1 * s2;
    return std::sqrt(std::max(p, 1e-18)) / (n * 0.5);
}

static ModeMetrics measureMode(
    const std::vector<float>& out,
    const std::vector<float>& dry,
    int sr,
    double latencyUsPer256,
    int startFrame = 4096
) {
    const int totalFrames = static_cast<int>(out.size()) / 2;
    const int n = totalFrames - startFrame;
    double sumL2 = 0, sumR2 = 0, sumLR = 0;
    double sumMid2 = 0, sumSide2 = 0, sumDryMid2 = 0, sumDry2 = 0;
    double peak = 0;

    for (int i = startFrame; i < totalFrames; ++i) {
        const double l = out[i * 2], r = out[i * 2 + 1];
        const double dl = dry[i * 2], dr = dry[i * 2 + 1];
        assert(std::isfinite(l) && std::isfinite(r));
        peak = std::max(peak, std::max(std::fabs(l), std::fabs(r)));
        sumL2 += l * l;
        sumR2 += r * r;
        sumLR += l * r;
        const double m = 0.5 * (l + r);
        const double s = 0.5 * (l - r);
        const double dm = 0.5 * (dl + dr);
        sumMid2 += m * m;
        sumSide2 += s * s;
        sumDryMid2 += dm * dm;
        sumDry2 += 0.5 * (dl * dl + dr * dr);
    }

    const double rmsOut = std::sqrt(0.5 * (sumL2 + sumR2) / n);
    const double rmsDry = std::sqrt(sumDry2 / n);
    const double matchGain = rmsDry / std::max(rmsOut, 1e-9);

    double sumMatchedDiff2 = 0;
    for (int i = startFrame; i < totalFrames; ++i) {
        const double diffL = out[i * 2] * matchGain - dry[i * 2];
        const double diffR = out[i * 2 + 1] * matchGain - dry[i * 2 + 1];
        sumMatchedDiff2 += 0.5 * (diffL * diffL + diffR * diffR);
    }
    const double diffMatchedRms = std::sqrt(sumMatchedDiff2 / n);

    const double midRms = std::sqrt(sumMid2 / n);
    const double sideRms = std::sqrt(sumSide2 / n);
    const double dryMidRms = std::sqrt(sumDryMid2 / n);
    const double corr = sumLR / std::sqrt(std::max(sumL2 * sumR2, 1e-18));
    const double sideMid = sideRms / std::max(midRms, 1e-9);
    const double monoRet = 20.0 * std::log10(std::max(midRms, 1e-9) / std::max(dryMidRms, 1e-9));

    auto toDb = [](double v) { return 20.0 * std::log10(std::max(v, 1e-9)); };
    return {
        toDb(rmsOut),
        toDb(peak),
        toDb(midRms),
        toDb(sideRms),
        sideMid,
        corr,
        monoRet,
        toDb(goertzelBand(out, startFrame, n, static_cast<float>(sr), 80.0f)),
        toDb(goertzelBand(out, startFrame, n, static_cast<float>(sr), 1000.0f)),
        toDb(goertzelBand(out, startFrame, n, static_cast<float>(sr), 3800.0f)),
        toDb(diffMatchedRms / std::max(rmsDry, 1e-9)),
        latencyUsPer256,
        totalFrames
    };
}

static std::vector<float> makeMusicalStimulus(int sr, int frames) {
    std::vector<float> dry(frames * 2);
    for (int i = 0; i < frames; ++i) {
        const float t = static_cast<float>(i) / sr;
        const float bass = 0.25f * std::sin(kTwoPi * 80.0f * t);
        const float vocal = 0.20f * std::sin(kTwoPi * 1000.0f * t);
        const float gtrL = 0.16f * std::sin(kTwoPi * 620.0f * t);
        const float gtrR = 0.16f * std::sin(kTwoPi * 940.0f * t);
        const float air = 0.12f * std::sin(kTwoPi * 3800.0f * t);
        dry[i * 2]     = bass + vocal + gtrL * 0.85f + gtrR * 0.22f + air * 0.72f;
        dry[i * 2 + 1] = bass + vocal + gtrL * 0.22f + gtrR * 0.85f + air * 0.48f;
    }
    return dry;
}

static void runAbTable(int sr) {
    const int frames = 16384;
    const auto dry = makeMusicalStimulus(sr, frames);

    struct Entry { const char* name; bool en; int mode; };
    const Entry entries[] = {
        {"Bypass (Original)", false, kModeWideStereo},
        {"Wide Stereo",       true,  kModeWideStereo},
        {"3D Surround",       true,  kModeSurround3D},
        {"Immersive Cinema",  true,  kModeImmersiveCinema},
    };

    std::printf("\n=== Host A/B Verification @ %d Hz Stereo (Wired Headphones, Loudness-Matched) ===\n", sr);
    std::printf("%-18s | %6s | %6s | %6s | %6s | %5s | %5s | %6s | %6s | %6s | %6s | %7s | %6s\n",
                "Mode", "RMSdB", "PkdB", "Mid dB", "Sid dB", "S/M", "Corr", "MonoPh", "80Hz", "1kHz", "3.8k", "RelDiff", "Lat us");
    std::printf("------------------------------------------------------------------------------------------------------------------------------\n");

    std::vector<ModeMetrics> ms;
    std::vector<std::vector<float>> outputs;
    for (const auto& e : entries) {
        SpatialAudioDspEngine dsp;
        dsp.configure(sr);
        dsp.setParameters(e.en, e.mode, 0.75f, 0.75f, 0.65f, 0.20f, 0.60f, 0.55f, 0.40f, 0.30f, kRouteWiredHeadphones);
        dsp.resetState();

        std::vector<float> out(frames * 2, 0.0f);
        const auto t0 = std::chrono::steady_clock::now();
        int blocks = 0;
        for (int off = 0; off < frames; off += 256) {
            dsp.processFloat(dry.data() + off * 2, out.data() + off * 2, std::min(256, frames - off), 2);
            ++blocks;
        }
        const auto t1 = std::chrono::steady_clock::now();
        const double usPerBlock = std::chrono::duration<double, std::micro>(t1 - t0).count() / blocks;

        ModeMetrics m = measureMode(out, dry, sr, usPerBlock);
        ms.push_back(m);
        outputs.push_back(out);
        std::printf("%-18s | %6.2f | %6.2f | %6.2f | %6.2f | %5.3f | %5.3f | %+5.2f | %6.2f | %6.2f | %6.2f | %7.2f | %6.1f\n",
                    e.name, m.rmsDb, m.peakDb, m.midDb, m.sideDb, m.sideToMid, m.stereoCorr,
                    m.monoRetentionDb, m.low80Db, m.mid1kDb, m.high38kDb, m.diffMatchedDb, m.latencyUsPer256);
    }

    auto pairDiffDb = [&](int a, int b) {
        double sum = 0;
        const int n = frames - 4096;
        for (int i = 4096; i < frames; ++i) {
            const double dl = outputs[a][i * 2] - outputs[b][i * 2];
            const double dr = outputs[a][i * 2 + 1] - outputs[b][i * 2 + 1];
            sum += 0.5 * (dl * dl + dr * dr);
        }
        const double dryR = std::pow(10.0, ms[0].rmsDb / 20.0);
        return 20.0 * std::log10(std::max(std::sqrt(sum / n) / std::max(dryR, 1e-9), 1e-9));
    };
    const double d12 = pairDiffDb(1, 2);
    const double d13 = pairDiffDb(1, 3);
    const double d23 = pairDiffDb(2, 3);
    std::printf("Inter-mode separation @ %d Hz: Wide<->3D = %.2f dB | Wide<->Cinema = %.2f dB | 3D<->Cinema = %.2f dB\n",
                sr, d12, d13, d23);
    std::fflush(stdout);

    assert(ms[0].diffMatchedDb < -170.0);
    for (int i = 1; i <= 3; ++i) {
        assert(ms[i].diffMatchedDb > -15.0);
        assert(std::fabs(ms[i].rmsDb - ms[0].rmsDb) < 1.5);
        assert(ms[i].peakDb <= -0.25);
        assert(ms[i].monoRetentionDb > -4.5);
    }
    assert(d12 > -14.0 && d13 > -14.0 && d23 > -14.0);
    assert(ms[1].sideToMid > ms[0].sideToMid * 1.35);
    std::printf("[PASS] A/B Verification @ %d Hz passed (all 3 modes distinct, loudness-matched, phase-safe)!\n", sr);
}

int main() {
    runAbTable(44100);
    runAbTable(48000);

    const int sr = 48000;
    const int frames = 16384;
    const auto dry = makeMusicalStimulus(sr, frames);

    // 1b. Verify canonical default parameters match Kotlin SpatialAudioConfig.DEFAULT
    {
        SpatialAudioDspEngine defDsp;
        const SpatialParams p = defDsp.getParameters();
        assert(!p.enabled && p.mode == kModeWideStereo && p.routeProfile == kRouteUnknownSystem);
        assert(std::fabs(p.spatialIntensity - 0.45f) < 1e-5f);
        assert(std::fabs(p.stereoWidth - 0.48f) < 1e-5f);
        assert(std::fabs(p.surroundDepth - 0.25f) < 1e-5f);
        assert(std::fabs(p.frontRearPosition - 0.40f) < 1e-5f);
        assert(std::fabs(p.roomSize - 0.25f) < 1e-5f);
        assert(std::fabs(p.earlyReflection - 0.20f) < 1e-5f);
        assert(std::fabs(p.bassEnhancement - 0.20f) < 1e-5f);
        assert(std::fabs(p.crossfeed - 0.32f) < 1e-5f);
        std::printf("\n[PASS] Canonical C++/Kotlin default parameter & Unknown route parity verified\n");
    }

    // 2. Test all 5 Output Route Profiles (including Unknown / System Output & 58 Hz Speaker HPF verification)
    std::printf("\n=== Host Output-Route Profile Verification (Immersive Cinema @ 48 kHz) ===\n");
    const int routes[5] = {
        kRouteWiredHeadphones, kRouteBluetoothHeadphones, kRouteBuiltInSpeaker, kRouteBluetoothSpeaker, kRouteUnknownSystem
    };
    const char* routeNames[5] = {
        "Wired Headphones (28Hz)", "Bluetooth HP (28Hz)", "Built-in Spk (58Hz)", "Bluetooth Spk (42Hz)", "Unknown/System (35Hz)"
    };
    std::vector<ModeMetrics> routeRes;
    // Also measure 40 Hz sub-bass attenuation to directly verify 58 Hz vs 42 Hz vs 35 Hz vs 28 Hz HPF cutoffs
    std::vector<float> sub40(frames * 2);
    for (int i = 0; i < frames; ++i) {
        const float s = 0.40f * std::sin(kTwoPi * 40.0f * i / sr);
        sub40[i * 2] = s;
        sub40[i * 2 + 1] = s;
    }
    double sub40Db[5] = {0};
    for (int r = 0; r < 5; ++r) {
        SpatialAudioDspEngine dsp;
        dsp.configure(sr);
        dsp.setParameters(true, kModeImmersiveCinema, 0.80f, 0.70f, 0.70f, 0.0f, 0.65f, 0.55f, 0.70f, 0.45f, routes[r]);
        dsp.resetState();
        std::vector<float> out(frames * 2, 0.0f);
        dsp.processFloat(dry.data(), out.data(), frames, 2);
        ModeMetrics m = measureMode(out, dry, sr, 0.0);
        routeRes.push_back(m);

        // Measure 40 Hz HPF response with bassEnhancement=0 to verify pure HPF cutoff ordering
        SpatialAudioDspEngine hpDsp;
        hpDsp.configure(sr);
        hpDsp.setParameters(true, kModeWideStereo, 0.50f, 0.40f, 0.0f, 0.0f, 0.0f, 0.0f, 0.0f, 0.0f, routes[r]);
        hpDsp.resetState();
        std::vector<float> out40(frames * 2, 0.0f);
        hpDsp.processFloat(sub40.data(), out40.data(), frames, 2);
        sub40Db[r] = 20.0 * std::log10(std::max(goertzelBand(out40, 4096, frames - 4096, static_cast<float>(sr), 40.0f), 1e-9));

        std::printf("[PASS] Route %-22s: RMS=%6.2fdB Peak=%6.2fdB Corr=%5.3f 80Hz=%6.2fdB 40HzHPF=%6.2fdB\n",
                    routeNames[r], m.rmsDb, m.peakDb, m.stereoCorr, m.low80Db, sub40Db[r]);
        assert(m.peakDb <= -0.25);
    }
    std::fflush(stdout);
    // Built-in speaker (58 Hz HPF) must attenuate 40 Hz more strongly than BT Speaker (42 Hz), Unknown (35 Hz), and Headphones (28 Hz)
    assert(routeRes[2].low80Db < routeRes[0].low80Db);
    assert(sub40Db[2] < sub40Db[3] && sub40Db[3] < sub40Db[4] && sub40Db[4] < sub40Db[0]);
    std::printf("[PASS] HPF cutoff ordering verified at 40 Hz: Built-in(58Hz)=%.2f < BTSpk(42Hz)=%.2f < Unknown(35Hz)=%.2f < WiredHP(28Hz)=%.2f dB\n",
                sub40Db[2], sub40Db[3], sub40Db[4], sub40Db[0]);

    // 3. Test Front/Rear Positioning in 3D Surround
    {
        SpatialAudioDspEngine dsp;
        dsp.configure(sr);
        std::vector<float> outFront(frames * 2), outRear(frames * 2);
        dsp.setParameters(true, kModeSurround3D, 0.85f, 0.60f, 0.75f, +1.0f, 0.50f, 0.45f, 0.25f, 0.25f, kRouteWiredHeadphones);
        dsp.resetState();
        dsp.processFloat(dry.data(), outFront.data(), frames, 2);

        dsp.setParameters(true, kModeSurround3D, 0.85f, 0.60f, 0.75f, -1.0f, 0.50f, 0.45f, 0.25f, 0.25f, kRouteWiredHeadphones);
        dsp.resetState();
        dsp.processFloat(dry.data(), outRear.data(), frames, 2);

        const auto mF = measureMode(outFront, dry, sr, 0.0);
        const auto mR = measureMode(outRear, dry, sr, 0.0);
        std::printf("[PASS] 3D Surround Front vs Rear Pinna Cue: Front 3.8k=%.2fdB | Rear 3.8k=%.2fdB | Front Corr=%.3f | Rear Corr=%.3f\n",
                    mF.high38kDb, mR.high38kDb, mF.stereoCorr, mR.stereoCorr);
        assert(mF.high38kDb > mR.high38kDb + 0.5 || mR.stereoCorr < mF.stereoCorr);
    }

    // 4. Test Measured HRIR Convolution Support in 3D Surround
    {
        SpatialAudioDspEngine dsp;
        dsp.configure(sr);
        assert(!dsp.hasMeasuredHrir());
        float irL[32] = {0}, irR[32] = {0};
        irL[0] = 0.85f; irL[5] = -0.18f; irL[12] = 0.09f;
        irR[3] = 0.72f; irR[9] = -0.15f; irR[18] = 0.08f;
        dsp.loadMeasuredHrir(irL, irR, 32);
        assert(dsp.hasMeasuredHrir());
        dsp.setParameters(true, kModeSurround3D, 0.80f, 0.50f, 0.50f, 0.2f, 0.40f, 0.35f, 0.20f, 0.25f, kRouteWiredHeadphones);
        dsp.resetState();
        std::vector<float> out(frames * 2);
        dsp.processFloat(dry.data(), out.data(), frames, 2);
        const auto m = measureMode(out, dry, sr, 0.0);
        assert(m.peakDb <= -0.25 && m.diffMatchedDb > -15.0);
        std::printf("[PASS] Measured HRIR 32-tap convolution verified (RMS=%.2fdB, Peak=%.2fdB, RelDiff=%.2fdB)\n",
                    m.rmsDb, m.peakDb, m.diffMatchedDb);
    }

    // 5. Test Mono Compatibility across all 3 modes
    {
        std::vector<float> monoIn(8192);
        for (int i = 0; i < 8192; ++i) {
            monoIn[i] = 0.35f * std::sin(kTwoPi * 520.0f * i / sr) + 0.20f * std::sin(kTwoPi * 2100.0f * i / sr);
        }
        const int modes[3] = {kModeWideStereo, kModeSurround3D, kModeImmersiveCinema};
        const char* names[3] = {"Wide Stereo", "3D Surround", "Immersive Cinema"};
        for (int k = 0; k < 3; ++k) {
            SpatialAudioDspEngine dsp;
            dsp.configure(sr);
            dsp.setParameters(true, modes[k], 0.80f, 0.75f, 0.70f, 0.0f, 0.60f, 0.50f, 0.30f, 0.25f, kRouteWiredHeadphones);
            dsp.resetState();
            std::vector<float> out(8192 * 2);
            dsp.processFloat(monoIn.data(), out.data(), 8192, 1);
            double diffE = 0.0, peak = 0.0;
            for (int i = 2048; i < 8192; ++i) {
                const double d = out[i * 2] - out[i * 2 + 1];
                diffE += d * d;
                peak = std::max(peak, static_cast<double>(std::max(std::fabs(out[i * 2]), std::fabs(out[i * 2 + 1]))));
            }
            assert(diffE > 0.5 && peak <= 0.967);
            std::printf("[PASS] Mono->Stereo %-16s: diffEnergy=%7.3f, peak=%.4f\n", names[k], diffE, peak);
        }
    }

    // 6. Test PCM16 path across all 3 modes (matching ExoPlayer DefaultAudioSink PCM16 pipeline)
    {
        std::vector<int16_t> in16(4096 * 2), out16(4096 * 2, 0);
        for (int i = 0; i < 4096; ++i) {
            in16[i * 2] = static_cast<int16_t>(dry[i * 2] * 28000.0f);
            in16[i * 2 + 1] = static_cast<int16_t>(dry[i * 2 + 1] * 28000.0f);
        }
        for (int m = 0; m < 3; ++m) {
            SpatialAudioDspEngine dsp;
            dsp.configure(44100);
            dsp.setParameters(true, m, 0.80f, 0.75f, 0.65f, 0.1f, 0.60f, 0.50f, 0.35f, 0.30f, kRouteWiredHeadphones);
            dsp.resetState();
            dsp.processPcm16(in16.data(), out16.data(), 4096, 2);
            int changed = 0;
            for (size_t i = 0; i < in16.size(); ++i) if (in16[i] != out16[i]) ++changed;
            assert(changed > 6000);
        }
        std::printf("[PASS] PCM16 44.1 kHz processing verified across all 3 modes\n");
    }

    // 7. 30-second Long-Session + Live Mode Switch + Hot Clipping Stress Benchmark
    {
        SpatialAudioDspEngine dsp;
        dsp.configure(sr);
        dsp.setParameters(true, kModeWideStereo, 1.0f, 1.0f, 1.0f, 0.0f, 1.0f, 1.0f, 1.0f, 0.5f, kRouteWiredHeadphones);
        dsp.resetState();

        const int block = 256;
        const int totalBlocks = (sr * 30) / block;
        std::vector<float> hotIn(block * 2), out(block * 2);
        for (int i = 0; i < block; ++i) {
            const float s = 0.95f * std::sin(kTwoPi * 85.0f * i / sr) + 0.45f * std::sin(kTwoPi * 1400.0f * i / sr);
            hotIn[i * 2] = s;
            hotIn[i * 2 + 1] = -s * 0.75f;
        }
        float maxPeak = 0.0f;
        const auto t0 = std::chrono::steady_clock::now();
        for (int b = 0; b < totalBlocks; ++b) {
            if (b == totalBlocks / 3) {
                dsp.setParameters(true, kModeSurround3D, 0.9f, 0.8f, 0.8f, -0.5f, 0.7f, 0.6f, 0.6f, 0.4f, kRouteWiredHeadphones);
            } else if (b == (2 * totalBlocks) / 3) {
                dsp.setParameters(true, kModeImmersiveCinema, 0.95f, 0.85f, 0.9f, -0.3f, 0.9f, 0.75f, 0.85f, 0.35f, kRouteWiredHeadphones);
            }
            dsp.processFloat(hotIn.data(), out.data(), block, 2);
            for (float v : out) {
                assert(std::isfinite(v));
                maxPeak = std::max(maxPeak, std::fabs(v));
            }
        }
        const auto t1 = std::chrono::steady_clock::now();
        const double ms = std::chrono::duration<double, std::milli>(t1 - t0).count();
        assert(maxPeak <= 0.967f);
        std::printf("[PASS] 30s Long-Session + Live Mode Switch + Hot Stress: %.2f ms | %.1f us/block | %.2f%% 1-core CPU | peak=%.4f\n",
                    ms, (ms * 1000.0) / totalBlocks, (ms / 30000.0) * 100.0, maxPeak);
    }

    std::fflush(stdout);
    return 0;
}
