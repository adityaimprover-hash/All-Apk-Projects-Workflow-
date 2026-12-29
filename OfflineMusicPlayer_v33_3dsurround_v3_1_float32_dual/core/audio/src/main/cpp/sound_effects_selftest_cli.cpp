#include "sound_effects_dsp.h"
#include "spatial_audio_dsp.h"

#include <atomic>
#include <cassert>
#include <chrono>
#include <cmath>
#include <limits>
#include <cstdio>
#include <cstdlib>
#include <new>
#include <vector>

static std::atomic<bool> gTrackHeapAllocs{false};
static std::atomic<uint64_t> gTrackedAllocCount{0};

#if defined(__GNUC__) || defined(__clang__)
#define NOINLINE_ATTR __attribute__((noinline))
#else
#define NOINLINE_ATTR
#endif

NOINLINE_ATTR void* operator new(std::size_t size) {
    if (gTrackHeapAllocs.load(std::memory_order_relaxed)) gTrackedAllocCount.fetch_add(1, std::memory_order_relaxed);
    void* p = std::malloc(size == 0 ? 1 : size);
    if (!p) throw std::bad_alloc();
    return p;
}
NOINLINE_ATTR void operator delete(void* p) noexcept { std::free(p); }
NOINLINE_ATTR void operator delete(void* p, std::size_t) noexcept { operator delete(p); }

using namespace music_sfx;

static double goertzelMag(const std::vector<float>& stereo, int start, int count, float sr, float freqHz) {
    const double w = 2.0 * kPi * freqHz / sr;
    const double coeff = 2.0 * std::cos(w);
    double s0 = 0.0, s1 = 0.0, s2 = 0.0;
    for (int i = 0; i < count; ++i) {
        const double x = 0.5 * (stereo[(start + i) * 2] + stereo[(start + i) * 2 + 1]);
        s0 = x + coeff * s1 - s2; s2 = s1; s1 = s0;
    }
    return std::sqrt(std::max(s1 * s1 + s2 * s2 - coeff * s1 * s2, 1e-18)) / (count * 0.5);
}
static double toDb(double v) { return 20.0 * std::log10(std::max(v, 1e-9)); }
static double rmsStereo(const std::vector<float>& buf, int start, int end) {
    double sum = 0.0;
    for (int i = start; i < end; ++i) {
        assert(std::isfinite(buf[i * 2]) && std::isfinite(buf[i * 2 + 1]));
        sum += 0.5 * (buf[i * 2] * buf[i * 2] + buf[i * 2 + 1] * buf[i * 2 + 1]);
    }
    return std::sqrt(sum / std::max(end - start, 1));
}
static double peakAbs(const std::vector<float>& buf) {
    double p = 0.0;
    for (float v : buf) { assert(std::isfinite(v)); p = std::max(p, static_cast<double>(std::fabs(v))); }
    return p;
}
static double relDiffDb(const std::vector<float>& a, const std::vector<float>& b, int start, int end) {
    double diffSum = 0.0, refSum = 0.0;
    for (int i = start; i < end; ++i) {
        const double dl = a[i * 2] - b[i * 2], dr = a[i * 2 + 1] - b[i * 2 + 1];
        diffSum += 0.5 * (dl * dl + dr * dr);
        refSum += 0.5 * (b[i * 2] * b[i * 2] + b[i * 2 + 1] * b[i * 2 + 1]);
    }
    return toDb(std::sqrt(diffSum / std::max(refSum, 1e-18)));
}
static SoundEffectsParams makeAllFiveOnParams(float level = 0.85f, int route = kRouteWiredHeadphones) {
    SoundEffectsParams p;
    p.masterEnabled = true;
    p.concertHallEnabled = true; p.concertHallIntensity = level; p.concertHallDecay = 0.75f; p.concertHallRoomSize = 0.78f; p.concertHallWetMix = 0.55f;
    p.studioRoomEnabled = true;  p.studioRoomIntensity = level;  p.studioRoomAmbience = 0.55f;
    p.tubeAmpEnabled = true;     p.tubeAmpIntensity = level;     p.tubeAmpWarmth = 0.60f;
    p.clarityEnabled = true;     p.clarityIntensity = level;     p.clarityPresence = 0.65f;
    p.bassBoostEnabled = true;   p.bassBoostIntensity = level;   p.bassBoostDepth = 0.60f;
    p.routeProfile = route;
    return p;
}

