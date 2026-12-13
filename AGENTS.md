# AGENTS.md

Instructions for AI agents working on **StarTrails** (`org.wisefowl.startrails`), an offline Android Camera2 app for live-stacked star trails on Pixel phones.

## Architecture

- `app/src/main/java/org/wisefowl/startrails/CameraInfoProvider.kt` — queries Camera2 back camera capabilities (exposure range, ISO range, zoom ratio range, OIS, optimal ~12MP 4:3 JPEG capture size).
- `app/src/main/java/org/wisefowl/startrails/StarTrailStacker.kt` — Lighten & Comet `IntArray` stacking engine, EXIF rotation handling, downscaled live preview generation, and MediaStore JPEG output (`Pictures/StarTrails/`).
- `app/src/main/java/org/wisefowl/startrails/CaptureService.kt` — `ForegroundService` (`camera`) + `PARTIAL_WAKE_LOCK` owning the Camera2 session, capture loop, and `StateFlow<CaptureState>`.
- `app/src/main/java/org/wisefowl/startrails/MainActivity.kt` & `app/src/main/res/layout/activity_main.xml` — red night-vision UI, dynamic hardware-clamped controls, test shot preview, and `DIM` stealth mode.

## Key Implementation Rules

- **Camera2 manual pipeline:** Keep `CONTROL_MODE = CONTROL_MODE_AUTO` while locking `CONTROL_AE_MODE_OFF`, `CONTROL_AF_MODE_OFF`, and `CONTROL_AWB_MODE_DAYLIGHT` (setting `CONTROL_MODE_OFF` disables color correction and causes green-tinted frames). Always disable OIS and video stabilization during capture.
- **Coroutine cleanup:** Any session finalization/saving in `finally` blocks must run inside `withContext(NonCancellable)` so user-initiated cancellation never aborts saving or leaves the UI stuck.
- **Memory:** Keep full-res frames in reusable `IntArray` buffers and recycle decoded `Bitmap`s immediately; only allocate small downscaled bitmaps for live UI preview.
- **Offline-first:** Never require internet access or Play Services at runtime.

## Build & Verification

Requires JDK 17, Gradle 8.10.2, and Android SDK 35 (`sdk.dir` in `local.properties`).

```bash
gradle assembleRelease --no-daemon
```

Verify the APK signature with `apksigner verify --verbose app/build/outputs/apk/release/app-release.apk`.

## Releases & Tagging Policy

- **Only tag substantial releases that the user wants to test on their phone.** Do **not** tag every commit.
- Regular commits go directly to `master` without tags.
- Pushing a `v*` tag triggers [`.github/workflows/release.yml`](.github/workflows/release.yml), which signs the APK using GitHub Actions secrets (`KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`) and publishes a GitHub Release picked up automatically by Obtainium.
- Before creating a release tag:
  1. Bump `versionCode` (integer) and `versionName` (matching the tag without `v`) in `app/build.gradle.kts`.
  2. Commit to `master`, then tag and push (`git tag vX.Y.Z && git push origin master vX.Y.Z`).
- **Never commit keystores, `signing.env`, or `local.properties`.** Local release keystore backup lives outside the repo at `~/.config/startrails/`.
