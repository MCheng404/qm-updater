package com.qm.updater.data.references

import androidx.annotation.StringRes
import com.qm.updater.R

/** 关于页「开源引用」分组。 */
enum class ReferenceGroup(@StringRes val titleRes: Int) {
	UI(R.string.about_refs_ui),
	TEXT(R.string.about_refs_text),
	CORE(R.string.about_refs_core),
	SYSTEM(R.string.about_refs_system),
	REFERENCES(R.string.about_refs_upstream)
}

enum class RepositoryHost(val id: String, val webBase: String) {
	GITHUB("github", "https://github.com"),
	GITLAB("gitlab", "https://gitlab.com")
}

/**
 * 引用项目对应的代码仓库。
 *
 * [key] 统一使用小写 `host:owner/repo`，作为描述缓存的稳定键；
 * 地址保留原始大小写（如 `G00fY2/version-compare`）。
 */
data class RepositoryCoordinate(
	val host: RepositoryHost,
	val owner: String,
	val repo: String
) {
	val key: String get() = "${host.id}:${owner.lowercase()}/${repo.lowercase()}"
	val webUrl: String get() = "${host.webBase}/$owner/$repo"
}

/**
 * 一条开源引用。
 *
 * - [repository] 非空时，描述从代码托管平台的仓库 `description` 拉取，展示原文不翻译；
 * - 非仓库链接（系统接口文档等）使用 [fallbackDescription]（保持英文原文）。
 */
data class ProjectReference(
	val id: String,
	val name: String = "",
	@StringRes val nameRes: Int = 0,
	val url: String,
	val group: ReferenceGroup,
	val repository: RepositoryCoordinate? = null,
	val fallbackDescription: String = ""
)

data class ReferenceSection(
	val group: ReferenceGroup,
	val references: List<ProjectReference>
)

/**
 * 关于页全部开源引用的唯一数据源。
 *
 * 说明：`ApkUpdater` 作为上游历史项目列在「参考项目与致谢」中，
 * 其描述同样来自仓库 description，不再在页面底部单独强调上游。
 */
object ReferenceCatalog {

	private val ANDROIDX = RepositoryCoordinate(RepositoryHost.GITHUB, "androidx", "androidx")
	private val MIUIX = RepositoryCoordinate(RepositoryHost.GITHUB, "compose-miuix-ui", "miuix")
	private val GLASMIO = RepositoryCoordinate(RepositoryHost.GITHUB, "NEORUAA", "Glasmio")
	private val BACKDROP = RepositoryCoordinate(RepositoryHost.GITHUB, "Kyant0", "AndroidLiquidGlass")
	private val HAZE = RepositoryCoordinate(RepositoryHost.GITHUB, "chrisbanes", "haze")
	private val SHIMMER = RepositoryCoordinate(RepositoryHost.GITHUB, "valentinilk", "compose-shimmer")
	private val MARKDOWN_RENDERER = RepositoryCoordinate(RepositoryHost.GITHUB, "mikepenz", "multiplatform-markdown-renderer")
	private val PINYIN4J = RepositoryCoordinate(RepositoryHost.GITHUB, "belerweb", "pinyin4j")
	private val STRING_SIMILARITY = RepositoryCoordinate(RepositoryHost.GITHUB, "tdebatty", "java-string-similarity")
	private val COIL = RepositoryCoordinate(RepositoryHost.GITHUB, "coil-kt", "coil")
	private val KOIN = RepositoryCoordinate(RepositoryHost.GITHUB, "InsertKoinIO", "koin")
	private val RETROFIT = RepositoryCoordinate(RepositoryHost.GITHUB, "square", "retrofit")
	private val OKHTTP = RepositoryCoordinate(RepositoryHost.GITHUB, "square", "okhttp")
	private val GSON = RepositoryCoordinate(RepositoryHost.GITHUB, "google", "gson")
	private val JSOUP = RepositoryCoordinate(RepositoryHost.GITHUB, "jhy", "jsoup")
	private val VERSION_COMPARE = RepositoryCoordinate(RepositoryHost.GITHUB, "G00fY2", "version-compare")
	private val LIBSU = RepositoryCoordinate(RepositoryHost.GITHUB, "topjohnwu", "libsu")
	private val SHIZUKU = RepositoryCoordinate(RepositoryHost.GITHUB, "RikkaApps", "Shizuku")
	private val GPLAYAPI = RepositoryCoordinate(RepositoryHost.GITLAB, "AuroraOSS", "gplayapi")
	private val KOTLIN = RepositoryCoordinate(RepositoryHost.GITHUB, "JetBrains", "kotlin")
	private val COROUTINES = RepositoryCoordinate(RepositoryHost.GITHUB, "Kotlin", "kotlinx.coroutines")
	private val APKUPDATER = RepositoryCoordinate(RepositoryHost.GITHUB, "rumboalla", "apkupdater")
	private val APPMARKET = RepositoryCoordinate(RepositoryHost.GITHUB, "HSSkyBoy", "AppMarket")
	private val PEACEGM_APPMARKET = RepositoryCoordinate(RepositoryHost.GITHUB, "peacegm365", "AppMarket")
	private val HYPERNOTIFICATION = RepositoryCoordinate(RepositoryHost.GITHUB, "xzakota", "HyperNotification")
	private val FDROID = RepositoryCoordinate(RepositoryHost.GITLAB, "fdroid", "fdroidclient")
	private val IZZY = RepositoryCoordinate(RepositoryHost.GITLAB, "IzzyOnDroid", "repo")
	private val MIHON = RepositoryCoordinate(RepositoryHost.GITHUB, "mihonapp", "mihon")
	private val WEB_TO_APP = RepositoryCoordinate(RepositoryHost.GITHUB, "shiaho777", "web-to-app")

