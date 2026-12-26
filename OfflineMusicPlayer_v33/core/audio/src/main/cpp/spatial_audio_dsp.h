#pragma once

#include <algorithm>
#include <atomic>
#include <cmath>
#include <cstdint>
#include <cstring>
#include <vector>
#include "binaural_upols_fft.h"

namespace music_spatial {

constexpr float kPi = 3.14159265358979323846f;
constexpr float kTwoPi = 6.28318530717958647692f;

// Independent Spatial Audio DSP Mode IDs (must match Kotlin SpatialAudioMode.modeId 1:1)
constexpr int kModeWideStereo      = 0;
constexpr int kModeSurround3D      = 1;
constexpr int kModeImmersiveCinema = 2;
constexpr int kModeDeepSpace       = 3;

// Output Route Profile IDs (must match Kotlin SpatialOutputRoute.profileId 1:1)
constexpr int kRouteWiredHeadphones     = 0; // 28 Hz HPF, full binaural HRTF, -0.3 dBTP ceiling
constexpr int kRouteBluetoothHeadphones = 1; // 28 Hz HPF, binaural HRTF (0.94x), -0.7 dBTP codec headroom
constexpr int kRouteBuiltInSpeaker      = 2; // 58 Hz driver-protection HPF, 115 Hz shelf (4.2 dB max), crossfeed OFF
constexpr int kRouteBluetoothSpeaker    = 3; // 42 Hz sub-bass HPF, 85/68 Hz shelf, crossfeed OFF
constexpr int kRouteUnknownSystem       = 4; // 35 Hz neutral HPF, balanced spatial cues, -0.5 dBTP ceiling

// Canonical initial defaults matching Kotlin SpatialAudioConfig.DEFAULT (Natural preset on Wide Stereo)
constexpr float kDefaultSpatialIntensity  = 0.45f;
constexpr float kDefaultStereoWidth       = 0.48f;
constexpr float kDefaultSurroundDepth     = 0.25f;
constexpr float kDefaultFrontRearPosition = 0.40f;
constexpr float kDefaultRoomSize          = 0.25f;
constexpr float kDefaultEarlyReflection   = 0.20f;
constexpr float kDefaultBassEnhancement   = 0.20f;
constexpr float kDefaultCrossfeed         = 0.32f;

struct SpatialParams {
    bool enabled = false;
    int mode = kModeWideStereo;
    float spatialIntensity = kDefaultSpatialIntensity;
    float stereoWidth = kDefaultStereoWidth;
    float surroundDepth = kDefaultSurroundDepth;
    float frontRearPosition = kDefaultFrontRearPosition;
    float roomSize = kDefaultRoomSize;
    float earlyReflection = kDefaultEarlyReflection;
    float bassEnhancement = kDefaultBassEnhancement;
    float crossfeed = kDefaultCrossfeed;
    int routeProfile = kRouteUnknownSystem;
};

struct SignalAnalysis {
    float correlation = 0.75f;      // -1.0 .. +1.0 smooth L/R correlation
    float sideRatio = 0.25f;        // 0.0 .. 1.0  Side / (Mid + Side)
    float dualMonoFactor = 0.0f;    // 0.0 (stereo) .. 1.0 (mono / dual-mono)
    float transientActivity = 0.0f; // 0.0 (sustained) .. 1.0 (strong transient)
    float lowBandRatio = 0.33f;     // Low (<200 Hz) energy share
    float midBandRatio = 0.34f;     // Vocal Mid (200-3.2k) energy share
    float highBandRatio = 0.33f;    // High (>3.2k) energy share
    float compressionFactor = 0.0f; // 0.0 (high dynamic range) .. 1.0 (brickwall compressed)
};

inline float clampf(float v, float lo, float hi) {
    return (v < lo) ? lo : ((v > hi) ? hi : v);
}

inline float sanitizeSample(float s) {
    if (!std::isfinite(s)) return 0.0f;
    if (std::fabs(s) < 1e-24f) return 0.0f;
    return s;
}

struct Biquad {
    float b0 = 1.0f, b1 = 0.0f, b2 = 0.0f;
    float a1 = 0.0f, a2 = 0.0f;
    float z1 = 0.0f, z2 = 0.0f;

    void reset() { z1 = 0.0f; z2 = 0.0f; }

    void setBypass() {
        b0 = 1.0f; b1 = 0.0f; b2 = 0.0f; a1 = 0.0f; a2 = 0.0f;
    }

    inline float process(float x) {
        const float y = b0 * x + z1;
        z1 = sanitizeSample(b1 * x - a1 * y + z2);
        z2 = sanitizeSample(b2 * x - a2 * y);
        return y;
    }

    void setLowShelf(float sampleRate, float freqHz, float gainDb, float q = 0.72f) {
        if (std::fabs(gainDb) < 0.01f) { setBypass(); return; }
        const float sr = std::max(sampleRate, 8000.0f);
        const float fc = clampf(freqHz, 20.0f, sr * 0.45f);
        const float A = std::pow(10.0f, gainDb / 40.0f);
        const float w0 = kTwoPi * fc / sr;
        const float cosW0 = std::cos(w0);
        const float sinW0 = std::sin(w0);
        const float alpha = sinW0 / (2.0f * std::max(q, 0.25f));
        const float twoSqrtAAlpha = 2.0f * std::sqrt(A) * alpha;

        const float a0 = (A + 1.0f) + (A - 1.0f) * cosW0 + twoSqrtAAlpha;
        b0 = (A * ((A + 1.0f) - (A - 1.0f) * cosW0 + twoSqrtAAlpha)) / a0;
        b1 = (2.0f * A * ((A - 1.0f) - (A + 1.0f) * cosW0)) / a0;
        b2 = (A * ((A + 1.0f) - (A - 1.0f) * cosW0 - twoSqrtAAlpha)) / a0;
        a1 = (-2.0f * ((A - 1.0f) + (A + 1.0f) * cosW0)) / a0;
        a2 = ((A + 1.0f) + (A - 1.0f) * cosW0 - twoSqrtAAlpha) / a0;
    }

    void setHighShelf(float sampleRate, float freqHz, float gainDb, float q = 0.7071f) {
        if (std::fabs(gainDb) < 0.01f) { setBypass(); return; }
        const float sr = std::max(sampleRate, 8000.0f);
        const float fc = clampf(freqHz, 800.0f, sr * 0.45f);
        const float A = std::pow(10.0f, gainDb / 40.0f);
        const float w0 = kTwoPi * fc / sr;
        const float cosW0 = std::cos(w0);
        const float sinW0 = std::sin(w0);
        const float alpha = sinW0 / (2.0f * std::max(q, 0.25f));
        const float twoSqrtAAlpha = 2.0f * std::sqrt(A) * alpha;

        const float a0 = (A + 1.0f) - (A - 1.0f) * cosW0 + twoSqrtAAlpha;
        b0 = (A * ((A + 1.0f) + (A - 1.0f) * cosW0 + twoSqrtAAlpha)) / a0;
        b1 = (-2.0f * A * ((A - 1.0f) + (A + 1.0f) * cosW0)) / a0;
        b2 = (A * ((A + 1.0f) + (A - 1.0f) * cosW0 - twoSqrtAAlpha)) / a0;
        a1 = (2.0f * ((A - 1.0f) - (A + 1.0f) * cosW0)) / a0;
        a2 = ((A + 1.0f) - (A - 1.0f) * cosW0 - twoSqrtAAlpha) / a0;
    }

    void setHighPass(float sampleRate, float freqHz, float q = 0.7071f) {
        const float sr = std::max(sampleRate, 8000.0f);
        const float fc = clampf(freqHz, 10.0f, sr * 0.45f);
        const float w0 = kTwoPi * fc / sr;
        const float cosW0 = std::cos(w0);
        const float sinW0 = std::sin(w0);
        const float alpha = sinW0 / (2.0f * std::max(q, 0.25f));

        const float a0 = 1.0f + alpha;
        b0 = ((1.0f + cosW0) * 0.5f) / a0;
        b1 = (-(1.0f + cosW0)) / a0;
        b2 = ((1.0f + cosW0) * 0.5f) / a0;
        a1 = (-2.0f * cosW0) / a0;
        a2 = (1.0f - alpha) / a0;
    }

    void setPeaking(float sampleRate, float freqHz, float gainDb, float q = 1.2f) {
        if (std::fabs(gainDb) < 0.01f) { setBypass(); return; }
        const float sr = std::max(sampleRate, 8000.0f);
        const float fc = clampf(freqHz, 40.0f, sr * 0.45f);
        const float A = std::pow(10.0f, gainDb / 40.0f);
        const float w0 = kTwoPi * fc / sr;
        const float cosW0 = std::cos(w0);
        const float sinW0 = std::sin(w0);
        const float alpha = sinW0 / (2.0f * std::max(q, 0.25f));

        const float a0 = 1.0f + alpha / A;
        b0 = (1.0f + alpha * A) / a0;
        b1 = (-2.0f * cosW0) / a0;
        b2 = (1.0f - alpha * A) / a0;
        a1 = (-2.0f * cosW0) / a0;
        a2 = (1.0f - alpha / A) / a0;
    }

    void setAllpass(float sampleRate, float freqHz, float q = 0.7071f) {
        const float sr = std::max(sampleRate, 8000.0f);
        const float fc = clampf(freqHz, 60.0f, sr * 0.45f);
        const float w0 = kTwoPi * fc / sr;
        const float cosW0 = std::cos(w0);
        const float sinW0 = std::sin(w0);
        const float alpha = sinW0 / (2.0f * std::max(q, 0.25f));

        const float a0 = 1.0f + alpha;
        b0 = (1.0f - alpha) / a0;
        b1 = (-2.0f * cosW0) / a0;
        b2 = (1.0f + alpha) / a0;
        a1 = (-2.0f * cosW0) / a0;
        a2 = (1.0f - alpha) / a0;
    }
};

struct OnePoleLP {
    float alpha = 0.2f;
    float state = 0.0f;

    void setCutoff(float sampleRate, float cutoffHz) {
        const float sr = std::max(sampleRate, 8000.0f);
        const float fc = clampf(cutoffHz, 20.0f, sr * 0.45f);
        alpha = 1.0f - std::exp(-kTwoPi * fc / sr);
    }

    void reset() { state = 0.0f; }

    inline float process(float x) {
        state = sanitizeSample(state + alpha * (x - state));
        return state;
    }
};

struct OnePoleHP {
    OnePoleLP lp;
    void setCutoff(float sampleRate, float cutoffHz) { lp.setCutoff(sampleRate, cutoffHz); }
    void reset() { lp.reset(); }
    inline float process(float x) { return x - lp.process(x); }
};

struct DelayLine {
    std::vector<float> buf;
    uint32_t mask = 0;
    uint32_t writeIdx = 0;

    void init(uint32_t maxSamples) {
        uint32_t size = 64;
        while (size < maxSamples + 8) size <<= 1;
        buf.assign(size, 0.0f);
        mask = size - 1;
        writeIdx = 0;
    }

    void reset() {
        std::fill(buf.begin(), buf.end(), 0.0f);
        writeIdx = 0;
    }

    inline void push(float x) {
        buf[writeIdx] = x;
        writeIdx = (writeIdx + 1) & mask;
    }

    inline float readLinear(float delaySamples) const {
        const float maxD = static_cast<float>(mask - 2);
        const float d = clampf(delaySamples, 0.0f, maxD);
        const uint32_t dInt = static_cast<uint32_t>(d);
        const float frac = d - static_cast<float>(dInt);
        const uint32_t i0 = (writeIdx - 1 - dInt) & mask;
        const uint32_t i1 = (i0 - 1) & mask;
        return buf[i0] + frac * (buf[i1] - buf[i0]);
    }
};

/**
 * Low-latency partitioned FIR convolver (4 partitions x 64 taps = 256 taps max,
 * zero dynamic allocation, power-of-2 ring buffer) for measured HRIR convolution.
 */
struct PartitionedFirConvolver {
    static constexpr int kPartitionSize = 64;
    static constexpr int kMaxPartitions = 4;
    static constexpr int kMaxTaps = kPartitionSize * kMaxPartitions; // 256 taps (5.33 ms @ 48 kHz)
    static constexpr int kRingMask = kMaxTaps - 1;

    float coeffs[kMaxTaps] = {0};
    float ring[kMaxTaps] = {0};
    int activePartitions = 0;
    int tapCount = 0;
    int writeIdx = 0;

    void reset() {
        std::memset(ring, 0, sizeof(ring));
        writeIdx = 0;
    }

    void setImpulse(const float* ir, int count) {
        std::memset(coeffs, 0, sizeof(coeffs));
        tapCount = std::max(0, std::min(count, kMaxTaps));
        for (int i = 0; i < tapCount; ++i) {
            coeffs[i] = sanitizeSample(ir[i]);
        }
        activePartitions = (tapCount + kPartitionSize - 1) / kPartitionSize;
        reset();
    }

