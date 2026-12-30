//! 自定义主题首页骨架：模块化账本（`archetype: ledger`）。
//!
//! 与内置主题的固定首页不同，这里严格按主题 `layout.home_modules` 的顺序与显隐
//! 逐段拼装；每段只用语义令牌，换配色不换结构、换骨架也不依赖内置 `Kind/Pack`。

use super::super::*;
use crate::app::{AppState, Page, short};
use crate::data::duration_label;
use crate::icons;
use crate::theme::Palette;
use crate::ui::{self};
use gpui::{Div, FontWeight, div, px};
use mt_core::theme::HomeModule;

impl AppState {
    pub(in crate::pages) fn home_ledger_modular(
        &mut self,
        p: &Palette,
        cx: &mut gpui::Context<Self>,
    ) -> Div {
        let modules = self.home_modules_effective();
        let subscribed = self.library.subscribed().clone();
        let catalog = self.library.catalog().shows.clone();
        let mut shows: Vec<crate::data::Show> = catalog.iter().cloned().collect();
        for c in self.library.custom() {
            shows.push(c.as_show());
        }
        let episodes = self.library.episodes().clone();
        let now_ep = self.current_episode().cloned();
        let elapsed: f32 = self.library.elapsed();

        let mut root = div().flex().flex_col().w_full().gap(px(22.));

        for module in modules {
            match module {
                HomeModule::Hero => {
                    let sub_count = shows
                        .iter()
                        .filter(|s| subscribed.contains(&s.slug))
                        .count();
                    let ep_count: u32 = shows
                        .iter()
                        .filter(|s| subscribed.contains(&s.slug))
                        .map(|s| s.episodes)
                        .sum();
                    let title = self.region_text("home.title", "Listen. Read.");
                    root = root.child(
                        div()
                            .flex()
                            .items_end()
                            .justify_between()
                            .gap(px(20.))
                            .pb(px(14.))
                            .border_b_1()
                            .border_color(p.line)
                            .child(
                                div()
                                    .flex()
                                    .flex_col()
                                    .items_start()
                                    .gap(px(6.))
                                    .child(
                                        div()
                                            .font_family(p.font_mono())
                                            .text_size(crate::ui::fs(10.5))
                                            .text_color(p.muted)
                                            .child(ui::tracked("PERSONAL PODCAST LEDGER")),
                                    )
                                    .child(
                                        div()
                                            .font_family(p.font_title())
                                            .text_size(crate::ui::fs(44.))
                                            .line_height(crate::ui::fs(48.))
                                            .font_weight(FontWeight::BOLD)
                                            .text_color(p.ink)
                                            .child(title),
                                    ),
                            )
                            .child(
                                div()
                                    .flex()
                                    .gap(px(22.))
                                    .pb(px(4.))
                                    .child(
                                        div()
                                            .flex()
                                            .flex_col()
                                            .items_end()
                                            .child(
                                                div()
                                                    .font_family(p.font_title())
                                                    .text_size(crate::ui::fs(24.))
                                                    .text_color(p.accent_ink)
                                                    .child(format!("{sub_count}")),
                                            )
                                            .child(
                                                div()
                                                    .text_size(crate::ui::fs(10.5))
                                                    .text_color(p.muted)
                                                    .child("订阅"),
                                            ),
                                    )
                                    .child(
                                        div()
                                            .flex()
                                            .flex_col()
                                            .items_end()
                                            .child(
                                                div()
                                                    .font_family(p.font_title())
                                                    .text_size(crate::ui::fs(24.))
                                                    .text_color(p.ink)
                                                    .child(format!("{ep_count}")),
                                            )
                                            .child(
                                                div()
                                                    .text_size(crate::ui::fs(10.5))
                                                    .text_color(p.muted)
                                                    .child("单集"),
                                            ),
                                    ),
                            ),
                    );
                }
                HomeModule::Search => {
                    let r = if p.sharp { 0. } else { p.radius.unwrap_or(12.) };
                    root = root.child(
                        div()
                            .id("arch-home-search")
                            .flex()
                            .items_center()
                            .gap(px(10.))
                            .h(px(46.))
                            .px(px(16.))
                            .rounded(px(r))
                            .border_1()
                            .border_color(p.line)
                            .bg(p.panel)
                            .shadow(if p.shadow_strength > 0. {
                                vec![
                                    gpui::BoxShadow::new(px(0.), px(4.), p.shadow().into())
                                        .blur_radius(px(18.)),
                                ]
                            } else {
                                Vec::new()
                            })
                            .cursor_pointer()
                            .on_click(cx.listener(|this, _, _, cx| {
                                this.go(Page::Search, cx);
                            }))
                            .child(icons::icon("search", 15., p.accent_ink))
                            .child(
                                div()
                                    .flex_1()
                                    .font_family(p.font())
                                    .text_size(crate::ui::fs(13.))
                                    .text_color(p.muted)
                                    .child("搜索播客、单集与文字稿"),
                            )
                            .child(
                                div()
                                    .px(px(8.))
                                    .py(px(2.))
                                    .rounded(px(6.))
                                    .border_1()
                                    .border_color(p.line2)
                                    .font_family(p.font_mono())
                                    .text_size(crate::ui::fs(10.))
                                    .text_color(p.dim)
                                    .child("Ctrl K"),
                            ),
                    );
                }
                HomeModule::Continue => {
                    if episodes.is_empty() {
                        continue;
                    }
                    let mut shelf = div().flex().flex_col().gap(px(10.)).child(ui::section_head(
                        p,
                        "继续收听",
                        "CONTINUE",
                        false,
                    ));
                    let mut row = div().flex().gap(px(12.)).flex_wrap();
                    for ep in episodes.iter().take(4) {
                        let ratio = if now_ep.as_ref().is_some_and(|e| e.id == ep.id) {
                            (elapsed / ep.seconds.max(1) as f32).clamp(0., 1.)
                        } else {
                            self.ratio(ep)
                        };
                        let click_id = ep.id.clone();
                        let card_r = if p.sharp { px(0.) } else { p.card_r() };
                        row = row.child(
                            div()
                                .id(format!("arch-cont-{}", ep.id))
                                .relative()
                                .flex()
                                .items_center()
                                .gap(px(12.))
                                .flex_basis(px(300.))
                                .flex_grow(1.)
                                .min_w(px(240.))
                                .overflow_hidden()
                                .p(px(12.))
                                .rounded(card_r)
                                .bg(p.card_fill())
                                .border_1()
                                .border_color(p.card_line())
                                .child(p.card_material())
                                .cursor_pointer()
                                .on_click(cx.listener(move |this, _, _, cx| {
                                    if let Some(found) = this
                                        .library
                                        .episodes()
                                        .iter()
                                        .find(|e| e.id == click_id)
                                        .cloned()
                                    {
                                        this.play_episode(found, cx);
                                    }
                                }))
                                .child(ui::cover(
                                    self.rt.art(),
                                    ui::initial_of(&ep.show),
                                    64.,
                                    &ep.slug,
                                    if p.sharp { 0. } else { p.radius.unwrap_or(8.) },
                                ))
                                .child(
                                    div()
                                        .flex()
                                        .flex_col()
                                        .flex_1()
                                        .min_w_0()
                                        .gap(px(4.))
                                        .child(
                                            div()
                                                .font_family(p.font())
                                                .text_size(crate::ui::fs(13.))
                                                .font_weight(FontWeight::SEMIBOLD)
                                                .text_color(p.ink)
                                                .overflow_hidden()
                                                .child(short(&ep.title, 30)),
                                        )
                                        .child(
                                            div()
                                                .text_size(crate::ui::fs(10.5))
                                                .text_color(p.muted)
                                                .child(format!(
                                                    "{} · {}",
                                                    short(&ep.show, 16),
                                                    duration_label(ep.seconds)
                                                )),
                                        )
                                        .child(ui::meter(p, ratio, 3.)),
                                ),
                        );
                    }
                    shelf = shelf.child(row);
                    root = root.child(shelf);
                }
                HomeModule::Latest => {
                    let Some(ref ep0) = episodes.first() else {
                        continue;
                    };
                    let _ = ep0;
                    let mut block = div().flex().flex_col().gap(px(10.)).child(ui::section_head(
                        p,
                        "最近更新",
                        "LATEST",
                        false,
                    ));
                    let mut list = div()
                        .relative()
                        .flex()
                        .flex_col()
                        .rounded(p.card_r())
                        .border_1()
                        .border_color(p.card_line())
                        .bg(p.card_fill())
                        .overflow_hidden()
                        .child(p.card_material());
                    for (i, ep) in episodes.iter().take(6).enumerate() {
                        let click_id = ep.id.clone();
                        let r = if p.sharp { 0. } else { p.radius.unwrap_or(6.) };
                        list = list.child(
                            div()
                                .id(format!("arch-latest-{}", ep.id))
                                .relative()
                                .flex()
                                .items_center()
                                .gap(px(12.))
                                .px(px(14.))
                                .py(px(9.))
                                .when(i > 0, |d| d.border_t_1().border_color(p.line2))
                                .cursor_pointer()
                                .on_click(cx.listener(move |this, _, _, cx| {
                                    if let Some(found) = this
                                        .library
                                        .episodes()
                                        .iter()
                                        .find(|e| e.id == click_id)
                                        .cloned()
                                    {
                                        this.play_episode(found, cx);
                                    }
                                }))
                                .child(
                                    div()
                                        .font_family(p.font_mono())
                                        .text_size(crate::ui::fs(10.))
                                        .text_color(p.dim)
                                        .w(px(64.))
                                        .flex_none()
                                        .child(format!("{:02}", i + 1)),
                                )
                                .child(ui::cover(
                                    self.rt.art(),
                                    ui::initial_of(&ep.show),
                                    36.,
                                    &ep.slug,
                                    r,
                                ))
                                .child(
                                    div()
                                        .flex()
                                        .flex_col()
                                        .flex_1()
                                        .min_w_0()
                                        .gap(px(2.))
                                        .child(
                                            div()
                                                .font_family(p.font())
                                                .text_size(crate::ui::fs(12.5))
                                                .text_color(p.ink)
                                                .overflow_hidden()
                                                .child(short(&ep.title, 48)),
                                        )
                                        .child(
                                            div()
                                                .text_size(crate::ui::fs(10.5))
                                                .text_color(p.muted)
                                                .child(format!("{} · {}", ep.show, ep.date)),
                                        ),
                                )
                                .child(
                                    div()
                                        .font_family(p.font_mono())
                                        .text_size(crate::ui::fs(10.5))
                                        .text_color(p.dim)
                                        .child(duration_label(ep.seconds)),
                                ),
                        );
                    }
                    block = block.child(list);
                    root = root.child(block);
                }
                HomeModule::Shows => {
                    let mut subs: Vec<crate::data::Show> = shows
                        .iter()
                        .filter(|s| subscribed.contains(&s.slug))
                        .cloned()
                        .collect();
                    if subs.is_empty() {
                        subs = shows.iter().take(8).cloned().collect();
                    }
                    if subs.is_empty() {
                        continue;
                    }
                    let mut grid = div().flex().gap(px(12.)).flex_wrap();
                    for show in subs.iter().take(8) {
                        let slug = show.slug.clone();
                        let name = show.name.clone();
                        let count = show.episodes;
                        grid = grid.child(
                            div()
                                .id(format!("arch-show-{}", slug))
                                .flex()
                                .flex_col()
                                .gap(px(6.))
                                .w(px(132.))
                                .cursor_pointer()
                                .on_click(cx.listener(move |this, _, _, cx| {
                                    this.open_show(&slug, cx);
                                }))
                                .child(ui::cover(
                                    self.rt.art(),
                                    ui::initial_of(&name),
                                    132.,
                                    &show.slug,
                                    if p.sharp { 0. } else { p.radius.unwrap_or(10.) },
                                ))
                                .child(
                                    div()
                                        .font_family(p.font())
                                        .text_size(crate::ui::fs(12.))
                                        .font_weight(FontWeight::SEMIBOLD)
                                        .text_color(p.ink)
                                        .overflow_hidden()
                                        .child(short(&name, 16)),
                                )
                                .child(
                                    div()
                                        .font_family(p.font_mono())
                                        .text_size(crate::ui::fs(10.))
                                        .text_color(p.muted)
                                        .child(format!("{count} 集")),
                                ),
                        );
                    }
                    root = root.child(
                        div()
                            .flex()
                            .flex_col()
                            .gap(px(10.))
                            .child(ui::section_head(p, "我的播客", "SHOWS", false))
                            .child(grid),
                    );
                }
                HomeModule::Picks => {
                    let picks: Vec<crate::data::Show> = shows
                        .iter()
                        .filter(|s| !subscribed.contains(&s.slug))
                        .take(5)
                        .cloned()
                        .collect();
                    if picks.is_empty() {
                        continue;
                    }
                    let mut strip = div().flex().gap(px(10.)).flex_col();
                    let mut row = div().flex().gap(px(10.));
                    for show in picks {
                        let slug = show.slug.clone();
                        row = row.child(
                            div()
                                .id(format!("arch-pick-{}", slug))
                                .flex()
                                .items_center()
                                .gap(px(10.))
                                .px(px(12.))
                                .py(px(8.))
                                .rounded(p.card_r())
                                .bg(p.card_fill())
                                .border_1()
                                .border_color(p.card_line())
                                .relative()
                                .overflow_hidden()
                                .child(p.card_material())
                                .cursor_pointer()
                                .on_click(cx.listener(move |this, _, _, cx| {
                                    this.open_show(&slug, cx);
                                }))
                                .child(ui::cover(
                                    self.rt.art(),
                                    ui::initial_of(&show.name),
                                    34.,
                                    &show.slug,
                                    if p.sharp { 0. } else { p.radius.unwrap_or(6.) },
                                ))
                                .child(
                                    div()
                                        .font_family(p.font())
                                        .text_size(crate::ui::fs(11.5))
                                        .text_color(p.soft)
                                        .child(short(&show.name, 14)),
                                ),
                        );
                    }
                    strip = strip
                        .child(ui::section_head(p, "发现更多", "DISCOVER", false))
                        .child(row);
                    root = root.child(strip);
                }
            }
        }
        root
    }
}
