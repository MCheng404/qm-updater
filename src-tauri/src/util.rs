use crate::tr;
use std::cmp::Ordering;
use std::io::{BufRead, BufReader};
use std::path::PathBuf;
use std::process::{Command, Stdio};
use std::sync::atomic::{AtomicBool, Ordering as AtomicOrdering};
use std::sync::{mpsc, Arc, RwLock};
use std::time::Duration;

#[cfg(windows)]
use std::os::windows::process::CommandExt;

#[cfg(windows)]
pub const CREATE_NO_WINDOW: u32 = 0x0800_0000;

/// 子进程取消令牌：可跨线程克隆共享，用于在命令取消 / 窗口关闭时
/// 通知正在等待子进程的 runner 提前退出并 kill 子进程，避免僵尸 / 孤儿进程。
#[derive(Clone, Default)]
pub struct CancelToken {
    inner: Arc<AtomicBool>,
    /// 父级令牌：取消父级（全局任务取消）会级联取消本令牌；
    /// 取消本令牌不会影响父级或兄弟令牌（用于单个源超时隔离）。
    parent: Option<Arc<AtomicBool>>,
}

impl CancelToken {
    pub fn new() -> Self {
        Self {
            inner: Arc::new(AtomicBool::new(false)),
            parent: None,
        }
    }

    /// 创建子令牌：继承父级取消状态，但自身取消不会波及父级。
    pub fn child(&self) -> Self {
        Self {
            inner: Arc::new(AtomicBool::new(false)),
            parent: Some(self.inner.clone()),
        }
    }

    /// 触发取消：所有持有该令牌克隆的 runner 都会观察到。
    pub fn cancel(&self) {
        self.inner.store(true, AtomicOrdering::SeqCst);
    }

    pub fn is_cancelled(&self) -> bool {
        self.inner.load(AtomicOrdering::SeqCst)
            || self
                .parent
                .as_ref()
                .is_some_and(|p| p.load(AtomicOrdering::SeqCst))
    }

    /// 复位取消：新一轮检查 / 更新开始前调用，避免上一次取消状态残留，
    /// 导致后续任务一启动就被判定为已取消。
    pub fn reset(&self) {
        self.inner.store(false, AtomicOrdering::SeqCst);
        if let Some(parent) = &self.parent {
            parent.store(false, AtomicOrdering::SeqCst);
        }
    }
}

/// 包名 / 包 ID 等外部标识符的合法字符集。
///
/// 允许：字母数字、`.`、`_`、`-`、`@`、`/`、`[`、`]`（pip extras）、`+`、`:`。
/// 拒绝：shell 元字符（`& | ; < > ( ) $`）、引号、反引号、换行 / 回车、空白、
/// 花括号、感叹号、波浪号、脱字符、反斜杠等。
///
/// 这些标识符最终会进入 `cmd /C` 命令行；白名单把注入面压到纯标识符号集合内，
/// 即便上游 registry / 注册表数据被污染，也拼不出第二条命令。
pub fn validate_identifier(name: &str) -> Result<(), String> {
    let trimmed = name.trim();
    if trimmed.is_empty() {
        return Err("empty identifier".to_string());
    }
    for c in name.chars() {
        // 控制字符（含 \r \n）、空白一律拒绝：trim 会剥掉首尾空白，
        // 不能靠 trim 后再校验，否则尾部换行 / 回车会被漏判。
        if c.is_control() || c.is_whitespace() {
            return Err(format!("illegal character in identifier: {:?}", c));
        }
        let allowed = c.is_ascii_alphanumeric()
            || matches!(c, '.' | '_' | '-' | '@' | '/' | '[' | ']' | '+' | ':');
        if !allowed {
            return Err(format!("illegal character in identifier: {:?}", c));
        }
    }
    Ok(())
}

/// 按字符数截断字符串（用于日志 / 状态提示，避免整段错误堆栈刷屏）。
pub fn truncate_chars(s: &str, max: usize) -> String {
    let mut count = 0;
    for (i, c) in s.char_indices() {
        count += 1;
        if count > max {
            return format!("{}…", &s[..i]);
        }
        let _ = c;
    }
    s.to_string()
}

/// is_admin 结果缓存：应用运行期间管理员状态不会变化，
/// 避免每次 OpenClaw 更新都启动 `net session` 子进程。
static ADMIN_CACHE: RwLock<Option<bool>> = RwLock::new(None);

