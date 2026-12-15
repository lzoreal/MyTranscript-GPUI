//! 首页五种形态：原型 / 苹果 / Spotify / 报纸 / 播控台，按主题包分派。

use super::super::*;
use crate::app::{AppState, short};
use crate::data::duration_label;
use crate::theme::Palette;
use crate::ui::{self};
use gpui::{AnimationExt, Div, div, px};

impl AppState {
    pub(in crate::pages) fn home_maxi(&mut self, p: &Palette, cx: &mut gpui::Context<Self>) -> Div {
        let cur = self.current_episode().cloned();
        let episodes = self.library.episodes().clone();
        let shows = self.library.catalog().shows.clone();
        let title = cur
            .as_ref()
            .map(|e| e.title.clone())
            .unwrap_or_else(|| "The Charge of the Light Brigade".into());
        let show = cur
            .as_ref()
            .map(|e| e.show.clone())
            .unwrap_or_else(|| "THE REST IS HISTORY".into());
        let slug = cur.as_ref().map(|e| e.slug.clone()).unwrap_or_default();
        let secs = cur.as_ref().map(|e| e.seconds).unwrap_or(3720);
        let ratio = if secs > 0 {
            (self.library.elapsed() / secs as f32).clamp(0., 1.)
        } else {
            0.
        };

        let mut rows = div().flex().flex_col().flex_1().min_w_0();
        for (i, ep) in episodes.iter().take(5).enumerate() {
            let id = ep.id.clone();
            let t = ep.title.clone();
            let s_name = ep.show.clone();
            rows = rows.child(
                div()
                    .id(("maxi", i))
                    .relative()
                    .flex()
                    .items_center()
                    .gap(px(18.))
                    .py(px(16.))
                    .border_t_1()
                    .border_color(p.line2)
                    .cursor_pointer()
                    .child(self.rt.motion().hover_wash(
                        format!("maxi-{i}"),
                        gpui::Hsla::from(crate::theme::tokens::maxi_paper()),
                        px(0.),
                    ))
                    .on_click(cx.listener(move |this, _, _, cx| {
                        // 点卡片=换集开播：current 是队列下标（不能直接拿 episodes 下标），
                        // 且要 play_current 重新起播 —— 旧音频还在时 set_playing 只会 resume 旧集
                        let ep = this.library.episodes().iter().find(|e| e.id == id).cloned();
                        if let Some(ep) = ep {
                            this.start_episode(&ep);
                        }
                        *this.ui.player_open_mut() = true;
                        cx.notify();
                    }))
                    .child(
                        div()
                            .w(px(34.))
                            .font_family("Consolas")
                            .text_size(px(11.))
                            .text_color(p.dim)
                            .child(format!("{:02}", i + 1)),
                    )
                    .child(
                        div()
                            .flex_1()
                            .min_w_0()
                            .flex()
                            .flex_col()
                            .gap(px(4.))
                            .child(
                                div()
                                    .text_size(px(20.))
                                    .line_height(px(24.))
                                    .text_color(p.ink)
                                    .child(short(&t, 52)),
                            )
                            .child(
                                div()
                                    .text_size(px(10.5))
                                    .text_color(p.muted)
                                    .child(ui::tracked(&short(&s_name.to_uppercase(), 22))),
                            ),
                    )
                    .child(
                        div()
                            .text_size(px(11.))
                            .text_color(p.dim)
                            .child(duration_label(ep.seconds)),
                    ),
            );
        }

        div()
            .flex()
            .flex_col()
            .w_full()
            .max_w(px(1180.))
            .px(px(56.))
            .pb(px(60.))
            // 报头：一行小字 + 一个红点
            .child(
                div()
                    .flex()
                    .items_center()
                    .justify_between()
                    .child(
                        div()
                            .font_family("Consolas")
                            .text_size(px(10.))
                            .text_color(p.muted)
                            .child(ui::tracked("PERSONAL PODCAST LEDGER · 12.12")),
                    )
                    .child(div().size(px(10.)).rounded_full().bg(p.accent)),
            )
            // 标题：占满一行，字距收紧
            .child(
                div()
                    .mt(px(18.))
                    .font_family("Segoe UI")
                    .font_weight(gpui::FontWeight::BOLD)
                    .text_size(px(112.))
                    .line_height(px(112.))
                    .text_color(p.ink)
                    .child("Listen."),
            )
            .child(
                div()
                    .font_family("Segoe UI")
                    .font_weight(gpui::FontWeight::BOLD)
                    .text_size(px(112.))
                    .line_height(px(112.))
                    .text_color(p.accent)
                    .child("Read."),
            )
            .child(
                div()
                    .mt(px(8.))
                    .pt(px(18.))
                    .border_t_2()
                    .border_color(p.ink)
                    .flex()
                    .items_start()
                    .gap(px(48.))
                    // 左：正在听的那一集，超大封面 + 标题
                    .child(
                        div()
                            .id("maxi-hero")
                            .flex()
                            .flex_col()
                            .gap(px(18.))
                            .w(px(520.))
                            .cursor_pointer()
                            .on_click(cx.listener(|this, _, _, cx| {
                                *this.ui.player_open_mut() = true;
                                this.set_playing(true);
                                cx.notify();
                            }))
                            .child(ui::cover(
                                self.rt.art(),
                                ui::initial_of(&show),
                                300.,
                                &slug,
                                3.,
                            ))
                            .child(
                                div()
                                    .font_family("Consolas")
                                    .text_size(px(10.))
                                    .text_color(p.accent)
                                    .child(ui::tracked(&show.to_uppercase())),
                            )
                            .child(
                                div()
                                    .font_family("Segoe UI")
                                    .text_size(px(40.))
                                    .line_height(px(44.))
                                    .text_color(p.ink)
                                    .child(title),
                            )
                            .child(div().h(px(2.)).w(px(520.)).bg(p.line2).child({
                                let ra = self.rt.motion().ratio("home-hero-bar", ratio);
                                let (from, to) = (ra.from, ra.to);
                                div()
                                    .h(px(2.))
                                    .w(px(520. * to))
                                    .bg(p.accent)
                                    .with_animation(
                                        ra.id,
                                        gpui::Animation::new(std::time::Duration::from_millis(50))
                                            .with_easing(|d| d),
                                        move |d, t| d.w(px(520. * (from + (to - from) * t))),
                                    )
                            }))
                            .child(
                                div()
                                    .flex()
                                    .justify_between()
                                    .w(px(520.))
                                    .child(
                                        div()
                                            .text_size(px(11.))
                                            .text_color(p.muted)
                                            .child(format!("{} 分钟 · 剩 {}", secs / 60, 26)),
                                    )
                                    .child(
                                        div()
                                            .font_family("Consolas")
                                            .text_size(px(11.))
                                            .text_color(p.ink)
                                            .child(ui::tracked("PLAY →")),
                                    ),
                            ),
                    )
                    // 右：编号列表
                    .child(rows),
            )
            // 底部：三组统计，只靠线分隔
            .child(
                div()
                    .mt(px(34.))
                    .pt(px(16.))
                    .border_t_1()
                    .border_color(p.line)
                    .flex()
                    .gap(px(64.))
                    .children(
                        [
                            ("订阅", format!("{}", self.library.subscribed().len())),
                            ("节目", format!("{}", shows.len())),
                            (
                                "继续在听",
                                format!("{}", self.library.progress_seed().len()),
                            ),
                        ]
                        .into_iter()
                        .map(|(k, v)| {
                            div()
                                .flex()
                                .items_end()
                                .gap(px(8.))
                                .child(
                                    div()
                                        .font_family("Segoe UI")
                                        .font_weight(gpui::FontWeight::BOLD)
                                        .text_size(px(40.))
                                        .text_color(p.ink)
                                        .child(v),
                                )
                                .child(
                                    div()
                                        .pb(px(8.))
                                        .text_size(px(11.))
                                        .text_color(p.muted)
                                        .child(k),
                                )
                        }),
                    ),
            )
            // 推荐：只有名字，用 · 分隔
            .child(
                div()
                    .mt(px(26.))
                    .text_size(px(11.5))
                    .text_color(p.muted)
                    .child(
                        shows
                            .iter()
                            .take(6)
                            .map(|s| s.name.clone())
                            .collect::<Vec<_>>()
                            .join("　·　"),
                    ),
            )
    }
}
