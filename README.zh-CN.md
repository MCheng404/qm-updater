<div align="center">

<img src="docs/assets/logo.png" width="112" alt="QM Updater 图标" />

# QM Updater

**轻量、现代的 Windows 与 Android 双端统一更新中心。**
一个仓库 · 一个版本号 · 双端同步发布。

[![Release](https://img.shields.io/github/v/release/MCheng404/qm-updater?style=flat-square)](https://github.com/MCheng404/qm-updater/releases)
[![License](https://img.shields.io/badge/License-GPL--3.0-blue?style=flat-square)](LICENSE)
[![Platforms](https://img.shields.io/badge/Platform-Windows%20%7C%20Android-0ea5e9?style=flat-square)](#安装)
[![Downloads](https://img.shields.io/github/downloads/MCheng404/qm-updater/total?style=flat-square)](https://github.com/MCheng404/qm-updater/releases)
[![Stars](https://img.shields.io/github/stars/MCheng404/qm-updater?style=flat-square)](https://github.com/MCheng404/qm-updater/stargazers)
[![Codeberg](https://img.shields.io/badge/Codeberg-MCheng404%2Fqm--updater-2185D0?style=flat-square&logo=codeberg&logoColor=white)](https://codeberg.org/MCheng404/qm-updater)
[![Coolapk](https://img.shields.io/badge/Coolapk-MCheng404-ff7a00?style=flat-square)](https://www.coolapk.com/u/22414815)

[English](README.md) · **简体中文** · [繁體中文](README.zh-TW.md) · [日本語](README.ja.md)

</div>

QM Updater 把软件更新集中到一个地方。**Windows 端**统一检查 Agent 平台、npm、winget 与 pip；**Android 端**聚合应用商店、官网直链与可扩展来源，提供现代化搜索、多线程下载与静默安装。双端版本号同源，一次 GitHub Release 同时发布。

## 界面展示

### Windows 桌面端

| 更新中心 | 关于与检查更新 |
| :---: | :---: |
| <img src="docs/assets/screenshots/desktop-updates.jpg" width="480" alt="桌面端更新列表" /> | <img src="docs/assets/screenshots/desktop-about.jpg" width="480" alt="桌面端关于窗口" /> |
| 多源统一更新列表与实时运行日志 | 关于页、链接入口与内置更新检查 |

### Android 端

| Miuix · 应用 | Miuix · 关于 | Liquid Glass · 应用 |
| :---: | :---: | :---: |
| <img src="docs/assets/screenshots/android-miui-apps.jpg" width="220" alt="Miuix 应用列表" /> | <img src="docs/assets/screenshots/android-miui-about.jpg" width="220" alt="Miuix 关于页" /> | <img src="docs/assets/screenshots/android-liquid-apps.jpg" width="220" alt="Liquid Glass 应用列表" /> |
| 已安装应用、包名与签名概览 | 版本信息、链接与自更新 | 悬浮控件与玻璃质感界面 |

| Liquid Glass · 更新 | Liquid Glass · 关于 | ApkMirror · 更新 |
| :---: | :---: | :---: |
| <img src="docs/assets/screenshots/android-liquid-updates.jpg" width="220" alt="Liquid Glass 更新列表" /> | <img src="docs/assets/screenshots/android-liquid-about.jpg" width="220" alt="Liquid Glass 关于页" /> | <img src="docs/assets/screenshots/android-apkmirror-updates.jpg" width="220" alt="ApkMirror 更新列表" /> |
| 多来源更新与逐应用下载操作 | Liquid Glass 主题与动态壁纸 | 深色主题下的 ApkMirror 候选 |

## 项目亮点

| | |
| --- | --- |
| 🪟 **双端同源发布** | Windows 桌面端（Tauri 2 + Rust + Vue 3）与 Android 端（Kotlin + Jetpack Compose）共享版本号与 Release 页面。 |
| 🔄 **丰富的更新来源** | 桌面端 Agent 平台 + 多源生态（Agent / npm / winget / pip）；Android 端 16 个内置更新来源，并支持声明式 JSON 扩展源。 |
| 🎨 **Android 双前端** | 运行时切换 **Miuix**（HyperOS 风格）与 **Liquid Glass**（Glasmio + backdrop 液态玻璃）。 |
| 🔐 **多种安装方式** | 系统安装器、Root、Shizuku 与自研 ADB / 无线调试配对，支持分卷安装。 |
| ⚡ **高性能与原生体验** | GPU 模糊、预测性返回、iOS 风格滑动、多线程分段下载与按核心调度。 |
| 🌍 **多语言文档** | 应用内支持简体中文 / 繁体中文 / 英文；仓库文档提供英文、中文与日文。 |

## Windows 桌面端

- **Agent 平台与多源统一更新检查** — 集中检查 Agent 平台（OpenClaw、T3 Code、WorkBuddy、Claude、Antigravity，以及 Claude Code、Codex CLI、Gemini CLI、OpenCode、Qwen Code、GitHub Copilot CLI 等）、npm 全局包、winget 软件与 pip 包；桌面版 Agent 复用 winget 升级，独立 CLI 走各自官方更新方式并校验版本。
- **双模式通知** — 应用内亚克力通知与 Windows 系统通知，位置与时长可自定义。
- **主题定制** — 浅色 / 深色 / 跟随系统，6 种配色预设，可自定义强调色、文字色、背景浓度与圆角。
- **多语言** — 简体中文与 English，设置中一键切换。
- **忽略管理** — 忽略此版本（出现新版本后自动恢复）或永久忽略（黑名单可移除）。
- **启动行为** — 可选开机自启动与启动时自动检查更新，可设置延迟以适配需要先认证的校园网等网络环境。
- **字体自定义** — 内置霞鹜新晰黑 Plus、Inter 与 JetBrains Mono，也可从系统字体列表、目录或单个字体文件选择。
- **每日日志与关于窗口** — 日志按天落盘、一键打开；关于页提供 GitHub、酷安与 Codeberg 快捷链接。
- **双架构构建** — x64 与 ARM64 独立构建产物。

## Android 端

### 更新来源

- **16 个内置来源**
  - 国内：官网直链、应用宝、vivo 应用商店、小米应用商店、酷安、应用汇、7723 游戏盒。
  - 国外：LSPosed 模块仓库、GitHub、F-Droid、IzzyOnDroid、GitLab、Aptoide、APKPure、APKMirror、Google Play。
- **官网直链源（默认开启）** — 内置 24 个常用应用主动适配（微信、哔哩哔哩、QQ、QQ 音乐、网易云音乐、腾讯视频、爱奇艺、百度地图、支付宝、斗鱼、WPS Office、迅雷、抖音、美团、高德地图、UC 浏览器、夸克、网易邮箱大师、TIM、酷安、通义、腾讯元宝、DeepSeek、淘宝），支持通用页面/脚本解析、自定义官网、按 ABI 选包；下载后解析 APK 真实元数据并校验包名。
- **GitHub 源** — 可分别开启 Releases 与 Actions 工作流产物渠道；匿名 API 触发限额时 Actions 产物自动回退到 nightly.link suite 地址。支持可选个人访问令牌（Token）：留空保持匿名逻辑，填写后提高 API 限额；令牌只会发送给 `api.github.com`，镜像地址会自动移除。
- **APKMirror 源** — 优先解析直链下载；出现 Cloudflare Turnstile 时可在应用内 WebView 完成验证并复用 `cf_clearance`，也可回退到外部浏览器。默认模式与自定义模式均可配置。
- **Play 源** — 支持地区选择、安全校验与元数据获取。
- **下载校验** — SHA-256 与文件长度校验、签名比对、应用宝签名/下架校验、F-Droid 严格签名匹配以及小米候选去重。
- **忽略列表** — 独立的忽略应用管理页，可随时恢复被忽略的应用。

### 搜索

- **现代化多源搜索** — 各来源独立协程并行 + 单独超时，先到先展示；支持查询规范化（NFKC、分词、包名）、相关度排序与 LRU 缓存。
- **中文友好匹配** — pinyin4j 拼音全拼 / 首字母检索（含多音字），java-string-similarity Jaro-Winkler 拼写容错。
- **跟进 AppMarket 搜索源** — 新增酷安、应用汇、7723 游戏盒与 LSPosed 模块仓库的搜索与更新检查，并为新增来源适配官方公开图标；同时保留应用宝、vivo 应用商店、小米应用商店及 APKMirror、F-Droid、IzzyOnDroid、GitHub、GitLab、APKPure、Aptoide、Google Play 与官网直链搜索。
- **搜索来源设置** — 独立二级页：在线搜索总开关、与更新来源解耦的各来源独立开关，以及广告结果、快游戏/云游戏与预约应用过滤。
- **已安装版本联动** — 在线结果按包名匹配本机已安装应用，尽可能显示真实本地版本而不是 `?`。

### 下载与安装

- **现代化下载引擎** — OkHttp + 协程 + HTTP Range 并行分段（2–8 连接，默认 4）；支持暂停 / 继续 / 取消、指数退避重试、磁盘空间预检、断点续传与长度 / SHA-256 校验。
- **安装包缓存** — 下载完成的包保存在 `filesDir/apk-cache`，误关应用或等待系统安装器确认时无需重新下载；容量 256 MB–4 GB 可调（默认 1 GB），超限按 LRU 淘汰，可一键清理。
- **静默安装** — 支持 Root、Shizuku 与自研 ADB 客户端；无线调试配对流程提供配对码输入引导；当 Shizuku 可用时自动隐藏 ADB 设置并移动到开发者设置中。
- **分卷安装与系统安装器修复** — 支持 xapk/apks，base.apk 优先、设置应用标签并为条目追加 `.apk` 后缀，系统安装器不再显示 N/A。
- **安装来源控制** — 静默安装可选伪装 Google Play 安装来源（`com.android.vending`，不绕过 Play Integrity）。
- **点击即响应与预检** — 点击下载立即更新卡片与全局进度；重复点击直接提示正在运行；缺少链接、静默通道未连接或缺少权限会在下载前立即报错。
- **下载卡片形态** — 下载中切换为应用名称 + 进度条 + 状态提示 + 目标版本 + 操作按钮的专注布局。
- **进度通知** — 通知栏展示下载/安装进度与失败原因，悬浮进度条位置可选顶部或底部。

### 界面与体验

- **双前端架构** — Miuix 与 Liquid Glass 即时切换；Liquid Glass 需要 Android 12+，低版本自动回落 Miuix。
- **主题与强调色** — 浅色 / 深色 / 跟随系统；强调色可跟随当前应用背景（默认）、系统壁纸取色（Material You，Android 12+）或自定义颜色。
- **动态壁纸** — 5 种代码实时绘制的动态壁纸默认启用，另支持纯色与自定义图片及不透明度调节。
- **GPU 与动效** — Haze 2.3.0 GPU 模糊顶栏/底栏、自研 GPU 壁纸模糊、可选 GPU 加速开关、双风格下拉刷新、Miuix 悬浮胶囊顶栏与更柔和的界面过渡动画。
- **交互调优** — 预测性返回预设在各风格下的适配及退出方向设置、iOS 风格滑动（默认）与经典/自定义模式、高刷新率优化、字体缩放断触修复，以及基于 JNI 的大小核线程调度。
- **应用信息** — 应用图标、包名、已安装版本、签名 SHA-256 / SHA-1、候选来源与版本、安装包 SHA-256，支持点击复制；图标缓存避免重复加载卡顿。
- **首次引导** — 必要权限步骤（通知、安装未知应用、电池优化、无线调试 ADB）、页面切换动画与单列排版。
- **应用内更新** — 关于页检查版本 / 更新版本，悬浮更新弹窗展示更新日志，适配双前端风格。
- **开发者模式** — 关于页开关解锁开发者设置，可自定义源请求设备信息与调试选项。
- **扩展与网盘** — 纯声明式 JSON 扩展源（不执行代码），内置 gndown 与 osssr 示例（默认关闭、可删除与恢复），内置蓝奏云、夸克、123 云盘、城通、百度网盘直链解析。
- **MCP 服务** — 内置 MCP 服务页面，展示端点/令牌、局域网徽标，可复制 ADB 端口转发命令与工具说明，双前端风格适配。

## 安装

前往 [Releases](https://github.com/MCheng404/qm-updater/releases) 下载最新版本。每个 Release 同时包含双端产物：

| 平台 | 产物 |
| --- | --- |
| Windows x64 | `qm-updater-<version>-x64-setup.exe`（安装包）/ `qm-updater-x64.exe`（绿色版） |
| Windows ARM64 | `qm-updater-<version>-arm64-setup.exe`（安装包）/ `qm-updater-arm64.exe`（绿色版） |
| Android | `qm-updater-<version>-universal.apk`，以及 `-arm64-v8a.apk`、`-armeabi-v7a.apk`、`-x86_64.apk`、`-x86.apk` 各架构独立包（minSdk 26；自更新自动匹配 ABI） |

- 发行说明默认附带 **设备安装指导** 表格，可直接点击下载对应产物。
- `SHA256SUMS.txt` 覆盖全部发布产物；源码同步镜像于 [Codeberg](https://codeberg.org/MCheng404/qm-updater)。

## 从源码构建

### 环境要求

| 目标平台 | 要求 |
| --- | --- |
| 桌面端 | Node.js、npm、稳定版 Rust 工具链、Windows VS Build Tools（Windows 需 WebView2） |
| Android | JDK 17、Android SDK Platform 37.2、NDK 27.2.12479018、CMake 3.22.1（已内置 Gradle Wrapper） |

```bash
# ---- Windows 桌面端 ----
npm install
npm run tauri:dev          # 开发模式
npm run tauri:build        # x64 发布版
npm run tauri:build -- --target aarch64-pc-windows-msvc   # ARM64 发布版

# ---- Android 端 ----
cd android
./gradlew :app:testDebugUnitTest :app:assembleDebug     # 单元测试 + 调试包
./gradlew :app:assembleRelease                          # 发布包（按 ABI 拆分）
```

- Android 的 `versionName` / `versionCode` 自动从仓库根 `package.json` 与提交数推导；CI 可用 `BUILD_VERSION` / `BUILD_NUMBER` 覆盖。
- Android 因 Glasmio 与 AndroidX Compose 的 AAR 元数据要求 `compileSdk = 37.2`；`targetSdk` 保持 37，`minSdk` 保持 26。

## 项目结构

```text
.
├── docs/
│   ├── assets/                  # Logo 与 README 展示截图
│   ├── releases/                # 人工维护的版本发行说明（vX.Y.Z.md）
│   ├── wiki/                    # Wiki 源文件：扩展指南、示例与 FAQ
│   └── Source-Extensions.md
├── src/                         # 桌面端前端（Vue 3 + TypeScript）
│   ├── views/                   # MainView / SettingsView / AboutView / NotifyView
│   ├── components/              # TitleBar / UpdateItem / ToastCard
│   └── app/                     # i18n / 主题 / 字体 / 设置 / 状态 / 图标
├── src-tauri/                   # 桌面端后端（Rust + Tauri 2）
│   └── src/sources/             # agent（Agent 平台）/ npm / winget / pip
├── android/                     # Android 端（Kotlin + Jetpack Compose）
│   └── app/src/main/kotlin/com/qm/updater/
│       ├── repository/          # 更新 / 搜索 / 各来源实现
│       ├── download/            # APKMirror 解析与 Cloudflare 验证协调
│       ├── service/             # Retrofit 服务与 GitHub 认证拦截器
│       ├── viewmodel/           # 搜索、设置与安装流程
│       ├── util/                # Downloader、安装器、小米签名、镜像
│       └── ui/                  # Compose 页面、双前端与组件
├── scripts/                     # 版本同步、发行说明、检查与 CI 辅助脚本
└── .github/workflows/           # auto-tag.yml、release.yml、test-build.yml
```

## CI 与发布

- **唯一版本源**：仓库根 `package.json` 的 `version`。
- **推送即发版**：bump 版本并推送到 `refactor/vue-frontend`，[`auto-tag.yml`](.github/workflows/auto-tag.yml) 在缺少 `vX.Y.Z` tag 时自动创建并触发 [`release.yml`](.github/workflows/release.yml)。
- **一次发布双端产物**：`release.yml` 并行构建 Windows x64/ARM64 安装包与绿色版、Android 各 ABI release APK，随后发布到同一个 GitHub Release。
- **发行说明**：优先读取 `docs/releases/vX.Y.Z.md`，并自动附带生成的设备安装指导表格。
- **手动构建**：`release.yml` 与 `test-build.yml` 均支持 `workflow_dispatch`（正式 tag 已存在时，测试构建使用 `vX.Y.Z-build.<run>` tag 发布预发布版）。

## 文档与社区

- **Wiki 源文件**：[首页](docs/wiki/Home.md) · [扩展源编写指南](docs/wiki/Source-Extensions.md) · [扩展示例库](docs/wiki/Source-Extension-Examples.md) · [排错与 FAQ](docs/wiki/Source-Extensions-Troubleshooting.md)
- **扩展清单示例**：[`docs/Source-Extensions.example.json`](docs/Source-Extensions.example.json)
- **历史发行说明**：[`docs/releases/`](docs/releases)
- **问题反馈**：[GitHub Issues](https://github.com/MCheng404/qm-updater/issues)
- **镜像仓库**：[Codeberg](https://codeberg.org/MCheng404/qm-updater)
- **作者**：[GitHub @MCheng404](https://github.com/MCheng404) · [酷安](https://www.coolapk.com/u/22414815) · [Codeberg](https://codeberg.org/MCheng404)

## 致谢

QM Updater 离不开众多开源项目的工作。应用内 **关于 → 开源引用** 页面列出了完整清单与原始仓库描述，主要参考包括：

- **AppMarket** — 酷安、应用汇、7723 游戏盒、LSPosed 模块仓库及应用宝、vivo 与小米商店搜索实现及解析规则
- **Miuix**、**Glasmio**、**Haze**、**AndroidLiquidGlass / backdrop**、**androidx graphics-shapes**、**HyperNotification** — Android 界面体系、GPU 效果与焦点通知支持
- **Mihon** 与 **web-to-app** — 应用内 Cloudflare 验证与 Cookie 复用的参考实现
- **ApkUpdater** 及其他上游项目 — 灵感与早期架构

所有商标与应用名称归其各自所有者所有。

## 许可证

QM Updater 基于 **GNU General Public License v3.0** 开源，详见 [LICENSE](LICENSE)。