/// 子进程输出解码：优先 UTF-8，失败回退 GBK（Windows 中文环境常见）
pub fn decode(bytes: &[u8]) -> String {
    match std::str::from_utf8(bytes) {
        Ok(s) => s.to_string(),
        Err(_) => {
            let (cow, _, _) = encoding_rs::GBK.decode(bytes);
            cow.into_owned()
        }
    }
}

/// 构造子进程。Windows 下统一走 cmd /C，兼容 npm.cmd / pip.exe / winget.exe 等。
fn base_command(program: &str, args: &[&str]) -> Command {
    let mut cmd = Command::new("cmd");
    cmd.arg("/D").arg("/C").arg(program);
    for a in args {
        cmd.arg(a);
    }
    // 让 Python 系工具输出 UTF-8
    cmd.env("PYTHONIOENCODING", "utf-8");
    cmd.env("PYTHONUTF8", "1");

    #[cfg(windows)]
    cmd.creation_flags(CREATE_NO_WINDOW);

    cmd
}

/// 终止子进程（含其子进程树）并回收。
///
/// Windows 上 `Command` 只直接持有 cmd 这一层；cmd 拉起的 npm / node 等孙进程
/// 不会随 cmd 一起退出。这里用 `taskkill /T /F` 沿进程树向下终止，再 `wait` 回收，
/// 避免超时 / 取消后留下孤儿进程继续跑。非 Windows 回退到直接 kill。
#[cfg(windows)]
fn kill_child_tree(child: &mut std::process::Child) {
    let pid = child.id();
    let _ = Command::new("taskkill")
        .args(["/PID", &pid.to_string(), "/T", "/F"])
        .creation_flags(CREATE_NO_WINDOW)
        .output();
    let _ = child.wait();
}

#[cfg(not(windows))]
fn kill_child_tree(child: &mut std::process::Child) {
    let _ = child.kill();
    let _ = child.wait();
}

/// 同上，但**把退出码一并带回**：返回 `(退出码, 输出)`。
///
/// 为什么需要它：原 `run_capture*` 只看 stdout，退出码彻底丢失。
/// 于是在三个更新源里，"命令跑起来了但失败了"（registry 离线、依赖树损坏、
/// winget 源不可用）与"确实没有可更新项"变成同一件事 ——
/// 解析不出 JSON → 返回空列表 → 打一条**绿色 OK** 的"全部是最新版本"。
/// 那个"命令失败"的分支只在 spawn 失败/超时时才走得到。
///
/// 退出码非 0 时 stdout 往往是要害信息，所以两种情况都把输出带回去。
pub fn run_capture_status(
    program: &str,
    args: &[&str],
    timeout_secs: u64,
    token: Option<&CancelToken>,
) -> Result<(i32, String), String> {
    let out = run_capture_raw(program, args, timeout_secs, token)?;
    Ok((out.0, out.1))
}

/// 带超时的同步执行并捕获 stdout（失败时回退 stderr，两路合并）
pub fn run_capture_with_timeout(
    program: &str,
    args: &[&str],
    timeout_secs: u64,
    token: Option<&CancelToken>,
) -> Result<String, String> {
    run_capture_status(program, args, timeout_secs, token).map(|(_, text)| text)
}

/// `run_capture_status` 的实现：返回 `(退出码, 输出文本)`。
///
/// 直接复用 `run_stream_with_timeout`：它已经处理了「总超时检查在循环最外层、
/// 超时后 kill 子进程、退出后排空剩余输出」这三件事。原实现是 `Command::output()`
/// 加 `recv_timeout` —— 超时返回后 spawn 的线程还挂在 `output()` 上等子进程，
/// 子进程无人接管、继续跑到自然结束（孤儿进程），只读查询尚可容忍，
/// 一旦将来用于更新类命令就会在超时后继续产生副作用。
fn run_capture_raw(
    program: &str,
    args: &[&str],
    timeout_secs: u64,
    token: Option<&CancelToken>,
) -> Result<(i32, String), String> {
    let mut lines: Vec<String> = Vec::new();
    let code = run_stream_with_timeout(program, args, timeout_secs, token, |line| {
        lines.push(line.to_string());
    })?;
    Ok((code, lines.join("\n")))
}

