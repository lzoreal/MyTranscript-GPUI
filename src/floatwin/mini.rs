//! 迷你窗视图：快照 → 344×132 无边框置顶窗口（真壳 `mini.html` 的 1:1 形态）。
//!
//! 只读快照、只发命令，不持有播放器状态；数据从 [`super::Snap`] / [`super::CMDS`] 来。

use super::*;

pub struct Mini {
    _tick: Task<()>,
    /// 封面缓存句柄（迷你窗是独立窗口，从主窗拿一份克隆）
    art: crate::art::Art,
    /// 动效表句柄（迷你窗自己的 tick 推 hover 渐变用）
    motion: crate::motion::Motion,
    /// 上一次按字幕开关算出的窗口高（真壳 `mini_fit` 的等价物）
    last_h: f32,
}

/// 真壳 `always_on_top + skip_taskbar` 在 gpui 的 WindowOptions 里没有对应项，
/// 这里在首帧按标题找到本进程的迷你窗 HWND，补上 `WS_EX_TOOLWINDOW`（不进任务栏）
/// 与 `HWND_TOPMOST`（置顶）。只在 Windows 生效，其它平台是空实现。
// 记录已去边框/置顶的 HWND，而不是布尔值：关掉迷你窗再开是新 HWND，
// 布尔值永不复位会让第二个窗口带着系统标题栏、出现在任务栏里。
#[cfg(windows)]
static PINNED: std::sync::atomic::AtomicIsize = std::sync::atomic::AtomicIsize::new(0);

#[cfg(windows)]
fn pin_mini() {
    // `AtomicBool` / `Ordering` 已由文件头的 `use super::*` 带进来，不再重复导入
    use windows_sys::Win32::Foundation::{BOOL, HWND, LPARAM, RECT};
    use windows_sys::Win32::System::Threading::GetCurrentProcessId;
    use windows_sys::Win32::UI::WindowsAndMessaging::{
        EnumWindows, GWL_EXSTYLE, GWL_STYLE, GetWindowLongPtrW, GetWindowRect, GetWindowTextW,
        GetWindowThreadProcessId, HWND_TOPMOST, IsWindowVisible, SWP_FRAMECHANGED, SWP_NOACTIVATE,
        SWP_NOMOVE, SWP_NOSIZE, SetWindowLongPtrW, SetWindowPos, WS_CAPTION, WS_EX_APPWINDOW,
        WS_EX_TOOLWINDOW, WS_MAXIMIZEBOX, WS_MINIMIZEBOX, WS_POPUP, WS_SYSMENU, WS_THICKFRAME,
        WS_VISIBLE,
    };

    struct Found(HWND);
    /// # Safety
    ///
    /// 只能当 `EnumWindows` 的回调用：`lparam` 必须是下面 `EnumWindows` 调用传进去的
    /// `&mut Found`，引用在枚举期间有效（同步回调）。
    unsafe extern "system" fn cb(hwnd: HWND, lparam: LPARAM) -> BOOL {
        // SAFETY: lparam 是下层 EnumWindows 里 &mut found 的地址，枚举期间独占且有效。
        let out = unsafe { &mut *(lparam as *mut Found) };
        let mut pid = 0u32;
        // SAFETY: hwnd 由系统枚举给出；pid 是栈上局部变量。
        unsafe { GetWindowThreadProcessId(hwnd, &mut pid) };
        // SAFETY: 两个 API 对任意句柄值都安全（无效句柄返回 0），不解引用。
        if pid != unsafe { GetCurrentProcessId() } || unsafe { IsWindowVisible(hwnd) } == 0 {
            return 1;
        }
        // 标题优先（gpui 会用 TitlebarOptions.title 设窗口标题），找不到再按尺寸兜底
        let mut buf = [0u16; 64];
        // SAFETY: 目标缓冲区是栈上 [u16; 64]，容量如实传给 API（含结尾 NUL），
        // 返回值 n 已夹到 len 内再用（下面切片也用 [..n]）。
        let n = unsafe { GetWindowTextW(hwnd, buf.as_mut_ptr(), buf.len() as i32) };
        if n > 0 && String::from_utf16_lossy(&buf[..n as usize]) == "MyTranscript mini" {
            out.0 = hwnd;
            return 0;
        }
        // SAFETY: RECT 是四个 i32 的 POD，全 0 就是合法值（zeroed 不会构造出非法位模式）。
        let mut r: RECT = unsafe { std::mem::zeroed() };
        // SAFETY: &mut r 指向上面已初始化的栈变量，API 只写它。
        unsafe { GetWindowRect(hwnd, &mut r) };
        let (w, h) = (r.right - r.left, r.bottom - r.top);
        if (240..700).contains(&w) && (100..400).contains(&h) {
            out.0 = hwnd;
            return 0;
        }
        1
    }
    let mut found = Found(std::ptr::null_mut());
    // SAFETY: 回调与 &mut found 都是活到调用返回的栈数据；EnumWindows 同步遍历且不保存它们。
    unsafe {
        EnumWindows(Some(cb), &mut found as *mut _ as LPARAM);
    }
    if found.0.is_null() {
        return;
    }
    if PINNED.load(Ordering::Relaxed) == found.0 as isize {
        // 同一个窗口已去边框/置顶：只轻轻重申一次 z-order，不重复 FRAMECHANGED（会打断呈现）
        // SAFETY: found.0 是刚枚举到的本进程窗口句柄（非空已判）；只调 z-order，不传任何指针。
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
    // SAFETY: found.0 是本进程窗口的有效句柄；这几个调用只读写窗口样式位与 z-order，
    // 不碰任何外部内存。样式改动后必须重设窗口位置才会生效（下面那次 SetWindowPos 就是干这个）。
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
        PINNED.store(found.0 as isize, Ordering::Relaxed);
    }
}

