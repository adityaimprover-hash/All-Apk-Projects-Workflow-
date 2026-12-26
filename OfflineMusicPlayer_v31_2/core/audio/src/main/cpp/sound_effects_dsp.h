#pragma once

#include <algorithm>
#include <atomic>
#include <cmath>
#include <cstdint>
#include <cstring>
#include <vector>

namespace music_sfx {

constexpr float kPi = 3.14159265358979323846f;
constexpr float kTwoPi = 6.28318530717958647692f;

inline float clampf(float v, float lo, float hi) {
    return (v < lo) ? lo : ((v > hi) ? hi : v);
}

inline float sanitizeSample(float s) {
    if (!std::isfinite(s)) return 0.0f;
    if (std::fabs(s) < 1e-24f) return 0.0f;
    return s;
}

struct SoundEffectsParams {
    bool masterEnabled = false;
    bool abBypassDry = false; // Real-time A/B dry comparison without losing user settings

    // A. Concert Hall
    bool concertHallEnabled = false;
    float concertHallIntensity = 0.60f;  // 0..1
    float concertHallDecay = 0.65f;      // 0..1
    float concertHallRoomSize = 0.72f;   // 0..1
    float concertHallWetMix = 0.45f;     // 0..1

    // B. Studio Room
    bool studioRoomEnabled = false;
    float studioRoomIntensity = 0.55f;   // 0..1
    float studioRoomAmbience = 0.45f;    // 0..1

    // C. Large Room
    bool largeRoomEnabled = false;
    float largeRoomIntensity = 0.60f;    // 0..1
    float largeRoomDimensions = 0.68f;   // 0..1
    float largeRoomDecay = 0.55f;        // 0..1

    // D. Tube Amp
    bool tubeAmpEnabled = false;
    float tubeAmpIntensity = 0.55f;      // 0..1
    float tubeAmpWarmth = 0.50f;         // 0..1

    // E. Clarity
    bool clarityEnabled = false;
    float clarityIntensity = 0.55f;      // 0..1
    float clarityPresence = 0.50f;       // 0..1

    // F. Bass Boost
    bool bassBoostEnabled = false;
    float bassBoostIntensity = 0.55f;    // 0..1
    float bassBoostDepth = 0.50f;        // 0..1 (65..105 Hz)

    // G. Virtual Surround (Headphone stereo enhancement — not discrete multichannel)
    bool virtualSurroundEnabled = false;
    float virtualSurroundIntensity = 0.60f; // 0..1
    float virtualSurroundWidth = 0.65f;     // 0..1

    // Compatibility coordination with independent Spatial Audio Engine
    bool spatialAudioActive = false;
    int spatialAudioMode = 0; // 0=Natural, 1=Wide Stereo, 2=Immersive, 3=Cinema, 4=Deep Space
};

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
 * 4x Oversampled Inter-Sample True-Peak Limiter (Zero-Allocation, Fixed Ring Buffers).
 *
 * Uses an 8-tap Hann-windowed sinc 4x polyphase FIR interpolator (phases 0.00, 0.25, 0.50, 0.75)
 * to detect inter-sample peaks (e.g., +2 dBTP fs/4 phase-shifted signals), paired with an
 * 8-sample lookahead buffer (0.167 ms @ 48 kHz / 0.181 ms @ 44.1 kHz), sliding-window minimum
 * target gain, smooth attack/hold/release envelope, and -0.3 dBTP (0.966) soft-knee ceiling.
 */
class TruePeakLimiter {
public:
    static constexpr int kFirTaps = 8;
    static constexpr int kLookaheadSamples = 8;
    static constexpr int kBufSize = 16;
    static constexpr int kBufMask = kBufSize - 1;

    static constexpr float kTargetCeiling = 0.942f; // -0.52 dBTP linear gain target
    static constexpr float kSoftKneeStart = 0.930f; // -0.63 dBTP soft-knee entry
    static constexpr float kHardCeiling   = 0.966f; // -0.30 dBTP strict output ceiling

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
        for (int i = 0; i < kLookaheadSamples; ++i) {
            peakRing_[i] = 0.0f;
        }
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
            const float tpL = detectChannelTruePeak4x(hL);
            const float tpR = detectChannelTruePeak4x(hR);
            maxTp = std::max(maxTp, std::max(tpL, tpR));
        }
        return maxTp;
    }

    inline void processStereoSample(float inL, float inR, float& outL, float& outR) {
        delayL_[writeIdx_] = sanitizeSample(inL);
        delayR_[writeIdx_] = sanitizeSample(inR);

        float hL[8], hR[8];
        for (int m = 0; m < 8; ++m) {
            const int idx = (writeIdx_ - m) & kBufMask;
            hL[m] = delayL_[idx];
            hR[m] = delayR_[idx];
        }

        const float tpNow = std::max(detectChannelTruePeak4x(hL), detectChannelTruePeak4x(hR));
        peakRing_[peakRingIdx_] = tpNow;
        peakRingIdx_ = (peakRingIdx_ + 1) % kLookaheadSamples;

        float windowPeak = tpNow;
        for (int i = 0; i < kLookaheadSamples; ++i) {
            if (peakRing_[i] > windowPeak) windowPeak = peakRing_[i];
        }

        const float desiredGain = (windowPeak > kTargetCeiling) ? (kTargetCeiling / windowPeak) : 1.0f;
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

        outL = softKneeCeiling(dL);
        outR = softKneeCeiling(dR);
    }