	private val UI_REFS = listOf(
		ProjectReference(
			id = "miuix",
			name = "Miuix",
			url = MIUIX.webUrl,
			group = ReferenceGroup.UI,
			repository = MIUIX
		),
		ProjectReference(
			id = "glasmio",
			name = "Glasmio",
			url = GLASMIO.webUrl,
			group = ReferenceGroup.UI,
			repository = GLASMIO
		),
		ProjectReference(
			id = "backdrop",
			name = "AndroidLiquidGlass (backdrop)",
			url = BACKDROP.webUrl,
			group = ReferenceGroup.UI,
			repository = BACKDROP
		),
		ProjectReference(
			id = "graphics-shapes",
			name = "androidx graphics-shapes",
			url = "https://github.com/androidx/androidx/tree/androidx-main/graphics/graphics-shapes",
			group = ReferenceGroup.UI,
			repository = ANDROIDX
		),
		ProjectReference(
			id = "haze",
			name = "Haze",
			url = HAZE.webUrl,
			group = ReferenceGroup.UI,
			repository = HAZE
		),
		ProjectReference(
			id = "shimmer",
			name = "compose-shimmer",
			url = SHIMMER.webUrl,
			group = ReferenceGroup.UI,
			repository = SHIMMER
		),
		ProjectReference(
			id = "markdown-renderer",
			name = "multiplatform-markdown-renderer",
			url = MARKDOWN_RENDERER.webUrl,
			group = ReferenceGroup.UI,
			repository = MARKDOWN_RENDERER
		),
		ProjectReference(
			id = "profileinstaller",
			name = "AndroidX ProfileInstaller (Baseline Profile)",
			url = "https://github.com/androidx/androidx/tree/androidx-main/profileinstaller",
			group = ReferenceGroup.UI,
			repository = ANDROIDX
		),
		ProjectReference(
			id = "compose",
			name = "Jetpack Compose",
			url = ANDROIDX.webUrl,
			group = ReferenceGroup.UI,
			repository = ANDROIDX
		),
		ProjectReference(
			id = "androidx",
			name = "AndroidX",
			url = ANDROIDX.webUrl,
			group = ReferenceGroup.UI,
			repository = ANDROIDX
		),
		ProjectReference(
			id = "coil",
			name = "Coil 3",
			url = COIL.webUrl,
			group = ReferenceGroup.UI,
			repository = COIL
		),
		ProjectReference(
			id = "koin",
			name = "Koin",
			url = KOIN.webUrl,
			group = ReferenceGroup.UI,
			repository = KOIN
		),
		ProjectReference(
			id = "retrofit",
			name = "Retrofit",
			url = RETROFIT.webUrl,
			group = ReferenceGroup.UI,
			repository = RETROFIT
		),
		ProjectReference(
			id = "okhttp",
			name = "OkHttp",
			url = OKHTTP.webUrl,
			group = ReferenceGroup.UI,
			repository = OKHTTP
		),
		ProjectReference(
			id = "gson",
			name = "Gson",
			url = GSON.webUrl,
			group = ReferenceGroup.UI,
			repository = GSON
		),
		ProjectReference(
			id = "libsu",
			name = "libsu",
			url = LIBSU.webUrl,
			group = ReferenceGroup.UI,
			repository = LIBSU
		),
		ProjectReference(
			id = "shizuku",
			name = "Shizuku",
			url = SHIZUKU.webUrl,
			group = ReferenceGroup.UI,
			repository = SHIZUKU
		),
		ProjectReference(
			id = "gplayapi",
			name = "gplayapi",
			url = GPLAYAPI.webUrl,
			group = ReferenceGroup.UI,
			repository = GPLAYAPI
		),
		ProjectReference(
			id = "tests",
			name = "JUnit · Espresso · AndroidX Test",
			url = ANDROIDX.webUrl,
			group = ReferenceGroup.UI,
			repository = ANDROIDX
		)
	)

