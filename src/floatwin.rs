//! 桌面迷你窗：真壳 `mini.html` + `open_mini_from()` 的 1:1 形态。
//!
//! 真壳参数（`apps/windows/src-tauri/src/lib.rs:284`）：344×132、无边框、
//! `always_on_top`、不可缩放/最大化/最小化、`skip_taskbar`；页面 `.strip` 20 高当拖动条，
//! 44 封面 + 标题/meta，字幕区（EN 2 行 + 中文 1 行，`字` 开关），
//! `−15s ‹ ▶ › +30s` 控制条与 `pos / track / dur` 底栏，直播态把底栏整条收掉。
//!
//! 平台能力：本文件只用 gpui 自己的 `open_window` + `WindowKind::PopUp`（WindowKind 在
//! gpui_windows 里映射成置顶窗口），拖窗用 `Window::start_window_move`，关窗用
//! `Window::remove_window`；不碰 Win32 私有接口，macOS/Linux 同样可用。
//!
//! 通信：真壳走 Tauri event（迷你窗 emit 按钮 → 主窗执行 → 主窗回推状态）；
//! 这里等价成进程内「快照 + 命令队列」：主窗 `tick()` 每 250ms `publish()` 一次快照并
//! `take_cmds()` 执行迷你窗点下的按钮，迷你窗自己不持有播放器，不复制状态。

use std::sync::Mutex;
use std::sync::atomic::{AtomicBool, Ordering};
use std::time::Duration;

use gpui::prelude::*;
use gpui::{
    App, AppContext, Context, MouseDownEvent, Task, Window, WindowBounds, WindowKind,
    WindowOptions, div, img, point, px, relative, size,
};

use crate::theme::{Kind, Pack};

/// 迷你窗需要的全部状态（一次锁读，字段全是已算好的字符串/数值）。
#[derive(Clone)]
pub struct Snap {
    pub title: String,
    pub meta: String,
    pub en: String,
    pub zh: String,
    pub pos: f32,
    pub dur: f32,
    pub playing: bool,
    pub live: bool,
    /// 封面缓存 key（`art::key_of(slug)` 那套）
    pub seed: String,
    pub kind: Kind,
    pub pack: Pack,
}

/// 迷你窗按钮 → 主窗动作。真壳是 `emit('mini-cmd', …)`，这里是队列。
#[derive(Clone, Copy, PartialEq)]
pub enum Cmd {
    Toggle,
    Prev,
    Next,
    Back,
    Fwd,
    Seek(f32),
    Close,
}

// state-ok: 迷你窗是独立 Window 的根视图，不共享 Entity<AppState>；进程内快照 + 命令队列是主窗↔迷你窗唯一通路（只存已算好的展示值，不存业务状态）。
static SNAP: Mutex<Option<Snap>> = Mutex::new(None);
// state-ok: 同上，迷你窗按钮 → 主窗动作的命令队列，主窗每 tick 取空。
static CMDS: Mutex<Vec<Cmd>> = Mutex::new(Vec::new());
static OPEN: AtomicBool = AtomicBool::new(false);
/// 字幕区开关（真壳 `#capToggle`，`aria-pressed` 记在窗口里，不落盘）
static CAP: AtomicBool = AtomicBool::new(true);
// state-ok: 同上，迷你窗的窗口句柄，主窗关窗时用。
static HANDLE: Mutex<Option<gpui::AnyWindowHandle>> = Mutex::new(None);

/// 主窗每 tick 调：把已算好的状态推给迷你窗（窗口没开也写，重开时首帧就有内容）。
pub fn publish(s: Snap) {
    if let Ok(mut g) = SNAP.lock() {
        *g = Some(s);
    }
}

/// 主窗每 tick 调：取走迷你窗点过的按钮。
pub fn take_cmds() -> Vec<Cmd> {
    CMDS.lock()
        .map(|mut g| std::mem::take(&mut *g))
        .unwrap_or_default()
}

pub fn is_open() -> bool {
    OPEN.load(Ordering::Relaxed)
}

/// 主窗/设置页调：关掉迷你窗（真壳 `close_mini`）。
pub fn close(cx: &mut App) {
    OPEN.store(false, Ordering::Relaxed);
    mini::unpin();
    let h = HANDLE.lock().ok().and_then(|mut g| g.take());
    if let Some(h) = h {
        let _ = h.update(cx, |_, window, _| window.remove_window());
    }
}

fn push(c: Cmd) {
    if let Ok(mut g) = CMDS.lock() {
        g.push(c);
    }
}

fn options(x: f32, y: f32) -> WindowOptions {
    let bounds = WindowBounds::Windowed(gpui::Bounds {
        origin: point(px(x), px(y)),
        size: size(px(344.), px(178.)),
    });
    WindowOptions {
        window_bounds: Some(bounds),
        titlebar: Some(gpui::TitlebarOptions {
            title: Some("MyTranscript mini".into()),
            appears_transparent: false,
            traffic_light_position: None,
        }),
        kind: WindowKind::Normal,
        is_resizable: false,
        is_minimizable: false,
        is_movable: true,
        focus: false,
        show: true,
        ..Default::default()
    }
}

pub fn open(
    cx: &mut gpui::AsyncApp,
    x: f32,
    y: f32,
    art: crate::art::Art,
    motion: crate::motion::Motion,
) {
    if OPEN.swap(true, Ordering::Relaxed) {
        return;
    }
    let opts = options(x, y);
    let t = cx.open_window(opts, |w, cx| {
        // Alt+F4 / 任务栏关闭不经过自绘 ✕：同步清 OPEN/HANDLE，下次才能重新打开。
        w.on_window_should_close(cx, |_w, _cx| {
            OPEN.store(false, Ordering::Relaxed);
            mini::unpin();
            if let Ok(mut g) = HANDLE.lock() {
                *g = None;
            }
            true
        });
        crate::log_debug!("mini", "build root");
        cx.new(|cx| Mini::new(cx, art, motion))
    });
    cx.spawn(async move |_cx| match t.await {
        Ok(_) => crate::log_debug!("mini", "created"),
        Err(e) => {
            crate::log_debug!("mini", "err {e:?}");
            OPEN.store(false, Ordering::Relaxed);
        }
    })
    .detach();
}
pub mod caption;
mod mini;

pub use mini::Mini;
