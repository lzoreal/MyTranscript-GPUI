//! 首页五种形态：原型 / 苹果 / Spotify / 报纸 / 播控台，按主题包分派。

use super::super::*;
use crate::app::{AppState, short};
use crate::data::duration_label;
use crate::icons;
use crate::theme::Palette;
use crate::ui::{self};
use gpui::{Div, div, px};

impl AppState {
    pub(in crate::pages) fn home_news(&mut self, p: &Palette, cx: &mut gpui::Context<Self>) -> Div {
        let shows = self.library.catalog().shows.clone();
        let episodes = self.visible_episodes();
        let subscribed = self.library.subscribed().clone();

        let mast =
            div()
                .flex()
                .items_end()
                .justify_between()
                .gap(px(24.))
                .pt(px(4.))
                .pb(px(9.))
                .child(
                    div()
                        .flex()
                        .flex_col()
                        .items_start()
                        .child(ui::eyebrow(
                            p,
                            &format!("PERSONAL PODCAST LEDGER · {}", crate::pages::cn_today()),
                        ))
                        .child(
                            div()
                                .mt(px(2.))
                                .font_family(p.font())
                                .text_size(crate::ui::fs(46.))
                                .child("Listen. Read."),
                        )
                        .child(
                            div()
                                .id("news-search")
                                .flex()
                                .items_center()
                                .gap(px(10.))
                                .w(px(340.))
                                .mt(px(12.))
                                .pb(px(6.))
                                .border_b_1()
                                .border_color(p.ink)
                                .cursor_pointer()
                                .on_click(cx.listener(|this, _, window, cx| {
                                    this.open_search_blank(window, cx)
                                }))
                                .child(icons::icon("search", 14., p.accent))
                                .child(
                                    div()
                                        .flex_1()
                                        .text_size(crate::ui::fs(15.))
                                        .font_family(p.font())
                                        .text_color(p.muted)
                                        .child("在播客和单集里搜索…"),
                                ),
                        ),
                )
                .child(
                    div()
                        .flex()
                        .flex_col()
                        .items_end()
                        .w(px(240.))
                        .flex_shrink_1()
                        .pb(px(4.))
                        .child(
                            div()
                                .text_size(crate::ui::fs(10.5))
                                .text_color(p.muted)
                                .child(ui::tracked("今日编辑选择")),
                        )
                        .child(
                            div()
                                .mt(px(6.))
                                .flex()
                                .items_end()
                                .gap(px(6.))
                                .text_size(crate::ui::fs(11.))
                                .text_color(p.muted)
                                .child("你的订阅")
                                .child(
                                    div()
                                        .font_family(p.font())
                                        .text_size(crate::ui::fs(24.))
                                        .text_color(p.accent)
                                        .child(format!("{}", subscribed.len())),
                                )
                                .child("个节目"),
                        ),
                );

        let rule = div()
            .h(px(3.))
            .border_t_1()
            .border_b_1()
            .border_color(p.ink);

        let head = |title: &str, tail: &str| {
            div()
                .flex()
                .items_end()
                .justify_between()
                .mb(px(7.))
                .pb(px(6.))
                .border_b_1()
                .border_color(p.ink)
                .child(
                    div()
                        .font_family(p.font())
                        .text_size(crate::ui::fs(15.))
                        .child(title.to_string()),
                )
                .child(
                    div()
                        .font_family(MONO)
                        .text_size(crate::ui::fs(10.5))
                        .text_color(p.muted)
                        .child(tail.to_string()),
                )
        };

        // 左栏：头条（灰度封面 + 32px 衬线标题）
        let mut lead = div()
            .flex()
            .flex_col()
            .flex_grow(1.62)
            .flex_basis(px(276.))
            .min_w(px(0.))
            .flex_shrink_1();
        lead = lead.child(head("继续收听", "CONTINUE"));
        if let Some(ep) = episodes.first().cloned() {
            let ratio = self.ratio(&ep);
            let click_id = ep.id.clone();
            let left_min = ((1.0 - ratio) * ep.seconds as f32 / 60.).max(1.) as u32;
            lead = lead.child(
                div()
                    .id("news-lead")
                    .flex()
                    .flex_col()
                    .cursor_pointer()
                    .on_click(cx.listener(move |this, _, _, cx| {
                        if let Some(e) = this
                            .library
                            .episodes()
                            .iter()
                            .find(|e| e.id == click_id)
                            .cloned()
                        {
                            this.play_episode(e, cx);
                        }
                    }))
                    .child(
                        div()
                            .relative()
                            .w_full()
                            .h(px(176.))
                            .overflow_hidden()
                            .child(
                                ui::cover(
                                    self.rt.art(),
                                    ui::initial_of(&ep.show),
                                    176.,
                                    &ep.slug,
                                    0.,
                                )
                                .w_full()
                                .h_full(),
                            )
                            .child(
                                div()
                                    .absolute()
                                    .top_0()
                                    .left_0()
                                    .size_full()
                                    .bg(crate::theme::tokens::news_hair()),
                            ),
                    )
                    .child(
                        div()
                            .mt(px(12.))
                            .font_family(p.font())
                            .text_size(crate::ui::fs(32.))
                            .child(short(&ep.title, 40)),
                    )
                    .child(
                        div()
                            .mt(px(6.))
                            .text_size(crate::ui::fs(11.))
                            .text_color(p.muted)
                            .child(ui::tracked(&format!(
                                "{} · 还剩 {} 分钟",
                                ep.show.to_uppercase(),
                                left_min
                            ))),
                    )
                    .child(div().mt(px(10.)).child(ui::meter(p, ratio, 2.))),
            );
        } else {
            lead = lead.child(empty_card(p, "history", "还没有收听记录。"));
        }

        // 中栏：最近更新（纯文字条目）
        let mut recent = div()
            .flex()
            .flex_col()
            .flex_basis(px(264.))
            .min_w(px(0.))
            .flex_shrink_1()
            .pl(px(22.))
            .border_l_1()
            .border_color(p.line);
        recent = recent.child(head("最近更新", "RECENT"));
        for ep in episodes.iter().skip(1).take(6) {
            let click_id = ep.id.clone();
            recent = recent.child(
                div()
                    .id(format!("nrec-{}", ep.id))
                    .relative()
                    .flex()
                    .items_baseline()
                    .justify_between()
                    .gap(px(10.))
                    .py(px(9.))
                    .border_b_1()
                    .border_color(p.line2)
                    .cursor_pointer()
                    .child(self.rt.motion().hover_wash(
                        format!("nrec-{}", ep.id),
                        gpui::Hsla::from(p.wash()),
                        px(0.),
                    ))
                    .on_click(cx.listener(move |this, _, _, cx| {
                        if let Some(e) = this
                            .library
                            .episodes()
                            .iter()
                            .find(|e| e.id == click_id)
                            .cloned()
                        {
                            this.play_episode(e, cx);
                        }
                    }))
                    .child(
                        div()
                            .flex()
                            .flex_col()
                            .flex_1()
                            .min_w_0()
                            .child(
                                div()
                                    .font_family(p.font())
                                    .text_size(crate::ui::fs(13.))
                                    .overflow_hidden()
                                    .child(short(&ep.title, 26)),
                            )
                            .child(
                                div()
                                    .mt(px(2.))
                                    .text_size(crate::ui::fs(10.5))
                                    .text_color(p.muted)
                                    .child(ui::tracked(&ep.show.to_uppercase())),
                            ),
                    )
                    .child(
                        div()
                            .font_family(MONO)
                            .text_size(crate::ui::fs(10.5))
                            .text_color(p.muted)
                            .child(duration_label(ep.seconds)),
                    ),
            );
        }

        // 右栏：推荐播客（名字 + 订阅）
        let mut picks = div()
            .flex()
            .flex_col()
            .flex_basis(px(250.))
            .min_w(px(0.))
            .flex_shrink_1()
            .pl(px(22.))
            .border_l_1()
            .border_color(p.line);
        picks = picks.child(head("推荐播客", "EDITED"));
        for show in shows.iter().take(6) {
            let slug = show.slug.clone();
            let name = show.name.clone();
            let on = subscribed.contains(&slug);
            picks = picks.child(
                div()
                    .flex()
                    .items_baseline()
                    .justify_between()
                    .gap(px(8.))
                    .py(px(9.))
                    .border_b_1()
                    .border_color(p.line2)
                    .child(
                        div()
                            .flex_1()
                            .min_w_0()
                            .font_family(p.font())
                            .text_size(crate::ui::fs(13.))
                            .overflow_hidden()
                            .child(short(&name, 22)),
                    )
                    .child(
                        div()
                            .id(format!("nsub-{}", slug))
                            .font_family(MONO)
                            .text_size(crate::ui::fs(10.5))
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

        // 第四行：三项统计，2px 上边线
        let stat = |num: String, label: &'static str| {
            div()
                .flex_grow(1.)
                .flex_basis(px(0.))
                .pt(px(8.))
                .pr(px(12.))
                .border_t_2()
                .border_color(p.ink)
                .child(
                    div()
                        .font_family(p.font())
                        .text_size(crate::ui::fs(26.))
                        .child(num),
                )
                .child(
                    div()
                        .mt(px(2.))
                        .text_size(crate::ui::fs(10.5))
                        .text_color(p.muted)
                        .child(ui::tracked(label)),
                )
        };
        let stats = div()
            .flex()
            .gap(px(0.))
            .mt(px(20.))
            .child(stat(format!("{}", subscribed.len()), "订阅节目"))
            .child(stat(format!("{}", episodes.len()), "最近单集"))
            .child(stat(
                format!("{}", self.library.progress_seed().len()),
                "继续在听",
            ));

        let columns = div()
            .flex()
            .flex_wrap()
            .items_start()
            .w_full()
            .min_w_0()
            .gap(px(24.))
            .child(lead.flex_shrink_1())
            .child(recent.flex_shrink_1())
            .child(picks.flex_shrink_1());

        div()
            .flex()
            .flex_col()
            .child(mast)
            .child(rule)
            .child(columns)
            .child(stats)
    }
}
