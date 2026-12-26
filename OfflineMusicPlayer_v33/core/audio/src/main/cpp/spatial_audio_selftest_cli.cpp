#include "spatial_audio_dsp.h"
#include "sound_effects_dsp.h"

#include <atomic>
#include <cassert>
#include <chrono>
#include <cmath>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <new>
#include <string>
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
    double rmsDb;
    double peakDb;
    double truePeakDb;
    double sideToMid;
    double stereoCorr;
    double monoRetentionDb;
    double low80Db;
    double mid1kDb;
    double high38kDb;
    double diffMatchedDb;
    double latencyUsPer256;
};

static double toDb(double v) { return 20.0 * std::log10(std::max(v, 1e-9)); }

static double goertzelBandChannel(const std::vector<float>& stereo, int ch, int start, int n, float sr, float freqHz) {
    const double w = 2.0 * kPi * freqHz / sr;
    const double coeff = 2.0 * std::cos(w);
    double s0 = 0, s1 = 0, s2 = 0;
    for (int i = 0; i < n; ++i) {
        const double x = stereo[(start + i) * 2 + ch];
        s0 = x + coeff * s1 - s2;
        s2 = s1;
        s1 = s0;
    }
    const double p = s1 * s1 + s2 * s2 - coeff * s1 * s2;
    return std::sqrt(std::max(p, 1e-18)) / (n * 0.5);
}

static double goertzelBandMonoSum(const std::vector<float>& stereo, int start, int n, float sr, float freqHz) {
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
    int lookaheadOffset = SpatialTruePeakLimiter::kLookaheadSamples,
    int startFrame = 4096
) {
    const int totalFrames = static_cast<int>(out.size()) / 2;
    const int n = totalFrames - startFrame;
    double sumL2 = 0, sumR2 = 0, sumLR = 0;
    double sumMid2 = 0, sumSide2 = 0, sumDryMid2 = 0, sumDry2 = 0;
    double peak = 0;

    for (int i = startFrame; i < totalFrames; ++i) {
        const double l = out[i * 2], r = out[i * 2 + 1];
        const int di = std::max(0, i - lookaheadOffset);
        const double dl = dry[di * 2], dr = dry[di * 2 + 1];
        assert(std::isfinite(l) && std::isfinite(r));
        peak = std::max(peak, std::max(std::fabs(l), std::fabs(r)));
        sumL2 += l * l; sumR2 += r * r; sumLR += l * r;
        const double m = 0.5 * (l + r), s = 0.5 * (l - r);
        const double dm = 0.5 * (dl + dr);
        sumMid2 += m * m; sumSide2 += s * s;
        sumDryMid2 += dm * dm;
        sumDry2 += 0.5 * (dl * dl + dr * dr);
    }

    const double rmsOut = std::sqrt(0.5 * (sumL2 + sumR2) / n);
    const double rmsDry = std::sqrt(sumDry2 / n);
    const double matchGain = rmsDry / std::max(rmsOut, 1e-9);

    double sumMatchedDiff2 = 0;
    for (int i = startFrame; i < totalFrames; ++i) {
        const int di = std::max(0, i - lookaheadOffset);
        const double diffL = out[i * 2] * matchGain - dry[di * 2];
        const double diffR = out[i * 2 + 1] * matchGain - dry[di * 2 + 1];
        sumMatchedDiff2 += 0.5 * (diffL * diffL + diffR * diffR);
    }
    const double diffMatchedRms = std::sqrt(sumMatchedDiff2 / n);
    const double midRms = std::sqrt(sumMid2 / n);
    const double sideRms = std::sqrt(sumSide2 / n);
    const double dryMidRms = std::sqrt(sumDryMid2 / n);
    const double corr = sumLR / std::sqrt(std::max(sumL2 * sumR2, 1e-18));
    const double sideMid = sideRms / std::max(midRms, 1e-9);
    const double monoRet = toDb(midRms / std::max(dryMidRms, 1e-9));
    const double tp = SpatialTruePeakLimiter::measureStereoTruePeak4x(out.data(), totalFrames, startFrame);

    return {
        toDb(rmsOut), toDb(peak), toDb(tp), sideMid, corr, monoRet,
        toDb(goertzelBandMonoSum(out, startFrame, n, static_cast<float>(sr), 80.0f)),
        toDb(goertzelBandMonoSum(out, startFrame, n, static_cast<float>(sr), 1000.0f)),
        toDb(goertzelBandMonoSum(out, startFrame, n, static_cast<float>(sr), 3800.0f)),
        toDb(diffMatchedRms / std::max(rmsDry, 1e-9)),
        latencyUsPer256
    };
}

/**
 * Generates a CONTROLLED SYNTHETIC TEST HRIR BANK (7 positions x 256 taps) for offline unit testing ONLY.
 * Explicitly tagged `kHrirProvenanceSynthetic` — NEVER treated or labeled as measured human HRTF data.
 * Models physical Woodworth ITD, head-shadowing ILD, front vs rear pinna cues, and elevation (+35 deg) notch.
 */
