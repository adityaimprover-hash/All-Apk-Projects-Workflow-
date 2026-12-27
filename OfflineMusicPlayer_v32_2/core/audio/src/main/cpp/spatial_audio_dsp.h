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

// V32 Five Independent Spatial Audio Engine Modes (must match Kotlin SpatialAudioMode.modeId 1:1)
constexpr int kModeWideStereo = 0;
constexpr int kModeSurround3D = 1;
constexpr int kModeImmersive  = 2;
constexpr int kModeCinema     = 3;
constexpr int kModeDeepSpace  = 4;

// Output Route Profile IDs (must match Kotlin SpatialOutputRoute.profileId 1:1)
constexpr int kRouteWiredHeadphones     = 0;
constexpr int kRouteBluetoothHeadphones = 1;
constexpr int kRouteBuiltInSpeaker      = 2;
constexpr int kRouteBluetoothSpeaker    = 3;
constexpr int kRouteUnknownSystem       = 4;

// Canonical initial defaults matching V31 Kotlin SpatialAudioConfig.DEFAULT (PRESERVED UNCHANGED)
constexpr float kDefaultSpatialIntensity = 0.65f;
constexpr float kDefaultBassEnhancement  = 0.30f;

struct SpatialParams {
    bool enabled = false;
    int mode = kModeWideStereo;
    float spatialIntensity = kDefaultSpatialIntensity;
    float bassEnhancement = kDefaultBassEnhancement;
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
        for (int i = 0; i < tapCount; ++i) coeffs[i] = sanitizeSample(ir[i]);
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

class WideStereoProcessor {
public:
    void configure(float sr) {
        lowSplitL_.setCutoff(sr, 165.0f);
        lowSplitR_.setCutoff(sr, 165.0f);
        vocalBandLp_.setCutoff(sr, 3200.0f);
        vocalBandHp_.setCutoff(sr, 300.0f);
        apA1_.setAllpass(sr, 520.0f, 0.7071f);
        apA2_.setAllpass(sr, 2350.0f, 0.7071f);
        apB1_.setAllpass(sr, 1180.0f, 0.7071f);
        apB2_.setAllpass(sr, 5100.0f, 0.7071f);
        sideAirShelf_.setHighShelf(sr, 3800.0f, 3.2f, 0.7071f);
        sidePresPeak_.setPeaking(sr, 1800.0f, 2.2f, 1.1f);
        sideMicroDelayL_.init(static_cast<uint32_t>(sr * 0.004f) + 8);
        sideMicroDelayR_.init(static_cast<uint32_t>(sr * 0.004f) + 8);
        sideMicroSamples_ = sr * 0.00048f;
        envAlpha_ = 1.0f - std::exp(-1.0f / (0.025f * sr));
        reset();
    }

    void reset() {
        lowSplitL_.reset(); lowSplitR_.reset();
        vocalBandLp_.reset(); vocalBandHp_.reset();
        apA1_.reset(); apA2_.reset();
        apB1_.reset(); apB2_.reset();
        sideAirShelf_.reset(); sidePresPeak_.reset();
        sideMicroDelayL_.reset(); sideMicroDelayR_.reset();
        midEnv_ = 0.0f; sideEnv_ = 0.0f;
    }

    inline void processFrame(
        float xL, float xR, bool isMono,
        float intensity, int routeProfile,
        float& outL, float& outR
    ) {
        const bool isSpeaker = (routeProfile == kRouteBuiltInSpeaker || routeProfile == kRouteBluetoothSpeaker);
        const float amt = clampf(intensity, 0.0f, 1.0f);

        const float lowL = lowSplitL_.process(xL);
        const float lowR = lowSplitR_.process(xR);
        const float hiL = xL - lowL;
        const float hiR = xR - lowR;

        const float lowMid = 0.5f * (lowL + lowR);
        const float lowSide = 0.5f * (lowL - lowR) * (1.0f - 0.85f * amt);
        const float hiMid = 0.5f * (hiL + hiR);
        const float hiSide = 0.5f * (hiL - hiR);

        const float vocalMid = vocalBandHp_.process(vocalBandLp_.process(hiMid));
        const float nonVocalMid = hiMid - vocalMid;

        midEnv_ += envAlpha_ * (std::fabs(vocalMid) - midEnv_);
        sideEnv_ += envAlpha_ * (std::fabs(hiSide) - sideEnv_);
        const float centerDominance = midEnv_ / (midEnv_ + sideEnv_ + 1e-4f);

        const float decA = apA2_.process(apA1_.process(nonVocalMid + hiSide * 0.45f));
        const float decB = apB2_.process(apB1_.process(nonVocalMid - hiSide * 0.45f));
        const float decorSide = 0.5f * (decA - decB);

        const float spkBoost = isSpeaker ? 1.18f : 1.0f;
        const float sideGain = 1.0f + amt * 2.95f * spkBoost * (1.0f - 0.10f * centerDominance);
        const float decorAmt = (isMono ? 1.05f : 0.88f) * amt;

        const float enhancedSide = sideAirShelf_.process(sidePresPeak_.process(hiSide * sideGain)) + decorSide * decorAmt;
        const float keptMid = vocalMid * (1.0f - 0.01f * amt) + nonVocalMid * (1.0f - 0.24f * amt);

        const float sideNorm = 1.0f / std::sqrt(0.95f + 0.05f * sideGain * sideGain);
        const float finalSide = enhancedSide * sideNorm;

        sideMicroDelayL_.push(finalSide);
        sideMicroDelayR_.push(-finalSide);
        const float cueMix = amt * (isSpeaker ? 0.24f : 0.20f);
        const float sL = finalSide * (1.0f - cueMix) + sideMicroDelayL_.readLinear(sideMicroSamples_) * cueMix;
        const float sR = -finalSide * (1.0f - cueMix) + sideMicroDelayR_.readLinear(sideMicroSamples_) * cueMix;

        outL = (lowMid + lowSide) + keptMid + sL;
        outR = (lowMid - lowSide) + keptMid + sR;
    }

private:
    OnePoleLP lowSplitL_, lowSplitR_;
    OnePoleLP vocalBandLp_;
    OnePoleHP vocalBandHp_;
    Biquad apA1_, apA2_, apB1_, apB2_;
    Biquad sideAirShelf_;
    Biquad sidePresPeak_;
    DelayLine sideMicroDelayL_, sideMicroDelayR_;
    float sideMicroSamples_ = 23.0f;
    float envAlpha_ = 0.001f;
    float midEnv_ = 0.0f;
    float sideEnv_ = 0.0f;
};

class Surround3DSpatialProcessor {
public:
    void configure(float sr) {
        sr_ = sr;
        lowSplitL_.setCutoff(sr, 150.0f);
        lowSplitR_.setCutoff(sr, 150.0f);
        vocalLp_.setCutoff(sr, 3200.0f);
        vocalHp_.setCutoff(sr, 300.0f);

        const uint32_t maxItd = static_cast<uint32_t>(sr * 0.025f) + 16;
        frontItdL_.init(maxItd); frontItdR_.init(maxItd);
        rearItdL_.init(maxItd); rearItdR_.init(maxItd);
        rearDelayL_.init(maxItd); rearDelayR_.init(maxItd);
        cfDelayL_.init(static_cast<uint32_t>(sr * 0.003f) + 8);
        cfDelayR_.init(static_cast<uint32_t>(sr * 0.003f) + 8);

        frontShadowLpL_.setCutoff(sr, 1450.0f);
        frontShadowLpR_.setCutoff(sr, 1450.0f);
        rearShadowLpL_.setCutoff(sr, 980.0f);
        rearShadowLpR_.setCutoff(sr, 980.0f);
        cfLpL_.setCutoff(sr, 700.0f);
        cfLpR_.setCutoff(sr, 700.0f);

        frontPinnaPeakL_.setPeaking(sr, 3600.0f, 3.4f, 1.4f);
        frontPinnaPeakR_.setPeaking(sr, 3600.0f, 3.4f, 1.4f);
        frontPinnaNotchL_.setPeaking(sr, 7800.0f, -3.6f, 2.2f);
        frontPinnaNotchR_.setPeaking(sr, 7800.0f, -3.6f, 2.2f);

        rearPinnaShelfL_.setHighShelf(sr, 2200.0f, -6.5f, 0.7071f);
        rearPinnaShelfR_.setHighShelf(sr, 2200.0f, -6.5f, 0.7071f);
        rearPinnaResL_.setPeaking(sr, 1250.0f, 2.6f, 1.35f);
        rearPinnaResR_.setPeaking(sr, 1250.0f, 2.6f, 1.35f);

        elevCueL_.setPeaking(sr, 6400.0f, 2.0f, 1.6f);
        elevCueR_.setPeaking(sr, 6400.0f, 2.0f, 1.6f);

        const uint32_t maxEr = static_cast<uint32_t>(sr * 0.050f) + 16;
        erDelayL_.init(maxEr); erDelayR_.init(maxEr);
        erDampL_.setCutoff(sr, 4800.0f);
        erDampR_.setCutoff(sr, 4800.0f);
        const float erMs[6] = {5.9f, 10.3f, 15.1f, 20.9f, 26.3f, 32.7f};
        for (int i = 0; i < 6; ++i) erTaps_[i] = sr * erMs[i] * 0.001f;

        frontItdSamples_ = sr * 0.00038f;
        rearItdBase_     = sr * 0.00056f;
        rearDelayLBase_  = sr * 0.0089f;
        rearDelayRBase_  = sr * 0.0117f;
        cfDelaySamples_  = sr * 0.00030f;

        lfoPhaseInc_ = kTwoPi * 0.14f / sr;
        reset();
    }

