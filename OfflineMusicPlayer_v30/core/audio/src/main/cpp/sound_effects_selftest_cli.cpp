#include "sound_effects_dsp.h"
#include "spatial_audio_dsp.h"

#include <atomic>
#include <cassert>
#include <chrono>
#include <cmath>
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
    if (gTrackHeapAllocs.load(std::memory_order_relaxed)) {
        gTrackedAllocCount.fetch_add(1, std::memory_order_relaxed);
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

using namespace music_sfx;

static double goertzelMag(const std::vector<float>& stereo, int start, int count, float sr, float freqHz) {
    const double w = 2.0 * kPi * freqHz / sr;
    const double coeff = 2.0 * std::cos(w);
    double s0 = 0.0, s1 = 0.0, s2 = 0.0;
    for (int i = 0; i < count; ++i) {
        const double x = 0.5 * (stereo[(start + i) * 2] + stereo[(start + i) * 2 + 1]);
        s0 = x + coeff * s1 - s2;
        s2 = s1;
        s1 = s0;
    }
    const double p = s1 * s1 + s2 * s2 - coeff * s1 * s2;
    return std::sqrt(std::max(p, 1e-18)) / (count * 0.5);
}

static double toDb(double v) {
    return 20.0 * std::log10(std::max(v, 1e-9));
}

static double rmsStereo(const std::vector<float>& buf, int start, int end) {
    double sum = 0.0;
    int n = end - start;
    for (int i = start; i < end; ++i) {
        const double l = buf[i * 2], r = buf[i * 2 + 1];
        assert(std::isfinite(l) && std::isfinite(r));
        sum += 0.5 * (l * l + r * r);
    }
    return std::sqrt(sum / std::max(n, 1));
}

static double peakAbs(const std::vector<float>& buf) {
    double p = 0.0;
    for (float v : buf) {
        assert(std::isfinite(v));
        p = std::max(p, static_cast<double>(std::fabs(v)));
    }
    return p;
}

static double relDiffDb(const std::vector<float>& a, const std::vector<float>& b, int start, int end) {
    double diffSum = 0.0, refSum = 0.0;
    for (int i = start; i < end; ++i) {
        const double dl = a[i * 2] - b[i * 2];
        const double dr = a[i * 2 + 1] - b[i * 2 + 1];
        diffSum += 0.5 * (dl * dl + dr * dr);
        refSum += 0.5 * (b[i * 2] * b[i * 2] + b[i * 2 + 1] * b[i * 2 + 1]);
    }
    return toDb(std::sqrt(diffSum / std::max(refSum, 1e-18)));
}

static SoundEffectsParams makeAllEffectsOnParams(float level = 0.85f) {
    SoundEffectsParams p;
    p.masterEnabled = true;
    p.concertHallEnabled = true; p.concertHallIntensity = level; p.concertHallDecay = 0.75f; p.concertHallRoomSize = 0.78f; p.concertHallWetMix = 0.55f;
    p.studioRoomEnabled = true;  p.studioRoomIntensity = level;  p.studioRoomAmbience = 0.55f;
    p.largeRoomEnabled = true;   p.largeRoomIntensity = level;   p.largeRoomDimensions = 0.72f; p.largeRoomDecay = 0.65f;
    p.tubeAmpEnabled = true;     p.tubeAmpIntensity = level;     p.tubeAmpWarmth = 0.60f;
    p.clarityEnabled = true;     p.clarityIntensity = level;     p.clarityPresence = 0.65f;
    p.bassBoostEnabled = true;   p.bassBoostIntensity = level;   p.bassBoostDepth = 0.60f;
    p.virtualSurroundEnabled = true; p.virtualSurroundIntensity = level; p.virtualSurroundWidth = 0.75f;
    return p;
}

int main() {
    const int sr = 48000;
    std::printf("=== V30 Sound Effects Native C++17 Verification & Benchmark Suite ===\n");

    // TEST 1: Effect OFF vs ON & Bit-Exact Bypass
    {
        const int frames = 8192;
        std::vector<float> dry(frames * 2), outOff(frames * 2), outOn(frames * 2);
        for (int i = 0; i < frames; ++i) {
            const float t = static_cast<float>(i) / sr;
            dry[i * 2]     = 0.30f * std::sin(kTwoPi * 100.0f * t) + 0.25f * std::sin(kTwoPi * 1200.0f * t);
            dry[i * 2 + 1] = 0.30f * std::sin(kTwoPi * 100.0f * t) + 0.15f * std::sin(kTwoPi * 2400.0f * t);
        }
        SoundEffectsDspEngine sfx;
        sfx.configure(sr);
        SoundEffectsParams p;
        p.masterEnabled = false;
        p.concertHallEnabled = true;
        sfx.setParameters(p);
        sfx.resetState();
        sfx.processFloat(dry.data(), outOff.data(), frames, 2);
        assert(relDiffDb(outOff, dry, 0, frames) < -170.0);

        p.masterEnabled = true;
        sfx.setParameters(p);
        sfx.resetState();
        sfx.processFloat(dry.data(), outOn.data(), frames, 2);
        const double dDb = relDiffDb(outOn, dry, 2048, frames);
        assert(dDb > -18.0);
        std::printf("[PASS] Test 1 (Bypass vs ON): Bypass diff=%.2f dB (bit-exact) | Concert Hall ON diff=%.2f dB\n",
                    relDiffDb(outOff, dry, 0, frames), dDb);
    }

    // TEST 2: Concert Hall — Actual Reverb Tail Generation
    {
        const int frames = 48000;
        std::vector<float> burst(frames * 2, 0.0f), outShort(frames * 2), outLong(frames * 2);
        for (int i = 0; i < 2400; ++i) {
            const float env = std::sin(kPi * i / 2400.0f);
            const float s = env * 0.45f * (std::sin(kTwoPi * 440.0f * i / sr) + 0.6f * std::sin(kTwoPi * 880.0f * i / sr));
            burst[i * 2] = s;
            burst[i * 2 + 1] = s * 0.85f;
        }
        SoundEffectsDspEngine sfx;
        sfx.configure(sr);
        SoundEffectsParams p;
        p.masterEnabled = true;
        p.concertHallEnabled = true;
        p.concertHallIntensity = 0.85f;
        p.concertHallRoomSize = 0.80f;
        p.concertHallWetMix = 0.65f;
        p.concertHallDecay = 0.15f;
        sfx.setParameters(p);
        sfx.resetState();
        sfx.processFloat(burst.data(), outShort.data(), frames, 2);

        p.concertHallDecay = 0.90f;
        sfx.setParameters(p);
        sfx.resetState();
        sfx.processFloat(burst.data(), outLong.data(), frames, 2);

        const double drySilenceRms = rmsStereo(burst, 9600, 33600);
        const double shortTailDb = toDb(rmsStereo(outShort, 9600, 33600));
        const double longTailDb = toDb(rmsStereo(outLong, 9600, 33600));
        assert(drySilenceRms == 0.0);
        assert(shortTailDb > -55.0);
        assert(longTailDb > shortTailDb + 4.0);
        std::printf("[PASS] Test 2 (Concert Hall Reverb Tail): Decay15%%=%.2f dB | Decay90%%=%.2f dB (+%.2f dB)\n",
                    shortTailDb, longTailDb, longTailDb - shortTailDb);
    }

    // TEST 3: Tube Amp — Harmonic Saturation (2nd & 3rd Harmonics + Zero DC Offset)
    {
        const int frames = 16384;
        std::vector<float> sine(frames * 2), outTube(frames * 2);
        for (int i = 0; i < frames; ++i) {
            const float s = 0.45f * std::sin(kTwoPi * 1000.0f * i / sr);
            sine[i * 2] = s;
            sine[i * 2 + 1] = s;
        }
        SoundEffectsDspEngine sfx;
        sfx.configure(sr);
        SoundEffectsParams p;
        p.masterEnabled = true;
        p.tubeAmpEnabled = true;
        p.tubeAmpIntensity = 0.85f;
        p.tubeAmpWarmth = 0.65f;
        sfx.setParameters(p);
        sfx.resetState();
        sfx.processFloat(sine.data(), outTube.data(), frames, 2);

        const int n = frames - 4096;
        const double f1Dry = goertzelMag(sine, 4096, n, sr, 1000.0f);
        const double f2Dry = goertzelMag(sine, 4096, n, sr, 2000.0f);
        const double f3Dry = goertzelMag(sine, 4096, n, sr, 3000.0f);
        const double f1Tube = goertzelMag(outTube, 4096, n, sr, 1000.0f);
        const double f2Tube = goertzelMag(outTube, 4096, n, sr, 2000.0f);
        const double f3Tube = goertzelMag(outTube, 4096, n, sr, 3000.0f);

        double dcSum = 0.0;
        for (int i = 4096; i < frames; ++i) dcSum += outTube[i * 2];
        const double dcOffset = std::fabs(dcSum / n);

        assert(f2Tube > f2Dry * 20.0);
        assert(f3Tube > f3Dry * 20.0);
        assert(dcOffset < 0.005);
        std::printf("[PASS] Test 3 (Tube Amp Harmonics @ 1kHz): Dry 2nd/3rd=%.1f/%.1f dB -> Tube 2nd=%.1f dB, 3rd=%.1f dB (DC=%.5f)\n",
                    toDb(f2Dry / f1Dry), toDb(f3Dry / f1Dry), toDb(f2Tube / f1Tube), toDb(f3Tube / f1Tube), dcOffset);
    }

    // TEST 4: Bass Boost — Controlled Low-Frequency Shelf & Anti-Mud Dip
    {
        const int frames = 16384;
        std::vector<float> multi(frames * 2), outBass(frames * 2);
        for (int i = 0; i < frames; ++i) {
            const float t = static_cast<float>(i) / sr;
            const float s = 0.25f * std::sin(kTwoPi * 65.0f * t) +
                            0.20f * std::sin(kTwoPi * 260.0f * t) +
                            0.20f * std::sin(kTwoPi * 1500.0f * t);
            multi[i * 2] = s;
            multi[i * 2 + 1] = s;
        }
        SoundEffectsDspEngine sfx;
        sfx.configure(sr);
        SoundEffectsParams p;
        p.masterEnabled = true;
        p.bassBoostEnabled = true;
        p.bassBoostIntensity = 0.85f;
        p.bassBoostDepth = 0.70f;
        sfx.setParameters(p);
        sfx.resetState();
        sfx.processFloat(multi.data(), outBass.data(), frames, 2);

        const int n = frames - 4096;
        const double gain65 = toDb(goertzelMag(outBass, 4096, n, sr, 65.0f) / goertzelMag(multi, 4096, n, sr, 65.0f));
        const double gain260 = toDb(goertzelMag(outBass, 4096, n, sr, 260.0f) / goertzelMag(multi, 4096, n, sr, 260.0f));
        const double gain1500 = toDb(goertzelMag(outBass, 4096, n, sr, 1500.0f) / goertzelMag(multi, 4096, n, sr, 1500.0f));

        assert(gain65 > gain1500 + 4.0);
        assert(gain260 < gain1500);
        std::printf("[PASS] Test 4 (Bass Boost): 65Hz=%+.2f dB | 260Hz(anti-mud)=%+.2f dB | 1.5kHz=%+.2f dB\n",
                    gain65, gain260, gain1500);
    }

    // TEST 5: Clarity — Controlled Vocal Presence & Anti-Harshness Guard
    {
        const int frames = 16384;
        std::vector<float> vocal(frames * 2), outClarity(frames * 2);
        for (int i = 0; i < frames; ++i) {
            const float t = static_cast<float>(i) / sr;
            const float s = 0.25f * std::sin(kTwoPi * 300.0f * t) +
                            0.20f * std::sin(kTwoPi * 2800.0f * t) +
                            0.12f * std::sin(kTwoPi * 6200.0f * t);
            vocal[i * 2] = s;
            vocal[i * 2 + 1] = s;
        }
        SoundEffectsDspEngine sfx;
        sfx.configure(sr);
        SoundEffectsParams p;
        p.masterEnabled = true;
        p.clarityEnabled = true;
        p.clarityIntensity = 0.80f;
        p.clarityPresence = 0.75f;
        sfx.setParameters(p);
        sfx.resetState();
        sfx.processFloat(vocal.data(), outClarity.data(), frames, 2);

        const int n = frames - 4096;
        const double g300 = toDb(goertzelMag(outClarity, 4096, n, sr, 300.0f) / goertzelMag(vocal, 4096, n, sr, 300.0f));
        const double g2800 = toDb(goertzelMag(outClarity, 4096, n, sr, 2800.0f) / goertzelMag(vocal, 4096, n, sr, 2800.0f));
        const double g6200 = toDb(goertzelMag(outClarity, 4096, n, sr, 6200.0f) / goertzelMag(vocal, 4096, n, sr, 6200.0f));

        assert(g2800 > g300 + 2.0 && g2800 < 5.5);
        assert(g6200 > g300 + 1.0 && g6200 < 4.5);
        std::printf("[PASS] Test 5 (Clarity): 300Hz=%+.2f dB | 2.8kHz=%+.2f dB | 6.2kHz=%+.2f dB\n",
                    g300, g2800, g6200);
    }

    // TEST 6: Virtual Surround (Stereo Headphones) — Width + Mono Compatibility
    {
        const int frames = 16384;
        std::vector<float> dry(frames * 2), outVs(frames * 2);
        for (int i = 0; i < frames; ++i) {
            const float t = static_cast<float>(i) / sr;
            const float mid = 0.25f * std::sin(kTwoPi * 440.0f * t) + 0.20f * std::sin(kTwoPi * 90.0f * t);
            const float gL = 0.16f * std::sin(kTwoPi * 740.0f * t);
            const float gR = 0.16f * std::sin(kTwoPi * 1120.0f * t);
            dry[i * 2] = mid + gL * 0.85f + gR * 0.20f;
            dry[i * 2 + 1] = mid + gL * 0.20f + gR * 0.85f;
        }
        SoundEffectsDspEngine sfx;
        sfx.configure(sr);
        SoundEffectsParams p;
        p.masterEnabled = true;
        p.virtualSurroundEnabled = true;
        p.virtualSurroundIntensity = 0.85f;
        p.virtualSurroundWidth = 0.85f;
        sfx.setParameters(p);
        sfx.resetState();
        sfx.processFloat(dry.data(), outVs.data(), frames, 2);

        double dryMid2 = 0, drySide2 = 0, vsMid2 = 0, vsSide2 = 0;
        for (int i = 4096; i < frames; ++i) {
            double dm = 0.5 * (dry[i * 2] + dry[i * 2 + 1]);
            double ds = 0.5 * (dry[i * 2] - dry[i * 2 + 1]);
            double vm = 0.5 * (outVs[i * 2] + outVs[i * 2 + 1]);
            double vs = 0.5 * (outVs[i * 2] - outVs[i * 2 + 1]);
            dryMid2 += dm * dm; drySide2 += ds * ds;
            vsMid2 += vm * vm; vsSide2 += vs * vs;
        }
        const double drySM = std::sqrt(drySide2 / dryMid2);
        const double vsSM = std::sqrt(vsSide2 / vsMid2);
        const double monoRetDb = toDb(std::sqrt(vsMid2 / dryMid2));
        assert(vsSM > drySM * 1.45);
        assert(std::fabs(monoRetDb) < 1.0);
        std::printf("[PASS] Test 6 (Virtual Surround): Side/Mid %.3f -> %.3f | MonoSum Retention=%+.2f dB\n",
                    drySM, vsSM, monoRetDb);
    }

    // TEST 7: Studio Room vs Large Room vs Concert Hall — Distinct Acoustics
    {
        const int frames = 32768;
        std::vector<float> burst(frames * 2, 0.0f), outStudio(frames * 2), outLarge(frames * 2), outHall(frames * 2);
        for (int i = 0; i < 2048; ++i) {
            const float env = std::sin(kPi * i / 2048.0f);
            const float s = env * 0.45f * std::sin(kTwoPi * 600.0f * i / sr);
            burst[i * 2] = s;
            burst[i * 2 + 1] = s;
        }
        auto runRoom = [&](bool ch, bool st, bool lg, std::vector<float>& dst) {
            SoundEffectsDspEngine sfx;
            sfx.configure(sr);
            SoundEffectsParams p;
            p.masterEnabled = true;
            p.concertHallEnabled = ch; p.concertHallIntensity = 0.75f; p.concertHallDecay = 0.75f; p.concertHallWetMix = 0.55f;
            p.studioRoomEnabled = st; p.studioRoomIntensity = 0.75f; p.studioRoomAmbience = 0.60f;
            p.largeRoomEnabled = lg; p.largeRoomIntensity = 0.75f; p.largeRoomDimensions = 0.75f; p.largeRoomDecay = 0.65f;
            sfx.setParameters(p);
            sfx.resetState();
            sfx.processFloat(burst.data(), dst.data(), frames, 2);
        };
        runRoom(false, true, false, outStudio);
        runRoom(false, false, true, outLarge);
        runRoom(true, false, false, outHall);

        const double studioLateDb = toDb(rmsStereo(outStudio, 8640, 26400));
        const double largeLateDb = toDb(rmsStereo(outLarge, 8640, 26400));
        const double hallLateDb = toDb(rmsStereo(outHall, 8640, 26400));
        assert(studioLateDb < largeLateDb && largeLateDb < hallLateDb);
        std::printf("[PASS] Test 7 (Acoustic Differentiation): Studio=%.2f dB < Large=%.2f dB < ConcertHall=%.2f dB\n",
                    studioLateDb, largeLateDb, hallLateDb);
    }

    // TEST 8: 4x Oversampled Inter-Sample True-Peak Detection & Limiting @ 44.1 & 48 kHz
    for (int testSr : {44100, 48000}) {
        const int frames = 4096;
        std::vector<float> ispInput(frames * 2), ispOut(frames * 2);
        for (int i = 0; i < frames; ++i) {
            const float s = 1.25f * std::sin(0.5f * kPi * static_cast<float>(i) + 0.25f * kPi);
            ispInput[i * 2] = s;
            ispInput[i * 2 + 1] = -s;
        }
        const float inSamplePeak = static_cast<float>(peakAbs(ispInput));
        const float inTruePeak = TruePeakLimiter::measureStereoTruePeak4x(ispInput.data(), frames, 64);

        TruePeakLimiter limiter;
        limiter.configure(static_cast<float>(testSr));
        for (int i = 0; i < frames; ++i) {
            limiter.processStereoSample(ispInput[i * 2], ispInput[i * 2 + 1], ispOut[i * 2], ispOut[i * 2 + 1]);
        }
        const float outSamplePeak = static_cast<float>(peakAbs(ispOut));
        const float outTruePeak = TruePeakLimiter::measureStereoTruePeak4x(ispOut.data(), frames, 256);

        assert(inSamplePeak < 0.90f);
        assert(inTruePeak > 1.20f);
        assert(outTruePeak <= 0.972f);
        assert(outSamplePeak <= 0.967f);
        std::printf("[PASS] Test 8 (4x True-Peak ISP Limiter @ %d Hz): In Sample=%.4f (%.2f dBFS) / In 4xTP=%.4f (%+.2f dBTP) -> Out 4xTP=%.4f (%.2f dBTP)\n",
                    testSr, inSamplePeak, toDb(inSamplePeak), inTruePeak, toDb(inTruePeak), outTruePeak, toDb(outTruePeak));
    }

    // TEST 9: Zero Dynamic Heap Allocations in Real-Time Audio Path (Varying Block Sizes)
    {
        SoundEffectsDspEngine sfx;
        sfx.configure(48000);
        sfx.setParameters(makeAllEffectsOnParams(0.95f));
        sfx.resetState();

        const int maxBlock = 8192;
        std::vector<float> fIn(maxBlock * 2, 0.35f), fOut(maxBlock * 2, 0.0f);
        std::vector<int16_t> sIn(maxBlock * 2, 14000), sOut(maxBlock * 2, 0);
        const int blockSizes[] = {64, 137, 256, 512, 777, 1024, 2048, 4096, 8192, 128, 333};

        gTrackedAllocCount.store(0, std::memory_order_seq_cst);
        gTrackHeapAllocs.store(true, std::memory_order_seq_cst);

        for (int bs : blockSizes) {
            sfx.processFloat(fIn.data(), fOut.data(), bs, 2);
            sfx.processFloat(fIn.data(), fOut.data(), bs, 1);
            sfx.processPcm16(sIn.data(), sOut.data(), bs, 2);
            sfx.processPcm16(sIn.data(), sOut.data(), bs, 1);
        }

        gTrackHeapAllocs.store(false, std::memory_order_seq_cst);
        const uint64_t allocs = gTrackedAllocCount.load(std::memory_order_seq_cst);
        assert(allocs == 0);
        std::printf("[PASS] Test 9 (Zero-Alloc RT Path across 11 block sizes 64..8192, Float+PCM16, Mono+Stereo): heapAllocs=%llu\n",
                    static_cast<unsigned long long>(allocs));
    }

    // TEST 10: All 7 Combined + Live Toggle + Clipping + Chained Spatial Audio Compatibility
    {
        const int frames = 16384;
        std::vector<float> dry(frames * 2), afterSpatial(frames * 2), afterChain(frames * 2);
        for (int i = 0; i < frames; ++i) {
            const float t = static_cast<float>(i) / sr;
            dry[i * 2]     = 0.72f * std::sin(kTwoPi * 75.0f * t) + 0.32f * std::sin(kTwoPi * 1100.0f * t) + 0.18f * std::sin(kTwoPi * 3500.0f * t);
            dry[i * 2 + 1] = 0.72f * std::sin(kTwoPi * 75.0f * t) + 0.25f * std::sin(kTwoPi * 880.0f * t) + 0.16f * std::sin(kTwoPi * 3500.0f * t);
        }

        music_spatial::SpatialAudioDspEngine spatial;
        spatial.configure(sr);
        spatial.setParameters(true, music_spatial::kModeImmersiveCinema, 0.85f, 0.74f, 0.78f, 0.12f, 0.76f, 0.62f, 0.72f, 0.28f, music_spatial::kRouteWiredHeadphones);
        spatial.resetState();

        SoundEffectsDspEngine sfx;
        sfx.configure(sr);
        SoundEffectsParams p = makeAllEffectsOnParams(0.90f);
        p.spatialAudioActive = true;
        p.spatialAudioMode = music_spatial::kModeImmersiveCinema;
        sfx.setParameters(p);
        sfx.resetState();

        for (int off = 0; off < frames; off += 256) {
            const int n = std::min(256, frames - off);
            if (off == 4096) { p.abBypassDry = true; sfx.setParameters(p); }
            if (off == 8192) { p.abBypassDry = false; sfx.setParameters(p); }
            spatial.processFloat(dry.data() + off * 2, afterSpatial.data() + off * 2, n, 2);
            sfx.processFloat(afterSpatial.data() + off * 2, afterChain.data() + off * 2, n, 2);
        }

        const float chainSamplePeak = static_cast<float>(peakAbs(afterChain));
        const float chainTruePeak = TruePeakLimiter::measureStereoTruePeak4x(afterChain.data(), frames, 8448);
        assert(chainSamplePeak <= 0.967f);
        assert(chainTruePeak <= 0.972f);
        std::printf("[PASS] Test 10 (Chained Spatial Cinema + All 7 SFX + Live A/B Toggle): SamplePeak=%.4f | 4xTruePeak=%.4f (%.2f dBTP)\n",
                    chainSamplePeak, chainTruePeak, toDb(chainTruePeak));
    }

    // TEST 11: 60-Second Long-Duration Stability & Complete 4-Configuration Benchmarks
    std::printf("\n=== V30 Host Desktop CPU & Allocation Benchmarks (Complete Combined 7-Effect Chain, 256-frame blocks) ===\n");
    std::printf("NOTE: Host x86_64 desktop measurements only — NOT a substitute for real Android ARM device profiling.\n");
    std::printf("%-18s | %8s | %9s | %10s | %7s | %6s | %9s | %9s\n",
                "Configuration", "Time(ms)", "BlkDur(ms)", "Lat(us/blk)", "CPU(%)", "Allocs", "Pk(dBFS)", "4xTP(dBTP)");
    std::printf("--------------------------------------------------------------------------------------------------------------\n");

    struct BenchCfg { const char* name; int sr; int ch; int seconds; };
    const BenchCfg benchCfgs[] = {
        {"44.1 kHz Stereo", 44100, 2, 30},
        {"48.0 kHz Stereo", 48000, 2, 60},
        {"44.1 kHz Mono",   44100, 1, 30},
        {"48.0 kHz Mono",   48000, 1, 30},
    };

    const int block = 256;
    for (const auto& bc : benchCfgs) {
        SoundEffectsDspEngine sfx;
        sfx.configure(bc.sr);
        sfx.setParameters(makeAllEffectsOnParams(0.90f));
        sfx.resetState();

        const int totalBlocks = (bc.sr * bc.seconds) / block;
        const double blockDurMs = (1000.0 * block) / bc.sr;
        std::vector<int16_t> in16(block * bc.ch), out16(block * 2);
        std::vector<float> lastFloat(block * 2);
        for (int i = 0; i < block; ++i) {
            const float t = static_cast<float>(i) / bc.sr;
            const float l = 0.65f * std::sin(kTwoPi * 70.0f * t) + 0.30f * std::sin(kTwoPi * 1100.0f * t);
            const float r = 0.65f * std::sin(kTwoPi * 70.0f * t) + 0.25f * std::sin(kTwoPi * 2600.0f * t);
            if (bc.ch == 2) {
                in16[i * 2] = static_cast<int16_t>(l * 30000.0f);
                in16[i * 2 + 1] = static_cast<int16_t>(r * 30000.0f);
            } else {
                in16[i] = static_cast<int16_t>(l * 30000.0f);
            }
        }

        gTrackedAllocCount.store(0, std::memory_order_seq_cst);
        gTrackHeapAllocs.store(true, std::memory_order_seq_cst);

        float maxSamplePeak = 0.0f;
        float maxTruePeak = 0.0f;
        const auto t0 = std::chrono::steady_clock::now();
        for (int b = 0; b < totalBlocks; ++b) {
            sfx.processPcm16(in16.data(), out16.data(), block, bc.ch);
            if ((b & 63) == 63) {
                for (int k = 0; k < block * 2; ++k) {
                    lastFloat[k] = static_cast<float>(out16[k]) / 32768.0f;
                }
                for (int f = 8; f < block - 4; ++f) {
                    maxSamplePeak = std::max(maxSamplePeak, std::max(std::fabs(lastFloat[f * 2]), std::fabs(lastFloat[f * 2 + 1])));
                }
                const float tp = TruePeakLimiter::measureStereoTruePeak4x(lastFloat.data(), block, 8);
                maxTruePeak = std::max(maxTruePeak, tp);
            }
        }
        const auto t1 = std::chrono::steady_clock::now();

        gTrackHeapAllocs.store(false, std::memory_order_seq_cst);
        const uint64_t allocs = gTrackedAllocCount.load(std::memory_order_seq_cst);

        const double elapsedMs = std::chrono::duration<double, std::milli>(t1 - t0).count();
        const double usPerBlock = (elapsedMs * 1000.0) / totalBlocks;
        const double cpuPct = (elapsedMs / (bc.seconds * 1000.0)) * 100.0;

        assert(allocs == 0);
        assert(maxSamplePeak <= 0.967f);
        assert(maxTruePeak <= 0.975f);

        std::printf("%-18s | %8.2f | %9.3f | %10.1f | %6.2f%% | %6llu | %9.2f | %9.2f\n",
                    bc.name, elapsedMs, blockDurMs, usPerBlock, cpuPct,
                    static_cast<unsigned long long>(allocs), toDb(maxSamplePeak), toDb(maxTruePeak));
    }

    std::printf("\n[PASS] ALL V30 SOUND EFFECTS NATIVE C++17 TESTS & BENCHMARKS PASSED!\n");
    std::fflush(stdout);
    return 0;
}
