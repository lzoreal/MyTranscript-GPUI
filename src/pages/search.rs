//! 搜索页：结果分组与空态。

use super::*;
use crate::app::{AppState, Page, short};
use crate::data::Episode;
use crate::icons;
use crate::theme::{Kind, Palette};
use crate::ui::{self};
use gpui::{Div, IntoElement, KeyDownEvent, div, px, rgba};

impl AppState {
    pub(super) fn search_console(&mut self, p: &Palette, cx: &mut gpui::Context<Self>) -> Div {
        let query = self.ui.query.clone();
        let q = query.to_lowercase();
        let tab = self.ui.search_tab as usize;
        let head = Self::con_head(
            p,
            "MY LIBRARY",
            "搜索我的播客",
            "只查已订阅的节目、单集和当前文字稿；添加新播客请去发现页。",
            div(),
        );

        let input = div()
            .id("sq-input")
            .track_focus(&self.ui.focus)
            .on_key_down(cx.listener(|this, ev: &gpui::KeyDownEvent, _, cx| {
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
            .flex_1()
            .min_w(px(0.))
            .h(px(50.))
            .px(px(14.))
            .border_1()
            .border_color(p.line)
            .rounded(p.r(8.))
            .bg(p.panel)
            .cursor_text()
            .child(icons::icon("search", 14., p.muted))
            .child(
                div()
                    .text_size(px(12.5))
                    .text_color(if query.is_empty() { p.dim } else { p.ink })
                    .child(if query.is_empty() {
                        "在我的播客、单集中搜索…".to_string()
                    } else {
                        query.clone()
                    }),
            )
            .on_click(cx.listener(|this, _, window, cx| {
                this.ui.focus.focus(window, cx);
                cx.notify();
            }));

        let row = div()
            .flex()
            .items_center()
            .gap(px(8.))
            .mt(px(20.))
            .child(input)
            .child(
                ui::pill_button(p, "搜索", true)
                    .id("sq-go")
                    .on_click(cx.listener(|this, _, _, cx| {
                        this.ui.search_tab = 0;
                        cx.notify();
                    })),
            );

        let names = ["全部", "我的播客", "单集", "当前文字稿", "文字稿库"];
        let mut tabs = div().flex().items_center().gap(px(22.)).mt(px(16.));
        for (i, n) in names.iter().enumerate() {
            let on = i == tab;
            tabs = tabs.child(
                div()
                    .id(("sq-tab", i))
                    .h(px(30.))
                    .flex()
                    .items_center()
                    .pb(px(2.))
                    .cursor_pointer()
                    .text_size(px(11.5))
                    .text_color(if on { p.accent_ink } else { p.muted })
                    .border_b_2()
                    .border_color(if on { p.accent } else { rgba(0x00000000) })
                    .child(n.to_string())
                    .on_click(cx.listener(move |this, _, _, cx| {
                        this.ui.search_tab = i as u8;
                        cx.notify();
                    })),
            );
        }

        let total_eps: u32 = self.library.catalog.shows.iter().map(|s| s.episodes).sum();
        let covered = self.library.indexed.len() as u32;
        let pct = if total_eps == 0 {
            0
        } else {
            (covered * 100 / total_eps).min(100)
        };
        let index_row = div()
            .flex()
            .items_center()
            .justify_between()
            .gap(px(16.))
            .mt(px(16.))
            .child(
                div()
                    .flex()
                    .items_center()
                    .gap(px(6.))
                    .text_size(px(11.))
                    .text_color(p.muted)
                    .child(div().child("已索引 "))
                    .child(
                        div()
                            .text_color(p.accent_ink)
                            .child(format!("{} 集", covered)),
                    )
                    .child(div().child(format!("覆盖 {} / {} 集 · {}%", covered, total_eps, pct))),
            )
            .child(
                div()
                    .flex()
                    .items_center()
                    .gap(px(8.))
                    .child(
                        ui::pill_button(p, "索引当前节目", false)
                            .id("sq-idx-cur")
                            .on_click(cx.listener(|this, _, _, cx| {
                                let slug = this.current_episode().map(|e| e.slug.clone());
                                this.index_episodes(slug, cx);
                            })),
                    )
                    .child(
                        ui::pill_button(p, "索引全部订阅", false)
                            .id("sq-idx-all")
                            .on_click(cx.listener(|this, _, _, cx| this.index_episodes(None, cx))),
                    )
                    .child(
                        ui::pill_button(p, "清空索引", false)
                            .id("sq-idx-clear")
                            .on_click(cx.listener(|this, _, _, cx| {
                                this.library.indexed.clear();
                                this.toast("索引已清空（磁盘上的文字稿缓存保留）", cx);
                            })),
                    ),
            );

        let hint = div()
            .mt(px(12.))
            .text_size(px(11.))
            .text_color(p.dim)
            .child("索引保存在本机 IndexedDB，不上传；打开过的单集也会自动索引。");

        // 结果：tab 0/2 查单集，tab 1 查节目
        let mut body = div().flex().flex_col();
        let want_ep = tab == 0 || tab == 2 || tab == 4;
        let want_show = tab == 0 || tab == 1 || tab == 3;
        let mut rows: Vec<Episode> = Vec::new();
        if want_ep {
            rows = self
                .library
                .episodes
                .iter()
                .filter(|e| {
                    // tab 3 = 当前文字稿；tab 4 = 文字稿库（只查索引里有的）
                    if tab == 3 {
                        return e.id == self.rt.doc_for
                            && (q.is_empty() || doc_has(self.rt.doc.as_ref(), &q));
                    }
                    if tab == 4 {
                        return self.library.indexed.contains(&e.id)
                            && (q.is_empty()
                                || e.title.to_lowercase().contains(&q)
                                || e.show.to_lowercase().contains(&q)
                                || crate::transcript::cached(e)
                                    .map(|d| doc_has(Some(&d), &q))
                                    .unwrap_or(false));
                    }
                    q.is_empty()
                        || e.title.to_lowercase().contains(&q)
                        || e.show.to_lowercase().contains(&q)
                })
                .take(40)
                .cloned()
                .collect();
        }
        let mut shows: Vec<String> = Vec::new();
        if want_show {
            shows = self
                .library
                .catalog
                .shows
                .iter()
                .filter(|s| q.is_empty() || s.name.to_lowercase().contains(&q))
                .map(|s| s.name.clone())
                .take(20)
                .collect();
        }

        if q.is_empty() {
            body = body.child(Self::con_empty(
                p,
                "输入关键词，在我的播客中搜索。",
                Some(
                    ui::pill_button(p, "去发现页添加新播客", false)
                        .id("sq-discover")
                        .on_click(cx.listener(|this, _, _, cx| {
                            this.go(Page::Discover, cx);
                        }))
                        .into_any_element(),
                ),
                220.,
                16.,
            ));
        } else if rows.is_empty() && shows.is_empty() {
            body = body.child(Self::con_empty(
                p,
                "没有匹配结果，换个关键词试试（只查已订阅内容）。",
                None,
                200.,
                16.,
            ));
        } else {
            let mut list = div()
                .flex()
                .flex_col()
                .mt(px(16.))
                .border_1()
                .border_color(p.line)
                .rounded(p.r(10.))
                .bg(p.panel);
            for name in &shows {
                let slug = self
                    .library
                    .catalog
                    .shows
                    .iter()
                    .find(|s| &s.name == name)
                    .map(|s| s.slug.clone())
                    .unwrap_or_default();
                list = list.child(
                    div()
                        .id(format!("sshow-{}", name))
                        .relative()
                        .cursor_pointer()
                        .child(crate::motion::hover_wash(
                            format!("search-row-{}", slug),
                            gpui::Hsla::from(p.wash()),
                            px(0.),
                        ))
                        .on_click(cx.listener(move |this, _, _, cx| {
                            if !slug.is_empty() {
                                this.open_show(&slug, cx);
                            }
                        }))
                        .flex()
                        .items_center()
                        .gap(px(12.))
                        .h(px(56.))
                        .px(px(14.))
                        .border_b_1()
                        .border_color(rgba(0xffffff0a))
                        .child(ui::cover(ui::initial_of(name), 36., name, 6.))
                        .child(
                            div()
                                .flex_1()
                                .text_size(px(13.))
                                .text_color(p.ink)
                                .child(name.clone()),
                        )
                        .child(div().text_size(px(10.5)).text_color(p.dim).child("节目")),
                );
            }
            for ep in rows.iter() {
                list = list.child(self.episode_row(p, ep, cx));
            }
            body = body.child(list);
        }

        div()
            .flex()
            .flex_col()
            .px(px(26.))
            .pt(px(18.))
            .pb(px(46.))
            .child(head)
            .child(row)
            .child(tabs)
            .child(index_row)
            .child(hint)
            .child(body)
    }

    /// 真建索引：只收本机已有词级文字稿缓存的单集（与真壳「打开过的单集自动索引」一致）。

    pub(super) fn page_search(&mut self, p: &Palette, cx: &mut gpui::Context<Self>) -> Div {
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

    // —— 队列 ——
}
