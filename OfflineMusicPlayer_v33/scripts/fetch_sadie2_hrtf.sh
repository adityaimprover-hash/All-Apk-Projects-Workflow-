#!/usr/bin/env bash
set -euo pipefail

# Downloads the official University of York SADIE II Database v2-2 Subject D1 (KU100, Apache License 2.0)
# from Zenodo (DOI: 10.5281/zenodo.12092466; fallback V2-1: 10886409), converts 44.1 kHz and 48 kHz
# measured HRIRs into OfflineMusicPlayer's 7-position OMPH v1 binary packs, and writes LICENSE.txt.

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
PROJECT_ROOT="$(cd "${SCRIPT_DIR}/.." && pwd)"
ASSET_DIR="${PROJECT_ROOT}/app/src/main/assets/hrir"
TMP_DIR="${PROJECT_ROOT}/build/sadie2_tmp"

mkdir -p "${ASSET_DIR}" "${TMP_DIR}"

SADIE_V22_URL="https://zenodo.org/records/12092466/files/D1.zip?download=1"
SADIE_V21_URL="https://zenodo.org/records/10886409/files/D1.zip?download=1"
ZIP_FILE="${TMP_DIR}/D1.zip"

echo "=== Downloading SADIE II v2-2 Subject D1 (KU100, Apache-2.0) from Zenodo ==="
if ! curl -fL --retry 3 --retry-delay 2 "${SADIE_V22_URL}" -o "${ZIP_FILE}"; then
    echo "Primary v2-2 Zenodo download failed; trying v2-1 Zenodo mirror..."
    curl -fL --retry 3 --retry-delay 2 "${SADIE_V21_URL}" -o "${ZIP_FILE}"
fi

echo "=== Extracting SADIE II Subject D1 HRIR WAV files ==="
rm -rf "${TMP_DIR}/D1"
unzip -qo "${ZIP_FILE}" -d "${TMP_DIR}/D1"

# IMPORTANT: D1.zip ships BOTH D1_HRIR_WAV (head-related impulse responses, 10 deg grid) and
# D1_BRIR_WAV (binaural ROOM impulse responses, 45 deg grid, includes room reflections).
# We must use the HRIR set only. `find | head -n 1` is not deterministic across unzip orders,
# so select the HRIR tree explicitly and fail loudly if it is missing.
WAV_44K="$(find "${TMP_DIR}/D1" -type d -path "*D1_HRIR_WAV*" -iname "*44K*16bit*" | sort | head -n 1)"
WAV_48K="$(find "${TMP_DIR}/D1" -type d -path "*D1_HRIR_WAV*" -iname "*48K*24bit*" | sort | head -n 1)"

if [ -z "${WAV_44K}" ] || [ -z "${WAV_48K}" ]; then
    echo "ERROR: Could not locate 44K/48K D1_HRIR_WAV directories inside D1.zip" >&2
    exit 1
fi
if [[ "${WAV_44K}" != *D1_HRIR_WAV* || "${WAV_48K}" != *D1_HRIR_WAV* ]]; then
    echo "ERROR: Selected WAV directory is not the SADIE II HRIR set: ${WAV_44K} / ${WAV_48K}" >&2
    exit 1
fi
echo "Using HRIR WAV directories: ${WAV_44K} | ${WAV_48K}"

python3 "${SCRIPT_DIR}/convert_hrtf_to_omph.py" \
    --sadie-wav-dir "${WAV_44K}" \
    --out "${ASSET_DIR}/hrir_measured_44100.omph" \
    --taps 256 \
    --max-angular-delta 5.0 \
    --name "SADIE II v2-2 Subject D1 (KU100)" \
    --attribution "Univ. of York SADIE II (Apache-2.0, DOI:10.3390/app8112029)"

python3 "${SCRIPT_DIR}/convert_hrtf_to_omph.py" \
    --sadie-wav-dir "${WAV_48K}" \
    --out "${ASSET_DIR}/hrir_measured_48000.omph" \
    --taps 256 \
    --max-angular-delta 5.0 \
    --name "SADIE II v2-2 Subject D1 (KU100)" \
    --attribution "Univ. of York SADIE II (Apache-2.0, DOI:10.3390/app8112029)"

cat <<'EOF' > "${ASSET_DIR}/LICENSE.txt"
SADIE II Binaural Database (Release v2-2, June 18, 2024) — Subject D1 (Neumann KU100 Mannequin)
License: Apache License, Version 2.0 (https://www.apache.org/licenses/LICENSE-2.0)
Commercial use, modification, and redistribution are permitted with attribution.

Copyright University of York (The Audio Lab, Department of Electronic Engineering, University of York, UK)
Official Dataset Page: https://www.york.ac.uk/sadie-project/database.html
Official Zenodo Distribution: https://zenodo.org/records/12092466 (DOI: 10.5281/zenodo.12092466)
Academic Citation: C. Armstrong, L. Thresh, D. Murphy, and G. Kearney, "A Perceptual Evaluation of
Individual and Non-Individual HRTFs: A Case Study of the SADIE II Database," Applied Sciences,
8(11), 2029, 2018. DOI: https://doi.org/10.3390/app8112029

Derivation Notice: hrir_measured_44100.omph and hrir_measured_48000.omph extract 7 virtual speaker
directions (Center 0/0, FL +30/0, FR -30/0, SL +110/0, SR -110/0, HL +45/+35, HR -45/+35, 256 taps)
from SADIE II Subject D1 HRIRs using scripts/convert_hrtf_to_omph.py with global energy normalization.
EOF

echo "=== Installed measured SADIE II v2-2 HRIR packs into ${ASSET_DIR} ==="
ls -lh "${ASSET_DIR}"
if command -v sha256sum >/dev/null 2>&1; then
    sha256sum "${ASSET_DIR}/hrir_measured_44100.omph" "${ASSET_DIR}/hrir_measured_48000.omph"
fi
