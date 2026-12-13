# StarTrails

Offline Android Camera2 app for capturing live-stacked star trails on Google Pixel (and other Camera2 manual-sensor phones) mounted on a tripod or GorillaPod.

[![Get it on Obtainium](https://raw.githubusercontent.com/ImranR98/Obtainium/main/assets/graphics/badge_obtainium.png)](https://apps.obtainium.imranr.dev/redirect?r=obtainium://add/https://github.com/paranoidsp/star-trails)

## Install & Auto-Update with Obtainium

1. Install [Obtainium](https://github.com/ImranR98/Obtainium/releases/latest) on your Android phone.
2. Tap the **Get it on Obtainium** badge above — or open Obtainium → **Add App** → paste `https://github.com/paranoidsp/star-trails` → **Add**.
3. Obtainium automatically tracks GitHub Releases and installs signed `StarTrails-v*.apk` updates in one tap.

*(You can also download the latest APK directly from [GitHub Releases](https://github.com/paranoidsp/star-trails/releases/latest).)*

> **Note:** Releases starting at `v1.0.2` are signed with a persistent release keystore in GitHub Actions. If you previously installed an early `v1.0.0` or `v1.0.1` debug-signed build from Google Drive, uninstall it once before installing `v1.0.2` — every future release will upgrade cleanly in place.

## Features

- **Manual Camera2 controls:** Dynamically queries your phone's actual shutter speed and ISO limits, locks optical infinity focus (`0.00` diopters + fine-tune slider), locks Daylight white balance (zero sky color drift), and disables OIS/EIS to prevent tripod drift.
- **0.5x Ultrawide & 1x Main lens switching** via `CONTROL_ZOOM_RATIO`.
- **Live Stacking:** Continuous back-to-back ~12MP exposures stacked in real time with **Lighten** (classic solid trails) or **Comet** (fading trails) blend modes.
- **Field-ready:**
  - **Test Shot** mode to check framing, brightness, and focus before starting a long stack.
  - **Start delay** (`0s` / `3s` / `5s` / `10s`) so GorillaPod vibrations settle before frame 1.
  - **Foreground Service + WakeLock** and periodic auto-save checkpoints every 5 frames to `Pictures/StarTrails/` (updates a single clean JPEG per session).
  - **Red Night-Vision UI + `DIM` Stealth Mode** (drops screen brightness to minimum; double-tap to wake).
  - Optional toggle to also save individual frames for timelapses or desktop restacking.

## Quick Field Guide (Pixel + GorillaPod)

1. Mount on your tripod/GorillaPod and pick **0.5x UW** (wider sky arcs) or **1x Main** (brighter stars).
2. Start with **Shutter: 15s** (or your device's max shown in the top bar), **ISO: 800** (`1600` under very dark skies, `400` with moonlight/light pollution), and **Focus: ∞ LOCK**.
3. Tap **TEST SHOT** to confirm stars are pinpoint-sharp and the sky isn't blown out.
4. Set **Start Delay: 5s** and **Duration** (`30m`, `1h`, or `∞`), tap **START TRAILS**, then tap **DIM**.

## Releasing a New Version

Releases are built and signed automatically by [`.github/workflows/release.yml`](.github/workflows/release.yml) whenever a `v*` tag is pushed:

1. Bump `versionCode` and `versionName` in `app/build.gradle.kts`.
2. Commit, tag, and push:
   ```bash
   git tag v1.0.3
   git push origin master v1.0.3
   ```
3. GitHub Actions builds `app-release.apk`, verifies its signature with `apksigner`, and publishes `StarTrails-v1.0.3.apk` to GitHub Releases (picked up automatically by Obtainium).

## Local Build

Requires JDK 17 and Android SDK 35 (`sdk.dir` in `local.properties`):

```bash
gradle assembleRelease
```

Without release keystore env vars (`KEYSTORE_PATH`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`), local builds fall back to Android debug signing.
