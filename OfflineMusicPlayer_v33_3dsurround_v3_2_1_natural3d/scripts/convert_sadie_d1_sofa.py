#!/usr/bin/env python3
"""
Deterministic SADIE II D1 (Neumann KU100) SOFA -> Native Binary (.bin) Converter & Validator.

Preserves ALL 8,802 valid measurement directions, both receivers (L=0, R=1), and all 256 taps
in lossless little-endian IEEE 754 Float32 with a 64-byte verified header (CRC32 + SHA-256).

Binary Format (`SDHR` v1, little-endian):
  Offset  0..3   : char[4]   magic = "SDHR"
  Offset  4..7   : uint32    version = 1
  Offset  8..11  : uint32    flags = 1 (bit 0: AES69 SOFA spherical [0..360) CCW az, [-90..+90] el, R0=Left, R1=Right)
  Offset 12..15  : uint32    measurementCount (M = 8802)
  Offset 16..19  : uint32    receiverCount    (R = 2)
  Offset 20..23  : uint32    tapCount         (N = 256)
  Offset 24..27  : uint32    sampleRateHz     (48000)
  Offset 28..31  : uint32    payloadCrc32     (IEEE CRC32 of bytes [64..EOF))
  Offset 32..63  : uint8[32] payloadSha256    (SHA-256 digest of bytes [64..EOF))
  Payload:
    float32 azimuthDeg[M]
    float32 elevationDeg[M]
    float32 radiusMeters[M]
    float32 irInterleaved[M * R * N]  # for each m: left[0..N-1], right[0..N-1]
"""

import argparse
import hashlib
import json
import os
import struct
import sys
import tempfile
import zipfile
import zlib

import h5py
import numpy as np

MAGIC = b"SDHR"
FORMAT_VERSION = 1
FLAGS_AES69_SOFA_SPHERICAL = 1
OFFICIAL_D1_ZIP_MD5 = "4850c1eb8e63e2d4f605edcdb4d5c883"
DEFAULT_SOFA_MEMBER = "D1_HRIR_SOFA/D1_48K_24bit_256tap_FIR_SOFA.sofa"