	private val TEXT_REFS = listOf(
		ProjectReference(
			id = "jsoup",
			name = "Jsoup",
			url = JSOUP.webUrl,
			group = ReferenceGroup.TEXT,
			repository = JSOUP
		),
		ProjectReference(
			id = "versioncompare",
			name = "versioncompare",
			url = VERSION_COMPARE.webUrl,
			group = ReferenceGroup.TEXT,
			repository = VERSION_COMPARE
		),
		ProjectReference(
			id = "pinyin4j",
			name = "pinyin4j",
			url = PINYIN4J.webUrl,
			group = ReferenceGroup.TEXT,
			repository = PINYIN4J
		),
		ProjectReference(
			id = "string-similarity",
			name = "java-string-similarity",
			url = STRING_SIMILARITY.webUrl,
			group = ReferenceGroup.TEXT,
			repository = STRING_SIMILARITY
		)
	)

	private val CORE_REFS = listOf(
		ProjectReference(
			id = "kotlin",
			name = "Gradle / Android Gradle Plugin / Kotlin",
			url = KOTLIN.webUrl,
			group = ReferenceGroup.CORE,
			repository = KOTLIN
		),
		ProjectReference(
			id = "coroutines",
			name = "kotlinx.coroutines",
			url = COROUTINES.webUrl,
			group = ReferenceGroup.CORE,
			repository = COROUTINES
		),
		ProjectReference(
			id = "android-sdk",
			name = "Android SDK",
			url = "https://developer.android.com/",
			group = ReferenceGroup.CORE,
			fallbackDescription = "PackageManager, JobScheduler, notifications, and other platform APIs (minSdk 26 · targetSdk 37)"
		)
	)