    void reset() {
        lowSplitL_.reset(); lowSplitR_.reset();
        vocalLp_.reset(); vocalHp_.reset();
        frontItdL_.reset(); frontItdR_.reset();
        rearItdL_.reset(); rearItdR_.reset();
        rearDelayL_.reset(); rearDelayR_.reset();
        cfDelayL_.reset(); cfDelayR_.reset();
        frontShadowLpL_.reset(); frontShadowLpR_.reset();
        rearShadowLpL_.reset(); rearShadowLpR_.reset();
        cfLpL_.reset(); cfLpR_.reset();
        frontPinnaPeakL_.reset(); frontPinnaPeakR_.reset();
        frontPinnaNotchL_.reset(); frontPinnaNotchR_.reset();
        rearPinnaShelfL_.reset(); rearPinnaShelfR_.reset();
        rearPinnaResL_.reset(); rearPinnaResR_.reset();
        elevCueL_.reset(); elevCueR_.reset();
        erDelayL_.reset(); erDelayR_.reset();
        erDampL_.reset(); erDampR_.reset();
        measuredIrL_.reset(); measuredIrR_.reset();
        lfoPhase_ = 0.0f;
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
        float intensity, int routeProfile,
        float& outL, float& outR
    ) {
        const bool isSpeaker = (routeProfile == kRouteBuiltInSpeaker || routeProfile == kRouteBluetoothSpeaker);
        const bool isBtHeadphones = (routeProfile == kRouteBluetoothHeadphones);
        const float amt = clampf(intensity, 0.0f, 1.0f);

        lfoPhase_ += lfoPhaseInc_;
        if (lfoPhase_ >= kTwoPi) lfoPhase_ -= kTwoPi;
        const float moveSin = std::sin(lfoPhase_);
        const float moveCos = std::cos(lfoPhase_);

        const float hrtfScale = isSpeaker ? 0.62f : (isBtHeadphones ? 0.94f : ((routeProfile == kRouteUnknownSystem) ? 0.82f : 1.0f));
        const float effBinaural = clampf(amt * hrtfScale, 0.0f, 1.0f);

        float srcL = xL;
        float srcR = xR;
        if (hasMeasuredHrir_ && !isSpeaker) {
            const float cL = measuredIrL_.process(xL);
            const float cR = measuredIrR_.process(xR);
            const float mix = clampf(effBinaural * 0.78f, 0.0f, 0.85f);
            srcL = xL * (1.0f - mix) + cL * mix;
            srcR = xR * (1.0f - mix) + cR * mix;
        }

        const float lowL = lowSplitL_.process(srcL);
        const float lowR = lowSplitR_.process(srcR);
        const float hiL = srcL - lowL;
        const float hiR = srcR - lowR;

        const float lowMid = 0.5f * (lowL + lowR);
        const float lowSide = 0.5f * (lowL - lowR) * (1.0f - 0.75f * amt);
        const float hiMid = 0.5f * (hiL + hiR);
        const float hiSide = 0.5f * (hiL - hiR);
        const float vocalCenter = vocalHp_.process(vocalLp_.process(hiMid));
        const float nonVocalMid = hiMid - vocalCenter;

        const float frontSideGain = 1.0f + amt * (isSpeaker ? 1.25f : 1.05f);
        const float frontLIn = nonVocalMid * (1.0f - 0.15f * amt) + hiSide * frontSideGain;
        const float frontRIn = nonVocalMid * (1.0f - 0.15f * amt) - hiSide * frontSideGain;

        const float frontPinnaL = frontPinnaNotchL_.process(frontPinnaPeakL_.process(frontLIn));
        const float frontPinnaR = frontPinnaNotchR_.process(frontPinnaPeakR_.process(frontRIn));
        const float ipsiFL = frontLIn * (1.0f - 0.82f * effBinaural) + frontPinnaL * (0.82f * effBinaural);
        const float ipsiFR = frontRIn * (1.0f - 0.82f * effBinaural) + frontPinnaR * (0.82f * effBinaural);

        frontItdL_.push(frontShadowLpL_.process(frontLIn));
        frontItdR_.push(frontShadowLpR_.process(frontRIn));
        const float contraFront = isSpeaker ? 0.0f : (0.30f * effBinaural);
        const float binFrontL = (ipsiFL + contraFront * frontItdR_.readLinear(frontItdSamples_)) / (1.0f + contraFront * 0.58f);
        const float binFrontR = (ipsiFR + contraFront * frontItdL_.readLinear(frontItdSamples_)) / (1.0f + contraFront * 0.58f);

        const float orbitBias = 0.14f * amt * moveCos;
        const float rearSeedL = isMono ? (nonVocalMid * 0.88f + vocalCenter * 0.25f)
                                       : (hiSide * (1.05f + orbitBias) + nonVocalMid * 0.42f);
        const float rearSeedR = isMono ? (-nonVocalMid * 0.88f - vocalCenter * 0.25f)
                                       : (-hiSide * (1.05f - orbitBias) + nonVocalMid * 0.42f);

        const float rearPinnaL = rearPinnaResL_.process(rearPinnaShelfL_.process(rearSeedL));
        const float rearPinnaR = rearPinnaResR_.process(rearPinnaShelfR_.process(rearSeedR));

        const float depthShiftSamples = sr_ * 0.00085f * amt * moveSin;
        rearDelayL_.push(rearPinnaL);
        rearDelayR_.push(rearPinnaR);
        const float rL = rearDelayL_.readLinear(rearDelayLBase_ + depthShiftSamples);
        const float rR = rearDelayR_.readLinear(rearDelayRBase_ - depthShiftSamples * 0.7f);

        rearItdL_.push(rearShadowLpL_.process(rL));
        rearItdR_.push(rearShadowLpR_.process(rR));
        const float rearItdDyn = rearItdBase_ + sr_ * 0.00006f * moveCos;
        const float contraRear = isSpeaker ? 0.05f : (0.28f * effBinaural);
        const float binRearL = rL * 0.88f + contraRear * rearItdR_.readLinear(rearItdDyn);
        const float binRearR = rR * 0.88f + contraRear * rearItdL_.readLinear(rearItdDyn);

        const float elevL = elevCueL_.process(hiSide * 0.24f * amt);
        const float elevR = elevCueR_.process(-hiSide * 0.24f * amt);

        const float rearMix = clampf(amt * (0.68f + 0.14f * moveSin), 0.0f, 0.82f);
        const float stageNorm = 1.0f / std::sqrt(1.0f + rearMix * rearMix * 0.82f);
        const float directL = (lowMid + lowSide) + vocalCenter + (binFrontL + binRearL * rearMix + elevL) * stageNorm;
        const float directR = (lowMid - lowSide) + vocalCenter + (binFrontR + binRearR * rearMix + elevR) * stageNorm;

        erDelayL_.push(erDampL_.process(directL - vocalCenter * 0.35f * amt));
        erDelayR_.push(erDampR_.process(directR - vocalCenter * 0.35f * amt));
        const float erL =
            0.31f * erDelayL_.readLinear(erTaps_[0]) +
            0.25f * erDelayR_.readLinear(erTaps_[1]) -
            0.19f * erDelayL_.readLinear(erTaps_[2]) +
            0.15f * erDelayR_.readLinear(erTaps_[3]) -
            0.11f * erDelayL_.readLinear(erTaps_[4]) +
            0.08f * erDelayR_.readLinear(erTaps_[5]);
        const float erR =
            0.31f * erDelayR_.readLinear(erTaps_[0]) +
            0.25f * erDelayL_.readLinear(erTaps_[1]) -
            0.19f * erDelayR_.readLinear(erTaps_[2]) +
            0.15f * erDelayL_.readLinear(erTaps_[3]) -
            0.11f * erDelayR_.readLinear(erTaps_[4]) +
            0.08f * erDelayL_.readLinear(erTaps_[5]);

        const float erMix = clampf(amt * (isSpeaker ? 0.26f : 0.34f), 0.0f, 0.40f);
        const float erNorm = 1.0f / std::sqrt(1.0f + erMix * erMix);
        const float sL = (directL + erL * erMix) * erNorm;
        const float sR = (directR + erR * erMix) * erNorm;

        cfDelayL_.push(cfLpL_.process(sL));
        cfDelayR_.push(cfLpR_.process(sR));
        const float cfRoute = isSpeaker ? 0.0f : ((routeProfile == kRouteUnknownSystem) ? 0.50f : 1.0f);
        const float cfAmt = amt * 0.16f * cfRoute;
        const float cfNorm = 1.0f / (1.0f + cfAmt * 0.58f);
        outL = (sL + cfAmt * cfDelayR_.readLinear(cfDelaySamples_)) * cfNorm;
        outR = (sR + cfAmt * cfDelayL_.readLinear(cfDelaySamples_)) * cfNorm;
    }

private:
    float sr_ = 48000.0f;
    bool hasMeasuredHrir_ = false;
    FirConvolver measuredIrL_, measuredIrR_;