/// 流式执行，逐行回调；返回进程退出码。默认 120 秒超时。
#[allow(dead_code)]
pub fn run_stream<F: FnMut(&str)>(program: &str, args: &[&str], on_line: F) -> Result<i32, String> {
    run_stream_with_timeout(program, args, 120, None, on_line)
}

/// 带超时的流式执行，逐行回调；返回进程退出码。
///
/// 优化：用 250ms 轮询替代 100ms，减少 CPU 唤醒次数；
/// 有输出时立即处理（recv_timeout 返回 Ok），无输出时才轮询检查子进程。
///
/// `token` 为可选取消令牌：触发后立即 kill 子进程并回收，返回取消错误。
pub fn run_stream_with_timeout<F: FnMut(&str)>(
    program: &str,
    args: &[&str],
    timeout_secs: u64,
    token: Option<&CancelToken>,
    mut on_line: F,
) -> Result<i32, String> {
    let mut child = base_command(program, args)
        .stdout(Stdio::piped())
        .stderr(Stdio::piped())
        .spawn()
        .map_err(|e| tr!("util.spawnFailed", program, e))?;

    let stdout = child.stdout.take();
    let stderr = child.stderr.take();

    let (tx, rx) = mpsc::channel::<Vec<u8>>();

    // stdout 读取线程
    if let Some(out) = stdout {
        let tx = tx.clone();
        std::thread::spawn(move || {
            let mut reader = BufReader::new(out);
            loop {
                let mut buf = Vec::new();
                match reader.read_until(b'\n', &mut buf) {
                    Ok(0) => break,
                    Ok(_) => {
                        if tx.send(buf).is_err() {
                            break;
                        }
                    }
                    Err(_) => break,
                }
            }
        });
    }

    // stderr 读取线程
    if let Some(err) = stderr {
        let tx = tx.clone();
        std::thread::spawn(move || {
            let mut reader = BufReader::new(err);
            loop {
                let mut buf = Vec::new();
                match reader.read_until(b'\n', &mut buf) {
                    Ok(0) => break,
                    Ok(_) => {
                        if tx.send(buf).is_err() {
                            break;
                        }
                    }
                    Err(_) => break,
                }
            }
        });
    }

    drop(tx);

    let deadline = std::time::Instant::now() + Duration::from_secs(timeout_secs);
    let poll_interval = Duration::from_millis(250);

    // 接收输出 + 等待子进程，带总超时
    loop {
        // 取消令牌优先：命令被取消 / 窗口关闭时立即终止子进程，避免孤儿进程继续跑。
        if token.is_some_and(|t| t.is_cancelled()) {
            kill_child_tree(&mut child);
            return Err(tr!("util.cancelled", program));
        }

        // 总超时检查必须在循环最外层，且与"有没有新输出"无关。
        //
        // 原来它只写在 `RecvTimeoutError::Timeout` 分支里，也就是"连续 250ms 没有
        // 新输出"才检查。而 npm install / pip install / winget upgrade 这些恰恰
        // 是边干活边刷进度的 —— recv_timeout 一直返回 Ok，deadline 永远轮不到
        // 被检查，120 秒总超时形同虚设。调用方 start_update 又是串行 await
        // 每项更新，于是任何"卡住但仍在输出"的子进程都会让整个更新永久挂死，
        // 前端连超时错误都收不到。
        if std::time::Instant::now() > deadline {
            kill_child_tree(&mut child);
            return Err(tr!("util.timeout", program, timeout_secs));
        }

        match rx.recv_timeout(poll_interval) {
            Ok(raw) => {
                on_line(&decode_line(&raw));
            }
            Err(mpsc::RecvTimeoutError::Timeout) => {
                // 250ms 内无新输出，检查子进程是否已退出
                match child.try_wait() {
                    Ok(Some(status)) => {
                        // 子进程已退出，排空通道中剩余的输出
                        for raw in rx.try_iter() {
                            on_line(&decode_line(&raw));
                        }
                        return Ok(status.code().unwrap_or(-1));
                    }
                    Ok(None) => {
                        // 子进程仍在运行，继续循环（超时由上面的外层检查负责）
                    }
                    Err(e) => return Err(tr!("util.waitFailed", program, e)),
                }
            }
            Err(mpsc::RecvTimeoutError::Disconnected) => {
                // 所有输出读取线程已退出（子进程关闭了管道或已退出）。
                // 这里仍用 try_wait + 总超时兜底：若孙进程继承了管道句柄导致
                // child.wait() 迟迟不返回，直接 wait() 会把调用线程永久卡死。
                loop {
                    match child.try_wait() {
                        Ok(Some(status)) => return Ok(status.code().unwrap_or(-1)),
                        Ok(None) => {
                            let cancelled = token.is_some_and(|t| t.is_cancelled());
                            if cancelled || std::time::Instant::now() > deadline {
                                kill_child_tree(&mut child);
                                return Err(if cancelled {
                                    tr!("util.cancelled", program)
                                } else {
                                    tr!("util.timeout", program, timeout_secs)
                                });
                            }
                            std::thread::sleep(Duration::from_millis(20));
                        }
                        Err(e) => return Err(tr!("util.waitExitFailed", program, e)),
                    }
                }
            }
        }
    }
}