static void buildSyntheticTestHrirBank(int sr, int taps, std::vector<float>& leftFlat, std::vector<float>& rightFlat) {
    leftFlat.assign(static_cast<size_t>(kBinauralNumPositions * taps), 0.0f);
    rightFlat.assign(static_cast<size_t>(kBinauralNumPositions * taps), 0.0f);

    // Positions: 0=C(0,0), 1=FL(+30,0), 2=FR(-30,0), 3=SL(+110,0), 4=SR(-110,0), 5=HL(+45,+35), 6=HR(-45,+35)
    const float aziDeg[7] = { 0.0f, +30.0f, -30.0f, +110.0f, -110.0f, +45.0f, -45.0f };
    const float eleDeg[7] = { 0.0f,   0.0f,   0.0f,    0.0f,    0.0f, +35.0f, +35.0f };

    constexpr float kHeadRadius = 0.0875f; // 8.75 cm
    constexpr float kSoundSpeed = 343.0f;

    for (int p = 0; p < kBinauralNumPositions; ++p) {
        const float aziRad = aziDeg[p] * kPi / 180.0f;
        const float eleRad = eleDeg[p] * kPi / 180.0f;
        // Woodworth ITD formula: positive aziDeg = Left side -> Left ear earlier, Right ear delayed
        const float absAzi = std::fabs(aziRad);
        const float theta = (absAzi <= kPi * 0.5f) ? absAzi : (kPi - absAzi);
        const float itdSec = (kHeadRadius / kSoundSpeed) * (theta + std::sin(theta)) * std::cos(eleRad);
        const float itdSamp = itdSec * static_cast<float>(sr);

        const float baseDelay = 12.0f;
        const float delayL = (aziDeg[p] >= 0.0f) ? baseDelay : (baseDelay + itdSamp);
        const float delayR = (aziDeg[p] <= 0.0f) ? baseDelay : (baseDelay + itdSamp);

        const float sinAzi = std::sin(aziRad) * std::cos(eleRad);
        const float gainL = (sinAzi >= 0.0f) ? (1.0f + 0.12f * sinAzi) : (1.0f + 0.45f * sinAzi);
        const float gainR = (sinAzi <= 0.0f) ? (1.0f - 0.12f * sinAzi) : (1.0f - 0.45f * sinAzi);

        const bool isRear = (std::fabs(aziDeg[p]) > 90.0f);
        const bool isElevated = (eleDeg[p] > 15.0f);

        // Generate windowed-sinc fractional impulse + pinna/head-shadow filtering per ear
        auto synthEar = [&](float dSamp, float earGain, bool isContra, float* dst) {
            std::vector<float> tmp(taps, 0.0f);
            for (int n = 0; n < taps; ++n) {
                const float x = static_cast<float>(n) - dSamp;
                float v = 0.0f;
                if (std::fabs(x) < 1e-5f) {
                    v = 1.0f;
                } else if (std::fabs(x) < 12.0f) {
                    const float sinc = std::sin(kPi * x) / (kPi * x);
                    const float win = 0.5f * (1.0f + std::cos(kPi * x / 12.0f));
                    v = sinc * win;
                }
                tmp[n] = v * earGain;
            }
            // Apply head-shadow LPF for contralateral ear
            OnePoleLP shadowLp;
            shadowLp.setCutoff(static_cast<float>(sr), isContra ? (isRear ? 1300.0f : 1900.0f) : 14000.0f);
            // Front vs Rear pinna spectral shaping
            Biquad pinna1, pinna2;
            if (isRear) {
                pinna1.setHighShelf(static_cast<float>(sr), 2400.0f, -6.0f, 0.7071f);
                pinna2.setPeaking(static_cast<float>(sr), 4800.0f, -5.0f, 2.0f);
            } else if (isElevated) {
                // Elevation pinna cues: strong 8.2 kHz elevation peak + 5.8 kHz pinna notch
                pinna1.setPeaking(static_cast<float>(sr), 8200.0f, +5.5f, 1.8f);
                pinna2.setPeaking(static_cast<float>(sr), 5800.0f, -5.0f, 2.4f);
            } else {
                pinna1.setPeaking(static_cast<float>(sr), 3400.0f, +2.5f, 1.4f);
                pinna2.setPeaking(static_cast<float>(sr), 7800.0f, -3.0f, 2.2f);
            }
            for (int n = 0; n < taps; ++n) {
                dst[n] = pinna2.process(pinna1.process(shadowLp.process(tmp[n])));
            }
        };

        synthEar(delayL, gainL, aziDeg[p] < -5.0f, &leftFlat[static_cast<size_t>(p * taps)]);
        synthEar(delayR, gainR, aziDeg[p] > +5.0f, &rightFlat[static_cast<size_t>(p * taps)]);
    }

    // Global normalization across all 14 filters preserves exact physical ILD & inter-position ratios
    double maxE = 1e-9;
    for (int p = 0; p < kBinauralNumPositions; ++p) {
        double eL = 0.0, eR = 0.0;
        for (int n = 0; n < taps; ++n) {
            const float l = leftFlat[p * taps + n], r = rightFlat[p * taps + n];
            eL += l * l; eR += r * r;
        }
        maxE = std::max(maxE, std::max(eL, eR));
    }
    const float norm = static_cast<float>(1.0 / std::sqrt(maxE));
    for (float& v : leftFlat) v *= norm;
    for (float& v : rightFlat) v *= norm;
}

/**
 * Optional loader for a genuine .omph binary HRIR pack (e.g., converted from Apache-2.0 SADIE II).
 */
