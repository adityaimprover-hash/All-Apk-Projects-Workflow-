#!/usr/bin/env bash
set -euo pipefail

# Builds & verifies native static libraries for Android NDK (arm64-v8a prioritized):
#   1. FFmpeg 7.1 (strictly independent audio-only static libs; MediaCodec/JNI disabled)
#      Formats: MP3, FLAC, WAV, AAC, M4A, OGG, OPUS, WMA, AIFF, ALAC, APE, AC3, EAC3, DTS, AMR
#   2. TagLib 2.0.2 (ID3v1, ID3v2, Vorbis, FLAC, MP4/M4A, ASF/WMA, APE, WAV/AIFF + embedded art)
#   3. TinySoundFont headers (tsf.h + tml.h, pinned commit) + bundled GM SoundFont asset verification
#   All upstream release archives are verified against pinned SHA-256 checksums.

PROJECT_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
WORK_DIR="${PROJECT_ROOT}/third_party"
AUDIO_PREBUILT="${PROJECT_ROOT}/core/audio/src/main/cpp/prebuilt"
META_PREBUILT="${PROJECT_ROOT}/core/metadata/src/main/cpp/prebuilt"
SOUNDFONT_ASSET="${PROJECT_ROOT}/app/src/main/assets/soundfont/gm_compact.sf2"

ANDROID_NDK_HOME="${ANDROID_NDK_HOME:-${ANDROID_NDK_ROOT:-}}"
if [[ -z "${ANDROID_NDK_HOME}" || ! -d "${ANDROID_NDK_HOME}" ]]; then
    echo "ERROR: Set ANDROID_NDK_HOME (NDK 27.2.12479018 recommended) before running this script." >&2
    exit 1
fi

if [[ -f "${ANDROID_NDK_HOME}/source.properties" ]]; then
    NDK_REV="$(grep -E '^Pkg\.Revision' "${ANDROID_NDK_HOME}/source.properties" | awk -F= '{gsub(/[[:space:]]/, "", $2); print $2}' || true)"
    echo "Using Android NDK at ${ANDROID_NDK_HOME} (revision: ${NDK_REV:-unknown})"
fi

for req_cmd in make tar; do
    if ! command -v "${req_cmd}" >/dev/null 2>&1; then
        echo "ERROR: Required build tool '${req_cmd}' is not installed or not on PATH." >&2
        exit 1
    fi
done

CMAKE_BIN="${CMAKE_BIN:-}"
if [[ -z "${CMAKE_BIN}" ]]; then
    SDK_BASE="${ANDROID_SDK_ROOT:-${ANDROID_HOME:-}}"
    if [[ -n "${SDK_BASE}" && -x "${SDK_BASE}/cmake/3.22.1/bin/cmake" ]]; then
        CMAKE_BIN="${SDK_BASE}/cmake/3.22.1/bin/cmake"
    elif command -v cmake >/dev/null 2>&1; then
        CMAKE_BIN="$(command -v cmake)"
    else
        echo "ERROR: CMake not found on PATH or at \${ANDROID_SDK_ROOT}/cmake/3.22.1/bin/cmake." >&2
        exit 1
    fi
fi
echo "Using CMake: ${CMAKE_BIN} ($("${CMAKE_BIN}" --version | head -n 1))" 

HOST_OS="$(uname -s | tr '[:upper:]' '[:lower:]')"
HOST_ARCH="$(uname -m)"
case "${HOST_OS}" in
    linux*)  HOST_TAG="linux-x86_64" ;;
    darwin*)
        if [[ -d "${ANDROID_NDK_HOME}/toolchains/llvm/prebuilt/darwin-arm64" && "${HOST_ARCH}" == "arm64" ]]; then
            HOST_TAG="darwin-arm64"
        else
            HOST_TAG="darwin-x86_64"
        fi
        ;;
    *)       echo "Unsupported host OS: ${HOST_OS}" >&2; exit 1 ;;
esac

