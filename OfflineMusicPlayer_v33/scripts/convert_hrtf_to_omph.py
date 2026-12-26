#!/usr/bin/env python3
"""
Converts a legally licensed measured HRTF dataset (AES69 .sofa or SADIE II .wav directory)
into OfflineMusicPlayer's documented OMPH v1 binary multi-position HRIR pack format.

Standard 7 Virtual Speaker Positions (anti-clockwise azimuth: +left, -right; +elevation up):
  0: Center         (azi    0.0 deg, ele  0.0 deg)
  1: Front Left     (azi  +30.0 deg, ele  0.0 deg)
  2: Front Right    (azi  -30.0 deg, ele  0.0 deg)
  3: Surround Left  (azi +110.0 deg, ele  0.0 deg)
  4: Surround Right (azi -110.0 deg, ele  0.0 deg)
  5: Height Left    (azi  +45.0 deg, ele +35.0 deg)
  6: Height Right   (azi  -45.0 deg, ele +35.0 deg)
"""

import argparse
import glob
import math
import os
import re
import struct
import sys
import wave

TARGET_POSITIONS = [
    (0.0, 0.0),
    (30.0, 0.0),
    (-30.0, 0.0),
    (110.0, 0.0),
    (-110.0, 0.0),
    (45.0, 35.0),
    (-45.0, 35.0),
]

PROVENANCE_MEASURED = 1
PROVENANCE_SYNTHETIC = 2


def angular_dist_deg(a1, e1, a2, e2):
    a1r, e1r = math.radians(a1), math.radians(e1)
    a2r, e2r = math.radians(a2), math.radians(e2)
    x1, y1, z1 = math.cos(e1r) * math.cos(a1r), math.cos(e1r) * math.sin(a1r), math.sin(e1r)
    x2, y2, z2 = math.cos(e2r) * math.cos(a2r), math.cos(e2r) * math.sin(a2r), math.sin(e2r)
    dot = max(-1.0, min(1.0, x1 * x2 + y1 * y2 + z1 * z2))
    return math.degrees(math.acos(dot))


def read_stereo_wav(path):
    with wave.open(path, "rb") as w:
        ch = w.getnchannels()
        sr = w.getframerate()
        sw = w.getsampwidth()
        n = w.getnframes()
        raw = w.readframes(n)
    if ch != 2:
        raise ValueError(f"Expected stereo WAV, got {ch} channels in {path}")
    left, right = [], []
    if sw == 2:
        vals = struct.unpack(f"<{n * 2}h", raw)
        for i in range(n):
            left.append(vals[i * 2] / 32768.0)
            right.append(vals[i * 2 + 1] / 32768.0)
    elif sw == 3:
        for i in range(n):
            off = i * 6
            for ch_idx, dst in ((0, left), (3, right)):
                b0, b1, b2 = raw[off + ch_idx], raw[off + ch_idx + 1], raw[off + ch_idx + 2]
                v = b0 | (b1 << 8) | (b2 << 16)
                if v & 0x800000:
                    v -= 0x1000000
                dst.append(v / 8388608.0)
    else:
        raise ValueError(f"Unsupported WAV sample width {sw * 8}-bit in {path}")
    return sr, left, right


def extract_from_sofa(sofa_path, taps):
    try:
        import h5py  # type: ignore
    except ImportError as exc:
        raise RuntimeError("Converting .sofa requires h5py (`pip install h5py`).") from exc

    with h5py.File(sofa_path, "r") as f:
        sr = int(round(float(f["Data.SamplingRate"][0])))
        positions = f["SourcePosition"][:]  # shape (M, 3): [azi, ele, dist]
        ir_data = f["Data.IR"][:]           # shape (M, 2, N)

    selected = []
    for tgt_azi, tgt_ele in TARGET_POSITIONS:
        tgt_azi_360 = tgt_azi % 360.0
        best_idx = 0
        best_dist = 1e9
        for idx in range(len(positions)):
            d = angular_dist_deg(float(positions[idx][0]), float(positions[idx][1]), tgt_azi_360, tgt_ele)
            if d < best_dist:
                best_dist = d
                best_idx = idx
        l = [float(x) for x in ir_data[best_idx, 0, :taps]]
        r = [float(x) for x in ir_data[best_idx, 1, :taps]]
        l += [0.0] * max(0, taps - len(l))
        r += [0.0] * max(0, taps - len(r))
        selected.append((float(positions[best_idx][0]), float(positions[best_idx][1]), l[:taps], r[:taps], best_dist))
    return sr, selected


