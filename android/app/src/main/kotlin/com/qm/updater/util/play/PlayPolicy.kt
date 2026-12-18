package com.qm.updater.util.play

import com.aurora.gplayapi.model.Restriction
import java.util.Locale

/**
 * Google Play 源的地区与可用性策略。
 *
 * Play 源完全使用匿名会话，不保存/不上传任何 Google 账号凭据；同时在下载前校验
 * 应用在目标商店地区的可用性，避免请求地区受限应用触发风控或拿到不完整安装包。
 */
object PlayRegions {
	/** 支持手动选择的 Play 商店地区；空串表示跟随系统语言区域。 */
	val selectableCodes: List<String> = listOf(
		"", "CN", "HK", "TW", "US", "JP", "SG", "KR", "GB", "DE"
	)

	/** 归一化为受支持的大写地区代码；非法值回退为空串（跟随系统）。 */
	fun normalize(code: String?): String {
		val upper = code?.trim()?.uppercase(Locale.ROOT).orEmpty()
		return if (upper in selectableCodes) upper else ""
	}

	/** 按用户选择的地区生成请求 Locale（同时决定 Play 请求的 gl / 国家区域）。 */
	fun localeFor(system: Locale, regionCode: String?): Locale {
		val region = normalize(regionCode)
		if (region.isEmpty()) return system
		return Locale.Builder().setLocale(system).setRegion(region).build()
	}

	fun countryLabel(locale: Locale): String =
		locale.country.ifBlank { locale.toLanguageTag() }.uppercase(Locale.ROOT)

	/** 以当前显示语言返回地区名称，无法获取时回退为地区代码。 */
	fun countryName(code: String, displayLocale: Locale): String {
		if (code.isBlank()) return ""
		return runCatching {
			Locale.Builder()
				.setLanguage(displayLocale.language)
				.setRegion(code)
				.build()
				.getDisplayCountry(displayLocale)
		}.getOrNull()?.takeIf { it.isNotBlank() } ?: code
	}
}

/** 阻止下载的 Play 可用性原因。 */
enum class PlayBlockReason {
	NOT_IN_STORE,
	REGION,
	REMOVED,
	BANNED
}

object PlayPolicy {
	/**
	 * 判断应用是否不应进入下载流程。
	 *
	 * 核心保护：[Restriction.UNAVAILABLE_COUNTRY] / [Restriction.UNAVAILABLE_COUNTRY_OR_CARRIER]
	 * 表示应用未在请求的商店地区开放，强行通过其他地区或账号拉取容易触发风控，直接阻止。
	 */
	fun blockReason(restriction: Restriction?, inPlayStore: Boolean): PlayBlockReason? {
		if (!inPlayStore) return PlayBlockReason.NOT_IN_STORE
		return when (restriction) {
			Restriction.UNAVAILABLE_COUNTRY,
			Restriction.UNAVAILABLE_COUNTRY_OR_CARRIER -> PlayBlockReason.REGION
			Restriction.UNAVAILABLE_REMOVED,
			Restriction.UNAVAILABLE_DISCONTINUED -> PlayBlockReason.REMOVED
			Restriction.UNAVAILABLE_BANNED -> PlayBlockReason.BANNED
			else -> null
		}
	}

	fun blockMessage(
		displayName: String,
		packageName: String,
		reason: PlayBlockReason,
		region: String,
		availableCountries: String = ""
	): String {
		val app = displayName.ifBlank { packageName }
		val base = when (reason) {
			PlayBlockReason.NOT_IN_STORE -> "「$app」当前未在 Google Play 上架，已取消下载。"
			PlayBlockReason.REGION -> "「$app」未在当前 Play 地区（${region.ifBlank { "未知" }}）开放，已阻止下载以避免账号风控；可在「设置 → 更新来源 → Play 地区」切换地区后重试。"
			PlayBlockReason.REMOVED -> "「$app」已从 Google Play 下架，无法下载。"
			PlayBlockReason.BANNED -> "「$app」已被 Google Play 封禁，无法下载。"
		}
		return if (availableCountries.isBlank()) base else "$base\n$availableCountries"
	}

	fun deliveryErrorMessage(error: Throwable): String = when (error) {
		is com.aurora.gplayapi.PlayException.RequiresAccount ->
			"该应用需要 Google 账号（付费或受限应用），Play 匿名模式不支持下载。"
		is com.aurora.gplayapi.PlayException.RateLimited ->
			"Google Play 请求过于频繁，请稍后再试。"
		is com.aurora.gplayapi.PlayException.AppNotSupported ->
			"Google Play 不支持当前设备配置下载该应用（代码 ${error.code}）。"
		is com.aurora.gplayapi.PlayException.AppNotPurchased ->
			"该应用需要先在 Google Play 购买。"
		is com.aurora.gplayapi.PlayException.AppRemoved ->
			"该应用已从 Google Play 移除。"
		is com.aurora.gplayapi.PlayException.NoFilesAvailable ->
			"Google Play 没有返回可用的安装文件。"
		is com.aurora.gplayapi.PlayException.Unauthorized ->
			"Google Play 匿名会话已失效，请重试。"
		is com.aurora.gplayapi.PlayException.ServerError ->
			"Google Play 服务暂时不可用，请稍后再试。"
		is com.aurora.gplayapi.PlayException.NotFound ->
			"Google Play 未找到该应用。"
		is com.aurora.gplayapi.PlayException.Unknown ->
			"Google Play 返回未知错误（代码 ${error.code}）。"
		else -> error.message?.takeIf { it.isNotBlank() } ?: "Google Play 下载解析失败。"
	}
}