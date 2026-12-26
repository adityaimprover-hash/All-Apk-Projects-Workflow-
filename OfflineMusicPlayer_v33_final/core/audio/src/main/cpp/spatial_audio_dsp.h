#pragma once

#include <algorithm>
#include <atomic>
#include <cmath>
#include <cstdint>
#include <cstring>
#include <mutex>
#include <vector>

namespace music_spatial {

constexpr float kPi = 3.14159265358979323846f;
constexpr float kTwoPi = 6.28318530717958647692f;

// Independent Spatial Audio DSP Mode IDs (must match Kotlin SpatialAudioMode.modeId)
constexpr int kModeWideStereo      = 0;
constexpr int kModeSurround3D      = 1;
constexpr int kModeImmersiveCinema = 2;

// Output Route Profile IDs (must match Kotlin SpatialOutputRoute.profileId 1:1)
constexpr int kRouteWiredHeadphones     = 0; // 28 Hz HPF, full binaural HRTF, -0.3 dBFS ceiling
constexpr int kRouteBluetoothHeadphones = 1; // 28 Hz HPF, binaural HRTF (0.92x), -0.7 dBFS codec headroom
constexpr int kRouteBuiltInSpeaker      = 2; // 58 Hz driver-protection HPF, 115 Hz shelf (4.2 dB max), crossfeed OFF
constexpr int kRouteBluetoothSpeaker    = 3; // 42 Hz sub-bass HPF, 85/68 Hz shelf, crossfeed OFF
constexpr int kRouteUnknownSystem       = 4; // 35 Hz neutral HPF, conservative HRTF (0.72x) & crossfeed (0.50x), -0.5 dBFS ceiling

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

inline float clampf(float v, float lo, float hi) {
    return (v < lo) ? lo : ((v > hi) ? hi : v);
}

inline float sanitizeSample(float s) {
    if (!std::isfinite(s)) return 0.0f;
    if (std::fabs(s) < 1e-24f) return 0.0f;
    return s;
}

/**
 * Direct Form II Transposed 2nd-order Biquad Filter.
 */
struct Biquad {
    float b0 = 1.0f, b1 = 0.0f, b2 = 0.0f;
    float a1 = 0.0f, a2 = 0.0f;
    float z1 = 0.0f, z2 = 0.0f;

    void reset() { z1 = 0.0f; z2 = 0.0f; }

    inline float process(float x) {
        const float y = b0 * x + z1;
        z1 = sanitizeSample(b1 * x - a1 * y + z2);
        z2 = sanitizeSample(b2 * x - a2 * y);
        return y;
    }

