// Host self-test for the V24 independent Spatial Audio DSP engine.
// Compiled and executed by scripts/verify_spatial_dsp_host.sh (no Android/NDK needed).
//
// Verifies that PCM samples really pass through the spatial DSP pipeline, that every
// control changes the corresponding DSP parameter, that mono/stereo sources are handled
// safely, that clipping is prevented and that parameter changes are click free.

#include <algorithm>
#include <chrono>
#include <cmath>
#include <cstdarg>
#include <cstdio>
#include <string>
#include <vector>

#include "spatial_dsp.h"

using offline_spatial::SpatialDsp;
using offline_spatial::SpatialParams;

namespace {

constexpr int kSr = 48000;
int gPassed = 0;
int gFailed = 0;

void report(const std::string &name, bool ok, const std::string &detail) {
    if (ok) {
        ++gPassed;
        std::printf("[PASS] %-28s %s\n", name.c_str(), detail.c_str());
    } else {
        ++gFailed;
        std::printf("[FAIL] %-28s %s\n", name.c_str(), detail.c_str());
    }
}

std::string fmt(const char *f, ...) {
    char buf[512];
    va_list args;
    va_start(args, f);
    vsnprintf(buf, sizeof(buf), f, args);
    va_end(args);
    return std::string(buf);
}

struct StereoBuffer {
    std::vector<float> l;
    std::vector<float> r;
    size_t size() const { return l.size(); }
};

StereoBuffer makeStereo(size_t frames) {
    StereoBuffer b;
    b.l.assign(frames, 0.f);
    b.r.assign(frames, 0.f);
    return b;
}

void addSine(StereoBuffer &b, float freq, float ampL, float ampR, float phase = 0.f) {
    for (size_t i = 0; i < b.size(); ++i) {
        float t = static_cast<float>(i) / static_cast<float>(kSr);
        float s = std::sin(2.f * 3.14159265f * freq * t + phase);
        b.l[i] += ampL * s;
        b.r[i] += ampR * s;
    }
}

double rms(const std::vector<float> &v, size_t from, size_t to) {
    double sum = 0.0;
    size_t n = 0;
    for (size_t i = from; i < to && i < v.size(); ++i) {
        sum += static_cast<double>(v[i]) * v[i];
        ++n;
    }
    return n == 0 ? 0.0 : std::sqrt(sum / static_cast<double>(n));
}

float peakAbs(const std::vector<float> &v) {
    float p = 0.f;
    for (float x : v) p = std::max(p, std::fabs(x));
    return p;
}

bool allFinite(const std::vector<float> &v) {
    for (float x : v) {
        if (!std::isfinite(x)) return false;
    }
    return true;
}

// Runs a stereo source through the engine in `chunk` frame blocks (like a real audio sink).
StereoBuffer runStereo(SpatialDsp &dsp, const StereoBuffer &in, int chunk = 1024) {
    StereoBuffer out = makeStereo(in.size());
    std::vector<float> inBlock(static_cast<size_t>(chunk) * 2);
    std::vector<float> outBlock(static_cast<size_t>(chunk) * 2);
    size_t pos = 0;
    while (pos < in.size()) {
        int n = static_cast<int>(std::min<size_t>(chunk, in.size() - pos));
        for (int i = 0; i < n; ++i) {
            inBlock[static_cast<size_t>(i) * 2] = in.l[pos + i];
            inBlock[static_cast<size_t>(i) * 2 + 1] = in.r[pos + i];
        }
        if (dsp.process(inBlock.data(), outBlock.data(), n)) {
            for (int i = 0; i < n; ++i) {
                out.l[pos + i] = outBlock[static_cast<size_t>(i) * 2];
                out.r[pos + i] = outBlock[static_cast<size_t>(i) * 2 + 1];
            }
        } else {
            for (int i = 0; i < n; ++i) {
                out.l[pos + i] = in.l[pos + i];
                out.r[pos + i] = in.r[pos + i];
            }
        }
        pos += static_cast<size_t>(n);
    }
    return out;
}

// Mono source (1 channel in -> 2 channels out).
StereoBuffer runMono(SpatialDsp &dsp, const std::vector<float> &in, int chunk = 1024) {
    StereoBuffer out = makeStereo(in.size());
    std::vector<float> inBlock(static_cast<size_t>(chunk));
    std::vector<float> outBlock(static_cast<size_t>(chunk) * 2);
    size_t pos = 0;
    while (pos < in.size()) {
        int n = static_cast<int>(std::min<size_t>(chunk, in.size() - pos));
        for (int i = 0; i < n; ++i) inBlock[static_cast<size_t>(i)] = in[pos + i];
        if (dsp.process(inBlock.data(), outBlock.data(), n)) {
            for (int i = 0; i < n; ++i) {
                out.l[pos + i] = outBlock[static_cast<size_t>(i) * 2];
                out.r[pos + i] = outBlock[static_cast<size_t>(i) * 2 + 1];
            }
        } else {
            for (int i = 0; i < n; ++i) {
                out.l[pos + i] = in[pos + i];
                out.r[pos + i] = in[pos + i];
            }
        }
        pos += static_cast<size_t>(n);
    }
    return out;
}

SpatialParams neutralEnabled() {
    SpatialParams p;
    p.enabled = true;
    p.intensity = 0.0f;
    p.stereoWidth = 0.5f;
    p.surroundDepth = 0.0f;
    p.bassEnhance = 0.0f;
    p.crossfeed = 0.0f;
    p.azimuthDeg = 0.0f;
    return p;
}

// Estimates lag (in samples) that maximises correlation of a[n] with b[n + lag].
int bestLag(const std::vector<float> &a, const std::vector<float> &b, size_t from, size_t to, int maxLag) {
    int best = 0;
    double bestVal = -1e30;
    for (int lag = -maxLag; lag <= maxLag; ++lag) {
        double acc = 0.0;
        for (size_t n = from; n < to; ++n) {
            long idx = static_cast<long>(n) + lag;
            if (idx < 0 || idx >= static_cast<long>(b.size())) continue;
            acc += static_cast<double>(a[n]) * b[static_cast<size_t>(idx)];
        }
        if (acc > bestVal) {
            bestVal = acc;
            best = lag;
        }
    }
    return best;
}

// ---------------------------------------------------------------------------

void testBypass() {
    SpatialDsp dsp;
    dsp.configure(kSr, 2);
    SpatialParams p;
    p.enabled = false;
    dsp.setParams(p);
    StereoBuffer in = makeStereo(4096);
    addSine(in, 440.f, 0.5f, 0.5f);
    std::vector<float> out(8192, -7.f);
    bool processed = dsp.process(in.l.data(), out.data(), 1);
    (void)processed;
    StereoBuffer o = runStereo(dsp, in);
    bool identical = true;
    for (size_t i = 0; i < in.size(); ++i) {
        if (o.l[i] != in.l[i] || o.r[i] != in.r[i]) identical = false;
    }
    report("bypass_when_disabled", identical && dsp.isBypassed(), "disabled engine returns the untouched input signal");
}

void testProcessingChangesSignal() {
    SpatialDsp dsp;
    dsp.configure(kSr, 2);
    SpatialParams p;
    p.enabled = true;
    p.intensity = 0.8f;
    p.stereoWidth = 0.7f;
    p.surroundDepth = 0.6f;
    p.bassEnhance = 0.4f;
    p.crossfeed = 0.3f;
    dsp.setParams(p);
    StereoBuffer in = makeStereo(kSr);
    addSine(in, 440.f, 0.4f, 0.35f, 0.3f);
    StereoBuffer o = runStereo(dsp, in);
    size_t from = kSr / 2;
    double inRms = rms(in.l, from, in.size());
    double outRms = rms(o.l, from, o.size());
    double diff = 0.0;
    for (size_t i = from; i < in.size(); ++i) diff += std::fabs(o.l[i] - in.l[i]);
    diff /= static_cast<double>(in.size() - from);
    bool levelOk = outRms > inRms * 0.5 && outRms < inRms * 1.8;
    report("processing_changes_signal", diff > 1e-3 && levelOk && allFinite(o.l) && allFinite(o.r),
           fmt("mean|out-in|=%.4f, rms in=%.3f out=%.3f", diff, inRms, outRms));
}

void testClipping() {
    SpatialDsp dsp;
    dsp.configure(kSr, 2);
    SpatialParams p;
    p.enabled = true;
    p.intensity = 1.f;
    p.stereoWidth = 1.f;
    p.surroundDepth = 1.f;
    p.bassEnhance = 1.f;
    p.crossfeed = 1.f;
    dsp.setParams(p);
    StereoBuffer in = makeStereo(kSr * 2);
    // Full-scale input (peak 0.98) with every control at maximum: the processed path must
    // never exceed 0 dBFS.
    addSine(in, 60.f, 0.49f, 0.49f);
    addSine(in, 997.f, 0.49f, -0.49f);
    StereoBuffer o = runStereo(dsp, in);
    float pk = std::max(peakAbs(o.l), peakAbs(o.r));
    report("clipping_prevention", pk <= 1.0001f && allFinite(o.l) && allFinite(o.r),
           fmt("full-scale input + every control at max -> output peak %.4f (limit 1.0)", pk));
}

void testStereoWidth() {
    auto measureSide = [](float width) {
        SpatialDsp dsp;
        dsp.configure(kSr, 2);
        SpatialParams p = neutralEnabled();
        p.stereoWidth = width;
        dsp.setParams(p);
        StereoBuffer in = makeStereo(kSr);
        addSine(in, 1000.f, 0.5f, -0.5f); // pure side signal
        StereoBuffer o = runStereo(dsp, in);
        std::vector<float> side(kSr);
        for (size_t i = 0; i < in.size(); ++i) side[i] = 0.5f * (o.l[i] - o.r[i]);
        return rms(side, kSr / 2, kSr);
    };
    double neutral = measureSide(0.5f);
    double wide = measureSide(1.0f);
    double narrow = measureSide(0.0f);
    bool ok = wide > neutral * 1.3 && narrow < neutral * 0.5;
    report("stereo_width_control", ok, fmt("side rms narrow=%.4f neutral=%.4f wide=%.4f", narrow, neutral, wide));
}

void testCrossfeed() {
    auto measureRight = [](float cf) {
        SpatialDsp dsp;
        dsp.configure(kSr, 2);
        SpatialParams p = neutralEnabled();
        p.crossfeed = cf;
        dsp.setParams(p);
        StereoBuffer in = makeStereo(kSr);
        addSine(in, 1000.f, 0.5f, 0.0f); // left channel only
        StereoBuffer o = runStereo(dsp, in);
        return rms(o.r, kSr / 2, kSr);
    };
    double off = measureRight(0.0f);
    double on = measureRight(1.0f);
    report("crossfeed_control", off < 1e-4 && on > 0.02, fmt("right-channel rms crossfeed off=%.6f on=%.4f", off, on));
}

void testBass() {
    auto measure = [](float bass, float freq) {
        SpatialDsp dsp;
        dsp.configure(kSr, 2);
        SpatialParams p = neutralEnabled();
        p.bassEnhance = bass;
        dsp.setParams(p);
        StereoBuffer in = makeStereo(kSr);
        addSine(in, freq, 0.3f, 0.3f);
        StereoBuffer o = runStereo(dsp, in);
        return rms(o.l, kSr / 2, kSr);
    };
    double lowOff = measure(0.f, 60.f);
    double lowOn = measure(1.f, 60.f);
    double highOff = measure(0.f, 4000.f);
    double highOn = measure(1.f, 4000.f);
    bool ok = lowOn > lowOff * 1.4 && std::fabs(highOn - highOff) < highOff * 0.1;
    report("bass_enhancement", ok,
           fmt("60Hz rms %.4f->%.4f (x%.2f), 4kHz rms %.4f->%.4f", lowOff, lowOn, lowOn / lowOff, highOff, highOn));
}

void testHrtfItd() {
    SpatialDsp dsp;
    dsp.configure(kSr, 2);
    SpatialParams p = neutralEnabled();
    p.intensity = 1.0f;
    dsp.setParams(p);
    StereoBuffer in = makeStereo(kSr * 2);
    // Broadband noise on the LEFT channel only: the right ear hears the left virtual
    // source through the contralateral (delayed, head-shadowed) HRTF path.
    unsigned state = 12345u;
    for (size_t i = 0; i < in.size(); ++i) {
        state = state * 1664525u + 1013904223u;
        in.l[i] = (static_cast<float>((state >> 8) & 0xFFFF) / 32768.0f - 1.0f) * 0.3f;
        in.r[i] = 0.f;
    }
    StereoBuffer o = runStereo(dsp, in);
    int lag = bestLag(o.l, o.r, kSr, kSr * 2 - 256, 64);
    // Expected Woodworth ITD for the 60 degree virtual source at 48 kHz: ~23 samples.
    report("hrtf_itd", lag >= 12 && lag <= 40, fmt("right ear lags left ear by %d samples (expected ~23 at 60 deg)", lag));
}

void testHrtfIldAzimuth() {
    auto measure = [](float azimuth) {
        SpatialDsp dsp;
        dsp.configure(kSr, 1);
        SpatialParams p;
        p.enabled = true;
        p.intensity = 0.5f;
        p.stereoWidth = 0.5f;
        p.surroundDepth = 0.f;
        p.bassEnhance = 0.f;
        p.crossfeed = 0.f;
        p.azimuthDeg = azimuth;
        dsp.setParams(p);
        std::vector<float> mono(kSr);
        for (int i = 0; i < kSr; ++i) {
            mono[static_cast<size_t>(i)] = 0.4f * std::sin(2.f * 3.14159265f * 500.f * static_cast<float>(i) / kSr);
        }
        StereoBuffer o = runMono(dsp, mono);
        return std::make_pair(rms(o.l, kSr / 2, kSr), rms(o.r, kSr / 2, kSr));
    };
    auto right = measure(90.f);
    auto left = measure(-90.f);
    bool ok = right.second > right.first * 1.3 && left.first > left.second * 1.3;
    report("hrtf_ild_azimuth", ok,
           fmt("azimuth +90: L=%.4f R=%.4f | azimuth -90: L=%.4f R=%.4f", right.first, right.second, left.first, left.second));
}

void testMonoSource() {
    SpatialDsp dsp;
    dsp.configure(kSr, 1);
    SpatialParams p;
    p.enabled = true;
    p.intensity = 0.7f;
    p.stereoWidth = 0.6f;
    p.surroundDepth = 0.5f;
    p.bassEnhance = 0.2f;
    p.crossfeed = 0.2f;
    dsp.setParams(p);
    std::vector<float> mono(kSr);
    unsigned state = 777u;
    for (int i = 0; i < kSr; ++i) {
        state = state * 1664525u + 1013904223u;
        mono[static_cast<size_t>(i)] = (static_cast<float>((state >> 8) & 0xFFFF) / 32768.0f - 1.0f) * 0.3f;
    }
    StereoBuffer o = runMono(dsp, mono);
    double side = 0.0;
    for (size_t i = kSr / 2; i < kSr; ++i) side += std::fabs(o.l[i] - o.r[i]);
    side /= static_cast<double>(kSr / 2);
    report("mono_source_safe", side > 0.01 && allFinite(o.l) && allFinite(o.r) && peakAbs(o.l) <= 1.0001f,
           fmt("mono input -> stereo output, mean|L-R|=%.4f, peak=%.3f", side, peakAbs(o.l)));

    // Disabled mono must be bit exact passthrough (engine bypassed).
    SpatialDsp dsp2;
    dsp2.configure(kSr, 1);
    SpatialParams off;
    off.enabled = false;
    dsp2.setParams(off);
    StereoBuffer o2 = runMono(dsp2, mono);
    bool same = true;
    for (int i = 0; i < kSr; ++i) {
        if (o2.l[static_cast<size_t>(i)] != mono[static_cast<size_t>(i)] || o2.r[static_cast<size_t>(i)] != mono[static_cast<size_t>(i)]) {
            same = false;
            break;
        }
    }
    report("mono_bypass_exact", same, "disabled engine leaves mono samples bit-exact");
}

void testSmoothing() {
    SpatialDsp dsp;
    dsp.configure(kSr, 2);
    SpatialParams p = neutralEnabled();
    p.intensity = 0.0f;
    p.bassEnhance = 0.0f;
    dsp.setParams(p);
    const int total = kSr * 2;
    StereoBuffer in = makeStereo(total);
    addSine(in, 1000.f, 0.4f, -0.4f);
    StereoBuffer o = makeStereo(total);
    std::vector<float> inBlock(2048), outBlock(4096);
    float maxDelta = 0.f;
    for (int pos = 0; pos < total; pos += 1024) {
        if (pos == kSr / 2) {
            // Jump every control to maximum in a single step mid-stream.
            p.intensity = 1.f;
            p.bassEnhance = 1.f;
            p.surroundDepth = 1.f;
            p.crossfeed = 1.f;
            p.stereoWidth = 1.f;
            p.azimuthDeg = 60.f;
            dsp.setParams(p);
        }
        int n = std::min(1024, total - pos);
        for (int i = 0; i < n; ++i) {
            inBlock[static_cast<size_t>(i) * 2] = in.l[pos + i];
            inBlock[static_cast<size_t>(i) * 2 + 1] = in.r[pos + i];
        }
        bool processed = dsp.process(inBlock.data(), outBlock.data(), n);
        for (int i = 0; i < n; ++i) {
            float l = processed ? outBlock[static_cast<size_t>(i) * 2] : inBlock[static_cast<size_t>(i) * 2];
            float r = processed ? outBlock[static_cast<size_t>(i) * 2 + 1] : inBlock[static_cast<size_t>(i) * 2 + 1];
            o.l[pos + i] = l;
            o.r[pos + i] = r;
            if (pos + i > 0) {
                maxDelta = std::max(maxDelta, std::fabs(l - o.l[pos + i - 1]));
                maxDelta = std::max(maxDelta, std::fabs(r - o.r[pos + i - 1]));
            }
        }
    }
    // Natural sample-to-sample step of a 1 kHz sine at 0.4 amplitude is ~0.052; a hard
    // parameter jump without smoothing produces a discontinuity far above that.
    report("parameter_smoothing", maxDelta < 0.25f, fmt("max sample-to-sample step during full parameter jump = %.4f", maxDelta));
}

void testEnableDisableLive() {
    SpatialDsp dsp;
    dsp.configure(kSr, 2);
    SpatialParams p;
    p.enabled = true;
    p.intensity = 0.8f;
    p.bassEnhance = 0.5f;
    dsp.setParams(p);
    StereoBuffer in = makeStereo(kSr);
    addSine(in, 440.f, 0.4f, 0.4f);
    runStereo(dsp, in);
    bool activeWhileEnabled = !dsp.isBypassed();

    p.enabled = false;
    dsp.setParams(p);
    runStereo(dsp, in); // > 15 ms ramp completes
    bool bypassedAfterDisable = dsp.isBypassed();

    p.enabled = true;
    dsp.setParams(p);
    runStereo(dsp, in);
    bool activeAgain = !dsp.isBypassed();
    report("enable_disable_live", activeWhileEnabled && bypassedAfterDisable && activeAgain,
           "enable -> active, disable -> ramps out and bypasses, re-enable -> active (no restart)");
}

void testReset() {
    SpatialDsp dsp;
    dsp.configure(kSr, 2);
    SpatialParams p;
    p.enabled = true;
    p.intensity = 0.8f;
    p.surroundDepth = 0.8f;
    dsp.setParams(p);
    StereoBuffer loud = makeStereo(kSr / 2);
    addSine(loud, 300.f, 0.8f, 0.8f);
    runStereo(dsp, loud);
    dsp.reset();
    StereoBuffer silence = makeStereo(kSr / 4);
    StereoBuffer o = runStereo(dsp, silence);
    float pk = std::max(peakAbs(o.l), peakAbs(o.r));
    report("reset_clears_state", pk < 1e-6f, fmt("output after reset on silence peak = %.8f", pk));
}

void testThroughput() {
    SpatialDsp dsp;
    dsp.configure(kSr, 2);
    SpatialParams p;
    p.enabled = true;
    p.intensity = 0.8f;
    p.stereoWidth = 0.7f;
    p.surroundDepth = 0.6f;
    p.bassEnhance = 0.4f;
    p.crossfeed = 0.3f;
    dsp.setParams(p);
    const int seconds = 20;
    StereoBuffer in = makeStereo(static_cast<size_t>(kSr) * seconds);
    addSine(in, 440.f, 0.4f, 0.35f);
    std::vector<float> inBlock(2048), outBlock(4096);
    auto t0 = std::chrono::steady_clock::now();
    long frames = 0;
    for (size_t pos = 0; pos + 1024 <= in.size(); pos += 1024) {
        for (int i = 0; i < 1024; ++i) {
            inBlock[static_cast<size_t>(i) * 2] = in.l[pos + i];
            inBlock[static_cast<size_t>(i) * 2 + 1] = in.r[pos + i];
        }
        dsp.process(inBlock.data(), outBlock.data(), 1024);
        frames += 1024;
    }
    auto t1 = std::chrono::steady_clock::now();
    double us = std::chrono::duration<double, std::micro>(t1 - t0).count();
    double usPerFrame = us / static_cast<double>(frames);
    double realtimeFactor = (static_cast<double>(frames) / kSr) / (us / 1e6);
    report("throughput_48k_stereo", realtimeFactor > 20.0,
           fmt("%.3f us/frame, %.0fx faster than real time on host CPU", usPerFrame, realtimeFactor));
}

void testSampleRates() {
    bool ok = true;
    std::string detail;
    for (int sr : {44100, 48000, 96000, 192000}) {
        SpatialDsp dsp;
        dsp.configure(sr, 2);
        SpatialParams p;
        p.enabled = true;
        p.intensity = 0.7f;
        p.bassEnhance = 0.5f;
        dsp.setParams(p);
        StereoBuffer in = makeStereo(static_cast<size_t>(sr) / 2);
        addSine(in, 440.f, 0.4f, 0.4f);
        StereoBuffer o = runStereo(dsp, in);
        double inRms = rms(in.l, sr / 4, in.size());
        double outRms = rms(o.l, sr / 4, o.size());
        bool thisOk = allFinite(o.l) && peakAbs(o.l) <= 1.0001f && outRms > inRms * 0.3;
        ok = ok && thisOk;
        detail += fmt("%d:%s ", sr, thisOk ? "ok" : "BAD");
    }
    report("sample_rates_no_resample", ok, detail + "(engine runs at the source rate)");
}

} // namespace

int main() {
    std::printf("Spatial DSP host self-test — %s\n", offline_spatial::engineVersion());
    testBypass();
    testProcessingChangesSignal();
    testClipping();
    testStereoWidth();
    testCrossfeed();
    testBass();
    testHrtfItd();
    testHrtfIldAzimuth();
    testMonoSource();
    testSmoothing();
    testEnableDisableLive();
    testReset();
    testSampleRates();
    testThroughput();
    std::printf("\n%d passed, %d failed\n", gPassed, gFailed);
    return gFailed == 0 ? 0 : 1;
}
