mod cli;
mod openclaw;

use std::collections::{HashMap, HashSet};
use std::sync::{Arc, Mutex};

use crate::icon::agent_icon;
use crate::model::{Source, UpdateItem};
use crate::sources::winget::{self, WingetUpgrade};
use crate::sources::{LogFn, UpdateSource};
use crate::tr;
use crate::util::{cmd_exists, truncate_chars, validate_identifier, CancelToken};

/// 统一的 AI Agent 平台更新源。
///
/// 覆盖两类安装形态：
/// - 桌面应用 / winget 托管的 CLI：复用同一轮 `winget upgrade` 结果（不重复执行），
///   更新时走 `winget upgrade --id ...`；
/// - 独立 CLI：按各自官方更新方式升级（内置 updater 或 npm 全局安装）。
pub struct AgentSource;

type BufferedLogs = Arc<Mutex<Vec<(String, String)>>>;

fn push_log(buf: &BufferedLogs, level: &str, text: String) {
    if let Ok(mut guard) = buf.lock() {
        guard.push((level.to_string(), text));
    }
}

/// winget 包 ID → Agent 源条目 ID（用于把桌面版 Agent 从 winget 分组接管过来）
pub fn delegated_agent_id(winget_id: &str) -> Option<&'static str> {
    if winget_id.eq_ignore_ascii_case("T3Tools.T3Code") {
        Some("agent:t3-desktop")
    } else if winget_id.eq_ignore_ascii_case("Tencent.WorkBuddy")
        || winget_id.eq_ignore_ascii_case("Tencent.WorkBuddy.Global")
    {
        Some("agent:workbuddy-desktop")
    } else if winget_id.eq_ignore_ascii_case("Anthropic.Claude") {
        Some("agent:claude-desktop")
    } else if winget_id.eq_ignore_ascii_case("Anthropic.ClaudeCode") {
        Some("agent:claude-cli")
    } else if winget_id.eq_ignore_ascii_case("Google.Antigravity") {
        Some("agent:antigravity-desktop")
    } else if winget_id.eq_ignore_ascii_case("Google.AntigravityIDE") {
        Some("agent:antigravity-ide")
    } else if winget_id.eq_ignore_ascii_case("Google.AntigravityCLI") {
        Some("agent:antigravity-cli")
    } else if winget_id.eq_ignore_ascii_case("OpenAI.Codex") {
        Some("agent:codex-cli")
    } else if winget_id.eq_ignore_ascii_case("GitHub.Copilot")
        || winget_id.eq_ignore_ascii_case("GitHub.Copilot.Prerelease")
    {
        Some("agent:copilot-cli")
    } else if winget_id.eq_ignore_ascii_case("Anomaly.OpenCode") {
        Some("agent:opencode-cli")
    } else if winget_id.eq_ignore_ascii_case("Anomaly.OpenCode.Desktop") {
        Some("agent:opencode-desktop")
    } else {
        None
    }
}

pub fn agent_display_name(agent_id: &str) -> &'static str {
    match agent_id {
        "openclaw:self" | "agent:openclaw" => "OpenClaw",
        "agent:t3-desktop" => "T3 Code",
        "agent:t3-cli" => "T3 Code CLI",
        "agent:workbuddy-desktop" => "WorkBuddy",
        "agent:workbuddy-cli" => "WorkBuddy Code",
        "agent:claude-desktop" => "Claude",
        "agent:claude-cli" => "Claude Code",
        "agent:antigravity-desktop" => "Antigravity",
        "agent:antigravity-ide" => "Antigravity IDE",
        "agent:antigravity-cli" => "Antigravity CLI",
        "agent:codex-cli" => "Codex CLI",
        "agent:gemini-cli" => "Gemini CLI",
        "agent:opencode-cli" => "OpenCode",
        "agent:opencode-desktop" => "OpenCode Desktop",
        "agent:qwen-cli" => "Qwen Code",
        "agent:copilot-cli" => "GitHub Copilot CLI",
        _ => "Agent",
    }
}

fn icon_kind(agent_id: &str) -> &'static str {
    match agent_id {
        "openclaw:self" | "agent:openclaw" => "openclaw",
        "agent:t3-desktop" | "agent:t3-cli" => "t3",
        "agent:workbuddy-desktop" | "agent:workbuddy-cli" => "workbuddy",
        "agent:claude-desktop" => "claude",
        "agent:claude-cli" => "claude_code",
        "agent:antigravity-desktop" | "agent:antigravity-ide" | "agent:antigravity-cli" => {
            "antigravity"
        }
        "agent:codex-cli" => "codex",
        "agent:gemini-cli" => "gemini",
        "agent:opencode-cli" | "agent:opencode-desktop" => "opencode",
        "agent:qwen-cli" => "qwen",
        "agent:copilot-cli" => "copilot",
        _ => "agent",
    }
}

