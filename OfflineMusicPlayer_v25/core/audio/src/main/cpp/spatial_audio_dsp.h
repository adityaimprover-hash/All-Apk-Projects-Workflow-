#pragma once

#include <algorithm>
#include <atomic>
#include <cmath>
#include <cstdint>
#include <cstring>
#include <vector>

namespace music_spatial {

constexpr float kPi = 3.14159265358979323846f;
constexpr float kTwoPi = 6.28318530717958647692f;

// Output route profile IDs (must match Kotlin SpatialOutputRoute.profileId)
constexpr int kRouteProfileHeadphones = 0; // Wired headphones / USB DAC (full binaural HRTF)
constexpr int kRouteProfileBluetooth  = 1; // Bluetooth A2DP/LE (binaural HRTF + clean high-end headroom)
constexpr int kRouteProfileSpeaker    = 2; // Device speaker (acoustic widening, reduced crossfeed, 55 Hz speaker guard)

struct SpatialParams {
    bool enabled = false;
    float spatialIntensity = 0.45f;   // 0.0 .. 1.0
    float stereoWidth = 0.40f;        // 0.0 .. 1.0
    float surroundDepth = 0.30f;      // 0.0 .. 1.0
    float bassEnhancement = 0.20f;    // 0.0 .. 1.0
    float crossfeed = 0.35f;          // 0.0 .. 1.0
    float azimuthDegrees = 0.0f;      // -60.0 .. +60.0
    int routeProfile = kRouteProfileHeadphones;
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

    void reset() {
        z1 = 0.0f;
        z2 = 0.0f;
    }

    inline float process(float x) {
        const float y = b0 * x + z1;
        z1 = sanitizeSample(b1 * x - a1 * y + z2);
        z2 = sanitizeSample(b2 * x - a2 * y);
        return y;
    }