    void clearImpulse() {
        tapCount = 0;
        activePartitions = 0;
        std::memset(coeffs, 0, sizeof(coeffs));
        reset();
    }

    inline float process(float x) {
        if (tapCount <= 0) return x;
        ring[writeIdx] = x;
        float acc = 0.0f;
        for (int p = 0; p < activePartitions; ++p) {
            const int base = p * kPartitionSize;
            const int end = std::min(base + kPartitionSize, tapCount);
            float partAcc = 0.0f;
            for (int k = base; k < end; ++k) {
                partAcc += coeffs[k] * ring[(writeIdx - k) & kRingMask];
            }
            acc += partAcc;
        }
        writeIdx = (writeIdx + 1) & kRingMask;
        return sanitizeSample(acc);
    }
};

/**
 * Real-Time Lock-Free Adaptive Signal Analyzer (Zero Allocations).
 * Smoothly estimates L/R correlation, Mid/Side width, dual-mono index, transient activity,
 * and 3-band spectral balance from incoming PCM without any metadata dependence.
 */
class SpatialSignalAnalyzer {
public:
    void configure(float sr) {
        corrAlpha_ = 1.0f - std::exp(-1.0f / (0.085f * sr));
        fastEnvAlpha_ = 1.0f - std::exp(-1.0f / (0.003f * sr));
        slowEnvAlpha_ = 1.0f - std::exp(-1.0f / (0.055f * sr));
        bandAlpha_ = 1.0f - std::exp(-1.0f / (0.100f * sr));
        peakDecayAlpha_ = 1.0f - std::exp(-1.0f / (0.160f * sr));
        lowLp_.setCutoff(sr, 200.0f);
        highLp_.setCutoff(sr, 3200.0f);
        reset();
    }

    void reset() {
        lowLp_.reset();
        highLp_.reset();
        powL_ = 1e-5f;
        powR_ = 1e-5f;
        crossLR_ = 0.75e-5f;
        powMid_ = 1e-5f;
        powSide_ = 1e-6f;
        fastEnv_ = 1e-4f;
        slowEnv_ = 1e-4f;
        peakHoldEnv_ = 1e-4f;
        powLow_ = 1e-5f;
        powMidBand_ = 1e-5f;
        powHigh_ = 1e-5f;
        current_ = SignalAnalysis{};
    }

    inline const SignalAnalysis& analyze(float xL, float xR, bool isMonoInput) {
        const float mid = 0.5f * (xL + xR);
        const float side = 0.5f * (xL - xR);

        powL_ += corrAlpha_ * (xL * xL - powL_);
        powR_ += corrAlpha_ * (xR * xR - powR_);
        crossLR_ += corrAlpha_ * (xL * xR - crossLR_);
        powMid_ += corrAlpha_ * (mid * mid - powMid_);
        powSide_ += corrAlpha_ * (side * side - powSide_);

        const float denom = std::sqrt(std::max(powL_ * powR_, 1e-12f));
        const float corr = isMonoInput ? 1.0f : clampf(crossLR_ / denom, -1.0f, 1.0f);

        const float rmsM = std::sqrt(std::max(powMid_, 1e-12f));
        const float rmsS = std::sqrt(std::max(powSide_, 1e-12f));
        const float sideRatio = isMonoInput ? 0.0f : clampf(rmsS / (rmsM + rmsS + 1e-6f), 0.0f, 1.0f);

        const float corrMono = clampf((corr - 0.86f) / 0.13f, 0.0f, 1.0f);
        const float sideMono = clampf((0.14f - sideRatio) / 0.12f, 0.0f, 1.0f);
        const float dualMono = isMonoInput ? 1.0f : std::max(corrMono, sideMono);

        const float instAbs = 0.5f * (std::fabs(xL) + std::fabs(xR));
        fastEnv_ += fastEnvAlpha_ * (instAbs - fastEnv_);
        slowEnv_ += slowEnvAlpha_ * (instAbs - slowEnv_);
        const float transRatio = (fastEnv_ - slowEnv_) / (slowEnv_ + 0.015f);
        const float transient = clampf(transRatio * 1.4f, 0.0f, 1.0f);

        const float low = lowLp_.process(mid);
        const float notHigh = highLp_.process(mid);
        const float midBand = notHigh - low;
        const float high = mid - notHigh;
        powLow_ += bandAlpha_ * (low * low - powLow_);
        powMidBand_ += bandAlpha_ * (midBand * midBand - powMidBand_);
        powHigh_ += bandAlpha_ * (high * high - powHigh_);
        const float bandTot = powLow_ + powMidBand_ + powHigh_ + 1e-10f;

        current_.correlation = corr;
        current_.sideRatio = sideRatio;
        current_.dualMonoFactor = dualMono;
        current_.transientActivity = transient;
        // Crest-factor / compression detection (peak-to-RMS ratio purely from PCM, zero metadata)
        const float instPeak = std::max(std::fabs(xL), std::fabs(xR));
        if (instPeak > peakHoldEnv_) {
            peakHoldEnv_ = instPeak;
        } else {
            peakHoldEnv_ += peakDecayAlpha_ * (instPeak - peakHoldEnv_);
        }
        const float rmsTotal = std::sqrt(std::max(0.5f * (powL_ + powR_), 1e-10f));
        const float crestRatio = peakHoldEnv_ / std::max(rmsTotal, 1e-4f);
        // Crest ratio <= 2.2 (~6.8 dB) => heavily compressed modern master; >= 5.0 (~14 dB) => dynamic acoustic
        const float compFactor = clampf((4.6f - crestRatio) / 2.6f, 0.0f, 1.0f);

        current_.lowBandRatio = powLow_ / bandTot;
        current_.midBandRatio = powMidBand_ / bandTot;
        current_.highBandRatio = powHigh_ / bandTot;
        current_.compressionFactor = compFactor;
        return current_;
    }

private:
    float corrAlpha_ = 0.0003f;
    float fastEnvAlpha_ = 0.007f;
    float slowEnvAlpha_ = 0.0004f;
    float bandAlpha_ = 0.0002f;
    OnePoleLP lowLp_;
    OnePoleLP highLp_;
    float powL_ = 1e-5f, powR_ = 1e-5f, crossLR_ = 0.75e-5f;
    float powMid_ = 1e-5f, powSide_ = 1e-6f;
    float peakDecayAlpha_ = 0.00013f;
    float fastEnv_ = 1e-4f, slowEnv_ = 1e-4f, peakHoldEnv_ = 1e-4f;
    float powLow_ = 1e-5f, powMidBand_ = 1e-5f, powHigh_ = 1e-5f;
    SignalAnalysis current_{};
};

/**
 * 4x Oversampled Inter-Sample True-Peak Limiter with Dynamic Route-Aware Ceiling.
 */
class SpatialTruePeakLimiter {
public:
    static constexpr int kFirTaps = 8;
    static constexpr int kLookaheadSamples = 8;
    static constexpr int kBufSize = 16;
    static constexpr int kBufMask = kBufSize - 1;

    static constexpr float kPhase1[8] = {
        -0.0058264f, +0.0401948f, -0.1398249f, +0.8902301f,
        +0.2743742f, -0.0767304f, +0.0181583f, -0.0005757f
    };
    static constexpr float kPhase2[8] = {
        -0.0034509f, +0.0391804f, -0.1462624f, +0.6105329f,
        +0.6105329f, -0.1462624f, +0.0391804f, -0.0034509f
    };
    static constexpr float kPhase3[8] = {
        -0.0005757f, +0.0181583f, -0.0767304f, +0.2743742f,
        +0.8902301f, -0.1398249f, +0.0401948f, -0.0058264f
    };

    void configure(float sampleRate) {
        const float sr = std::max(sampleRate, 8000.0f);
        attackCoeff_ = 1.0f - std::exp(-1.0f / (0.00010f * sr));
        releaseCoeff_ = 1.0f - std::exp(-1.0f / (0.085f * sr));
        holdSamples_ = std::max(8, static_cast<int>(sr * 0.004f));
        reset();
    }

    void reset() {
        std::memset(delayL_, 0, sizeof(delayL_));
        std::memset(delayR_, 0, sizeof(delayR_));
        for (int i = 0; i < kLookaheadSamples; ++i) peakRing_[i] = 0.0f;
        writeIdx_ = 0;
        peakRingIdx_ = 0;
        gainEnv_ = 1.0f;
        holdCounter_ = 0;
    }

    static float measureStereoTruePeak4x(const float* stereo, int frameCount, int startFrame = 0) {
        if (!stereo || frameCount <= startFrame) return 0.0f;
        float maxTp = 0.0f;
        for (int n = std::max(startFrame, kFirTaps); n < frameCount; ++n) {
            float hL[8], hR[8];
            for (int m = 0; m < 8; ++m) {
                hL[m] = stereo[(n - m) * 2];
                hR[m] = stereo[(n - m) * 2 + 1];
            }
            maxTp = std::max(maxTp, std::max(detectChannel4x(hL), detectChannel4x(hR)));
        }
        return maxTp;
    }

    inline void processStereoSample(float inL, float inR, float hardCeiling, float& outL, float& outR) {
        delayL_[writeIdx_] = sanitizeSample(inL);
        delayR_[writeIdx_] = sanitizeSample(inR);

        float hL[8], hR[8];
        for (int m = 0; m < 8; ++m) {
            const int idx = (writeIdx_ - m) & kBufMask;
            hL[m] = delayL_[idx];
            hR[m] = delayR_[idx];
        }

        const float tpNow = std::max(detectChannel4x(hL), detectChannel4x(hR));
        peakRing_[peakRingIdx_] = tpNow;
        peakRingIdx_ = (peakRingIdx_ + 1) % kLookaheadSamples;

        float windowPeak = tpNow;
        for (int i = 0; i < kLookaheadSamples; ++i) {
            if (peakRing_[i] > windowPeak) windowPeak = peakRing_[i];
        }

        const float targetCeiling = hardCeiling * 0.975f;
        const float softKneeStart = hardCeiling * 0.962f;

        const float desiredGain = (windowPeak > targetCeiling) ? (targetCeiling / windowPeak) : 1.0f;
        if (desiredGain < gainEnv_) {
            gainEnv_ += attackCoeff_ * (desiredGain - gainEnv_);
            holdCounter_ = holdSamples_;
        } else if (holdCounter_ > 0) {
            --holdCounter_;
        } else {
            gainEnv_ += releaseCoeff_ * (desiredGain - gainEnv_);
        }

        const int outIdx = (writeIdx_ - kLookaheadSamples) & kBufMask;
        const float dL = delayL_[outIdx] * gainEnv_;
        const float dR = delayR_[outIdx] * gainEnv_;
        writeIdx_ = (writeIdx_ + 1) & kBufMask;

        outL = softKnee(dL, softKneeStart, hardCeiling);
        outR = softKnee(dR, softKneeStart, hardCeiling);
    }

private:
    static inline float detectChannel4x(const float h[8]) {
        float tp = std::fabs(h[3]);
        float p1 = 0.0f, p2 = 0.0f, p3 = 0.0f;
        for (int m = 0; m < 8; ++m) {
            const float x = h[m];
            p1 += kPhase1[m] * x;
            p2 += kPhase2[m] * x;
            p3 += kPhase3[m] * x;
        }
        tp = std::max(tp, std::fabs(p1));
        tp = std::max(tp, std::fabs(p2));
        tp = std::max(tp, std::fabs(p3));
        return tp;
    }

    static inline float softKnee(float x, float knee, float ceiling) {
        x = sanitizeSample(x);
        const float ax = std::fabs(x);
        if (ax <= knee) return x;
        const float span = std::max(ceiling - knee, 0.01f);
        const float excess = (ax - knee) / span;
        const float shaped = knee + span * std::tanh(excess);
        return (x >= 0.0f) ? shaped : -shaped;
    }

