#!/usr/bin/env python3
"""Strict verification of the bundled measured SADIE II HRIR packs (OMPH v1).

Checks, for both 44.1 kHz and 48 kHz packs:
  - file exists and is at least 1 KB
  - valid "OMPH" magic, format version 1, provenance == 1 (MEASURED, never synthetic)
  - sample rate matches the expected rate
  - exactly 7 virtual speaker positions
  - exactly 256 taps per ear (left + right)
  - exact file size for that geometry
  - non-empty dataset name + attribution strings in the header
and that LICENSE.txt exists with the University of York SADIE II Apache-2.0 attribution.

Exits non-zero on any failure so the release build stops instead of silently
falling back to the parametric HRTF.
"""

import os
import struct
import sys

MAGIC = b"OMPH"
VERSION = 1
PROVENANCE_MEASURED = 1
EXPECTED_POSITIONS = 7
EXPECTED_TAPS = 256
HEADER_BYTES = 128
EXPECTED_SIZE = HEADER_BYTES + EXPECTED_POSITIONS * (8 + EXPECTED_TAPS * 4 * 2)

ASSET_DIR = os.path.join(
    os.path.dirname(os.path.dirname(os.path.abspath(__file__))),
    "app", "src", "main", "assets", "hrir",
)
TARGETS = [
    ("hrir_measured_44100.omph", 44100),
    ("hrir_measured_48000.omph", 48000),
]

errors = []
lines = []


def check(cond, msg):
    if not cond:
        errors.append(msg)
    return cond


for fname, expected_sr in TARGETS:
    path = os.path.join(ASSET_DIR, fname)
    if not os.path.isfile(path):
        errors.append(f"MISSING: {path}")
        continue
    size = os.path.getsize(path)
    check(size >= 1024, f"{fname}: file too small ({size} bytes)")
    with open(path, "rb") as f:
        header = f.read(HEADER_BYTES)
    if len(header) < HEADER_BYTES:
        errors.append(f"{fname}: header truncated ({len(header)} bytes)")
        continue
    magic, version, provenance, sr, positions, taps = struct.unpack("<4sHHIHH", header[:16])
    name = header[16:64].split(b"\x00", 1)[0].decode("utf-8", "replace")
    attribution = header[64:128].split(b"\x00", 1)[0].decode("utf-8", "replace")

    check(magic == MAGIC, f"{fname}: bad magic {magic!r} (expected b'OMPH')")
    check(version == VERSION, f"{fname}: bad format version {version}")
    check(provenance == PROVENANCE_MEASURED,
          f"{fname}: provenance={provenance} is not MEASURED (1) — synthetic pack rejected")
    check(sr == expected_sr, f"{fname}: sample rate {sr} != expected {expected_sr}")
    check(positions == EXPECTED_POSITIONS,
          f"{fname}: positions={positions} != expected {EXPECTED_POSITIONS}")
    check(taps == EXPECTED_TAPS, f"{fname}: taps={taps} != expected {EXPECTED_TAPS}")
    check(size == EXPECTED_SIZE,
          f"{fname}: size {size} != expected {EXPECTED_SIZE} for {EXPECTED_POSITIONS} positions x {EXPECTED_TAPS} taps")
    check(len(name.strip()) > 0, f"{fname}: empty dataset name in header")
    check(len(attribution.strip()) > 0, f"{fname}: empty attribution in header")
    check("SADIE" in name.upper(), f"{fname}: dataset name does not mention SADIE ({name!r})")
    check("SADIE" in attribution.upper() or "YORK" in attribution.upper(),
          f"{fname}: attribution does not reference SADIE II / University of York ({attribution!r})")

    lines.append(
        f"[OK] {fname}: size={size} bytes | magic={magic.decode()} | version={version} | "
        f"provenance={provenance} (MEASURED) | sr={sr} Hz | positions={positions} | taps={taps}/ear | "
        f"name='{name}' | attribution='{attribution}'"
    )

# LICENSE.txt + attribution
lic_path = os.path.join(ASSET_DIR, "LICENSE.txt")
if not os.path.isfile(lic_path):
    errors.append(f"MISSING: {lic_path}")
else:
    lic = open(lic_path, "r", encoding="utf-8", errors="replace").read()
    check(len(lic) > 40, "LICENSE.txt: too short")
    check("Apache" in lic, "LICENSE.txt: missing Apache License 2.0 mention")
    check("SADIE" in lic.upper(), "LICENSE.txt: missing SADIE II attribution")
    check("University of York" in lic, "LICENSE.txt: missing University of York attribution")
    check("zenodo" in lic.lower(), "LICENSE.txt: missing Zenodo DOI reference")
    lines.append(f"[OK] LICENSE.txt present ({len(lic)} chars, Apache-2.0 + University of York SADIE II attribution)")

report = "\n".join(lines) + "\n"
print(report, end="")

if errors:
    print("\nMEASURED HRIR ASSET VERIFICATION FAILED:", file=sys.stderr)
    for e in errors:
        print("  - " + e, file=sys.stderr)
    sys.exit(1)

print("\nMEASURED HRIR ASSET VERIFICATION PASSED: both OMPH packs valid "
      "(OMPH v1, MEASURED provenance, 7 positions, 256 taps/ear) + LICENSE.txt attribution present.")
