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

struct SpatialParams {
    bool enabled = false;
    float spatialIntensity = 0.55f;   // 0.0 .. 1.0
    float stereoWidth = 0.50f;        // 0.0 .. 1.0
    float surroundDepth = 0.40f;      // 0.0 .. 1.0
    float bassEnhancement = 0.25f;    // 0.0 .. 1.0
    float crossfeed = 0.30f;          // 0.0 .. 1.0
    float azimuthDegrees = 0.0f;      // -60.0 .. +60.0 (dynamic spatial positioning)
};

inline float clampf(float v, float lo, float hi) {
    return (v < lo) ? lo : ((v > hi) ? hi : v);
}

inline float sanitizeSample(float s) {
    if (!std::isfinite(s)) return 0.0f;
    // Flush denormals for consistent low CPU usage on ARM/x86
    if (std::fabs(s) < 1e-24f) return 0.0f;
    return s;
}

/**
 * Direct Form II Transposed 2nd-order Biquad Filter.
 * Zero dynamic allocation, numerically stable for real-time audio.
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

    void setLowShelf(float sampleRate, float freqHz, float gainDb, float q = 0.75f) {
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

/**
 * First-order One-Pole Low-Pass Filter for head-shadowing, crossfeed, and air absorption.
 */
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

/**
 * Power-of-2 ring buffer delay line with linear fractional interpolation (zero allocation in audio path).
 */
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

/**
 * Schroeder Allpass Diffuser for decorrelated virtual surround envelopment.
 */
struct AllpassFilter {
    DelayLine line;
    float delaySamples = 64.0f;
    float feedback = 0.5f;

