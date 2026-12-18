package com.qm.updater.data.ui

import androidx.annotation.StringRes
import com.qm.updater.R
import com.qm.updater.prefs.Prefs

/** 来源设置页的分组：按网络区域归类，仅用于界面展示与文案。 */
enum class SourceCategory(@StringRes val titleRes: Int) {
	DOMESTIC(R.string.sources_group_domestic),
	GLOBAL(R.string.sources_group_global)
}

/**
 * 内置更新来源的声明式目录：唯一维护分组、展示文案、标识名与开关读写的地方。
 *
 * 设置页、设置页统计、MCP 来源开关都从这里读取，避免多处手写清单发生漂移
 * （例如把国外的 APKMirror 误放进国内分组）。
 */
enum class BuiltInSource(
	val source: Source,
	val category: SourceCategory,
	@StringRes val titleRes: Int,
	@StringRes val summaryRes: Int? = null
) {
	OFFICIAL(OfficialSource, SourceCategory.DOMESTIC, R.string.source_official),
	TENCENT(TencentSource, SourceCategory.DOMESTIC, R.string.source_tencent),
	VIVO(VivoSource, SourceCategory.DOMESTIC, R.string.source_vivo),
	XIAOMI(XiaomiSource, SourceCategory.DOMESTIC, R.string.source_xiaomi),
	GITHUB(GitHubSource, SourceCategory.GLOBAL, R.string.source_github, R.string.source_github_summary),
	FDROID(FdroidSource, SourceCategory.GLOBAL, R.string.source_fdroid),
	IZZY(IzzySource, SourceCategory.GLOBAL, R.string.source_izzy),
	GITLAB(GitLabSource, SourceCategory.GLOBAL, R.string.source_gitlab),
	APTOIDE(AptoideSource, SourceCategory.GLOBAL, R.string.source_aptoide),
	APKPURE(ApkPureSource, SourceCategory.GLOBAL, R.string.source_apkpure),
	APKMIRROR(ApkMirrorSource, SourceCategory.GLOBAL, R.string.source_apkmirror, R.string.source_apkmirror_summary),
	PLAY(PlaySource, SourceCategory.GLOBAL, R.string.source_play, R.string.source_play_summary);

	fun isEnabled(prefs: Prefs): Boolean = when (this) {
		OFFICIAL -> prefs.useOfficial.get()
		TENCENT -> prefs.useTencent.get()
		VIVO -> prefs.useVivo.get()
		XIAOMI -> prefs.useXiaomi.get()
		GITHUB -> prefs.useGitHub.get()
		FDROID -> prefs.useFdroid.get()
		IZZY -> prefs.useIzzy.get()
		GITLAB -> prefs.useGitLab.get()
		APTOIDE -> prefs.useAptoide.get()
		APKPURE -> prefs.useApkPure.get()
		APKMIRROR -> prefs.useApkMirror.get()
		PLAY -> prefs.usePlay.get()
	}

	fun setEnabled(prefs: Prefs, enabled: Boolean) {
		when (this) {
			OFFICIAL -> prefs.useOfficial.put(enabled)
			TENCENT -> prefs.useTencent.put(enabled)
			VIVO -> prefs.useVivo.put(enabled)
			XIAOMI -> prefs.useXiaomi.put(enabled)
			GITHUB -> prefs.useGitHub.put(enabled)
			FDROID -> prefs.useFdroid.put(enabled)
			IZZY -> prefs.useIzzy.put(enabled)
			GITLAB -> prefs.useGitLab.put(enabled)
			APTOIDE -> prefs.useAptoide.put(enabled)
			APKPURE -> prefs.useApkPure.put(enabled)
			APKMIRROR -> prefs.useApkMirror.put(enabled)
			PLAY -> prefs.usePlay.put(enabled)
		}
	}

	fun isEnabled(snapshot: SettingsSnapshot): Boolean = when (this) {
		OFFICIAL -> snapshot.useOfficial
		TENCENT -> snapshot.useTencent
		VIVO -> snapshot.useVivo
		XIAOMI -> snapshot.useXiaomi
		GITHUB -> snapshot.useGitHub
		FDROID -> snapshot.useFdroid
		IZZY -> snapshot.useIzzy
		GITLAB -> snapshot.useGitLab
		APTOIDE -> snapshot.useAptoide
		APKPURE -> snapshot.useApkPure
		APKMIRROR -> snapshot.useApkMirror
		PLAY -> snapshot.usePlay
	}

	fun isSearchEnabled(prefs: Prefs): Boolean = when (this) {
		OFFICIAL -> prefs.searchUseOfficial.get()
		TENCENT -> prefs.searchUseTencent.get()
		VIVO -> prefs.searchUseVivo.get()
		XIAOMI -> prefs.searchUseXiaomi.get()
		GITHUB -> prefs.searchUseGitHub.get()
		FDROID -> prefs.searchUseFdroid.get()
		IZZY -> prefs.searchUseIzzy.get()
		GITLAB -> prefs.searchUseGitLab.get()
		APTOIDE -> prefs.searchUseAptoide.get()
		APKPURE -> prefs.searchUseApkPure.get()
		APKMIRROR -> prefs.searchUseApkMirror.get()
		PLAY -> prefs.searchUsePlay.get()
	}

	fun setSearchEnabled(prefs: Prefs, enabled: Boolean) {
		when (this) {
			OFFICIAL -> prefs.searchUseOfficial.put(enabled)
			TENCENT -> prefs.searchUseTencent.put(enabled)
			VIVO -> prefs.searchUseVivo.put(enabled)
			XIAOMI -> prefs.searchUseXiaomi.put(enabled)
			GITHUB -> prefs.searchUseGitHub.put(enabled)
			FDROID -> prefs.searchUseFdroid.put(enabled)
			IZZY -> prefs.searchUseIzzy.put(enabled)
			GITLAB -> prefs.searchUseGitLab.put(enabled)
			APTOIDE -> prefs.searchUseAptoide.put(enabled)
			APKPURE -> prefs.searchUseApkPure.put(enabled)
			APKMIRROR -> prefs.searchUseApkMirror.put(enabled)
			PLAY -> prefs.searchUsePlay.put(enabled)
		}
	}

	fun isSearchEnabled(snapshot: SettingsSnapshot): Boolean = when (this) {
		OFFICIAL -> snapshot.searchUseOfficial
		TENCENT -> snapshot.searchUseTencent
		VIVO -> snapshot.searchUseVivo
		XIAOMI -> snapshot.searchUseXiaomi
		GITHUB -> snapshot.searchUseGitHub
		FDROID -> snapshot.searchUseFdroid
		IZZY -> snapshot.searchUseIzzy
		GITLAB -> snapshot.searchUseGitLab
		APTOIDE -> snapshot.searchUseAptoide
		APKPURE -> snapshot.searchUseApkPure
		APKMIRROR -> snapshot.searchUseApkMirror
		PLAY -> snapshot.searchUsePlay
	}

	companion object {
		fun bySourceName(name: String): BuiltInSource? =
			entries.firstOrNull { it.source.name.equals(name, ignoreCase = true) }
	}
}