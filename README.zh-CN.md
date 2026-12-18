# QM Updater

[![GitHub release](https://img.shields.io/github/v/release/MCheng404/qm-updater)](https://github.com/MCheng404/qm-updater/releases)
[![GitHub license](https://img.shields.io/github/license/MCheng404/qm-updater)](https://github.com/MCheng404/qm-updater/blob/main/LICENSE)
[![GitHub downloads](https://img.shields.io/github/downloads/MCheng404/qm-updater/total)](https://github.com/MCheng404/qm-updater/releases)
[![Codeberg](https://img.shields.io/badge/Codeberg-MCheng404%2Fqm--updater-2185D0?logo=codeberg&logoColor=white)](https://codeberg.org/MCheng404/qm-updater)

**简体中文 | [繁體中文](README.zh-TW.md) | [English](README.md)**

一个仓库、双端覆盖：统一的软件更新工具，同时服务 **Windows 桌面端** 与 **Android 移动端**。

- **桌面端**（Tauri 2 + Rust + TypeScript）：统一检查 npm / winget / pip / OpenClaw 四源软件更新。
- **安卓端**（Kotlin + Compose，位于 `android/` 子目录）：多源应用更新，支持 Root / Shizuku 静默安装。

双端版本号同源：打一个 Git tag（`vX.Y.Z`），一次发布同时产出桌面端与安卓端产物。源码同步镜像在 [Codeberg](https://codeberg.org/MCheng404/qm-updater)。

## 功能特性

### 桌面端（Windows）

- 🔄 **四源统一更新检查** — 同时检查 npm 全局包、winget 软件、pip Python 包、OpenClaw
- 📢 **双模式通知** — 应用内浮层通知 + Windows 系统通知，可自选位置和时长
- 🎨 **主题定制** — 浅色 / 深色 / 跟随系统，6 种配色预设，自定义强调色/文字色/背景浓度/圆角
- 🌍 **多语言支持** — 简体中文 / English，设置中一键切换
- 🚫 **忽略管理** — 忽略此版本（版本更新后自动恢复）/ 永久忽略（黑名单可移除）
- ⚡ **开机自启动** — 可选开机自启动 + 启动时自动检查更新，支持自定义延迟（适应校园网认证等慢网络环境）
- 🖋️ **字体自定义** — 内置霞鹜新晰黑 / Inter / JetBrains Mono，可从系统字体列表、指定目录或单个字体文件更换界面字体
- 📄 **运行日志** — 每日日志自动落盘，设置中一键打开
- 🪟 **关于窗口** — 软件介绍、GitHub / 酷安 / Codeberg 链接、检查更新
- 🖥️ **双架构支持** — x64 和 ARM64 独立构建版本

### 安卓端（`android/`）

- 🔍 **多源更新** — 应用宝 / 官网直链 / vivo / 小米 / GitHub / GitLab / F-Droid / IzzyOnDroid / Aptoide / APKPure / APKMirror / Google Play 聚合，批量检查更新
- 🌐 **官网直链源（默认开启）** — 直接从软件官网页面/官方接口解析最新 APK：内置 12 个常用应用主动适配（微信、哔哩哔哩、QQ、QQ 音乐、网易云音乐、腾讯视频、爱奇艺、百度地图、支付宝、斗鱼、WPS Office、迅雷），支持解析版本号、versionCode 与 ABI 分流（微信 arm64 / QQ x64、B 站 android64、爱奇艺/斗鱼/WPS 等排除 TV、HD、极速版等变体）；通用解析器扫描页面/内联脚本/同域下载页并跟随跳转；支持添加自定义官网，搜索框可直接输入官网地址或域名；下载前拿不到包名/版本/签名时显示「待下载识别」，下载后自动解析真实元数据并校验包名、回填缓存用于后续更新扫描；前台/后台（MCP）安装均接入
- 🎨 **双前端架构（运行时切换）** — 「设置 → 外观 → 界面风格」一键切换 **Miuix**（HyperOS 风格，全部机型）与 **Liquid Glass**（Glasmio + AndroidLiquidGlass/backdrop 液态玻璃材质 + androidx graphics-shapes 连续曲率圆角/形变，要求 Android 12+，低版本自动回落 Miuix），切换即时生效并持久化
- 🧾 **开源引用透明** — 关于页逐项列出全部界面库与依赖（Miuix、Glasmio、AndroidLiquidGlass、androidx graphics-shapes、Haze、ProfileInstaller、compose-shimmer、multiplatform-markdown-renderer、pinyin4j、java-string-similarity、AppMarket 等）及可点击的仓库链接，分「界面与设计 / 搜索与文本 / 构建与运行时 / 系统接口 / 参考项目与致谢」五组；仓库描述进入关于页时从项目仓库拉取原始 description（24 小时缓存，不翻译、保持原文），上游 ApkUpdater 归入引用与致谢
- ⚡ **GPU 加速与流畅度** — Haze 2.3.0 让 Miuix 前端底栏对滚动内容做 GPU 硬件模糊（Android 12+ RenderEffect）；自研 `Modifier.gpuBlur()` 用 RenderEffect 柔化 Liquid Glass 壁纸；设置 → 外观可开关「GPU 加速」；列表 `contentType` / `@Immutable` 模型 / Baseline Profile 安装器（`androidx.profileinstaller`）减少掉帧
- 🧪 **本地 WSL 模拟 CI** — `bash scripts/wsl-android-ci.sh` 在 WSL 复刻 `release.yml` / `test-build.yml` 的 Android job（JDK 17、版本号注入、release APK 收集与 SHA256 校验）
- ✅ **下载校验** — 应用宝 / F-Droid 更新按远端 SHA-256 校验下载文件；应用宝校验 APK 签名与下架状态，F-Droid 严格比对已装签名，小米通道合并 listApp/miuiApp 重复候选
- 🚀 **多线程下载加速** — 自研下载引擎（OkHttp + 协程 + HTTP Range 并行分段）：先探测服务器能力，支持则按 ≥2 MiB 段长并行下载并逐段落盘，重试/重启可按段续传；不支持时回退单流续传；3 次指数退避重试、磁盘空间预检、SHA-256 与长度校验；默认开启 4 线程（设置 → 安装可在 2–8 调整），下载使用独立 Dispatcher 不与接口请求抢配额，安装后自动清理缓存文件
- 🔎 **搜索现代化重写** — 查询规范化（NFKC / 大小写 / 分词 / 包名）；各来源独立协程并行 + 单独超时；增量聚合先到先展示；精确包名/名称/前缀/分段/包含/多词/子序列逐级相关度排序；**pinyin4j 中文全拼/首字母检索**（含多音字，如「重庆」支持 chongqing / zhongqing）与 **java-string-similarity Jaro-Winkler 拼写容错**（字母顺序写错也能命中）；同包名按版本号 → 摘要 → 来源可信度去重；LRU 秒出缓存；400ms 防抖 + 键盘搜索键立即刷新，新查询取消旧请求
- ✨ **动效与更新说明** — 应用/更新列表加载骨架屏接入 **compose-shimmer** 流光动效；包名与签名弹窗使用 **multiplatform-markdown-renderer** 将 GitHub / GitLab Release 的更新说明按 Markdown 原生排版展示（与双前端字体/配色一致）
- 🖼️ **自定义界面背景与透明度** — 设置 → 外观：默认壁纸 / 纯色（预设色板 + `#RRGGBB` 自定义）/ 自定义图片（系统选择器 + 持久化权限 + 遮罩浓度）；卡片与面板不透明度 30–100%，两套前端通用、即时生效
- 🏠 **启动默认界面** — 设置 → 外观：可选上次停留界面 / 应用 / 搜索 / 更新 / 设置作为冷启动默认页
- 🪪 **包名与签名** — 点击应用卡片查看包名、本机已安装版本、签名证书 SHA-256 / SHA-1 与更新候选来源版本 / 安装包 SHA-256（点击复制）；已安装卡片显示签名前缀；关于页展示本应用签名指纹
- 🔐 **静默安装** — Root / Shizuku / 无线调试 ADB 三种静默通道免确认直接安装；分卷（xapk/apks）包在无静默通道时自动走系统安装会话（base.apk 优先、带应用名，安装器不再显示 N/A）
- 🛡️ **伪装 Google Play 安装来源** — 静默安装时将安装来源记录为 `com.android.vending`，绕开「请在 Google Play 安装/更新」的来源校验（可关闭；不绕过 Play Integrity）
- 🔔 **进度通知** — 下载/安装进度显示在通知栏，失败原因也会出现在通知里
- 📶 **无线调试 ADB（免 root 免确认）** — 设置 → 安装 → 无线调试 ADB：以 Shizuku 作为 ADB 客户端，走系统「无线调试 + 配对码」流程拿到 shell（uid 2000）权限；页面展示开发者选项 / 无线调试 / Shizuku / ADB 授权四行状态，能直达无线调试页就直达（AOSP），厂商 ROM 没有独立页面则退到开发者选项并提示点哪一行；六步流程写清「配对码要填进 Shizuku 的通知栏」，安装方式可直选「无线 ADB」，未连接时给出明确提示而不静默回退 root
- ⚡ **点击即响应** — 点下载的瞬间就点亮状态：按钮立刻变转圈、底栏出现「正在更新 xxx」的全局进度，不再等 IO 线程；同一应用重复点击直接回「正在下载或安装中」，不会排第二个任务。下载前先做预检：无下载链接、静默通道（ADB / Root）未连接、缺安装权限都会立即报错，不会等整包下完才失败
- 🧭 **引导页排版修复** — 步骤内容改为单列纵向排布，标题 / 分组 / 说明不再叠在一起；步骤切换只让新页滑入、旧页快速淡出
- ⚡ **点击即响应** — 点下载的瞬间就点亮状态：按钮立刻变转圈、底栏出现「正在更新 xxx」的全局进度，不再等 IO 线程；同一应用重复点击直接回「正在下载或安装中」，不会排第二个任务。下载前先做预检：无下载链接、静默通道（ADB / Root）未连接、缺安装权限都会立即报错，不会等整包下完才失败
- 🧭 **引导页排版修复** — 步骤内容改为单列纵向排布，标题 / 分组 / 说明不再叠在一起；步骤切换只让新页滑入、旧页快速淡出
- 🩺 **安装与引导体验修复** — 系统安装器安装分卷包时显示 N/A 的问题修复（`SessionParams.setAppLabel` + 写入条目带 `.apk` 后缀）；「忽略此版本」在应用页/更新页都会真正二次确认（此前点击读到的可能是旧状态、更新页则完全没有确认）；首次引导新增「必要权限」步骤：通知权限、安装未知应用、忽略电池优化、无线调试 ADB 四项状态实时检测，返回页面即刷新
- 💾 **安装包缓存** — 下载完成的包落 `filesDir/apk-cache`（默认上限 1 GB，设置 → 安装可调 256 MB–4 GB）：安装中误关应用、进程被回收、系统安装器等待确认期间包都不会丢，下次直接从缓存复用跳过下载；超限按「最久未使用」淘汰，设置页显示占用并可一键清理；分卷包按文件数量校验，切分不同则自动重下
- 🩺 **安装与引导体验修复** — 系统安装器安装分卷包时显示 N/A 的问题修复（`SessionParams.setAppLabel` + 写入条目带 `.apk` 后缀）；「忽略此版本」在应用页/更新页都会真正二次确认（此前点击读到的可能是旧状态、更新页则完全没有确认）；首次引导新增「必要权限」步骤：通知权限、安装未知应用、忽略电池优化、无线调试 ADB 五项状态实时检测，返回页面即刷新

## 安装

前往 [Releases](https://github.com/MCheng404/qm-updater/releases) 页面，每个 Release 同时包含双端产物：

| 平台 | 文件 |
|------|------|
| Windows x64 | `qm-updater-<版本号>-x64-setup.exe`（安装包）/ `qm-updater-x64.exe`（绿色版） |
| Windows ARM64 | `qm-updater-<版本号>-arm64-setup.exe`（安装包）/ `qm-updater-arm64.exe`（绿色版） |
| Android | `qm-updater-<版本号>-universal.apk`（通用全 ABI），以及 `-arm64-v8a.apk` / `-armeabi-v7a.apk` / `-x86_64.apk` / `-x86.apk` 各架构独立包（minSdk 26；更新时自动按设备 ABI 选择） |

## 从源码构建

```bash
# ---- 桌面端（Windows，需 Rust + Node + VS Build Tools）----
npm install
npm run tauri:dev          # 开发模式
npm run tauri:build        # x64 发布版
npm run tauri:build -- --target aarch64-pc-windows-msvc   # ARM64 发布版

# ---- 安卓端（需 JDK 17 + Android SDK Platform 37.2，Gradle wrapper 已内置）----
cd android
./gradlew :app:assembleDebug     # 调试包
./gradlew :app:assembleRelease   # 发布包（versionName/versionCode 自动从仓库根 package.json 读取；CI 可用 BUILD_VERSION/BUILD_NUMBER 覆盖）
```

> 安卓端依赖 `io.github.neoruaa.glasmio:glasmio-ui`（minSdk 31）与 `io.github.kyant0:backdrop`，并通过 `androidx.graphics:graphics-shapes` 做形变与圆角；AAR 元数据要求 `compileSdk = 37.2`（`targetSdk` 仍为 37、`minSdk` 仍为 26，低版本设备运行时回落 Miuix 前端）。

## 项目结构

```
├── src/                    # 桌面端前端（Vue 3）
│   ├── views/             # MainView / SettingsView / AboutView / NotifyView
│   ├── components/        # TitleBar / UpdateItem / ToastCard
│   └── app/               # i18n / theme / font / settings / stores / icons
├── src-tauri/             # 桌面端 Rust 后端（Tauri 2）
│   └── src/
│       ├── main.rs / lib.rs
│       ├── font.rs / logfile.rs
│       └── sources/       # npm.rs / winget.rs / pip.rs / openclaw.rs
├── android/               # 安卓端（Kotlin + Compose，独立 Gradle 工程）
│   ├── app/src/main/kotlin/com/qm/updater/
│   │   ├── repository/    # 更新 / 搜索 / GitHub Release 检查（含签名与哈希校验）
│   │   ├── viewmodel/     # 安装流程、通知
│   │   ├── util/          # Downloader（SHA-256 校验） / RootInstaller / SessionInstaller
│   │   └── ui/            # Compose 界面
│   │       ├── frontend/  # 双前端套件（Miuix / Liquid Glass 组件与主题分叉）
│   │       └── screen/    # 页面（Apps / Search / Updates / Settings 及二级页）
│   └── gradle/            # Gradle wrapper 9.7.1（已配国内镜像）
├── .github/workflows/     # auto-tag.yml：推送到发版分支自动打 tag；release.yml：tag → 双端同号一次发布
└── scripts/               # 版本同步与发行说明生成工具
```

## CI / 发布

**推送即发版**：版本号唯一权威是 `package.json` 的 `version`。改动代码后 bump 版本号并推送 `refactor/vue-frontend` 分支，[auto-tag.yml](.github/workflows/auto-tag.yml) 自动打 `vX.Y.Z` tag（版本未变化时跳过）并触发 [release.yml](.github/workflows/release.yml) 并行构建桌面端安装包/绿色版（x64 + ARM64，可选 Authenticode 签名）与安卓端 release APK，最终在**同一个 Release** 下发布双端产物（同一版本号）。也可在 Actions 页面手动 `workflow_dispatch` 触发。Release 根目录的 `SHA256SUMS.txt` 覆盖全部 9 个产物；发行说明默认附带「设备安装指导」表格，表格链接可直接点击下载对应平台的安装包（测试版按实际产物生成对应表格）。

## 许可证

MIT
