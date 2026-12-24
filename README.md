<div align="center">

<img src="docs/assets/logo.png" width="112" alt="QM Updater logo" />

# QM Updater

**A lightweight, modern update center for Windows and Android.**
One repository · one version · two platforms.

[![Release](https://img.shields.io/github/v/release/MCheng404/qm-updater?style=flat-square)](https://github.com/MCheng404/qm-updater/releases)
[![License](https://img.shields.io/badge/License-GPL--3.0-blue?style=flat-square)](LICENSE)
[![Platforms](https://img.shields.io/badge/Platform-Windows%20%7C%20Android-0ea5e9?style=flat-square)](#installation)
[![Downloads](https://img.shields.io/github/downloads/MCheng404/qm-updater/total?style=flat-square)](https://github.com/MCheng404/qm-updater/releases)
[![Stars](https://img.shields.io/github/stars/MCheng404/qm-updater?style=flat-square)](https://github.com/MCheng404/qm-updater/stargazers)
[![Codeberg](https://img.shields.io/badge/Codeberg-MCheng404%2Fqm--updater-2185D0?style=flat-square&logo=codeberg&logoColor=white)](https://codeberg.org/MCheng404/qm-updater)
[![Coolapk](https://img.shields.io/badge/Coolapk-MCheng404-ff7a00?style=flat-square)](https://www.coolapk.com/u/22414815)

[English](README.md) · [简体中文](README.zh-CN.md) · [繁體中文](README.zh-TW.md) · [日本語](README.ja.md)

</div>

QM Updater keeps software up to date in one place. On **Windows** it unifies update checks for Agent platforms, npm, winget and pip; on **Android** it aggregates app stores, official websites and extendable sources with modern search, multi-threaded downloads and silent installation. Both platforms share the same version number and ship together in a single GitHub Release.

## Screenshots

### Windows Desktop

| Update center | About & update check |
| :---: | :---: |
| <img src="docs/assets/screenshots/desktop-updates.jpg" width="480" alt="Desktop update list" /> | <img src="docs/assets/screenshots/desktop-about.jpg" width="480" alt="Desktop about window" /> |
| Unified four-source update list with live logs | About, links and built-in updater |

### Android

| Miuix · Apps | Miuix · About | Liquid Glass · Apps |
| :---: | :---: | :---: |
| <img src="docs/assets/screenshots/android-miui-apps.jpg" width="220" alt="Miuix app list" /> | <img src="docs/assets/screenshots/android-miui-about.jpg" width="220" alt="Miuix about page" /> | <img src="docs/assets/screenshots/android-liquid-apps.jpg" width="220" alt="Liquid Glass app list" /> |
| Installed apps, package names and signatures | Version info, links and self-update | Floating controls and glass surfaces |

| Liquid Glass · Updates | Liquid Glass · About | ApkMirror · Updates |
| :---: | :---: | :---: |
| <img src="docs/assets/screenshots/android-liquid-updates.jpg" width="220" alt="Liquid Glass updates" /> | <img src="docs/assets/screenshots/android-liquid-about.jpg" width="220" alt="Liquid Glass about page" /> | <img src="docs/assets/screenshots/android-apkmirror-updates.jpg" width="220" alt="ApkMirror updates" /> |
| Multi-source updates and per-app download actions | Liquid Glass theme and dynamic wallpaper | Dark theme with ApkMirror candidates |

## Highlights

| | |
| --- | --- |
| 🪟 **Two platforms, one release** | Windows desktop (Tauri 2 + Rust + Vue 3) and Android (Kotlin + Jetpack Compose) share one version and one release page. |
| 🔄 **Rich update sources** | Agent platforms plus npm / winget / pip on desktop; 16 built-in Android update sources plus declarative JSON extension sources. |
| 🎨 **Two Android UI frontends** | Switch at runtime between **Miuix** (HyperOS style) and **Liquid Glass** (Glasmio + backdrop). |
| 🔐 **Flexible install modes** | System installer, Root, Shizuku and built-in ADB / wireless debugging pairing, with split-package support. |
| ⚡ **Fast and native** | GPU blur, predictive back, iOS-style scrolling, multi-threaded segmented downloads and CPU core-affinity scheduling. |
| 🌍 **Multilingual docs** | App UI in Simplified Chinese / Traditional Chinese / English; documentation in English, Chinese and Japanese. |

## Windows Desktop

- **Agent platforms & unified update checks** — check Agent platforms (OpenClaw, T3 Code, WorkBuddy, Claude, Antigravity, plus Claude Code, Codex CLI, Gemini CLI, OpenCode, Qwen Code, GitHub Copilot CLI and more), npm global packages, winget packages and pip packages in one list. Desktop Agent apps upgrade through winget; standalone CLIs use their own official updaters and verify the installed version afterwards.
- **Dual notifications** — in-app acrylic notifications and Windows system notifications, with configurable position and duration.
- **Themes** — Light / Dark / Follow system, six color presets, and custom accent color, text color, background opacity and corner radius.
- **Internationalization** — Simplified Chinese and English, switchable in settings.
- **Ignore management** — ignore a version (automatically restored when a newer version appears) or ignore forever with a removable blacklist.
- **Startup behavior** — optional launch at login and auto-check on startup, with a configurable delay for networks that need authentication first.
- **Font customization** — bundled LXGW Neo XiHei Plus, Inter and JetBrains Mono; pick a system font, a folder or a single font file.
- **Daily logs & About window** — logs written to disk per day, one-click open, and quick links to GitHub, Coolapk and Codeberg.
- **Native builds** — separate x64 and ARM64 builds.

## Android App

### Update sources

- **16 built-in sources**
  - Domestic: Official Site, Tencent MyApp, vivo App Store, Xiaomi Store, Coolapk, Appchina, 7723 Game.
  - Global: LSPosed Module Repo, GitHub, F-Droid, IzzyOnDroid, GitLab, Aptoide, APKPure, APKMirror, Google Play.
- **Official Site source (enabled by default)** — hand-tuned adapters for 24 popular apps (WeChat, Bilibili, QQ, QQ Music, NetEase Cloud Music, Tencent Video, iQIYI, Baidu Maps, Alipay, Douyu, WPS Office, Xunlei, Douyin, Meituan, Amap, UC Browser, Quark, NetEase Mail Master, TIM, Coolapk, Tongyi, Tencent Yuanbao, DeepSeek, Taobao), a generic page/script parser, custom sites, ABI-aware package selection, and post-download APK metadata inspection with package-name validation.
- **GitHub source** — choose Releases and/or Actions workflow artifact channels; Actions artifacts fall back to nightly.link suite URLs when anonymous API limits are hit. An optional Personal Access Token raises API limits; when empty, access stays anonymous, and the token is only sent to `api.github.com` (mirror URLs strip it).
- **APKMirror source** — resolve direct download links first; if Cloudflare Turnstile appears, complete verification in an in-app WebView and reuse the cached `cf_clearance`, or open the web page as fallback. The default mode and custom modes are configurable.
- **Play source** — region selection, safety checks and metadata support following Google Play conventions.
- **Verification** — SHA-256 and file-length checks, signature comparison, Tencent MyApp signature/offline checks, F-Droid strict signature matching and deduplication of Xiaomi candidates.
- **Ignore list** — dedicated screen for ignored apps so items can be restored at any time.

### Search

- **Modernized multi-source search** — parallel per-source coroutines with individual timeouts, progressive result aggregation, query normalization (NFKC, tokenization, package names), relevance ranking and LRU caching.
- **Chinese-friendly matching** — pinyin4j full-pinyin and initial-letter search (including polyphonic characters) and Jaro-Winkler typo tolerance.
- **AppMarket-aligned sources** — Coolapk, Appchina, 7723 Game and the LSPosed Module Repo add search and update checks with official public source icons, alongside Tencent MyApp, vivo App Store and Xiaomi Store search, APKMirror, F-Droid, IzzyOnDroid, GitHub, GitLab, APKPure, Aptoide, Google Play and Official Site.
- **Search source settings** — a dedicated page with a master online-search switch, independent per-source switches (separate from update sources), and filters for sponsored results, quick/cloud games and pre-registration apps.
- **Installed-version awareness** — online results match installed apps by package name and display known local versions instead of `?` where available.

### Download & installation

- **Modern download engine** — OkHttp + coroutines + HTTP Range multi-segment downloads (2–8 connections, default 4), pause / resume / cancel, retry with exponential backoff, disk-space precheck, resume support and length/SHA-256 verification.
- **APK cache** — completed packages stay in `filesDir/apk-cache` so closing the app or waiting on the system installer no longer forces a re-download; adjustable 256 MB–4 GB (default 1 GB), LRU eviction, one-tap clear.
- **Silent installation** — Root, Shizuku, or the built-in ADB client; wireless debugging pairing flow with pairing-code guidance, and ADB settings move into Developer options when Shizuku is available and working.
- **Split packages & system installer fixes** — xapk/apks support with base.apk first, app label and `.apk` entry suffixes so the system installer no longer shows N/A.
- **Install source control** — optional fake Google Play installer source (`com.android.vending`) for silent installs (does not bypass Play Integrity).
- **Instant feedback & preflight** — tapping download immediately updates the card and global progress bar; a second tap is rejected as already running; missing links, disconnected silent channels or missing permissions are reported before downloading.
- **Download card state** — downloading cards switch to a focused layout with app name, progress bar, status text, target version and action buttons.
- **Desktop-grade notifications** — download/install progress in the notification shade, optional top or bottom floating bar position, and detailed failure reasons.

### Interface & experience

- **Dual UI frontends** — switch between Miuix and Liquid Glass instantly; Liquid Glass requires Android 12+ and automatically falls back to Miuix on older devices.
- **Themes & accent colors** — Light / Dark / Follow system; accent source can follow the current app background (default), system wallpaper (Material You, Android 12+) or a custom color.
- **Dynamic wallpapers** — five code-drawn animated backgrounds enabled by default, plus solid colors and custom images with opacity controls.
- **GPU effects & motion** — Haze 2.3.0 GPU blur for top/bottom bars, self-developed GPU wallpaper blur, optional GPU acceleration switch, dual-style pull-to-refresh, floating capsule top bar and smoother frontend transition animations.
- **Interaction tuning** — predictive back presets per style with configurable exit direction, iOS-style scrolling (default) plus classic/custom modes, high-refresh-rate optimizations, font-scale touch fixes, and thread/core-affinity scheduling (big/medium/little cores via JNI).
- **App details** — app icon, package name, installed version, signature SHA-256/SHA-1, candidate source/version and package SHA-256 with one-tap copy; cached icons avoid repeated loading jank.
- **Onboarding** — required permissions step (notifications, install unknown apps, battery optimization, wireless debugging ADB), step transition animations and a clean single-column layout.
- **Self-update** — check for updates from About and download/install in-app with a floating update dialog that shows the changelog; adapts to both UI styles.
- **Developer mode** — toggle in About to unlock developer settings, including custom source request device info and debugging options.
- **Extensions & cloud drives** — declarative JSON extension sources (no code execution), built-in gndown and osssr examples (off by default, deletable and restorable), and built-in direct-link parsers for Lanzou, Quark, 123pan, CTFile and Baidu Netdisk.
- **MCP service** — built-in MCP server page with endpoint/token display, LAN badge, copyable ADB port-forwarding command and tool catalog, styled for both frontends.

## Installation

Download the latest build from the [Releases](https://github.com/MCheng404/qm-updater/releases) page. Every release contains both platforms under one version:

| Platform | Asset |
| --- | --- |
| Windows x64 | `qm-updater-<version>-x64-setup.exe` (installer) / `qm-updater-x64.exe` (portable) |
| Windows ARM64 | `qm-updater-<version>-arm64-setup.exe` (installer) / `qm-updater-arm64.exe` (portable) |
| Android | `qm-updater-<version>-universal.apk` plus `-arm64-v8a.apk`, `-armeabi-v7a.apk`, `-x86_64.apk` and `-x86.apk` per-ABI APKs (minSdk 26; self-update picks the matching ABI) |

- Release notes include a **Device Installation Guide** table whose links download the matching asset directly.
- `SHA256SUMS.txt` covers all release artifacts; source code is mirrored on [Codeberg](https://codeberg.org/MCheng404/qm-updater).

## Build from Source

### Requirements

| Target | Requirements |
| --- | --- |
| Desktop | Node.js, npm, stable Rust toolchain, Windows VS Build Tools (WebView2 on Windows) |
| Android | JDK 17, Android SDK Platform 37.2, NDK 27.2.12479018, CMake 3.22.1 (Gradle wrapper included) |

```bash
# ---- Windows desktop ----
npm install
npm run tauri:dev          # development mode
npm run tauri:build        # x64 release
npm run tauri:build -- --target aarch64-pc-windows-msvc   # ARM64 release

# ---- Android ----
cd android
./gradlew :app:testDebugUnitTest :app:assembleDebug     # unit tests + debug APK
./gradlew :app:assembleRelease                          # release APKs (ABI splits)
```

- Android `versionName` / `versionCode` are derived from the root `package.json` and commit count; CI can override them with `BUILD_VERSION` / `BUILD_NUMBER`.
- Android requires `compileSdk = 37.2` because of AAR metadata from Glasmio and AndroidX Compose; `targetSdk` stays 37 and `minSdk` stays 26.

## Project Structure

```text
.
├── docs/
│   ├── assets/                  # Logo and README screenshots
│   ├── releases/                # Curated release notes (vX.Y.Z.md)
│   ├── wiki/                    # Wiki sources: extension guide, examples, FAQ
│   └── Source-Extensions.md
├── src/                         # Desktop frontend (Vue 3 + TypeScript)
│   ├── views/                   # MainView / SettingsView / AboutView / NotifyView
│   ├── components/              # TitleBar / UpdateItem / ToastCard
│   └── app/                     # i18n / theme / font / settings / stores / icons
├── src-tauri/                   # Desktop backend (Rust + Tauri 2)
│   └── src/sources/             # agent (Agent platforms) / npm / winget / pip
├── android/                     # Android app (Kotlin + Jetpack Compose)
│   └── app/src/main/kotlin/com/qm/updater/
│       ├── repository/          # Update / search / source implementations
│       ├── download/            # APKMirror resolver, Cloudflare challenge broker
│       ├── service/             # Retrofit services & GitHub auth interceptor
│       ├── viewmodel/           # Search, settings, install flow
│       ├── util/                # Downloader, installers, Xiaomi signer, mirrors
│       └── ui/                  # Compose screens, dual frontend, components
├── scripts/                     # Version sync, release notes, checks, CI helpers
└── .github/workflows/           # auto-tag.yml, release.yml, test-build.yml
```

## CI & Release

- **Single source of truth**: the root `package.json` `version`.
- **Push-to-release**: bump the version and push `refactor/vue-frontend`; [`auto-tag.yml`](.github/workflows/auto-tag.yml) creates `vX.Y.Z` when missing and dispatches [`release.yml`](.github/workflows/release.yml).
- **One release for both platforms**: `release.yml` builds Windows x64/ARM64 installers and portable builds plus Android release APKs in parallel, then publishes them in one GitHub Release.
- **Release notes**: curated notes are loaded from `docs/releases/vX.Y.Z.md` when present, followed by the generated Device Installation Guide table.
- **Manual builds**: `workflow_dispatch` is available on both `release.yml` and `test-build.yml` (prerelease test builds use `vX.Y.Z-build.<run>` tags when the release tag already exists).

## Documentation & Community

- **Wiki sources**: [Home](docs/wiki/Home.md) · [Extension guide](docs/wiki/Source-Extensions.md) · [Examples](docs/wiki/Source-Extension-Examples.md) · [Troubleshooting](docs/wiki/Source-Extensions-Troubleshooting.md)
- **Extension schema example**: [`docs/Source-Extensions.example.json`](docs/Source-Extensions.example.json)
- **Release notes archive**: [`docs/releases/`](docs/releases)
- **Issues & feedback**: [GitHub Issues](https://github.com/MCheng404/qm-updater/issues)
- **Mirror**: [Codeberg](https://codeberg.org/MCheng404/qm-updater)
- **Author**: [GitHub @MCheng404](https://github.com/MCheng404) · [Coolapk](https://www.coolapk.com/u/22414815) · [Codeberg](https://codeberg.org/MCheng404)

## Credits

QM Updater stands on the work of many open-source projects. The in-app **About → Open-source references** page lists the full catalog with original repository descriptions. Notable references include:

- **AppMarket** — search source implementations and parsing rules for Coolapk, Appchina, 7723 Game, the LSPosed Module Repo, Tencent MyApp, vivo and Xiaomi stores
- **Miuix**, **Glasmio**, **Haze**, **AndroidLiquidGlass / backdrop**, **androidx graphics-shapes**, **HyperNotification** — Android UI systems, GPU effects and focus notification support
- **Mihon** and **web-to-app** — references for in-app Cloudflare verification and cookie reuse
- **ApkUpdater** and other upstream projects — inspiration and early architecture

All trademarks and application names belong to their respective owners.

## License

QM Updater is licensed under the **GNU General Public License v3.0**. See [LICENSE](LICENSE) for details.