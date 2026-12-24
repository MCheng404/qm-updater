import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import java.util.Properties


// Miuix (HyperOS 风格 Compose UI 库) 版本。0.9.5-rc06 依赖 Kotlin 2.5.0 + Compose Multiplatform 1.13.0
// 0.9.5-rc06 为当前最新发布（含 PR #524 平滑圆角/边缘高光、#534 对话框系统栏适配等修复）；
// miuix-icons 最新发布仍停留在 0.9.5-rc02，两者独立升版本。
val miuixVersion = "0.9.5-rc06"
val miuixIconsVersion = "0.9.5-rc02"
// Glasmio —— 液态玻璃（Liquid Glass）UI 库，双前端之一「Liquid Glass 前端」的组件底座
val glasmioVersion = "0.1.7"
// androidx graphics-shapes —— 可变形多边形（Morph）能力，用于换肤/进度形变指示器
val graphicsShapesVersion = "1.1.0"
// Haze —— GitHub chrisbanes/haze：Compose 硬件加速背景模糊/玻璃特效库。
// Android 12+ 走 RenderEffect（GPU RenderNode），Android 17 可走原生 Backdrop；用于 Miuix 前端底部导航栏的
// GPU 模糊玻璃材质。2.3.0 与 Miuix 0.9.5-rc06 共同对齐 Compose Multiplatform 1.13.0。
val hazeVersion = "2.3.0"
// AndroidX ProfileInstaller —— 安装随 AAR 打包的 Baseline Profile，加速首帧并减少列表滚动掉帧
val profileInstallerVersion = "1.4.1"
// Shimmer —— 骨架屏流光动画（Compose Multiplatform，基于 CMP 1.11 线，与当前 1.12 兼容）
val shimmerVersion = "1.5.0"
// multiplatform-markdown-renderer —— 把 GitHub / GitLab 更新说明按原生 Compose 渲染
val markdownRendererVersion = "0.46.0"
// pinyin4j —— 汉字转拼音（中文应用名支持全拼 / 首字母检索）
val pinyin4jVersion = "2.5.1"
// java-string-similarity —— Jaro-Winkler / 编辑距离等字符串相似度算法（搜索拼写容错）
val stringSimilarityVersion = "2.0.0"

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

