#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
PROJECT_ROOT="$(cd "${SCRIPT_DIR}/.." && pwd)"
CPP_DIR="${PROJECT_ROOT}/core/audio/src/main/cpp"
HRIR_DIR="${PROJECT_ROOT}/app/src/main/assets/hrir"
OUT_DIR="${PROJECT_ROOT}/build/native-dsp-reports"
WAV_DIR="${OUT_DIR}/listening_ab_wavs"

REQUIRE_MEASURED=0
for arg in "$@"; do
    if [ "${arg}" = "--require-measured" ]; then
        REQUIRE_MEASURED=1
    fi
done

mkdir -p "${OUT_DIR}" "${WAV_DIR}"

echo "=== Verifying HRTF-to-OMPH converter script syntax ==="
python3 -m py_compile "${SCRIPT_DIR}/convert_hrtf_to_omph.py"

echo "=== Compiling V33 Native C++17 Sound Effects Self-Test & Benchmark CLI ==="
g++ -std=c++17 -O2 -Wall -Wextra -Werror \
    -I "${CPP_DIR}" \
    "${CPP_DIR}/sound_effects_selftest_cli.cpp" \
    -lm -o "${OUT_DIR}/sound_effects_selftest_cli"

echo "=== Compiling V33 Native C++17 Binaural Spatial Audio Self-Test & Benchmark CLI ==="
g++ -std=c++17 -O2 -Wall -Wextra -Werror \
    -I "${CPP_DIR}" \
    "${CPP_DIR}/spatial_audio_selftest_cli.cpp" \
    -lm -o "${OUT_DIR}/spatial_audio_selftest_cli"

echo "=== Running Native C++17 Sound Effects Verification & Benchmarks ==="
"${OUT_DIR}/sound_effects_selftest_cli" | tee "${OUT_DIR}/sound_effects_native_report.txt"

SPATIAL_ARGS=(--export-ab-wav "${WAV_DIR}")
if [ -f "${HRIR_DIR}/hrir_measured_44100.omph" ]; then
    SPATIAL_ARGS+=(--omph-44k "${HRIR_DIR}/hrir_measured_44100.omph")
fi
if [ -f "${HRIR_DIR}/hrir_measured_48000.omph" ]; then
    SPATIAL_ARGS+=(--omph-48k "${HRIR_DIR}/hrir_measured_48000.omph")
fi
if [ "${REQUIRE_MEASURED}" -eq 1 ]; then
    SPATIAL_ARGS+=(--require-measured)
fi

echo "=== Running Native C++17 V33 Binaural Spatial Audio Verification ==="
"${OUT_DIR}/spatial_audio_selftest_cli" "${SPATIAL_ARGS[@]}" | tee "${OUT_DIR}/spatial_audio_native_report.txt"

echo "=== Generated Loudness-Matched Listening A/B WAVs ==="
ls -la "${WAV_DIR}"

echo "=== Native C++17 DSP Verification Completed Successfully ==="
