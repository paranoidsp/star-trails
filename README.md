# Star Trails

Offline modular Android astronomy toolkit (`org.wisefowl.startrails`) for dark-sky imaging and night-vision field use.

[![Get it on Obtainium](https://raw.githubusercontent.com/ImranR98/Obtainium/main/assets/graphics/badge_obtainium.png)](https://apps.obtainium.imranr.dev/redirect?r=obtainium://add/https://github.com/paranoidsp/star-trails)

## Modules

- **Star Trails** — Manual Camera2 live-stacked long exposures (`Lighten` & `Comet` modes), 0.5x UW / 1x Main lens switching, optical infinity lock + fine-tune slider, custom duration picker (up to 24h), test shot preview, pure `#000000` OLED Screen-Off while unlocked, foreground service + periodic auto-save to `Pictures/StarTrails/`, and persistent **Capture History** with per-capture raw frame folders.
- **Stack & Timelapse** — Offline lab to combine saved capture folders, any phone folder, or multi-selected images into restacked **Star Trails (JPG)** (Lighten or Short/Med/Long Comet), **Timelapse (MP4)**, or **Growing Trails (MP4)** (`15 / 24 / 30 / 60 fps`, `1080p / 4K`) saved to `Movies/StarTrails/`, with frame-range trimming and live preview.
- **Red Light Filter** — System-wide night-vision red screen overlay (`10%`–`90%` + presets) across all apps and navigation bars, pure `#000000` OLED Screen-Off while unlocked, persistent notification with quick actions, Quick Settings tile, and one-tap **Add Red Light Tile to Quick Settings** button (Android 13+).

## Install & Updates

- **Obtainium:** Tap the badge above or add `https://github.com/paranoidsp/star-trails` in Obtainium to track signed `StarTrails-v*.apk` GitHub Releases.
- **Direct APK / Play Store AAB:** Each tagged release publishes both `StarTrails-vX.Y.Z.apk` and `StarTrails-vX.Y.Z.aab` (Android App Bundle, `targetSdk 36`).

## Local Build

Requires JDK 17, Gradle 8.11.1 (pinned in `mise.toml`), and Android SDK 36 (`sdk.dir` in `local.properties`):

```bash
source ~/.config/startrails/signing.env
gradle assembleRelease bundleRelease --no-daemon
```

## Privacy

Star Trails is 100% offline with zero network permissions, analytics, or telemetry. See [PRIVACY_POLICY.md](PRIVACY_POLICY.md).

## License

MIT — see [LICENSE](LICENSE).
