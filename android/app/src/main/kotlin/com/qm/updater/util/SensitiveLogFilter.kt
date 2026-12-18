package com.qm.updater.util

/**
 * 日志导出前的敏感信息过滤。
 *
 * 日志里可能出现 GitHub Token、MCP 访问令牌、网盘 Cookie、带签名参数的临时直链
 * （APKMirror `key=`、网盘 `sign=`/`token=` 等）。导出文件或复制到剪贴板前统一经过这里，
 * 避免用户把日志发给别人排查问题时泄露凭据。
 */
object SensitiveLogFilter {

    private val GITHUB_TOKEN = Regex(
        """\b(?:gh[pousr]_[A-Za-z0-9]{20,}|github_pat_[A-Za-z0-9_]{20,})\b""",
        RegexOption.IGNORE_CASE
    )
    private val AUTH_HEADER = Regex(
        """(?i)\b(Authorization|Proxy-Authorization)(\s*[:=]\s*)(?:(?:Bearer|Token|Basic)\s+)?([^\s,;]+)"""
    )
    private val BEARER_TOKEN = Regex(
        """(?i)\b(Bearer|Token)\s+[A-Za-z0-9._~+/=-]{8,}"""
    )
    private val COOKIE_HEADER = Regex(
        """(?i)\b(Cookie|Set-Cookie)\s*:\s*[^\r\n]+"""
    )
    private val JSON_SECRET = Regex(
        """(?i)("(?:token|access_token|refresh_token|password|secret|authorization|cookie|cf_clearance|mcpToken|githubToken)"\s*:\s*")[^"]*(")"""
    )
    private val QUERY_SECRET = Regex(
        """(?i)([?&](?:[^=&\s]*(?:token|secret|password|passwd|passcode|cookie|auth|signature|sign|credential|ticket|session|key|bdstoken|stoken)[^=&\s]*)=)([^&#\s]+)"""
    )
    private val KEY_VALUE_SECRET = Regex(
        """(?i)\b(cf_clearance|bduss|stoken|mcp[_-]?token|github[_-]?token|access[_-]?token|refresh[_-]?token|password|passwd|passcode|secret|api[_-]?key|bdstoken|cookie)\b(\s*[:=]\s*)("[^"]*"|'[^']*'|[^\s,;]+)"""
    )

    fun redact(text: String, extraSecrets: List<String> = emptyList()): String {
        if (text.isEmpty()) return text
        var out = text
        out = GITHUB_TOKEN.replace(out, "[REDACTED_GITHUB_TOKEN]")
        out = AUTH_HEADER.replace(out) { m ->
            "${m.groupValues[1]}${m.groupValues[2]}[REDACTED]"
        }
        out = BEARER_TOKEN.replace(out) { m ->
            "${m.groupValues[1]} [REDACTED]"
        }
        out = COOKIE_HEADER.replace(out) { m ->
            "${m.groupValues[1]}: [REDACTED]"
        }
        out = JSON_SECRET.replace(out) { m ->
            "${m.groupValues[1]}[REDACTED]${m.groupValues[2]}"
        }
        out = QUERY_SECRET.replace(out) { m ->
            "${m.groupValues[1]}[REDACTED]"
        }
        out = KEY_VALUE_SECRET.replace(out) { m ->
            "${m.groupValues[1]}${m.groupValues[2]}[REDACTED]"
        }
        // 用户设置里的真实凭据（Token / Cookie）按原值兜底替换，避免出现日志只记录了裸值的情况。
        extraSecrets.asSequence()
            .map { it.trim() }
            .filter { it.length >= 4 }
            .distinct()
            .sortedByDescending { it.length }
            .forEach { secret ->
                if (out.contains(secret)) out = out.replace(secret, "[REDACTED]")
            }
        return out
    }
}