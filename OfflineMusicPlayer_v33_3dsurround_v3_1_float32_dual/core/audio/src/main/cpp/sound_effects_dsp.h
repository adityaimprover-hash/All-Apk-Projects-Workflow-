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

constexpr int kRouteWiredHeadphones     = 0;
constexpr int kRouteBluetoothHeadphones = 1;
constexpr int kRouteBuiltInSpeaker      = 2;
constexpr int kRouteBluetoothSpeaker    = 3;
constexpr int kRouteUnknownSystem       = 4;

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
    bool abBypassDry = false;

    bool concertHallEnabled = false;
    float concertHallIntensity = 0.60f;
    float concertHallDecay = 0.65f;
    float concertHallRoomSize = 0.72f;
    float concertHallWetMix = 0.45f;

    bool studioRoomEnabled = false;
    float studioRoomIntensity = 0.55f;
    float studioRoomAmbience = 0.45f;

    bool tubeAmpEnabled = false;
    float tubeAmpIntensity = 0.55f;
    float tubeAmpWarmth = 0.50f;

    bool clarityEnabled = false;
    float clarityIntensity = 0.55f;
    float clarityPresence = 0.50f;

    bool bassBoostEnabled = false;
    float bassBoostIntensity = 0.55f;
    float bassBoostDepth = 0.50f;

    bool spatialAudioActive = false;
    int spatialAudioMode = 0; // 0=Wide Stereo, 1=3D Surround, 2=Immersive, 3=Cinema, 4=Deep Space
    int routeProfile = kRouteUnknownSystem;
};

struct Biquad {
    float b0 = 1.0f, b1 = 0.0f, b2 = 0.0f;
    float a1 = 0.0f, a2 = 0.0f;
    float z1 = 0.0f, z2 = 0.0f;

    void reset() { z1 = 0.0f; z2 = 0.0f; }
    void setBypass() { b0 = 1.0f; b1 = 0.0f; b2 = 0.0f; a1 = 0.0f; a2 = 0.0f; }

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

class TruePeakLimiter {
public:
    static constexpr int kFirTaps = 8;
    static constexpr int kLookaheadSamples = 8;
    static constexpr int kBufSize = 16;
    static constexpr int kBufMask = kBufSize - 1;

    static constexpr float kTargetCeiling = 0.942f;
    static constexpr float kSoftKneeStart = 0.930f;
    static constexpr float kHardCeiling   = 0.966f;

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
            maxTp = std::max(maxTp, std::max(detectChannelTruePeak4x(hL), detectChannelTruePeak4x(hR)));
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
        float erTapsMs[8];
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
        for (int i = 0; i < 8; ++i) {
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
            0.30f * erL_.readLinear(erTaps_[0] * sizeScale) +
            0.25f * erR_.readLinear(erTaps_[1] * sizeScale) -
            0.20f * erL_.readLinear(erTaps_[2] * sizeScale) +
            0.16f * erR_.readLinear(erTaps_[3] * sizeScale) -
            0.13f * erL_.readLinear(erTaps_[4] * sizeScale) +
            0.10f * erR_.readLinear(erTaps_[5] * sizeScale) -
            0.08f * erL_.readLinear(erTaps_[6] * sizeScale) +
            0.06f * erR_.readLinear(erTaps_[7] * sizeScale);

        const float erR =
            0.30f * erR_.readLinear(erTaps_[0] * sizeScale) +
            0.25f * erL_.readLinear(erTaps_[1] * sizeScale) -
            0.20f * erR_.readLinear(erTaps_[2] * sizeScale) +
            0.16f * erL_.readLinear(erTaps_[3] * sizeScale) -
            0.13f * erR_.readLinear(erTaps_[4] * sizeScale) +
            0.10f * erL_.readLinear(erTaps_[5] * sizeScale) -
            0.08f * erR_.readLinear(erTaps_[6] * sizeScale) +
            0.06f * erL_.readLinear(erTaps_[7] * sizeScale);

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
        const float inGain = 0.48f;

        fdnLines_[0].push(sanitizeSample(h0 * fb + pdL * inGain));
        fdnLines_[1].push(sanitizeSample(h1 * fb + pdR * inGain));
        fdnLines_[2].push(sanitizeSample(h2 * fb + (pdL - pdR) * 0.58f * inGain));
        fdnLines_[3].push(sanitizeSample(h3 * fb + (pdL + pdR) * 0.58f * inGain));

        const float tailL = 0.65f * (d[0] + d[2] - 0.36f * d[1]);
        const float tailR = 0.65f * (d[1] - d[2] + 0.36f * d[3]);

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
    float erTaps_[8] = {0};
    DelayLine fdnLines_[4];
    OnePoleLP fdnDamp_[4];
    OnePoleHP fdnHp_[4];
    float fdnTaps_[4] = {0};
};

class SoundEffectsDspEngine {
public:
    static constexpr int kPcmChunkFrames = 512;

