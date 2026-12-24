# Changelog

All notable changes to **Star Trails** are documented here and bundled directly inside the app.

## v2.0.0 — 2026-12-24
- Rebuilt **Star Trails** as a modular dark-sky astronomy suite with a clean home hub, live module status badges, and an in-app **Changelog** viewer.
- **Star Trails** capture upgrades:
  - Added **Custom Duration** picker (hours & minutes, up to 24h) with elapsed/target timer.
  - Added pure `#000000` **OLED Screen-Off (keep unlocked)** mode that hides status/navigation bars with zero brightness override (single-tap peeks status, double-tap wakes without a lock screen flash).
  - Added persistent **Capture History** (`HIST` button) logging date/time, frame count, duration, camera settings, thumbnails, and per-capture intermediate frame folders (`Pictures/StarTrails/StarTrails_<timestamp>/`), with one-tap **Open**, **Reuse**, and **TRAIL/MP4** lab handoff.
- Added **Stack & Timelapse** offline lab module: combine saved Star Trails capture folders, any phone folder, or multi-selected images into **Star Trails (JPG)** (Lighten or Short/Med/Long Comet), **Timelapse (MP4)**, or **Growing Trails (MP4)** (`15 / 24 / 30 / 60 fps`, `1080p / 4K`) with frame-range trimming, live preview, and clickable output paths.
- Upgraded **Red Light Filter** into its own dedicated module with `10%`–`90%` intensity slider + presets, edge-to-edge overlay across gesture navigation bars, **OLED Screen-Off (keep unlocked)** toggle + notification action, Quick Settings tile, one-tap **Add Red Light Tile to Quick Settings** button (Android 13+), and tile long-press routing.
- Upgraded to `compileSdk 36` / `targetSdk 36` (Android 16) and added signed `.aab` bundle builds for Google Play Store publishing alongside `.apk` releases.

## v1.0.3 — 2026-12-13
- Fixed status bar insets and added initial system-wide red light filter.

## v1.0.2 — 2026-12-13
- Added GitHub Actions release signing workflow and Obtainium update support.

## v1.0.1 — 2026-12-13
- Fixed session finalization cleanup using `NonCancellable` coroutine context.

## v1.0.0 — 2026-12-13
- Initial offline Camera2 live-stacked Star Trails Android app.