/// 把一行原始字节解码成去掉行尾换行的字符串（UTF-8 优先，回退 GBK）
fn decode_line(raw: &[u8]) -> String {
    let line = decode(raw);
    line.trim_end_matches(['\r', '\n']).to_string()
}

/// 原子写文件：先写同目录临时文件，再 rename 覆盖目标；rename 失败（如杀软占用）
/// 时回退为直接写，保证不会因为临时文件问题丢配置。
pub fn write_atomic(path: &std::path::Path, bytes: &[u8]) -> Result<(), String> {
    let parent = path
        .parent()
        .ok_or_else(|| "invalid target path".to_string())?;
    std::fs::create_dir_all(parent).map_err(|e| e.to_string())?;

    let name = path
        .file_name()
        .map(|n| n.to_string_lossy().to_string())
        .unwrap_or_else(|| "file".to_string());
    let tmp = parent.join(format!(".{}.{}.tmp", name, std::process::id()));

    std::fs::write(&tmp, bytes).map_err(|e| e.to_string())?;
    match std::fs::rename(&tmp, path) {
        Ok(()) => Ok(()),
        Err(_) => {
            let result = std::fs::write(path, bytes).map_err(|e| e.to_string());
            let _ = std::fs::remove_file(&tmp);
            result
        }
    }
}

/// 执行一段 PowerShell 脚本并返回 stdout。
///
/// **为什么不用 `-Command "<脚本>"`**：`base_command` 会再套一层 `cmd /D /C`，
/// 而 cmd 有自己的解析规则（不认 `\"`、把换行当命令分隔）。多行脚本 +
/// 引号经过这一层会被截断或改写，脚本静默失败——症状就是"读取不到系统字体"、
/// 图标注册表扫描永远返回空。
///
/// 落盘成临时 .ps1 再用 `-File` 执行，可以彻底绕开所有引号/换行转义问题。
pub fn run_powershell(script: &str, timeout_secs: u64) -> Result<String, String> {
    let path = temp_script_path();

    // PowerShell 5.1 读不带 BOM 的文件会按 ANSI 解码，中文脚本会乱码，
    // 所以必须写入 UTF-8 BOM。
    let mut bytes = vec![0xEF, 0xBB, 0xBF];
    bytes.extend_from_slice(script.as_bytes());
    std::fs::write(&path, bytes).map_err(|e| tr!("util.writeScriptFailed", e))?;

    let path_str = path.to_string_lossy().to_string();
    let result = run_capture_with_timeout(
        "powershell",
        &[
            "-NoProfile",
            "-NonInteractive",
            // CREATE_NO_WINDOW 只作用于直接子进程（cmd）。
            // powershell.exe 是控制台程序，作为"孙进程"启动时会自己要一个控制台，
            // 于是冒出闪烁的黑窗——必须显式让它隐藏窗口。
            "-WindowStyle",
            "Hidden",
            "-ExecutionPolicy",
            "Bypass",
            "-File",
            &path_str,
        ],
        timeout_secs,
        None,
    );

    let _ = std::fs::remove_file(&path);
    result
}

fn temp_script_path() -> PathBuf {
    let dir = std::env::var("TEMP").unwrap_or_else(|_| ".".to_string());
    let nanos = std::time::SystemTime::now()
        .duration_since(std::time::UNIX_EPOCH)
        .map(|d| d.as_nanos())
        .unwrap_or(0);
    PathBuf::from(dir).join(format!("qm-{}-{}.ps1", std::process::id(), nanos))
}

