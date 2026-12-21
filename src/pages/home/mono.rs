//! 技术单色（Mono Tech）首页：终端报头 + 荧光绿强调 + 继续收听横幅 + 最近更新列表。

use super::super::*;
use crate::app::AppState;
use crate::icons;
use crate::theme::Palette;
use crate::ui::{self};
use gpui::{Div, div, px, relative};

impl AppState {
    pub(in crate::pages) fn home_mono(&mut self, p: &Palette, cx: &mut gpui::Context<Self>) -> Div {
        let cur = self.current_episode().cloned();
        let episodes = self.library.episodes().clone();
        let shows = self.library.catalog().shows.clone();
        let ep = cur.clone().or_else(|| episodes.first().cloned());
        let title = ep
            .as_ref()
            .map(|e| e.title.clone())
            .unwrap_or_else(|| "The Charge of the Light Brigade".into());
        let show = ep
            .as_ref()
            .map(|e| e.show.clone())
            .unwrap_or_else(|| "THE REST IS HISTORY".into());
        let slug = ep.as_ref().map(|e| e.slug.clone()).unwrap_or_default();
        let secs = ep.as_ref().map(|e| e.seconds).unwrap_or(0).max(1) as f32;
        let elapsed = self.library.elapsed().min(secs);
        let ratio = (elapsed / secs).clamp(0., 1.);
        let fmt_t = |s: f32| {
            let s = s.max(0.) as u32;
            format!("{:02}:{:02}", s / 60, s % 60)
        };
        let subscribed_n = self.library.subscribed().len().max(shows.len().min(8));

        let lime = p.accent;
        let ink = p.ink;
        let muted = p.muted;
        let dim = p.dim;
        let line = p.line;
        let panel = crate::theme::tokens::fixed_rgb_0b0d0f();
        let mono = "Consolas";

        // ---- 报头卡 ----
        let left = div()
            .flex()
            .flex_col()
            .items_start()
            .flex_1()
            .min_w(px(0.))
            .child(
                div()
                    .font_family(mono)
                    .text_size(px(10.5))
                    .font_weight(gpui::FontWeight::BOLD)
                    .text_color(lime)
                    .child(ui::tracked(&format!(
                        "PERSONAL PODCAST LEDGER · {}",
                        crate::pages::cn_today()
                    ))),
            )
            .child(
                div()
                    .mt(px(14.))
                    .font_family(mono)
                    .font_weight(gpui::FontWeight::MEDIUM)
                    .text_size(px(52.))
                    .line_height(px(55.))
                    .text_color(ink)
                    .child("LISTEN."),
            )
            .child(
                div()
                    .font_family(mono)
                    .font_weight(gpui::FontWeight::MEDIUM)
                    .text_size(px(52.))
                    .line_height(px(55.))
                    .text_color(lime)
                    .child("READ."),
            )
            .child(
                div()
                    .mt(px(12.))
                    .font_family(mono)
                    .text_size(px(11.5))
                    .line_height(px(19.5))
                    .text_color(muted)
                    .child("把订阅、进度排成一张可以扫读的版面。今天该听什么，一眼就能看到。"),
            )
            .child(
                div()
                    .id("mono-home-search")
                    .mt(px(30.))
                    .w_full()
                    .max_w(px(560.))
                    .pb(px(12.))
                    .border_b_1()
                    .border_color(line)
                    .flex()
                    .items_center()
                    .gap(px(10.))
                    .cursor_pointer()
                    .on_click(cx.listener(|this, _, _, cx| {
                        this.go(Page::Search, cx);
                    }))
                    .child(icons::icon("search", 14., lime))
                    .child(
                        div()
                            .flex_1()
                            .font_family(mono)
                            .text_size(px(12.))
                            .text_color(muted)
                            .child("在播客和单集里搜索…"),
                    )
                    .child(
                        div()
                            .size(px(40.))
                            .rounded_full()
                            .border_1()
                            .border_color(crate::theme::tokens::fixed_rgb_4d534e())
                            .flex()
                            .items_center()
                            .justify_center()
                            .font_family(mono)
                            .text_size(px(18.))
                            .text_color(ink)
                            .child("→"),
                    ),
            );

        let side = div()
            .flex()
            .flex_col()
            .w(px(280.))
            .flex_none()
            .pl(px(22.))
            .pt(px(150.))
            .border_l_1()
            .border_color(line)
            .child(
                div()
                    .font_family(mono)
                    .text_size(px(11.))
                    .font_weight(gpui::FontWeight::BOLD)
                    .text_color(lime)
                    .child(ui::tracked("今日编辑选择")),
            )
            .child(
                div()
                    .mt(px(12.))
                    .font_family(mono)
                    .text_size(px(12.5))
                    .line_height(px(22.))
                    .text_color(muted)
                    .child("从上次停下的地方继续。"),
            )
            .child(
                div()
                    .mt(px(34.))
                    .flex()
                    .items_end()
                    .gap(px(8.))
                    .child(
                        div()
                            .font_family(mono)
                            .text_size(px(11.))
                            .text_color(muted)
                            .child("你的订阅"),
                    )
                    .child(
                        div()
                            .font_family(mono)
                            .text_size(px(30.))
                            .line_height(px(30.))
                            .font_weight(gpui::FontWeight::BOLD)
                            .text_color(lime)
                            .child(format!("{subscribed_n}")),
                    )
                    .child(
                        div()
                            .font_family(mono)
                            .text_size(px(11.))
                            .text_color(muted)
                            .child("个节目"),
                    ),
            );

        // 报头底纹：28px 一行的终端横线
        let mut grid_lines = div()
            .absolute()
            .top(px(0.))
            .left(px(0.))
            .size_full()
            .flex()
            .flex_col()
            .overflow_hidden();
        for _ in 0..40 {
            grid_lines = grid_lines.child(
                div()
                    .h(px(28.))
                    .w_full()
                    .flex_none()
                    .border_b_1()
                    .border_color(crate::theme::tokens::fixed_rgba_ffffff09()),
            );
        }

        let mast = div()
            .relative()
            .w_full()
            .pt(px(22.))
            .pb(px(18.))
            .px(px(22.))
            .border_1()
            .border_color(line)
            .bg(panel)
            .overflow_hidden()
            .child(grid_lines)
            .child(
                div()
                    .relative()
                    .flex()
                    .items_start()
                    .gap(px(28.))
                    .child(left)
                    .child(side),
            );

        // ---- 继续收听 ----
        let bar = div()
            .relative()
            .mt(px(16.))
            .h(px(3.))
            .w_full()
            .bg(crate::theme::tokens::fixed_rgb_1d2023())
            .child(
                div()
                    .absolute()
                    .top(px(0.))
                    .left(px(0.))
                    .h(px(3.))
                    .w(relative(ratio.max(0.02)))
                    .bg(gpui::linear_gradient(
                        90.,
                        gpui::linear_color_stop(lime, 0.),
                        gpui::linear_color_stop(p.accent2, 1.),
                    )),
            );

        let ep_click = ep.clone();
        let play_btn = div()
            .size(px(46.))
            .rounded_full()
            .border_1()
            .border_color(crate::theme::tokens::fixed_rgb_6d756f())
            .flex()
            .items_center()
            .justify_center()
            .child(icons::icon("play", 15., ink));

        let cover = div()
            .flex_none()
            .w(px(186.))
            .h(px(186.))
            .overflow_hidden()
            .child(ui::cover(
                self.rt.art(),
                ui::initial_of(&show),
                186.,
                &slug,
                0.,
            ));

        let continue_card = div()
            .id("mono-continue")
            .w_full()
            .flex()
            .items_center()
            .border_1()
            .border_color(line)
            .bg(p.panel)
            .cursor_pointer()
            .on_click(cx.listener(move |this, _, _, cx| {
                if let Some(ep) = ep_click.clone() {
                    this.start_episode(&ep);
                }
                this.set_playing(true);
                *this.ui.player_open_mut() = true;
                cx.notify();
            }))
            .child(cover)
            .child(
                div()
                    .flex_1()
                    .min_w(px(0.))
                    .flex()
                    .flex_col()
                    .px(px(28.))
                    .py(px(20.))
                    .child(
                        div()
                            .font_family(mono)
                            .text_size(px(24.))
                            .line_height(px(32.))
                            .font_weight(gpui::FontWeight::BOLD)
                            .text_color(ink)
                            .whitespace_nowrap()
                            .overflow_hidden()
                            .text_ellipsis()
                            .child(title.clone()),
                    )
                    .child(
                        div()
                            .mt(px(6.))
                            .font_family(mono)
                            .text_size(px(12.))
                            .text_color(muted)
                            .child(format!(
                                "{} · 已听 {} / {}",
                                show,
                                fmt_t(elapsed),
                                fmt_t(secs)
                            )),
                    )
                    .child(bar),
            )
            .child(div().flex_none().pr(px(26.)).child(play_btn));

        let mut recent = div().flex().flex_col();
        for (i, ep) in episodes.iter().take(5).enumerate() {
            let id = ep.id.clone();
            let show_i = ep.show.clone();
            let slug_i = ep.slug.clone();
            let cover_i = ui::initial_of(&show_i);
            let this_ep = ep.clone();
            recent = recent.child(
                div()
                    .id(("mono-recent", i))
                    .flex()
                    .items_center()
                    .gap(px(12.))
                    .py(px(10.))
                    .border_b_1()
                    .border_color(p.line2)
                    .cursor_pointer()
                    .on_click(cx.listener(move |this, _, _, cx| {
                        let _ = &id;
                        this.start_episode(&this_ep);
                        this.set_playing(true);
                        cx.notify();
                    }))
                    .child(
                        div()
                            .size(px(34.))
                            .flex_none()
                            .overflow_hidden()
                            .rounded(px(2.))
                            .child(ui::cover(self.rt.art(), cover_i, 34., &slug_i, 0.)),
                    )
                    .child(
                        div()
                            .flex_1()
                            .min_w(px(0.))
                            .flex()
                            .flex_col()
                            .child(
                                div()
                                    .font_family(mono)
                                    .text_size(px(14.))
                                    .font_weight(gpui::FontWeight::BOLD)
                                    .text_color(ink)
                                    .whitespace_nowrap()
                                    .overflow_hidden()
                                    .text_ellipsis()
                                    .child(ep.title.clone()),
                            )
                            .child(
                                div()
                                    .mt(px(2.))
                                    .font_family(mono)
                                    .text_size(px(10.5))
                                    .text_color(muted)
                                    .child(format!(
                                        "{} · {}{}",
                                        ep.show,
                                        if ep.date.is_empty() {
                                            String::new()
                                        } else {
                                            format!("{} · ", ep.date.clone())
                                        },
                                        if ep.seconds > 0 {
                                            let m = ep.seconds / 60;
                                            let s = ep.seconds % 60;
                                            format!("{m:02}:{s:02}")
                                        } else {
                                            String::new()
                                        }
                                    )),
                            ),
                    )
                    .child(
                        div()
                            .flex()
                            .items_center()
                            .gap(px(14.))
                            .font_family(mono)
                            .text_size(px(12.))
                            .text_color(dim)
                            .child("▶")
                            .child("＋"),
                    ),
            );
        }

        let section_head = |name: &'static str, tail: String| {
            div()
                .mt(px(22.))
                .pb(px(10.))
                .border_b_1()
                .border_color(line)
                .flex()
                .items_end()
                .justify_between()
                .child(
                    div()
                        .font_family(mono)
                        .text_size(px(20.))
                        .font_weight(gpui::FontWeight::BOLD)
                        .text_color(ink)
                        .child(name),
                )
                .child(
                    div()
                        .font_family(mono)
                        .text_size(px(10.5))
                        .text_color(dim)
                        .child(tail),
                )
        };

        div()
            .flex()
            .flex_col()
            .w_full()
            // 真壳 `.ledger-home{max-width:1120px;margin:0 auto}`；左右 20px 已由 page_body 的
            // `.main` gutter 提供，这里不再重复加内距。
            .max_w(px(crate::layout::REF_W))
            .mx_auto()
            .pb(px(130.))
            .child(div().mt(px(16.)).child(mast))
            .child(section_head("继续收听", "上次停在这里".into()))
            .child(div().mt(px(10.)).child(continue_card))
            .child(section_head(
                "最近更新",
                format!("来自 {} 个节目", shows.len().max(1)),
            ))
            .child(recent)
    }
}
