//! 自定义主题资料库骨架：模块化网格（`grid`）与索引列表（`list`）。

use super::super::*;
use crate::app::{AppState, Page, short};
use crate::data::{Episode, Show};
use crate::form::Field;
use crate::icons;
use crate::theme::Palette;
use crate::ui::{self};
use gpui::{Div, FontWeight, div, px};
use mt_core::theme::LibraryModule;

impl AppState {
    /// 自定义主题资料库入口：按 `layout.library` 选骨架并复用已过滤的数据。
    pub(in crate::pages) fn library_skeleton(
        &mut self,
        p: &Palette,
        cx: &mut gpui::Context<Self>,
        shows: &[&Show],
        episodes: &[Episode],
        subs: usize,
        query: &str,
    ) -> Div {
        let sk = p.skeleton.map(|s| s.library);
        match sk {
            Some(mt_core::theme::LibraryArchetype::List) => {
                self.library_list_skeleton(p, cx, shows, subs)
            }
            Some(mt_core::theme::LibraryArchetype::Console) => self.library_console(p, cx),
            Some(mt_core::theme::LibraryArchetype::Spotlight) => {
                self.library_maxi(p, cx, shows, subs, query)
            }
            Some(mt_core::theme::LibraryArchetype::Terminal) => {
                self.library_mono(p, cx, shows, subs, query)
            }
            Some(mt_core::theme::LibraryArchetype::Glass) => {
                let list: Vec<Show> = shows.iter().map(|s| (*s).clone()).collect();
                self.library_liquid(p, cx, list, &format!("{subs} 个订阅"), query.is_empty())
            }
            _ => self.library_grid_modular(p, cx, shows, episodes, subs),
        }
    }

