//! 播客库 + 单集页：卡片网格、单集信息、单集/章节列表。

use super::super::*;
use crate::app::{AppState, Page, Sheet, short};
use crate::data::{Episode, duration_label};
use crate::icons;
use crate::theme::{Kind, Palette};
use crate::ui::{self};
use gpui::{AnyElement, Div, FontWeight, IntoElement, div, px};

impl AppState {
    pub(in crate::pages) fn page_library(
        &mut self,
        p: &Palette,
        cx: &mut gpui::Context<Self>,
    ) -> Div {
        if p.kind == Kind::Console {
            return self.library_console(p, cx);
        }
        let mut shows = self.library.catalog.shows.clone();
        // 自己加的订阅（OPML / 手填 RSS / 在线搜索）也进网格
        for c in self.library.custom.iter() {
            shows.push(c.as_show());
        }
        // 区域覆盖里的 `"catalog.order": ["slug", …]` 决定播客库顺序（没列到的跟在后头）
        if let Ok(order) = serde_json::from_str::<serde_json::Value>(&self.prefs.region_json) {
            if let Some(list) = order.get("catalog.order").and_then(|v| v.as_array()) {
                let keys: Vec<String> = list
                    .iter()
                    .filter_map(|v| v.as_str().map(|s| s.to_string()))
                    .collect();
                shows.sort_by_key(|s| keys.iter().position(|k| k == &s.slug).unwrap_or(usize::MAX));
            }
        }
        let episodes = self.library.episodes.clone();
        let tab = self.ui.tab;
        let _total_eps: u32 = shows.iter().map(|s| s.episodes).sum();
        let _total_tr: u32 = shows.iter().map(|s| s.transcripts).sum();

        let tabs = div().flex().items_center().gap(px(8.)).children(
            ["全部", "节目", "单集", "文字稿库"]
                .into_iter()
                .enumerate()
                .map(|(i, label)| {
                    ui::chip(p, label, tab == i)
                        .id(("libtab", i))
                        .on_click(cx.listener(move |this, _, _, cx| {
                            this.ui.tab = i;
                            this.ui.page = Page::Library;
                            cx.notify();
                        }))
                }),
        );

        // 官方库页头：YOUR COLLECTION / 播客库 / N 个订阅，右侧四个动作按钮，下方全宽搜索框
        let head = ui::page_head(
            p,
            "YOUR COLLECTION",
            "播客库",
            &format!(
                "{} 个订阅",
                self.library
                    .catalog
                    .shows
                    .iter()
                    .filter(|s| self.library.subscribed.contains(&s.slug))
                    .count()
                    + self
                        .library
                        .custom
                        .iter()
                        .filter(|c| self.library.subscribed.contains(&c.slug()))
                        .count()
            ),
            div()
                .flex()
                .items_center()
                .gap(px(8.))
                .child(
                    ui::pill_button(p, "选择导入内置源", false)
                        .id("lib-builtin")
                        .on_click(cx.listener(|this, _, _, cx| {
                            this.ui.sheet = Some(crate::app::Sheet::Builtin);
                            cx.notify();
                        })),
                )
                .child(
                    ui::pill_button(p, "OPML 导入", false)
                        .id("lib-opml-in")
                        .on_click(cx.listener(|this, _, _, cx| this.opml_import(cx))),
                )
                .child(
                    ui::pill_button(p, "OPML 导出", false)
                        .id("lib-opml-out")
                        .on_click(cx.listener(|this, _, _, cx| this.opml_export(cx))),
                )
                .child(
                    ui::pill_button(p, "＋ 添加播客", true)
                        .id("lib-add")
                        .on_click(cx.listener(|this, _, _, cx| {
                            this.ui.sheet = Some(Sheet::AddRss);
                            cx.notify();
                        })),
                ),
        );
        // 全宽搜索条：`.libsearch` / `.input`，点它进搜索页（真站是原生 input）
        let searchbar = div()
            .id("lib-search")
            .flex()
            .items_center()
            .gap(px(8.))
            .h(px(34.))
            .px(px(11.))
            .mb(px(14.))
            .border_1()
            .border_color(p.line)
            .bg(p.panel)
            .cursor_text()
            .child(icons::icon("search", 13., p.muted))
            .child(
                div()
                    .text_size(px(12.5))
                    .text_color(p.dim)
                    .child("在我的播客中搜索…"),
            )
            .on_click(cx.listener(|this, _, _, cx| this.go(Page::Search, cx)));
        let body = if tab == 2 {
            let mut list = div().flex().flex_col();
            for ep in episodes.iter().take(16) {
                let ep = ep.clone();
                list = list.child(self.episode_row(p, &ep, cx));
            }
            list
        } else if tab == 3 {
            let mut list = div().flex().flex_col();
            for show in shows.iter() {
                let slug = show.slug.clone();
                list = list.child(
                    div()
                        .id(format!("tr-{}", slug))
                        .relative()
                        .flex()
                        .items_center()
                        .gap(px(14.))
                        .h(px(58.))
                        .border_b_1()
                        .border_color(p.line2)
                        .cursor_pointer()
                        .child(crate::motion::hover_wash(
                            format!("tr-{}", slug),
                            gpui::Hsla::from(p.wash()),
                            px(0.),
                        ))
                        .on_click(cx.listener(move |this, _, _, cx| {
                            this.open_reader_latest(&slug, cx);
                        }))
                        .child(ui::cover(ui::initial_of(&show.name), 36., &show.slug, 4.))
                        .child(
                            div()
                                .flex()
                                .flex_col()
                                .flex_1()
                                .min_w_0()
                                .child(
                                    div()
                                        .font_family(p.font())
                                        .text_size(px(13.5))
                                        .child(show.name.clone()),
                                )
                                .child(div().text_size(px(9.5)).text_color(p.muted).child(
                                    format!("{} 篇 · 词级时间轴 · 中英对照", show.transcripts),
                                )),
                        )
                        .child(
                            div()
                                .text_size(px(10.5))
                                .text_color(p.accent2)
                                .child("打开阅读 →"),
                        ),
                );
            }
            list
        } else {
            let mut grid = div().flex().flex_wrap().gap(px(18.));
            for show in shows.iter() {
                let slug = show.slug.clone();
                let on = self.library.subscribed.contains(&slug);
                grid = grid.child(
                    div()
                        .id(format!("show-{}", slug))
                        .relative()
                        .flex()
                        .gap(px(14.))
                        .w(px(330.))
                        .h(px(136.))
                        .p(px(14.))
                        .rounded(p.r(8.))
                        .bg(p.panel)
                        .border_1()
                        .border_color(crate::motion::hover_color(
                            format!("show-{slug}"),
                            p.line2,
                            p.line,
                        ))
                        .cursor_pointer()
                        .child(crate::motion::hover_probe(
                            format!("show-{slug}"),
                            format!("show-{slug}"),
                        ))
                        .on_click(cx.listener(move |this, _, _, cx| {
                            this.open_show_latest(&slug, cx);
                        }))
                        .child(ui::cover_ring(p, 84., &show.slug))
                        .child(
                            div()
                                .flex()
                                .flex_col()
                                .flex_1()
                                .min_w_0()
                                .child(
                                    div()
                                        .font_family(p.font())
                                        .text_size(px(15.))
                                        .overflow_hidden()
                                        .child(short(&show.name, 22)),
                                )
                                .child(
                                    div()
                                        .mt(px(3.))
                                        .text_size(px(9.5))
                                        .text_color(p.muted)
                                        .child(short(
                                            &show.categories.join(" · ").to_uppercase(),
                                            30,
                                        )),
                                )
                                .child(
                                    div()
                                        .mt(px(6.))
                                        .text_size(px(10.5))
                                        .text_color(p.muted)
                                        .child(format!(
                                            "{} 集 · {} 篇文字稿",
                                            show.episodes, show.transcripts
                                        )),
                                )
                                .child(div().flex_1())
                                .child(
                                    div()
                                        .flex()
                                        .items_center()
                                        .justify_between()
                                        .child(
                                            div()
                                                .flex()
                                                .items_center()
                                                .gap(px(5.))
                                                .text_size(px(10.5))
                                                .text_color(if on { p.muted } else { p.accent2 })
                                                .child(icons::icon(
                                                    if on { "check" } else { "plus" },
                                                    11.,
                                                    if on { p.muted } else { p.accent2 },
                                                ))
                                                .child(if on { "已订阅" } else { "订阅" }),
                                        )
                                        .child(icons::icon("chevron_right", 13., p.muted)),
                                ),
                        ),
                );
            }
            grid
        };

        div()
            .flex()
            .flex_col()
            .child(head)
            .child(searchbar)
            .child(div().mb(px(14.)).child(tabs))
            .child(div().mt(px(16.)).child(body))
    }
}
