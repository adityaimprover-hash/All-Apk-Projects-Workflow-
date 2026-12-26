#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
PROJECT_ROOT="$(cd "${SCRIPT_DIR}/.." && pwd)"
cd "${PROJECT_ROOT}"

TARGET_ABI="${TARGET_ABI:-arm64-v8a}"
OUT_APK="${PROJECT_ROOT}/OfflineMusicPlayer-V33-arm64-release.apk"

echo "=== 1. Validate Release Signing Credentials ==="
missing=()
[ -n "${RELEASE_STORE_FILE:-}" ] || missing+=("RELEASE_STORE_FILE")
[ -n "${RELEASE_STORE_PASSWORD:-}" ] || missing+=("RELEASE_STORE_PASSWORD")
[ -n "${RELEASE_KEY_ALIAS:-}" ] || missing+=("RELEASE_KEY_ALIAS")
[ -n "${RELEASE_KEY_PASSWORD:-}" ] || missing+=("RELEASE_KEY_PASSWORD")

if [ "${#missing[@]}" -gt 0 ]; then
    echo "ERROR: Missing required release signing credentials: ${missing[*]}" >&2
    echo "Export RELEASE_STORE_FILE, RELEASE_STORE_PASSWORD, RELEASE_KEY_ALIAS, and RELEASE_KEY_PASSWORD before running a release build." >&2
    exit 1
fi

if [ ! -f "${RELEASE_STORE_FILE}" ]; then
    echo "ERROR: RELEASE_STORE_FILE does not exist: ${RELEASE_STORE_FILE}" >&2
    exit 1
fi

echo "=== 2. Bootstrap Verified Gradle 8.11.1 Wrapper ==="
chmod +x scripts/setup_gradle_wrapper.sh scripts/verify_native_dsp_host.sh scripts/build_native_deps.sh gradlew
./scripts/setup_gradle_wrapper.sh
./gradlew --version

echo "=== 3. Run Native C++17 DSP Verification ==="
./scripts/verify_native_dsp_host.sh

echo "=== 4. Build Native Dependencies (FFmpeg 7.1, TagLib 2.x, TinySoundFont) for ${TARGET_ABI} ==="
./scripts/build_native_deps.sh "${TARGET_ABI}"

echo "=== 5. Run All JVM Unit Tests ==="
./gradlew testDebugUnitTest --stacktrace

echo "=== 6. Assemble Signed V33 Release APK (${TARGET_ABI}) ==="
./gradlew :app:assembleRelease \
    -PrequireNativeDeps=ON \
    -PtargetAbis="${TARGET_ABI}" \
    --stacktrace

RAW_APK="$(find "${PROJECT_ROOT}/app/build/outputs/apk/release" -name '*-release.apk' ! -name '*-unsigned.apk' | head -n 1)"
if [ -z "${RAW_APK}" ] || [ ! -f "${RAW_APK}" ]; then
    echo "ERROR: Signed Release APK not found in app/build/outputs/apk/release!" >&2
    exit 1
fi

cp "${RAW_APK}" "${OUT_APK}"

echo "=== 7. Validate Release APK Archive, Native Libs, Assets & Signature ==="
unzip -t "${OUT_APK}" >/dev/null
unzip -l "${OUT_APK}" | grep -E "lib/${TARGET_ABI}/libmusic_(audio_engine|metadata)\.so|assets/soundfont/gm_compact\.sf2"

if command -v apksigner >/dev/null 2>&1; then
    apksigner verify --verbose "${OUT_APK}"
elif [ -n "${ANDROID_SDK_ROOT:-}" ]; then
    APKSIGNER_BIN="$(find "${ANDROID_SDK_ROOT}/build-tools" -name apksigner 2>/dev/null | sort -V | tail -n 1 || true)"
    if [ -n "${APKSIGNER_BIN}" ]; then
        "${APKSIGNER_BIN}" verify --verbose "${OUT_APK}"
    fi
fi

echo "=== SUCCESS: Built & verified ${OUT_APK} ($(stat -c%s "${OUT_APK}" 2>/dev/null || wc -c < "${OUT_APK}") bytes) ==="