    SoundEffectsDspEngine() {
        configure(48000);
    }

    void configure(int sampleRateHz) {
        sampleRate_ = static_cast<float>(std::max(8000, std::min(sampleRateHz, 384000)));
        smoothCoeff_ = 1.0f - std::exp(-1.0f / (0.020f * sampleRate_));
        sibEnvCoeff_ = 1.0f - std::exp(-1.0f / (0.007f * sampleRate_));

        tubeDcL_.setCutoff(sampleRate_, 18.0f);
        tubeDcR_.setCutoff(sampleRate_, 18.0f);
        tubeSmoothLpL_.setCutoff(sampleRate_, 9400.0f);
        tubeSmoothLpR_.setCutoff(sampleRate_, 9400.0f);

        sibSenseHpL_.setCutoff(sampleRate_, 5800.0f);
        sibSenseHpR_.setCutoff(sampleRate_, 5800.0f);

        vocalProtectLp_.setCutoff(sampleRate_, 3100.0f);
        vocalProtectHp_.setCutoff(sampleRate_, 320.0f);

        studioDefL_.setPeaking(sampleRate_, 2400.0f, 1.0f, 1.3f);
        studioDefR_.setPeaking(sampleRate_, 2400.0f, 1.0f, 1.3f);

        const AcousticSpaceUnit::Profile concertProf = {
            24.0f,
            {11.3f, 17.9f, 24.7f, 31.9f, 38.3f, 44.9f, 51.7f, 58.7f},
            {37.3f, 46.7f, 57.1f, 68.3f},
            4400.0f, 3600.0f, 185.0f,
            0.54f, 0.82f,
            0.44f, 0.80f
        };
        concertHall_.configure(sampleRate_, concertProf);

        const AcousticSpaceUnit::Profile studioProf = {
            6.0f,
            {3.9f, 6.3f, 8.9f, 11.3f, 13.9f, 16.7f, 19.1f, 21.7f},
            {13.7f, 17.9f, 22.3f, 27.1f},
            7000.0f, 6400.0f, 240.0f,
            0.24f, 0.46f,
            0.68f, 0.36f
        };
        studioRoom_.configure(sampleRate_, studioProf);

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
        clarityBoxDipL_.reset(); clarityBoxDipR_.reset();
        clarityPresL_.reset(); clarityPresR_.reset();
        clarityDetailL_.reset(); clarityDetailR_.reset();
        clarityAirL_.reset(); clarityAirR_.reset();
        sibSenseHpL_.reset(); sibSenseHpR_.reset();
        sibEnv_ = 0.0f;
        vocalProtectLp_.reset(); vocalProtectHp_.reset();
        studioDefL_.reset(); studioDefR_.reset();

        concertHall_.reset();
        studioRoom_.reset();
        truePeakLimiter_.reset();

        curMasterWet_ = wantActiveNow() ? 1.0f : 0.0f;
        curConcertOn_ = tConcertOn_.load(std::memory_order_relaxed) ? 1.0f : 0.0f;
        curStudioOn_ = tStudioOn_.load(std::memory_order_relaxed) ? 1.0f : 0.0f;
        curTubeOn_ = tTubeOn_.load(std::memory_order_relaxed) ? 1.0f : 0.0f;
        curClarityOn_ = tClarityOn_.load(std::memory_order_relaxed) ? 1.0f : 0.0f;
        curBassOn_ = tBassOn_.load(std::memory_order_relaxed) ? 1.0f : 0.0f;

        curConcertInt_ = tConcertInt_.load(std::memory_order_relaxed);
        curConcertDecay_ = tConcertDecay_.load(std::memory_order_relaxed);
        curConcertSize_ = tConcertSize_.load(std::memory_order_relaxed);
        curConcertWet_ = tConcertWet_.load(std::memory_order_relaxed);
        curStudioInt_ = tStudioInt_.load(std::memory_order_relaxed);
        curStudioAmb_ = tStudioAmb_.load(std::memory_order_relaxed);
        curTubeInt_ = tTubeInt_.load(std::memory_order_relaxed);
        curTubeWarmth_ = tTubeWarmth_.load(std::memory_order_relaxed);
        curClarityInt_ = tClarityInt_.load(std::memory_order_relaxed);
        curClarityPres_ = tClarityPres_.load(std::memory_order_relaxed);
        curBassInt_ = tBassInt_.load(std::memory_order_relaxed);
        curBassDepth_ = tBassDepth_.load(std::memory_order_relaxed);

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

        tTubeOn_.store(p.tubeAmpEnabled, std::memory_order_relaxed);
        tTubeInt_.store(clampf(p.tubeAmpIntensity, 0.0f, 1.0f), std::memory_order_relaxed);
        tTubeWarmth_.store(clampf(p.tubeAmpWarmth, 0.0f, 1.0f), std::memory_order_relaxed);

        tClarityOn_.store(p.clarityEnabled, std::memory_order_relaxed);
        tClarityInt_.store(clampf(p.clarityIntensity, 0.0f, 1.0f), std::memory_order_relaxed);
        tClarityPres_.store(clampf(p.clarityPresence, 0.0f, 1.0f), std::memory_order_relaxed);

        tBassOn_.store(p.bassBoostEnabled, std::memory_order_relaxed);
        tBassInt_.store(clampf(p.bassBoostIntensity, 0.0f, 1.0f), std::memory_order_relaxed);
        tBassDepth_.store(clampf(p.bassBoostDepth, 0.0f, 1.0f), std::memory_order_relaxed);

        tSpatialActive_.store(p.spatialAudioActive, std::memory_order_relaxed);
        tSpatialMode_.store(p.spatialAudioMode, std::memory_order_relaxed);
        tRouteProfile_.store(std::max(kRouteWiredHeadphones, std::min(p.routeProfile, kRouteUnknownSystem)), std::memory_order_relaxed);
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
                const int samples = frameCount * 2;
                for (int i = 0; i < samples; ++i) {
                    const float v = input[i];
                    output[i] = std::isfinite(v) ? v : 0.0f;
                }
            } else {
                for (int i = 0; i < frameCount; ++i) {
                    const float m = std::isfinite(input[i]) ? input[i] : 0.0f;
                    output[i * 2] = m;
                    output[i * 2 + 1] = m;
                }
            }
            return;
        }