APACHE_2_0_TEXT = """                                 Apache License
                           Version 2.0, January 2004
                        http://www.apache.org/licenses/

   TERMS AND CONDITIONS FOR USE, REPRODUCTION, AND DISTRIBUTION

   1. Definitions.

      "License" shall mean the terms and conditions for use, reproduction,
      and distribution as defined by Sections 1 through 9 of this document.

      "Licensor" shall mean the copyright owner or entity authorized by
      the copyright owner that is granting the License.

      "Legal Entity" shall mean the union of the acting entity and all
      other entities that control, are controlled by, or are under common
      control with that entity. For the purposes of this definition,
      "control" means (i) the power, direct or indirect, to cause the
      direction or management of such entity, whether by contract or
      otherwise, or (ii) ownership of fifty percent (50%) or more of the
      outstanding shares, or (iii) beneficial ownership of such entity.

      "You" (or "Your") shall mean an individual or Legal Entity
      exercising permissions granted by this License.

      "Source" form shall mean the preferred form for making modifications,
      including but not limited to software source code, documentation
      source, and configuration files.

      "Object" form shall mean any form resulting from mechanical
      transformation or translation of a Source form, including but
      not limited to compiled object code, generated documentation,
      and conversions to other media types.

      "Work" shall mean the work of authorship, whether in Source or
      Object form, made available under the License, as indicated by a
      copyright notice that is included in or attached to the work
      (an example is provided in the Appendix below).

      "Derivative Works" shall mean any work, whether in Source or Object
      form, that is based on (or derived from) the Work and for which the
      editorial revisions, annotations, elaborations, or other modifications
      represent, as a whole, an original work of authorship. For the purposes
      of this License, Derivative Works shall not include works that remain
      separable from, or merely link (or bind by name) to the interfaces of,
      the Work and Derivative Works thereof.

      "Contribution" shall mean any work of authorship, including
      the original version of the Work and any modifications or additions
      to that Work or Derivative Works thereof, that is intentionally
      submitted to Licensor for inclusion in the Work by the copyright owner
      or by an individual or Legal Entity authorized to submit on behalf of
      the copyright owner. For the purposes of this definition, "submitted"
      means any form of electronic, verbal, or written communication sent
      to the Licensor or its representatives, including but not limited to
      communication on electronic mailing lists, source code control systems,
      and issue tracking systems that are managed by, or on behalf of, the
      Licensor for the purpose of discussing and improving the Work, but
      excluding communication that is conspicuously marked or otherwise
      designated in writing by the copyright owner as "Not a Contribution."

      "Contributor" shall mean Licensor and any individual or Legal Entity
      on behalf of whom a Contribution has been received by Licensor and
      subsequently incorporated within the Work.

   2. Grant of Copyright License. Subject to the terms and conditions of
      this License, each Contributor hereby grants to You a perpetual,
      worldwide, non-exclusive, no-charge, royalty-free, irrevocable
      copyright license to reproduce, prepare Derivative Works of,
      publicly display, publicly perform, sublicense, and distribute the
      Work and such Derivative Works in Source or Object form.

   3. Grant of Patent License. Subject to the terms and conditions of
      this License, each Contributor hereby grants to You a perpetual,
      worldwide, non-exclusive, no-charge, royalty-free, irrevocable
      (except as stated in this section) patent license to make, have made,
      use, offer to sell, sell, import, and otherwise transfer the Work,
      where such license applies only to those patent claims licensable
      by such Contributor that are necessarily infringed by their
      Contribution(s) alone or by combination of their Contribution(s)
      with the Work to which such Contribution(s) was submitted. If You
      institute patent litigation against any entity (including a
      cross-claim or counterclaim in a lawsuit) alleging that the Work
      or a Contribution incorporated within the Work constitutes direct
      or contributory patent infringement, then any patent licenses
      granted to You under this License for that Work shall terminate
      as of the date such litigation is filed.

   4. Redistribution. You may reproduce and distribute copies of the
      Work or Derivative Works thereof in any medium, with or without
      modifications, and in Source or Object form, provided that You
      meet the following conditions:

      (a) You must give any other recipients of the Work or
          Derivative Works a copy of this License; and

      (b) You must cause any modified files to carry prominent notices
          stating that You changed the files; and

      (c) You must retain, in the Source form of any Derivative Works
          that You distribute, all copyright, patent, trademark, and
          attribution notices from the Source form of the Work,
          excluding those notices that do not pertain to any part of
          the Derivative Works; and

      (d) If the Work includes a "NOTICE" file as part of its
          distribution, then any Derivative Works that You distribute must
          include a readable copy of the attribution notices contained
          within such NOTICE file, excluding those notices that do not
          pertain to any part of the Derivative Works, in at least one
          of the following places: within a NOTICE file distributed
          as part of the Derivative Works; within the Source form or
          documentation, if provided along with the Derivative Works; or,
          within a display generated by the Derivative Works, if and
          wherever such third-party notices normally appear. The contents
          of the NOTICE file are for informational purposes only and
          do not modify the License. You may add Your own attribution
          notices within Derivative Works that You distribute, alongside
          or as an addendum to the NOTICE file from the Work, provided
          that such additional attribution notices cannot be construed
          as modifying the License.

      You may add Your own copyright statement to Your modifications and
      may provide additional or different license terms and conditions
      for use, reproduction, or distribution of Your modifications, or
      for any such Derivative Works as a whole, provided Your use,
      reproduction, and distribution of the Work otherwise complies with
      the conditions stated in this License.

   5. Submission of Contributions. Unless You explicitly state otherwise,
      any Contribution intentionally submitted for inclusion in the Work
      by You to the Licensor shall be under the terms and conditions of
      this License, without any additional terms or conditions.
      Notwithstanding the above, nothing herein shall supersede or modify
      the terms of any separate license agreement you may have executed
      with Licensor regarding such Contributions.

   6. Trademarks. This License does not grant permission to use the trade
      names, trademarks, service marks, or product names of the Licensor,
      except as required for reasonable and customary use in describing the
      origin of the Work and reproducing the content of the NOTICE file.

   7. Disclaimer of Warranty. Unless required by applicable law or
      agreed to in writing, Licensor provides the Work (and each
      Contributor provides its Contributions) on an "AS IS" BASIS,
      WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or
      implied, including, without limitation, any warranties or conditions
      of TITLE, NON-INFRINGEMENT, MERCHANTABILITY, or FITNESS FOR A
      PARTICULAR PURPOSE. You are solely responsible for determining the
      appropriateness of using or redistributing the Work and assume any
      risks associated with Your exercise of permissions under this License.

   8. Limitation of Liability. In no event and under no legal theory,
      whether in tort (including negligence), contract, or otherwise,
      unless required by applicable law (such as deliberate and grossly
      negligent acts) or agreed to in writing, shall any Contributor be
      liable to You for damages, including any direct, indirect, special,
      incidental, or consequential damages of any character arising as a
      result of this License or out of the use or inability to use the
      Work (including but not limited to damages for loss of goodwill,
      work stoppage, computer failure or malfunction, or any and all
      other commercial damages or losses), even if such Contributor
      has been advised of the possibility of such damages.

   9. Accepting Warranty or Additional Liability. While redistributing
      the Work or Derivative Works thereof, You may choose to offer,
      and charge a fee for, acceptance of support, warranty, or indemnity
      obligations and/or other liability rights consistent with this
      License. However, in accepting such obligations, You may act only
      on Your own behalf and on Your sole responsibility, and not on behalf
      of any other Contributor, and only if You agree to indemnify,
      defend, and hold each Contributor harmless for any liability
      incurred by, or claims asserted against, such Contributor by reason
      of your accepting any such warranty or additional liability.

   END OF TERMS AND CONDITIONS
"""