def extract_from_sadie_wav_dir(wav_dir, taps):
    # Matches SADIE II filenames like azi_30,0_ele_0,0.wav or azi_330,0_ele_0,0.wav
    pattern = re.compile(r"azi_([+-]?\d+(?:[.,]\d+)?)_ele_([+-]?\d+(?:[.,]\d+)?)", re.IGNORECASE)
    candidates = []
    for path in glob.glob(os.path.join(wav_dir, "**", "*.wav"), recursive=True):
        m = pattern.search(os.path.basename(path))
        if m:
            azi = float(m.group(1).replace(",", "."))
            ele = float(m.group(2).replace(",", "."))
            candidates.append((azi, ele, path))
    if not candidates:
        raise RuntimeError(f"No SADIE II azimuth/elevation WAV files found in {wav_dir}")

    sr_out = None
    selected = []
    for tgt_azi, tgt_ele in TARGET_POSITIONS:
        tgt_azi_360 = tgt_azi % 360.0
        best = min(candidates, key=lambda c: angular_dist_deg(c[0], c[1], tgt_azi_360, tgt_ele))
        dist = angular_dist_deg(best[0], best[1], tgt_azi_360, tgt_ele)
        sr, l, r = read_stereo_wav(best[2])
        if sr_out is None:
            sr_out = sr
        elif sr != sr_out:
            raise RuntimeError(f"Mixed sample rates in WAV folder: {sr} vs {sr_out}")
        l += [0.0] * max(0, taps - len(l))
        r += [0.0] * max(0, taps - len(r))
        selected.append((best[0], best[1], l[:taps], r[:taps], dist))
    return sr_out, selected


def write_omph(out_path, sr, taps, provenance, dataset_name, attribution, selected):
    # Global energy normalization preserves exact measured inter-ear ILD & inter-position relative gains
    max_e = max(
        max(sum(x * x for x in item[2]), sum(x * x for x in item[3]))
        for item in selected
    )
    if max_e < 1e-12:
        raise RuntimeError("Measured HRIR energy is zero; aborting conversion.")
    norm = 1.0 / math.sqrt(max_e)

    name_b = dataset_name.encode("utf-8")[:48].ljust(48, b"\x00")
    attr_b = attribution.encode("utf-8")[:64].ljust(64, b"\x00")
    header = struct.pack("<4sHHIHH", b"OMPH", 1, provenance, sr, len(selected), taps) + name_b + attr_b
    assert len(header) == 128

    os.makedirs(os.path.dirname(os.path.abspath(out_path)), exist_ok=True)
    with open(out_path, "wb") as f:
        f.write(header)
        for azi, ele, l, r, _ in selected:
            f.write(struct.pack("<ff", azi, ele))
            f.write(struct.pack(f"<{taps}f", *(x * norm for x in l)))
            f.write(struct.pack(f"<{taps}f", *(x * norm for x in r)))


def main():
    ap = argparse.ArgumentParser(description="Convert measured SOFA or SADIE II WAV HRTFs to OMPH v1 binary pack.")
    ap.add_argument("--sofa", help="Path to AES69 .sofa file (requires h5py)")
    ap.add_argument("--sadie-wav-dir", help="Path to directory of SADIE II azi_*_ele_*.wav files")
    ap.add_argument("--out", required=True, help="Output .omph file path")
    ap.add_argument("--taps", type=int, default=256, help="Tap count per HRIR (16..256, default 256)")
    ap.add_argument("--name", required=True, help="Dataset name (max 48 bytes)")
    ap.add_argument("--attribution", required=True, help="License & citation summary (max 64 bytes)")
    ap.add_argument("--max-angular-delta", type=float, default=None,
                    help="Fail if the nearest SADIE II grid point for any target position is further than this (deg)")
    args = ap.parse_args()

    if not (16 <= args.taps <= 256):
        sys.exit("Error: --taps must be in [16..256]")

    if args.sofa:
        sr, selected = extract_from_sofa(args.sofa, args.taps)
    elif args.sadie_wav_dir:
        sr, selected = extract_from_sadie_wav_dir(args.sadie_wav_dir, args.taps)
    else:
        sys.exit("Error: specify either --sofa or --sadie-wav-dir")

    if args.max_angular_delta is not None:
        worst = max(d for (_, _, _, _, d) in selected)
        if worst > args.max_angular_delta:
            sys.exit(
                "Error: nearest SADIE II grid point is %.2f deg away from a target position "
                "(limit %.2f deg) — wrong HRIR/BRIR directory or wrong dataset?" % (worst, args.max_angular_delta)
            )

    write_omph(args.out, sr, args.taps, PROVENANCE_MEASURED, args.name, args.attribution, selected)
    print(f"Wrote {args.out}: sr={sr} Hz, positions={len(selected)}, taps={args.taps}, provenance=MEASURED")
    for idx, (azi, ele, _, _, dist) in enumerate(selected):
        print(f"  Pos {idx}: matched azi={azi:.1f} deg, ele={ele:.1f} deg (angular delta={dist:.2f} deg)")


if __name__ == "__main__":
    main()