const ORDER: &[&str] = &[
    "agent:t3-desktop",
    "agent:t3-cli",
    "agent:workbuddy-desktop",
    "agent:workbuddy-cli",
    "agent:claude-desktop",
    "agent:claude-cli",
    "agent:antigravity-desktop",
    "agent:antigravity-ide",
    "agent:antigravity-cli",
    "agent:opencode-desktop",
    "openclaw:self",
    "agent:openclaw",
    "agent:codex-cli",
    "agent:gemini-cli",
    "agent:opencode-cli",
    "agent:qwen-cli",
    "agent:copilot-cli",
];

fn agent_rank(id: &str) -> usize {
    ORDER
        .iter()
        .position(|candidate| *candidate == id)
        .unwrap_or(ORDER.len())
}

/// 收集各 Agent CLI 的安装状态（EnvStatus.agents）
pub fn detect_agents() -> HashMap<String, bool> {
    let mut map = HashMap::new();
    for (key, cmd) in [
        ("openclaw", "openclaw"),
        ("t3", "t3"),
        ("workbuddy", "codebuddy"),
        ("claude", "claude"),
        ("antigravity", "agy"),
        ("codex", "codex"),
        ("gemini", "gemini"),
        ("opencode", "opencode"),
        ("qwen", "qwen"),
        ("copilot", "copilot"),
    ] {
        map.insert(key.to_string(), cmd_exists(cmd));
    }
    map
}

pub fn handles_npm_pkg(pkg: &str) -> bool {
    cli::handles_npm_pkg(pkg)
}

fn desktop_items(rows: &[WingetUpgrade], log: LogFn) -> Vec<UpdateItem> {
    let mut items = Vec::new();
    for row in rows {
        let Some(agent_id) = delegated_agent_id(&row.id) else {
            continue;
        };
        let name = agent_display_name(agent_id);
        log(
            "info",
            tr!("agent.available", name, row.current, row.latest),
        );
        items.push(UpdateItem {
            id: agent_id.to_string(),
            source: Source::Agent,
            name: name.to_string(),
            current: row.current.clone(),
            latest: row.latest.clone(),
            tag: None,
            pkg_id: Some(row.id.clone()),
            icon: Some(agent_icon(icon_kind(agent_id)).to_string()),
        });
    }
    items
}

impl UpdateSource for AgentSource {
    fn source(&self) -> Source {
        Source::Agent
    }

    fn available(&self) -> bool {
        cmd_exists("winget") || cmd_exists("openclaw") || cli::any_cli_available()
    }

    fn check(&self, log: LogFn, token: &CancelToken) -> Vec<UpdateItem> {
        log("info", tr!("agent.checking"));

        let buffer: BufferedLogs = Arc::new(Mutex::new(Vec::new()));
        let mut handles: Vec<std::thread::JoinHandle<Vec<UpdateItem>>> = Vec::new();
        let desktop_managed_t3 = cli::is_desktop_managed_t3();
        if desktop_managed_t3 && cmd_exists("t3") {
            push_log(
                &buffer,
                "cmd",
                tr!("agent.desktopManagedSkip", agent_display_name("agent:t3-cli")),
            );
        }

        // 1) winget 中的桌面版 Agent / winget 托管的 Agent CLI
        if cmd_exists("winget") {
            let buf = buffer.clone();
            let tok = token.clone();
            handles.push(std::thread::spawn(move || {
                let logger = |level: &str, text: String| push_log(&buf, level, text);
                let log: LogFn = &logger;
                match winget::upgrade_rows(&tok) {
                    Ok(rows) => desktop_items(&rows, log),
                    Err(e) => {
                        if !tok.is_cancelled() {
                            log(
                                "warn",
                                tr!("agent.wingetFailed", truncate_chars(&e, 160)),
                            );
                        }
                        Vec::new()
                    }
                }
            }));
        }

        // 2) OpenClaw（独立 gateway 生命周期）
        if cmd_exists("openclaw") {
            let buf = buffer.clone();
            let tok = token.clone();
            handles.push(std::thread::spawn(move || {
                let logger = |level: &str, text: String| push_log(&buf, level, text);
                let log: LogFn = &logger;
                openclaw::check(log, &tok)
            }));
        }

        // 3) 其余独立 Agent CLI（并行检查，任一慢网络不拖累其它）
        for spec in cli::available_specs(desktop_managed_t3) {
            let buf = buffer.clone();
            let tok = token.clone();
            handles.push(std::thread::spawn(move || {
                let logger = |level: &str, text: String| push_log(&buf, level, text);
                let log: LogFn = &logger;
                cli::check_spec(spec, log, &tok)
            }));
        }

        let mut merged: Vec<UpdateItem> = Vec::new();
        let mut seen: HashSet<String> = HashSet::new();
        let mut has_t3_desktop = false;
        for handle in handles {
            if let Ok(items) = handle.join() {
                for item in items {
                    if seen.insert(item.id.clone()) {
                        if item.id == "agent:t3-desktop" {
                            has_t3_desktop = true;
                        }
                        merged.push(item);
                    }
                }
            }
        }
        // T3 桌面版已接管时，不再单独列出桌面版内嵌的 CLI
        if has_t3_desktop {
            merged.retain(|item| item.id != "agent:t3-cli");
        }

        if let Ok(mut logs) = buffer.lock() {
            for (level, text) in logs.drain(..) {
                log(&level, text);
            }
        }

        merged.sort_by_key(|item| agent_rank(&item.id));
        if merged.is_empty() {
            log("ok", tr!("agent.allLatest"));
        } else {
            log("info", tr!("agent.found", merged.len()));
        }
        merged
    }

