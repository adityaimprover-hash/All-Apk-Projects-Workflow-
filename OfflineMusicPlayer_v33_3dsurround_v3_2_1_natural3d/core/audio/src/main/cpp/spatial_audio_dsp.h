#pragma once

#include <algorithm>
#include <atomic>
#include <cmath>
#include <cstdint>
#include <cstring>
#include <mutex>
#include <vector>
#include "sadie_hrir_dataset.h"

namespace music_spatial {

constexpr float kPi = 3.14159265358979323846f;
constexpr float kTwoPi = 6.28318530717958647692f;

// V33 Five Independent Spatial Audio Engine Modes (must match Kotlin SpatialAudioMode.modeId 1:1)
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

    void setLowPass(float sampleRate, float freqHz, float q = 0.7071f) {
        const float sr = std::max(sampleRate, 8000.0f);
        const float fc = clampf(freqHz, 20.0f, sr * 0.45f);
        const float w0 = kTwoPi * fc / sr;
        const float cosW0 = std::cos(w0);
        const float sinW0 = std::sin(w0);
        const float alpha = sinW0 / (2.0f * std::max(q, 0.25f));
        const float a0 = 1.0f + alpha;
        b0 = ((1.0f - cosW0) * 0.5f) / a0;
        b1 = (1.0f - cosW0) / a0;
        b2 = ((1.0f - cosW0) * 0.5f) / a0;
        a1 = (-2.0f * cosW0) / a0;
        a2 = (1.0f - alpha) / a0;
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
    static constexpr int kMaxTaps = 256;
    float coeffs[kMaxTaps] = {0};
    // Double-length circular history buffer eliminates wrap branches inside the inner MAC loop
    float history[kMaxTaps * 2] = {0};
    int tapCount = 0;
    int activeTaps = 0;
    int writeIdx = 0;

    void reset() {
        std::memset(history, 0, sizeof(history));
        writeIdx = 0;
    }

    void setImpulse(const float* ir, int count) {
        tapCount = std::max(0, std::min(count, kMaxTaps));
        int lastNonZero = 0;
        for (int i = 0; i < tapCount; ++i) {
            const float c = sanitizeSample(ir[i]);
            coeffs[i] = c;
            if (std::fabs(c) > 1e-7f) lastNonZero = i + 1;
        }
        for (int i = tapCount; i < kMaxTaps; ++i) coeffs[i] = 0.0f;
        activeTaps = lastNonZero;
        reset();
    }

    void clearImpulse() {
        tapCount = 0;
        activeTaps = 0;
        reset();
    }

    inline float process(float x) {
        const int n = activeTaps;
        if (n <= 0) return 0.0f;
        const int w = writeIdx;
        history[w] = x;
        history[w + kMaxTaps] = x;

        const float* hBase = &history[w + kMaxTaps];
        float acc0 = 0.0f, acc1 = 0.0f, acc2 = 0.0f, acc3 = 0.0f;
        int i = 0;
        for (; i + 3 < n; i += 4) {
            acc0 += coeffs[i]     * hBase[-i];
            acc1 += coeffs[i + 1] * hBase[-(i + 1)];
            acc2 += coeffs[i + 2] * hBase[-(i + 2)];
            acc3 += coeffs[i + 3] * hBase[-(i + 3)];
        }
        float acc = (acc0 + acc1) + (acc2 + acc3);
        for (; i < n; ++i) {
            acc += coeffs[i] * hBase[-i];
        }
        writeIdx = (w + 1 >= kMaxTaps) ? 0 : (w + 1);
        return sanitizeSample(acc);
    }
};

// V3 Multi-Direction (Azimuth + Elevation) Measured HRIR Architecture:
// - Up to 24 measured directions with separate Left-ear & Right-ear impulse responses.
// - Supports full horizontal azimuth [-180..+180] and vertical elevation [-45..+90].
// - Uses 4-tap Catmull-Rom cubic fractional-delay resampling for ITD-aligned 2D spherical interpolation
//   (preserves sharp HRIR peaks and high-frequency pinna notches without comb filtering).
// - Published via wait-free 3-slot triple-buffer (zero locks, zero allocs, TSan-clean).
struct HrirDirectionEntry {
    float azimuthDeg = 0.0f;    // [-180..+180]: 0=front, negative=left, positive=right
    float elevationDeg = 0.0f;  // [-45..+90]: 0=ear-level, positive=above
    float ux = 0.0f, uy = 1.0f, uz = 0.0f;
    float leftEar[FirConvolver::kMaxTaps] = {0};
    float rightEar[FirConvolver::kMaxTaps] = {0};
    int tapCount = 0;
    float onsetL = 0.0f;
    float onsetR = 0.0f;
};

struct HrirCoeffSlot {
    static constexpr int kMaxDirections = 24;
    HrirDirectionEntry dirs[kMaxDirections];
    int dirCount = 0;
    int tapCount = 0;
    bool hasElevation = false;
    bool valid = false;

    static float wrapAzimuthDeg(float az) {
        while (az > 180.0f) az -= 360.0f;
        while (az <= -180.0f) az += 360.0f;
        return az;
    }

    static float clampElevationDeg(float el) {
        return clampf(el, -45.0f, 90.0f);
    }

    static void toUnitSphere(float azDeg, float elDeg, float& ux, float& uy, float& uz) {
        const float azRad = azDeg * (kPi / 180.0f);
        const float elRad = elDeg * (kPi / 180.0f);
        const float cosEl = std::cos(elRad);
        ux = cosEl * std::sin(azRad); // +X = right, -X = left
        uy = cosEl * std::cos(azRad); // +Y = front, -Y = rear
        uz = std::sin(elRad);         // +Z = up
    }

    static float detectOnsetSample(const float* ir, int count) {
        float peak = 0.0f;
        int peakIdx = 0;
        for (int i = 0; i < count; ++i) {
            const float a = std::fabs(ir[i]);
            if (a > peak) { peak = a; peakIdx = i; }
        }
        if (peak < 1e-7f) return 0.0f;
        const float thresh = peak * 0.15f;
        for (int i = 0; i <= peakIdx; ++i) {
            if (std::fabs(ir[i]) >= thresh) {
                return static_cast<float>(i);
            }
        }
        return static_cast<float>(peakIdx);
    }

    void clear() {
        dirCount = 0;
        tapCount = 0;
        hasElevation = false;
        valid = false;
    }

    void setStereoPair(const float* ipsiIr, const float* contraIr, int count) {
        if (!ipsiIr || !contraIr || count <= 0) {
            clear();
            return;
        }
        const int taps = std::min(count, FirConvolver::kMaxTaps);
        dirCount = 2;
        tapCount = taps;
        hasElevation = false;
        dirs[0].azimuthDeg = -32.0f; dirs[0].elevationDeg = 0.0f; dirs[0].tapCount = taps;
        dirs[1].azimuthDeg = +32.0f; dirs[1].elevationDeg = 0.0f; dirs[1].tapCount = taps;
        toUnitSphere(-32.0f, 0.0f, dirs[0].ux, dirs[0].uy, dirs[0].uz);
        toUnitSphere(+32.0f, 0.0f, dirs[1].ux, dirs[1].uy, dirs[1].uz);
        for (int i = 0; i < taps; ++i) {
            const float ip = sanitizeSample(ipsiIr[i]);
            const float co = sanitizeSample(contraIr[i]);
            dirs[0].leftEar[i] = ip;
            dirs[0].rightEar[i] = co;
            dirs[1].leftEar[i] = co;
            dirs[1].rightEar[i] = ip;
        }
        for (int i = taps; i < FirConvolver::kMaxTaps; ++i) {
            dirs[0].leftEar[i] = 0.0f; dirs[0].rightEar[i] = 0.0f;
            dirs[1].leftEar[i] = 0.0f; dirs[1].rightEar[i] = 0.0f;
        }
        dirs[0].onsetL = detectOnsetSample(dirs[0].leftEar, taps);
        dirs[0].onsetR = detectOnsetSample(dirs[0].rightEar, taps);
        dirs[1].onsetL = detectOnsetSample(dirs[1].leftEar, taps);
        dirs[1].onsetR = detectOnsetSample(dirs[1].rightEar, taps);
        valid = true;
    }

    void setSpatialGrid(
        const float* azimuthsDeg,
        const float* elevationsDeg,
        const float* leftIrsFlat,
        const float* rightIrsFlat,
        int numDirs,
        int tapsPerDir
    ) {
        if (!azimuthsDeg || !leftIrsFlat || !rightIrsFlat || numDirs <= 0 || tapsPerDir <= 0) {
            clear();
            return;
        }
        const int nDirs = std::min(numDirs, kMaxDirections);
        const int taps = std::min(tapsPerDir, FirConvolver::kMaxTaps);
        dirCount = nDirs;
        tapCount = taps;
        float minEl = 999.0f, maxEl = -999.0f;
        for (int d = 0; d < nDirs; ++d) {
            const float az = wrapAzimuthDeg(azimuthsDeg[d]);
            const float el = elevationsDeg ? clampElevationDeg(elevationsDeg[d]) : 0.0f;
            minEl = std::min(minEl, el);
            maxEl = std::max(maxEl, el);
            dirs[d].azimuthDeg = az;
            dirs[d].elevationDeg = el;
            toUnitSphere(az, el, dirs[d].ux, dirs[d].uy, dirs[d].uz);
            dirs[d].tapCount = taps;
            const float* srcL = leftIrsFlat + d * tapsPerDir;
            const float* srcR = rightIrsFlat + d * tapsPerDir;
            for (int i = 0; i < taps; ++i) {
                dirs[d].leftEar[i] = sanitizeSample(srcL[i]);
                dirs[d].rightEar[i] = sanitizeSample(srcR[i]);
            }
            for (int i = taps; i < FirConvolver::kMaxTaps; ++i) {
                dirs[d].leftEar[i] = 0.0f;
                dirs[d].rightEar[i] = 0.0f;
            }
            dirs[d].onsetL = detectOnsetSample(dirs[d].leftEar, taps);
            dirs[d].onsetR = detectOnsetSample(dirs[d].rightEar, taps);
        }
        hasElevation = (maxEl - minEl) > 1.0f;

        for (int i = 1; i < dirCount; ++i) {
            HrirDirectionEntry key = dirs[i];
            int j = i - 1;
            while (j >= 0 && (dirs[j].elevationDeg > key.elevationDeg ||
                   (std::fabs(dirs[j].elevationDeg - key.elevationDeg) < 1e-3f && dirs[j].azimuthDeg > key.azimuthDeg))) {
                dirs[j + 1] = dirs[j];
                --j;
            }
            dirs[j + 1] = key;
        }
        valid = true;
    }