static bool loadOmphFile(const std::string& path, int expectedSr, int& outPos, int& outTaps, int& outProv,
                         std::string& outName, std::vector<float>& leftFlat, std::vector<float>& rightFlat) {
    std::FILE* f = std::fopen(path.c_str(), "rb");
    if (!f) return false;
    uint8_t hdr[128];
    if (std::fread(hdr, 1, 128, f) != 128) { std::fclose(f); return false; }
    if (std::memcmp(hdr, "OMPH", 4) != 0) { std::fclose(f); return false; }
    uint16_t ver = 0, prov = 0, posCnt = 0, tapCnt = 0;
    uint32_t sr = 0;
    std::memcpy(&ver, hdr + 4, 2);
    std::memcpy(&prov, hdr + 6, 2);
    std::memcpy(&sr, hdr + 8, 4);
    std::memcpy(&posCnt, hdr + 12, 2);
    std::memcpy(&tapCnt, hdr + 14, 2);
    if (ver != 1 || static_cast<int>(sr) != expectedSr || posCnt == 0 || posCnt > 7 || tapCnt < 16 || tapCnt > 256) {
        std::fclose(f); return false;
    }
    char nameBuf[49] = {0};
    std::memcpy(nameBuf, hdr + 16, 48);
    outName = nameBuf;
    outPos = posCnt; outTaps = tapCnt; outProv = prov;
    leftFlat.assign(static_cast<size_t>(posCnt * tapCnt), 0.0f);
    rightFlat.assign(static_cast<size_t>(posCnt * tapCnt), 0.0f);
    for (int p = 0; p < posCnt; ++p) {
        float azi = 0, ele = 0;
        if (std::fread(&azi, 4, 1, f) != 1 || std::fread(&ele, 4, 1, f) != 1) { std::fclose(f); return false; }
        if (std::fread(&leftFlat[p * tapCnt], 4, tapCnt, f) != tapCnt ||
            std::fread(&rightFlat[p * tapCnt], 4, tapCnt, f) != tapCnt) {
            std::fclose(f); return false;
        }
    }
    std::fclose(f);
    return true;
}

static std::vector<float> makeNormalStereo(int sr, int frames) {
    std::vector<float> dry(frames * 2);
    for (int i = 0; i < frames; ++i) {
        const float t = static_cast<float>(i) / sr;
        const float bass = 0.25f * std::sin(kTwoPi * 80.0f * t);
        const float vocal = 0.22f * std::sin(kTwoPi * 1000.0f * t);
        const float gtrL = 0.16f * std::sin(kTwoPi * 620.0f * t);
        const float gtrR = 0.16f * std::sin(kTwoPi * 940.0f * t);
        const float air = 0.12f * std::sin(kTwoPi * 3800.0f * t);
        dry[i * 2]     = bass + vocal + gtrL * 0.85f + gtrR * 0.22f + air * 0.72f;
        dry[i * 2 + 1] = bass + vocal + gtrL * 0.22f + gtrR * 0.85f + air * 0.48f;
    }
    return dry;
}

static void writeStereoWav16(const std::string& path, const std::vector<float>& stereo, int sr) {
    const uint32_t numSamples = static_cast<uint32_t>(stereo.size());
    const uint32_t dataBytes = numSamples * 2;
    const uint32_t riffSize = 36 + dataBytes;
    std::FILE* f = std::fopen(path.c_str(), "wb");
    if (!f) return;
    auto w32 = [&](uint32_t v) { std::fwrite(&v, 4, 1, f); };
    auto w16 = [&](uint16_t v) { std::fwrite(&v, 2, 1, f); };
    std::fwrite("RIFF", 1, 4, f); w32(riffSize);
    std::fwrite("WAVE", 1, 4, f);
    std::fwrite("fmt ", 1, 4, f); w32(16); w16(1); w16(2); w32(sr); w32(sr * 4); w16(4); w16(16);
    std::fwrite("data", 1, 4, f); w32(dataBytes);
    for (float s : stereo) {
        const float c = clampf(s, -1.0f, 1.0f);
        const int16_t q = static_cast<int16_t>(std::lrintf(c * 32767.0f));
        std::fwrite(&q, 2, 1, f);
    }
    std::fclose(f);
}

