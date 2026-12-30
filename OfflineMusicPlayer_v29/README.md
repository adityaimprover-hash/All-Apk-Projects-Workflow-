# Offline Music Player V29 (Android 10–16)

Lightweight, minimal, modular Android offline music player engineered around strictly independent native audio decoding (FFmpeg 7.1 + TinySoundFont), TagLib 2.x metadata parsing, reliable folder hiding/scanning, Media3 background playback, and selectable player themes including the V29 **Graffiti Train** animated theme.

## Key Engineering Guarantees

- **Zero Silent System Fallback:** `IndependentAudioDataSource` never silently falls back to Android's system `MediaCodec`/`MediaExtractor`. If native FFmpeg or TinySoundFont binaries are missing, `NativeDecoderUnavailableException` (`NATIVE_DECODER_UNAVAILABLE`) is explicitly raised and reported separately from playback errors.
- **Strict Build-Time Native Dependency Check:** CMake defaults to `REQUIRE_NATIVE_DEPS=ON` and fails the build if FFmpeg 7.1 (`libavformat.a`, `libavcodec.a`, `libswresample.a`, `libavutil.a`), TagLib 2.x (`libtag.a`), or TinySoundFont (`tsf.h`, `tml.h`) are missing.
- **Android 15 & 16 Compatibility:** `arm64-v8a` prioritized first with `-Wl,-z,max-page-size=16384` (16 KB ELF page alignment) and `useLegacyPackaging = false`.
- **Bundled GM SoundFont Asset:** Valid SF2.01 General MIDI SoundFont (`app/src/main/assets/soundfont/gm_compact.sf2`, 128 GM presets + Bank 128 percussion) included and verified at Gradle `preBuild`.

## V29 Interactive Graffiti Train Theme

- **Selectable Theme:** Available in **Player Theme Picker** alongside `Minimal`, `Immersive Full`, and `Vinyl` (`PlayerTheme.GRAFFITI_TRAIN`) without modifying any core audio, decoder, or metadata modules.
- **Runtime Animation Engine:** Driven by a decoupled 60 FPS Compose `Canvas` + `graphicsLayer` state machine (`GraffitiTrainAnimationEngine.kt`) using pre-packed 2D transparent sprite sheets (`graffiti_dj_sheet_idle.png`, `graffiti_dj_sheet_action.png`, `graffiti_vfx_atlas.png`), a parallax subway backdrop (`graffiti_subway_backdrop.png`), and a moving subway carriage (`graffiti_train_carriage.png`) with a 760 ms directional track-change transition and GPU horizontal motion blur (Android 12+ `RenderEffect`, with ghost-smear fallback on Android 10–11).
- **Dynamic Album Artwork:** Loaded asynchronously from existing `Song.artworkPath` files through a thread-safe, byte-budgeted LRU bitmap cache (`ByteSizedLruCache` / `GraffitiArtworkBitmapCache`), center-cropped without distortion, and clipped strictly to the carriage display panel bounds.
- **Modular Rig Source Assets (Non-Runtime):** The 13 separated transparent PNG parts and manifest under `app/src/main/assets/graffiti_rig/` (plus `res/drawable-nodpi/graffiti_dj_rig_parts.png` and `graffiti_dj_hero.png`) are archived source cutout assets for optional future Spine/Rive rigging. **Runtime playback uses 2D sprite sheets, not skeletal rigging.**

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

Build retry 2026-12-30T17:00:00Z
