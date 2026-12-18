# QM Updater · Android

QM Updater 的安卓端：多来源应用更新检查与安装工具（Kotlin + Jetpack Compose，独立 Gradle 工程）。
许可证与上游致谢见文末「开源引用」：所有仓库引用的描述均来自项目仓库原始 description，保持原文不翻译。

- 包名：`com.qm.updater`
- `minSdk 26` · `targetSdk 37` · `compileSdk 37.2`（AAR 元数据要求，见 `app/build.gradle.kts`）
- 版本号与仓库根 `package.json` 同源（CI 可用 `BUILD_VERSION` / `BUILD_NUMBER` 覆盖）

## 功能概览

- **更新来源（12 个）**：应用宝、官网直链（内置 12 个常用应用官网适配 + 自定义官网）、vivo、小米（国内）；GitHub、F-Droid、IzzyOnDroid、GitLab、Aptoide、APKPure、APKMirror、Google Play（国外）
- **官网直链源（`OfficialSource`，默认开启）**：
  - **主动适配（12 个内置站点）**：
    - 微信（`weixin.qq.com`）：从 Nuxt SSR payload 提取 `dldir*.qq.com` APK 直链，解析版本名 / versionCode 并按 ABI 选 arm64 包
    - 哔哩哔哩（`app.bilibili.com`）：排除 TV / HD 变体，优先 android64 / 通用 latest 链接
    - QQ（`im.qq.com`）：读取 `mobileConfig.json` 配置，arm64 取 `x64Link`、否则 `x32Link`，解析版本与构建号
    - QQ 音乐（`y.qq.com/download/`）：取 Android Phone（`data-type=4`）签名跳转 `QQMusic*.apk` 与页面版本号
    - 网易云音乐（`music.163.com`）：请求 `latest2` 接口 302 直链，从 CDN 文件名解析版本名 / versionCode
    - 腾讯视频（`v.qq.com/download.html`）：读取 Wuji 下载配置接口 `app=Android` 的直链与版本
    - 爱奇艺（`iqiyi.com/appstore.html`）：只取手机主客户端 `universal_iqiyi.apk`，排除极速版 / TV / 儿童版
    - 百度地图（`map.baidu.com/zt/client/index/`）：提取 `baidumap_AndroidPhone` 直链，并从跳转路径解析版本号
    - 支付宝（`render.alipay.com/p/s/download`）：通用解析页面内官方 APK 直链
    - 斗鱼（`douyu.com/client`）：筛选 `app_douyu_<版本>_<versionCode>_market.apk`，排除 HD 包
    - WPS Office（`wps.cn/product/wpsandroid`）：扫描官网页面脚本中的 `moffice_*.apk`（优先 64 位）
    - 迅雷（`mobile.xunlei.com`）：取手机官网 `OfficialSite_MobileThunder1.apk` 并升级为 HTTPS
    - 其他官网走通用解析器（Jsoup + 正则扫描 `<a href>`、meta refresh、内联 script / JSON 中 `\/` 转义直链，必要时跟随同域下载子页），下载前用 HEAD / Range 探测校验内容类型与大小
  - **下载前信息缺失适配**：链接不含版本号或未填包名时返回 `metadataPending` 条目（版本显示「待下载识别」，包名用 `official.<host>` 占位并展示官网域名）；搜索框可直接输入官网地址 / 域名（如 `https://weixin.qq.com`、`bilibili.com`）即时解析
  - **下载后元数据解析与回填**：安装前用 `ApkInspector`（`PackageManager.getPackageArchiveInfo` + `GET_SIGNING_CERTIFICATES` / `GET_SIGNATURES`）读取真实包名、版本名、versionCode 与签名 SHA-256；校验真实包名与预设包名一致（不一致拒绝安装），写入 `OfficialResolvedStore` 缓存并用于更新扫描（无版本链接通过 APK 大小指纹变化判断官网是否换包）
  - **设置 → 更新来源 → 官网直链**：支持添加 / 移除自定义官网（名称、包名提示可留空、地址），MCP 来源开关同步支持 `Official Site`
