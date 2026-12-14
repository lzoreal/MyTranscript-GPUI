//! 收件箱 / 收藏 / 书签 / 笔记 / 模式 / 统计 六个次级页面。

use super::super::*;
use crate::app::{AppState, NoteItem, Page, short};
use crate::data::{Episode, clock};
use crate::icons;
use crate::theme::{Kind, Palette};
use crate::ui::{self};
use gpui::{Div, FontWeight, IntoElement, div, px, rgba};
use mt_core::time::{fmt_hours, ymd};

impl AppState {
    pub(in crate::pages) fn page_inbox(
        &mut self,
        p: &Palette,
        cx: &mut gpui::Context<Self>,
    ) -> Div {
        if p.kind == Kind::Console {
            return self.inbox_console(p, cx);
        }
        let eps = self
            .library
            .episodes
            .iter()
            .take(6)
            .cloned()
            .collect::<Vec<_>>();
        let read = self.library.inbox_read;
        let head = ui::page_head(
            p,
            "INBOX",
            "收件箱",
            "订阅节目的新单集先落到这里，听过就自动归档。",
            div()
                .flex()
                .items_center()
                .gap(px(12.))
                .child(
                    div()
                        .id("inbox-read")
                        .text_size(px(10.5))
                        .text_color(p.accent2)
                        .cursor_pointer()
                        .child("全部标为已读")
                        .on_click(cx.listener(|this, _, _, cx| {
                            this.library.inbox_read = true;
                            cx.notify();
                        })),
                )
                .child(
                    div()
                        .text_size(px(10.5))
                        .text_color(p.muted)
                        .child(if read {
                            "0 条未读".to_string()
                        } else {
                            "4 条未读".to_string()
                        }),
                ),
        );
        let mut list = div().flex().flex_col().mt(px(6.));
        for (i, ep) in eps.iter().enumerate() {
            let ep2 = ep.clone();
            let unread = !read && i < 4;
            list = list.child(
                div()
                    .id(format!("inbox-{}", ep.id))
                    .flex()
                    .items_center()
                    .gap(px(12.))
                    .h(px(62.))
                    .border_b_1()
                    .border_color(p.line2)
                    .relative()
                    .cursor_pointer()
                    .when(unread, |el| el.bg(p.wash()))
                    .child(crate::motion::hover_wash(
                        format!("inbox-{}", ep.id),
                        gpui::Hsla::from(p.wash()),
                        px(0.),
                    ))
                    .on_click(cx.listener(move |this, _, _, cx| {
                        this.play_episode(ep2.clone(), cx);
                    }))
                    .child(div().size(px(6.)).rounded_full().bg(if unread {
                        p.accent2
                    } else {
                        p.line
                    }))
                    .child(ui::cover(ui::initial_of(&ep.show), 36., &ep.slug, 4.))
                    .child(
                        div()
                            .flex()
                            .flex_col()
                            .flex_1()
                            .min_w_0()
                            .child(
                                div()
                                    .font_family(p.font())
                                    .text_size(px(12.5))
                                    .font_weight(if unread {
                                        FontWeight::MEDIUM
                                    } else {
                                        FontWeight::NORMAL
                                    })
                                    .child(short(&ep.title, 50)),
                            )
                            .child(
                                div()
                                    .text_size(px(9.5))
                                    .text_color(p.muted)
                                    .child(format!("{} · {}", ep.show, ep.date)),
                            ),
                    )
                    .child(icons::icon("chevron_right", 12., p.muted)),
            );
        }
        div().flex().flex_col().child(head).child(list)
    }
    // —— 统计 ——
}