    float delayL_[kBufSize] = {0};
    float delayR_[kBufSize] = {0};
    float peakRing_[kLookaheadSamples] = {0};
    int writeIdx_ = 0;
    int peakRingIdx_ = 0;
    float attackCoeff_ = 0.2f;
    float releaseCoeff_ = 0.00025f;
    int holdSamples_ = 192;
    int holdCounter_ = 0;
    float gainEnv_ = 1.0f;
};

/**
 * MODE 0: V31 Upgraded Wide Stereo Engine
 * - 4-zone frequency-dependent M/S: mono-anchored sub (<150 Hz), stable center vocals (300-3.0 kHz),
 *   widened stereo instruments, and natural high-air sheen (>4.8 kHz)
 * - Correlation-aware & dual-mono-aware adaptive width management with smooth predictable scaling
 */
class WideStereoProcessor {
public:
    void configure(float sr) {
        sr_ = sr;
        lowSplitL_.setCutoff(sr, 150.0f);
        lowSplitR_.setCutoff(sr, 150.0f);
        vocalBandLp_.setCutoff(sr, 3000.0f);
        vocalBandHp_.setCutoff(sr, 300.0f);
        sidePresPeak_.setPeaking(sr, 2200.0f, 1.8f, 0.9f);
        sideAirShelf_.setHighShelf(sr, 4800.0f, 2.5f, 0.7071f);

        apA1_.setAllpass(sr, 480.0f, 0.7071f);
        apA2_.setAllpass(sr, 2150.0f, 0.7071f);
        apB1_.setAllpass(sr, 1050.0f, 0.7071f);
        apB2_.setAllpass(sr, 4600.0f, 0.7071f);

        shimmerDelayL_.init(static_cast<uint32_t>(sr * 0.002f) + 8);
        shimmerDelayR_.init(static_cast<uint32_t>(sr * 0.002f) + 8);
        shimmerSamples_ = sr * 0.00028f;

        crossfeedLpL_.setCutoff(sr, 650.0f);
        crossfeedLpR_.setCutoff(sr, 650.0f);
        cfDelayL_.init(static_cast<uint32_t>(sr * 0.002f) + 8);
        cfDelayR_.init(static_cast<uint32_t>(sr * 0.002f) + 8);
        cfDelaySamples_ = sr * 0.00026f;
        reset();
    }

    void reset() {
        lowSplitL_.reset(); lowSplitR_.reset();
        vocalBandLp_.reset(); vocalBandHp_.reset();
        sidePresPeak_.reset(); sideAirShelf_.reset();
        apA1_.reset(); apA2_.reset();
        apB1_.reset(); apB2_.reset();
        shimmerDelayL_.reset(); shimmerDelayR_.reset();
        crossfeedLpL_.reset(); crossfeedLpR_.reset();
        cfDelayL_.reset(); cfDelayR_.reset();
    }

    inline void processFrame(
        float xL, float xR, const SignalAnalysis& sig,
        float intensity, float width, float crossfeed, int routeProfile,
        float& outL, float& outR
    ) {
        const bool isSpeaker = (routeProfile == kRouteBuiltInSpeaker || routeProfile == kRouteBluetoothSpeaker);

        const float lowL = lowSplitL_.process(xL);
        const float lowR = lowSplitR_.process(xR);
        const float hiL = xL - lowL;
        const float hiR = xR - lowR;

        const float lowMid = 0.5f * (lowL + lowR);
        const float lowSide = 0.5f * (lowL - lowR) * (1.0f - 0.78f * clampf(intensity, 0.0f, 1.0f));

        const float hiMid = 0.5f * (hiL + hiR);
        const float hiSide = 0.5f * (hiL - hiR);
        const float vocalMid = vocalBandHp_.process(vocalBandLp_.process(hiMid));
        const float nonVocalMid = hiMid - vocalMid;

        // Correlation guard protects low-correlation mixes from phase inversion
        const float corrGuard = clampf((sig.correlation - 0.05f) / 0.55f, 0.15f, 1.0f);
        const float narrowAssist = clampf(0.42f + 0.78f * sig.dualMonoFactor + (0.28f - sig.sideRatio) * 1.0f, 0.30f, 1.45f);

        const float effInt = clampf(intensity, 0.0f, 1.0f);
        const float effWidth = clampf(width * (isSpeaker ? 1.12f : 1.0f), 0.0f, 1.12f);

        // Smooth predictable scaling across full 0..1 intensity & width range
        const float sideGain = 1.0f + effWidth * (1.35f + 1.25f * effInt) * corrGuard;

        const float vocalDecFeed = 0.22f + 0.50f * sig.dualMonoFactor;
        const float decA = apA2_.process(apA1_.process(nonVocalMid + vocalMid * vocalDecFeed + hiSide * 0.25f));
        const float decB = apB2_.process(apB1_.process(nonVocalMid + vocalMid * vocalDecFeed - hiSide * 0.25f));
        const float decorSide = 0.5f * (decA - decB);
        const float decorAmt = (0.46f * narrowAssist) * effWidth * (0.18f + 0.82f * effInt);

        const float rawSide = hiSide * sideGain + decorSide * decorAmt;
        const float shapedSide = rawSide * (1.0f - 0.65f * effInt) + sideAirShelf_.process(sidePresPeak_.process(rawSide)) * (0.65f * effInt);
        const float sideNorm = 1.0f / std::sqrt(0.86f + 0.14f * sideGain * sideGain);
        const float cleanSide = shapedSide * sideNorm;

        shimmerDelayL_.push(cleanSide);
        shimmerDelayR_.push(-cleanSide);
        const float shimAmt = isSpeaker ? 0.0f : (0.15f * effWidth * effInt);
        const float sL = cleanSide * (1.0f - shimAmt) + shimmerDelayL_.readLinear(shimmerSamples_) * shimAmt;
        const float sR = -cleanSide * (1.0f - shimAmt) + shimmerDelayR_.readLinear(shimmerSamples_) * shimAmt;

        const float keptMid = vocalMid * (1.0f - 0.02f * effWidth) + nonVocalMid * (1.0f - 0.14f * effWidth);
        const float wL = (lowMid + lowSide) + keptMid + sL;
        const float wR = (lowMid - lowSide) + keptMid + sR;

        cfDelayL_.push(crossfeedLpL_.process(wL));
        cfDelayR_.push(crossfeedLpR_.process(wR));
        const float cfRouteScale = isSpeaker ? 0.0f : ((routeProfile == kRouteUnknownSystem) ? 0.45f : 1.0f);
        const float cfAmt = crossfeed * 0.14f * cfRouteScale;
        const float cfNorm = 1.0f / (1.0f + cfAmt * 0.55f);
        outL = (wL + cfAmt * cfDelayR_.readLinear(cfDelaySamples_)) * cfNorm;
        outR = (wR + cfAmt * cfDelayL_.readLinear(cfDelaySamples_)) * cfNorm;
    }

private:
    float sr_ = 48000.0f;
    OnePoleLP lowSplitL_, lowSplitR_;
    OnePoleLP vocalBandLp_;
    OnePoleHP vocalBandHp_;
    Biquad sidePresPeak_, sideAirShelf_;
    Biquad apA1_, apA2_, apB1_, apB2_;
    DelayLine shimmerDelayL_, shimmerDelayR_;
    float shimmerSamples_ = 13.4f;
    OnePoleLP crossfeedLpL_, crossfeedLpR_;
    DelayLine cfDelayL_, cfDelayR_;
    float cfDelaySamples_ = 12.5f;
};

/**
 * MODE 1: V31 Major Upgrade — 3D Surround Binaural Headphone Engine
 * Virtual 5.0 speaker array (C 0 deg, FL/FR +-35 deg, SL/SR +-110 deg) with Duplex-Theory ITD/ILD,
 * Front/Rear pinna cues, adaptive dual-mono surround synthesis, 6-tap asymmetric room reflections,
 * and optional 256-tap partitioned FIR convolution for licensed measured HRIR datasets.
 */
class Surround3DProcessor {
public:
    void configure(float sr) {
        sr_ = sr;
        lowAnchorL_.setCutoff(sr, 145.0f);
        lowAnchorR_.setCutoff(sr, 145.0f);
        vocalLp_.setCutoff(sr, 3000.0f);
        vocalHp_.setCutoff(sr, 280.0f);
        heightHpL_.setCutoff(sr, 1650.0f);
        heightHpR_.setCutoff(sr, 1650.0f);

        surApA1_.setAllpass(sr, 410.0f, 0.7071f);
        surApA2_.setAllpass(sr, 1920.0f, 0.7071f);
        surApB1_.setAllpass(sr, 890.0f, 0.7071f);
        surApB2_.setAllpass(sr, 4150.0f, 0.7071f);

        const uint32_t maxItd = static_cast<uint32_t>(sr * 0.030f) + 16;
        frontItdL_.init(maxItd); frontItdR_.init(maxItd);
        surrItdL_.init(maxItd);  surrItdR_.init(maxItd);
        surrPreL_.init(maxItd);  surrPreR_.init(maxItd);

        frontShadowLpL_.setCutoff(sr, 1500.0f);
        frontShadowLpR_.setCutoff(sr, 1500.0f);
        surrShadowLpL_.setCutoff(sr, 1050.0f);
        surrShadowLpR_.setCutoff(sr, 1050.0f);

        centerFrontPeak_.setPeaking(sr, 3100.0f, 2.2f, 1.3f);
        frontPinnaPeakL_.setPeaking(sr, 3300.0f, 3.0f, 1.25f);
        frontPinnaPeakR_.setPeaking(sr, 3300.0f, 3.0f, 1.25f);
        frontPinnaNotchL_.setPeaking(sr, 7800.0f, -3.6f, 2.0f);
        frontPinnaNotchR_.setPeaking(sr, 7800.0f, -3.6f, 2.0f);

        rearPinnaShelfL_.setHighShelf(sr, 2200.0f, -6.5f, 0.7071f);
        rearPinnaShelfR_.setHighShelf(sr, 2200.0f, -6.5f, 0.7071f);
        rearPinnaResL_.setPeaking(sr, 1250.0f, 2.6f, 1.4f);
        rearPinnaResR_.setPeaking(sr, 1250.0f, 2.6f, 1.4f);
        rearPinnaNotchL_.setPeaking(sr, 4800.0f, -4.5f, 2.2f);
        rearPinnaNotchR_.setPeaking(sr, 4800.0f, -4.5f, 2.2f);

        frontItdSamples_ = sr * 0.000310f;
        surrItdSamples_  = sr * 0.000620f;
        surrPreLSamples_ = sr * 0.0074f;
        surrPreRSamples_ = sr * 0.0091f;

        // Low-frequency alignment delay (64 samples) when UPOLS 64-sample FFT binaural bank is active
        lowAlignL_.init(128);
        lowAlignR_.init(128);

        const uint32_t maxEr = static_cast<uint32_t>(sr * 0.065f) + 16;
        erDelayL_.init(maxEr); erDelayR_.init(maxEr);
        erDampLpL_.setCutoff(sr, 4500.0f);
        erDampLpR_.setCutoff(sr, 4500.0f);
        erMudHpL_.setCutoff(sr, 175.0f);
        erMudHpR_.setCutoff(sr, 175.0f);

        const float erLMs[6] = {5.3f, 8.9f, 13.7f, 18.1f, 22.9f, 27.3f};
        const float erRMs[6] = {6.1f, 10.3f, 14.9f, 19.7f, 24.1f, 28.9f};
        for (int i = 0; i < 6; ++i) {
            erTapsL_[i] = sr * erLMs[i] * 0.001f;
            erTapsR_[i] = sr * erRMs[i] * 0.001f;
        }

        cfLpL_.setCutoff(sr, 600.0f);
        cfLpR_.setCutoff(sr, 600.0f);
        cfDelayL_.init(static_cast<uint32_t>(sr * 0.002f) + 8);
        cfDelayR_.init(static_cast<uint32_t>(sr * 0.002f) + 8);
        cfDelaySamples_ = sr * 0.00028f;

        reset();
    }

    void reset() {
        lowAnchorL_.reset(); lowAnchorR_.reset();
        vocalLp_.reset(); vocalHp_.reset();
        heightHpL_.reset(); heightHpR_.reset();
        surApA1_.reset(); surApA2_.reset();
        surApB1_.reset(); surApB2_.reset();
        frontItdL_.reset(); frontItdR_.reset();
        surrItdL_.reset();  surrItdR_.reset();
        surrPreL_.reset();  surrPreR_.reset();
        lowAlignL_.reset(); lowAlignR_.reset();
        frontShadowLpL_.reset(); frontShadowLpR_.reset();
        surrShadowLpL_.reset();  surrShadowLpR_.reset();
        centerFrontPeak_.reset();
        frontPinnaPeakL_.reset(); frontPinnaPeakR_.reset();
        frontPinnaNotchL_.reset(); frontPinnaNotchR_.reset();
        rearPinnaShelfL_.reset(); rearPinnaShelfR_.reset();
        rearPinnaResL_.reset();   rearPinnaResR_.reset();
        rearPinnaNotchL_.reset(); rearPinnaNotchR_.reset();
        erDelayL_.reset(); erDelayR_.reset();
        erDampLpL_.reset(); erDampLpR_.reset();
        erMudHpL_.reset(); erMudHpR_.reset();
        cfLpL_.reset(); cfLpR_.reset();
        cfDelayL_.reset(); cfDelayR_.reset();
        legacyIrL_.reset(); legacyIrR_.reset();
        upolsBank_.resetState();
    }

