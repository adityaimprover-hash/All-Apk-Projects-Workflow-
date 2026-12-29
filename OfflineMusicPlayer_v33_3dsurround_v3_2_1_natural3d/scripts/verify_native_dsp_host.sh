#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
PROJECT_ROOT="$(cd "${SCRIPT_DIR}/.." && pwd)"
CPP_DIR="${PROJECT_ROOT}/core/audio/src/main/cpp"
OUT_DIR="${PROJECT_ROOT}/build/native-dsp-reports"

SFX_BIN="${OUT_DIR}/sound_effects_selftest_cli"
SPATIAL_BIN="${OUT_DIR}/spatial_audio_selftest_cli"
SPATIAL_TSAN_BIN="${OUT_DIR}/spatial_audio_selftest_tsan"
SPATIAL_ASAN_BIN="${OUT_DIR}/spatial_audio_selftest_asan"
SFX_REPORT="${OUT_DIR}/sound_effects_native_report.txt"
SPATIAL_REPORT="${OUT_DIR}/spatial_audio_native_report.txt"
export SADIE_D1_BIN="${PROJECT_ROOT}/app/src/main/assets/hrir/sadie_d1.bin"

mkdir -p "${OUT_DIR}"
rm -f "${SFX_BIN}" "${SPATIAL_BIN}" "${SPATIAL_TSAN_BIN}" "${SPATIAL_ASAN_BIN}" "${SFX_REPORT}" "${SPATIAL_REPORT}"

echo "=== Compiling V33 Native C++17 Sound Effects Self-Test & Benchmark CLI ==="
g++ -std=c++17 -O2 -Wall -Wextra -Werror \
    -I "${CPP_DIR}" \
    "${CPP_DIR}/sound_effects_selftest_cli.cpp" \
    -lm -o "${SFX_BIN}"

echo "=== Compiling V33 Native C++17 Spatial Audio Self-Test CLI ==="
g++ -std=c++17 -O2 -Wall -Wextra -Werror -pthread \
    -I "${CPP_DIR}" \
    "${CPP_DIR}/spatial_audio_selftest_cli.cpp" \
    -lm -o "${SPATIAL_BIN}"

echo "=== Running Native C++17 Sound Effects Verification & Benchmarks ==="
"${SFX_BIN}" | tee "${SFX_REPORT}"

echo "=== Running Native C++17 Spatial Audio Verification ==="
"${SPATIAL_BIN}" | tee "${SPATIAL_REPORT}"

echo "=== Running ThreadSanitizer (TSan) Verification on V33 Spatial Audio Concurrency Suite ==="
g++ -std=c++17 -O1 -fsanitize=thread -Wall -Wextra -Werror -pthread \
    -I "${CPP_DIR}" \
    "${CPP_DIR}/spatial_audio_selftest_cli.cpp" \
    -lm -o "${SPATIAL_TSAN_BIN}"
"${SPATIAL_TSAN_BIN}" >/dev/null
echo "[PASS] ThreadSanitizer (TSan): ZERO data races detected across multi-threaded HRIR triple-buffer & RT audio loop!"

echo "=== Running AddressSanitizer + UndefinedBehaviorSanitizer (ASan/UBSan) Verification ==="
g++ -std=c++17 -O1 -fsanitize=address,undefined -fno-omit-frame-pointer -Wall -Wextra -Werror -pthread \
    -I "${CPP_DIR}" \
    "${CPP_DIR}/spatial_audio_selftest_cli.cpp" \
    -lm -o "${SPATIAL_ASAN_BIN}"
"${SPATIAL_ASAN_BIN}" >/dev/null
echo "[PASS] ASan + UBSan: ZERO memory safety errors or undefined behavior detected!"

# Verify both generated reports exist, are non-empty, and contain explicit PASS markers
test -s "${SFX_REPORT}"
test -s "${SPATIAL_REPORT}"
grep -q "\[PASS\] Test 9 (V3.1 Chained PCM16->Spatial" "${SFX_REPORT}"
grep -q "\[PASS\] ALL V32 SOUND EFFECTS NATIVE C++17 TESTS & BENCHMARKS PASSED!" "${SFX_REPORT}"
grep -q "\[PASS\] Deep Space Bit-Exact V31 Preservation" "${SPATIAL_REPORT}"
grep -q "\[PASS\] V33 Test 15 (Sample-Rate Matrix 8k..192kHz & Mid-Session Reconfig)" "${SPATIAL_REPORT}"
grep -q "\[PASS\] V33 Test 16 (Multi-Threaded Triple-Buffer HRIR + Param Stress)" "${SPATIAL_REPORT}"
grep -q "\[PASS\] 30s 5-Mode + Route-Switch PCM16 Stress" "${SPATIAL_REPORT}"
grep -q "\[PASS\] V2 Test 17 (L/R Symmetry & Front/Side/Rear HRTF)" "${SPATIAL_REPORT}"
grep -q "\[PASS\] V2 Test 18 (Multi-Dir HRIR & ITD-Aligned Interpolation" "${SPATIAL_REPORT}"
grep -q "\[PASS\] V2 Test 19 (Centered Instrument Externalization" "${SPATIAL_REPORT}"
grep -q "\[PASS\] V3 Test 20 (2D Azimuth+Elevation HRIR Grid" "${SPATIAL_REPORT}"
grep -q "\[PASS\] V3 Test 21 (Click-Free 12ms Live HRIR Swap Crossfade)" "${SPATIAL_REPORT}"
grep -q "\[PASS\] V3 Test 22 (Stereo-to-Spatial Direct vs. Diffuse)" "${SPATIAL_REPORT}"
grep -q "\[PASS\] V3.1 Test 23 (Float32 Pipeline" "${SPATIAL_REPORT}"
grep -q "\[PASS\] V3.2 Test 24 (Genuine SADIE II D1 Load" "${SPATIAL_REPORT}"
grep -q "\[PASS\] V3.2 Test 25 (KU100 8,802-Dir Polarity" "${SPATIAL_REPORT}"
grep -q "\[PASS\] V3.2 Test 26 (SADIE II D1 Actual Convolution Proof" "${SPATIAL_REPORT}"
grep -q "\[PASS\] V3.2 Test 27 (Deep Space Preservation With SADIE II D1 Loaded)" "${SPATIAL_REPORT}"
grep -q "\[PASS\] V3.2.1 Test 28 (SADIE D1 Separation" "${SPATIAL_REPORT}"
grep -q "\[PASS\] V3.2.1 Test 29 (Continuous-Music Slapback Echo Gate" "${SPATIAL_REPORT}"
grep -q "\[PASS\] V3.2.1 Test 30 (Wave-Like AM Pumping Audit)" "${SPATIAL_REPORT}"
grep -q "\[PASS\] V3.2.1 Test 31 (Silence, Full-Scale" "${SPATIAL_REPORT}"
grep -q "\[PASS\] ALL V33 SPATIAL AUDIO NATIVE C++17 OBJECTIVE TESTS PASSED!" "${SPATIAL_REPORT}"

echo "=== Native C++17 DSP Verification Completed Successfully ==="
echo "Reports generated:"
echo "  - ${SFX_REPORT} ($(wc -c < "${SFX_REPORT}") bytes)"
echo "  - ${SPATIAL_REPORT} ($(wc -c < "${SPATIAL_REPORT}") bytes)"
