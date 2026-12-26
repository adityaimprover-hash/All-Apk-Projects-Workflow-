#pragma once

#include <algorithm>
#include <atomic>
#include <cmath>
#include <cstdint>
#include <cstring>

namespace music_spatial {

/**
 * HRIR Provenance Classification (strictly enforced — synthetic test HRIRs are NEVER labeled measured).
 */
constexpr int kHrirProvenanceNone      = 0;
constexpr int kHrirProvenanceMeasured  = 1; // Verified licensed measured HRTF/SOFA dataset (e.g., SADIE II, MIT KEMAR)
constexpr int kHrirProvenanceSynthetic = 2; // Controlled synthetic acoustic HRIR (unit tests / diagnostics ONLY)

/**
 * Standard 7-Position Virtual Speaker Layout for Stereo-to-Binaural Rendering:
 *   0: Center         (azi   0 deg, ele   0 deg)
 *   1: Front Left     (azi +30 deg, ele   0 deg)
 *   2: Front Right    (azi -30 deg, ele   0 deg)
 *   3: Surround Left  (azi+110 deg, ele   0 deg)
 *   4: Surround Right (azi-110 deg, ele   0 deg)
 *   5: Height Left    (azi +45 deg, ele +35 deg)
 *   6: Height Right   (azi -45 deg, ele +35 deg)
 */
constexpr int kBinauralNumPositions = 7;
constexpr int kPosCenter        = 0;
constexpr int kPosFrontLeft     = 1;
constexpr int kPosFrontRight    = 2;
constexpr int kPosSurroundLeft  = 3;
constexpr int kPosSurroundRight = 4;
constexpr int kPosHeightLeft    = 5;
constexpr int kPosHeightRight   = 6;

/**
 * Compact, zero-allocation Radix-2 Cooley-Tukey Complex FFT (N = 128).
 */
class Radix2Fft128 {
public:
    static constexpr int kN = 128;
    static constexpr int kLog2N = 7;
    static constexpr int kHalfBins = kN / 2 + 1; // 65 non-redundant complex bins for real inputs

    Radix2Fft128() {
        constexpr float kTwoPiF = 6.28318530717958647692f;
        for (int i = 0; i < kN; ++i) {
            int rev = 0;
            int x = i;
            for (int b = 0; b < kLog2N; ++b) {
                rev = (rev << 1) | (x & 1);
                x >>= 1;
            }
            bitRev_[i] = rev;
        }
        for (int i = 0; i < kN / 2; ++i) {
            const float angle = -kTwoPiF * static_cast<float>(i) / static_cast<float>(kN);
            twCos_[i] = std::cos(angle);
            twSin_[i] = std::sin(angle);
        }
    }

    inline void forwardReal(const float inReal[kN], float outRe[kN], float outIm[kN]) const {
        for (int i = 0; i < kN; ++i) {
            outRe[i] = inReal[bitRev_[i]];
            outIm[i] = 0.0f;
        }
        transformInPlace(outRe, outIm, false);
    }

    inline void inverseToReal(const float inRe[kN], const float inIm[kN], float outReal[kN]) const {
        float re[kN];
        float im[kN];
        for (int i = 0; i < kN; ++i) {
            const int r = bitRev_[i];
            re[i] = inRe[r];
            im[i] = inIm[r];
        }
        transformInPlace(re, im, true);
        constexpr float kInvN = 1.0f / static_cast<float>(kN);
        for (int i = 0; i < kN; ++i) {
            outReal[i] = re[i] * kInvN;
        }
    }

private:
    inline void transformInPlace(float re[kN], float im[kN], bool inverse) const {
        const float sinSign = inverse ? -1.0f : 1.0f;
        for (int len = 2; len <= kN; len <<= 1) {
            const int half = len >> 1;
            const int step = kN / len;
            for (int i = 0; i < kN; i += len) {
                for (int j = 0; j < half; ++j) {
                    const int twIdx = j * step;
                    const float wr = twCos_[twIdx];
                    const float wi = twSin_[twIdx] * sinSign;
                    const int u = i + j;
                    const int v = u + half;
                    const float tr = wr * re[v] - wi * im[v];
                    const float ti = wr * im[v] + wi * re[v];
                    re[v] = re[u] - tr;
                    im[v] = im[u] - ti;
                    re[u] += tr;
                    im[u] += ti;
                }
            }
        }
    }

