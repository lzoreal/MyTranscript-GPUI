//! 单集页「单集思维导图」面板：根 → 章节/段落 → 关键句，点任意节点跳到时间点，
//! 右上角可导出 SVG（`out/mindmap-<集id>.svg`）。只负责画，数据在 `app/mindmap.rs`。

use crate::app::{AppState, short};
use crate::theme::Palette;
use crate::ui;
use gpui::prelude::*;
use gpui::{Context, Div, div, px};
use mt_core::ask::clock_label;

impl AppState {
    pub fn mindmap_panel(&mut self, p: &Palette, cx: &mut Context<Self>) -> Div {
        let map = self.mindmap_data();
        let head = div()
            .flex()
            .items_center()
            .justify_between()
            .gap(px(10.))
            .mb(px(8.))
            .child(
                div()
                    .flex()
                    .items_baseline()
                    .gap(px(10.))
                    .child(
                        div()
                            .text_size(px(13.))
                            .font_weight(gpui::FontWeight::SEMIBOLD)
                            .text_color(p.ink)
                            .child("单集思维导图"),
                    )
                    .child(
                        div()
                            .text_size(px(11.))
                            .text_color(p.muted)
                            .child("章节/段落 → 关键句，点节点跳转"),
                    ),
            )
            .child(
                div()
                    .flex()
                    .items_center()
                    .gap(px(8.))
                    .child(
                        ui::pill_button(self.rt.motion(), p, "复制大纲", false)
                            .id("mindmap-copy")
                            .tooltip(ui::tip(
                                "把导图复制为 Markdown 大纲（可粘进 Obsidian / 笔记）",
                            ))
                            .on_click(cx.listener(|this, _, _, cx| this.mindmap_copy_md(cx))),
                    )
                    .child(
                        ui::pill_button(self.rt.motion(), p, "导出 SVG", false)
                            .id("mindmap-export")
                            .tooltip(ui::tip("导出矢量 SVG 到导出目录"))
                            .on_click(cx.listener(|this, _, _, cx| this.mindmap_export(cx))),
                    ),
            );

        let mut body = div().flex().flex_col().gap(px(6.));
        body = body.child(
            div().id("mm-root").child(
                div()
                    .flex()
                    .items_center()
                    .gap(px(8.))
                    .px(px(10.))
                    .py(px(8.))
                    .rounded(p.r(8.))
                    .border_1()
                    .border_color(p.accent)
                    .child(
                        div()
                            .text_size(px(12.5))
                            .font_weight(gpui::FontWeight::SEMIBOLD)
                            .text_color(p.ink)
                            .child(short(&map.title, 60)),
                    ),
            ),
        );
        if map.branches.is_empty() {
            body = body.child(
                div()
                    .mt(px(6.))
                    .text_size(px(11.5))
                    .text_color(p.muted)
                    .child("这一集还没有章节或文字稿，暂时画不出导图。"),
            );
        }
        // 播放位置所在的分支/关键句加亮，边听边看时知道自己在导图的哪一段。
        let now = self.library.elapsed();
        let active_b = map.branches.iter().rposition(|b| b.t as f32 <= now);
        for (i, b) in map.branches.iter().enumerate() {
            let bt = b.t as f32;
            let on_b = active_b == Some(i);
            let active_c = if on_b {
                b.children.iter().rposition(|c| c.t <= now as f64)
            } else {
                None
            };
            let mut block = div()
                .flex()
                .flex_col()
                .gap(px(4.))
                .pl(px(12.))
                .ml(px(8.))
                .border_l_1()
                .border_color(if on_b { p.accent } else { p.line })
                .py(px(4.))
                .child(
                    div()
                        .id(format!("mm-b-{i}"))
                        .flex()
                        .items_center()
                        .gap(px(8.))
                        .cursor_pointer()
                        .text_color(if on_b {
                            p.accent.into()
                        } else {
                            self.rt
                                .motion()
                                .hover_color(format!("mm-b-{i}"), p.ink, p.accent)
                        })
                        .child(
                            self.rt
                                .motion()
                                .hover_probe(format!("mm-b-{i}"), format!("mm-b-{i}")),
                        )
                        .children(on_b.then(|| {
                            div()
                                .flex_none()
                                .text_size(px(9.))
                                .text_color(p.accent)
                                .child("▶")
                        }))
                        .child(
                            div()
                                .flex_none()
                                .font_family("Consolas")
                                .text_size(px(10.5))
                                .text_color(p.accent)
                                .child(clock_label(b.t)),
                        )
                        .child(div().text_size(px(12.5)).child(short(&b.label, 48)))
                        .on_click(cx.listener(move |this, _, _, cx| this.ask_jump(bt as f64, cx))),
                );
            for (k, c) in b.children.iter().enumerate() {
                let ct = c.t;
                let on_c = active_c == Some(k);
                block = block.child(
                    div()
                        .id(format!("mm-c-{i}-{k}"))
                        .flex()
                        .items_baseline()
                        .gap(px(8.))
                        .pl(px(72.))
                        .cursor_pointer()
                        .text_color(if on_c {
                            p.accent.into()
                        } else {
                            self.rt
                                .motion()
                                .hover_color(format!("mm-c-{i}-{k}"), p.muted, p.accent)
                        })
                        .child(
                            self.rt
                                .motion()
                                .hover_probe(format!("mm-c-{i}-{k}"), format!("mm-c-{i}-{k}")),
                        )
                        .child(
                            div()
                                .flex_none()
                                .font_family("Consolas")
                                .text_size(px(10.))
                                .text_color(p.dim)
                                .child(clock_label(c.t)),
                        )
                        .child(div().text_size(px(11.5)).child(short(&c.label, 52)))
                        .on_click(cx.listener(move |this, _, _, cx| this.ask_jump(ct, cx))),
                );
            }
            body = body.child(block);
        }

        let mut panel = div().flex().flex_col().mt(px(14.));
        if !p.pack.poster() {
            panel = panel
                .p(px(14.))
                .border_1()
                .border_color(p.line)
                .rounded(p.r(12.))
                .bg(p.card_overlay_bg());
            panel = super::island_glass(p, panel);
        }
        panel.child(head).child(body)
    }
}