    OnePoleLP lowSplitL_, lowSplitR_;
    OnePoleLP vocalLp_;
    OnePoleHP vocalHp_;

    DelayLine frontItdL_, frontItdR_;
    DelayLine rearItdL_, rearItdR_;
    DelayLine rearDelayL_, rearDelayR_;
    DelayLine cfDelayL_, cfDelayR_;
    DelayLine erDelayL_, erDelayR_;

    OnePoleLP frontShadowLpL_, frontShadowLpR_;
    OnePoleLP rearShadowLpL_, rearShadowLpR_;
    OnePoleLP cfLpL_, cfLpR_;
    OnePoleLP erDampL_, erDampR_;

    Biquad frontPinnaPeakL_, frontPinnaPeakR_;
    Biquad frontPinnaNotchL_, frontPinnaNotchR_;
    Biquad rearPinnaShelfL_, rearPinnaShelfR_;
    Biquad rearPinnaResL_, rearPinnaResR_;
    Biquad elevCueL_, elevCueR_;

    float frontItdSamples_ = 18.2f;
    float rearItdBase_ = 26.8f;
    float rearDelayLBase_ = 427.0f;
    float rearDelayRBase_ = 561.0f;
    float cfDelaySamples_ = 14.4f;
    float erTaps_[6] = {0};

    float lfoPhase_ = 0.0f;
    float lfoPhaseInc_ = 0.000018f;
};

class ImmersiveSurroundProcessor {
public:
    void configure(float sr) {
        vocalLp_.setCutoff(sr, 3300.0f);
        vocalHp_.setCutoff(sr, 300.0f);
        cfDelayL_.init(static_cast<uint32_t>(sr * 0.003f) + 8);
        cfDelayR_.init(static_cast<uint32_t>(sr * 0.003f) + 8);
        cfLpL_.setCutoff(sr, 700.0f);
        cfLpR_.setCutoff(sr, 700.0f);
        cfDelaySamples_ = sr * 0.00028f;

        const uint32_t maxEr = static_cast<uint32_t>(sr * 0.060f) + 16;
        erDelayL_.init(maxEr); erDelayR_.init(maxEr);
        erDampLpL_.setCutoff(sr, 4900.0f);
        erDampLpR_.setCutoff(sr, 4900.0f);
        const float erMs[8] = {7.1f, 11.7f, 16.3f, 21.1f, 26.3f, 31.7f, 36.9f, 42.3f};
        for (int i = 0; i < 8; ++i) erBaseTaps_[i] = sr * erMs[i] * 0.001f;

        preDelayL_.init(static_cast<uint32_t>(sr * 0.025f) + 8);
        preDelayR_.init(static_cast<uint32_t>(sr * 0.025f) + 8);
        preDelaySamples_ = sr * 0.011f;

        const float fdnMs[4] = {19.3f, 25.7f, 32.9f, 40.1f};
        for (int k = 0; k < 4; ++k) {
            fdnTaps_[k] = sr * fdnMs[k] * 0.001f;
            fdnLines_[k].init(static_cast<uint32_t>(fdnTaps_[k] * 1.25f) + 16);
            fdnDamp_[k].setCutoff(sr, 4400.0f);
            fdnHp_[k].setCutoff(sr, 210.0f);
        }

        apDiffL_.setAllpass(sr, 820.0f, 0.7071f);
        apDiffR_.setAllpass(sr, 1640.0f, 0.7071f);
        reset();
    }