    void setBypass() {
        b0 = 1.0f; b1 = 0.0f; b2 = 0.0f; a1 = 0.0f; a2 = 0.0f;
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

struct FirConvolver {
    static constexpr int kMaxTaps = 128;
    float coeffs[kMaxTaps] = {0};
    float history[kMaxTaps] = {0};
    int tapCount = 0;
    int writeIdx = 0;

    void reset() {
        std::memset(history, 0, sizeof(history));
        writeIdx = 0;
    }

    void setImpulse(const float* ir, int count) {
        tapCount = std::max(0, std::min(count, kMaxTaps));
        for (int i = 0; i < tapCount; ++i) {
            coeffs[i] = sanitizeSample(ir[i]);
        }
        reset();
    }

    void clearImpulse() {
        tapCount = 0;
        reset();
    }

    inline float process(float x) {
        if (tapCount <= 0) return x;
        history[writeIdx] = x;
        float acc = 0.0f;
        int idx = writeIdx;
        for (int i = 0; i < tapCount; ++i) {
            acc += coeffs[i] * history[idx];
            idx = (idx == 0) ? (tapCount - 1) : (idx - 1);
        }
        writeIdx = (writeIdx + 1 >= tapCount) ? 0 : (writeIdx + 1);
        return sanitizeSample(acc);
    }
};

/**
 * MODE A: Dedicated Wide Stereo DSP Engine
 * - 3-band crossover (Low < 160 Hz mono-anchored, Vocal Mid 300-3.2 kHz protected, High Air)
 * - Mid/Side expansion + anti-symmetric phase-coherent allpass decorrelation in Side (100% mono sum safe)
 * - Gentle Bauer crossfeed (headphones only)
 */
class WideStereoProcessor {
public:
    void configure(float sr) {
        sr_ = sr;
        lowSplitL_.setCutoff(sr, 160.0f);
        lowSplitR_.setCutoff(sr, 160.0f);
        vocalBandLp_.setCutoff(sr, 3200.0f);
        vocalBandHp_.setCutoff(sr, 300.0f);
        apA1_.setAllpass(sr, 650.0f, 0.7071f);
        apA2_.setAllpass(sr, 2800.0f, 0.7071f);
        apB1_.setAllpass(sr, 1350.0f, 0.7071f);
        apB2_.setAllpass(sr, 5400.0f, 0.7071f);
        sideAirShelf_.setHighShelf(sr, 4500.0f, 2.2f, 0.7071f);
        crossfeedLpL_.setCutoff(sr, 700.0f);
        crossfeedLpR_.setCutoff(sr, 700.0f);
        cfDelayL_.init(static_cast<uint32_t>(sr * 0.002f) + 8);
        cfDelayR_.init(static_cast<uint32_t>(sr * 0.002f) + 8);
        cfDelaySamples_ = sr * 0.00028f;
        envAlpha_ = 1.0f - std::exp(-1.0f / (0.030f * sr));
        reset();
    }

    void reset() {
        lowSplitL_.reset(); lowSplitR_.reset();
        vocalBandLp_.reset(); vocalBandHp_.reset();
        apA1_.reset(); apA2_.reset();
        apB1_.reset(); apB2_.reset();
        sideAirShelf_.reset();
        crossfeedLpL_.reset(); crossfeedLpR_.reset();
        cfDelayL_.reset(); cfDelayR_.reset();
        midEnv_ = 0.0f;
        sideEnv_ = 0.0f;
    }

    inline void processFrame(
        float xL, float xR, bool isMono,
        float intensity, float width, float crossfeed, int routeProfile,
        float& outL, float& outR
    ) {
        const bool isSpeaker = (routeProfile == kRouteBuiltInSpeaker || routeProfile == kRouteBluetoothSpeaker);

        const float lowL = lowSplitL_.process(xL);
        const float lowR = lowSplitR_.process(xR);
        const float hiL = xL - lowL;
        const float hiR = xR - lowR;

        const float lowMid = 0.5f * (lowL + lowR);
        const float lowSide = 0.5f * (lowL - lowR) * (1.0f - 0.70f * clampf(intensity, 0.0f, 1.0f));

        const float hiMid = 0.5f * (hiL + hiR);
        const float hiSide = 0.5f * (hiL - hiR);

        const float vocalMid = vocalBandHp_.process(vocalBandLp_.process(hiMid));
        const float nonVocalMid = hiMid - vocalMid;

        midEnv_ += envAlpha_ * (std::fabs(vocalMid) - midEnv_);
        sideEnv_ += envAlpha_ * (std::fabs(hiSide) - sideEnv_);
        const float centerDominance = midEnv_ / (midEnv_ + sideEnv_ + 1e-4f);

        // Pure anti-symmetric decorrelation injected ONLY into Side (+d on L, -d on R => L+R = 2*Mid!)
        const float decA = apA2_.process(apA1_.process(nonVocalMid + hiSide * 0.35f));
        const float decB = apB2_.process(apB1_.process(nonVocalMid - hiSide * 0.35f));
        const float decorSide = 0.5f * (decA - decB);

        const float widthScale = isSpeaker ? 1.15f : 1.0f;
        const float effWidth = clampf(width * widthScale, 0.0f, 1.15f);
        const float effInt = clampf(intensity, 0.0f, 1.0f);

        const float sideGain = 0.75f + effWidth * (1.75f + 0.60f * effInt) * (1.0f - 0.10f * centerDominance);
        const float decorAmt = (isMono ? 0.72f : 0.48f) * effWidth * (0.50f + 0.50f * effInt);

        const float shapedSide = sideAirShelf_.process(hiSide * sideGain) + decorSide * decorAmt;
        const float keptMid = vocalMid * (1.0f - 0.04f * effWidth) + nonVocalMid * (1.0f - 0.16f * effWidth);

        const float sideNorm = 1.0f / std::sqrt(0.90f + 0.10f * sideGain * sideGain);
        const float finalSide = shapedSide * sideNorm;
        const float wL = (lowMid + lowSide) + keptMid + finalSide;
        const float wR = (lowMid - lowSide) + keptMid - finalSide;

        cfDelayL_.push(crossfeedLpL_.process(wL));
        cfDelayR_.push(crossfeedLpR_.process(wR));
        const float cfRouteScale = isSpeaker ? 0.0f : ((routeProfile == kRouteUnknownSystem) ? 0.50f : 1.0f);
        const float cfAmt = crossfeed * 0.22f * cfRouteScale;
        const float cfNorm = 1.0f / (1.0f + cfAmt * 0.60f);
        outL = (wL + cfAmt * cfDelayR_.readLinear(cfDelaySamples_)) * cfNorm;
        outR = (wR + cfAmt * cfDelayL_.readLinear(cfDelaySamples_)) * cfNorm;
    }

private:
    float sr_ = 48000.0f;
    OnePoleLP lowSplitL_, lowSplitR_;
    OnePoleLP vocalBandLp_;
    OnePoleHP vocalBandHp_;
    Biquad apA1_, apA2_, apB1_, apB2_;
    Biquad sideAirShelf_;
    OnePoleLP crossfeedLpL_, crossfeedLpR_;
    DelayLine cfDelayL_, cfDelayR_;
    float cfDelaySamples_ = 13.4f;
    float envAlpha_ = 0.001f;
    float midEnv_ = 0.0f;
    float sideEnv_ = 0.0f;
};

/**
 * MODE B: Dedicated 3D Surround Binaural HRTF Engine
 * - Optional measured HRIR FIR convolution (up to 128 taps)
 * - Approximate parametric HRTF (Woodworth ITD, head-shadowing ILD, Front/Rear pinna EQ)
 * - Virtual 4-channel (FL/FR/RL/RR) spatial field with Front/Rear positioning + 4-tap early reflections
 */
class Surround3DProcessor {
public:
    void configure(float sr) {
        sr_ = sr;
        const uint32_t maxItd = static_cast<uint32_t>(sr * 0.025f) + 16;
        frontItdL_.init(maxItd); frontItdR_.init(maxItd);
        rearDelayL_.init(maxItd); rearDelayR_.init(maxItd);
        cfDelayL_.init(static_cast<uint32_t>(sr * 0.003f) + 8);
        cfDelayR_.init(static_cast<uint32_t>(sr * 0.003f) + 8);

        const uint32_t maxEr = static_cast<uint32_t>(sr * 0.065f) + 16;
        erDelayL_.init(maxEr); erDelayR_.init(maxEr);

        frontShadowLpL_.setCutoff(sr, 1650.0f);
        frontShadowLpR_.setCutoff(sr, 1650.0f);
        rearShadowLpL_.setCutoff(sr, 1150.0f);
        rearShadowLpR_.setCutoff(sr, 1150.0f);
        cfLpL_.setCutoff(sr, 700.0f);
        cfLpR_.setCutoff(sr, 700.0f);
        erDampLpL_.setCutoff(sr, 4800.0f);
        erDampLpR_.setCutoff(sr, 4800.0f);

        frontPinnaPeakL_.setPeaking(sr, 3400.0f, 3.0f, 1.3f);
        frontPinnaPeakR_.setPeaking(sr, 3400.0f, 3.0f, 1.3f);
        frontPinnaNotchL_.setPeaking(sr, 7600.0f, -3.2f, 2.1f);
        frontPinnaNotchR_.setPeaking(sr, 7600.0f, -3.2f, 2.1f);

        rearPinnaShelfL_.setHighShelf(sr, 2400.0f, -6.0f, 0.7071f);
        rearPinnaShelfR_.setHighShelf(sr, 2400.0f, -6.0f, 0.7071f);
        rearPinnaResL_.setPeaking(sr, 1300.0f, 2.0f, 1.5f);
        rearPinnaResR_.setPeaking(sr, 1300.0f, 2.0f, 1.5f);

        frontItdSamples_ = sr * 0.000302f;
        rearDelayLSamples_ = sr * 0.0105f;
        rearDelayRSamples_ = sr * 0.0128f;
        cfDelaySamples_ = sr * 0.00030f;

        const float erMs[4] = {6.7f, 11.3f, 16.9f, 23.7f};
        for (int i = 0; i < 4; ++i) erBaseTaps_[i] = sr * erMs[i] * 0.001f;

        reset();
    }

    void reset() {
        frontItdL_.reset(); frontItdR_.reset();
        rearDelayL_.reset(); rearDelayR_.reset();
        cfDelayL_.reset(); cfDelayR_.reset();
        erDelayL_.reset(); erDelayR_.reset();
        frontShadowLpL_.reset(); frontShadowLpR_.reset();
        rearShadowLpL_.reset(); rearShadowLpR_.reset();
        cfLpL_.reset(); cfLpR_.reset();
        erDampLpL_.reset(); erDampLpR_.reset();
        frontPinnaPeakL_.reset(); frontPinnaPeakR_.reset();
        frontPinnaNotchL_.reset(); frontPinnaNotchR_.reset();
        rearPinnaShelfL_.reset(); rearPinnaShelfR_.reset();
        rearPinnaResL_.reset(); rearPinnaResR_.reset();
        measuredIrL_.reset(); measuredIrR_.reset();
    }

    void setMeasuredHrir(const float* leftIr, const float* rightIr, int tapCount) {
        if (leftIr && rightIr && tapCount > 0) {
            measuredIrL_.setImpulse(leftIr, tapCount);
            measuredIrR_.setImpulse(rightIr, tapCount);
            hasMeasuredHrir_ = true;
        } else {
            measuredIrL_.clearImpulse();
            measuredIrR_.clearImpulse();
            hasMeasuredHrir_ = false;
        }
    }

    bool hasMeasuredHrir() const { return hasMeasuredHrir_; }

    inline void processFrame(
        float xL, float xR, bool isMono,
        float intensity, float width, float depth, float frontRearPos,
        float roomSize, float earlyRefl, float crossfeed, int routeProfile,
        float& outL, float& outR
    ) {
        const bool isSpeaker = (routeProfile == kRouteBuiltInSpeaker || routeProfile == kRouteBluetoothSpeaker);
        const bool isBtHeadphones = (routeProfile == kRouteBluetoothHeadphones);

        const float hrtfScale = isSpeaker ? 0.35f : (isBtHeadphones ? 0.92f : ((routeProfile == kRouteUnknownSystem) ? 0.72f : 1.0f));
        const float effInt = clampf(intensity * hrtfScale, 0.0f, 1.0f);

        float srcL = xL;
        float srcR = xR;
        if (hasMeasuredHrir_ && !isSpeaker) {
            const float convL = measuredIrL_.process(xL);
            const float convR = measuredIrR_.process(xR);
            const float mix = clampf(effInt * 0.75f, 0.0f, 0.85f);
            srcL = xL * (1.0f - mix) + convL * mix;
            srcR = xR * (1.0f - mix) + convR * mix;
        }

        const float mid = 0.5f * (srcL + srcR);
        const float side = 0.5f * (srcL - srcR);
        const float wBoost = 0.85f + width * 0.95f;
        const float fL = mid + side * wBoost;
        const float fR = mid - side * wBoost;

        const float frNorm = clampf(frontRearPos, -1.0f, 1.0f);
        const float rearWeight = clampf(0.50f - 0.46f * frNorm, 0.04f, 0.96f);
        const float frontWeight = clampf(0.50f + 0.46f * frNorm, 0.04f, 0.96f);

        const float pinnaFrontL = frontPinnaNotchL_.process(frontPinnaPeakL_.process(fL));
        const float pinnaFrontR = frontPinnaNotchR_.process(frontPinnaPeakR_.process(fR));
        const float ipsiFL = fL * (1.0f - 0.75f * effInt) + pinnaFrontL * (0.75f * effInt);
        const float ipsiFR = fR * (1.0f - 0.75f * effInt) + pinnaFrontR * (0.75f * effInt);

        frontItdL_.push(frontShadowLpL_.process(fL));
        frontItdR_.push(frontShadowLpR_.process(fR));
        const float contraScale = isSpeaker ? 0.0f : (0.28f * effInt);
        const float binFrontL = (ipsiFL + contraScale * frontItdR_.readLinear(frontItdSamples_)) / (1.0f + contraScale * 0.6f);
        const float binFrontR = (ipsiFR + contraScale * frontItdL_.readLinear(frontItdSamples_)) / (1.0f + contraScale * 0.6f);

        const float rearSeedL = isMono ? (mid * 0.75f) : (side * 0.90f + mid * 0.35f);
        const float rearSeedR = isMono ? (-mid * 0.75f) : (-side * 0.90f + mid * 0.35f);
        const float rearPinnaL = rearPinnaResL_.process(rearPinnaShelfL_.process(rearSeedL));
        const float rearPinnaR = rearPinnaResR_.process(rearPinnaShelfR_.process(rearSeedR));

        rearDelayL_.push(rearPinnaL);
        rearDelayR_.push(rearPinnaR);
        const float roomScale = 0.65f + roomSize * 0.75f;
        const float rL = rearDelayL_.readLinear(rearDelayLSamples_ * roomScale);
        const float rR = rearDelayR_.readLinear(rearDelayRSamples_ * roomScale);
        const float binRearL = rL * 0.85f + rearShadowLpR_.process(rR) * (isSpeaker ? 0.08f : 0.24f);
        const float binRearR = rR * 0.85f + rearShadowLpL_.process(rL) * (isSpeaker ? 0.08f : 0.24f);

        const float rearMix = clampf((0.20f + 0.80f * depth) * rearWeight * (0.45f + 0.55f * effInt), 0.0f, 0.95f);
        const float frontGain = clampf(0.32f + 0.73f * frontWeight, 0.32f, 1.05f);
        const float stageNorm = 1.0f / std::sqrt(frontGain * frontGain + rearMix * rearMix * 0.85f);
        const float directL = (binFrontL * frontGain + binRearL * rearMix) * stageNorm;
        const float directR = (binFrontR * frontGain + binRearR * rearMix) * stageNorm;

        erDelayL_.push(erDampLpL_.process(directL));
        erDelayR_.push(erDampLpR_.process(directR));
        const float erL =
            0.36f * erDelayL_.readLinear(erBaseTaps_[0] * roomScale) +
            0.28f * erDelayR_.readLinear(erBaseTaps_[1] * roomScale) -
            0.21f * erDelayL_.readLinear(erBaseTaps_[2] * roomScale) +
            0.15f * erDelayR_.readLinear(erBaseTaps_[3] * roomScale);
        const float erR =
            0.36f * erDelayR_.readLinear(erBaseTaps_[0] * roomScale) +
            0.28f * erDelayL_.readLinear(erBaseTaps_[1] * roomScale) -
            0.21f * erDelayR_.readLinear(erBaseTaps_[2] * roomScale) +
            0.15f * erDelayL_.readLinear(erBaseTaps_[3] * roomScale);

        const float erMix = clampf(earlyRefl * (0.24f + 0.22f * depth) * (isSpeaker ? 0.70f : 1.0f), 0.0f, 0.45f);
        const float erNorm = 1.0f / std::sqrt(1.0f + erMix * erMix);
        const float sL = (directL + erL * erMix) * erNorm;
        const float sR = (directR + erR * erMix) * erNorm;

        cfDelayL_.push(cfLpL_.process(sL));
        cfDelayR_.push(cfLpR_.process(sR));
        const float cfRouteScale = isSpeaker ? 0.0f : ((routeProfile == kRouteUnknownSystem) ? 0.50f : 1.0f);
        const float cfAmt = crossfeed * 0.42f * cfRouteScale;
        const float cfNorm = 1.0f / (1.0f + cfAmt * 0.62f);
        outL = (sL + cfAmt * cfDelayR_.readLinear(cfDelaySamples_)) * cfNorm;
        outR = (sR + cfAmt * cfDelayL_.readLinear(cfDelaySamples_)) * cfNorm;
    }

private:
    float sr_ = 48000.0f;
    bool hasMeasuredHrir_ = false;
    FirConvolver measuredIrL_, measuredIrR_;

    DelayLine frontItdL_, frontItdR_;
    DelayLine rearDelayL_, rearDelayR_;
    DelayLine cfDelayL_, cfDelayR_;
    DelayLine erDelayL_, erDelayR_;

    OnePoleLP frontShadowLpL_, frontShadowLpR_;
    OnePoleLP rearShadowLpL_, rearShadowLpR_;
    OnePoleLP cfLpL_, cfLpR_;
    OnePoleLP erDampLpL_, erDampLpR_;

    Biquad frontPinnaPeakL_, frontPinnaPeakR_;
    Biquad frontPinnaNotchL_, frontPinnaNotchR_;
    Biquad rearPinnaShelfL_, rearPinnaShelfR_;
    Biquad rearPinnaResL_, rearPinnaResR_;

    float frontItdSamples_ = 14.5f;
    float rearDelayLSamples_ = 504.0f;
    float rearDelayRSamples_ = 614.0f;
    float cfDelaySamples_ = 14.4f;
    float erBaseTaps_[4] = {0};
};

/**
 * MODE C: Dedicated Immersive Cinema Room-Acoustics & FDN Reverb Engine
 * - Dialogue-preserving Front L/C/R stage expansion
 * - 8-tap Cinema Hall Early Reflections scaled dynamically by roomSize
 * - 4-channel Orthonormal Hadamard Feedback Delay Network (FDN) reverb with 3.6 kHz damping & 190 Hz HPF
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

        // Theater hall acoustic voicing: warm chest resonance & controlled high-freq screen diffusion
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
        float xL, float xR, bool isMono,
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
        const float revMix = clampf((depth * (0.38f + 0.34f * intensity) + (isMono ? 0.14f : 0.0f)) * seatAmbienceBias * routeAmbScale, 0.0f, 0.62f);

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
 * Master V26 Spatial Audio DSP Engine.
 */
class SpatialAudioDspEngine {
public:
    SpatialAudioDspEngine() {
        configure(48000);
    }

    void configure(int sampleRateHz) {
        sampleRate_ = static_cast<float>(std::max(8000, std::min(sampleRateHz, 384000)));
        smoothCoeff_ = 1.0f - std::exp(-1.0f / (0.020f * sampleRate_));
        limAttack_ = 1.0f - std::exp(-1.0f / (0.0005f * sampleRate_));
        limRelease_ = 1.0f - std::exp(-1.0f / (0.075f * sampleRate_));
        loudEnvCoeff_ = 1.0f - std::exp(-1.0f / (0.120f * sampleRate_));
        loudGainCoeff_ = 1.0f - std::exp(-1.0f / (0.080f * sampleRate_));

        wideStereo_.configure(sampleRate_);
        surround3d_.configure(sampleRate_);
        cinema_.configure(sampleRate_);

        lastBassDb_ = -999.0f;
        lastRouteProfile_ = -1;
        lastModeForBass_ = -1;
        resetState();
    }

    void resetState() {
        dcHpL_.reset(); dcHpR_.reset();
        bassShelfL_.reset(); bassShelfR_.reset();
        wideStereo_.reset();
        surround3d_.reset();
        cinema_.reset();
        limEnv_ = 1.0f;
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
        targetMode_.store(std::max(kModeWideStereo, std::min(mode, kModeImmersiveCinema)), std::memory_order_relaxed);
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

    void loadMeasuredHrir(const float* leftIr, const float* rightIr, int tapCount) {
        std::lock_guard<std::mutex> lock(hrirMutex_);
        surround3d_.setMeasuredHrir(leftIr, rightIr, tapCount);
        hasMeasuredHrir_.store(surround3d_.hasMeasuredHrir(), std::memory_order_relaxed);
    }

    bool hasMeasuredHrir() const {
        return hasMeasuredHrir_.load(std::memory_order_relaxed);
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

        std::unique_lock<std::mutex> hrirLock(hrirMutex_, std::try_to_lock);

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

            float wetL = xL;
            float wetR = xR;
            runMode(activeMode_, xL, xR, isMono, routeProfile, wetL, wetR);

            if (modeBlend_ < 0.9995f && prevMode_ != activeMode_) {
                float oldL = xL, oldR = xR;
                runMode(prevMode_, xL, xR, isMono, routeProfile, oldL, oldR);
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
                const float targetMatch = clampf(ratio, 0.72f, 1.18f);
                loudnessMatchGain_ += loudGainCoeff_ * (targetMatch - loudnessMatchGain_);
            }
            wetL *= loudnessMatchGain_;
            wetR *= loudnessMatchGain_;

            float outL = dryL + curWet_ * (wetL - dryL);
            float outR = dryR + curWet_ * (wetR - dryR);

            const float peak = std::max(std::fabs(outL), std::fabs(outR));
            const float threshold = ceiling * 0.93f;
            const float desiredGain = (peak > threshold) ? (threshold / peak) : 1.0f;
            const float coeff = (desiredGain < limEnv_) ? limAttack_ : limRelease_;
            limEnv_ += coeff * (desiredGain - limEnv_);

            outL = softClip(outL * limEnv_, threshold, ceiling);
            outR = softClip(outR * limEnv_, threshold, ceiling);

            output[i * 2] = outL;
            output[i * 2 + 1] = outR;
        }
    }

    static constexpr int kPcmChunkFrames = 512;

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
            const int16_t* chunkInPtr = input + static_cast<size_t>(frameOffset) * static_cast<size_t>(inputChannels);
            int16_t* chunkOutPtr = output + static_cast<size_t>(frameOffset) * 2;

            for (int i = 0; i < inSamples; ++i) {
                pcmChunkIn_[i] = static_cast<float>(chunkInPtr[i]) * kInv32768;
            }

            processFloat(pcmChunkIn_, pcmChunkOut_, chunkFrames, inputChannels);

            for (int i = 0; i < outSamples; ++i) {
                const float clamped = clampf(pcmChunkOut_[i], -1.0f, 1.0f);
                const int32_t q = static_cast<int32_t>(std::lrintf(clamped * 32767.0f));
                chunkOutPtr[i] = static_cast<int16_t>(std::max(-32768, std::min(32767, q)));
            }

            frameOffset += chunkFrames;
            framesRemaining -= chunkFrames;
        }
    }

private:
    inline void runMode(int mode, float xL, float xR, bool isMono, int routeProfile, float& outL, float& outR) {
        switch (mode) {
            case kModeSurround3D:
                surround3d_.processFrame(
                    xL, xR, isMono,
                    curIntensity_, curWidth_, curDepth_, curFrontRear_,
                    curRoomSize_, curEarlyRefl_, curCrossfeed_, routeProfile,
                    outL, outR
                );
                break;
            case kModeImmersiveCinema:
                cinema_.processFrame(
                    xL, xR, isMono,
                    curIntensity_, curWidth_, curDepth_, curFrontRear_,
                    curRoomSize_, curEarlyRefl_, curCrossfeed_, routeProfile,
                    outL, outR
                );
                break;
            case kModeWideStereo:
            default:
                wideStereo_.processFrame(
                    xL, xR, isMono,
                    curIntensity_, curWidth_, curCrossfeed_, routeProfile,
                    outL, outR
                );
                break;
        }
    }

