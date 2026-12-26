// Independent Spatial Audio DSP engine (V24).
//
// Portable C++17 real-time DSP core, no Android/NDK dependencies so it can also be
// compiled for the host and exercised by spatial_dsp_selftest.cpp.
//
// Signal chain (all float, per frame, stereo internal format):
//   1. Mono -> pseudo-stereo decorrelation (mono sources only)
//   2. Crossfeed (delayed, head-shadow filtered opposite channel)
//   3. Mid/Side stereo widening with bass-protected side high-pass
//   4. Bass management (low-passed mid bass reinforcement)
//   5. Virtual surround / depth (early reflection ambience network)
//   6. HRTF 3D spatialisation (Woodworth ITD + head-shadow ILD, two virtual sources)
//   7. Soft-knee limiter + click-free enable/disable and parameter smoothing
//
// The engine never resamples: it runs at the source sample rate reported by configure().

#pragma once

#include <atomic>
#include <cstdint>
#include <vector>

namespace offline_spatial {

// Normalised user parameters (all 0..1 unless noted).
struct SpatialParams {
    bool enabled = false;
    float intensity = 0.50f;      // master spatial (HRTF) amount
    float stereoWidth = 0.50f;    // 0.5 = neutral, 0 = narrow, 1 = maximum widening
    float surroundDepth = 0.30f;  // virtual surround / depth ambience amount
    float bassEnhance = 0.20f;    // low frequency reinforcement
    float crossfeed = 0.25f;      // headphone crossfeed amount
    float azimuthDeg = 0.0f;      // dynamic spatial positioning, -90..+90 degrees
};

class SpatialDsp {
public:
    SpatialDsp();

    // Must be called before process(). Reallocates delay lines for the sample rate.
    void configure(int sampleRate, int inputChannels);

    // Thread-safe: may be called from the UI thread while process() runs on the audio thread.
    void setParams(const SpatialParams &p);
    SpatialParams params() const;

    // Processes `frames` interleaved frames from `in` (inputChannels per frame) into
    // interleaved stereo `out` (2 floats per frame, 2 * frames floats required).
    // Returns false when the engine is fully bypassed (out is NOT written).
    bool process(const float *in, float *out, int frames);

    // Clears delay lines / filter memory (used on seek / flush). Parameters are kept.
    void reset();

    bool isBypassed() const;
    int latencySamples() const;
    int sampleRate() const { return sampleRate_; }
    int inputChannels() const { return inputChannels_; }

private:
    struct Biquad {
        float b0 = 1.f, b1 = 0.f, b2 = 0.f, a1 = 0.f, a2 = 0.f;
        float z1 = 0.f, z2 = 0.f;
        inline float process(float x) {
            float y = b0 * x + z1;
            z1 = b1 * x - a1 * y + z2;
            z2 = b2 * x - a2 * y;
            return y;
        }
        void reset() { z1 = 0.f; z2 = 0.f; }
    };

    struct OnePole {
        float a = 0.f;   // smoothing coefficient
        float z = 0.f;
        inline float process(float x) {
            z += a * (x - z);
            return z;
        }
        void reset() { z = 0.f; }
    };

    struct DelayLine {
        std::vector<float> buf;
        int mask = 0;
        int writeIdx = 0;
        void init(int pow2Size) {
            buf.assign(static_cast<size_t>(pow2Size), 0.f);
            mask = pow2Size - 1;
            writeIdx = 0;
        }
        inline void write(float x) {
            buf[static_cast<size_t>(writeIdx)] = x;
            writeIdx = (writeIdx + 1) & mask;
        }
        // Sample written `delay` frames ago (delay >= 0).
        inline float readInt(int delay) const {
            return buf[static_cast<size_t>((writeIdx - delay) & mask)];
        }
        // Fractional read via linear interpolation.
        inline float readFrac(float delay) const {
            if (delay <= 0.f) return buf[static_cast<size_t>((writeIdx - 1) & mask)];
            int d = static_cast<int>(delay);
            float f = delay - static_cast<float>(d);
            float a = readInt(d);
            float b = readInt(d + 1);
            return a + (b - a) * f;
        }
        void clear() {
            for (size_t i = 0; i < buf.size(); ++i) buf[i] = 0.f;
            writeIdx = 0;
        }
    };