    void reset() {
        vocalLp_.reset(); vocalHp_.reset();
        cfDelayL_.reset(); cfDelayR_.reset();
        cfLpL_.reset(); cfLpR_.reset();
        erDelayL_.reset(); erDelayR_.reset();
        erDampLpL_.reset(); erDampLpR_.reset();
        preDelayL_.reset(); preDelayR_.reset();
        apDiffL_.reset(); apDiffR_.reset();
        for (int k = 0; k < 4; ++k) {
            fdnLines_[k].reset();
            fdnDamp_[k].reset();
            fdnHp_[k].reset();
        }
    }

    inline void processFrame(
        float xL, float xR, bool isMono,
        float intensity, int routeProfile,
        float& outL, float& outR
    ) {
        const bool isSpeaker = (routeProfile == kRouteBuiltInSpeaker || routeProfile == kRouteBluetoothSpeaker);
        const float amt = clampf(intensity, 0.0f, 1.0f);

        const float mid = 0.5f * (xL + xR);
        const float side = 0.5f * (xL - xR);
        const float vocal = vocalHp_.process(vocalLp_.process(mid));
        const float nonVocalMid = mid - vocal;

        const float spread = 0.5f * (apDiffL_.process(nonVocalMid + side * 0.35f) - apDiffR_.process(nonVocalMid - side * 0.35f));
        const float sideGain = 1.0f + amt * (isSpeaker ? 1.35f : 1.25f);
        const float stageNorm = 1.0f / std::sqrt(0.84f + 0.16f * sideGain * sideGain);
        const float expSide = (side * sideGain + spread * amt * (isMono ? 0.65f : 0.38f)) * stageNorm;

        const float directL = vocal + nonVocalMid * (1.0f - 0.10f * amt) + expSide;
        const float directR = vocal + nonVocalMid * (1.0f - 0.10f * amt) - expSide;

        erDelayL_.push(erDampLpL_.process(directL - vocal * 0.20f * amt));
        erDelayR_.push(erDampLpR_.process(directR - vocal * 0.20f * amt));
        const float erL =
            0.29f * erDelayL_.readLinear(erBaseTaps_[0]) +
            0.24f * erDelayR_.readLinear(erBaseTaps_[1]) -
            0.19f * erDelayL_.readLinear(erBaseTaps_[2]) +
            0.16f * erDelayR_.readLinear(erBaseTaps_[3]) -
            0.13f * erDelayL_.readLinear(erBaseTaps_[4]) +
            0.10f * erDelayR_.readLinear(erBaseTaps_[5]) -
            0.08f * erDelayL_.readLinear(erBaseTaps_[6]) +
            0.06f * erDelayR_.readLinear(erBaseTaps_[7]);
        const float erR =
            0.29f * erDelayR_.readLinear(erBaseTaps_[0]) +
            0.24f * erDelayL_.readLinear(erBaseTaps_[1]) -
            0.19f * erDelayR_.readLinear(erBaseTaps_[2]) +
            0.16f * erDelayL_.readLinear(erBaseTaps_[3]) -
            0.13f * erDelayR_.readLinear(erBaseTaps_[4]) +
            0.10f * erDelayL_.readLinear(erBaseTaps_[5]) -
            0.08f * erDelayR_.readLinear(erBaseTaps_[6]) +
            0.06f * erDelayL_.readLinear(erBaseTaps_[7]);

        preDelayL_.push(directL - vocal * 0.28f * amt);
        preDelayR_.push(directR - vocal * 0.28f * amt);
        const float pdL = preDelayL_.readLinear(preDelaySamples_);
        const float pdR = preDelayR_.readLinear(preDelaySamples_);

        float d[4];
        for (int k = 0; k < 4; ++k) {
            d[k] = fdnHp_[k].process(fdnDamp_[k].process(fdnLines_[k].readLinear(fdnTaps_[k])));
        }
        const float h0 = 0.5f * (d[0] + d[1] + d[2] + d[3]);
        const float h1 = 0.5f * (d[0] - d[1] + d[2] - d[3]);
        const float h2 = 0.5f * (d[0] + d[1] - d[2] - d[3]);
        const float h3 = 0.5f * (d[0] - d[1] - d[2] + d[3]);

        const float fb = isSpeaker ? 0.44f : (0.46f + 0.12f * amt);
        const float inGain = 0.54f;
        fdnLines_[0].push(sanitizeSample(h0 * fb + pdL * inGain));
        fdnLines_[1].push(sanitizeSample(h1 * fb + pdR * inGain));
        fdnLines_[2].push(sanitizeSample(h2 * fb + (pdL - pdR) * 0.60f * inGain));
        fdnLines_[3].push(sanitizeSample(h3 * fb + (pdL + pdR) * 0.60f * inGain));

        const float diffL = 0.72f * (d[0] + d[2] - 0.36f * d[1]);
        const float diffR = 0.72f * (d[1] - d[2] + 0.36f * d[3]);

        const float routeScale = isSpeaker ? 0.86f : 1.0f;
        const float erMix = clampf(amt * 0.46f * routeScale, 0.0f, 0.52f);
        const float diffMix = clampf(amt * (isMono ? 0.46f : 0.40f) * routeScale, 0.0f, 0.48f);
        const float envNorm = 1.0f / std::sqrt(1.0f + erMix * erMix + diffMix * diffMix);
        const float sL = (directL + erL * erMix + diffL * diffMix) * envNorm;
        const float sR = (directR + erR * erMix + diffR * diffMix) * envNorm;

        cfDelayL_.push(cfLpL_.process(sL));
        cfDelayR_.push(cfLpR_.process(sR));
        const float cfRoute = isSpeaker ? 0.0f : ((routeProfile == kRouteUnknownSystem) ? 0.50f : 1.0f);
        const float cfAmt = amt * 0.16f * cfRoute;
        const float cfNorm = 1.0f / (1.0f + cfAmt * 0.58f);
        outL = (sL + cfAmt * cfDelayR_.readLinear(cfDelaySamples_)) * cfNorm;
        outR = (sR + cfAmt * cfDelayL_.readLinear(cfDelaySamples_)) * cfNorm;
    }

private:
    OnePoleLP vocalLp_;
    OnePoleHP vocalHp_;
    DelayLine cfDelayL_, cfDelayR_;
    OnePoleLP cfLpL_, cfLpR_;
    float cfDelaySamples_ = 13.4f;