static void runMeasuredDatasetSuite(const std::string& path, int sr) {
    int posCnt = 0, taps = 0, prov = 0;
    std::string dsName;
    std::vector<float> irL, irR;
    const bool loaded = loadOmphFile(path, sr, posCnt, taps, prov, dsName, irL, irR);
    assert(loaded);
    assert(prov == kHrirProvenanceMeasured);
    assert(posCnt == kBinauralNumPositions && taps >= 128 && taps <= 256);

    // 1. Verify all 7 virtual positions have valid non-silent energy AND off-center positions have independent L != R HRIRs
    for (int p = 0; p < posCnt; ++p) {
        double eL = 0.0, eR = 0.0, lrDiff = 0.0;
        for (int k = 0; k < taps; ++k) {
            const float l = irL[p * taps + k];
            const float r = irR[p * taps + k];
            assert(std::isfinite(l) && std::isfinite(r));
            eL += l * l;
            eR += r * r;
            lrDiff += (l - r) * (l - r);
        }
        assert(eL > 1e-6 && eR > 1e-6);
        if (p != kPosCenter) {
            assert(lrDiff > 1e-5); // Off-center L & R ear HRIRs MUST be genuinely distinct!
        }
    }

    SpatialAudioDspEngine engine;
    engine.configure(sr);
    assert(engine.loadMultiPositionHrir(posCnt, taps, prov, irL.data(), irR.data()));
    assert(engine.hasMeasuredHrir());
    assert(engine.hrirProvenance() == kHrirProvenanceMeasured);
    assert(engine.binauralActivePositions() == 7 && engine.binauralTapCount() == taps);

    // 2. Real measured ITD preservation (Front Left arrives earlier at L ear; Front Right earlier at R ear)
    const int impFrames = 512;
    std::vector<float> impulse(impFrames, 0.0f);
    impulse[16] = 1.0f;
    auto findPeakIdx = [](const std::vector<float>& st, int ch) {
        int best = 0; float bestV = -1.0f;
        for (int i = 0; i < static_cast<int>(st.size()) / 2; ++i) {
            const float v = std::fabs(st[i * 2 + ch]);
            if (v > bestV) { bestV = v; best = i; }
        }
        return best;
    };
    std::vector<float> outC(impFrames * 2), outFL(impFrames * 2), outFR(impFrames * 2), outSL(impFrames * 2), outSR(impFrames * 2);
    engine.renderDirectPositionForTest(kPosCenter, impulse.data(), outC.data(), impFrames);
    engine.renderDirectPositionForTest(kPosFrontLeft, impulse.data(), outFL.data(), impFrames);
    engine.renderDirectPositionForTest(kPosFrontRight, impulse.data(), outFR.data(), impFrames);
    engine.renderDirectPositionForTest(kPosSurroundLeft, impulse.data(), outSL.data(), impFrames);
    engine.renderDirectPositionForTest(kPosSurroundRight, impulse.data(), outSR.data(), impFrames);

    const int lagC  = findPeakIdx(outC, 1)  - findPeakIdx(outC, 0);
    const int lagFL = findPeakIdx(outFL, 1) - findPeakIdx(outFL, 0);
    const int lagFR = findPeakIdx(outFR, 1) - findPeakIdx(outFR, 0);
    const int lagSL = findPeakIdx(outSL, 1) - findPeakIdx(outSL, 0);
    const int lagSR = findPeakIdx(outSR, 1) - findPeakIdx(outSR, 0);
    // Real measured SADIE II D1 centre HRIR carries a ~3-sample ITD (mannequin ear asymmetry)
    assert(std::abs(lagC) <= 4);
    assert(lagFL >= 4 && lagFR <= -4);
    assert(lagSL > lagFL && lagSR < lagFR);

    // 3. Real measured ILD (broadband + 3.5 kHz) & stereo/mono full pipeline processing
    const int frames = 16384;
    const auto dry = makeNormalStereo(sr, frames);
    engine.setParameters(true, kModeSurround3D, 0.85f, 0.72f, 0.76f, 0.10f, 0.58f, 0.52f, 0.30f, 0.22f, kRouteWiredHeadphones);
    engine.resetState();

    std::vector<float> outSt(frames * 2);
    for (int off = 0; off < frames; off += 256) {
        engine.processFloat(dry.data() + off * 2, outSt.data() + off * 2, std::min(256, frames - off), 2);
    }
    const auto m = measureMode(outSt, dry, sr, 0.0, SpatialTruePeakLimiter::kLookaheadSamples + BinauralUpolsRenderer::kBlockSize);
    assert(m.truePeakDb <= -0.20 && m.monoRetentionDb > -5.0 && m.diffMatchedDb > -15.0);

    // 4. Mono input -> Stereo measured binaural output
    std::vector<float> mono(4096);
    for (int i = 0; i < 4096; ++i) mono[i] = 0.35f * std::sin(kTwoPi * 600.0f * i / sr);
    std::vector<float> outMono(4096 * 2);
    engine.resetState();
    engine.processFloat(mono.data(), outMono.data(), 4096, 1);
    double lrMonoDiff = 0.0;
    for (int i = 1024; i < 4096; ++i) { double d = outMono[i * 2] - outMono[i * 2 + 1]; lrMonoDiff += d * d; }
    assert(lrMonoDiff > 2.0);

    std::printf("[PASS] [MEASURED-HRTF-TEST @ %d Hz] Dataset='%s' (%d pos x %d taps) | ITD C=%d FL=+%d FR=%d SL=+%d SR=%d | RMS=%.2fdB TP=%.2fdBTP S/M=%.3f MonoPh=%+.2fdB\n",
                sr, dsName.c_str(), posCnt, taps, lagC, lagFL, lagFR, lagSL, lagSR, m.rmsDb, m.truePeakDb, m.sideToMid, m.monoRetentionDb);
}

