package com.qm.updater.data.references

import org.jsoup.Jsoup

/**
 * 从 GitHub 仓库公开页面解析原始 description（API 受限/不可用时的回退）。
 *
 * GitHub 的 `og:description` / `meta[name=description]` 会把仓库描述拼接上
 * `Contribute to owner/repo development by creating an account on GitHub.`，
 * 这里只剥掉 GitHub 自己追加的固定后缀，不改写描述正文。
 */
internal fun parseGitHubHtmlDescription(html: String, owner: String, repo: String): String? {
	if (html.isBlank()) return null
	val doc = Jsoup.parse(html)
	val raw = doc.selectFirst("meta[property=og:description]")
		?.attr("content")
		?.trim()
		?.takeIf { it.isNotEmpty() }
		?: doc.selectFirst("meta[name=description]")
			?.attr("content")
			?.trim()
			?.takeIf { it.isNotEmpty() }
		?: return null

	val ownPath = "$owner/$repo"
	val suffix = Regex(
		"""\s*Contribute to ${Regex.escape(ownPath)} development by creating an account on GitHub\.\s*$""",
		RegexOption.IGNORE_CASE
	)
	val description = raw.replace(suffix, "").trim()
	if (description.isEmpty()) return null
	if (description.replace(".", "").equals("Contribute to $ownPath development by creating an account on GitHub", true)) {
		return null
	}
	return description
}