use crate::model::{Source, UpdateItem};
use crate::sources::{npm_dist_tags, LogFn, UpdateSource};
use crate::tr;
use crate::util::{
    cmd_exists, compare_version, extract_json_object, par_map, run_capture_status,
    run_stream_with_timeout, truncate_chars, validate_identifier, CancelToken,
};

pub struct NpmSource;

/// 由专用源负责更新的 npm 全局包。
///
/// Agent 平台 CLI（OpenClaw / Claude Code / Codex / Gemini / OpenCode / Qwen 等）
/// 有独立的 `AgentSource`（走各自官方更新方式，OpenClaw 还会正确地停止 / 重装 /
/// 重启 gateway），npm 源再列一次不仅重复，还会走错更新流程。
/// 具体跳过判定见 `agent::handles_npm_pkg`：对应 CLI 不在 PATH 上时仍由 npm 源兜底。
fn delegated_to_agent(name: &str) -> bool {
    crate::sources::agent::handles_npm_pkg(name)
}

impl UpdateSource for NpmSource {
    fn source(&self) -> Source {
        Source::Npm
    }

    fn available(&self) -> bool {
        cmd_exists("npm")
    }

    fn check(&self, log: LogFn, token: &CancelToken) -> Vec<UpdateItem> {
        log("info", tr!("npm.checking"));
        // 克隆一份进 par_map 工作线程：闭包要求 'static 捕获，不能借用外层令牌
        let token = token.clone();

        // ⚠️ 不能用退出码判断成败。`npm outdated -g --json` 在**有可更新项时
        // 就以退出码 1 结束**（npm 用它表示"发现了 outdated"）。实测：
        //   有可更新项        → exit=1，stdout 是合法 JSON
        //   参数非法(EUNKNOWNCONFIG) → exit=1，stdout 是 npm error 文本
        // 两者退出码完全相同，**唯一可靠的判据是能否解析出合法 JSON**。
        //
        // 原先这里只看 stdout、把"解析不出 JSON"一律当成"全部最新"，
        // 会在 registry 离线等真失败时打绿色 OK 谎报；上一轮改成看退出码
        // 之后又走向另一头：正常的更新检查被判成检查失败。
        let (_code, out) =
            match run_capture_status("npm", &["outdated", "-g", "--json"], 45, Some(&token)) {
                Ok(v) => v,
                Err(e) => {
                    log("err", tr!("npm.checkFailed", e));
                    return vec![];
                }
            };

        let json_part = match extract_json_object(&out) {
            Some(s) => s,
            None => {
                // 分不清"没解析出 JSON"与"解析出空对象"就一定会出错：
                // registry 离线 / 依赖树损坏时 stdout 是 npm error 文本，
                // 此时若也报"全部是最新版本"，就是在真失败时给用户一个绿色 OK。
                // 判据：空对象 `{}` 是合法 JSON，能解析 → 才是真的没更新。
                match serde_json::from_str::<serde_json::Value>(out.trim()) {
                    Ok(v) if v.as_object().map(|o| o.is_empty()).unwrap_or(false) => {
                        log("ok", tr!("npm.allLatest"));
                    }
                    _ => {
                        // 摘出第一行可读信息，避免把整段 JSON/错误堆栈塞进日志
                        let detail = truncate_chars(
                            out.lines()
                                .map(str::trim)
                                .find(|l| !l.is_empty() && *l != "{")
                                .unwrap_or("unknown error"),
                            120,
                        );
                        log("err", tr!("npm.parseFailed", detail));
                    }
                }
                return vec![];
            }
        };

        let value: serde_json::Value = match serde_json::from_str(json_part) {
            Ok(v) => v,
            Err(e) => {
                log("err", tr!("npm.parseFailed", e));
                return vec![];
            }
        };

        let obj = match value.as_object() {
            Some(o) if !o.is_empty() => o,
            _ => {
                log("ok", tr!("npm.allLatest"));
                return vec![];
            }
        };

        // 先收集待查包，再并行探测 dev/beta tag
        // （每个包 2 次 npm view 网络调用，串行会非常慢）
        let metas: Vec<(String, String, String)> = obj
            .iter()
            .map(|(name, info)| {
                let current = info
                    .get("current")
                    .and_then(|v| v.as_str())
                    .unwrap_or("?")
                    .to_string();
                let latest = info
                    .get("latest")
                    .and_then(|v| v.as_str())
                    .unwrap_or("?")
                    .to_string();
                (name.clone(), current, latest)
            })
            .collect();

        // 提速：每个包只发一次 npm view（拿全部 dist-tag），
        // 原来是 dev / beta 各发一次 —— N 个包的 npm 进程数从 2N 降到 N。
        let resolved = par_map(metas, 12, move |(name, current, latest)| {
            let mut tag = "latest".to_string();
            let mut target = latest.clone();

            let tags = npm_dist_tags(name, &token);
            if let Some(dev) = tags.iter().find(|(t, _)| t == "dev").map(|(_, v)| v) {
                if compare_version(dev, &target) > 0 {
                    tag = "dev".to_string();
                    target = dev.clone();
                }
            }
            if let Some(beta) = tags.iter().find(|(t, _)| t == "beta").map(|(_, v)| v) {
                if compare_version(beta, &target) > 0 {
                    tag = "beta".to_string();
                    target = beta.clone();
                }
            }

            (name.clone(), current.clone(), tag, target)
        });

        let mut items = Vec::new();
        for (name, current, tag, target) in resolved {
            // 交给专用源（Agent 平台）处理的包不在这里重复列出
            if delegated_to_agent(&name) {
                log("cmd", tr!("npm.skipDelegated", name));
                continue;
            }

            // `npm outdated` 偶尔会误报：当 registry 的 latest dist-tag 低于已装
            // 版本时（例如已装 openclaw 2026.9.4，而 registry 的 latest 还停在
            // 2026.6.35），npm 仍会把它列为"可更新"。再叠加 beta/dev tag 探测后，
            // 解析出的目标版本可能恰好等于、甚至低于当前版本 —— 这类条目必须丢掉，
            // 否则列表里会出现「2026.9.4 → 2026.9.4」这种没有意义的"更新"。
            if current.chars().any(|c| c.is_ascii_digit())
                && compare_version(&target, &current) <= 0
            {
                log("cmd", tr!("npm.skipNotNewer", name, target, current));
                continue;
            }

            items.push(UpdateItem {
                id: format!("npm:{}", name),
                source: Source::Npm,
                name,
                current,
                latest: target,
                tag: Some(tag),
                pkg_id: None,
                icon: None,
            });
        }

        if items.is_empty() {
            log("ok", tr!("npm.allLatest"));
        } else {
            log("info", tr!("npm.found", items.len()));
        }

        items
    }

