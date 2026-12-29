#ifndef OFFLINE_MUSIC_SADIE_HRIR_DATASET_H
#define OFFLINE_MUSIC_SADIE_HRIR_DATASET_H

#include <algorithm>
#include <cmath>
#include <cstdint>
#include <cstring>
#include <memory>
#include <mutex>
#include <string>
#include <vector>

namespace music_spatial {

// Zero-dependency IEEE 802.3 CRC32 + FIPS-180-4 SHA-256 verification for SDHR v1 measured HRIR binaries.
namespace sadie_crypto {

inline uint32_t computeCrc32(const uint8_t* data, size_t len) {
    uint32_t crc = 0xFFFFFFFFu;
    for (size_t i = 0; i < len; ++i) {
        crc ^= static_cast<uint32_t>(data[i]);
        for (int b = 0; b < 8; ++b) {
            const uint32_t mask = -(crc & 1u);
            crc = (crc >> 1) ^ (0xEDB88320u & mask);
        }
    }
    return ~crc;
}

inline uint32_t rotr32(uint32_t x, uint32_t n) {
    return (x >> n) | (x << (32u - n));
}

inline void sha256Transform(uint32_t state[8], const uint8_t block[64]) {
    static constexpr uint32_t k[64] = {
        0x428a2f98u, 0x71374491u, 0xb5c0fbcfu, 0xe9b5dba5u, 0x3956c25bu, 0x59f111f1u, 0x923f82a4u, 0xab1c5ed5u,
        0xd807aa98u, 0x12835b01u, 0x243185beu, 0x550c7dc3u, 0x72be5d74u, 0x80deb1feu, 0x9bdc06a7u, 0xc19bf174u,
        0xe49b69c1u, 0xefbe4786u, 0x0fc19dc6u, 0x240ca1ccu, 0x2de92c6fu, 0x4a7484aau, 0x5cb0a9dcu, 0x76f988dau,
        0x983e5152u, 0xa831c66du, 0xb00327c8u, 0xbf597fc7u, 0xc6e00bf3u, 0xd5a79147u, 0x06ca6351u, 0x14292967u,
        0x27b70a85u, 0x2e1b2138u, 0x4d2c6dfcu, 0x53380d13u, 0x650a7354u, 0x766a0abbu, 0x81c2c92eu, 0x92722c85u,
        0xa2bfe8a1u, 0xa81a664bu, 0xc24b8b70u, 0xc76c51a3u, 0xd192e819u, 0xd6990624u, 0xf40e3585u, 0x106aa070u,
        0x19a4c116u, 0x1e376c08u, 0x2748774cu, 0x34b0bcb5u, 0x391c0cb3u, 0x4ed8aa4au, 0x5b9cca4fu, 0x682e6ff3u,
        0x748f82eeu, 0x78a5636fu, 0x84c87814u, 0x8cc70208u, 0x90befffau, 0xa4506cebu, 0xbef9a3f7u, 0xc67178f2u
    };
    uint32_t w[64];
    for (int i = 0; i < 16; ++i) {
        w[i] = (static_cast<uint32_t>(block[i * 4]) << 24) |
               (static_cast<uint32_t>(block[i * 4 + 1]) << 16) |
               (static_cast<uint32_t>(block[i * 4 + 2]) << 8) |
               (static_cast<uint32_t>(block[i * 4 + 3]));
    }
    for (int i = 16; i < 64; ++i) {
        const uint32_t s0 = rotr32(w[i - 15], 7) ^ rotr32(w[i - 15], 18) ^ (w[i - 15] >> 3);
        const uint32_t s1 = rotr32(w[i - 2], 17) ^ rotr32(w[i - 2], 19) ^ (w[i - 2] >> 10);
        w[i] = w[i - 16] + s0 + w[i - 7] + s1;
    }
    uint32_t a = state[0], b = state[1], c = state[2], d = state[3];
    uint32_t e = state[4], f = state[5], g = state[6], h = state[7];
    for (int i = 0; i < 64; ++i) {
        const uint32_t S1 = rotr32(e, 6) ^ rotr32(e, 11) ^ rotr32(e, 25);
        const uint32_t ch = (e & f) ^ ((~e) & g);
        const uint32_t t1 = h + S1 + ch + k[i] + w[i];
        const uint32_t S0 = rotr32(a, 2) ^ rotr32(a, 13) ^ rotr32(a, 22);
        const uint32_t maj = (a & b) ^ (a & c) ^ (b & c);
        const uint32_t t2 = S0 + maj;
        h = g; g = f; f = e; e = d + t1;
        d = c; c = b; b = a; a = t1 + t2;
    }
    state[0] += a; state[1] += b; state[2] += c; state[3] += d;
    state[4] += e; state[5] += f; state[6] += g; state[7] += h;
}

inline void computeSha256(const uint8_t* data, size_t len, uint8_t outDigest[32]) {
    uint32_t state[8] = {
        0x6a09e667u, 0xbb67ae85u, 0x3c6ef372u, 0xa54ff53au,
        0x510e527fu, 0x9b05688cu, 0x1f83d9abu, 0x5be0cd19u
    };
    size_t offset = 0;
    while (offset + 64 <= len) {
        sha256Transform(state, data + offset);
        offset += 64;
    }
    uint8_t tail[128] = {0};
    const size_t rem = len - offset;
    if (rem > 0) std::memcpy(tail, data + offset, rem);
    tail[rem] = 0x80u;
    const size_t padBlocks = (rem < 56) ? 1 : 2;
    const uint64_t bitLen = static_cast<uint64_t>(len) * 8ULL;
    const size_t lenPos = padBlocks * 64 - 8;
    for (int i = 0; i < 8; ++i) {
        tail[lenPos + i] = static_cast<uint8_t>((bitLen >> (56 - 8 * i)) & 0xFFu);
    }
    sha256Transform(state, tail);
    if (padBlocks == 2) sha256Transform(state, tail + 64);

    for (int i = 0; i < 8; ++i) {
        outDigest[i * 4 + 0] = static_cast<uint8_t>((state[i] >> 24) & 0xFFu);
        outDigest[i * 4 + 1] = static_cast<uint8_t>((state[i] >> 16) & 0xFFu);
        outDigest[i * 4 + 2] = static_cast<uint8_t>((state[i] >> 8) & 0xFFu);
        outDigest[i * 4 + 3] = static_cast<uint8_t>(state[i] & 0xFFu);
    }
}

} // namespace sadie_crypto

// Immutable full-grid measured HRIR dataset (e.g., SADIE II D1 KU100: 8,802 positions x 2 receivers x 256 taps @ 48 kHz).
// Loaded ONCE off the RT audio thread, validated via CRC32 + SHA-256, and retained in shared memory.
class SadieHrirDataset {
public:
    static constexpr uint32_t kFormatVersion = 1;
    static constexpr size_t kHeaderBytes = 64;
    static constexpr int kMaxSupportedTaps = 256;