        const float tgtConcertOn = tConcertOn_.load(std::memory_order_relaxed) ? 1.0f : 0.0f;
        const float tgtStudioOn = tStudioOn_.load(std::memory_order_relaxed) ? 1.0f : 0.0f;
        const float tgtTubeOn = tTubeOn_.load(std::memory_order_relaxed) ? 1.0f : 0.0f;
        const float tgtClarityOn = tClarityOn_.load(std::memory_order_relaxed) ? 1.0f : 0.0f;
        const float tgtBassOn = tBassOn_.load(std::memory_order_relaxed) ? 1.0f : 0.0f;

        const float tgtConcertInt = tConcertInt_.load(std::memory_order_relaxed);
        const float tgtConcertDecay = tConcertDecay_.load(std::memory_order_relaxed);
        const float tgtConcertSize = tConcertSize_.load(std::memory_order_relaxed);
        const float tgtConcertWet = tConcertWet_.load(std::memory_order_relaxed);
        const float tgtStudioInt = tStudioInt_.load(std::memory_order_relaxed);
        const float tgtStudioAmb = tStudioAmb_.load(std::memory_order_relaxed);
        const float tgtTubeInt = tTubeInt_.load(std::memory_order_relaxed);
        const float tgtTubeWarmth = tTubeWarmth_.load(std::memory_order_relaxed);
        const float tgtClarityInt = tClarityInt_.load(std::memory_order_relaxed);
        const float tgtClarityPres = tClarityPres_.load(std::memory_order_relaxed);
        const float tgtBassInt = tBassInt_.load(std::memory_order_relaxed);
        const float tgtBassDepth = tBassDepth_.load(std::memory_order_relaxed);