    int bitRev_[kN] = {0};
    float twCos_[kN / 2] = {0};
    float twSin_[kN / 2] = {0};
};

/**
 * Lock-Free, Zero-Allocation 7-Position Uniformly Partitioned Overlap-Save (UPOLS) FFT Binaural Renderer.
 *
 * - Block size B = 64 samples (1.33 ms @ 48 kHz / 1.45 ms @ 44.1 kHz algorithmic latency)
 * - FFT size N = 128 (50% overlap-save)
 * - Partitions P = 4 => 256 taps per HRIR (5.33 ms @ 48 kHz / 5.80 ms @ 44.1 kHz)
 * - 14 independent ear filters (7 positions x separate Left-ear & Right-ear HRIRs)
 * - Shared output-bus accumulation: only 7 forward FFTs + 2 inverse FFTs per 64 frames!
 * - Double-buffered atomic slot swap: ZERO mutex locks or allocations on the real-time audio thread!
 */
class BinauralUpolsRenderer {
public:
    static constexpr int kBlockSize   = 64;
    static constexpr int kFftSize     = 128;
    static constexpr int kPartitions  = 4;
    static constexpr int kMaxTaps     = kBlockSize * kPartitions; // 256 taps
    static constexpr int kBins        = kFftSize / 2 + 1;         // 65 bins

    struct FilterBankSlot {
        int activePositions = 0;
        int activePartitions = 0;
        int tapCount = 0;
        int provenance = kHrirProvenanceNone;
        // [pos][partition][bin] for Left-ear and Right-ear HRIR spectra
        float hLRe[kBinauralNumPositions][kPartitions][kBins];
        float hLIm[kBinauralNumPositions][kPartitions][kBins];
        float hRRe[kBinauralNumPositions][kPartitions][kBins];
        float hRIm[kBinauralNumPositions][kPartitions][kBins];

        void clear() {
            activePositions = 0;
            activePartitions = 0;
            tapCount = 0;
            provenance = kHrirProvenanceNone;
            std::memset(hLRe, 0, sizeof(hLRe));
            std::memset(hLIm, 0, sizeof(hLIm));
            std::memset(hRRe, 0, sizeof(hRRe));
            std::memset(hRIm, 0, sizeof(hRIm));
        }
    };

    BinauralUpolsRenderer() {
        slots_[0].clear();
        slots_[1].clear();
        resetState();
    }

    void resetState() {
        std::memset(prevBlock_, 0, sizeof(prevBlock_));
        std::memset(inAccum_, 0, sizeof(inAccum_));
        std::memset(fdlRe_, 0, sizeof(fdlRe_));
        std::memset(fdlIm_, 0, sizeof(fdlIm_));
        std::memset(outFifoL_, 0, sizeof(outFifoL_));
        std::memset(outFifoR_, 0, sizeof(outFifoR_));
        accumIdx_ = 0;
        fdlHead_ = 0;
    }

