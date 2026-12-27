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
NOINLINE_ATTR void operator delete(void* p) noexcept { std::free(p); }
NOINLINE_ATTR void operator delete(void* p, std::size_t) noexcept { operator delete(p); }

using namespace music_spatial;

struct ModeMetrics {
    double rmsDb, peakDb, midDb, sideDb, sideToMid, stereoCorr, monoRetentionDb;
    double low80Db, mid1kDb, high38kDb, diffMatchedDb, latencyUsPer256;
    int framesProcessed;
};

static double goertzelBand(const std::vector<float>& stereo, int start, int n, float sr, float freqHz) {
    const double w = 2.0 * kPi * freqHz / sr;
    const double coeff = 2.0 * std::cos(w);
    double s0 = 0, s1 = 0, s2 = 0;
    for (int i = 0; i < n; ++i) {
        const double x = 0.5 * (stereo[(start + i) * 2] + stereo[(start + i) * 2 + 1]);
        s0 = x + coeff * s1 - s2;
        s2 = s1; s1 = s0;
    }
    return std::sqrt(std::max(s1 * s1 + s2 * s2 - coeff * s1 * s2, 1e-18)) / (n * 0.5);
}

static double toDb(double v) { return 20.0 * std::log10(std::max(v, 1e-9)); }

static ModeMetrics measureMode(const std::vector<float>& out, const std::vector<float>& dry, int sr, double latencyUsPer256, int startFrame = 4096) {
    const int totalFrames = static_cast<int>(out.size()) / 2;
    const int n = totalFrames - startFrame;
    double sumL2 = 0, sumR2 = 0, sumLR = 0, sumMid2 = 0, sumSide2 = 0, sumDryMid2 = 0, sumDry2 = 0, peak = 0;
    for (int i = startFrame; i < totalFrames; ++i) {
        const double l = out[i * 2], r = out[i * 2 + 1];
        const double dl = dry[i * 2], dr = dry[i * 2 + 1];
        assert(std::isfinite(l) && std::isfinite(r));
        peak = std::max(peak, std::max(std::fabs(l), std::fabs(r)));
        sumL2 += l * l; sumR2 += r * r; sumLR += l * r;
        const double m = 0.5 * (l + r), s = 0.5 * (l - r), dm = 0.5 * (dl + dr);
        sumMid2 += m * m; sumSide2 += s * s; sumDryMid2 += dm * dm;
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
    const double midRms = std::sqrt(sumMid2 / n);
    const double sideRms = std::sqrt(sumSide2 / n);
    const double dryMidRms = std::sqrt(sumDryMid2 / n);
    return {
        toDb(rmsOut), toDb(peak), toDb(midRms), toDb(sideRms),
        sideRms / std::max(midRms, 1e-9),
        sumLR / std::sqrt(std::max(sumL2 * sumR2, 1e-18)),
        20.0 * std::log10(std::max(midRms, 1e-9) / std::max(dryMidRms, 1e-9)),
        toDb(goertzelBand(out, startFrame, n, static_cast<float>(sr), 80.0f)),
        toDb(goertzelBand(out, startFrame, n, static_cast<float>(sr), 1000.0f)),
        toDb(goertzelBand(out, startFrame, n, static_cast<float>(sr), 3800.0f)),
        toDb(std::sqrt(sumMatchedDiff2 / n) / std::max(rmsDry, 1e-9)),
        latencyUsPer256, totalFrames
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
        {"Bypass (Original)", false, kModeWideStereo},
        {"Wide Stereo",       true,  kModeWideStereo},
        {"3D Surround",       true,  kModeSurround3D},
        {"Immersive",         true,  kModeImmersive},
        {"Cinema",            true,  kModeCinema},
        {"Deep Space",        true,  kModeDeepSpace},
    };
    std::printf("\n=== V32 5-Mode A/B Verification @ %d Hz Stereo (%s, Intensity=75%%, Bass=30%%) ===\n", sr, routeLabel);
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
        ModeMetrics m = measureMode(out, dry, sr, std::chrono::duration<double, std::micro>(t1 - t0).count() / blocks);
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
        return toDb(std::sqrt(sum / n) / std::max(std::pow(10.0, ms[0].rmsDb / 20.0), 1e-9));
    };

    double minSep = 0.0;
    bool firstPair = true;
    for (int a = 1; a <= 5; ++a) {
        for (int b = a + 1; b <= 5; ++b) {
            const double d = pairDiffDb(a, b);
            if (firstPair || d < minSep) { minSep = d; firstPair = false; }
            assert(d > (routeProfile == kRouteBuiltInSpeaker ? -17.0 : -15.5));
        }
    }
    std::printf("Pairwise separation (%s @ %d Hz): minPairDiff=%.2f dB | Wide<->3D=%.2f | 3D<->Imm=%.2f | Imm<->Cin=%.2f | Cin<->Deep=%.2f dB\n",
                routeLabel, sr, minSep, pairDiffDb(1, 2), pairDiffDb(2, 3), pairDiffDb(3, 4), pairDiffDb(4, 5));

    assert(ms[0].diffMatchedDb < -170.0);
    for (int i = 1; i <= 5; ++i) {
        assert(ms[i].diffMatchedDb > -20.0);
        assert(std::fabs(ms[i].rmsDb - ms[0].rmsDb) < 2.2);
        assert(ms[i].peakDb <= -0.25);
        assert(ms[i].monoRetentionDb > -5.5);
    }
    assert(ms[1].sideToMid > ms[0].sideToMid * 1.75);
    std::printf("[PASS] All 5 V32 Modes verified distinct, loudness-balanced & phase-safe @ %d Hz (%s)!\n", sr, routeLabel);
}