/// 命令是否可用
pub fn cmd_exists(program: &str) -> bool {
    which::which(program).is_ok()
}

/// 是否管理员权限（带缓存，5 秒超时，超时视为非管理员）
///
/// 优化：结果缓存到 ADMIN_CACHE，应用运行期间只检测一次，
/// 避免每次 OpenClaw 更新都启动 `net session` 子进程。
pub fn is_admin() -> bool {
    // 快速路径：读缓存
    if let Ok(guard) = ADMIN_CACHE.read() {
        if let Some(cached) = *guard {
            return cached;
        }
    }

    // 慢速路径：检测并缓存
    let result = detect_admin();
    if let Ok(mut guard) = ADMIN_CACHE.write() {
        *guard = Some(result);
    }
    result
}

fn detect_admin() -> bool {
    let (tx, rx) = mpsc::channel::<bool>();
    std::thread::spawn(move || {
        let mut cmd = Command::new("net");
        cmd.arg("session")
            .stdout(Stdio::null())
            .stderr(Stdio::null());
        #[cfg(windows)]
        cmd.creation_flags(CREATE_NO_WINDOW);
        let result = cmd.status().map(|s| s.success()).unwrap_or(false);
        let _ = tx.send(result);
    });
    rx.recv_timeout(Duration::from_secs(5)).unwrap_or(false)
}

/// 本地时间的各字段（日志时间戳与按天分文件的日期都从这里取）。
///
/// Windows 用 `GetLocalTime`（跟随系统时区，含夏令时）；非 Windows
/// 回退到 UTC 分解 —— 本应用是 Windows-only，这里只是保证代码可编译。
pub struct LocalNow {
    pub year: u32,
    pub month: u32,
    pub day: u32,
    pub hour: u32,
    pub minute: u32,
    pub second: u32,
}

pub fn local_now() -> LocalNow {
    #[cfg(windows)]
    {
        use std::mem::MaybeUninit;

        #[repr(C)]
        struct Systemtime {
            w_year: u16,
            w_month: u16,
            w_day_of_week: u16,
            w_day: u16,
            w_hour: u16,
            w_minute: u16,
            w_second: u16,
            w_milliseconds: u16,
        }
        #[link(name = "kernel32")]
        extern "system" {
            fn GetLocalTime(lp_system_time: *mut Systemtime);
        }

        let mut st = MaybeUninit::<Systemtime>::uninit();
        // GetLocalTime 不会失败，调用后结构体各字段必然有效
        unsafe {
            GetLocalTime(st.as_mut_ptr());
            let st = st.assume_init();
            LocalNow {
                year: u32::from(st.w_year),
                month: u32::from(st.w_month),
                day: u32::from(st.w_day),
                hour: u32::from(st.w_hour),
                minute: u32::from(st.w_minute),
                second: u32::from(st.w_second),
            }
        }
    }
    #[cfg(not(windows))]
    {
        use std::time::{SystemTime, UNIX_EPOCH};
        let secs = SystemTime::now()
            .duration_since(UNIX_EPOCH)
            .map(|d| d.as_secs())
            .unwrap_or(0);
        let days = (secs / 86_400) as i64;
        let (y, m, d) = civil_from_days(days);
        let tod = secs % 86_400;
        LocalNow {
            year: y as u32,
            month: m,
            day: d,
            hour: (tod / 3600) as u32,
            minute: ((tod % 3600) / 60) as u32,
            second: (tod % 60) as u32,
        }
    }
}

/// 本地时间 `HH:MM:SS`
pub fn now_time() -> String {
    let n = local_now();
    format!("{:02}:{:02}:{:02}", n.hour, n.minute, n.second)
}

/// Howard Hinnant 的 `days -> (y, m, d)` 算法（days 自 1970-01-01 起）。
/// 仅非 Windows 回退路径使用。
#[cfg(not(windows))]
fn civil_from_days(z: i64) -> (i64, u32, u32) {
    let z = z + 719_468;
    let era = if z >= 0 { z } else { z - 146_096 } / 146_097;
    let doe = z - era * 146_097; // [0, 146096]
    let yoe = (doe - doe / 1460 + doe / 36_524 - doe / 146_096) / 365; // [0, 399]
    let y = yoe + era * 400;
    let doy = doe - (365 * yoe + yoe / 4 - yoe / 100); // [0, 365]
    let mp = (5 * doy + 2) / 153; // [0, 11]
    let d = (doy - (153 * mp + 2) / 5 + 1) as u32; // [1, 31]
    let m = if mp < 10 { mp + 3 } else { mp - 9 } as u32; // [1, 12]
    (if m <= 2 { y + 1 } else { y }, m, d)
}

