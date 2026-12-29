# Offline Music Player (Android 10–16)

Lightweight, minimal, modular Android offline music player engineered around strictly independent native audio decoding (FFmpeg 7.1 + TinySoundFont), TagLib 2.x metadata parsing, reliable folder hiding/scanning, and Media3 background playback.

## Key Engineering Guarantees

- **Zero Silent System Fallback:** `IndependentAudioDataSource` never silently falls back to Android's system `MediaCodec`/`MediaExtractor`. If native FFmpeg or TinySoundFont binaries are missing, `NativeDecoderUnavailableException` (`NATIVE_DECODER_UNAVAILABLE`) is explicitly raised and reported separately from playback errors.
- **Strict Build-Time Native Dependency Check:** CMake defaults to `REQUIRE_NATIVE_DEPS=ON` and fails the build if FFmpeg 7.1 (`libavformat.a`, `libavcodec.a`, `libswresample.a`, `libavutil.a`), TagLib 2.x (`libtag.a`), or TinySoundFont (`tsf.h`, `tml.h`) are missing.
- **Android 15 & 16 Compatibility:** `arm64-v8a` prioritized first with `-Wl,-z,max-page-size=16384` (16 KB ELF page alignment) and `useLegacyPackaging = false`.
- **Bundled GM SoundFont Asset:** Valid SF2.01 General MIDI SoundFont (`app/src/main/assets/soundfont/gm_compact.sf2`, 128 GM presets + Bank 128 percussion) included and verified at Gradle `preBuild`.

## Build & Independent Decoder Verification

1. Compile Android NDK native static libraries (`arm64-v8a` primary):
   ```bash
   export ANDROID_NDK_HOME=/path/to/android-ndk
   ./scripts/build_native_deps.sh arm64-v8a armeabi-v7a x86_64
   ```
2. Generate all 16 real test audio fixtures (`MP3, FLAC, WAV, AAC, M4A, OGG, OPUS, WMA, AIFF, ALAC, APE, AC3, EAC3, DTS, AMR, MID`) and run the standalone FFmpeg 7.1 + TinySoundFont decoder verification harness:
   ```bash
   ./scripts/generate_test_audio_samples.sh
   ./scripts/verify_decoders_host.sh
   ```
3. Run unit tests and assemble the APK:
   ```bash
   gradle testDebugUnitTest
   gradle :app:assembleDebug -PrequireNativeDeps=ON
   ```
4. Run Android on-device verification across all 16 formats:
   ```bash
   gradle :core:audio:connectedDebugAndroidTest
   ```

## V33 Advanced 3D Surround Spatial Audio Engine

- **6-Channel Virtual Surround Binaural Renderer (Headphones):** Front (±35°), Wide Side (±90°), and Rear (±125°) virtual feeds with Woodworth ITD (`0.29 / 0.66 / 0.54 ms`), frequency-dependent contralateral head-shadow ILD shelves, angle-specific pinna spectral cues, and ultra-dry vocal-excluded externalization micro-reflections (zero LFO auto-panning, zero artificial reverb tail).
- **Phase-Coherent Center Vocal & Consonant Protection:** Side-chain vocal-band coherence (`220 Hz–4.8 kHz`) drives a zero-phase-distortion broadband center lock so lead vocals and consonants stay clear and centered even at 95–100% intensity.
- **Dedicated Speaker Rendering Path:** Built-in phone speakers and Bluetooth speakers bypass headphone HRTF/pinna/crossfeed filters and run a dedicated mono-compatible speaker spatialization & dry depth stage.
- **Lock-Free 256-Tap 2×2 Measured HRIR Support (Honest Fallback):** Supports licensed diffuse-field-equalized stereo WAV HRIRs up to 256 taps placed in `app/src/main/assets/hrir/` with a valid `LICENSE.txt`. No HRIR dataset is bundled by default; diagnostics honestly report `Not Bundled` and `Approximate Parametric HRTF`. See [`docs/HRIR_LICENSING.md`](docs/HRIR_LICENSING.md) for dataset format, normalization, and licensing requirements.
- **Mode Preservation:** `Wide Stereo`, `Immersive`, `Cinema`, `Deep Space` (bit-exact V31 FNV-1a preserved), and all 5 Sound Effects modes remain intact.