    /**
     * Loads a true multi-position binaural HRIR bank (up to 7 virtual speaker positions x 2 ears x 256 taps)
     * into the lock-free double-buffered UPOLS FFT engine.
     */
    bool loadMultiPositionHrir(
        int positionCount,
        int tapCount,
        int provenance,
        const float* leftTapsFlat,
        const float* rightTapsFlat
    ) {
        const bool ok = upolsBank_.loadBank(positionCount, tapCount, provenance, leftTapsFlat, rightTapsFlat);
        if (ok) {
            hasLegacySingleHrir_.store(false, std::memory_order_relaxed);
        }
        return ok;
    }

    /**
     * Backward-compatible single-pair HRIR loader (legacy V26-V31 WAV API).
     */
    void setMeasuredHrir(const float* leftIr, const float* rightIr, int tapCount) {
        if (leftIr && rightIr && tapCount > 0) {
            legacyIrL_.setImpulse(leftIr, tapCount);
            legacyIrR_.setImpulse(rightIr, tapCount);
            hasLegacySingleHrir_.store(true, std::memory_order_release);
        } else {
            legacyIrL_.clearImpulse();
            legacyIrR_.clearImpulse();
            hasLegacySingleHrir_.store(false, std::memory_order_release);
            upolsBank_.clearBank();
        }
    }

    bool hasMeasuredHrir() const {
        return (upolsBank_.isLoaded() && upolsBank_.provenance() == kHrirProvenanceMeasured) ||
               hasLegacySingleHrir_.load(std::memory_order_acquire);
    }

    bool hasMultiPositionBinauralBank() const { return upolsBank_.isLoaded(); }
    int hrirProvenance() const {
        if (upolsBank_.isLoaded()) return upolsBank_.provenance();
        if (hasLegacySingleHrir_.load(std::memory_order_acquire)) return kHrirProvenanceMeasured;
        return kHrirProvenanceNone;
    }
    int binauralActivePositions() const { return upolsBank_.activePositions(); }
    int binauralTapCount() const { return upolsBank_.tapCount(); }

    /**
     * Direct single-virtual-source test helper for objective ITD, ILD, Front/Rear, L/R & Elevation verification.
     */
    void renderDirectPositionForTest(int positionIndex, const float* monoIn, float* stereoOut, int frameCount) {
        if (!monoIn || !stereoOut || frameCount <= 0 || !upolsBank_.isLoaded()) return;
        upolsBank_.resetState();
        const int pos = std::max(0, std::min(positionIndex, kBinauralNumPositions - 1));
        for (int i = 0; i < frameCount; ++i) {
            float stems[kBinauralNumPositions] = {0};
            stems[pos] = monoIn[i];
            float l = 0.0f, r = 0.0f;
            upolsBank_.processFrame(stems, l, r);
            stereoOut[i * 2] = l;
            stereoOut[i * 2 + 1] = r;
        }
    }

    inline void processFrame(
        float xL, float xR, const SignalAnalysis& sig,
        float intensity, float width, float depth, float frontRearPos,
        float roomSize, float earlyRefl, float crossfeed, int routeProfile,
        float& outL, float& outR
    ) {
        const bool isSpeaker = (routeProfile == kRouteBuiltInSpeaker || routeProfile == kRouteBluetoothSpeaker);
        const bool isBtHeadphones = (routeProfile == kRouteBluetoothHeadphones);

        const float routeScale = isSpeaker ? 0.42f : (isBtHeadphones ? 0.94f : ((routeProfile == kRouteUnknownSystem) ? 0.85f : 1.0f));
        const float effInt = clampf(intensity * routeScale, 0.0f, 1.0f);

        // =====================================================================
        // PATH A: TRUE MULTI-POSITION UPOLS FFT BINAURAL RENDERING (Headphones)
        // Each of the 7 virtual speakers (C, FL, FR, SL, SR, HL, HR) is convolved
        // with its OWN separate Left-ear and Right-ear HRIR (up to 256 taps).
        // =====================================================================
        if (upolsBank_.isLoaded() && !isSpeaker) {
            // 1. Mono-anchor sub-bass (< 145 Hz) and time-align with 64-sample UPOLS block latency
            const float lowL = lowAnchorL_.process(xL);
            const float lowR = lowAnchorR_.process(xR);
            const float lowMid = 0.5f * (lowL + lowR);
            const float lowSide = 0.5f * (lowL - lowR) * 0.30f;
            lowAlignL_.push(lowMid + lowSide);
            lowAlignR_.push(lowMid - lowSide);
            const float alignedLowL = lowAlignL_.readLinear(static_cast<float>(BinauralUpolsRenderer::kBlockSize - 1));
            const float alignedLowR = lowAlignR_.readLinear(static_cast<float>(BinauralUpolsRenderer::kBlockSize - 1));

            const float hiL = xL - lowL;
            const float hiR = xR - lowR;
            const float mid = 0.5f * (hiL + hiR);
            const float side = 0.5f * (hiL - hiR);

            // 2. Documented Stereo-to-7.0 Virtual Speaker Decomposition (NOT claiming discrete surround recovery!)
            const float centerVocal = vocalHp_.process(vocalLp_.process(mid));
            const float nonVocalMid = mid - centerVocal;

            // Mono-safe quadrature decorrelator feeds Surround/Height stems smoothly even on dual-mono tracks
            const float vocalFeed = 0.24f + 0.48f * sig.dualMonoFactor;
            const float decA = surApA2_.process(surApA1_.process(nonVocalMid + centerVocal * vocalFeed + side * 0.32f));
            const float decB = surApB2_.process(surApB1_.process(nonVocalMid + centerVocal * vocalFeed - side * 0.32f));
            const float orthoSide = 0.5f * (decA - decB);

            const float corrGuard = clampf((sig.correlation - 0.02f) / 0.58f, 0.28f, 1.0f);
            const float monoAssist = clampf(0.32f + 0.78f * sig.dualMonoFactor + (0.28f - sig.sideRatio) * 0.85f, 0.28f, 1.30f);

            const float frNorm = clampf(frontRearPos, -1.0f, 1.0f);
            const float frontWeight = clampf(0.55f + 0.45f * frNorm, 0.14f, 1.00f);
            const float rearWeight = clampf(0.55f - 0.45f * frNorm, 0.10f, 0.98f);

            const float frontGain = clampf(0.45f + 0.58f * frontWeight, 0.45f, 1.02f);
            const float centerGain = clampf(0.76f + 0.24f * frontWeight, 0.62f, 1.02f);
            const float surrMix = clampf((0.22f + 0.82f * depth) * rearWeight * (0.14f + 0.96f * effInt), 0.0f, 1.08f);
            const float heightMix = clampf((0.12f + 0.38f * roomSize) * depth * (0.15f + 0.85f * effInt), 0.0f, 0.48f);

            const float frontSideBoost = (0.95f + width * (0.95f + 0.65f * effInt)) * corrGuard;
            const float flRaw = nonVocalMid * 0.72f + side * frontSideBoost + orthoSide * (0.24f * monoAssist * effInt);
            const float frRaw = nonVocalMid * 0.72f - side * frontSideBoost - orthoSide * (0.24f * monoAssist * effInt);

            // Virtual surround propagation offset (7.4 ms L / 9.1 ms R) scaled by room size
            const float roomScale = 0.65f + roomSize * 0.75f;
            const float surrSide = side * (1.28f * corrGuard) + orthoSide * (0.86f * monoAssist);
            surrPreL_.push(surrSide + nonVocalMid * 0.22f);
            surrPreR_.push(-surrSide + nonVocalMid * 0.22f);
            const float slRaw = surrPreL_.readLinear(surrPreLSamples_ * roomScale);
            const float srRaw = surrPreR_.readLinear(surrPreRSamples_ * roomScale);

            // Height speakers receive high-passed (> 1.65 kHz) diffuse ambient air only (no vocal smearing)
            const float hlRaw = heightHpL_.process(slRaw * 0.75f + orthoSide * 0.45f);
            const float hrRaw = heightHpR_.process(srRaw * 0.75f - orthoSide * 0.45f);

            const float stageNorm = 1.0f / std::sqrt(frontGain * frontGain + surrMix * surrMix * 0.58f + heightMix * heightMix * 0.45f);
            float stems[kBinauralNumPositions];
            stems[kPosCenter]        = centerVocal * centerGain * stageNorm;
            stems[kPosFrontLeft]     = flRaw * frontGain * stageNorm;
            stems[kPosFrontRight]    = frRaw * frontGain * stageNorm;
            stems[kPosSurroundLeft]  = slRaw * surrMix * stageNorm;
            stems[kPosSurroundRight] = srRaw * surrMix * stageNorm;
            stems[kPosHeightLeft]    = hlRaw * heightMix * stageNorm;
            stems[kPosHeightRight]   = hrRaw * heightMix * stageNorm;

            // 3. True Binaural UPOLS Partitioned FFT Convolution (7 speakers -> 2 ears via 14 distinct HRIRs)
            float binL = 0.0f, binR = 0.0f;
            upolsBank_.processFrame(stems, binL, binR);

            // 4. Controlled Asymmetric Room Early Reflections (externalizes without excessive reverb)
            erDelayL_.push(erMudHpL_.process(erDampLpL_.process(binL)));
            erDelayR_.push(erMudHpR_.process(erDampLpR_.process(binR)));
            const float erL =
                0.34f * erDelayL_.readLinear(erTapsL_[0] * roomScale) +
                0.27f * erDelayR_.readLinear(erTapsR_[1] * roomScale) -
                0.21f * erDelayL_.readLinear(erTapsL_[2] * roomScale) +
                0.16f * erDelayR_.readLinear(erTapsR_[3] * roomScale) -
                0.12f * erDelayL_.readLinear(erTapsL_[4] * roomScale) +
                0.09f * erDelayR_.readLinear(erTapsR_[5] * roomScale);
            const float erR =
                0.34f * erDelayR_.readLinear(erTapsR_[0] * roomScale) +
                0.27f * erDelayL_.readLinear(erTapsL_[1] * roomScale) -
                0.21f * erDelayR_.readLinear(erTapsR_[2] * roomScale) +
                0.16f * erDelayL_.readLinear(erTapsL_[3] * roomScale) -
                0.12f * erDelayR_.readLinear(erTapsR_[4] * roomScale) +
                0.09f * erDelayL_.readLinear(erTapsL_[5] * roomScale);

            const float transErDuck = 1.0f - 0.22f * sig.transientActivity;
            const float erMix = clampf(earlyRefl * (0.16f + 0.34f * depth) * (0.15f + 0.85f * effInt) * transErDuck, 0.0f, 0.44f);
            const float erNorm = 1.0f / std::sqrt(1.0f + erMix * erMix);

            outL = alignedLowL + (binL + erL * erMix) * erNorm;
            outR = alignedLowR + (binR + erR * erMix) * erNorm;
            return;
        }

        // =====================================================================
        // PATH B: PARAMETRIC VIRTUAL-5.0 HRTF FALLBACK (or Speaker-Optimized)
        // Used honestly when no multi-position HRIR dataset is loaded or on speakers.
        // =====================================================================
        float srcL = xL;
        float srcR = xR;
        if (hasLegacySingleHrir_.load(std::memory_order_acquire) && !isSpeaker) {
            const float convL = legacyIrL_.process(xL);
            const float convR = legacyIrR_.process(xR);
            const float mix = clampf(effInt * 0.78f, 0.0f, 0.88f);
            srcL = xL * (1.0f - mix) + convL * mix;
            srcR = xR * (1.0f - mix) + convR * mix;
        }

        const float lowL = lowAnchorL_.process(srcL);
        const float lowR = lowAnchorR_.process(srcR);
        const float lowMid = 0.5f * (lowL + lowR);
        const float lowSide = 0.5f * (lowL - lowR) * 0.35f;

        const float hiL = srcL - lowL;
        const float hiR = srcR - lowR;
        const float mid = 0.5f * (hiL + hiR);
        const float side = 0.5f * (hiL - hiR);

        const float centerVocal = vocalHp_.process(vocalLp_.process(mid));
        const float nonVocalMid = mid - centerVocal;

        const float vocalSurrFeed = 0.28f + 0.52f * sig.dualMonoFactor;
        const float decA = surApA2_.process(surApA1_.process(nonVocalMid + centerVocal * vocalSurrFeed + side * 0.35f));
        const float decB = surApB2_.process(surApB1_.process(nonVocalMid + centerVocal * vocalSurrFeed - side * 0.35f));
        const float orthoSide = 0.5f * (decA - decB);

        const float corrGuard = clampf((sig.correlation - 0.02f) / 0.58f, 0.25f, 1.0f);
        const float monoAssist = clampf(0.35f + 0.80f * sig.dualMonoFactor + (0.28f - sig.sideRatio) * 0.90f, 0.28f, 1.35f);

        const float frontSideBoost = (1.0f + width * (1.10f + 0.75f * effInt)) * corrGuard;
        const float flStem = nonVocalMid * (1.0f - 0.22f * effInt) + side * frontSideBoost + orthoSide * (0.30f * monoAssist * effInt);
        const float frStem = nonVocalMid * (1.0f - 0.22f * effInt) - side * frontSideBoost - orthoSide * (0.30f * monoAssist * effInt);
        const float centerRendered = centerVocal * (1.0f - 0.35f * effInt) + centerFrontPeak_.process(centerVocal) * (0.35f * effInt);

        const float surrSide = side * (1.38f * corrGuard) + orthoSide * (0.88f * monoAssist);
        const float surrBaseL = surrSide + nonVocalMid * 0.26f;
        const float surrBaseR = -surrSide + nonVocalMid * 0.26f;

        const float pinnaFL = frontPinnaNotchL_.process(frontPinnaPeakL_.process(flStem));
        const float pinnaFR = frontPinnaNotchR_.process(frontPinnaPeakR_.process(frStem));
        const float ipsiFL = flStem * (1.0f - 0.82f * effInt) + pinnaFL * (0.82f * effInt);
        const float ipsiFR = frStem * (1.0f - 0.82f * effInt) + pinnaFR * (0.82f * effInt);

        frontItdL_.push(frontShadowLpL_.process(flStem));
        frontItdR_.push(frontShadowLpR_.process(frStem));
        const float frontContraGain = isSpeaker ? 0.0f : (0.24f * effInt);
        const float binFrontL = ipsiFL + frontContraGain * frontItdR_.readLinear(frontItdSamples_);
        const float binFrontR = ipsiFR + frontContraGain * frontItdL_.readLinear(frontItdSamples_);

        const float rPinnaL = rearPinnaNotchL_.process(rearPinnaResL_.process(rearPinnaShelfL_.process(surrBaseL)));
        const float rPinnaR = rearPinnaNotchR_.process(rearPinnaResR_.process(rearPinnaShelfR_.process(surrBaseR)));

        const float roomScale = 0.65f + roomSize * 0.75f;
        surrPreL_.push(rPinnaL);
        surrPreR_.push(rPinnaR);
        const float sPreL = surrPreL_.readLinear(surrPreLSamples_ * roomScale);
        const float sPreR = surrPreR_.readLinear(surrPreRSamples_ * roomScale);

        surrItdL_.push(surrShadowLpL_.process(sPreL));
        surrItdR_.push(surrShadowLpR_.process(sPreR));
        const float surrContraGain = isSpeaker ? 0.0f : (0.16f * effInt);
        const float binSurrL = sPreL * 0.92f + surrContraGain * surrItdR_.readLinear(surrItdSamples_);
        const float binSurrR = sPreR * 0.92f + surrContraGain * surrItdL_.readLinear(surrItdSamples_);

        const float frNorm = clampf(frontRearPos, -1.0f, 1.0f);
        const float rearWeight = clampf(0.55f - 0.45f * frNorm, 0.10f, 0.98f);
        const float frontWeight = clampf(0.55f + 0.45f * frNorm, 0.14f, 1.00f);

        const float surrMix = clampf((0.25f + 0.85f * depth) * rearWeight * (0.12f + 1.00f * effInt), 0.0f, 1.12f);
        const float frontGain = clampf(0.45f + 0.58f * frontWeight, 0.45f, 1.02f);
        const float centerGain = clampf(0.72f + 0.28f * frontWeight, 0.60f, 1.00f);

        const float stageNorm = 1.0f / std::sqrt(frontGain * frontGain + surrMix * surrMix * 0.62f);
        const float directL = (centerRendered * centerGain + binFrontL * frontGain + binSurrL * surrMix) * stageNorm;
        const float directR = (centerRendered * centerGain + binFrontR * frontGain + binSurrR * surrMix) * stageNorm;

        erDelayL_.push(erMudHpL_.process(erDampLpL_.process(directL + binSurrL * 0.35f)));
        erDelayR_.push(erMudHpR_.process(erDampLpR_.process(directR + binSurrR * 0.35f)));

        const float erL =
            0.34f * erDelayL_.readLinear(erTapsL_[0] * roomScale) +
            0.27f * erDelayR_.readLinear(erTapsR_[1] * roomScale) -
            0.21f * erDelayL_.readLinear(erTapsL_[2] * roomScale) +
            0.16f * erDelayR_.readLinear(erTapsR_[3] * roomScale) -
            0.12f * erDelayL_.readLinear(erTapsL_[4] * roomScale) +
            0.09f * erDelayR_.readLinear(erTapsR_[5] * roomScale);
        const float erR =
            0.34f * erDelayR_.readLinear(erTapsR_[0] * roomScale) +
            0.27f * erDelayL_.readLinear(erTapsL_[1] * roomScale) -
            0.21f * erDelayR_.readLinear(erTapsR_[2] * roomScale) +
            0.16f * erDelayL_.readLinear(erTapsL_[3] * roomScale) -
            0.12f * erDelayR_.readLinear(erTapsR_[4] * roomScale) +
            0.09f * erDelayL_.readLinear(erTapsL_[5] * roomScale);

        const float transErDuck = 1.0f - 0.18f * sig.transientActivity;
        const float erMix = clampf(earlyRefl * (0.20f + 0.45f * depth) * (0.15f + 0.85f * effInt) * transErDuck * (isSpeaker ? 0.65f : 1.0f), 0.0f, 0.54f);
        const float erNorm = 1.0f / std::sqrt(1.0f + erMix * erMix);

        const float sL = (lowMid + lowSide) + (directL + erL * erMix) * erNorm;
        const float sR = (lowMid - lowSide) + (directR + erR * erMix) * erNorm;

        cfDelayL_.push(cfLpL_.process(sL));
        cfDelayR_.push(cfLpR_.process(sR));
        const float cfRouteScale = isSpeaker ? 0.0f : ((routeProfile == kRouteUnknownSystem) ? 0.45f : 1.0f);
        const float cfAmt = crossfeed * 0.14f * cfRouteScale;
        const float cfNorm = 1.0f / (1.0f + cfAmt * 0.55f);
        outL = (sL + cfAmt * cfDelayR_.readLinear(cfDelaySamples_)) * cfNorm;
        outR = (sR + cfAmt * cfDelayL_.readLinear(cfDelaySamples_)) * cfNorm;
    }

private:
    float sr_ = 48000.0f;
    BinauralUpolsRenderer upolsBank_;
    std::atomic<bool> hasLegacySingleHrir_{false};
    PartitionedFirConvolver legacyIrL_, legacyIrR_;

