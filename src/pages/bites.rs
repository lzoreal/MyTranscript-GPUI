//! 片段库页（真壳 `builtin-plugins/soundbite/main.js` 的 `page:soundbite`）。
//!
//! 版式照真壳：`page-head`（SOUNDBITE / 片段库 / N 个片段…）+ 一个 `card card-pad`；
//! 每条自上而下：meta（`M:SS → M:SS` + 时长·大小）/ 标题 14px / 路径 11px / 两个 ghost 按钮。
//! 空态是卡内一行 muted 文案（不是虚线框）。

use gpui::prelude::*;
use gpui::*;

use crate::app::{AppState, Page, short};
use crate::theme::Palette;
use crate::ui;

impl AppState {
    pub(in crate::pages) fn page_bites(&mut self, p: &Palette, cx: &mut Context<Self>) -> Div {
        let items = self.library.bites().clone();
        let sub = self.bites_subtitle();
        let head = ui::page_head(p, "SOUNDBITE", "片段库", &sub, div());

        let mut card = div()
            .w_full()
            .flex()
            .flex_col()
            // AES-01：海报墙「去容器」——外层卡不留底/描边/圆角/内距，行直接落在暗房底上。
            .when(!p.pack.poster(), |d| {
                d.p(px(18.))
                    .border_1()
                    .border_color(p.surface_line())
                    .rounded(p.card_r())
                    .bg(p.surface())
            });

        if items.is_empty() {
            let empty_text = format!("还没有片段。{}", crate::app::soundbite::BITES_EMPTY_HINT);
            card = Self::con_empty(
                p,
                &empty_text,
                Some(
                    div()
                        .flex()
                        .items_center()
                        .gap(px(8.))
                        .child(
                            ui::pill_button(self.rt.motion(), p, "去下载管理", false)
                                .id("sbt-go-dl")
                                .on_click(cx.listener(|this, _, _, cx| {
                                    this.go(Page::Downloads, cx);
                                })),
                        )
                        .child(
                            ui::pill_button(self.rt.motion(), p, "去播客库", false)
                                .id("sbt-go-lib")
                                .on_click(cx.listener(|this, _, _, cx| {
                                    this.go(Page::Library, cx);
                                })),
                        )
                        .into_any_element(),
                ),
                210.,
                14.,
            );
        } else {
            for (i, b) in items.iter().enumerate() {
                let path = b.path.clone();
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
                card = card.child(
                    div()
                        .id(format!("sbt-{}", i))
                        .flex()
                        .flex_col()
                        .py(px(12.))
                        .when(i > 0, |d| d.border_t_1().border_color(p.line))
                        .child(
                            div()
                                .flex()
                                .items_baseline()
                                .gap(px(10.))
                                .text_size(px(12.))
                                .child(
                                    div()
                                        .font_family("Consolas")
                                        .font_weight(FontWeight::SEMIBOLD)
                                        .text_color(p.ink)
                                        .child(span),
                                )
                                .child(div().text_color(p.muted).child(meta)),
                        )
                        .child(
                            div()
                                .mt(px(4.))
                                .mb(px(2.))
                                .text_size(px(14.))
                                .text_color(p.ink)
                                .child(short(&b.title, 90)),
                        )
                        .child(
                            div()
                                .mb(px(8.))
                                .text_size(px(11.))
                                .text_color(p.muted)
                                .overflow_hidden()
                                .child(b.path.clone()),
                        )
                        .child(
                            div()
                                .flex()
                                .items_center()
                                .gap(px(8.))
                                .child(
                                    ui::pill_button(self.rt.motion(), p, "复制路径", false)
                                        .id(format!("sbt-copy-{i}"))
                                        .on_click(cx.listener(move |this, _, _, cx| {
                                            this.bite_copy_path(&path, cx);
                                        })),
                                )
                                .child(
                                    ui::pill_button(self.rt.motion(), p, "删除", false)
                                        .id(format!("sbt-del-{i}"))
                                        .on_click(cx.listener(move |this, _, _, cx| {
                                            this.bite_remove(&id, cx);
                                        })),
                                ),
                        ),
                );
            }
        }

        div()
            .flex()
            .flex_col()
            .px(px(
                if p.kind == crate::theme::Kind::Console && !p.pack.poster() {
                    26.
                } else {
                    0.
                },
            ))
            .pt(px(
                if p.kind == crate::theme::Kind::Console && !p.pack.poster() {
                    26.
                } else {
                    0.
                },
            ))
            .pb(px(46.))
            .child(head)
            .child(card)
    }
}
