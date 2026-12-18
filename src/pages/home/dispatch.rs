//! 首页五种形态：原型 / 苹果 / Spotify / 报纸 / 播控台，按主题包分派。

use super::super::*;
use crate::app::{AppState, Page, short};
use crate::icons;
use crate::theme::{Kind, Palette};
use crate::ui::{self};
use gpui::{Div, div, px};

impl AppState {
    pub(in crate::pages) fn page_home(&mut self, p: &Palette, cx: &mut gpui::Context<Self>) -> Div {
        if p.pack.poster() {
            return self.home_poster(p, cx);
        }
        if p.pack == crate::theme::Pack::MinimalMaxi {
            return self.home_maxi(p, cx);
        }
        match p.kind {
            crate::theme::Kind::News => return self.home_news(p, cx),
            crate::theme::Kind::Plate => return self.home_plate(p, cx),
            crate::theme::Kind::Console => return self.home_console(p, cx),
            _ => {}
        }
        let shows = self.library.catalog().shows.clone();
        let episodes = self.library.episodes().clone();
        let subscribed = self.library.subscribed().clone();

        let mast = div()
            .flex()
            .items_end()
            .justify_between()
            .gap(px(24.))
            .pb(px(9.))
            .child(
                div()
                    .flex()
                    .flex_col()
                    .items_start()
                    .child(ui::eyebrow(
                        p,
                        &self
                            .region_text("home.kicker", "PERSONAL PODCAST LEDGER · 12月12日星期六"),
                    ))
                    .child(
                        div()
                            .mt(px(6.))
                            .font_family(p.font())
                            .text_size(px(46.))
                            .child(self.region_text("home.title", "Listen. Read.")),
                    )
                    .child(
                        div()
                            .flex()
                            .items_center()
                            .gap(px(14.))
                            .mt(px(14.))
                            .child(
                                div()
                                    .id("home-search")
                                    .flex()
                                    .items_center()
                                    .gap(px(10.))
                                    .w(px(302.))
                                    .pb(px(7.))
                                    .border_b_1()
                                    .border_color(p.ink)
                                    .cursor_pointer()
                                    .on_click(cx.listener(|this, _, _, cx| {
                                        this.go(Page::Search, cx);
                                    }))
                                    .child(icons::icon("search", 14., p.accent))
                                    .child(
                                        div()
                                            .flex_1()
                                            .text_size(px(15.))
                                            .text_color(p.muted)
                                            .font_family(p.font())
                                            .child("在播客和单集里搜索…"),
                                    ),
                            )
                            .child(
                                div()
                                    .id("home-go")
                                    .relative()
                                    .size(px(30.))
                                    .rounded_full()
                                    .border_1()
                                    .border_color(p.ink)
                                    .flex()
                                    .items_center()
                                    .justify_center()
                                    .cursor_pointer()
                                    .child(self.rt.motion().hover_wash(
                                        "home-go",
                                        gpui::Hsla::from(p.ink),
                                        px(999.),
                                    ))
                                    .on_click(cx.listener(|this, _, _, cx| {
                                        this.go(Page::Search, cx);
                                    }))
                                    .child(icons::icon(
                                        "chevron_right",
                                        14.,
                                        self.rt.motion().hover_color("home-go", p.ink, p.bg).into(),
                                    )),
                            ),
                    ),
            )
            .child(
                div()
                    .flex()
                    .flex_col()
                    .items_end()
                    .w(px(250.))
                    .pb(px(4.))
                    .child(
                        div()
                            .text_size(px(10.5))
                            .text_color(p.muted)
                            .child("今日编辑选择"),
                    )
                    .child(
                        div()
                            .mt(px(6.))
                            .text_size(px(11.))
                            .text_color(p.muted)
                            .child("从上次停下的地方继续。"),
                    )
                    .child(
                        div()
                            .mt(px(4.))
                            .flex()
                            .items_end()
                            .gap(px(6.))
                            .text_size(px(11.))
                            .text_color(p.muted)
                            .child("你的订阅")
                            .child(
                                div()
                                    .font_family(p.font())
                                    .text_size(px(26.))
                                    .text_color(p.accent)
                                    .child(format!("{}", subscribed.len())),
                            )
                            .child("个节目"),
                    ),
            );

        let section_head =
            |title: &str, tail: &str, accent: bool| ui::section_head(p, title, tail, accent);

        let mut continue_col = div().flex().flex_col();
        if episodes.is_empty() {
            continue_col =
                continue_col.child(empty_card(p, "还没有收听记录；订阅后新单集会出现这里。"));
        }
        for ep in episodes.iter().take(2) {
            let ratio = self.ratio(ep);
            let left = ((1.0 - ratio) * ep.seconds as f32 / 60.).max(1.) as u32;
            let ep_id = ep.id.clone();
            let click_id = ep_id.clone();
            continue_col = continue_col.child(self.rt.motion().hover_fade(
                format!("cont-{}", ep_id),
                p.line2,
                p.line,
                p.ink,
                p.ink,
            )(
                div()
                    .id(format!("cont-{}", ep_id))
                    .flex()
                    .items_center()
                    .gap(px(12.))
                    .p(px(12.))
                    .mb(px(10.))
                    .rounded(p.r(8.))
                    .bg(p.panel)
                    .border_1()
                    .border_color(p.line2)
                    .cursor_pointer()
                    .on_click(cx.listener(move |this, _, _, cx| {
                        if let Some(ep) = this
                            .library
                            .episodes()
                            .iter()
                            .find(|e| e.id == click_id)
                            .cloned()
                        {
                            this.play_episode(ep, cx);
                        }
                    }))
                    .child(ui::cover(
                        self.rt.art(),
                        ui::initial_of(&ep.show),
                        56.,
                        &ep.slug,
                        5.,
                    ))
                    .child(
                        div()
                            .flex()
                            .flex_col()
                            .flex_1()
                            .min_w_0()
                            .child(
                                div()
                                    .text_size(px(9.5))
                                    .text_color(p.muted)
                                    .child(ui::tracked(&ep.show.to_uppercase())),
                            )
                            .child(
                                div()
                                    .mt(px(3.))
                                    .font_family(p.font())
                                    .text_size(px(13.5))
                                    .overflow_hidden()
                                    .child(short(&ep.title, 34)),
                            )
                            .child(
                                div()
                                    .mt(px(8.))
                                    .flex()
                                    .items_center()
                                    .gap(px(8.))
                                    .child(div().flex_1().child(ui::meter(p, ratio, 2.)))
                                    .child(
                                        div()
                                            .text_size(px(9.5))
                                            .text_color(p.muted)
                                            .child(format!("还剩 {} 分钟", left)),
                                    ),
                            ),
                    )
                    .child(
                        div()
                            .size(px(30.))
                            .rounded_full()
                            .bg(p.ink)
                            .flex()
                            .items_center()
                            .justify_center()
                            .child(icons::icon("play", 12., p.bg)),
                    ),
            ));
        }

        let mut recent_col = div()
            .flex()
            .flex_col()
            .w(px(264.))
            .flex_basis(px(264.))
            .min_w(px(200.))
            .flex_shrink_1()
            .overflow_hidden()
            .child(section_head("最近更新", "", false));
        for ep in episodes.iter().skip(2).take(5) {
            let ep_id = ep.id.clone();
            let click_id = ep_id.clone();
            recent_col = recent_col.child(
                div()
                    .id(format!("rec-{}", ep_id))
                    .relative()
                    .flex()
                    .flex_col()
                    .justify_center()
                    .h(px(52.))
                    .when(p.kind != Kind::Console, |d| {
                        d.border_b_1().border_color(p.line2)
                    })
                    .px(px(if p.kind == Kind::Console { 14. } else { 0. }))
                    .cursor_pointer()
                    .child(self.rt.motion().hover_wash(
                        format!("rec-{}", ep_id),
                        gpui::Hsla::from(p.wash()),
                        px(0.),
                    ))
                    .on_click(cx.listener(move |this, _, _, cx| {
                        if let Some(ep) = this
                            .library
                            .episodes()
                            .iter()
                            .find(|e| e.id == click_id)
                            .cloned()
                        {
                            this.play_episode(ep, cx);
                        }
                    }))
                    .child(
                        div()
                            .font_family(p.font())
                            .text_size(px(12.5))
                            .overflow_hidden()
                            .child(short(&ep.title, 30)),
                    )
                    .child(
                        div()
                            .mt(px(3.))
                            .text_size(px(9.5))
                            .text_color(p.muted)
                            .child(format!("{} · {}", short(&ep.show, 16), ep.date)),
                    ),
            );
        }

        let mut picks_col = div()
            .flex()
            .flex_col()
            .w(px(250.))
            .flex_basis(px(250.))
            .min_w(px(200.))
            .flex_shrink_1()
            .overflow_hidden()
            .child(section_head("推荐播客", "编辑精选", true));
        for show in shows.iter().take(9) {
            let slug = show.slug.clone();
            let name = show.name.clone();
            let on = subscribed.contains(&slug);
            picks_col = picks_col.child(
                div()
                    .flex()
                    .items_center()
                    .justify_between()
                    .h(px(52.))
                    .border_b_1()
                    .border_color(p.line2)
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
                                    .child(short(&name, 26)),
                            )
                            .child(div().text_size(px(9.5)).text_color(p.muted).child(format!(
                                "{} 集 · {}",
                                show.episodes,
                                show.categories.first().cloned().unwrap_or_default()
                            ))),
                    )
                    .child(
                        div()
                            .id(format!("sub-{}", slug))
                            .text_size(px(11.))
                            .text_color(if on { p.muted } else { p.accent2 })
                            .cursor_pointer()
                            .child(if on { "已订阅" } else { "订阅" })
                            .on_click(cx.listener(move |this, _, _, cx| {
                                if !this.library.subscribed_mut().remove(&slug) {
                                    this.library.subscribed_mut().insert(slug.clone());
                                }
                                cx.notify();
                            })),
                    ),
            );
        }

        let grid = div()
            .flex()
            .flex_wrap()
            .w_full()
            .min_w_0()
            .gap(px(24.))
            .mt(px(4.))
            .child(
                div()
                    .flex()
                    .flex_col()
                    .flex_grow(1.)
                    .flex_basis(px(276.))
                    .min_w(px(230.))
                    .child(section_head("继续收听", "最近 7 天", false))
                    .child(continue_col),
            )
            .child(recent_col)
            .child(picks_col);

        div().flex().flex_col().child(mast).child(grid)
    }
}
