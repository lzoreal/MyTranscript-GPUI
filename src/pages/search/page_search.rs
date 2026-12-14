//! 搜索页：顶栏 + 结果列表（订阅/单集/节目）。

use super::super::*;
use crate::app::short;
use crate::data::Episode;
use crate::icons;
use crate::theme::Kind;
use gpui::{KeyDownEvent, rgba};

impl AppState {
    pub(in crate::pages) fn page_search(
        &mut self,
        p: &Palette,
        cx: &mut gpui::Context<Self>,
    ) -> Div {
        if p.kind == Kind::Console {
            return self.search_console(p, cx);
        }
        let query = self.ui.query.clone();
        let q = query.to_lowercase();

        let hits: Vec<Episode> = if q.is_empty() {
            self.library.episodes.iter().take(6).cloned().collect()
        } else {
            self.library
                .episodes
                .iter()
                .filter(|e| {
                    e.title.to_lowercase().contains(&q) || e.show.to_lowercase().contains(&q)
                })
                .take(24)
                .cloned()
                .collect()
        };

        let head = ui::page_head(
            p,
            "SEARCH",
            "搜索",
            "在本机目录里查单集与节目；输入即时过滤。",
            div()
                .text_size(px(11.))
                .text_color(p.muted)
                .child(format!("{} 条结果", hits.len())),
        );

        let input = div()
            .id("q-input")
            .track_focus(&self.ui.focus)
            .on_key_down(cx.listener(|this, ev: &KeyDownEvent, _, cx| {
                if ev.keystroke.key == "backspace" {
                    this.ui.query.pop();
                    cx.notify();
                    return;
                }
                if let Some(ch) = &ev.keystroke.key_char {
                    if ch.chars().all(|c| !c.is_control()) {
                        this.ui.query.push_str(ch);
                        cx.notify();
                    }
                }
            }))
            .flex()
            .items_center()
            .gap(px(10.))
            .w_full()
            .pb(px(10.))
            .border_b_1()
            .border_color(p.ink)
            .cursor_pointer()
            .on_click(cx.listener(|this, _, window, cx| {
                this.ui.focus.focus(window, cx);
                cx.notify();
            }))
            .child(icons::icon("search", 16., p.accent))
            .child(
                div()
                    .flex_1()
                    .text_size(px(20.))
                    .font_family(p.font())
                    .text_color(if query.is_empty() { p.muted } else { p.ink })
                    .child(if query.is_empty() {
                        "输入关键词，例如 rust / hidden / 设计".to_string()
                    } else {
                        query.clone()
                    }),
            )
            .child(
                div()
                    .text_size(px(10.))
                    .text_color(p.muted)
                    .child(if query.is_empty() { "FOCUS" } else { "ESC" }),
            );

        let mut list = div().flex().flex_col().mt(px(8.));
        for ep in hits.iter() {
            list = list.child(self.episode_row(p, ep, cx));
        }
        if hits.is_empty() {
            list = list.child(empty_card(p, "没有匹配的单集；换个关键词试试。"));
        }

        let quick = div()
            .flex()
            .items_center()
            .gap(px(8.))
            .mt(px(12.))
            .child(div().text_size(px(10.5)).text_color(p.muted).child("试试"))
            .children(["rust", "design", "hidden", "crime"].into_iter().map(|w| {
                let w = w.to_string();
                let key = w.clone();
                ui::chip(p, w.as_str(), false)
                    .id(format!("quick-{}", key))
                    .on_click(cx.listener(move |this, _, window, cx| {
                        this.ui.query = w.clone();
                        this.ui.focus.focus(window, cx);
                        cx.notify();
                    }))
            }));

        // —— 在线搜索（Apple Podcasts 公开目录，真网络请求） ——
        let q_live = query.trim().to_string();
        let busy = self.ui.searching;
        let head_row = div()
            .flex()
            .flex_col()
            .gap(px(6.))
            .pt(px(16.))
            .border_t_1()
            .border_color(p.line)
            .child(
                div()
                    .flex()
                    .items_baseline()
                    .justify_between()
                    .child(
                        div()
                            .text_size(px(11.))
                            .text_color(p.muted)
                            .child(ui::tracked("在线搜索全网播客")),
                    )
                    .child(
                        div()
                            .text_size(px(9.5))
                            .text_color(p.dim)
                            .child(ui::tracked("APPLE PODCASTS · PODCAST INDEX")),
                    ),
            )
            .child(
                div()
                    .flex()
                    .items_center()
                    .gap(px(10.))
                    .child(
                        div()
                            .flex_1()
                            .min_w_0()
                            .text_size(px(10.5))
                            .text_color(p.dim)
                            .child(if q_live.is_empty() {
                                "输入关键词后点右侧按钮，去公开目录里搜全网播客；结果可直接订阅，订阅后真去拉 feed。"
                            } else {
                                "点右侧按钮，用上面的关键词去公开目录里搜。"
                            }),
                    )
                    .child(
                        ui::pill_button(p, if busy { "搜索中…" } else { "搜索 Apple 目录" }, false)
                            .id("online-go")
                            .on_click(cx.listener(move |this, _, _, cx| {
                                this.online_search(this.ui.query.clone(), cx);
                            })),
                    ),
            );

        let mut online = div()
            .flex()
            .flex_col()
            .gap(px(8.))
            .mt(px(14.))
            .pb(px(6.))
            .child(head_row);
        if let Some(err) = self.ui.search_err.clone() {
            online = online.child(
                div()
                    .text_size(px(11.))
                    .text_color(p.accent2)
                    .child(format!("目录没连上：{err}")),
            );
        }
        if let Some(name) = self.rt.feed_waiting.clone() {
            online = online.child(
                div()
                    .text_size(px(10.5))
                    .text_color(p.muted)
                    .child(format!("正在拉取 {}", short(&name, 60))),
            );
        }
        let hits = self.ui.search_hits.clone();
        if hits.is_empty() && !busy && self.ui.search_err.is_none() {
            online = online.child(
                div()
                    .text_size(px(11.))
                    .text_color(p.dim)
                    .child("还没有在线结果。"),
            );
        }
        for h in hits.iter() {
            let subscribed = self
                .library
                .custom
                .iter()
                .any(|c| c.feed == h.feed && self.library.subscribed.contains(&c.slug()));
            let key = format!("u:{}", crate::art::key_of(&h.feed));
            let feed = h.feed.clone();
            let name = h.name.clone();
            let art = h.art.clone();
            let author = h.author.clone();
            online = online.child(
                div()
                    .id(format!("hit-{}", key))
                    .flex()
                    .items_center()
                    .gap(px(12.))
                    .h(px(64.))
                    .border_b_1()
                    .border_color(p.line2)
                    .child(ui::cover(ui::initial_of(&h.name), 44., &key, 6.))
                    .child(
                        div()
                            .flex()
                            .flex_col()
                            .flex_1()
                            .min_w_0()
                            .child(
                                div()
                                    .font_family(p.font())
                                    .text_size(px(13.))
                                    .overflow_hidden()
                                    .child(short(&h.name, 44)),
                            )
                            .child(
                                div()
                                    .mt(px(2.))
                                    .text_size(px(10.))
                                    .text_color(p.muted)
                                    .overflow_hidden()
                                    .child(format!(
                                        "{}{}",
                                        if h.author.is_empty() {
                                            String::new()
                                        } else {
                                            format!("{} · ", short(&h.author, 26))
                                        },
                                        if h.count > 0 {
                                            format!("{} 集", h.count)
                                        } else {
                                            "播客".to_string()
                                        }
                                    )),
                            ),
                    )
                    .child(
                        div()
                            .id(format!("hit-sub-{}", key))
                            .px(px(10.))
                            .py(px(5.))
                            .rounded(if p.sharp { px(0.) } else { px(999.) })
                            .border_1()
                            .border_color(if subscribed { p.line } else { p.accent })
                            .text_size(px(10.5))
                            .text_color(if subscribed { p.muted } else { p.accent })
                            .cursor_pointer()
                            .child(if subscribed {
                                "已订阅"
                            } else {
                                "＋ 订阅"
                            })
                            .on_click(cx.listener(move |this, _, _, cx| {
                                if this.library.custom.iter().any(|c| c.feed == feed) {
                                    return;
                                }
                                this.subscribe_hit(
                                    feed.clone(),
                                    name.clone(),
                                    art.clone(),
                                    author.clone(),
                                    cx,
                                );
                            })),
                    ),
            );
        }

        div()
            .flex()
            .flex_col()
            .child(head)
            .child(div().mt(px(18.)).child(input))
            .child(quick)
            .child(online)
            .child(list)
    }
}
