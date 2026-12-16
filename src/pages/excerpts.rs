//! 摘录本页（真壳 `builtin-plugins/distill/main.js` 的 `page:distill`）。
//!
//! 版式照真壳：报头（DISTILL / 摘录本 / N 条摘录 · 点标题回到那一集）+ 右侧
//! 「⇧ 导出 JSON」「清空」+ 一个卡容器；每条三行（时间 + 节目名 / 原文 / 集名 + ✕）。
//! 空态两段文案逐字对齐。

use gpui::prelude::*;
use gpui::*;

use crate::app::{AppState, short};
use crate::theme::Palette;
use crate::ui;

impl AppState {
    pub(in crate::pages) fn page_excerpts(&mut self, p: &Palette, cx: &mut Context<Self>) -> Div {
        let items = self.library.excerpts().clone();
        let n = items.len();
        let sub = if n > 0 {
            format!("{n} 条摘录 · 点标题回到那一集")
        } else {
            "还没有摘录。在播放器底部点「✂ 摘录」。".to_string()
        };
        let mut acts = div().flex().items_center().gap(px(8.));
        if n > 0 {
            acts = acts
                .child(
                    ui::pill_button(self.rt.motion(), p, "⇧ 导出 JSON", false)
                        .id("dx-export")
                        .on_click(cx.listener(|this, _, _, cx| {
                            this.excerpt_export(cx);
                            cx.notify();
                        })),
                )
                .child(
                    ui::pill_button(self.rt.motion(), p, "清空", false)
                        .id("dx-clear")
                        .on_click(cx.listener(|this, _, _, cx| {
                            *this.ui.excerpt_clear_ask_mut() = true;
                            cx.notify();
                        })),
                );
        }
        let head = ui::page_head(p, "DISTILL", "摘录本", &sub, acts);

        let mut card = div()
            .w_full()
            .p(px(18.))
            .border_1()
            .border_color(p.line)
            .rounded(p.r(13.))
            .bg(p.panel)
            .flex()
            .flex_col();

        if items.is_empty() {
            card = card.child(
                div()
                    .text_size(px(12.5))
                    .line_height(px(21.))
                    .text_color(p.muted)
                    .child("摘录会出现在这里，按节目分组显示。"),
            );
        } else {
            for (i, c) in items.iter().enumerate() {
                let ep = c.ep.clone();
                let secs = c.t;
                let del = c.id.clone();
                let mut meta = div()
                    .flex()
                    .items_center()
                    .gap(px(8.))
                    .text_size(px(12.))
                    .child(
                        div()
                            .font_family("Consolas")
                            .font_weight(FontWeight::SEMIBOLD)
                            .text_color(p.ink)
                            .child(mt_core::clock(secs)),
                    )
                    .child(
                        div()
                            .text_color(p.muted)
                            .whitespace_nowrap()
                            .overflow_hidden()
                            .child(c.show_name.clone()),
                    );
                if !c.clip.is_empty() {
                    meta = meta.child(
                        div()
                            .px(px(7.))
                            .py(px(1.))
                            .rounded(px(999.))
                            .border_1()
                            .border_color(p.line)
                            .text_size(px(11.))
                            .text_color(p.muted)
                            .child("有声片段"),
                    );
                }
                card = card.child(
                    div()
                        .id(format!("dx-{}", i))
                        .flex()
                        .flex_col()
                        .py(px(9.))
                        .when(i > 0, |d| d.border_t_1().border_color(p.line))
                        .cursor_pointer()
                        .on_click(cx.listener(move |this, _, _, cx| {
                            this.excerpt_jump(&ep, secs, cx);
                        }))
                        .child(meta)
                        .child(
                            div()
                                .mt(px(4.))
                                .mb(px(2.))
                                .font_family(p.font())
                                .text_size(px(14.))
                                .line_height(px(21.5))
                                .text_color(p.ink)
                                .child(c.text.clone()),
                        )
                        .child(
                            div()
                                .flex()
                                .items_center()
                                .justify_between()
                                .gap(px(10.))
                                .text_size(px(12.))
                                .text_color(p.muted)
                                .child(
                                    div()
                                        .flex_1()
                                        .min_w(px(0.))
                                        .text_color(p.muted)
                                        .child(short(&c.title, 60)),
                                )
                                .child(
                                    div()
                                        .id(format!("dx-del-{}", i))
                                        .relative()
                                        .px(px(4.))
                                        .py(px(2.))
                                        .text_size(px(12.))
                                        .cursor_pointer()
                                        .text_color(self.rt.motion().hover_color(
                                            format!("dx-x-{}", i),
                                            p.muted,
                                            p.ink,
                                        ))
                                        .child(self.rt.motion().hover_probe(
                                            format!("dx-x-{}", i),
                                            format!("dx-x-{}", i),
                                        ))
                                        .child("✕")
                                        .on_click(cx.listener(move |this, _, _, cx| {
                                            cx.stop_propagation();
                                            this.excerpt_remove(&del, cx);
                                        })),
                                ),
                        ),
                );
            }
        }
        div()
            .flex()
            .flex_col()
            .px(px(if p.pack.poster() { 0. } else { 26. }))
            .pt(px(if p.pack.poster() { 0. } else { 26. }))
            .pb(px(46.))
            .child(head)
            .child(card)
    }