    DelayLine erDelayL_, erDelayR_;
    OnePoleLP erDampLpL_, erDampLpR_;
    float erBaseTaps_[8] = {0};

    DelayLine preDelayL_, preDelayR_;
    float preDelaySamples_ = 528.0f;

    DelayLine fdnLines_[4];
    OnePoleLP fdnDamp_[4];
    OnePoleHP fdnHp_[4];
    float fdnTaps_[4] = {0};

    Biquad apDiffL_, apDiffR_;
};

class CinemaSpatialProcessor {
public:
    void configure(float sr) {
        dialogueLp_.setCutoff(sr, 3600.0f);
        dialogueHp_.setCutoff(sr, 260.0f);
        dialoguePres_.setPeaking(sr, 2800.0f, 2.6f, 1.35f);
        dialogueBody_.setPeaking(sr, 1550.0f, 1.2f, 1.4f);

        cfLpL_.setCutoff(sr, 700.0f);
        cfLpR_.setCutoff(sr, 700.0f);
        cfDelayL_.init(static_cast<uint32_t>(sr * 0.003f) + 8);
        cfDelayR_.init(static_cast<uint32_t>(sr * 0.003f) + 8);
        cfDelaySamples_ = sr * 0.00028f;

        const uint32_t maxEr = static_cast<uint32_t>(sr * 0.080f) + 16;
        erDelayL_.init(maxEr); erDelayR_.init(maxEr);
        erDampLpL_.setCutoff(sr, 4400.0f);
        erDampLpR_.setCutoff(sr, 4400.0f);

        const float erMs[8] = {8.3f, 12.7f, 17.9f, 23.3f, 29.1f, 35.3f, 41.7f, 47.3f};
        for (int i = 0; i < 8; ++i) erBaseTaps_[i] = sr * erMs[i] * 0.001f;

        const float fdnMs[4] = {29.3f, 37.1f, 43.9f, 53.3f};
        for (int i = 0; i < 4; ++i) {
            fdnBaseTaps_[i] = sr * fdnMs[i] * 0.001f;
            fdnLines_[i].init(static_cast<uint32_t>(fdnBaseTaps_[i] * 1.4f) + 16);
            fdnDampLp_[i].setCutoff(sr, 3700.0f);
            fdnMudHp_[i].setCutoff(sr, 185.0f);
        }

        preDelayL_.init(static_cast<uint32_t>(sr * 0.032f) + 8);
        preDelayR_.init(static_cast<uint32_t>(sr * 0.032f) + 8);
        preDelaySamples_ = sr * 0.018f;

        cinemaWarmL_.setPeaking(sr, 120.0f, 2.6f, 0.9f);
        cinemaWarmR_.setPeaking(sr, 120.0f, 2.6f, 0.9f);
        reset();
    }

    void reset() {
        dialogueLp_.reset(); dialogueHp_.reset();
        dialoguePres_.reset(); dialogueBody_.reset();
        cfLpL_.reset(); cfLpR_.reset();
        cfDelayL_.reset(); cfDelayR_.reset();
        erDelayL_.reset(); erDelayR_.reset();
        erDampLpL_.reset(); erDampLpR_.reset();
        preDelayL_.reset(); preDelayR_.reset();
        cinemaWarmL_.reset(); cinemaWarmR_.reset();
        for (int i = 0; i < 4; ++i) {
            fdnLines_[i].reset();
            fdnDampLp_[i].reset();
            fdnMudHp_[i].reset();
        }
    }

    inline void processFrame(
        float xL, float xR, bool isMono,
        float intensity, int routeProfile,
        float& outL, float& outR
    ) {
        const bool isBuiltInSpeaker = (routeProfile == kRouteBuiltInSpeaker);
        const bool isAnySpeaker = (isBuiltInSpeaker || routeProfile == kRouteBluetoothSpeaker);
        const float amt = clampf(intensity, 0.0f, 1.0f);

        const float mid = 0.5f * (xL + xR);
        const float side = 0.5f * (xL - xR);

        const float rawDialogue = dialogueHp_.process(dialogueLp_.process(mid));
        const float shapedDialogue = dialogueBody_.process(dialoguePres_.process(rawDialogue));
        const float dialogue = rawDialogue + amt * 0.72f * (shapedDialogue - rawDialogue);
        const float musicMid = mid - rawDialogue;

        const float widthGain = 1.0f + amt * (isAnySpeaker ? 1.32f : 1.22f);
        const float stageNorm = 1.0f / std::sqrt(0.80f + 0.20f * widthGain * widthGain);
        const float frontL = (dialogue * (1.0f + 0.14f * amt) + musicMid * (1.0f - 0.10f * amt) + side * widthGain) * stageNorm;
        const float frontR = (dialogue * (1.0f + 0.14f * amt) + musicMid * (1.0f - 0.10f * amt) - side * widthGain) * stageNorm;

        erDelayL_.push(erDampLpL_.process(frontL - dialogue * 0.25f * amt));
        erDelayR_.push(erDampLpR_.process(frontR - dialogue * 0.25f * amt));

        const float erL =
            0.29f * erDelayL_.readLinear(erBaseTaps_[0]) +
            0.24f * erDelayR_.readLinear(erBaseTaps_[1]) -
            0.19f * erDelayL_.readLinear(erBaseTaps_[2]) +
            0.16f * erDelayR_.readLinear(erBaseTaps_[3]) -
            0.13f * erDelayL_.readLinear(erBaseTaps_[4]) +
            0.10f * erDelayR_.readLinear(erBaseTaps_[5]) -
            0.08f * erDelayL_.readLinear(erBaseTaps_[6]) +
            0.06f * erDelayR_.readLinear(erBaseTaps_[7]);

        const float erR =
            0.29f * erDelayR_.readLinear(erBaseTaps_[0]) +
            0.24f * erDelayL_.readLinear(erBaseTaps_[1]) -
            0.19f * erDelayR_.readLinear(erBaseTaps_[2]) +
            0.16f * erDelayL_.readLinear(erBaseTaps_[3]) -
            0.13f * erDelayR_.readLinear(erBaseTaps_[4]) +
            0.10f * erDelayL_.readLinear(erBaseTaps_[5]) -
            0.08f * erDelayR_.readLinear(erBaseTaps_[6]) +
            0.06f * erDelayL_.readLinear(erBaseTaps_[7]);

        const float hallFeedL = frontL - dialogue * 0.30f * amt;
        const float hallFeedR = frontR - dialogue * 0.30f * amt;
        preDelayL_.push(hallFeedL);
        preDelayR_.push(hallFeedR);
        const float pdL = preDelayL_.readLinear(preDelaySamples_);
        const float pdR = preDelayR_.readLinear(preDelaySamples_);

        float d[4];
        for (int k = 0; k < 4; ++k) {
            const float raw = fdnLines_[k].readLinear(fdnBaseTaps_[k]);
            d[k] = fdnMudHp_[k].process(fdnDampLp_[k].process(raw));
        }

        const float h0 = 0.5f * (d[0] + d[1] + d[2] + d[3]);
        const float h1 = 0.5f * (d[0] - d[1] + d[2] - d[3]);
        const float h2 = 0.5f * (d[0] + d[1] - d[2] - d[3]);
        const float h3 = 0.5f * (d[0] - d[1] - d[2] + d[3]);

        const float fb = isBuiltInSpeaker ? 0.48f : (0.50f + 0.16f * amt);
        const float inGain = 0.58f;

        fdnLines_[0].push(sanitizeSample(h0 * fb + pdL * inGain));
        fdnLines_[1].push(sanitizeSample(h1 * fb + pdR * inGain));
        fdnLines_[2].push(sanitizeSample(h2 * fb + (pdL - pdR) * 0.62f * inGain));
        fdnLines_[3].push(sanitizeSample(h3 * fb + (pdL + pdR) * 0.62f * inGain));

        const float revL = 0.74f * (d[0] + d[2] - d[1] * 0.38f);
        const float revR = 0.74f * (d[1] - d[2] + d[3] * 0.38f);

        const float routeAmbScale = isBuiltInSpeaker ? 0.78f : ((routeProfile == kRouteBluetoothHeadphones) ? 0.90f : 1.0f);
        const float erMix = clampf(amt * 0.46f * routeAmbScale, 0.0f, 0.50f);
        const float revMix = clampf((amt * 0.48f + (isMono ? 0.12f * amt : 0.0f)) * routeAmbScale, 0.0f, 0.54f);

        const float directKeep = 1.0f / std::sqrt(1.0f + erMix * erMix + revMix * revMix * 1.15f);
        const float rawC_L = frontL * directKeep + erL * erMix + revL * revMix;
        const float rawC_R = frontR * directKeep + erR * erMix + revR * revMix;

        const float warmL = rawC_L + amt * (cinemaWarmL_.process(rawC_L) - rawC_L);
        const float warmR = rawC_R + amt * (cinemaWarmR_.process(rawC_R) - rawC_R);

        cfDelayL_.push(cfLpL_.process(warmL));
        cfDelayR_.push(cfLpR_.process(warmR));
        const float cfRoute = isAnySpeaker ? 0.0f : ((routeProfile == kRouteUnknownSystem) ? 0.50f : 1.0f);
        const float cfAmt = amt * 0.16f * cfRoute;
        const float cfNorm = 1.0f / (1.0f + cfAmt * 0.60f);
        outL = (warmL + cfAmt * cfDelayR_.readLinear(cfDelaySamples_)) * cfNorm;
        outR = (warmR + cfAmt * cfDelayL_.readLinear(cfDelaySamples_)) * cfNorm;
    }

private:
    OnePoleLP dialogueLp_;
    OnePoleHP dialogueHp_;
    Biquad dialoguePres_;
    Biquad dialogueBody_;
    OnePoleLP cfLpL_, cfLpR_;
    DelayLine cfDelayL_, cfDelayR_;
    float cfDelaySamples_ = 13.4f;