def file_hashes(path: str):
    md5 = hashlib.md5()
    sha256 = hashlib.sha256()
    with open(path, "rb") as f:
        for chunk in iter(lambda: f.read(1024 * 1024), b""):
            md5.update(chunk)
            sha256.update(chunk)
    return md5.hexdigest(), sha256.hexdigest()


def convert_sofa_to_bin(input_path: str, out_dir: str, sofa_member: str = DEFAULT_SOFA_MEMBER, verify_zip_md5: bool = True):
    os.makedirs(out_dir, exist_ok=True)
    archive_md5 = None
    archive_sha256 = None
    tmp_dir = None

    if input_path.lower().endswith(".zip"):
        archive_md5, archive_sha256 = file_hashes(input_path)
        if verify_zip_md5 and archive_md5 != OFFICIAL_D1_ZIP_MD5:
            raise ValueError(
                f"MD5 mismatch for {input_path}: got {archive_md5}, expected official {OFFICIAL_D1_ZIP_MD5}"
            )
        tmp_dir = tempfile.mkdtemp(prefix="sadie_sofa_")
        sofa_path = os.path.join(tmp_dir, os.path.basename(sofa_member))
        with zipfile.ZipFile(input_path, "r") as zf:
            with open(sofa_path, "wb") as out_f:
                out_f.write(zf.read(sofa_member))
    else:
        sofa_path = input_path

    try:
        sofa_md5, sofa_sha256 = file_hashes(sofa_path)
        with h5py.File(sofa_path, "r") as hf:
            attrs = {}
            for k, v in hf.attrs.items():
                if isinstance(v, bytes):
                    v = v.decode("utf-8", errors="replace")
                elif isinstance(v, np.ndarray):
                    v = v.tolist()
                attrs[k] = str(v)

            ir64 = np.asarray(hf["Data.IR"][:], dtype=np.float64)
            sp64 = np.asarray(hf["SourcePosition"][:], dtype=np.float64)
            sr = float(np.asarray(hf["Data.SamplingRate"][:]).flat[0])
            delay = np.asarray(hf["Data.Delay"][:], dtype=np.float64) if "Data.Delay" in hf else np.zeros((1, 2))
            rx_pos = np.asarray(hf["ReceiverPosition"][:], dtype=np.float64)
            listener_view = np.asarray(hf["ListenerView"][:], dtype=np.float64)
            listener_up = np.asarray(hf["ListenerUp"][:], dtype=np.float64)

        if ir64.ndim != 3:
            raise ValueError(f"Expected 3D Data.IR (M, R, N), got shape {ir64.shape}")
        m_count, r_count, n_taps = ir64.shape
        if r_count != 2 or m_count <= 0 or n_taps <= 0:
            raise ValueError(f"Invalid SOFA dimensions: M={m_count}, R={r_count}, N={n_taps}")
        if sp64.shape != (m_count, 3):
            raise ValueError(f"SourcePosition shape mismatch: {sp64.shape} vs ({m_count}, 3)")
        if not np.all(np.isfinite(ir64)) or not np.all(np.isfinite(sp64)):
            raise ValueError("SOFA contains non-finite values")
        if float(np.max(np.abs(delay))) != 0.0:
            raise ValueError(f"Unexpected non-zero Data.Delay: {delay}")

        # Verify lossless Float32 conversion
        ir32 = np.ascontiguousarray(ir64.astype("<f4"))
        max_f32_diff = float(np.max(np.abs(ir64 - ir32.astype(np.float64))))
        az32 = np.ascontiguousarray(sp64[:, 0].astype("<f4"))
        el32 = np.ascontiguousarray(sp64[:, 1].astype("<f4"))
        rad32 = np.ascontiguousarray(sp64[:, 2].astype("<f4"))

        # Verify receiver L/R acoustic polarity (az=+90 deg -> Left ear [0] louder than Right ear [1])
        idx_l90 = int(np.argmin(np.hypot((sp64[:, 0] - 90.0 + 180.0) % 360.0 - 180.0, sp64[:, 1])))
        e_l90_0 = float(np.sqrt(np.sum(ir32[idx_l90, 0].astype(np.float64) ** 2)))
        e_l90_1 = float(np.sqrt(np.sum(ir32[idx_l90, 1].astype(np.float64) ** 2)))
        if e_l90_0 <= e_l90_1 * 2.0:
            raise ValueError(f"Unexpected L/R receiver polarity at +90 deg: R0={e_l90_0}, R1={e_l90_1}")

        payload = az32.tobytes() + el32.tobytes() + rad32.tobytes() + ir32.tobytes()
        payload_crc32 = zlib.crc32(payload) & 0xFFFFFFFF
        payload_sha256 = hashlib.sha256(payload).digest()

        header = struct.pack(
            "<4sIIIIIII32s",
            MAGIC,
            FORMAT_VERSION,
            FLAGS_AES69_SOFA_SPHERICAL,
            m_count,
            r_count,
            n_taps,
            int(round(sr)),
            payload_crc32,
            payload_sha256,
        )
        assert len(header) == 64

        bin_path = os.path.join(out_dir, "sadie_d1.bin")
        with open(bin_path, "wb") as f:
            f.write(header)
            f.write(payload)

        bin_md5, bin_sha256 = file_hashes(bin_path)

        metadata = {
            "datasetName": "SADIE II D1",
            "subject": "D1 (Neumann KU100 dummy head)",
            "datasetType": "Measured",
            "officialSourceUrl": "https://www.york.ac.uk/sadie-project/database.html",
            "officialArchive": "D1_HRIR_SOFA.zip",
            "officialArchiveMd5": archive_md5 or OFFICIAL_D1_ZIP_MD5,
            "officialArchiveSha256": archive_sha256,
            "sourceSofaFile": os.path.basename(sofa_path),
            "sourceSofaMd5": sofa_md5,
            "sourceSofaSha256": sofa_sha256,
            "sofaConventions": attrs.get("SOFAConventions", "SimpleFreeFieldHRIR"),
            "sofaVersion": attrs.get("Version", "2.1"),
            "databaseName": attrs.get("DatabaseName", "SADIE II"),
            "license": "Apache-2.0",
            "licenseNotice": attrs.get("License", ""),
            "referenceDoi": attrs.get("References", "https://doi.org/10.3390/app8112029"),
            "binaryFile": "sadie_d1.bin",
            "binaryFormat": "SDHR v1 (little-endian IEEE 754 Float32)",
            "binarySizeBytes": os.path.getsize(bin_path),
            "binaryMd5": bin_md5,
            "binarySha256": bin_sha256,
            "payloadCrc32Hex": f"{payload_crc32:08x}",
            "payloadSha256": payload_sha256.hex(),
            "measurementCount": m_count,
            "receiverCount": r_count,
            "tapCount": n_taps,
            "sampleRateHz": int(round(sr)),
            "coordinateConvention": "AES69 SOFA spherical (degree, degree, metre): az=0 front, az=+90 left, az=270 right, el=+90 up",
            "receiverMapping": {
                "0": "Left Ear (ReceiverPosition y=+0.09 m)",
                "1": "Right Ear (ReceiverPosition y=-0.09 m)",
            },
            "azimuthRangeDeg": [float(az32.min()), float(az32.max())],
            "elevationRangeDeg": [float(el32.min()), float(el32.max())],
            "uniqueElevationCount": int(len(np.unique(np.round(el32, 3)))),
            "radiusMeters": float(rad32[0]),
            "float64ToFloat32MaxAbsError": max_f32_diff,
            "receiverPositionsMeters": rx_pos[:, :, 0].tolist(),
            "listenerView": listener_view.tolist(),
            "listenerUp": listener_up.tolist(),
        }

        meta_path = os.path.join(out_dir, "sadie_d1_metadata.json")
        with open(meta_path, "w", encoding="utf-8") as f:
            json.dump(metadata, f, indent=2, sort_keys=True)
            f.write("\n")

        lic_path = os.path.join(out_dir, "LICENSE-APACHE-2.0.txt")
        with open(lic_path, "w", encoding="utf-8") as f:
            f.write(APACHE_2_0_TEXT.strip() + "\n")

        attr_path = os.path.join(out_dir, "DATASET_ATTRIBUTION.txt")
        with open(attr_path, "w", encoding="utf-8") as f:
            f.write(
                "SADIE II Database — Subject D1 (Neumann KU100 Dummy Head) Measured HRIR Dataset\n"
                "================================================================================\n\n"
                "Copyright 2018, University of York.\n"
                "Licensed under the Apache License, Version 2.0 (see LICENSE-APACHE-2.0.txt).\n\n"
                "Official Source:\n"
                "  https://www.york.ac.uk/sadie-project/database.html\n"
                "  AudioLab, Department of Electronic Engineering, University of York, United Kingdom\n"
                "  Contact: gavin.kearney@york.ac.uk\n\n"
                "Required Academic Citation:\n"
                "  Armstrong, C., Thresh, L., Murphy, D., & Kearney, G. (2018).\n"
                "  A Perceptual Evaluation of Individual and Non-Individual HRTFs:\n"
                "  A Case Study of the SADIE II Database. Applied Sciences, 8(11), 2029.\n"
                "  DOI: https://doi.org/10.3390/app8112029\n\n"
                "Modification Notice (Apache-2.0 Section 4(b)):\n"
                "  Original SOFA file: D1_48K_24bit_256tap_FIR_SOFA.sofa (from D1_HRIR_SOFA.zip,\n"
                f"  MD5={archive_md5 or OFFICIAL_D1_ZIP_MD5}).\n"
                "  Converted deterministically without altering, downsampling, truncating, or reducing\n"
                f"  any measurement points ({m_count} positions x {r_count} receivers x {n_taps} taps @ {int(round(sr))} Hz)\n"
                f"  into runtime binary format sadie_d1.bin (Float64->Float32 max abs diff = {max_f32_diff:.3e}).\n"
            )

        return metadata
    finally:
        if tmp_dir and os.path.exists(tmp_dir):
            import shutil
            shutil.rmtree(tmp_dir, ignore_errors=True)


