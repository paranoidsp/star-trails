# StarTrails

Offline Android Camera2 app for capturing live-stacked star trails on Google Pixel (and other Camera2 manual-sensor phones) mounted on a tripod or GorillaPod.

## Features
- **Manual Camera2 controls:** Dynamically queries device shutter speed and ISO limits, locks optical infinity focus (`0.00` diopters + fine-tune slider), locks Daylight white balance, and disables OIS/EIS to prevent tripod drift.
- **0.5x Ultrawide & 1x Main lens switching** via `CONTROL_ZOOM_RATIO`.
- **Live Stacking:** Continuous back-to-back ~12MP exposures stacked in real time with **Lighten** (classic solid trails) or **Comet** (fading trails) blend modes.
- **Field-ready:**
  - **Test Shot** mode to check framing, brightness, and focus before starting a long stack.
  - **Start delay** (`0s` / `3s` / `5s` / `10s`) to let tripod vibrations settle.
  - **Foreground Service + WakeLock** and periodic auto-save checkpoints every 5 frames to `Pictures/StarTrails/`.
  - **Red Night-Vision UI + `DIM` Stealth Mode** (double-tap to wake).
  - Optional saving of individual frames for timelapses or desktop restacking.

## Build
Requires JDK 17 and Android SDK 35 (`sdk.dir` in `local.properties`).

```bash
gradle assembleRelease
```

The signed APK is written to `app/build/outputs/apk/release/app-release.apk`.
