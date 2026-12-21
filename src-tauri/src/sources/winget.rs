use std::sync::{Mutex, OnceLock};

use crate::model::{Source, UpdateItem};
use crate::sources::agent;
use crate::sources::{LogFn, UpdateSource};
use crate::tr;
use crate::util::{
    cmd_exists, extract_json_array, run_capture_status, run_stream_with_timeout,
    validate_identifier, CancelToken,
};

/// 单条 winget 升级记录（与展示层解耦，供 winget 源与 Agent 源共享）
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct WingetUpgrade {
    pub name: String,
    pub id: String,
    pub current: String,
    pub latest: String,
}

#[derive(Clone)]
enum CachedOutcome {
    Ok(Vec<WingetUpgrade>),
    Err(String),
}

static CACHE: OnceLock<Mutex<Option<CachedOutcome>>> = OnceLock::new();

fn cache() -> &'static Mutex<Option<CachedOutcome>> {
    CACHE.get_or_init(|| Mutex::new(None))
}

/// 新一轮检查开始前清空共享缓存，避免沿用上一轮的 winget 结果。
pub fn reset_cache() {
    match cache().lock() {
        Ok(mut guard) => *guard = None,
        Err(e) => *e.into_inner() = None,
    }
}

/// 执行一次 `winget upgrade` 并解析结果；同一轮检查内 winget 源与 Agent 源共用结果，
/// 避免两个源各跑一次（winget 联网查询通常是最慢的一步）。
///
/// 注意：网络请求期间一直持有缓存锁，另一个源会等待同一次结果；
/// 本轮结果（含取消/超时）会被缓存，下一轮检查用 `reset_cache()` 清空。
pub fn upgrade_rows(token: &CancelToken) -> Result<Vec<WingetUpgrade>, String> {
    let mut guard = match cache().lock() {
        Ok(g) => g,
        Err(e) => e.into_inner(),
    };
    if let Some(cached) = guard.as_ref() {
        return match cached {
            CachedOutcome::Ok(rows) => Ok(rows.clone()),
            CachedOutcome::Err(e) => Err(e.clone()),
        };
    }

    let result = fetch_upgrade_rows(token);
    // 取消/超时也缓存本轮结果：另一个等待中的源不必再拉起一次同样慢的 winget；
    // 下一轮检查开始前 reset_cache() 会清空。
    *guard = Some(match &result {
        Ok(rows) => CachedOutcome::Ok(rows.clone()),
        Err(e) => CachedOutcome::Err(e.clone()),
    });
    result
}

fn fetch_upgrade_rows(token: &CancelToken) -> Result<Vec<WingetUpgrade>, String> {
    // winget 1.30 的 upgrade 子命令不支持 --output json，
    // 传了只会输出帮助文本。这里只传通用参数，解析走表格。
    // 超时 80 秒：winget upgrade 要联网查 winget 源 + msstore 源并下载清单。
    // 略小于源级 90 秒超时，确保异常时能正常落错误日志并让同源的其它 Agent 检查结果返回，
    // 而不是整个源线程被强杀。
    // 退出码必须参与判定：源协议未接受 / 源不可用时非 0 退出，stdout 不是合法表格。
    let (code, out) = run_capture_status(
        "winget",
        &[
            "upgrade",
            "--accept-source-agreements",
            "--disable-interactivity",
        ],
        80,
        Some(token),
    )?;
    if code != 0 {
        let detail = out
            .trim()
            .lines()
            .map(str::trim)
            .find(|l| !l.is_empty())
            .unwrap_or("")
            .to_string();
        return Err(if detail.is_empty() {
            code.to_string()
        } else {
            detail
        });
    }

    // 优先走 JSON（未来版本若支持则更精确）
    if let Some(rows) = try_json(&out) {
        return Ok(rows);
    }
    if let Some(rows) = parse_table(&out) {
        return Ok(rows);
    }
    if looks_like_usage_help(&out) {
        return Err(tr!("winget.badArgs"));
    }
    Ok(Vec::new())
}

/// 把一条 winget 升级记录转成列表项（winget 源默认行为）
fn into_update_item(row: WingetUpgrade) -> UpdateItem {
    UpdateItem {
        id: format!("winget:{}", row.id),
        source: Source::Winget,
        name: row.name,
        current: row.current,
        latest: row.latest,
        tag: None,
        pkg_id: Some(row.id),
        icon: None,
    }
}

pub struct WingetSource;

impl UpdateSource for WingetSource {
    fn source(&self) -> Source {
        Source::Winget
    }

    fn available(&self) -> bool {
        cmd_exists("winget")
    }