    DelayLine erDelayL_, erDelayR_;
    OnePoleLP erDampLpL_, erDampLpR_;
    float erBaseTaps_[8] = {0};

    DelayLine preDelayL_, preDelayR_;
    float preDelaySamples_ = 864.0f;

    DelayLine fdnLines_[4];
    OnePoleLP fdnDampLp_[4];
    OnePoleHP fdnMudHp_[4];
    float fdnBaseTaps_[4] = {0};

    Biquad cinemaWarmL_, cinemaWarmR_;
};

// MODE 5 (modeId = 4): DEEP SPACE — PRESERVED 100% BIT-IDENTICAL TO V31!
class DeepSpaceSpatialProcessor {
public:
    void configure(float sr) {
        vocalLp_.setCutoff(sr, 3300.0f);
        vocalHp_.setCutoff(sr, 300.0f);
        lowSplitL_.setCutoff(sr, 155.0f);
        lowSplitR_.setCutoff(sr, 155.0f);

        apA_.setAllpass(sr, 680.0f, 0.7071f);
        apB_.setAllpass(sr, 1920.0f, 0.7071f);
        airHaloL_.setHighShelf(sr, 6200.0f, 2.0f, 0.7071f);
        airHaloR_.setHighShelf(sr, 6200.0f, 2.0f, 0.7071f);

        const uint32_t maxEr = static_cast<uint32_t>(sr * 0.085f) + 16;
        erDelayL_.init(maxEr); erDelayR_.init(maxEr);
        erDampL_.setCutoff(sr, 5200.0f);
        erDampR_.setCutoff(sr, 5200.0f);

        const float erMs[8] = {13.7f, 19.9f, 26.3f, 33.1f, 40.7f, 48.3f, 55.9f, 63.1f};
        for (int i = 0; i < 8; ++i) erTaps_[i] = sr * erMs[i] * 0.001f;

        preDelayL_.init(static_cast<uint32_t>(sr * 0.045f) + 16);
        preDelayR_.init(static_cast<uint32_t>(sr * 0.045f) + 16);
        preDelaySamples_ = sr * 0.028f;

        const float fdnMs[4] = {41.9f, 53.7f, 67.3f, 79.7f};
        for (int i = 0; i < 4; ++i) {
            fdnTaps_[i] = sr * fdnMs[i] * 0.001f;
            fdnLines_[i].init(static_cast<uint32_t>(fdnTaps_[i] * 1.25f) + 16);
            fdnDamp_[i].setCutoff(sr, 4200.0f);
            fdnHp_[i].setCutoff(sr, 170.0f);
        }
        reset();
    }

    void reset() {
        vocalLp_.reset(); vocalHp_.reset();
        lowSplitL_.reset(); lowSplitR_.reset();
        apA_.reset(); apB_.reset();
        airHaloL_.reset(); airHaloR_.reset();
        erDelayL_.reset(); erDelayR_.reset();
        erDampL_.reset(); erDampR_.reset();
        preDelayL_.reset(); preDelayR_.reset();
        for (int i = 0; i < 4; ++i) {
            fdnLines_[i].reset();
            fdnDamp_[i].reset();
            fdnHp_[i].reset();
        }
    }

