//! 开机自启动（HKCU\Software\Microsoft\Windows\CurrentVersion\Run）。
//!
//! 与网络/UI 无关的纯逻辑（命令行识别、注册表值构造）抽成纯函数便于单测；
//! 所有 `reg` 子进程统一带 CREATE_NO_WINDOW，避免设置页读取开关时闪黑窗。

use crate::tr;
use std::process::{Command, Stdio};

#[cfg(windows)]
use crate::util::CREATE_NO_WINDOW;
#[cfg(windows)]
use std::os::windows::process::CommandExt;

pub const AUTOSTART_REG_KEY: &str = r"HKCU\Software\Microsoft\Windows\CurrentVersion\Run";
pub const AUTOSTART_REG_VALUE: &str = "QMUpdater";
pub const AUTOSTART_ARG: &str = "--autostart";

/// 构造写入注册表的启动命令：`"<exe路径>" --autostart`
///
/// 用引号包裹路径，避免路径含空格时解析错误；路径中的双引号属于非法字符，直接剔除兜底。
pub fn registry_value(exe_path: &str) -> String {
    let clean = exe_path.replace('"', "");
    format!("\"{}\" {}", clean, AUTOSTART_ARG)
}

/// 从命令行参数判断是否由开机自启动拉起（`--autostart` / `-a`）
pub fn launched_by_autostart_from<I, S>(args: I) -> bool
where
    I: IntoIterator<Item = S>,
    S: AsRef<str>,
{
    args.into_iter()
        .any(|a| matches!(a.as_ref(), "--autostart" | "-a"))
}

pub fn launched_by_autostart() -> bool {
    launched_by_autostart_from(std::env::args())
}

fn reg_command(args: &[&str]) -> Command {
    let mut cmd = Command::new("reg");
    cmd.args(args).stdout(Stdio::null()).stderr(Stdio::null());
    #[cfg(windows)]
    cmd.creation_flags(CREATE_NO_WINDOW);
    cmd
}

/// 查询是否已启用开机自启动
pub fn query_enabled() -> Result<bool, String> {
    let status = reg_command(&["query", AUTOSTART_REG_KEY, "/v", AUTOSTART_REG_VALUE])
        .status()
        .map_err(|e| e.to_string())?;
    Ok(status.success())
}

/// 启用 / 禁用开机自启动（禁用是幂等的：值本来就不存在视为成功）
pub fn set_enabled(enable: bool) -> Result<(), String> {
    if enable {
        let exe = std::env::current_exe().map_err(|e| tr!("lib.exePathFailed", e))?;
        let quoted = registry_value(&exe.to_string_lossy());
        let status = reg_command(&[
            "add",
            AUTOSTART_REG_KEY,
            "/v",
            AUTOSTART_REG_VALUE,
            "/t",
            "REG_SZ",
            "/d",
            &quoted,
            "/f",
        ])
        .status()
        .map_err(|e| e.to_string())?;
        if !status.success() {
            return Err(tr!("lib.regWriteFailed"));
        }
        Ok(())
    } else {
        match reg_command(&["delete", AUTOSTART_REG_KEY, "/v", AUTOSTART_REG_VALUE, "/f"]).status()
        {
            Ok(s) if s.success() => Ok(()),
            // 删除失败时复查：值已不存在（本来就没启用）视为已禁用；仍存在才是真失败
            Ok(_) => {
                if query_enabled().unwrap_or(true) {
                    Err(tr!("lib.regWriteFailed"))
                } else {
                    Ok(())
                }
            }
            Err(e) => Err(e.to_string()),
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn registry_value_quotes_path_with_spaces() {
        assert_eq!(
            registry_value(r"C:\Program Files\QM Updater\qm-updater.exe"),
            "\"C:\\Program Files\\QM Updater\\qm-updater.exe\" --autostart"
        );
    }

    #[test]
    fn registry_value_strips_embedded_quotes() {
        assert_eq!(
            registry_value(r#"C:\bad"path\app.exe"#),
            "\"C:\\badpath\\app.exe\" --autostart"
        );
    }

    #[test]
    fn detects_autostart_argument() {
        assert!(launched_by_autostart_from(["app.exe", "--autostart"]));
        assert!(launched_by_autostart_from(["app.exe", "-a"]));
        assert!(!launched_by_autostart_from(["app.exe", "--settings"]));
        assert!(!launched_by_autostart_from(Vec::<String>::new()));
    }
}