    /**
     * Loads a multi-position HRIR bank into the inactive double-buffer slot and atomically publishes it.
     * Safe to call from a non-audio thread while audio is streaming (audio thread is strictly wait-free).
     *
     * leftTapsFlat / rightTapsFlat layout: [position * tapCount + tapIndex], length = positionCount * tapCount.
     */
    bool loadBank(
        int positionCount,
        int tapCount,
        int provenance,
        const float* leftTapsFlat,
        const float* rightTapsFlat
    ) {
        const int curIdx = activeSlotIdx_.load(std::memory_order_acquire);
        const int nextIdx = 1 - curIdx;
        FilterBankSlot& slot = slots_[nextIdx];
        slot.clear();

        if (!leftTapsFlat || !rightTapsFlat || positionCount <= 0 || tapCount < 16 ||
            provenance == kHrirProvenanceNone) {
            activeSlotIdx_.store(nextIdx, std::memory_order_release);
            loaded_.store(false, std::memory_order_release);
            provenance_.store(kHrirProvenanceNone, std::memory_order_release);
            return false;
        }

        const int clampedPos = std::min(positionCount, kBinauralNumPositions);
        const int clampedTaps = std::min(tapCount, kMaxTaps);
        const int numParts = (clampedTaps + kBlockSize - 1) / kBlockSize;

        float timeBuf[kFftSize];
        float specRe[kFftSize];
        float specIm[kFftSize];

        for (int pos = 0; pos < clampedPos; ++pos) {
            const float* irL = leftTapsFlat + static_cast<size_t>(pos) * static_cast<size_t>(tapCount);
            const float* irR = rightTapsFlat + static_cast<size_t>(pos) * static_cast<size_t>(tapCount);

            for (int p = 0; p < numParts; ++p) {
                const int offset = p * kBlockSize;
                const int copyLen = std::min(kBlockSize, clampedTaps - offset);

                // Left-ear HRIR partition (zero-padded from kBlockSize to kFftSize)
                std::memset(timeBuf, 0, sizeof(timeBuf));
                for (int k = 0; k < copyLen; ++k) {
                    const float v = irL[offset + k];
                    timeBuf[k] = std::isfinite(v) ? v : 0.0f;
                }
                fft_.forwardReal(timeBuf, specRe, specIm);
                std::memcpy(slot.hLRe[pos][p], specRe, kBins * sizeof(float));
                std::memcpy(slot.hLIm[pos][p], specIm, kBins * sizeof(float));

                // Right-ear HRIR partition
                std::memset(timeBuf, 0, sizeof(timeBuf));
                for (int k = 0; k < copyLen; ++k) {
                    const float v = irR[offset + k];
                    timeBuf[k] = std::isfinite(v) ? v : 0.0f;
                }
                fft_.forwardReal(timeBuf, specRe, specIm);
                std::memcpy(slot.hRRe[pos][p], specRe, kBins * sizeof(float));
                std::memcpy(slot.hRIm[pos][p], specIm, kBins * sizeof(float));
            }
        }

        slot.activePositions = clampedPos;
        slot.activePartitions = numParts;
        slot.tapCount = clampedTaps;
        slot.provenance = provenance;

        activeSlotIdx_.store(nextIdx, std::memory_order_release);
        provenance_.store(provenance, std::memory_order_release);
        loaded_.store(true, std::memory_order_release);
        return true;
    }

    void clearBank() {
        loadBank(0, 0, kHrirProvenanceNone, nullptr, nullptr);
    }

    inline bool isLoaded() const {
        return loaded_.load(std::memory_order_acquire);
    }

    inline int provenance() const {
        return provenance_.load(std::memory_order_acquire);
    }

    inline int activePositions() const {
        if (!isLoaded()) return 0;
        return slots_[activeSlotIdx_.load(std::memory_order_acquire)].activePositions;
    }

    inline int tapCount() const {
        if (!isLoaded()) return 0;
        return slots_[activeSlotIdx_.load(std::memory_order_acquire)].tapCount;
    }