#[cfg(not(windows))]
fn pin_mini() {}

pub(super) fn unpin() {
    #[cfg(windows)]
    PINNED.store(0, Ordering::Relaxed);
}

impl Mini {
    pub fn new(
        cx: &mut Context<Self>,
        art: crate::art::Art,
        motion: crate::motion::Motion,
    ) -> Self {
        // hover 渐变由主窗的 16ms 驱动统一推进；这里只按常规节奏重绘快照。
        // 以前这里也在调 anim.advance：两个窗口共享同一张表时，主窗 hover 会被
        // mini 的 16ms 循环再推进一遍（双倍速），所以把推进权收给主窗驱动。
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
        let id = cx.entity_id();
        if !motion.has_waker(id) {
            let weak = cx.entity().downgrade();
            motion.bind_waker(
                id,
                std::sync::Arc::new(move |app: &mut gpui::App| {
                    let _ = weak.update(app, |_, cx| cx.notify());
                }),
            );
        }
        Self {
            _tick: tick,
            art,
            motion,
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
        .text_size(crate::ui::fs(11.))
        .text_color(if on { p.ink } else { p.soft })
        .child(s.to_string())
}

impl Render for Mini {
    fn render(&mut self, window: &mut Window, cx: &mut Context<Self>) -> impl IntoElement {
        if !OPEN.load(Ordering::Relaxed) {
            // 关窗竞态兜底：open() 之后首帧前已被关掉时不能让窗口成为孤儿。
            window.remove_window();
        }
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
            .text_size(crate::ui::fs(13.));
        cover = match self.art.bitmap(&snap.seed) {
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
                    .text_size(crate::ui::fs(10.))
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
                                    .text_size(crate::ui::fs(10.))
                                    .when(!cap_on, |d| d.opacity(0.55))
                                    .child(self.motion.hover_wash(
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
                                    .text_size(crate::ui::fs(11.))
                                    .text_color(self.motion.hover_color(
                                        "fw-close",
                                        p.muted,
                                        crate::theme::tokens::white_solid(),
                                    ))
                                    .child(self.motion.hover_wash(
                                        "fw-close",
                                        gpui::Hsla::from(crate::theme::tokens::mini_red()),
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
                                    .text_size(crate::ui::fs(12.5))
                                    .font_weight(gpui::FontWeight::SEMIBOLD)
                                    .text_ellipsis()
                                    .whitespace_nowrap()
                                    .child(snap.title.clone()),
                            )
                            .child(
                                div()
                                    .mt(px(2.))
                                    .text_size(crate::ui::fs(10.5))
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
                                .text_size(crate::ui::fs(12.5))
                                .line_height(crate::ui::fs(17.5))
                                .text_color(p.ink)
                                .max_h(px(35.))
                                .overflow_hidden()
                                .child(snap.en.clone()),
                        )
                        .when(!snap.zh.trim().is_empty(), |d| {
                            d.child(
                                div()
                                    .mt(px(2.))
                                    .text_size(crate::ui::fs(11.))
                                    .line_height(crate::ui::fs(15.))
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
                        .text_size(crate::ui::fs(10.))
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
