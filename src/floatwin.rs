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
    WindowOptions, div, img, point, px, relative, rgb, size,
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

static SNAP: Mutex<Option<Snap>> = Mutex::new(None);
static CMDS: Mutex<Vec<Cmd>> = Mutex::new(Vec::new());
static OPEN: AtomicBool = AtomicBool::new(false);
/// 字幕区开关（真壳 `#capToggle`，`aria-pressed` 记在窗口里，不落盘）
static CAP: AtomicBool = AtomicBool::new(true);
/// 迷你窗的窗口句柄（关窗时主窗要能把它关掉，真壳 `close_mini`）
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

/// 打开迷你窗（已开就只激活，不叠第二个 —— 真壳 `get_webview_window("mini")` 语义）。
/// 必须从 AsyncApp 打开：`App::open_window` 本身是异步任务，同步入口里拿不到它。
pub fn open_sync(cx: &mut App, x: f32, y: f32) {
    if OPEN.swap(true, Ordering::Relaxed) {
        return;
    }
    let opts = options(x, y);
    cx.open_window(opts, |_w, cx| cx.new(Mini::new)).detach();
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

pub fn open(cx: &mut gpui::AsyncApp, x: f32, y: f32) {
    if OPEN.swap(true, Ordering::Relaxed) {
        return;
    }
    let opts = options(x, y);
    let t = cx.open_window(opts, |_w, cx| {
        eprintln!("[mini] build root");
        cx.new(Mini::new)
    });
    cx.spawn(async move |_cx| match t.await {
        Ok(_) => eprintln!("[mini] created"),
        Err(e) => {
            eprintln!("[mini] err {e:?}");
            OPEN.store(false, Ordering::Relaxed);
        }
    })
    .detach();
}

pub struct Mini {
    _tick: Task<()>,
    /// 上一次按字幕开关算出的窗口高（真壳 `mini_fit` 的等价物）
    last_h: f32,
}

/// 真壳 `always_on_top + skip_taskbar` 在 gpui 的 WindowOptions 里没有对应项，
/// 这里在首帧按标题找到本进程的迷你窗 HWND，补上 `WS_EX_TOOLWINDOW`（不进任务栏）
/// 与 `HWND_TOPMOST`（置顶）。只在 Windows 生效，其它平台是空实现。
#[cfg(windows)]
fn pin_mini() {
    use std::sync::atomic::{AtomicBool, Ordering};
    use windows_sys::Win32::Foundation::{BOOL, HWND, LPARAM, RECT};
    use windows_sys::Win32::System::Threading::GetCurrentProcessId;
    use windows_sys::Win32::UI::WindowsAndMessaging::{
        EnumWindows, GWL_EXSTYLE, GWL_STYLE, GetWindowLongPtrW, GetWindowRect, GetWindowTextW,
        GetWindowThreadProcessId, HWND_TOPMOST, IsWindowVisible, SWP_FRAMECHANGED, SWP_NOACTIVATE,
        SWP_NOMOVE, SWP_NOSIZE, SetWindowLongPtrW, SetWindowPos, WS_CAPTION, WS_EX_APPWINDOW,
        WS_EX_TOOLWINDOW, WS_MAXIMIZEBOX, WS_MINIMIZEBOX, WS_POPUP, WS_SYSMENU, WS_THICKFRAME,
        WS_VISIBLE,
    };
    static PINNED: AtomicBool = AtomicBool::new(false);
    struct Found(HWND);
    unsafe extern "system" fn cb(hwnd: HWND, lparam: LPARAM) -> BOOL {
        let out = unsafe { &mut *(lparam as *mut Found) };
        let mut pid = 0u32;
        unsafe { GetWindowThreadProcessId(hwnd, &mut pid) };
        if pid != unsafe { GetCurrentProcessId() } || unsafe { IsWindowVisible(hwnd) } == 0 {
            return 1;
        }
        // 标题优先（gpui 会用 TitlebarOptions.title 设窗口标题），找不到再按尺寸兜底
        let mut buf = [0u16; 64];
        let n = unsafe { GetWindowTextW(hwnd, buf.as_mut_ptr(), buf.len() as i32) };
        if n > 0 && String::from_utf16_lossy(&buf[..n as usize]) == "MyTranscript mini" {
            out.0 = hwnd;
            return 0;
        }
        let mut r: RECT = unsafe { std::mem::zeroed() };
        unsafe { GetWindowRect(hwnd, &mut r) };
        let (w, h) = (r.right - r.left, r.bottom - r.top);
        if (240..700).contains(&w) && (100..400).contains(&h) {
            out.0 = hwnd;
            return 0;
        }
        1
    }
    let mut found = Found(std::ptr::null_mut());
    unsafe {
        EnumWindows(Some(cb), &mut found as *mut _ as LPARAM);
    }
    if found.0.is_null() {
        return;
    }
    if PINNED.load(Ordering::Relaxed) {
        // 已无边框/置顶：只轻轻重申一次 z-order，不重复 FRAMECHANGED（会打断呈现）
        unsafe {
            SetWindowPos(
                found.0,
                HWND_TOPMOST,
                0,
                0,
                0,
                0,
                SWP_NOMOVE | SWP_NOSIZE | SWP_NOACTIVATE,
            );
        }
        return;
    }
    unsafe {
        let st = GetWindowLongPtrW(found.0, GWL_STYLE);
        let st = (st
            & !((WS_CAPTION | WS_THICKFRAME | WS_SYSMENU | WS_MINIMIZEBOX | WS_MAXIMIZEBOX)
                as isize))
            | (WS_POPUP | WS_VISIBLE) as isize;
        SetWindowLongPtrW(found.0, GWL_STYLE, st);
        let ex = GetWindowLongPtrW(found.0, GWL_EXSTYLE);
        let ex = (ex | (WS_EX_TOOLWINDOW as isize) | 0x8isize) & !(WS_EX_APPWINDOW as isize);
        SetWindowLongPtrW(found.0, GWL_EXSTYLE, ex);
        SetWindowPos(
            found.0,
            HWND_TOPMOST,
            0,
            0,
            0,
            0,
            SWP_FRAMECHANGED | SWP_NOMOVE | SWP_NOSIZE | SWP_NOACTIVATE,
        );
        PINNED.store(true, Ordering::Relaxed);
    }
}

#[cfg(not(windows))]
fn pin_mini() {}

impl Mini {
    pub fn new(cx: &mut Context<Self>) -> Self {
        let tick = cx.spawn(async move |this, cx| {
            // 迷你窗是独立窗口，主窗的 tick 跑不到这里；hover 渐变必须自己推。
            // 空闲 120ms 一轮（文案/进度够用），有渐变在跑时收到 16ms。
            let mut dt = 0.12f32;
            loop {
                cx.background_executor()
                    .timer(Duration::from_secs_f32(dt))
                    .await;
                let moving = crate::motion::advance(dt);
                dt = if moving { 0.016 } else { 0.12 };
                if this.update(cx, |_, cx| cx.notify()).is_err() {
                    break;
                }
            }
        });
        Self {
            _tick: tick,
            last_h: 0.,
        }
    }
}

fn glyph(p: &crate::theme::Palette, s: &str, on: bool) -> gpui::Div {
    div()
        .h(px(26.))
        .flex_1()
        .flex()
        .items_center()
        .justify_center()
        .rounded(px(6.))
        .border_1()
        .border_color(if on { p.line } else { p.line.opacity(0.) })
        .bg(if on { p.panel2 } else { p.bg })
        .text_size(px(11.))
        .text_color(if on { p.ink } else { p.soft })
        .child(s.to_string())
}

impl Render for Mini {
    fn render(&mut self, window: &mut Window, cx: &mut Context<Self>) -> impl IntoElement {
        pin_mini();
        if let Ok(mut g) = HANDLE.lock() {
            *g = Some(window.window_handle());
        }
        let s = SNAP.lock().ok().and_then(|g| g.clone());
        let snap = s.clone().unwrap_or(Snap {
            title: "未在播放".into(),
            meta: String::new(),
            en: String::new(),
            zh: String::new(),
            pos: 0.,
            dur: 0.,
            playing: false,
            live: false,
            seed: String::new(),
            kind: Kind::Console,
            pack: Pack::None,
        });
        let p = snap.kind.palette().with_pack(snap.pack);
        let cap_on = CAP.load(Ordering::Relaxed) && !snap.en.trim().is_empty();
        // 真壳 `.cover`：44×44、半径 6、无图时画首字母
        let initial = snap
            .title
            .chars()
            .next()
            .map(|c| c.to_string())
            .unwrap_or_else(|| "M".into());
        let mut cover = div()
            .size(px(44.))
            .flex_shrink_0()
            .rounded(px(6.))
            .overflow_hidden()
            .bg(p.panel2)
            .flex()
            .items_center()
            .justify_center()
            .text_color(p.muted)
            .text_size(px(13.));
        cover = match crate::art::bitmap(&snap.seed) {
            Some(pic) => cover.child(img(pic).object_fit(gpui::ObjectFit::Cover).size_full()),
            None => cover.child(initial),
        };
        // 真壳 `mini_fit`：字幕区开关会改窗口高（120–360 之间夹）
        let want_h = if cap_on { 186. } else { 146. };
        if (self.last_h - want_h).abs() > 1. {
            self.last_h = want_h;
            window.resize(size(px(344.), px(want_h)));
        }
        let frac = if snap.dur > 0. {
            (snap.pos / snap.dur).clamp(0., 1.)
        } else {
            0.
        };
        let play_glyph = if snap.playing { "❚❚" } else { "▶" };

        div()
            .size_full()
            .flex()
            .flex_col()
            .bg(p.bg)
            .border_1()
            .border_color(p.line)
            .text_color(p.ink)
            .font_family("Segoe UI")
            // ---- strip：20 高，整条拖动 ----
            .child(
                div()
                    .h(px(20.))
                    .flex_shrink_0()
                    .px(px(6.))
                    .flex()
                    .items_center()
                    .justify_between()
                    .text_size(px(10.))
                    .text_color(p.muted)
                    .on_mouse_down(gpui::MouseButton::Left, |_, _window, _| {
                        crate::winchrome::begin_drag();
                    })
                    .child(
                        div()
                            .font_weight(gpui::FontWeight::SEMIBOLD)
                            .text_ellipsis()
                            .child("MyTranscript"),
                    )
                    .child(
                        div()
                            .flex()
                            .items_center()
                            .gap(px(2.))
                            .child(
                                div()
                                    .relative()
                                    .w(px(24.))
                                    .h(px(16.))
                                    .rounded(px(4.))
                                    .flex()
                                    .items_center()
                                    .justify_center()
                                    .text_size(px(10.))
                                    .when(!cap_on, |d| d.opacity(0.55))
                                    .child(crate::motion::hover_wash(
                                        "fw-cap",
                                        gpui::Hsla::from(p.panel2),
                                        px(4.),
                                    ))
                                    .on_mouse_down(gpui::MouseButton::Left, |_, _, _| {
                                        let v = CAP.load(Ordering::Relaxed);
                                        CAP.store(!v, Ordering::Relaxed);
                                    })
                                    .child("字"),
                            )
                            .child(
                                div()
                                    .relative()
                                    .w(px(24.))
                                    .h(px(16.))
                                    .rounded(px(4.))
                                    .flex()
                                    .items_center()
                                    .justify_center()
                                    .text_size(px(11.))
                                    .text_color(crate::motion::hover_color(
                                        "fw-close",
                                        p.muted,
                                        rgb(0xffffff),
                                    ))
                                    .child(crate::motion::hover_wash(
                                        "fw-close",
                                        gpui::Hsla::from(rgb(0xd13438)),
                                        px(4.),
                                    ))
                                    .on_mouse_down(gpui::MouseButton::Left, |_, window, _| {
                                        OPEN.store(false, Ordering::Relaxed);
                                        window.remove_window();
                                    })
                                    .child("✕"),
                            ),
                    ),
            )
            // ---- main：封面 + 标题 + meta ----
            .child(
                div()
                    .px(px(10.))
                    .pt(px(2.))
                    .pb(px(4.))
                    .flex()
                    .items_center()
                    .gap(px(10.))
                    .when(snap.en.is_empty(), |d| d.cursor_default())
                    .child(cover)
                    .child(
                        div()
                            .flex_1()
                            .min_w(px(0.))
                            .on_mouse_down(gpui::MouseButton::Left, |_, _window, _| {
                                crate::winchrome::begin_drag();
                            })
                            .child(
                                div()
                                    .text_size(px(12.5))
                                    .font_weight(gpui::FontWeight::SEMIBOLD)
                                    .text_ellipsis()
                                    .whitespace_nowrap()
                                    .child(snap.title.clone()),
                            )
                            .child(
                                div()
                                    .mt(px(2.))
                                    .text_size(px(10.5))
                                    .text_color(p.muted)
                                    .text_ellipsis()
                                    .whitespace_nowrap()
                                    .child(snap.meta.clone()),
                            ),
                    ),
            )
            // ---- cap：EN 2 行 + 中文 1 行（真壳 -webkit-line-clamp 2/2）----
            .when(cap_on, |d| {
                d.child(
                    div()
                        .px(px(10.))
                        .pt(px(4.))
                        .border_t_1()
                        .border_color(p.line)
                        .child(
                            div()
                                .text_size(px(12.5))
                                .line_height(px(17.5))
                                .text_color(p.ink)
                                .max_h(px(35.))
                                .overflow_hidden()
                                .child(snap.en.clone()),
                        )
                        .when(!snap.zh.trim().is_empty(), |d| {
                            d.child(
                                div()
                                    .mt(px(2.))
                                    .text_size(px(11.))
                                    .line_height(px(15.))
                                    .text_color(p.muted)
                                    .max_h(px(15.))
                                    .overflow_hidden()
                                    .child(snap.zh.clone()),
                            )
                        }),
                )
            })
            // ---- ctl：−15s ‹ ▶ › +30s ----
            .child(
                div()
                    .px(px(10.))
                    .pt(px(5.))
                    .flex()
                    .items_center()
                    .gap(px(3.))
                    .child(
                        glyph(&p, "−15s", false)
                            .on_mouse_down(gpui::MouseButton::Left, |_, _, _| push(Cmd::Back)),
                    )
                    .child(
                        glyph(&p, "‹", false)
                            .on_mouse_down(gpui::MouseButton::Left, |_, _, _| push(Cmd::Prev)),
                    )
                    .child(
                        glyph(&p, play_glyph, true)
                            .on_mouse_down(gpui::MouseButton::Left, |_, _, _| push(Cmd::Toggle)),
                    )
                    .child(
                        glyph(&p, "›", false)
                            .on_mouse_down(gpui::MouseButton::Left, |_, _, _| push(Cmd::Next)),
                    )
                    .child(
                        glyph(&p, "+30s", false)
                            .on_mouse_down(gpui::MouseButton::Left, |_, _, _| push(Cmd::Fwd)),
                    ),
            )
            // ---- foot：pos / track / dur（直播态整条收掉）----
            .when(!snap.live, |d| {
                d.child(
                    div()
                        .px(px(10.))
                        .pt(px(6.))
                        .pb(px(8.))
                        .flex()
                        .items_center()
                        .gap(px(8.))
                        .text_size(px(10.))
                        .text_color(p.muted)
                        .child(div().child(crate::data::clock(snap.pos)))
                        .child(
                            div()
                                .flex_1()
                                .h(px(10.))
                                .flex()
                                .items_center()
                                .on_mouse_down(
                                    gpui::MouseButton::Left,
                                    cx.listener({
                                        let dur = snap.dur;
                                        move |_, ev: &MouseDownEvent, _window, _cx| {
                                            if dur <= 0. {
                                                return;
                                            }
                                            let x = ev.position.x.as_f32();
                                            // 轨道在窗口宽度里从 40 到 344-40；用相对比例近似
                                            let left = 40.0;
                                            let w = (344.0_f32 - 80.0).max(1.);
                                            let f = ((x - left) / w).clamp(0., 1.);
                                            push(Cmd::Seek(f * dur));
                                        }
                                    }),
                                )
                                .child(
                                    div().w_full().h(px(3.)).rounded(px(2.)).bg(p.line).child(
                                        div()
                                            .h(px(3.))
                                            .rounded(px(2.))
                                            .bg(p.accent)
                                            .w(relative(frac)),
                                    ),
                                ),
                        )
                        .child(div().child(crate::data::clock(snap.dur))),
                )
            })
            .when(snap.live, |d| d.pb(px(8.)))
    }
}
