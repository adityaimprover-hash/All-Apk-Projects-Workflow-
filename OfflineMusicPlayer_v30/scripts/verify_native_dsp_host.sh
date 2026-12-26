#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
PROJECT_ROOT="$(cd "${SCRIPT_DIR}/.." && pwd)"
CPP_DIR="${PROJECT_ROOT}/core/audio/src/main/cpp"
OUT_DIR="${PROJECT_ROOT}/build/native-dsp-reports"

mkdir -p "${OUT_DIR}"

echo "=== Compiling V30 Native C++17 Sound Effects Self-Test & Benchmark CLI ==="
g++ -std=c++17 -O2 -Wall -Wextra -Werror \
    -I "${CPP_DIR}" \
    "${CPP_DIR}/sound_effects_selftest_cli.cpp" \
    -lm -o "${OUT_DIR}/sound_effects_selftest_cli"

echo "=== Compiling V30 Native C++17 Spatial Audio Self-Test CLI ==="
g++ -std=c++17 -O2 -Wall -Wextra -Werror \
    -I "${CPP_DIR}" \
    "${CPP_DIR}/spatial_audio_selftest_cli.cpp" \
    -lm -o "${OUT_DIR}/spatial_audio_selftest_cli"

echo "=== Running Native C++17 Sound Effects Verification & Benchmarks ==="
"${OUT_DIR}/sound_effects_selftest_cli" | tee "${OUT_DIR}/sound_effects_native_report.txt"

echo "=== Running Native C++17 Spatial Audio Verification ==="
"${OUT_DIR}/spatial_audio_selftest_cli" | tee "${OUT_DIR}/spatial_audio_native_report.txt"

echo "=== Native C++17 DSP Verification Completed Successfully ==="