    void init(float sampleRate, float delayMs, float g) {
        delaySamples = std::max(4.0f, sampleRate * delayMs * 0.001f);
        feedback = clampf(g, -0.75f, 0.75f);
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
 * Independent Real-Time Spatial Audio DSP Engine.
 *
 * Pipeline (per stereo frame at native sample rate, zero resampling):
 *   1. Mono/Stereo normalization & smooth parameter interpolation (click-free)
 *   2. Subsonic DC guard (28 Hz HPF) + Bass Management (85 Hz Low-Shelf)
 *   3. Frequency-Selective Mid/Side Stereo Widening (bass < 140 Hz mono-anchored)
 *   4. Crossfeed (Bauer-style 700 Hz LPF + 0.28 ms ITD cross-channel blend)
 *   5. 3D HRTF & Dynamic Spatial Positioning (Woodworth ITD + head-shadow ILD + pinna cues)
 *   6. Virtual Surround & Depth Enhancement (6-tap damped early reflections + 2x Schroeder allpass)
 *   7. Smooth Dry/Wet Master Crossfade (true bypass when disabled)
 *   8. Peak-Tracking Soft-Knee Limiter (-0.3 dBFS ceiling) + NaN/Inf safety
 */
class SpatialAudioDspEngine {
public:
    SpatialAudioDspEngine() {
        configure(48000);
    }

    void configure(int sampleRateHz) {
        sampleRate_ = static_cast<float>(std::max(8000, std::min(sampleRateHz, 384000)));
        smoothCoeff_ = 1.0f - std::exp(-1.0f / (0.020f * sampleRate_)); // 20 ms smoothing

        // Limiter attack (0.5 ms) & release (80 ms)
        limAttack_ = 1.0f - std::exp(-1.0f / (0.0005f * sampleRate_));
        limRelease_ = 1.0f - std::exp(-1.0f / (0.080f * sampleRate_));
        limEnv_ = 1.0f;

        // Initialize filters for current sample rate
        dcHpL_.setHighPass(sampleRate_, 28.0f, 0.7071f);
        dcHpR_.setHighPass(sampleRate_, 28.0f, 0.7071f);
        bassSplitLpL_.setCutoff(sampleRate_, 140.0f);
        bassSplitLpR_.setCutoff(sampleRate_, 140.0f);
        crossfeedLpL_.setCutoff(sampleRate_, 700.0f);
        crossfeedLpR_.setCutoff(sampleRate_, 700.0f);
        headShadowLpL_.setCutoff(sampleRate_, 1450.0f);
        headShadowLpR_.setCutoff(sampleRate_, 1450.0f);
        reflDampLpL_.setCutoff(sampleRate_, 5200.0f);
        reflDampLpR_.setCutoff(sampleRate_, 5200.0f);

        // Pinna spectral shaping (subtle externalization cues at 4.5 kHz presence & 8.2 kHz dip)
        pinnaPresenceL_.setPeaking(sampleRate_, 4500.0f, 1.8f, 1.4f);
        pinnaPresenceR_.setPeaking(sampleRate_, 4500.0f, 1.8f, 1.4f);
        pinnaNotchL_.setPeaking(sampleRate_, 8200.0f, -1.6f, 2.2f);
        pinnaNotchR_.setPeaking(sampleRate_, 8200.0f, -1.6f, 2.2f);

        // Delay lines
        const uint32_t maxItdSamples = static_cast<uint32_t>(sampleRate_ * 0.004f) + 8; // 4 ms headroom
        itdDelayL_.init(maxItdSamples);
        itdDelayR_.init(maxItdSamples);
        crossfeedDelayL_.init(maxItdSamples);
        crossfeedDelayR_.init(maxItdSamples);

        const uint32_t maxErSamples = static_cast<uint32_t>(sampleRate_ * 0.060f) + 16; // 60 ms headroom
        erDelayL_.init(maxErSamples);
        erDelayR_.init(maxErSamples);

        // Prime-spaced Schroeder allpass diffusers (decorrelated L/R)
        ap1L_.init(sampleRate_, 4.7f, 0.46f);
        ap2L_.init(sampleRate_, 6.1f, 0.42f);
        ap1R_.init(sampleRate_, 5.3f, 0.46f);
        ap2R_.init(sampleRate_, 7.1f, 0.42f);

        // Early reflection tap times (ms)
        const float erMs[6] = {7.3f, 11.7f, 17.9f, 23.1f, 31.3f, 38.9f};
        for (int i = 0; i < 6; ++i) {
            erTaps_[i] = sampleRate_ * erMs[i] * 0.001f;
        }
        crossfeedDelaySamples_ = sampleRate_ * 0.00028f; // 0.28 ms natural interaural delay

        lastBassDb_ = -999.0f;
        updateBassShelf(curBass_);
        resetState();
    }

    void resetState() {
        dcHpL_.reset(); dcHpR_.reset();
        bassShelfL_.reset(); bassShelfR_.reset();
        bassSplitLpL_.reset(); bassSplitLpR_.reset();
        crossfeedLpL_.reset(); crossfeedLpR_.reset();
        headShadowLpL_.reset(); headShadowLpR_.reset();
        pinnaPresenceL_.reset(); pinnaPresenceR_.reset();
        pinnaNotchL_.reset(); pinnaNotchR_.reset();
        reflDampLpL_.reset(); reflDampLpR_.reset();
        itdDelayL_.reset(); itdDelayR_.reset();
        crossfeedDelayL_.reset(); crossfeedDelayR_.reset();
        erDelayL_.reset(); erDelayR_.reset();
        ap1L_.reset(); ap2L_.reset();
        ap1R_.reset(); ap2R_.reset();
        limEnv_ = 1.0f;
        // Snap smoothed parameters to targets on flush/seek so new tracks start cleanly
        curWet_ = targetEnabled_.load(std::memory_order_relaxed) ? 1.0f : 0.0f;
        curIntensity_ = targetIntensity_.load(std::memory_order_relaxed);
        curWidth_ = targetWidth_.load(std::memory_order_relaxed);
        curDepth_ = targetDepth_.load(std::memory_order_relaxed);
        curBass_ = targetBass_.load(std::memory_order_relaxed);
        curCrossfeed_ = targetCrossfeed_.load(std::memory_order_relaxed);
        curAzimuth_ = targetAzimuth_.load(std::memory_order_relaxed);
        lastBassDb_ = -999.0f;
        updateBassShelf(curBass_);
    }

    // Thread-safe real-time parameter setter (called from UI thread without locking audio thread)
    void setParameters(
        bool enabled,
        float spatialIntensity,
        float stereoWidth,
        float surroundDepth,
        float bassEnhancement,
        float crossfeed,
        float azimuthDegrees
    ) {
        targetEnabled_.store(enabled, std::memory_order_relaxed);
        targetIntensity_.store(clampf(spatialIntensity, 0.0f, 1.0f), std::memory_order_relaxed);
        targetWidth_.store(clampf(stereoWidth, 0.0f, 1.0f), std::memory_order_relaxed);
        targetDepth_.store(clampf(surroundDepth, 0.0f, 1.0f), std::memory_order_relaxed);
        targetBass_.store(clampf(bassEnhancement, 0.0f, 1.0f), std::memory_order_relaxed);
        targetCrossfeed_.store(clampf(crossfeed, 0.0f, 1.0f), std::memory_order_relaxed);
        targetAzimuth_.store(clampf(azimuthDegrees, -60.0f, 60.0f), std::memory_order_relaxed);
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
        return p;
    }

    /**
     * Process PCM float frames.
     * inputChannels may be 1 (mono) or 2 (stereo).
     * output is always interleaved stereo (frameCount * 2 floats).
     */
    void processFloat(const float* input, float* output, int frameCount, int inputChannels) {
        if (!input || !output || frameCount <= 0) return;

        const bool wantEnabled = targetEnabled_.load(std::memory_order_relaxed);
        const float tgtWet = wantEnabled ? 1.0f : 0.0f;

        // Fast bit-exact bypass when disabled and crossfade has settled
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

        // Update bass shelf once per buffer block if changed meaningfully (avoids per-sample trig)
        const float nextBass = curBass_ + (tgtBass - curBass_) * std::min(1.0f, smoothCoeff_ * frameCount);
        updateBassShelf(nextBass);

        const float s = smoothCoeff_;
        const bool isMono = (inputChannels == 1);
        const float baseHrtfItdSamples = sampleRate_ * 0.00022f; // 0.22 ms natural stereo virtual speaker ITD

        for (int i = 0; i < frameCount; ++i) {
            const float dryL = sanitizeSample(isMono ? input[i] : input[i * 2]);
            const float dryR = sanitizeSample(isMono ? input[i] : input[i * 2 + 1]);

            // Smooth parameters per-sample to eliminate zipper noise & clicks
            curWet_ += s * (tgtWet - curWet_);
            curIntensity_ += s * (tgtIntensity - curIntensity_);
            curWidth_ += s * (tgtWidth - curWidth_);
            curDepth_ += s * (tgtDepth - curDepth_);
            curBass_ += s * (tgtBass - curBass_);
            curCrossfeed_ += s * (tgtCrossfeed - curCrossfeed_);
            curAzimuth_ += s * (tgtAzimuth - curAzimuth_);

            // Stage 1: Subsonic rumble guard + Bass Management (85 Hz low-shelf)
            float xL = bassShelfL_.process(dcHpL_.process(dryL));
            float xR = bassShelfR_.process(dcHpR_.process(dryR));

            // Stage 2: Frequency-Selective Mid/Side Stereo Widening (bass < 140 Hz stays anchored in Mid)
            const float lowL = bassSplitLpL_.process(xL);
            const float lowR = bassSplitLpR_.process(xR);
            const float hiL = xL - lowL;
            const float hiR = xR - lowR;

            const float lowMid = 0.5f * (lowL + lowR);
            const float hiMid = 0.5f * (hiL + hiR);
            const float hiSide = 0.5f * (hiL - hiR);

            // Stereo width gain: 0.0 -> 0.70, 0.5 -> 1.35, 1.0 -> 2.00, RMS-balanced
            const float widthGain = 0.70f + curWidth_ * 1.30f;
            const float midAtten = 1.0f - 0.14f * curWidth_;
            const float widthNorm = 1.0f / std::sqrt(0.65f * midAtten * midAtten + 0.35f * widthGain * widthGain);
            const float wideHiL = (hiMid * midAtten + hiSide * widthGain) * widthNorm;
            const float wideHiR = (hiMid * midAtten - hiSide * widthGain) * widthNorm;

            // Keep low-end focused with gentle mono anchoring (preserves punch & prevents phase cancellation)
            const float lowSide = 0.5f * (lowL - lowR) * (1.0f - 0.55f * curIntensity_);
            float wL = (lowMid + lowSide) + wideHiL;
            float wR = (lowMid - lowSide) + wideHiR;

            // Stage 3: Adjustable Bauer-Style Crossfeed (700 Hz LPF + 0.28 ms ITD)
            crossfeedDelayL_.push(crossfeedLpL_.process(wL));
            crossfeedDelayR_.push(crossfeedLpR_.process(wR));
            const float cfAmt = curCrossfeed_ * 0.34f;
            const float cfNorm = 1.0f / (1.0f + cfAmt * 0.65f);
            const float cfL = (wL + cfAmt * crossfeedDelayR_.readLinear(crossfeedDelaySamples_)) * cfNorm;
            const float cfR = (wR + cfAmt * crossfeedDelayL_.readLinear(crossfeedDelaySamples_)) * cfNorm;

            // Stage 4: 3D HRTF & Dynamic Spatial Positioning (Woodworth ITD + Head-Shadow ILD + Pinna)
            const float thetaRad = curAzimuth_ * (kPi / 180.0f);
            // Woodworth spherical-head ITD: (a / c) * (theta + sin(theta)), a = 0.0875 m, c = 343 m/s
            const float woodworthSec = (0.0875f / 343.0f) * (std::fabs(thetaRad) + std::sin(std::fabs(thetaRad)));
            const float dynItdSamples = woodworthSec * sampleRate_;

            // Opposite ear gets both dynamic ITD and head-shadow low-pass attenuation
            const float delayL = (curAzimuth_ > 0.0f ? dynItdSamples : 0.0f) + baseHrtfItdSamples * curIntensity_ * 0.35f;
            const float delayR = (curAzimuth_ < 0.0f ? dynItdSamples : 0.0f) + baseHrtfItdSamples * curIntensity_ * 0.35f;

            itdDelayL_.push(cfL);
            itdDelayR_.push(cfR);
            const float itdL = itdDelayL_.readLinear(delayL);
            const float itdR = itdDelayR_.readLinear(delayR);

            // Head-shadowing ILD & pinna externalization cues
            const float shadowBlendL = (curAzimuth_ > 0.0f) ? clampf(curAzimuth_ / 60.0f, 0.0f, 1.0f) * 0.55f : 0.0f;
            const float shadowBlendR = (curAzimuth_ < 0.0f) ? clampf(-curAzimuth_ / 60.0f, 0.0f, 1.0f) * 0.55f : 0.0f;
            const float ildGainL = 1.0f - shadowBlendL * 0.38f;
            const float ildGainR = 1.0f - shadowBlendR * 0.38f;

            const float shL = (itdL * (1.0f - shadowBlendL) + headShadowLpL_.process(itdL) * shadowBlendL) * ildGainL;
            const float shR = (itdR * (1.0f - shadowBlendR) + headShadowLpR_.process(itdR) * shadowBlendR) * ildGainR;

            const float pinnaL = pinnaNotchL_.process(pinnaPresenceL_.process(shL));
            const float pinnaR = pinnaNotchR_.process(pinnaPresenceR_.process(shR));
            const float hrtfBlend = curIntensity_ * 0.65f;
            const float hrtfL = shL * (1.0f - hrtfBlend) + pinnaL * hrtfBlend;
            const float hrtfR = shR * (1.0f - hrtfBlend) + pinnaR * hrtfBlend;

            // Stage 5: Virtual Surround & Depth Enhancement (Early Reflections + Decorrelated Allpass)
            const float dampInL = reflDampLpL_.process(hrtfL);
            const float dampInR = reflDampLpR_.process(hrtfR);
            erDelayL_.push(dampInL);
            erDelayR_.push(dampInR);

            // 6 cross-coupled early reflection taps with decaying weights for natural 3D room depth
            const float erL =
                0.34f * erDelayL_.readLinear(erTaps_[0]) +
                0.26f * erDelayR_.readLinear(erTaps_[1]) -
                0.20f * erDelayL_.readLinear(erTaps_[2]) +
                0.15f * erDelayR_.readLinear(erTaps_[3]) -
                0.11f * erDelayL_.readLinear(erTaps_[4]) +
                0.08f * erDelayR_.readLinear(erTaps_[5]);

            const float erR =
                0.34f * erDelayR_.readLinear(erTaps_[0]) +
                0.26f * erDelayL_.readLinear(erTaps_[1]) -
                0.20f * erDelayR_.readLinear(erTaps_[2]) +
                0.15f * erDelayL_.readLinear(erTaps_[3]) -
                0.11f * erDelayR_.readLinear(erTaps_[4]) +
                0.08f * erDelayL_.readLinear(erTaps_[5]);

            // Decorrelated Schroeder allpass stage for enveloping virtual surround field
            const float surrL = ap2L_.process(ap1L_.process(erL));
            const float surrR = ap2R_.process(ap1R_.process(erR));

            // For mono sources, inject gentle stereo decorrelation so mono tracks gain genuine 3D space
            const float monoDecorBoost = isMono ? (0.14f * curIntensity_) : 0.0f;
            const float depthMix = clampf(curDepth_ * (0.18f + 0.30f * curIntensity_) + monoDecorBoost, 0.0f, 0.48f);
            const float directKeep = 1.0f - depthMix * 0.22f;

            const float wetL = hrtfL * directKeep + surrL * depthMix;
            const float wetR = hrtfR * directKeep + surrR * depthMix;

            // Stage 6: Smooth Master Dry/Wet Crossfade
            float outL = dryL + curWet_ * (wetL - dryL);
            float outR = dryR + curWet_ * (wetR - dryR);

            // Stage 7: True-Peak Tracking Soft-Knee Limiter (-0.3 dBFS ceiling = 0.966)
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

    /**
     * Convenience helper for 16-bit signed PCM interleaved buffers.
     */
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
        constexpr float kCeiling = 0.966f; // -0.3 dBFS
        const float ax = std::fabs(x);
        if (ax <= kKnee) return x;
        const float excess = (ax - kKnee) / (kCeiling - kKnee);
        const float shaped = kKnee + (kCeiling - kKnee) * std::tanh(excess);
        return (x >= 0.0f) ? shaped : -shaped;
    }

    void updateBassShelf(float bassAmount) {
        const float targetDb = clampf(bassAmount, 0.0f, 1.0f) * 6.0f; // 0 .. +6.0 dB at 85 Hz
        if (std::fabs(targetDb - lastBassDb_) >= 0.05f) {
            bassShelfL_.setLowShelf(sampleRate_, 85.0f, targetDb, 0.75f);
            bassShelfR_.setLowShelf(sampleRate_, 85.0f, targetDb, 0.75f);
            lastBassDb_ = targetDb;
        }
    }

    float sampleRate_ = 48000.0f;
    float smoothCoeff_ = 0.001f;
    float limAttack_ = 0.04f;
    float limRelease_ = 0.00025f;
    float limEnv_ = 1.0f;

    // Atomic targets written by UI thread
    std::atomic<bool> targetEnabled_{false};
    std::atomic<float> targetIntensity_{0.55f};
    std::atomic<float> targetWidth_{0.50f};
    std::atomic<float> targetDepth_{0.40f};
    std::atomic<float> targetBass_{0.25f};
    std::atomic<float> targetCrossfeed_{0.30f};
    std::atomic<float> targetAzimuth_{0.0f};

    // Per-sample smoothed values (audio thread only)
    float curWet_ = 0.0f;
    float curIntensity_ = 0.55f;
    float curWidth_ = 0.50f;
    float curDepth_ = 0.40f;
    float curBass_ = 0.25f;
    float curCrossfeed_ = 0.30f;
    float curAzimuth_ = 0.0f;
    float lastBassDb_ = -999.0f;

    // DSP filter & delay state
    Biquad dcHpL_, dcHpR_;
    Biquad bassShelfL_, bassShelfR_;
    OnePoleLP bassSplitLpL_, bassSplitLpR_;
    OnePoleLP crossfeedLpL_, crossfeedLpR_;
    OnePoleLP headShadowLpL_, headShadowLpR_;
    Biquad pinnaPresenceL_, pinnaPresenceR_;
    Biquad pinnaNotchL_, pinnaNotchR_;
    OnePoleLP reflDampLpL_, reflDampLpR_;

    DelayLine itdDelayL_, itdDelayR_;
    DelayLine crossfeedDelayL_, crossfeedDelayR_;
    DelayLine erDelayL_, erDelayR_;
    AllpassFilter ap1L_, ap2L_, ap1R_, ap2R_;
    float erTaps_[6] = {350.0f, 560.0f, 860.0f, 1110.0f, 1500.0f, 1870.0f};
    float crossfeedDelaySamples_ = 13.4f;

    // Pre-allocated scratch buffers for PCM16 path
    std::vector<float> scratchIn_;
    std::vector<float> scratchOut_;
};

} // namespace music_spatial
