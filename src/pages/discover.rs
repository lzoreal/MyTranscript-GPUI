//! 发现页、电台页（含自建电台 / 订阅面板）。

use super::*;
use crate::app::{AppState, Page, Sheet, short};
use crate::icons;
use crate::theme::{Kind, Palette};
use crate::ui::{self};
use gpui::prelude::*;
use gpui::{AppContext, Div, FontWeight, div, px, rgba};

impl AppState {
    pub(super) fn discover_console(&mut self, p: &Palette, cx: &mut gpui::Context<Self>) -> Div {
        let tab = self.ui.disc_tab as usize;
        crate::feed::ensure_top(Self::disc_genre(self.ui.disc_cat));

        let head = div()
            .flex()
            .items_start()
            .justify_between()
            .gap(px(24.))
            .child(
                div()
                    .flex()
                    .flex_col()
                    .min_w(px(0.))
                    .child(
                        div()
                            .text_size(px(10.5))
                            .text_color(p.muted)
                            .child(ui::tracked("FIND YOUR NEXT LISTEN")),
                    )
                    .child(
                        div()
                            .mt(px(7.))
                            .text_size(px(26.))
                            .font_weight(FontWeight::BOLD)
                            .text_color(p.ink)
                            .child("发现好节目"),
                    )
                    .child(
                        div()
                            .mt(px(9.))
                            .text_size(px(12.))
                            .text_color(p.muted)
                            .child("搜索本站增强目录，或在线检索全网播客并订阅。"),
                    ),
            )
            .child(
                div()
                    .flex()
                    .items_center()
                    .flex_none()
                    .gap(px(8.))
                    .child(
                        ui::pill_button(p, "选择导入内置源", true)
                            .id("dc-builtin")
                            .on_click(cx.listener(|this, _, _, cx| {
                                this.ui.sheet = Some(crate::app::Sheet::Builtin);
                                cx.notify();
                            })),
                    )
                    .child(
                        ui::pill_button(p, "＋ 通过 RSS 添加", false)
                            .id("dc-rss")
                            .on_click(cx.listener(|this, _, _, cx| {
                                this.ui.sheet = Some(Sheet::AddRss);
                                this.toast("粘贴 RSS 地址即可订阅新节目", cx);
                            })),
                    ),
            );

        // tab 条：激活项 11.5 + 2px 强调下划线，容器一条 hairline
        let names = ["排行榜", "在线搜索", "本站目录"];
        let mut tabs = div()
            .flex()
            .items_center()
            .gap(px(22.))
            .mt(px(20.))
            .border_b_1()
            .border_color(p.line);
        for (i, name) in names.iter().enumerate() {
            let on = i == tab;
            tabs = tabs.child(
                div()
                    .id(("dc-tab", i))
                    .h(px(31.))
                    .flex()
                    .items_center()
                    .cursor_pointer()
                    .text_size(px(11.5))
                    .text_color(if on { p.ink } else { p.muted })
                    .border_b_2()
                    .border_color(if on { p.accent } else { rgba(0x00000000) })
                    .mb(px(-1.))
                    .child(name.to_string())
                    .on_click(cx.listener(move |this, _, _, cx| {
                        this.ui.disc_tab = i as u8;
                        cx.notify();
                    })),
            );
        }

        let card_head = |title: &str, tail: &str| {
            div()
                .flex()
                .items_center()
                .justify_between()
                .h(px(48.))
                .px(px(16.))
                .child(
                    div()
                        .text_size(px(11.5))
                        .text_color(p.ink)
                        .child(title.to_string()),
                )
                .child(
                    div()
                        .text_size(px(10.))
                        .text_color(p.dim)
                        .child(ui::tracked(tail)),
                )
        };

        let body =
            match tab {
                0 => {
                    let cats: [(&str, u8); 10] = [
                        ("科技", 1),
                        ("商业", 2),
                        ("喜剧", 3),
                        ("新闻", 4),
                        ("社会与文化", 5),
                        ("科学", 6),
                        ("健康", 7),
                        ("历史", 8),
                        ("真实犯罪", 9),
                        ("艺术", 10),
                    ];
                    let cat_now = self.ui.disc_cat;
                    let cat_name = cats
                        .iter()
                        .find(|(_, i)| *i == cat_now)
                        .map(|(n, _)| *n)
                        .unwrap_or("");
                    let mut chips = div()
                        .flex()
                        .items_center()
                        .flex_wrap()
                        .gap(px(8.))
                        .px(px(16.))
                        .pt(px(12.));
                    for (label, idx) in cats.iter().copied() {
                        let on = idx == cat_now;
                        chips = chips.child(
                            div()
                                .id(("dc-cat", idx as usize))
                                .flex()
                                .items_center()
                                .h(px(28.))
                                .px(px(12.))
                                .rounded_full()
                                .border_1()
                                .border_color(if on { p.accent } else { p.line })
                                .bg(if on { rgba(0xd8a33c1f) } else { p.panel })
                                .text_size(px(11.))
                                .text_color(if on { p.accent_ink } else { p.muted })
                                .cursor_pointer()
                                .hover(|s| s.border_color(p.accent).text_color(p.ink))
                                .child(label.to_string())
                                .on_click(cx.listener(move |this, _, _, cx| {
                                    this.ui.disc_cat = idx;
                                    cx.notify();
                                })),
                        );
                    }

                    let status = if cat_now == 0 {
                        "Apple Podcasts 总榜 · 中国大陆 · 前 50".to_string()
                    } else {
                        format!("Apple Podcasts 分类榜 · 中国大陆 · {} · 前 50", cat_name)
                    };

                    let mut list_col = div().flex().flex_col().pt(px(10.)).child(
                        div()
                            .px(px(16.))
                            .pb(px(4.))
                            .text_size(px(11.))
                            .text_color(p.dim)
                            .child(status),
                    );

                    let loading = crate::feed::top_loading();
                    let rows = crate::feed::top_cached().unwrap_or_default();
                    if loading {
                        list_col = list_col.child(
                            div()
                                .flex()
                                .flex_col()
                                .items_center()
                                .justify_center()
                                .gap(px(14.))
                                .py(px(48.))
                                .child(div().flex().items_end().gap(px(4.)).children((0..3).map(
                                    |i| div().w(px(3.)).h(px(12. + i as f32 * 4.)).bg(p.accent),
                                )))
                                .child(
                                    div()
                                        .text_size(px(12.))
                                        .text_color(p.muted)
                                        .child("正在读取 Apple 榜单…"),
                                ),
                        );
                    } else if rows.is_empty() {
                        list_col =
                            list_col.child(
                                div()
                                    .flex()
                                    .flex_col()
                                    .items_center()
                                    .gap(px(10.))
                                    .py(px(56.))
                                    .child(
                                        div()
                                            .text_size(px(12.))
                                            .text_color(p.muted)
                                            .child("榜单暂时取不回来（网络或地区限制）"),
                                    )
                                    .child(div().text_size(px(11.)).text_color(p.dim).child(
                                        "点右上「刷新」重试；也可以切到「本站目录」用内置源。",
                                    )),
                            );
                    } else {
                        for (i, r) in rows.iter().enumerate() {
                            let key = r.name.clone();
                            let sub = {
                                let mut parts = Vec::new();
                                if !r.artist.is_empty() {
                                    parts.push(r.artist.clone());
                                }
                                if !r.genre.is_empty() {
                                    parts.push(r.genre.clone());
                                }
                                parts.join(" · ")
                            };
                            let on = self.library.subscribed.contains(&key);
                            list_col = list_col.child(
                                div()
                                    .id(("dc-row", i))
                                    .flex()
                                    .items_center()
                                    .gap(px(14.))
                                    .h(px(76.))
                                    .px(px(16.))
                                    .border_b_1()
                                    .border_color(rgba(0xffffff0a))
                                    .child(
                                        div()
                                            .w(px(22.))
                                            .text_size(px(11.))
                                            .text_color(p.dim)
                                            .child(format!("{}", i + 1)),
                                    )
                                    .child(ui::cover(ui::initial_of(&r.name), 64., &r.name, 6.))
                                    .child(
                                        div()
                                            .flex_1()
                                            .min_w(px(0.))
                                            .flex()
                                            .flex_col()
                                            .gap(px(4.))
                                            .child(
                                                div()
                                                    .text_size(px(15.))
                                                    .font_weight(FontWeight::SEMIBOLD)
                                                    .text_color(p.ink)
                                                    .overflow_hidden()
                                                    .child(r.name.clone()),
                                            )
                                            .child(
                                                div()
                                                    .text_size(px(11.))
                                                    .text_color(p.muted)
                                                    .overflow_hidden()
                                                    .child(sub),
                                            ),
                                    )
                                    .child(
                                        div()
                                            .id(("dc-sub", i))
                                            .flex()
                                            .items_center()
                                            .justify_center()
                                            .h(px(30.))
                                            .px(px(14.))
                                            .rounded(px(6.))
                                            .border_1()
                                            .border_color(p.accent)
                                            .text_size(px(11.5))
                                            .text_color(p.accent_ink)
                                            .cursor_pointer()
                                            .child(if on { "已订阅" } else { "订阅" })
                                            .on_click(cx.listener(move |this, _, _, cx| {
                                                if !this.library.subscribed.remove(&key) {
                                                    this.library.subscribed.insert(key.clone());
                                                    this.toast("已加入订阅列表", cx);
                                                }
                                                cx.notify();
                                            })),
                                    ),
                            );
                        }
                    }

                    div()
                        .flex()
                        .flex_col()
                        .child(
                            div()
                                .flex()
                                .items_center()
                                .gap(px(10.))
                                .px(px(16.))
                                .pt(px(10.))
                                .child(div().text_size(px(11.5)).text_color(p.muted).child("地区"))
                                .child(
                                    div()
                                        .flex()
                                        .items_center()
                                        .justify_between()
                                        .gap(px(10.))
                                        .h(px(30.))
                                        .px(px(10.))
                                        .border_1()
                                        .border_color(p.line)
                                        .child(
                                            div()
                                                .text_size(px(11.5))
                                                .text_color(p.soft)
                                                .child("中国大陆"),
                                        )
                                        .child(icons::icon("chevron_down", 10., p.muted)),
                                )
                                .child(div().flex_1())
                                .child(
                                    div()
                                        .id("dc-refresh")
                                        .flex()
                                        .items_center()
                                        .h(px(30.))
                                        .px(px(12.))
                                        .border_1()
                                        .border_color(p.line)
                                        .rounded(px(6.))
                                        .text_size(px(11.))
                                        .text_color(p.soft)
                                        .cursor_pointer()
                                        .hover(|s| s.border_color(p.accent))
                                        .child("刷新")
                                        .on_click(cx.listener(|this, _, _, cx| {
                                            this.ui.disc_cat = 0;
                                            crate::feed::force_top(0);
                                            cx.notify();
                                        })),
                                ),
                        )
                        .child(chips)
                        .child(list_col)
                }
                1 => {
                    // 在线搜索（真检索）：`feed::itunes_search` 走 Apple Podcasts 目录，
                    // 结果行右侧「订阅」直接 `subscribe_feed` 真拉 feed 解析单集。
                    let field = self.input_row(p, crate::form::Field::DiscQ, "", "", 760., cx);
                    let _q = self.ui.disc_q.clone();
                    let go = ui::pill_button(p, "搜索", true)
                        .id("dc-go")
                        .on_click(cx.listener(move |this, _, _, cx| {
                            let q = this.ui.disc_q.trim().to_string();
                            if q.is_empty() {
                                this.toast("先输入关键词", cx);
                                return;
                            }
                            crate::feed::run_search(&q);
                            this.toast(format!("正在 Apple 目录检索「{}」…", q), cx);
                        }));
                    let mut body = div().flex().flex_col().p(px(16.)).gap(px(12.)).child(
                        div()
                            .flex()
                            .items_end()
                            .gap(px(10.))
                            .child(div().flex_1().min_w(px(0.)).child(field))
                            .child(go),
                    );

                    let busy = crate::feed::search_busy();
                    let hits = crate::feed::search_cached().unwrap_or_default();
                    let term = crate::feed::search_term();
                    if busy {
                        body = body.child(
                            div()
                                .py(px(40.))
                                .flex()
                                .flex_col()
                                .items_center()
                                .gap(px(8.))
                                .child(
                                    div()
                                        .text_size(px(12.))
                                        .text_color(p.muted)
                                        .child(format!("正在检索「{}」…", term)),
                                ),
                        );
                    } else if hits.is_empty() {
                        body = body.child(
                            div()
                                .py(px(36.))
                                .flex()
                                .flex_col()
                                .items_center()
                                .gap(px(8.))
                                .child(div().text_size(px(12.)).text_color(p.muted).child(
                                    if term.is_empty() {
                                        "输入关键词，在 Apple Podcasts 目录里搜节目。".to_string()
                                    } else {
                                        format!("「{}」没有搜到节目，换个词试试。", term)
                                    },
                                ))
                                .child(
                                    div().text_size(px(11.)).text_color(p.dim).child(
                                        "搜到后可直接订阅，会真去拉 feed 并解析出最近单集。",
                                    ),
                                ),
                        );
                    } else {
                        body = body.child(
                            div()
                                .px(px(2.))
                                .pb(px(4.))
                                .text_size(px(11.))
                                .text_color(p.dim)
                                .child(format!("「{}」· {} 个结果", term, hits.len())),
                        );
                        for (i, r) in hits.iter().enumerate() {
                            let _key = r.name.clone();
                            let feed = r.feed.clone();
                            let on = self
                                .library
                                .custom
                                .iter()
                                .any(|c| !c.feed.is_empty() && c.feed == feed)
                                || self.rt.pending_feeds.iter().any(|u| *u == feed);
                            let mut row = div()
                                .id(("dc-hit", i))
                                .flex()
                                .items_center()
                                .gap(px(12.))
                                .py(px(8.))
                                .when(i > 0, |el| el.border_t_1().border_color(p.line2))
                                .child(ui::cover(ui::initial_of(&r.name), 44., &r.name, 6.))
                                .child(
                                    div()
                                        .flex()
                                        .flex_col()
                                        .flex_1()
                                        .min_w(px(0.))
                                        .gap(px(3.))
                                        .child(
                                            div()
                                                .text_size(px(13.5))
                                                .text_color(p.ink)
                                                .overflow_hidden()
                                                .child(r.name.clone()),
                                        )
                                        .child(
                                            div()
                                                .font_family("Consolas")
                                                .text_size(px(10.5))
                                                .text_color(p.dim)
                                                .overflow_hidden()
                                                .child(if r.artist.is_empty() {
                                                    String::new()
                                                } else {
                                                    ui::tracked(&r.artist.to_uppercase())
                                                }),
                                        ),
                                );
                            if on {
                                row = row.child(
                                    div().text_size(px(11.)).text_color(p.muted).child("已订阅"),
                                );
                            } else {
                                row = row.child(
                                    ui::pill_button(p, "订阅", false)
                                        .id(("dc-sub", i))
                                        .on_click(cx.listener(move |this, _, _, cx| {
                                            if feed.starts_with("http") {
                                                this.subscribe_feed(feed.clone(), cx);
                                            } else {
                                                this.toast("这个结果没有 feed 地址", cx);
                                            }
                                        })),
                                );
                            }
                            body = body.child(row);
                        }
                    }
                    body
                }
                _ => {
                    // 本站目录：内置源列表（封面 + 名称 + 集数 + 订阅）
                    let mut col = div().flex().flex_col();
                    let shows = self.library.catalog.shows.clone();
                    for (i, s) in shows.iter().enumerate() {
                        let key = s.slug.clone();
                        let on = self.library.subscribed.contains(&key);
                        col = col.child(
                            div()
                                .id(("dc-dir", i))
                                .flex()
                                .items_center()
                                .gap(px(14.))
                                .h(px(64.))
                                .px(px(16.))
                                .border_b_1()
                                .border_color(rgba(0xffffff0a))
                                .child(ui::cover(ui::initial_of(&s.name), 44., &s.slug, 6.))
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
                                                .overflow_hidden()
                                                .child(s.name.clone()),
                                        )
                                        .child(div().text_size(px(11.)).text_color(p.muted).child(
                                            format!("{} 集 · {} 篇", s.episodes, s.transcripts),
                                        )),
                                )
                                .child(
                                    div()
                                        .id(("dc-dir-sub", i))
                                        .text_size(px(11.5))
                                        .text_color(if on { p.muted } else { p.accent_ink })
                                        .cursor_pointer()
                                        .child(if on { "已订阅" } else { "订阅" })
                                        .on_click(cx.listener(move |this, _, _, cx| {
                                            if !this.library.subscribed.remove(&key) {
                                                this.library.subscribed.insert(key.clone());
                                            }
                                            cx.notify();
                                        })),
                                ),
                        );
                    }
                    col
                }
            };

        let card = div()
            .flex()
            .flex_col()
            .mt(px(16.))
            .border_1()
            .border_color(p.line)
            .bg(p.panel)
            .child(match tab {
                0 => card_head("排行榜", "APPLE PODCASTS · 总榜 / 分类榜"),
                1 => card_head("在线搜索", "APPLE PODCASTS · 目录检索"),
                _ => card_head("本站目录", "LOCAL CATALOG · 增强源"),
            })
            .child(body);

        div()
            .flex()
            .flex_col()
            .px(px(26.))
            .pt(px(18.))
            .pb(px(46.))
            .child(head)
            .child(tabs)
            .child(card)
    }

    pub(super) fn page_discover(&mut self, p: &Palette, cx: &mut gpui::Context<Self>) -> Div {
        if p.kind == Kind::Console {
            return self.discover_console(p, cx);
        }
        let shows = self.library.catalog.shows.clone();
        let tab = self.ui.tab;
        let sort = self.ui.disc_sort;
        let subf = self.ui.disc_sub;
        let mut cats: Vec<String> = Vec::new();
        for s in &shows {
            for c in &s.categories {
                if !cats.contains(c) {
                    cats.push(c.clone());
                }
            }
        }
        cats.truncate(6);

        // 官方两个下拉之外的过滤：分类在 tab、顺序在 disc_sort、订阅状态在 disc_sub
        let mut filtered: Vec<_> = shows
            .iter()
            .filter(|s| {
                let cat_ok = tab == 0
                    || cats
                        .get(tab - 1)
                        .map(|c| s.categories.contains(c))
                        .unwrap_or(true);
                let sub_ok = match subf {
                    1 => self.library.subscribed.contains(&s.slug),
                    2 => !self.library.subscribed.contains(&s.slug),
                    _ => true,
                };
                cat_ok && sub_ok
            })
            .cloned()
            .collect();
        match sort {
            1 => filtered.sort_by(|a, b| b.episodes.cmp(&a.episodes)),
            2 => filtered.sort_by(|a, b| a.name.cmp(&b.name)),
            _ => {}
        }
        let total = shows.len();
        let shown = filtered.len();

        // 页头：FIND YOUR NEXT LISTEN / 发现好节目 / 副标，右侧两颗按钮
        let head = ui::page_head(
            p,
            "FIND YOUR NEXT LISTEN",
            "发现好节目",
            "搜索本站增强目录，或在线检索全网播客并订阅。",
            div()
                .flex()
                .items_center()
                .gap(px(8.))
                .child(
                    ui::pill_button(p, "选择导入内置源", true)
                        .id("disc-builtin")
                        .on_click(cx.listener(|this, _, _, cx| {
                            this.ui.sheet = Some(crate::app::Sheet::Builtin);
                            cx.notify();
                        })),
                )
                .child(
                    ui::pill_button(p, "＋ 通过 RSS 添加", false)
                        .id("disc-rss")
                        .on_click(cx.listener(|this, _, _, cx| {
                            this.ui.sheet = Some(Sheet::AddRss);
                            this.toast("粘贴 RSS 地址即可订阅新节目", cx);
                        })),
                ),
        );

        let card = |inner: Div| {
            div()
                .mb(px(12.))
                .border_1()
                .border_color(p.line)
                .bg(p.panel)
                .child(inner)
        };
        let card_head = |title: &str, tail: String| {
            div()
                .flex()
                .items_center()
                .justify_between()
                .h(px(44.))
                .px(px(16.))
                .border_b_1()
                .border_color(p.line)
                .child(
                    div()
                        .text_size(px(11.5))
                        .text_color(p.muted)
                        .child(title.to_string()),
                )
                .child(
                    div()
                        .font_family("Consolas")
                        .text_size(px(10.))
                        .text_color(p.dim)
                        .child(ui::tracked(&tail)),
                )
        };
        // 一个只读搜索框：点它进搜索页（真站是原生 input，这里用同一套 `.input` 外观）
        let fake_field = |placeholder: &str, _target: Option<&str>| {
            div()
                .flex()
                .items_center()
                .gap(px(8.))
                .flex_1()
                .min_w_0()
                .h(px(36.))
                .px(px(12.))
                .border_1()
                .border_color(p.line)
                .bg(p.bg)
                .cursor_text()
                .child(icons::icon("search", 13., p.muted))
                .child(
                    div()
                        .text_size(px(12.5))
                        .text_color(p.dim)
                        .child(placeholder.to_string()),
                )
        };

        // 卡 1：在线搜索并添加（真检索：Apple Podcasts 公开目录）
        let field = self.input_row(p, crate::form::Field::DiscQ, "", "", 360., cx);
        let go = ui::pill_button(p, "搜索", true)
            .id("disc-online-go")
            .on_click(cx.listener(|this, _, _, cx| {
                let q = this.ui.disc_q.trim().to_string();
                if q.is_empty() {
                    this.toast("先输入关键词", cx);
                    return;
                }
                crate::feed::run_search(&q);
                this.toast(format!("正在 Apple 目录检索「{}」…", q), cx);
            }));
        let mut online_body = div()
            .flex()
            .flex_col()
            .gap(px(10.))
            .p(px(16.))
            .child(
                div()
                    .flex()
                    .items_center()
                    .gap(px(8.))
                    .child(div().flex_1().min_w(px(0.)).child(field))
                    .child(go),
            )
            .child(
                div()
                    .flex()
                    .items_center()
                    .flex_wrap()
                    .gap(px(8.))
                    .children(
                        [
                            "technology",
                            "design",
                            "psychology",
                            "history",
                            "true crime",
                        ]
                        .into_iter()
                        .enumerate()
                        .map(|(i, label)| {
                            div()
                                .id(("disccat-chip", i))
                                .flex()
                                .items_center()
                                .h(px(28.))
                                .px(px(11.))
                                .rounded(if p.sharp { px(0.) } else { px(999.) })
                                .border_1()
                                .border_color(p.line)
                                .bg(p.panel)
                                .text_size(px(11.5))
                                .text_color(p.muted)
                                .cursor_pointer()
                                .hover(|s| s.border_color(p.accent).text_color(p.ink))
                                .child(label)
                                .on_click(cx.listener(move |this, _, _, cx| {
                                    this.ui.disc_q = label.to_string();
                                    crate::feed::run_search(label);
                                    cx.notify();
                                }))
                        }),
                    ),
            );

        let busy = crate::feed::search_busy();
        let hits = crate::feed::search_cached().unwrap_or_default();
        let term = crate::feed::search_term();
        if busy {
            online_body = online_body.child(
                div()
                    .py(px(18.))
                    .text_size(px(12.))
                    .text_color(p.muted)
                    .child(format!("正在检索「{}」…", term)),
            );
        } else if hits.is_empty() {
            online_body =
                online_body.child(
                    div()
                        .flex()
                        .flex_col()
                        .gap(px(4.))
                        .child(div().text_size(px(11.5)).text_color(p.dim).child(
                            if term.is_empty() {
                                "输入关键词，在 Apple Podcasts 目录里搜节目。".to_string()
                            } else {
                                format!("「{}」没有搜到节目，换个词试试。", term)
                            },
                        ))
                        .child(
                            div()
                                .text_size(px(11.))
                                .text_color(p.dim)
                                .child("搜到后可直接订阅，会真去拉 feed 并解析出最近单集。"),
                        ),
                );
        } else {
            online_body =
                online_body.child(div().text_size(px(11.)).text_color(p.dim).child(format!(
                    "「{}」· {} 个结果",
                    term,
                    hits.len()
                )));
            for (i, r) in hits.iter().take(6).enumerate() {
                let feed = r.feed.clone();
                let on = self
                    .library
                    .custom
                    .iter()
                    .any(|c| !c.feed.is_empty() && c.feed == feed)
                    || self.rt.pending_feeds.iter().any(|u| *u == feed);
                let mut row = div()
                    .id(("disc-hit", i))
                    .flex()
                    .items_center()
                    .gap(px(10.))
                    .py(px(6.))
                    .when(i > 0, |el| el.border_t_1().border_color(p.line))
                    .child(ui::cover(ui::initial_of(&r.name), 36., &r.name, 4.))
                    .child(
                        div()
                            .flex()
                            .flex_col()
                            .flex_1()
                            .min_w(px(0.))
                            .gap(px(2.))
                            .child(
                                div()
                                    .text_size(px(12.5))
                                    .text_color(p.ink)
                                    .overflow_hidden()
                                    .child(r.name.clone()),
                            )
                            .child(
                                div()
                                    .text_size(px(10.5))
                                    .text_color(p.dim)
                                    .overflow_hidden()
                                    .child(r.artist.clone()),
                            ),
                    );
                if on {
                    row = row.child(div().text_size(px(11.)).text_color(p.muted).child("已订阅"));
                } else {
                    row = row.child(
                        ui::pill_button(p, "订阅", false)
                            .id(("disc-sub", i))
                            .on_click(cx.listener(move |this, _, _, cx| {
                                if feed.starts_with("http") {
                                    this.subscribe_feed(feed.clone(), cx);
                                } else {
                                    this.toast("这个结果没有 feed 地址", cx);
                                }
                            })),
                    );
                }
                online_body = online_body.child(row);
            }
        }

        let online = card(
            div()
                .flex()
                .flex_col()
                .child(card_head(
                    "在线搜索并添加",
                    "APPLE PODCASTS · PODCAST INDEX".into(),
                ))
                .child(online_body),
        );

        // 卡 2：本站目录（搜索框 + 三个下拉）
        let select_label = |label: String| {
            div()
                .flex()
                .items_center()
                .justify_between()
                .gap(px(10.))
                .h(px(34.))
                .px(px(10.))
                .border_1()
                .border_color(p.line)
                .cursor_pointer()
                .child(div().text_size(px(11.5)).text_color(p.soft).child(label))
                .child(icons::icon("chevron_down", 11., p.muted))
        };
        let cat_label = if tab == 0 {
            "全部分类".to_string()
        } else {
            cats.get(tab - 1).cloned().unwrap_or_default()
        };
        let sort_label = match sort {
            1 => "集数",
            2 => "名称",
            _ => "目录顺序",
        }
        .to_string();
        let sub_label = match subf {
            1 => "已订阅",
            2 => "未订阅",
            _ => "全部订阅状态",
        }
        .to_string();
        let cat_count = cats.len();

        // 4 列封面网格。真站 `.pod-grid{grid-template-columns:repeat(4,minmax(0,1fr));gap:12px}`
        // 是等分列、随容器收缩，不是写死 320 —— 浮岛侧栏吃掉一条竖带后照样四列放得下。
        let page_w = match p.kind {
            Kind::News => 1160.0_f32,
            Kind::Plate => 1100.0,
            _ => 1032.0,
        }
        .min(self.ui.content_w);
        let card_w = ((page_w - 36.) / 4.).max(132.);
        let art_w = card_w - 2.;
        let mut grid = div().flex().flex_wrap().gap(px(12.));
        for show in filtered.iter() {
            let slug = show.slug.clone();
            let row_slug = slug.clone();
            let sub_slug = slug.clone();
            let on = self.library.subscribed.contains(&slug);
            grid = grid.child(
                div()
                    .id(format!("disccard-{}", slug))
                    .w(px(card_w))
                    .border_1()
                    .border_color(p.line)
                    .bg(p.panel)
                    .cursor_pointer()
                    .hover(|s| s.border_color(p.accent))
                    .on_click(cx.listener(move |this, _, _, cx| {
                        this.open_show_latest(&row_slug, cx);
                    }))
                    .child(ui::cover(ui::initial_of(&show.name), art_w, &show.slug, 0.))
                    .child(
                        div()
                            .flex()
                            .flex_col()
                            .gap(px(2.))
                            .px(px(12.))
                            .py(px(10.))
                            .child(
                                div()
                                    .font_family(p.font())
                                    .text_size(px(13.5))
                                    .overflow_hidden()
                                    .child(short(&show.name, 26)),
                            )
                            .child(
                                div()
                                    .text_size(px(9.5))
                                    .text_color(p.muted)
                                    .child(short(&show.categories.join(" / "), 34)),
                            )
                            .child(
                                div()
                                    .flex()
                                    .items_center()
                                    .justify_between()
                                    .mt(px(6.))
                                    .child(div().text_size(px(10.)).text_color(p.dim).child(
                                        format!("{} 集 · {} 篇", show.episodes, show.transcripts),
                                    ))
                                    .child(
                                        div()
                                            .id(format!("dsub-{}", sub_slug))
                                            .text_size(px(11.))
                                            .text_color(if on { p.muted } else { p.accent2 })
                                            .cursor_pointer()
                                            .child(if on { "已订阅" } else { "订阅" })
                                            .on_click(cx.listener(move |this, _, _, cx| {
                                                if !this.library.subscribed.remove(&sub_slug) {
                                                    this.library
                                                        .subscribed
                                                        .insert(sub_slug.clone());
                                                }
                                                cx.notify();
                                            })),
                                    ),
                            ),
                    ),
            );
        }

        let directory =
            card(
                div()
                    .flex()
                    .flex_col()
                    .child(card_head(
                        "本站目录",
                        format!("{} / {} 个节目", shown, total),
                    ))
                    .child(
                        div()
                            .flex()
                            .items_center()
                            .gap(px(8.))
                            .p(px(16.))
                            .child(
                                fake_field("搜索本站节目、简介、分类…", None)
                                    .id("disc-dir-field")
                                    .on_click(
                                        cx.listener(|this, _, _, cx| this.go(Page::Search, cx)),
                                    ),
                            )
                            .child(select_label(cat_label).id("disc-sel-cat").on_click(
                                cx.listener(move |this, _, _, cx| {
                                    this.ui.tab = (this.ui.tab + 1) % (cat_count + 1);
                                    cx.notify();
                                }),
                            ))
                            .child(select_label(sort_label).id("disc-sel-sort").on_click(
                                cx.listener(|this, _, _, cx| {
                                    this.ui.disc_sort = (this.ui.disc_sort + 1) % 3;
                                    cx.notify();
                                }),
                            ))
                            .child(select_label(sub_label).id("disc-sel-sub").on_click(
                                cx.listener(|this, _, _, cx| {
                                    this.ui.disc_sub = (this.ui.disc_sub + 1) % 3;
                                    cx.notify();
                                }),
                            )),
                    )
                    .child(div().px(px(16.)).pb(px(16.)).child(grid)),
            );

        div()
            .flex()
            .flex_col()
            .child(head)
            .child(online)
            .child(directory)
    }

    // —— 电台 ——

    /// 电台页（真壳）：页头 + 右上大搜索药丸 + 五枚 chip + 4 列电台卡。
    /// 真壳的「精选」来自网络，加载中是 8 个空卡骨架；这里同样先骨架、数据到了再换成真台。
    /// 拉一页电台目录（同步；radio-browser 一般 300–900ms）。key 用于缓存判断。

    pub fn radio_load(&mut self, key: String, url: String, cx: &mut gpui::Context<Self>) {
        let rows = crate::feed::fetch_radio_url(&url);
        let n = rows.len();
        self.library.radio_key = key;
        self.library.radio_rows = rows;
        cx.notify();
        if n == 0 {
            self.toast("目录没有响应，稍后再试（radio-browser 需要网络）", cx);
        }
    }

    pub(super) fn radio_console(&mut self, p: &Palette, cx: &mut gpui::Context<Self>) -> Div {
        crate::feed::ensure_radio();
        let tab = self.ui.radio_tab as usize;
        let names = ["精选", "本地", "分类", "收藏", "我的电台"];
        if self.library.radio_rows.is_empty() {
            if let Some(rows) = crate::feed::radio_cached() {
                if !rows.is_empty() {
                    self.library.radio_rows = rows;
                    self.library.radio_key = "top".into();
                }
            }
        }

        let head = div()
            .flex()
            .items_end()
            .justify_between()
            .gap(px(24.))
            .child(
                div()
                    .flex()
                    .flex_col()
                    .min_w(px(0.))
                    .child(
                        div()
                            .text_size(px(10.5))
                            .text_color(p.muted)
                            .child(ui::tracked("LIVE RADIO")),
                    )
                    .child(
                        div()
                            .mt(px(7.))
                            .text_size(px(26.))
                            .font_weight(FontWeight::BOLD)
                            .text_color(p.ink)
                            .child("电台"),
                    )
                    .child(
                        div()
                            .mt(px(9.))
                            .text_size(px(12.))
                            .text_color(p.muted)
                            .child(
                                "全球直播电台，点一下就开始；播放走底栏，迷你窗和媒体键一起跟。",
                            ),
                    ),
            )
            .child(
                div()
                    .flex()
                    .items_center()
                    .gap(px(10.))
                    .w(px(316.))
                    .h(px(44.))
                    .px(px(16.))
                    .rounded_full()
                    .bg(rgba(0xffffff0a))
                    .flex_none()
                    // 真壳这里就是原生 <input id="radioQuery">：点进去就能打字，不是点开浮层的假胶囊
                    .child(icons::icon("search", 14., p.muted))
                    .child(
                        div()
                            .flex_1()
                            .min_w_0()
                            .flex()
                            .items_center()
                            .overflow_hidden()
                            .text_size(px(12.5))
                            .text_color(if self.library.radio_q.is_empty() {
                                p.dim
                            } else {
                                p.ink
                            })
                            .child(if self.library.radio_q.is_empty() {
                                "搜电台名，比如 BBC、爵士…".to_string()
                            } else {
                                self.library.radio_q.clone()
                            })
                            .child(div().w(px(1.5)).h(px(15.)).ml(px(1.)).bg(
                                if self.ui.field_focus == Some(crate::form::Field::RadioQ) {
                                    p.accent
                                } else {
                                    rgba(0x00000000)
                                },
                            )),
                    )
                    .id("rd-search")
                    .cursor_text()
                    .on_click(cx.listener(|this, _, window, cx| {
                        this.ui.field_focus = Some(crate::form::Field::RadioQ);
                        this.ui.field_scroll = 0.;
                        window.focus(&this.ui.keys, cx);
                        cx.notify();
                    })),
            );

        let mut chips = div().flex().items_center().gap(px(8.)).mt(px(20.));
        for (i, name) in names.iter().enumerate() {
            let on = i == tab;
            chips = chips.child(
                div()
                    .id(("rd-chip", i))
                    .flex()
                    .items_center()
                    .h(px(34.))
                    .px(px(14.))
                    .rounded(p.r(4.))
                    .border_1()
                    .border_color(if on { p.accent } else { p.line })
                    .text_size(px(11.5))
                    .text_color(if on { p.accent_ink } else { p.muted })
                    .cursor_pointer()
                    .hover(|s| s.border_color(p.accent).text_color(p.ink))
                    .child(name.to_string())
                    .on_click(cx.listener(move |this, _, _, cx| {
                        this.ui.radio_tab = i as u8;
                        // 精选 / 本地 / 分类 都要真去 radio-browser 拉一次（按 key 缓存，切回不重拉）
                        let (key, url) = match i {
                            0 => ("top".to_string(), crate::feed::radio_top_url()),
                            1 => ("cn".to_string(), crate::feed::radio_country_url("CN")),
                            2 => (
                                format!("tag:{}", this.library.radio_tag),
                                crate::feed::radio_tag_url(&this.library.radio_tag),
                            ),
                            _ => (String::new(), String::new()),
                        };
                        if !key.is_empty() && this.library.radio_key != key {
                            this.radio_load(key, url, cx);
                        }
                        cx.notify();
                    })),
            );
        }

        // 分类 tab：radio-browser 的 tag 行（点一下按该分类重拉）
        if tab == 2 {
            let tags = [
                ("pop", "流行"),
                ("news", "新闻"),
                ("jazz", "爵士"),
                ("classical", "古典"),
                ("rock", "摇滚"),
                ("electronic", "电子"),
                ("talk", "谈话"),
                ("sports", "体育"),
            ];
            let mut tagrow = div()
                .flex()
                .items_center()
                .gap(px(8.))
                .mt(px(12.))
                .flex_wrap();
            for (tag, label) in tags {
                let on = self.library.radio_tag == tag;
                tagrow = tagrow.child(
                    div()
                        .id(format!("rd-tag-{}", tag))
                        .h(px(28.))
                        .px(px(11.))
                        .rounded(px(999.))
                        .border_1()
                        .border_color(if on { p.accent } else { p.line2 })
                        .text_size(px(11.))
                        .text_color(if on { p.accent } else { p.muted })
                        .flex()
                        .items_center()
                        .cursor_pointer()
                        .child(label)
                        .on_click(cx.listener(move |this, _, _, cx| {
                            this.library.radio_tag = tag.to_string();
                            this.radio_load(
                                format!("tag:{tag}"),
                                crate::feed::radio_tag_url(tag),
                                cx,
                            );
                        })),
                );
            }
            chips = chips.child(div()).child(tagrow);
        }

        let rows: Vec<crate::feed::Station> = match tab {
            3 => self.library.radio_favs.clone(),
            4 => self.library.my_stations.clone(),
            _ => self.library.radio_rows.clone(),
        };
        let mut grid = div().flex().flex_wrap().gap(px(12.)).mt(px(20.));
        if rows.is_empty() {
            let hint = match tab {
                3 => "还没有收藏电台：在卡片右侧点 ☆，收藏会跟着账号存在本机。",
                4 => "还没有自建电台：在上面填台名和 mp3/aac 直播地址，点「加进我的电台」。",
                5 => "这个关键词没有搜到电台，换个台名或城市再试。",
                _ => "",
            };
            if !hint.is_empty() {
                grid = grid.child(
                    div()
                        .flex()
                        .flex_col()
                        .items_start()
                        .gap(px(12.))
                        .p(px(24.))
                        .w_full()
                        .border_1()
                        .border_color(p.line2)
                        .text_size(px(12.))
                        .text_color(p.muted)
                        .child(hint),
                );
            }
            // 骨架：只有目录 tab（精选/本地/分类/搜索）的加载态才画 8 个空卡
            for i in 0..(if tab == 3 || tab == 4 { 0 } else { 8 }) {
                grid = grid.child(
                    div()
                        .id(("rd-skel", i as usize))
                        .w(px((1042. - 36.) / 4.))
                        .h(px(76.))
                        .rounded(p.r(6.))
                        .bg(rgba(0xffffff08)),
                );
            }
        } else {
            for (i, s) in rows.iter().enumerate() {
                let label = s.name.clone();
                let url = s.url.clone();
                let name = s.name.clone();
                let fav_on = self.library.radio_favs.iter().any(|f| f.url == s.url);
                let fav_station = s.clone();
                let meta = {
                    let mut parts = Vec::new();
                    if !s.country.is_empty() {
                        parts.push(s.country.clone());
                    }
                    if !s.tags.is_empty() {
                        parts.push(s.tags.clone());
                    }
                    if s.bitrate > 0 {
                        parts.push(format!("{}k", s.bitrate));
                    }
                    parts.join(" · ")
                };
                grid = grid.child(
                    div()
                        .id(("rd-card", i))
                        .w(px((1042. - 36.) / 4.))
                        .h(px(76.))
                        .overflow_hidden()
                        .rounded(p.r(6.))
                        .border_1()
                        .border_color(p.line)
                        .bg(p.panel)
                        .px(px(12.))
                        .flex()
                        .items_center()
                        .gap(px(10.))
                        .cursor_pointer()
                        .hover(|el| el.border_color(p.accent))
                        .on_click(cx.listener(move |this, _, _, cx| {
                            this.tune_any(&name, &url, cx);
                        }))
                        .child(
                            div()
                                .flex_1()
                                .min_w(px(0.))
                                .flex()
                                .flex_col()
                                .gap(px(4.))
                                .child(
                                    div()
                                        .text_size(px(13.))
                                        .text_color(p.ink)
                                        .whitespace_nowrap()
                                        .overflow_hidden()
                                        .child(label),
                                )
                                .child(
                                    div()
                                        .text_size(px(10.5))
                                        .text_color(p.muted)
                                        .whitespace_nowrap()
                                        .overflow_hidden()
                                        .child(meta),
                                ),
                        )
                        .child(
                            div()
                                .id(("rd-fav", i))
                                .flex()
                                .items_center()
                                .justify_center()
                                .size(px(26.))
                                .rounded_full()
                                .cursor_pointer()
                                .hover(|el| el.bg(p.wash()))
                                .child(
                                    div()
                                        .text_size(px(13.))
                                        .text_color(if fav_on { p.accent } else { p.dim })
                                        .child(if fav_on { "★" } else { "☆" }),
                                )
                                .on_click(cx.listener(move |this, _, _, cx| {
                                    let st = fav_station.clone();
                                    if let Some(pos) =
                                        this.library.radio_favs.iter().position(|f| f.url == st.url)
                                    {
                                        this.library.radio_favs.remove(pos);
                                        this.toast(
                                            format!("已取消收藏 {}", short(&st.name, 20)),
                                            cx,
                                        );
                                    } else {
                                        this.library.radio_favs.push(st.clone());
                                        this.toast(format!("已收藏 {}", short(&st.name, 20)), cx);
                                    }
                                    this.save();
                                    cx.notify();
                                })),
                        ),
                );
            }
        }

        // 真壳「我的电台」是内联表单（#radioMineName / #radioMineUrl + 加进我的电台），不是浮层
        let mut add_form = div().flex().items_center().gap(px(8.)).mt(px(16.));
        if tab == 4 {
            add_form = add_form
                .child(self.input_row(p, crate::form::Field::StName, "", "", 220., cx))
                .child(self.input_row(p, crate::form::Field::StUrl, "", "", 380., cx))
                .child(
                    ui::pill_button(p, "加进我的电台", true)
                        .id("rd-add-inline")
                        .on_click(cx.listener(|this, _, _, cx| {
                            let name = this.ui.st_name.trim().to_string();
                            let url = this.ui.st_url.trim().to_string();
                            if name.is_empty() || url.is_empty() {
                                this.toast("台名和直播地址都要填", cx);
                                return;
                            }
                            this.library.my_stations.push(crate::feed::Station {
                                name: name.clone(),
                                url,
                                ..Default::default()
                            });
                            this.ui.st_name.clear();
                            this.ui.st_url.clear();
                            this.ui.field_focus = None;
                            this.save();
                            this.toast(format!("已加入 {}", short(&name, 18)), cx);
                        })),
                );
        }

        div()
            .flex()
            .flex_col()
            .px(px(26.))
            .pt(px(18.))
            .pb(px(46.))
            .child(head)
            .child(chips)
            .child(add_form)
            .child(grid)
    }

    /// 字幕中心（真壳 `#/plugin/subtitles/center`）：插件页骨架 + 当前集字幕概况 + 五个动作。

    pub(super) fn page_subs_console(&mut self, p: &Palette, cx: &mut gpui::Context<Self>) -> Div {
        let (cues, words) = self
            .rt
            .doc
            .as_ref()
            .map(|d| {
                (
                    d.cues.len(),
                    d.cues.iter().map(|c| c.words.len()).sum::<usize>(),
                )
            })
            .unwrap_or((0, 0));
        let ep = self.current_episode().cloned();
        let lang = if self.prefs.bilingual {
            "中英双语"
        } else {
            "英文"
        };
        let highlight = if self.prefs.word_mode {
            "逐词"
        } else {
            "逐句"
        };
        let desk = if self.ui.player_open {
            "播放中"
        } else {
            "未开始"
        };

        let btn = |label: &'static str, primary: bool| {
            div()
                .id(format!("subs-{}", label))
                .h(px(34.))
                .px(px(14.))
                .rounded(p.r(6.))
                .border_1()
                .border_color(if primary { p.accent } else { p.line })
                .flex()
                .items_center()
                .text_size(px(11.5))
                .text_color(if primary { p.accent_ink } else { p.ink })
                .cursor_pointer()
                .hover(|s| s.border_color(p.accent))
                .child(label)
        };

        let actions = div()
            .flex()
            .items_center()
            .gap(px(8.))
            .mt(px(16.))
            .child(
                btn("打开播放器", true).on_click(cx.listener(|this, _, _, cx| {
                    this.ui.player_open = true;
                    cx.notify();
                })),
            )
            .child(
                btn("字幕与阅读设置", false).on_click(cx.listener(|this, _, _, cx| {
                    this.ui.page = Page::Settings;
                    this.ui.set_sec = 7;
                    cx.notify();
                })),
            )
            .child(
                btn("切换双语/英文", false).on_click(cx.listener(|this, _, _, cx| {
                    this.prefs.bilingual = !this.prefs.bilingual;
                    this.save();
                    cx.notify();
                })),
            )
            .child(
                btn("开启实时识别", false).on_click(cx.listener(|this, _, _, cx| {
                    this.toast(
                        "实时识别要本机模型：设置 › 模型管理 里选好模型后由播放器接管",
                        cx,
                    );
                })),
            )
            .child(btn("更多", false).on_click(cx.listener(|this, _, _, cx| {
                this.ui.sheet = Some(crate::app::Sheet::Tools);
                cx.notify();
            })));

        let card = div()
            .mt(px(20.))
            .w_full()
            .max_w(px(780.))
            .p(px(22.))
            .rounded(p.r(12.))
            .border_1()
            .border_color(p.line)
            .bg(p.panel)
            .flex()
            .flex_col()
            .child(
                div()
                    .text_size(px(9.5))
                    .text_color(p.muted)
                    .child(ui::tracked("SUBTITLES PLUGIN")),
            )
            .child(
                div()
                    .mt(px(10.))
                    .text_size(px(19.))
                    .font_weight(FontWeight::BOLD)
                    .text_color(p.bright)
                    .child("字幕已由插件接管"),
            )
            .child(
                div()
                    .mt(px(8.))
                    .text_size(px(11.5))
                    .text_color(p.soft)
                    .child(format!(
                        "{cues} 句 · {words} 个词级时间点 · 高亮模式 {highlight} · 语言 {lang}"
                    )),
            )
            .child(
                div()
                    .mt(px(6.))
                    .text_size(px(11.5))
                    .text_color(p.ink)
                    .child(match ep {
                        Some(e) => format!("{} · {}", e.show, short(&e.title, 80)),
                        None => "还没有在播的单集".to_string(),
                    }),
            )
            .child(actions)
            .child(
                div()
                    .mt(px(12.))
                    .text_size(px(11.))
                    .text_color(p.muted)
                    .child(format!("桌面字幕：{desk}")),
            )
            .child(
                div()
                    .mt(px(22.))
                    .pt(px(14.))
                    .border_t_1()
                    .border_color(p.line2)
                    .text_size(px(10.5))
                    .text_color(p.dim)
                    .child("插件停用后，播放器不再加载文字稿、不再显示任何字幕或学习入口，只保留音频和节目信息。"),
            );

        div()
            .flex()
            .flex_col()
            .px(px(26.))
            .pt(px(18.))
            .pb(px(46.))
            .child(Self::con_head(
                p,
                "PLUGIN",
                "字幕中心",
                "字幕插件 · 播放器与桌面字幕统一入口",
                div(),
            ))
            .child(card)
    }

    pub(super) fn page_radio(&mut self, p: &Palette, cx: &mut gpui::Context<Self>) -> Div {
        // 主题页与播控台共用同一份数据层：精选 / 本地 / 分类 / 搜索 / 收藏 / 自建台
        // 全部走 radio-browser 真目录，样式差异只由 palette（字体 / 圆角 / 强调色）承担。
        self.radio_console(p, cx)
    }
}