    OnePoleLP lowAnchorL_, lowAnchorR_;
    OnePoleLP vocalLp_;
    OnePoleHP vocalHp_;
    OnePoleHP heightHpL_, heightHpR_;
    Biquad surApA1_, surApA2_, surApB1_, surApB2_;

    DelayLine frontItdL_, frontItdR_;
    DelayLine surrItdL_, surrItdR_;
    DelayLine surrPreL_, surrPreR_;
    DelayLine lowAlignL_, lowAlignR_;

    OnePoleLP frontShadowLpL_, frontShadowLpR_;
    OnePoleLP surrShadowLpL_, surrShadowLpR_;

    Biquad centerFrontPeak_;
    Biquad frontPinnaPeakL_, frontPinnaPeakR_;
    Biquad frontPinnaNotchL_, frontPinnaNotchR_;
    Biquad rearPinnaShelfL_, rearPinnaShelfR_;
    Biquad rearPinnaResL_, rearPinnaResR_;
    Biquad rearPinnaNotchL_, rearPinnaNotchR_;

    DelayLine erDelayL_, erDelayR_;
    OnePoleLP erDampLpL_, erDampLpR_;
    OnePoleHP erMudHpL_, erMudHpR_;
    float erTapsL_[6] = {0};
    float erTapsR_[6] = {0};

    OnePoleLP cfLpL_, cfLpR_;
    DelayLine cfDelayL_, cfDelayR_;

    float frontItdSamples_ = 14.9f;
    float surrItdSamples_ = 29.8f;
    float surrPreLSamples_ = 355.0f;
    float surrPreRSamples_ = 437.0f;
    float cfDelaySamples_ = 13.4f;
};

/**
 * MODE 2: Preserved Immersive Cinema Room-Acoustics & FDN Reverb Engine
 */
class ImmersiveCinemaProcessor {
public:
    void configure(float sr) {
        sr_ = sr;
        dialogueLp_.setCutoff(sr, 3400.0f);
        dialogueHp_.setCutoff(sr, 280.0f);
        cfLpL_.setCutoff(sr, 700.0f);
        cfLpR_.setCutoff(sr, 700.0f);
        cfDelayL_.init(static_cast<uint32_t>(sr * 0.003f) + 8);
        cfDelayR_.init(static_cast<uint32_t>(sr * 0.003f) + 8);
        cfDelaySamples_ = sr * 0.00030f;

        const uint32_t maxEr = static_cast<uint32_t>(sr * 0.095f) + 16;
        erDelayL_.init(maxEr); erDelayR_.init(maxEr);
        erDampLpL_.setCutoff(sr, 4400.0f);
        erDampLpR_.setCutoff(sr, 4400.0f);

        const float erMs[8] = {7.9f, 12.3f, 17.1f, 22.7f, 28.3f, 34.7f, 40.9f, 46.7f};
        for (int i = 0; i < 8; ++i) erBaseTaps_[i] = sr * erMs[i] * 0.001f;

        const float fdnMs[4] = {29.3f, 37.1f, 43.9f, 53.3f};
        for (int i = 0; i < 4; ++i) {
            fdnBaseTaps_[i] = sr * fdnMs[i] * 0.001f;
            fdnLines_[i].init(static_cast<uint32_t>(fdnBaseTaps_[i] * 1.6f) + 16);
            fdnDampLp_[i].setCutoff(sr, 3600.0f);
            fdnMudHp_[i].setCutoff(sr, 190.0f);
        }
        preDelayL_.init(static_cast<uint32_t>(sr * 0.035f) + 8);
        preDelayR_.init(static_cast<uint32_t>(sr * 0.035f) + 8);
        preDelayBase_ = sr * 0.014f;

        cinemaAirL_.setPeaking(sr, 130.0f, 2.4f, 0.9f);
        cinemaAirR_.setPeaking(sr, 130.0f, 2.4f, 0.9f);
        reset();
    }

    void reset() {
        dialogueLp_.reset(); dialogueHp_.reset();
        cfLpL_.reset(); cfLpR_.reset();
        cfDelayL_.reset(); cfDelayR_.reset();
        erDelayL_.reset(); erDelayR_.reset();
        erDampLpL_.reset(); erDampLpR_.reset();
        preDelayL_.reset(); preDelayR_.reset();
        cinemaAirL_.reset(); cinemaAirR_.reset();
        for (int i = 0; i < 4; ++i) {
            fdnLines_[i].reset();
            fdnDampLp_[i].reset();
            fdnMudHp_[i].reset();
        }
    }

