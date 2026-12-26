# V32 Measured HRTF / HRIR Integration Guide

## 1. Recommended Licensed Measured HRTF Datasets
OfflineMusicPlayer V32 supports real measured human/mannequin HRTF datasets via the documented `OMPH` v1 binary pack format (or legacy stereo WAV):

| Dataset | License | Commercial Use | Native Formats | Sample Rates | Attribution |
| :--- | :--- | :---: | :--- | :--- | :--- |
| **University of York SADIE II (v2-2, 2024)** | **Apache License 2.0** | Yes (with attribution) | AES69 `.sofa` & `.wav` | 44.1 / 48 / 96 kHz | Armstrong, Thresh & Kearney, DOI: `10.3390/app8112029` |
| **MIT Media Lab KEMAR (Gardner & Martin, 1994)** | Permissive MIT Attribution | Yes (with citation) | `.wav` / `.dat` / SOFA | 44.1 kHz | Bill Gardner & Keith Martin, MIT Media Lab Tech Report #280 |
| **Princeton 3D3A HRTF Database** | **CC BY 4.0** | Yes (with attribution) | AES69 `.sofa` & `.wav` | 44.1 / 48 / 96 kHz | 3D3A Lab, Princeton University |

### Quick Bundling Command (with Internet Access)
```bash
./scripts/fetch_sadie2_hrtf.sh
```
Or convert any local licensed `.sofa` or SADIE II `.wav` folder manually:
```bash
python3 scripts/convert_hrtf_to_omph.py \
    --sofa /path/to/D1_48K_24bit_256tap_FIR_SOFA.sofa \
    --out app/src/main/assets/hrir/hrir_measured_48000.omph \
    --taps 256 \
    --name "SADIE II Subject D1 (KU100)" \
    --attribution "Univ. of York SADIE II (Apache-2.0, DOI:10.3390/app8112029)"
```
Users can also import a `.omph` file directly at runtime via `SpatialAudioEngine.importMeasuredHrirPack(uri)` (persisted under `filesDir/hrir_imported/` and cached per sample rate).

## 2. Documented `OMPH` v1 Binary Pack Format (Little-Endian)
- **Header (128 bytes):**
  - `0..3`: Magic `"OMPH"` (4 ASCII bytes)
  - `4..5`: `uint16` Version = `1`
  - `6..7`: `uint16` Provenance (`1 = MEASURED_HRTF`, `2 = SYNTHETIC_TEST_ONLY` — rejected for production import!)
  - `8..11`: `uint32` Sample rate in Hz (`44100` or `48000`)
  - `12..13`: `uint16` Position count (`1..7`)
  - `14..15`: `uint16` Tap count per ear (`16..256`)
  - `16..63`: 48-byte UTF-8 NUL-padded dataset name
  - `64..127`: 64-byte UTF-8 NUL-padded license/attribution summary
- **Body (`PositionCount` entries):**
  - `float32 azimuthDeg`, `float32 elevationDeg`
  - `float32 leftEarTaps[TapCount]`
  - `float32 rightEarTaps[TapCount]`

## 3. Documented Stereo-to-7.0 Virtual Speaker Mapping
Stereo music does **not** contain discrete surround channels. V32 maps stereo PCM honestly into 7 virtual speaker positions rendered through 14 independent ear HRIRs (UPOLS 64-sample block, 128-pt FFT, 4 partitions = 256 taps):
1. `Center (0°, 0°)`: Isolated vocal/center Mid (`280 Hz–3.0 kHz`).
2. `Front Left (+30°, 0°)` & `Front Right (-30°, 0°)`: Non-vocal Mid + correlation-guarded stereo Side.
3. `Surround Left (+110°, 0°)` & `Surround Right (-110°, 0°)`: Delayed (`7.4 ms / 9.1 ms`) decorrelated ambient/Side stems scaled by `surroundDepth` & `frontRearPosition`.
4. `Height Left (+45°, +35°)` & `Height Right (-45°, +35°)`: High-passed (`> 1.65 kHz`) diffuse ambient air scaled by `roomSize` & `surroundDepth`.

*Acoustic Disclosure:* Non-individualized generic/mannequin HRTFs (e.g., KU100/KEMAR) provide convincing binaural cues for many listeners, but individual outer-ear (pinna) anatomy affects perceived front/back and elevation localization. Without head-tracking sensors and individualized calibration, exact externalization varies by listener and headphone model.

## 4. Processing Order & Sound Effects Compatibility
`FFmpeg / TinySoundFont Decoder -> SpatialAudioProcessor (V32 Binaural/Adaptive DSP + 4x True-Peak Limiter) -> SoundEffectsProcessor (V30 7-Effect DSP + 4x True-Peak Limiter) -> AudioTrack`
Spatial Audio runs before Sound Effects so room/hall acoustic reflections and analog warmth react naturally to the binaural or widened soundstage, while `SoundEffectsBridge` automatically moderates stacked reverb (`0.72x`) and extra Virtual Surround widening (`0.65x`) whenever Spatial Audio is active.
