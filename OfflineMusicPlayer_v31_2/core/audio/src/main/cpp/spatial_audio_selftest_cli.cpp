#include "spatial_audio_dsp.h"

#include <atomic>
#include <cassert>
#include <chrono>
#include <cmath>
#include <cstdio>
#include <cstdlib>
#include <new>
#include <vector>

static std::atomic<bool> gTrackAllocs{false};
static std::atomic<uint64_t> gAllocCount{0};

#if defined(__GNUC__) || defined(__clang__)
#define NOINLINE_ATTR __attribute__((noinline))
#else
#define NOINLINE_ATTR
#endif

NOINLINE_ATTR void* operator new(std::size_t size) {
    if (gTrackAllocs.load(std::memory_order_relaxed)) {
        gAllocCount.fetch_add(1, std::memory_order_relaxed);
    }
    void* p = std::malloc(size == 0 ? 1 : size);
    if (!p) throw std::bad_alloc();
    return p;
}

NOINLINE_ATTR void operator delete(void* p) noexcept {
    std::free(p);
}

NOINLINE_ATTR void operator delete(void* p, std::size_t) noexcept {
    operator delete(p);
}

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
    double diffMatchedDb;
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

static double toDb(double v) {
    return 20.0 * std::log10(std::max(v, 1e-9));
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

static void runFiveModeTable(int sr, int routeProfile, const char* routeLabel) {
    const int frames = 16384;
    const auto dry = makeMusicalStimulus(sr, frames);

    struct Entry { const char* name; bool en; int mode; };
    const Entry entries[] = {
        {"Bypass (Original)", false, kModeNatural},
        {"Natural",           true,  kModeNatural},
        {"Wide Stereo",       true,  kModeWideStereo},
        {"Immersive",         true,  kModeImmersive},
        {"Cinema",            true,  kModeCinema},
        {"Deep Space",        true,  kModeDeepSpace},
    };

    std::printf("\n=== V31 5-Mode A/B Verification @ %d Hz Stereo (%s, Intensity=75%%, Bass=30%%) ===\n", sr, routeLabel);
    std::printf("%-18s | %6s | %6s | %6s | %6s | %5s | %5s | %6s | %6s | %6s | %6s | %7s | %6s\n",
                "Mode", "RMSdB", "PkdB", "Mid dB", "Sid dB", "S/M", "Corr", "MonoPh", "80Hz", "1kHz", "3.8k", "RelDiff", "Lat us");
    std::printf("------------------------------------------------------------------------------------------------------------------------------\n");

    std::vector<ModeMetrics> ms;
    std::vector<std::vector<float>> outputs;
    for (const auto& e : entries) {
        SpatialAudioDspEngine dsp;
        dsp.configure(sr);
        dsp.setParameters(e.en, e.mode, 0.75f, 0.30f, routeProfile);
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
        return toDb(std::sqrt(sum / n) / std::max(dryR, 1e-9));
    };

    double minSep = 0.0;
    bool firstPair = true;
    for (int a = 1; a <= 5; ++a) {
        for (int b = a + 1; b <= 5; ++b) {
            const double d = pairDiffDb(a, b);
            if (firstPair || d < minSep) { minSep = d; firstPair = false; }
            assert(d > -18.0);
        }
    }
    std::printf("Pairwise separation (%s @ %d Hz): minPairDiff=%.2f dB | Nat<->Wide=%.2f | Wide<->Imm=%.2f | Imm<->Cin=%.2f | Cin<->Deep=%.2f dB\n",
                routeLabel, sr, minSep, pairDiffDb(1, 2), pairDiffDb(2, 3), pairDiffDb(3, 4), pairDiffDb(4, 5));

    assert(ms[0].diffMatchedDb < -170.0);
    for (int i = 1; i <= 5; ++i) {
        assert(ms[i].diffMatchedDb > -24.0);
        assert(std::fabs(ms[i].rmsDb - ms[0].rmsDb) < 2.2);
        assert(ms[i].peakDb <= -0.25);
        assert(ms[i].monoRetentionDb > -5.5);
    }
    assert(ms[2].sideToMid > ms[1].sideToMid * 1.25);
    assert(ms[2].sideToMid > ms[0].sideToMid * 1.65);
    assert(ms[1].diffMatchedDb < ms[3].diffMatchedDb && ms[1].diffMatchedDb < ms[4].diffMatchedDb && ms[1].diffMatchedDb < ms[5].diffMatchedDb);
    std::printf("[PASS] All 5 Modes verified distinct, loudness-balanced & phase-safe @ %d Hz (%s)!\n", sr, routeLabel);
}

int main() {
    runFiveModeTable(44100, kRouteWiredHeadphones, "Wired Headphones");
    runFiveModeTable(48000, kRouteWiredHeadphones, "Wired Headphones");
    runFiveModeTable(48000, kRouteBuiltInSpeaker, "Built-in Speaker");

    const int sr = 48000;
    const int frames = 16384;
    const auto dry = makeMusicalStimulus(sr, frames);

    // 1. Acoustic Tail Hierarchy
    {
        const int burstFrames = 48000;
        std::vector<float> burst(burstFrames * 2, 0.0f);
        for (int i = 0; i < 2400; ++i) {
            const float env = std::sin(kPi * i / 2400.0f);
            const float s = env * 0.45f * std::sin(kTwoPi * 520.0f * i / sr);
            burst[i * 2] = s;
            burst[i * 2 + 1] = s * 0.85f;
        }
        auto tailDb = [&](int mode) {
            SpatialAudioDspEngine dsp;
            dsp.configure(sr);
            dsp.setParameters(true, mode, 0.80f, 0.25f, kRouteWiredHeadphones);
            dsp.resetState();
            std::vector<float> out(burstFrames * 2);
            dsp.processFloat(burst.data(), out.data(), burstFrames, 2);
            double sum = 0.0;
            const int start = 12000, end = 38400;
            for (int i = start; i < end; ++i) sum += 0.5 * (out[i * 2] * out[i * 2] + out[i * 2 + 1] * out[i * 2 + 1]);
            return toDb(std::sqrt(sum / (end - start)));
        };
        const double tNat = tailDb(kModeNatural);
        const double tImm = tailDb(kModeImmersive);
        const double tCin = tailDb(kModeCinema);
        const double tDeep = tailDb(kModeDeepSpace);
        assert(tNat < tImm && tCin < tDeep);
        assert(tDeep > -48.0);
        std::printf("\n[PASS] Acoustic Tail Hierarchy (250-800ms): Natural=%.2fdB < Immersive=%.2fdB | Cinema=%.2fdB < DeepSpace=%.2fdB\n",
                    tNat, tImm, tCin, tDeep);
    }

    // 2. Both Rotary Controls (Spatial Intensity & Independent Bass Enhancement)
    {
        auto runCtrl = [&](int mode, float intensity, float bass) {
            SpatialAudioDspEngine dsp;
            dsp.configure(sr);
            dsp.setParameters(true, mode, intensity, bass, kRouteWiredHeadphones);
            dsp.resetState();
            std::vector<float> out(frames * 2);
            dsp.processFloat(dry.data(), out.data(), frames, 2);
            return measureMode(out, dry, sr, 0.0);
        };

        const auto i0 = runCtrl(kModeWideStereo, 0.0f, 0.0f);
        const auto i50 = runCtrl(kModeWideStereo, 0.50f, 0.0f);
        const auto i100 = runCtrl(kModeWideStereo, 1.0f, 0.0f);
        assert(i0.sideToMid < i50.sideToMid && i50.sideToMid < i100.sideToMid);
        assert(i100.sideToMid > i0.sideToMid * 1.75);
        std::printf("[PASS] Spatial Intensity Knob (Wide Stereo, Bass=0%%): 0%% S/M=%.3f < 50%% S/M=%.3f < 100%% S/M=%.3f\n",
                    i0.sideToMid, i50.sideToMid, i100.sideToMid);

        const auto b0 = runCtrl(kModeCinema, 0.0f, 0.0f);
        const auto b50 = runCtrl(kModeCinema, 0.0f, 0.50f);
        const auto b100 = runCtrl(kModeCinema, 0.0f, 1.0f);
        const double rel0 = b0.low80Db - b0.mid1kDb;
        const double rel50 = b50.low80Db - b50.mid1kDb;
        const double rel100 = b100.low80Db - b100.mid1kDb;
        assert(rel0 < rel50 && rel50 < rel100);
        assert(rel100 > rel0 + 4.5);
        std::printf("[PASS] Independent Bass Enhancement Knob (Intensity=0%%, 80Hz-1kHz): 0%%=%+.2fdB < 50%%=%+.2fdB < 100%%=%+.2fdB\n",
                    rel0, rel50, rel100);
    }

    // 3. All 5 Output Route Profiles & 40 Hz HPF Cutoff Ordering
    {
        const int routes[5] = {
            kRouteWiredHeadphones, kRouteBluetoothHeadphones, kRouteBuiltInSpeaker, kRouteBluetoothSpeaker, kRouteUnknownSystem
        };
        const char* names[5] = {
            "Wired HP (28Hz)", "BT HP (28Hz)", "Built-in Spk (58Hz)", "BT Spk (42Hz)", "Unknown (35Hz)"
        };
        std::vector<float> sub40(frames * 2);
        for (int i = 0; i < frames; ++i) {
            const float s = 0.40f * std::sin(kTwoPi * 40.0f * i / sr);
            sub40[i * 2] = s;
            sub40[i * 2 + 1] = s;
        }
        double sub40Db[5] = {0};
        for (int r = 0; r < 5; ++r) {
            SpatialAudioDspEngine hpDsp;
            hpDsp.configure(sr);
            hpDsp.setParameters(true, kModeNatural, 0.0f, 0.0f, routes[r]);
            hpDsp.resetState();
            std::vector<float> out40(frames * 2);
            hpDsp.processFloat(sub40.data(), out40.data(), frames, 2);
            sub40Db[r] = toDb(goertzelBand(out40, 4096, frames - 4096, static_cast<float>(sr), 40.0f));
        }
        assert(sub40Db[2] < sub40Db[3] && sub40Db[3] < sub40Db[4] && sub40Db[4] < sub40Db[0]);
        std::printf("[PASS] Route HPF Ordering @ 40Hz: %s=%.2fdB < %s=%.2fdB < %s=%.2fdB < %s=%.2fdB\n",
                    names[2], sub40Db[2], names[3], sub40Db[3], names[4], sub40Db[4], names[0], sub40Db[0]);
    }

    // 4. Measured HRIR 32-tap FIR Convolution in Immersive Mode
    {
        SpatialAudioDspEngine dsp;
        dsp.configure(sr);
        assert(!dsp.hasMeasuredHrir());
        float irL[32] = {0}, irR[32] = {0};
        irL[0] = 0.85f; irL[5] = -0.18f; irL[12] = 0.09f;
        irR[3] = 0.72f; irR[9] = -0.15f; irR[18] = 0.08f;
        dsp.loadMeasuredHrir(irL, irR, 32);
        assert(dsp.hasMeasuredHrir());
        dsp.setParameters(true, kModeImmersive, 0.80f, 0.25f, kRouteWiredHeadphones);
        dsp.resetState();
        std::vector<float> out(frames * 2);
        dsp.processFloat(dry.data(), out.data(), frames, 2);
        const auto m = measureMode(out, dry, sr, 0.0);
        assert(m.peakDb <= -0.25 && m.diffMatchedDb > -15.0);
        std::printf("[PASS] Measured HRIR 32-tap FIR in Immersive: RMS=%.2fdB Peak=%.2fdB RelDiff=%.2fdB\n",
                    m.rmsDb, m.peakDb, m.diffMatchedDb);
    }

    // 5. Mono -> Stereo Compatibility & PCM16 across ALL 5 Modes
    {
        std::vector<int16_t> mono16(4096), out16(4096 * 2);
        for (int i = 0; i < 4096; ++i) {
            mono16[i] = static_cast<int16_t>((0.35f * std::sin(kTwoPi * 520.0f * i / sr) + 0.20f * std::sin(kTwoPi * 2100.0f * i / sr)) * 30000.0f);
        }
        const char* names[5] = {"Natural", "Wide Stereo", "Immersive", "Cinema", "Deep Space"};
        for (int m = 0; m < 5; ++m) {
            SpatialAudioDspEngine dsp;
            dsp.configure(44100);
            dsp.setParameters(true, m, 0.80f, 0.35f, kRouteWiredHeadphones);
            dsp.resetState();
            dsp.processPcm16(mono16.data(), out16.data(), 4096, 1);
            double lrDiff = 0.0;
            int maxAbs = 0;
            for (int i = 1024; i < 4096; ++i) {
                lrDiff += std::abs(out16[i * 2] - out16[i * 2 + 1]);
                maxAbs = std::max(maxAbs, std::max(std::abs(static_cast<int>(out16[i * 2])), std::abs(static_cast<int>(out16[i * 2 + 1]))));
            }
            assert(lrDiff > 5000.0 && maxAbs <= 32767);
            std::printf("[PASS] Mono PCM16 @ 44.1kHz %-12s: LRDiff=%9.0f | maxSample=%d\n", names[m], lrDiff, maxAbs);
        }
    }

    // 6. Zero-Alloc RT Path + 30s Live 5-Mode Cycling + Hot Stress Benchmark
    {
        SpatialAudioDspEngine dsp;
        dsp.configure(sr);
        dsp.setParameters(true, kModeNatural, 1.0f, 1.0f, kRouteWiredHeadphones);
        dsp.resetState();

        const int block = 256;
        const int totalBlocks = (sr * 30) / block;
        std::vector<int16_t> hotIn(block * 2), out16(block * 2);
        for (int i = 0; i < block; ++i) {
            const float s = 0.90f * std::sin(kTwoPi * 80.0f * i / sr) + 0.42f * std::sin(kTwoPi * 1400.0f * i / sr);
            hotIn[i * 2] = static_cast<int16_t>(clampf(s, -1.0f, 1.0f) * 32000.0f);
            hotIn[i * 2 + 1] = static_cast<int16_t>(clampf(-s * 0.75f, -1.0f, 1.0f) * 32000.0f);
        }

        gAllocCount.store(0, std::memory_order_seq_cst);
        gTrackAllocs.store(true, std::memory_order_seq_cst);

        int maxAbsSample = 0;
        const auto t0 = std::chrono::steady_clock::now();
        for (int b = 0; b < totalBlocks; ++b) {
            if (b == totalBlocks / 5) dsp.setParameters(true, kModeWideStereo, 0.95f, 0.80f, kRouteWiredHeadphones);
            else if (b == (2 * totalBlocks) / 5) dsp.setParameters(true, kModeImmersive, 0.95f, 0.85f, kRouteWiredHeadphones);
            else if (b == (3 * totalBlocks) / 5) dsp.setParameters(true, kModeCinema, 0.95f, 0.90f, kRouteWiredHeadphones);
            else if (b == (4 * totalBlocks) / 5) dsp.setParameters(true, kModeDeepSpace, 1.0f, 0.95f, kRouteWiredHeadphones);

            dsp.processPcm16(hotIn.data(), out16.data(), block, 2);
            for (int16_t v : out16) {
                maxAbsSample = std::max(maxAbsSample, std::abs(static_cast<int>(v)));
            }
        }
        const auto t1 = std::chrono::steady_clock::now();

        gTrackAllocs.store(false, std::memory_order_seq_cst);
        const uint64_t allocs = gAllocCount.load(std::memory_order_seq_cst);
        const double ms = std::chrono::duration<double, std::milli>(t1 - t0).count();
        assert(allocs == 0);
        assert(maxAbsSample <= 31680);
        std::printf("[PASS] 30s 5-Mode Live-Switch PCM16 Stress: %.2f ms | %.1f us/blk | %.2f%% host CPU | allocs=%llu | peak=%.4f\n",
                    ms, (ms * 1000.0) / totalBlocks, (ms / 30000.0) * 100.0,
                    static_cast<unsigned long long>(allocs), maxAbsSample / 32767.0);
    }

    std::fflush(stdout);
    return 0;
}
