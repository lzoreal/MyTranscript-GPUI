//! 桌面字幕悬浮窗（真壳 `caption` 窗口：900×132、无边框、置顶、跳过任务栏）。
//!
//! 只读快照，不持有会话；主窗 tick 把 `CaptionState` 推过来，窗口按 120ms 刷新。

use std::sync::Mutex;
use std::sync::atomic::{AtomicBool, Ordering};
use std::time::Duration;

use gpui::prelude::*;
use gpui::{
    App, AppContext, Context, Task, Window, WindowBounds, WindowKind, WindowOptions, div, point,
    px, size,
};

#[derive(Clone, Default)]
pub struct Snap {
    pub on: bool,
    pub listening: bool,
    pub silent: bool,
    pub text: String,
    pub error: String,
}

// state-ok: 字幕悬浮窗是独立 Window 的根视图，只读主窗推来的展示快照，不持有会话。
static SNAP: Mutex<Option<Snap>> = Mutex::new(None);
static OPEN: AtomicBool = AtomicBool::new(false);
// state-ok: 同上，悬浮窗窗口句柄，主窗关窗时用。
static HANDLE: Mutex<Option<gpui::AnyWindowHandle>> = Mutex::new(None);

pub fn publish(s: Snap) {
    if let Ok(mut g) = SNAP.lock() {
        *g = Some(s);
    }
}

pub fn is_open() -> bool {
    OPEN.load(Ordering::Relaxed)
}

pub fn close(cx: &mut App) {
    OPEN.store(false, Ordering::Relaxed);
    let h = HANDLE.lock().ok().and_then(|mut g| g.take());
    if let Some(h) = h {
        let _ = h.update(cx, |_, window, _| window.remove_window());
    }
}

fn options(x: f32, y: f32) -> WindowOptions {
    let bounds = WindowBounds::Windowed(gpui::Bounds {
        origin: point(px(x), px(y)),
        size: size(px(900.), px(132.)),
    });
    WindowOptions {
        window_bounds: Some(bounds),
        titlebar: None,
        kind: WindowKind::PopUp,
        is_resizable: true,
        is_minimizable: false,
        is_movable: true,
        focus: false,
        show: true,
        ..Default::default()
    }
}

/// 打开字幕悬浮窗（已开则复用）。
pub fn open(cx: &mut gpui::AsyncApp, x: f32, y: f32) {
    if OPEN.swap(true, Ordering::Relaxed) {
        return;
    }
    let opts = options(x, y);
    let t = cx.open_window(opts, |w, cx| {
        w.on_window_should_close(cx, |_w, _cx| {
            OPEN.store(false, Ordering::Relaxed);
            if let Ok(mut g) = HANDLE.lock() {
                *g = None;
            }
            true
        });
        cx.new(CaptionWindow::new)
    });
    cx.spawn(async move |_cx| match t.await {
        Ok(_) => crate::log_debug!("caption-win", "created"),
        Err(e) => {
            crate::log_debug!("caption-win", "err {e:?}");
            OPEN.store(false, Ordering::Relaxed);
        }
    })
    .detach();
}

struct CaptionWindow {
    _tick: Task<()>,
}

impl CaptionWindow {
    fn new(cx: &mut Context<Self>) -> Self {
        let tick = cx.spawn(async move |this, cx| {
            loop {
                cx.background_executor()
                    .timer(Duration::from_millis(120))
                    .await;
                if this.update(cx, |_, cx| cx.notify()).is_err() {
                    break;
                }
            }
        });
        Self { _tick: tick }
    }
}

impl Render for CaptionWindow {
    fn render(&mut self, window: &mut Window, _cx: &mut Context<Self>) -> impl IntoElement {
        if !OPEN.load(Ordering::Relaxed) {
            // open() 后首帧前就被 close() 的竞态：此时 HANDLE 还没写入，靠这里自清。
            window.remove_window();
        }
        if let Ok(mut g) = HANDLE.lock() {
            *g = Some(window.window_handle());
        }
        let s = SNAP.lock().ok().and_then(|g| g.clone()).unwrap_or_default();
        let body = if !s.error.is_empty() {
            s.error.clone()
        } else if !s.on {
            "桌面字幕已停止".to_string()
        } else if !s.text.trim().is_empty() {
            s.text.clone()
        } else if s.silent {
            "静音中…".to_string()
        } else {
            "正在监听系统音频…".to_string()
        };
        let color = if !s.error.is_empty() {
            gpui::Rgba {
                r: 0.95,
                g: 0.55,
                b: 0.55,
                a: 1.,
            }
        } else if s.text.trim().is_empty() {
            gpui::Rgba {
                r: 0.72,
                g: 0.74,
                b: 0.78,
                a: 1.,
            }
        } else {
            gpui::Rgba {
                r: 0.96,
                g: 0.96,
                b: 0.97,
                a: 1.,
            }
        };
        div()
            .size_full()
            .flex()
            .items_center()
            .justify_center()
            .px(px(24.))
            .bg(gpui::Rgba {
                r: 0.08,
                g: 0.09,
                b: 0.11,
                a: 0.94,
            })
            .text_color(color)
            .font_family("Segoe UI")
            .text_size(crate::ui::fs(24.))
            .line_height(crate::ui::fs(34.))
            .child(div().max_w(px(840.)).text_center().child(body))
    }
}