    static inline float sampleCubic(const float* ir, int taps, float idx) {
        if (idx < 0.0f || idx >= static_cast<float>(taps)) return 0.0f;
        const int i1 = static_cast<int>(idx);
        const float t = idx - static_cast<float>(i1);
        const float y0 = (i1 - 1 >= 0) ? ir[i1 - 1] : 0.0f;
        const float y1 = ir[i1];
        const float y2 = (i1 + 1 < taps) ? ir[i1 + 1] : 0.0f;
        const float y3 = (i1 + 2 < taps) ? ir[i1 + 2] : 0.0f;
        const float c0 = y1;
        const float c1 = 0.5f * (y2 - y0);
        const float c2 = y0 - 2.5f * y1 + 2.0f * y2 - 0.5f * y3;
        const float c3 = 0.5f * (y3 - y0) + 1.5f * (y1 - y2);
        return ((c3 * t + c2) * t + c1) * t + c0;
    }

    int interpolateDirection(float targetAzDeg, float targetElDeg, float* outL, float* outR, int maxOutTaps) const {
        if (!valid || dirCount <= 0 || tapCount <= 0 || !outL || !outR || maxOutTaps <= 0) {
            return 0;
        }
        const int outTaps = std::min(tapCount, std::min(maxOutTaps, FirConvolver::kMaxTaps));
        const float az = wrapAzimuthDeg(targetAzDeg);
        const float el = clampElevationDeg(targetElDeg);

        if (dirCount == 1) {
            for (int i = 0; i < outTaps; ++i) {
                outL[i] = dirs[0].leftEar[i];
                outR[i] = dirs[0].rightEar[i];
            }
            return outTaps;
        }

        if (!hasElevation) {
            int idxA = dirCount - 1;
            int idxB = 0;
            float span = (dirs[0].azimuthDeg + 360.0f) - dirs[dirCount - 1].azimuthDeg;
            float dist = (az >= dirs[dirCount - 1].azimuthDeg)
                ? (az - dirs[dirCount - 1].azimuthDeg)
                : ((az + 360.0f) - dirs[dirCount - 1].azimuthDeg);

            for (int i = 0; i < dirCount - 1; ++i) {
                if (az >= dirs[i].azimuthDeg && az <= dirs[i + 1].azimuthDeg) {
                    idxA = i;
                    idxB = i + 1;
                    span = dirs[i + 1].azimuthDeg - dirs[i].azimuthDeg;
                    dist = az - dirs[i].azimuthDeg;
                    break;
                }
            }

            const float alpha = (span > 1e-4f) ? clampf(dist / span, 0.0f, 1.0f) : 0.0f;
            const float wA = 1.0f - alpha;
            const float wB = alpha;

            const HrirDirectionEntry& a = dirs[idxA];
            const HrirDirectionEntry& b = dirs[idxB];
            const float targetOnsetL = wA * a.onsetL + wB * b.onsetL;
            const float targetOnsetR = wA * a.onsetR + wB * b.onsetR;

            for (int n = 0; n < outTaps; ++n) {
                const float fn = static_cast<float>(n);
                const float lA = sampleCubic(a.leftEar, a.tapCount, fn - targetOnsetL + a.onsetL);
                const float lB = sampleCubic(b.leftEar, b.tapCount, fn - targetOnsetL + b.onsetL);
                const float rA = sampleCubic(a.rightEar, a.tapCount, fn - targetOnsetR + a.onsetR);
                const float rB = sampleCubic(b.rightEar, b.tapCount, fn - targetOnsetR + b.onsetR);
                outL[n] = sanitizeSample(wA * lA + wB * lB);
                outR[n] = sanitizeSample(wA * rA + wB * rB);
            }
            return outTaps;
        }

        // 2D Spherical (Azimuth + Elevation) ITD-aligned 3-nearest-neighbor interpolation
        float tx, ty, tz;
        toUnitSphere(az, el, tx, ty, tz);

        int bestIdx[3] = {-1, -1, -1};
        float bestAng[3] = {1e9f, 1e9f, 1e9f};
        for (int i = 0; i < dirCount; ++i) {
            const float dot = clampf(tx * dirs[i].ux + ty * dirs[i].uy + tz * dirs[i].uz, -1.0f, 1.0f);
            const float ang = std::acos(dot);
            if (ang < 1e-3f) {
                for (int n = 0; n < outTaps; ++n) {
                    outL[n] = dirs[i].leftEar[n];
                    outR[n] = dirs[i].rightEar[n];
                }
                return outTaps;
            }
            if (ang < bestAng[0]) {
                bestAng[2] = bestAng[1]; bestIdx[2] = bestIdx[1];
                bestAng[1] = bestAng[0]; bestIdx[1] = bestIdx[0];
                bestAng[0] = ang;        bestIdx[0] = i;
            } else if (ang < bestAng[1]) {
                bestAng[2] = bestAng[1]; bestIdx[2] = bestIdx[1];
                bestAng[1] = ang;        bestIdx[1] = i;
            } else if (ang < bestAng[2]) {
                bestAng[2] = ang;        bestIdx[2] = i;
            }
        }

        const int k = std::min(3, dirCount);
        float w[3] = {0.0f, 0.0f, 0.0f};
        float wSum = 0.0f;
        for (int j = 0; j < k; ++j) {
            const float inv = 1.0f / (bestAng[j] * bestAng[j] + 1e-5f);
            w[j] = inv;
            wSum += inv;
        }
        float targetOnsetL = 0.0f, targetOnsetR = 0.0f;
        for (int j = 0; j < k; ++j) {
            w[j] /= wSum;
            targetOnsetL += w[j] * dirs[bestIdx[j]].onsetL;
            targetOnsetR += w[j] * dirs[bestIdx[j]].onsetR;
        }
        for (int n = 0; n < outTaps; ++n) {
            const float fn = static_cast<float>(n);
            float accL = 0.0f, accR = 0.0f;
            for (int j = 0; j < k; ++j) {
                const HrirDirectionEntry& e = dirs[bestIdx[j]];
                accL += w[j] * sampleCubic(e.leftEar, e.tapCount, fn - targetOnsetL + e.onsetL);
                accR += w[j] * sampleCubic(e.rightEar, e.tapCount, fn - targetOnsetR + e.onsetR);
            }
            outL[n] = sanitizeSample(accL);
            outR[n] = sanitizeSample(accR);
        }
        return outTaps;
    }

    int interpolateAzimuth(float targetAzDeg, float* outL, float* outR, int maxOutTaps) const {
        return interpolateDirection(targetAzDeg, 0.0f, outL, outR, maxOutTaps);
    }
};

// V3.2 Wait-Free Pre-Resolved 7-Source Binaural HRIR Mailbox Slot.
// Populated on the control thread from EITHER the full 8,802-direction SADIE II D1 dataset
// OR the legacy 2..24-direction HrirCoeffSlot, then published atomically to the RT thread
// with ZERO locks, ZERO allocations, and ZERO 8,802-point search on the RT audio callback.
struct ResolvedHrirBankSlot {
    float cL[FirConvolver::kMaxTaps]  = {0}, cR[FirConvolver::kMaxTaps]  = {0};
    float flL[FirConvolver::kMaxTaps] = {0}, flR[FirConvolver::kMaxTaps] = {0};
    float frL[FirConvolver::kMaxTaps] = {0}, frR[FirConvolver::kMaxTaps] = {0};
    float slL[FirConvolver::kMaxTaps] = {0}, slR[FirConvolver::kMaxTaps] = {0};
    float srL[FirConvolver::kMaxTaps] = {0}, srR[FirConvolver::kMaxTaps] = {0};
    float rlL[FirConvolver::kMaxTaps] = {0}, rlR[FirConvolver::kMaxTaps] = {0};
    float rrL[FirConvolver::kMaxTaps] = {0}, rrR[FirConvolver::kMaxTaps] = {0};
    int tapCount = 0;
    int dirCount = 0;
    int sourceSampleRateHz = 0;
    int receiverCount = 0;
    float centerDelaySamples = 0.0f;
    float frontDelayLSamples = 0.0f;
    float frontDelayRSamples = 0.0f;
    bool valid = false;
    bool multiDir = false;
    bool hasElevation = false;
    bool isSadieMeasured = false;

    static float computeEnergyCentroid(const float* ir, int n) {
        double num = 0.0, den = 0.0;
        for (int i = 0; i < n; ++i) {
            const double e = static_cast<double>(ir[i]) * static_cast<double>(ir[i]);
            num += static_cast<double>(i) * e;
            den += e;
        }
        return (den > 1e-12) ? static_cast<float>(num / den) : 0.0f;
    }

    void clear() {
        tapCount = 0; dirCount = 0; sourceSampleRateHz = 0; receiverCount = 0;
        centerDelaySamples = 0.0f; frontDelayLSamples = 0.0f; frontDelayRSamples = 0.0f;
        valid = false; multiDir = false; hasElevation = false; isSadieMeasured = false;
    }

