use serde_json::Value;

use crate::icon::agent_icon;
use crate::model::{Source, UpdateItem};
use crate::sources::{npm_dist_tags, LogFn};
use crate::tr;
use crate::util::{
    cmd_exists, compare_version, extract_json_object, run_capture_status,
    run_capture_with_timeout, run_stream_with_timeout, truncate_chars, validate_identifier,
    CancelToken,
};

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum LatestKind {
    Npm(&'static str),
    T3,
    Antigravity,
    OpenCode,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum UpdateKind {
    /// 始终使用 npm 全局安装
    Npm(&'static str),
    /// 先尝试原生内置更新命令，失败后回退 npm（npm 安装的包直接用 npm）
    BuiltinThenNpm {
        args: &'static [&'static str],
        pkg: &'static str,
    },
    /// WorkBuddy Code：`codebuddy update` 自动识别安装方式，失败回退 npm
    Codebuddy,
    OpenCode,
    T3,
    Agy,
}

pub struct CliSpec {
    pub id: &'static str,
    pub name: &'static str,
    pub cmd: &'static str,
    pub icon: &'static str,
    pub latest: LatestKind,
    pub update: UpdateKind,
    pub npm_pkg: Option<&'static str>,
}

pub static CLI_SPECS: &[CliSpec] = &[
    CliSpec {
        id: "agent:t3-cli",
        name: "T3 Code CLI",
        cmd: "t3",
        icon: "t3",
        latest: LatestKind::T3,
        update: UpdateKind::T3,
        npm_pkg: Some("t3"),
    },
    CliSpec {
        id: "agent:workbuddy-cli",
        name: "WorkBuddy Code",
        cmd: "codebuddy",
        icon: "workbuddy",
        latest: LatestKind::Npm("@tencent-ai/codebuddy-code"),
        update: UpdateKind::Codebuddy,
        npm_pkg: Some("@tencent-ai/codebuddy-code"),
    },
    CliSpec {
        id: "agent:claude-cli",
        name: "Claude Code",
        cmd: "claude",
        icon: "claude_code",
        latest: LatestKind::Npm("@anthropic-ai/claude-code"),
        update: UpdateKind::BuiltinThenNpm {
            args: &["update"],
            pkg: "@anthropic-ai/claude-code",
        },
        npm_pkg: Some("@anthropic-ai/claude-code"),
    },
    CliSpec {
        id: "agent:antigravity-cli",
        name: "Antigravity CLI",
        cmd: "agy",
        icon: "antigravity",
        latest: LatestKind::Antigravity,
        update: UpdateKind::Agy,
        npm_pkg: None,
    },
    CliSpec {
        id: "agent:codex-cli",
        name: "Codex CLI",
        cmd: "codex",
        icon: "codex",
        latest: LatestKind::Npm("@openai/codex"),
        update: UpdateKind::BuiltinThenNpm {
            args: &["update"],
            pkg: "@openai/codex",
        },
        npm_pkg: Some("@openai/codex"),
    },
    CliSpec {
        id: "agent:gemini-cli",
        name: "Gemini CLI",
        cmd: "gemini",
        icon: "gemini",
        latest: LatestKind::Npm("@google/gemini-cli"),
        update: UpdateKind::Npm("@google/gemini-cli"),
        npm_pkg: Some("@google/gemini-cli"),
    },
    CliSpec {
        id: "agent:opencode-cli",
        name: "OpenCode",
        cmd: "opencode",
        icon: "opencode",
        latest: LatestKind::OpenCode,
        update: UpdateKind::OpenCode,
        npm_pkg: None,
    },
    CliSpec {
        id: "agent:qwen-cli",
        name: "Qwen Code",
        cmd: "qwen",
        icon: "qwen",
        latest: LatestKind::Npm("@qwen-code/qwen-code"),
        update: UpdateKind::BuiltinThenNpm {
            args: &["update"],
            pkg: "@qwen-code/qwen-code",
        },
        npm_pkg: Some("@qwen-code/qwen-code"),
    },
    CliSpec {
        id: "agent:copilot-cli",
        name: "GitHub Copilot CLI",
        cmd: "copilot",
        icon: "copilot",
        latest: LatestKind::Npm("@github/copilot"),
        update: UpdateKind::BuiltinThenNpm {
            args: &["update"],
            pkg: "@github/copilot",
        },
        npm_pkg: Some("@github/copilot"),
    },
];

/// 当前机器上可用的 Agent CLI 规格（T3 桌面版托管的 CLI 由桌面端/ winget 处理）
pub fn available_specs(desktop_managed_t3: bool) -> Vec<&'static CliSpec> {
    CLI_SPECS
        .iter()
        .filter(|s| {
            if s.id == "agent:t3-cli" && desktop_managed_t3 {
                return false;
            }
            cmd_exists(s.cmd)
        })
        .collect()
}

pub fn any_cli_available() -> bool {
    CLI_SPECS.iter().any(|s| cmd_exists(s.cmd))
}

/// T3 桌面版安装时会写一个带 `T3CODE_DESKTOP_CLI_LAUNCHER=1` 的 shim：
/// 它跑的是桌面应用内嵌的 CLI，独立执行 `t3 update` 不会替换这个 shim，
/// 必须随桌面版（winget）一起升级，否则会陷入"更新成功但版本不变"的死循环。
pub fn is_desktop_managed_t3() -> bool {
    let out = match run_capture_with_timeout("where", &["t3"], 8, None) {
        Ok(o) => o,
        Err(_) => return false,
    };
    let Some(path) = out.lines().map(str::trim).find(|l| !l.is_empty()) else {
        return false;
    };
    let lower = path.to_ascii_lowercase();
    if !(lower.ends_with(".cmd") || lower.ends_with(".bat") || lower.ends_with(".ps1")) {
        return false;
    }
    let content = std::fs::read_to_string(path).unwrap_or_default();
    launcher_is_desktop_managed(&content)
}

fn launcher_is_desktop_managed(content: &str) -> bool {
    let lower = content.to_ascii_lowercase();
    lower.contains("t3code_desktop_cli_launcher=1")
}

/// 判断某个 npm 全局包是否由 Agent 平台源接管（对应 CLI 确实在 PATH 上时才跳过，
/// 否则仍由 npm 源展示，避免命令未进 PATH 时漏报更新）。
pub fn handles_npm_pkg(pkg: &str) -> bool {
    let lower = pkg.to_ascii_lowercase();
    if lower == "openclaw" {
        return cmd_exists("openclaw");
    }
    if lower == "t3" {
        return cmd_exists("t3") && !is_desktop_managed_t3();
    }
    // OpenCode 1.x / 2.x 对应两个不同的 npm 包，但共用同一个命令
    if lower == "opencode-ai" || lower == "@opencode/cli" {
        return cmd_exists("opencode");
    }
    for spec in CLI_SPECS {
        if let Some(spec_pkg) = spec.npm_pkg {
            if spec_pkg.eq_ignore_ascii_case(pkg) {
                return cmd_exists(spec.cmd);
            }
        }
    }
    false
}

/// 从任意 CLI 的 `--version` 输出中提取第一个合法语义化版本号。
/// 自动忽略 Chromium/crashpad 日志行（T3 桌面 shim 会先打印一行错误日志）。
pub fn extract_semver(raw: &str) -> Option<String> {
    for line in raw.lines() {
        let trimmed = line.trim();
        if trimmed.is_empty() {
            continue;
        }
        if (trimmed.starts_with('[') && trimmed.contains('/'))
            || trimmed.contains(":ERROR:")
            || trimmed.starts_with("ERROR")
        {
            continue;
        }
        let bytes = trimmed.as_bytes();
        let mut i = 0;
        while i < bytes.len() {
            if !bytes[i].is_ascii_digit() {
                i += 1;
                continue;
            }
            // 避免从更长数字串 / 小数点中间截取
            if i > 0 && (bytes[i - 1].is_ascii_digit() || bytes[i - 1] == b'.') {
                i += 1;
                continue;
            }
            let mut j = i;
            while j < bytes.len()
                && (bytes[j].is_ascii_alphanumeric()
                    || matches!(bytes[j], b'.' | b'-' | b'+' | b'_'))
            {
                j += 1;
            }
            let mut token = &trimmed[i..j];
            while token.ends_with('.') {
                token = &token[..token.len() - 1];
            }
            let core = token.split(['-', '+']).next().unwrap_or(token);
            let parts: Vec<&str> = core.split('.').collect();
            if parts.len() >= 3
                && parts[..3]
                    .iter()
                    .all(|p| !p.is_empty() && p.bytes().all(|b| b.is_ascii_digit()))
            {
                return Some(token.to_string());
            }
            i = j;
        }
    }
    None
}

fn major_version(v: &str) -> Option<u64> {
    v.split('.').next()?.parse().ok()
}

/// 通过 curl 获取文本（Windows 10+ 自带 curl.exe）。
fn http_get(url: &str, accept_json: bool, token: &CancelToken) -> Result<String, String> {
    if !cmd_exists("curl") {
        return Err(tr!("agent.curlMissing"));
    }
    // 使用冒号紧贴值，避免经过 cmd 包装时参数含空格
    let mut args: Vec<&str> = vec!["-fsSL", "--connect-timeout", "5", "--max-time", "12"];
    if accept_json {
        args.push("-H");
        args.push("Accept:application/json");
    }
    args.push("-H");
    args.push("User-Agent:qm-updater");
    args.push(url);
    let (code, out) = run_capture_status("curl", &args, 15, Some(token))?;
    if code != 0 {
        let detail = out
            .lines()
            .map(str::trim)
            .find(|l| !l.is_empty())
            .unwrap_or("curl failed");
        return Err(truncate_chars(detail, 120));
    }
    Ok(out)
}

fn npm_latest_tag(pkg: &str, tag: &str, token: &CancelToken) -> Result<String, String> {
    // 优先使用 npm CLI：尊重用户配置的 registry 镜像（国内网络更稳）
    if cmd_exists("npm") {
        let tags = npm_dist_tags(pkg, token);
        if let Some((_, v)) = tags.iter().find(|(t, _)| t == tag) {
            return Ok(v.clone());
        }
    }
    // 没有 npm 或镜像无结果时，退回官方 registry 轻量 dist-tags 接口
    let encoded = pkg.replace('/', "%2f");
    let url = format!("https://registry.npmjs.org/-/package/{}/dist-tags", encoded);
    let body = http_get(&url, false, token)?;
    let json = extract_json_object(&body).ok_or_else(|| "invalid npm registry response")?;
    let val: Value = serde_json::from_str(json).map_err(|e| e.to_string())?;
    val.get(tag)
        .and_then(|v| v.as_str())
        .map(|s| s.to_string())
        .ok_or_else(|| format!("dist-tag '{}' not found", tag))
}

fn t3_latest(channel: &str, token: &CancelToken) -> Result<String, String> {
    if channel == "nightly" {
        return npm_latest_tag("t3", "nightly", token);
    }
    // 稳定版优先走 GitHub 正式发行（与 `t3 update --channel stable` 同源）
    let body = http_get(
        "https://github.com/pingdotgg/t3code/releases/latest",
        true,
        token,
    )?;
    let parsed = (|| -> Option<String> {
        let json = extract_json_object(&body)?;
        let val: Value = serde_json::from_str(json).ok()?;
        let tag = val.get("tag_name")?.as_str()?.trim().trim_start_matches('v');
        extract_semver(tag).map(|_| tag.to_string())
    })();
    if let Some(v) = parsed {
        return Ok(v);
    }
    // GitHub 不可达时回退 npm latest
    npm_latest_tag("t3", "latest", token)
}

fn antigravity_latest(token: &CancelToken) -> Result<String, String> {
    let manifest = if cfg!(target_arch = "aarch64") {
        "windows_arm64.json"
    } else {
        "windows_amd64.json"
    };
    let url = format!(
        "https://antigravity-cli-auto-updater-974169037036.us-central1.run.app/manifests/{}",
        manifest
    );
    let body = http_get(&url, false, token)?;
    let json = extract_json_object(&body).ok_or_else(|| "invalid Antigravity manifest")?;
    let val: Value = serde_json::from_str(json).map_err(|e| e.to_string())?;
    val.get("version")
        .and_then(|v| v.as_str())
        .map(|s| s.trim().to_string())
        .filter(|s| !s.is_empty())
        .ok_or_else(|| "missing version in Antigravity manifest".to_string())
}

fn latest_for(
    spec: &CliSpec,
    current: &str,
    token: &CancelToken,
) -> Result<String, String> {
    match spec.latest {
        LatestKind::Npm(pkg) => npm_latest_tag(pkg, "latest", token),
        LatestKind::T3 => {
            let channel = if current.contains("nightly") {
                "nightly"
            } else {
                "stable"
            };
            t3_latest(channel, token)
        }
        LatestKind::Antigravity => antigravity_latest(token),
        LatestKind::OpenCode => {
            // OpenCode 1.x 走 opencode-ai，2.x 起改走 @opencode/cli
            let pkg = if major_version(current).unwrap_or(0) >= 2 {
                "@opencode/cli"
            } else {
                "opencode-ai"
            };
            npm_latest_tag(pkg, "latest", token)
        }
    }
}

/// 检查单个 CLI 是否存在更新。
pub fn check_spec(spec: &CliSpec, log: LogFn, token: &CancelToken) -> Vec<UpdateItem> {
    let raw = match run_capture_with_timeout(spec.cmd, &["--version"], 15, Some(token)) {
        Ok(o) => o,
        Err(e) => {
            if !token.is_cancelled() {
                log("warn", tr!("agent.checkFailed", spec.name, truncate_chars(&e, 120)));
            }
            return vec![];
        }
    };
    let Some(current) = extract_semver(&raw) else {
        log("warn", tr!("agent.noVersion", spec.name));
        return vec![];
    };
    log("cmd", tr!("agent.current", spec.name, current));

    let latest = match latest_for(spec, &current, token) {
        Ok(v) => v,
        Err(e) => {
            if !token.is_cancelled() {
                let detail = if e.trim().is_empty() {
                    tr!("agent.latestUnavailable")
                } else {
                    e
                };
                log("warn", tr!("agent.checkFailed", spec.name, detail));
            }
            return vec![];
        }
    };
    log("cmd", tr!("agent.latest", spec.name, latest));

    if compare_version(&current, &latest) >= 0 {
        log("ok", tr!("agent.upToDate", spec.name, current));
        return vec![];
    }

    let tag = if spec.id == "agent:t3-cli" && latest.contains("nightly") {
        Some("nightly".to_string())
    } else {
        None
    };
    log("info", tr!("agent.available", spec.name, current, latest));

    vec![UpdateItem {
        id: spec.id.to_string(),
        source: Source::Agent,
        name: spec.name.to_string(),
        current,
        latest,
        tag,
        pkg_id: None,
        icon: Some(agent_icon(spec.icon).to_string()),
    }]
}

/// 更新单个 Agent CLI（非 OpenClaw）。
pub fn update_cli(item: &UpdateItem, log: LogFn, token: &CancelToken) -> bool {
    let Some(spec) = CLI_SPECS.iter().find(|s| s.id == item.id) else {
        log("err", tr!("agent.unknownKind", item.id));
        return false;
    };
    log("info", tr!("agent.updating", spec.name, item.latest));

    let ok = match spec.update {
        UpdateKind::T3 => {
            let channel = if item.latest.contains("nightly")
                || item.tag.as_deref() == Some("nightly")
            {
                "nightly"
            } else {
                "stable"
            };
            log("cmd", tr!("agent.t3Channel", channel));
            run_command("t3", &["update", "--channel", channel, "--yes"], log, token)
        }
        UpdateKind::Codebuddy => {
            let ok = run_command("codebuddy", &["update"], log, token);
            if !ok && !token.is_cancelled() {
                if let Some(pkg) = spec.npm_pkg {
                    log("warn", tr!("agent.builtinFailedFallback", spec.name));
                    npm_install(pkg, log, token)
                } else {
                    false
                }
            } else {
                ok
            }
        }
        UpdateKind::OpenCode => run_command("opencode", &["upgrade"], log, token),
        UpdateKind::Agy => run_command("agy", &["update"], log, token),
        UpdateKind::Npm(pkg) => npm_install(pkg, log, token),
        UpdateKind::BuiltinThenNpm { args, pkg } => {
            if is_npm_managed(spec.cmd) {
                log("info", tr!("agent.npmManaged"));
                npm_install(pkg, log, token)
            } else {
                log(
                    "info",
                    tr!("agent.builtinUpdate", spec.cmd, args.join(" ")),
                );
                let ok = run_command(spec.cmd, args, log, token);
                if !ok && !token.is_cancelled() {
                    log("warn", tr!("agent.builtinFailedFallback", spec.name));
                    npm_install(pkg, log, token)
                } else {
                    ok
                }
            }
        }
    };

    if token.is_cancelled() {
        if ok {
            log("ok", tr!("agent.done", spec.name, item.latest));
        }
        return ok;
    }
    if !ok {
        log("err", tr!("agent.failed", spec.name));
        return false;
    }

    if verify_installed(spec, item, log, token) {
        log("ok", tr!("agent.done", spec.name, item.latest));
        true
    } else {
        false
    }
}

fn command_path(cmd: &str) -> Option<String> {
    let out = run_capture_with_timeout("where", &[cmd], 8, None).ok()?;
    out.lines()
        .map(str::trim)
        .find(|l| !l.is_empty())
        .map(str::to_string)
}

/// PATH 命中 `.cmd/.ps1/.bat` shim 的 CLI 基本是 npm 全局安装，直接 `npm install -g` 最稳。
fn is_npm_managed(cmd: &str) -> bool {
    let Some(path) = command_path(cmd) else {
        return false;
    };
    let lower = path.to_ascii_lowercase();
    lower.ends_with(".cmd") || lower.ends_with(".ps1") || lower.ends_with(".bat")
}

fn run_command(program: &str, args: &[&str], log: LogFn, token: &CancelToken) -> bool {
    let label = format!("{} {}", program, args.join(" "));
    match run_stream_with_timeout(program, args, 300, Some(token), |line| {
        log("cmd", line.to_string())
    }) {
        Ok(0) => true,
        Ok(c) => {
            log("err", tr!("update.exitCode", label, c));
            false
        }
        Err(e) => {
            log("err", tr!("update.errorDetail", label, e));
            false
        }
    }
}

fn npm_install(pkg: &str, log: LogFn, token: &CancelToken) -> bool {
    let spec = format!("{}@latest", pkg);
    if validate_identifier(&spec).is_err() {
        log("err", tr!("update.failed", spec));
        return false;
    }
    let label = format!("npm install -g {}", spec);
    match run_stream_with_timeout(
        "npm",
        &["install", "-g", &spec],
        300,
        Some(token),
        |line| log("cmd", line.to_string()),
    ) {
        Ok(0) => true,
        Ok(c) => {
            log("err", tr!("update.exitCode", label, c));
            false
        }
        Err(e) => {
            log("err", tr!("update.errorDetail", label, e));
            false
        }
    }
}

fn verify_installed(
    spec: &CliSpec,
    item: &UpdateItem,
    log: LogFn,
    token: &CancelToken,
) -> bool {
    let raw = match run_capture_with_timeout(spec.cmd, &["--version"], 15, Some(token)) {
        Ok(o) => o,
        Err(e) => {
            log(
                "warn",
                tr!(
                    "agent.verifyFailed",
                    spec.name,
                    tr!("common.unknown"),
                    item.latest
                ),
            );
            log("cmd", truncate_chars(&e, 160));
            return false;
        }
    };
    let Some(version) = extract_semver(&raw) else {
        log(
            "warn",
            tr!(
                "agent.verifyFailed",
                spec.name,
                tr!("common.unknown"),
                item.latest
            ),
        );
        return false;
    };
    log("cmd", tr!("agent.current", spec.name, version));
    if compare_version(&version, &item.latest) >= 0 {
        true
    } else {
        log(
            "warn",
            tr!("agent.verifyFailed", spec.name, version, item.latest),
        );
        false
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn extracts_plain_semver() {
        assert_eq!(extract_semver("2.1.353 (Claude Code)").as_deref(), Some("2.1.353"));
        assert_eq!(extract_semver("codex-cli 0.179.0").as_deref(), Some("0.179.0"));
        assert_eq!(extract_semver("v1.6.1").as_deref(), Some("1.6.1"));
        assert_eq!(extract_semver("OpenClaw 2026.10.1 (e178c39)").as_deref(), Some("2026.10.1"));
    }

    #[test]
    fn ignores_crashpad_log_before_t3_version() {
        let raw = "[1221/201343.873:ERROR:components\\crashpad\\crashpad_client_win.cc:125] not connected\n\
                   t3 v0.1.12\n";
        assert_eq!(extract_semver(raw).as_deref(), Some("0.1.12"));
    }

    #[test]
    fn keeps_prerelease_suffix() {
        assert_eq!(
            extract_semver("t3 v0.1.18-nightly.20261221.6574").as_deref(),
            Some("0.1.18-nightly.20261221.6574")
        );
    }

    #[test]
    fn rejects_output_without_version() {
        assert_eq!(extract_semver("command not found"), None);
        assert_eq!(extract_semver("1234"), None);
        assert_eq!(extract_semver("build 20261221.42"), None);
    }

    #[test]
    fn detects_t3_desktop_launcher_marker() {
        let desktop = "@echo off\nset \"T3CODE_DESKTOP_CLI_LAUNCHER=1\"\n\"T3 Code.exe\" bin.mjs %*";
        assert!(launcher_is_desktop_managed(desktop));
        let standalone = "@echo off\n\"%USERPROFILE%\\.t3\\runtime\\versions\\0.1.17\\t3.exe\" %*";
        assert!(!launcher_is_desktop_managed(standalone));
    }

    #[test]
    fn major_version_parses_prerelease_and_normal() {
        assert_eq!(major_version("2.6.6"), Some(2));
        assert_eq!(major_version("1.19.6-beta.1"), Some(1));
        assert_eq!(major_version("nightly"), None);
    }

    /// 手动验证在线版本源：`cargo test live_latest_queries -- --ignored --nocapture`
    #[test]
    #[ignore]
    fn live_latest_queries() {
        let token = CancelToken::new();
        println!("t3 stable: {:?}", t3_latest("stable", &token));
        println!("t3 nightly: {:?}", t3_latest("nightly", &token));
        println!("antigravity: {:?}", antigravity_latest(&token));
        println!(
            "claude code latest: {:?}",
            npm_latest_tag("@anthropic-ai/claude-code", "latest", &token)
        );
    }
}