        const bool spatialActive = tSpatialActive_.load(std::memory_order_relaxed);
        const int spatialMode = tSpatialMode_.load(std::memory_order_relaxed);

        updateBlockFilters();

        const float reverbSpatialGuard = (spatialActive && spatialMode >= 2) ? 0.72f : 1.0f;

        const float s = smoothCoeff_;
        const bool isMono = (inputChannels == 1);

        for (int i = 0; i < frameCount; ++i) {
            const float dryL = sanitizeSample(isMono ? input[i] : input[i * 2]);
            const float dryR = sanitizeSample(isMono ? input[i] : input[i * 2 + 1]);

            curMasterWet_ += s * (tgtMasterWet - curMasterWet_);
            curConcertOn_ += s * (tgtConcertOn - curConcertOn_);
            curStudioOn_ += s * (tgtStudioOn - curStudioOn_);
            curTubeOn_ += s * (tgtTubeOn - curTubeOn_);
            curClarityOn_ += s * (tgtClarityOn - curClarityOn_);
            curBassOn_ += s * (tgtBassOn - curBassOn_);

            curConcertInt_ += s * (tgtConcertInt - curConcertInt_);
            curConcertDecay_ += s * (tgtConcertDecay - curConcertDecay_);
            curConcertSize_ += s * (tgtConcertSize - curConcertSize_);
            curConcertWet_ += s * (tgtConcertWet - curConcertWet_);
            curStudioInt_ += s * (tgtStudioInt - curStudioInt_);
            curStudioAmb_ += s * (tgtStudioAmb - curStudioAmb_);
            curTubeInt_ += s * (tgtTubeInt - curTubeInt_);
            curTubeWarmth_ += s * (tgtTubeWarmth - curTubeWarmth_);
            curClarityInt_ += s * (tgtClarityInt - curClarityInt_);
            curClarityPres_ += s * (tgtClarityPres - curClarityPres_);
            curBassInt_ += s * (tgtBassInt - curBassInt_);
            curBassDepth_ += s * (tgtBassDepth - curBassDepth_);

            float xL = subGuardL_.process(dryL);
            float xR = subGuardR_.process(dryR);

            if (curBassOn_ > 1e-4f) {
                const float bL = bassMudDipL_.process(bassShelfL_.process(xL));
                const float bR = bassMudDipR_.process(bassShelfR_.process(xR));
                const float headroom = 1.0f / (1.0f + 0.24f * curBassOn_ * curBassInt_);
                xL = (xL + curBassOn_ * (bL - xL)) * headroom;
                xR = (xR + curBassOn_ * (bR - xR)) * headroom;
            }

            if (curTubeOn_ > 1e-4f) {
                const float wL = tubeWarmthL_.process(xL);
                const float wR = tubeWarmthR_.process(xR);
                const float drive = 1.25f + curTubeInt_ * 2.95f;
                const float asymBias = 0.09f + curTubeInt_ * 0.16f;
                const float normDiv = std::max(std::tanh(drive * 0.88f), 0.55f);
                const float biasTanh = std::tanh(asymBias);

                const float dL = wL * drive;
                const float sL = ((std::tanh(dL + asymBias) - biasTanh) / (1.0f + 0.20f * std::fabs(dL))) / normDiv;
                const float dR = wR * drive;
                const float sR = ((std::tanh(dR + asymBias) - biasTanh) / (1.0f + 0.20f * std::fabs(dR))) / normDiv;

                const float satL = tubeSmoothLpL_.process(tubeDcL_.process(sL));
                const float satR = tubeSmoothLpR_.process(tubeDcR_.process(sR));
                const float blend = clampf(curTubeOn_ * (0.48f + 0.48f * curTubeInt_), 0.0f, 0.96f);
                xL = xL * (1.0f - blend) + satL * blend;
                xR = xR * (1.0f - blend) + satR * blend;
            }

            if (curClarityOn_ > 1e-4f) {
                const float hiSense = 0.5f * (std::fabs(sibSenseHpL_.process(xL)) + std::fabs(sibSenseHpR_.process(xR)));
                sibEnv_ += sibEnvCoeff_ * (hiSense - sibEnv_);
                const float sibilanceGuard = clampf(1.0f - std::max(0.0f, sibEnv_ - 0.09f) * 4.2f, 0.22f, 1.0f);

                const float cL = clarityAirL_.process(clarityDetailL_.process(clarityPresL_.process(clarityBoxDipL_.process(xL))));
                const float cR = clarityAirR_.process(clarityDetailR_.process(clarityPresR_.process(clarityBoxDipR_.process(xR))));
                const float amt = curClarityOn_ * sibilanceGuard;
                const float clTrim = 1.0f / (1.0f + 0.13f * curClarityOn_ * curClarityInt_);
                xL = (xL + amt * (cL - xL)) * clTrim;
                xR = (xR + amt * (cR - xR)) * clTrim;
            }

            float revSumL = 0.0f;
            float revSumR = 0.0f;
            float totalWetWeight = 0.0f;

            if (curConcertOn_ > 1e-4f || curStudioOn_ > 1e-4f) {
                const float mid = 0.5f * (xL + xR);
                const float vocalBand = vocalProtectHp_.process(vocalProtectLp_.process(mid));
                const float feedL = xL - vocalBand * 0.22f;
                const float feedR = xR - vocalBand * 0.22f;

                if (curConcertOn_ > 1e-4f) {
                    float wL = 0.0f, wR = 0.0f;
                    concertHall_.processWet(feedL, feedR, curConcertSize_, curConcertDecay_, wL, wR);
                    const float g = curConcertOn_ * curConcertInt_ * (0.20f + 0.65f * curConcertWet_) * reverbSpatialGuard;
                    revSumL += wL * g;
                    revSumR += wR * g;
                    totalWetWeight += g;
                }

                if (curStudioOn_ > 1e-4f) {
                    float wL = 0.0f, wR = 0.0f;
                    studioRoom_.processWet(feedL, feedR, 0.45f + 0.35f * curStudioAmb_, curStudioAmb_, wL, wR);
                    const float g = curStudioOn_ * curStudioInt_ * (0.18f + 0.48f * curStudioAmb_) * reverbSpatialGuard;
                    revSumL += wL * g;
                    revSumR += wR * g;
                    totalWetWeight += g;

                    const float defAmt = curStudioOn_ * curStudioInt_ * 0.45f;
                    xL = xL + defAmt * (studioDefL_.process(xL) - xL);
                    xR = xR + defAmt * (studioDefR_.process(xR) - xR);
                }
            }

            if (totalWetWeight > 1e-5f) {
                const float stackNorm = (totalWetWeight > 0.68f) ? (0.68f / totalWetWeight) : 1.0f;
                const float effWet = totalWetWeight * stackNorm;
                const float directKeep = 1.0f / std::sqrt(1.0f + effWet * effWet * 0.90f);
                xL = xL * directKeep + revSumL * stackNorm;
                xR = xR * directKeep + revSumR * stackNorm;
            }

            const float preLimL = dryL + curMasterWet_ * (xL - dryL);
            const float preLimR = dryR + curMasterWet_ * (xR - dryR);

            float outL = 0.0f;
            float outR = 0.0f;
            truePeakLimiter_.processStereoSample(preLimL, preLimR, outL, outR);

            output[i * 2] = outL;
            output[i * 2 + 1] = outR;
        }
    }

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

