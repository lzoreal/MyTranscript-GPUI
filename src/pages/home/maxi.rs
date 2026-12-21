//! 极简放大（Minimal Maxi）首页：巨字报头 + 下划线搜索 + 今日编辑选择 + 继续收听横幅卡。

use super::super::*;
use crate::app::AppState;
use crate::icons;
use crate::theme::Palette;
use crate::ui::{self};
use gpui::{Div, div, px, relative};

impl AppState {
    pub(in crate::pages) fn home_maxi(&mut self, p: &Palette, cx: &mut gpui::Context<Self>) -> Div {
        let cur = self.current_episode().cloned();
        let episodes = self.library.episodes().clone();
        let shows = self.library.catalog().shows.clone();
        let fallback = episodes.first().cloned();
        let ep = cur.clone().or(fallback);
        let title = ep
            .as_ref()
            .map(|e| e.title.clone())
            .unwrap_or_else(|| "The Charge of the Light Brigade".into());
        let show = ep
            .as_ref()
            .map(|e| e.show.clone())
            .unwrap_or_else(|| "THE REST IS HISTORY".into());
        let slug = ep.as_ref().map(|e| e.slug.clone()).unwrap_or_default();
        let secs = ep.as_ref().map(|e| e.seconds).unwrap_or(0).max(1);
        let elapsed = self.library.elapsed().min(secs as f32);
        let ratio = (elapsed / secs as f32).clamp(0., 1.);
        let fmt_t = |s: f32| {
            let s = s.max(0.) as u32;
            format!("{:02}:{:02}", s / 60, s % 60)
        };
        let subscribed_n = self.library.subscribed().len().max(shows.len().min(8));

        let inline = crate::theme::tokens::fixed_rgb_0b0b0c();
        let line = crate::theme::tokens::fixed_rgb_deddd6();
        let dim = crate::theme::tokens::fixed_rgb_5f5f66();

        // ---- 巨字报头 ----
        let mast_head = div()
            .font_family("Segoe UI")
            .text_size(px(11.))
            .font_weight(gpui::FontWeight::BOLD)
            .text_color(p.accent)
            .child(ui::tracked(&format!(
                "PERSONAL PODCAST LEDGER · {}",
                crate::pages::cn_today()
            )));
        let title_col = div()
            .flex()
            .flex_col()
            .items_start()
            .child(mast_head)
            .child(
                div()
                    // 真壳 `.ledger-mast h1 { margin:4px 0 14px; font:800 clamp(52px,7.2vw,96px)/.94 }`。
                    .mt(px(4.))
                    .mb(px(14.))
                    .font_family("Segoe UI")
                    .font_weight(gpui::FontWeight::EXTRA_BOLD)
                    .text_size(px(96.))
                    .line_height(px(90.))
                    .text_color(inline)
                    .child("Listen."),
            )
            .child(
                div()
                    .font_family("Segoe UI")
                    .font_weight(gpui::FontWeight::EXTRA_BOLD)
                    .text_size(px(96.))
                    .line_height(px(90.))
                    .text_color(p.accent)
                    .child("Read."),
            )
            .child(
                div()
                    .mb(px(16.))
                    .max_w(px(360.))
                    .text_size(px(15.))
                    .line_height(px(22.5))
                    .text_color(dim)
                    .child("把订阅、进度排成一张可以扫读的版面。今天该听什么，一眼就能看到。"),
            )
            .child(
                div()
                    .id("maxi-home-search")
                    .w(px(520.))
                    .py(px(8.))
                    .border_b_1()
                    .border_color(line)
                    .flex()
                    .items_center()
                    .gap(px(10.))
                    .cursor_pointer()
                    .on_click(cx.listener(|this, _, _, cx| {
                        this.go(Page::Search, cx);
                    }))
                    .child(icons::icon("search", 14., p.accent))
                    .child(
                        div()
                            .flex_1()
                            .text_size(px(15.))
                            .text_color(dim)
                            .child("在播客和单集里搜索…"),
                    )
                    .child(
                        div()
                            .size(px(36.))
                            .rounded_full()
                            .border_1()
                            .border_color(inline)
                            .flex()
                            .items_center()
                            .justify_center()
                            .text_size(px(16.))
                            .text_color(inline)
                            .child("→"),
                    ),
            );

        let side_col = div()
            .flex()
            .flex_col()
            // 真壳 `.ledger-mast { grid-template-columns:minmax(0,1fr) 240px; gap:32px; align-items:end }`。
            .w(px(240.))
            .flex_none()
            .pl(px(24.))
            .pb(px(2.))
            .border_l_1()
            .border_color(line)
            .child(
                div()
                    .font_family("Consolas")
                    .text_size(px(11.))
                    .font_weight(gpui::FontWeight::BOLD)
                    .text_color(p.accent)
                    .child(ui::tracked("今日编辑选择")),
            )
            .child(
                div()
                    .mt(px(14.))
                    .mb(px(20.))
                    .text_size(px(15.))
                    .line_height(px(27.))
                    .text_color(dim)
                    .child("从上次停下的地方继续。"),
            )
            .child(
                div()
                    .flex()
                    .items_end()
                    .gap(px(4.))
                    .child(div().text_size(px(11.)).text_color(dim).child("你的订阅"))
                    .child(
                        div()
                            .font_family("Segoe UI")
                            .text_size(px(28.))
                            .line_height(px(28.))
                            .font_weight(gpui::FontWeight::NORMAL)
                            .text_color(p.accent)
                            .child(format!("{subscribed_n}")),
                    )
                    .child(div().text_size(px(11.)).text_color(dim).child("个节目")),
            );

        let mast = div()
            .w_full()
            // 真壳 `.ledger-mast { margin-top:24px; padding:40px 0 44px }`（页面另有 26px 顶距）。
            .mt(px(24.))
            .pt(px(40.))
            .pb(px(44.))
            .border_b_1()
            .border_color(line)
            .flex()
            .justify_between()
            .items_end()
            .gap(px(32.))
            .child(title_col)
            .child(side_col);

        // ---- 继续收听 ----
        let bar = div()
            .relative()
            .mt(px(20.))
            .h(px(2.5))
            .w_full()
            .rounded(px(2.))
            .bg(crate::theme::tokens::fixed_rgb_eceae2())
            .child(
                div()
                    .absolute()
                    .top(px(0.))
                    .left(px(0.))
                    .h(px(2.5))
                    .w(relative(ratio.max(0.015)))
                    .bg(inline),
            )
            .child(
                div()
                    .absolute()
                    .top(px(0.))
                    .left(relative((ratio - 0.012).clamp(0., 0.99)))
                    .h(px(2.5))
                    .w(px(14.))
                    .bg(p.accent),
            );

        let cover = div()
            .flex_none()
            .w(px(180.))
            .h(px(180.))
            .rounded(px(2.))
            .overflow_hidden()
            .child(ui::cover(
                self.rt.art(),
                ui::initial_of(&show),
                180.,
                &slug,
                0.,
            ));

        let play_btn = div()
            .size(px(44.))
            .rounded_full()
            .border_1()
            .border_color(inline)
            .flex()
            .items_center()
            .justify_center()
            .child(icons::icon("play", 15., inline));

        let continue_card = div()
            .id("maxi-continue")
            .w_full()
            // 真壳 `.ledger-home .continue`：透明无框底边分隔，180 封面 + 1fr + 52 播放列，gap24、py24。
            .flex()
            .items_center()
            .gap(px(24.))
            .py(px(24.))
            .border_b_1()
            .border_color(line)
            .cursor_pointer()
            .child(cover)
            .child(
                div()
                    .flex_1()
                    .min_w(px(0.))
                    .flex()
                    .flex_col()
                    .child(
                        div()
                            .font_family("Segoe UI")
                            .text_size(px(26.))
                            .line_height(px(32.5))
                            .font_weight(gpui::FontWeight::NORMAL)
                            .text_color(inline)
                            .whitespace_nowrap()
                            .overflow_hidden()
                            .text_ellipsis()
                            .child(title.clone()),
                    )
                    .child(
                        div()
                            .mt(px(7.))
                            .text_size(px(12.5))
                            .text_color(dim)
                            .child(format!(
                                "{} · 已听 {} / {}",
                                show,
                                fmt_t(elapsed),
                                fmt_t(secs as f32)
                            )),
                    )
                    .child(bar),
            )
            .child(
                div()
                    .flex_none()
                    .w(px(52.))
                    .flex()
                    .justify_end()
                    .child(play_btn),
            )
            .on_click(cx.listener(|this, _, _, cx| {
                let ep = this.current_episode().cloned();
                if let Some(ep) = ep {
                    this.start_episode(&ep);
                }
                this.set_playing(true);
                *this.ui.player_open_mut() = true;
                cx.notify();
            }));

        let continue_head = div()
            .mt(px(26.))
            .mb(px(10.))
            .pb(px(8.))
            .border_b_1()
            .border_color(line)
            .flex()
            .items_end()
            .justify_between()
            .child(
                div()
                    .font_family("Segoe UI")
                    .text_size(px(19.))
                    .font_weight(gpui::FontWeight::NORMAL)
                    .text_color(inline)
                    .child("继续收听"),
            )
            .child(
                div()
                    .font_family("Consolas")
                    .text_size(px(11.))
                    .text_color(p.muted)
                    .child("上次停在这里"),
            );

        div()
            .flex()
            .flex_col()
            .w_full()
            .max_w(px(1180.))
            .mx_auto()
            .px(px(30.))
            .pb(px(130.))
            .child(mast)
            .child(continue_head)
            .child(continue_card)
    }
}