    void populateFromSadieDataset(const SadieHrirDataset& ds, int targetSampleRateHz) {
        clear();
        const int sr = (targetSampleRateHz > 0) ? targetSampleRateHz : static_cast<int>(ds.sampleRateHz);
        int nC  = ds.interpolateDirection(  0.0f,  0.0f,  cL,  cR, FirConvolver::kMaxTaps, sr);
        int nFL = ds.interpolateDirection( 32.0f,  0.0f, flL, flR, FirConvolver::kMaxTaps, sr);
        int nFR = ds.interpolateDirection(328.0f,  0.0f, frL, frR, FirConvolver::kMaxTaps, sr);
        int nSL = ds.interpolateDirection( 88.0f,  5.0f, slL, slR, FirConvolver::kMaxTaps, sr);
        int nSR = ds.interpolateDirection(272.0f,  5.0f, srL, srR, FirConvolver::kMaxTaps, sr);
        int nRL = ds.interpolateDirection(128.0f, 15.0f, rlL, rlR, FirConvolver::kMaxTaps, sr);
        int nRR = ds.interpolateDirection(232.0f, 15.0f, rrL, rrR, FirConvolver::kMaxTaps, sr);
        const int n = std::min({nC, nFL, nFR, nSL, nSR, nRL, nRR});
        if (n <= 0) return;

        // V3.2.1: Symmetrize ONLY 0 deg Front-Center KU100 impulse from its own genuine L/R measurements
        // (eliminates the measured -1.11 dB / +0.062 ms dummy-head mic offset on centered vocals; no synthetic EQ).
        for (int i = 0; i < n; ++i) {
            const float cSym = 0.5f * (cL[i] + cR[i]);
            cL[i] = cSym;
            cR[i] = cSym;
        }

        // V3.2.1: Energy-weighted group-delay centroids for smooth phase-aligned dry/wet & sub-bass recombination
        const float srScale = static_cast<float>(sr) / 48000.0f;
        centerDelaySamples = computeEnergyCentroid(cL, n) + 1.4f * srScale;
        frontDelayLSamples = computeEnergyCentroid(flL, n) + 1.4f * srScale;
        frontDelayRSamples = computeEnergyCentroid(frR, n) + 1.4f * srScale;

        tapCount = n;
        dirCount = static_cast<int>(ds.measurementCount);
        sourceSampleRateHz = static_cast<int>(ds.sampleRateHz);
        receiverCount = static_cast<int>(ds.receiverCount);
        valid = true;
        multiDir = true;
        hasElevation = ds.hasElevation;
        isSadieMeasured = true;
    }

    void populateFromLegacySlot(const HrirCoeffSlot& slot, int targetSampleRateHz) {
        clear();
        if (!slot.valid || slot.dirCount <= 0 || slot.tapCount <= 0) return;
        int nFL = slot.interpolateDirection(-32.0f, 0.0f, flL, flR, FirConvolver::kMaxTaps);
        int nFR = slot.interpolateDirection(+32.0f, 0.0f, frL, frR, FirConvolver::kMaxTaps);
        int n = std::min(nFL, nFR);
        if (slot.dirCount > 2) {
            slot.interpolateDirection(  0.0f,  0.0f,  cL,  cR, FirConvolver::kMaxTaps);
            slot.interpolateDirection(-88.0f,  5.0f, slL, slR, FirConvolver::kMaxTaps);
            slot.interpolateDirection(+88.0f,  5.0f, srL, srR, FirConvolver::kMaxTaps);
            slot.interpolateDirection(-128.0f, 15.0f, rlL, rlR, FirConvolver::kMaxTaps);
            slot.interpolateDirection(+128.0f, 15.0f, rrL, rrR, FirConvolver::kMaxTaps);
            multiDir = true;
        } else {
            multiDir = false;
        }
        tapCount = n;
        dirCount = slot.dirCount;
        sourceSampleRateHz = targetSampleRateHz;
        receiverCount = 2;
        centerDelaySamples = 0.0f;
        frontDelayLSamples = 0.0f;
        frontDelayRSamples = 0.0f;
        valid = (n > 0);
        hasElevation = slot.hasElevation;
        isSadieMeasured = false;
    }
};

// RT-thread-exclusive 7-source binaural measured HRIR convolver bank:
// Center (0, 0), Front (-32/+32, 0), Side (-88/+88, +5), Rear (-128/+128, +15).
struct MeasuredHrirState {
    FirConvolver cL, cR;
    FirConvolver flL, flR;
    FirConvolver frL, frR;
    FirConvolver slL, slR;
    FirConvolver srL, srR;
    FirConvolver rlL, rlR;
    FirConvolver rrL, rrR;
    bool valid = false;
    bool multiDir = false;
    bool hasElevation = false;
    bool isSadieMeasured = false;
    int dirCount = 0;
    float centerDelaySamples = 0.0f;
    float frontDelayLSamples = 0.0f;
    float frontDelayRSamples = 0.0f;

    void reset() {
        cL.reset(); cR.reset();
        flL.reset(); flR.reset(); frL.reset(); frR.reset();
        slL.reset(); slR.reset(); srL.reset(); srR.reset();
        rlL.reset(); rlR.reset(); rrL.reset(); rrR.reset();
    }

    void applyResolvedSlot(const ResolvedHrirBankSlot& slot) {
        if (!slot.valid || slot.tapCount <= 0) {
            cL.clearImpulse(); cR.clearImpulse();
            flL.clearImpulse(); flR.clearImpulse(); frL.clearImpulse(); frR.clearImpulse();
            slL.clearImpulse(); slR.clearImpulse(); srL.clearImpulse(); srR.clearImpulse();
            rlL.clearImpulse(); rlR.clearImpulse(); rrL.clearImpulse(); rrR.clearImpulse();
            valid = false;
            multiDir = false;
            hasElevation = false;
            isSadieMeasured = false;
            dirCount = 0;
            centerDelaySamples = 0.0f;
            frontDelayLSamples = 0.0f;
            frontDelayRSamples = 0.0f;
            return;
        }
        const int n = slot.tapCount;
        flL.setImpulse(slot.flL, n); flR.setImpulse(slot.flR, n);
        frL.setImpulse(slot.frL, n); frR.setImpulse(slot.frR, n);
        if (slot.multiDir) {
            cL.setImpulse(slot.cL, n);   cR.setImpulse(slot.cR, n);
            slL.setImpulse(slot.slL, n); slR.setImpulse(slot.slR, n);
            srL.setImpulse(slot.srL, n); srR.setImpulse(slot.srR, n);
            rlL.setImpulse(slot.rlL, n); rlR.setImpulse(slot.rlR, n);
            rrL.setImpulse(slot.rrL, n); rrR.setImpulse(slot.rrR, n);
            multiDir = true;
        } else {
            cL.clearImpulse(); cR.clearImpulse();
            slL.clearImpulse(); slR.clearImpulse(); srL.clearImpulse(); srR.clearImpulse();
            rlL.clearImpulse(); rlR.clearImpulse(); rrL.clearImpulse(); rrR.clearImpulse();
            multiDir = false;
        }
        valid = true;
        hasElevation = slot.hasElevation;
        isSadieMeasured = slot.isSadieMeasured;
        dirCount = slot.dirCount;
        centerDelaySamples = slot.centerDelaySamples;
        frontDelayLSamples = slot.frontDelayLSamples;
        frontDelayRSamples = slot.frontDelayRSamples;
    }

