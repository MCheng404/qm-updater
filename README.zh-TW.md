<div align="center">

<img src="docs/assets/logo.png" width="112" alt="QM Updater 圖示" />

# QM Updater

**輕量、現代的 Windows 與 Android 雙端統一更新中心。**
一個倉庫 · 一個版本號 · 雙端同步發佈。

[![Release](https://img.shields.io/github/v/release/MCheng404/qm-updater?style=flat-square)](https://github.com/MCheng404/qm-updater/releases)
[![License](https://img.shields.io/badge/License-GPL--3.0-blue?style=flat-square)](LICENSE)
[![Platforms](https://img.shields.io/badge/Platform-Windows%20%7C%20Android-0ea5e9?style=flat-square)](#安裝)
[![Downloads](https://img.shields.io/github/downloads/MCheng404/qm-updater/total?style=flat-square)](https://github.com/MCheng404/qm-updater/releases)
[![Stars](https://img.shields.io/github/stars/MCheng404/qm-updater?style=flat-square)](https://github.com/MCheng404/qm-updater/stargazers)
[![Codeberg](https://img.shields.io/badge/Codeberg-MCheng404%2Fqm--updater-2185D0?style=flat-square&logo=codeberg&logoColor=white)](https://codeberg.org/MCheng404/qm-updater)
[![Coolapk](https://img.shields.io/badge/Coolapk-MCheng404-ff7a00?style=flat-square)](https://www.coolapk.com/u/22414815)

[English](README.md) · [简体中文](README.zh-CN.md) · **繁體中文** · [日本語](README.ja.md)

</div>

QM Updater 把軟體更新集中到一個地方。**Windows 端**統一檢查 Agent 平台、npm、winget 與 pip；**Android 端**聚合應用商店、官網直鏈與可擴展來源，提供現代化搜尋、多執行緒下載與靜默安裝。雙端版本號同源，一次 GitHub Release 同時發佈。

## 介面展示

### Windows 桌面端

| 更新中心 | 關於與檢查更新 |
| :---: | :---: |
| <img src="docs/assets/screenshots/desktop-updates.jpg" width="480" alt="桌面端更新列表" /> | <img src="docs/assets/screenshots/desktop-about.jpg" width="480" alt="桌面端關於視窗" /> |
| 多源統一更新列表與即時執行日誌 | 關於頁、連結入口與內建更新檢查 |

### Android 端

| Miuix · 應用 | Miuix · 關於 | Liquid Glass · 應用 |
| :---: | :---: | :---: |
| <img src="docs/assets/screenshots/android-miui-apps.jpg" width="220" alt="Miuix 應用列表" /> | <img src="docs/assets/screenshots/android-miui-about.jpg" width="220" alt="Miuix 關於頁" /> | <img src="docs/assets/screenshots/android-liquid-apps.jpg" width="220" alt="Liquid Glass 應用列表" /> |
| 已安裝應用、套件名稱與簽章概覽 | 版本資訊、連結與自更新 | 懸浮控制項與玻璃質感介面 |

| Liquid Glass · 更新 | Liquid Glass · 關於 | ApkMirror · 更新 |
| :---: | :---: | :---: |
| <img src="docs/assets/screenshots/android-liquid-updates.jpg" width="220" alt="Liquid Glass 更新列表" /> | <img src="docs/assets/screenshots/android-liquid-about.jpg" width="220" alt="Liquid Glass 關於頁" /> | <img src="docs/assets/screenshots/android-apkmirror-updates.jpg" width="220" alt="ApkMirror 更新列表" /> |
| 多來源更新與逐應用下載操作 | Liquid Glass 主題與動態桌布 | 深色主題下的 ApkMirror 候選版本 |

## 專案亮點

| | |
| --- | --- |
| 🪟 **雙端同源發佈** | Windows 桌面端（Tauri 2 + Rust + Vue 3）與 Android 端（Kotlin + Jetpack Compose）共享版本號與 Release 頁面。 |
| 🔄 **豐富的更新來源** | 桌面端 Agent 平台 + 多源生態（Agent / npm / winget / pip）；Android 端 16 個內建更新來源，並支援宣告式 JSON 擴展來源。 |
| 🎨 **Android 雙前端** | 執行時切換 **Miuix**（HyperOS 風格）與 **Liquid Glass**（Glasmio + backdrop 液態玻璃）。 |
| 🔐 **多種安裝方式** | 系統安裝器、Root、Shizuku 與自研 ADB / 無線偵錯配對，支援分卷安裝。 |
| ⚡ **高效能與原生體驗** | GPU 模糊、預測性返回、iOS 風格滑動、多執行緒分段下載與按核心排程。 |
| 🌍 **多語言文件** | 應用內支援簡體中文 / 繁體中文 / 英文；倉庫文件提供英文、中文與日文。 |

## Windows 桌面端

- **Agent 平台與多源統一更新檢查** — 集中檢查 Agent 平台（OpenClaw、T3 Code、WorkBuddy、Claude、Antigravity，以及 Claude Code、Codex CLI、Gemini CLI、OpenCode、Qwen Code、GitHub Copilot CLI 等）、npm 全域套件、winget 軟體與 pip 套件；桌面版 Agent 沿用 winget 升級，獨立 CLI 走各自官方更新方式並驗證版本。
- **雙模式通知** — 應用內亞克力通知與 Windows 系統通知，位置與時長可自訂。
- **主題自訂** — 淺色 / 深色 / 跟隨系統，6 種配色預設，可自訂強調色、文字色、背景濃度與圓角。
- **多語言** — 簡體中文與 English，設定中一鍵切換。
- **忽略管理** — 忽略此版本（出現新版本後自動恢復）或永久忽略（黑名單可移除）。
- **啟動行為** — 可選開機自啟動與啟動時自動檢查更新，可設定延遲以適應需要先認證的校園網路等環境。
- **字型自訂** — 內建霞鶩新晰黑 Plus、Inter 與 JetBrains Mono，也可從系統字型清單、目錄或單一字型檔選擇。
- **每日日誌與關於視窗** — 日誌按天寫入磁碟、一鍵開啟；關於頁提供 GitHub、酷安與 Codeberg 快速連結。
- **雙架構建置** — x64 與 ARM64 獨立建置產物。

## Android 端

### 更新來源

- **16 個內建來源**
  - 國內：官網直鏈、應用寶、vivo 應用商店、小米應用商店、酷安、應用匯、7723 遊戲盒。
  - 國外：LSPosed 模組倉庫、GitHub、F-Droid、IzzyOnDroid、GitLab、Aptoide、APKPure、APKMirror、Google Play。
- **官網直鏈源（預設開啟）** — 內建 24 個常用應用主動適配（微信、bilibili、QQ、QQ 音樂、網易雲音樂、騰訊視頻、愛奇藝、百度地圖、支付寶、鬥魚、WPS Office、迅雷、抖音、美團、高德地圖、UC 瀏覽器、夸克、網易郵箱大師、TIM、酷安、通義、騰訊元寶、DeepSeek、淘寶），支援通用頁面/腳本解析、自訂官網、按 ABI 選包；下載後解析 APK 真實中繼資訊並校驗套件名稱。
- **GitHub 源** — 可分別開啟 Releases 與 Actions 工作流產物管道；匿名 API 觸發限額時 Actions 產物自動回退到 nightly.link suite 位址。支援可選個人存取權杖（Token）：留空維持匿名邏輯，填寫後提高 API 限額；權杖只會傳送給 `api.github.com`，鏡像位址會自動移除。
- **APKMirror 源** — 優先解析直鏈下載；出現 Cloudflare Turnstile 時可在應用內 WebView 完成驗證並重複使用 `cf_clearance`，也可回退到外部瀏覽器。預設模式與自訂模式均可設定。
- **Play 源** — 支援地區選擇、安全校驗與中繼資訊取得。
- **下載校驗** — SHA-256 與檔案長度校驗、簽章比對、應用寶簽章/下架校驗、F-Droid 嚴格簽章比對以及小米候選去重。
- **忽略清單** — 獨立的忽略應用管理頁，可隨時恢復被忽略的應用。

### 搜尋

- **現代化多源搜尋** — 各來源獨立協程並行 + 個別逾時，先到先展示；支援查詢正規化（NFKC、分詞、套件名稱）、相關度排序與 LRU 快取。
- **中文友好比對** — pinyin4j 拼音全拼 / 首字母檢索（含多音字），java-string-similarity Jaro-Winkler 拼寫容錯。
- **跟進 AppMarket 搜尋源** — 新增酷安、應用匯、7723 遊戲盒與 LSPosed 模組倉庫的搜尋與更新檢查，並為新增來源適配官方公開圖示；同時保留應用寶、vivo 應用商店、小米應用商店及 APKMirror、F-Droid、IzzyOnDroid、GitHub、GitLab、APKPure、Aptoide、Google Play 與官網直鏈搜尋。
- **搜尋來源設定** — 獨立二級頁：線上搜尋總開關、與更新來源解耦的各來源獨立開關，以及廣告結果、快遊戲/雲遊戲與預約應用過濾。
- **已安裝版本聯動** — 線上結果按套件名稱比對本機已安裝應用，盡可能顯示真實本地版本而不是 `?`。

### 下載與安裝

- **現代化下載引擎** — OkHttp + 協程 + HTTP Range 並行分段（2–8 連線，預設 4）；支援暫停 / 繼續 / 取消、指數退避重試、磁碟空間預檢、斷點續傳與長度 / SHA-256 校驗。
- **安裝包快取** — 下載完成的包儲存在 `filesDir/apk-cache`，誤關應用或等待系統安裝器確認時無需重新下載；容量 256 MB–4 GB 可調（預設 1 GB），超限按 LRU 淘汰，可一鍵清理。
- **靜默安裝** — 支援 Root、Shizuku 與自研 ADB 用戶端；無線偵錯配對流程提供配對碼輸入引導；當 Shizuku 可用時自動隱藏 ADB 設定並移至開發者設定中。
- **分卷安裝與系統安裝器修復** — 支援 xapk/apks，base.apk 優先、設定應用標籤並為條目追加 `.apk` 後綴，系統安裝器不再顯示 N/A。
- **安裝來源控制** — 靜默安裝可選偽裝 Google Play 安裝來源（`com.android.vending`，不繞過 Play Integrity）。
- **點擊即回應與預檢** — 點擊下載立即更新卡片與全域進度；重複點擊直接提示正在執行；缺少連結、靜默通道未連線或缺少權限會在下載前立即報錯。
- **下載卡片形態** — 下載中切換為應用名稱 + 進度條 + 狀態提示 + 目標版本 + 操作按鈕的專注佈局。
- **進度通知** — 通知列展示下載/安裝進度與失敗原因，懸浮進度條位置可選頂部或底部。

### 介面與體驗

- **雙前端架構** — Miuix 與 Liquid Glass 即時切換；Liquid Glass 需要 Android 12+，低版本自動回落 Miuix。
- **主題與強調色** — 淺色 / 深色 / 跟隨系統；強調色可跟隨目前應用背景（預設）、系統桌布取色（Material You，Android 12+）或自訂顏色。
- **動態桌布** — 5 種程式碼即時繪製的動態桌布預設啟用，另支援純色與自訂圖片及不透明度調節。
- **GPU 與動效** — Haze 2.3.0 GPU 模糊頂欄/底欄、自研 GPU 桌布模糊、可選 GPU 加速開關、雙風格下拉重新整理、Miuix 懸浮膠囊頂欄與更柔和的介面過渡動畫。
- **互動調優** — 預測性返回預設在各風格下的適配及退出方向設定、iOS 風格滑動（預設）與經典/自訂模式、高重新整理率最佳化、字型縮放斷觸修復，以及基於 JNI 的大中小核執行緒排程。
- **應用資訊** — 應用圖示、套件名稱、已安裝版本、簽章 SHA-256 / SHA-1、候選來源與版本、安裝包 SHA-256，支援點擊複製；圖示快取避免重複載入卡頓。
- **首次引導** — 必要權限步驟（通知、安裝未知應用、電池最佳化、無線偵錯 ADB）、頁面切換動畫與單欄排版。
- **應用內更新** — 關於頁檢查版本 / 更新版本，懸浮更新彈窗展示更新日誌，適配雙前端風格。
- **開發者模式** — 關於頁開關解鎖開發者設定，可自訂源請求裝置資訊與除錯選項。
- **擴展與網盤** — 純宣告式 JSON 擴展源（不執行程式碼），內建 gndown 與 osssr 範例（預設關閉、可刪除與恢復），內建藍奏雲、夸克、123 雲盤、城通、百度網盤直鏈解析。
- **MCP 服務** — 內建 MCP 服務頁面，展示端點/權杖、區域網路徽標，可複製 ADB 連接埠轉送命令與工具說明，雙前端風格適配。

## 安裝

前往 [Releases](https://github.com/MCheng404/qm-updater/releases) 下載最新版本。每個 Release 同時包含雙端產物：

| 平台 | 產物 |
| --- | --- |
| Windows x64 | `qm-updater-<version>-x64-setup.exe`（安裝包）/ `qm-updater-x64.exe`（綠色版） |
| Windows ARM64 | `qm-updater-<version>-arm64-setup.exe`（安裝包）/ `qm-updater-arm64.exe`（綠色版） |
| Android | `qm-updater-<version>-universal.apk`，以及 `-arm64-v8a.apk`、`-armeabi-v7a.apk`、`-x86_64.apk`、`-x86.apk` 各架構獨立包（minSdk 26；自更新自動匹配 ABI） |

- 發行說明預設附帶 **裝置安裝指導** 表格，可直接點擊下載對應產物。
- `SHA256SUMS.txt` 覆蓋全部發佈產物；原始碼同步鏡像於 [Codeberg](https://codeberg.org/MCheng404/qm-updater)。

## 從原始碼建置

### 環境需求

| 目標平台 | 需求 |
| --- | --- |
| 桌面端 | Node.js、npm、穩定版 Rust 工具鏈、Windows VS Build Tools（Windows 需 WebView2） |
| Android | JDK 17、Android SDK Platform 37.2、NDK 27.2.12479018、CMake 3.22.1（已內建 Gradle Wrapper） |

```bash
# ---- Windows 桌面端 ----
npm install
npm run tauri:dev          # 開發模式
npm run tauri:build        # x64 發佈版
npm run tauri:build -- --target aarch64-pc-windows-msvc   # ARM64 發佈版

# ---- Android 端 ----
cd android
./gradlew :app:testDebugUnitTest :app:assembleDebug     # 單元測試 + 除錯包
./gradlew :app:assembleRelease                          # 發佈包（按 ABI 拆分）
```

- Android 的 `versionName` / `versionCode` 自動從倉庫根 `package.json` 與提交數推導；CI 可用 `BUILD_VERSION` / `BUILD_NUMBER` 覆蓋。
- Android 因 Glasmio 與 AndroidX Compose 的 AAR 中繼資訊要求 `compileSdk = 37.2`；`targetSdk` 保持 37，`minSdk` 保持 26。

## 專案結構

```text
.
├── docs/
│   ├── assets/                  # Logo 與 README 展示截圖
│   ├── releases/                # 人工維護的版本發行說明（vX.Y.Z.md）
│   ├── wiki/                    # Wiki 原始檔：擴展指南、範例與 FAQ
│   └── Source-Extensions.md
├── src/                         # 桌面端前端（Vue 3 + TypeScript）
│   ├── views/                   # MainView / SettingsView / AboutView / NotifyView
│   ├── components/              # TitleBar / UpdateItem / ToastCard
│   └── app/                     # i18n / 主題 / 字型 / 設定 / 狀態 / 圖示
├── src-tauri/                   # 桌面端後端（Rust + Tauri 2）
│   └── src/sources/             # agent（Agent 平台）/ npm / winget / pip
├── android/                     # Android 端（Kotlin + Jetpack Compose）
│   └── app/src/main/kotlin/com/qm/updater/
│       ├── repository/          # 更新 / 搜尋 / 各來源實作
│       ├── download/            # APKMirror 解析與 Cloudflare 驗證協調
│       ├── service/             # Retrofit 服務與 GitHub 認證攔截器
│       ├── viewmodel/           # 搜尋、設定與安裝流程
│       ├── util/                # Downloader、安裝器、小米簽章、鏡像
│       └── ui/                  # Compose 頁面、雙前端與元件
├── scripts/                     # 版本同步、發行說明、檢查與 CI 輔助腳本
└── .github/workflows/           # auto-tag.yml、release.yml、test-build.yml
```

## CI 與發佈

- **唯一版本源**：倉庫根 `package.json` 的 `version`。
- **推送即發佈**：bump 版本並推送到 `refactor/vue-frontend`，[`auto-tag.yml`](.github/workflows/auto-tag.yml) 在缺少 `vX.Y.Z` tag 時自動建立並觸發 [`release.yml`](.github/workflows/release.yml)。
- **一次發佈雙端產物**：`release.yml` 並行建置 Windows x64/ARM64 安裝包與綠色版、Android 各 ABI release APK，隨後發佈到同一個 GitHub Release。
- **發行說明**：優先讀取 `docs/releases/vX.Y.Z.md`，並自動附帶產生的裝置安裝指導表格。
- **手動建置**：`release.yml` 與 `test-build.yml` 均支援 `workflow_dispatch`（正式 tag 已存在時，測試建置使用 `vX.Y.Z-build.<run>` tag 發佈預發佈版）。

## 文件與社群

- **Wiki 原始檔**：[首頁](docs/wiki/Home.md) · [擴展源撰寫指南](docs/wiki/Source-Extensions.md) · [擴展範例庫](docs/wiki/Source-Extension-Examples.md) · [排錯與 FAQ](docs/wiki/Source-Extensions-Troubleshooting.md)
- **擴展清單範例**：[`docs/Source-Extensions.example.json`](docs/Source-Extensions.example.json)
- **歷史發行說明**：[`docs/releases/`](docs/releases)
- **問題回報**：[GitHub Issues](https://github.com/MCheng404/qm-updater/issues)
- **鏡像倉庫**：[Codeberg](https://codeberg.org/MCheng404/qm-updater)
- **作者**：[GitHub @MCheng404](https://github.com/MCheng404) · [酷安](https://www.coolapk.com/u/22414815) · [Codeberg](https://codeberg.org/MCheng404)

## 致謝

QM Updater 離不開眾多開源專案的工作。應用內 **關於 → 開源引用** 頁面列出了完整清單與原始倉庫描述，主要參考包括：

- **AppMarket** — 酷安、應用匯、7723 遊戲盒、LSPosed 模組倉庫及應用寶、vivo 與小米商店搜尋實作及解析規則
- **Miuix**、**Glasmio**、**Haze**、**AndroidLiquidGlass / backdrop**、**androidx graphics-shapes**、**HyperNotification** — Android 介面體系、GPU 效果與焦點通知支援
- **Mihon** 與 **web-to-app** — 應用內 Cloudflare 驗證與 Cookie 重複使用的參考實作
- **ApkUpdater** 及其他上游專案 — 靈感與早期架構

所有商標與應用名稱歸其各自所有者所有。

## 授權條款

QM Updater 基於 **GNU General Public License v3.0** 開源，詳見 [LICENSE](LICENSE)。