    void setLowShelf(float sampleRate, float freqHz, float gainDb, float q = 0.72f) {
        if (std::fabs(gainDb) < 0.01f) {
            b0 = 1.0f; b1 = 0.0f; b2 = 0.0f; a1 = 0.0f; a2 = 0.0f;
            return;
        }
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
        if (std::fabs(gainDb) < 0.01f) {
            b0 = 1.0f; b1 = 0.0f; b2 = 0.0f; a1 = 0.0f; a2 = 0.0f;
            return;
        }
        const float sr = std::max(sampleRate, 8000.0f);
        const float fc = clampf(freqHz, 1000.0f, sr * 0.45f);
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
        if (std::fabs(gainDb) < 0.01f) {
            b0 = 1.0f; b1 = 0.0f; b2 = 0.0f; a1 = 0.0f; a2 = 0.0f;
            return;
        }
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

struct DelayLine {
    std::vector<float> buf;
    uint32_t mask = 0;
    uint32_t writeIdx = 0;

    void init(uint32_t maxSamples) {
        uint32_t size = 64;
        while (size < maxSamples + 4) size <<= 1;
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
        const float maxD = static_cast<float>(mask - 1);
        const float d = clampf(delaySamples, 0.0f, maxD);
        const uint32_t dInt = static_cast<uint32_t>(d);
        const float frac = d - static_cast<float>(dInt);
        const uint32_t i0 = (writeIdx - 1 - dInt) & mask;
        const uint32_t i1 = (i0 - 1) & mask;
        return buf[i0] + frac * (buf[i1] - buf[i0]);
    }
};

struct AllpassFilter {
    DelayLine line;
    float delaySamples = 64.0f;
    float feedback = 0.5f;

    void init(float sampleRate, float delayMs, float g) {
        delaySamples = std::max(4.0f, sampleRate * delayMs * 0.001f);
        feedback = clampf(g, -0.78f, 0.78f);
        line.init(static_cast<uint32_t>(delaySamples) + 8);
    }

    void reset() { line.reset(); }

    inline float process(float x) {
        const float delayed = line.readLinear(delaySamples);
        const float v = sanitizeSample(x + feedback * delayed);
        line.push(v);
        return delayed - feedback * v;
    }
};

/**
 * Independent Real-Time Spatial Audio DSP Engine (V25 Tuned & Output-Route Aware).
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
        limEnv_ = 1.0f;

        bassSplitLpL_.setCutoff(sampleRate_, 150.0f);
        bassSplitLpR_.setCutoff(sampleRate_, 150.0f);
        crossfeedLpL_.setCutoff(sampleRate_, 700.0f);
        crossfeedLpR_.setCutoff(sampleRate_, 700.0f);
        headShadowLpL_.setCutoff(sampleRate_, 1200.0f);
        headShadowLpR_.setCutoff(sampleRate_, 1200.0f);
        extShadowLpL_.setCutoff(sampleRate_, 1650.0f);
        extShadowLpR_.setCutoff(sampleRate_, 1650.0f);
        reflDampLpL_.setCutoff(sampleRate_, 4200.0f);
        reflDampLpR_.setCutoff(sampleRate_, 4200.0f);

        // Pinna & externalization cues (perceptible 3D out-of-head perception)
        pinnaPresenceL_.setPeaking(sampleRate_, 3800.0f, 3.2f, 1.35f);
        pinnaPresenceR_.setPeaking(sampleRate_, 3800.0f, 3.2f, 1.35f);
        pinnaNotchL_.setPeaking(sampleRate_, 7800.0f, -3.0f, 2.0f);
        pinnaNotchR_.setPeaking(sampleRate_, 7800.0f, -3.0f, 2.0f);
        airShelfL_.setHighShelf(sampleRate_, 11500.0f, 2.0f, 0.7071f);
        airShelfR_.setHighShelf(sampleRate_, 11500.0f, 2.0f, 0.7071f);

        const uint32_t maxItdSamples = static_cast<uint32_t>(sampleRate_ * 0.005f) + 8;
        itdDelayL_.init(maxItdSamples);
        itdDelayR_.init(maxItdSamples);
        crossfeedDelayL_.init(maxItdSamples);
        crossfeedDelayR_.init(maxItdSamples);
        extDelayL_.init(maxItdSamples);
        extDelayR_.init(maxItdSamples);

        const uint32_t maxErSamples = static_cast<uint32_t>(sampleRate_ * 0.070f) + 16;
        erDelayL_.init(maxErSamples);
        erDelayR_.init(maxErSamples);

        // Inter-channel decorrelation allpasses (short phase-decorrelators for clean stereo spread)
        decorApL_.init(sampleRate_, 1.7f, 0.42f);
        decorApR_.init(sampleRate_, 2.3f, -0.42f);

        // Virtual surround Schroeder diffusers (prime-spaced, decorrelated L/R)
        ap1L_.init(sampleRate_, 5.3f, 0.54f);
        ap2L_.init(sampleRate_, 8.9f, 0.48f);
        ap1R_.init(sampleRate_, 6.7f, 0.54f);
        ap2R_.init(sampleRate_, 10.3f, 0.48f);

        const float erMs[8] = {8.1f, 12.7f, 17.3f, 22.9f, 28.7f, 34.9f, 41.1f, 47.3f};
        for (int i = 0; i < 8; ++i) {
            erTaps_[i] = sampleRate_ * erMs[i] * 0.001f;
        }
        crossfeedDelaySamples_ = sampleRate_ * 0.00030f; // 0.30 ms natural interaural delay
        extDelaySamples_ = sampleRate_ * 0.00048f;       // 0.48 ms virtual 35-deg speaker ITD

        lastBassDb_ = -999.0f;
        lastRouteProfile_ = -1;
        updateRouteAndBassFilters(curBass_, targetRouteProfile_.load(std::memory_order_relaxed));
        resetState();
    }

    void resetState() {
        dcHpL_.reset(); dcHpR_.reset();
        bassShelfL_.reset(); bassShelfR_.reset();
        bassSplitLpL_.reset(); bassSplitLpR_.reset();
        crossfeedLpL_.reset(); crossfeedLpR_.reset();
        headShadowLpL_.reset(); headShadowLpR_.reset();
        extShadowLpL_.reset(); extShadowLpR_.reset();
        pinnaPresenceL_.reset(); pinnaPresenceR_.reset();
        pinnaNotchL_.reset(); pinnaNotchR_.reset();
        airShelfL_.reset(); airShelfR_.reset();
        reflDampLpL_.reset(); reflDampLpR_.reset();
        itdDelayL_.reset(); itdDelayR_.reset();
        crossfeedDelayL_.reset(); crossfeedDelayR_.reset();
        extDelayL_.reset(); extDelayR_.reset();
        erDelayL_.reset(); erDelayR_.reset();
        decorApL_.reset(); decorApR_.reset();
        ap1L_.reset(); ap2L_.reset();
        ap1R_.reset(); ap2R_.reset();
        fbSurrL_ = 0.0f;
        fbSurrR_ = 0.0f;
        limEnv_ = 1.0f;

        curWet_ = targetEnabled_.load(std::memory_order_relaxed) ? 1.0f : 0.0f;
        curIntensity_ = targetIntensity_.load(std::memory_order_relaxed);
        curWidth_ = targetWidth_.load(std::memory_order_relaxed);
        curDepth_ = targetDepth_.load(std::memory_order_relaxed);
        curBass_ = targetBass_.load(std::memory_order_relaxed);
        curCrossfeed_ = targetCrossfeed_.load(std::memory_order_relaxed);
        curAzimuth_ = targetAzimuth_.load(std::memory_order_relaxed);
        lastBassDb_ = -999.0f;
        lastRouteProfile_ = -1;
        updateRouteAndBassFilters(curBass_, targetRouteProfile_.load(std::memory_order_relaxed));
    }

    void setParameters(
        bool enabled,
        float spatialIntensity,
        float stereoWidth,
        float surroundDepth,
        float bassEnhancement,
        float crossfeed,
        float azimuthDegrees,
        int routeProfile = kRouteProfileHeadphones
    ) {
        targetEnabled_.store(enabled, std::memory_order_relaxed);
        targetIntensity_.store(clampf(spatialIntensity, 0.0f, 1.0f), std::memory_order_relaxed);
        targetWidth_.store(clampf(stereoWidth, 0.0f, 1.0f), std::memory_order_relaxed);
        targetDepth_.store(clampf(surroundDepth, 0.0f, 1.0f), std::memory_order_relaxed);
        targetBass_.store(clampf(bassEnhancement, 0.0f, 1.0f), std::memory_order_relaxed);
        targetCrossfeed_.store(clampf(crossfeed, 0.0f, 1.0f), std::memory_order_relaxed);
        targetAzimuth_.store(clampf(azimuthDegrees, -60.0f, 60.0f), std::memory_order_relaxed);
        targetRouteProfile_.store(
            std::max(kRouteProfileHeadphones, std::min(routeProfile, kRouteProfileSpeaker)),
            std::memory_order_relaxed
        );
    }

    SpatialParams getParameters() const {
        SpatialParams p;
        p.enabled = targetEnabled_.load(std::memory_order_relaxed);
        p.spatialIntensity = targetIntensity_.load(std::memory_order_relaxed);
        p.stereoWidth = targetWidth_.load(std::memory_order_relaxed);
        p.surroundDepth = targetDepth_.load(std::memory_order_relaxed);
        p.bassEnhancement = targetBass_.load(std::memory_order_relaxed);
        p.crossfeed = targetCrossfeed_.load(std::memory_order_relaxed);
        p.azimuthDegrees = targetAzimuth_.load(std::memory_order_relaxed);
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

        const float tgtIntensity = targetIntensity_.load(std::memory_order_relaxed);
        const float tgtWidth = targetWidth_.load(std::memory_order_relaxed);
        const float tgtDepth = targetDepth_.load(std::memory_order_relaxed);
        const float tgtBass = targetBass_.load(std::memory_order_relaxed);
        const float tgtCrossfeed = targetCrossfeed_.load(std::memory_order_relaxed);
        const float tgtAzimuth = targetAzimuth_.load(std::memory_order_relaxed);
        const int routeProfile = targetRouteProfile_.load(std::memory_order_relaxed);

        const bool isSpeaker = (routeProfile == kRouteProfileSpeaker);
        const bool isBluetooth = (routeProfile == kRouteProfileBluetooth);

        const float nextBass = curBass_ + (tgtBass - curBass_) * std::min(1.0f, smoothCoeff_ * frameCount);
        updateRouteAndBassFilters(nextBass, routeProfile);

        const float s = smoothCoeff_;
        const bool isMono = (inputChannels == 1);

        const float crossfeedRouteScale = isSpeaker ? 0.12f : 1.0f;
        const float hrtfRouteScale = isSpeaker ? 0.45f : (isBluetooth ? 0.92f : 1.0f);
        const float depthRouteScale = isSpeaker ? 0.72f : 1.0f;
        const float widthRouteScale = isSpeaker ? 1.10f : 1.0f;

        for (int i = 0; i < frameCount; ++i) {
            const float dryL = sanitizeSample(isMono ? input[i] : input[i * 2]);
            const float dryR = sanitizeSample(isMono ? input[i] : input[i * 2 + 1]);

            curWet_ += s * (tgtWet - curWet_);
            curIntensity_ += s * (tgtIntensity - curIntensity_);
            curWidth_ += s * (tgtWidth - curWidth_);
            curDepth_ += s * (tgtDepth - curDepth_);
            curBass_ += s * (tgtBass - curBass_);
            curCrossfeed_ += s * (tgtCrossfeed - curCrossfeed_);
            curAzimuth_ += s * (tgtAzimuth - curAzimuth_);

            // Stage 1: Route-aware Subsonic Protection + Bass Management Shelf
            const float xL = bassShelfL_.process(dcHpL_.process(dryL));
            const float xR = bassShelfR_.process(dcHpR_.process(dryR));

            // Stage 2: Frequency-Selective Mid/Side Stereo Widening (bass < 150 Hz mono-anchored)
            const float lowL = bassSplitLpL_.process(xL);
            const float lowR = bassSplitLpR_.process(xR);
            const float hiL = xL - lowL;
            const float hiR = xR - lowR;

            const float lowMid = 0.5f * (lowL + lowR);
            const float hiMid = 0.5f * (hiL + hiR);
            const float hiSide = 0.5f * (hiL - hiR);

            // Subtle inter-channel phase decorrelation creates realistic stereo breadth even on narrow/mono mixes
            const float decorL = decorApL_.process(hiMid);
            const float decorR = decorApR_.process(hiMid);
            const float pseudoSide = 0.5f * (decorL - decorR) * (isMono ? 0.48f : 0.18f) * curWidth_;

            const float effWidth = clampf(curWidth_ * widthRouteScale, 0.0f, 1.15f);
            const float sideGain = 0.60f + effWidth * 1.85f;        // 0.60x .. 2.45x
            const float midAtten = 1.0f - 0.22f * clampf(curWidth_, 0.0f, 1.0f);
            const float widthNorm = 1.0f / std::sqrt(0.68f * midAtten * midAtten + 0.32f * sideGain * sideGain);
            const float wideHiL = (hiMid * midAtten + (hiSide * sideGain + pseudoSide)) * widthNorm;
            const float wideHiR = (hiMid * midAtten - (hiSide * sideGain + pseudoSide)) * widthNorm;

            const float lowSide = 0.5f * (lowL - lowR) * (1.0f - 0.60f * curIntensity_);
            const float wL = (lowMid + lowSide) + wideHiL;
            const float wR = (lowMid - lowSide) + wideHiR;

            // Stage 3: Bauer-Style Crossfeed (700 Hz LPF + 0.30 ms ITD)
            crossfeedDelayL_.push(crossfeedLpL_.process(wL));
            crossfeedDelayR_.push(crossfeedLpR_.process(wR));
            const float cfAmt = curCrossfeed_ * 0.48f * crossfeedRouteScale;
            const float cfNorm = 1.0f / (1.0f + cfAmt * 0.62f);
            const float cfL = (wL + cfAmt * crossfeedDelayR_.readLinear(crossfeedDelaySamples_)) * cfNorm;
            const float cfR = (wR + cfAmt * crossfeedDelayL_.readLinear(crossfeedDelaySamples_)) * cfNorm;

            // Stage 4: 3D HRTF Externalization & Dynamic Spatial Positioning
            const float effIntensity = curIntensity_ * hrtfRouteScale;

            extDelayL_.push(extShadowLpL_.process(cfL));
            extDelayR_.push(extShadowLpR_.process(cfR));
            const float extMix = effIntensity * (isSpeaker ? 0.0f : 0.16f);
            const float extL = (cfL - extMix * 0.45f * extDelayR_.readLinear(extDelaySamples_)) / (1.0f + extMix * 0.20f);
            const float extR = (cfR - extMix * 0.45f * extDelayL_.readLinear(extDelaySamples_)) / (1.0f + extMix * 0.20f);

            const float absAz = std::fabs(curAzimuth_);
            const float thetaRad = absAz * (kPi / 180.0f);
            const float woodworthSec = (0.0875f / 343.0f) * (thetaRad + std::sin(thetaRad));
            const float dynItdSamples = woodworthSec * sampleRate_;

            const float delayL = (curAzimuth_ > 0.0f) ? dynItdSamples : 0.0f;
            const float delayR = (curAzimuth_ < 0.0f) ? dynItdSamples : 0.0f;

            itdDelayL_.push(extL);
            itdDelayR_.push(extR);
            const float itdL = itdDelayL_.readLinear(delayL);
            const float itdR = itdDelayR_.readLinear(delayR);

            const float azNorm = clampf(absAz / 60.0f, 0.0f, 1.0f);
            const float shadowL = (curAzimuth_ > 0.0f) ? azNorm * 0.78f : 0.0f;
            const float shadowR = (curAzimuth_ < 0.0f) ? azNorm * 0.78f : 0.0f;
            const float ildL = (curAzimuth_ > 0.0f) ? (1.0f - azNorm * 0.56f) : (1.0f + azNorm * 0.14f);
            const float ildR = (curAzimuth_ < 0.0f) ? (1.0f - azNorm * 0.56f) : (1.0f + azNorm * 0.14f);

            const float shL = (itdL * (1.0f - shadowL) + headShadowLpL_.process(itdL) * shadowL) * ildL;
            const float shR = (itdR * (1.0f - shadowR) + headShadowLpR_.process(itdR) * shadowR) * ildR;

            const float pinnaL = airShelfL_.process(pinnaNotchL_.process(pinnaPresenceL_.process(shL)));
            const float pinnaR = airShelfR_.process(pinnaNotchR_.process(pinnaPresenceR_.process(shR)));
            const float hrtfBlend = clampf(effIntensity * 0.85f, 0.0f, 0.90f);
            const float hrtfL = shL * (1.0f - hrtfBlend) + pinnaL * hrtfBlend;
            const float hrtfR = shR * (1.0f - hrtfBlend) + pinnaR * hrtfBlend;

            // Stage 5: Virtual Surround & Depth Enhancement (8-tap ER + Cascaded Allpass + Bounded Cross-Feedback)
            const float fbGain = clampf(curDepth_ * 0.24f * depthRouteScale, 0.0f, 0.26f);
            const float erInL = reflDampLpL_.process(hrtfL + fbSurrR_ * fbGain);
            const float erInR = reflDampLpR_.process(hrtfR - fbSurrL_ * fbGain);
            erDelayL_.push(erInL);
            erDelayR_.push(erInR);

            const float erL =
                0.30f * erDelayL_.readLinear(erTaps_[0]) +
                0.25f * erDelayR_.readLinear(erTaps_[1]) -
                0.20f * erDelayL_.readLinear(erTaps_[2]) +
                0.17f * erDelayR_.readLinear(erTaps_[3]) -
                0.13f * erDelayL_.readLinear(erTaps_[4]) +
                0.11f * erDelayR_.readLinear(erTaps_[5]) -
                0.08f * erDelayL_.readLinear(erTaps_[6]) +
                0.06f * erDelayR_.readLinear(erTaps_[7]);

            const float erR =
                0.30f * erDelayR_.readLinear(erTaps_[0]) +
                0.25f * erDelayL_.readLinear(erTaps_[1]) -
                0.20f * erDelayR_.readLinear(erTaps_[2]) +
                0.17f * erDelayL_.readLinear(erTaps_[3]) -
                0.13f * erDelayR_.readLinear(erTaps_[4]) +
                0.11f * erDelayL_.readLinear(erTaps_[5]) -
                0.08f * erDelayR_.readLinear(erTaps_[6]) +
                0.06f * erDelayL_.readLinear(erTaps_[7]);

            const float surrL = ap2L_.process(ap1L_.process(erL));
            const float surrR = ap2R_.process(ap1R_.process(erR));
            fbSurrL_ = sanitizeSample(surrL);
            fbSurrR_ = sanitizeSample(surrR);

            const float monoBoost = isMono ? (0.14f * curIntensity_) : 0.0f;
            const float depthMix = clampf((curDepth_ * (0.28f + 0.34f * curIntensity_) + monoBoost) * depthRouteScale, 0.0f, 0.56f);
            const float directKeep = 1.0f / std::sqrt(1.0f + depthMix * depthMix * 1.15f);

            const float wetL = hrtfL * directKeep + surrL * depthMix;
            const float wetR = hrtfR * directKeep + surrR * depthMix;

            // Stage 6: Smooth Master Dry/Wet Crossfade
            float outL = dryL + curWet_ * (wetL - dryL);
            float outR = dryR + curWet_ * (wetR - dryR);

            // Stage 7: True-Peak Soft-Knee Limiter (-0.3 dBFS ceiling = 0.966)
            const float peak = std::max(std::fabs(outL), std::fabs(outR));
            constexpr float kThreshold = 0.90f;
            const float desiredGain = (peak > kThreshold) ? (kThreshold / peak) : 1.0f;
            const float coeff = (desiredGain < limEnv_) ? limAttack_ : limRelease_;
            limEnv_ += coeff * (desiredGain - limEnv_);

            outL = softClip(outL * limEnv_);
            outR = softClip(outR * limEnv_);

            output[i * 2] = outL;
            output[i * 2 + 1] = outR;
        }
    }

    void processPcm16(const int16_t* input, int16_t* output, int frameCount, int inputChannels) {
        if (!input || !output || frameCount <= 0) return;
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

        const size_t neededIn = static_cast<size_t>(frameCount) * static_cast<size_t>(inputChannels);
        const size_t neededOut = static_cast<size_t>(frameCount) * 2;
        if (scratchIn_.size() < neededIn) scratchIn_.resize(neededIn);
        if (scratchOut_.size() < neededOut) scratchOut_.resize(neededOut);

        constexpr float kInv32768 = 1.0f / 32768.0f;
        for (size_t i = 0; i < neededIn; ++i) {
            scratchIn_[i] = static_cast<float>(input[i]) * kInv32768;
        }

        processFloat(scratchIn_.data(), scratchOut_.data(), frameCount, inputChannels);

        for (size_t i = 0; i < neededOut; ++i) {
            const float clamped = clampf(scratchOut_[i], -1.0f, 1.0f);
            const int32_t q = static_cast<int32_t>(std::lrintf(clamped * 32767.0f));
            output[i] = static_cast<int16_t>(std::max(-32768, std::min(32767, q)));
        }
    }

private:
    static inline float softClip(float x) {
        x = sanitizeSample(x);
        constexpr float kKnee = 0.90f;
        constexpr float kCeiling = 0.966f;
        const float ax = std::fabs(x);
        if (ax <= kKnee) return x;
        const float excess = (ax - kKnee) / (kCeiling - kKnee);
        const float shaped = kKnee + (kCeiling - kKnee) * std::tanh(excess);
        return (x >= 0.0f) ? shaped : -shaped;
    }

    void updateRouteAndBassFilters(float bassAmount, int routeProfile) {
        const bool isSpeaker = (routeProfile == kRouteProfileSpeaker);
        if (routeProfile != lastRouteProfile_) {
            const float hpHz = isSpeaker ? 55.0f : 28.0f;
            dcHpL_.setHighPass(sampleRate_, hpHz, 0.7071f);
            dcHpR_.setHighPass(sampleRate_, hpHz, 0.7071f);
            lastRouteProfile_ = routeProfile;
            lastBassDb_ = -999.0f;
        }
        const float maxDb = isSpeaker ? 4.5f : 7.5f;
        const float shelfHz = isSpeaker ? 115.0f : 85.0f;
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

    std::atomic<bool> targetEnabled_{false};
    std::atomic<float> targetIntensity_{0.45f};
    std::atomic<float> targetWidth_{0.40f};
    std::atomic<float> targetDepth_{0.30f};
    std::atomic<float> targetBass_{0.20f};
    std::atomic<float> targetCrossfeed_{0.35f};
    std::atomic<float> targetAzimuth_{0.0f};
    std::atomic<int> targetRouteProfile_{kRouteProfileHeadphones};

    float curWet_ = 0.0f;
    float curIntensity_ = 0.45f;
    float curWidth_ = 0.40f;
    float curDepth_ = 0.30f;
    float curBass_ = 0.20f;
    float curCrossfeed_ = 0.35f;
    float curAzimuth_ = 0.0f;
    float lastBassDb_ = -999.0f;
    int lastRouteProfile_ = -1;

    Biquad dcHpL_, dcHpR_;
    Biquad bassShelfL_, bassShelfR_;
    OnePoleLP bassSplitLpL_, bassSplitLpR_;
    OnePoleLP crossfeedLpL_, crossfeedLpR_;
    OnePoleLP headShadowLpL_, headShadowLpR_;
    OnePoleLP extShadowLpL_, extShadowLpR_;
    Biquad pinnaPresenceL_, pinnaPresenceR_;
    Biquad pinnaNotchL_, pinnaNotchR_;
    Biquad airShelfL_, airShelfR_;
    OnePoleLP reflDampLpL_, reflDampLpR_;

    DelayLine itdDelayL_, itdDelayR_;
    DelayLine crossfeedDelayL_, crossfeedDelayR_;
    DelayLine extDelayL_, extDelayR_;
    DelayLine erDelayL_, erDelayR_;
    AllpassFilter decorApL_, decorApR_;
    AllpassFilter ap1L_, ap2L_, ap1R_, ap2R_;
    float erTaps_[8] = {0};
    float crossfeedDelaySamples_ = 14.4f;
    float extDelaySamples_ = 23.0f;
    float fbSurrL_ = 0.0f;
    float fbSurrR_ = 0.0f;

    std::vector<float> scratchIn_;
    std::vector<float> scratchOut_;
};

} // namespace music_spatial
