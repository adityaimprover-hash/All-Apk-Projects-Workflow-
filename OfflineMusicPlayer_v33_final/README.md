# Offline Music Player V33 (Android 10–16)

Modular offline Android music player built around strictly independent native audio decoding (FFmpeg 7.1 + TinySoundFont), TagLib 2.x metadata parsing, reliable folder hiding/scanning, Media3 background playback, independent C++17 Spatial Audio & 7-effect Sound Effects DSP engines (with 4x oversampled true-peak limiting and zero-allocation PCM16 chunking), and a draw-phase 3D Motion engine.

## Toolchain & Compatibility

- **Gradle Wrapper:** `8.11.1` (SHA-256 verified wrapper JAR & distribution)
- **Android Gradle Plugin:** `8.9.1` (native `compileSdk = 36` support with Gradle `8.11.1`)
- **Kotlin / Compose:** Kotlin `2.1.0`, KSP `2.1.0-1.0.29`, Jetpack Compose BOM `2024.12.01`, Hilt `2.53.1`, Media3 `1.5.1`, Room `2.6.1`
- **JDK:** `17`
- **Android SDK / NDK:** `compileSdk = 36`, `targetSdk = 36`, `minSdk = 29`, NDK `r27` (`27.2.12479018`), CMake `3.22.1`
- **Primary ABI:** `arm64-v8a` (16 KB ELF page-size aligned via `-Wl,-z,max-page-size=16384`, `useLegacyPackaging = false`)

## Initial Setup (Gradle 8.11.1 Wrapper Bootstrap)

This source archive includes `gradlew`, `gradlew.bat`, and `gradle/wrapper/gradle-wrapper.properties` (pinned to Gradle `8.11.1` with SHA-256 verification), while `gradle/wrapper/gradle-wrapper.jar` is downloaded and SHA-256 verified via `scripts/setup_gradle_wrapper.sh`:

```bash
./scripts/setup_gradle_wrapper.sh
./gradlew --version
./gradlew tasks
```

## Building a Debug APK in Indus AI (or Any External Linux Android Build Environment)

Debug builds do **not** require private release signing credentials.

1. Extract `OfflineMusicPlayer-V33-Final-Source.zip` and enter the project directory:
   ```bash
   unzip OfflineMusicPlayer-V33-Final-Source.zip
   cd OfflineMusicPlayer
   ```
2. Ensure JDK 17, Android SDK (`platforms;android-36`, `build-tools;35.0.0`, `cmake;3.22.1`), and Android NDK r27 are configured:
   ```bash
   export ANDROID_SDK_ROOT=/path/to/android-sdk
   export ANDROID_NDK_HOME="${ANDROID_SDK_ROOT}/ndk/27.2.12479018"
   ```
3. Bootstrap and verify the Gradle `8.11.1` wrapper:
   ```bash
   chmod +x scripts/*.sh gradlew
   ./scripts/setup_gradle_wrapper.sh
   ./gradlew --version
   ```
4. Build and SHA-256 verify native static libraries (`FFmpeg 7.1`, `TagLib 2.0.2`, `utfcpp 4.0.6`, pinned `TinySoundFont`) for `arm64-v8a`:
   ```bash
   ./scripts/build_native_deps.sh arm64-v8a
   ```
   *(Pass `arm64-v8a armeabi-v7a x86_64` if building multi-ABI or emulator APKs.)*
5. Run native C++17 DSP self-tests and JVM unit tests:
   ```bash
   ./scripts/verify_native_dsp_host.sh
   ./gradlew testDebugUnitTest --stacktrace
   ```
6. Assemble the `arm64-v8a` Debug APK with strict native dependencies enabled:
   ```bash
   ./gradlew :app:assembleDebug -PrequireNativeDeps=ON -PtargetAbis=arm64-v8a --stacktrace
   ```
   Output APK: `app/build/outputs/apk/debug/app-debug.apk`

## Signed Release APK Build (External Keystore Required)

Release builds require your own signing credentials (zero hardcoded passwords or private keystores are included):

```bash
export RELEASE_STORE_FILE=/path/to/your-release.jks
export RELEASE_STORE_PASSWORD=your_store_password
export RELEASE_KEY_ALIAS=your_key_alias
export RELEASE_KEY_PASSWORD=your_key_password
./scripts/build_release_apk.sh
```

In GitHub Actions (`.github/workflows/build_and_test.yml`), configure repository secrets `RELEASE_KEYSTORE_BASE64`, `RELEASE_STORE_PASSWORD`, `RELEASE_KEY_ALIAS`, and `RELEASE_KEY_PASSWORD`. Debug builds and tests succeed without release secrets; release builds require all four secrets.

## GitHub Actions CI & Android API 36 Validation

`.github/workflows/build_and_test.yml` executes three sequential stages:

1. **`native-dsp-tests`:** Compiles and executes the native C++17 Sound Effects and Spatial Audio self-test suites and uploads benchmark/verification reports.
2. **`build-and-verify`:** Configures JDK 17, Android SDK 36 (`platforms;android-36`), NDK `27.2.12479018`, and CMake `3.22.1`, bootstraps and verifies Gradle `8.11.1`, downloads (SHA-256 verified) and builds FFmpeg `7.1`, TagLib `2.0.2`, and pinned TinySoundFont for `arm64-v8a` (primary) and `x86_64` (emulator), verifies native `.so` linking, compiles all Kotlin source/test sets, executes all 12 JVM unit test classes via strict zero-skip JUnit XML verification (`scripts/verify_junit_reports.py`), and builds & validates the Debug APK (plus optional signed Release APK when all 4 release signing secrets are configured).
3. **`instrumentation-tests` (Matrix: API `36` + API `35`):** Explicitly verifies Android SDK 36 and checks/installs `system-images;android-<API>;google_apis;x86_64` before booting the emulator (failing clearly if unavailable), verifies the booted emulator API level, executes all 15 instrumentation test classes across `:core:audio`, `:core:data`, and `:app`, verifies JUnit XML results with zero skipped tests allowed, and uploads full reports and logs.