    fn library_grid_modular(
        &mut self,
        p: &Palette,
        cx: &mut gpui::Context<Self>,
        shows: &[&Show],
        episodes: &[Episode],
        subs: usize,
    ) -> Div {
        let modules = self.library_modules_effective();
        let tab = self.ui.tab();
        let mut root = div().flex().flex_col().w_full().gap(px(14.)).child(
            div()
                .flex()
                .items_end()
                .justify_between()
                .gap(px(16.))
                .pb(px(10.))
                .border_b_1()
                .border_color(p.line)
                .child(
                    div()
                        .flex()
                        .flex_col()
                        .items_start()
                        .gap(px(4.))
                        .child(
                            div()
                                .font_family(p.font_mono())
                                .text_size(crate::ui::fs(10.5))
                                .text_color(p.muted)
                                .child(ui::tracked("YOUR COLLECTION")),
                        )
                        .child(
                            div()
                                .font_family(p.font_title())
                                .text_size(crate::ui::fs(30.))
                                .font_weight(FontWeight::BOLD)
                                .text_color(p.ink)
                                .child("播客库"),
                        ),
                )
                .child(
                    div()
                        .text_size(crate::ui::fs(12.))
                        .text_color(p.muted)
                        .child(format!("{subs} 个订阅")),
                ),
        );

        for module in modules {
            match module {
                LibraryModule::Search => {
                    root = root.child(self.filter_bar(p, Field::LibraryQ, cx));
                }
                LibraryModule::Tabs => {
                    let mut row = div().flex().items_center().gap(px(8.)).flex_wrap();
                    for (i, label) in ["全部", "节目", "单集", "文字稿库"].into_iter().enumerate()
                    {
                        row = row.child(
                            ui::chip(self.rt.motion(), p, label, tab == i)
                                .id(("arch-libtab", i))
                                .on_click(cx.listener(move |this, _, _, cx| {
                                    *this.ui.tab_mut() = i;
                                    *this.ui.page_mut() = Page::Library;
                                    cx.notify();
                                })),
                        );
                    }
                    root = root.child(row);
                }
                LibraryModule::Groups => {
                    let groups = self.library.show_groups().clone();
                    let active_id = self.active_group().map(|g| g.id);
                    let mut row = div().flex().items_center().gap(px(8.)).flex_wrap();
                    row = row.child(
                        ui::chip(self.rt.motion(), p, "全部节目", active_id.is_none())
                            .id("arch-grp-all")
                            .on_click(cx.listener(|this, _, _, cx| this.group_pick(None, cx))),
                    );
                    for g in groups.iter() {
                        let gid = g.id;
                        let label = format!("{} · {}", g.name, g.shows.len());
                        row = row.child(
                            ui::chip(self.rt.motion(), p, &label, active_id == Some(gid))
                                .id(("arch-grp", gid as usize))
                                .on_click(cx.listener(move |this, _, _, cx| {
                                    this.group_pick(Some(gid), cx)
                                })),
                        );
                    }
                    root = root.child(row);
                }
                LibraryModule::Shows => {
                    if shows.is_empty() {
                        root = root.child(
                            div()
                                .w_full()
                                .py(px(34.))
                                .flex()
                                .justify_center()
                                .text_size(crate::ui::fs(12.5))
                                .text_color(p.dim)
                                .child("还没有订阅"),
                        );
                        continue;
                    }
                    let mut grid = div().flex().flex_wrap().gap(px(12.));
                    for show in shows.iter() {
                        let slug = show.slug.clone();
                        let name = show.name.clone();
                        let cats = show.categories.join(" · ");
                        grid = grid.child(
                            div()
                                .id(format!("arch-showcard-{}", slug))
                                .flex()
                                .items_center()
                                .gap(px(12.))
                                .w(px(300.))
                                .h(px(112.))
                                .relative()
                                .overflow_hidden()
                                .p(px(12.))
                                .rounded(p.card_r())
                                .bg(p.card_fill())
                                .border_1()
                                .border_color(p.card_line())
                                .child(p.card_material())
                                .cursor_pointer()
                                .on_click(cx.listener(move |this, _, _, cx| {
                                    this.open_show(&slug, cx);
                                }))
                                .child(ui::cover(
                                    self.rt.art(),
                                    ui::initial_of(&name),
                                    80.,
                                    &show.slug,
                                    if p.sharp { 0. } else { p.radius.unwrap_or(10.) },
                                ))
                                .child(
                                    div()
                                        .flex()
                                        .flex_col()
                                        .flex_1()
                                        .min_w(px(0.))
                                        .gap(px(4.))
                                        .child(
                                            div()
                                                .font_family(p.font())
                                                .text_size(crate::ui::fs(14.))
                                                .font_weight(FontWeight::SEMIBOLD)
                                                .text_color(p.ink)
                                                .overflow_hidden()
                                                .child(short(&name, 20)),
                                        )
                                        .child(
                                            div()
                                                .text_size(crate::ui::fs(10.))
                                                .text_color(p.muted)
                                                .overflow_hidden()
                                                .child(short(&cats, 26)),
                                        )
                                        .child(
                                            div()
                                                .font_family(p.font_mono())
                                                .text_size(crate::ui::fs(10.))
                                                .text_color(p.dim)
                                                .child(format!(
                                                    "{} 集 · {} 篇文字稿",
                                                    show.episodes, show.transcripts
                                                )),
                                        ),
                                ),
                        );
                    }
                    root = root.child(grid);
                }
                LibraryModule::Episodes => {
                    if episodes.is_empty() {
                        continue;
                    }
                    let mut list = div()
                        .relative()
                        .flex()
                        .flex_col()
                        .rounded(p.card_r())
                        .border_1()
                        .border_color(p.card_line())
                        .bg(p.card_fill())
                        .overflow_hidden()
                        .child(p.card_material())
                        .child(
                            div()
                                .px(px(14.))
                                .py(px(10.))
                                .text_size(crate::ui::fs(11.5))
                                .text_color(p.muted)
                                .child("最新单集"),
                        );
                    for ep in episodes.iter().take(8) {
                        list = list.child(self.episode_row(p, ep, cx));
                    }
                    root = root.child(list);
                }
            }
        }
        root
    }