### Repeatable A/B Listening Test Workflow (On-Device)

1. Select three reference tracks: (a) acoustic vocal + guitar, (b) wide studio pop/rock mix, and (c) live concert or orchestral recording.
2. Open **Settings → Spatial Audio**, set **Bass Enhancement** to `0%` to isolate spatialization from bass EQ, and run **Run Loudness-Matched A/B Verification** to confirm `3D Surround` and `Original (Bypass)` RMS levels match within `±0.5 dB`.
3. Test at **30% (Low)**, **65% (Medium)**, and **90–100% (High)** Spatial Intensity, toggling the master switch ON/OFF every 8–10 seconds on the same musical phrase across Wired Headphones, Bluetooth Headphones, and Built-in Speaker.
4. Confirm vocals stay centered without harshness or recession, instruments open naturally in width and depth without LFO movement, and switching to `Deep Space` retains its distinct atmospheric reverb character.

### Host Native C++17 DSP Verification

```bash
./scripts/verify_native_dsp_host.sh
```

## 3D Surround V2 Binaural Upgrades

- **Duplex-Theory Parametric Binaural HRTF:** Combines low-frequency contralateral head diffraction + Woodworth-compensated ITD (`Front ~0.35 ms`, `Rear ~0.58 ms`, `Side ~0.73 ms`) with 2-stage high-frequency head-shadow ILD (`+13..23 dB` HF/LF contrast) and Blauert/KEMAR angle-specific pinna spectral cues (`+10.2 dB` Front-vs-Rear `3.2k/1.05k` contrast).
- **3-Way Musically-Aware Mid Protection:** Separates lead vocal formants (`300–2800 Hz`), percussive transients, and centered instruments so centered guitars/keys externalize naturally while vocals, bass, and kick stay clear and punchy.
- **Binaural 4-Wall Externalization Micro-Room:** 4 HRTF-shaded early reflections (`9.4–21.1 ms`, ITD + head-shadow filtered, dry tail `< -120 dB`) plus click-free `15 ms` headphone↔speaker route crossfading.
- **Multi-Direction Measured HRIR Architecture:** Up to 12 horizontal directions with separate L/R ear impulse responses, ITD-aligned circular directional interpolation, 4× unrolled double-history `FirConvolver` (256 taps), Blackman-windowed sinc sample-rate conversion (`MeasuredHrirLoader.resampleHrir`), and wait-free 3-slot triple-buffered RT handoff.

## 3D Surround V3 Genuine Binaural Spatial Rendering Engine

- **Stereo-to-Spatial 7-Source Decomposition (ICC-Guided):** Uses real-time Inter-Channel Coherence (`ICC`), vocal-formant (`300–2800 Hz`), and transient analysis to separate centered vocals (`0°` Front-Center), unilateral direct instruments (`Front ±32°` & `Side ±88°`), and low-coherence diffuse stereo ambience (`Rear ±128°, +15°`) without anti-phase collapse or blind `L-R` dumping.
- **2D Azimuth + Elevation Measured HRIR Architecture:** Supports up to **24 measured directions** with separate Left/Right ear impulse responses, Catmull-Rom ITD-aligned 2D spherical interpolation, Blackman-windowed sinc resampling (`44.1 ↔ 48 ↔ 96 kHz`), external directory dataset loading (`/Android/data/com.offline.musicplayer/files/hrir/`), and click-free **12 ms dual-bank RT HRIR crossfading** over a wait-free 3-slot triple-buffer.
- **7-Source Duplex-Theory Parametric HRTF Fallback:** Clearly reported as `Approximate Parametric HRTF` when no licensed measured HRIR dataset is installed (`Front ~0.37 ms < Rear ~0.60 ms < Side ~0.77 ms` ITD, `+19 dB` HF/LF head-shadow ILD contrast, `+11.0 dB` Front-vs-Rear pinna contrast, and a dry 6-tap binaural listening-room externalizer).
- **Strict Scope Preservation:** `Deep Space` (bit-exact V31 FNV-1a `0x1ec18e08725c64db`), `Wide Stereo`, `Immersive`, `Cinema`, Sound Effects, UI, themes, library, and decoders remain untouched.

