# QM Updater

[![GitHub release](https://img.shields.io/github/v/release/MCheng404/qm-updater)](https://github.com/MCheng404/qm-updater/releases)
[![GitHub license](https://img.shields.io/github/license/MCheng404/qm-updater)](https://github.com/MCheng404/qm-updater/blob/main/LICENSE)
[![GitHub downloads](https://img.shields.io/github/downloads/MCheng404/qm-updater/total)](https://github.com/MCheng404/qm-updater/releases)
[![Codeberg](https://img.shields.io/badge/Codeberg-MCheng404%2Fqm--updater-2185D0?logo=codeberg&logoColor=white)](https://codeberg.org/MCheng404/qm-updater)

**[简体中文](README.zh-CN.md) | [繁體中文](README.zh-TW.md) | English**

One repository, two platforms: a unified software updater for **Windows desktop** and **Android**.

- **Desktop** (Tauri 2 + Rust + TypeScript): unified update checks across npm / winget / pip / OpenClaw.
- **Android** (Kotlin + Compose, `android/`): multi-source app updates with Root / Shizuku silent install.

Version numbers of both platforms stay in sync — one Git tag (`vX.Y.Z`) publishes both in a single GitHub Release. Source code is also mirrored on [Codeberg](https://codeberg.org/MCheng404/qm-updater).

## Features

### Desktop (Windows)

- 🔄 **Four-source unified update check** — npm global packages, winget software, pip Python packages, and OpenClaw
- 📢 **Dual-mode notifications** — In-app acrylic notifications + Windows system notifications, with customizable position and duration
- 🎨 **Theme customization** — Light / Dark / System follow, 6 color presets, custom accent color / text color / background opacity / corner radius
- 🌍 **Multi-language support** — Simplified Chinese / English, switch in settings
- 🚫 **Ignore management** — Ignore this version (auto-recovers after version change) / Ignore forever (blacklist, removable)
- ⚡ **Auto-start on boot** — Optional auto-start + auto-check on startup, with customizable delay for network authentication (e.g. campus Wi-Fi)
- 🖋️ **Font customization** — Built-in LXGW Neo XiHei Plus / Inter / JetBrains Mono; change the UI font from the system font list, a directory, or a single font file
- 📄 **Daily logs** — Logs written to disk per day, open with one click from Settings
- 🪟 **About window** — Software intro, GitHub / Coolapk / Codeberg links, check for updates
- 🖥️ **Dual architecture support** — x64 and ARM64 independent builds

### Android (`android/`)

- 🔍 **Multi-source updates** — APKPure / Aurora / GitHub release aggregation, batch update check
- 🔐 **Silent install** — Root / Shizuku / wireless-debugging ADB channels install without confirmation; split packages (xapk/apks) fall back to the system session (base.apk first, app label set, so the installer no longer shows N/A)
- 🛡️ **Fake Google Play install source** — records `com.android.vending` as installer on silent install to bypass "install from Google Play" source checks (configurable; does not bypass Play Integrity)
- 🔔 **Progress notifications** — download / install progress bar in the notification shade, failure details in the notification
- 📶 **Wireless debugging ADB (no root, no confirmation)** — Settings → Install → Wireless debugging ADB: Shizuku acts as the ADB client through the system "wireless debugging + pairing code" flow, giving shell (uid 2000) permission. The page shows developer-options / wireless-debugging / Shizuku / ADB-grant status, jumps straight to the wireless-debugging screen when the ROM has one (otherwise to developer options, with a hint saying which row to tap), and walks the six-step flow including "type the pairing code into Shizuku's notification". Install mode can be pinned to "Wireless ADB"; when it is not connected the app says so instead of silently falling back to root.
- 💾 **Install package cache** — downloaded packages stay in `filesDir/apk-cache` (1 GB default, adjustable 256 MB–4 GB in Settings → Install): closing the app, the process being reclaimed, or the system installer waiting for confirmation no longer forces a re-download — the next attempt reuses the cached files. Over-limit entries are evicted least-recently-used first; the settings page shows usage and clears it in one tap. Split packages are checked by file count and re-downloaded when the split set differs.
- ⚡ **Instant click response** — tapping download lights the row up immediately (button turns into a spinner, the global bar at the bottom shows "updating <app>") instead of waiting for the IO thread to start; a second tap on the same app answers "already downloading or installing" instead of queueing a duplicate. A preflight runs before any traffic is spent: missing download link, silent channel not connected (ADB / root) and missing install permission are reported at once rather than after a full package is fetched.
- 🧭 **Onboarding layout fix** — step content is now laid out in a single column, so titles, groups and notes no longer render on top of each other; transitions only slide the new page in while the old one fades out quickly.
- 🩺 **Installer and onboarding fixes** — the system installer showing N/A for split packages is fixed (`SessionParams.setAppLabel` plus `.apk` suffixes on written entries); "Ignore this version" now really asks for confirmation on both the apps and updates screens (the apps screen used to read a stale state, the updates screen had no confirmation at all); onboarding gained a "Permissions" step covering notifications, install-unknown-apps, battery optimization and wireless-debugging ADB, refreshed automatically when you come back to the page.

## Installation

Go to the [Releases](https://github.com/MCheng404/qm-updater/releases) page. One release contains both platforms:

| Platform | Files |
|----------|-------|
| Windows x64 | `qm-updater-<version>-x64-setup.exe` (installer) / `qm-updater-x64.exe` (portable) |
| Windows ARM64 | `qm-updater-<version>-arm64-setup.exe` (installer) / `qm-updater-arm64.exe` (portable) |
| Android | `qm-updater-<version>-universal.apk` (all ABIs), plus `-arm64-v8a.apk` / `-armeabi-v7a.apk` / `-x86_64.apk` / `-x86.apk` per-ABI APKs (minSdk 26; auto-update selects the matching ABI) |

## Build from source

```bash
# ---- Desktop (Windows, requires Rust + Node + VS Build Tools) ----
npm install
npm run tauri:dev          # development mode
npm run tauri:build        # x64 release
npm run tauri:build -- --target aarch64-pc-windows-msvc   # ARM64 release

# ---- Android (requires JDK 17 + Android SDK, Gradle wrapper included) ----
cd android
./gradlew :app:assembleDebug     # debug APK
./gradlew :app:assembleRelease   # release (versionName/versionCode read from repo-root package.json; CI may override via BUILD_VERSION/BUILD_NUMBER)
```

## Project Structure

```
├── src/                    # Desktop frontend (Vue 3)
│   ├── views/             # MainView / SettingsView / AboutView / NotifyView
│   ├── components/        # TitleBar / UpdateItem / ToastCard
│   └── app/               # i18n / theme / font / settings / stores / icons
├── src-tauri/             # Desktop Rust backend (Tauri 2)
│   └── src/
│       ├── main.rs / lib.rs
│       ├── font.rs / logfile.rs
│       └── sources/       # npm.rs / winget.rs / pip.rs / openclaw.rs
├── android/               # Android app (Kotlin + Compose, independent Gradle project)
│   ├── app/src/main/kotlin/com/qm/updater/
│   │   ├── repository/    # updates / search / GitHub release checks
│   │   ├── viewmodel/     # install flow, notifications
│   │   ├── util/          # Downloader / RootInstaller / SessionInstaller
│   │   └── ui/            # Compose screens
│   └── gradle/            # Gradle wrapper 9.7.1 (mirrored)
├── .github/workflows/     # auto-tag.yml: push to release branch auto-tags; release.yml: tag → desktop + Android same-version Release
└── scripts/               # version sync and release notes helpers
```

## CI / Release

**Push-to-release**: `package.json` `version` is the single source of truth. Bump the version and push the `refactor/vue-frontend` branch — [auto-tag.yml](.github/workflows/auto-tag.yml) creates the `vX.Y.Z` tag automatically (skipped when the version is unchanged) and triggers [release.yml](.github/workflows/release.yml) to build the desktop installer/portable (x64 + ARM64, optional Authenticode signing) and the Android release APK in parallel, then publish **one Release with both platforms** under the same version number. A manual `workflow_dispatch` trigger is also available. `SHA256SUMS.txt` at the release root covers all 9 artifacts. Release notes include a default "Device Installation Guide" table whose links download the matching assets directly (test builds generate a table for their actual artifacts).

## License

MIT
