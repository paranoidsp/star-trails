# Privacy Policy — Star Trails

**Effective Date:** December 24, 2026

**Star Trails** (`org.wisefowl.startrails`) is a completely offline dark-sky astrophotography toolkit.

## Data Collection
- **We do not collect, store, transmit, or share any personal data.**
- The app has **no internet permission**, no analytics, no crash-reporting SDKs, no advertisements, and no third-party tracking.

## Permissions & On-Device Processing
All processing happens strictly on your device:
- **Camera (`CAMERA`):** Used exclusively when you initiate a Star Trails capture or test shot. Photos are saved directly to your device's shared media storage (`Pictures/StarTrails/`).
- **Display over other apps (`SYSTEM_ALERT_WINDOW`):** Requested lazily only if you enable the optional Red Light Filter module to preserve night vision across apps.
- **Notifications (`POST_NOTIFICATIONS`) & Foreground Services (`camera`, `specialUse`):** Used to keep active long-exposure Star Trails captures and the Red Light Filter running reliably with quick stop/screen-off controls.
- **Wake Lock (`WAKE_LOCK`):** Prevents CPU sleep during active multi-frame long-exposure captures.

## Storage & Local Preferences
- Captured images and rendered timelapses are stored locally in `Pictures/StarTrails/` and `Movies/StarTrails/`.
- Capture history metadata and Red Light Filter intensity preferences are stored locally in app-private storage and are deleted automatically if you uninstall the app.

## Contact
For questions or issues, please open an issue at [github.com/paranoidsp/star-trails](https://github.com/paranoidsp/star-trails).