    fn update(&self, item: &UpdateItem, log: LogFn, token: &CancelToken) -> bool {
        // 包名 / tag 必须通过白名单校验：拒绝 shell 元字符，避免拼出第二条命令
        if validate_identifier(&item.name).is_err() {
            log("err", tr!("update.failed", item.name));
            return false;
        }
        let tag = item.tag.clone().unwrap_or_else(|| "latest".to_string());
        if validate_identifier(&tag).is_err() {
            log("err", tr!("update.failed", item.name));
            return false;
        }
        let label = format!("{}@{}", item.name, tag);
        log("info", tr!("update.starting", label));

        // 输出同时收集下来，失败时用来判断根因
        // （npm 自身依赖树损坏时只会打印 Cannot find module）
        let mut captured: Vec<String> = Vec::new();
        let mut result = npm_install(&label, log, &mut captured, token);

        // 非 latest tag 装不上时，回退到正式版
        if result.is_err() && tag != "latest" {
            if let Err(e) = &result {
                log("warn", tr!("npm.fallback", tag));
                log("warn", e.clone());
            }
            captured.clear();
            result = npm_install(&format!("{}@latest", item.name), log, &mut captured, token);
            if result.is_ok() {
                log("ok", tr!("npm.fallbackDone", item.name));
                return true;
            }
        }

        if let Err(e) = &result {
            log("err", e.clone());
            // 更新 npm 自身是特殊情况：正在运行的 npm 一边执行 install、
            // 一边替换自己所在的 node_modules 树，reify 阶段很容易失败。
            // 改用 `npx npm@x` 拉起的"外部 npm"来装即可绕开（实测有效）。
            if item.name == "npm" {
                let spec = if item.latest.is_empty() || item.latest == "?" {
                    "latest".to_string()
                } else {
                    item.latest.clone()
                };
                if validate_identifier(&spec).is_err() {
                    log("err", tr!("update.failed", item.name));
                    return false;
                }
                log("warn", tr!("npm.retryTemp", spec));
                captured.clear();
                let code = run_stream_with_timeout(
                    "npx",
                    &["--yes", &format!("npm@{}", spec), "install", "-g", &label],
                    120,
                    Some(token),
                    |line| {
                        captured.push(line.to_string());
                        log("cmd", line.to_string());
                    },
                );
                if matches!(code, Ok(0)) {
                    log("ok", tr!("npm.doneViaTemp", label));
                    return true;
                }
                match &code {
                    Ok(c) => log("err", tr!("update.exitCode", "npx npm", c)),
                    Err(e) => log("err", tr!("update.errorDetail", "npx npm", e)),
                }
            }

            // 出现模块缺失 → 基本可以断定是 npm 自身依赖树残缺
            if captured
                .iter()
                .any(|l| l.contains("MODULE_NOT_FOUND") || l.contains("Cannot find module"))
            {
                log("warn", tr!("npm.brokenTree"));
                log("warn", tr!("npm.brokenTreeFix"));
            }

            log("err", tr!("update.failed", item.name));
            return false;
        }

        log("ok", tr!("update.done", label));
        true
    }
}

/// 执行一次 npm 全局安装。输出既写入日志，也收集到 `captured` 供失败诊断。
/// 返回 `Ok(())` 成功，否则带上退出码 / 失败原因，供上层写入明确日志。
fn npm_install(
    label: &str,
    log: LogFn,
    captured: &mut Vec<String>,
    token: &CancelToken,
) -> Result<(), String> {
    match run_stream_with_timeout("npm", &["install", "-g", label], 120, Some(token), |line| {
        captured.push(line.to_string());
        log("cmd", line.to_string());
    }) {
        Ok(0) => Ok(()),
        Ok(c) => Err(tr!(
            "update.exitCode",
            format!("npm install -g {}", label),
            c
        )),
        Err(e) => Err(tr!(
            "update.errorDetail",
            format!("npm install -g {}", label),
            e
        )),
    }
}