## V3.1 32-Bit Float Audio Pipeline

- **Zero Intermediate 16-Bit Quantization:** `SpatialAudioProcessor` converts incoming PCM16 to 32-bit Float once (or passes Float32 natively) and outputs `C.ENCODING_PCM_FLOAT` directly into `SoundEffectsProcessor`.
- **Media3 1.5.1 `FloatCapableAudioProcessorChain`:** Replaces `DefaultAudioSink.Builder.setAudioProcessors(...)` with a dedicated `AudioProcessorChain` (`IndependentRenderersFactory.kt`) so Media3 1.5.1's `SilenceSkippingAudioProcessor` and `SonicAudioProcessor` (which reject `C.ENCODING_PCM_FLOAT`) are never appended after our Float32 processors.
- **Actual Android AudioTrack Float32 Negotiation (`FloatOutputNegotiator`):** Probes `AudioTrack.getMinBufferSize(sampleRateHz, CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_FLOAT)` at runtime. When supported, `SoundEffectsProcessor` outputs `C.ENCODING_PCM_FLOAT` directly to `DefaultAudioSink`'s `AudioTrack`; when unsupported, it performs a single final Float32 → PCM16 conversion after the 4× true-peak limiter.
- **Honest Developer Diagnostics:** Reports `Input PCM`, `Internal DSP` (`Float32`), `Output PCM`, `Float Output` (`Active` vs. `Unsupported / Fallback`), and `PCM Conversions` independently. Internal Float32 / AudioTrack Float32 output does not imply physical DAC or Bluetooth A2DP/LE codec bit depth.

### Runtime AudioTrack Float32 Verification & Diagnostic Separation

- **Intermediate vs. Final Format Separation:** `SpatialAudioProcessor` always reports its own actual input (`PCM 16-bit Signed` or `PCM Float32`) and downstream output (`PCM Float32`), never overwritten by final `AudioTrack` fallback status. `SoundEffectsProcessor` reports its own input (`PCM Float32`) and final sink output (`PCM Float32` or `PCM 16-bit Signed`).
- **Capability Probe vs. Runtime Playback Confirmation:** `AudioTrack.getMinBufferSize(..., ENCODING_PCM_FLOAT)` only establishes `FLOAT32_SUPPORTED_PROBE`. Actual `FLOAT32_PLAYBACK_CONFIRMED` is reported **only** when Media3's `AnalyticsListener.onAudioTrackInitialized(eventTime, audioTrackConfig)` confirms `audioTrackConfig.encoding == C.ENCODING_PCM_FLOAT`. If `onAudioTrackInitialized` reports `PCM_16BIT` or `onAudioSinkError` occurs while attempting Float32, `FloatOutputRuntimeVerifier` transitions cleanly to `PCM16_FALLBACK` with the exact fallback reason and latches safe PCM16 fallback for the session.
- **Media3 1.5.1 Upstream Input Note:** Because `DefaultAudioSink.Builder.setEnableFloatOutput(false)` is required in Media3 `1.5.1` to prevent `DefaultAudioSink` from bypassing custom `AudioProcessorChain` on high-res PCM, Media3 prepends `ToInt16PcmAudioProcessor` ahead of `SpatialAudioProcessor`; `SpatialAudioProcessor` immediately converts to `Float32` once and preserves `Float32` through `SoundEffectsProcessor` into `AudioTrack` with zero intermediate 16-bit quantization.

