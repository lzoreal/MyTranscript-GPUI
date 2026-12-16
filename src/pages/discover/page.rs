//! 发现页、电台页（含自建电台 / 订阅面板）。

use super::super::*;
use crate::app::{AppState, Page, Sheet, short};
use crate::icons;
use crate::theme::{Kind, Palette};
use crate::ui::{self};
use gpui::{Div, div, px};

impl AppState {
    pub(in crate::pages) fn page_discover(
        &mut self,
        p: &Palette,
        cx: &mut gpui::Context<Self>,
    ) -> Div {
        if p.kind == Kind::Console {
            return self.discover_console(p, cx);
        }
        let shows = self.library.catalog().shows.clone();
        let tab = self.ui.tab();
        let sort = self.ui.disc_sort();
        let subf = self.ui.disc_sub();
        let mut cats: Vec<String> = Vec::new();
        for s in shows.iter() {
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
                    1 => self.library.subscribed().contains(&s.slug),
                    2 => !self.library.subscribed().contains(&s.slug),
                    _ => true,
                };
                cat_ok && sub_ok
            })
            .cloned()
            .collect();
        match sort {
            1 => filtered.sort_by_key(|s| std::cmp::Reverse(s.episodes)),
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
                    ui::pill_button(self.rt.motion(), p, "选择导入内置源", true)
                        .id("disc-builtin")
                        .on_click(cx.listener(|this, _, _, cx| {
                            *this.ui.sheet_mut() = Some(crate::app::Sheet::Builtin);
                            cx.notify();
                        })),
                )
                .child(
                    ui::pill_button(self.rt.motion(), p, "＋ 通过 RSS 添加", false)
                        .id("disc-rss")
                        .on_click(cx.listener(|this, _, _, cx| {
                            *this.ui.sheet_mut() = Some(Sheet::AddRss);
                            this.toast("粘贴 RSS 地址即可订阅新节目", cx);
                        })),
                ),
        );

        let poster = p.pack.poster();
        let card = |inner: Div| {
            div()
                .mb(px(if poster { 16. } else { 12. }))
                .border_1()
                .border_color(if poster {
                    gpui::rgba(0xffffff14)
                } else {
                    p.line
                })
                .bg(if poster {
                    gpui::rgba(0xffffff0e)
                } else {
                    p.panel
                })
                .when(poster, |d| d.rounded(px(16.)))
                .child(inner)
        };
        let card_head = |title: &str, tail: String| {
            if poster {
                return div()
                    .flex()
                    .items_center()
                    .justify_between()
                    .pt(px(14.))
                    .px(px(18.))
                    .pb(px(6.))
                    .child(
                        div()
                            .text_size(px(14.))
                            .font_weight(FontWeight::BOLD)
                            .text_color(p.ink)
                            .child(title.to_string()),
                    )
                    .child(div().text_size(px(11.)).text_color(p.muted).child(tail));
            }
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
                        .font_family(if poster { p.font() } else { "Consolas" })
                        .text_size(px(if poster { 11.5 } else { 10. }))
                        .text_color(if poster { p.muted } else { p.dim })
                        .child(if poster {
                            tail.to_string()
                        } else {
                            ui::tracked(&tail)
                        }),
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
                .rounded(if poster { px(10.) } else { px(0.) })
                .border_1()
                .border_color(if poster { p.ink.opacity(0.08) } else { p.line })
                .bg(if poster { p.ink.opacity(0.03) } else { p.bg })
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
        let field_w = if poster {
            (self.ui.page_w() - self.ui.page_w() * 0.032 - 78. - 118.).max(300.)
        } else {
            360.
        };
        let field = if poster {
            self.input_row_bare_grow(p, crate::form::Field::DiscQ, 30., cx)
        } else {
            self.input_row(p, crate::form::Field::DiscQ, "", "", field_w, cx)
        };
        let go = ui::pill_button(self.rt.motion(), p, "搜索", true)
            .id("disc-online-go")
            .on_click(cx.listener(|this, _, _, cx| {
                let q = this.ui.disc_q().trim().to_string();
                if q.is_empty() {
                    this.toast("先输入关键词", cx);
                    return;
                }
                this.rt.feed().run_search(&q);
                this.toast(format!("正在 Apple 目录检索「{}」…", q), cx);
            }));
        let mut online_body = div()
            .flex()
            .flex_col()
            .gap(px(10.))
            .p(px(16.))
            .child(if poster {
                div()
                    .flex()
                    .items_center()
                    .gap(px(8.))
                    .h(px(41.))
                    .pl(px(13.))
                    .pr(px(6.))
                    .rounded(px(11.))
                    .border_1()
                    .border_color(p.line)
                    .bg(p.panel)
                    .child(div().flex_1().min_w(px(0.)).child(field))
                    .child(go)
            } else {
                div()
                    .flex()
                    .items_center()
                    .gap(px(8.))
                    .child(div().flex_1().min_w(px(0.)).child(field))
                    .child(go)
            })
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
                                .relative()
                                .flex()
                                .items_center()
                                .h(px(28.))
                                .px(px(11.))
                                .rounded(px(999.))
                                .border_1()
                                .border_color(self.rt.motion().hover_color(
                                    format!("dcq-{i}"),
                                    if poster { p.ink.opacity(0.08) } else { p.line },
                                    p.accent,
                                ))
                                .bg(if poster { p.ink.opacity(0.03) } else { p.panel })
                                .text_size(px(11.5))
                                .text_color(self.rt.motion().hover_color(
                                    format!("dcq-{i}"),
                                    p.muted,
                                    p.ink,
                                ))
                                .cursor_pointer()
                                .child(label)
                                .child(
                                    self.rt
                                        .motion()
                                        .hover_probe(format!("dcq-{i}"), format!("dcq-{i}")),
                                )
                                .on_click(cx.listener(move |this, _, _, cx| {
                                    *this.ui.disc_q_mut() = label.to_string();
                                    this.rt.feed().run_search(label);
                                    cx.notify();
                                }))
                        }),
                    ),
            );

        let busy = self.rt.feed().search_busy();
        let hits = self.rt.feed().search_cached().unwrap_or_default();
        let term = self.rt.feed().search_term();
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
                                if poster {
                                    "这里用于搜索全网并订阅新节目；查找已订阅内容请用顶部搜索。"
                                        .to_string()
                                } else {
                                    "输入关键词，在 Apple Podcasts 目录里搜节目。".to_string()
                                }
                            } else {
                                format!("「{}」没有搜到节目，换个词试试。", term)
                            },
                        ))
                        .when(!poster || !term.is_empty(), |d| {
                            d.child(
                                div()
                                    .text_size(px(11.))
                                    .text_color(p.dim)
                                    .child("搜到后可直接订阅，会真去拉 feed 并解析出最近单集。"),
                            )
                        }),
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
                    .custom()
                    .iter()
                    .any(|c| !c.feed.is_empty() && c.feed == feed)
                    || self.rt.pending_feeds().contains(&feed);
                let mut row = div()
                    .id(("disc-hit", i))
                    .flex()
                    .items_center()
                    .gap(px(10.))
                    .py(px(6.))
                    .when(i > 0, |el| el.border_t_1().border_color(p.line))
                    .child(ui::cover(
                        self.rt.art(),
                        ui::initial_of(&r.name),
                        36.,
                        &r.name,
                        4.,
                    ))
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
                        ui::pill_button(self.rt.motion(), p, "订阅", false)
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
                    if poster {
                        "Apple Podcasts · Podcast Index".to_string()
                    } else {
                        "APPLE PODCASTS · PODCAST INDEX".to_string()
                    },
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
                .h(px(if poster { 36. } else { 34. }))
                .px(px(if poster { 12. } else { 10. }))
                .rounded(if poster { px(10.) } else { px(0.) })
                .border_1()
                .border_color(if poster { p.ink.opacity(0.08) } else { p.line })
                .when(poster, |d| d.bg(p.ink.opacity(0.03)))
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
        .min(self.ui.content_w());
        let card_w = ((page_w - 36.) / 4.).max(132.);
        let art_w = card_w - 2.;
        let mut grid = div().flex().flex_wrap().gap(px(12.));
        for show in filtered.iter() {
            let slug = show.slug.clone();
            let row_slug = slug.clone();
            let sub_slug = slug.clone();
            let on = self.library.subscribed().contains(&slug);
            grid = grid.child(
                div()
                    .id(format!("disccard-{}", slug))
                    .relative()
                    .w(px(card_w))
                    .border_1()
                    .border_color(self.rt.motion().hover_color(
                        format!("disccard-{slug}"),
                        p.line,
                        p.accent,
                    ))
                    .bg(p.panel)
                    .cursor_pointer()
                    .child(
                        self.rt
                            .motion()
                            .hover_probe(format!("disccard-{slug}"), format!("disccard-{slug}")),
                    )
                    .on_click(cx.listener(move |this, _, _, cx| {
                        this.open_show_latest(&row_slug, cx);
                    }))
                    .child(ui::cover(
                        self.rt.art(),
                        ui::initial_of(&show.name),
                        art_w,
                        &show.slug,
                        0.,
                    ))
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
                                                if !this.library.subscribed_mut().remove(&sub_slug)
                                                {
                                                    this.library
                                                        .subscribed_mut()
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
                                    *this.ui.tab_mut() = (this.ui.tab() + 1) % (cat_count + 1);
                                    cx.notify();
                                }),
                            ))
                            .child(select_label(sort_label).id("disc-sel-sort").on_click(
                                cx.listener(|this, _, _, cx| {
                                    *this.ui.disc_sort_mut() = (this.ui.disc_sort() + 1) % 3;
                                    cx.notify();
                                }),
                            ))
                            .child(select_label(sub_label).id("disc-sel-sub").on_click(
                                cx.listener(|this, _, _, cx| {
                                    *this.ui.disc_sub_mut() = (this.ui.disc_sub() + 1) % 3;
                                    cx.notify();
                                }),
                            )),
                    )
                    .when(!poster, |d| {
                        d.child(div().px(px(16.)).pb(px(16.)).child(grid))
                    }),
            );

        let root = div()
            .flex()
            .flex_col()
            .child(head)
            .child(online)
            .child(directory);
        if poster {
            let ext_n = self.library.custom().len();
            root.child(
                div()
                    .flex()
                    .flex_col()
                    .mt(px(10.))
                    .child(
                        div()
                            .flex()
                            .items_center()
                            .justify_between()
                            .mb(px(12.))
                            .child(
                                div()
                                    .text_size(px(14.))
                                    .font_weight(FontWeight::BOLD)
                                    .text_color(p.ink)
                                    .child("站外订阅"),
                            )
                            .child(
                                div()
                                    .text_size(px(11.))
                                    .text_color(p.muted)
                                    .child(format!("{} 个 · 仅音频", ext_n)),
                            ),
                    )
                    .child(Self::con_empty(
                        p,
                        "还没有站外订阅。",
                        Some(
                            ui::pill_button(self.rt.motion(), p, "＋ 添加 RSS", false)
                                .id("disc-ext-add")
                                .on_click(cx.listener(|this, _, _, cx| {
                                    *this.ui.sheet_mut() = Some(Sheet::AddRss);
                                    this.toast("粘贴 RSS 地址即可订阅新节目", cx);
                                }))
                                .into_any_element(),
                        ),
                        210.,
                        14.,
                    )),
            )
        } else {
            root
        }
    }
}
