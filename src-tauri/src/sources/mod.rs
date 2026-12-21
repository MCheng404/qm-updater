pub mod agent;
pub mod npm;
pub mod pip;
pub mod winget;

use crate::model::{Source, UpdateItem};
use crate::util::{extract_json_object, run_capture_with_timeout, CancelToken};

/// 日志回调：level 取 info / ok / warn / err / cmd
pub type LogFn<'a> = &'a dyn Fn(&str, String);

pub trait UpdateSource {
    fn source(&self) -> Source;

    /// 该源在当前机器是否可用
    fn available(&self) -> bool;

    /// 探测可更新项；`token` 用于外部取消时终止子进程。
    fn check(&self, log: LogFn, token: &CancelToken) -> Vec<UpdateItem>;

    /// 执行单个更新，返回是否成功；`token` 用于外部取消时终止子进程。
    fn update(&self, item: &UpdateItem, log: LogFn, token: &CancelToken) -> bool;
}

/// 全部已知更新源（检查时并行调度）
pub fn all_sources() -> Vec<Box<dyn UpdateSource + Send>> {
    vec![
        Box::new(agent::AgentSource),
        Box::new(winget::WingetSource),
        Box::new(npm::NpmSource),
        Box::new(pip::PipSource),
    ]
}

/// 新一轮检查开始前清空跨源共享缓存（当前为 winget 升级列表）
pub fn reset_check_cache() {
    winget::reset_cache();
}

/// 按来源类型分发到唯一负责的源实现（更新时用）
pub fn source_for(source: Source) -> Box<dyn UpdateSource + Send> {
    match source {
        Source::Winget => Box::new(winget::WingetSource),
        Source::Npm => Box::new(npm::NpmSource),
        Source::Pip => Box::new(pip::PipSource),
        Source::Agent => Box::new(agent::AgentSource),
    }
}

/// 一次调用拿到 npm 包的全部 dist-tag（形如 `{"latest":"1.2.3","beta":"1.3.0-beta.1"}`）。
///
/// 相比"每个 tag 一次 npm view"，N 个包的 npm 进程数从 2N 降到 N。
/// 超时用 12 秒（默认 30），网络慢时也不至于拖住整个检查。
/// 取不到时返回空表，调用方按"没有额外 tag"处理。
pub fn npm_dist_tags(pkg: &str, token: &CancelToken) -> Vec<(String, String)> {
    let out = match run_capture_with_timeout(
        "npm",
        &["view", pkg, "dist-tags", "--json"],
        12,
        Some(token),
    ) {
        Ok(o) => o,
        Err(_) => return Vec::new(),
    };
    let json = match extract_json_object(&out) {
        Some(s) => s,
        None => return Vec::new(),
    };
    let Ok(value) = serde_json::from_str::<serde_json::Value>(json) else {
        return Vec::new();
    };
    let Some(obj) = value.as_object() else {
        return Vec::new();
    };

    let mut tags: Vec<(String, String)> = Vec::new();
    for (k, v) in obj {
        // 只收形如版本号的字符串，避免把 npm 的报错文本当成版本
        if let Some(s) = v.as_str() {
            if s.chars().next().map(|c| c.is_ascii_digit()) == Some(true) {
                tags.push((k.clone(), s.to_string()));
            }
        }
    }
    tags
}