    fn update(&self, item: &UpdateItem, log: LogFn, token: &CancelToken) -> bool {
        // 桌面应用 / 由 winget 托管的 Agent CLI
        if let Some(pkg_id) = item.pkg_id.as_deref() {
            if delegated_agent_id(pkg_id).is_some() {
                if validate_identifier(pkg_id).is_err() {
                    log("err", tr!("update.failed", item.name));
                    return false;
                }
                log("info", tr!("update.starting", item.name));
                let ok = winget::execute_upgrade(pkg_id, log, token);
                if ok {
                    log("ok", tr!("update.done", item.name));
                } else {
                    log("err", tr!("update.failed", item.name));
                }
                return ok;
            }
        }

        if item.id == "openclaw:self" || item.id == "agent:openclaw" {
            return openclaw::update(item, log, token);
        }
        if item.id.starts_with("agent:") {
            return cli::update_cli(item, log, token);
        }

        log("err", tr!("agent.unknownKind", item.id));
        false
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn maps_winget_ids_case_insensitively() {
        assert_eq!(
            delegated_agent_id("t3tools.t3code"),
            Some("agent:t3-desktop")
        );
        assert_eq!(
            delegated_agent_id("Anthropic.ClaudeCode"),
            Some("agent:claude-cli")
        );
        assert_eq!(
            delegated_agent_id("Google.AntigravityCLI"),
            Some("agent:antigravity-cli")
        );
        assert_eq!(delegated_agent_id("OpenAI.Codex"), Some("agent:codex-cli"));
        assert_eq!(
            delegated_agent_id("Anomaly.OpenCode.Desktop"),
            Some("agent:opencode-desktop")
        );
        assert_eq!(delegated_agent_id("Some.Other.App"), None);
    }

    #[test]
    fn canonical_names_and_icons_are_stable() {
        assert_eq!(agent_display_name("agent:claude-desktop"), "Claude");
        assert_eq!(agent_display_name("agent:claude-cli"), "Claude Code");
        assert_eq!(agent_display_name("agent:workbuddy-desktop"), "WorkBuddy");
        assert_eq!(agent_display_name("agent:antigravity-cli"), "Antigravity CLI");
        assert!(agent_icon(icon_kind("agent:claude-cli")).starts_with("data:image/svg+xml"));
        assert_ne!(
            agent_icon(icon_kind("agent:claude-desktop")),
            agent_icon(icon_kind("agent:claude-cli"))
        );
    }

    #[test]
    fn t3_items_sort_before_other_agents() {
        assert!(agent_rank("agent:t3-desktop") < agent_rank("openclaw:self"));
        assert!(agent_rank("openclaw:self") < agent_rank("agent:codex-cli"));
    }

    /// 手动运行以在本机验证真实检测结果：`cargo test live_check_agent_source -- --ignored --nocapture`
    #[test]
    #[ignore]
    fn live_check_agent_source() {
        winget::reset_cache();
        let token = CancelToken::new();
        let logger = |level: &str, text: String| println!("[{level}] {text}");
        let items = AgentSource.check(&logger, &token);
        println!("AGENT ITEMS = {items:#?}");
    }
}