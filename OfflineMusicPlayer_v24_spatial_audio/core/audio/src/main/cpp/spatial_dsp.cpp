// Independent Spatial Audio DSP engine (V24) — implementation.

#include "spatial_dsp.h"

#include <algorithm>
#include <cmath>

namespace offline_spatial {

namespace {

constexpr float kPi = 3.14159265358979323846f;
constexpr float kHeadRadiusMeters = 0.0875f;   // average adult head radius
constexpr float kSpeedOfSound = 343.0f;        // m/s at 20 C

inline float clampf(float v, float lo, float hi) {
    if (!(v == v)) return lo; // NaN guard
    return v < lo ? lo : (v > hi ? hi : v);
}

inline float softLimit(float x) {
    if (!std::isfinite(x)) return 0.0f;
    const float threshold = 0.92f;
    float a = std::fabs(x);
    if (a <= threshold) return x;
    // Smoothly compress everything above the threshold into the remaining headroom.
    float y = threshold + (1.0f - threshold) * std::tanh((a - threshold) / (1.0f - threshold));
    return x < 0.f ? -y : y;
}

// Woodworth inter-aural time difference (seconds) for an azimuth in degrees.
inline float woodworthItdSeconds(float azimuthDeg) {
    float r = std::fabs(azimuthDeg) * (kPi / 180.0f);
    return (kHeadRadiusMeters / kSpeedOfSound) * (r + std::sin(r));
}

} // namespace

const char *engineVersion() { return "spatial-dsp 1.0 (V24)"; }

SpatialDsp::SpatialDsp() = default;

int SpatialDsp::nextPow2(int v) {
    int p = 1;
    while (p < v) p <<= 1;
    return p;
}

void SpatialDsp::configure(int sampleRate, int inputChannels) {
    sampleRate_ = sampleRate < 8000 ? 8000 : (sampleRate > 192000 ? 192000 : sampleRate);
    inputChannels_ = inputChannels <= 1 ? 1 : 2;
    const int sr = sampleRate_;

    // --- Fixed coefficients -------------------------------------------------
    // Crossfeed: ~0.25 ms inter-aural delay + 700 Hz head-shadow low-pass.
    cfLpAlpha_ = 1.0f - std::exp(-2.0f * kPi * 700.0f / static_cast<float>(sr));
    cfDelaySamples_ = std::max(1, static_cast<int>(std::lround(0.00025 * sr)));

    // Early reflections for virtual surround / depth (11 / 17 / 23 ms).
    surDelay1_ = std::max(1, static_cast<int>(std::lround(0.011 * sr)));
    surDelay2_ = std::max(1, static_cast<int>(std::lround(0.017 * sr)));
    surDelay3_ = std::max(1, static_cast<int>(std::lround(0.023 * sr)));

    // RBJ biquads (Butterworth Q).
    {
        const float f = 120.0f;
        const float w0 = 2.0f * kPi * f / static_cast<float>(sr);
        const float cw = std::cos(w0);
        const float alpha = std::sin(w0) / (2.0f * 0.7071f);
        const float a0 = 1.0f + alpha;
        sideHp_.b0 = (1.0f + cw) * 0.5f / a0;
        sideHp_.b1 = -(1.0f + cw) / a0;
        sideHp_.b2 = (1.0f + cw) * 0.5f / a0;
        sideHp_.a1 = -2.0f * cw / a0;
        sideHp_.a2 = (1.0f - alpha) / a0;
    }
    {
        const float f = 110.0f;
        const float w0 = 2.0f * kPi * f / static_cast<float>(sr);
        const float cw = std::cos(w0);
        const float alpha = std::sin(w0) / (2.0f * 0.7071f);
        const float a0 = 1.0f + alpha;
        bassLp_.b0 = (1.0f - cw) * 0.5f / a0;
        bassLp_.b1 = (1.0f - cw) / a0;
        bassLp_.b2 = (1.0f - cw) * 0.5f / a0;
        bassLp_.a1 = -2.0f * cw / a0;
        bassLp_.a2 = (1.0f - alpha) / a0;
    }

    // --- Delay lines --------------------------------------------------------
    const int maxItd = static_cast<int>(std::ceil(woodworthItdSeconds(90.0f) * sr)) + 4;
    itdL_.init(nextPow2(maxItd + 8));
    itdR_.init(nextPow2(maxItd + 8));
    cfLpL_.a = cfLpAlpha_;
    cfLpR_.a = cfLpAlpha_;
    cfDelayL_.init(nextPow2(cfDelaySamples_ + 8));
    cfDelayR_.init(nextPow2(cfDelaySamples_ + 8));
    surL_.init(nextPow2(surDelay3_ + 8));
    surR_.init(nextPow2(surDelay3_ + 8));
    decorrA_.init(nextPow2(static_cast<int>(std::lround(0.0017 * sr)) + 8), 0.5f);
    decorrB_.init(nextPow2(static_cast<int>(std::lround(0.0043 * sr)) + 8), 0.5f);

    // --- Smoothing coefficients ---------------------------------------------
    paramSmooth_ = 1.0f - std::exp(-1.0f / (0.020f * static_cast<float>(sr)));   // 20 ms
    enableSmooth_ = 1.0f - std::exp(-1.0f / (0.015f * static_cast<float>(sr)));  // 15 ms

    // Snap smoothed values to the current targets so a re-configure never zippers.
    cIntensity_ = clampf(tIntensity_.load(std::memory_order_relaxed), 0.f, 1.f);
    cWidth_ = clampf(tWidth_.load(std::memory_order_relaxed), 0.f, 1.f);
    cDepth_ = clampf(tDepth_.load(std::memory_order_relaxed), 0.f, 1.f);
    cBass_ = clampf(tBass_.load(std::memory_order_relaxed), 0.f, 1.f);
    cCross_ = clampf(tCross_.load(std::memory_order_relaxed), 0.f, 1.f);
    cAzimuth_ = clampf(tAzimuth_.load(std::memory_order_relaxed), -90.f, 90.f);

    const bool enabled = tEnabled_.load(std::memory_order_relaxed);
    cEnable_ = enabled ? 1.0f : 0.0f;
    bypassed_ = !enabled;

    subBlockFrames_ = 128;
    configured_ = true;
    updateDerived();
}

void SpatialDsp::setParams(const SpatialParams &p) {
    tEnabled_.store(p.enabled, std::memory_order_relaxed);
    tIntensity_.store(clampf(p.intensity, 0.f, 1.f), std::memory_order_relaxed);
    tWidth_.store(clampf(p.stereoWidth, 0.f, 1.f), std::memory_order_relaxed);
    tDepth_.store(clampf(p.surroundDepth, 0.f, 1.f), std::memory_order_relaxed);
    tBass_.store(clampf(p.bassEnhance, 0.f, 1.f), std::memory_order_relaxed);
    tCross_.store(clampf(p.crossfeed, 0.f, 1.f), std::memory_order_relaxed);
    tAzimuth_.store(clampf(p.azimuthDeg, -90.f, 90.f), std::memory_order_relaxed);
}

SpatialParams SpatialDsp::params() const {
    SpatialParams p;
    p.enabled = tEnabled_.load(std::memory_order_relaxed);
    p.intensity = tIntensity_.load(std::memory_order_relaxed);
    p.stereoWidth = tWidth_.load(std::memory_order_relaxed);
    p.surroundDepth = tDepth_.load(std::memory_order_relaxed);
    p.bassEnhance = tBass_.load(std::memory_order_relaxed);
    p.crossfeed = tCross_.load(std::memory_order_relaxed);
    p.azimuthDeg = tAzimuth_.load(std::memory_order_relaxed);
    return p;
}

void SpatialDsp::updateDerived() {
    const float sr = static_cast<float>(sampleRate_);

    cfGain_ = cCross_ * 0.45f;
    widthFactor_ = cWidth_ * 2.0f;          // 0..2, 1 = neutral
    widthActive_ = std::fabs(widthFactor_ - 1.0f) > 1e-4f;
    bassGain_ = cBass_ * 0.9f;              // up to ~+5.5 dB below 110 Hz
    depthGain_ = cDepth_ * 0.8f;
    hrtfWet_ = cIntensity_;
    monoAmount_ = std::max(cIntensity_, cDepth_);

    // Virtual sources: stereo left/right placed at +/-spread around the listener,
    // rotated by the dynamic positioning azimuth.
    const float spreadDeg = 20.0f + 40.0f * cIntensity_;   // 20..60 degrees
    const float aL = clampf(-spreadDeg + cAzimuth_, -90.f, 90.f);
    const float aR = clampf(spreadDeg + cAzimuth_, -90.f, 90.f);

    auto contraGain = [](float a) {
        return 1.0f - 0.5f * std::fabs(std::sin(a * (kPi / 180.0f)));
    };
    auto contraAlpha = [sr](float a) {
        const float s = std::fabs(std::sin(a * (kPi / 180.0f)));
        const float fc = std::min(18000.0f * std::pow(2200.0f / 18000.0f, s), 0.45f * sr);
        return 1.0f - std::exp(-2.0f * kPi * fc / sr);
    };

    itdSamplesL_ = woodworthItdSeconds(aL) * sr;
    itdSamplesR_ = woodworthItdSeconds(aR) * sr;
    contraGainL_ = contraGain(aL);   // left source -> right ear (contralateral)
    contraGainR_ = contraGain(aR);   // right source -> left ear (contralateral)
    contraAlphaL_ = contraAlpha(aL);
    contraAlphaR_ = contraAlpha(aR);

    // Power preserving normalisation (uncorrelated stereo keeps its level).
    normL_ = 1.0f / std::sqrt(1.0f + contraGainR_ * contraGainR_);
    normR_ = 1.0f / std::sqrt(1.0f + contraGainL_ * contraGainL_);

    // Single virtual source used for mono input, positioned by the azimuth control.
    const float aMono = cAzimuth_;
    monoItdSamples_ = woodworthItdSeconds(aMono) * sr;
    monoContraGain_ = contraGain(aMono);
    monoContraAlpha_ = contraAlpha(aMono);

    hrtfLpL_.a = (inputChannels_ == 1) ? monoContraAlpha_ : contraAlphaL_;
    hrtfLpR_.a = contraAlphaR_;
}

void SpatialDsp::reset() {
    cfDelayL_.clear();
    cfDelayR_.clear();
    cfLpL_.reset();
    cfLpR_.reset();
    sideHp_.reset();
    bassLp_.reset();
    surL_.clear();
    surR_.clear();
    itdL_.clear();
    itdR_.clear();
    hrtfLpL_.reset();
    hrtfLpR_.reset();
    decorrA_.clear();
    decorrB_.clear();
}

bool SpatialDsp::isBypassed() const { return bypassed_; }

int SpatialDsp::latencySamples() const {
    if (!configured_) return 0;
    const int maxItd = static_cast<int>(std::ceil(woodworthItdSeconds(90.0f) * static_cast<float>(sampleRate_)));
    return cfDelaySamples_ + maxItd + 1;
}

bool SpatialDsp::process(const float *in, float *out, int frames) {
    if (!configured_ || in == nullptr || out == nullptr || frames <= 0) return false;

    const bool enabledTarget = tEnabled_.load(std::memory_order_relaxed);
    if (bypassed_ && !enabledTarget) return false;
    bypassed_ = false;

    const float tI = clampf(tIntensity_.load(std::memory_order_relaxed), 0.f, 1.f);
    const float tW = clampf(tWidth_.load(std::memory_order_relaxed), 0.f, 1.f);
    const float tD = clampf(tDepth_.load(std::memory_order_relaxed), 0.f, 1.f);
    const float tB = clampf(tBass_.load(std::memory_order_relaxed), 0.f, 1.f);
    const float tC = clampf(tCross_.load(std::memory_order_relaxed), 0.f, 1.f);
    const float tA = clampf(tAzimuth_.load(std::memory_order_relaxed), -90.f, 90.f);
    const float enableTarget = enabledTarget ? 1.0f : 0.0f;

    const bool monoIn = (inputChannels_ == 1);
    int done = 0;

    while (done < frames) {
        const int n = std::min(subBlockFrames_, frames - done);
        updateDerived();

        for (int i = 0; i < n; ++i) {
            // ---- parameter smoothing (per sample, click free) -------------
            cIntensity_ += paramSmooth_ * (tI - cIntensity_);
            cWidth_ += paramSmooth_ * (tW - cWidth_);
            cDepth_ += paramSmooth_ * (tD - cDepth_);
            cBass_ += paramSmooth_ * (tB - cBass_);
            cCross_ += paramSmooth_ * (tC - cCross_);
            cAzimuth_ += paramSmooth_ * (tA - cAzimuth_);
            cEnable_ += enableSmooth_ * (enableTarget - cEnable_);

            const int idx = done + i;
            float dryL, dryR, L, R;
            if (monoIn) {
                const float m = in[idx];
                dryL = m;
                dryR = m;
                L = m;
                R = m;
            } else {
                dryL = in[idx * 2];
                dryR = in[idx * 2 + 1];
                L = dryL;
                R = dryR;
            }

            // ---- 1. Crossfeed --------------------------------------------
            cfDelayL_.write(L);
            cfDelayR_.write(R);
            const float cfFromR = cfLpR_.process(cfDelayR_.readInt(cfDelaySamples_));
            const float cfFromL = cfLpL_.process(cfDelayL_.readInt(cfDelaySamples_));
            L += cfGain_ * cfFromR;
            R += cfGain_ * cfFromL;

            // ---- 2. Stereo widening (M/S, bass protected) -----------------
            if (widthActive_) {
                const float s = 0.5f * (L - R);
                const float m = 0.5f * (L + R);
                const float hpS = sideHp_.process(s);
                const float s2 = hpS * widthFactor_ + (s - hpS);
                L = m + s2;
                R = m - s2;
            } else {
                sideHp_.process(0.5f * (L - R)); // keep filter state warm
            }

            // ---- 3. Bass management --------------------------------------
            {
                const float bass = bassLp_.process(0.5f * (L + R));
                const float add = bassGain_ * bass;
                L += add;
                R += add;
            }

            // ---- 4. Virtual surround / depth ambience ---------------------
            {
                surL_.write(L);
                surR_.write(R);
                const float eL = -0.30f * surR_.readInt(surDelay1_) + 0.22f * surR_.readInt(surDelay2_) -
                                 0.15f * surR_.readInt(surDelay3_);
                const float eR = -0.30f * surL_.readInt(surDelay1_) + 0.22f * surL_.readInt(surDelay2_) -
                                 0.15f * surL_.readInt(surDelay3_);
                L += depthGain_ * eL;
                R += depthGain_ * eR;
            }

            // ---- 5. HRTF 3D spatialisation --------------------------------
            float outL = L;
            float outR = R;
            if (monoIn) {
                // Single virtual source at the azimuth control. The same mono signal is
                // rendered to both ears with a Woodworth ITD and a head-shadow ILD.
                itdL_.write(L);
                const float delayed = itdL_.readFrac(monoItdSamples_);
                const float lp = hrtfLpL_.process(delayed);
                float hL, hR;
                if (cAzimuth_ >= 0.f) {
                    hR = L;
                    hL = monoContraGain_ * lp;
                } else {
                    hL = L;
                    hR = monoContraGain_ * lp;
                }
                // Width for mono sources: decorrelated side signal from the all-pass chain.
                if (monoAmount_ > 0.0001f && cWidth_ > 0.0001f) {
                    float d = decorrA_.process(L);
                    d = decorrB_.process(d);
                    const float side = monoAmount_ * cWidth_ * 0.6f * d;
                    hL += side;
                    hR -= side;
                }
                outL = L + (hL - L) * hrtfWet_;
                outR = R + (hR - R) * hrtfWet_;
            } else {
                itdL_.write(L);
                itdR_.write(R);
                const float fromL = hrtfLpL_.process(itdL_.readFrac(itdSamplesL_)); // to right ear
                const float fromR = hrtfLpR_.process(itdR_.readFrac(itdSamplesR_)); // to left ear
                const float hL = (L + contraGainR_ * fromR) * normL_;
                const float hR = (R + contraGainL_ * fromL) * normR_;
                outL = L + (hL - L) * hrtfWet_;
                outR = R + (hR - R) * hrtfWet_;
            }

            // ---- 6. Safety limiter + enable/disable crossfade --------------
            outL = softLimit(outL);
            outR = softLimit(outR);
            const float wet = cEnable_;
            out[idx * 2] = dryL + (outL - dryL) * wet;
            out[idx * 2 + 1] = dryR + (outR - dryR) * wet;
        }

        done += n;
    }

    if (!enabledTarget && cEnable_ < 1e-4f) {
        cEnable_ = 0.0f;
        bypassed_ = true;
    }
    return true;
}

} // namespace offline_spatial