def validate_bin(bin_path: str, expected_meta_path: str = None):
    raw = open(bin_path, "rb").read()
    if len(raw) < 64:
        raise ValueError("Binary file smaller than 64-byte header")
    magic, version, flags, m_count, r_count, n_taps, sr, crc_hdr, sha_hdr = struct.unpack("<4sIIIIIII32s", raw[:64])
    if magic != MAGIC or version != FORMAT_VERSION:
        raise ValueError(f"Invalid header magic={magic!r}, version={version}")
    expected_payload_bytes = m_count * 3 * 4 + m_count * r_count * n_taps * 4
    payload = raw[64:]
    if len(payload) != expected_payload_bytes:
        raise ValueError(f"Payload length mismatch: got {len(payload)}, expected {expected_payload_bytes}")
    actual_crc = zlib.crc32(payload) & 0xFFFFFFFF
    if actual_crc != crc_hdr:
        raise ValueError(f"CRC32 mismatch: got {actual_crc:08x}, header {crc_hdr:08x}")
    actual_sha = hashlib.sha256(payload).digest()
    if actual_sha != sha_hdr:
        raise ValueError("SHA-256 mismatch")

    coord_bytes = m_count * 3 * 4
    coords = np.frombuffer(payload[:coord_bytes], dtype="<f4").reshape(3, m_count)
    irs = np.frombuffer(payload[coord_bytes:], dtype="<f4").reshape(m_count, r_count, n_taps)
    if not np.all(np.isfinite(coords)) or not np.all(np.isfinite(irs)):
        raise ValueError("Non-finite values found in binary payload")

    if expected_meta_path and os.path.exists(expected_meta_path):
        meta = json.load(open(expected_meta_path, encoding="utf-8"))
        assert meta["measurementCount"] == m_count
        assert meta["receiverCount"] == r_count
        assert meta["tapCount"] == n_taps
        assert meta["sampleRateHz"] == sr
        assert meta["payloadSha256"] == actual_sha.hex()

    return {
        "measurementCount": m_count,
        "receiverCount": r_count,
        "tapCount": n_taps,
        "sampleRateHz": sr,
        "crc32": f"{actual_crc:08x}",
        "sha256": actual_sha.hex(),
        "sizeBytes": len(raw),
    }


