//! 窗口辅助：关闭即隐藏、工作区适配、主窗口唤起。

use tauri::{AppHandle, LogicalSize, Manager, WebviewWindow};

/// 窗口关闭时改为隐藏而非销毁（notify 通知窗口用）
pub fn hide_on_close(window: &WebviewWindow) {
    let handle = window.clone();
    window.on_window_event(move |event| {
        if let tauri::WindowEvent::CloseRequested { api, .. } = event {
            api.prevent_close();
            let _ = handle.hide();
        }
    });
}

/// 把窗口收进当前显示器的工作区，避免高 DPI 下窗口超出屏幕。
///
/// `tauri.conf.json` 里的 width/height 是**逻辑像素**。在 150% 缩放的
/// 1920×1080 屏上，工作区只有约 1280×693 逻辑像素，而配置写的是 1120×760——
/// 高度就超了，`center()` 之后标题栏会被顶到屏幕外，用户拖都拖不动。
pub fn fit_to_work_area(window: &WebviewWindow) {
    // 隐藏窗口拿不到 current_monitor()，退回主显示器 —— 自启动模式下主窗口是隐藏的，
    // 但它之后会显示在同一块屏幕上，适配必须照做，否则小屏上窗口会超出工作区。
    let monitor = window
        .current_monitor()
        .ok()
        .flatten()
        .or_else(|| window.primary_monitor().ok().flatten());
    let Some(monitor) = monitor else {
        return;
    };
    let scale = monitor.scale_factor();
    let work = monitor.work_area();

    // 工作区与当前尺寸都换算到逻辑像素再比较
    let max_w = work.size.width as f64 / scale;
    let max_h = work.size.height as f64 / scale;

    let Ok(size) = window.outer_size() else {
        return;
    };
    let cur_w = size.width as f64 / scale;
    let cur_h = size.height as f64 / scale;

    // 留 28px 边距，既避免贴边，也避开任务栏自动隐藏的触发区
    let pad = 28.0;
    let w = cur_w.min(max_w - pad);
    let h = cur_h.min(max_h - pad);

    if w < cur_w - 0.5 || h < cur_h - 0.5 {
        // ⚠️ set_size / center 在部分后端会把窗口一并显示出来。所以先记下原可见状态，做完再还原。
        let was_visible = window.is_visible().unwrap_or(true);

        // 若算出来低于窗口最小尺寸，Tauri 会自动夹回最小值（尽力而为）
        let _ = window.set_size(LogicalSize::new(w, h));
        #[cfg(desktop)]
        let _ = window.center();

        if !was_visible {
            let _ = window.hide();
        }
    }
}

/// 把主窗口叫到前台（open_settings / open_about 用）
pub fn focus_main(app: &AppHandle) {
    if let Some(window) = app.get_webview_window("main") {
        #[cfg(desktop)]
        {
            let _ = window.unminimize();
        }
        let _ = window.show();
        let _ = window.set_focus();
    }
}