## V3.2 Bundled SADIE II D1 (KU100) Measured HRIR Integration

- **Genuine Measured HRIR Bundled Offline:** Includes the verified University of York SADIE II D1 (Neumann KU100) dataset (`8,802` measurement positions × `2` receivers × `256` taps @ `48,000 Hz`, Apache-2.0) in lossless `SDHR` v1 Float32 binary format (`app/src/main/assets/hrir/sadie_d1.bin`, `18,132,184` bytes, `0.0` Float64→Float32 error) converted via `scripts/convert_sadie_d1_sofa.py`.
- **Full-Grid 3D Spherical Lookup & ITD-Aligned Interpolation:** Resolves all 7 virtual binaural sources (`Center (0°,0°)`, `Front L/R (32°/328°,0°)`, `Side L/R (88°/272°,+5°)`, `Rear L/R (128°/232°,+15°)`) directly from all `8,802` measured coordinates using 3D spherical k-NN (k=3) + 4-tap Catmull-Rom ITD-aligned interpolation, linear-phase center-delay alignment, and automatic Blackman-windowed sinc resampling for `44.1 / 96 kHz` tracks.
- **Zero RT Blocking & Automatic Fallback:** Loaded once off the RT audio thread (~`17.46 MB` shared native RAM), verified by CRC32 + SHA-256, and handed to the RT audio loop via wait-free 3-slot triple-buffering with click-free `12 ms` dual-bank crossfade. Falls back cleanly to `Approximate Parametric HRTF` only if validation fails, with full transparency in Developer Diagnostics including the live `HRIR Convolved Blocks` proof counter.

## V3.2.1 Natural 3D Spatial Reconstruction

- **Phase-Coherent, Mirror-Free Front/Side/Rear Matrix:** Removes 3-way `hiSide` cloning and `360/1290 Hz` 2nd-order all-pass phase inversion from direct stereo, restricting high-passed (`> 1.35 kHz`) quadrature decorrelation strictly to centered non-vocal / mono externalization (`200 Hz–6 kHz` panned-left ripple reduced from `10.7 dB` to `1.54 dB`, zero image flips).
- **Zero Detached Slapback Echo:** Replaces the high-gain `7.2/9.6 ms` cloned rear path with low-level band-limited (`260 Hz–3.4 kHz`) diffuse rear ambience (`5.8/7.1 ms`) and time-aligned subtle listening-room micro-reflections (`6.4..14.8 ms`, `erMix <= 0.11`), cutting `8–30 ms` burst echo from `-6.3 dB` to `-21.2 dB`.
- **Eliminated Wave-Like Pumping:** Removes fast `8/35 ms` pan-envelope modulation and `32 ms` ICC polarity flips in favor of slow `180 ms` stereo-balance/ICC smoothing and calm `32/95 ms` zero-floor vocal anchoring, cutting `4 Hz` dynamic AM modulation on steady instruments from `23.3% / 30.6%` down to `2.34% / 2.32%`.
- **Phase-Aligned Dry/Wet Integration & Symmetrized KU100 Center:** Aligns dry `Center` and `Front` references to exact measured KU100 energy-centroid group delays (`~108.5 / ~101.7` samples @ `48 kHz`) and symmetrizes `Center (0°, 0°)` from its genuine L/R taps (`0.5*(cL+cR)`), reducing centered vocal L/R skew from `1.4 dB` to `0.15 dB` without synthetic EQ or altering `sadie_d1.bin`.
- **Non-Blocking Atomic Loader:** Fixes the `sadieDatasetAttempted` race in `SpatialAudioProcessor.kt` via an `AtomicInteger` state machine so `onConfigure()` never blocks on background `sadie_d1.bin` loading.