	private val SYSTEM_REFS = listOf(
		ProjectReference(
			id = "android-package-manager",
			nameRes = R.string.about_ref_android_pm_name,
			url = "https://developer.android.com/reference/android/content/pm/PackageManager",
			group = ReferenceGroup.SYSTEM,
			fallbackDescription = "Installed apps, icons, and version info (PackageManager / ApplicationInfo)"
		),
		ProjectReference(
			id = "android-package-installer",
			nameRes = R.string.about_ref_android_session_name,
			url = "https://developer.android.com/reference/android/content/pm/PackageInstaller",
			group = ReferenceGroup.SYSTEM,
			fallbackDescription = "Silent installs via PackageInstaller.Session (auto / session / root modes)"
		),
		ProjectReference(
			id = "workmanager",
			name = "WorkManager",
			url = "https://developer.android.com/topic/libraries/architecture/workmanager",
			group = ReferenceGroup.SYSTEM,
			fallbackDescription = "Scheduled update checks and background work (androidx.work:work-runtime-ktx 2.12.0)"
		)
	)

	private val REFERENCE_PROJECTS = listOf(
		ProjectReference(
			id = "apkupdater",
			name = "ApkUpdater",
			url = APKUPDATER.webUrl,
			group = ReferenceGroup.REFERENCES,
			repository = APKUPDATER
		),
		ProjectReference(
			id = "appmarket",
			name = "AppMarket",
			url = APPMARKET.webUrl,
			group = ReferenceGroup.REFERENCES,
			repository = APPMARKET
		),
		ProjectReference(
			id = "peacegm-appmarket",
			name = "peacegm365/AppMarket",
			url = PEACEGM_APPMARKET.webUrl,
			group = ReferenceGroup.REFERENCES,
			repository = PEACEGM_APPMARKET
		),
		ProjectReference(
			id = "hypernotification",
			name = "HyperNotification",
			url = HYPERNOTIFICATION.webUrl,
			group = ReferenceGroup.REFERENCES,
			repository = HYPERNOTIFICATION
		),
		ProjectReference(
			id = "fdroid",
			name = "F-Droid",
			url = FDROID.webUrl,
			group = ReferenceGroup.REFERENCES,
			repository = FDROID
		),
		ProjectReference(
			id = "izzy",
			name = "IzzyOnDroid",
			url = IZZY.webUrl,
			group = ReferenceGroup.REFERENCES,
			repository = IZZY
		),
		ProjectReference(
			id = "mihon",
			name = "Mihon",
			url = MIHON.webUrl,
			group = ReferenceGroup.REFERENCES,
			repository = MIHON
		),
		ProjectReference(
			id = "web-to-app",
			name = "web-to-app",
			url = WEB_TO_APP.webUrl,
			group = ReferenceGroup.REFERENCES,
			repository = WEB_TO_APP
		)
	)

	val all: List<ProjectReference> = UI_REFS + TEXT_REFS + CORE_REFS + SYSTEM_REFS + REFERENCE_PROJECTS

	val sections: List<ReferenceSection> = ReferenceGroup.entries.map { group ->
		ReferenceSection(group, all.filter { it.group == group })
	}

	/** 全部需要拉取仓库描述的唯一条目（同一仓库只请求一次）。 */
	val repositories: List<RepositoryCoordinate> =
		all.mapNotNull { it.repository }.distinctBy { it.key }

	val total: Int get() = all.size
}

/**
 * 首次渲染 / 离线兜底用的仓库原始 description 快照（与各仓库页面保持原文，不翻译）。
 * 联网拉取成功后会以最新仓库描述覆盖并写入本地缓存。
 */
