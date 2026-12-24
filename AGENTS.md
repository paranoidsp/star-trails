# AGENTS.md

Instructions for AI agents working on **Star Trails** (`org.wisefowl.startrails`), an offline modular Android astronomy toolkit built for Google Play Store and direct APK distribution.

## Architecture

- **Hub & Registry (`org.wisefowl.startrails`)**
  - `app/src/main/java/org/wisefowl/startrails/MainActivity.kt` — Dark modular home hub displaying the Astronomy modules with live status badges for active Star Trails captures and Red Light Filter intensity.
  - `app/src/main/java/org/wisefowl/startrails/module/ModuleRegistry.kt` — Declarative registry of astronomy modules (`Star Trails`, `Stack & Timelapse`, `Red Light Filter`).
  - `app/src/main/java/org/wisefowl/startrails/changelog/ChangelogActivity.kt` & `ChangelogParser.kt` — In-app release history viewer populated automatically from root `CHANGELOG.md` bundled into APK/AAB assets at build time.
- **Astronomy → Star Trails (`org.wisefowl.startrails.astronomy.startrails`)**
  - `CameraInfoProvider.kt` — Queries Camera2 back camera capabilities (exposure range, ISO range, zoom ratio range, OIS, optimal ~12MP 4:3 JPEG capture size).
  - `CaptureConfig.kt` — `BlendMode`, `CaptureStatus`, `CameraCapabilities`, `CaptureSettings`, `CaptureState`.
  - `StarTrailStacker.kt` — Lighten & Comet `IntArray` stacking engine, EXIF rotation handling, downscaled live preview generation, and MediaStore JPEG output (`Pictures/StarTrails/`).
  - `CaptureService.kt` — `ForegroundService` (`camera`) + `PARTIAL_WAKE_LOCK` owning the Camera2 session, capture loop, `StateFlow<CaptureState>`, and `activeSummary` badge state.
  - `StarTrailsActivity.kt` — Red night-vision UI, hardware-clamped manual controls, custom duration picker, OLED screen-off while unlocked, test shot preview, quick red-filter toggle, and history launcher.
  - `CaptureHistoryStore.kt` & `CaptureHistoryActivity.kt` — Persistent JSON capture log (`filesDir/startrails_history.json`) storing settings, output URIs/paths, and per-capture intermediate frame folders (`Pictures/StarTrails/StarTrails_<timestamp>/`), with thumbnail viewer, settings reuse, and `TRAIL/MP4` handoff.
- **Astronomy → Stack & Timelapse (`org.wisefowl.startrails.astronomy.lab`)**
  - `ImageSourceLoader.kt` — Discovers Star Trails frame folders under `Pictures/StarTrails/` via `MediaStore`, loads SAF folders (`DocumentsContract`) or multi-picked images with natural filename sorting.
  - `MediaLabProcessor.kt` — Offline Lighten/Comet JPEG restacker (`Pictures/StarTrails/`) and `MediaCodec` (`COLOR_FormatSurface`) + `MediaMuxer` H.264 MP4 encoder (`Movies/StarTrails/`) supporting standard timelapses and cumulative growing star trails videos.
  - `StackTimelapseActivity.kt` — Night-vision UI with source pickers, frame-range trimming, live preview, and clickable output file/folder links.
- **Astronomy → Red Light Filter (`org.wisefowl.startrails.astronomy.redlight`)**
  - `RedFilterService.kt` — `ForegroundService` (`specialUse`) rendering an edge-to-edge `TYPE_APPLICATION_OVERLAY` night-vision screen tint across all apps with persisted intensity (`SharedPreferences`).
  - `RedFilterTileService.kt` — Quick Settings `TileService` for one-tap toggling from the system shade.
  - `RedLightActivity.kt` — Night-vision control screen with toggle, intensity slider, presets, OLED Screen-Off toggle, and one-tap Quick Settings tile installer.
  - `ScreenOffActivity.kt` — Pure `#000000` OLED blackout while unlocked (no brightness override; double-tap wakes).
- **Shared Utilities (`org.wisefowl.startrails.util`)**
  - `PathOpener.kt` — Clickable image/video/folder opening helpers.
  - `QsTileInstaller.kt` — Android 13+ `StatusBarManager.requestAddTileService` one-tap Quick Settings tile installer.
  - `QsTilePreferencesActivity.kt` — Routes `ACTION_QS_TILE_PREFERENCES` tile long-presses to `RedLightActivity`.

## Key Implementation Rules

- **Astronomy-only scope:** Keep this repository focused strictly on astronomy / dark-sky imaging & night-vision tools. Keep `CAMERA` and hardware features `android:required="false"` in `AndroidManifest.xml`, and request permissions lazily inside each module.
- **Edge-to-edge insets:** Always apply `WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()` padding on every activity.
- **Camera2 manual pipeline:** Keep `CONTROL_MODE = CONTROL_MODE_AUTO` while locking `CONTROL_AE_MODE_OFF`, `CONTROL_AF_MODE_OFF`, and `CONTROL_AWB_MODE_DAYLIGHT` (setting `CONTROL_MODE_OFF` disables color correction and causes green-tinted frames). Always disable OIS and video stabilization during capture.
- **Coroutine cleanup:** Any session finalization/saving in `finally` blocks must run inside `withContext(NonCancellable)`.
- **Memory:** Keep full-res frames in reusable `IntArray` buffers and recycle decoded `Bitmap`s immediately; only allocate small downscaled bitmaps for live UI preview.
- **Offline-first:** Never require internet access or Play Services at runtime.

## Build & Verification

Requires JDK 17, Gradle 8.11.1 (pinned in `mise.toml`), and Android SDK 36 (`sdk.dir` in `local.properties`).

```bash
set -a && source ~/.config/startrails/signing.env && set +a
gradle assembleRelease bundleRelease --no-daemon
```

Verify the APK signature with:

```bash
apksigner verify --verbose --print-certs app/build/outputs/apk/release/app-release.apk
```

## Releases & Tagging Policy

- **Only tag substantial releases that the user wants to test or publish.** Do **not** tag every commit.
- Pushing a `v*` tag triggers [`.github/workflows/release.yml`](.github/workflows/release.yml), which signs both `StarTrails-vX.Y.Z.apk` (Obtainium) and `StarTrails-vX.Y.Z.aab` (Google Play Console) using GitHub Actions secrets (`KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`).
- Before creating a release tag:
  1. Add the release entry to `CHANGELOG.md` (automatically bundled into the in-app Changelog).
  2. Bump `versionCode` (integer) and `versionName` (matching the tag without `v`) in `app/build.gradle.kts`.
  3. Commit to `master`, then tag and push (`git tag vX.Y.Z && git push origin master vX.Y.Z`).
- **Never commit keystores, `signing.env`, service-account JSON keys, or `local.properties`.** Local release keystore backup lives outside the repo at `~/.config/startrails/`.