    static inline float softClip(float x, float knee, float ceiling) {
        x = sanitizeSample(x);
        const float ax = std::fabs(x);
        if (ax <= knee) return x;
        const float span = std::max(ceiling - knee, 0.01f);
        const float excess = (ax - knee) / span;
        const float shaped = knee + span * std::tanh(excess);
        return (x >= 0.0f) ? shaped : -shaped;
    }

    void updateRouteAndBassFilters(float bassAmount, int routeProfile, int mode) {
        const bool isBuiltInSpeaker = (routeProfile == kRouteBuiltInSpeaker);
        const bool isBtSpeaker = (routeProfile == kRouteBluetoothSpeaker);
        const bool isUnknown = (routeProfile == kRouteUnknownSystem);
        const bool isCinema = (mode == kModeImmersiveCinema);

        if (routeProfile != lastRouteProfile_ || mode != lastModeForBass_) {
            const float hpHz = isBuiltInSpeaker ? 58.0f : (isBtSpeaker ? 42.0f : (isUnknown ? 35.0f : 28.0f));
            dcHpL_.setHighPass(sampleRate_, hpHz, 0.7071f);
            dcHpR_.setHighPass(sampleRate_, hpHz, 0.7071f);
            lastRouteProfile_ = routeProfile;
            lastModeForBass_ = mode;
            lastBassDb_ = -999.0f;
        }

        const float shelfHz = isBuiltInSpeaker ? 115.0f : (isCinema ? 68.0f : 85.0f);
        const float maxDb = isBuiltInSpeaker ? 4.2f : (isUnknown ? (isCinema ? 6.5f : 5.5f) : (isCinema ? 8.0f : 6.5f));
        const float targetDb = clampf(bassAmount, 0.0f, 1.0f) * maxDb;
        if (std::fabs(targetDb - lastBassDb_) >= 0.05f) {
            bassShelfL_.setLowShelf(sampleRate_, shelfHz, targetDb, 0.72f);
            bassShelfR_.setLowShelf(sampleRate_, shelfHz, targetDb, 0.72f);
            lastBassDb_ = targetDb;
        }
    }

    float sampleRate_ = 48000.0f;
    float smoothCoeff_ = 0.001f;
    float limAttack_ = 0.04f;
    float limRelease_ = 0.00025f;
    float limEnv_ = 1.0f;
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

    WideStereoProcessor wideStereo_;
    Surround3DProcessor surround3d_;
    ImmersiveCinemaProcessor cinema_;

    std::mutex hrirMutex_;
    float pcmChunkIn_[kPcmChunkFrames * 2] = {0};
    float pcmChunkOut_[kPcmChunkFrames * 2] = {0};
};

} // namespace music_spatial
