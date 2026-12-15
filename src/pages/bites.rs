//! 片段库页（真壳 `builtin-plugins/soundbite/main.js` 的 `page:soundbite`）。
//!
//! 版式照真壳：报头（SOUNDBITE / 片段库 / N 个片段 · 文件在应用数据目录 clips/ 下）
//! + 一个卡容器；每条四段（`M:SS → M:SS` + 时长·大小 / 标题 / 路径 / 复制路径·删除）。
//!
//! 空态两段文案逐字对齐。

use gpui::prelude::*;
use gpui::*;

use crate::app::{AppState, short};
use crate::pages::{MONO, empty_card};
use crate::theme::{Kind, Palette};
use crate::ui;

impl AppState {
    pub(in crate::pages) fn page_bites(&mut self, p: &Palette, cx: &mut Context<Self>) -> Div {
        let items = self.library.bites.clone();
        let sub = self.bites_subtitle();
        let head = if p.kind == Kind::Console {
            Self::con_head(p, "SOUNDBITE", "片段库", &sub, div())
        } else {
            ui::page_head(p, "SOUNDBITE", "片段库", &sub, div())
        };
        let pad = if p.kind == Kind::Console { 26. } else { 0. };

        if items.is_empty() {
            let empty = if p.kind == Kind::Console {
                Self::con_empty(p, crate::app::soundbite::BITES_EMPTY_HINT, None, 240., 20.)
            } else {
                empty_card(p, crate::app::soundbite::BITES_EMPTY_HINT)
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

        for (i, b) in items.iter().enumerate() {
            let path = b.path.clone();
            let path2 = b.path.clone();
            let id = b.id.clone();
            let span = format!(
                "{} → {}",
                crate::app::soundbite::clock_label(b.t),
                crate::app::soundbite::clock_label(b.end)
            );
            let meta = format!(
                "{} · {}",
                crate::app::soundbite::clock_label(b.seconds),
                crate::app::soundbite::bytes_label(b.bytes)
            );
            let ghost = |p: &Palette, key: String, label: &str| {
                div()
                    .id(key.clone())
                    .flex()
                    .child(crate::motion::hover_fade(
                        key, p.line, p.line2, p.muted, p.ink,
                    )(
                        div()
                            .h(px(26.))
                            .px(px(10.))
                            .flex()
                            .items_center()
                            .rounded(p.r(4.))
                            .border_1()
                            .border_color(p.line)
                            .text_size(px(11.))
                            .text_color(p.muted)
                            .cursor_pointer()
                            .child(label.to_string()),
                    ))
            };
            list =
                list.child(
                    div()
                        .id(format!("sbt-{}", i))
                        .flex()
                        .items_start()
                        .gap(px(14.))
                        .py(px(12.))
                        .px(px(if p.kind == Kind::Console { 14. } else { 0. }))
                        .when(p.kind != Kind::Console, |d| {
                            d.border_b_1().border_color(p.line2)
                        })
                        .when(p.kind == Kind::Console && i > 0, |d| {
                            d.border_t_1().border_color(p.line2)
                        })
                        .child(
                            div()
                                .w(px(120.))
                                .flex_none()
                                .flex()
                                .flex_col()
                                .gap(px(2.))
                                .child(
                                    div()
                                        .font_family(MONO)
                                        .text_size(px(11.5))
                                        .text_color(p.ink)
                                        .child(span),
                                )
                                .child(
                                    div()
                                        .font_family(MONO)
                                        .text_size(px(9.5))
                                        .text_color(p.muted)
                                        .child(meta),
                                ),
                        )
                        .child(
                            div()
                                .flex()
                                .flex_col()
                                .flex_1()
                                .min_w_0()
                                .gap(px(3.))
                                .child(
                                    div()
                                        .text_size(px(12.5))
                                        .text_color(p.ink)
                                        .child(short(&b.title, 90)),
                                )
                                .child(
                                    div()
                                        .font_family(MONO)
                                        .text_size(px(9.5))
                                        .text_color(p.dim)
                                        .overflow_hidden()
                                        .whitespace_nowrap()
                                        .text_ellipsis()
                                        .child(b.path.clone()),
                                ),
                        )
                        .child(
                            div()
                                .flex()
                                .items_center()
                                .gap(px(6.))
                                .child(ghost(p, format!("sbt-copy-{i}"), "复制路径").on_click(
                                    cx.listener(move |this, _, _, cx| {
                                        this.bite_copy_path(&path, cx);
                                    }),
                                ))
                                .child(ghost(p, format!("sbt-del-{i}"), "删除").on_click(
                                    cx.listener(move |this, _, _, cx| {
                                        this.bite_remove(&id, cx);
                                    }),
                                )),
                        ),
                );
            let _ = path2;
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
}
