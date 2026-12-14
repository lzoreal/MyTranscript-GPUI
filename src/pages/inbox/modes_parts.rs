//! 模式页的可复用块：卡片壳、分区标题、界面预览板。
//!
//! 这些块只依赖 `Palette`，不碰 `AppState`，所以放在自由函数里，
//! 让 `modes.rs` 只保留页面编排逻辑。

use super::super::*;
use crate::icons;
use crate::theme::Palette;
use crate::ui;
use gpui::{div, px, rgba};

pub(super) fn big_card(p: &Palette) -> Div {

            div()
                .flex()
                .flex_col()
                .gap(px(18.))
                .p(px(19.))
                .border_1()
                .border_color(p.line2)
                .bg(p.panel)
}

pub(super) fn indep_card(p: &Palette) -> Div {

            div()
                .flex()
                .flex_col()
                .gap(px(14.))
                .p(px(19.))
                .border_1()
                .border_color(p.line2)
                .bg(p.panel)
}

pub(super) fn sechead(p: &Palette, title: &str, note: &str) -> Div {

            div()
                .flex()
                .items_center()
                .justify_between()
                .h(px(26.))
                .child(
                    div()
                        .text_size(px(12.5))
                        .font_weight(FontWeight::SEMIBOLD)
                        .text_color(p.ink)
                        .child(title.to_string()),
                )
                .child(
                    div()
                        .text_size(px(10.5))
                        .text_color(p.dim)
                        .child(note.to_string()),
                )
}

pub(super) fn preview(p: &Palette, car: bool, on: bool) -> gpui::Stateful<Div> {

            let tint = if on { rgba(0xd8a33c1f) } else { p.bg };
            let inner = if car {
                div()
                    .flex()
                    .flex_col()
                    .items_center()
                    .justify_center()
                    .gap(px(16.))
                    .w_full()
                    .h(px(483.))
                    .flex_none()
                    .rounded(p.r(17.))
                    .bg(tint)
                    .child(
                        div()
                            .flex()
                            .items_center()
                            .justify_center()
                            .size(px(132.))
                            .rounded_full()
                            .bg(p.accent)
                            .child(icons::icon("play", 52., p.on_accent)),
                    )
                    .child(
                        div()
                            .text_size(px(13.))
                            .text_color(p.muted)
                            .child("大按钮 · 封面 96 · 芯片收起"),
                    )
            } else {
                // 真壳默认界面那张：外层淡色衬底，中间一块近黑的预览板
                div()
                    .flex()
                    .items_center()
                    .justify_center()
                    .w_full()
                    .h(px(483.))
                    .flex_none()
                    .rounded(p.r(17.))
                    .bg(tint)
                    .child(
                        div()
                            .flex()
                            .flex_col()
                            .justify_between()
                            .w(px(352.))
                            .h(px(440.))
                            .flex_none()
                            .p(px(18.))
                            .rounded(p.r(26.))
                            .bg(p.bg)
                            .child(
                                div()
                                    .flex()
                                    .gap(px(14.))
                                    .child(div().size(px(66.)).rounded(p.r(9.)).bg(p.line2))
                                    .child(
                                        div()
                                            .flex()
                                            .flex_col()
                                            .gap(px(9.))
                                            .pt(px(7.))
                                            .child(
                                                div()
                                                    .w(px(186.))
                                                    .h(px(10.))
                                                    .rounded(px(999.))
                                                    .bg(p.line),
                                            )
                                            .child(
                                                div()
                                                    .w(px(118.))
                                                    .h(px(8.))
                                                    .rounded(px(999.))
                                                    .bg(p.line2),
                                            ),
                                    ),
                            )
                            .child(
                                div()
                                    .flex()
                                    .items_center()
                                    .gap(px(7.))
                                    .child(ui::chip(p, "−15″", false))
                                    .child(ui::chip(p, "播放", true))
                                    .child(ui::chip(p, "+30″", false))
                                    .child(ui::chip(p, "1×", false))
                                    .child(ui::chip(p, "EN", false)),
                            )
                            .child(
                                div()
                                    .w_full()
                                    .child(
                                        div()
                                            .h(px(5.))
                                            .w_full()
                                            .rounded(px(999.))
                                            .bg(p.line2)
                                            .child(
                                                div()
                                                    .h(px(5.))
                                                    .w(px(120.))
                                                    .rounded(px(999.))
                                                    .bg(p.accent),
                                            ),
                                    )
                                    .child(
                                        div()
                                            .flex()
                                            .justify_between()
                                            .mt(px(8.))
                                            .child(
                                                div()
                                                    .font_family(MONO)
                                                    .text_size(px(10.))
                                                    .text_color(p.dim)
                                                    .child("12:04"),
                                            )
                                            .child(
                                                div()
                                                    .font_family(MONO)
                                                    .text_size(px(10.))
                                                    .text_color(p.dim)
                                                    .child("39:53"),
                                            ),
                                    ),
                            ),
                    )
            };
            inner.id("listen-preview")
}

