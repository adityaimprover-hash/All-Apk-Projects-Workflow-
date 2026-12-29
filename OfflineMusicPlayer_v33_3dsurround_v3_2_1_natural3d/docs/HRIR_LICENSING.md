# Measured HRIR Dataset Policy, Bundled SADIE II D1 Binary & Licensing (V3.2)

## Bundled Genuine Measured HRIR Dataset (Offline, Built-In)

**OfflineMusicPlayer V3.2 bundles the genuine University of York SADIE II — Subject D1 (Neumann KU100 dummy head) measured HRIR dataset** inside `app/src/main/assets/hrir/`:

- `app/src/main/assets/hrir/sadie_d1.bin` (`18,132,184` bytes, `SDHR` v1 little-endian lossless IEEE 754 Float32)
- `app/src/main/assets/hrir/sadie_d1_metadata.json` (verified SOFA metadata, official archive MD5, SHA-256 & CRC32)
- `app/src/main/assets/hrir/LICENSE-APACHE-2.0.txt` (complete Apache License, Version 2.0)
- `app/src/main/assets/hrir/DATASET_ATTRIBUTION.txt` (University of York copyright & Armstrong et al. 2018 DOI `10.3390/app8112029`)

### Verified Source & Lossless Conversion Evidence
- **Official Source:** `https://www.york.ac.uk/sadie-project/database.html` (Zenodo `10886409`, `D1_HRIR_SOFA.zip`)
- **Official Archive MD5 Verified:** `4850c1eb8e63e2d4f605edcdb4d5c883` (`38,151,804` bytes)
- **Original SOFA File:** `D1_48K_24bit_256tap_FIR_SOFA.sofa` (`36,310,650` bytes, MD5 `3f35de94c36d585755eef204b3ad0a56`)
- **Dimensions Preserved 100% Unreduced:** `8,802` measurement positions × `2` receivers (`0 = Left Ear`, `1 = Right Ear`) × `256` taps @ `48,000 Hz`
- **Lossless Fidelity:** `max(|float64 - float32|) = 0.0` (exact representation)
- **Binary Integrity:** Payload CRC32 `746fe787`, Payload SHA-256 `998d8bcde19975b4662ffbbfb0a05a763daa80ba805f9460abaddde10c77b79e`
- **Reproducible Converter & Validator:** `scripts/convert_sadie_d1_sofa.py`

### Runtime Loading, Interpolation & Automatic Fallback
- Loaded **automatically once** off the real-time audio thread into shared memory (`~17.46 MB` in native C++).
- Validated via `SDHR` header, dimension bounds, finite-sample checks, **CRC32**, and **SHA-256** prior to activation.
- Uses **3D Spherical k-NN (k=3) + Catmull-Rom ITD-Aligned Interpolation** across all `8,802` AES69 SOFA coordinates (`az=0` front, `+90` left, `270` right, `+90` up) for the 7 virtual binaural sources (`Center`, `Front L/R`, `Side L/R`, `Rear L/R`), with linear-phase center-delay alignment and Blackman-windowed sinc resampling for non-48 kHz tracks.
- **Automatic Fallback:** Activates `Approximate Parametric HRTF` **only** if `sadie_d1.bin` is missing, truncated, or fails cryptographic validation, and reports `HRIR Fallback Active: Yes` with the exact failure reason in Developer Diagnostics.
