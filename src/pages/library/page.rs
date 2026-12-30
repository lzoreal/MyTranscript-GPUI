//! 播客库 + 单集页：卡片网格、单集信息、单集/章节列表。

use super::super::*;
use crate::app::{AppState, Page, Sheet, short};
use crate::form::Field;
use crate::icons;
use crate::theme::{Kind, Palette};
use crate::ui::{self};
use gpui::{Div, FontWeight, MouseButton, div, px};

impl AppState {
    pub(in crate::pages) fn page_library(
        &mut self,
        p: &Palette,
        cx: &mut gpui::Context<Self>,
    ) -> Div {
        if p.kind == Kind::Console {
            return self.library_console(p, cx);
        }
        // 目录用 Arc 持有，clone 是 O(1)；自建订阅（OPML / 手填 RSS / 在线搜索）单独成小 Vec。
        let catalog_shows = self.library.catalog().shows.clone();
        let custom: Vec<_> = self.library.custom().iter().map(|c| c.as_show()).collect();
        let mut shows: Vec<_> = catalog_shows.iter().chain(custom.iter()).collect();
        // 区域覆盖里的 `"catalog.order": ["slug", …]` 决定播客库顺序（没列到的跟在后头）
        if let Ok(order) = serde_json::from_str::<serde_json::Value>(self.prefs.region_json())
            && let Some(list) = order.get("catalog.order").and_then(|v| v.as_array())
        {
            let keys: Vec<String> = list
                .iter()
                .filter_map(|v| v.as_str().map(|s| s.to_string()))
                .collect();
            shows.sort_by_key(|s| keys.iter().position(|k| k == &s.slug).unwrap_or(usize::MAX));
        }
        // 播客库只列已订阅节目；搜索框与真壳一致在节目名 + 简介里就地过滤。
        shows.retain(|s| self.library.subscribed().contains(&s.slug));
        let subs = shows.len();
        let query_raw = self.ui.library_q().trim().to_lowercase();
        if !query_raw.is_empty() {
            shows.retain(|s| {
                format!("{} {}", s.name, s.desc)
                    .to_lowercase()
                    .contains(&query_raw)
            });
        }
        let visible_slugs: Vec<String> = shows.iter().map(|s| s.slug.clone()).collect();
        let active_grp = self.active_group();
        if let Some(g) = &active_grp {
            let allowed = crate::store::group_filter(Some(g), &visible_slugs);
            shows.retain(|s| allowed.iter().any(|x| x == &s.slug));
        }
        let sub_label = if query_raw.is_empty() {
            format!("{} 个订阅", subs)
        } else {
            format!("{} 个订阅 · 匹配 {}", subs, shows.len())
        };
        let sub_names: std::collections::HashSet<&str> =
            shows.iter().map(|s| s.name.as_str()).collect();
        let episodes: Vec<_> = self
            .library
            .episodes()
            .iter()
            .filter(|e| {
                sub_names.contains(e.show.as_str())
                    || self.library.custom().iter().any(|c| c.name == e.show)
            })
            .cloned()
            .collect();
        let tab = self.ui.tab();
        let _total_eps: u32 = shows.iter().map(|s| s.episodes).sum();
        let _total_tr: u32 = shows.iter().map(|s| s.transcripts).sum();

        if p.pack.island() {
            let list: Vec<crate::data::Show> = shows.iter().map(|s| (*s).clone()).collect();
            return self.library_liquid(p, cx, list, &sub_label, query_raw.is_empty());
        }
        if p.pack == crate::theme::Pack::MinimalMaxi {
            return self.library_maxi(p, cx, &shows, subs, &query_raw);
        }
        if p.pack == crate::theme::Pack::MonoTech {
            return self.library_mono(p, cx, &shows, subs, &query_raw);
        }
        if p.skeleton.is_some() {
            return self.library_skeleton(p, cx, &shows, &episodes, subs, &query_raw);
        }

        let tabs = div().flex().items_center().gap(px(8.)).children(
            ["全部", "节目", "单集", "文字稿库"]
                .into_iter()
                .enumerate()
                .map(|(i, label)| {
                    ui::chip(self.rt.motion(), p, label, tab == i)
                        .id(("libtab", i))
                        .on_click(cx.listener(move |this, _, _, cx| {
                            *this.ui.tab_mut() = i;
                            *this.ui.page_mut() = Page::Library;
                            cx.notify();
                        }))
                }),
        );

        // 节目分组筛选条：全部 / 各分组（可删）/ 当前列表成组
        let groups = self.library.show_groups().clone();
        let active_id = active_grp.as_ref().map(|g| g.id);
        let group_edit = *self.ui.group_edit();
        let mut gbar = div().flex().items_center().gap(px(8.)).flex_wrap();
        gbar = gbar.child(
            ui::chip(self.rt.motion(), p, "全部节目", active_id.is_none())
                .id("grp-all")
                .on_click(cx.listener(|this, _, _, cx| this.group_pick(None, cx))),
        );
        for g in groups.iter() {
            let gid = g.id;
            let glabel = format!("{} · {}", g.name, g.shows.len());
            gbar = gbar.child(
                div()
                    .flex()
                    .items_center()
                    .gap(px(2.))
                    .child(
                        ui::chip(self.rt.motion(), p, &glabel, active_id == Some(gid))
                            .id(("grp", gid as usize))
                            .on_click(
                                cx.listener(move |this, _, _, cx| this.group_pick(Some(gid), cx)),
                            ),
                    )
                    .child(
                        div()
                            .id(("grp-edit", gid as usize))
                            .px(px(4.))
                            .cursor_pointer()
                            .text_size(crate::ui::fs(10.))
                            .text_color(p.dim)
                            .child("✎")
                            .tooltip(ui::tip("重命名分组"))
                            .on_click(cx.listener(move |this, _, window, cx| {
                                this.group_begin_rename(gid, window, cx)
                            })),
                    )
                    .child(
                        div()
                            .id(("grp-del", gid as usize))
                            .px(px(4.))
                            .cursor_pointer()
                            .text_size(crate::ui::fs(10.))
                            .text_color(p.dim)
                            .child("✕")
                            .tooltip(ui::tip("删除分组"))
                            .on_click(cx.listener(move |this, _, _, cx| this.group_del(gid, cx))),
                    ),
            );
        }
        if let Some(gid) = group_edit
            && groups.iter().any(|g| g.id == gid)
        {
            gbar = gbar.child(
                div()
                    .flex()
                    .flex_wrap()
                    .items_center()
                    .gap(px(8.))
                    .child(self.input_row(
                        p,
                        crate::form::Field::GroupName,
                        "分组名",
                        "例如：必听节目",
                        200.,
                        cx,
                    ))
                    .child(
                        ui::pill_button(self.rt.motion(), p, "保存", true)
                            .id("grp-name-save")
                            .on_click(cx.listener(|this, _, _, cx| this.group_rename_commit(cx))),
                    )
                    .child(
                        ui::pill_button(self.rt.motion(), p, "取消", false)
                            .id("grp-name-cancel")
                            .on_click(cx.listener(|this, _, _, cx| this.group_rename_cancel(cx))),
                    ),
            );
        }
        let vis_for_group = visible_slugs.clone();
        gbar = gbar.child(
            ui::pill_button(self.rt.motion(), p, "＋ 当前列表成组", false)
                .id("grp-add")
                .when(visible_slugs.is_empty(), |d| d.opacity(0.45))
                .on_click(
                    cx.listener(move |this, _, _, cx| this.group_add(vis_for_group.clone(), cx)),
                ),
        );

        // 官方库页头：YOUR COLLECTION / 播客库 / N 个订阅，右侧四个动作按钮，下方全宽搜索框
        let head = ui::page_head(
            p,
            "YOUR COLLECTION",
            "播客库",
            &sub_label,
            div()
                .flex()
                .items_center()
                .gap(px(8.))
                .child(
                    ui::pill_button(self.rt.motion(), p, "选择导入内置源", false)
                        .id("lib-builtin")
                        .on_click(cx.listener(|this, _, _, cx| {
                            *this.ui.sheet_mut() = Some(crate::app::Sheet::Builtin);
                            cx.notify();
                        })),
                )
                .child(
                    ui::pill_button(self.rt.motion(), p, "OPML 导入", false)
                        .id("lib-opml-in")
                        .on_click(cx.listener(|this, _, _, cx| this.opml_import(cx))),
                )
                .child(
                    ui::pill_button(self.rt.motion(), p, "OPML 导出", false)
                        .id("lib-opml-out")
                        .on_click(cx.listener(|this, _, _, cx| this.opml_export(cx))),
                )
                .child(
                    ui::pill_button(self.rt.motion(), p, "＋ 添加播客", true)
                        .id("lib-add")
                        .on_click(cx.listener(|this, _, _, cx| {
                            *this.ui.sheet_mut() = Some(Sheet::AddRss);
                            cx.notify();
                        })),
                ),
        );
        // 全宽搜索条：与真壳一致是原生输入（`#libraryFilter`），输入即时过滤
        let focused = self.ui.field_focus() == Some(Field::LibraryQ);
        let field = self.input_row_bare_grow(p, Field::LibraryQ, 32., cx);
        let searchbar = div()
            .id("lib-search")
            .flex()
            .items_center()
            .gap(px(8.))
            .h(px(34.))
            .px(px(11.))
            .mb(px(14.))
            .border_1()
            .border_color(if focused { p.accent } else { p.line })
            .bg(p.panel)
            .cursor_text()
            .when(p.pack.poster(), |d| {
                d.h(px(42.))
                    .mb(px(14.))
                    .rounded(px(10.))
                    .border_color(p.line2)
                    .bg(crate::theme::tokens::white_04())
            })
            .child(icons::icon("search", 13., p.muted))
            .child(field)
            .on_mouse_down(
                MouseButton::Left,
                cx.listener(|this, _, window, cx| {
                    *this.ui.field_focus_mut() = Some(Field::LibraryQ);
                    let handle = this.ui.field_handle().clone();
                    window.focus(&handle, cx);
                    cx.stop_propagation();
                    cx.notify();
                }),
            );
        let empty = || {
            let mut block = div()
                .flex()
                .flex_col()
                .items_center()
                .justify_center()
                .gap(px(4.))
                .w_full()
                .min_h(px(180.))
                .py(px(24.))
                .text_align(gpui::TextAlign::Center)
                .text_size(crate::ui::fs(12.5))
                .text_color(p.dim)
                .child(if query_raw.is_empty() {
                    "还没有订阅。"
                } else {
                    "没有匹配的播客。"
                });
            if query_raw.is_empty() {
                block = block.child(
                    div()
                        .mt(px(8.))
                        .flex()
                        .items_center()
                        .gap(px(8.))
                        .child(
                            ui::pill_button(self.rt.motion(), p, "选择导入内置源", true)
                                .id("lib-empty-builtin")
                                .on_click(cx.listener(|this, _, _, cx| {
                                    *this.ui.sheet_mut() = Some(crate::app::Sheet::Builtin);
                                    cx.notify();
                                })),
                        )
                        .child(
                            ui::pill_button(self.rt.motion(), p, "去发现页", false)
                                .id("lib-empty-discover")
                                .on_click(cx.listener(|this, _, _, cx| {
                                    this.go(Page::Discover, cx);
                                })),
                        ),
                );
            }
            block
        };
        let body = if shows.is_empty() {
            empty()
        } else if tab == 2 {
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
                        .child(self.rt.motion().hover_wash(
                            format!("tr-{}", slug),
                            gpui::Hsla::from(p.wash()),
                            px(0.),
                        ))
                        .on_click(cx.listener(move |this, _, _, cx| {
                            this.open_reader_latest(&slug, cx);
                        }))
                        .child(ui::cover(
                            self.rt.art(),
                            ui::initial_of(&show.name),
                            36.,
                            &show.slug,
                            4.,
                        ))
                        .child(
                            div()
                                .flex()
                                .flex_col()
                                .flex_1()
                                .min_w_0()
                                .child(
                                    div()
                                        .font_family(p.font())
                                        .text_size(crate::ui::fs(13.5))
                                        .child(show.name.clone()),
                                )
                                .child(
                                    div()
                                        .text_size(crate::ui::fs(9.5))
                                        .text_color(p.muted)
                                        .child(format!("{} 篇文字稿", show.transcripts)),
                                ),
                        )
                        .child(
                            div()
                                .text_size(crate::ui::fs(10.5))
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
                let on = self.library.subscribed().contains(&slug);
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
                        .border_color(self.rt.motion().hover_color(
                            format!("show-{slug}"),
                            p.line2,
                            p.line,
                        ))
                        .cursor_pointer()
                        .child(
                            self.rt
                                .motion()
                                .hover_probe(format!("show-{slug}"), format!("show-{slug}")),
                        )
                        .on_click(cx.listener(move |this, _, _, cx| {
                            this.open_show_latest(&slug, cx);
                        }))
                        .child(ui::cover_ring(self.rt.art(), p, 84., &show.slug))
                        .child(
                            div()
                                .flex()
                                .flex_col()
                                .flex_1()
                                .min_w_0()
                                .child(
                                    div()
                                        .font_family(p.font())
                                        .text_size(crate::ui::fs(15.))
                                        .overflow_hidden()
                                        .child(short(&show.name, 22)),
                                )
                                .child(
                                    div()
                                        .mt(px(3.))
                                        .text_size(crate::ui::fs(9.5))
                                        .text_color(p.muted)
                                        .child(short(
                                            &show.categories.join(" · ").to_uppercase(),
                                            30,
                                        )),
                                )
                                .child(
                                    div()
                                        .mt(px(6.))
                                        .text_size(crate::ui::fs(10.5))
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
                                                .text_size(crate::ui::fs(10.5))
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

        if p.pack.poster() {
            let panel_w = (self.ui.page_w() - self.ui.page_w() * 0.032 - 78. - 32.).max(300.);
            let cols = ((panel_w + 2.) / 198.).floor().max(1.);
            // 减 0.5 抵消 flex-wrap 的亚像素取整，避免 4 列恰好在边界被折成 3 列
            let tile_w = ((panel_w - (cols - 1.) * 2.) / cols - 0.5).floor();
            let poster_cat = |s: &str| crate::pages::home::poster::cn_cat(s);
            let body = if shows.is_empty() {
                // 海报墙 `#libraryGrid` 是 minmax(196px,1fr) 网格，空态 `.empty-line`
                // 作为单个格位落在左侧：虚线卡 + 环形圆点 + 纵向两枚按钮。
                let mut card = div()
                    .flex()
                    .flex_col()
                    .items_center()
                    .justify_center()
                    .gap(px(8.))
                    .w(px(196.))
                    .min_h(px(248.))
                    .px(px(12.))
                    .py(px(44.))
                    .rounded(px(10.))
                    .border_1()
                    .border_dashed()
                    .border_color(crate::theme::tokens::fixed_rgba_ffffff22())
                    .bg(crate::theme::tokens::fixed_rgba_ffffff05())
                    .text_align(gpui::TextAlign::Center)
                    .text_size(crate::ui::fs(12.5))
                    .text_color(p.muted)
                    .child(
                        div()
                            .flex()
                            .items_center()
                            .justify_center()
                            .size(px(34.))
                            .mb(px(2.))
                            .rounded(px(17.))
                            .border_1()
                            .border_color(p.line2)
                            .bg(p.panel)
                            .child(
                                div()
                                    .size(px(10.))
                                    .rounded(px(5.))
                                    .bg(p.accent.opacity(0.26)),
                            ),
                    )
                    .child(if query_raw.is_empty() {
                        "还没有订阅。"
                    } else {
                        "没有匹配的播客。"
                    });
                if query_raw.is_empty() {
                    card = card
                        .child(
                            div().mt(px(4.)).child(
                                ui::pill_button(self.rt.motion(), p, "选择导入内置源", true)
                                    .id("lib-empty-builtin")
                                    .on_click(cx.listener(|this, _, _, cx| {
                                        *this.ui.sheet_mut() = Some(crate::app::Sheet::Builtin);
                                        cx.notify();
                                    })),
                            ),
                        )
                        .child(
                            div().child(
                                ui::pill_button(self.rt.motion(), p, "去发现页", false)
                                    .id("lib-empty-discover")
                                    .on_click(cx.listener(|this, _, _, cx| {
                                        this.go(Page::Discover, cx);
                                    })),
                            ),
                        );
                }
                div().flex().w_full().child(card)
            } else {
                let mut grid = div().flex().flex_wrap().gap(px(2.));
                for (i, show) in shows.iter().enumerate() {
                    let slug = show.slug.clone();
                    let name = show.name.clone();
                    let meta = show
                        .categories
                        .iter()
                        .take(2)
                        .map(|c| poster_cat(c))
                        .collect::<Vec<_>>()
                        .join(" · ");
                    let num = format!("{:02}", i + 1);
                    let tile = div()
                        .id(format!("show-{slug}"))
                        .relative()
                        .w(px(tile_w))
                        .h(px(tile_w))
                        .overflow_hidden()
                        .bg(p.coverbg)
                        .cursor_pointer()
                        .on_click(cx.listener(move |this, _, _, cx| {
                            this.open_show_latest(&slug, cx);
                        }))
                        .child(ui::cover_box(
                            self.rt.art(),
                            ui::initial_of(&name),
                            tile_w,
                            tile_w,
                            &show.slug,
                            0.,
                        ))
                        .child(
                            div()
                                .absolute()
                                .top(px(0.))
                                .left(px(0.))
                                .right(px(0.))
                                .bottom(px(0.))
                                .bg(gpui::linear_gradient(
                                    180.,
                                    gpui::linear_color_stop(crate::theme::tokens::clear(), 0.35),
                                    gpui::linear_color_stop(
                                        crate::theme::tokens::fixed_rgba_000000c4(),
                                        1.,
                                    ),
                                )),
                        )
                        .child(
                            div()
                                .absolute()
                                .left(px(0.))
                                .right(px(0.))
                                .bottom(px(0.))
                                .flex()
                                .flex_col()
                                .child(
                                    div()
                                        .px(px(12.))
                                        .pt(px(30.))
                                        .flex()
                                        .flex_col()
                                        .items_start()
                                        .child(
                                            // AES-09：丝印红编号在白底封面上只有约 3.1:1，
                                            // 加一块近乎不透明的黑底牌（印在海报上的索引签），
                                            // 亮封面下约 5.4:1、暗封面下约 6.8:1。
                                            div()
                                                .px(px(3.))
                                                .py(px(1.))
                                                .bg(crate::theme::tokens::fixed_rgba_000000e0())
                                                .font_family("Consolas")
                                                .text_size(crate::ui::fs(10.5))
                                                .font_weight(FontWeight::BOLD)
                                                .text_color(p.accent)
                                                .child(num),
                                        ),
                                )
                                .child(
                                    div()
                                        .px(px(12.))
                                        .mt(px(5.))
                                        .text_size(crate::ui::fs(17.5))
                                        .line_height(crate::ui::fs(19.))
                                        .font_weight(FontWeight::BOLD)
                                        .text_color(p.ink)
                                        .line_clamp(2)
                                        .child(name),
                                )
                                .child(
                                    div()
                                        .px(px(12.))
                                        .mt(px(4.))
                                        .pb(px(12.))
                                        .text_size(crate::ui::fs(10.5))
                                        .text_color(p.muted)
                                        .overflow_hidden()
                                        .whitespace_nowrap()
                                        .child(meta),
                                ),
                        );
                    grid = grid.child(tile);
                }
                grid
            };
            // AES-01：播客库不再套外层圆角描边面板，也不内嵌搜索框——
            // 网格直接铺到版心，容器交给暗房底（标准①④）；搜索走顶部药丸 / Ctrl+K。
            return div()
                .flex()
                .flex_col()
                .child(head)
                .child(div().mt(px(8.)).child(body));
        }

        div()
            .flex()
            .flex_col()
            .child(head)
            .child(searchbar)
            .child(div().mb(px(8.)).child(tabs))
            .child(div().mb(px(14.)).child(gbar))
            .child(div().mt(px(16.)).child(body))
    }
}
