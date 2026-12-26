# Universal Live Capsule (v1.0.2 — Engineering Audited)

Kotlin + Jetpack Compose Android project (`minSdk = 29`, `compileSdk = 36`, `targetSdk = 36`, AGP `8.11.2`, Gradle `8.13`, Kotlin `2.2.21`).

## Generating the Official Gradle Wrapper & Building the APK

Because fake or placeholder `gradle-wrapper.jar` binaries must never be committed, generate the official Gradle 8.13 wrapper once on any machine with Gradle or via the included GitHub Actions workflow:

### Option 1: GitHub Actions (Recommended — Zero Local SDK Needed)
Push this project to GitHub. `.github/workflows/build-apk.yml` automatically:
1. Generates the authentic Gradle 8.13 wrapper (`gradle wrapper --gradle-version 8.13 --distribution-type bin`).
2. Runs `./gradlew clean testDebugUnitTest lintDebug assembleDebug --stacktrace`.
3. Uploads the installable `app-debug.apk` and full unit test + Android Lint reports as downloadable artifacts.

### Option 2: Local Android Studio / CLI (JDK 17 + Android SDK 36)
```bash
# Generate official Gradle 8.13 wrapper files (gradlew, gradlew.bat, gradle-wrapper.jar)
gradle wrapper --gradle-version 8.13 --distribution-type bin

# Clean, test, lint, and build debug APK
./gradlew clean testDebugUnitTest lintDebug assembleDebug
```
Or open the `UniversalLiveCapsule` folder directly in **Android Studio (Meerkat / Narwhal+)**, which automatically syncs `gradle/wrapper/gradle-wrapper.properties` (`8.13`).
