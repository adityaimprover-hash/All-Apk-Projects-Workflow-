#!/usr/bin/env bash
set -euo pipefail

# Host verification of the V24 independent Spatial Audio DSP engine.
# Compiles core/audio/src/main/cpp/spatial_dsp.cpp (the exact same source compiled into
# libmusic_audio_engine.so by CMake/NDK) with the host C++ compiler and runs the
# sample-level self-test: bypass, processing, clipping, width, crossfeed, bass, HRTF ITD/ILD,
# mono handling, parameter smoothing, live enable/disable, reset, sample rates and throughput.

PROJECT_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
CPP_DIR="${PROJECT_ROOT}/core/audio/src/main/cpp"
OUT_DIR="${PROJECT_ROOT}/third_party/spatial_host_test"
CXX_BIN="${CXX:-g++}"

mkdir -p "${OUT_DIR}"

echo "==> Compiling Spatial DSP host self-test with ${CXX_BIN}"
"${CXX_BIN}" -std=c++17 -O2 -Wall -Wextra \
    "${CPP_DIR}/spatial_dsp.cpp" \
    "${CPP_DIR}/spatial_dsp_selftest.cpp" \
    -o "${OUT_DIR}/spatial_dsp_selftest"

echo "==> Running Spatial DSP host self-test"
"${OUT_DIR}/spatial_dsp_selftest" | tee "${OUT_DIR}/spatial_dsp_host_report.txt"
