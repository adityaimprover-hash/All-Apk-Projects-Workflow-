# Traffic Rider Companion — Sandbox Explorer & Currency Companion

Native Android app (Kotlin, Jetpack Compose, Material 3) for inspecting Traffic Rider's
storage on your own phone, analysing its save data, backing it up and restoring it, and
editing `bankCash` / `bankGold` values when they are stored as plain text the app can read.

Target: Android 12–16 (minSdk 31, targetSdk 35, compileSdk 35). Package:
`com.adityasingh.trcompanion`.

> This is a local save tool for a single-player game. It does not touch the game's memory,
> anti-cheat or Google Play Games cloud saves. Read "Known limits" before you rely on it.

## Phase 1 — What is known about the game (checked 29/12/2026)

Public store listings agree on:

| Field | Value |
|---|---|
| Package | `com.skgames.trafficrider` |
| Latest version | 2.21 (version code 1010) |
| Released | 16 November 2026 |
| Developer | skgames (Soner Kara) |
| Min Android | Android 8.0 (API 26) |
| Target SDK | 36 (Android 16) |
| Architectures | arm64-v8a, armeabi-v7a (split bundles) |
| Engine | Unity, with Unity Addressables / UnityDataAssetPack split APKs |

Sources: APKMirror, APKPure, APKFab, APK20 listings for com.skgames.trafficrider (Nov 2026).
The 2.21 release notes mention Race Mode, Nitro and Tune+ — so the currency system changed
since the 1.70-era saves described in older forum posts.

The app does not assume any of that. Everything it reports is read from the phone:

- **Inspect** tab: package name, version name and code, min/target SDK, installer, APK path,
  split APKs, native library directory, declared permissions, and a scan of the base APK
  archive for `libunity.so` (Unity), `libil2cpp.so` (IL2CPP), `assets/bin/Data/Managed`
  (Mono), `globalgamemanagers` and Addressables entries.
- **Explorer** tab: lists the four folders and shows what the shell uid can really read.

## Phase 2 — Shizuku

- Uses the Shizuku API 13.1.5 (`dev.rikka.shizuku:api` + `provider`).
- Shows binder state, permission state, Shizuku service version and the uid it runs as.
- Requests permission through `Shizuku.requestPermission`.
- Runs file I/O through a Shizuku **user service** (`shell/UserService.kt`, AIDL
  `IFileService`). The service is loaded into the Shizuku process, so every call runs with
  Shizuku's identity: uid 2000 (`shell`) over ADB, uid 0 if Shizuku was started as root.
- The app never claims root. The Status tab prints the actual uid.

## Phase 3 — Sandbox explorer

Folders offered: `/data/data/com.skgames.trafficrider`, `/data/user/0/com.skgames.trafficrider`,
`/storage/emulated/0/Android/data/com.skgames.trafficrider`,
`/storage/emulated/0/Android/obb/com.skgames.trafficrider`.

For each entry: name, type, size, last-modified time, mode string (`-rw-rw----`),
readable/writable flags. Tapping a file opens its stat details. If a folder cannot be
opened the app shows the exact error ("PERMISSION_DENIED: Permission denied") and says the
restriction is Android's — it never shows files it did not read.

## Phase 4 — Save data analysis

"Scan accessible folders" walks every accessible root, reads files up to 8 MB and searches
their bytes for the identifiers in the spec:

`bankCash`, `bankGold`, `lifetimeCash`, `lifetimeGold`, `SaveHelper`, `SaveManager`,
`SaveAllGameData`, `ObscuredPrefs`, `ObscuredFilePrefs`

For every file it reports the format (JSON / XML SharedPreferences-style / text / binary),
the SHA-256, each identifier hit with its byte offset and surrounding bytes, and any
plain-text numeric field it can edit. Files with no readable identifiers are reported as
"binary — no plain-text identifiers (obscured or encrypted)". The app does not decrypt
ObscuredPrefs.

## Phase 5 — Backup and restore

- Backups are stored in the app's own storage: `files/backups/<folder>/files/...` plus
  `manifest.json` (one SHA-256 per file, the root path, the relative path, the size).
- "Create backup now" backs up every accessible root; the original folder structure is kept.
- "Verify" recomputes the manifest hash and every file hash and shows OK/BAD per file.
- "Restore" writes each file back to its original path. Files that differ are overwritten
  only after you confirm, a pre-restore snapshot is taken automatically, and each restored
  file is SHA-256 checked after writing.
- Backup history (label, time, file count, size, manifest hash) is kept in a Room database.

## Phase 6 — Cash & Gold management

The **Cash** tab shows the current `bankCash` and `bankGold` balances found in the save files
the shell service can read, and gives each one its own control.

- "Scan balances" reads every accessible file, finds plain-text `bankCash` / `bankGold`
  fields, and shows the value, the file it came from and that file's SHA-256.