val BUNDLED_REPOSITORY_DESCRIPTIONS: Map<String, String> = mapOf(
	"github:compose-miuix-ui/miuix" to "A UI library for Compose Multiplatform",
	"github:neoruaa/glasmio" to "A Jetpack Compose UI framework bringing a faithful 1:1 recreation of iOS 27 Liquid Glass, animations, controls, and interactions to Android.",
	"github:kyant0/androidliquidglass" to "Compose Multiplatform Liquid Glass effect",
	"github:androidx/androidx" to "Development environment for Android Jetpack extension libraries under the androidx namespace. Synchronized with Android Jetpack's primary development branch on AOSP.",
	"github:chrisbanes/haze" to "Background blurring for Compose Multiplatform / Jetpack Compose",
	"github:valentinilk/compose-shimmer" to "A simple shimmer library for Jetpack Compose.",
	"github:mikepenz/multiplatform-markdown-renderer" to "Markdown renderer for Kotlin Multiplatform Projects (Android, iOS, Desktop), using Compose.",
	"github:belerweb/pinyin4j" to "A copy of http://sourceforge.net/projects/pinyin4j, then deploy it to maven central repository.",
	"github:tdebatty/java-string-similarity" to "Implementation of various string similarity and distance algorithms: Levenshtein, Jaro-winkler, n-Gram, Q-Gram, Jaccard index, Longest Common Subsequence edit distance, cosine similarity ...",
	"github:coil-kt/coil" to "Image loading for Android and Compose Multiplatform.",
	"github:insertkoinio/koin" to "Koin - pragmatic dependency injection for Kotlin & Kotlin Multiplatform. Koin DSL or Koin Annotations (JSR-330), compile safe with the Koin Compiler Plugin.",
	"github:square/retrofit" to "A type-safe HTTP client for Android and the JVM",
	"github:square/okhttp" to "A meticulous HTTP client for the JVM, Android, and GraalVM.",
	"github:google/gson" to "A Java serialization/deserialization library to convert Java Objects into JSON and back",
	"github:jhy/jsoup" to "jsoup: the Java HTML parser, built for HTML editing, cleaning, scraping, and XSS safety.",
	"github:g00fy2/version-compare" to "Lightweight library for Android, Java and Kotlin to compare version strings.",
	"github:topjohnwu/libsu" to "A complete solution for apps using root permissions",
	"github:rikkaapps/shizuku" to "Using system APIs directly with adb/root privileges from normal apps through a Java process started with app_process.",
	"gitlab:AuroraOSS/gplayapi" to "Google Play Store Protobuf API wrapper in Kotlin",
	"github:jetbrains/kotlin" to "The Kotlin Programming Language.",
	"github:kotlin/kotlinx.coroutines" to "Library support for Kotlin coroutines",
	"github:rumboalla/apkupdater" to "APKUpdater is an open source tool that simplifies the process of finding updates for your installed apps.",
	"github:hsskyboy/appmarket" to "开源多源的应用商店",
	"github:peacegm365/appmarket" to "基于 Kotlin Multiplatform 的跨平台应用商店，聚合多家主流应用源（酷安 / 应用汇 / 7723 等协议实现来源）。",
	"github:xzakota/hypernotification" to "封装小米澎湃 OS 焦点通知 (V2) 与超级岛 (V3) 的 Kotlin 类型安全构建库",
	"gitlab:fdroid/fdroidclient" to "Android client application",
	"gitlab:izzyondroid/repo" to "The F-Droid compatible repo at https://apt.izzysoft.de/fdroid/",
	"github:mihonapp/mihon" to "Free and open source manga reader for Android",
	"github:shiaho777/web-to-app" to "The most full featured web-to-app toolkit on Android, a complete APK workshop that runs entirely on your phone"
)

/**
 * 为一组引用解析要展示的描述。
 *
 * - 仓库引用：优先使用已拉取的 description；缺失时回退到原文快照；
 * - 同一分组内多个条目指向同一仓库时，只在第一条展示描述，避免重复；
 * - 非仓库引用：使用英文原文兜底描述。
 */
fun resolveReferenceDescriptions(
	references: List<ProjectReference>,
	descriptions: Map<String, String>
): Map<String, String> {
	val seenRepositories = HashSet<String>()
	val result = LinkedHashMap<String, String>(references.size)
	for (ref in references) {
		val repository = ref.repository
		val description = when {
			repository == null -> ref.fallbackDescription
			!seenRepositories.add(repository.key) -> ""
			descriptions.containsKey(repository.key) -> descriptions[repository.key].orEmpty()
			else -> BUNDLED_REPOSITORY_DESCRIPTIONS[repository.key].orEmpty()
		}
		result[ref.id] = description
	}
	return result
}