    inline void processFrame(
        float xL, float xR, bool isMono,
        float intensity, int routeProfile,
        float& outL, float& outR
    ) {
        const bool isBuiltInSpeaker = (routeProfile == kRouteBuiltInSpeaker);
        const float amt = clampf(intensity, 0.0f, 1.0f);

        const float lowL = lowSplitL_.process(xL);
        const float lowR = lowSplitR_.process(xR);
        const float hiL = xL - lowL;
        const float hiR = xR - lowR;

        const float lowMid = 0.5f * (lowL + lowR);
        const float lowSide = 0.5f * (lowL - lowR) * (1.0f - 0.75f * amt);
        const float hiMid = 0.5f * (hiL + hiR);
        const float hiSide = 0.5f * (hiL - hiR);

        const float vocal = vocalHp_.process(vocalLp_.process(hiMid));
        const float nonVocalMid = hiMid - vocal;

        const float decor = 0.5f * (apA_.process(nonVocalMid + hiSide * 0.4f) - apB_.process(nonVocalMid - hiSide * 0.4f));
        const float sideGain = 1.0f + amt * 1.45f;
        const float stageNorm = 1.0f / std::sqrt(0.84f + 0.16f * sideGain * sideGain);
        const float expSide = (hiSide * sideGain + decor * amt * (isMono ? 0.72f : 0.46f)) * stageNorm;

        const float coreL = (lowMid + lowSide) + vocal + nonVocalMid * (1.0f - 0.12f * amt) + expSide;
        const float coreR = (lowMid - lowSide) + vocal + nonVocalMid * (1.0f - 0.12f * amt) - expSide;

        erDelayL_.push(erDampL_.process(coreL));
        erDelayR_.push(erDampR_.process(coreR));
        const float erL =
            0.27f * erDelayL_.readLinear(erTaps_[0]) +
            0.23f * erDelayR_.readLinear(erTaps_[1]) -
            0.19f * erDelayL_.readLinear(erTaps_[2]) +
            0.16f * erDelayR_.readLinear(erTaps_[3]) -
            0.13f * erDelayL_.readLinear(erTaps_[4]) +
            0.11f * erDelayR_.readLinear(erTaps_[5]) -
            0.09f * erDelayL_.readLinear(erTaps_[6]) +
            0.07f * erDelayR_.readLinear(erTaps_[7]);
        const float erR =
            0.27f * erDelayR_.readLinear(erTaps_[0]) +
            0.23f * erDelayL_.readLinear(erTaps_[1]) -
            0.19f * erDelayR_.readLinear(erTaps_[2]) +
            0.16f * erDelayL_.readLinear(erTaps_[3]) -
            0.13f * erDelayR_.readLinear(erTaps_[4]) +
            0.11f * erDelayL_.readLinear(erTaps_[5]) -
            0.09f * erDelayR_.readLinear(erTaps_[6]) +
            0.07f * erDelayL_.readLinear(erTaps_[7]);

        preDelayL_.push(coreL);
        preDelayR_.push(coreR);
        const float pdL = preDelayL_.readLinear(preDelaySamples_);
        const float pdR = preDelayR_.readLinear(preDelaySamples_);

        float d[4];
        for (int k = 0; k < 4; ++k) {
            const float raw = fdnLines_[k].readLinear(fdnTaps_[k]);
            d[k] = fdnHp_[k].process(fdnDamp_[k].process(raw));
        }

        const float h0 = 0.5f * (d[0] + d[1] + d[2] + d[3]);
        const float h1 = 0.5f * (d[0] - d[1] + d[2] - d[3]);
        const float h2 = 0.5f * (d[0] + d[1] - d[2] - d[3]);
        const float h3 = 0.5f * (d[0] - d[1] - d[2] + d[3]);

        const float fb = isBuiltInSpeaker ? (0.48f + 0.12f * amt) : (0.58f + 0.20f * amt);
        const float inGain = 0.55f;

        fdnLines_[0].push(sanitizeSample(h0 * fb + pdL * inGain));
        fdnLines_[1].push(sanitizeSample(h1 * fb + pdR * inGain));
        fdnLines_[2].push(sanitizeSample(h2 * fb + (pdL - pdR) * 0.65f * inGain));
        fdnLines_[3].push(sanitizeSample(h3 * fb + (pdL + pdR) * 0.65f * inGain));

        const float haloL = airHaloL_.process(0.75f * (d[0] + d[2] - 0.42f * d[1]));
        const float haloR = airHaloR_.process(0.75f * (d[1] - d[2] + 0.42f * d[3]));

        const float routeScale = isBuiltInSpeaker ? 0.78f : 1.0f;
        const float erMix = clampf(amt * 0.36f * routeScale, 0.0f, 0.42f);
        const float revMix = clampf(amt * (isMono ? 0.66f : 0.58f) * routeScale, 0.0f, 0.68f);

        const float directKeep = 1.0f / std::sqrt(1.0f + erMix * erMix + revMix * revMix * 1.10f);
        outL = coreL * directKeep + erL * erMix + haloL * revMix;
        outR = coreR * directKeep + erR * erMix + haloR * revMix;
    }

private:
    OnePoleLP vocalLp_;
    OnePoleHP vocalHp_;
    OnePoleLP lowSplitL_, lowSplitR_;
    Biquad apA_, apB_;
    Biquad airHaloL_, airHaloR_;

    DelayLine erDelayL_, erDelayR_;
    OnePoleLP erDampL_, erDampR_;
    float erTaps_[8] = {0};

    DelayLine preDelayL_, preDelayR_;
    float preDelaySamples_ = 1344.0f;

    DelayLine fdnLines_[4];
    OnePoleLP fdnDamp_[4];
    OnePoleHP fdnHp_[4];
    float fdnTaps_[4] = {0};
};

class SpatialAudioDspEngine {
public:
    static constexpr int kPcmChunkFrames = 512;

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
        surround3D_.configure(sampleRate_);
        immersive_.configure(sampleRate_);
        cinema_.configure(sampleRate_);
        deepSpace_.configure(sampleRate_);

        lastBassDb_ = -999.0f;
        lastRouteProfile_ = -1;
        lastModeForBass_ = -1;
        resetState();
    }

    void resetState() {
        dcHpL_.reset(); dcHpR_.reset();
        bassShelfL_.reset(); bassShelfR_.reset();
        bassMudDipL_.reset(); bassMudDipR_.reset();

        wideStereo_.reset();
        surround3D_.reset();
        immersive_.reset();
        cinema_.reset();
        deepSpace_.reset();

        limEnv_ = 1.0f;
        dryPowerEnv_ = 1e-4f;
        wetPowerEnv_ = 1e-4f;
        loudnessMatchGain_ = 1.0f;

        curWet_ = targetEnabled_.load(std::memory_order_relaxed) ? 1.0f : 0.0f;
        activeMode_ = targetMode_.load(std::memory_order_relaxed);
        prevMode_ = activeMode_;
        modeBlend_ = 1.0f;

        curIntensity_ = targetIntensity_.load(std::memory_order_relaxed);
        curBass_ = targetBass_.load(std::memory_order_relaxed);

        lastBassDb_ = -999.0f;
        lastRouteProfile_ = -1;
        lastModeForBass_ = -1;
        updateRouteAndBassFilters(curBass_, targetRouteProfile_.load(std::memory_order_relaxed), activeMode_);
    }

    void setParameters(
        bool enabled,
        int mode,
        float spatialIntensity,
        float bassEnhancement,
        int routeProfile
    ) {
        targetEnabled_.store(enabled, std::memory_order_relaxed);
        targetMode_.store(std::max(kModeWideStereo, std::min(mode, kModeDeepSpace)), std::memory_order_relaxed);
        targetIntensity_.store(clampf(spatialIntensity, 0.0f, 1.0f), std::memory_order_relaxed);
        targetBass_.store(clampf(bassEnhancement, 0.0f, 1.0f), std::memory_order_relaxed);
        targetRouteProfile_.store(
            std::max(kRouteWiredHeadphones, std::min(routeProfile, kRouteUnknownSystem)),
            std::memory_order_relaxed
        );
    }