- "Set Cash" / "Set Gold" opens a dialog for the desired amount. On Apply the app:
  1. writes a backup of the accessible game folders,
  2. re-reads the file and compares its SHA-256 with the scan (it refuses if the file changed),
  3. replaces only that number in the file text,
  4. reads the file back and confirms the new value is present, then reports
     "Cash set to N. The file was read back and bankCash = N is verified."
- When no plain-text value exists the screen says why instead of pretending: Android sandbox
  block on `/data/data`, encryption/obfuscation (no plain-text number), no readable save file,
  or no Shizuku shell service.
- It always notes that a Play Games cloud save is untouched and can overwrite a local value.

## Phase 7 — Floating companion

"Start floating companion" on the Status tab (after granting the overlay permission) shows a
draggable round button. Tap it for a compact panel with: game status, cash and gold (only
when a readable value was found), last backup, backup count, and buttons for Backup, Open
the app, Hide and Stop. It is a foreground service with the `specialUse` type.

## Phase 8 — Google Play Games

The Inspect tab checks whether the Play Games app is installed, lists any Play Games service,
permission or manifest meta-data found in the game package, and explains the difference
between a local save and a Play Games cloud save. The app does not sign in to Play Games and
does not claim a local edit syncs to the cloud.

## Phase 9 — UI

Dark Material 3 theme, Compose, six tabs (Status, Files, Save, Cash, Backup, Inspect),
bottom navigation, dialogs for details and confirmations, no clutter.

## Phase 10 — Technical

Kotlin 2.0.21, Compose BOM 2024.12.01, Material 3, Room 2.6.1 (KSP), Coroutines,
Shizuku API 13.1.5, Storage Access Framework (pick a save file copy), foreground service
overlay, explicit error messages everywhere.

## Known limits (important)

1. **`/data/data/com.skgames.trafficrider` is not readable in ADB-mode Shizuku.** Android's
   shell uid (2000) is blocked from other apps' private data by SELinux; only root (or
   `run-as` for a debuggable app) can open it. The Explorer tab reports the denial.
   In ADB mode the app can read and write `Android/data` and `Android/obb`.
2. **Where the save actually lives decides whether the editor works.** Older Traffic Rider
   versions kept their data in `/data/data/.../shared_prefs` (encrypted). If the current
   version still does, the editor will report that the folder is blocked rather than guess.
   If the save is under `Android/data/.../files`, the editor can read and change it.
3. **Obscured/encrypted values are not decrypted.** If `bankCash`/`bankGold` are stored
   encrypted (CodeStage ObscuredPrefs / ObscuredFilePrefs), the file shows no plain-text
   identifiers and the app will not edit it.
4. **Editing a text save.** When a plain-text `bankCash` / `bankGold` field is found, Edit
   writes a backup first, re-reads the file, replaces the number, writes it back and
   verifies the SHA-256. Close the game first: the game can overwrite the file from memory.
5. **Play Games cloud saves are untouched.** A cloud load can replace a local edit.

## Build

GitHub Actions: `.github/workflows/build_traffic_rider_companion.yml` builds the debug APK
on every push/PR touching this folder and uploads it as the artifact
`TrafficRiderCompanion-debug-apk`.

Locally:

```
cd TrafficRiderCompanion
gradle :app:assembleDebug
# APK: app/build/outputs/apk/debug/app-debug.apk
```

Requires JDK 17, Android SDK platform 35 and build-tools 35.0.0.

## Install and test

1. Install the APK (debug build, no signing setup needed).
2. Install the Shizuku app and start it (wireless debugging / ADB). It runs as uid 2000.
3. Open Traffic Rider Companion → Status → "Grant permission" → "Connect shell service".
   The identity line should read "2000 · shell (ADB mode)".
4. Explorer → pick `Android/data`. You should see the game's folder tree with sizes, dates
   and modes. Pick `/data/data` — you should see "Access blocked" with the permission error.
5. Save → "Scan accessible folders". Check the results list, tap a file to see its
   identifiers and SHA-256.
6. Backups → "Create backup now" → Verify → Restore (confirm the dialog).
7. Status → "Grant overlay permission" → "Start floating companion". Drag the button, tap
   it, use Backup from the panel.
8. Inspect → check the version, APK findings and Play Games signals against your phone.

## Project layout

```
app/src/main/aidl/com/adityasingh/trcompanion/IFileService.aidl   Shizuku user service API
app/src/main/java/com/adityasingh/trcompanion/
  shell/      ShizukuShell, UserService, RemoteFs
  data/       GamePaths, SaveAnalyzer, SaveScanner, BackupManager, BackupStore (Room), GameInspector
  ui/         MainActivity, AppViewModel, Theme, screens/*
  overlay/    FloatingCompanionService, CompanionPanel, OverlayOwner
```
