//! 发现页、电台页（含自建电台 / 订阅面板）。

use super::super::*;
use crate::app::{AppState, Page, Sheet, short};
use crate::icons;
use crate::theme::{Kind, Palette};
use crate::ui::{self};
use gpui::{Div, FontWeight, div, px, rgba};

impl AppState {
    pub(in crate::pages) fn discover_console(&mut self, p: &Palette, cx: &mut gpui::Context<Self>) -> Div {
        let tab = self.ui.disc_tab as usize;
        self.rt.feed.ensure_top(Self::disc_genre(self.ui.disc_cat));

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
                                .relative()
                                .flex()
                                .items_center()
                                .h(px(28.))
                                .px(px(12.))
                                .rounded_full()
                                .border_1()
                                .border_color(crate::motion::hover_color(
                                    format!("dccat-{idx}"),
                                    if on { p.accent } else { p.line },
                                    p.accent,
                                ))
                                .bg(if on { rgba(0xd8a33c1f) } else { p.panel })
                                .text_size(px(11.))
                                .text_color(crate::motion::hover_color(
                                    format!("dccat-{idx}"),
                                    if on { p.accent_ink } else { p.muted },
                                    p.ink,
                                ))
                                .cursor_pointer()
                                .child(label.to_string())
                                .child(crate::motion::hover_probe(
                                    format!("dccat-{idx}"),
                                    format!("dccat-{idx}"),
                                ))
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

                    let loading = self.rt.feed.top_loading();
                    let rows = self.rt.feed.top_cached().unwrap_or_default();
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
                                        .relative()
                                        .flex()
                                        .items_center()
                                        .h(px(30.))
                                        .px(px(12.))
                                        .border_1()
                                        .border_color(crate::motion::hover_color(
                                            "dc-refresh",
                                            p.line,
                                            p.accent,
                                        ))
                                        .rounded(px(6.))
                                        .text_size(px(11.))
                                        .text_color(crate::motion::hover_color(
                                            "dc-refresh",
                                            p.soft,
                                            p.soft,
                                        ))
                                        .cursor_pointer()
                                        .child("刷新")
                                        .child(crate::motion::hover_probe(
                                            "dc-refresh",
                                            "dc-refresh",
                                        ))
                                        .on_click(cx.listener(|this, _, _, cx| {
                                            this.ui.disc_cat = 0;
                                            this.rt.feed.force_top(0);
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
                            this.rt.feed.run_search(&q);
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

                    let busy = self.rt.feed.search_busy();
                    let hits = self.rt.feed.search_cached().unwrap_or_default();
                    let term = self.rt.feed.search_term();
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

}