TOOLCHAIN="${ANDROID_NDK_HOME}/toolchains/llvm/prebuilt/${HOST_TAG}"
if [[ ! -d "${TOOLCHAIN}" ]]; then
    echo "ERROR: LLVM toolchain not found at ${TOOLCHAIN}" >&2
    exit 1
fi

API_LEVEL="${ANDROID_API_LEVEL:-29}"

if [[ $# -eq 0 ]]; then
    ABIS=("arm64-v8a" "armeabi-v7a" "x86_64")
else
    ABIS=("$@")
fi

FFMPEG_VER="7.1"
FFMPEG_SHA256="40973d44970dbc83ef302b0609f2e74982be2d85916dd2ee7472d30678a7abe6"

TAGLIB_VER="2.0.2"
TAGLIB_SHA256="0de288d7fe34ba133199fd8512f19cc1100196826eafcb67a33b224ec3a59737"

UTFCPP_VER="4.0.6"
UTFCPP_SHA256="6920a6a5d6a04b9a89b2a89af7132f8acefd46e0c2a7b190350539e9213816c0"

TSF_COMMIT="a3621a1"

compute_sha256() {
    local target="$1"
    if command -v sha256sum >/dev/null 2>&1; then
        sha256sum "${target}" | awk '{print tolower($1)}'
    elif command -v shasum >/dev/null 2>&1; then
        shasum -a 256 "${target}" | awk '{print tolower($1)}'
    elif command -v openssl >/dev/null 2>&1; then
        openssl dgst -sha256 "${target}" | awk '{print tolower($NF)}'
    else
        echo "ERROR: No SHA-256 verification utility found (sha256sum, shasum, or openssl)." >&2
        return 1
    fi
}

download_file() {
    local url="$1"
    local dest="$2"
    local tmp="${dest}.tmp.$$"
    rm -f "${tmp}"
    if command -v curl >/dev/null 2>&1; then
        curl -fsSL --connect-timeout 20 --max-time 300 "${url}" -o "${tmp}" || { rm -f "${tmp}"; return 1; }
    elif command -v wget >/dev/null 2>&1; then
        wget -q --timeout=20 --tries=2 -O "${tmp}" "${url}" || { rm -f "${tmp}"; return 1; }
    else
        echo "ERROR: Neither curl nor wget is available to download ${url}." >&2
        return 1
    fi
    if [[ ! -s "${tmp}" ]]; then
        rm -f "${tmp}"
        echo "ERROR: Downloaded empty file from ${url}." >&2
        return 1
    fi
    mv -f "${tmp}" "${dest}"
}

download_and_verify_sha256() {
    local url="$1"
    local dest="$2"
    local expected="$3"
    if [[ -f "${dest}" ]]; then
        local existing
        existing="$(compute_sha256 "${dest}")"
        if [[ "${existing}" == "${expected}" ]]; then
            echo "    [OK] Cached $(basename "${dest}") verified (SHA-256: ${existing})"
            return 0
        fi
        echo "    Cached $(basename "${dest}") checksum mismatch; re-downloading..." >&2
        rm -f "${dest}"
    fi
    echo "    Downloading $(basename "${dest}")..."
    download_file "${url}" "${dest}"
    local actual
    actual="$(compute_sha256 "${dest}")"
    if [[ "${actual}" != "${expected}" ]]; then
        rm -f "${dest}"
        echo "FATAL: SHA-256 mismatch for $(basename "${dest}")!" >&2
        echo "  Expected: ${expected}" >&2
        echo "  Actual:   ${actual}" >&2
        exit 1
    fi
    echo "    [OK] Verified $(basename "${dest}") (SHA-256: ${actual})"
}

REQUIRED_DEMUXERS=(mp3 flac wav aac mov ogg asf asf_o xwma aiff ape ac3 eac3 dts dtshd amr)
REQUIRED_PARSERS=(mpegaudio flac aac aac_latm vorbis opus ac3 dca)
REQUIRED_DECODERS=(
    mp3 mp3float mp2 mp2float flac
    pcm_s16le pcm_s16be pcm_s24le pcm_s24be pcm_s32le pcm_s32be
    pcm_f32le pcm_f32be pcm_f64le pcm_f64be pcm_u8 pcm_s8
    pcm_alaw pcm_mulaw adpcm_ms adpcm_ima_wav
    aac aac_fixed aac_latm alac vorbis opus
    wmav1 wmav2 wmapro wmalossless wmavoice
    ape ac3 ac3_fixed eac3 dca amrnb amrwb
)
REQUIRED_BSFS=(aac_adtstoasc dca_core)

join_by_comma() {
    local IFS=","
    echo "$*"
}

mkdir -p "${WORK_DIR}" "${AUDIO_PREBUILT}/third_party/tinysoundfont" "${META_PREBUILT}"

echo "==> [1/4] Fetching pinned TinySoundFont headers (commit ${TSF_COMMIT}) & verifying GM SoundFont asset..."
download_file "https://raw.githubusercontent.com/schellingb/TinySoundFont/${TSF_COMMIT}/tsf.h" \
    "${AUDIO_PREBUILT}/third_party/tinysoundfont/tsf.h"
download_file "https://raw.githubusercontent.com/schellingb/TinySoundFont/${TSF_COMMIT}/tml.h" \
    "${AUDIO_PREBUILT}/third_party/tinysoundfont/tml.h"

if ! grep -q "tsf_load_memory" "${AUDIO_PREBUILT}/third_party/tinysoundfont/tsf.h" || \
   ! grep -q "tml_load_memory" "${AUDIO_PREBUILT}/third_party/tinysoundfont/tml.h"; then
    echo "FATAL: Downloaded TinySoundFont headers failed API validation." >&2
    exit 1
fi

if [[ ! -s "${SOUNDFONT_ASSET}" ]]; then
    echo "ERROR: Bundled GM SoundFont asset missing at ${SOUNDFONT_ASSET}" >&2
    exit 1
fi
echo "    Verified GM SoundFont asset: ${SOUNDFONT_ASSET} ($(wc -c < "${SOUNDFONT_ASSET}") bytes)"

echo "==> [2/4] Downloading & SHA-256 verifying FFmpeg ${FFMPEG_VER}, TagLib ${TAGLIB_VER}, utfcpp ${UTFCPP_VER}..."
download_and_verify_sha256 \
    "https://ffmpeg.org/releases/ffmpeg-${FFMPEG_VER}.tar.xz" \
    "${WORK_DIR}/ffmpeg-${FFMPEG_VER}.tar.xz" \
    "${FFMPEG_SHA256}"
if [[ ! -d "${WORK_DIR}/ffmpeg-${FFMPEG_VER}" ]]; then
    tar -xf "${WORK_DIR}/ffmpeg-${FFMPEG_VER}.tar.xz" -C "${WORK_DIR}"
fi

download_and_verify_sha256 \
    "https://github.com/taglib/taglib/releases/download/v${TAGLIB_VER}/taglib-${TAGLIB_VER}.tar.gz" \
    "${WORK_DIR}/taglib-${TAGLIB_VER}.tar.gz" \
    "${TAGLIB_SHA256}"
if [[ ! -d "${WORK_DIR}/taglib-${TAGLIB_VER}" ]]; then
    tar -xzf "${WORK_DIR}/taglib-${TAGLIB_VER}.tar.gz" -C "${WORK_DIR}"
fi

download_and_verify_sha256 \
    "https://github.com/nemtrif/utfcpp/archive/refs/tags/v${UTFCPP_VER}.tar.gz" \
    "${WORK_DIR}/utfcpp-${UTFCPP_VER}.tar.gz" \
    "${UTFCPP_SHA256}"
if [[ ! -d "${WORK_DIR}/utfcpp-${UTFCPP_VER}" ]]; then
    tar -xzf "${WORK_DIR}/utfcpp-${UTFCPP_VER}.tar.gz" -C "${WORK_DIR}"
fi

NPROC="$(nproc 2>/dev/null || sysctl -n hw.ncpu || echo 4)"

verify_ffmpeg_enabled_lists() {
    local BUILD_DIR="$1"
    echo "    Verifying FFmpeg 7.1 configured demuxers, parsers & decoders..."

    for item in "${REQUIRED_DEMUXERS[@]}"; do
        if ! grep -Eq "ff_${item}_demuxer" "${BUILD_DIR}/libavformat/demuxer_list.c"; then
            echo "FATAL: Required FFmpeg demuxer '${item}' is NOT enabled!" >&2
            exit 1
        fi
    done

    for item in "${REQUIRED_PARSERS[@]}"; do
        if ! grep -Eq "ff_${item}_parser" "${BUILD_DIR}/libavcodec/parser_list.c"; then
            echo "FATAL: Required FFmpeg parser '${item}' is NOT enabled!" >&2
            exit 1
        fi
    done

    for item in "${REQUIRED_DECODERS[@]}"; do
        if ! grep -Eq "ff_${item}_decoder" "${BUILD_DIR}/libavcodec/codec_list.c"; then
            echo "FATAL: Required FFmpeg decoder '${item}' is NOT enabled!" >&2
            exit 1
        fi
    done

    echo "    PASS: All ${#REQUIRED_DEMUXERS[@]} demuxers, ${#REQUIRED_PARSERS[@]} parsers, and ${#REQUIRED_DECODERS[@]} decoders verified enabled."
}

build_for_abi() {
    local ABI="$1"
    local ARCH=""
    local CPU=""
    local TRIPLE=""
    local EXTRA_FFMPEG_FLAGS=""
    local EXTRA_LDFLAGS=""

    case "${ABI}" in
        arm64-v8a)
            ARCH="aarch64"
            CPU="armv8-a"
            TRIPLE="aarch64-linux-android"
            EXTRA_LDFLAGS="-Wl,-z,max-page-size=16384"
            ;;
        armeabi-v7a)
            ARCH="arm"
            CPU="armv7-a"
            TRIPLE="armv7a-linux-androideabi"
            EXTRA_FFMPEG_FLAGS="--enable-neon --enable-thumb"
            ;;
        x86_64)
            ARCH="x86_64"
            CPU="x86-64"
            TRIPLE="x86_64-linux-android"
            EXTRA_FFMPEG_FLAGS="--disable-x86asm"
            EXTRA_LDFLAGS="-Wl,-z,max-page-size=16384"
            ;;
        *)
            echo "Unsupported ABI: ${ABI}" >&2
            exit 1
            ;;
    esac

    local PREFIX="${WORK_DIR}/out/${ABI}"
    mkdir -p "${PREFIX}"

    echo "==> [3/4] Building FFmpeg ${FFMPEG_VER} (independent audio-only) for ${ABI}..."
    local FF_BUILD="${WORK_DIR}/build-ffmpeg-${ABI}"
    rm -rf "${FF_BUILD}" && mkdir -p "${FF_BUILD}"
    pushd "${FF_BUILD}" >/dev/null

    "${WORK_DIR}/ffmpeg-${FFMPEG_VER}/configure" \
        --prefix="${PREFIX}" \
        --target-os=android \
        --arch="${ARCH}" \
        --cpu="${CPU}" \
        --enable-cross-compile \
        --cc="${TOOLCHAIN}/bin/${TRIPLE}${API_LEVEL}-clang" \
        --cxx="${TOOLCHAIN}/bin/${TRIPLE}${API_LEVEL}-clang++" \
        --ar="${TOOLCHAIN}/bin/llvm-ar" \
        --ranlib="${TOOLCHAIN}/bin/llvm-ranlib" \
        --nm="${TOOLCHAIN}/bin/llvm-nm" \
        --strip="${TOOLCHAIN}/bin/llvm-strip" \
        --sysroot="${TOOLCHAIN}/sysroot" \
        --extra-cflags="-fPIC -Os -ffunction-sections -fdata-sections" \
        --extra-ldflags="${EXTRA_LDFLAGS}" \
        --enable-static \
        --disable-shared \
        --enable-pic \
        --disable-programs \
        --disable-doc \
        --disable-debug \
        --disable-network \
        --disable-avdevice \
        --disable-avfilter \
        --disable-swscale \
        --disable-postproc \
        --disable-mediacodec \
        --disable-jni \
        --disable-vulkan \
        --disable-hwaccels \
        --disable-everything \
        --enable-zlib \
        --enable-protocol=file \
        --enable-demuxer="$(join_by_comma "${REQUIRED_DEMUXERS[@]}")" \
        --enable-parser="$(join_by_comma "${REQUIRED_PARSERS[@]}")" \
        --enable-decoder="$(join_by_comma "${REQUIRED_DECODERS[@]}")" \
        --enable-bsf="$(join_by_comma "${REQUIRED_BSFS[@]}")" \
        ${EXTRA_FFMPEG_FLAGS}

    verify_ffmpeg_enabled_lists "${FF_BUILD}"

    make -j"${NPROC}"
    make install
    popd >/dev/null

    for lib in libavformat.a libavcodec.a libswresample.a libavutil.a; do
        if [[ ! -s "${PREFIX}/lib/${lib}" ]]; then
            echo "FATAL: Expected static library ${PREFIX}/lib/${lib} was not produced!" >&2
            exit 1
        fi
    done

    echo "==> [4/4] Building TagLib ${TAGLIB_VER} for ${ABI}..."
    local TAG_BUILD="${WORK_DIR}/build-taglib-${ABI}"
    rm -rf "${TAG_BUILD}" && mkdir -p "${TAG_BUILD}"
    "${CMAKE_BIN}" -S "${WORK_DIR}/taglib-${TAGLIB_VER}" -B "${TAG_BUILD}" \
        -DCMAKE_TOOLCHAIN_FILE="${ANDROID_NDK_HOME}/build/cmake/android.toolchain.cmake" \
        -DANDROID_ABI="${ABI}" \
        -DANDROID_PLATFORM="android-${API_LEVEL}" \
        -DANDROID_STL=c++_shared \
        -DCMAKE_BUILD_TYPE=Release \
        -DCMAKE_C_FLAGS="-Os -ffunction-sections -fdata-sections" \
        -DCMAKE_CXX_FLAGS="-Os -ffunction-sections -fdata-sections" \
        -DBUILD_SHARED_LIBS=OFF \
        -DBUILD_TESTING=OFF \
        -DBUILD_EXAMPLES=OFF \
        -DWITH_ZLIB=ON \
        -Dutf8cpp_INCLUDE_DIR="${WORK_DIR}/utfcpp-${UTFCPP_VER}/source" \
        -DCMAKE_INSTALL_PREFIX="${PREFIX}"

    "${CMAKE_BIN}" --build "${TAG_BUILD}" --parallel "${NPROC}"
    "${CMAKE_BIN}" --install "${TAG_BUILD}"

    if [[ ! -s "${PREFIX}/lib/libtag.a" ]]; then
        echo "FATAL: Expected static library ${PREFIX}/lib/libtag.a was not produced!" >&2
        exit 1
    fi

    mkdir -p "${AUDIO_PREBUILT}/${ABI}" "${META_PREBUILT}/${ABI}"
    cp -R "${PREFIX}/include" "${AUDIO_PREBUILT}/${ABI}/"
    cp -R "${PREFIX}/lib" "${AUDIO_PREBUILT}/${ABI}/"
    cp -R "${PREFIX}/include" "${META_PREBUILT}/${ABI}/"
    cp -R "${PREFIX}/lib" "${META_PREBUILT}/${ABI}/"

    echo "    Installed verified static libraries for ${ABI}:"
    ls -lh "${AUDIO_PREBUILT}/${ABI}/lib/"*.a
}

for ABI in "${ABIS[@]}"; do
    build_for_abi "${ABI}"
done

echo "SUCCESS: All requested ABIs (${ABIS[*]}) built and verified."
