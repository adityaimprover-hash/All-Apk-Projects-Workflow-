# Measured HRIR / SOFA Dataset Policy & Licensing Guide (3D Surround V2)

## Current Bundle Status

**No measured HRIR or SOFA dataset is bundled in this archive.**

By strict engineering policy:
- The engine **never** fabricates synthetic impulse taps and labels them as measured HRIR data.
- At runtime, `MeasuredHrirLoader` inspects `app/src/main/assets/hrir/` for a licensed multi-direction `manifest.txt` set or single-direction stereo WAV plus a valid `LICENSE.txt` attribution file.
- When no licensed dataset is bundled, diagnostics honestly report:
  - `HrirDatasetStatus.NOT_BUNDLED` ("Not Bundled")
  - `SpatialProcessingIndicator.APPROXIMATE_PARAMETRIC_HRTF` ("Approximate Parametric HRTF" — Duplex-Theory ITD/ILD/pinna binaural renderer) on headphones
  - `SpatialProcessingIndicator.SPEAKER_OPTIMIZED_SPATIAL` ("Speaker-Optimized Spatial Processing") on speaker routes

## Legally Usable Open Measured HRIR Datasets

1. **MIT Media Lab KEMAR HRTF Dataset (Gardner & Martin, 1994):**
   - Native rate: `44.1 kHz` (`128`-tap compact diffuse-field-equalized and `512`-tap full measurements).
   - Licensing: Provided free without usage restrictions for research or commercial applications with author attribution (`Bill Gardner & Keith Martin, MIT Media Lab`).
   - Compatible with V2's built-in Blackman-windowed sinc resampler (`44.1 kHz -> 48 kHz / 96 kHz`).
2. **University of York SADIE II Database (Armstrong, Thresh, Murphy & Kearney, v2-2):**
   - Native rates: `44.1 kHz / 16-bit`, `48 kHz / 24-bit`, and `96 kHz / 24-bit` anechoic HRIR WAVs and AES69 SOFA files.
   - Licensing: Academic citation required (DOI `10.3390/app8112029`); confirm exact upstream commercial redistribution terms before bundling in a commercial APK.

## How to Bundle a Multi-Direction Measured HRIR Set (Recommended in V2)

Place up to **12 horizontal-plane stereo WAVs** (`Channel 0 = Left Ear`, `Channel 1 = Right Ear`), a `manifest.txt`, and `LICENSE.txt` inside `app/src/main/assets/hrir/`:

```text
app/src/main/assets/hrir/
  LICENSE.txt
  manifest.txt
  hrir_az_-128.wav
  hrir_az_-90.wav
  hrir_az_-35.wav
  hrir_az_+35.wav
  hrir_az_+90.wav
  hrir_az_+128.wav
```

Example `manifest.txt` (azimuth in degrees `[-180..+180]`, negative = left, positive = right):

```text
# Horizontal-plane diffuse-field-equalized measured HRIRs
-128 hrir_az_-128.wav
-90  hrir_az_-90.wav
-35  hrir_az_-35.wav
+35  hrir_az_+35.wav
+90  hrir_az_+90.wav
+128 hrir_az_+128.wav
```

### Runtime Processing Guarantees
- **Sample-Rate Conversion:** Any sample-rate mismatch between the WAV dataset and the active track (`44.1 / 48 / 96 kHz`) is automatically converted via `MeasuredHrirLoader.resampleHrir()` (Blackman-windowed sinc, preserving arrival-time ITD).
- **Global Normalization:** All directions are normalized by one shared L2 energy factor (`1 / sqrt(maxEnergy)`) to preserve true interaural level differences (ILD) and prevent clipping.
- **ITD-Aligned Directional Interpolation:** `HrirCoeffSlot::interpolateAzimuth()` aligns per-ear acoustic onsets before blending adjacent azimuths, preventing double-impulse comb filtering across all 6 virtual surround speakers (`FL -35°`, `FR +35°`, `SL -90°`, `SR +90°`, `RL -128°`, `RR +128°`).
- **Wait-Free RT Loading:** Updates publish through a 3-slot triple-buffered mailbox (`HrirCoeffSlot[3]`) with zero locks and zero heap allocations in the real-time audio callback.