    uint32_t measurementCount = 0;
    uint32_t receiverCount = 0;
    uint32_t tapCount = 0;
    uint32_t sampleRateHz = 0;
    uint32_t flags = 0;
    uint32_t payloadCrc32 = 0;
    uint8_t payloadSha256[32] = {0};
    bool hasElevation = false;
    float centerGroupDelaySamples = 0.0f;

    std::vector<float> azimuthDeg;    // [M] AES69 SOFA [0..360) deg: 0=front, +90=left, 270=right
    std::vector<float> elevationDeg;  // [M] [-90..+90] deg: 0=ear-level, +90=up
    std::vector<float> radiusMeters;  // [M]
    std::vector<float> ux, uy, uz;    // [M] unit sphere: +X=front, +Y=left, +Z=up
    std::vector<float> onsetL, onsetR;// [M] acoustic peak sample index for ITD-aligned interpolation
    std::vector<float> irInterleaved; // [M * 2 * tapCount]: for each m, left[0..N-1], right[0..N-1]

    size_t memoryUsageBytes() const {
        return sizeof(*this) +
               (azimuthDeg.size() + elevationDeg.size() + radiusMeters.size() +
                ux.size() + uy.size() + uz.size() + onsetL.size() + onsetR.size() +
                irInterleaved.size()) * sizeof(float);
    }