int main(int argc, char** argv) {
    std::string exportDir;
    std::string omphPath44;
    std::string omphPath48;
    bool requireMeasured = false;
    for (int i = 1; i < argc; ++i) {
        if (std::strcmp(argv[i], "--export-ab-wav") == 0 && i + 1 < argc) exportDir = argv[++i];
        else if (std::strcmp(argv[i], "--omph-44k") == 0 && i + 1 < argc) omphPath44 = argv[++i];
        else if (std::strcmp(argv[i], "--omph-48k") == 0 && i + 1 < argc) omphPath48 = argv[++i];
        else if (std::strcmp(argv[i], "--require-measured") == 0) requireMeasured = true;
    }

    std::printf("=== V33 Professional Binaural Spatial Audio Native C++17 Test & Benchmark Suite ===\n");
    std::printf("--- Section A: Controlled Synthetic Unit Tests (Explicitly Non-Measured) ---\n");

    // -------------------------------------------------------------------------
    // TEST 1: UPOLS Partitioned FFT Exact Linear Convolution Accuracy vs Reference Direct FIR
    //         (7 Virtual Positions x 2 Ears x 256 Taps — verifies < -110 dB RMS error!)
    // -------------------------------------------------------------------------
    {
        const int taps = 256;
        const int sr = 48000;
        std::vector<float> irL, irR;
        buildSyntheticTestHrirBank(sr, taps, irL, irR);

        BinauralUpolsRenderer upols;
        const auto tLoad0 = std::chrono::steady_clock::now();
        const bool ok = upols.loadBank(7, taps, kHrirProvenanceSynthetic, irL.data(), irR.data());
        const auto tLoad1 = std::chrono::steady_clock::now();
        const double loadUs = std::chrono::duration<double, std::micro>(tLoad1 - tLoad0).count();
        assert(ok && upols.isLoaded() && upols.provenance() == kHrirProvenanceSynthetic);

        const int frames = 1024;
        std::vector<float> stemsIn(frames * 7);
        for (int n = 0; n < frames; ++n) {
            for (int p = 0; p < 7; ++p) {
                stemsIn[n * 7 + p] = 0.25f * std::sin(kTwoPi * (230.0f + 170.0f * p) * n / sr) +
                                     0.15f * std::cos(kTwoPi * (1900.0f + 410.0f * p) * n / sr);
            }
        }

        // Direct reference linear convolution
        std::vector<float> refL(frames, 0.0f), refR(frames, 0.0f);
        for (int n = 0; n < frames; ++n) {
            double accL = 0.0, accR = 0.0;
            for (int p = 0; p < 7; ++p) {
                const int kMax = std::min(taps, n + 1);
                for (int k = 0; k < kMax; ++k) {
                    const double s = stemsIn[(n - k) * 7 + p];
                    accL += s * irL[p * taps + k];
                    accR += s * irR[p * taps + k];
                }
            }
            refL[n] = static_cast<float>(accL);
            refR[n] = static_cast<float>(accR);
        }

        // Run UPOLS (64-sample algorithmic latency)
        std::vector<float> outL(frames), outR(frames);
        for (int n = 0; n < frames; ++n) {
            upols.processFrame(&stemsIn[n * 7], outL[n], outR[n]);
        }

        double err2 = 0.0, ref2 = 0.0;
        const int lat = BinauralUpolsRenderer::kBlockSize;
        for (int n = lat; n < frames; ++n) {
            const double dL = outL[n] - refL[n - lat];
            const double dR = outR[n] - refR[n - lat];
            err2 += dL * dL + dR * dR;
            ref2 += refL[n - lat] * refL[n - lat] + refR[n - lat] * refR[n - lat];
        }
        const double errDb = toDb(std::sqrt(err2 / std::max(ref2, 1e-18)));
        assert(errDb < -110.0);
        std::printf("[PASS] Test 1 (UPOLS 7x2x256-tap FFT vs Reference Direct Conv): Error=%.2f dB (< -110 dB exact!) | BankLoad=%.1f us\n",
                    errDb, loadUs);
    }

    // -------------------------------------------------------------------------
    // TEST 2: Objective Binaural Localization Physics — ITD, ILD, L/R, Front/Rear & Elevation
    //         Uses real .omph measured dataset if supplied via --omph-48k, otherwise explicitly
    //         uses SYNTHETIC TEST HRIR (tagged kHrirProvenanceSynthetic, NEVER claimed measured!).
    // -------------------------------------------------------------------------
    {
        const int sr = 48000;
        int posCnt = 7, taps = 256, prov = kHrirProvenanceSynthetic;
        std::string dsLabel = "SYNTHETIC TEST HRIR (Non-Measured — Controlled Unit Test)";
        std::vector<float> irL, irR;
        if (!omphPath48.empty() && loadOmphFile(omphPath48, sr, posCnt, taps, prov, dsLabel, irL, irR)) {
            std::printf("[INFO] Test 2 using loaded .omph dataset: %s (provenance=%d)\n", dsLabel.c_str(), prov);
        } else {
            buildSyntheticTestHrirBank(sr, taps, irL, irR);
            std::printf("[INFO] Test 2 using %s (no .omph supplied)\n", dsLabel.c_str());
        }

        SpatialAudioDspEngine engine;
        engine.configure(sr);
        assert(engine.loadMultiPositionHrir(posCnt, taps, prov, irL.data(), irR.data()));
        // Strict provenance guardrail: synthetic test HRIR must NEVER report hasMeasuredHrir() == true!
        if (prov == kHrirProvenanceSynthetic) {
            assert(!engine.hasMeasuredHrir());
            assert(engine.hrirProvenance() == kHrirProvenanceSynthetic);
        } else if (prov == kHrirProvenanceMeasured) {
            assert(engine.hasMeasuredHrir());
        }

        // 2a. ITD preservation via impulse peak arrival lag (Left +30, Right -30, Center 0, Surround Left +110)
        const int impFrames = 512;
        std::vector<float> impulse(impFrames, 0.0f);
        impulse[16] = 1.0f;
        auto findPeakIdx = [](const std::vector<float>& st, int ch) {
            int best = 0; float bestV = -1.0f;
            for (int i = 0; i < static_cast<int>(st.size()) / 2; ++i) {
                const float v = std::fabs(st[i * 2 + ch]);
                if (v > bestV) { bestV = v; best = i; }
            }
            return best;
        };

        std::vector<float> outC(impFrames * 2), outFL(impFrames * 2), outFR(impFrames * 2), outSL(impFrames * 2);
        engine.renderDirectPositionForTest(kPosCenter, impulse.data(), outC.data(), impFrames);
        engine.renderDirectPositionForTest(kPosFrontLeft, impulse.data(), outFL.data(), impFrames);
        engine.renderDirectPositionForTest(kPosFrontRight, impulse.data(), outFR.data(), impFrames);
        engine.renderDirectPositionForTest(kPosSurroundLeft, impulse.data(), outSL.data(), impFrames);

        const int lagC  = findPeakIdx(outC, 1)  - findPeakIdx(outC, 0);  // R - L (0 for center)
        const int lagFL = findPeakIdx(outFL, 1) - findPeakIdx(outFL, 0); // > 0 (Left ear arrives earlier!)
        const int lagFR = findPeakIdx(outFR, 1) - findPeakIdx(outFR, 0); // < 0 (Right ear arrives earlier!)
        const int lagSL = findPeakIdx(outSL, 1) - findPeakIdx(outSL, 0); // > lagFL (wider lateral ITD!)
        // Measured SADIE II Subject D1 centre HRIR has a real 3-sample (~62 us @48 kHz)
        // inter-ear peak lag from the KU100 mannequin's ear asymmetry; synthetic HRIR is symmetric.
        const int centerLagTol = (prov == kHrirProvenanceMeasured) ? 4 : 1;
        assert(std::abs(lagC) <= centerLagTol);
        assert(lagFL >= 6 && lagFR <= -6);
        assert(lagSL > lagFL);

        // 2b. ILD (High-frequency 3.5 kHz ear-level difference) + Front vs Rear + Elevation spectral cues
        const int toneFrames = 4096;
        std::vector<float> probe(toneFrames);
        for (int i = 0; i < toneFrames; ++i) {
            const float t = static_cast<float>(i) / sr;
            probe[i] = 0.25f * std::sin(kTwoPi * 3500.0f * t) +
                       0.20f * std::sin(kTwoPi * 5800.0f * t) +
                       0.20f * std::sin(kTwoPi * 8200.0f * t);
        }
        std::vector<float> tFL(toneFrames * 2), tFR(toneFrames * 2), tSL(toneFrames * 2), tHL(toneFrames * 2);
        engine.renderDirectPositionForTest(kPosFrontLeft, probe.data(), tFL.data(), toneFrames);
        engine.renderDirectPositionForTest(kPosFrontRight, probe.data(), tFR.data(), toneFrames);
        engine.renderDirectPositionForTest(kPosSurroundLeft, probe.data(), tSL.data(), toneFrames);
        engine.renderDirectPositionForTest(kPosHeightLeft, probe.data(), tHL.data(), toneFrames);

        const int n = toneFrames - 1024;
        const double ildFL_3k5 = toDb(goertzelBandChannel(tFL, 0, 1024, n, static_cast<float>(sr), 3500.0f) / goertzelBandChannel(tFL, 1, 1024, n, static_cast<float>(sr), 3500.0f));
        const double ildFR_3k5 = toDb(goertzelBandChannel(tFR, 0, 1024, n, static_cast<float>(sr), 3500.0f) / goertzelBandChannel(tFR, 1, 1024, n, static_cast<float>(sr), 3500.0f));
        const double front3k5  = toDb(goertzelBandChannel(tFL, 0, 1024, n, static_cast<float>(sr), 3500.0f));
        const double rear3k5   = toDb(goertzelBandChannel(tSL, 0, 1024, n, static_cast<float>(sr), 3500.0f));
        const double horiz8k2  = toDb(goertzelBandChannel(tFL, 0, 1024, n, static_cast<float>(sr), 8200.0f));
        const double elev8k2   = toDb(goertzelBandChannel(tHL, 0, 1024, n, static_cast<float>(sr), 8200.0f));

        assert(ildFL_3k5 > +2.5);         // Front Left louder at Left ear
        assert(ildFR_3k5 < -2.5);         // Front Right louder at Right ear
        assert(front3k5 > rear3k5 + 2.0); // Front vs Rear pinna distinction
        assert(std::fabs(elev8k2 - horiz8k2) > 2.0); // Elevation (+35 deg) spectral distinction

        std::printf("[PASS] Test 2 (Binaural ITD/ILD/Front-Rear/Elevation): ITD C=%d FL=+%d(%.0fus) FR=%d(%.0fus) SL=+%d(%.0fus) | ILD@3.5k FL=%+.1fdB FR=%+.1fdB | Front/Rear=%+.1fdB | Elev8.2k=%+.1fdB\n",
                    lagC, lagFL, lagFL * 1e6 / sr, lagFR, lagFR * 1e6 / sr, lagSL, lagSL * 1e6 / sr,
                    ildFL_3k5, ildFR_3k5, front3k5 - rear3k5, elev8k2 - horiz8k2);
    }

    // -------------------------------------------------------------------------
    // TEST 3: 44.1 kHz & 48 kHz Full-Pipeline A/B Verification (All Modes + Binaural UPOLS 3D)
    //         Exports loudness-matched listening WAVs when --export-ab-wav <dir> is passed.
    // -------------------------------------------------------------------------
    for (int sr : {44100, 48000}) {
        const int frames = 16384;
        const auto dry = makeNormalStereo(sr, frames);
        std::vector<float> synL, synR;
        buildSyntheticTestHrirBank(sr, 256, synL, synR);

        struct Entry { const char* name; const char* slug; bool en; int mode; bool useUpols; float inten, wid, dep, fr, room, er, bass, cf; };
        const Entry entries[] = {
            {"Original (Bypass)",    "dry",                false, kModeWideStereo,      false, 0.72f, 0.80f, 0.25f,  0.35f, 0.25f, 0.20f, 0.22f, 0.18f},
            {"V32 Wide Stereo",      "v32_wide_stereo",    true,  kModeWideStereo,      false, 0.75f, 0.80f, 0.25f,  0.35f, 0.25f, 0.20f, 0.22f, 0.18f},
            {"V31/Parametric 3D",    "v31_parametric_3d",  true,  kModeSurround3D,      false, 0.85f, 0.72f, 0.76f,  0.10f, 0.58f, 0.52f, 0.30f, 0.22f},
            {"V32 Binaural 3D*",     "v32_binaural_3d",    true,  kModeSurround3D,      true,  0.85f, 0.72f, 0.76f,  0.10f, 0.58f, 0.52f, 0.30f, 0.22f},
            {"V32 Deep Space",       "v32_deep_space",     true,  kModeDeepSpace,       false, 0.88f, 0.80f, 0.82f, -0.15f, 0.78f, 0.64f, 0.42f, 0.20f},
        };

        std::printf("\n=== V32 Host A/B Verification @ %d Hz Stereo (Wired Headphones, Loudness-Matched; *Synthetic Test HRIR) ===\n", sr);
        std::printf("%-20s | %6s | %6s | %6s | %5s | %5s | %6s | %7s | %6s\n",
                    "Mode", "RMSdB", "PkdB", "TPdBTP", "S/M", "Corr", "MonoPh", "RelDiff", "Lat us");
        std::printf("-----------------------------------------------------------------------------------------------\n");

        std::vector<ModeMetrics> ms;
        for (const auto& e : entries) {
            SpatialAudioDspEngine dsp;
            dsp.configure(sr);
            if (e.useUpols) {
                assert(dsp.loadMultiPositionHrir(7, 256, kHrirProvenanceSynthetic, synL.data(), synR.data()));
            }
            dsp.setParameters(e.en, e.mode, e.inten, e.wid, e.dep, e.fr, e.room, e.er, e.bass, e.cf, kRouteWiredHeadphones);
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

            const int totalLag = !e.en ? 0 : (SpatialTruePeakLimiter::kLookaheadSamples + (e.useUpols ? BinauralUpolsRenderer::kBlockSize : 0));
            const ModeMetrics m = measureMode(out, dry, sr, usPerBlock, totalLag);
            ms.push_back(m);

            if (!exportDir.empty() && sr == 48000) {
                writeStereoWav16(exportDir + "/" + e.slug + "_48k.wav", out, sr);
            }
            std::printf("%-20s | %6.2f | %6.2f | %6.2f | %5.3f | %5.3f | %+5.2f | %7.2f | %6.1f\n",
                        e.name, m.rmsDb, m.peakDb, m.truePeakDb, m.sideToMid, m.stereoCorr, m.monoRetentionDb, m.diffMatchedDb, m.latencyUsPer256);
        }
        assert(ms[0].diffMatchedDb < -170.0);
        for (int i = 1; i <= 4; ++i) {
            assert(ms[i].diffMatchedDb > -12.0);
            assert(std::fabs(ms[i].rmsDb - ms[0].rmsDb) < 1.5);
            assert(ms[i].truePeakDb <= -0.20);
            assert(ms[i].monoRetentionDb > -4.5);
        }
        std::printf("[PASS] Test 3 @ %d Hz passed (all modes distinct, loudness-matched, true-peak safe)\n", sr);
    }

    // -------------------------------------------------------------------------
    // TEST 4: Signal Matrix (Mono, Dual-Mono, Low-Corr Wide, Compressed Pop) + Sound Effects Chaining
    // -------------------------------------------------------------------------
    {
        const int sr = 48000;
        const int frames = 16384;
        std::vector<float> synL, synR;
        buildSyntheticTestHrirBank(sr, 256, synL, synR);

        // 1ch Mono -> Binaural UPOLS 3D Surround
        std::vector<float> monoIn(8192);
        for (int i = 0; i < 8192; ++i) {
            monoIn[i] = 0.35f * std::sin(kTwoPi * 520.0f * i / sr) + 0.20f * std::sin(kTwoPi * 2100.0f * i / sr);
        }
        {
            SpatialAudioDspEngine dsp;
            dsp.configure(sr);
            dsp.loadMultiPositionHrir(7, 256, kHrirProvenanceSynthetic, synL.data(), synR.data());
            dsp.setParameters(true, kModeSurround3D, 0.85f, 0.75f, 0.78f, 0.10f, 0.60f, 0.50f, 0.30f, 0.20f, kRouteWiredHeadphones);
            dsp.resetState();
            std::vector<float> out(8192 * 2);
            dsp.processFloat(monoIn.data(), out.data(), 8192, 1);
            double diffE = 0.0;
            for (int i = 2048; i < 8192; ++i) { double d = out[i * 2] - out[i * 2 + 1]; diffE += d * d; }
            assert(diffE > 5.0);
            std::printf("[PASS] Test 4a (1ch Mono -> V32 Binaural UPOLS 3D): L-R diffEnergy=%.2f\n", diffE);
        }

        // Compressed Pop -> Adaptive Deep Space + Chained V30 Sound Effects
        std::vector<float> pop(frames * 2);
        for (int i = 0; i < frames; ++i) {
            const float t = static_cast<float>(i) / sr;
            pop[i * 2]     = 0.85f * std::tanh(2.2f * (0.7f * std::sin(kTwoPi * 75.0f * t) + 0.5f * std::sin(kTwoPi * 880.0f * t) + 0.35f * std::sin(kTwoPi * 2400.0f * t)));
            pop[i * 2 + 1] = 0.85f * std::tanh(2.2f * (0.7f * std::sin(kTwoPi * 75.0f * t) + 0.45f * std::sin(kTwoPi * 880.0f * t) + 0.30f * std::sin(kTwoPi * 3200.0f * t)));
        }
        {
            SpatialAudioDspEngine sp;
            sp.configure(sr);
            sp.loadMultiPositionHrir(7, 256, kHrirProvenanceSynthetic, synL.data(), synR.data());
            sp.setParameters(true, kModeSurround3D, 0.85f, 0.72f, 0.78f, 0.05f, 0.65f, 0.52f, 0.35f, 0.20f, kRouteWiredHeadphones);
            sp.resetState();

            music_sfx::SoundEffectsDspEngine sfx;
            sfx.configure(sr);
            music_sfx::SoundEffectsParams p;
            p.masterEnabled = true;
            p.concertHallEnabled = true; p.concertHallIntensity = 0.60f;
            p.tubeAmpEnabled = true; p.tubeAmpIntensity = 0.60f;
            p.clarityEnabled = true; p.clarityIntensity = 0.55f;
            p.bassBoostEnabled = true; p.bassBoostIntensity = 0.60f;
            p.virtualSurroundEnabled = true; p.virtualSurroundIntensity = 0.60f;
            p.spatialAudioActive = true; p.spatialAudioMode = kModeSurround3D;
            sfx.setParameters(p);
            sfx.resetState();

            std::vector<float> mid(frames * 2), finalOut(frames * 2);
            for (int off = 0; off < frames; off += 256) {
                sp.processFloat(pop.data() + off * 2, mid.data() + off * 2, 256, 2);
                sfx.processFloat(mid.data() + off * 2, finalOut.data() + off * 2, 256, 2);
            }
            const float tp = SpatialTruePeakLimiter::measureStereoTruePeak4x(finalOut.data(), frames, 4096);
            assert(tp <= 0.972f);
            std::printf("[PASS] Test 4b (Chained V32 Binaural 3D + 5 V30 SoundEffects on Compressed Pop): 4xTP=%.4f (%.2f dBTP)\n",
                        tp, toDb(tp));
        }
    }

    // -------------------------------------------------------------------------
    // TEST 5: Complete V32 Host Desktop Performance Benchmarks (Zero-Alloc Proof + Latency + CPU)
    //         NOTE: x86_64 host desktop measurements ONLY — NOT proof of Realme 12+ 5G ARM performance!
    // -------------------------------------------------------------------------
    std::printf("\n=== V32 Host Desktop Benchmarks (256-frame PCM16 blocks, 30s audio — NOT Realme 12+ 5G proof) ===\n");
    std::printf("%-26s | %8s | %9s | %10s | %7s | %6s | %9s\n",
                "Mode / Config", "Time(ms)", "BlkDur(ms)", "Lat(us/blk)", "CPU(%)", "Allocs", "End2End(ms)");
    std::printf("-----------------------------------------------------------------------------------------------------\n");

    struct Bench { const char* name; int sr; int mode; bool useUpols; };
    const Bench benches[] = {
        {"Binaural UPOLS 3D (44.1k)", 44100, kModeSurround3D, true},
        {"Binaural UPOLS 3D (48.0k)", 48000, kModeSurround3D, true},
        {"Parametric 3D (48.0k)",     48000, kModeSurround3D, false},
        {"Adaptive Deep Space (48k)", 48000, kModeDeepSpace,  false},
        {"Refined Wide Stereo (48k)", 48000, kModeWideStereo, false},
    };

    const int block = 256;
    for (const auto& b : benches) {
        std::vector<float> synL, synR;
        buildSyntheticTestHrirBank(b.sr, 256, synL, synR);

        SpatialAudioDspEngine dsp;
        dsp.configure(b.sr);
        if (b.useUpols) {
            assert(dsp.loadMultiPositionHrir(7, 256, kHrirProvenanceSynthetic, synL.data(), synR.data()));
        }
        dsp.setParameters(true, b.mode, 0.88f, 0.80f, 0.80f, 0.0f, 0.72f, 0.58f, 0.40f, 0.20f, kRouteWiredHeadphones);
        dsp.resetState();

        const int totalBlocks = (b.sr * 30) / block;
        const double blkDurMs = (1000.0 * block) / b.sr;
        std::vector<int16_t> in16(block * 2), out16(block * 2);
        for (int i = 0; i < block; ++i) {
            const float s = 0.70f * std::sin(kTwoPi * 90.0f * i / b.sr) + 0.35f * std::sin(kTwoPi * 1500.0f * i / b.sr);
            in16[i * 2] = static_cast<int16_t>(s * 28000.0f);
            in16[i * 2 + 1] = static_cast<int16_t>(s * 0.7f * 28000.0f);
        }

        gAllocCount.store(0, std::memory_order_seq_cst);
        gTrackAllocs.store(true, std::memory_order_seq_cst);
        const auto t0 = std::chrono::steady_clock::now();
        for (int blk = 0; blk < totalBlocks; ++blk) {
            if (blk == totalBlocks / 2) dsp.onTrackTransition();
            dsp.processPcm16(in16.data(), out16.data(), block, 2);
        }
        const auto t1 = std::chrono::steady_clock::now();
        gTrackAllocs.store(false, std::memory_order_seq_cst);

        const uint64_t allocs = gAllocCount.load(std::memory_order_seq_cst);
        const double ms = std::chrono::duration<double, std::milli>(t1 - t0).count();
        const double usPerBlk = (ms * 1000.0) / totalBlocks;
        const double cpuPct = (ms / 30000.0) * 100.0;
        const int algoSamples = SpatialTruePeakLimiter::kLookaheadSamples + (b.useUpols ? BinauralUpolsRenderer::kBlockSize : 0);
        const double endToEndMs = (1000.0 * algoSamples) / b.sr + (usPerBlk * 0.001);
        assert(allocs == 0);
        std::printf("%-26s | %8.2f | %9.3f | %10.1f | %6.2f%% | %6llu | %9.3f\n",
                    b.name, ms, blkDurMs, usPerBlk, cpuPct, static_cast<unsigned long long>(allocs), endToEndMs);
    }

    std::printf("\n--- Section B: Real Measured HRTF Dataset Tests (SADIE II .omph) ---\n");
    int measuredRan = 0;
    if (!omphPath44.empty()) {
        runMeasuredDatasetSuite(omphPath44, 44100);
        ++measuredRan;
    } else {
        std::printf("[SKIPPED] [MEASURED-HRTF-TEST @ 44100 Hz] No --omph-44k measured file supplied (NOT counted as passed)\n");
    }
    if (!omphPath48.empty()) {
        runMeasuredDatasetSuite(omphPath48, 48000);
        ++measuredRan;
    } else {
        std::printf("[SKIPPED] [MEASURED-HRTF-TEST @ 48000 Hz] No --omph-48k measured file supplied (NOT counted as passed)\n");
    }
    if (requireMeasured && measuredRan < 2) {
        std::fprintf(stderr, "ERROR: --require-measured was set but only %d/2 measured SADIE II .omph files were tested!\n", measuredRan);
        return 2;
    }

    std::printf("\n[PASS] V33 SPATIAL AUDIO NATIVE C++17 SUITE COMPLETED (Synthetic: PASS | Measured HRTF Verified: %d/2 rates)\n", measuredRan);
    std::fflush(stdout);
    return 0;
}
