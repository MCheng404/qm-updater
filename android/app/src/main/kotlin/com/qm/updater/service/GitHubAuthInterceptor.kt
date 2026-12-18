package com.qm.updater.service

import okhttp3.Interceptor
import okhttp3.Response

/**
 * 为 GitHub REST API 请求附加个人访问令牌（Personal Access Token）。
 *
 * 令牌为空时完全不改动请求，保持原有的匿名访问逻辑（含 60 次/小时限流与回退通道）。
 * 只在访问 `api.github.com` 时附加 Authorization，避免把令牌泄露给 mirrors / 第三方域名。
 */
class GitHubAuthInterceptor(
	private val tokenProvider: () -> String
) : Interceptor {

	override fun intercept(chain: Interceptor.Chain): Response {
		val request = chain.request()
		val token = tokenProvider().trim()
		if (token.isEmpty() || request.header("Authorization") != null) {
			return chain.proceed(request)
		}
		if (!request.url.host.equals("api.github.com", ignoreCase = true)) {
			return chain.proceed(request)
		}
		val authorized = request.newBuilder()
			.header("Authorization", "Bearer $token")
			.header("X-GitHub-Api-Version", "2022-11-28")
			.build()
		return chain.proceed(authorized)
	}
}