    struct Allpass {
        std::vector<float> buf;
        int mask = 0;
        int writeIdx = 0;
        float g = 0.5f;
        void init(int pow2Size, float gain) {
            buf.assign(static_cast<size_t>(pow2Size), 0.f);
            mask = pow2Size - 1;
            writeIdx = 0;
            g = gain;
        }
        inline float process(float x) {
            float delayed = buf[static_cast<size_t>(writeIdx)];
            float y = -g * x + delayed;
            buf[static_cast<size_t>(writeIdx)] = x + g * y;
            writeIdx = (writeIdx + 1) & mask;
            return y;
        }
        void clear() {
            for (size_t i = 0; i < buf.size(); ++i) buf[i] = 0.f;
            writeIdx = 0;
        }
    };

    static int nextPow2(int v);

    // Parameter target atomics (lock free UI -> audio thread hand-off).
    // NOTE: std::atomic default construction does NOT initialize the value in C++17,
    // every member must carry an explicit initializer.
    std::atomic<bool> tEnabled_{false};
    std::atomic<float> tIntensity_{0.5f};
    std::atomic<float> tWidth_{0.5f};
    std::atomic<float> tDepth_{0.3f};
    std::atomic<float> tBass_{0.2f};
    std::atomic<float> tCross_{0.25f};
    std::atomic<float> tAzimuth_{0.0f};

    // Configuration.
    int sampleRate_ = 48000;
    int inputChannels_ = 2;
    bool configured_ = false;
    int subBlockFrames_ = 128;

    // Smoothed (audio-thread only) parameter values.
    float cIntensity_ = 0.f;
    float cWidth_ = 0.5f;
    float cDepth_ = 0.f;
    float cBass_ = 0.f;
    float cCross_ = 0.f;
    float cAzimuth_ = 0.f;
    float cEnable_ = 0.f;          // 0 = dry, 1 = fully wet
    bool bypassed_ = true;

    float paramSmooth_ = 0.f;      // one-pole coefficient for parameter smoothing
    float enableSmooth_ = 0.f;     // one-pole coefficient for enable/disable ramp

    // Fixed coefficients (computed in configure()).
    float cfLpAlpha_ = 0.f;        // crossfeed head-shadow low-pass
    int cfDelaySamples_ = 0;       // crossfeed inter-aural delay (~0.25 ms)
    int surDelay1_ = 0, surDelay2_ = 0, surDelay3_ = 0; // early reflection taps

    // Crossfeed.
    DelayLine cfDelayL_, cfDelayR_;
    OnePole cfLpL_, cfLpR_;

    // Stereo widening / bass.
    Biquad sideHp_;
    Biquad bassLp_;

    // Surround ambience.
    DelayLine surL_, surR_;

    // HRTF.
    DelayLine itdL_, itdR_;        // per source channel delay line
    OnePole hrtfLpL_, hrtfLpR_;    // contralateral head-shadow low-pass

    // Mono -> pseudo stereo decorrelation.
    Allpass decorrA_, decorrB_;

    // Per-sub-block derived values (computed in updateDerived()).
    float cfGain_ = 0.f;
    float widthFactor_ = 1.f;
    float bassGain_ = 0.f;
    float depthGain_ = 0.f;
    float hrtfWet_ = 0.f;
    float monoAmount_ = 0.f;
    bool widthActive_ = false;
    float itdSamplesL_ = 0.f, itdSamplesR_ = 0.f; // ITD (in samples) for each virtual source
    float monoItdSamples_ = 0.f;                   // ITD for the single mono source
    float monoContraGain_ = 1.f, monoContraAlpha_ = 1.f;
    float contraGainL_ = 1.f, contraGainR_ = 1.f; // contralateral gain for each source
    float contraAlphaL_ = 1.f, contraAlphaR_ = 1.f; // contralateral LP alpha
    float normL_ = 1.f, normR_ = 1.f;

    void updateDerived();
};

// Engine revision reported by the JNI layer / selftest.
const char *engineVersion();

} // namespace offline_spatial