    static inline float readU32LeF(const uint8_t* p) {
        float v = 0.0f;
        std::memcpy(&v, p, sizeof(float));
        return v;
    }

    static inline uint32_t readU32Le(const uint8_t* p) {
        return static_cast<uint32_t>(p[0]) |
               (static_cast<uint32_t>(p[1]) << 8) |
               (static_cast<uint32_t>(p[2]) << 16) |
               (static_cast<uint32_t>(p[3]) << 24);
    }

    static inline void sofaToUnitSphere(float azDeg, float elDeg, float& outX, float& outY, float& outZ) {
        constexpr float kDegToRad = 3.14159265358979323846f / 180.0f;
        const float azR = azDeg * kDegToRad;
        const float elR = elDeg * kDegToRad;
        const float cEl = std::cos(elR);
        outX = cEl * std::cos(azR); // +X = front (az = 0)
        outY = cEl * std::sin(azR); // +Y = left  (az = +90)
        outZ = std::sin(elR);       // +Z = up    (el = +90)
    }

    static inline float detectPeakSample(const float* ir, uint32_t count) {
        float pk = 0.0f;
        uint32_t pkIdx = 0;
        for (uint32_t i = 0; i < count; ++i) {
            const float a = std::fabs(ir[i]);
            if (a > pk) { pk = a; pkIdx = i; }
        }
        return static_cast<float>(pkIdx);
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

    static std::shared_ptr<const SadieHrirDataset> loadAndValidate(
        const uint8_t* data,
        size_t sizeBytes,
        std::string* errorOut = nullptr
    ) {
        auto fail = [&](const char* msg) -> std::shared_ptr<const SadieHrirDataset> {
            if (errorOut) *errorOut = msg;
            return nullptr;
        };

        if (!data || sizeBytes < kHeaderBytes) {
            return fail("SADIE binary too small (< 64-byte SDHR header)");
        }
        if (data[0] != 'S' || data[1] != 'D' || data[2] != 'H' || data[3] != 'R') {
            return fail("Invalid SADIE binary magic (expected SDHR)");
        }
        const uint32_t ver = readU32Le(data + 4);
        const uint32_t flg = readU32Le(data + 8);
        const uint32_t mCnt = readU32Le(data + 12);
        const uint32_t rCnt = readU32Le(data + 16);
        const uint32_t nTaps = readU32Le(data + 20);
        const uint32_t srHz = readU32Le(data + 24);
        const uint32_t hdrCrc = readU32Le(data + 28);
        const uint8_t* hdrSha = data + 32;

        if (ver != kFormatVersion) return fail("Unsupported SDHR binary format version");
        if (mCnt == 0 || mCnt > 100000u) return fail("Invalid measurementCount in SDHR header");
        if (rCnt != 2u) return fail("Invalid receiverCount in SDHR header (expected 2)");
        if (nTaps < 16u || nTaps > static_cast<uint32_t>(kMaxSupportedTaps)) return fail("Unsupported tapCount in SDHR header");
        if (srHz < 8000u || srHz > 384000u) return fail("Invalid sampleRateHz in SDHR header");

        const uint64_t coordBytes = static_cast<uint64_t>(mCnt) * 3ULL * 4ULL;
        const uint64_t irBytes = static_cast<uint64_t>(mCnt) * static_cast<uint64_t>(rCnt) * static_cast<uint64_t>(nTaps) * 4ULL;
        const uint64_t expectedPayload = coordBytes + irBytes;
        if (static_cast<uint64_t>(sizeBytes - kHeaderBytes) != expectedPayload) {
            return fail("SDHR binary payload length mismatch (truncated or corrupt)");
        }

        // Fast-path global cache hit (avoids reloading / duplicating 18.3 MB in memory!)
        {
            std::lock_guard<std::mutex> lock(cacheMutex());
            auto& cached = cachedDataset();
            if (cached &&
                cached->measurementCount == mCnt &&
                cached->tapCount == nTaps &&
                cached->sampleRateHz == srHz &&
                cached->payloadCrc32 == hdrCrc &&
                std::memcmp(cached->payloadSha256, hdrSha, 32) == 0) {
                const uint32_t actualCrc = sadie_crypto::computeCrc32(data + kHeaderBytes, static_cast<size_t>(expectedPayload));
                if (actualCrc == hdrCrc) {
                    return cached;
                }
            }
        }

        const uint8_t* payload = data + kHeaderBytes;
        const size_t payloadSize = static_cast<size_t>(expectedPayload);
        const uint32_t actualCrc = sadie_crypto::computeCrc32(payload, payloadSize);
        if (actualCrc != hdrCrc) {
            return fail("SDHR binary CRC32 checksum mismatch (corrupted dataset)");
        }

        uint8_t actualSha[32];
        sadie_crypto::computeSha256(payload, payloadSize, actualSha);
        if (std::memcmp(actualSha, hdrSha, 32) != 0) {
            return fail("SDHR binary SHA-256 digest mismatch (corrupted dataset)");
        }

        auto ds = std::make_shared<SadieHrirDataset>();
        ds->measurementCount = mCnt;
        ds->receiverCount = rCnt;
        ds->tapCount = nTaps;
        ds->sampleRateHz = srHz;
        ds->flags = flg;
        ds->payloadCrc32 = hdrCrc;
        std::memcpy(ds->payloadSha256, hdrSha, 32);

        ds->azimuthDeg.resize(mCnt);
        ds->elevationDeg.resize(mCnt);
        ds->radiusMeters.resize(mCnt);
        ds->ux.resize(mCnt);
        ds->uy.resize(mCnt);
        ds->uz.resize(mCnt);
        ds->onsetL.resize(mCnt);
        ds->onsetR.resize(mCnt);
        ds->irInterleaved.resize(static_cast<size_t>(mCnt) * 2u * nTaps);

        std::memcpy(ds->azimuthDeg.data(), payload, mCnt * sizeof(float));
        std::memcpy(ds->elevationDeg.data(), payload + mCnt * sizeof(float), mCnt * sizeof(float));
        std::memcpy(ds->radiusMeters.data(), payload + 2 * mCnt * sizeof(float), mCnt * sizeof(float));
        std::memcpy(ds->irInterleaved.data(), payload + coordBytes, static_cast<size_t>(irBytes));

        float minEl = 999.0f, maxEl = -999.0f;
        double totalEnergy = 0.0;
        for (uint32_t m = 0; m < mCnt; ++m) {
            const float az = ds->azimuthDeg[m];
            const float el = ds->elevationDeg[m];
            const float rad = ds->radiusMeters[m];
            if (!std::isfinite(az) || !std::isfinite(el) || !std::isfinite(rad)) {
                return fail("SDHR binary contains non-finite coordinates");
            }
            minEl = std::min(minEl, el);
            maxEl = std::max(maxEl, el);
            sofaToUnitSphere(az, el, ds->ux[m], ds->uy[m], ds->uz[m]);

            const float* lPtr = ds->leftIrPtr(m);
            const float* rPtr = ds->rightIrPtr(m);
            for (uint32_t n = 0; n < nTaps; ++n) {
                if (!std::isfinite(lPtr[n]) || !std::isfinite(rPtr[n])) {
                    return fail("SDHR binary contains non-finite IR coefficients");
                }
                totalEnergy += static_cast<double>(lPtr[n]) * lPtr[n] + static_cast<double>(rPtr[n]) * rPtr[n];
            }
            ds->onsetL[m] = detectPeakSample(lPtr, nTaps);
            ds->onsetR[m] = detectPeakSample(rPtr, nTaps);
        }
        if (totalEnergy < 1e-6) {
            return fail("SDHR binary contains silent impulse responses");
        }
        ds->hasElevation = (maxEl - minEl) > 1.0f;

        // Compute acoustic center group delay from nearest (0 deg, 0 deg) measurement
        const uint32_t centerIdx = ds->findNearestIndex(0.0f, 0.0f);
        ds->centerGroupDelaySamples = 0.5f * (ds->onsetL[centerIdx] + ds->onsetR[centerIdx]);

        // Retain single validated immutable instance in global cache
        {
            std::lock_guard<std::mutex> lock(cacheMutex());
            cachedDataset() = ds;
        }
        return ds;
    }

    inline const float* leftIrPtr(uint32_t idx) const {
        return irInterleaved.data() + static_cast<size_t>(idx) * 2u * tapCount;
    }

    inline const float* rightIrPtr(uint32_t idx) const {
        return irInterleaved.data() + (static_cast<size_t>(idx) * 2u + 1u) * tapCount;
    }

    uint32_t findNearestIndex(float sofaAzDeg, float elDeg) const {
        if (measurementCount == 0) return 0;
        float tx, ty, tz;
        sofaToUnitSphere(sofaAzDeg, elDeg, tx, ty, tz);
        uint32_t bestIdx = 0;
        float bestDot = -2.0f;
        for (uint32_t i = 0; i < measurementCount; ++i) {
            const float dot = tx * ux[i] + ty * uy[i] + tz * uz[i];
            if (dot > bestDot) {
                bestDot = dot;
                bestIdx = i;
            }
        }
        return bestIdx;
    }

    // 3D Spherical k-NN (k=3) ITD-Aligned Catmull-Rom Cubic Interpolation over all 8,802 directions.
    // Automatically adapts sample rate via Blackman-windowed sinc when targetSampleRateHz != sampleRateHz.
    int interpolateDirection(
        float sofaAzDeg,
        float elDeg,
        float* outL,
        float* outR,
        int maxOutTaps,
        int targetSampleRateHz = 0
    ) const {
        if (measurementCount == 0 || tapCount == 0 || !outL || !outR || maxOutTaps <= 0) return 0;
        const int nativeTaps = std::min(static_cast<int>(tapCount), std::min(maxOutTaps, kMaxSupportedTaps));

        float tx, ty, tz;
        sofaToUnitSphere(sofaAzDeg, elDeg, tx, ty, tz);

        // Track top-3 nearest measured directions on the unit sphere (max dot product = min geodesic angle)
        uint32_t bestIdx[3] = {0, 0, 0};
        float bestDot[3] = {-2.0f, -2.0f, -2.0f};
        for (uint32_t i = 0; i < measurementCount; ++i) {
            const float dot = tx * ux[i] + ty * uy[i] + tz * uz[i];
            if (dot > bestDot[0]) {
                bestDot[2] = bestDot[1]; bestIdx[2] = bestIdx[1];
                bestDot[1] = bestDot[0]; bestIdx[1] = bestIdx[0];
                bestDot[0] = dot;        bestIdx[0] = i;
            } else if (dot > bestDot[1]) {
                bestDot[2] = bestDot[1]; bestIdx[2] = bestIdx[1];
                bestDot[1] = dot;        bestIdx[1] = i;
            } else if (dot > bestDot[2]) {
                bestDot[2] = dot;        bestIdx[2] = i;
            }
        }

        float rawL[kMaxSupportedTaps] = {0};
        float rawR[kMaxSupportedTaps] = {0};

        const float ang0 = std::acos(std::max(-1.0f, std::min(1.0f, bestDot[0])));
        if (ang0 < 1e-3f || measurementCount == 1) {
            std::memcpy(rawL, leftIrPtr(bestIdx[0]), static_cast<size_t>(nativeTaps) * sizeof(float));
            std::memcpy(rawR, rightIrPtr(bestIdx[0]), static_cast<size_t>(nativeTaps) * sizeof(float));
        } else {
            const int k = std::min(3, static_cast<int>(measurementCount));
            float w[3] = {0.0f, 0.0f, 0.0f};
            float wSum = 0.0f;
            for (int j = 0; j < k; ++j) {
                const float ang = std::acos(std::max(-1.0f, std::min(1.0f, bestDot[j])));
                const float inv = 1.0f / (ang * ang + 1e-6f);
                w[j] = inv;
                wSum += inv;
            }
            float targetOnsetL = 0.0f, targetOnsetR = 0.0f;
            for (int j = 0; j < k; ++j) {
                w[j] /= wSum;
                targetOnsetL += w[j] * onsetL[bestIdx[j]];
                targetOnsetR += w[j] * onsetR[bestIdx[j]];
            }
            for (int n = 0; n < nativeTaps; ++n) {
                const float fn = static_cast<float>(n);
                float accL = 0.0f, accR = 0.0f;
                for (int j = 0; j < k; ++j) {
                    const uint32_t idx = bestIdx[j];
                    accL += w[j] * sampleCubic(leftIrPtr(idx), nativeTaps, fn - targetOnsetL + onsetL[idx]);
                    accR += w[j] * sampleCubic(rightIrPtr(idx), nativeTaps, fn - targetOnsetR + onsetR[idx]);
                }
                rawL[n] = std::isfinite(accL) ? accL : 0.0f;
                rawR[n] = std::isfinite(accR) ? accR : 0.0f;
            }
        }

        const int dstSr = (targetSampleRateHz > 0) ? targetSampleRateHz : static_cast<int>(sampleRateHz);
        if (dstSr == static_cast<int>(sampleRateHz)) {
            std::memcpy(outL, rawL, static_cast<size_t>(nativeTaps) * sizeof(float));
            std::memcpy(outR, rawR, static_cast<size_t>(nativeTaps) * sizeof(float));
            return nativeTaps;
        }

        // Blackman-windowed sinc resampling for non-48 kHz tracks (e.g., 44.1 kHz, 96 kHz)
        const int outLCount = resampleImpulse(rawL, nativeTaps, static_cast<int>(sampleRateHz), dstSr, outL, maxOutTaps);
        resampleImpulse(rawR, nativeTaps, static_cast<int>(sampleRateHz), dstSr, outR, maxOutTaps);
        return outLCount;
    }

    static int resampleImpulse(
        const float* in,
        int inLen,
        int srcRateHz,
        int dstRateHz,
        float* out,
        int maxOutTaps
    ) {
        if (!in || !out || inLen <= 0 || srcRateHz <= 0 || dstRateHz <= 0 || maxOutTaps <= 0) return 0;
        const double ratio = static_cast<double>(dstRateHz) / static_cast<double>(srcRateHz);
        const int outLen = std::min(maxOutTaps, std::max(16, static_cast<int>(inLen * ratio)));
        constexpr int kHalfWidth = 12;
        const double cutoff = std::min(1.0, ratio) * 0.96;
        const double scale = cutoff / ratio;
        constexpr double kPiD = 3.14159265358979323846;

        for (int n = 0; n < outLen; ++n) {
            const double srcPos = static_cast<double>(n) / ratio;
            const int iStart = std::max(0, static_cast<int>(std::ceil(srcPos - kHalfWidth)));
            const int iEnd = std::min(inLen - 1, static_cast<int>(std::floor(srcPos + kHalfWidth)));
            double acc = 0.0;
            for (int k = iStart; k <= iEnd; ++k) {
                const double x = srcPos - static_cast<double>(k);
                const double arg = kPiD * cutoff * x;
                const double sinc = (std::fabs(arg) < 1e-9) ? 1.0 : (std::sin(arg) / arg);
                const double u = (x + kHalfWidth) / (2.0 * kHalfWidth);
                const double win = 0.42 - 0.50 * std::cos(2.0 * kPiD * u) + 0.08 * std::cos(4.0 * kPiD * u);
                acc += static_cast<double>(in[k]) * sinc * win;
            }
            const float v = static_cast<float>(acc * scale);
            out[n] = std::isfinite(v) ? v : 0.0f;
        }
        return outLen;
    }

private:
    static std::mutex& cacheMutex() {
        static std::mutex m;
        return m;
    }

    static std::shared_ptr<const SadieHrirDataset>& cachedDataset() {
        static std::shared_ptr<const SadieHrirDataset> ds;
        return ds;
    }
};

} // namespace music_spatial

#endif // OFFLINE_MUSIC_SADIE_HRIR_DATASET_H