- **双前端架构**：运行时切换 **Miuix**（`top.yukonga.miuix.kmp` 0.9.5-rc06，HyperOS 风格）与 **Liquid Glass**（`io.github.neoruaa.glasmio:glasmio-ui` 0.1.7 + `io.github.kyant0:backdrop` 2.0.2 + `androidx.graphics:graphics-shapes` 1.1.0，要求 Android 12+，低版本自动回落 Miuix）
  - 入口：设置 → 外观 → 界面风格（写入 `Prefs.uiFrontend`，切换即时生效，无需重启）
  - 全部页面只写一份逻辑，皮肤层在 `ui/frontend/` 的 `Ui*` 套件内按 `LocalUiFrontend` 分叉
- **GPU 加速与流畅度**：
  - **Haze 2.3.0**（[chrisbanes/haze](https://github.com/chrisbanes/haze)）：Miuix 前端顶栏 / 底部导航栏使用 GPU 硬件模糊（Android 12+ 走 `RenderEffect` / RenderNode，Android 17 可走原生 Backdrop；模糊半径、遮罩浓度与质量档位可在「设置 → 外观 → 模糊与遮罩」调节），页面内容滚动到底栏下方被实时模糊
  - **自研 `GpuAcceleration.kt`**：`Modifier.gpuBlur()` 用 `RenderEffect.createBlurEffect` 在 GPU 离屏层上柔化 Liquid Glass 壁纸色斑，静态内容按层缓存
  - **设置 → 外观 → GPU 加速** 开关（`Prefs.gpuAcceleration`，默认开启，仅 Android 12+ 生效）；关闭或低版本自动回落普通绘制
  - **流畅度**：列表项 `contentType` / 稳定 key、数据模型 `@Immutable`（`AppUpdate` / `AppInstalled` / `Source` / `SettingsSnapshot` / 各 `UiState.Success`）、`collectAsStateWithLifecycle`、release 开启 `isShrinkResources`，并引入 `androidx.profileinstaller` 让 Compose 等 AAR 自带的 Baseline Profile 生效
- **安装**：自动 / 安装会话 / Root / 无线调试 ADB 四种模式；Shizuku 与 Root 静默安装；xapk 分卷安装（无静默通道时走系统会话：`base.apk` 优先、写入条目带 `.apk` 后缀并设置 `SessionParams.setAppLabel`，修复系统安装器显示 N/A）；可选「伪装 Google Play 安装来源」
- **无线调试 ADB**（设置 → 安装 → 无线调试 ADB，`ui/screen/WirelessAdbPage.kt` + `util/WirelessDebugging.kt`）：以 Shizuku 作为 ADB 客户端，走系统「无线调试 + 配对码」拿到 shell（uid 2000）权限；状态区四行（开发者选项 / 无线调试 / Shizuku / ADB 授权，读不到 `Settings.Global` 时显示「点此查看」而不是误报未开启）、六步完整流程（配对码填进 Shizuku 通知栏、小米需原生通知样式）、跳转按 `Settings$WirelessDebuggingActivity` → 厂商候选 → 开发者选项 → 设置首页逐级回退并提示落点；安装方式可直选「无线 ADB」，未连接时报 `install_error_no_adb` 而不回退 root
- **点击即响应**（`viewmodel/InstallViewModel.kt`）：`install()` 先用 `inFlight` 去重（重复点击回 `install_already_running`），通过后同步执行 `beginInstall()`（忙碌态、`InstallLog.markStarted`、底栏全局进度、前台服务）再下 IO；`performInstall` 只保留失败出口；新增 `preflight()` 在 `installLink` 首行检查下载链接、静默通道（ADB / Root）与安装权限，避免整包下完才报错
- **引导页排版**（`ui/screen/OnboardingScreen.kt`）：`AnimatedContent` 的 content 包一层 `Column`（它一屏只放一个子项，多子项会被叠在同一位置），转场改为新页滑入 + 旧页 `fadeOut(90)`；权限步骤去掉与标题重复的 `UiSectionTitle`
- **安装包缓存**（`util/ApkCache.kt`，设置 → 安装）：下载完成的包落 `filesDir/apk-cache/<pkg>-<versionCode>`，一个版本一个目录，内含 `part-N.apk` + 纯文本 `manifest.txt`；安装前先按 key 查缓存，命中即跳过下载；默认上限 1 GB（可调 256 MB–4 GB），超限按目录 mtime（LRU，命中会刷新）淘汰，半残目录自动清理；设置页显示占用并可一键清空
- **安全校验**（同步自 [HSSkyBoy/AppMarket](https://github.com/HSSkyBoy/AppMarket) 的更新逻辑）：
  - 应用宝：校验 `signatureSha256` 与本机已装签名一致、`online_status != "0"` 可下载；下载完成后按 `sha256` 校验文件
  - F-Droid：严格要求远端 `allowedAPKSigningKeys` 与本机签名匹配（缺失即跳过）；下载完成后按索引 `hash`（sha256）校验文件
  - 小米：`listApp` 与 `miuiApp` 按包名合并，取 `versionCode` 最高者（相同则优先系统应用）
- **网络**：GitHub / F-Droid / Izzy 镜像选择与自定义、HTTP/SOCKS 代理、内置网络诊断与一键优化线路
- **自动化**：定时检查（每日 / 3 天 / 每周）与通知、MCP 服务（端口 / 令牌 / adb forward 提示）
- **搜索（现代化重写）**：
  - 查询规范化（Unicode NFKC、大小写折叠、空白折叠、包名 / 词元 / 紧凑形式多视图）
  - 各来源独立协程并行 + 单独 25s 超时，collector 取消自动清理全部子任务；跨源增量聚合（先到先展示）
  - 逐级相关度评分（精确包名 / 名称 → 前缀 → 中文名称的拼音全拼/首字母（`pinyin4j`，支持多音字）→ 包名分段 / 词首 → 包含 → 多词命中 → 子序列模糊匹配 → Jaro-Winkler 拼写容错（`java-string-similarity`，处理字母顺序写错）），同包名按版本号 → SHA-256 摘要 → 来源可信度择优
  - 短期 LRU 缓存（相同查询秒出旧结果后继续网络刷新）；界面防抖 400ms、软键盘「搜索」键跳过防抖立即刷新、旧请求结果不会覆盖新结果
- **加载动效与更新说明**：
  - 骨架屏接入 **compose-shimmer**（`com.valentinilk.shimmer:compose-shimmer` 1.5.0）：整屏骨架卡片共享同一动画时钟，带图标 / 标题 / 副标题占位的流光动效
  - 包名与签名弹窗接入 **multiplatform-markdown-renderer**（`com.mikepenz:multiplatform-markdown-renderer-m3` 0.46.0）：GitHub / GitLab Release 的 `whatsNew` 按 GFM Markdown 原生排版（标题、列表、代码块、表格、链接），字体与配色对齐双前端，单次最多渲染 6000 字符
- **自定义界面背景与透明度**（设置 → 外观 → 界面背景与透明度，两套前端通用、即时生效）：
  - 背景样式：默认壁纸 / 纯色（预设色板 + `#RRGGBB` / `#AARRGGBB` 自定义）/ 自定义图片（系统文件选择器 OpenDocument + 持久化读取权限 + Coil 裁切铺满 + 0–100% 暗色遮罩）
  - 卡片与面板不透明度 30–100%：Miuix 作用于 `Card` 容器色 alpha，Liquid Glass 乘算到 `container` / `prominentContainer` 玻璃色；自定义背景时 Miuix 的 Scaffold / 顶栏透明、底栏半透明，让背景贯穿全屏
- **启动默认界面**：设置 → 外观 → 启动与导航，可选「上次停留的界面 / 应用 / 搜索 / 更新 / 设置」（`Prefs.startScreen`，下次冷启动生效，历史非法路由自动回落）
- **包名与签名**：
  - 点击任意应用卡片（已安装 / 更新 / 搜索结果）打开包名与签名详情：包名、本机已安装版本、已安装签名证书 SHA-256 / SHA-1（实时读取 `GET_SIGNING_CERTIFICATES`）、更新候选来源版本与安装包文件 SHA-256，字段可点击复制
  - 已安装卡片直接显示签名 SHA-256 前缀；关于页显示本应用自身签名证书 SHA-256（可复制）
- **下载加速（HTTP Range 多线程分段下载）**：
  - 下载层为自研实现（`com.qm.updater.download`，`HttpDownloadEngine`）：OkHttp 异步回调桥接协程，全程 suspend，取消即断开连接；不再依赖第三方下载管理器与 Ktor
  - 先用 `Range: bytes=0-0` 探测能力，支持分段则按 2 MiB 最小段长切分并行下载，每段独立落盘，重试/重启都能按段续传；服务器不支持 Range 或文件过小时自动回退单流（同样支持续传）
  - 3 次指数退避 + 抖动重试、磁盘空间预检、SHA-256 与长度双重校验；失败原因归一化为结构化 `DownloadError` 并由 `DownloadMessages` 出本地化文案
  - **默认开启，默认 4 线程**（设置 → 安装 → 下载与加速可在 2–8 间调整）；下载使用独立 OkHttp Dispatcher，避免分段占用接口请求的同域名配额
  - 前台与后台的 URL / XAPK / Play 分卷路径统一为「分段下载到缓存文件 → 流式安装 → 自动清理」；关闭开关回退单线程流式下载
- **界面**：应用列表过滤（系统 / 商店 / 停用）、搜索防抖、按应用归并的更新列表（多来源可切换）、忽略管理、二次确认

## 构建

需要 JDK 17 与 Android SDK Platform 37.2：

```bash
cd android
./gradlew :app:assembleDebug     # 调试包（输出 5 个 ABI 分包）
./gradlew :app:assembleRelease   # 发布包（R8 压缩；优先 release 密钥，无密钥时回落 debug 签名）
```

默认启用 ABI 分包，`assembleDebug` / `assembleRelease` 会在 `app/build/outputs/apk/<buildType>/` 生成 5 个 APK：

- `app-universal-<buildType>.apk`：包含全部 ABI 的通用包
- `app-arm64-v8a-<buildType>.apk`：64 位 ARM（arm64v8）设备
- `app-armeabi-v7a-<buildType>.apk`：32 位 ARM（armv7）设备
- `app-x86_64-<buildType>.apk`：64 位 x86（模拟器 / x86 设备）
- `app-x86-<buildType>.apk`：32 位 x86

或直接在 Android Studio 中打开 `android/` 目录。

### 在本地 WSL 模拟 GitHub Actions

`scripts/wsl-android-ci.sh` 会在 WSL 里复刻 `.github/workflows/release.yml` 与 `test-build.yml` 的 `android` job（干净检出 → JDK 17 → tag 解析 → `BUILD_VERSION` / `BUILD_NUMBER` 注入 → `./gradlew :app:assembleRelease` → 按 ABI 收集 `dist-android/qm-updater-<version>-{universal,arm64-v8a,armeabi-v7a,x86_64,x86}.apk` 与 `SHA256SUMS-android.txt` 并 `sha256sum -c` 校验）：

```bash
bash scripts/wsl-android-ci.sh                    # 依次模拟正式版 v2.4.2 与测试版 v2.4.2-build.87
bash scripts/wsl-android-ci.sh release v2.5.0     # versionCode = 20500
bash scripts/wsl-android-ci.sh test v2.4.2-build.87  # versionCode = 87
```

前置：WSL 内安装 JDK 17 与 Android SDK（`$HOME/android-sdk`，含 `platforms;android-37.2`、`build-tools;37.0.0`、`platform-tools`）；产物在 `~/ci/out/<release|test>/android-artifacts/`。没有 `KEYSTORE` / `PROPERTIES` secrets 时与 CI 一致回落 debug 签名（可安装测试；正式发布建议配置 secrets 以保持跨版本签名一致）。

## 目录结构（`app/src/main/kotlin/com/qm/updater/`）

| 目录 | 说明 |
|------|------|
| `ui/frontend/` | 双前端套件：`UiFrontend`（枚举 + `LocalUiFrontend` + 版本回落）、`FrontendTheme`、`FrontendScaffold`（顶栏 / 底栏 / 玻璃 Dock / Haze GPU 模糊底栏 / Snackbar）、`FrontendControls`（按钮 / 卡片 / 输入框 / 弹窗 / 下拉刷新 / 滑块）、`FrontendSettings`（设置分组与行）、`FrontendTokens`（颜色与文字样式映射）、`FrontendShapes`（graphics-shapes 圆角与 Morph 形变）、`GpuAcceleration`（RenderEffect 壁纸柔化与 GPU 开关）、`AppBackground`（自定义背景层 / 卡片不透明度 CompositionLocal） |
| `ui/screen/` | 页面：`MainScreen`、`AppsScreen`、`SearchScreen`、`UpdatesScreen`、`SettingsScreen` 及二级页（来源 / 过滤 / 安装 / 网络 / 代理 / MCP / 定时 / 外观 / 关于） |
| `ui/component/` | 通用组件：`AppCards`、`AppIcon`、`StateViews`（含 Shimmer 骨架屏）、`SettingsSubPage`、`PackageSignatureDialog`（包名与签名详情弹窗）、`ReleaseNotes`（Markdown 更新说明） |
| `ui/theme/` | Miuix 主题（`ThemePref` / 动态取色） |
| `repository/`、`service/`、`data/` | 各更新来源实现与数据模型；`SearchRepository` 内含 `SearchQuery` 规范化/相关度与增量 `SearchAggregator`；`OfficialSiteRepository`（官网直链解析与主动适配器）、`OfficialResolvedStore`（下载后元数据缓存） |
| `util/` | `Downloader`（门面：偏好读取、并发配额、进度回调映射）、`download/`（自研下载引擎：HTTP Range 分段、分段续传、单流回退、SHA-256 校验、结构化错误）、`DownloadMessages`（错误 → 本地化文案）、`ApkInspector`（离线 APK 包名/版本/签名解析）、Root / Shizuku / 会话安装器、网络镜像与诊断、MCP 服务 |
| `viewmodel/`、`prefs/`、`worker/`、`di/` | 状态管理、类型安全偏好存储（自研 SharedPreferences 封装，旧数据自动迁移）、定时任务、Koin 注入 |

## 开源引用

关于页（设置 → 关于）逐项列出全部界面库与依赖并附仓库链接；仓库条目的描述进入页面时从 GitHub / GitLab 仓库拉取原始 `description`（24 小时本地缓存，不翻译、不改写，离线使用同原文快照兜底），上游 ApkUpdater 归入「参考项目与致谢」。主要项目：

| 项目 | 用途 |
|------|------|
| [Miuix](https://github.com/compose-miuix-ui/miuix) | HyperOS 风格 Compose UI 库（`miuix-ui / preference / icons / squircle / nav`） |
| [Glasmio](https://github.com/NEORUAA/Glasmio) | 液态玻璃 UI 组件（`glasmio-ui`） |
| [AndroidLiquidGlass](https://github.com/Kyant0/AndroidLiquidGlass) | 背景采样 / 模糊 / 透镜折射（`io.github.kyant0:backdrop`） |
| [androidx graphics-shapes](https://github.com/androidx/androidx/tree/androidx-main/graphics/graphics-shapes) | `RoundedPolygon` / `Morph` 连续曲率圆角与进度形变 |
| [Haze](https://github.com/chrisbanes/haze) | GPU 硬件加速背景模糊（`dev.chrisbanes.haze:haze / haze-blur` 2.3.0）：Miuix 前端 GPU 模糊底栏 |
| [compose-shimmer](https://github.com/valentinilk/compose-shimmer) | Compose 骨架屏流光动效（`com.valentinilk.shimmer:compose-shimmer` 1.5.0） |
| [multiplatform-markdown-renderer](https://github.com/mikepenz/multiplatform-markdown-renderer) | Compose 原生 Markdown 渲染（`com.mikepenz:multiplatform-markdown-renderer-m3` 0.46.0）：更新说明展示 |
| [pinyin4j](https://github.com/belerweb/pinyin4j) | 汉字转拼音（`com.belerweb:pinyin4j` 2.5.1）：中文应用名全拼 / 首字母搜索 |
| [java-string-similarity](https://github.com/tdebatty/java-string-similarity) | 字符串相似度算法（`info.debatty:java-string-similarity` 2.0.0）：Jaro-Winkler 搜索拼写容错 |
| [AndroidX ProfileInstaller](https://github.com/androidx/androidx/tree/androidx-main/profileinstaller) | Baseline Profile 安装器（`androidx.profileinstaller:profileinstaller` 1.4.1）：加速首帧与滚动 |
| [AppMarket](https://github.com/HSSkyBoy/AppMarket) | 更新逻辑参考（签名校验、候选合并等） |
| [ApkUpdater](https://github.com/rumboalla/apkupdater) | 上游历史项目与 GPL-3.0 版权致谢（不再作为运行/构建依赖） |
| Jetpack Compose · AndroidX · Coil 3 · Koin · Retrofit · OkHttp · Gson · Jsoup · libsu · Shizuku · versioncompare · gplayapi | 运行时与依赖 |

> 说明：`glasmio-*`（minSdk 31）及其传递依赖 `sfcompose`（minSdk 28）通过清单 `tools:overrideLibrary` 放行合并，运行时由 `UiFrontend.effective()` 在低版本设备上回落 Miuix 前端。

## 许可证

GPL-3.0（保留 ApkUpdater 原始版权声明）。
