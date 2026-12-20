//! 收件箱 / 收藏 / 书签 / 笔记 / 模式 / 统计 六个次级页面。

use super::super::*;
use crate::app::{AppState, Page, short};
use crate::data::clock;
use crate::icons;
use crate::theme::{Kind, Palette};
use crate::ui::{self};
use gpui::{Div, div, px};

impl AppState {
    pub(in crate::pages) fn page_favorites(
        &mut self,
        p: &Palette,
        cx: &mut gpui::Context<Self>,
    ) -> Div {
        self.favorites_console(p, cx)
    }

    // —— 书签（真壳 `#page-bookmarks`）——

    /// 行结构照 `renderBookmarks()`：`ep-dur` 时间码 + `ep-body`（“句子” 大标题 /
    /// 节目 · 单集 · 译文 小字）+ 右侧 ✕ 删除；点整行跳回那集的该秒数。
    pub(in crate::pages) fn page_bookmarks(
        &mut self,
        p: &Palette,
        cx: &mut gpui::Context<Self>,
    ) -> Div {
        let con = p.kind == Kind::Console || p.pack.poster();
        let items = self.library.bookmarks().clone();
        let count = div()
            .text_size(px(11.))
            .text_color(p.muted)
            .child(format!("{} 条", items.len()));
        let head = if con {
            ui::page_head(
                p,
                "BOOKMARKS",
                "书签",
                "播放器里点 ☆ 收藏当前句，随时跳回。",
                div(),
            )
        } else {
            ui::page_head(
                p,
                "BOOKMARKS",
                "书签",
                "播放器里点 ☆ 收藏当前句，随时跳回。",
                count,
            )
        };
        let pad = if con && !p.pack.poster() { 26. } else { 0. };
        if items.is_empty() {
            let empty = if con {
                Self::con_empty(
                    p,
                    "还没有书签。播放时在字幕里点 ☆ 收藏当前句，或在播客库挑一集开始听。",
                    Some(
                        ui::pill_button(self.rt.motion(), p, "去播客库", false)
                            .id("bm-go-lib")
                            .on_click(cx.listener(|this, _, _, cx| this.go(Page::Library, cx)))
                            .into_any_element(),
                    ),
                    240.,
                    20.,
                )
            } else {
                empty_card(p, "还没有书签。播放时点 ☆ 收藏当前句。")
            };
            return div()
                .flex()
                .flex_col()
                .px(px(pad))
                .pt(px(if con && !p.pack.poster() { 26. } else { 0. }))
                .pb(px(if con { 46. } else { 56. }))
                .child(head)
                .child(empty);
        }
        let mut list = div()
            .flex()
            .flex_col()
            .mt(px(if con { 20. } else { 10. }))
            // AES-01：海报墙「去容器」——书签列表不留外层卡，行直接落在暗房底上。
            .when(con && !p.pack.poster(), |d| {
                // 真壳 `#bookmarkList.card.card-pad`：卡内 18px，行是 .ep-row（padding 8px 0）
                d.p(px(18.))
                    .border_1()
                    .border_color(p.surface_line())
                    .rounded(p.card_r())
                    .bg(p.surface())
            });
        for (n, b) in items.iter().enumerate() {
            let key = b.key.clone();
            let ep_id = b.ep.clone();
            let secs = b.t as f32;
            let del = b.id.clone();
            let sub = if b.zh.trim().is_empty() {
                format!("{} · {}", b.show, b.title).to_uppercase()
            } else {
                format!(
                    "{} · {} · {}",
                    b.show.to_uppercase(),
                    b.title.to_uppercase(),
                    b.zh
                )
            };
            list = list.child(
                div()
                    .id(format!("bm-{}", n))
                    .flex()
                    .items_center()
                    .gap(px(12.))
                    .py(px(8.))
                    .when(con, |d| {
                        d.px(px(0.)).when(n + 1 < items.len(), |r| {
                            r.border_b_1().border_color(p.line2)
                        })
                    })
                    .when(!con, |d| {
                        d.px(px(0.))
                            .min_h(px(64.))
                            .when(n + 1 < items.len(), |r| r.border_b_1().border_color(p.line))
                    })
                    .relative()
                    .cursor_pointer()
                    .child(self.rt.motion().hover_wash(
                        format!("bm-{}", n),
                        gpui::Hsla::from(p.wash()),
                        px(0.),
                    ))
                    .child(
                        div()
                            .flex_none()
                            .font_family("Consolas")
                            .text_size(px(11.))
                            .line_height(px(15.))
                            .text_color(p.muted)
                            .child(clock(secs)),
                    )
                    .child(
                        div()
                            .flex()
                            .flex_col()
                            .flex_1()
                            .min_w_0()
                            .child(
                                div()
                                    .font_family(p.font())
                                    .font_weight(gpui::FontWeight::MEDIUM)
                                    .text_size(px(if con { 15. } else { 12.5 }))
                                    .line_height(px(if con { 20. } else { 18. }))
                                    .text_color(p.ink)
                                    .overflow_hidden()
                                    .child(format!("“{}”", short(&b.en, 72))),
                            )
                            .child(
                                div()
                                    .mt(px(4.))
                                    .font_family("Consolas")
                                    .text_size(px(11.))
                                    .line_height(px(14.))
                                    .text_color(p.muted)
                                    .overflow_hidden()
                                    .child(sub),
                            ),
                    )
                    .child(
                        div()
                            .id(format!("bm-del-{}", n))
                            .relative()
                            .size(px(32.))
                            .flex_none()
                            .flex()
                            .items_center()
                            .justify_center()
                            .cursor_pointer()
                            .child(self.rt.motion().hover_wash(
                                format!("bm-x-{}", n),
                                gpui::Hsla::from(p.wash()),
                                p.r(8.),
                            ))
                            .child(icons::icon(
                                "x",
                                12.,
                                gpui::Rgba::from(self.rt.motion().hover_color(
                                    format!("bm-x-{}", n),
                                    p.muted,
                                    p.ink,
                                )),
                            ))
                            .tooltip(ui::tip("删除这条书签"))
                            .on_click(cx.listener(move |this, _, _, cx| {
                                cx.stop_propagation();
                                this.library.bookmarks_mut().retain(|b| b.id != del);
                                this.save();
                                cx.notify();
                            })),
                    )
                    .on_click(cx.listener(move |this, _, _, cx| {
                        let slug = key.clone();
                        if this.jump_to_bookmark(&slug, &ep_id, secs) {
                            cx.notify();
                        }
                    })),
            );
        }
        div()
            .flex()
            .flex_col()
            .px(px(pad))
            .pt(px(if con { 18. } else { 0. }))
            .pb(px(if con { 46. } else { 56. }))
            .child(head)
            .child(list)
    }

    // —— 笔记 ——

    pub(in crate::pages) fn page_notes(
        &mut self,
        p: &Palette,
        cx: &mut gpui::Context<Self>,
    ) -> Div {
        self.notes_console(p, cx)
    }

    // —— 收听模式 ——

    pub(in crate::pages) fn page_modes(
        &mut self,
        p: &Palette,
        cx: &mut gpui::Context<Self>,
    ) -> Div {
        self.modes_console(p, cx)
    }
}
