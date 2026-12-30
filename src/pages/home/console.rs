//! 首页五种形态：原型 / 苹果 / Spotify / 报纸 / 播控台，按主题包分派。

use super::super::*;
use crate::app::{AppState, short};
use crate::data::{Episode, clock};
use crate::icons;
use crate::theme::Palette;
use crate::ui::{self};
use gpui::{Div, FontWeight, div, px};

impl AppState {
    pub(in crate::pages) fn home_console(
        &mut self,
        p: &Palette,
        cx: &mut gpui::Context<Self>,
    ) -> Div {
        // 几何全部照真壳 1120×700 实测：页内 26 内距 → ledger 报头 h48（pad 0 22 / gap 32）→
        // 左列 flex（继续收听 2 条 186 高、推荐播客 4 列 169 宽）+ 右列固定 392（最近更新 54 行）。
        let shows = self.library.catalog().shows.clone();
        let episodes = self.library.episodes().clone();

        let head = |label: &'static str| {
            div()
                .flex()
                .items_center()
                .gap(px(10.))
                .pt(px(14.))
                .pb(px(10.))
                .px(px(4.))
                .child(
                    div()
                        .text_size(crate::ui::fs(11.))
                        .text_color(p.muted)
                        .child(label),
                )
        };

        let mast = div()
            .flex()
            .items_center()
            .gap(px(32.))
            .h(px(48.))
            .px(px(22.))
            .bg(p.panel)
            .child(
                div()
                    .flex()
                    .flex_col()
                    .justify_center()
                    .gap(px(7.))
                    .child(
                        div()
                            .font_family(MONO)
                            .text_size(crate::ui::fs(11.))
                            .font_weight(FontWeight::BOLD)
                            .text_color(p.accent_ink)
                            .child(format!("PERSONAL PODCAST LEDGER · {}", cn_today())),
                    )
                    .child(
                        div()
                            .font_family(MONO)
                            .text_size(crate::ui::fs(11.))
                            .text_color(p.dim)
                            .child("LISTEN. READ."),
                    ),
            );

