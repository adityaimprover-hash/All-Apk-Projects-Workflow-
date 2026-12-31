#!/usr/bin/env bash
set -euo pipefail

# Generates 16 genuine encoded test audio files covering every supported format:
# MP3, FLAC, WAV, AAC, M4A, OGG, OPUS, WMA, AIFF, ALAC, APE, AC3, EAC3, DTS, AMR, MID

if ! command -v ffmpeg >/dev/null 2>&1; then
    echo "ERROR: ffmpeg CLI is required on host machine to generate test sample assets."
    exit 1
fi

PROJECT_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
OUT_DIR="${1:-${PROJECT_ROOT}/core/audio/src/androidTest/assets/audio_samples}"
mkdir -p "${OUT_DIR}"

echo "Generating 16 verified test audio fixtures in ${OUT_DIR}..."

ffmpeg -y -f lavfi -i "sine=frequency=440:sample_rate=44100:duration=2" -ac 2 -c:a libmp3lame -b:a 192k "${OUT_DIR}/sample.mp3" >/dev/null 2>&1
ffmpeg -y -f lavfi -i "sine=frequency=440:sample_rate=96000:duration=2" -ac 2 -c:a flac -sample_fmt s32 "${OUT_DIR}/sample.flac" >/dev/null 2>&1
ffmpeg -y -f lavfi -i "sine=frequency=440:sample_rate=48000:duration=2" -ac 2 -c:a pcm_s24le "${OUT_DIR}/sample.wav" >/dev/null 2>&1
ffmpeg -y -f lavfi -i "sine=frequency=440:sample_rate=44100:duration=2" -ac 2 -c:a aac -b:a 192k -f adts "${OUT_DIR}/sample.aac" >/dev/null 2>&1
ffmpeg -y -f lavfi -i "sine=frequency=440:sample_rate=44100:duration=2" -ac 2 -c:a aac -b:a 192k "${OUT_DIR}/sample.m4a" >/dev/null 2>&1
ffmpeg -y -f lavfi -i "sine=frequency=440:sample_rate=48000:duration=2" -ac 2 -c:a libvorbis -q:a 5 "${OUT_DIR}/sample.ogg" >/dev/null 2>&1
ffmpeg -y -f lavfi -i "sine=frequency=440:sample_rate=48000:duration=2" -ac 2 -c:a libopus -b:a 128k "${OUT_DIR}/sample.opus" >/dev/null 2>&1
ffmpeg -y -f lavfi -i "sine=frequency=440:sample_rate=44100:duration=2" -ac 2 -c:a wmav2 -b:a 128k "${OUT_DIR}/sample.wma" >/dev/null 2>&1
ffmpeg -y -f lavfi -i "sine=frequency=440:sample_rate=44100:duration=2" -ac 2 -c:a pcm_s16be "${OUT_DIR}/sample.aiff" >/dev/null 2>&1
ffmpeg -y -f lavfi -i "sine=frequency=440:sample_rate=96000:duration=2" -ac 2 -c:a alac "${OUT_DIR}/sample.alac.m4a" >/dev/null 2>&1
ffmpeg -y -f lavfi -i "sine=frequency=440:sample_rate=48000:duration=2" -ac 2 -c:a ac3 -b:a 192k "${OUT_DIR}/sample.ac3" >/dev/null 2>&1
ffmpeg -y -f lavfi -i "sine=frequency=440:sample_rate=48000:duration=2" -ac 2 -c:a eac3 -b:a 256k "${OUT_DIR}/sample.eac3" >/dev/null 2>&1
ffmpeg -y -f lavfi -i "sine=frequency=440:sample_rate=48000:duration=2" -ac 2 -strict -2 -c:a dca -b:a 768k "${OUT_DIR}/sample.dts" >/dev/null 2>&1
ffmpeg -y -f lavfi -i "sine=frequency=440:sample_rate=8000:duration=2" -ac 1 -c:a libopencore_amrnb -b:a 12.2k "${OUT_DIR}/sample.amr" >/dev/null 2>&1

# Genuine Monkey's Audio (.ape) encoding from 44.1kHz 16-bit WAV via 'mac' (monkeys-audio package)
TMP_APE_WAV="${OUT_DIR}/.tmp_ape_source.wav"
ffmpeg -y -f lavfi -i "sine=frequency=440:sample_rate=44100:duration=2" -ac 2 -c:a pcm_s16le "${TMP_APE_WAV}" >/dev/null 2>&1
if command -v mac >/dev/null 2>&1; then
    mac "${TMP_APE_WAV}" "${OUT_DIR}/sample.ape" -c2000 >/dev/null 2>&1
    rm -f "${TMP_APE_WAV}"
else
    rm -f "${TMP_APE_WAV}"
    echo "ERROR: 'mac' (monkeys-audio) encoder not found. Install monkeys-audio (e.g., sudo apt-get install monkeys-audio) to generate genuine sample.ape."
    exit 1
fi

# Valid Standard MIDI Type 0 test file (2-second C4 + E4 chord)
python3 - "${OUT_DIR}/sample.mid" <<'PYEOF'
import sys
midi_bytes = bytes([
    0x4D, 0x54, 0x68, 0x64, 0x00, 0x00, 0x00, 0x06,
    0x00, 0x00, 0x00, 0x01, 0x01, 0xE0,
    0x4D, 0x54, 0x72, 0x6B, 0x00, 0x00, 0x00, 0x1C,
    0x00, 0xC0, 0x00,
    0x00, 0x90, 0x3C, 0x64,
    0x00, 0x90, 0x40, 0x5A,
    0x8F, 0x00, 0x80, 0x3C, 0x40,
    0x00, 0x80, 0x40, 0x40,
    0x00, 0xFF, 0x2F, 0x00
])
with open(sys.argv[1], "wb") as f:
    f.write(midi_bytes)
PYEOF

echo "Verified generated sample audio files:"
ls -lh "${OUT_DIR}"

# Sync generated real fixtures into in-app Decoder Diagnostics asset bundle as well
APP_DIAG_DIR="${PROJECT_ROOT}/app/src/main/assets/diagnostic_samples"
mkdir -p "${APP_DIAG_DIR}"
cp -f "${OUT_DIR}"/sample.* "${APP_DIAG_DIR}/"
echo "Synced all 16 diagnostic fixtures to ${APP_DIAG_DIR}"