/// 宽松版本号比较：1 = a>b, -1 = a<b, 0 = 相等
pub fn compare_version(a: &str, b: &str) -> i8 {
    match cmp_ver(a, b) {
        Ordering::Greater => 1,
        Ordering::Less => -1,
        Ordering::Equal => 0,
    }
}

fn split_ver(v: &str) -> Vec<String> {
    let trimmed = v.trim();
    let trimmed = trimmed.trim_start_matches(|c: char| !c.is_ascii_digit());
    trimmed
        .split(['.', '-', '+', '_'])
        .filter(|s| !s.is_empty())
        .map(|s| s.to_string())
        .collect()
}

fn cmp_ver(a: &str, b: &str) -> Ordering {
    let va = split_ver(a);
    let vb = split_ver(b);
    let len = va.len().max(vb.len());

    for i in 0..len {
        let x = va.get(i).map(|s| s.as_str()).unwrap_or("0");
        let y = vb.get(i).map(|s| s.as_str()).unwrap_or("0");
        let nx = x.parse::<u64>().ok();
        let ny = y.parse::<u64>().ok();

        match (nx, ny) {
            (Some(p), Some(q)) => {
                if p != q {
                    return p.cmp(&q);
                }
            }
            // 数字段优先于非数字段（release > prerelease）
            (Some(_), None) => return Ordering::Greater,
            (None, Some(_)) => return Ordering::Less,
            (None, None) => {
                if x != y {
                    return x.cmp(y);
                }
            }
        }
    }
    Ordering::Equal
}

/// 从可能带前导警告的输出里抠出 JSON 对象（第一个 { 到最后一个 }）
pub fn extract_json_object(s: &str) -> Option<&str> {
    let start = s.find('{')?;
    let end = s.rfind('}')?;
    if end > start {
        Some(&s[start..=end])
    } else {
        None
    }
}

/// 从可能带前导警告的输出里抠出 JSON 数组（第一个 [ 到最后一个 ]）
pub fn extract_json_array(s: &str) -> Option<&str> {
    let start = s.find('[')?;
    let end = s.rfind(']')?;
    if end > start {
        Some(&s[start..=end])
    } else {
        None
    }
}

/// 受限并发的并行 map。把输入切成 `limit` 份交给工作线程，
/// 用于批量跑外部命令（npm view / pip 查询等网络 IO 密集操作）。
///
/// 优化：工作线程 panic 时输出错误日志，避免静默丢失结果。
pub fn par_map<T, R, F>(items: Vec<T>, limit: usize, f: F) -> Vec<R>
where
    T: Send + Sync + 'static,
    R: Send + 'static,
    F: Fn(&T) -> R + Send + Sync + 'static,
{
    let n = items.len();
    if n == 0 {
        return Vec::new();
    }

    let workers = limit.max(1).min(n);
    let chunk = n.div_ceil(workers);

    let shared = std::sync::Arc::new(items);
    let func = std::sync::Arc::new(f);
    let mut handles = Vec::with_capacity(workers);

    for idx in 0..workers {
        let start = idx * chunk;
        if start >= n {
            break;
        }
        let end = (start + chunk).min(n);
        let shared = shared.clone();
        let func = func.clone();

        handles.push(std::thread::spawn(move || {
            let mut out = Vec::with_capacity(end - start);
            for i in start..end {
                out.push(func(&shared[i]));
            }
            out
        }));
    }

    let mut result = Vec::with_capacity(n);
    for (i, h) in handles.into_iter().enumerate() {
        match h.join() {
            Ok(mut part) => result.append(&mut part),
            Err(_) => eprintln!("[par_map] 工作线程 {} panic，对应结果已丢失", i),
        }
    }
    result
}

/// 当前 PATH 上 node 的版本号（去掉前缀 v），没装返回 None。
pub fn node_version() -> Option<String> {
    let raw = run_capture_with_timeout("node", &["-v"], 10, None).ok()?;
    let v = raw.trim().trim_start_matches('v').trim().to_string();
    if v.is_empty() {
        None
    } else {
        Some(v)
    }
}