    inline void processFrame(
        float xL, float xR, const SignalAnalysis& sig,
        float intensity, float width, float depth, float frontRearPos,
        float roomSize, float earlyRefl, float crossfeed, int routeProfile,
        float& outL, float& outR
    ) {
        const bool isBuiltInSpeaker = (routeProfile == kRouteBuiltInSpeaker);
        const bool isAnySpeaker = (isBuiltInSpeaker || routeProfile == kRouteBluetoothSpeaker);

        const float mid = 0.5f * (xL + xR);
        const float side = 0.5f * (xL - xR);
        const float dialogue = dialogueHp_.process(dialogueLp_.process(mid));
        const float musicMid = mid - dialogue;

        const float widthGain = 0.85f + width * (1.05f + 0.25f * intensity);
        const float stageNorm = 1.0f / std::sqrt(0.75f + 0.25f * widthGain * widthGain);
        const float frontL = (dialogue * 1.02f + musicMid * (1.0f - 0.12f * width) + side * widthGain) * stageNorm;
        const float frontR = (dialogue * 1.02f + musicMid * (1.0f - 0.12f * width) - side * widthGain) * stageNorm;

        const float roomScale = 0.55f + roomSize * 0.90f;
        erDelayL_.push(erDampLpL_.process(frontL));
        erDelayR_.push(erDampLpR_.process(frontR));

        const float erL =
            0.29f * erDelayL_.readLinear(erBaseTaps_[0] * roomScale) +
            0.24f * erDelayR_.readLinear(erBaseTaps_[1] * roomScale) -
            0.19f * erDelayL_.readLinear(erBaseTaps_[2] * roomScale) +
            0.16f * erDelayR_.readLinear(erBaseTaps_[3] * roomScale) -
            0.13f * erDelayL_.readLinear(erBaseTaps_[4] * roomScale) +
            0.10f * erDelayR_.readLinear(erBaseTaps_[5] * roomScale) -
            0.08f * erDelayL_.readLinear(erBaseTaps_[6] * roomScale) +
            0.06f * erDelayR_.readLinear(erBaseTaps_[7] * roomScale);

        const float erR =
            0.29f * erDelayR_.readLinear(erBaseTaps_[0] * roomScale) +
            0.24f * erDelayL_.readLinear(erBaseTaps_[1] * roomScale) -
            0.19f * erDelayR_.readLinear(erBaseTaps_[2] * roomScale) +
            0.16f * erDelayL_.readLinear(erBaseTaps_[3] * roomScale) -
            0.13f * erDelayR_.readLinear(erBaseTaps_[4] * roomScale) +
            0.10f * erDelayL_.readLinear(erBaseTaps_[5] * roomScale) -
            0.08f * erDelayR_.readLinear(erBaseTaps_[6] * roomScale) +
            0.06f * erDelayL_.readLinear(erBaseTaps_[7] * roomScale);

        preDelayL_.push(frontL);
        preDelayR_.push(frontR);
        const float preTap = preDelayBase_ * (0.75f + 0.70f * roomSize);
        const float pdL = preDelayL_.readLinear(preTap);
        const float pdR = preDelayR_.readLinear(preTap);

        float d[4];
        for (int k = 0; k < 4; ++k) {
            const float raw = fdnLines_[k].readLinear(fdnBaseTaps_[k] * roomScale);
            d[k] = fdnMudHp_[k].process(fdnDampLp_[k].process(raw));
        }

        const float h0 = 0.5f * (d[0] + d[1] + d[2] + d[3]);
        const float h1 = 0.5f * (d[0] - d[1] + d[2] - d[3]);
        const float h2 = 0.5f * (d[0] + d[1] - d[2] - d[3]);
        const float h3 = 0.5f * (d[0] - d[1] - d[2] + d[3]);

        const float maxFb = isBuiltInSpeaker ? 0.48f : 0.66f;
        const float fb = clampf(0.36f + 0.24f * roomSize + 0.14f * depth, 0.26f, maxFb);
        const float inGain = 0.58f;

        fdnLines_[0].push(sanitizeSample(h0 * fb + pdL * inGain));
        fdnLines_[1].push(sanitizeSample(h1 * fb + pdR * inGain));
        fdnLines_[2].push(sanitizeSample(h2 * fb + (pdL - pdR) * 0.6f * inGain));
        fdnLines_[3].push(sanitizeSample(h3 * fb + (pdL + pdR) * 0.6f * inGain));

        const float revL = 0.76f * (d[0] + d[2] - d[1] * 0.40f);
        const float revR = 0.76f * (d[1] - d[2] + d[3] * 0.40f);

        const float seatAmbienceBias = 1.0f - 0.30f * clampf(frontRearPos, -1.0f, 1.0f);
        const float routeAmbScale = isBuiltInSpeaker ? 0.72f : ((routeProfile == kRouteBluetoothHeadphones) ? 0.88f : ((routeProfile == kRouteUnknownSystem) ? 0.90f : 1.0f));

        const float erMix = clampf(earlyRefl * (0.42f + 0.24f * intensity) * seatAmbienceBias * routeAmbScale, 0.0f, 0.58f);
        const float revMix = clampf((depth * (0.38f + 0.34f * intensity) + 0.14f * sig.dualMonoFactor) * seatAmbienceBias * routeAmbScale, 0.0f, 0.62f);

        const float directKeep = 1.0f / std::sqrt(1.0f + erMix * erMix + revMix * revMix * 1.15f);
        const float cL = cinemaAirL_.process(frontL * directKeep + erL * erMix + revL * revMix);
        const float cR = cinemaAirR_.process(frontR * directKeep + erR * erMix + revR * revMix);

        cfDelayL_.push(cfLpL_.process(cL));
        cfDelayR_.push(cfLpR_.process(cR));
        const float cfRouteScale = isAnySpeaker ? 0.0f : ((routeProfile == kRouteUnknownSystem) ? 0.50f : 1.0f);
        const float cfAmt = crossfeed * 0.34f * cfRouteScale;
        const float cfNorm = 1.0f / (1.0f + cfAmt * 0.60f);
        outL = (cL + cfAmt * cfDelayR_.readLinear(cfDelaySamples_)) * cfNorm;
        outR = (cR + cfAmt * cfDelayL_.readLinear(cfDelaySamples_)) * cfNorm;
    }

private:
    float sr_ = 48000.0f;
    OnePoleLP dialogueLp_;
    OnePoleHP dialogueHp_;
    OnePoleLP cfLpL_, cfLpR_;
    DelayLine cfDelayL_, cfDelayR_;
    float cfDelaySamples_ = 14.4f;

    DelayLine erDelayL_, erDelayR_;
    OnePoleLP erDampLpL_, erDampLpR_;
    float erBaseTaps_[8] = {0};

    DelayLine preDelayL_, preDelayR_;
    float preDelayBase_ = 672.0f;

    DelayLine fdnLines_[4];
    OnePoleLP fdnDampLp_[4];
    OnePoleHP fdnMudHp_[4];
    float fdnBaseTaps_[4] = {0};

    Biquad cinemaAirL_, cinemaAirR_;
};

/**
 * MODE 3: V31 Dedicated Adaptive Deep Space Engine
 * Driven by live SignalAnalysis (correlation, Mid/Side width, dual-mono index, transient activity,
 * and 3-band spectral balance) with smooth predictable intensity scaling and clean bounded FDN decay.
 */
class DeepSpaceProcessor {
public:
    void configure(float sr) {
        sr_ = sr;
        lowSplitL_.setCutoff(sr, 150.0f);
        lowSplitR_.setCutoff(sr, 150.0f);
        vocalLp_.setCutoff(sr, 3000.0f);
        vocalHp_.setCutoff(sr, 280.0f);

        apA1_.setAllpass(sr, 370.0f, 0.7071f);
        apA2_.setAllpass(sr, 1780.0f, 0.7071f);
        apB1_.setAllpass(sr, 820.0f, 0.7071f);
        apB2_.setAllpass(sr, 3900.0f, 0.7071f);

        frontPresence_.setPeaking(sr, 2900.0f, 1.8f, 1.3f);
        depthShelfL_.setHighShelf(sr, 3800.0f, -2.6f, 0.7071f);
        depthShelfR_.setHighShelf(sr, 3800.0f, -2.6f, 0.7071f);
        spaceAirL_.setHighShelf(sr, 8200.0f, 1.8f, 0.7071f);
        spaceAirR_.setHighShelf(sr, 8200.0f, 1.8f, 0.7071f);

        itdL_.init(static_cast<uint32_t>(sr * 0.004f) + 8);
        itdR_.init(static_cast<uint32_t>(sr * 0.004f) + 8);
        itdSamples_ = sr * 0.00042f;
        itdShadowL_.setCutoff(sr, 1800.0f);
        itdShadowR_.setCutoff(sr, 1800.0f);

        const uint32_t maxEr = static_cast<uint32_t>(sr * 0.080f) + 16;
        erL_.init(maxEr); erR_.init(maxEr);
        erDampL_.setCutoff(sr, 4800.0f);
        erDampR_.setCutoff(sr, 4800.0f);
        erHpL_.setCutoff(sr, 200.0f);
        erHpR_.setCutoff(sr, 200.0f);
        const float erLMs[6] = {6.3f, 11.7f, 17.3f, 22.9f, 28.7f, 34.3f};
        const float erRMs[6] = {7.1f, 12.9f, 18.7f, 24.7f, 30.3f, 36.1f};
        for (int i = 0; i < 6; ++i) {
            erTapsL_[i] = sr * erLMs[i] * 0.001f;
            erTapsR_[i] = sr * erRMs[i] * 0.001f;
        }

        preL_.init(static_cast<uint32_t>(sr * 0.032f) + 8);
        preR_.init(static_cast<uint32_t>(sr * 0.032f) + 8);
        preBase_ = sr * 0.011f;
        const float fdnMs[4] = {31.7f, 41.3f, 52.1f, 64.7f};
        for (int k = 0; k < 4; ++k) {
            fdnTaps_[k] = sr * fdnMs[k] * 0.001f;
            fdnLines_[k].init(static_cast<uint32_t>(fdnTaps_[k] * 1.55f) + 16);
            fdnDamp_[k].setCutoff(sr, 4200.0f);
            fdnHp_[k].setCutoff(sr, 220.0f);
        }

        reset();
    }

    void reset() {
        lowSplitL_.reset(); lowSplitR_.reset();
        vocalLp_.reset(); vocalHp_.reset();
        apA1_.reset(); apA2_.reset();
        apB1_.reset(); apB2_.reset();
        frontPresence_.reset();
        depthShelfL_.reset(); depthShelfR_.reset();
        spaceAirL_.reset(); spaceAirR_.reset();
        itdL_.reset(); itdR_.reset();
        itdShadowL_.reset(); itdShadowR_.reset();
        erL_.reset(); erR_.reset();
        erDampL_.reset(); erDampR_.reset();
        erHpL_.reset(); erHpR_.reset();
        preL_.reset(); preR_.reset();
        for (int k = 0; k < 4; ++k) {
            fdnLines_[k].reset();
            fdnDamp_[k].reset();
            fdnHp_[k].reset();
        }
    }

