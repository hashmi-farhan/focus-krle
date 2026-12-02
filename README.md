# focuskrle (Android)

Student anti-distraction Android app powered by a Kotlin native blocking engine (`UsageStatsManager`, `AccessibilityService`, `BlockActivity`, `ForegroundService`) and the `focuskrle` WebView UI (`app/src/main/assets/index.html`).

## Features
- **WebView UI + Native Bridge (`FocusJsBridge`)**: Syncs apps, daily limits, emergency usage, password hash, study shield, and strict focus sessions in `SharedPreferences` JSON.
- **Usage Tracking (`UsageTracker`)**: Uses `UsageStatsManager.queryEvents()` from local midnight for accurate today screen time.
- **Real App & Short-Video Blocking (`BlockerAccessibilityService`)**:
  - Enforces daily limits (`limit + emergency + password extra`).
  - Locks all non-free apps during Strict focus sessions.
  - Detects **Instagram Reels**, **YouTube Shorts**, **Snapchat Spotlight**, and **Facebook Reels** via easily editable view IDs / content descriptions in `ShortVideoRules.kt`.
  - Scans browser URL bars for adult keywords when Study Shield is enabled.
- **Block Screen (`BlockActivity`)**: Shows reason, emergency buttons (`+5/+10/+15/+20` min, max `20` min/day per app), SHA-256 salted password override (`3` wrong attempts -> `30s` lock, `+15` min on success, disabled on YouTube), and routes Back directly to Home screen.
- **Live Notification (`FocusMonitorService`)**: Ongoing notification updated every minute with today's screen time, top app, and focus time.
- **GitHub Actions**: `.github/workflows/build.yml` builds `app-debug.apk` on every push.