    fn check(&self, log: LogFn, token: &CancelToken) -> Vec<UpdateItem> {
        log("info", tr!("winget.checking"));

        let rows = match upgrade_rows(token) {
            Ok(rows) => rows,
            Err(e) => {
                log("err", tr!("winget.checkFailed", e));
                return vec![];
            }
        };

        let mut items = Vec::new();
        for row in rows {
            // 由 Agent 平台源接管的应用不再在 winget 分组重复出现
            if let Some(agent_id) = agent::delegated_agent_id(&row.id) {
                log(
                    "cmd",
                    tr!(
                        "winget.skipDelegated",
                        agent::agent_display_name(agent_id),
                        row.id
                    ),
                );
                continue;
            }
            items.push(into_update_item(row));
        }

        if items.is_empty() {
            log("ok", tr!("winget.allLatest"));
        } else {
            log("info", tr!("winget.found", items.len()));
        }

        items
    }

    fn update(&self, item: &UpdateItem, log: LogFn, token: &CancelToken) -> bool {
        let id = item.pkg_id.clone().unwrap_or_else(|| item.name.clone());
        // 包 ID 必须通过白名单校验：拒绝 shell 元字符，避免拼出第二条命令
        if validate_identifier(&id).is_err() {
            log("err", tr!("update.failed", item.name));
            return false;
        }
        log("info", tr!("update.starting", item.name));

        let ok = execute_upgrade(&id, log, token);
        if ok {
            log("ok", tr!("update.done", item.name));
        } else {
            log("err", tr!("update.failed", item.name));
        }
        ok
    }
}

/// 通过 winget 静默升级指定包 ID。只负责执行并记录命令输出，
/// 成功/失败汇总文案由调用方决定（winget 源与 Agent 平台源共用）。
pub fn execute_upgrade(id: &str, log: LogFn, token: &CancelToken) -> bool {
    if validate_identifier(id).is_err() {
        log("err", tr!("update.failed", id));
        return false;
    }

    let code = run_stream_with_timeout(
        "winget",
        &[
            "upgrade",
            "--id",
            id,
            "--silent",
            "--accept-package-agreements",
            "--accept-source-agreements",
            "--disable-interactivity",
        ],
        120,
        Some(token),
        |line| log("cmd", line.to_string()),
    );

    match code {
        Ok(0) => true,
        Ok(c) => {
            log(
                "err",
                tr!("update.exitCode", format!("winget upgrade --id {}", id), c),
            );
            false
        }
        Err(e) => {
            log(
                "err",
                tr!(
                    "update.errorDetail",
                    format!("winget upgrade --id {}", id),
                    e
                ),
            );
            false
        }
    }
}

/* ============ JSON 路径（未来版本可用） ============ */
fn try_json(out: &str) -> Option<Vec<WingetUpgrade>> {
    let arr = extract_json_array(out)?;
    let value: serde_json::Value = serde_json::from_str(arr).ok()?;
    let list = value.as_array()?;

    let mut rows = Vec::new();
    for entry in list {
        let Some(name) = entry.get("Name").and_then(|v| v.as_str()) else {
            continue;
        };
        let Some(id) = entry.get("Id").and_then(|v| v.as_str()) else {
            continue;
        };
        let Some(current) = entry.get("Version").and_then(|v| v.as_str()) else {
            continue;
        };
        let Some(latest) = entry.get("AvailableVersion").and_then(|v| v.as_str()) else {
            continue;
        };
        rows.push(WingetUpgrade {
            name: name.to_string(),
            id: id.to_string(),
            current: current.to_string(),
            latest: latest.to_string(),
        });
    }
    Some(rows)
}

/* ============ 表格路径（当前版本） ============ */
fn parse_table(out: &str) -> Option<Vec<WingetUpgrade>> {
    let lines: Vec<&str> = out.lines().collect();

    // 找到表头下方的分隔线（一长串 - ）
    let mut body_start = usize::MAX;
    for (i, line) in lines.iter().enumerate() {
        let t = line.trim();
        if t.len() >= 10 && t.contains('-') && t.chars().all(|c| c == '-' || c == ' ') {
            body_start = i + 1;
            break;
        }
    }

    if body_start == usize::MAX {
        return None;
    }

    let mut rows = Vec::new();
    for raw in lines.iter().skip(body_start) {
        if let Some(row) = parse_row(raw) {
            rows.push(row);
        }
    }
    Some(rows)
}

/// 判断输出是不是 winget 的帮助/用法文本（即"当前版本的 winget 不认这些参数"）。
///
/// ⚠️ **不能只认中文提示**：原先写死 `contains("无法识别") || contains("使用情况")`，
/// 在英文或其它语言的系统上这两个词永远不会出现 → 会误判成"全部是最新版本"，
/// 等于对用户撒谎。所以这里分成两道：
///  1) 多语言关键词，覆盖最常见的几种；
///  2) 与语言无关的结构特征 —— 帮助文本里一定有以 `-` 开头的选项行（如 `  -v,--version`）。
///
/// 第 2 条是真正的兜底：换任何语言都成立。
fn looks_like_usage_help(out: &str) -> bool {
    const MARKERS: &[&str] = &[
        "无法识别",
        "使用情况", // 简体中文
        "無法辨識",
        "使用方式", // 繁體中文
        "Usage",
        "usage:", // 英文
        "Неизвестн",
        "Использование", // 俄文
        "認識され",
        "使用法", // 日文
    ];
    if MARKERS.iter().any(|m| out.contains(m)) {
        return true;
    }

    out.lines().any(|line| {
        let t = line.trim_start();
        // 以 - 开头，且不是表格分隔线（一整行都是 -）
        t.starts_with('-') && !t.chars().all(|c| c == '-' || c == ' ')
    })
}