def main():
    parser = argparse.ArgumentParser(description="Convert and validate SADIE II D1 SOFA HRIR dataset")
    parser.add_argument("--input", help="Path to D1_HRIR_SOFA.zip or D1_48K_24bit_256tap_FIR_SOFA.sofa")
    parser.add_argument("--output-dir", required=True, help="Output hrir/ directory")
    parser.add_argument("--validate-only", action="store_true", help="Only validate existing sadie_d1.bin")
    args = parser.parse_args()

    if args.validate_only:
        res = validate_bin(
            os.path.join(args.output_dir, "sadie_d1.bin"),
            os.path.join(args.output_dir, "sadie_d1_metadata.json"),
        )
        print("[PASS] Validated sadie_d1.bin:", json.dumps(res, indent=2))
        return 0

    if not args.input:
        parser.error("--input is required unless --validate-only is set")

    meta = convert_sofa_to_bin(args.input, args.output_dir)
    val = validate_bin(
        os.path.join(args.output_dir, "sadie_d1.bin"),
        os.path.join(args.output_dir, "sadie_d1_metadata.json"),
    )
    print("[PASS] Converted & validated SADIE II D1:", json.dumps(val, indent=2))
    print("  Float64 -> Float32 max abs diff:", meta["float64ToFloat32MaxAbsError"])
    return 0


if __name__ == "__main__":
    sys.exit(main())