/// 该 Node 版本是否满足 OpenClaw 的要求。
///
/// 区间不是猜的 —— 是 openclaw 自己的 preinstall 守卫打印出来的原文：
/// `this OpenClaw release requires Node >=24.16.0 <25 || >=26.1.0.`
/// （25.x 被明确排除；26.x 要 >= 26.1）
///
/// 放进 app 是为了**提前把话说明白**：让用户在界面上看到「Node 版本过低」，
/// 而不是让 npm 抛一堆守卫报错和 ENOENT，完全看不出问题在哪。
pub fn node_satisfies_openclaw(v: &str) -> bool {
    let mut it = v.split('.').filter_map(|p| p.parse::<u32>().ok());
    let (Some(major), Some(minor)) = (it.next(), it.next()) else {
        return false;
    };
    match major {
        24 => minor >= 16,
        26 => minor >= 1,
        m if m >= 27 => true,
        _ => false, // <24 与 25.x 都不满足
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    /// 回归测试：退出码必须能被调用方拿到。
    ///
    /// 修复前 `run_capture*` 只回传 stdout，退出码彻底丢失，于是三个更新源
    /// 无法区分"没有可更新项"与"检查失败"——后者会解析不出 JSON、打绿色 OK
    /// 谎报"全部是最新版本"。这个用例锁死"非 0 退出码不再被吞掉"。
    #[test]
    fn capture_status_reports_nonzero_exit() {
        // Windows 上用 cmd 制造一个确定的失败退出码
        let (code, text) =
            run_capture_status("cmd", &["/C", "exit 3"], 15, None).expect("cmd 应该能执行");
        assert_eq!(code, 3, "非 0 退出码必须原样回传，而不是被丢弃");
        // 失败时 stdout 为空，应回退到 stderr 或空串，但不能 panic
        let _ = text;
    }

    #[test]
    fn capture_status_reports_zero_exit() {
        let (code, text) =
            run_capture_status("cmd", &["/C", "echo", "hello"], 15, None).expect("cmd 应该能执行");
        assert_eq!(code, 0, "成功时退出码应为 0");
        assert!(
            text.contains("hello"),
            "成功时 stdout 必须被捕获到，实际: {:?}",
            text
        );
    }

    /// OpenClaw 的 Node 版本要求：>=24.16 <25 || >=26.1（25.x 明确排除）
    #[test]
    fn node_requirement_matches_openclaw_guard() {
        for (v, ok) in [
            ("22.22.2", false),
            ("24.15.9", false),
            ("24.16.0", true),
            ("25.0.0", false), // 要求里明确排除 25.x
            ("25.9.9", false),
            ("26.0.0", false), // 26 要 >= 26.1
            ("26.1.0", true),
            ("26.4.0", true),
            ("27.0.0", true),
            ("", false),
            ("not-a-version", false),
        ] {
            assert_eq!(node_satisfies_openclaw(v), ok, "版本 {} 判定错误", v);
        }
    }

    #[test]
    fn compares_loose_versions() {
        assert_eq!(compare_version("1.2.3", "1.2.3"), 0);
        assert_eq!(compare_version("v1.10.0", "1.9.9"), 1);
        assert_eq!(compare_version("2026.9.3", "2026.9.4"), -1);
        assert_eq!(compare_version("1.0.0-beta.1", "1.0.0"), -1);
        assert_eq!(compare_version("1.0", "1.0.0"), 0);
        assert_eq!(compare_version("  release-2.0.1", "2.0.0"), 1);
    }

    #[test]
    fn extracts_json_from_noisy_output() {
        assert_eq!(extract_json_object("warn\n{\"a\":1}\n"), Some("{\"a\":1}"));
        assert_eq!(extract_json_array("prefix [1,2] suffix"), Some("[1,2]"));
        assert_eq!(extract_json_object("no json"), None);
        assert_eq!(extract_json_array("[]"), Some("[]"));
    }

    #[test]
    fn decode_handles_utf8_and_gbk() {
        assert_eq!(decode("更新完成".as_bytes()), "更新完成");
        // "中文" 的 GBK 编码
        let gbk = [0xD6, 0xD0, 0xCE, 0xC4];
        assert_eq!(decode(&gbk), "中文");
        assert_eq!(decode_line(b"hello\r\n"), "hello");
    }

    #[test]
    fn par_map_keeps_order_and_count() {
        let out = par_map(vec![1, 2, 3, 4, 5], 2, |x| x * 2);
        assert_eq!(out, vec![2, 4, 6, 8, 10]);
        let empty: Vec<i32> = par_map(Vec::<i32>::new(), 4, |x| *x);
        assert!(empty.is_empty());
    }

    #[test]
    fn write_atomic_replaces_existing_file() {
        let dir = std::env::temp_dir().join(format!("qm-updater-test-{}", std::process::id()));
        let path = dir.join("prefs.json");
        write_atomic(&path, b"first").expect("首次写入应成功");
        write_atomic(&path, b"second").expect("覆盖写入应成功");
        assert_eq!(std::fs::read_to_string(&path).unwrap(), "second");
        // 临时文件不应残留
        let leftovers: Vec<_> = std::fs::read_dir(&dir)
            .unwrap()
            .filter_map(|e| e.ok())
            .filter(|e| e.file_name().to_string_lossy().ends_with(".tmp"))
            .collect();
        assert!(leftovers.is_empty(), "临时文件应已清理");
        let _ = std::fs::remove_dir_all(&dir);
    }

    #[test]
    fn timeout_kills_long_running_process() {
        // ping 127.0.0.1 在 Windows 上会持续输出，旧实现超时后仍残留进程
        let started = std::time::Instant::now();
        let res = run_capture_with_timeout("ping", &["-n", "10", "127.0.0.1"], 1, None);
        assert!(res.is_err(), "超过 1 秒应返回超时错误");
        assert!(started.elapsed() < Duration::from_secs(5), "超时应及时生效");
    }

    #[test]
    fn identifier_accepts_legal_package_names() {
        for legal in [
            "typescript",
            "@scope/package",
            "org.dot-net.runtime.8",
            "pkg[extra]",
            "vue-router_4",
            "some+pkg",
            "pip:name",
        ] {
            assert!(
                validate_identifier(legal).is_ok(),
                "合法标识被拒: {}",
                legal
            );
        }
    }

    #[test]
    fn identifier_rejects_shell_injection() {
        for bad in [
            "a&calc",
            "a|dir",
            "a;rm",
            "a$(whoami)",
            "a`whoami`",
            "a\"b",
            "a'b",
            "a<b",
            "a>b",
            "a(b)",
            "a b",
            "a\nb",
            "a\r",
            "a\\b",
            "",
            "   ",
        ] {
            assert!(
                validate_identifier(bad).is_err(),
                "注入样例被放行: {:?}",
                bad
            );
        }
    }

    #[test]
    fn cancel_token_shares_state_across_clones() {
        let token = CancelToken::new();
        let other = token.clone();
        assert!(!token.is_cancelled());
        assert!(!other.is_cancelled());
        other.cancel();
        assert!(token.is_cancelled(), "取消必须对所有克隆生效");
    }

    #[test]
    fn cancel_token_reset_clears_state() {
        let token = CancelToken::new();
        token.cancel();
        assert!(token.is_cancelled());
        token.reset();
        assert!(!token.is_cancelled(), "复位后不应再判定为已取消");
    }

    #[test]
    fn cancel_token_child_inherits_parent_without_leaking_cancel() {
        let parent = CancelToken::new();
        let child_a = parent.child();
        let child_b = parent.child();

        // 单个源超时取消自己，不能把兄弟源或全局令牌一起取消
        child_a.cancel();
        assert!(child_a.is_cancelled());
        assert!(!parent.is_cancelled());
        assert!(!child_b.is_cancelled());

        // 全局取消必须级联到所有子令牌
        parent.cancel();
        assert!(child_a.is_cancelled());
        assert!(child_b.is_cancelled());
        assert!(child_b.clone().is_cancelled());

        parent.reset();
        assert!(!parent.is_cancelled());
        assert!(!child_b.is_cancelled(), "全局复位后子令牌应恢复可用");
    }

    #[test]
    fn truncate_chars_limits_length_and_tails() {
        assert_eq!(truncate_chars("hello", 10), "hello");
        assert_eq!(truncate_chars("hello world", 5), "hello…");
        // 多字节字符按字符计数，不能截断成半个 UTF-8
        assert_eq!(truncate_chars("更新完成", 2), "更新…");
        assert_eq!(truncate_chars("", 4), "");
    }
}
