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
        let liquid = p.pack == crate::theme::Pack::LiquidGlass;
        let maxi = p.pack == crate::theme::Pack::MinimalMaxi;
        let mono = p.pack == crate::theme::Pack::MonoTech;
        let light = p.pack == crate::theme::Pack::Glass2 || maxi;
        let custom = liquid || light || maxi || mono;
        let dtab = self.ui.disc_tab().min(3);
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
            "",
            div()
                .flex()
                .items_center()
                .gap(px(8.))
                .child(
                    ui::pill_button(self.rt.motion(), p, "选择导入内置源", custom)
                        .when(custom, |d| d.rounded(px(999.)))
                        .when(p.pack == crate::theme::Pack::Glass2, |d| {
                            d.font_weight(FontWeight::SEMIBOLD)
                        })
                        .when(maxi, |d| {
                            d.bg(crate::theme::tokens::fixed_rgb_0b0b0c())
                                .border_color(crate::theme::tokens::fixed_rgb_0b0b0c())
                                .text_color(crate::theme::tokens::fixed_rgb_ffffff())
                        })
                        .when(mono, |d| {
                            d.rounded(px(2.))
                                .bg(p.accent)
                                .border_color(p.accent)
                                .text_color(p.on_accent)
                        })
                        .id("disc-builtin")
                        .on_click(cx.listener(|this, _, _, cx| {
                            *this.ui.sheet_mut() = Some(crate::app::Sheet::Builtin);
                            cx.notify();
                        })),
                )
                .child(
                    ui::pill_button(self.rt.motion(), p, "＋ 通过 RSS 添加", false)
                        .when(liquid, |d| {
                            d.rounded(px(999.))
                                .bg(crate::theme::tokens::fixed_rgba_ffffff12())
                                .border_color(crate::theme::tokens::fixed_rgba_ffffff26())
                                .text_color(crate::theme::tokens::fixed_rgba_e6f2ffff())
                        })
                        .when(maxi, |d| {
                            d.rounded(px(999.))
                                .bg(crate::theme::tokens::fixed_rgb_ffffff())
                                .border_color(p.ink)
                                .text_color(p.ink)
                        })
                        .when(light && !maxi, |d| {
                            d.rounded(px(999.))
                                .bg(crate::theme::tokens::fixed_rgba_ffffffe6())
                                .border_color(crate::theme::tokens::fixed_rgba_ffffffd9())
                                .text_color(p.ink)
                        })
                        .when(mono, |d| {
                            d.rounded(px(2.)).border_color(p.line).text_color(p.ink)
                        })
                        .id("disc-rss")
                        .on_click(cx.listener(|this, _, _, _cx| {
                            *this.ui.sheet_mut() = Some(Sheet::AddRss);
                        })),
                ),
        );

        // 真壳桌面端 `#discoverTabs`：排行榜（默认）/ 在线搜索 / 本站目录 / 年度榜单
        let mut tabs_row = div()
            .flex()
            .items_center()
            .gap(px(26.))
            .mt(px(14.))
            .mb(px(18.))
            .border_b_1()
            .border_color(p.line);
        for (i, label) in ["排行榜", "在线搜索", "本站目录", "年度榜单"]
            .into_iter()
            .enumerate()
        {
            let on = i as u8 == dtab;
            tabs_row = tabs_row.child(
                div()
                    .id(("disc-tab", i))
                    .pb(px(12.))
                    .pt(px(2.))
                    .border_b_2()
                    .border_color(if on {
                        p.accent
                    } else {
                        crate::theme::tokens::clear()
                    })
                    .text_size(crate::ui::fs(13.))
                    .font_weight(FontWeight::SEMIBOLD)
                    .text_color(if on { p.accent } else { p.muted })
                    .cursor_pointer()
                    .child(label)
                    .on_click(cx.listener(move |this, _, _, cx| {
                        *this.ui.disc_tab_mut() = i as u8;
                        cx.notify();
                    })),
            );
        }

        let poster = p.pack.poster();
        // 液态玻璃与海报墙共用无边框输入条/胶囊筛选外观（真壳 `.pod-filter` 语言）。
        let pstyle = poster || custom;
        let card = |inner: Div, mb: f32| {
            let d = div().mb(px(if poster { mb } else { 12. }));
            if poster {
                // AES-01「去容器」：海报墙下正文卡不留底/描边/圆角，内容直接落在暗房底上。
                d.child(inner)
            } else if mono {
                d.mb(px(16.))
                    .border_1()
                    .border_color(p.line)
                    .bg(p.nav)
                    .rounded(px(0.))
                    .child(inner)
            } else if maxi {
                d.mb(px(16.))
                    .border_1()
                    .border_color(crate::theme::tokens::fixed_rgb_deddd6())
                    .bg(crate::theme::tokens::fixed_rgb_ffffff())
                    .rounded(px(2.))
                    .child(inner)
            } else if light {
                // 真壳 glass2 `.card`：白 45% 玻璃 + 白 72% 边 + 22 圆角。
                d.border_1()
                    .border_color(crate::theme::tokens::fixed_rgba_ffffffb8())
                    .bg(crate::theme::tokens::fixed_rgba_ffffff73())
                    .rounded(px(22.))
                    .child(inner)
            } else if liquid {
                // 真壳液态玻璃 `.card`：白 5% 暗玻璃 + 白 12% 边 + 20 圆角。
                d.border_1()
                    .border_color(crate::theme::tokens::fixed_rgba_ffffff1f())
                    .bg(crate::theme::tokens::fixed_rgba_ffffff0d())
                    .rounded(px(20.))
                    .child(inner)
            } else {
                d.border_1().border_color(p.line).bg(p.panel).child(inner)
            }
        };
        let card_head = |title: &str, tail: String| {
            if maxi || mono {
                return div()
                    .flex()
                    .items_center()
                    .justify_between()
                    .gap(px(12.))
                    .px(px(24.))
                    .pt(px(if mono { 20. } else { 22. }))
                    .pb(px(if mono { 12. } else { 14. }))
                    .when(mono, |d| d.font_family("Consolas"))
                    .child(
                        div()
                            .when(mono, |d| d.font_family("Consolas"))
                            .text_size(crate::ui::fs(14.))
                            .font_weight(FontWeight::BOLD)
                            .text_color(if mono { p.bright } else { p.ink })
                            .child(title.to_string()),
                    )
                    .child(
                        div()
                            .when(mono, |d| d.font_family("Consolas"))
                            .text_size(crate::ui::fs(10.5))
                            .text_color(p.muted)
                            .child(tail),
                    );
            }
            if custom {
                // 真壳玻璃包区块头：无底线，14 半粗标题 + 右侧 11 muted 尾标。
                let title_c = if light {
                    p.ink
                } else {
                    crate::theme::tokens::fixed_rgba_eef6ffff()
                };
                let tail_c = if light {
                    p.muted
                } else {
                    crate::theme::tokens::fixed_rgba_b9cde6ff()
                };
                return div()
                    .flex()
                    .items_center()
                    .justify_between()
                    .gap(px(12.))
                    .px(px(18.))
                    .pt(px(18.))
                    .pb(px(12.))
                    .child(
                        div()
                            .text_size(crate::ui::fs(14.))
                            .font_weight(FontWeight::SEMIBOLD)
                            .text_color(title_c)
                            .child(title.to_string()),
                    )
                    .child(
                        div()
                            .text_size(crate::ui::fs(11.))
                            .text_color(tail_c)
                            .child(tail),
                    );
            }
            if poster {
                // 真壳 `.card-pad` / `.section-title`：标题 15/19.5 EXTRA_BOLD，
                // 尾部 11 muted，标题自身 margin-bottom 13。
                // AES-01：外层卡去容器后标题不再有卡内内距，直接对齐版心左缘。
                return div()
                    .flex()
                    .items_center()
                    .justify_between()
                    .gap(px(12.))
                    .mb(px(13.))
                    .child(
                        div()
                            .line_height(crate::ui::fs(19.5))
                            .text_size(crate::ui::fs(15.))
                            .font_weight(FontWeight::EXTRA_BOLD)
                            .text_color(p.ink)
                            .child(title.to_string()),
                    )
                    .child(
                        div()
                            .text_size(crate::ui::fs(11.))
                            .text_color(p.muted)
                            .child(tail),
                    );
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
                        .text_size(crate::ui::fs(11.5))
                        .text_color(p.muted)
                        .child(title.to_string()),
                )
                .child(
                    div()
                        .font_family(if poster { p.font() } else { "Consolas" })
                        .text_size(crate::ui::fs(if poster { 11.5 } else { 10. }))
                        .text_color(if poster { p.muted } else { p.dim })
                        .child(if poster {
                            tail.to_string()
                        } else {
                            ui::tracked(&tail)
                        }),
                )
        };
        let chart_card = if dtab == 0 {
            Some(card(
                div()
                    .flex()
                    .flex_col()
                    .child(card_head(
                        "排行榜",
                        if poster {
                            "Apple Podcasts · 总榜 / 分类榜".to_string()
                        } else {
                            "APPLE PODCASTS · 总榜 / 分类榜".to_string()
                        },
                    ))
                    .child(self.discover_chart_body(p, cx)),
                18.,
            ))
        } else {
            None
        };
        let year_end_card = if dtab == 3 {
            // 年度档案是整页版面（自带宽幅报头 + 年份条 + 舞台），所有主题统一，
            // 不再套通用卡片框，避免出现「年度榜单」与「年度档案」双标题。
            Some(
                div()
                    .flex()
                    .flex_col()
                    .mb(px(12.))
                    .child(self.year_end_body(p, cx)),
            )
        } else {
            None
        };
        // 一个只读搜索框：点它进搜索页（真站是原生 input，这里用同一套 `.input` 外观）
        let fake_field = |placeholder: &str, _target: Option<&str>| {
            if pstyle {
                // 真壳 `.pod-filter input`：37.4 高、11 横内距、8 圆角、白 .043 底 / .1 边，
                // 12.5px 字号，无放大镜图标。
                return div()
                    .flex()
                    .items_center()
                    .flex_1()
                    .min_w_0()
                    .h(px(37.4))
                    .px(px(11.))
                    .rounded(px(if light { 12. } else { 8. }))
                    .border_1()
                    .border_color(if maxi || mono {
                        p.line
                    } else if light {
                        crate::theme::tokens::fixed_rgba_16223a14()
                    } else {
                        crate::theme::tokens::fixed_rgba_ffffff1a()
                    })
                    .bg(if maxi {
                        p.bg
                    } else if mono {
                        p.nav
                    } else if light {
                        crate::theme::tokens::fixed_rgba_ffffff8c()
                    } else {
                        crate::theme::tokens::fixed_rgba_ffffff0b()
                    })
                    .when(maxi || mono, |d| d.rounded(px(2.)))
                    .cursor_text()
                    .child(
                        div()
                            .text_size(crate::ui::fs(12.5))
                            .text_color(p.dim)
                            .child(placeholder.to_string()),
                    );
            }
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
                        .text_size(crate::ui::fs(12.5))
                        .text_color(p.dim)
                        .child(placeholder.to_string()),
                )
        };

        // 卡 1：在线搜索并添加（真检索：Apple Podcasts 公开目录）
        let field_w = if pstyle {
            (self.ui.page_w() - self.ui.page_w() * 0.032 - 78. - 118.).max(300.)
        } else {
            360.
        };
        let field = if pstyle {
            self.input_row_bare_grow(p, crate::form::Field::DiscQ, 33.4, cx)
        } else {
            self.input_row(p, crate::form::Field::DiscQ, "", "", field_w, cx)
        };
        let go_accent = p.accent;
        let go_accent2 = p.accent2;
        let go = if pstyle {
            div()
                .id("disc-online-go")
                .relative()
                .h(px(33.))
                .px(px(12.))
                .rounded(px(if mono { 2. } else { 8. }))
                .flex()
                .items_center()
                .justify_center()
                .bg(go_accent)
                .line_height(crate::ui::fs(11.))
                .text_size(crate::ui::fs(11.))
                .text_color(if light {
                    crate::theme::tokens::fixed_rgb_ffffffff()
                } else if mono {
                    p.on_accent
                } else {
                    crate::theme::tokens::fixed_rgb_141008()
                })
                .cursor_pointer()
                .child(self.rt.motion().hover_wash(
                    "disc-online-go",
                    gpui::Hsla::from(go_accent2),
                    px(if mono { 2. } else { 8. }),
                ))
                .child("搜索")
        } else {
            ui::pill_button(self.rt.motion(), p, "搜索", true).id("disc-online-go")
        }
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
            .when(pstyle, |d| d.pb(px(0.)))
            .when(!pstyle, |d| d.p(px(16.)).gap(px(10.)))
            .child(if pstyle {
                div()
                    .flex()
                    .items_center()
                    .gap(px(8.))
                    .h(px(45.))
                    .pl(px(13.))
                    .pr(px(6.))
                    .py(px(5.))
                    .rounded(px(11.))
                    .border_1()
                    .border_color(if maxi || mono {
                        p.line
                    } else if light {
                        crate::theme::tokens::fixed_rgba_ffffffd9()
                    } else {
                        crate::theme::tokens::fixed_rgba_ffffff1a()
                    })
                    .bg(if maxi {
                        crate::theme::tokens::fixed_rgb_ffffff()
                    } else if mono {
                        p.nav
                    } else if light {
                        crate::theme::tokens::fixed_rgba_ffffffb8()
                    } else {
                        crate::theme::tokens::fixed_rgba_ffffff0b()
                    })
                    .when(maxi || mono, |d| d.rounded(px(2.)))
                    .child(icons::icon("search", 14., p.muted))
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
                    .when(pstyle, |d| d.px(px(18.)).pb(px(10.)))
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
                                .rounded(px(999.))
                                .border_1()
                                .border_color(self.rt.motion().hover_color(
                                    format!("dcq-{i}"),
                                    if light {
                                        crate::theme::tokens::fixed_rgba_16223a1f()
                                    } else if pstyle {
                                        crate::theme::tokens::fixed_rgba_ffffff1a()
                                    } else {
                                        p.line
                                    },
                                    p.accent,
                                ))
                                .when(pstyle, |d| {
                                    d.h(px(30.))
                                        .px(px(10.))
                                        .bg(crate::theme::tokens::clear())
                                        .line_height(crate::ui::fs(11.))
                                        .text_size(crate::ui::fs(11.))
                                })
                                .when(!pstyle, |d| {
                                    d.h(px(28.))
                                        .px(px(11.))
                                        .bg(p.panel)
                                        .text_size(crate::ui::fs(11.5))
                                })
                                .text_color(self.rt.motion().hover_color(
                                    format!("dcq-{i}"),
                                    if light {
                                        p.muted
                                    } else if pstyle {
                                        crate::theme::tokens::fixed_rgba_f7f4ee9e()
                                    } else {
                                        p.muted
                                    },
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
                    .text_size(crate::ui::fs(12.))
                    .text_color(p.muted)
                    .child(format!("正在检索「{}」…", term)),
            );
        } else if hits.is_empty() {
            if !term.is_empty() {
                online_body = online_body.child(
                    div()
                        .flex()
                        .flex_col()
                        .gap(px(4.))
                        .when(pstyle, |d| d.px(px(18.)).pb(px(18.)))
                        .child(
                            div()
                                .when(pstyle, |d| {
                                    d.line_height(crate::ui::fs(17.6))
                                        .text_size(crate::ui::fs(11.))
                                        .text_color(if light {
                                            p.muted
                                        } else {
                                            crate::theme::tokens::fixed_rgba_f7f4ee9e()
                                        })
                                })
                                .when(!pstyle, |d| {
                                    d.text_size(crate::ui::fs(11.5)).text_color(p.dim)
                                })
                                .child(format!("「{}」没有搜到节目。", term)),
                        ),
                );
            }
        } else {
            online_body = online_body.child(
                div()
                    .text_size(crate::ui::fs(11.))
                    .text_color(p.dim)
                    .child(format!("「{}」· {} 个结果", term, hits.len())),
            );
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
                                    .text_size(crate::ui::fs(12.5))
                                    .text_color(p.ink)
                                    .overflow_hidden()
                                    .child(r.name.clone()),
                            )
                            .child(
                                div()
                                    .text_size(crate::ui::fs(10.5))
                                    .text_color(p.dim)
                                    .overflow_hidden()
                                    .child(r.artist.clone()),
                            ),
                    );
                if on {
                    row = row.child(
                        div()
                            .text_size(crate::ui::fs(11.))
                            .text_color(p.muted)
                            .child("已订阅"),
                    );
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
                    if pstyle {
                        "Apple Podcasts · Podcast Index".to_string()
                    } else {
                        "APPLE PODCASTS · PODCAST INDEX".to_string()
                    },
                ))
                .child(online_body),
            18.,
        );

        // 卡 2：本站目录（搜索框 + 三个下拉）
        let select_label = |label: String| {
            let mut d = div()
                .flex()
                .items_center()
                .justify_between()
                .cursor_pointer();
            if pstyle {
                // 真壳 `.pod-filter select`：30.5 高、10 横内距、8 圆角、12.5px 字，
                // 外观里没有自绘 chevron（原生 select 外观已去掉）。
                d = d
                    .h(px(30.5))
                    .px(px(10.))
                    .rounded(px(if light { 999. } else { 8. }))
                    .border_1()
                    .border_color(if maxi || mono {
                        p.line
                    } else if light {
                        crate::theme::tokens::fixed_rgba_16223a14()
                    } else {
                        crate::theme::tokens::fixed_rgba_ffffff1a()
                    })
                    .bg(if light {
                        crate::theme::tokens::fixed_rgba_ffffff8c()
                    } else if mono {
                        p.nav
                    } else {
                        crate::theme::tokens::fixed_rgba_ffffff0b()
                    })
                    .line_height(crate::ui::fs(12.5))
                    .text_size(crate::ui::fs(12.5))
                    .when(mono, |d| d.font_family("Consolas"))
                    .text_color(p.ink)
                    .when(maxi, |d| {
                        d.rounded(px(999.))
                            .bg(crate::theme::tokens::fixed_rgb_ffffff())
                    })
                    .when(mono, |d| d.rounded(px(0.)));
            } else {
                d = d
                    .gap(px(10.))
                    .h(px(34.))
                    .px(px(10.))
                    .border_1()
                    .border_color(p.line)
                    .text_size(crate::ui::fs(11.5))
                    .text_color(p.soft);
            }
            let d = d.child(div().child(label));
            // `.pod-filter select` 在真壳里是去掉原生箭头、也不额外画 chevron 的玻璃胶囊。
            if poster || pstyle {
                d
            } else {
                d.child(icons::icon("chevron_down", 11., p.muted))
            }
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
        let page_w = if maxi {
            // 极简放大目录面板铺满版心，四列卡按面板内宽等分。
            (self.ui.content_w() - 50.).max(320.)
        } else if mono {
            (self.ui.content_w() - 310.).max(320.)
        } else if custom {
            (self.ui.content_w() - 34.).max(320.)
        } else {
            match p.kind {
                Kind::News => 1160.0_f32,
                Kind::Plate => 1100.0,
                _ => 1032.0,
            }
            .min(self.ui.content_w())
        };
        // 极简放大目录面板两侧各 24px 内距，卡片要再扣掉这 48px 才能稳定四列。
        let card_w = ((page_w - if maxi { 160. } else { 36. }) / 4.).max(132.);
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
                        if maxi || mono {
                            p.line
                        } else if light {
                            crate::theme::tokens::white_80()
                        } else if liquid {
                            crate::theme::tokens::fixed_rgba_ffffff1f()
                        } else {
                            p.surface_line()
                        },
                        p.accent,
                    ))
                    .bg(if maxi {
                        crate::theme::tokens::fixed_rgb_ffffff()
                    } else if mono {
                        p.nav
                    } else if light {
                        crate::theme::tokens::fixed_rgba_ffffff8c()
                    } else if liquid {
                        crate::theme::tokens::fixed_rgba_ffffff0d()
                    } else {
                        p.surface()
                    })
                    .when(custom, |d| d.rounded(px(16.)).overflow_hidden())
                    .when(maxi || mono, |d| d.rounded(px(2.)))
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
                                    .text_size(crate::ui::fs(13.))
                                    .font_weight(FontWeight::BOLD)
                                    .whitespace_nowrap()
                                    .overflow_hidden()
                                    .text_ellipsis()
                                    .child(short(&show.name, 26)),
                            )
                            .child(
                                div()
                                    .text_size(crate::ui::fs(10.5))
                                    .text_color(p.muted)
                                    .whitespace_nowrap()
                                    .overflow_hidden()
                                    .text_ellipsis()
                                    .child(short(
                                        &show
                                            .categories
                                            .iter()
                                            .map(|c| localize_category(c))
                                            .collect::<Vec<_>>()
                                            .join(" · "),
                                        34,
                                    )),
                            )
                            .child(
                                div()
                                    .flex()
                                    .items_center()
                                    .justify_between()
                                    .mt(px(6.))
                                    .child(
                                        div()
                                            .text_size(crate::ui::fs(10.))
                                            .text_color(p.dim)
                                            .child(format!(
                                                "{} 集 · {} 篇",
                                                show.episodes, show.transcripts
                                            )),
                                    )
                                    .child(
                                        div()
                                            .id(format!("dsub-{}", sub_slug))
                                            .text_size(crate::ui::fs(11.))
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

        let directory = card(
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
                        .when(poster, |d| d.pb(px(26.)))
                        .when(!poster, |d| d.p(px(16.)))
                        .child(
                            fake_field("搜索本站节目、简介、分类…", None)
                                .id("disc-dir-field")
                                .on_click(cx.listener(|this, _, _, cx| this.go(Page::Search, cx))),
                        )
                        .child(
                            select_label(cat_label)
                                .when(poster, |d| d.min_w(px(74.)))
                                .id("disc-sel-cat")
                                .on_click(cx.listener(move |this, _, _, cx| {
                                    *this.ui.tab_mut() = (this.ui.tab() + 1) % (cat_count + 1);
                                    cx.notify();
                                })),
                        )
                        .child(
                            select_label(sort_label)
                                .when(poster, |d| d.min_w(px(100.)))
                                .id("disc-sel-sort")
                                .on_click(cx.listener(|this, _, _, cx| {
                                    *this.ui.disc_sort_mut() = (this.ui.disc_sort() + 1) % 3;
                                    cx.notify();
                                })),
                        )
                        .child(
                            select_label(sub_label)
                                .when(poster, |d| d.min_w(px(100.)))
                                .id("disc-sel-sub")
                                .on_click(cx.listener(|this, _, _, cx| {
                                    *this.ui.disc_sub_mut() = (this.ui.disc_sub() + 1) % 3;
                                    cx.notify();
                                })),
                        ),
                )
                .when(!poster, |d| {
                    d.child(div().px(px(16.)).pb(px(16.)).child(grid))
                }),
            14.,
        );

        let mut root = div().flex().flex_col().child(head);
        if custom {
            // 真壳液态玻璃发现页没有三标签页：在线搜索 + 本站目录 + 年度榜单同屏连续铺开。
            root = root.child(div().mt(px(16.)).child(online));
            root = root.child(div().mt(px(14.)).child(directory));
            root = root.child(div().mt(px(14.)).child(self.year_end_card(p, cx)));
        } else {
            root = root.child(tabs_row);
            // 切页签只让正文做 180ms 轻换场，页头与页签条保持不动。
            let mut body = div();
            if let Some(chart) = chart_card {
                body = body.child(chart);
            }
            if dtab == 1 {
                body = body.child(online);
            }
            if dtab == 2 {
                body = body.child(directory);
            }
            if let Some(ye) = year_end_card {
                body = body.child(ye);
            }
            root = root.child(crate::motion::swap_in(
                body,
                "disc-tab",
                self.ui.disc_tab_gen(),
            ));
        }
        if (dtab == 2 || custom) && poster {
            let ext_n = self.library.custom().len();
            root = root.child(
                div()
                    .flex()
                    .flex_col()
                    // 真壳：目录卡 mb14 + 站外订阅区块 margin-top 折叠后总距离 48。
                    .mt(px(34.))
                    .child(
                        div()
                            .flex()
                            .items_center()
                            .justify_between()
                            .mb(px(13.))
                            .child(
                                div()
                                    .line_height(crate::ui::fs(19.5))
                                    .text_size(crate::ui::fs(15.))
                                    .font_weight(FontWeight::EXTRA_BOLD)
                                    .text_color(p.ink)
                                    .child("站外订阅"),
                            )
                            .child(
                                div()
                                    .text_size(crate::ui::fs(11.))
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
                                .on_click(cx.listener(|this, _, _, _cx| {
                                    *this.ui.sheet_mut() = Some(Sheet::AddRss);
                                }))
                                .into_any_element(),
                        ),
                        213.5,
                        14.,
                    )),
            );
        }
        root
    }
}