    inline void processSources(
        float vCenter,
        float vFrontL, float vFrontR,
        float vSideL, float vSideR,
        float vRearL, float vRearR,
        float sideW, float rearW,
        float& outCenterL, float& outCenterR,
        float& outStageL, float& outStageR
    ) {
        if (multiDir) {
            outCenterL = cL.process(vCenter);
            outCenterR = cR.process(vCenter);
            const float hFL_L = flL.process(vFrontL);
            const float hFL_R = flR.process(vFrontL);
            const float hFR_L = frL.process(vFrontR);
            const float hFR_R = frR.process(vFrontR);
            const float hSL_L = slL.process(vSideL);
            const float hSL_R = slR.process(vSideL);
            const float hSR_L = srL.process(vSideR);
            const float hSR_R = srR.process(vSideR);
            const float hRL_L = rlL.process(vRearL);
            const float hRL_R = rlR.process(vRearL);
            const float hRR_L = rrL.process(vRearR);
            const float hRR_R = rrR.process(vRearR);
            outStageL = (hFL_L + hFR_L) + (hSL_L + hSR_L) * sideW + (hRL_L + hRR_L) * rearW;
            outStageR = (hFL_R + hFR_R) + (hSL_R + hSR_R) * sideW + (hRL_R + hRR_R) * rearW;
        } else {
            outCenterL = vCenter;
            outCenterR = vCenter;
            const float busL = vFrontL + vSideL * sideW + vRearL * rearW;
            const float busR = vFrontR + vSideR * sideW + vRearR * rearW;
            outStageL = flL.process(busL) + frL.process(busR);
            outStageR = flR.process(busL) + frR.process(busR);
        }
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

// V3.2.1 Natural 3D Spatial Audio Reconstruction (3D Surround)
// Preserves genuine SADIE II D1 (8,802-dir KU100) measured HRIRs and eliminates all 5 measured V3.2 defects:
// 1. Clean, phase-coherent Front/Side/Rear source routing: eliminates 3-way hiSide cloning,
//    removes destructive 360/1290 Hz all-pass cancellation from direct stereo, and gates width expansion
//    by slow 180 ms ICC-aware stereo balance (no fast 8/35 ms pumping, ZERO anti-phase mirror on unilateral L/R!).
// 2. Fused, low-level diffuse rear ambience (5.8/7.1 ms, 260 Hz-3.4 kHz) & time-aligned subtle listening-room
//    micro-externalizer (6.4..14.8 ms, -20..-24 dB, zero cWall comb) — eliminates detached slapback echo.
// 3. Stabilized dynamics: removes fast 8/35 ms pan-envelope pumping and 32 ms ICC polarity switching;
//    uses calm 32/95 ms vocal tracking & 180 ms stereo balance/ICC smoothing (AM pumping reduced ~10x).
// 4. Phase-aligned continuous dry/wet integration using measured KU100 energy-centroid group delays
//    (~108.5 Center / ~101.7 Front @ 48 kHz) and genuine symmetrized 0 deg KU100 Center (0.5*(cL+cR)).
// 5. Conservative zero-floor vocal anchor: keeps centered vocals rock-solid at 0 deg without pulling
//    hard-panned unilateral instruments toward center, while preserving exact Built-in Speaker routing.
class Surround3DSpatialProcessor {
public:
    void configure(float sr) {
        sr_ = std::max(sr, 8000.0f);

        lowLpL_.setLowPass(sr_, 140.0f, 0.7071f);
        lowLpR_.setLowPass(sr_, 140.0f, 0.7071f);

        vocalHp_.setHighPass(sr_, 300.0f, 0.7071f);
        vocalLp_.setLowPass(sr_, 2800.0f, 0.7071f);
        vocalSideHp_.setHighPass(sr_, 300.0f, 0.7071f);
        vocalSideLp_.setLowPass(sr_, 2800.0f, 0.7071f);

        centerPinnaPeak_.setPeaking(sr_, 2900.0f, 1.15f, 1.35f);
        centerPinnaNotch_.setPeaking(sr_, 7800.0f, -1.10f, 2.50f);
        spkVocalFocus_.setPeaking(sr_, 2200.0f, 1.35f, 1.25f);

        cohAtk_       = 1.0f - std::exp(-1.0f / (0.032f * sr_));
        cohRel_       = 1.0f - std::exp(-1.0f / (0.095f * sr_));
        iccSmooth_    = 1.0f - std::exp(-1.0f / (0.180f * sr_));
        transFastAtk_ = 1.0f - std::exp(-1.0f / (0.002f * sr_));
        transFastRel_ = 1.0f - std::exp(-1.0f / (0.014f * sr_));
        transSlow_    = 1.0f - std::exp(-1.0f / (0.045f * sr_));
        routeSmooth_  = 1.0f - std::exp(-1.0f / (0.015f * sr_));
        hrirFadeStep_ = 1.0f / std::max(1.0f, 0.012f * sr_);

        instDecorHp_.setCutoff(sr_, 1350.0f);
        sideApL1_.setAllpass(sr_, 1550.0f, 0.7071f);
        sideApL2_.setAllpass(sr_, 3400.0f, 0.7071f);
        sideApR1_.setAllpass(sr_, 2250.0f, 0.7071f);
        sideApR2_.setAllpass(sr_, 5100.0f, 0.7071f);

        rearHpL_.setCutoff(sr_, 260.0f);
        rearHpR_.setCutoff(sr_, 260.0f);
        rearApL1_.setAllpass(sr_, 640.0f, 0.7071f);
        rearApL2_.setAllpass(sr_, 1920.0f, 0.7071f);
        rearApR1_.setAllpass(sr_, 970.0f, 0.7071f);
        rearApR2_.setAllpass(sr_, 2860.0f, 0.7071f);

        spkApL1_.setAllpass(sr_, 340.0f, 0.7071f);
        spkApL2_.setAllpass(sr_, 1280.0f, 0.7071f);
        spkApR1_.setAllpass(sr_, 640.0f, 0.7071f);
        spkApR2_.setAllpass(sr_, 2450.0f, 0.7071f);
        spkSideBand_.setPeaking(sr_, 1600.0f, 2.8f, 0.85f);
        spkSideAir_.setHighShelf(sr_, 4600.0f, 2.0f, 0.7071f);
        const uint32_t maxSpkDepth = static_cast<uint32_t>(sr_ * 0.025f) + 16;
        spkDepthL_.init(maxSpkDepth); spkDepthR_.init(maxSpkDepth);
        spkDepthDampL_.setCutoff(sr_, 3600.0f);
        spkDepthDampR_.setCutoff(sr_, 3600.0f);
        const float spkMs[4] = {4.3f, 8.7f, 13.1f, 17.9f};
        for (int i = 0; i < 4; ++i) spkDepthTaps_[i] = sr_ * spkMs[i] * 0.001f;

        const uint32_t maxItd = static_cast<uint32_t>(sr_ * 0.003f) + 16;
        itdFrontL_.init(maxItd); itdFrontR_.init(maxItd);
        itdSideL_.init(maxItd);  itdSideR_.init(maxItd);
        itdRearL_.init(maxItd);  itdRearR_.init(maxItd);
        spkMicroL_.init(maxItd); spkMicroR_.init(maxItd);

        itdFrontSamples_ = sr_ * 0.00016f;
        itdSideSamples_  = sr_ * 0.00040f;
        itdRearSamples_  = sr_ * 0.00033f;
        spkMicroBuiltIn_ = sr_ * 0.00016f;
        spkMicroBt_      = sr_ * 0.00024f;

        frontShadowL_.setHighShelf(sr_, 1050.0f, -9.8f, 0.7071f);
        frontShadowR_.setHighShelf(sr_, 1050.0f, -9.8f, 0.7071f);
        frontShadowLpL_.setCutoff(sr_, 2000.0f);
        frontShadowLpR_.setCutoff(sr_, 2000.0f);

        sideShadowL_.setHighShelf(sr_, 900.0f, -16.5f, 0.7071f);
        sideShadowR_.setHighShelf(sr_, 900.0f, -16.5f, 0.7071f);
        sideShadowLpL_.setCutoff(sr_, 1550.0f);
        sideShadowLpR_.setCutoff(sr_, 1550.0f);

        rearShadowL_.setHighShelf(sr_, 1050.0f, -14.0f, 0.7071f);
        rearShadowR_.setHighShelf(sr_, 1050.0f, -14.0f, 0.7071f);
        rearShadowLpL_.setCutoff(sr_, 1850.0f);
        rearShadowLpR_.setCutoff(sr_, 1850.0f);

        frontPinnaPeakL_.setPeaking(sr_, 3200.0f, 2.8f, 1.40f);
        frontPinnaPeakR_.setPeaking(sr_, 3200.0f, 2.8f, 1.40f);
        frontPinnaNotchL_.setPeaking(sr_, 7800.0f, -4.5f, 2.60f);
        frontPinnaNotchR_.setPeaking(sr_, 7800.0f, -4.5f, 2.60f);

        sidePinnaPeakL_.setPeaking(sr_, 4600.0f, 3.5f, 1.50f);
        sidePinnaPeakR_.setPeaking(sr_, 4600.0f, 3.5f, 1.50f);
        sidePinnaDipL_.setPeaking(sr_, 9200.0f, -3.6f, 2.30f);
        sidePinnaDipR_.setPeaking(sr_, 9200.0f, -3.6f, 2.30f);

        rearPinnaShelfL_.setHighShelf(sr_, 2200.0f, -6.8f, 0.7071f);
        rearPinnaShelfR_.setHighShelf(sr_, 2200.0f, -6.8f, 0.7071f);
        rearPinnaDipL_.setPeaking(sr_, 6000.0f, -5.8f, 2.20f);
        rearPinnaDipR_.setPeaking(sr_, 6000.0f, -5.8f, 2.20f);
        rearPinnaBodyL_.setPeaking(sr_, 1050.0f, 3.0f, 1.35f);
        rearPinnaBodyR_.setPeaking(sr_, 1050.0f, 3.0f, 1.35f);

        const uint32_t maxRear = static_cast<uint32_t>(sr_ * 0.016f) + 16;
        rearSepL_.init(maxRear); rearSepR_.init(maxRear);
        rearSepLSamples_ = sr_ * 0.0058f;
        rearSepRSamples_ = sr_ * 0.0071f;
        rearAirLpL_.setCutoff(sr_, 3400.0f);
        rearAirLpR_.setCutoff(sr_, 3400.0f);

        const uint32_t maxEr = static_cast<uint32_t>(sr_ * 0.035f) + 16;
        erDelayL_.init(maxEr); erDelayR_.init(maxEr);
        erHpL_.setCutoff(sr_, 260.0f);
        erHpR_.setCutoff(sr_, 260.0f);
        erDampL_.setCutoff(sr_, 2800.0f);
        erDampR_.setCutoff(sr_, 2800.0f);
        erRearDampL_.setCutoff(sr_, 2200.0f);
        erRearDampR_.setCutoff(sr_, 2200.0f);
        erShadowL_.setCutoff(sr_, 1500.0f);
        erShadowR_.setCutoff(sr_, 1500.0f);

        erTaps_[0] = sr_ * 0.0064f;
        erTaps_[1] = sr_ * 0.0083f;
        erTaps_[2] = sr_ * 0.0119f;
        erTaps_[3] = sr_ * 0.0148f;
        erFrontItd_ = sr_ * 0.00038f;
        erRearItd_  = sr_ * 0.00050f;

        const uint32_t maxAlign = static_cast<uint32_t>(sr_ * 0.012f) + 64;
        subAlignL_.init(maxAlign); subAlignR_.init(maxAlign);
        dryAlignC_.init(maxAlign); dryAlignL_.init(maxAlign); dryAlignR_.init(maxAlign);

        if (sadieDataset_) {
            ResolvedHrirBankSlot& slot = resolvedSlots_[hrirWriteIdx_];
            slot.populateFromSadieDataset(*sadieDataset_, static_cast<int>(sr_));
            publishResolvedSlot(slot);
        }

        reset();
    }

    void reset() {
        lowLpL_.reset(); lowLpR_.reset();
        vocalHp_.reset(); vocalLp_.reset();
        vocalSideHp_.reset(); vocalSideLp_.reset();
        centerPinnaPeak_.reset(); centerPinnaNotch_.reset();
        spkVocalFocus_.reset();

        midVEnv_ = 0.0f; outBandEnv_ = 0.0f; sideVEnv_ = 0.0f; vocalProbEnv_ = 0.0f;
        pLL_ = 1e-6f; pRR_ = 1e-6f; pLR_ = 0.0f;
        transFastEnv_ = 0.0f; transSlowEnv_ = 1e-4f;
        spkMix_ = -1.0f;

        instDecorHp_.reset();
        sideApL1_.reset(); sideApL2_.reset(); sideApR1_.reset(); sideApR2_.reset();
        rearHpL_.reset(); rearHpR_.reset();
        rearApL1_.reset(); rearApL2_.reset(); rearApR1_.reset(); rearApR2_.reset();
        spkApL1_.reset(); spkApL2_.reset(); spkApR1_.reset(); spkApR2_.reset();
        spkSideBand_.reset(); spkSideAir_.reset();
        spkDepthL_.reset(); spkDepthR_.reset();
        spkDepthDampL_.reset(); spkDepthDampR_.reset();

        itdFrontL_.reset(); itdFrontR_.reset();
        itdSideL_.reset(); itdSideR_.reset();
        itdRearL_.reset(); itdRearR_.reset();
        spkMicroL_.reset(); spkMicroR_.reset();

        frontShadowL_.reset(); frontShadowR_.reset();
        frontShadowLpL_.reset(); frontShadowLpR_.reset();
        sideShadowL_.reset(); sideShadowR_.reset();
        sideShadowLpL_.reset(); sideShadowLpR_.reset();
        rearShadowL_.reset(); rearShadowR_.reset();
        rearShadowLpL_.reset(); rearShadowLpR_.reset();

        frontPinnaPeakL_.reset(); frontPinnaPeakR_.reset();
        frontPinnaNotchL_.reset(); frontPinnaNotchR_.reset();
        sidePinnaPeakL_.reset(); sidePinnaPeakR_.reset();
        sidePinnaDipL_.reset(); sidePinnaDipR_.reset();
        rearPinnaShelfL_.reset(); rearPinnaShelfR_.reset();
        rearPinnaDipL_.reset(); rearPinnaDipR_.reset();
        rearPinnaBodyL_.reset(); rearPinnaBodyR_.reset();

        rearSepL_.reset(); rearSepR_.reset();
        rearAirLpL_.reset(); rearAirLpR_.reset();
        erDelayL_.reset(); erDelayR_.reset();
        erHpL_.reset(); erHpR_.reset();
        erDampL_.reset(); erDampR_.reset();
        erRearDampL_.reset(); erRearDampR_.reset();
        erShadowL_.reset(); erShadowR_.reset();
        subAlignL_.reset(); subAlignR_.reset();
        dryAlignC_.reset(); dryAlignL_.reset(); dryAlignR_.reset();

        syncPendingHrir();
        rtHrir_[0].reset();
        rtHrir_[1].reset();
        hrirFade_ = 1.0f;
    }

    bool loadSadieBinary(const uint8_t* binaryData, size_t sizeBytes, std::string* errorOut = nullptr) {
        auto ds = SadieHrirDataset::loadAndValidate(binaryData, sizeBytes, errorOut);
        if (!ds) {
            sadieDataset_.reset();
            legacySlot_.clear();
            ResolvedHrirBankSlot& slot = resolvedSlots_[hrirWriteIdx_];
            slot.clear();
            publishResolvedSlot(slot);
            measuredMemoryBytes_.store(0, std::memory_order_release);
            return false;
        }
        sadieDataset_ = ds;
        legacySlot_.clear();
        ResolvedHrirBankSlot& slot = resolvedSlots_[hrirWriteIdx_];
        slot.populateFromSadieDataset(*ds, static_cast<int>(sr_));
        measuredMemoryBytes_.store(ds->memoryUsageBytes(), std::memory_order_release);
        publishResolvedSlot(slot);
        return slot.valid;
    }

    void setMeasuredHrir(const float* leftIr, const float* rightIr, int tapCount) {
        sadieDataset_.reset();
        legacySlot_.setStereoPair(leftIr, rightIr, tapCount);
        ResolvedHrirBankSlot& slot = resolvedSlots_[hrirWriteIdx_];
        slot.populateFromLegacySlot(legacySlot_, static_cast<int>(sr_));
        measuredMemoryBytes_.store(slot.valid ? sizeof(ResolvedHrirBankSlot) : 0, std::memory_order_release);
        publishResolvedSlot(slot);
    }

    void setSpatialHrirGrid(
        const float* azimuthsDeg,
        const float* elevationsDeg,
        const float* leftIrsFlat,
        const float* rightIrsFlat,
        int dirCount,
        int tapCount
    ) {
        sadieDataset_.reset();
        legacySlot_.setSpatialGrid(azimuthsDeg, elevationsDeg, leftIrsFlat, rightIrsFlat, dirCount, tapCount);
        ResolvedHrirBankSlot& slot = resolvedSlots_[hrirWriteIdx_];
        slot.populateFromLegacySlot(legacySlot_, static_cast<int>(sr_));
        measuredMemoryBytes_.store(slot.valid ? sizeof(ResolvedHrirBankSlot) : 0, std::memory_order_release);
        publishResolvedSlot(slot);
    }

    inline void syncPendingHrir() {
        if ((hrirMiddleAndDirty_.load(std::memory_order_relaxed) & 0x04u) == 0u) {
            return;
        }
        const uint8_t prev = hrirMiddleAndDirty_.exchange(
            static_cast<uint8_t>(hrirReadIdx_ & 0x03u),
            std::memory_order_acq_rel
        );
        hrirReadIdx_ = static_cast<uint8_t>(prev & 0x03u);

        const int nextBank = 1 - curHrirBank_;
        rtHrir_[nextBank].applyResolvedSlot(resolvedSlots_[hrirReadIdx_]);
        prevHrirBank_ = curHrirBank_;
        curHrirBank_ = nextBank;
        hrirFade_ = 0.0f;
    }

    int evaluateInterpolatedHrir(float azimuthDeg, float elevationDeg, float* outL, float* outR, int maxTaps) {
        syncPendingHrir();
        if (sadieDataset_) {
            return sadieDataset_->interpolateDirection(azimuthDeg, elevationDeg, outL, outR, maxTaps, static_cast<int>(sr_));
        }
        return legacySlot_.interpolateDirection(azimuthDeg, elevationDeg, outL, outR, maxTaps);
    }

    bool hasMeasuredHrir() const { return hasMeasuredHrir_.load(std::memory_order_acquire); }
    bool isSadieMeasuredActive() const { return isSadieMeasured_.load(std::memory_order_acquire); }
    int measuredDirectionCount() const { return measuredDirCount_.load(std::memory_order_acquire); }
    int measuredSampleRateHz() const { return measuredSampleRate_.load(std::memory_order_acquire); }
    int measuredTapCount() const { return measuredTapCount_.load(std::memory_order_acquire); }
    int measuredReceiverCount() const { return measuredReceiverCount_.load(std::memory_order_acquire); }
    size_t measuredMemoryBytes() const { return measuredMemoryBytes_.load(std::memory_order_acquire); }
    bool hasElevationHrir() const { return hasElevationHrir_.load(std::memory_order_acquire); }
    uint64_t measuredConvolvedBlocks() const { return measuredConvolvedBlocks_.load(std::memory_order_acquire); }
    inline void noteMeasuredBlockIfActive() {
        if (rtHrir_[curHrirBank_].valid) {
            measuredConvolvedBlocks_.fetch_add(1, std::memory_order_relaxed);
        }
    }
    std::shared_ptr<const SadieHrirDataset> getSadieDataset() const { return sadieDataset_; }

    inline void renderParametricAngleTest(float x, int sector, float& outL, float& outR) {
        switch (sector) {
            case 0: {
                const float ipsi = frontPinnaNotchL_.process(frontPinnaPeakL_.process(x));
                itdFrontL_.push(frontShadowLpL_.process(frontShadowL_.process(x)));
                outL = ipsi;
                outR = 0.46f * itdFrontL_.readLinear(itdFrontSamples_);
                break;
            }
            case 1: {
                const float ipsi = frontPinnaNotchR_.process(frontPinnaPeakR_.process(x));
                itdFrontR_.push(frontShadowLpR_.process(frontShadowR_.process(x)));
                outL = 0.46f * itdFrontR_.readLinear(itdFrontSamples_);
                outR = ipsi;
                break;
            }
            case 2: {
                const float ipsi = sidePinnaDipL_.process(sidePinnaPeakL_.process(x));
                itdSideL_.push(sideShadowLpL_.process(sideShadowL_.process(x)));
                outL = ipsi;
                outR = 0.38f * itdSideL_.readLinear(itdSideSamples_);
                break;
            }
            case 3: {
                const float ipsi = sidePinnaDipR_.process(sidePinnaPeakR_.process(x));
                itdSideR_.push(sideShadowLpR_.process(sideShadowR_.process(x)));
                outL = 0.38f * itdSideR_.readLinear(itdSideSamples_);
                outR = ipsi;
                break;
            }
            case 4: {
                const float ipsi = rearPinnaBodyL_.process(rearPinnaDipL_.process(rearPinnaShelfL_.process(x)));
                itdRearL_.push(rearShadowLpL_.process(rearShadowL_.process(x)));
                outL = ipsi;
                outR = 0.40f * itdRearL_.readLinear(itdRearSamples_);
                break;
            }
            case 5:
            default: {
                const float ipsi = rearPinnaBodyR_.process(rearPinnaDipR_.process(rearPinnaShelfR_.process(x)));
                itdRearR_.push(rearShadowLpR_.process(rearShadowR_.process(x)));
                outL = 0.40f * itdRearR_.readLinear(itdRearSamples_);
                outR = ipsi;
                break;
            }
        }
    }

    inline void processFrame(
        float xL, float xR, bool isMono,
        float intensity, int routeProfile,
        float& outL, float& outR
    ) {
        const bool isBuiltInSpk = (routeProfile == kRouteBuiltInSpeaker);
        const bool isBtSpk      = (routeProfile == kRouteBluetoothSpeaker);
        const bool isSpeaker    = (isBuiltInSpk || isBtSpk);
        const bool isBtHp       = (routeProfile == kRouteBluetoothHeadphones);

        const float rawAmt = clampf(intensity, 0.0f, 1.0f);
        const float amt = rawAmt * (0.68f + 0.32f * rawAmt);

        const float lowL = lowLpL_.process(xL);
        const float lowR = lowLpR_.process(xR);
        const float hiL = xL - lowL;
        const float hiR = xR - lowR;

        const float lowMid  = 0.5f * (lowL + lowR);
        const float lowSide = 0.5f * (lowL - lowR) * (1.0f - (isSpeaker ? 0.90f : 0.78f) * rawAmt);

        const float hiMid  = 0.5f * (hiL + hiR);
        const float hiSide = 0.5f * (hiL - hiR);

        pLL_ += iccSmooth_ * (hiL * hiL - pLL_);
        pRR_ += iccSmooth_ * (hiR * hiR - pRR_);
        pLR_ += iccSmooth_ * (hiL * hiR - pLR_);
        const float rmsL = std::sqrt(pLL_ + 1e-10f);
        const float rmsR = std::sqrt(pRR_ + 1e-10f);
        const float icc = clampf(pLR_ / (rmsL * rmsR + 1e-8f), -1.0f, 1.0f);
        const float diffuseScore = isMono ? 0.45f : clampf(1.0f - std::max(0.0f, icc), 0.0f, 1.0f);
        const float slowStereoBal = isMono ? 1.0f : clampf(2.0f * std::min(rmsL, rmsR) / (rmsL + rmsR + 1e-6f), 0.0f, 1.0f);

        const float detMidV   = vocalLp_.process(vocalHp_.process(hiMid));
        const float detOutMid = hiMid - detMidV;
        const float detSideV  = vocalSideLp_.process(vocalSideHp_.process(hiSide));

        const float aMidV   = std::fabs(detMidV);
        const float aOutMid = std::fabs(detOutMid);
        const float aSideV  = std::fabs(detSideV);

        midVEnv_    += (aMidV   > midVEnv_    ? cohAtk_ : cohRel_) * (aMidV   - midVEnv_);
        outBandEnv_ += (aOutMid > outBandEnv_ ? cohAtk_ : cohRel_) * (aOutMid - outBandEnv_);
        sideVEnv_   += (aSideV  > sideVEnv_   ? cohAtk_ : cohRel_) * (aSideV  - sideVEnv_);

        const float aMid = std::fabs(hiMid);
        transFastEnv_ += (aMid > transFastEnv_ ? transFastAtk_ : transFastRel_) * (aMid - transFastEnv_);
        transSlowEnv_ += transSlow_ * (aMid - transSlowEnv_);
        const float transRatio = clampf((transFastEnv_ / (transSlowEnv_ + 1e-4f) - 1.20f) / 0.90f, 0.0f, 1.0f);

        const float centerDom = midVEnv_ / (midVEnv_ + sideVEnv_ + 1e-5f);
        const float formantDom = midVEnv_ / (midVEnv_ + outBandEnv_ + 1e-5f);
        const float centerScore = clampf((centerDom - 0.54f) / 0.20f, 0.0f, 1.0f);
        const float formantScore = clampf((formantDom - 0.36f) / 0.30f, 0.0f, 1.0f);
        const float rawVocalProb = centerScore * (0.18f + 0.82f * formantScore);
        vocalProbEnv_ += ((rawVocalProb > vocalProbEnv_) ? cohAtk_ : cohRel_) * (rawVocalProb - vocalProbEnv_);

        const float vocalProtect = isMono ? 0.48f : clampf(vocalProbEnv_ * 0.82f, 0.0f, 0.82f);
        const float vocalAnchor       = hiMid * vocalProtect;
        const float remMid            = hiMid - vocalAnchor;
        const float centerSpatialInst = remMid;

        const float targetSpk = isSpeaker ? 1.0f : 0.0f;
        if (spkMix_ < 0.0f) spkMix_ = targetSpk;
        else spkMix_ += routeSmooth_ * (targetSpk - spkMix_);
        if (spkMix_ < 1e-4f) spkMix_ = 0.0f;
        else if (spkMix_ > 0.9999f) spkMix_ = 1.0f;

        float spkOutL = 0.0f, spkOutR = 0.0f;
        if (spkMix_ > 0.0f) {
            const float spkScale = isBuiltInSpk ? 0.92f : 1.0f;
            const float spkInst = centerSpatialInst * (1.0f - transRatio);
            const float dL = spkApL2_.process(spkApL1_.process(spkInst + hiSide * 0.62f));
            const float dR = spkApR2_.process(spkApR1_.process(spkInst - hiSide * 0.62f));
            const float decorSide = 0.5f * (dL - dR);

            const float sideBoost = 1.0f + amt * (isBuiltInSpk ? 1.30f : 1.85f) * (1.0f - 0.10f * vocalProtect);
            const float shapedSide = spkSideAir_.process(spkSideBand_.process(hiSide * sideBoost))
                                   + decorSide * (isMono ? 0.90f : 0.62f) * amt * spkScale;

            const float sideNorm = 1.0f / std::sqrt(0.84f + 0.16f * sideBoost * sideBoost);
            const float safeSide = shapedSide * sideNorm;

            spkMicroL_.push(safeSide);
            spkMicroR_.push(-safeSide);
            const float microD = isBuiltInSpk ? spkMicroBuiltIn_ : spkMicroBt_;
            const float microMix = amt * (isBuiltInSpk ? 0.18f : 0.24f);
            const float widL = safeSide * (1.0f - microMix) + spkMicroL_.readLinear(microD) * microMix;
            const float widR = -safeSide * (1.0f - microMix) + spkMicroR_.readLinear(microD) * microMix;

            const float depthFeedL = spkDepthDampL_.process(centerSpatialInst * 0.30f + safeSide * 1.05f);
            const float depthFeedR = spkDepthDampR_.process(centerSpatialInst * 0.30f - safeSide * 1.05f);
            spkDepthL_.push(depthFeedL);
            spkDepthR_.push(depthFeedR);
            const float depL =
                0.38f * spkDepthL_.readLinear(spkDepthTaps_[0]) -
                0.30f * spkDepthR_.readLinear(spkDepthTaps_[1]) +
                0.22f * spkDepthL_.readLinear(spkDepthTaps_[2]) -
                0.16f * spkDepthR_.readLinear(spkDepthTaps_[3]);
            const float depR =
                0.38f * spkDepthR_.readLinear(spkDepthTaps_[0]) -
                0.30f * spkDepthL_.readLinear(spkDepthTaps_[1]) +
                0.22f * spkDepthR_.readLinear(spkDepthTaps_[2]) -
                0.16f * spkDepthL_.readLinear(spkDepthTaps_[3]);
            const float depMix = amt * (isBuiltInSpk ? 0.48f : 0.62f);

            const float focusAmt = rawAmt * (isBuiltInSpk ? 0.72f : 0.42f);
            const float focusedVocal = vocalAnchor + focusAmt * (spkVocalFocus_.process(vocalAnchor) - vocalAnchor);

            spkOutL = (lowMid + lowSide) + focusedVocal + centerSpatialInst + widL + depL * depMix;
            spkOutR = (lowMid - lowSide) + focusedVocal + centerSpatialInst + widR + depR * depMix;
            if (spkMix_ >= 1.0f) {
                outL = spkOutL;
                outR = spkOutR;
                return;
            }
        }

        const float routeScale = isBtHp ? 0.94f : ((routeProfile == kRouteUnknownSystem) ? 0.84f : 1.0f);
        const float eff = clampf(amt * routeScale, 0.0f, 1.0f);

        const float nonVocL = remMid + hiSide;
        const float nonVocR = remMid - hiSide;

        const float corrPos = clampf(icc, 0.0f, 1.0f);
        const float widthGate = slowStereoBal * (0.20f + 0.80f * corrPos);

        const float frontWidth = 1.0f + 0.82f * eff * widthGate;
        const float vFrontL = remMid + hiSide * frontWidth;
        const float vFrontR = remMid - hiSide * frontWidth;

        const float instHi = instDecorHp_.process(centerSpatialInst);
        const float instDecorAmt = isMono ? 0.95f : (1.0f - vocalProbEnv_) * 0.85f * widthGate;
        const float instDecorL = sideApL2_.process(sideApL1_.process(instHi)) * instDecorAmt;
        const float instDecorR = -sideApR2_.process(sideApR1_.process(instHi)) * instDecorAmt;

        const float latGain = 0.68f * eff;
        const float latWide = 0.44f * eff * widthGate;
        const float vSideL = isMono ? (instDecorL * eff) : (nonVocL * latGain + hiSide * latWide + instDecorL * eff * 0.85f);
        const float vSideR = isMono ? (instDecorR * eff) : (nonVocR * latGain - hiSide * latWide + instDecorR * eff * 0.85f);

        const float rearTransGuard = 1.0f - 0.30f * transRatio;
        const float rearAmbScale = (0.36f + 0.36f * diffuseScore) * eff * rearTransGuard;
        const float rearSrcL = isMono ? (centerSpatialInst * 0.65f) : (nonVocL * 0.72f + hiSide * 0.32f * slowStereoBal + instDecorL * 0.30f);
        const float rearSrcR = isMono ? (-centerSpatialInst * 0.65f) : (nonVocR * 0.72f - hiSide * 0.32f * slowStereoBal + instDecorR * 0.30f);
        const float rearInL = rearAirLpL_.process(rearHpL_.process(rearApL2_.process(rearApL1_.process(rearSrcL))));
        const float rearInR = rearAirLpR_.process(rearHpR_.process(rearApR2_.process(rearApR1_.process(rearSrcR))));
        rearSepL_.push(rearInL);
        rearSepR_.push(rearInR);
        const float vRearL = rearSepL_.readLinear(rearSepLSamples_) * rearAmbScale;
        const float vRearR = rearSepR_.readLinear(rearSepRSamples_) * rearAmbScale;

        float centerBinL = 0.0f, centerBinR = 0.0f;
        float binStageL = 0.0f, binStageR = 0.0f;
        const float sideW = 0.78f;
        const float rearW = 0.36f;
        const float stageNorm = 1.0f / std::sqrt(1.0f + (sideW * sideW * 0.40f + rearW * rearW * 0.22f) * eff * eff);

        subAlignL_.push(lowMid + lowSide);
        subAlignR_.push(lowMid - lowSide);
        dryAlignC_.push(vocalAnchor);
        dryAlignL_.push(nonVocL);
        dryAlignR_.push(nonVocR);

        auto renderParametric = [&](float& cLOut, float& cROut, float& sLOut, float& sROut) {
            const float fIpsiL = vFrontL * (1.0f - 0.85f * eff)
                               + frontPinnaNotchL_.process(frontPinnaPeakL_.process(vFrontL)) * (0.85f * eff);
            const float fIpsiR = vFrontR * (1.0f - 0.85f * eff)
                               + frontPinnaNotchR_.process(frontPinnaPeakR_.process(vFrontR)) * (0.85f * eff);
            itdFrontL_.push(frontShadowLpL_.process(frontShadowL_.process(vFrontL)));
            itdFrontR_.push(frontShadowLpR_.process(frontShadowR_.process(vFrontR)));
            const float fContra = 0.36f * eff;
            const float fNorm = 1.0f / (1.0f + fContra * 0.16f);
            const float binFL = (fIpsiL + fContra * itdFrontR_.readLinear(itdFrontSamples_)) * fNorm;
            const float binFR = (fIpsiR + fContra * itdFrontL_.readLinear(itdFrontSamples_)) * fNorm;

            const float sIpsiL = sidePinnaDipL_.process(sidePinnaPeakL_.process(vSideL));
            const float sIpsiR = sidePinnaDipR_.process(sidePinnaPeakR_.process(vSideR));
            itdSideL_.push(sideShadowLpL_.process(sideShadowL_.process(vSideL)));
            itdSideR_.push(sideShadowLpR_.process(sideShadowR_.process(vSideR)));
            const float sContra = 0.26f * eff;
            const float sNorm = 1.0f / (1.0f + sContra * 0.22f);
            const float binSL = (sIpsiL + sContra * itdSideR_.readLinear(itdSideSamples_)) * sNorm;
            const float binSR = (sIpsiR + sContra * itdSideL_.readLinear(itdSideSamples_)) * sNorm;

            const float rIpsiL = rearPinnaBodyL_.process(rearPinnaDipL_.process(rearPinnaShelfL_.process(vRearL)));
            const float rIpsiR = rearPinnaBodyR_.process(rearPinnaDipR_.process(rearPinnaShelfR_.process(vRearR)));
            itdRearL_.push(rearShadowLpL_.process(rearShadowL_.process(vRearL)));
            itdRearR_.push(rearShadowLpR_.process(rearShadowR_.process(vRearR)));
            const float rContra = 0.30f * eff;
            const float rNorm = 1.0f / (1.0f + rContra * 0.24f);
            const float binRL = (rIpsiL + rContra * itdRearR_.readLinear(itdRearSamples_)) * rNorm;
            const float binRR = (rIpsiR + rContra * itdRearL_.readLinear(itdRearSamples_)) * rNorm;

            const float vocPinna = centerPinnaNotch_.process(centerPinnaPeak_.process(vocalAnchor));
            const float vocComp = 1.0f + 0.14f * eff;
            const float extVocal = (vocalAnchor + eff * 0.35f * (vocPinna - vocalAnchor)) * vocComp;

            cLOut = extVocal;
            cROut = extVocal;
            sLOut = (binFL + binSL * sideW + binRL * rearW) * stageNorm;
            sROut = (binFR + binSR * sideW + binRR * rearW) * stageNorm;
        };

        auto renderMeasuredBank = [&](MeasuredHrirState& bank, float& cLOut, float& cROut, float& sLOut, float& sROut) {
            float hcL = 0.0f, hcR = 0.0f, hsL = 0.0f, hsR = 0.0f;
            bank.processSources(
                vocalAnchor, vFrontL, vFrontR, vSideL, vSideR, vRearL, vRearR,
                sideW, rearW, hcL, hcR, hsL, hsR
            );
            const float hMixC = clampf(0.18f + eff * 0.48f, 0.0f, 0.68f);
            const float hMixS = clampf(0.24f + eff * 0.56f, 0.0f, 0.80f);
            const float vocComp = bank.isSadieMeasured ? (1.0f + 0.24f * hMixC) : (1.0f + 0.18f * eff);
            const float dC = (bank.centerDelaySamples > 0.5f) ? dryAlignC_.readLinear(bank.centerDelaySamples) : vocalAnchor;
            const float dL = (bank.frontDelayLSamples > 0.5f) ? dryAlignL_.readLinear(bank.frontDelayLSamples)
                           : ((bank.centerDelaySamples > 0.5f) ? dryAlignL_.readLinear(bank.centerDelaySamples) : nonVocL);
            const float dR = (bank.frontDelayRSamples > 0.5f) ? dryAlignR_.readLinear(bank.frontDelayRSamples)
                           : ((bank.centerDelaySamples > 0.5f) ? dryAlignR_.readLinear(bank.centerDelaySamples) : nonVocR);
            cLOut = (dC * (1.0f - hMixC) + hcL * hMixC) * vocComp;
            cROut = (dC * (1.0f - hMixC) + hcR * hMixC) * vocComp;
            sLOut = (dL * (1.0f - hMixS) + hsL * hMixS) * stageNorm;
            sROut = (dR * (1.0f - hMixS) + hsR * hMixS) * stageNorm;
        };

        MeasuredHrirState& curBank = rtHrir_[curHrirBank_];
        if (hrirFade_ >= 1.0f) {
            if (curBank.valid) {
                renderMeasuredBank(curBank, centerBinL, centerBinR, binStageL, binStageR);
            } else {
                renderParametric(centerBinL, centerBinR, binStageL, binStageR);
            }
        } else {
            MeasuredHrirState& prevBank = rtHrir_[prevHrirBank_];
            float oldCL = 0.0f, oldCR = 0.0f, oldSL = 0.0f, oldSR = 0.0f;
            float newCL = 0.0f, newCR = 0.0f, newSL = 0.0f, newSR = 0.0f;
            if (prevBank.valid) renderMeasuredBank(prevBank, oldCL, oldCR, oldSL, oldSR);
            else renderParametric(oldCL, oldCR, oldSL, oldSR);

            if (curBank.valid) renderMeasuredBank(curBank, newCL, newCR, newSL, newSR);
            else if (prevBank.valid) renderParametric(newCL, newCR, newSL, newSR);
            else { newCL = oldCL; newCR = oldCR; newSL = oldSL; newSR = oldSR; }

            hrirFade_ = std::min(1.0f, hrirFade_ + hrirFadeStep_);
            centerBinL = oldCL + hrirFade_ * (newCL - oldCL);
            centerBinR = oldCR + hrirFade_ * (newCR - oldCR);
            binStageL  = oldSL + hrirFade_ * (newSL - oldSL);
            binStageR  = oldSR + hrirFade_ * (newSR - oldSR);
        }

        const float erAlign = curBank.valid
            ? (curBank.frontDelayLSamples > 0.5f ? 0.5f * (curBank.frontDelayLSamples + curBank.frontDelayRSamples) : curBank.centerDelaySamples)
            : 0.0f;
        const float erFeedL = erDampL_.process(erHpL_.process((vFrontL * 0.55f + vSideL * 0.45f) * (1.0f - 0.45f * transRatio)));
        const float erFeedR = erDampR_.process(erHpR_.process((vFrontR * 0.55f + vSideR * 0.45f) * (1.0f - 0.45f * transRatio)));
        erDelayL_.push(erFeedL);
        erDelayR_.push(erFeedR);

        const float flWall = erDelayL_.readLinear(erTaps_[0] + erAlign);
        const float frWall = erDelayR_.readLinear(erTaps_[1] + erAlign);
        const float flWallContra = erShadowL_.process(erDelayL_.readLinear(erTaps_[0] + erAlign + erFrontItd_));
        const float frWallContra = erShadowR_.process(erDelayR_.readLinear(erTaps_[1] + erAlign + erFrontItd_));

        const float rlWall = erRearDampL_.process(erDelayL_.readLinear(erTaps_[2] + erAlign));
        const float rrWall = erRearDampR_.process(erDelayR_.readLinear(erTaps_[3] + erAlign));
        const float rlWallContra = erDelayL_.readLinear(erTaps_[2] + erAlign + erRearItd_) * 0.25f;
        const float rrWallContra = erDelayR_.readLinear(erTaps_[3] + erAlign + erRearItd_) * 0.25f;

        const float erL = 0.34f * flWall + 0.14f * frWallContra - 0.22f * rlWall + 0.12f * rrWallContra;
        const float erR = 0.34f * frWall + 0.14f * flWallContra - 0.22f * rrWall + 0.12f * rlWallContra;

        const float erMix = clampf(eff * 0.10f * slowStereoBal, 0.0f, 0.11f);
        const float erNorm = 1.0f / std::sqrt(1.0f + erMix * erMix);
        const float extStageL = (binStageL + erL * erMix) * erNorm;
        const float extStageR = (binStageR + erR * erMix) * erNorm;

        const float subAlign = curBank.valid
            ? (curBank.frontDelayLSamples > 0.5f ? 0.5f * (curBank.centerDelaySamples + 0.5f * (curBank.frontDelayLSamples + curBank.frontDelayRSamples)) : curBank.centerDelaySamples)
            : 0.0f;
        const float subL = (subAlign > 0.5f) ? subAlignL_.readLinear(subAlign) : (lowMid + lowSide);
        const float subR = (subAlign > 0.5f) ? subAlignR_.readLinear(subAlign) : (lowMid - lowSide);
        const float hpOutL = subL + centerBinL + extStageL;
        const float hpOutR = subR + centerBinR + extStageR;

        outL = hpOutL + spkMix_ * (spkOutL - hpOutL);
        outR = hpOutR + spkMix_ * (spkOutR - hpOutR);
    }

private:
    inline void publishResolvedSlot(const ResolvedHrirBankSlot& slot) {
        const bool isValid = slot.valid;
        const int count = isValid ? slot.dirCount : 0;
        const int srHz = isValid ? slot.sourceSampleRateHz : 0;
        const int taps = isValid ? slot.tapCount : 0;
        const int rxCnt = isValid ? slot.receiverCount : 0;
        const bool hasElev = isValid && slot.hasElevation;
        const bool isSadie = isValid && slot.isSadieMeasured;

        const uint8_t prev = hrirMiddleAndDirty_.exchange(
            static_cast<uint8_t>((hrirWriteIdx_ & 0x03u) | 0x04u),
            std::memory_order_acq_rel
        );
        hrirWriteIdx_ = static_cast<uint8_t>(prev & 0x03u);
        measuredDirCount_.store(count, std::memory_order_release);
        measuredSampleRate_.store(srHz, std::memory_order_release);
        measuredTapCount_.store(taps, std::memory_order_release);
        measuredReceiverCount_.store(rxCnt, std::memory_order_release);
        hasElevationHrir_.store(hasElev, std::memory_order_release);
        isSadieMeasured_.store(isSadie, std::memory_order_release);
        hasMeasuredHrir_.store(isValid, std::memory_order_release);
    }

    float sr_ = 48000.0f;
    std::shared_ptr<const SadieHrirDataset> sadieDataset_;
    HrirCoeffSlot legacySlot_;
    ResolvedHrirBankSlot resolvedSlots_[3];
    uint8_t hrirReadIdx_ = 0;
    uint8_t hrirWriteIdx_ = 1;
    std::atomic<uint8_t> hrirMiddleAndDirty_{2};
    MeasuredHrirState rtHrir_[2];
    int curHrirBank_ = 0;
    int prevHrirBank_ = 0;
    float hrirFade_ = 1.0f;
    float hrirFadeStep_ = 0.0017f;
    std::atomic<bool> hasMeasuredHrir_{false};
    std::atomic<bool> isSadieMeasured_{false};
    std::atomic<int> measuredDirCount_{0};
    std::atomic<int> measuredSampleRate_{0};
    std::atomic<int> measuredTapCount_{0};
    std::atomic<int> measuredReceiverCount_{0};
    std::atomic<size_t> measuredMemoryBytes_{0};
    std::atomic<bool> hasElevationHrir_{false};
    std::atomic<uint64_t> measuredConvolvedBlocks_{0};
    DelayLine subAlignL_, subAlignR_, dryAlignC_, dryAlignL_, dryAlignR_;

    Biquad lowLpL_, lowLpR_;
    Biquad vocalHp_, vocalLp_, vocalSideHp_, vocalSideLp_;
    Biquad centerPinnaPeak_, centerPinnaNotch_, spkVocalFocus_;
    float cohAtk_ = 0.00065f, cohRel_ = 0.00022f;
    float iccSmooth_ = 0.00012f;
    float transFastAtk_ = 0.01f, transFastRel_ = 0.0015f, transSlow_ = 0.00045f;
    float routeSmooth_ = 0.0014f;
    float spkMix_ = -1.0f;
    float midVEnv_ = 0.0f, outBandEnv_ = 0.0f, sideVEnv_ = 0.0f, vocalProbEnv_ = 0.0f;
    float pLL_ = 1e-6f, pRR_ = 1e-6f, pLR_ = 0.0f;
    float transFastEnv_ = 0.0f, transSlowEnv_ = 1e-4f;

    OnePoleHP instDecorHp_;
    Biquad sideApL1_, sideApL2_, sideApR1_, sideApR2_;
    OnePoleHP rearHpL_, rearHpR_;
    Biquad rearApL1_, rearApL2_, rearApR1_, rearApR2_;
    Biquad spkApL1_, spkApL2_, spkApR1_, spkApR2_;
    Biquad spkSideBand_, spkSideAir_;
    DelayLine spkDepthL_, spkDepthR_;
    OnePoleLP spkDepthDampL_, spkDepthDampR_;
    float spkDepthTaps_[4] = {0};

    DelayLine itdFrontL_, itdFrontR_, itdSideL_, itdSideR_, itdRearL_, itdRearR_;
    DelayLine spkMicroL_, spkMicroR_;
    float itdFrontSamples_ = 7.7f, itdSideSamples_ = 19.2f, itdRearSamples_ = 15.8f;
    float spkMicroBuiltIn_ = 7.7f, spkMicroBt_ = 11.5f;

    Biquad frontShadowL_, frontShadowR_, sideShadowL_, sideShadowR_, rearShadowL_, rearShadowR_;
    OnePoleLP frontShadowLpL_, frontShadowLpR_, sideShadowLpL_, sideShadowLpR_, rearShadowLpL_, rearShadowLpR_;

    Biquad frontPinnaPeakL_, frontPinnaPeakR_, frontPinnaNotchL_, frontPinnaNotchR_;
    Biquad sidePinnaPeakL_, sidePinnaPeakR_, sidePinnaDipL_, sidePinnaDipR_;
    Biquad rearPinnaShelfL_, rearPinnaShelfR_, rearPinnaDipL_, rearPinnaDipR_, rearPinnaBodyL_, rearPinnaBodyR_;

    DelayLine rearSepL_, rearSepR_;
    float rearSepLSamples_ = 278.4f, rearSepRSamples_ = 340.8f;
    OnePoleLP rearAirLpL_, rearAirLpR_;

    DelayLine erDelayL_, erDelayR_;
    OnePoleHP erHpL_, erHpR_;
    OnePoleLP erDampL_, erDampR_, erRearDampL_, erRearDampR_, erShadowL_, erShadowR_;
    float erTaps_[4] = {0};
    float erFrontItd_ = 18.2f, erRearItd_ = 24.0f;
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
        loud3dEnvCoeff_ = 1.0f - std::exp(-1.0f / (0.150f * sampleRate_));
        loud3dGainCoeff_ = 1.0f - std::exp(-1.0f / (0.110f * sampleRate_));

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
        hasMeasuredHrir_.store(surround3D_.hasMeasuredHrir(), std::memory_order_release);
    }

    void loadMultiDirectionHrir(
        const float* azimuthsDeg,
        const float* leftIrsFlat,
        const float* rightIrsFlat,
        int dirCount,
        int tapCount
    ) {
        loadSpatialHrirGrid(azimuthsDeg, nullptr, leftIrsFlat, rightIrsFlat, dirCount, tapCount);
    }

    void loadSpatialHrirGrid(
        const float* azimuthsDeg,
        const float* elevationsDeg,
        const float* leftIrsFlat,
        const float* rightIrsFlat,
        int dirCount,
        int tapCount
    ) {
        std::lock_guard<std::mutex> lock(hrirMutex_);
        surround3D_.setSpatialHrirGrid(azimuthsDeg, elevationsDeg, leftIrsFlat, rightIrsFlat, dirCount, tapCount);
        hasMeasuredHrir_.store(surround3D_.hasMeasuredHrir(), std::memory_order_release);
    }

    bool hasMeasuredHrir() const {
        return hasMeasuredHrir_.load(std::memory_order_acquire);
    }

    bool loadSadieBinary(const uint8_t* binaryData, size_t sizeBytes, std::string* errorOut = nullptr) {
        std::lock_guard<std::mutex> lock(hrirMutex_);
        const bool ok = surround3D_.loadSadieBinary(binaryData, sizeBytes, errorOut);
        hasMeasuredHrir_.store(surround3D_.hasMeasuredHrir(), std::memory_order_release);
        return ok;
    }

    bool isSadieMeasuredActive() const {
        return surround3D_.isSadieMeasuredActive();
    }

    int measuredHrirDirectionCount() const {
        return surround3D_.measuredDirectionCount();
    }

    int measuredHrirSampleRateHz() const {
        return surround3D_.measuredSampleRateHz();
    }

    int measuredHrirTapCount() const {
        return surround3D_.measuredTapCount();
    }

    int measuredHrirReceiverCount() const {
        return surround3D_.measuredReceiverCount();
    }

    size_t measuredHrirMemoryBytes() const {
        return surround3D_.measuredMemoryBytes();
    }

    uint64_t measuredHrirConvolvedBlocks() const {
        return surround3D_.measuredConvolvedBlocks();
    }

    bool hasElevationHrir() const {
        return surround3D_.hasElevationHrir();
    }

    int evaluateInterpolatedHrir(float azimuthDeg, float* outL, float* outR, int maxTaps) {
        return surround3D_.evaluateInterpolatedHrir(azimuthDeg, 0.0f, outL, outR, maxTaps);
    }

    int evaluateInterpolatedHrir2D(float azimuthDeg, float elevationDeg, float* outL, float* outR, int maxTaps) {
        return surround3D_.evaluateInterpolatedHrir(azimuthDeg, elevationDeg, outL, outR, maxTaps);
    }

    void renderParametricAngleTest(float x, int sector, float& outL, float& outR) {
        surround3D_.renderParametricAngleTest(x, sector, outL, outR);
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

        const int tgtMode = targetMode_.load(std::memory_order_relaxed);
        if (tgtMode != activeMode_) {
            prevMode_ = activeMode_;
            activeMode_ = tgtMode;
            modeBlend_ = 0.0f;
        }

        const float tgtIntensity = targetIntensity_.load(std::memory_order_relaxed);
        const float tgtBass = targetBass_.load(std::memory_order_relaxed);
        const int routeProfile = targetRouteProfile_.load(std::memory_order_relaxed);

        // Wait-free per-block HRIR coefficient sync (1 relaxed load when unchanged, 0 locks, 0 allocs)
        surround3D_.syncPendingHrir();
        if (activeMode_ == kModeSurround3D && wantEnabled && routeProfile != kRouteBuiltInSpeaker && routeProfile != kRouteBluetoothSpeaker) {
            surround3D_.noteMeasuredBlockIfActive();
        }

        const float nextBass = curBass_ + (tgtBass - curBass_) * std::min(1.0f, smoothCoeff_ * frameCount);
        updateRouteAndBassFilters(nextBass, routeProfile, activeMode_);

        const float s = smoothCoeff_;
        const bool isMono = (inputChannels == 1);
        const float ceiling = (routeProfile == kRouteBluetoothHeadphones) ? 0.920f
                            : ((routeProfile == kRouteUnknownSystem) ? 0.944f : 0.966f);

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
            const bool is3dHp = (activeMode_ == kModeSurround3D && routeProfile != kRouteBuiltInSpeaker && routeProfile != kRouteBluetoothSpeaker);
            const float envC = is3dHp ? loud3dEnvCoeff_ : loudEnvCoeff_;
            const float gainC = is3dHp ? loud3dGainCoeff_ : loudGainCoeff_;
            dryPowerEnv_ += envC * (refPow - dryPowerEnv_);
            wetPowerEnv_ += envC * (wetPow - wetPowerEnv_);
            if (dryPowerEnv_ > 1e-6f && wetPowerEnv_ > 1e-6f) {
                const float ratio = std::sqrt(dryPowerEnv_ / wetPowerEnv_);
                const float loClamp = is3dHp ? 0.80f : ((activeMode_ == kModeSurround3D) ? 0.65f : 0.78f);
                const float hiClamp = is3dHp ? 1.18f : ((activeMode_ == kModeSurround3D) ? 1.28f : 1.12f);
                const float targetMatch = clampf(ratio, loClamp, hiClamp);
                loudnessMatchGain_ += gainC * (targetMatch - loudnessMatchGain_);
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

    // V3.1 Float32 Pipeline: converts PCM16 input directly into Float32 internal DSP & Float32 output
    // with ZERO intermediate 16-bit re-quantization and ZERO heap allocations.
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

    // V3.1 Float32 Pipeline Fallback: processes Float32 input natively and quantizes once at output to PCM16.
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
    float loud3dEnvCoeff_ = 0.00014f;
    float loud3dGainCoeff_ = 0.00019f;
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
