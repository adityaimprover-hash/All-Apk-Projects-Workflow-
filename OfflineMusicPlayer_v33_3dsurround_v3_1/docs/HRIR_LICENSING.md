# Measured HRIR / SOFA Dataset Policy, External Loading & Licensing Guide (3D Surround V3)

## Current Bundle Status

**No measured HRIR or SOFA dataset is bundled in this archive.**

By strict engineering policy:
- The engine **never** fabricates synthetic impulse taps or labels parametric HRTF filters as genuine measured HRIR data.
- At runtime (`onConfigure`, outside the RT audio callback), `MeasuredHrirLoader` searches in priority order:
  1. External app-private storage: `/Android/data/com.offline.musicplayer/files/hrir/` (`context.getExternalFilesDir(null)/hrir`)
  2. Internal app storage: `context.filesDir/hrir/`
  3. Bundled APK assets: `app/src/main/assets/hrir/`
- When no licensed dataset is installed or bundled, diagnostics honestly report:
  - `HrirDatasetStatus.NOT_BUNDLED` ("Not Bundled")
  - `hrirDirectionCount = 0`, `hrirHasElevation = false`
  - `SpatialProcessingIndicator.APPROXIMATE_PARAMETRIC_HRTF` ("Approximate Parametric HRTF" — V3 7-source Duplex-Theory HRTF) on headphones
  - `SpatialProcessingIndicator.SPEAKER_OPTIMIZED_SPATIAL` ("Speaker-Optimized Spatial Processing") on speaker routes

## Legally Usable Open Measured HRIR Datasets

1. **MIT Media Lab KEMAR HRTF Dataset (Gardner & Martin, 1994):**
   - Native rate: `44.1 kHz` (`128`-tap compact diffuse-field-equalized and `512`-tap full measurements), covering horizontal & elevated angles.
   - Licensing: Provided free without usage restrictions for research or commercial applications with author attribution (`Bill Gardner & Keith Martin, MIT Media Lab`).
   - Automatically resampled at load time (`44.1 kHz -> 48 kHz / 96 kHz`) via `MeasuredHrirLoader.resampleHrir()` (Blackman-windowed sinc).
2. **University of York SADIE II Database (Armstrong, Thresh, Murphy & Kearney, v2-2):**
   - Native rates: `44.1 kHz / 16-bit`, `48 kHz / 24-bit`, and `96 kHz / 24-bit` anechoic HRIR WAVs and AES69 SOFA files across azimuth & elevation grids.
   - Licensing: Academic citation required (DOI `10.3390/app8112029`); verify exact upstream license terms before commercial redistribution.

## Installing an External Multi-Direction (Azimuth + Elevation) Measured HRIR Set

Copy up to **24 stereo WAVs** (`Channel 0 = Left Ear`, `Channel 1 = Right Ear`), a `manifest.txt`, and `LICENSE.txt` (`>= 20` characters) to your device via `adb` (or place them in `app/src/main/assets/hrir/` before building):

```bash
adb shell mkdir -p /sdcard/Android/data/com.offline.musicplayer/files/hrir
adb push LICENSE.txt manifest.txt *.wav /sdcard/Android/data/com.offline.musicplayer/files/hrir/
```

### `manifest.txt` Format (Horizontal or 2D Azimuth + Elevation)

```text
# Format: <azimuthDeg> <elevationDeg> <wavFileName>  (or <azimuthDeg> <wavFileName> for 0 deg ear-level)
# Azimuth: [-180..+180] (0=front, negative=left, positive=right); Elevation: [-45..+90] (0=ear-level, +up)
0     0   hrir_az0_el0.wav
-32   0   hrir_az-32_el0.wav
+32   0   hrir_az+32_el0.wav
-88   0   hrir_az-88_el0.wav
+88   0   hrir_az+88_el0.wav
-128  0   hrir_az-128_el0.wav
+128  0   hrir_az+128_el0.wav
-88   30  hrir_az-88_el30.wav
+88   30  hrir_az+88_el30.wav
-128  30  hrir_az-128_el30.wav
+128  30  hrir_az+128_el30.wav
```

### Runtime Safety & Interpolation Guarantees
- **Strict Validation:** Rejects missing `LICENSE.txt`, path-traversal filenames (`..`, `/`, `\`), malformed RIFF/WAVE chunks, non-stereo files, non-finite samples, and silent impulses.
- **ITD-Aligned 2D Spherical Interpolation:** `HrirCoeffSlot::interpolateDirection()` aligns per-ear acoustic onsets using **4-tap Catmull-Rom cubic resampling** and inverse-squared geodesic blending across the 3 nearest measured directions, mapping smoothly onto 7 virtual binaural sources: `Center (0°, 0°)`, `Front (±32°, 0°)`, `Side (±88°, +5°)`, `Rear (±128°, +15°)`.
- **Zero-Click Live Swap:** Wait-free 3-slot triple-buffer publication plus **12 ms dual-bank RT filter crossfading** ensures zero clicks, zero locks, and zero heap allocations in the real-time audio callback.