    // V3.1 Float32 Pipeline: PCM16 input -> Float32 Sound Effects + 4x True-Peak Limiter -> Float32 output
    void processPcm16ToFloat(const int16_t* input, float* output, int frameCount, int inputChannels) {
        if (!input || !output || frameCount <= 0) return;
        if (inputChannels != 1 && inputChannels != 2) return;

        constexpr float kInv32768 = 1.0f / 32768.0f;
        int framesRemaining = frameCount;
        int frameOffset = 0;

        while (framesRemaining > 0) {
            const int chunkFrames = (framesRemaining > kPcmChunkFrames) ? kPcmChunkFrames : framesRemaining;
            const int inSamples = chunkFrames * inputChannels;
            const int16_t* chunkInPtr = input + static_cast<size_t>(frameOffset) * static_cast<size_t>(inputChannels);
            float* chunkOutPtr = output + static_cast<size_t>(frameOffset) * 2;

            for (int i = 0; i < inSamples; ++i) {
                pcmChunkIn_[i] = static_cast<float>(chunkInPtr[i]) * kInv32768;
            }

            processFloat(pcmChunkIn_, chunkOutPtr, chunkFrames, inputChannels);

            frameOffset += chunkFrames;
            framesRemaining -= chunkFrames;
        }
    }