    /**
     * Push one frame of the 7 virtual speaker stems and retrieve one stereo binaural sample
     * (constant 64-sample UPOLS block latency, zero heap allocations, strictly wait-free).
     */
    inline void processFrame(const float stems[kBinauralNumPositions], float& outL, float& outR) {
        outL = outFifoL_[accumIdx_];
        outR = outFifoR_[accumIdx_];

        for (int pos = 0; pos < kBinauralNumPositions; ++pos) {
            inAccum_[pos][accumIdx_] = stems[pos];
        }

        ++accumIdx_;
        if (accumIdx_ >= kBlockSize) {
            processBlockUpols();
            accumIdx_ = 0;
        }
    }

private:
    inline void processBlockUpols() {
        const FilterBankSlot& slot = slots_[activeSlotIdx_.load(std::memory_order_acquire)];
        const int numPos = slot.activePositions;
        const int numParts = slot.activePartitions;

        if (numPos <= 0 || numParts <= 0) {
            std::memset(outFifoL_, 0, sizeof(outFifoL_));
            std::memset(outFifoR_, 0, sizeof(outFifoR_));
            return;
        }

        float yLRe[kFftSize] = {0};
        float yLIm[kFftSize] = {0};
        float yRRe[kFftSize] = {0};
        float yRIm[kFftSize] = {0};

        float timeBuf[kFftSize];
        float specRe[kFftSize];
        float specIm[kFftSize];

        // 1. Forward FFT for each active virtual speaker stem -> push into FDL -> accumulate into L & R buses
        for (int pos = 0; pos < numPos; ++pos) {
            // Overlap-save input frame: [previous 64 samples | current 64 samples]
            std::memcpy(timeBuf, prevBlock_[pos], kBlockSize * sizeof(float));
            std::memcpy(timeBuf + kBlockSize, inAccum_[pos], kBlockSize * sizeof(float));
            std::memcpy(prevBlock_[pos], inAccum_[pos], kBlockSize * sizeof(float));

            fft_.forwardReal(timeBuf, specRe, specIm);
            std::memcpy(fdlRe_[pos][fdlHead_], specRe, kBins * sizeof(float));
            std::memcpy(fdlIm_[pos][fdlHead_], specIm, kBins * sizeof(float));

            for (int p = 0; p < numParts; ++p) {
                const int fdlSlot = (fdlHead_ - p) & (kPartitions - 1);
                const float* xRe = fdlRe_[pos][fdlSlot];
                const float* xIm = fdlIm_[pos][fdlSlot];
                const float* hLRe = slot.hLRe[pos][p];
                const float* hLIm = slot.hLIm[pos][p];
                const float* hRRe = slot.hRRe[pos][p];
                const float* hRIm = slot.hRIm[pos][p];

                for (int b = 0; b < kBins; ++b) {
                    const float xr = xRe[b];
                    const float xi = xIm[b];
                    yLRe[b] += xr * hLRe[b] - xi * hLIm[b];
                    yLIm[b] += xr * hLIm[b] + xi * hLRe[b];
                    yRRe[b] += xr * hRRe[b] - xi * hRIm[b];
                    yRIm[b] += xr * hRIm[b] + xi * hRRe[b];
                }
            }
        }

        fdlHead_ = (fdlHead_ + 1) & (kPartitions - 1);

        // 2. Reconstruct Hermitian conjugate symmetry for bins [65..127]
        for (int b = 1; b < kFftSize / 2; ++b) {
            const int conjIdx = kFftSize - b;
            yLRe[conjIdx] = yLRe[b];
            yLIm[conjIdx] = -yLIm[b];
            yRRe[conjIdx] = yRRe[b];
            yRIm[conjIdx] = -yRIm[b];
        }

        // 3. Only TWO inverse FFTs (Left ear & Right ear) and save valid overlap-save tail [64..127]
        float timeOutL[kFftSize];
        float timeOutR[kFftSize];
        fft_.inverseToReal(yLRe, yLIm, timeOutL);
        fft_.inverseToReal(yRRe, yRIm, timeOutR);

        for (int i = 0; i < kBlockSize; ++i) {
            const float l = timeOutL[kBlockSize + i];
            const float r = timeOutR[kBlockSize + i];
            outFifoL_[i] = std::isfinite(l) ? l : 0.0f;
            outFifoR_[i] = std::isfinite(r) ? r : 0.0f;
        }
    }

    Radix2Fft128 fft_;
    FilterBankSlot slots_[2];
    std::atomic<int> activeSlotIdx_{0};
    std::atomic<bool> loaded_{false};
    std::atomic<int> provenance_{kHrirProvenanceNone};

    float prevBlock_[kBinauralNumPositions][kBlockSize] = {{0}};
    float inAccum_[kBinauralNumPositions][kBlockSize] = {{0}};
    float fdlRe_[kBinauralNumPositions][kPartitions][kBins] = {{{0}}};
    float fdlIm_[kBinauralNumPositions][kPartitions][kBins] = {{{0}}};
    float outFifoL_[kBlockSize] = {0};
    float outFifoR_[kBlockSize] = {0};
    int accumIdx_ = 0;
    int fdlHead_ = 0;
};

} // namespace music_spatial