    fn library_list_skeleton(
        &mut self,
        p: &Palette,
        cx: &mut gpui::Context<Self>,
        shows: &[&Show],
        subs: usize,
    ) -> Div {
        let mut rail = div()
            .w(px(190.))
            .flex_shrink_0()
            .flex()
            .flex_col()
            .gap(px(4.))
            .p(px(12.))
            .rounded(p.card_r())
            .bg(p.panel2)
            .border_1()
            .border_color(p.line2)
            .child(
                div()
                    .font_family(p.font_mono())
                    .text_size(crate::ui::fs(10.))
                    .text_color(p.muted)
                    .mb(px(4.))
                    .child(ui::tracked("INDEX")),
            )
            .child(
                div()
                    .font_family(p.font_title())
                    .text_size(crate::ui::fs(18.))
                    .font_weight(FontWeight::BOLD)
                    .text_color(p.ink)
                    .child("播客库"),
            )
            .child(
                div()
                    .mb(px(6.))
                    .text_size(crate::ui::fs(11.))
                    .text_color(p.muted)
                    .child(format!("{subs} 个订阅")),
            );
        for show in shows.iter().take(12) {
            let slug = show.slug.clone();
            rail = rail.child(
                div()
                    .id(format!("arch-list-rail-{}", slug))
                    .px(px(8.))
                    .py(px(5.))
                    .rounded(if p.sharp { px(0.) } else { px(6.) })
                    .text_size(crate::ui::fs(11.5))
                    .text_color(p.soft)
                    .cursor_pointer()
                    .overflow_hidden()
                    .child(short(&show.name, 14))
                    .on_click(cx.listener(move |this, _, _, cx| {
                        this.open_show(&slug, cx);
                    })),
            );
        }

        let mut rows = div()
            .relative()
            .flex()
            .flex_col()
            .flex_1()
            .min_w(px(0.))
            .rounded(p.card_r())
            .border_1()
            .border_color(p.card_line())
            .bg(p.card_fill())
            .overflow_hidden()
            .child(p.card_material());
        for (i, show) in shows.iter().enumerate() {
            let slug = show.slug.clone();
            let name = show.name.clone();
            let cats = show.categories.join(" · ");
            rows = rows.child(
                div()
                    .id(format!("arch-list-row-{}", slug))
                    .flex()
                    .items_center()
                    .gap(px(12.))
                    .px(px(14.))
                    .py(px(10.))
                    .when(i > 0, |d| d.border_t_1().border_color(p.line2))
                    .cursor_pointer()
                    .on_click(cx.listener(move |this, _, _, cx| {
                        this.open_show(&slug, cx);
                    }))
                    .child(
                        div()
                            .w(px(30.))
                            .font_family(p.font_mono())
                            .text_size(crate::ui::fs(10.))
                            .text_color(p.dim)
                            .child(format!("{:02}", i + 1)),
                    )
                    .child(ui::cover(
                        self.rt.art(),
                        ui::initial_of(&name),
                        40.,
                        &show.slug,
                        if p.sharp { 0. } else { p.radius.unwrap_or(6.) },
                    ))
                    .child(
                        div()
                            .flex()
                            .flex_col()
                            .flex_1()
                            .min_w(px(0.))
                            .child(
                                div()
                                    .font_family(p.font())
                                    .text_size(crate::ui::fs(13.))
                                    .font_weight(FontWeight::SEMIBOLD)
                                    .text_color(p.ink)
                                    .child(short(&name, 32)),
                            )
                            .child(
                                div()
                                    .text_size(crate::ui::fs(10.5))
                                    .text_color(p.muted)
                                    .child(short(&cats, 36)),
                            ),
                    )
                    .child(
                        div()
                            .font_family(p.font_mono())
                            .text_size(crate::ui::fs(10.5))
                            .text_color(p.dim)
                            .child(format!("{} 集", show.episodes)),
                    )
                    .child(icons::icon("chevron_right", 14., p.muted)),
            );
        }
        div()
            .flex()
            .items_start()
            .gap(px(14.))
            .w_full()
            .when(self.ui.narrow(), |d| d.flex_col())
            .child(rail)
            .child(rows)
    }
}
