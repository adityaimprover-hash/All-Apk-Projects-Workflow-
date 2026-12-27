# Measured HRIR / SOFA Dataset Policy & Licensing Guide (V33)

## Current Bundle Status

**No measured HRIR or SOFA dataset is bundled in OfflineMusicPlayer V33.**

By strict engineering policy:
- The application **never** fabricates synthetic impulse taps and labels them as measured HRIR data.
- At runtime, `MeasuredHrirLoader` inspects `app/src/main/assets/hrir/` for a sample-rate-matched WAV file and a valid `LICENSE.txt` attribution file.
- When no licensed dataset is bundled (the default V33 state), diagnostics honestly report:
  - `HrirDatasetStatus.NOT_BUNDLED` ("Not Bundled")
  - `SpatialProcessingIndicator.APPROXIMATE_PARAMETRIC_HRTF` ("Approximate Parametric HRTF") on headphones
  - `SpatialProcessingIndicator.SPEAKER_OPTIMIZED_SPATIAL` ("Speaker-Optimized Spatial Processing") on speaker routes

## How to Bundle a Properly Licensed Measured HRIR Dataset

To enable genuine measured HRIR convolution in `3D Surround` on headphone routes:

1. **Choose a permissively licensed, documented dataset** (verify license terms for your distribution):
   - **University of York SADIE II Database** (commonly distributed with permissive academic/Apache-2.0 compatible licensing; confirm exact upstream terms before redistribution).
   - **MIT Media Lab KEMAR Compact / Full HRTF Dataset** (requires explicit attribution notice in `LICENSE.txt`).
2. **Prepare diffuse-field-equalized stereo WAV files** matching target playback sample rates:
   - `app/src/main/assets/hrir/hrir_measured_44k.wav` (44,100 Hz)
   - `app/src/main/assets/hrir/hrir_measured_48k.wav` (48,000 Hz)
   - `app/src/main/assets/hrir/hrir_measured_96k.wav` (96,000 Hz, optional)
3. **Channel Mapping & Technical Requirements (verified by `MeasuredHrirLoader`):**
   - **Container / Format:** Uncompressed RIFF/WAVE, stereo (2 channels), PCM16 (`format=1, bits=16`), PCM24 (`format=1, bits=24`), or IEEE Float32 (`format=3, bits=32`).
   - **Channel Mapping:** Channel 0 = ipsilateral ear impulse response (`H_LL = H_RR`), Channel 1 = contralateral ear impulse response (`H_RL = H_LR`), loaded symmetrically into the lock-free 2×2 binaural matrix (`MeasuredHrirBank`).
   - **Tap Length:** 16 to 256 taps (`MeasuredHrirLoader.MAX_HRIR_TAPS = 256`).
   - **Normalization:** `MeasuredHrirLoader` normalizes the stereo pair by `1 / sqrt(max(energyL, energyR))` to preserve true interaural level differences (ILD) while preventing gain boosts or clipping.
4. **Add Required License Attribution File:**
   - Place a non-empty `app/src/main/assets/hrir/LICENSE.txt` (at least 20 characters) containing the dataset name, author/institution, license name, and attribution notice.
   - Without `LICENSE.txt`, `MeasuredHrirLoader` rejects the WAV and reports `HrirDatasetStatus.INVALID_OR_UNLICENSED`, falling back cleanly to `Approximate Parametric HRTF`.
