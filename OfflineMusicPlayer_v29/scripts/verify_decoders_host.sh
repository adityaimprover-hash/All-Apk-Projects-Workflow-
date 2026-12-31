#!/usr/bin/env bash
set -euo pipefail

# Compiles FFmpeg 7.1 for the host using the EXACT same audio-only configure flags as Android,
# builds core/audio/src/main/cpp/decoder_selftest_cli.cpp with TinySoundFont,
# and executes real PCM decoding + RMS + seek verification across all 16 sample formats.

PROJECT_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
WORK_DIR="${PROJECT_ROOT}/third_party"
HOST_PREFIX="${WORK_DIR}/out/host"
FFMPEG_VER="7.1"
TSF_DIR="${PROJECT_ROOT}/core/audio/src/main/cpp/prebuilt/third_party/tinysoundfont"
SAMPLES_DIR="${PROJECT_ROOT}/core/audio/src/androidTest/assets/audio_samples"
SF2_PATH="${PROJECT_ROOT}/app/src/main/assets/soundfont/gm_compact.sf2"
REPORT_OUT="${PROJECT_ROOT}/decoder_verification_report.md"

NPROC="$(nproc 2>/dev/null || sysctl -n hw.ncpu || echo 4)"

mkdir -p "${WORK_DIR}" "${HOST_PREFIX}" "${TSF_DIR}"

if [[ ! -s "${TSF_DIR}/tsf.h" ]]; then
    curl -fsSL "https://raw.githubusercontent.com/schellingb/TinySoundFont/master/tsf.h" -o "${TSF_DIR}/tsf.h"
fi
if [[ ! -s "${TSF_DIR}/tml.h" ]]; then
    curl -fsSL "https://raw.githubusercontent.com/schellingb/TinySoundFont/master/tml.h" -o "${TSF_DIR}/tml.h"
fi

if [[ ! -d "${WORK_DIR}/ffmpeg-${FFMPEG_VER}" ]]; then
    curl -fsSL "https://ffmpeg.org/releases/ffmpeg-${FFMPEG_VER}.tar.xz" -o "${WORK_DIR}/ffmpeg.tar.xz"
    tar -xf "${WORK_DIR}/ffmpeg.tar.xz" -C "${WORK_DIR}"
fi

if [[ ! -s "${HOST_PREFIX}/lib/libavcodec.a" ]]; then
    FF_HOST_BUILD="${WORK_DIR}/build-ffmpeg-host"
    rm -rf "${FF_HOST_BUILD}" && mkdir -p "${FF_HOST_BUILD}"
    pushd "${FF_HOST_BUILD}" >/dev/null
    "${WORK_DIR}/ffmpeg-${FFMPEG_VER}/configure" \
        --prefix="${HOST_PREFIX}" \
        --enable-static \
        --disable-shared \
        --disable-programs \
        --disable-doc \
        --disable-debug \
        --disable-network \
        --disable-avdevice \
        --disable-avfilter \
        --disable-swscale \
        --disable-postproc \
        --disable-hwaccels \
        --disable-x86asm \
        --disable-everything \
        --enable-zlib \
        --enable-protocol=file \
        --enable-demuxer=mp3,flac,wav,aac,mov,ogg,asf,asf_o,xwma,aiff,ape,ac3,eac3,dts,dtshd,amr \
        --enable-parser=mpegaudio,flac,aac,aac_latm,vorbis,opus,ac3,dca \
        --enable-decoder=mp3,mp3float,mp2,mp2float,flac,pcm_s16le,pcm_s16be,pcm_s24le,pcm_s24be,pcm_s32le,pcm_s32be,pcm_f32le,pcm_f32be,pcm_f64le,pcm_f64be,pcm_u8,pcm_s8,pcm_alaw,pcm_mulaw,adpcm_ms,adpcm_ima_wav,aac,aac_fixed,aac_latm,alac,vorbis,opus,wmav1,wmav2,wmapro,wmalossless,wmavoice,ape,ac3,ac3_fixed,eac3,dca,amrnb,amrwb \
        --enable-bsf=aac_adtstoasc,dca_core
    make -j"${NPROC}"
    make install
    popd >/dev/null
fi

CLI_BIN="${WORK_DIR}/decoder_selftest_cli"
g++ -std=c++17 -O2 \
    -DHAVE_FFMPEG=1 \
    -DHAVE_TINYSOUNDFONT=1 \
    -I"${PROJECT_ROOT}/core/audio/src/main/cpp" \
    -I"${HOST_PREFIX}/include" \
    -I"${TSF_DIR}" \
    "${PROJECT_ROOT}/core/audio/src/main/cpp/decoder_selftest_cli.cpp" \
    -Wl,--start-group \
    "${HOST_PREFIX}/lib/libavformat.a" \
    "${HOST_PREFIX}/lib/libavcodec.a" \
    "${HOST_PREFIX}/lib/libswresample.a" \
    "${HOST_PREFIX}/lib/libavutil.a" \
    -Wl,--end-group \
    -lz -lm -lpthread \
    -o "${CLI_BIN}"

"${CLI_BIN}" "${SAMPLES_DIR}" "${SF2_PATH}" "${REPORT_OUT}"
cat "${REPORT_OUT}"