android {
    namespace = "com.qm.updater"
    // 依赖要求：backdrop / miuix 0.9.5-rc06 / androidx compose 1.13 需要 compileSdk 37.2，
    // glasmio 需要 37.1 —— 统一用 37.2（本机 SDK platforms/android-37.2 已安装）。
    // targetSdk 保持 37，不影响运行时行为。
    compileSdk = 37
    compileSdkMinor = 2
    // 自研 JNI 线程亲和性调度（src/main/cpp/qmsched.c）：使用本机已安装的 NDK 27 + CMake 3.22.1
    ndkVersion = "27.2.12479018"
    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }

    val buildNumber = System.getenv("BUILD_NUMBER").orEmpty()
    val buildVersion = System.getenv("BUILD_VERSION").orEmpty()

    // 版本号双端同源、全程动态获取，杜绝写死：
    //  - versionName 优先级：BUILD_VERSION（CI 注入：正式=tag 版本 / 测试=正式版本-build.编号）
    //      > 仓库根 package.json（唯一版本源）> 兜底字面量
    //  - versionCode 优先级：BUILD_NUMBER（CI 注入：正式=tag 派生 / 测试=CI run 编号）
    //      > git 提交计数（本地构建每次提交自动递增，修复"版本号永远不变"）
    //      > 由版本号派生 X*10000+Y*100+Z
    val pkgVersion = try {
        Regex("\"version\"\\s*:\\s*\"([^\"]+)\"").find(file("../../package.json").readText())?.groupValues?.get(1)
    } catch (_: Exception) { null }
    val gitCommitCount = try {
        val proc = ProcessBuilder("git", "rev-list", "--count", "HEAD")
            .directory(file("../..")).redirectErrorStream(false).start()
        proc.inputStream.bufferedReader().readText().trim().takeIf { it.isNotEmpty() }?.toInt()
    } catch (_: Exception) { null }

    val releaseVersion = buildVersion.ifEmpty { pkgVersion ?: "2.1.0" }
    val releaseCode = when {
        buildNumber.isNotEmpty() -> buildNumber.toInt()
        gitCommitCount != null && gitCommitCount > 0 -> gitCommitCount
        else -> {
            val p = releaseVersion.split(".").map { it.toIntOrNull() ?: 0 }
            p.getOrElse(0) { 0 } * 10000 + p.getOrElse(1) { 0 } * 100 + p.getOrElse(2) { 0 }
        }
    }

    defaultConfig {
        applicationId = "com.qm.updater" + System.getenv("BUILD_TAG").orEmpty()
        minSdk = 26
        targetSdk = 37
        versionCode = releaseCode
        versionName = releaseVersion
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        vectorDrawables.useSupportLibrary = true
    }

    // 按 ABI 拆分发布包：arm64-v8a / armeabi-v7a / x86_64 / x86 独立 APK，另生成包含全部 ABI 的 universal 通用包。
    // 每个 APK 使用相同 applicationId/versionCode，按设备架构选择性安装或更新；CI 会按上述 ABI 命名发布。
    splits {
        abi {
            isEnable = true
            reset()
            include("arm64-v8a", "armeabi-v7a", "x86_64", "x86")
            isUniversalApk = true
        }
    }

    signingConfigs {
        create("release") {
            try {
                val props = Properties()
                file("../local.properties").inputStream().use { props.load(it) }
                val keystore = props.getProperty("keystore.file")?.let { file(it) }
                if (keystore == null || !keystore.exists()) {
                    throw IllegalStateException("keystore file not found")
                }
                storeFile = keystore
                storePassword = props.getProperty("keystore.password")
                keyAlias = props.getProperty("keystore.keyalias")
                keyPassword = props.getProperty("keystore.keypassword")
                enableV1Signing = true
                enableV2Signing = true
                enableV3Signing = true
            } catch (_: Exception) {
                // 无发布密钥时回落 debug 签名，保证构建出的 APK 始终带签名、可被系统安装器解析安装。
                // 注意：debug 签名只适合本地/测试构建；CI 正式发布应配置 KEYSTORE/PROPERTIES secrets，
                // 否则不同 runner 生成的 debug 证书不同，无法跨版本覆盖更新。
                println("Release signing config not found. Falling back to debug signing.")
            }
        }
        getByName("debug") {
            enableV1Signing = true
            enableV2Signing = true
            enableV3Signing = true
        }
    }

    buildTypes {
        getByName("release") {
            val releaseSigning = signingConfigs.getByName("release")
            signingConfig = if (releaseSigning.storeFile?.exists() == true) {
                releaseSigning
            } else {
                signingConfigs.getByName("debug")
            }
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }


    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }

    androidResources {
        // glasmio-icons 的 AAR 内置了约 71 MB 的全量 SF Symbols 预编译分片（assets/glasmio/sfcompose/*.sfc）。
        // 应用通过 GlasmioIconProvider 统一使用 Glasmio 自带的 Material 图标回退，
        // 不加载 SF Symbols，打包时忽略这些未使用资源，显著减小安装包体积。
        ignoreAssetsPatterns += listOf("sfcompose", "*.sfc")
    }

    lint {
        warning.addAll(arrayOf("ExtraTranslation", "MissingTranslation", "MissingQuantity"))
    }
}

