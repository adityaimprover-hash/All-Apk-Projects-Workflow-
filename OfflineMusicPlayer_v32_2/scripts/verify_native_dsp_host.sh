#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
PROJECT_ROOT="$(cd "${SCRIPT_DIR}/.." && pwd)"
CPP_DIR="${PROJECT_ROOT}/core/audio/src/main/cpp"
OUT_DIR="${PROJECT_ROOT}/build/native-dsp-reports"

SFX_BIN="${OUT_DIR}/sound_effects_selftest_cli"
SPATIAL_BIN="${OUT_DIR}/spatial_audio_selftest_cli"
SFX_REPORT="${OUT_DIR}/sound_effects_native_report.txt"
SPATIAL_REPORT="${OUT_DIR}/spatial_audio_native_report.txt"

mkdir -p "${OUT_DIR}"
rm -f "${SFX_BIN}" "${SPATIAL_BIN}" "${SFX_REPORT}" "${SPATIAL_REPORT}"

echo "=== Compiling V32.1 Native C++17 Sound Effects Self-Test & Benchmark CLI ==="
g++ -std=c++17 -O2 -Wall -Wextra -Werror \
    -I "${CPP_DIR}" \
    "${CPP_DIR}/sound_effects_selftest_cli.cpp" \
    -lm -o "${SFX_BIN}"

echo "=== Compiling V32.1 Native C++17 Spatial Audio Self-Test CLI ==="
g++ -std=c++17 -O2 -Wall -Wextra -Werror \
    -I "${CPP_DIR}" \
    "${CPP_DIR}/spatial_audio_selftest_cli.cpp" \
    -lm -o "${SPATIAL_BIN}"

echo "=== Running Native C++17 Sound Effects Verification & Benchmarks ==="
"${SFX_BIN}" | tee "${SFX_REPORT}"

echo "=== Running Native C++17 Spatial Audio Verification ==="
"${SPATIAL_BIN}" | tee "${SPATIAL_REPORT}"

# Verify both generated reports exist, are non-empty, and contain explicit PASS markers
test -s "${SFX_REPORT}"
test -s "${SPATIAL_REPORT}"
grep -q "\[PASS\] ALL V32 SOUND EFFECTS NATIVE C++17 TESTS & BENCHMARKS PASSED!" "${SFX_REPORT}"
grep -q "\[PASS\] Deep Space Bit-Exact V31 Preservation" "${SPATIAL_REPORT}"
grep -q "\[PASS\] 30s 5-Mode + Route-Switch PCM16 Stress" "${SPATIAL_REPORT}"

echo "=== Native C++17 DSP Verification Completed Successfully ==="
echo "Reports generated:"
echo "  - ${SFX_REPORT} ($(wc -c < "${SFX_REPORT}") bytes)"
echo "  - ${SPATIAL_REPORT} ($(wc -c < "${SPATIAL_REPORT}") bytes)"
