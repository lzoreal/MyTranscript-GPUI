//! 本地文件、下载、视频集这几类「列表型」页面。

use super::super::*;
use crate::app::{AppState, Page, short};
use crate::data::{Episode, clock, duration_label};
use crate::icons;
use crate::theme::Palette;
use crate::ui::{self};
use gpui::{AnyElement, Div, FontWeight, IntoElement, div, px, rgba};

impl AppState {
    pub(in crate::pages) fn downloads_console(
        &mut self,
        p: &Palette,
        cx: &mut gpui::Context<Self>,
    ) -> Div {
        let eps: Vec<Episode> = self
            .library
            .episodes
            .iter()
            .filter(|e| self.library.downloaded.contains(&e.id))
            .cloned()
            .collect();
        let shows: usize = {
            let mut set = std::collections::HashSet::new();
            for e in &eps {
                set.insert(e.show.clone());
            }
            set.len()
        };
        let head = Self::con_head(
            p,
            "OFFLINE LIBRARY",
            "下载管理",
            &format!(
                "{} 集 · {} 个节目 · 共 {} 分钟",
                eps.len(),
                shows,
                eps.iter().map(|e| e.seconds).sum::<u32>() / 60
            ),
            ui::pill_button(p, "⟳ 刷新", false)
                .id("dl-console-refresh")
                .on_click(cx.listener(|this, _, _, cx| {
                    this.toast("已重新核对离线文件", cx);
                })),
        );

        let field = div()
            .flex()
            .items_center()
            .gap(px(10.))
            .h(px(44.))
            .px(px(14.))
            .border_1()
            .border_color(p.line)
            .rounded(p.r(8.))
            .bg(p.bg)
            .child(icons::icon("search", 14., p.muted))
            .child(
                div()
                    .text_size(px(12.))
                    .text_color(p.dim)
                    .child("搜索节目或单集…"),
            );

        let mut card = div()
            .flex()
            .flex_col()
            .p(px(18.))
            .mt(px(20.))
            .border_1()
            .border_color(p.line)
            .rounded(p.r(10.))
            .bg(p.panel)
            .gap(px(10.))
            .child(field);

        if eps.is_empty() {
            card = card.child(
                div()
                    .flex()
                    .items_center()
                    .justify_center()
                    .h(px(180.))
                    .text_size(px(11.5))
                    .text_color(p.muted)
                    .child("还没有离线单集。在单集页点「下载」，整集音频与文字稿会存到本机。"),
            );
        } else {
            // 按节目分组：组头（封面 40 + 节目名 + 「N 集」）+ 单集行
            let mut groups: Vec<(String, Vec<Episode>)> = Vec::new();
            for e in &eps {
                if let Some(g) = groups.iter_mut().find(|(n, _)| *n == e.show) {
                    g.1.push(e.clone());
                } else {
                    groups.push((e.show.clone(), vec![e.clone()]));
                }
            }
            for (show, list) in groups {
                card = card.child(
                    div()
                        .flex()
                        .items_center()
                        .gap(px(12.))
                        .pt(px(10.))
                        .child(ui::cover(ui::initial_of(&show), 40., &show, 6.))
                        .child(
                            div()
                                .flex()
                                .flex_col()
                                .gap(px(3.))
                                .child(
                                    div()
                                        .text_size(px(14.))
                                        .font_weight(FontWeight::SEMIBOLD)
                                        .text_color(p.ink)
                                        .child(show.clone()),
                                )
                                .child(
                                    div()
                                        .text_size(px(10.5))
                                        .text_color(p.muted)
                                        .child(format!("{} 集", list.len())),
                                ),
                        ),
                );
                for ep in list {
                    let id = ep.id.clone();
                    card = card.child(
                        div()
                            .id(format!("dl-row-{}", ep.id))
                            .flex()
                            .items_center()
                            .gap(px(12.))
                            .h(px(56.))
                            .border_b_1()
                            .border_color(rgba(0xffffff0a))
                            .child(
                                div()
                                    .flex_1()
                                    .min_w(px(0.))
                                    .flex()
                                    .flex_col()
                                    .gap(px(3.))
                                    .child(
                                        div()
                                            .text_size(px(13.))
                                            .text_color(p.ink)
                                            .whitespace_nowrap()
                                            .overflow_hidden()
                                            .child(ep.title.clone()),
                                    )
                                    .child(
                                        div()
                                            .text_size(px(10.5))
                                            .text_color(p.muted)
                                            .child(format!("{} 分钟 · 已离线", ep.seconds / 60)),
                                    ),
                            )
                            .child(
                                div()
                                    .id(format!("dl-play-{}", id))
                                    .flex()
                                    .items_center()
                                    .gap(px(5.))
                                    .text_size(px(11.5))
                                    .text_color(p.soft)
                                    .relative()
                                    .cursor_pointer()
                                    .text_color(crate::motion::hover_color(
                                        format!("dl-play-{}", id),
                                        p.soft,
                                        p.accent_ink,
                                    ))
                                    .child(crate::motion::hover_probe(
                                        format!("dl-play-{}", id),
                                        format!("dl-play-{}", id),
                                    ))
                                    .child(icons::icon("play", 10., p.soft))
                                    .child("播放")
                                    .on_click(cx.listener({
                                        let ep = ep.clone();
                                        move |this, _, _, cx| {
                                            this.play_episode(ep.clone(), cx);
                                        }
                                    })),
                            )
                            .child(
                                div()
                                    .id(format!("dl-del-{}", id))
                                    .flex()
                                    .items_center()
                                    .gap(px(5.))
                                    .ml(px(16.))
                                    .text_size(px(11.5))
                                    .text_color(p.muted)
                                    .relative()
                                    .cursor_pointer()
                                    .text_color(crate::motion::hover_color(
                                        format!("dl-del-{}", id),
                                        p.muted,
                                        p.ink,
                                    ))
                                    .child(crate::motion::hover_probe(
                                        format!("dl-del-{}", id),
                                        format!("dl-del-{}", id),
                                    ))
                                    .child("✕ 删除")
                                    .on_click(cx.listener({
                                        let id = id.clone();
                                        move |this, _, _, cx| {
                                            this.library.downloaded.remove(&id);
                                            cx.notify();
                                        }
                                    })),
                            ),
                    );
                }
            }
        }

        div()
            .flex()
            .flex_col()
            .px(px(26.))
            .pt(px(18.))
            .pb(px(46.))
            .child(head)
            .child(card)
    }
}
