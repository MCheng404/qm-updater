use std::collections::HashMap;

use serde::{Deserialize, Serialize};

use crate::util::now_time;

/// 更新来源
#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "lowercase")]
pub enum Source {
    Npm,
    Winget,
    Pip,
    /// AI Agent 平台（OpenClaw / T3 Code / WorkBuddy / Claude / Antigravity 等）
    Agent,
}

impl Source {
    /// 分组名。key 与前端 i18n 的 `group.*` 一致，文案随当前语言变化 ——
    /// 后端自己产的日志（"跳过 X（未安装）"等）要用它，只切前端语言是不够的。
    pub fn label(&self) -> String {
        let key = match self {
            Source::Npm => "group.npm",
            Source::Winget => "group.winget",
            Source::Pip => "group.pip",
            Source::Agent => "group.agent",
        };
        crate::i18n::tr(key, &[])
    }
}

/// 一条可更新项
#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct UpdateItem {
    /// 全局唯一标识，形如 `npm:openclaw`
    pub id: String,
    pub source: Source,
    pub name: String,
    pub current: String,
    pub latest: String,
    /// npm 的目标 tag（dev / beta / latest）
    pub tag: Option<String>,
    /// winget 的包 Id，安装时用
    pub pkg_id: Option<String>,
    /// 应用图标 PNG data URL，前端 fetch_icons 后填充
    #[serde(skip_serializing_if = "Option::is_none")]
    pub icon: Option<String>,
}

/// 已安装程序的 DisplayIcon 缓存条目
#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct IconEntry {
    pub name: String,
    pub icon: String,
}

/// 通知偏好
/// - mode: native（Windows 系统通知）/ app（应用内独立窗口）
/// - position: top-left / top-center / top-right / bottom-left / bottom-center / bottom-right
/// - duration_ms: 单条 toast 显示时长
/// - opacity: 0~100
/// - max_stack: 同时显示的最大条数
#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct NotifyPrefs {
    pub mode: String,
    pub position: String,
    pub duration_ms: u32,
    pub opacity: u8,
    pub max_stack: u8,
    /// 多条通知的排布：list（列表，默认）/ stacked（卡片叠加）
    #[serde(default = "default_stack")]
    pub stack: String,
}

fn default_stack() -> String {
    "list".into()
}

impl NotifyPrefs {
    /// 规整来自旧版本 / 手改损坏的配置文件：
    /// mode 仅 native|app，position 必须在白名单，数值夹到合法范围，未知 stack 回退 list。
    pub fn sanitized(mut self) -> Self {
        const POSITIONS: &[&str] = &[
            "top-left",
            "top-center",
            "top-right",
            "bottom-left",
            "bottom-center",
            "bottom-right",
        ];
        if self.mode != "app" {
            self.mode = "native".to_string();
        }
        if !POSITIONS.contains(&self.position.as_str()) {
            self.position = "bottom-right".to_string();
        }
        self.duration_ms = self.duration_ms.clamp(1500, 12000);
        self.opacity = self.opacity.clamp(40, 100);
        self.max_stack = self.max_stack.clamp(1, 8);
        if self.stack != "stacked" {
            self.stack = "list".to_string();
        }
        self
    }
}

/// 环境探测结果
#[derive(Debug, Clone, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct EnvStatus {
    pub npm: bool,
    pub winget: bool,
    pub pip: bool,
    /// 各 Agent 平台 CLI 是否在 PATH 上（key: openclaw / t3 / workbuddy / claude / ...）
    pub agents: HashMap<String, bool>,
    pub is_admin: bool,
    /// 当前 PATH 上 `node -v` 的版本（形如 "26.4.0"）；没装则为 None
    pub node_version: Option<String>,
    /// 该版本是否满足 OpenClaw 的要求
    pub node_ok: bool,
}

/// 推送给前端的日志行
#[derive(Debug, Clone, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct LogLine {
    pub level: String,
    pub text: String,
    pub at: String,
}

impl LogLine {
    pub fn new(level: &str, text: impl Into<String>) -> Self {
        Self {
            level: level.to_string(),
            text: text.into(),
            at: now_time(),
        }
    }
}

/// 推送给前端的进度
#[derive(Debug, Clone, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct Progress {
    pub done: usize,
    pub total: usize,
    pub current_id: String,
    pub current_name: String,
    pub status: String,
}

/// 单项执行结果
#[derive(Debug, Clone, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct ItemResult {
    pub id: String,
    pub name: String,
    pub ok: bool,
}

#[cfg(test)]
mod tests {
    use super::*;

    fn sample() -> NotifyPrefs {
        NotifyPrefs {
            mode: "app".into(),
            position: "top-center".into(),
            duration_ms: 4500,
            opacity: 90,
            max_stack: 4,
            stack: "stacked".into(),
        }
    }

    #[test]
    fn sanitize_keeps_valid_prefs_untouched() {
        let p = sample().sanitized();
        assert_eq!(p.mode, "app");
        assert_eq!(p.position, "top-center");
        assert_eq!(p.duration_ms, 4500);
        assert_eq!(p.opacity, 90);
        assert_eq!(p.max_stack, 4);
        assert_eq!(p.stack, "stacked");
    }

    #[test]
    fn sanitize_falls_back_on_invalid_values() {
        let bad = NotifyPrefs {
            mode: "weird".into(),
            position: "middle".into(),
            duration_ms: 10,
            opacity: 250,
            max_stack: 0,
            stack: "carousel".into(),
        }
        .sanitized();
        assert_eq!(bad.mode, "native");
        assert_eq!(bad.position, "bottom-right");
        assert_eq!(bad.duration_ms, 1500);
        assert_eq!(bad.opacity, 100);
        assert_eq!(bad.max_stack, 1);
        assert_eq!(bad.stack, "list");
    }

    #[test]
    fn notify_prefs_deserializes_legacy_without_stack() {
        // 旧版本没有 stack 字段：serde 默认值必须兜底成 list
        let legacy =
            r#"{"mode":"app","position":"top-left","durationMs":6000,"opacity":70,"maxStack":2}"#;
        let p: NotifyPrefs = serde_json::from_str(legacy).expect("旧配置应能反序列化");
        assert_eq!(p.stack, "list");
        assert_eq!(p.position, "top-left");
    }
}