int main() {
    runFiveModeTable(44100, kRouteWiredHeadphones, "Wired Headphones");
    runFiveModeTable(48000, kRouteWiredHeadphones, "Wired Headphones");
    runFiveModeTable(48000, kRouteBuiltInSpeaker, "Built-in Speaker");

    const int sr = 48000;
    const int frames = 16384;
    const auto dry = makeMusicalStimulus(sr, frames);

    // 1. BIT-EXACT V31 Deep Space Preservation Check
    {
        SpatialAudioDspEngine dsp;
        dsp.configure(sr);
        dsp.setParameters(true, kModeDeepSpace, 0.75f, 0.30f, kRouteWiredHeadphones);
        dsp.resetState();
        std::vector<float> out(frames * 2, 0.0f);
        for (int off = 0; off < frames; off += 256) {
            dsp.processFloat(dry.data() + off * 2, out.data() + off * 2, std::min(256, frames - off), 2);
        }
        uint64_t h = 14695981039346656037ULL;
        for (int i = 0; i < frames * 2; ++i) {
            uint32_t bits = 0;
            std::memcpy(&bits, &out[i], sizeof(bits));
            h ^= bits;
            h *= 1099511628211ULL;
        }
        assert(h == 0x1ec18e08725c64dbULL);
        std::printf("\n[PASS] Deep Space Bit-Exact V31 Preservation: FNV1a=0x%016llx (matches V31 0x1ec18e08725c64db 100%%)\n",
                    static_cast<unsigned long long>(h));
    }

    // 2. 3D Surround Directional Cues Beyond Simple Widening
    {
        const int longFrames = sr * 4;
        std::vector<float> vocIn(longFrames * 2), vocOut3D(longFrames * 2);
        for (int i = 0; i < longFrames; ++i) {
            const float t = static_cast<float>(i) / sr;
            const float vocal = 0.32f * std::sin(kTwoPi * 950.0f * t);
            const float instL = 0.22f * std::sin(kTwoPi * 520.0f * t);
            const float instR = 0.22f * std::sin(kTwoPi * 1420.0f * t);
            vocIn[i * 2] = vocal + instL * 0.90f + instR * 0.15f;
            vocIn[i * 2 + 1] = vocal + instL * 0.15f + instR * 0.90f;
        }
        SpatialAudioDspEngine dsp3d, dsp3dSpk;
        dsp3d.configure(sr);
        dsp3d.setParameters(true, kModeSurround3D, 0.85f, 0.30f, kRouteWiredHeadphones);
        dsp3d.resetState();
        dsp3d.processFloat(vocIn.data(), vocOut3D.data(), longFrames, 2);

        auto winSideRms = [](const std::vector<float>& b, int s, int n) {
            double acc = 0;
            for (int i = s; i < s + n; ++i) { double sd = 0.5 * (b[i * 2] - b[i * 2 + 1]); acc += sd * sd; }
            return std::sqrt(acc / n);
        };
        const double sdA = winSideRms(vocOut3D, 24000, 16384);
        const double sdB = winSideRms(vocOut3D, 110000, 16384);
        const double vocalRetDb = toDb(goertzelBand(vocOut3D, 24000, 16384, sr, 950.0f) / goertzelBand(vocIn, 24000, 16384, sr, 950.0f));

        dsp3dSpk.configure(sr);
        dsp3dSpk.setParameters(true, kModeSurround3D, 0.85f, 0.30f, kRouteBuiltInSpeaker);
        dsp3dSpk.resetState();
        std::vector<float> hpOut(frames * 2), spkOut(frames * 2);
        dsp3d.resetState();
        dsp3d.processFloat(dry.data(), hpOut.data(), frames, 2);
        dsp3dSpk.processFloat(dry.data(), spkOut.data(), frames, 2);
        double routeDiff2 = 0, hpE2 = 0;
        for (int i = 4096; i < frames; ++i) {
            double dl = hpOut[i * 2] - spkOut[i * 2], dr = hpOut[i * 2 + 1] - spkOut[i * 2 + 1];
            routeDiff2 += 0.5 * (dl * dl + dr * dr);
            hpE2 += 0.5 * (hpOut[i * 2] * hpOut[i * 2] + hpOut[i * 2 + 1] * hpOut[i * 2 + 1]);
        }
        const double hpVsSpkDb = toDb(std::sqrt(routeDiff2 / hpE2));
        assert(std::fabs(sdA - sdB) / std::max(sdA, 1e-6) > 0.015 && vocalRetDb > -2.5 && hpVsSpkDb > -14.0);
        std::printf("[PASS] 3D Surround Directional Cues: MovementDelta=%.2f%% | Vocal950HzRet=%+.2fdB | HP<->SpkDiff=%.2fdB\n",
                    100.0 * std::fabs(sdA - sdB) / std::max(sdA, 1e-6), vocalRetDb, hpVsSpkDb);
    }

    // 3. Transient Tail Hierarchy
    {
        const int burstFrames = 48000;
        std::vector<float> burst(burstFrames * 2, 0.0f);
        for (int i = 0; i < 1600; ++i) {
            const float env = std::sin(kPi * i / 1600.0f);
            const float s = env * 0.50f * (std::sin(kTwoPi * 520.0f * i / sr) + 0.5f * std::sin(kTwoPi * 2400.0f * i / sr));
            burst[i * 2] = s; burst[i * 2 + 1] = s * 0.78f;
        }
        auto tailDb = [&](int mode) {
            SpatialAudioDspEngine dsp;
            dsp.configure(sr);
            dsp.setParameters(true, mode, 0.80f, 0.25f, kRouteWiredHeadphones);
            dsp.resetState();
            std::vector<float> out(burstFrames * 2);
            dsp.processFloat(burst.data(), out.data(), burstFrames, 2);
            double sum = 0.0;
            for (int i = 12000; i < 38400; ++i) sum += 0.5 * (out[i * 2] * out[i * 2] + out[i * 2 + 1] * out[i * 2 + 1]);
            return toDb(std::sqrt(sum / 26400.0));
        };
        const double tWide = tailDb(kModeWideStereo), t3d = tailDb(kModeSurround3D);
        const double tImm = tailDb(kModeImmersive), tCin = tailDb(kModeCinema), tDeep = tailDb(kModeDeepSpace);
        assert(tWide < -150.0 && t3d < -100.0 && tImm > -100.0 && tCin > tImm && tDeep > tCin);
        std::printf("[PASS] Transient Tail Hierarchy (250-800ms): Wide=%.1fdB | 3D=%.1fdB | Imm=%.1fdB < Cin=%.1fdB < Deep=%.1fdB\n",
                    tWide, t3d, tImm, tCin, tDeep);
    }

    // 4. Preserved Rotary Controls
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
        assert(i0.sideToMid < i50.sideToMid && i50.sideToMid < i100.sideToMid && i100.sideToMid > i0.sideToMid * 1.85);
        std::printf("[PASS] Spatial Intensity Knob (Wide Stereo, Bass=0%%): 0%% S/M=%.3f < 50%% S/M=%.3f < 100%% S/M=%.3f\n",
                    i0.sideToMid, i50.sideToMid, i100.sideToMid);

        const auto b0 = runCtrl(kModeCinema, 0.0f, 0.0f);
        const auto b50 = runCtrl(kModeCinema, 0.0f, 0.50f);
        const auto b100 = runCtrl(kModeCinema, 0.0f, 1.0f);
        const double r0 = b0.low80Db - b0.mid1kDb, r50 = b50.low80Db - b50.mid1kDb, r100 = b100.low80Db - b100.mid1kDb;
        assert(r0 < r50 && r50 < r100 && r100 > r0 + 4.5);
        std::printf("[PASS] Independent Bass Enhancement Knob (Intensity=0%%, 80Hz-1kHz): 0%%=%+.2fdB < 50%%=%+.2fdB < 100%%=%+.2fdB\n", r0, r50, r100);
    }

    // 5. Route HPF Ordering + Synthetic 32-Tap FIR Convolution Path Test in 3D Surround
    // NOTE: Uses a synthetic impulse test fixture solely to verify the FIR convolver plumbing —
    // NOT a real measured HRIR/SOFA production dataset (none is bundled).
    {
        const int routes[5] = {kRouteWiredHeadphones, kRouteBluetoothHeadphones, kRouteBuiltInSpeaker, kRouteBluetoothSpeaker, kRouteUnknownSystem};
        std::vector<float> sub40(frames * 2);
        for (int i = 0; i < frames; ++i) { const float s = 0.40f * std::sin(kTwoPi * 40.0f * i / sr); sub40[i * 2] = s; sub40[i * 2 + 1] = s; }
        double sub40Db[5] = {0};
        for (int r = 0; r < 5; ++r) {
            SpatialAudioDspEngine hpDsp; hpDsp.configure(sr); hpDsp.setParameters(true, kModeWideStereo, 0.0f, 0.0f, routes[r]); hpDsp.resetState();
            std::vector<float> out40(frames * 2); hpDsp.processFloat(sub40.data(), out40.data(), frames, 2);
            sub40Db[r] = toDb(goertzelBand(out40, 4096, frames - 4096, static_cast<float>(sr), 40.0f));
        }
        assert(sub40Db[2] < sub40Db[3] && sub40Db[3] < sub40Db[4] && sub40Db[4] < sub40Db[0]);
        std::printf("[PASS] Route HPF Ordering @ 40Hz: BuiltIn(58Hz)=%.2f < BTSpk(42Hz)=%.2f < Unk(35Hz)=%.2f < WiredHP(28Hz)=%.2f dB\n",
                    sub40Db[2], sub40Db[3], sub40Db[4], sub40Db[0]);

        SpatialAudioDspEngine hrirDsp; hrirDsp.configure(sr);
        assert(!hrirDsp.hasMeasuredHrir());
        // Synthetic test-only FIR impulse (NOT a real measured HRIR production dataset)
        float synthTestIrL[32] = {0}, synthTestIrR[32] = {0};
        synthTestIrL[0] = 0.85f; synthTestIrL[5] = -0.18f; synthTestIrL[12] = 0.09f;
        synthTestIrR[3] = 0.72f; synthTestIrR[9] = -0.15f; synthTestIrR[18] = 0.08f;
        hrirDsp.loadMeasuredHrir(synthTestIrL, synthTestIrR, 32);
        assert(hrirDsp.hasMeasuredHrir());
        hrirDsp.setParameters(true, kModeSurround3D, 0.80f, 0.25f, kRouteWiredHeadphones); hrirDsp.resetState();
        std::vector<float> hOut(frames * 2); hrirDsp.processFloat(dry.data(), hOut.data(), frames, 2);
        const auto m = measureMode(hOut, dry, sr, 0.0);
        assert(m.peakDb <= -0.25 && m.diffMatchedDb > -15.0);
        std::printf("[PASS] Synthetic 32-tap FIR Convolver Plumbing Test (non-production fixture, NOT measured HRIR): RMS=%.2fdB Peak=%.2fdB RelDiff=%.2fdB\n",
                    m.rmsDb, m.peakDb, m.diffMatchedDb);
    }

    // 6. Mono PCM16 + 30s Live 5-Mode & Route-Switch Zero-Alloc Stress
    {
        std::vector<int16_t> mono16(4096), out16(4096 * 2);
        for (int i = 0; i < 4096; ++i) mono16[i] = static_cast<int16_t>((0.35f * std::sin(kTwoPi * 520.0f * i / 44100.0f) + 0.20f * std::sin(kTwoPi * 2100.0f * i / 44100.0f)) * 30000.0f);
        const char* names[5] = {"Wide Stereo", "3D Surround", "Immersive", "Cinema", "Deep Space"};
        for (int m = 0; m < 5; ++m) {
            SpatialAudioDspEngine dsp; dsp.configure(44100); dsp.setParameters(true, m, 0.80f, 0.35f, kRouteWiredHeadphones); dsp.resetState();
            dsp.processPcm16(mono16.data(), out16.data(), 4096, 1);
            double lrDiff = 0.0; int maxAbs = 0;
            for (int i = 1024; i < 4096; ++i) {
                lrDiff += std::abs(out16[i * 2] - out16[i * 2 + 1]);
                maxAbs = std::max(maxAbs, std::max(std::abs(static_cast<int>(out16[i * 2])), std::abs(static_cast<int>(out16[i * 2 + 1]))));
            }
            assert(lrDiff > 5000.0 && maxAbs <= 32767);
            std::printf("[PASS] Mono PCM16 @ 44.1kHz %-12s: LRDiff=%9.0f | maxSample=%d\n", names[m], lrDiff, maxAbs);
        }

        SpatialAudioDspEngine stress; stress.configure(sr);
        stress.setParameters(true, kModeWideStereo, 1.0f, 1.0f, kRouteWiredHeadphones); stress.resetState();
        const int block = 256, totalBlocks = (sr * 30) / block;
        std::vector<int16_t> hotIn(block * 2), sOut(block * 2);
        for (int i = 0; i < block; ++i) {
            const float l = 0.85f * std::sin(kTwoPi * 75.0f * i / sr) + 0.40f * std::sin(kTwoPi * 1370.0f * i / sr);
            const float r = 0.85f * std::cos(kTwoPi * 112.0f * i / sr) + 0.40f * std::sin(kTwoPi * 2890.0f * i / sr);
            hotIn[i * 2] = static_cast<int16_t>(clampf(l, -1.0f, 1.0f) * 32000.0f);
            hotIn[i * 2 + 1] = static_cast<int16_t>(clampf(r, -1.0f, 1.0f) * 32000.0f);
        }
        gAllocCount.store(0, std::memory_order_seq_cst);
        gTrackAllocs.store(true, std::memory_order_seq_cst);
        int maxAbsSample = 0;
        const auto t0 = std::chrono::steady_clock::now();
        for (int b = 0; b < totalBlocks; ++b) {
            if (b == totalBlocks / 5) stress.setParameters(true, kModeSurround3D, 0.95f, 0.85f, kRouteWiredHeadphones);
            else if (b == (2 * totalBlocks) / 5) stress.setParameters(true, kModeImmersive, 0.95f, 0.85f, kRouteBluetoothHeadphones);
            else if (b == (3 * totalBlocks) / 5) stress.setParameters(true, kModeCinema, 0.95f, 0.90f, kRouteBuiltInSpeaker);
            else if (b == (4 * totalBlocks) / 5) stress.setParameters(true, kModeDeepSpace, 1.0f, 0.95f, kRouteWiredHeadphones);
            stress.processPcm16(hotIn.data(), sOut.data(), block, 2);
            for (int16_t v : sOut) maxAbsSample = std::max(maxAbsSample, std::abs(static_cast<int>(v)));
        }
        const auto t1 = std::chrono::steady_clock::now();
        gTrackAllocs.store(false, std::memory_order_seq_cst);
        const uint64_t allocs = gAllocCount.load(std::memory_order_seq_cst);
        const double ms = std::chrono::duration<double, std::milli>(t1 - t0).count();
        assert(allocs == 0 && maxAbsSample <= 31680);
        std::printf("[PASS] 30s 5-Mode + Route-Switch PCM16 Stress: %.2f ms | %.1f us/blk | %.2f%% host CPU | allocs=%llu | peak=%.4f\n",
                    ms, (ms * 1000.0) / totalBlocks, (ms / 30000.0) * 100.0, static_cast<unsigned long long>(allocs), maxAbsSample / 32767.0);
    }
    std::fflush(stdout);
    return 0;
}