private:
    static inline float detectChannelTruePeak4x(const float h[8]) {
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

    static inline float softKneeCeiling(float x) {
        x = sanitizeSample(x);
        const float ax = std::fabs(x);
        if (ax <= kSoftKneeStart) return x;
        constexpr float kSpan = kHardCeiling - kSoftKneeStart;
        const float excess = (ax - kSoftKneeStart) / kSpan;
        const float shaped = kSoftKneeStart + kSpan * std::tanh(excess);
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

class AcousticSpaceUnit {
public:
    struct Profile {
        float preDelayMs;
        float erTapsMs[6];
        float fdnMs[4];
        float erDampHz;
        float fdnDampHz;
        float mudHpHz;
        float minFeedback;
        float maxFeedback;
        float erWeight;
        float tailWeight;
    };

    void configure(float sr, const Profile& prof) {
        sr_ = sr;
        prof_ = prof;

        preDelayBase_ = sr * prof.preDelayMs * 0.001f;
        const uint32_t maxPre = static_cast<uint32_t>(preDelayBase_ * 1.6f) + 16;
        preL_.init(maxPre);
        preR_.init(maxPre);

        float maxErMs = 0.0f;
        for (int i = 0; i < 6; ++i) {
            erTaps_[i] = sr * prof.erTapsMs[i] * 0.001f;
            maxErMs = std::max(maxErMs, prof.erTapsMs[i]);
        }
        const uint32_t maxErSamples = static_cast<uint32_t>(sr * maxErMs * 0.001f * 1.55f) + 16;
        erL_.init(maxErSamples);
        erR_.init(maxErSamples);
        erDampL_.setCutoff(sr, prof.erDampHz);
        erDampR_.setCutoff(sr, prof.erDampHz);

        for (int k = 0; k < 4; ++k) {
            fdnTaps_[k] = sr * prof.fdnMs[k] * 0.001f;
            fdnLines_[k].init(static_cast<uint32_t>(fdnTaps_[k] * 1.60f) + 16);
            fdnDamp_[k].setCutoff(sr, prof.fdnDampHz);
            fdnHp_[k].setCutoff(sr, prof.mudHpHz);
        }
        reset();
    }

    void reset() {
        preL_.reset(); preR_.reset();
        erL_.reset(); erR_.reset();
        erDampL_.reset(); erDampR_.reset();
        for (int k = 0; k < 4; ++k) {
            fdnLines_[k].reset();
            fdnDamp_[k].reset();
            fdnHp_[k].reset();
        }
    }

    inline void processWet(
        float xL, float xR,
        float roomScaleParam, float decayParam,
        float& outWetL, float& outWetR
    ) {
        const float sizeScale = 0.65f + clampf(roomScaleParam, 0.0f, 1.0f) * 0.75f;

        erL_.push(erDampL_.process(xL));
        erR_.push(erDampR_.process(xR));

        const float erL =
            0.34f * erL_.readLinear(erTaps_[0] * sizeScale) +
            0.27f * erR_.readLinear(erTaps_[1] * sizeScale) -
            0.21f * erL_.readLinear(erTaps_[2] * sizeScale) +
            0.16f * erR_.readLinear(erTaps_[3] * sizeScale) -
            0.12f * erL_.readLinear(erTaps_[4] * sizeScale) +
            0.09f * erR_.readLinear(erTaps_[5] * sizeScale);

        const float erR =
            0.34f * erR_.readLinear(erTaps_[0] * sizeScale) +
            0.27f * erL_.readLinear(erTaps_[1] * sizeScale) -
            0.21f * erR_.readLinear(erTaps_[2] * sizeScale) +
            0.16f * erL_.readLinear(erTaps_[3] * sizeScale) -
            0.12f * erR_.readLinear(erTaps_[4] * sizeScale) +
            0.09f * erL_.readLinear(erTaps_[5] * sizeScale);

        preL_.push(xL);
        preR_.push(xR);
        const float pdL = preL_.readLinear(preDelayBase_ * sizeScale);
        const float pdR = preR_.readLinear(preDelayBase_ * sizeScale);

        float d[4];
        for (int k = 0; k < 4; ++k) {
            const float raw = fdnLines_[k].readLinear(fdnTaps_[k] * sizeScale);
            d[k] = fdnHp_[k].process(fdnDamp_[k].process(raw));
        }

        const float h0 = 0.5f * (d[0] + d[1] + d[2] + d[3]);
        const float h1 = 0.5f * (d[0] - d[1] + d[2] - d[3]);
        const float h2 = 0.5f * (d[0] + d[1] - d[2] - d[3]);
        const float h3 = 0.5f * (d[0] - d[1] - d[2] + d[3]);

        const float fb = prof_.minFeedback + clampf(decayParam, 0.0f, 1.0f) * (prof_.maxFeedback - prof_.minFeedback);
        const float inGain = 0.45f;

        fdnLines_[0].push(sanitizeSample(h0 * fb + pdL * inGain));
        fdnLines_[1].push(sanitizeSample(h1 * fb + pdR * inGain));
        fdnLines_[2].push(sanitizeSample(h2 * fb + (pdL - pdR) * 0.55f * inGain));
        fdnLines_[3].push(sanitizeSample(h3 * fb + (pdL + pdR) * 0.55f * inGain));

        const float tailL = 0.62f * (d[0] + d[2] - 0.35f * d[1]);
        const float tailR = 0.62f * (d[1] - d[2] + 0.35f * d[3]);

        outWetL = erL * prof_.erWeight + tailL * prof_.tailWeight;
        outWetR = erR * prof_.erWeight + tailR * prof_.tailWeight;
    }

private:
    float sr_ = 48000.0f;
    Profile prof_{};
    float preDelayBase_ = 500.0f;
    DelayLine preL_, preR_;
    DelayLine erL_, erR_;
    OnePoleLP erDampL_, erDampR_;
    float erTaps_[6] = {0};
    DelayLine fdnLines_[4];
    OnePoleLP fdnDamp_[4];
    OnePoleHP fdnHp_[4];
    float fdnTaps_[4] = {0};
};

/**
 * Independent Real-Time Sound Effects DSP Engine (V30 Hardened).
 *
 * - 7 independent effects: Concert Hall, Studio Room, Large Room, Tube Amp, Clarity, Bass Boost, Virtual Surround
 * - 4x oversampled inter-sample true-peak limiter (-0.3 dBTP ceiling, 8-sample lookahead)
 * - Zero dynamic memory allocations in processFloat() and processPcm16() via fixed inline chunk buffers
 * - Lock-free atomic parameter updates with 20 ms per-sample smoothing
 */
class SoundEffectsDspEngine {
public:
    static constexpr int kPcmChunkFrames = 512;

    SoundEffectsDspEngine() {
        configure(48000);
    }

    void configure(int sampleRateHz) {
        sampleRate_ = static_cast<float>(std::max(8000, std::min(sampleRateHz, 384000)));
        smoothCoeff_ = 1.0f - std::exp(-1.0f / (0.020f * sampleRate_));
        sibEnvCoeff_ = 1.0f - std::exp(-1.0f / (0.008f * sampleRate_));

        subGuardL_.setHighPass(sampleRate_, 25.0f, 0.7071f);
        subGuardR_.setHighPass(sampleRate_, 25.0f, 0.7071f);
        tubeDcL_.setCutoff(sampleRate_, 18.0f);
        tubeDcR_.setCutoff(sampleRate_, 18.0f);
        tubeSmoothLpL_.setCutoff(sampleRate_, 9800.0f);
        tubeSmoothLpR_.setCutoff(sampleRate_, 9800.0f);

        sibSenseHpL_.setCutoff(sampleRate_, 6500.0f);
        sibSenseHpR_.setCutoff(sampleRate_, 6500.0f);

        vsLowSplitL_.setCutoff(sampleRate_, 150.0f);
        vsLowSplitR_.setCutoff(sampleRate_, 150.0f);
        vsApA1_.setAllpass(sampleRate_, 580.0f, 0.7071f);
        vsApA2_.setAllpass(sampleRate_, 2400.0f, 0.7071f);
        vsApB1_.setAllpass(sampleRate_, 1180.0f, 0.7071f);
        vsApB2_.setAllpass(sampleRate_, 4900.0f, 0.7071f);
        vsMicroDelayL_.init(static_cast<uint32_t>(sampleRate_ * 0.002f) + 8);
        vsMicroDelayR_.init(static_cast<uint32_t>(sampleRate_ * 0.002f) + 8);
        vsMicroDelaySamples_ = sampleRate_ * 0.00022f;

        const AcousticSpaceUnit::Profile concertProf = {
            22.0f,
            {11.3f, 17.9f, 25.1f, 33.7f, 42.3f, 51.9f},
            {37.3f, 46.7f, 57.1f, 68.3f},
            4600.0f, 3800.0f, 180.0f,
            0.52f, 0.80f,
            0.42f, 0.78f
        };
        concertHall_.configure(sampleRate_, concertProf);

        const AcousticSpaceUnit::Profile studioProf = {
            5.0f,
            {4.3f, 7.1f, 10.3f, 13.7f, 16.9f, 19.7f},
            {13.7f, 17.9f, 22.3f, 27.1f},
            6800.0f, 6000.0f, 250.0f,
            0.22f, 0.44f,
            0.65f, 0.36f
        };
        studioRoom_.configure(sampleRate_, studioProf);

        const AcousticSpaceUnit::Profile largeProf = {
            12.0f,
            {8.3f, 13.1f, 18.7f, 23.9f, 29.3f, 34.1f},
            {23.9f, 31.1f, 38.9f, 45.7f},
            5400.0f, 4600.0f, 200.0f,
            0.38f, 0.66f,
            0.52f, 0.58f
        };
        largeRoom_.configure(sampleRate_, largeProf);

        truePeakLimiter_.configure(sampleRate_);

        invalidateFilterCaches();
        resetState();
    }

    void resetState() {
        subGuardL_.reset(); subGuardR_.reset();
        bassShelfL_.reset(); bassShelfR_.reset();
        bassMudDipL_.reset(); bassMudDipR_.reset();
        tubeWarmthL_.reset(); tubeWarmthR_.reset();
        tubeDcL_.reset(); tubeDcR_.reset();
        tubeSmoothLpL_.reset(); tubeSmoothLpR_.reset();
        clarityPresL_.reset(); clarityPresR_.reset();
        clarityDetailL_.reset(); clarityDetailR_.reset();
        clarityAirL_.reset(); clarityAirR_.reset();
        sibSenseHpL_.reset(); sibSenseHpR_.reset();
        sibEnv_ = 0.0f;

        vsLowSplitL_.reset(); vsLowSplitR_.reset();
        vsApA1_.reset(); vsApA2_.reset();
        vsApB1_.reset(); vsApB2_.reset();
        vsMicroDelayL_.reset(); vsMicroDelayR_.reset();

        concertHall_.reset();
        studioRoom_.reset();
        largeRoom_.reset();
        truePeakLimiter_.reset();

        curMasterWet_ = wantActiveNow() ? 1.0f : 0.0f;
        curConcertOn_ = tConcertOn_.load(std::memory_order_relaxed) ? 1.0f : 0.0f;
        curStudioOn_ = tStudioOn_.load(std::memory_order_relaxed) ? 1.0f : 0.0f;
        curLargeOn_ = tLargeOn_.load(std::memory_order_relaxed) ? 1.0f : 0.0f;
        curTubeOn_ = tTubeOn_.load(std::memory_order_relaxed) ? 1.0f : 0.0f;
        curClarityOn_ = tClarityOn_.load(std::memory_order_relaxed) ? 1.0f : 0.0f;
        curBassOn_ = tBassOn_.load(std::memory_order_relaxed) ? 1.0f : 0.0f;
        curVsOn_ = tVsOn_.load(std::memory_order_relaxed) ? 1.0f : 0.0f;

        curConcertInt_ = tConcertInt_.load(std::memory_order_relaxed);
        curConcertDecay_ = tConcertDecay_.load(std::memory_order_relaxed);
        curConcertSize_ = tConcertSize_.load(std::memory_order_relaxed);
        curConcertWet_ = tConcertWet_.load(std::memory_order_relaxed);

        curStudioInt_ = tStudioInt_.load(std::memory_order_relaxed);
        curStudioAmb_ = tStudioAmb_.load(std::memory_order_relaxed);

        curLargeInt_ = tLargeInt_.load(std::memory_order_relaxed);
        curLargeDim_ = tLargeDim_.load(std::memory_order_relaxed);
        curLargeDecay_ = tLargeDecay_.load(std::memory_order_relaxed);

        curTubeInt_ = tTubeInt_.load(std::memory_order_relaxed);
        curTubeWarmth_ = tTubeWarmth_.load(std::memory_order_relaxed);

        curClarityInt_ = tClarityInt_.load(std::memory_order_relaxed);
        curClarityPres_ = tClarityPres_.load(std::memory_order_relaxed);

        curBassInt_ = tBassInt_.load(std::memory_order_relaxed);
        curBassDepth_ = tBassDepth_.load(std::memory_order_relaxed);

        curVsInt_ = tVsInt_.load(std::memory_order_relaxed);
        curVsWidth_ = tVsWidth_.load(std::memory_order_relaxed);

        invalidateFilterCaches();
        updateBlockFilters();
    }

    void setParameters(const SoundEffectsParams& p) {
        tMasterOn_.store(p.masterEnabled, std::memory_order_relaxed);
        tAbDry_.store(p.abBypassDry, std::memory_order_relaxed);

        tConcertOn_.store(p.concertHallEnabled, std::memory_order_relaxed);
        tConcertInt_.store(clampf(p.concertHallIntensity, 0.0f, 1.0f), std::memory_order_relaxed);
        tConcertDecay_.store(clampf(p.concertHallDecay, 0.0f, 1.0f), std::memory_order_relaxed);
        tConcertSize_.store(clampf(p.concertHallRoomSize, 0.0f, 1.0f), std::memory_order_relaxed);
        tConcertWet_.store(clampf(p.concertHallWetMix, 0.0f, 1.0f), std::memory_order_relaxed);

        tStudioOn_.store(p.studioRoomEnabled, std::memory_order_relaxed);
        tStudioInt_.store(clampf(p.studioRoomIntensity, 0.0f, 1.0f), std::memory_order_relaxed);
        tStudioAmb_.store(clampf(p.studioRoomAmbience, 0.0f, 1.0f), std::memory_order_relaxed);

        tLargeOn_.store(p.largeRoomEnabled, std::memory_order_relaxed);
        tLargeInt_.store(clampf(p.largeRoomIntensity, 0.0f, 1.0f), std::memory_order_relaxed);
        tLargeDim_.store(clampf(p.largeRoomDimensions, 0.0f, 1.0f), std::memory_order_relaxed);
        tLargeDecay_.store(clampf(p.largeRoomDecay, 0.0f, 1.0f), std::memory_order_relaxed);

        tTubeOn_.store(p.tubeAmpEnabled, std::memory_order_relaxed);
        tTubeInt_.store(clampf(p.tubeAmpIntensity, 0.0f, 1.0f), std::memory_order_relaxed);
        tTubeWarmth_.store(clampf(p.tubeAmpWarmth, 0.0f, 1.0f), std::memory_order_relaxed);

        tClarityOn_.store(p.clarityEnabled, std::memory_order_relaxed);
        tClarityInt_.store(clampf(p.clarityIntensity, 0.0f, 1.0f), std::memory_order_relaxed);
        tClarityPres_.store(clampf(p.clarityPresence, 0.0f, 1.0f), std::memory_order_relaxed);

        tBassOn_.store(p.bassBoostEnabled, std::memory_order_relaxed);
        tBassInt_.store(clampf(p.bassBoostIntensity, 0.0f, 1.0f), std::memory_order_relaxed);
        tBassDepth_.store(clampf(p.bassBoostDepth, 0.0f, 1.0f), std::memory_order_relaxed);

        tVsOn_.store(p.virtualSurroundEnabled, std::memory_order_relaxed);
        tVsInt_.store(clampf(p.virtualSurroundIntensity, 0.0f, 1.0f), std::memory_order_relaxed);
        tVsWidth_.store(clampf(p.virtualSurroundWidth, 0.0f, 1.0f), std::memory_order_relaxed);

        tSpatialActive_.store(p.spatialAudioActive, std::memory_order_relaxed);
        tSpatialMode_.store(p.spatialAudioMode, std::memory_order_relaxed);
    }

    bool isEffectivelyBypassed() const {
        return !wantActiveNow();
    }

    void processFloat(const float* input, float* output, int frameCount, int inputChannels) {
        if (!input || !output || frameCount <= 0) return;
        if (inputChannels != 1 && inputChannels != 2) return;

        const bool activeNow = wantActiveNow();
        const float tgtMasterWet = activeNow ? 1.0f : 0.0f;

        if (!activeNow && curMasterWet_ < 1e-6f) {
            curMasterWet_ = 0.0f;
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

        const float tgtConcertOn = tConcertOn_.load(std::memory_order_relaxed) ? 1.0f : 0.0f;
        const float tgtStudioOn = tStudioOn_.load(std::memory_order_relaxed) ? 1.0f : 0.0f;
        const float tgtLargeOn = tLargeOn_.load(std::memory_order_relaxed) ? 1.0f : 0.0f;
        const float tgtTubeOn = tTubeOn_.load(std::memory_order_relaxed) ? 1.0f : 0.0f;
        const float tgtClarityOn = tClarityOn_.load(std::memory_order_relaxed) ? 1.0f : 0.0f;
        const float tgtBassOn = tBassOn_.load(std::memory_order_relaxed) ? 1.0f : 0.0f;
        const float tgtVsOn = tVsOn_.load(std::memory_order_relaxed) ? 1.0f : 0.0f;

        const float tgtConcertInt = tConcertInt_.load(std::memory_order_relaxed);
        const float tgtConcertDecay = tConcertDecay_.load(std::memory_order_relaxed);
        const float tgtConcertSize = tConcertSize_.load(std::memory_order_relaxed);
        const float tgtConcertWet = tConcertWet_.load(std::memory_order_relaxed);

        const float tgtStudioInt = tStudioInt_.load(std::memory_order_relaxed);
        const float tgtStudioAmb = tStudioAmb_.load(std::memory_order_relaxed);

        const float tgtLargeInt = tLargeInt_.load(std::memory_order_relaxed);
        const float tgtLargeDim = tLargeDim_.load(std::memory_order_relaxed);
        const float tgtLargeDecay = tLargeDecay_.load(std::memory_order_relaxed);

        const float tgtTubeInt = tTubeInt_.load(std::memory_order_relaxed);
        const float tgtTubeWarmth = tTubeWarmth_.load(std::memory_order_relaxed);

        const float tgtClarityInt = tClarityInt_.load(std::memory_order_relaxed);
        const float tgtClarityPres = tClarityPres_.load(std::memory_order_relaxed);

        const float tgtBassInt = tBassInt_.load(std::memory_order_relaxed);
        const float tgtBassDepth = tBassDepth_.load(std::memory_order_relaxed);

        const float tgtVsInt = tVsInt_.load(std::memory_order_relaxed);
        const float tgtVsWidth = tVsWidth_.load(std::memory_order_relaxed);

        const bool spatialActive = tSpatialActive_.load(std::memory_order_relaxed);
        const int spatialMode = tSpatialMode_.load(std::memory_order_relaxed);

        updateBlockFilters();

        const float reverbSpatialGuard = (spatialActive && spatialMode >= 2) ? 0.72f : 1.0f;
        const float widthSpatialGuard = spatialActive ? 0.65f : 1.0f;

        const float s = smoothCoeff_;
        const bool isMono = (inputChannels == 1);

        for (int i = 0; i < frameCount; ++i) {
            const float dryL = sanitizeSample(isMono ? input[i] : input[i * 2]);
            const float dryR = sanitizeSample(isMono ? input[i] : input[i * 2 + 1]);

            curMasterWet_ += s * (tgtMasterWet - curMasterWet_);
            curConcertOn_ += s * (tgtConcertOn - curConcertOn_);
            curStudioOn_ += s * (tgtStudioOn - curStudioOn_);
            curLargeOn_ += s * (tgtLargeOn - curLargeOn_);
            curTubeOn_ += s * (tgtTubeOn - curTubeOn_);
            curClarityOn_ += s * (tgtClarityOn - curClarityOn_);
            curBassOn_ += s * (tgtBassOn - curBassOn_);
            curVsOn_ += s * (tgtVsOn - curVsOn_);

            curConcertInt_ += s * (tgtConcertInt - curConcertInt_);
            curConcertDecay_ += s * (tgtConcertDecay - curConcertDecay_);
            curConcertSize_ += s * (tgtConcertSize - curConcertSize_);
            curConcertWet_ += s * (tgtConcertWet - curConcertWet_);
            curStudioInt_ += s * (tgtStudioInt - curStudioInt_);
            curStudioAmb_ += s * (tgtStudioAmb - curStudioAmb_);
            curLargeInt_ += s * (tgtLargeInt - curLargeInt_);
            curLargeDim_ += s * (tgtLargeDim - curLargeDim_);
            curLargeDecay_ += s * (tgtLargeDecay - curLargeDecay_);
            curTubeInt_ += s * (tgtTubeInt - curTubeInt_);
            curTubeWarmth_ += s * (tgtTubeWarmth - curTubeWarmth_);
            curClarityInt_ += s * (tgtClarityInt - curClarityInt_);
            curClarityPres_ += s * (tgtClarityPres - curClarityPres_);
            curBassInt_ += s * (tgtBassInt - curBassInt_);
            curBassDepth_ += s * (tgtBassDepth - curBassDepth_);
            curVsInt_ += s * (tgtVsInt - curVsInt_);
            curVsWidth_ += s * (tgtVsWidth - curVsWidth_);

            float xL = subGuardL_.process(dryL);
            float xR = subGuardR_.process(dryR);

            // STAGE 1: BASS BOOST
            if (curBassOn_ > 1e-4f) {
                const float bL = bassMudDipL_.process(bassShelfL_.process(xL));
                const float bR = bassMudDipR_.process(bassShelfR_.process(xR));
                const float headroom = 1.0f / (1.0f + 0.22f * curBassOn_ * curBassInt_);
                xL = (xL + curBassOn_ * (bL - xL)) * headroom;
                xR = (xR + curBassOn_ * (bR - xR)) * headroom;
            }

            // STAGE 2: TUBE AMP
            if (curTubeOn_ > 1e-4f) {
                const float wL = tubeWarmthL_.process(xL);
                const float wR = tubeWarmthR_.process(xR);
                const float drive = 1.15f + curTubeInt_ * 2.65f;
                const float asymBias = 0.08f + curTubeInt_ * 0.14f;
                const float normDiv = std::max(std::tanh(drive * 0.88f), 0.55f);
                const float biasTanh = std::tanh(asymBias);

                const float dL = wL * drive;
                const float sL = ((std::tanh(dL + asymBias) - biasTanh) / (1.0f + 0.18f * std::fabs(dL))) / normDiv;
                const float dR = wR * drive;
                const float sR = ((std::tanh(dR + asymBias) - biasTanh) / (1.0f + 0.18f * std::fabs(dR))) / normDiv;

                const float satL = tubeSmoothLpL_.process(tubeDcL_.process(sL));
                const float satR = tubeSmoothLpR_.process(tubeDcR_.process(sR));
                const float blend = clampf(curTubeOn_ * (0.45f + 0.50f * curTubeInt_), 0.0f, 0.95f);
                xL = xL * (1.0f - blend) + satL * blend;
                xR = xR * (1.0f - blend) + satR * blend;
            }

            // STAGE 3: CLARITY
            if (curClarityOn_ > 1e-4f) {
                const float hiSense = 0.5f * (std::fabs(sibSenseHpL_.process(xL)) + std::fabs(sibSenseHpR_.process(xR)));
                sibEnv_ += sibEnvCoeff_ * (hiSense - sibEnv_);
                const float sibilanceGuard = clampf(1.0f - std::max(0.0f, sibEnv_ - 0.14f) * 2.6f, 0.38f, 1.0f);

                const float cL = clarityAirL_.process(clarityDetailL_.process(clarityPresL_.process(xL)));
                const float cR = clarityAirR_.process(clarityDetailR_.process(clarityPresR_.process(xR)));
                const float amt = curClarityOn_ * sibilanceGuard;
                const float clTrim = 1.0f / (1.0f + 0.12f * amt * curClarityInt_);
                xL = (xL + amt * (cL - xL)) * clTrim;
                xR = (xR + amt * (cR - xR)) * clTrim;
            }

            // STAGE 4: VIRTUAL SURROUND (Stereo Headphone Enhancement, Mono-Compatible)
            if (curVsOn_ > 1e-4f) {
                const float lowL = vsLowSplitL_.process(xL);
                const float lowR = vsLowSplitR_.process(xR);
                const float hiL = xL - lowL;
                const float hiR = xR - lowR;

                const float lowMid = 0.5f * (lowL + lowR);
                const float lowSide = 0.5f * (lowL - lowR) * (1.0f - 0.65f * curVsOn_ * curVsInt_);

                const float hiMid = 0.5f * (hiL + hiR);
                const float hiSide = 0.5f * (hiL - hiR);

                const float dA = vsApA2_.process(vsApA1_.process(hiMid + hiSide * 0.25f));
                const float dB = vsApB2_.process(vsApB1_.process(hiMid - hiSide * 0.25f));
                const float decorSide = 0.5f * (dA - dB);

                const float effAmt = curVsOn_ * widthSpatialGuard;
                const float sideGain = 1.0f + effAmt * curVsWidth_ * (0.95f + 0.65f * curVsInt_);
                const float decorGain = effAmt * (isMono ? 0.55f : 0.30f) * curVsInt_ * (0.45f + 0.55f * curVsWidth_);

                const float norm = 1.0f / std::sqrt(0.84f + 0.16f * sideGain * sideGain);
                const float outSide = (hiSide * sideGain + decorSide * decorGain) * norm;

                vsMicroDelayL_.push(outSide);
                vsMicroDelayR_.push(-outSide);
                const float microCue = effAmt * curVsInt_ * 0.14f;
                const float sL = outSide * (1.0f - microCue) + vsMicroDelayL_.readLinear(vsMicroDelaySamples_) * microCue;
                const float sR = -outSide * (1.0f - microCue) + vsMicroDelayR_.readLinear(vsMicroDelaySamples_) * microCue;

                xL = (lowMid + lowSide) + hiMid + sL;
                xR = (lowMid - lowSide) + hiMid + sR;
            }

            // STAGE 5: INDEPENDENT ACOUSTIC SPACES
            float revSumL = 0.0f;
            float revSumR = 0.0f;
            float totalWetWeight = 0.0f;

            if (curConcertOn_ > 1e-4f) {
                float wL = 0.0f, wR = 0.0f;
                concertHall_.processWet(xL, xR, curConcertSize_, curConcertDecay_, wL, wR);
                const float g = curConcertOn_ * curConcertInt_ * (0.18f + 0.62f * curConcertWet_) * reverbSpatialGuard;
                revSumL += wL * g;
                revSumR += wR * g;
                totalWetWeight += g;
            }

            if (curStudioOn_ > 1e-4f) {
                float wL = 0.0f, wR = 0.0f;
                studioRoom_.processWet(xL, xR, 0.45f + 0.35f * curStudioAmb_, curStudioAmb_, wL, wR);
                const float g = curStudioOn_ * curStudioInt_ * (0.16f + 0.44f * curStudioAmb_) * reverbSpatialGuard;
                revSumL += wL * g;
                revSumR += wR * g;
                totalWetWeight += g;
            }

            if (curLargeOn_ > 1e-4f) {
                float wL = 0.0f, wR = 0.0f;
                largeRoom_.processWet(xL, xR, curLargeDim_, curLargeDecay_, wL, wR);
                const float g = curLargeOn_ * curLargeInt_ * (0.18f + 0.52f * curLargeDim_) * reverbSpatialGuard;
                revSumL += wL * g;
                revSumR += wR * g;
                totalWetWeight += g;
            }

            if (totalWetWeight > 1e-5f) {
                const float stackNorm = (totalWetWeight > 0.65f) ? (0.65f / totalWetWeight) : 1.0f;
                const float effWet = totalWetWeight * stackNorm;
                const float directKeep = 1.0f / std::sqrt(1.0f + effWet * effWet * 0.90f);
                xL = xL * directKeep + revSumL * stackNorm;
                xR = xR * directKeep + revSumR * stackNorm;
            }

            // STAGE 6: MASTER SMOOTH CROSSFADE + 4x OVERSAMPLED INTER-SAMPLE TRUE-PEAK LIMITER (-0.3 dBTP)
            const float preLimL = dryL + curMasterWet_ * (xL - dryL);
            const float preLimR = dryR + curMasterWet_ * (xR - dryR);

            float outL = 0.0f;
            float outR = 0.0f;
            truePeakLimiter_.processStereoSample(preLimL, preLimR, outL, outR);

            output[i * 2] = outL;
            output[i * 2 + 1] = outR;
        }
    }

    /**
     * Real-time zero-allocation PCM16 processing using fixed preallocated inline chunk buffers
     * (`kPcmChunkFrames = 512`). Safely handles arbitrary or changing block sizes without ever
     * allocating heap memory or blocking the audio thread.
     */
    void processPcm16(const int16_t* input, int16_t* output, int frameCount, int inputChannels) {
        if (!input || !output || frameCount <= 0) return;
        if (inputChannels != 1 && inputChannels != 2) return;

        const bool activeNow = wantActiveNow();
        if (!activeNow && curMasterWet_ < 1e-6f) {
            curMasterWet_ = 0.0f;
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
    bool wantActiveNow() const {
        if (!tMasterOn_.load(std::memory_order_relaxed) || tAbDry_.load(std::memory_order_relaxed)) {
            return false;
        }
        return tConcertOn_.load(std::memory_order_relaxed) ||
               tStudioOn_.load(std::memory_order_relaxed) ||
               tLargeOn_.load(std::memory_order_relaxed) ||
               tTubeOn_.load(std::memory_order_relaxed) ||
               tClarityOn_.load(std::memory_order_relaxed) ||
               tBassOn_.load(std::memory_order_relaxed) ||
               tVsOn_.load(std::memory_order_relaxed);
    }

    void invalidateFilterCaches() {
        lastBassDb_ = -999.0f;
        lastBassHz_ = -999.0f;
        lastTubeWarmthDb_ = -999.0f;
        lastClarityPresDb_ = -999.0f;
        lastClarityAirDb_ = -999.0f;
    }

    void updateBlockFilters() {
        const float bassInt = tBassInt_.load(std::memory_order_relaxed);
        const float bassDepth = tBassDepth_.load(std::memory_order_relaxed);
        const float bassDb = clampf(bassInt, 0.0f, 1.0f) * 8.5f;
        const float bassHz = 105.0f - clampf(bassDepth, 0.0f, 1.0f) * 40.0f;
        if (std::fabs(bassDb - lastBassDb_) >= 0.05f || std::fabs(bassHz - lastBassHz_) >= 0.5f) {
            bassShelfL_.setLowShelf(sampleRate_, bassHz, bassDb, 0.72f);
            bassShelfR_.setLowShelf(sampleRate_, bassHz, bassDb, 0.72f);
            const float mudDipDb = -1.8f * clampf(bassInt, 0.0f, 1.0f);
            bassMudDipL_.setPeaking(sampleRate_, 260.0f, mudDipDb, 1.1f);
            bassMudDipR_.setPeaking(sampleRate_, 260.0f, mudDipDb, 1.1f);
            lastBassDb_ = bassDb;
            lastBassHz_ = bassHz;
        }

        const float warmthDb = clampf(tTubeWarmth_.load(std::memory_order_relaxed), 0.0f, 1.0f) * 3.2f;
        if (std::fabs(warmthDb - lastTubeWarmthDb_) >= 0.05f) {
            tubeWarmthL_.setLowShelf(sampleRate_, 190.0f, warmthDb, 0.70f);
            tubeWarmthR_.setLowShelf(sampleRate_, 190.0f, warmthDb, 0.70f);
            lastTubeWarmthDb_ = warmthDb;
        }

        const float cInt = clampf(tClarityInt_.load(std::memory_order_relaxed), 0.0f, 1.0f);
        const float cPres = clampf(tClarityPres_.load(std::memory_order_relaxed), 0.0f, 1.0f);
        const float presDb = cInt * (2.2f + 2.6f * cPres);
        const float detailDb = cInt * (1.8f + 1.4f * cPres);
        const float airDb = cInt * 2.2f;
        if (std::fabs(presDb - lastClarityPresDb_) >= 0.05f || std::fabs(airDb - lastClarityAirDb_) >= 0.05f) {
            clarityPresL_.setPeaking(sampleRate_, 2800.0f, presDb, 1.25f);
            clarityPresR_.setPeaking(sampleRate_, 2800.0f, presDb, 1.25f);
            clarityDetailL_.setPeaking(sampleRate_, 6200.0f, detailDb, 1.6f);
            clarityDetailR_.setPeaking(sampleRate_, 6200.0f, detailDb, 1.6f);
            clarityAirL_.setHighShelf(sampleRate_, 11500.0f, airDb, 0.7071f);
            clarityAirR_.setHighShelf(sampleRate_, 11500.0f, airDb, 0.7071f);
            lastClarityPresDb_ = presDb;
            lastClarityAirDb_ = airDb;
        }
    }

    float sampleRate_ = 48000.0f;
    float smoothCoeff_ = 0.001f;
    float sibEnvCoeff_ = 0.002f;
    float sibEnv_ = 0.0f;

    std::atomic<bool> tMasterOn_{false};
    std::atomic<bool> tAbDry_{false};

    std::atomic<bool> tConcertOn_{false};
    std::atomic<float> tConcertInt_{0.60f};
    std::atomic<float> tConcertDecay_{0.65f};
    std::atomic<float> tConcertSize_{0.72f};
    std::atomic<float> tConcertWet_{0.45f};

    std::atomic<bool> tStudioOn_{false};
    std::atomic<float> tStudioInt_{0.55f};
    std::atomic<float> tStudioAmb_{0.45f};

    std::atomic<bool> tLargeOn_{false};
    std::atomic<float> tLargeInt_{0.60f};
    std::atomic<float> tLargeDim_{0.68f};
    std::atomic<float> tLargeDecay_{0.55f};

    std::atomic<bool> tTubeOn_{false};
    std::atomic<float> tTubeInt_{0.55f};
    std::atomic<float> tTubeWarmth_{0.50f};

    std::atomic<bool> tClarityOn_{false};
    std::atomic<float> tClarityInt_{0.55f};
    std::atomic<float> tClarityPres_{0.50f};

    std::atomic<bool> tBassOn_{false};
    std::atomic<float> tBassInt_{0.55f};
    std::atomic<float> tBassDepth_{0.50f};

    std::atomic<bool> tVsOn_{false};
    std::atomic<float> tVsInt_{0.60f};
    std::atomic<float> tVsWidth_{0.65f};

    std::atomic<bool> tSpatialActive_{false};
    std::atomic<int> tSpatialMode_{0};

    float curMasterWet_ = 0.0f;
    float curConcertOn_ = 0.0f, curStudioOn_ = 0.0f, curLargeOn_ = 0.0f;
    float curTubeOn_ = 0.0f, curClarityOn_ = 0.0f, curBassOn_ = 0.0f, curVsOn_ = 0.0f;

    float curConcertInt_ = 0.60f, curConcertDecay_ = 0.65f, curConcertSize_ = 0.72f, curConcertWet_ = 0.45f;
    float curStudioInt_ = 0.55f, curStudioAmb_ = 0.45f;
    float curLargeInt_ = 0.60f, curLargeDim_ = 0.68f, curLargeDecay_ = 0.55f;
    float curTubeInt_ = 0.55f, curTubeWarmth_ = 0.50f;
    float curClarityInt_ = 0.55f, curClarityPres_ = 0.50f;
    float curBassInt_ = 0.55f, curBassDepth_ = 0.50f;
    float curVsInt_ = 0.60f, curVsWidth_ = 0.65f;

    float lastBassDb_ = -999.0f, lastBassHz_ = -999.0f;
    float lastTubeWarmthDb_ = -999.0f;
    float lastClarityPresDb_ = -999.0f, lastClarityAirDb_ = -999.0f;

    Biquad subGuardL_, subGuardR_;
    Biquad bassShelfL_, bassShelfR_;
    Biquad bassMudDipL_, bassMudDipR_;
    Biquad tubeWarmthL_, tubeWarmthR_;
    OnePoleHP tubeDcL_, tubeDcR_;
    OnePoleLP tubeSmoothLpL_, tubeSmoothLpR_;
    Biquad clarityPresL_, clarityPresR_;
    Biquad clarityDetailL_, clarityDetailR_;
    Biquad clarityAirL_, clarityAirR_;
    OnePoleHP sibSenseHpL_, sibSenseHpR_;

    OnePoleLP vsLowSplitL_, vsLowSplitR_;
    Biquad vsApA1_, vsApA2_, vsApB1_, vsApB2_;
    DelayLine vsMicroDelayL_, vsMicroDelayR_;
    float vsMicroDelaySamples_ = 10.5f;

    AcousticSpaceUnit concertHall_;
    AcousticSpaceUnit studioRoom_;
    AcousticSpaceUnit largeRoom_;
    TruePeakLimiter truePeakLimiter_;

    float pcmChunkIn_[kPcmChunkFrames * 2] = {0};
    float pcmChunkOut_[kPcmChunkFrames * 2] = {0};
};

} // namespace music_sfx
