# Third-Party Licenses & Dataset Notices

## 1. SADIE II Binaural Database (Measured HRTF/HRIR Dataset)
- **Dataset:** SADIE II Database, Release v2-2 (June 18, 2024), Subject D1 (Neumann KU100 Mannequin)
- **Publisher:** The Audio Lab, Department of Electronic Engineering, University of York, UK
- **License:** Apache License, Version 2.0 (`https://www.apache.org/licenses/LICENSE-2.0`)
  - Commercial use, modification, and redistribution are permitted provided University of York attribution and license notices are retained.
- **Official Sources:**
  - Dataset page: `https://www.york.ac.uk/sadie-project/database.html`
  - Zenodo v2-2 archive: `https://zenodo.org/records/12092466` (DOI: `10.5281/zenodo.12092466`)
- **Required Academic Citation:**
  - C. Armstrong, L. Thresh, D. Murphy, and G. Kearney, *"A Perceptual Evaluation of Individual and Non-Individual HRTFs: A Case Study of the SADIE II Database,"* Applied Sciences, 8(11), 2029, 2018. DOI: `10.3390/app8112029`.
- **Integration Note:** Generated into `app/src/main/assets/hrir/hrir_measured_44100.omph` and `hrir_measured_48000.omph` via `./scripts/fetch_sadie2_hrtf.sh` (or imported at runtime via **Settings → Spatial Audio → Import Measured HRIR (.omph)**). Never fabricated synthetically.

## 2. Native Audio & Metadata Libraries
- **FFmpeg 7.1:** Built as static libraries per `scripts/build_native_deps.sh` (LGPL v2.1+ configuration).
- **TagLib 2.x:** Dual-licensed LGPL v2.1 / MPL 1.1.
- **TinySoundFont (`tsf.h` / `tml.h`):** MIT License.
- **AndroidX Media3 / Jetpack Compose / Hilt / Room / Coil:** Apache License 2.0.