    void loadMeasuredHrir(const float* leftIr, const float* rightIr, int tapCount) {
        std::lock_guard<std::mutex> lock(hrirMutex_);
        surround3D_.setMeasuredHrir(leftIr, rightIr, tapCount);
        hasMeasuredHrir_.store(surround3D_.hasMeasuredHrir(), std::memory_order_relaxed);
    }

    bool hasMeasuredHrir() const {
        return hasMeasuredHrir_.load(std::memory_order_relaxed);
    }

    SpatialParams getParameters() const {
        SpatialParams p;
        p.enabled = targetEnabled_.load(std::memory_order_relaxed);
        p.mode = targetMode_.load(std::memory_order_relaxed);
        p.spatialIntensity = targetIntensity_.load(std::memory_order_relaxed);
        p.bassEnhancement = targetBass_.load(std::memory_order_relaxed);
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
        const float tgtBass = targetBass_.load(std::memory_order_relaxed);
        const int routeProfile = targetRouteProfile_.load(std::memory_order_relaxed);

        const float nextBass = curBass_ + (tgtBass - curBass_) * std::min(1.0f, smoothCoeff_ * frameCount);
        updateRouteAndBassFilters(nextBass, routeProfile, activeMode_);

        const float s = smoothCoeff_;
        const bool isMono = (inputChannels == 1);
        const float ceiling = (routeProfile == kRouteBluetoothHeadphones) ? 0.920f
                            : ((routeProfile == kRouteUnknownSystem) ? 0.944f : 0.966f);

        std::unique_lock<std::mutex> hrirLock(hrirMutex_, std::try_to_lock);

        for (int i = 0; i < frameCount; ++i) {
            const float dryL = sanitizeSample(isMono ? input[i] : input[i * 2]);
            const float dryR = sanitizeSample(isMono ? input[i] : input[i * 2 + 1]);

            curWet_ += s * (tgtWet - curWet_);
            curIntensity_ += s * (tgtIntensity - curIntensity_);
            curBass_ += s * (tgtBass - curBass_);

            const float hpL = dcHpL_.process(dryL);
            const float hpR = dcHpR_.process(dryR);
            const float xL = bassMudDipL_.process(bassShelfL_.process(hpL));
            const float xR = bassMudDipR_.process(bassShelfR_.process(hpR));

            float wetL = xL;
            float wetR = xR;
            if (curIntensity_ > 1e-4f) {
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
            } else {
                modeBlend_ = 1.0f;
            }

            const float refPow = 0.5f * (xL * xL + xR * xR);
            const float wetPow = 0.5f * (wetL * wetL + wetR * wetR);
            dryPowerEnv_ += loudEnvCoeff_ * (refPow - dryPowerEnv_);
            wetPowerEnv_ += loudEnvCoeff_ * (wetPow - wetPowerEnv_);
            if (dryPowerEnv_ > 1e-6f && wetPowerEnv_ > 1e-6f) {
                const float ratio = std::sqrt(dryPowerEnv_ / wetPowerEnv_);
                const float targetMatch = clampf(ratio, 0.78f, 1.12f);
                loudnessMatchGain_ += loudGainCoeff_ * (targetMatch - loudnessMatchGain_);
            }
            const float bassHeadroom = 1.0f / (1.0f + 0.14f * curBass_);
            wetL *= loudnessMatchGain_ * bassHeadroom;
            wetR *= loudnessMatchGain_ * bassHeadroom;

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
                surround3D_.processFrame(xL, xR, isMono, curIntensity_, routeProfile, outL, outR);
                break;
            case kModeImmersive:
                immersive_.processFrame(xL, xR, isMono, curIntensity_, routeProfile, outL, outR);
                break;
            case kModeCinema:
                cinema_.processFrame(xL, xR, isMono, curIntensity_, routeProfile, outL, outR);
                break;
            case kModeDeepSpace:
                deepSpace_.processFrame(xL, xR, isMono, curIntensity_, routeProfile, outL, outR);
                break;
            case kModeWideStereo:
            default:
                wideStereo_.processFrame(xL, xR, isMono, curIntensity_, routeProfile, outL, outR);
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
        const bool isCinemaOrDeep = (mode == kModeCinema || mode == kModeDeepSpace);

        if (routeProfile != lastRouteProfile_ || mode != lastModeForBass_) {
            const float hpHz = isBuiltInSpeaker ? 58.0f : (isBtSpeaker ? 42.0f : (isUnknown ? 35.0f : 28.0f));
            dcHpL_.setHighPass(sampleRate_, hpHz, 0.7071f);
            dcHpR_.setHighPass(sampleRate_, hpHz, 0.7071f);
            lastRouteProfile_ = routeProfile;
            lastModeForBass_ = mode;
            lastBassDb_ = -999.0f;
        }

        const float shelfHz = isBuiltInSpeaker ? 115.0f : (isCinemaOrDeep ? 95.0f : 105.0f);
        const float maxDb = isBuiltInSpeaker ? 4.2f : (isUnknown ? (isCinemaOrDeep ? 6.8f : 5.8f) : (isCinemaOrDeep ? 8.2f : 7.0f));
        const float amt = clampf(bassAmount, 0.0f, 1.0f);
        const float targetDb = amt * maxDb;
        if (std::fabs(targetDb - lastBassDb_) >= 0.05f) {
            bassShelfL_.setLowShelf(sampleRate_, shelfHz, targetDb, 0.72f);
            bassShelfR_.setLowShelf(sampleRate_, shelfHz, targetDb, 0.72f);
            const float mudDipDb = -1.6f * amt;
            bassMudDipL_.setPeaking(sampleRate_, 250.0f, mudDipDb, 1.15f);
            bassMudDipR_.setPeaking(sampleRate_, 250.0f, mudDipDb, 1.15f);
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
    std::atomic<float> targetBass_{kDefaultBassEnhancement};
    std::atomic<int> targetRouteProfile_{kRouteUnknownSystem};
    std::atomic<bool> hasMeasuredHrir_{false};

    int activeMode_ = kModeWideStereo;
    int prevMode_ = kModeWideStereo;
    float modeBlend_ = 1.0f;

    float curWet_ = 0.0f;
    float curIntensity_ = kDefaultSpatialIntensity;
    float curBass_ = kDefaultBassEnhancement;

    float lastBassDb_ = -999.0f;
    int lastRouteProfile_ = -1;
    int lastModeForBass_ = -1;

    Biquad dcHpL_, dcHpR_;
    Biquad bassShelfL_, bassShelfR_;
    Biquad bassMudDipL_, bassMudDipR_;

    WideStereoProcessor wideStereo_;
    Surround3DSpatialProcessor surround3D_;
    ImmersiveSurroundProcessor immersive_;
    CinemaSpatialProcessor cinema_;
    DeepSpaceSpatialProcessor deepSpace_;

    std::mutex hrirMutex_;
    float pcmChunkIn_[kPcmChunkFrames * 2] = {0};
    float pcmChunkOut_[kPcmChunkFrames * 2] = {0};
};

} // namespace music_spatial