        // 左列：继续收听
        // 真壳窄窗（≤600）右列会整块折到左列下方，所以这里允许换行 + 给两列可读下限
        let mut left = div()
            .flex()
            .flex_col()
            .flex_1()
            .min_w(px(if self.ui.narrow() { 0. } else { 320. }))
            .when(self.ui.narrow(), |d| d.flex_none().w_full())
            .child(head("继续收听"));
        let narrow = self.ui.narrow();
        let mut rows = div().flex().flex_col().px(px(22.)).pb(px(18.));
        let mut order: Vec<Episode> = Vec::new();
        if let Some(cur) = self.current_episode().cloned() {
            order.push(cur);
        }
        for ep in episodes.iter() {
            if order.len() >= 2 {
                break;
            }
            if !order.iter().any(|o| o.id == ep.id) {
                order.push(ep.clone());
            }
        }
        for ep in order.iter() {
            let ratio = self.ratio(ep);
            let left_min = ((1.0 - ratio) * ep.seconds as f32 / 60.).max(1.) as u32;
            let click_id = ep.id.clone();
            rows = rows.child(
                div()
                    .id(format!("chome-{}", ep.id))
                    .flex()
                    .items_stretch()
                    .when(narrow, |d| d.flex_col().h(px(372.)))
                    .when(!narrow, |d| d.h(px(186.)))
                    .w_full()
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
                            .when(narrow, |d| d.w_full().h(px(250.)))
                            .when(!narrow, |d| d.w(px(329.)).min_w(px(140.)).flex_shrink_1())
                            .overflow_hidden()
                            .border_1()
                            .border_color(p.line2)
                            .child(
                                div()
                                    .size_full()
                                    .bg(crate::theme::tokens::console_bg())
                                    .flex()
                                    .items_center()
                                    .justify_center()
                                    .child(ui::cover_box(
                                        self.rt.art(),
                                        ui::initial_of(&ep.show),
                                        if narrow { 480. } else { 329. },
                                        if narrow { 249. } else { 185. },
                                        &ep.slug,
                                        0.,
                                    )),
                            ),
                    )
                    .child(
                        div()
                            .relative()
                            .flex()
                            .flex_col()
                            .flex_1()
                            .min_w_0()
                            .pt(px(if narrow { 14. } else { 52. }))
                            .pl(px(20.))
                            .pr(px(20.))
                            .pb(px(18.))
                            .child(
                                div()
                                    .when(narrow, |d| d.mb(px(6.)))
                                    .when(!narrow, |d| d.absolute().top(px(14.)).left(px(20.)))
                                    .font_family(MONO)
                                    .text_size(crate::ui::fs(11.))
                                    .text_color(p.accent_ink)
                                    .child("NOW PLAYING"),
                            )
                            .child(
                                div()
                                    .font_family(p.font())
                                    .text_size(crate::ui::fs(24.))
                                    .line_height(crate::ui::fs(26.))
                                    .text_color(p.bright)
                                    .overflow_hidden()
                                    .child(short(&ep.title, 52)),
                            )
                            .child(
                                div()
                                    .mt(px(11.))
                                    .font_family(MONO)
                                    .text_size(crate::ui::fs(11.))
                                    .text_color(p.dim)
                                    .child(format!(
                                        "{} · 还剩 {} 分钟",
                                        ep.show.to_uppercase(),
                                        left_min
                                    )),
                            )
                            .child(div().mt(px(12.)).child(ui::meter(p, ratio, 2.)))
                            .child(
                                div()
                                    .absolute()
                                    .right(px(19.))
                                    .bottom(px(18.))
                                    .size(px(42.))
                                    .border_1()
                                    .border_color(p.accent)
                                    .flex()
                                    .items_center()
                                    .justify_center()
                                    .child(icons::icon("play", 15., p.accent_ink)),
                            ),
                    ),
            );
        }

        left = left.child(rows);

        // 右列：最近更新
        let mut right = div()
            .w(px(392.))
            .min_w(px(280.))
            .flex_shrink_1()
            .flex()
            .flex_col()
            .when(narrow, |d| d.w_full())
            .child(head("最近更新"));
        let mut list = div().flex().flex_col();
        for ep in episodes.iter().take(7) {
            let click_id = ep.id.clone();
            list = list.child(
                div()
                    .id(format!("chome-row-{}", ep.id))
                    .relative()
                    .flex()
                    .flex_col()
                    .justify_center()
                    .gap(px(4.))
                    .h(px(54.))
                    .px(px(16.))
                    .py(px(8.))
                    .border_b_1()
                    .border_color(p.line2)
                    .cursor_pointer()
                    .child(self.rt.motion().hover_wash(
                        format!("chome-row-{}", ep.id),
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
                            .text_size(crate::ui::fs(12.5))
                            .text_color(p.soft)
                            .overflow_hidden()
                            .child(short(&ep.title, 42)),
                    )
                    .child(
                        div()
                            .font_family(MONO)
                            .text_size(crate::ui::fs(12.))
                            .text_color(p.dim)
                            .child(format!(
                                "{} · {} · {}",
                                ep.show.to_uppercase(),
                                ep.date.replace('-', "/"),
                                clock(ep.seconds as f32)
                            )),
                    ),
            );
        }
        right = right.child(list);

        div()
            .flex()
            .flex_col()
            .p(px(26.))
            .pb(px(46.))
            .bg(p.bg)
            .child(mast)
            .child(if narrow {
                // 真壳 600 宽：单列堆叠（继续收听在上、最近更新整块在下）
                left.child(right)
            } else {
                div().flex().items_start().child(left).child(right)
            })
            .child(
                div()
                    .flex()
                    .items_center()
                    .gap(px(10.))
                    .pt(px(14.))
                    .pb(px(10.))
                    .px(px(4.))
                    .child(
                        div()
                            .text_size(crate::ui::fs(11.))
                            .text_color(p.muted)
                            .child("全部节目"),
                    ),
            )
            .child({
                // 真壳 `.pod-grid`：676 宽 4 列，卡 169×209（pad 16 14 18）、封面 132、名称 11 两行
                let mut grid = div().flex().flex_wrap().w_full();
                for show in shows.iter() {
                    let slug = show.slug.clone();
                    grid = grid.child(
                        div()
                            .id(format!("home-grid-{}", slug))
                            .relative()
                            .flex()
                            .flex_col()
                            .w(px(169.))
                            .h(px(209.))
                            .pt(px(16.))
                            .px(px(14.))
                            .pb(px(18.))
                            .cursor_pointer()
                            .child(self.rt.motion().hover_wash(
                                format!("home-grid-{}", slug),
                                gpui::Hsla::from(p.wash()),
                                px(0.),
                            ))
                            .on_click(cx.listener(move |this, _, _, cx| {
                                this.open_show(&slug, cx);
                            }))
                            .child(ui::cover(
                                self.rt.art(),
                                ui::initial_of(&show.name),
                                132.,
                                &show.slug,
                                2.,
                            ))
                            .child(
                                div()
                                    .mt(px(8.))
                                    .text_size(crate::ui::fs(11.))
                                    .text_color(p.ink)
                                    .h(px(30.))
                                    .overflow_hidden()
                                    .child(show.name.clone()),
                            ),
                    );
                }
                grid
            })
    }
}
