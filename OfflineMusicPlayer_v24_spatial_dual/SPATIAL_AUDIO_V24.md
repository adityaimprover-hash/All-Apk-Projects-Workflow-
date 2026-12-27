# V24 — Independent Spatial Audio Engine

This document describes the V24 upgrade of the Offline Music Player: a real, sample-level
Spatial Audio DSP engine wired into the live playback path, a settings screen that drives it,
and the verification that was run.

The engine is an independent implementation. It is **not** Dolby Atmos and carries no Dolby
branding, logos or certification claims.

---

## 1. Where the DSP sits in the playback path

```
IndependentAudioDataSource (FFmpeg 7.1 / TinySoundFont PCM, WAV container)
        │
        ▼
ExoPlayer WavExtractor ──► decoder (PCM 16-bit or 32-bit float) ──► AudioRenderer
        │
        ▼
SpatialAudioSink (ForwardingAudioSink wrapper)          ← V24
   ├─ SpatialPcmProcessor: PCM → float32 → native DSP → PCM (same encoding)
   └─ DefaultAudioSink (unchanged v23 float output path) ──► AudioTrack
```

`IndependentRenderersFactory.buildAudioSink()` now builds the v23 `DefaultAudioSink`
(24/32-bit float output preserved) and wraps it in `SpatialAudioSink`.

**Why a sink wrapper and not an `AudioProcessorChain`?**
With `setEnableFloatOutput(true)`, media3 1.5.1 bypasses the configured processor chain whenever
the decoder already produces 32-bit float PCM (24/32-bit FLAC/ALAC/WAV and all MIDI, i.e. exactly
the highest quality tracks). A chain processor would silently never run for those streams.
`SpatialAudioSink` intercepts `handleBuffer()` before the delegate sink, so every PCM buffer —
16-bit or float — passes through the DSP. `DefaultAudioSink` keeps its own pipeline unchanged.

Notes on the wrapper contract (from `DefaultAudioSink.handleBuffer`):
- the delegate keeps the buffer instance it is draining and asserts it is the same instance on
  retry → `SpatialAudioSink` remembers the produced buffer in `pendingOut` and re-passes that
  same instance until it is fully consumed;
- the DSP processes each buffer exactly once;
- when Spatial Audio is off the original buffer instance is passed straight through
  (bit-exact, zero copy);
- `flush()` (seek / route change / AudioTrack reconfiguration) clears the pending buffer and the
  DSP delay lines; `reset()` / `release()` do the same.

---

## 2. DSP architecture (`core/audio/src/main/cpp/spatial_dsp.{h,cpp}`)