int main() {
    const int sr = 48000;
    std::printf("=== V32 5-Effect Sound Effects Native C++17 Verification & Benchmark Suite ===\n");

    // TEST 1: Bypass vs ON
    {
        const int frames = 8192;
        std::vector<float> dry(frames * 2), outOff(frames * 2), outOn(frames * 2);
        for (int i = 0; i < frames; ++i) {
            const float t = static_cast<float>(i) / sr;
            dry[i * 2] = 0.30f * std::sin(kTwoPi * 100.0f * t) + 0.25f * std::sin(kTwoPi * 1200.0f * t);
            dry[i * 2 + 1] = 0.30f * std::sin(kTwoPi * 100.0f * t) + 0.15f * std::sin(kTwoPi * 2400.0f * t);
        }
        SoundEffectsDspEngine sfx; sfx.configure(sr);
        SoundEffectsParams p; p.masterEnabled = false; p.concertHallEnabled = true;
        sfx.setParameters(p); sfx.resetState(); sfx.processFloat(dry.data(), outOff.data(), frames, 2);
        assert(relDiffDb(outOff, dry, 0, frames) < -170.0);
        p.masterEnabled = true; sfx.setParameters(p); sfx.resetState(); sfx.processFloat(dry.data(), outOn.data(), frames, 2);
        const double dDb = relDiffDb(outOn, dry, 2048, frames);
        assert(dDb > -18.0);
        std::printf("[PASS] Test 1 (Bypass vs ON): Bypass diff=%.2f dB | Concert Hall ON diff=%.2f dB\n", relDiffDb(outOff, dry, 0, frames), dDb);
    }

    // TEST 2: Concert Hall vs Studio Room
    {
        const int frames = 48000;
        std::vector<float> burst(frames * 2, 0.0f), outShort(frames * 2), outLong(frames * 2), outStudio(frames * 2);
        for (int i = 0; i < 2400; ++i) {
            const float env = std::sin(kPi * i / 2400.0f);
            const float s = env * 0.45f * (std::sin(kTwoPi * 440.0f * i / sr) + 0.6f * std::sin(kTwoPi * 880.0f * i / sr));
            burst[i * 2] = s; burst[i * 2 + 1] = s * 0.85f;
        }
        SoundEffectsDspEngine sfx; sfx.configure(sr);
        SoundEffectsParams p; p.masterEnabled = true; p.concertHallEnabled = true; p.concertHallIntensity = 0.85f; p.concertHallRoomSize = 0.80f; p.concertHallWetMix = 0.65f;
        p.concertHallDecay = 0.15f; sfx.setParameters(p); sfx.resetState(); sfx.processFloat(burst.data(), outShort.data(), frames, 2);
        p.concertHallDecay = 0.90f; sfx.setParameters(p); sfx.resetState(); sfx.processFloat(burst.data(), outLong.data(), frames, 2);
        SoundEffectsParams ps; ps.masterEnabled = true; ps.studioRoomEnabled = true; ps.studioRoomIntensity = 0.80f; ps.studioRoomAmbience = 0.60f;
        sfx.setParameters(ps); sfx.resetState(); sfx.processFloat(burst.data(), outStudio.data(), frames, 2);

        const double shortTailDb = toDb(rmsStereo(outShort, 9600, 33600));
        const double longTailDb = toDb(rmsStereo(outLong, 9600, 33600));
        const double studioTailDb = toDb(rmsStereo(outStudio, 9600, 33600));
        const double studioEarlyDb = toDb(rmsStereo(outStudio, 2400, 4800));
        assert(shortTailDb > -55.0 && longTailDb > shortTailDb + 4.0 && studioTailDb < shortTailDb - 20.0 && studioEarlyDb > -52.0);
        std::printf("[PASS] Test 2 (Concert Hall vs Studio Room): StudioLate=%.2fdB (Early=%.2fdB) << Hall15%%=%.2fdB < Hall90%%=%.2fdB\n",
                    studioTailDb, studioEarlyDb, shortTailDb, longTailDb);
    }

    // TEST 3: Tube Amp
    {
        const int frames = 16384;
        std::vector<float> sine(frames * 2), outTube(frames * 2);
        for (int i = 0; i < frames; ++i) { const float s = 0.45f * std::sin(kTwoPi * 1000.0f * i / sr); sine[i * 2] = s; sine[i * 2 + 1] = s; }
        SoundEffectsDspEngine sfx; sfx.configure(sr);
        SoundEffectsParams p; p.masterEnabled = true; p.tubeAmpEnabled = true; p.tubeAmpIntensity = 0.85f; p.tubeAmpWarmth = 0.65f;
        sfx.setParameters(p); sfx.resetState(); sfx.processFloat(sine.data(), outTube.data(), frames, 2);
        const int n = frames - 4096;
        const double f1Dry = goertzelMag(sine, 4096, n, sr, 1000.0f), f2Dry = goertzelMag(sine, 4096, n, sr, 2000.0f), f3Dry = goertzelMag(sine, 4096, n, sr, 3000.0f);
        const double f1Tube = goertzelMag(outTube, 4096, n, sr, 1000.0f), f2Tube = goertzelMag(outTube, 4096, n, sr, 2000.0f), f3Tube = goertzelMag(outTube, 4096, n, sr, 3000.0f);
        double dcSum = 0.0; for (int i = 4096; i < frames; ++i) dcSum += outTube[i * 2];
        assert(f2Tube > f2Dry * 20.0 && f3Tube > f3Dry * 20.0 && std::fabs(dcSum / n) < 0.005);
        std::printf("[PASS] Test 3 (Tube Amp @ 1kHz): Dry 2nd/3rd=%.1f/%.1f dB -> Tube 2nd=%.1f dB, 3rd=%.1f dB (DC=%.5f)\n",
                    toDb(f2Dry / f1Dry), toDb(f3Dry / f1Dry), toDb(f2Tube / f1Tube), toDb(f3Tube / f1Tube), std::fabs(dcSum / n));
    }

    // TEST 4: Route-Aware Bass Boost
    {
        const int frames = 16384;
        std::vector<float> multi(frames * 2), outHp(frames * 2), outSpk(frames * 2);
        for (int i = 0; i < frames; ++i) {
            const float t = static_cast<float>(i) / sr;
            const float s = 0.20f * std::sin(kTwoPi * 40.0f * t) + 0.22f * std::sin(kTwoPi * 65.0f * t) +
                            0.20f * std::sin(kTwoPi * 255.0f * t) + 0.20f * std::sin(kTwoPi * 1500.0f * t);
            multi[i * 2] = s; multi[i * 2 + 1] = s;
        }
        SoundEffectsDspEngine sfx; sfx.configure(sr);
        SoundEffectsParams p; p.masterEnabled = true; p.bassBoostEnabled = true; p.bassBoostIntensity = 0.85f; p.bassBoostDepth = 0.70f;
        p.routeProfile = kRouteWiredHeadphones; sfx.setParameters(p); sfx.resetState(); sfx.processFloat(multi.data(), outHp.data(), frames, 2);
        p.routeProfile = kRouteBuiltInSpeaker;  sfx.setParameters(p); sfx.resetState(); sfx.processFloat(multi.data(), outSpk.data(), frames, 2);
        const int n = frames - 4096;
        const double hp65 = toDb(goertzelMag(outHp, 4096, n, sr, 65.0f) / goertzelMag(multi, 4096, n, sr, 65.0f));
        const double hp255 = toDb(goertzelMag(outHp, 4096, n, sr, 255.0f) / goertzelMag(multi, 4096, n, sr, 255.0f));
        const double hp1500 = toDb(goertzelMag(outHp, 4096, n, sr, 1500.0f) / goertzelMag(multi, 4096, n, sr, 1500.0f));
        const double hp40 = toDb(goertzelMag(outHp, 4096, n, sr, 40.0f) / goertzelMag(multi, 4096, n, sr, 40.0f));
        const double spk40 = toDb(goertzelMag(outSpk, 4096, n, sr, 40.0f) / goertzelMag(multi, 4096, n, sr, 40.0f));
        assert(hp65 > hp1500 + 4.5 && hp255 < hp1500 && spk40 < hp40 - 4.0);
        std::printf("[PASS] Test 4 (Route-Aware Bass Boost): HP 65Hz=%+.2fdB 255Hz=%+.2fdB 1.5k=%+.2fdB | 40Hz HP=%+.2fdB vs Spk=%+.2fdB\n",
                    hp65, hp255, hp1500, hp40, spk40);
    }

    // TEST 5: Clarity + Dynamic Anti-Harshness
    {
        const int frames = 16384;
        std::vector<float> vocal(frames * 2), sibilant(frames * 2), outClarity(frames * 2), outSib(frames * 2);
        for (int i = 0; i < frames; ++i) {
            const float t = static_cast<float>(i) / sr;
            const float v = 0.25f * std::sin(kTwoPi * 320.0f * t) + 0.20f * std::sin(kTwoPi * 2700.0f * t) + 0.10f * std::sin(kTwoPi * 5600.0f * t);
            vocal[i * 2] = v; vocal[i * 2 + 1] = v;
            const float sib = 0.15f * std::sin(kTwoPi * 2700.0f * t) + 0.55f * std::sin(kTwoPi * 7500.0f * t);
            sibilant[i * 2] = sib; sibilant[i * 2 + 1] = sib;
        }
        SoundEffectsDspEngine sfx; sfx.configure(sr);
        SoundEffectsParams p; p.masterEnabled = true; p.clarityEnabled = true; p.clarityIntensity = 0.85f; p.clarityPresence = 0.75f;
        sfx.setParameters(p); sfx.resetState(); sfx.processFloat(vocal.data(), outClarity.data(), frames, 2);
        sfx.resetState(); sfx.processFloat(sibilant.data(), outSib.data(), frames, 2);
        const int n = frames - 4096;
        const double g320 = toDb(goertzelMag(outClarity, 4096, n, sr, 320.0f) / goertzelMag(vocal, 4096, n, sr, 320.0f));
        const double g2700 = toDb(goertzelMag(outClarity, 4096, n, sr, 2700.0f) / goertzelMag(vocal, 4096, n, sr, 2700.0f));
        const double g5600 = toDb(goertzelMag(outClarity, 4096, n, sr, 5600.0f) / goertzelMag(vocal, 4096, n, sr, 5600.0f));
        const double g2700Sib = toDb(goertzelMag(outSib, 4096, n, sr, 2700.0f) / goertzelMag(sibilant, 4096, n, sr, 2700.0f));
        assert(g2700 > g320 + 3.0 && g2700 < 6.0 && g5600 > g320 + 1.5 && g5600 < 5.0 && g2700Sib < g2700 - 1.0);
        std::printf("[PASS] Test 5 (Clarity + Anti-Harshness): 320Hz=%+.2fdB | 2.7kHz=%+.2fdB | 5.6kHz=%+.2fdB | SibilantBackoff 2.7kHz=%+.2fdB\n",
                    g320, g2700, g5600, g2700Sib);
    }

    // TEST 6: 4x Oversampled Inter-Sample True-Peak Limiter
    for (int testSr : {44100, 48000}) {
        const int frames = 4096;
        std::vector<float> ispInput(frames * 2), ispOut(frames * 2);
        for (int i = 0; i < frames; ++i) { const float s = 1.25f * std::sin(0.5f * kPi * static_cast<float>(i) + 0.25f * kPi); ispInput[i * 2] = s; ispInput[i * 2 + 1] = -s; }
        const float inSamplePeak = static_cast<float>(peakAbs(ispInput));
        const float inTruePeak = TruePeakLimiter::measureStereoTruePeak4x(ispInput.data(), frames, 64);
        TruePeakLimiter limiter; limiter.configure(static_cast<float>(testSr));
        for (int i = 0; i < frames; ++i) limiter.processStereoSample(ispInput[i * 2], ispInput[i * 2 + 1], ispOut[i * 2], ispOut[i * 2 + 1]);
        const float outTruePeak = TruePeakLimiter::measureStereoTruePeak4x(ispOut.data(), frames, 256);
        assert(inSamplePeak < 0.90f && inTruePeak > 1.20f && outTruePeak <= 0.972f);
        std::printf("[PASS] Test 6 (4x True-Peak ISP Limiter @ %d Hz): In Sample=%.4f / In 4xTP=%.4f -> Out 4xTP=%.4f (%.2f dBTP)\n",
                    testSr, inSamplePeak, inTruePeak, outTruePeak, toDb(outTruePeak));
    }

    // TEST 7: Zero Heap Allocations Across 11 Block Sizes
    {
        SoundEffectsDspEngine sfx; sfx.configure(48000); sfx.setParameters(makeAllFiveOnParams(0.95f)); sfx.resetState();
        std::vector<float> fIn(8192 * 2, 0.35f), fOut(8192 * 2, 0.0f);
        std::vector<int16_t> sIn(8192 * 2, 14000), sOut(8192 * 2, 0);
        const int blockSizes[] = {64, 137, 256, 512, 777, 1024, 2048, 4096, 8192, 128, 333};
        gTrackedAllocCount.store(0, std::memory_order_seq_cst);
        gTrackHeapAllocs.store(true, std::memory_order_seq_cst);
        for (int bs : blockSizes) {
            sfx.processFloat(fIn.data(), fOut.data(), bs, 2); sfx.processFloat(fIn.data(), fOut.data(), bs, 1);
            sfx.processPcm16(sIn.data(), sOut.data(), bs, 2); sfx.processPcm16(sIn.data(), sOut.data(), bs, 1);
        }
        gTrackHeapAllocs.store(false, std::memory_order_seq_cst);
        const uint64_t allocs = gTrackedAllocCount.load(std::memory_order_seq_cst);
        assert(allocs == 0);
        std::printf("[PASS] Test 7 (Zero-Alloc RT Path 64..8192, Float+PCM16, Mono+Stereo): heapAllocs=%llu\n", static_cast<unsigned long long>(allocs));
    }

    // TEST 8: Chained Spatial 3D Surround + All 5 Sound Effects + Live A/B
    {
        const int frames = 16384;
        std::vector<float> dry(frames * 2), afterSpatial(frames * 2), afterChain(frames * 2);
        for (int i = 0; i < frames; ++i) {
            const float t = static_cast<float>(i) / sr;
            dry[i * 2] = 0.72f * std::sin(kTwoPi * 75.0f * t) + 0.32f * std::sin(kTwoPi * 1100.0f * t) + 0.18f * std::sin(kTwoPi * 3500.0f * t);
            dry[i * 2 + 1] = 0.72f * std::sin(kTwoPi * 75.0f * t) + 0.25f * std::sin(kTwoPi * 880.0f * t) + 0.16f * std::sin(kTwoPi * 3500.0f * t);
        }
        music_spatial::SpatialAudioDspEngine spatial; spatial.configure(sr);
        spatial.setParameters(true, music_spatial::kModeSurround3D, 0.85f, 0.60f, music_spatial::kRouteWiredHeadphones); spatial.resetState();
        SoundEffectsDspEngine sfx; sfx.configure(sr);
        SoundEffectsParams p = makeAllFiveOnParams(0.90f, kRouteWiredHeadphones);
        p.spatialAudioActive = true; p.spatialAudioMode = music_spatial::kModeSurround3D;
        sfx.setParameters(p); sfx.resetState();
        for (int off = 0; off < frames; off += 256) {
            const int n = std::min(256, frames - off);
            if (off == 4096) { p.abBypassDry = true; sfx.setParameters(p); }
            if (off == 8192) { p.abBypassDry = false; sfx.setParameters(p); }
            spatial.processFloat(dry.data() + off * 2, afterSpatial.data() + off * 2, n, 2);
            sfx.processFloat(afterSpatial.data() + off * 2, afterChain.data() + off * 2, n, 2);
        }
        const float sp = static_cast<float>(peakAbs(afterChain));
        const float tp = TruePeakLimiter::measureStereoTruePeak4x(afterChain.data(), frames, 8448);
        assert(sp <= 0.967f && tp <= 0.972f);
        std::printf("[PASS] Test 8 (Chained Spatial 3D Surround + All 5 SFX + Live A/B): SamplePeak=%.4f | 4xTP=%.4f (%.2f dBTP)\n", sp, tp, toDb(tp));
    }

    // TEST 9: 4-Configuration Host Benchmarks
    // V3.1 Test 9: Full Chained Float32 Pipeline (PCM16 -> Spatial Float32 -> SoundEffects Float32 & PCM16 Fallback) + NaN/Inf Safety
    {
        const int sr = 48000, n = 8192;
        std::vector<int16_t> in16(n * 2);
        for (int i = 0; i < n; ++i) {
            const double t = static_cast<double>(i) / sr;
            const double l = 0.45 * std::sin(2.0 * M_PI * 110.0 * t) + 0.30 * std::sin(2.0 * M_PI * 1000.0 * t) + 0.15 * std::sin(2.0 * M_PI * 4200.0 * t);
            const double r = 0.45 * std::sin(2.0 * M_PI * 110.0 * t) + 0.25 * std::sin(2.0 * M_PI * 1420.0 * t) + 0.18 * std::cos(2.0 * M_PI * 3600.0 * t);
            in16[i * 2] = static_cast<int16_t>(l * 32000.0);
            in16[i * 2 + 1] = static_cast<int16_t>(r * 32000.0);
        }
        music_spatial::SpatialAudioDspEngine spA, spB;
        spA.configure(sr); spB.configure(sr);
        spA.setParameters(true, music_spatial::kModeSurround3D, 0.80f, 0.25f, music_spatial::kRouteWiredHeadphones);
        spB.setParameters(true, music_spatial::kModeSurround3D, 0.80f, 0.25f, music_spatial::kRouteWiredHeadphones);
        spA.resetState(); spB.resetState();

        SoundEffectsDspEngine fxFloat, fxPcmFallback;
        fxFloat.configure(sr); fxPcmFallback.configure(sr);
        SoundEffectsParams p;
        p.masterEnabled = true;
        p.concertHallEnabled = true; p.concertHallIntensity = 0.55f;
        p.tubeAmpEnabled = true; p.tubeAmpIntensity = 0.50f;
        p.clarityEnabled = true; p.clarityIntensity = 0.60f;
        p.bassBoostEnabled = true; p.bassBoostIntensity = 0.50f;
        p.spatialAudioActive = true; p.spatialAudioMode = music_spatial::kModeSurround3D;
        p.routeProfile = music_sfx::kRouteWiredHeadphones;
        fxFloat.setParameters(p); fxPcmFallback.setParameters(p);
        fxFloat.resetState(); fxPcmFallback.resetState();

        std::vector<float> midFloatA(n * 2), outFloat(n * 2), midFloatB(n * 2);
        std::vector<int16_t> outPcm16(n * 2);

        gTrackedAllocCount.store(0, std::memory_order_seq_cst);
        gTrackHeapAllocs.store(true, std::memory_order_seq_cst);
        spA.processPcm16ToFloat(in16.data(), midFloatA.data(), n, 2);
        fxFloat.processFloat(midFloatA.data(), outFloat.data(), n, 2);
        spB.processPcm16ToFloat(in16.data(), midFloatB.data(), n, 2);
        fxPcmFallback.processFloatToPcm16(midFloatB.data(), outPcm16.data(), n, 2);
        gTrackHeapAllocs.store(false, std::memory_order_seq_cst);
        assert(gTrackedAllocCount.load(std::memory_order_seq_cst) == 0);

        float maxDiff = 0.0f, pkF = 0.0f;
        for (int i = 0; i < n * 2; ++i) {
            assert(std::isfinite(outFloat[i]));
            pkF = std::max(pkF, std::fabs(outFloat[i]));
            const float fFrom16 = static_cast<float>(outPcm16[i]) / 32767.0f;
            maxDiff = std::max(maxDiff, std::fabs(outFloat[i] - fFrom16));
        }
        assert(pkF <= 0.97f && pkF > 0.10f);
        assert(maxDiff < 1.5e-4f);

        std::vector<float> badFxIn(512 * 2, 0.25f), badFxOut(512 * 2, 0.0f);
        badFxIn[8] = std::nanf(""); badFxIn[9] = std::numeric_limits<float>::infinity();
        fxFloat.processFloat(badFxIn.data(), badFxOut.data(), 512, 2);
        for (float v : badFxOut) assert(std::isfinite(v) && std::fabs(v) <= 0.98f);
        p.masterEnabled = false; fxFloat.setParameters(p); fxFloat.resetState();
        fxFloat.processFloat(badFxIn.data(), badFxOut.data(), 512, 2);
        assert(badFxOut[8] == 0.0f && badFxOut[9] == 0.0f);
        std::printf("[PASS] Test 9 (V3.1 Chained PCM16->Spatial[F32]->SFX[F32 & PCM16 Fallback] + NaN/Inf): Pk=%.4f | F32<->PCM16MaxDiff=%.6f | allocs=0\n",
                    pkF, maxDiff);
    }

    std::printf("\n=== V32 Host Desktop CPU & Allocation Benchmarks (All 5 Sound Effects Combined, 256-frame PCM16) ===\n");
    std::printf("NOTE: Host x86_64 desktop measurements only — NOT a substitute for real Android ARM device profiling.\n");
    std::printf("%-18s | %8s | %9s | %10s | %7s | %6s | %9s | %9s\n", "Configuration", "Time(ms)", "BlkDur(ms)", "Lat(us/blk)", "CPU(%)", "Allocs", "Pk(dBFS)", "4xTP(dBTP)");
    std::printf("--------------------------------------------------------------------------------------------------------------\n");
    struct BenchCfg { const char* name; int sr; int ch; int seconds; };
    const BenchCfg benchCfgs[] = {{"44.1 kHz Stereo", 44100, 2, 30}, {"48.0 kHz Stereo", 48000, 2, 60}, {"44.1 kHz Mono", 44100, 1, 30}, {"48.0 kHz Mono", 48000, 1, 30}};
    const int block = 256;
    for (const auto& bc : benchCfgs) {
        SoundEffectsDspEngine sfx; sfx.configure(bc.sr); sfx.setParameters(makeAllFiveOnParams(0.90f)); sfx.resetState();
        const int totalBlocks = (bc.sr * bc.seconds) / block;
        const double blockDurMs = (1000.0 * block) / bc.sr;
        std::vector<int16_t> in16(block * bc.ch), out16(block * 2);
        std::vector<float> lastFloat(block * 2);
        for (int i = 0; i < block; ++i) {
            const float t = static_cast<float>(i) / bc.sr;
            const float l = 0.65f * std::sin(kTwoPi * 70.0f * t) + 0.30f * std::sin(kTwoPi * 1100.0f * t);
            const float r = 0.65f * std::sin(kTwoPi * 70.0f * t) + 0.25f * std::sin(kTwoPi * 2600.0f * t);
            if (bc.ch == 2) { in16[i * 2] = static_cast<int16_t>(l * 30000.0f); in16[i * 2 + 1] = static_cast<int16_t>(r * 30000.0f); }
            else { in16[i] = static_cast<int16_t>(l * 30000.0f); }
        }
        gTrackedAllocCount.store(0, std::memory_order_seq_cst);
        gTrackHeapAllocs.store(true, std::memory_order_seq_cst);
        float maxSamplePeak = 0.0f, maxTruePeak = 0.0f;
        const auto t0 = std::chrono::steady_clock::now();
        for (int b = 0; b < totalBlocks; ++b) {
            sfx.processPcm16(in16.data(), out16.data(), block, bc.ch);
            if ((b & 63) == 63) {
                for (int k = 0; k < block * 2; ++k) lastFloat[k] = static_cast<float>(out16[k]) / 32768.0f;
                for (int f = 8; f < block - 4; ++f) maxSamplePeak = std::max(maxSamplePeak, std::max(std::fabs(lastFloat[f * 2]), std::fabs(lastFloat[f * 2 + 1])));
                maxTruePeak = std::max(maxTruePeak, TruePeakLimiter::measureStereoTruePeak4x(lastFloat.data(), block, 8));
            }
        }
        const auto t1 = std::chrono::steady_clock::now();
        gTrackHeapAllocs.store(false, std::memory_order_seq_cst);
        const uint64_t allocs = gTrackedAllocCount.load(std::memory_order_seq_cst);
        const double elapsedMs = std::chrono::duration<double, std::milli>(t1 - t0).count();
        assert(allocs == 0 && maxSamplePeak <= 0.967f && maxTruePeak <= 0.975f);
        std::printf("%-18s | %8.2f | %9.3f | %10.1f | %6.2f%% | %6llu | %9.2f | %9.2f\n",
                    bc.name, elapsedMs, blockDurMs, (elapsedMs * 1000.0) / totalBlocks, (elapsedMs / (bc.seconds * 1000.0)) * 100.0,
                    static_cast<unsigned long long>(allocs), toDb(maxSamplePeak), toDb(maxTruePeak));
    }
    std::printf("\n[PASS] ALL V32 SOUND EFFECTS NATIVE C++17 TESTS & BENCHMARKS PASSED!\n");
    std::fflush(stdout);
    return 0;
}