    /// 「清空全部摘录？」确认层（真壳用 `confirm()`，我们画一个同语义的小卡）。
    pub fn excerpt_clear_layer(&self, p: &Palette, cx: &mut Context<Self>) -> Option<AnyElement> {
        if !self.ui.excerpt_clear_ask() {
            return None;
        }
        let btn1 = |p: &Palette, label: &str, primary: bool| {
            let key = format!("dx-ask-{label}");
            div()
                .id(key.clone())
                .flex()
                .child(self.rt.motion().hover_fade(
                    key,
                    if primary { p.accent } else { p.line },
                    p.accent_ink,
                    if primary { p.on_accent } else { p.muted },
                    if primary { p.on_accent } else { p.muted },
                )(
                    div()
                        .h(px(32.))
                        .px(px(13.))
                        .flex()
                        .items_center()
                        .border_1()
                        .border_color(if primary { p.accent } else { p.line })
                        .bg(if primary { p.accent } else { p.panel })
                        .text_color(if primary { p.on_accent } else { p.muted })
                        .text_size(px(12.))
                        .cursor_pointer()
                        .child(label.to_string()),
                ))
        };
        Some(
            div()
                .id("dx-ask")
                .absolute()
                .top_0()
                .left_0()
                .size_full()
                .flex()
                .items_center()
                .justify_center()
                .bg(gpui::Hsla::from(crate::theme::tokens::black_80()))
                .on_mouse_down(
                    MouseButton::Left,
                    cx.listener(|this, _, _, cx| {
                        *this.ui.excerpt_clear_ask_mut() = false;
                        cx.notify();
                    }),
                )
                .child(
                    div()
                        .w(px(360.))
                        .flex()
                        .flex_col()
                        .rounded(p.r(10.))
                        .border_1()
                        .border_color(p.line)
                        .bg(p.panel)
                        .p(px(18.))
                        .on_mouse_down(
                            MouseButton::Left,
                            cx.listener(|_, _, _, cx| cx.stop_propagation()),
                        )
                        .child(
                            div()
                                .text_size(px(13.))
                                .font_weight(FontWeight::SEMIBOLD)
                                .text_color(p.bright)
                                .child("清空全部摘录？这个操作不能撤销。"),
                        )
                        .child(
                            div()
                                .mt(px(14.))
                                .flex()
                                .items_center()
                                .gap(px(8.))
                                .child(
                                    btn1(p, "清空", true).id("dx-ask-ok").on_click(
                                        cx.listener(|this, _, _, cx| this.excerpt_clear(cx)),
                                    ),
                                )
                                .child(btn1(p, "取消", false).id("dx-ask-no").on_click(
                                    cx.listener(|this, _, _, cx| {
                                        *this.ui.excerpt_clear_ask_mut() = false;
                                        cx.notify();
                                    }),
                                )),
                        ),
                )
                .into_any_element(),
        )
    }
}