    inline void processFrame(
        float xL, float xR, const SignalAnalysis& sig,
        float intensity, float width, float depth, float frontRearPos,
        float roomSize, float earlyRefl, int routeProfile,
        float& outL, float& outR
    ) {
        const bool isBuiltInSpeaker = (routeProfile == kRouteBuiltInSpeaker);
        const bool isAnySpeaker = (isBuiltInSpeaker || routeProfile == kRouteBluetoothSpeaker);

        const float lowL = lowSplitL_.process(xL);
        const float lowR = lowSplitR_.process(xR);
        const float lowMid = 0.5f * (lowL + lowR);
        const float lowSide = 0.5f * (lowL - lowR) * 0.25f;

        const float hiL = xL - lowL;
        const float hiR = xR - lowR;
        const float mid = 0.5f * (hiL + hiR);
        const float side = 0.5f * (hiL - hiR);

        const float vocalMid = vocalHp_.process(vocalLp_.process(mid));
        const float nonVocalMid = mid - vocalMid;

        // Smooth PCM-adaptive modulation (no metadata dependence)
        const float narrowNeed = clampf((0.42f - sig.sideRatio) / 0.42f, 0.0f, 1.0f);
        // Crest-factor/compression boost helps brickwall-compressed tracks retain crisp spatial depth
        const float compAssist = 1.0f + 0.18f * sig.compressionFactor;
        const float adaptiveBoost = (0.82f + 0.58f * std::max(narrowNeed, sig.dualMonoFactor)) * compAssist;
        const float corrGuard = clampf((sig.correlation - 0.02f) / 0.58f, 0.25f, 1.0f);
        const float transientDuck = 1.0f - 0.28f * sig.transientActivity;
        const float spectralClean = clampf(1.08f - 0.35f * sig.lowBandRatio, 0.80f, 1.05f);

        const float effInt = clampf(intensity, 0.0f, 1.0f);
        const float effWidth = clampf(width, 0.0f, 1.0f);

        const float vocalFeed = 0.28f + 0.42f * sig.dualMonoFactor;
        const float decA = apA2_.process(apA1_.process(nonVocalMid + vocalMid * vocalFeed + side * 0.35f));
        const float decB = apB2_.process(apB1_.process(nonVocalMid + vocalMid * vocalFeed - side * 0.35f));
        const float orthoSide = 0.5f * (decA - decB);

        const float sideGain = (1.0f + effWidth * (1.20f + 1.25f * effInt)) * corrGuard;
        const float orthoGain = (0.14f + 0.88f * effInt) * adaptiveBoost * (0.35f + 0.65f * effWidth);
        const float sideNorm = 1.0f / std::sqrt(0.86f + 0.14f * sideGain * sideGain);
        const float spatialSide = (side * sideGain + orthoSide * orthoGain) * sideNorm;

        const float clearVocal = vocalMid * (1.0f - 0.30f * effInt) + frontPresence_.process(vocalMid) * (0.30f * effInt);
        const float stageL = clearVocal * 0.96f + nonVocalMid * (1.0f - 0.12f * effWidth) + spatialSide;
        const float stageR = clearVocal * 0.96f + nonVocalMid * (1.0f - 0.12f * effWidth) - spatialSide;

        itdL_.push(itdShadowL_.process(spatialSide));
        itdR_.push(itdShadowR_.process(-spatialSide));
        const float itdAmt = isAnySpeaker ? 0.0f : (0.18f * effInt);
        const float frontL = stageL + itdAmt * itdR_.readLinear(itdSamples_);
        const float frontR = stageR + itdAmt * itdL_.readLinear(itdSamples_);

        const float spaceScale = 0.65f + roomSize * 0.75f;
        const float depthSeedL = depthShelfL_.process(nonVocalMid * 0.65f + spatialSide * 1.10f);
        const float depthSeedR = depthShelfR_.process(nonVocalMid * 0.65f - spatialSide * 1.10f);

        erL_.push(erHpL_.process(erDampL_.process(depthSeedL)));
        erR_.push(erHpR_.process(erDampR_.process(depthSeedR)));

        const float erOutL =
            0.33f * erL_.readLinear(erTapsL_[0] * spaceScale) +
            0.27f * erR_.readLinear(erTapsR_[1] * spaceScale) -
            0.21f * erL_.readLinear(erTapsL_[2] * spaceScale) +
            0.16f * erR_.readLinear(erTapsR_[3] * spaceScale) -
            0.12f * erL_.readLinear(erTapsL_[4] * spaceScale) +
            0.09f * erR_.readLinear(erTapsR_[5] * spaceScale);
        const float erOutR =
            0.33f * erR_.readLinear(erTapsR_[0] * spaceScale) +
            0.27f * erL_.readLinear(erTapsL_[1] * spaceScale) -
            0.21f * erR_.readLinear(erTapsR_[2] * spaceScale) +
            0.16f * erL_.readLinear(erTapsL_[3] * spaceScale) -
            0.12f * erR_.readLinear(erTapsR_[4] * spaceScale) +
            0.09f * erL_.readLinear(erTapsL_[5] * spaceScale);

        preL_.push(depthSeedL);
        preR_.push(depthSeedR);
        const float pdL = preL_.readLinear(preBase_ * spaceScale);
        const float pdR = preR_.readLinear(preBase_ * spaceScale);

        float d[4];
        for (int k = 0; k < 4; ++k) {
            const float raw = fdnLines_[k].readLinear(fdnTaps_[k] * spaceScale);
            d[k] = fdnHp_[k].process(fdnDamp_[k].process(raw));
        }
        const float h0 = 0.5f * (d[0] + d[1] + d[2] + d[3]);
        const float h1 = 0.5f * (d[0] - d[1] + d[2] - d[3]);
        const float h2 = 0.5f * (d[0] + d[1] - d[2] - d[3]);
        const float h3 = 0.5f * (d[0] - d[1] - d[2] + d[3]);

        const float maxFb = isBuiltInSpeaker ? 0.44f : 0.58f;
        const float fb = clampf(0.32f + 0.16f * roomSize + 0.12f * depth, 0.24f, maxFb);
        const float inGain = 0.48f;
        fdnLines_[0].push(sanitizeSample(h0 * fb + pdL * inGain));
        fdnLines_[1].push(sanitizeSample(h1 * fb + pdR * inGain));
        fdnLines_[2].push(sanitizeSample(h2 * fb + (pdL - pdR) * 0.65f * inGain));
        fdnLines_[3].push(sanitizeSample(h3 * fb + (pdL + pdR) * 0.45f * inGain));

        const float fieldL = 0.68f * (d[0] + d[2] - 0.35f * d[1]);
        const float fieldR = 0.68f * (d[1] - d[2] + 0.35f * d[3]);

        const float depthBias = 1.0f - 0.28f * clampf(frontRearPos, -1.0f, 1.0f);
        const float routeScale = isBuiltInSpeaker ? 0.68f : ((routeProfile == kRouteBluetoothHeadphones) ? 0.90f : 1.0f);

        // Smooth predictable intensity response from 0% to 100%
        const float erMix = clampf((0.12f + 0.54f * earlyRefl) * (0.15f + 0.85f * effInt) * adaptiveBoost * depthBias * routeScale, 0.0f, 0.56f);
        const float fieldMix = clampf((0.12f + 0.58f * depth) * (0.15f + 0.85f * effInt) * transientDuck * spectralClean * depthBias * routeScale, 0.0f, 0.58f);

        const float directKeep = 1.0f / std::sqrt(1.0f + erMix * erMix + fieldMix * fieldMix);
        const float rawHiL = frontL * directKeep + erOutL * erMix + fieldL * fieldMix;
        const float rawHiR = frontR * directKeep + erOutR * erMix + fieldR * fieldMix;
        const float hiOutL = rawHiL * (1.0f - 0.65f * effInt) + spaceAirL_.process(rawHiL) * (0.65f * effInt);
        const float hiOutR = rawHiR * (1.0f - 0.65f * effInt) + spaceAirR_.process(rawHiR) * (0.65f * effInt);

        outL = (lowMid + lowSide) + hiOutL;
        outR = (lowMid - lowSide) + hiOutR;
    }

private:
    float sr_ = 48000.0f;
    OnePoleLP lowSplitL_, lowSplitR_;
    OnePoleLP vocalLp_;
    OnePoleHP vocalHp_;
    Biquad apA1_, apA2_, apB1_, apB2_;
    Biquad frontPresence_;
    Biquad depthShelfL_, depthShelfR_;
    Biquad spaceAirL_, spaceAirR_;

    DelayLine itdL_, itdR_;
    OnePoleLP itdShadowL_, itdShadowR_;
    float itdSamples_ = 20.1f;

    DelayLine erL_, erR_;
    OnePoleLP erDampL_, erDampR_;
    OnePoleHP erHpL_, erHpR_;
    float erTapsL_[6] = {0};
    float erTapsR_[6] = {0};

    DelayLine preL_, preR_;
    float preBase_ = 528.0f;
    DelayLine fdnLines_[4];
    OnePoleLP fdnDamp_[4];
    OnePoleHP fdnHp_[4];
    float fdnTaps_[4] = {0};
};

/**
 * Master V31 Spatial Audio DSP Engine.
 */
class SpatialAudioDspEngine {
public:
    static constexpr int kPcmChunkFrames = 512;

    SpatialAudioDspEngine() {
        configure(48000);
    }

    void configure(int sampleRateHz) {
        sampleRate_ = static_cast<float>(std::max(8000, std::min(sampleRateHz, 384000)));
        smoothCoeff_ = 1.0f - std::exp(-1.0f / (0.020f * sampleRate_));
        loudEnvCoeff_ = 1.0f - std::exp(-1.0f / (0.120f * sampleRate_));
        loudGainCoeff_ = 1.0f - std::exp(-1.0f / (0.080f * sampleRate_));

        analyzer_.configure(sampleRate_);
        wideStereo_.configure(sampleRate_);
        surround3d_.configure(sampleRate_);
        cinema_.configure(sampleRate_);
        deepSpace_.configure(sampleRate_);
        truePeakLimiter_.configure(sampleRate_);

        lastBassDb_ = -999.0f;
        lastRouteProfile_ = -1;
        lastModeForBass_ = -1;
        resetState();
    }

    /**
     * Smooth track-change transition: clears stale old-track delay/reverb tails without
     * snapping parameter smoothing, mode blend, or loudness-matching continuity.
     */
    void onTrackTransition() {
        dcHpL_.reset(); dcHpR_.reset();
        bassShelfL_.reset(); bassShelfR_.reset();
        wideStereo_.reset();
        surround3d_.reset();
        cinema_.reset();
        deepSpace_.reset();
        truePeakLimiter_.reset();
    }

    void resetState() {
        dcHpL_.reset(); dcHpR_.reset();
        bassShelfL_.reset(); bassShelfR_.reset();
        analyzer_.reset();
        wideStereo_.reset();
        surround3d_.reset();
        cinema_.reset();
        deepSpace_.reset();
        truePeakLimiter_.reset();

        dryPowerEnv_ = 1e-4f;
        wetPowerEnv_ = 1e-4f;
        loudnessMatchGain_ = 1.0f;

        curWet_ = targetEnabled_.load(std::memory_order_relaxed) ? 1.0f : 0.0f;
        activeMode_ = targetMode_.load(std::memory_order_relaxed);
        prevMode_ = activeMode_;
        modeBlend_ = 1.0f;

        curIntensity_ = targetIntensity_.load(std::memory_order_relaxed);
        curWidth_ = targetWidth_.load(std::memory_order_relaxed);
        curDepth_ = targetDepth_.load(std::memory_order_relaxed);
        curFrontRear_ = targetFrontRear_.load(std::memory_order_relaxed);
        curRoomSize_ = targetRoomSize_.load(std::memory_order_relaxed);
        curEarlyRefl_ = targetEarlyRefl_.load(std::memory_order_relaxed);
        curBass_ = targetBass_.load(std::memory_order_relaxed);
        curCrossfeed_ = targetCrossfeed_.load(std::memory_order_relaxed);

        lastBassDb_ = -999.0f;
        lastRouteProfile_ = -1;
        lastModeForBass_ = -1;
        updateRouteAndBassFilters(curBass_, targetRouteProfile_.load(std::memory_order_relaxed), activeMode_);
    }

    void setParameters(
        bool enabled,
        int mode,
        float spatialIntensity,
        float stereoWidth,
        float surroundDepth,
        float frontRearPosition,
        float roomSize,
        float earlyReflection,
        float bassEnhancement,
        float crossfeed,
        int routeProfile
    ) {
        targetEnabled_.store(enabled, std::memory_order_relaxed);
        targetMode_.store(std::max(kModeWideStereo, std::min(mode, kModeDeepSpace)), std::memory_order_relaxed);
        targetIntensity_.store(clampf(spatialIntensity, 0.0f, 1.0f), std::memory_order_relaxed);
        targetWidth_.store(clampf(stereoWidth, 0.0f, 1.0f), std::memory_order_relaxed);
        targetDepth_.store(clampf(surroundDepth, 0.0f, 1.0f), std::memory_order_relaxed);
        targetFrontRear_.store(clampf(frontRearPosition, -1.0f, 1.0f), std::memory_order_relaxed);
        targetRoomSize_.store(clampf(roomSize, 0.0f, 1.0f), std::memory_order_relaxed);
        targetEarlyRefl_.store(clampf(earlyReflection, 0.0f, 1.0f), std::memory_order_relaxed);
        targetBass_.store(clampf(bassEnhancement, 0.0f, 1.0f), std::memory_order_relaxed);
        targetCrossfeed_.store(clampf(crossfeed, 0.0f, 1.0f), std::memory_order_relaxed);
        targetRouteProfile_.store(
            std::max(kRouteWiredHeadphones, std::min(routeProfile, kRouteUnknownSystem)),
            std::memory_order_relaxed
        );
    }

    bool loadMultiPositionHrir(
        int positionCount,
        int tapCount,
        int provenance,
        const float* leftTapsFlat,
        const float* rightTapsFlat
    ) {
        const bool ok = surround3d_.loadMultiPositionHrir(positionCount, tapCount, provenance, leftTapsFlat, rightTapsFlat);
        hasMeasuredHrir_.store(surround3d_.hasMeasuredHrir(), std::memory_order_release);
        return ok;
    }

    void loadMeasuredHrir(const float* leftIr, const float* rightIr, int tapCount) {
        surround3d_.setMeasuredHrir(leftIr, rightIr, tapCount);
        hasMeasuredHrir_.store(surround3d_.hasMeasuredHrir(), std::memory_order_release);
    }

    bool hasMeasuredHrir() const {
        return hasMeasuredHrir_.load(std::memory_order_acquire);
    }

    bool hasMultiPositionBinauralBank() const {
        return surround3d_.hasMultiPositionBinauralBank();
    }

    int hrirProvenance() const {
        return surround3d_.hrirProvenance();
    }

    int binauralActivePositions() const {
        return surround3d_.binauralActivePositions();
    }

    int binauralTapCount() const {
        return surround3d_.binauralTapCount();
    }

    void renderDirectPositionForTest(int positionIndex, const float* monoIn, float* stereoOut, int frameCount) {
        surround3d_.renderDirectPositionForTest(positionIndex, monoIn, stereoOut, frameCount);
    }

    SpatialParams getParameters() const {
        SpatialParams p;
        p.enabled = targetEnabled_.load(std::memory_order_relaxed);
        p.mode = targetMode_.load(std::memory_order_relaxed);
        p.spatialIntensity = targetIntensity_.load(std::memory_order_relaxed);
        p.stereoWidth = targetWidth_.load(std::memory_order_relaxed);
        p.surroundDepth = targetDepth_.load(std::memory_order_relaxed);
        p.frontRearPosition = targetFrontRear_.load(std::memory_order_relaxed);
        p.roomSize = targetRoomSize_.load(std::memory_order_relaxed);
        p.earlyReflection = targetEarlyRefl_.load(std::memory_order_relaxed);
        p.bassEnhancement = targetBass_.load(std::memory_order_relaxed);
        p.crossfeed = targetCrossfeed_.load(std::memory_order_relaxed);
        p.routeProfile = targetRouteProfile_.load(std::memory_order_relaxed);
        return p;
    }

