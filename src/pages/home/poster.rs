//! 首页五种形态：原型 / 苹果 / Spotify / 报纸 / 播控台，按主题包分派。

use super::super::*;
use crate::app::{AppState, Page, short};
use crate::data::{Episode, clock, duration_label};
use crate::icons;
use crate::theme::{Kind, Palette};
use crate::ui::{self};
use gpui::{AnimationExt, Div, FontWeight, div, px, rgb, rgba};

impl AppState {
    pub(in crate::pages) fn home_poster(&mut self, p: &Palette, cx: &mut gpui::Context<Self>) -> Div {
        const PAPER: u32 = 0xf2ece1;
        const INK: u32 = 0x14120f;
        const RED: u32 = 0xfd5c47;

        let cur = self.current_episode().cloned();
        let shows = self.library.catalog.shows.clone();
        let episodes = self.library.episodes.clone();
        let title = cur
            .as_ref()
            .map(|e| e.title.clone())
            .unwrap_or_else(|| "The Charge of the Light Brigade".into());
        let show = cur
            .as_ref()
            .map(|e| e.show.clone())
            .unwrap_or_else(|| "THE REST IS HISTORY".into());
        let secs = cur.as_ref().map(|e| e.seconds).unwrap_or(3720);
        let _slug = cur.as_ref().map(|e| e.slug.clone()).unwrap_or_default();
        let ratio = if secs > 0 {
            (self.library.elapsed / secs as f32).clamp(0., 1.)
        } else {
            0.
        };

        let text_block = |size: f32, color: u32, body: String| {
            div()
                .font_family("Segoe UI")
                .text_size(px(size))
                .line_height(px(size * 1.06))
                .text_color(rgb(color))
                .child(body)
        };

        // 纸纹：横向纤维 48 条 + 纸屑点 150 个（确定性伪随机，别每帧跳）
        let mut paper = div().absolute().top_0().left_0().size_full();
        for i in 0..48 {
            paper = paper.child(
                div()
                    .absolute()
                    .top(px(i as f32 * 15.2))
                    .left_0()
                    .right_0()
                    .h(px(1.))
                    .bg(rgba(0x14120f06)),
            );
        }
        let mut seed: u32 = 0x2545_f491;
        for _ in 0..150 {
            seed = seed.wrapping_mul(1_664_525).wrapping_add(1_013_904_223);
            let x = ((seed >> 9) % 540) as f32;
            seed = seed.wrapping_mul(1_664_525).wrapping_add(1_013_904_223);
            let y = ((seed >> 9) % 690) as f32;
            paper = paper.child(
                div()
                    .absolute()
                    .left(px(x))
                    .top(px(y))
                    .size(px(1.5))
                    .bg(rgba(0x14120f14)),
            );
        }

        // 主海报：纸面 + 巨字 + 红引文
        let hero = div()
            .id("poster-hero")
            .flex()
            .flex_col()
            .justify_between()
            .relative()
            .overflow_hidden()
            .w(px(516.))
            .h(px(483.))
            .p(px(30.))
            .bg(rgb(PAPER))
            .child(paper)
            .cursor_pointer()
            .shadow(vec![
                gpui::BoxShadow::new(px(0.), px(24.), gpui::rgba(0x000000cc).into())
                    .blur_radius(px(50.)),
            ])
            .on_click(cx.listener(|this, _, _, cx| {
                this.ui.player_open = true;
                this.set_playing(true);
                cx.notify();
            }))
            .child(
                div()
                    .flex()
                    .items_center()
                    .justify_between()
                    .child(
                        div()
                            .font_family("Consolas")
                            .text_size(px(10.))
                            .text_color(rgb(0x6b6255))
                            .child(ui::tracked("MYTRANSCRIPT · POSTER Nº 01")),
                    )
                    .child(div().size(px(9.)).rounded_full().bg(rgb(RED))),
            )
            .child(
                div()
                    .flex()
                    .flex_col()
                    .gap(px(10.))
                    .child(
                        div()
                            .font_family(p.font())
                            .text_size(px(13.))
                            .text_color(rgb(RED))
                            .child(ui::tracked(&show.to_uppercase())),
                    )
                    .child(text_block(58., INK, title.clone()))
                    .child(
                        div()
                            .mt(px(6.))
                            .pl(px(12.))
                            .border_l_2()
                            .border_color(rgb(RED))
                            .font_family(p.font())
                            .text_size(px(15.))
                            .line_height(px(22.))
                            .text_color(rgb(0x3b342a))
                            .child(format!("「{}」—— 这一集从一块被忽略的路缘讲起", show)),
                    ),
            )
            .child(
                div()
                    .flex()
                    .flex_col()
                    .gap(px(10.))
                    .child(
                        div()
                            .h(px(3.))
                            .w_full()
                            .bg(rgb(0x1a1712))
                            .child(div().h(px(3.)).w(px(516. * ratio)).bg(rgb(RED))),
                    )
                    .child(
                        div()
                            .flex()
                            .items_center()
                            .justify_between()
                            .child(
                                div()
                                    .font_family("Consolas")
                                    .text_size(px(10.))
                                    .text_color(rgb(0x6b6255))
                                    .child(format!(
                                        "{} / {} · 播放 {} 分钟",
                                        if self.library.playing { "NOW" } else { "HOLD" },
                                        duration_label(secs),
                                        secs / 60
                                    )),
                            )
                            .child(
                                div()
                                    .font_family("Consolas")
                                    .text_size(px(10.))
                                    .text_color(rgb(RED))
                                    .child(ui::tracked("TAP TO PLAY")),
                            ),
                    ),
            );

        // 挂着的其它海报：三张窄幅
        let mut stack = div().flex().flex_row().flex_wrap().gap(px(16.)).w(px(486.));
        for (i, ep) in episodes.iter().take(3).enumerate() {
            let id = ep.id.clone();
            let t = ep.title.clone();
            let s_name = ep.show.clone();
            let sl = ep.slug.clone();
            stack = stack.child(
                div()
                    .id(("wall", i))
                    .flex()
                    .flex_col()
                    .justify_between()
                    .w(px(150.))
                    .h(px(214.))
                    .p(px(14.))
                    .bg(rgb(PAPER))
                    .cursor_pointer()
                    .shadow(vec![
                        gpui::BoxShadow::new(px(0.), px(14.), gpui::rgba(0x000000aa).into())
                            .blur_radius(px(30.)),
                    ])
                    .on_click(cx.listener(move |this, _, _, cx| {
                        if let Some(pos) = this.library.episodes.iter().position(|e| e.id == id) {
                            this.library.current = pos;
                        }
                        this.ui.player_open = true;
                        this.set_playing(true);
                        cx.notify();
                    }))
                    .child(
                        div()
                            .flex()
                            .items_end()
                            .justify_between()
                            .child(ui::cover(ui::initial_of(&s_name), 46., &sl, 3.))
                            .child(
                                div()
                                    .font_family("Consolas")
                                    .text_size(px(9.))
                                    .text_color(rgb(0x6b6255))
                                    .child(format!("Nº {:02}", i + 2)),
                            ),
                    )
                    .child(
                        div()
                            .font_family(p.font())
                            .text_size(px(19.))
                            .line_height(px(21.))
                            .text_color(rgb(INK))
                            .child(short(&t, 46)),
                    )
                    .child(
                        div()
                            .font_family("Consolas")
                            .text_size(px(9.))
                            .text_color(rgb(RED))
                            .child(ui::tracked(&short(&s_name.to_uppercase(), 16))),
                    ),
            );
        }
        // 墙上残片：很淡的旧海报
        let mut scraps = div().flex().items_center().gap(px(10.)).mt(px(18.));
        for (i, sh) in shows.iter().take(6).enumerate() {
            scraps = scraps.child(
                div()
                    .opacity(0.28)
                    .child(ui::cover(ui::initial_of(&sh.name), 48., &sh.slug, 3.))
                    .child(
                        div()
                            .mt(px(4.))
                            .text_size(px(8.))
                            .text_color(p.dim)
                            .child(short(&sh.name, 12)),
                    ),
            );
            let _ = i;
        }

        div()
            .flex()
            .flex_col()
            .w_full()
            .max_w(px(1240.))
            .px(px(44.))
            .pb(px(60.))
            .child(
                div()
                    .flex()
                    .items_end()
                    .justify_between()
                    .pb(px(16.))
                    .child(
                        div()
                            .flex()
                            .flex_col()
                            .gap(px(6.))
                            .child(
                                div()
                                    .font_family("Consolas")
                                    .text_size(px(10.))
                                    .text_color(p.dim)
                                    .child(ui::tracked("THE WALL · 海报墙")),
                            )
                            .child(
                                div()
                                    .font_family(p.font())
                                    .text_size(px(44.))
                                    .text_color(p.ink)
                                    .child("墙上这场演出"),
                            ),
                    )
                    .child(
                        div()
                            .font_family("Consolas")
                            .text_size(px(10.))
                            .text_color(p.dim)
                            .child(ui::tracked("SILKSCREEN · 2 COLORS · 2026")),
                    ),
            )
            .child(
                div()
                    .flex()
                    .items_start()
                    .gap(px(40.))
                    .child(hero)
                    .child(
                        div()
                            .flex()
                            .flex_col()
                            .gap(px(14.))
                            .child(stack)
                            .child(scraps)
                            // 墙上的字：一段宣言 + 最近上墙的编号清单
                            .child(
                                div()
                                    .mt(px(26.))
                                    .flex()
                                    .flex_col()
                                    .gap(px(10.))
                                    .child(
                                        div()
                                            .font_family("Consolas")
                                            .text_size(px(9.5))
                                            .text_color(p.accent)
                                            .child(ui::tracked("WALL STATEMENT")),
                                    )
                                    .child(
                                        div()
                                            .font_family(p.font())
                                            .text_size(px(15.))
                                            .line_height(px(24.))
                                            .text_color(p.soft)
                                            .child("每一集都印成一张纸，钉在墙上。字要大，颜色只用两种，剩下的交给你的耳朵。"),
                                    )
                                    .children(shows.iter().take(4).enumerate().map(|(i, sh)| {
                                        div()
                                            .flex()
                                            .items_center()
                                            .gap(px(10.))
                                            .pt(px(7.))
                                            .border_t_1()
                                            .border_color(p.line2)
                                            .child(
                                                div()
                                                    .w(px(22.))
                                                    .font_family("Consolas")
                                                    .text_size(px(9.5))
                                                    .text_color(p.dim)
                                                    .child(format!("{:02}", i + 1)),
                                            )
                                            .child(
                                                div()
                                                    .flex_1()
                                                    .text_size(px(11.5))
                                                    .text_color(p.muted)
                                                    .child(short(&sh.name, 22)),
                                            )
                                            .child(
                                                div()
                                                    .font_family("Consolas")
                                                    .text_size(px(9.))
                                                    .text_color(p.dim)
                                                    .child(format!("{} 集", sh.episodes)),
                                            )
                                    })),
                            ),
                    ),
            )
    }

}