/// 解析单行表格记录。
///
/// 不依赖列对齐：从行尾往回取固定几列。名称本身含空格，且列被压缩时
/// 名称与 ID 之间可能只剩一个空格，按列切会整体错位，倒序取 token 则不受影响。
fn parse_row(line: &str) -> Option<WingetUpgrade> {
    let line = line.trim();
    if line.is_empty() {
        return None;
    }

    let tokens: Vec<&str> = line.split_whitespace().collect();
    let n = tokens.len();
    if n < 4 {
        return None;
    }

    // 末列可能是"源"（winget / msstore）
    let has_source = matches!(tokens[n - 1], "winget" | "msstore" | "store" | "local");

    let (id, current, latest, name_end) = if has_source {
        if n < 5 {
            return None;
        }
        (tokens[n - 4], tokens[n - 3], tokens[n - 2], n - 4)
    } else {
        (tokens[n - 3], tokens[n - 2], tokens[n - 1], n - 3)
    };

    if name_end == 0 {
        return None;
    }
    // 过滤总结行等噪声：ID 必须带 . 或 _ 分隔符
    if !id.contains('.') && !id.contains('_') {
        return None;
    }

    Some(WingetUpgrade {
        name: tokens[..name_end].join(" "),
        id: id.to_string(),
        current: current.to_string(),
        latest: latest.to_string(),
    })
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn detects_usage_help_regardless_of_locale() {
        // 英文系统的"参数不认识"输出 —— 老实现只认中文，这里必须也认出来
        let en = "Unrecognized command\n\
                  Usage: winget [<command>]\n  \
                  -v,--version  Show the version";
        assert!(looks_like_usage_help(en), "英文用法文本没被识别");

        let zh = "无法识别输入。\n使用情况: winget [<命令>]";
        assert!(looks_like_usage_help(zh), "中文用法文本没被识别");

        // 正常表格输出不能被误判（分隔线是"整行都是 -"，要排除掉）
        let table = "名称  ID  版本  可用  源\n\
                     ---------------------------------\n\
                     Foo  Bar.Baz  1.0  2.0  winget";
        assert!(!looks_like_usage_help(table), "正常表格被误判成用法文本");

        // "没有可用升级"也不能被误判
        let none = "No installed package found matching input criteria.";
        assert!(!looks_like_usage_help(none), "无升级提示被误判成用法文本");
    }

    #[test]
    fn parses_normal_row() {
        let row = "64Gram Desktop          64Gram.64Gram      1.2.5     1.2.8    winget";
        let item = parse_row(row).expect("应解析出条目");
        assert_eq!(item.name, "64Gram Desktop");
        assert_eq!(item.id, "64Gram.64Gram");
        assert_eq!(item.current, "1.2.5");
        assert_eq!(item.latest, "1.2.8");
    }

    #[test]
    fn parses_compressed_row_single_space_before_id() {
        // 名称过长导致列被压缩：名称与 ID 之间只剩一个空格
        let row = "Microsoft Windows Desktop Runtime - 8.0.19 (x64) Microsoft.DotNet.DesktopRuntime.8   8.0.19   8.0.31   winget";
        let item = parse_row(row).expect("应解析出条目");
        assert_eq!(
            item.name,
            "Microsoft Windows Desktop Runtime - 8.0.19 (x64)"
        );
        assert_eq!(item.id, "Microsoft.DotNet.DesktopRuntime.8");
        assert_eq!(item.current, "8.0.19");
        assert_eq!(item.latest, "8.0.31");
    }

    #[test]
    fn parses_name_with_comma_and_parentheses() {
        let row = "Azul Zulu JDK 17.68.17 (17.0.20), 64-bit   Azul.Zulu.17.JDK   17.68.17   17.68.203   winget";
        let item = parse_row(row).expect("应解析出条目");
        assert_eq!(item.name, "Azul Zulu JDK 17.68.17 (17.0.20), 64-bit");
        assert_eq!(item.id, "Azul.Zulu.17.JDK");
    }

    #[test]
    fn rejects_summary_line() {
        assert!(parse_row("已找到 23 个可用升级。").is_none());
        assert!(parse_row("").is_none());
    }

    #[test]
    fn parse_table_returns_none_without_divider() {
        assert!(parse_table("No installed package found matching input criteria.").is_none());
        let table = "名称 ID 版本 可用 源\n---\nFoo Bar.Baz 1.0 2.0 winget";
        // 分隔线不足 10 个字符时不会误识别
        assert!(parse_table(table).is_none());
    }
}