    void processFloat(const float* input, float* output, int frameCount, int inputChannels) {
        if (!input || !output || frameCount <= 0) return;
        if (inputChannels != 1 && inputChannels != 2) return;

        const bool wantEnabled = targetEnabled_.load(std::memory_order_relaxed);
        const float tgtWet = wantEnabled ? 1.0f : 0.0f;

        if (!wantEnabled && curWet_ < 1e-6f) {
            curWet_ = 0.0f;
            if (inputChannels == 2) {
                if (input != output) {
                    std::memcpy(output, input, static_cast<size_t>(frameCount) * 2 * sizeof(float));
                }
            } else {
                for (int i = 0; i < frameCount; ++i) {
                    const float m = input[i];
                    output[i * 2] = m;
                    output[i * 2 + 1] = m;
                }
            }
            return;
        }

        const int tgtMode = targetMode_.load(std::memory_order_relaxed);
        if (tgtMode != activeMode_) {
            prevMode_ = activeMode_;
            activeMode_ = tgtMode;
            modeBlend_ = 0.0f;
        }

        const float tgtIntensity = targetIntensity_.load(std::memory_order_relaxed);
        const float tgtWidth = targetWidth_.load(std::memory_order_relaxed);
        const float tgtDepth = targetDepth_.load(std::memory_order_relaxed);
        const float tgtFrontRear = targetFrontRear_.load(std::memory_order_relaxed);
        const float tgtRoomSize = targetRoomSize_.load(std::memory_order_relaxed);
        const float tgtEarlyRefl = targetEarlyRefl_.load(std::memory_order_relaxed);
        const float tgtBass = targetBass_.load(std::memory_order_relaxed);
        const float tgtCrossfeed = targetCrossfeed_.load(std::memory_order_relaxed);
        const int routeProfile = targetRouteProfile_.load(std::memory_order_relaxed);

        const float nextBass = curBass_ + (tgtBass - curBass_) * std::min(1.0f, smoothCoeff_ * frameCount);
        updateRouteAndBassFilters(nextBass, routeProfile, activeMode_);

        const float s = smoothCoeff_;
        const bool isMono = (inputChannels == 1);
        const float ceiling = (routeProfile == kRouteBluetoothHeadphones) ? 0.920f : ((routeProfile == kRouteUnknownSystem) ? 0.944f : 0.966f);

        for (int i = 0; i < frameCount; ++i) {
            const float dryL = sanitizeSample(isMono ? input[i] : input[i * 2]);
            const float dryR = sanitizeSample(isMono ? input[i] : input[i * 2 + 1]);

            curWet_ += s * (tgtWet - curWet_);
            curIntensity_ += s * (tgtIntensity - curIntensity_);
            curWidth_ += s * (tgtWidth - curWidth_);
            curDepth_ += s * (tgtDepth - curDepth_);
            curFrontRear_ += s * (tgtFrontRear - curFrontRear_);
            curRoomSize_ += s * (tgtRoomSize - curRoomSize_);
            curEarlyRefl_ += s * (tgtEarlyRefl - curEarlyRefl_);
            curBass_ += s * (tgtBass - curBass_);
            curCrossfeed_ += s * (tgtCrossfeed - curCrossfeed_);

            const float xL = bassShelfL_.process(dcHpL_.process(dryL));
            const float xR = bassShelfR_.process(dcHpR_.process(dryR));

            const SignalAnalysis& sig = analyzer_.analyze(dryL, dryR, isMono);

            float wetL = xL;
            float wetR = xR;
            runMode(activeMode_, xL, xR, sig, routeProfile, wetL, wetR);

            if (modeBlend_ < 0.9995f && prevMode_ != activeMode_) {
                float oldL = xL, oldR = xR;
                runMode(prevMode_, xL, xR, sig, routeProfile, oldL, oldR);
                modeBlend_ += s * (1.0f - modeBlend_);
                wetL = oldL + modeBlend_ * (wetL - oldL);
                wetR = oldR + modeBlend_ * (wetR - oldR);
            } else {
                modeBlend_ = 1.0f;
            }

            // Automatic Loudness-Matching Servo
            const float dryPow = 0.5f * (dryL * dryL + dryR * dryR);
            const float wetPow = 0.5f * (wetL * wetL + wetR * wetR);
            dryPowerEnv_ += loudEnvCoeff_ * (dryPow - dryPowerEnv_);
            wetPowerEnv_ += loudEnvCoeff_ * (wetPow - wetPowerEnv_);
            if (dryPowerEnv_ > 1e-6f && wetPowerEnv_ > 1e-6f) {
                const float ratio = std::sqrt(dryPowerEnv_ / wetPowerEnv_);
                const float targetMatch = clampf(ratio, 0.70f, 1.22f);
                loudnessMatchGain_ += loudGainCoeff_ * (targetMatch - loudnessMatchGain_);
            }
            wetL *= loudnessMatchGain_;
            wetR *= loudnessMatchGain_;

            const float preLimL = dryL + curWet_ * (wetL - dryL);
            const float preLimR = dryR + curWet_ * (wetR - dryR);

            float outL = 0.0f;
            float outR = 0.0f;
            truePeakLimiter_.processStereoSample(preLimL, preLimR, ceiling, outL, outR);

            output[i * 2] = outL;
            output[i * 2 + 1] = outR;
        }
    }

    void processPcm16(const int16_t* input, int16_t* output, int frameCount, int inputChannels) {
        if (!input || !output || frameCount <= 0) return;
        if (inputChannels != 1 && inputChannels != 2) return;

        const bool wantEnabled = targetEnabled_.load(std::memory_order_relaxed);
        if (!wantEnabled && curWet_ < 1e-6f) {
            curWet_ = 0.0f;
            if (inputChannels == 2) {
                if (input != output) {
                    std::memcpy(output, input, static_cast<size_t>(frameCount) * 2 * sizeof(int16_t));
                }
            } else {
                for (int i = 0; i < frameCount; ++i) {
                    const int16_t m = input[i];
                    output[i * 2] = m;
                    output[i * 2 + 1] = m;
                }
            }
            return;
        }

        constexpr float kInv32768 = 1.0f / 32768.0f;
        int framesRemaining = frameCount;
        int frameOffset = 0;

        while (framesRemaining > 0) {
            const int chunkFrames = (framesRemaining > kPcmChunkFrames) ? kPcmChunkFrames : framesRemaining;
            const int inSamples = chunkFrames * inputChannels;
            const int outSamples = chunkFrames * 2;
            const int16_t* inPtr = input + static_cast<size_t>(frameOffset) * static_cast<size_t>(inputChannels);
            int16_t* outPtr = output + static_cast<size_t>(frameOffset) * 2;

            for (int i = 0; i < inSamples; ++i) {
                pcmChunkIn_[i] = static_cast<float>(inPtr[i]) * kInv32768;
            }

            processFloat(pcmChunkIn_, pcmChunkOut_, chunkFrames, inputChannels);

            for (int i = 0; i < outSamples; ++i) {
                const float clamped = clampf(pcmChunkOut_[i], -1.0f, 1.0f);
                const int32_t q = static_cast<int32_t>(std::lrintf(clamped * 32767.0f));
                outPtr[i] = static_cast<int16_t>(std::max(-32768, std::min(32767, q)));
            }

            frameOffset += chunkFrames;
            framesRemaining -= chunkFrames;
        }
    }

private:
    inline void runMode(int mode, float xL, float xR, const SignalAnalysis& sig, int routeProfile, float& outL, float& outR) {
        switch (mode) {
            case kModeSurround3D:
                surround3d_.processFrame(
                    xL, xR, sig,
                    curIntensity_, curWidth_, curDepth_, curFrontRear_,
                    curRoomSize_, curEarlyRefl_, curCrossfeed_, routeProfile,
                    outL, outR
                );
                break;
            case kModeImmersiveCinema:
                cinema_.processFrame(
                    xL, xR, sig,
                    curIntensity_, curWidth_, curDepth_, curFrontRear_,
                    curRoomSize_, curEarlyRefl_, curCrossfeed_, routeProfile,
                    outL, outR
                );
                break;
            case kModeDeepSpace:
                deepSpace_.processFrame(
                    xL, xR, sig,
                    curIntensity_, curWidth_, curDepth_, curFrontRear_,
                    curRoomSize_, curEarlyRefl_, routeProfile,
                    outL, outR
                );
                break;
            case kModeWideStereo:
            default:
                wideStereo_.processFrame(
                    xL, xR, sig,
                    curIntensity_, curWidth_, curCrossfeed_, routeProfile,
                    outL, outR
                );
                break;
        }
    }

    void updateRouteAndBassFilters(float bassAmount, int routeProfile, int mode) {
        const bool isBuiltInSpeaker = (routeProfile == kRouteBuiltInSpeaker);
        const bool isBtSpeaker = (routeProfile == kRouteBluetoothSpeaker);
        const bool isUnknown = (routeProfile == kRouteUnknownSystem);
        const bool isDeepLowMode = (mode == kModeImmersiveCinema || mode == kModeDeepSpace);

        if (routeProfile != lastRouteProfile_ || mode != lastModeForBass_) {
            const float hpHz = isBuiltInSpeaker ? 58.0f : (isBtSpeaker ? 42.0f : (isUnknown ? 35.0f : 28.0f));
            dcHpL_.setHighPass(sampleRate_, hpHz, 0.7071f);
            dcHpR_.setHighPass(sampleRate_, hpHz, 0.7071f);
            lastRouteProfile_ = routeProfile;
            lastModeForBass_ = mode;
            lastBassDb_ = -999.0f;
        }

        const float shelfHz = isBuiltInSpeaker ? 115.0f : (isDeepLowMode ? 68.0f : 85.0f);
        const float maxDb = isBuiltInSpeaker ? 4.2f : (isUnknown ? (isDeepLowMode ? 6.5f : 5.5f) : (isDeepLowMode ? 8.0f : 6.5f));
        const float targetDb = clampf(bassAmount, 0.0f, 1.0f) * maxDb;
        if (std::fabs(targetDb - lastBassDb_) >= 0.05f) {
            bassShelfL_.setLowShelf(sampleRate_, shelfHz, targetDb, 0.72f);
            bassShelfR_.setLowShelf(sampleRate_, shelfHz, targetDb, 0.72f);
            lastBassDb_ = targetDb;
        }
    }

    float sampleRate_ = 48000.0f;
    float smoothCoeff_ = 0.001f;
    float loudEnvCoeff_ = 0.0002f;
    float loudGainCoeff_ = 0.0003f;
    float dryPowerEnv_ = 1e-4f;
    float wetPowerEnv_ = 1e-4f;
    float loudnessMatchGain_ = 1.0f;

    std::atomic<bool> targetEnabled_{false};
    std::atomic<int> targetMode_{kModeWideStereo};
    std::atomic<float> targetIntensity_{kDefaultSpatialIntensity};
    std::atomic<float> targetWidth_{kDefaultStereoWidth};
    std::atomic<float> targetDepth_{kDefaultSurroundDepth};
    std::atomic<float> targetFrontRear_{kDefaultFrontRearPosition};
    std::atomic<float> targetRoomSize_{kDefaultRoomSize};
    std::atomic<float> targetEarlyRefl_{kDefaultEarlyReflection};
    std::atomic<float> targetBass_{kDefaultBassEnhancement};
    std::atomic<float> targetCrossfeed_{kDefaultCrossfeed};
    std::atomic<int> targetRouteProfile_{kRouteUnknownSystem};
    std::atomic<bool> hasMeasuredHrir_{false};

    int activeMode_ = kModeWideStereo;
    int prevMode_ = kModeWideStereo;
    float modeBlend_ = 1.0f;

    float curWet_ = 0.0f;
    float curIntensity_ = kDefaultSpatialIntensity;
    float curWidth_ = kDefaultStereoWidth;
    float curDepth_ = kDefaultSurroundDepth;
    float curFrontRear_ = kDefaultFrontRearPosition;
    float curRoomSize_ = kDefaultRoomSize;
    float curEarlyRefl_ = kDefaultEarlyReflection;
    float curBass_ = kDefaultBassEnhancement;
    float curCrossfeed_ = kDefaultCrossfeed;

    float lastBassDb_ = -999.0f;
    int lastRouteProfile_ = -1;
    int lastModeForBass_ = -1;

    Biquad dcHpL_, dcHpR_;
    Biquad bassShelfL_, bassShelfR_;

    SpatialSignalAnalyzer analyzer_;
    WideStereoProcessor wideStereo_;
    Surround3DProcessor surround3d_;
    ImmersiveCinemaProcessor cinema_;
    DeepSpaceProcessor deepSpace_;
    SpatialTruePeakLimiter truePeakLimiter_;

    float pcmChunkIn_[kPcmChunkFrames * 2] = {0};
    float pcmChunkOut_[kPcmChunkFrames * 2] = {0};
};

} // namespace music_spatial
