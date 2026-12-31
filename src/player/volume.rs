//! 播放器内嵌的紧凑音量控件：静音按钮 + 分段音量条。
//!
//! 参数与工具抽屉（`drawer_tools.rs` 的「声音与识别」段）共用同一套状态：
//! `rt.muted()` / `rt.volume()`，写入走 `set_volume` / `toggle_mute`。
//! 各个宿主（全屏电台、阅读页 dock、覆盖层 dock、迷你播放器）传不同的 `key`，
//! 避免元素 id 与 hover 表互相抢占。
use crate::app::AppState;
use crate::icons;
use crate::theme::Palette;
use crate::ui;
use gpui::prelude::*;
use gpui::{Context, Div, MouseButton, div, px};

impl AppState {
    /// 静音按钮：静音时喇叭图标染主题警示色，并给出「已静音」tooltip。
    pub(crate) fn mute_button(
        &self,
        p: &Palette,
        cx: &mut Context<Self>,
        key: &str,
        size: f32,
        bordered: bool,
    ) -> gpui::Stateful<Div> {
        let muted = self.rt.muted();
        let mut btn = div()
            .id(format!("{key}-mute"))
            .flex_none()
            .size(px(size))
            .rounded_full()
            .flex()
            .items_center()
            .justify_center()
            .cursor_pointer()
            .tooltip(ui::tip(if muted {
                "已静音，点击取消（M）"
            } else {
                "静音（M）"
            }))
            .on_click(cx.listener(|this, _, _, cx| {
                cx.stop_propagation();
                this.toggle_mute(cx);
            }))
            .child(icons::icon(
                "speaker",
                size * 0.44,
                if muted { p.status() } else { p.muted },
            ));
        if bordered {
            btn = btn.border_1().border_color(if muted {
                p.status().opacity(0.45)
            } else {
                p.line2
            });
        }
        btn
    }

    /// 迷你播放器里的静音入口：静音时在喇叭旁补一个「已静音」文字标记，
    /// 让收起播放器后仍能一眼看出当前是静音状态。
    pub(crate) fn mini_mute(&self, p: &Palette, cx: &mut Context<Self>, key: &str) -> Div {
        let muted = self.rt.muted();
        div()
            .flex_none()
            .flex()
            .items_center()
            .gap(px(5.))
            .child(self.mute_button(p, cx, key, 26., false))
            .when(muted, |d| {
                d.child(
                    div()
                        .text_size(crate::ui::fs(10.))
                        .text_color(p.status())
                        .child("已静音"),
                )
            })
    }

    /// 紧凑音量条：静音按钮 + 20 格可点音量条（宽 `width`）。
    pub(crate) fn volume_inline(
        &self,
        p: &Palette,
        cx: &mut Context<Self>,
        key: &'static str,
        width: f32,
        bordered: bool,
    ) -> Div {
        let muted = self.rt.muted();
        let pct = self.rt.volume().clamp(0., 1.);
        let mut steps = div()
            .absolute()
            .left_0()
            .top_0()
            .size_full()
            .flex()
            .items_center();
        for i in 0..=20 {
            let frac = i as f32 / 20.;
            steps = steps.child(
                div()
                    .id(format!("{key}-vol-{i}"))
                    .flex_1()
                    .h_full()
                    .cursor_pointer()
                    .on_mouse_down(
                        MouseButton::Left,
                        cx.listener(|_, _, _, cx| cx.stop_propagation()),
                    )
                    .on_click(cx.listener(move |this, _, _, cx| {
                        this.set_volume(frac);
                        cx.notify();
                    })),
            );
        }
        let track = div()
            .id(format!("{key}-track"))
            .relative()
            .w(px(width))
            .h(px(18.))
            .flex()
            .items_center()
            .tooltip(ui::tip(if muted {
                "已静音（M 取消）"
            } else {
                "音量"
            }))
            .child(
                div()
                    .absolute()
                    .left_0()
                    .right_0()
                    .h(px(3.))
                    .rounded_full()
                    .bg(p.track),
            )
            .child(
                div()
                    .absolute()
                    .left_0()
                    .h(px(3.))
                    .w(px(width * pct))
                    .rounded_full()
                    .bg(if muted { p.dim } else { p.accent_ink }),
            )
            .child(
                div()
                    .absolute()
                    .left(px((width * pct - 4.5).clamp(0., (width - 9.).max(0.))))
                    .size(px(9.))
                    .rounded_full()
                    .bg(if muted { p.muted } else { p.accent_ink }),
            )
            .child(steps);
        div()
            .flex()
            .items_center()
            .gap(px(8.))
            .child(self.mute_button(p, cx, key, 26., bordered))
            .child(track)
    }
}
