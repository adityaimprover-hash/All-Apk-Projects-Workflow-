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

## V24 — Independent Spatial Audio Engine

- Dedicated C++/NDK DSP (`core/audio/src/main/cpp/spatial_dsp.*`, JNI in `spatial_audio_jni.cpp`) inserted into the live playback path via `SpatialAudioSink` (wraps the v23 `DefaultAudioSink`, so the float output path is preserved).
- Features: 3D HRTF (Woodworth ITD + head-shadow ILD), virtual surround/depth, stereo widening, bass management, crossfeed, dynamic sound positioning, mono-safe upmix, soft-knee limiter, click-free parameter smoothing.
- UI: Settings → Spatial Audio (master switch, 5 sliders, 5 presets, reset). Parameters persist and apply to the next audio buffer without restarting playback.
- Verify the DSP on the host: `./scripts/verify_spatial_dsp_host.sh`
- Design, file list, test results and limitations: see `SPATIAL_AUDIO_V24.md`.