/// 本站目录的 Apple Podcasts 分类 → 中文展示（真壳目录卡是「艺术 · 设计 · 英语」）。
fn localize_category(c: &str) -> &str {
    match c.trim() {
        "Arts" => "艺术",
        "Design" => "设计",
        "Technology" => "科技",
        "True Crime" => "真实罪案",
        "Society & Culture" => "社会与文化",
        "Science" => "科学",
        "Social Sciences" => "社会科学",
        "Comedy" => "喜剧",
        "TV & Film" => "影视",
        "Film" => "影视",
        "Film Reviews" => "影视评论",
        "TV Reviews" => "影视评论",
        "After Shows" => "节目后谈",
        "Education" => "教育",
        "Language Learning" => "语言学习",
        "English" => "英语",
        "Business" => "商业",
        "Careers" => "职业",
        "Entrepreneurship" => "创业",
        "Investing" => "投资",
        "Management" => "管理",
        "Marketing" => "营销",
        "Health & Fitness" => "健康与健身",
        "Medicine" => "医学",
        "Mental Health" => "心理健康",
        "Nutrition" => "营养",
        "Relationships" => "人际关系",
        "Self-Improvement" => "自我提升",
        "Kids & Family" => "儿童与家庭",
        "Parenting" => "育儿",
        "Leisure" => "休闲",
        "Hobbies" => "爱好",
        "Crafts" => "手作",
        "Fashion & Beauty" => "时尚与美",
        "Food" => "美食",
        "Home & Garden" => "家居与园艺",
        "Automotive" => "汽车",
        "Aviation" => "航空",
        "Music" => "音乐",
        "News" => "新闻",
        "History" => "历史",
        "Philosophy" => "哲学",
        "Religion & Spirituality" => "宗教与灵性",
        "Sports" => "体育",
        "Fiction" => "虚构",
        "Drama" => "剧情",
        "Books" => "图书",
        "Documentary" => "纪录片",
        "Performing Arts" => "表演艺术",
        "Visual Arts" => "视觉艺术",
        "Stand-Up" => "单口喜剧",
        "Improv" => "即兴",
        "Video Games" => "电子游戏",
        "Nature" => "自然",
        "Wilderness" => "荒野",
        "Chemistry" => "化学",
        "Physics" => "物理",
        "Astronomy" => "天文学",
        "Mathematics" => "数学",
        "Life Sciences" => "生命科学",
        "Earth Sciences" => "地球科学",
        other => other,
    }
}