    // V3.1 Float32 Pipeline Fallback: Float32 input (from SpatialAudioProcessor) -> Float32 Sound Effects -> single final PCM16 output
    void processFloatToPcm16(const float* input, int16_t* output, int frameCount, int inputChannels) {
        if (!input || !output || frameCount <= 0) return;
        if (inputChannels != 1 && inputChannels != 2) return;

        int framesRemaining = frameCount;
        int frameOffset = 0;

        while (framesRemaining > 0) {
            const int chunkFrames = (framesRemaining > kPcmChunkFrames) ? kPcmChunkFrames : framesRemaining;
            const int outSamples = chunkFrames * 2;
            const float* chunkInPtr = input + static_cast<size_t>(frameOffset) * static_cast<size_t>(inputChannels);
            int16_t* chunkOutPtr = output + static_cast<size_t>(frameOffset) * 2;

            processFloat(chunkInPtr, pcmChunkOut_, chunkFrames, inputChannels);

            for (int i = 0; i < outSamples; ++i) {
                const float clamped = clampf(std::isfinite(pcmChunkOut_[i]) ? pcmChunkOut_[i] : 0.0f, -1.0f, 1.0f);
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
               tTubeOn_.load(std::memory_order_relaxed) ||
               tClarityOn_.load(std::memory_order_relaxed) ||
               tBassOn_.load(std::memory_order_relaxed);
    }

    void invalidateFilterCaches() {
        lastRouteProfile_ = -1;
        lastBassDb_ = -999.0f;
        lastBassHz_ = -999.0f;
        lastTubeWarmthDb_ = -999.0f;
        lastClarityPresDb_ = -999.0f;
        lastClarityAirDb_ = -999.0f;
    }

    void updateBlockFilters() {
        const int routeProfile = tRouteProfile_.load(std::memory_order_relaxed);
        const bool isBuiltInSpeaker = (routeProfile == kRouteBuiltInSpeaker);
        const bool isBtSpeaker = (routeProfile == kRouteBluetoothSpeaker);
        const bool isUnknown = (routeProfile == kRouteUnknownSystem);

        if (routeProfile != lastRouteProfile_) {
            const float hpHz = isBuiltInSpeaker ? 58.0f : (isBtSpeaker ? 42.0f : (isUnknown ? 35.0f : 26.0f));
            subGuardL_.setHighPass(sampleRate_, hpHz, 0.7071f);
            subGuardR_.setHighPass(sampleRate_, hpHz, 0.7071f);
            lastRouteProfile_ = routeProfile;
            lastBassDb_ = -999.0f;
        }

        const float bassInt = clampf(tBassInt_.load(std::memory_order_relaxed), 0.0f, 1.0f);
        const float bassDepth = clampf(tBassDepth_.load(std::memory_order_relaxed), 0.0f, 1.0f);
        const float maxBassDb = isBuiltInSpeaker ? 5.0f : (isBtSpeaker ? 7.8f : 9.5f);
        const float bassDb = bassInt * maxBassDb;
        const float bassHz = isBuiltInSpeaker ? 112.0f : (102.0f - bassDepth * 40.0f);
        if (std::fabs(bassDb - lastBassDb_) >= 0.05f || std::fabs(bassHz - lastBassHz_) >= 0.5f) {
            bassShelfL_.setLowShelf(sampleRate_, bassHz, bassDb, 0.72f);
            bassShelfR_.setLowShelf(sampleRate_, bassHz, bassDb, 0.72f);
            const float mudDipDb = -2.2f * bassInt;
            bassMudDipL_.setPeaking(sampleRate_, 255.0f, mudDipDb, 1.15f);
            bassMudDipR_.setPeaking(sampleRate_, 255.0f, mudDipDb, 1.15f);
            lastBassDb_ = bassDb;
            lastBassHz_ = bassHz;
        }

        const float warmthDb = clampf(tTubeWarmth_.load(std::memory_order_relaxed), 0.0f, 1.0f) * 3.8f;
        if (std::fabs(warmthDb - lastTubeWarmthDb_) >= 0.05f) {
            tubeWarmthL_.setLowShelf(sampleRate_, 185.0f, warmthDb, 0.70f);
            tubeWarmthR_.setLowShelf(sampleRate_, 185.0f, warmthDb, 0.70f);
            lastTubeWarmthDb_ = warmthDb;
        }

        const float cInt = clampf(tClarityInt_.load(std::memory_order_relaxed), 0.0f, 1.0f);
        const float cPres = clampf(tClarityPres_.load(std::memory_order_relaxed), 0.0f, 1.0f);
        const float boxDipDb = -1.2f * cInt;
        const float presDb = cInt * (2.6f + 2.6f * cPres);
        const float detailDb = cInt * (2.0f + 1.6f * cPres);
        const float airDb = cInt * 2.2f;
        if (std::fabs(presDb - lastClarityPresDb_) >= 0.05f || std::fabs(airDb - lastClarityAirDb_) >= 0.05f) {
            clarityBoxDipL_.setPeaking(sampleRate_, 320.0f, boxDipDb, 1.2f);
            clarityBoxDipR_.setPeaking(sampleRate_, 320.0f, boxDipDb, 1.2f);
            clarityPresL_.setPeaking(sampleRate_, 2700.0f, presDb, 1.25f);
            clarityPresR_.setPeaking(sampleRate_, 2700.0f, presDb, 1.25f);
            clarityDetailL_.setPeaking(sampleRate_, 5600.0f, detailDb, 1.6f);
            clarityDetailR_.setPeaking(sampleRate_, 5600.0f, detailDb, 1.6f);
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

    std::atomic<bool> tTubeOn_{false};
    std::atomic<float> tTubeInt_{0.55f};
    std::atomic<float> tTubeWarmth_{0.50f};

    std::atomic<bool> tClarityOn_{false};
    std::atomic<float> tClarityInt_{0.55f};
    std::atomic<float> tClarityPres_{0.50f};

    std::atomic<bool> tBassOn_{false};
    std::atomic<float> tBassInt_{0.55f};
    std::atomic<float> tBassDepth_{0.50f};

    std::atomic<bool> tSpatialActive_{false};
    std::atomic<int> tSpatialMode_{0};
    std::atomic<int> tRouteProfile_{kRouteUnknownSystem};

    float curMasterWet_ = 0.0f;
    float curConcertOn_ = 0.0f, curStudioOn_ = 0.0f;
    float curTubeOn_ = 0.0f, curClarityOn_ = 0.0f, curBassOn_ = 0.0f;

    float curConcertInt_ = 0.60f, curConcertDecay_ = 0.65f, curConcertSize_ = 0.72f, curConcertWet_ = 0.45f;
    float curStudioInt_ = 0.55f, curStudioAmb_ = 0.45f;
    float curTubeInt_ = 0.55f, curTubeWarmth_ = 0.50f;
    float curClarityInt_ = 0.55f, curClarityPres_ = 0.50f;
    float curBassInt_ = 0.55f, curBassDepth_ = 0.50f;

    int lastRouteProfile_ = -1;
    float lastBassDb_ = -999.0f, lastBassHz_ = -999.0f;
    float lastTubeWarmthDb_ = -999.0f;
    float lastClarityPresDb_ = -999.0f, lastClarityAirDb_ = -999.0f;

    Biquad subGuardL_, subGuardR_;
    Biquad bassShelfL_, bassShelfR_;
    Biquad bassMudDipL_, bassMudDipR_;
    Biquad tubeWarmthL_, tubeWarmthR_;
    OnePoleHP tubeDcL_, tubeDcR_;
    OnePoleLP tubeSmoothLpL_, tubeSmoothLpR_;
    Biquad clarityBoxDipL_, clarityBoxDipR_;
    Biquad clarityPresL_, clarityPresR_;
    Biquad clarityDetailL_, clarityDetailR_;
    Biquad clarityAirL_, clarityAirR_;
    OnePoleHP sibSenseHpL_, sibSenseHpR_;
    OnePoleLP vocalProtectLp_;
    OnePoleHP vocalProtectHp_;
    Biquad studioDefL_, studioDefR_;

    AcousticSpaceUnit concertHall_;
    AcousticSpaceUnit studioRoom_;
    TruePeakLimiter truePeakLimiter_;

    float pcmChunkIn_[kPcmChunkFrames * 2] = {0};
    float pcmChunkOut_[kPcmChunkFrames * 2] = {0};
};

} // namespace music_sfx
