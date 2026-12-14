//! 摘录本页（真壳 `builtin-plugins/distill/main.js` 的 `page:distill`）。
//!
//! 版式照真壳：报头（DISTILL / 摘录本 / N 条摘录 · 点标题回到那一集）+ 右侧
//! 「⇧ 导出 JSON」「清空」+ 一个卡容器；每条三行（时间 + 节目名 / 原文 / 集名 + ✕）。
//! 空态两段文案逐字对齐。

use gpui::prelude::*;
use gpui::*;

use crate::app::{AppState, short, *};
use crate::pages::{MONO, empty_card};
use crate::theme::{Kind, Palette};
use crate::ui;

impl AppState {
    pub(in crate::pages) fn page_excerpts(&mut self, p: &Palette, cx: &mut Context<Self>) -> Div {
        let items = self.library.excerpts.clone();
        let n = items.len();
        let sub = if n > 0 {
            format!("{n} 条摘录 · 点标题回到那一集")
        } else {
            "还没有摘录。在播放器底部点「✂ 摘录」。".to_string()
        };
        let mut acts = div().flex().items_center().gap(px(8.));
        let btn0 = |p: &Palette, label: &str, primary: bool| {
            let key = format!("dx-btn-{label}");
            div()
                .id(key.clone())
                .flex()
                .child(crate::motion::hover_fade(
                    key,
                    if primary { p.accent } else { p.line },
                    p.accent_ink,
                    if primary { p.on_accent } else { p.muted },
                    if primary { p.on_accent } else { p.muted },
                )(
                    div()
                        .h(px(34.))
                        .px(px(13.))
                        .flex()
                        .items_center()
                        .gap(px(8.))
                        .border_1()
                        .border_color(if primary { p.accent } else { p.line })
                        .bg(if primary { p.accent } else { p.panel })
                        .text_color(if primary { p.on_accent } else { p.muted })
                        .text_size(px(12.))
                        .cursor_pointer()
                        .child(label.to_string()),
                ))
        };
        if n > 0 {
            acts = acts
                .child(
                    btn0(p, "⇧ 导出 JSON", false).on_click(cx.listener(|this, _, _, cx| {
                        this.excerpt_export(cx);
                        cx.notify();
                    })),
                )
                .child(
                    btn0(p, "清空", false).on_click(cx.listener(|this, _, _, cx| {
                        this.ui.excerpt_clear_ask = true;
                        cx.notify();
                    })),
                );
        }
        let head = if p.kind == Kind::Console {
            Self::con_head(p, "DISTILL", "摘录本", &sub, acts)
        } else {
            ui::page_head(p, "DISTILL", "摘录本", &sub, acts)
        };
        let pad = if p.kind == Kind::Console { 26. } else { 0. };

        if items.is_empty() {
            let empty = if p.kind == Kind::Console {
                Self::con_empty(p, "摘录会出现在这里，按节目分组显示。", None, 240., 20.)
            } else {
                empty_card(p, "摘录会出现在这里，按节目分组显示。")
            };
            return div()
                .flex()
                .flex_col()
                .px(px(pad))
                .pt(px(if p.kind == Kind::Console { 18. } else { 0. }))
                .pb(px(if p.kind == Kind::Console { 46. } else { 56. }))
                .child(head)
                .child(empty);
        }

        let mut list =
            div()
                .flex()
                .flex_col()
                .mt(px(if p.kind == Kind::Console { 20. } else { 10. }));
        list = list.when(p.kind == Kind::Console, |d| {
            d.border_1()
                .border_color(p.line)
                .rounded(p.r(10.))
                .bg(p.panel)
        });
        for (i, c) in items.iter().enumerate() {
            let ep = c.ep.clone();
            let secs = c.t;
            let del = c.id.clone();
            let mut meta = div().flex().items_center().gap(px(8.)).child(
                div()
                    .text_size(px(9.5))
                    .text_color(p.muted)
                    .child(c.show_name.clone()),
            );
            if !c.clip.is_empty() {
                meta = meta.child(
                    div()
                        .px(px(6.))
                        .py(px(1.))
                        .rounded(px(3.))
                        .border_1()
                        .border_color(p.line2)
                        .text_size(px(9.))
                        .text_color(p.accent)
                        .child("有声片段"),
                );
            }
            list = list.child(
                div()
                    .id(format!("dx-{}", i))
                    .flex()
                    .items_start()
                    .gap(px(14.))
                    .py(px(10.))
                    .px(px(if p.kind == Kind::Console { 14. } else { 0. }))
                    .when(p.kind != Kind::Console, |d| {
                        d.border_b_1().border_color(p.line2)
                    })
                    .relative()
                    .cursor_pointer()
                    .child(crate::motion::hover_wash(
                        format!("dx-{}", i),
                        gpui::Hsla::from(p.wash()),
                        px(0.),
                    ))
                    .child(
                        div()
                            .w(px(54.))
                            .flex_none()
                            .pt(px(1.))
                            .font_family(MONO)
                            .text_size(px(11.))
                            .text_color(p.muted)
                            .child(mt_core::clock(secs)),
                    )
                    .child(
                        div()
                            .flex()
                            .flex_col()
                            .flex_1()
                            .min_w_0()
                            .child(meta)
                            .child(
                                div()
                                    .mt(px(3.))
                                    .font_family(p.font())
                                    .text_size(px(12.5))
                                    .line_height(px(19.))
                                    .text_color(p.ink)
                                    .child(c.text.clone()),
                            )
                            .child(
                                div()
                                    .mt(px(4.))
                                    .flex()
                                    .items_center()
                                    .gap(px(8.))
                                    .child(
                                        div()
                                            .flex_1()
                                            .min_w_0()
                                            .text_size(px(10.))
                                            .text_color(p.muted)
                                            .child(short(&c.title, 60)),
                                    )
                                    .child(
                                        div()
                                            .id(format!("dx-del-{}", i))
                                            .relative()
                                            .text_size(px(10.5))
                                            .cursor_pointer()
                                            .text_color(crate::motion::hover_color(
                                                format!("dx-x-{}", i),
                                                p.muted,
                                                p.ink,
                                            ))
                                            .child(crate::motion::hover_probe(
                                                format!("dx-x-{}", i),
                                                format!("dx-x-{}", i),
                                            ))
                                            .child("✕")
                                            .on_click(cx.listener(move |this, _, _, cx| {
                                                this.excerpt_remove(&del, cx);
                                            })),
                                    ),
                            ),
                    )
                    .on_click(cx.listener(move |this, _, _, cx| {
                        this.excerpt_jump(&ep, secs, cx);
                    })),
            );
        }
        div()
            .flex()
            .flex_col()
            .px(px(pad))
            .pt(px(if p.kind == Kind::Console { 18. } else { 0. }))
            .pb(px(if p.kind == Kind::Console { 46. } else { 56. }))
            .child(head)
            .child(list)
    }

    /// 「清空全部摘录？」确认层（真壳用 `confirm()`，我们画一个同语义的小卡）。
    pub fn excerpt_clear_layer(&self, p: &Palette, cx: &mut Context<Self>) -> Option<AnyElement> {
        if !self.ui.excerpt_clear_ask {
            return None;
        }
        let btn1 = |p: &Palette, label: &str, primary: bool| {
            let key = format!("dx-ask-{label}");
            div()
                .id(key.clone())
                .flex()
                .child(crate::motion::hover_fade(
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
                .bg(gpui::Hsla::from(gpui::rgba(0x000000cc)))
                .on_mouse_down(
                    MouseButton::Left,
                    cx.listener(|this, _, _, cx| {
                        this.ui.excerpt_clear_ask = false;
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
                                        this.ui.excerpt_clear_ask = false;
                                        cx.notify();
                                    }),
                                )),
                        ),
                )
                .into_any_element(),
        )
    }
}