dependencies {

    // Shizuku：没有 root 时的第二条静默安装通道。
    // 只用它的 newProcess()（返回一个远程 Process），不写自定义 AIDL。
    // 固定用 13.1.0：实测 13.1.5 已把 newProcess 收回为 private
    // （javap 确认公开方法只剩 pingBinder/getBinder/getVersion），
    // 而 13.1.0 仍然公开 newProcess —— 那正是本项目执行 pm install 需要的入口，
    // 用它就不必自己写 AIDL + UserService。
    implementation("dev.rikka.shizuku:api:13.1.0")
    implementation("dev.rikka.shizuku:provider:13.1.0")

    // Compose BOM 2026.12.00 -> androidx.compose 1.13.x，与 Miuix 依赖的 CMP 1.13.0 对齐
    val composeBom = platform("androidx.compose:compose-bom:2026.12.00")
    implementation(composeBom)
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-core")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.compose.ui:ui")

    // Miuix —— HyperOS 风格 Compose Multiplatform UI 库（前端 A：Miuix / HyperOS）
    implementation("top.yukonga.miuix.kmp:miuix-ui:$miuixVersion")
    implementation("top.yukonga.miuix.kmp:miuix-preference:$miuixVersion")
    implementation("top.yukonga.miuix.kmp:miuix-icons:$miuixIconsVersion")
    implementation("top.yukonga.miuix.kmp:miuix-squircle:$miuixVersion")
    implementation("top.yukonga.miuix.kmp:miuix-nav:$miuixVersion")

    // Glasmio —— 液态玻璃 UI 组件（前端 B：Liquid Glass）。minSdk 31，低版本设备运行时回落到 Miuix 前端，
    // 清单里通过 tools:overrideLibrary 放行合并。
    implementation("io.github.neoruaa.glasmio:glasmio-ui:$glasmioVersion")
    implementation("io.github.neoruaa.glasmio:glasmio-scaffold:$glasmioVersion")
    implementation("io.github.neoruaa.glasmio:glasmio-preference:$glasmioVersion")

    // androidx graphics-shapes —— RoundedPolygon / Morph 形变路径（更换前端与安装进度的形变动画）
    implementation("androidx.graphics:graphics-shapes:$graphicsShapesVersion")

    // Haze —— GPU 硬件加速模糊（chrisbanes/haze 2.3.0）：haze 负责采样源层，haze-blur 提供 RenderEffect 模糊
    implementation("dev.chrisbanes.haze:haze:$hazeVersion")
    implementation("dev.chrisbanes.haze:haze-blur:$hazeVersion")
    // Baseline Profile 安装器：让 Compose 等 AAR 自带的启动/滚动 profile 在真机上生效
    implementation("androidx.profileinstaller:profileinstaller:$profileInstallerVersion")

    // Shimmer：应用列表骨架屏的流光动效（替代原先的静态占位卡片）
    implementation("com.valentinilk.shimmer:compose-shimmer:$shimmerVersion")
    // multiplatform-markdown-renderer (Material 3)：以原生 Compose 渲染更新说明 Markdown
    implementation("com.mikepenz:multiplatform-markdown-renderer-m3:$markdownRendererVersion")
    // pinyin4j：中文应用名转全拼 / 首字母，供本地与在线搜索复用
    implementation("com.belerweb:pinyin4j:$pinyin4jVersion")
    // java-string-similarity：Jaro-Winkler 相似度用于搜索拼写容错（遮挡字符顺序写错等情况）
    implementation("info.debatty:java-string-similarity:$stringSimilarityVersion")

    // 下载引擎为自研实现（com.qm.updater.download）：OkHttp + 协程 + HTTP Range 分段，
    // 不再依赖第三方下载管理器，镜像改写 / 代理 / UA 拦截器由项目自身 OkHttpClient 直接生效。
    implementation("androidx.core:core-ktx:1.20.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.11.1")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.11.1")
    implementation("androidx.navigation:navigation-compose:2.10.2")
    implementation("androidx.navigation:navigation-runtime-ktx:2.10.2")
    implementation("androidx.tv:tv-foundation:1.0.0")
    implementation("androidx.work:work-runtime-ktx:2.12.0")
    implementation("com.github.topjohnwu.libsu:core:6.0.0")
    implementation("com.auroraoss:gplayapi:4.0.1")
    implementation("com.google.code.gson:gson:2.15.0")
    implementation("com.squareup.okhttp3:logging-interceptor:5.5.1")
    implementation("com.squareup.retrofit2:converter-gson:3.0.0")
    implementation("com.squareup.retrofit2:retrofit:3.0.0")
    implementation("io.coil-kt.coil3:coil-compose:3.7.0")
    implementation("io.coil-kt.coil3:coil-network-okhttp:3.7.0")
    implementation("io.github.g00fy2:versioncompare:1.5.0")
    implementation("io.insert-koin:koin-android:4.2.2")
    implementation("io.insert-koin:koin-androidx-compose:4.2.2")
    implementation("org.jsoup:jsoup:1.24.1")
    // 自研无线 ADB：需要 Conscrypt 的 exportKeyingMaterial（TLS 1.3 导出密钥材料做 SPAKE2 密码）
    implementation("org.conscrypt:conscrypt-android:2.10.0")

    // HyperNotification：HyperOS 焦点通知（V2）/ 小米超级岛（V3）类型安全载荷（仅协议版本支持时挂载，普通系统自动回退）
    implementation("com.xzakota.hyper.notification:focus-api:1.4")
    // AppMarket 来源协议（酷安 / 应用汇 / 7723 / LSPosed）：沿用其 Ktor + kotlinx.serialization 实现
    implementation("io.ktor:ktor-client-core:3.6.2")
    implementation("io.ktor:ktor-client-okhttp:3.6.2")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.13.0")
    implementation("org.jetbrains.kotlinx:kotlinx-datetime:0.8.0")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.mockito:mockito-core:5.14.2")

    androidTestImplementation(composeBom)
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    androidTestImplementation("androidx.test.espresso:espresso-core:3.7.0")
    androidTestImplementation("androidx.test.ext:junit:1.3.0")

    debugImplementation("androidx.compose.ui:ui-test-manifest")
    debugImplementation("androidx.compose.ui:ui-tooling")

}