Portable C++17, no Android headers, compiled into `libmusic_audio_engine.so` (same library as the
FFmpeg and TinySoundFont JNI). Runs on the audio thread, float32, no allocation inside `process()`,
no resampling (it is configured with the stream's own sample rate, 8 kHz – 192 kHz).

Per frame, interleaved stereo internal format:

| # | Stage | What it does | Control |
|---|-------|--------------|---------|
| 1 | Crossfeed | 0.25 ms inter-aural delay + 700 Hz head-shadow low-pass of the opposite channel, mixed in at up to 0.45 gain | Crossfeed 0..1 |
| 2 | Stereo widening | M/S: side signal high-passed at 120 Hz (bass stays mono-compatible), scaled by `2 × width`, recombined | Stereo Width 0..1 (0.5 = neutral) |
| 3 | Bass management | 2nd-order Butterworth low-pass at 110 Hz on the mid signal, added back with up to 0.9 gain (≈ +5.5 dB) | Bass Enhancement 0..1 |
| 4 | Virtual surround / depth | Early-reflection ambience: 3 cross-channel taps (11 / 17 / 23 ms, gains −0.30 / +0.22 / −0.15) | Surround Depth 0..1 |
| 5 | HRTF 3D | Two virtual sources (left/right channel) at ±spread (20°–60°, driven by Intensity), rotated by the azimuth. Woodworth ITD (head radius 0.0875 m, c = 343 m/s) via fractional-delay lines; ILD via contralateral gain `1 − 0.5·|sin a|` and a one-pole head-shadow low-pass whose cutoff falls 18 kHz → 2.2 kHz with |sin a|; power-preserving normalisation; dry/HRTF crossfade by Intensity | Spatial Intensity 0..1, Sound Position −90°..+90° |
| 6 | Mono path | Mono input is rendered as a single virtual source at the azimuth (real ITD/ILD → true stereo L/R) plus a decorrelated all-pass side signal for width | same controls |
| 7 | Safety | Soft-knee limiter above 0.92 (tanh headroom → hard ceiling 1.0), NaN/Inf guard | always on |

Parameter handling:
- UI → audio thread hand-off through `std::atomic` fields (lock-free, no locks on the audio thread);
- every parameter is smoothed with a 20 ms one-pole (15 ms for the on/off ramp) and the derived
  filter coefficients are refreshed every 128-frame sub-block, so slider moves and preset
  switches are click-free and never restart playback;
- enable/disable is a wet/dry crossfade; once the fade-out completes the engine reports
  "bypassed" and the Kotlin layer returns the original sink buffer untouched (bit-exact);
- `reset()` clears every delay line and filter state (seek / flush).

JNI bridge: `spatial_audio_jni.cpp` exposes `NativeSpatialDsp` (`nativeCreate`, `nativeConfigure`,
`nativeSetParams`, `nativeProcess` on direct `FloatBuffer`s, `nativeReset`, `nativeIsBypassed`,
`nativeLatencySamples`, `nativeEngineVersion`).

Algorithmic latency: crossfeed delay + maximum ITD = 45 samples at 48 kHz (≈ 0.94 ms).

---

## 3. Kotlin layer (`core/audio/.../spatial/`)

| File | Role |
|------|------|
| `SpatialAudioParams.kt` | Immutable parameter set, clamping, `SpatialParam`, the five `SpatialPreset`s |
| `SpatialAudioStore.kt` | `SpatialAudioStore` interface, shared `BaseSpatialAudioStore` logic, `SharedPreferencesSpatialAudioStore` (Hilt `@Singleton`, persisted), `InMemorySpatialAudioStore`, Hilt module |
| `SpatialDsp.kt` | `SpatialDsp` interface, `NativeSpatialDsp` (JNI), `SpatialDspProvider` (returns null when the native library is missing → safe passthrough) |
| `SpatialPcmProcessor.kt` | PCM format handling (16-bit / float, mono / stereo), direct buffers, int16 ↔ float conversion, pushes parameter changes to the engine, exposes processed/bypassed frame counters |
| `SpatialAudioSink.kt` | `ForwardingAudioSink` wrapper (see §1) |
| `SpatialAudioEntryPoint.kt` | Hilt entry point so `MusicPlaybackService` reaches the same store instance as the UI |

Presets (all DSP parameters, no UI-only effects):

| Preset | Intensity | Width | Depth | Bass | Crossfeed |
|--------|-----------|-------|-------|------|-----------|
| Natural | 0.25 | 0.55 | 0.15 | 0.15 | 0.30 |
| Wide Stereo | 0.40 | 0.85 | 0.30 | 0.20 | 0.05 |
| Immersive | 0.80 | 0.65 | 0.60 | 0.40 | 0.25 |
| Cinema | 0.65 | 0.60 | 0.85 | 0.60 | 0.45 |
| Deep Space | 1.00 | 0.75 | 0.90 | 0.70 | 0.15 |

Defaults: Spatial Audio **off**, intensity 0.50, width 0.50 (neutral), depth 0.30, bass 0.20,
crossfeed 0.25, position centre. "Reset to Default" restores those values and keeps the master
switch as it is.

---

## 4. UI (`app/.../ui/screens/SpatialAudioScreen.kt`)

Reachable from **Settings → Audio Engine & Diagnostics → Spatial Audio** (route
`settings/spatial_audio`). Material 3, same layout language as the existing settings screen
(`AppWindowInsets`, `TopAppBar`, section headers, test tags on every control).

- Master switch (Spatial Audio ON/OFF, live, no playback interruption)
- Preset chips: Natural, Wide Stereo, Immersive, Cinema, Deep Space
- Sliders: Spatial Intensity, Stereo Width, Surround Depth, Bass Enhancement, Crossfeed,
  Sound Position (−90° … +90°, "Dynamic Spatial Positioning")
- Reset to Default
- Engine footer: native engine version, and an explicit note that this is not Dolby Atmos
- If the native engine is missing the controls are disabled and a message is shown

Moving any slider switches the preset state to "Custom" and pushes the value to the engine on the
next audio buffer (no restart).

---

## 5. Testing and verification

### 5.1 C++ DSP host self-test — `scripts/verify_spatial_dsp_host.sh`

Compiles `spatial_dsp.cpp` (the same source the NDK compiles) with the host C++ compiler and runs
`spatial_dsp_selftest.cpp` (15 checks, all PASS):

| Check | Result |
|-------|--------|
| bypass_when_disabled | disabled engine returns the untouched input signal |
| processing_changes_signal | mean\|out−in\| = 0.1224, RMS 0.283 → 0.237 |
| clipping_prevention | full-scale input + every control at max → peak 1.0000 (limit 1.0) |
| stereo_width_control | side RMS narrow 0.060 / neutral 0.354 / wide 0.702 |
| crossfeed_control | right channel RMS off 0.000000 → on 0.0913 (left-only input) |
| bass_enhancement | 60 Hz RMS ×1.70; 4 kHz RMS unchanged (0.2121 → 0.2120) |
| hrtf_itd | right ear lags left ear by 23 samples (Woodworth 60° at 48 kHz ≈ 23) |
| hrtf_ild_azimuth | azimuth +90: L 0.135 / R 0.262; azimuth −90: L 0.304 / R 0.098 |
| mono_source_safe | mono input → stereo output, mean\|L−R\| 0.0495, peak 0.422 |
| mono_bypass_exact | disabled engine leaves mono samples bit-exact |
| parameter_smoothing | max sample step during a full parameter jump 0.0535 (no click) |
| enable_disable_live | enable → active, disable → ramps out and bypasses, re-enable → active |
| reset_clears_state | output after reset on silence peak 0.00000000 |
| sample_rates_no_resample | 44.1 / 48 / 96 / 192 kHz all OK, engine runs at the source rate |
| throughput_48k_stereo | ≈ 0.01–0.03 µs/frame on the host CPU (700×–1500× faster than real time) |

The same self-test was also run under AddressSanitizer + UndefinedBehaviorSanitizer
(`-fsanitize=address,undefined`, 15/15 PASS, no reports) — this is what caught an uninitialised
`std::atomic<bool>` target that made the first CI run fail `mono_bypass_exact`; the atomics now
carry explicit initializers.

### 5.2 JNI bridge check (host JVM)

`spatial_dsp.cpp` + `spatial_audio_jni.cpp` were also compiled as a host shared library and
driven from a JVM through real JNI calls (`System.load`, direct `FloatBuffer`s):

```
engine version: spatial-dsp 1.0 (V24)
latency samples @48k: 45
bypassed initially: true
processed chunks: 47/47, last-chunk max|out-in|=0.35039, peak=0.6680, finite=true
bypassed after disable: true
JNI_HOST_CHECK: PASS
```

This exercises the exact JNI entry points `NativeSpatialDsp` uses on Android.

### 5.3 JVM unit tests (`gradle testDebugUnitTest`)

New tests in `core/audio/src/test/.../spatial/`:

- `SpatialAudioParamsTest` — defaults, clamping/NaN, preset sanity (5 distinct presets),
  `withParam` leaves preset mode, `valueOf`/`withParam` consistency
- `SpatialAudioStoreTest` — enable toggle + persist, slider clears preset, preset applies all five
  parameters, reset keeps master switch, no redundant persists, initial state
- `SpatialPcmProcessorTest` — format → engine configure, unsupported formats pass through,
  bypass returns the same buffer instance, float and 16-bit round trips, 16-bit clamping,
  mono → stereo upmix, live parameter push to the engine, every slider value reaches the engine,
  flush re-applies parameters, partial frame tail, null engine
- `SpatialAudioSinkTest` — stereo format forwarded unchanged, mono format upgraded to stereo for
  the delegate, processed samples reach the delegate, bypass passes the original instance,
  retry after partial consume reuses the same buffer and processes once, next buffer processed
  again, flush clears pending state, unsupported format untouched, mono 16-bit upmix through the sink

Full-suite result of the local run is recorded in the delivery message.

### 5.4 APK

The debug APK is built by GitHub Actions
(`.github/workflows/build_v24_spatial_audio_arm64_debug.yml`): FFmpeg + TagLib arm64 prebuilts,
C++ host self-test, `gradle testDebugUnitTest`, `gradle :app:assembleDebug -PrequireNativeDeps=ON
-PtargetAbis=arm64-v8a`, then a check that `lib/arm64-v8a/libmusic_audio_engine.so` is packaged
and exports the `NativeSpatialDsp` JNI symbols.

---

## 6. Limitations (honest list)

1. **HRTF model.** The 3D stage is a parametric HRTF (Woodworth ITD + head-shadow ILD + gain
   normalisation), not a measured HRIR database, and it has no elevation/pinna cue. It produces a
   convincing left/right/depth image but it is not a binaural renderer for arbitrary 3D positions.
2. **Ambience is a fixed early-reflection network**, not a room or convolution reverb. The
   ambience tail (up to 23 ms) is not flushed at end of stream; it is simply dropped.
3. **Latency.** 45 samples at 48 kHz (≈ 0.94 ms) of algorithmic delay from the crossfeed + ITD
   delays; the AudioTrack buffer latency of the v23 sink is unchanged.
4. **Formats.** Spatial processing applies to PCM 16-bit and 32-bit float, 1 or 2 channels, at
   8 kHz – 192 kHz. Anything else passes through untouched.
5. **Crossfeed is manual.** There is no automatic headphone/speaker detection; crossfeed is
   applied whenever its slider is above 0.
6. **On-device listening was not possible here.** All DSP verification is numeric (sample level,
   host C++ and host JNI). A real phone + headphones listening check is still needed; see §7.
7. **Unit tests cannot judge audio quality** — they verify behaviour (levels, delays, clamping,
   bypass, routing), not subjective sound.

---

## 7. What to check on the phone

1. Install the arm64 debug APK, grant audio permission, play a stereo track.
2. Settings → Spatial Audio: turn the master switch on **while playing** — the sound must change
   without a pause; turn it off — the original signal must return.
3. Drag each slider during playback: Intensity (image opens up), Stereo Width (wider/narrower),
   Surround Depth (more/less ambience), Bass (low end weight), Crossfeed (headphone image moves
   toward the centre), Sound Position (image shifts left/right).
4. Try a mono file (e.g. an old MP3) — it must play as stereo and still respond to Sound Position
   and Stereo Width.
5. Try each preset, then Reset to Default.
6. Play a 24-bit FLAC and a MIDI file — both should be processed (they use the float path).

---

## 8. Pre-existing build blockers in the uploaded V23 zip (fixed in V24)

The uploaded `OfflineMusicPlayer_v23.zip` does not compile as-is; three unrelated defects had to be
fixed for V24 to build (none of them touches playback behaviour):

1. `gradle/libs.versions.toml` — `kotlin-android` plugin id was `org.jetbrains.kotlin`
   (unresolvable). Restored to `org.jetbrains.kotlin.android` (the id used by the repo's own v23).
2. `DecoderDiagnosticsScreen.kt` — three cross-module smart casts on `errorDetail` failed to
   compile (`smart cast ... is impossible`). Each value is now read into a local `val` first.
3. `core/audio/build.gradle.kts` — the pre-existing `PlaybackErrorMappingTest` builds a media3
   `PlaybackException`, which calls `android.os.SystemClock.elapsedRealtime()` and throws
   "not mocked" in JVM unit tests. `testOptions { unitTests.isReturnDefaultValues = true }` was
   added so the unit test task can run.
4. `core/audio/src/main/cpp/CMakeLists.txt` and `core/metadata/src/main/cpp/CMakeLists.txt` —
   linking the arm64 FFmpeg static archives failed with
   `relocation R_AARCH64_ADR_PREL_PG_HI21 cannot be used against symbol 'ff_tx_tab_32_float';
   recompile with -fPIC`. Fixed the same way the repo's own v34 build did it: `-Wl,-Bsymbolic`
   on both JNI libraries, and `libswresample.a` added to the `music_metadata` link group
   (needed for the Opus decoder symbols referenced by libavcodec).
