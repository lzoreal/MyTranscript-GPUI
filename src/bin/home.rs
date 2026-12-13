//! 1:1 复刻 MyTranscript 桌面首页（news 主题 / 1440×900）。
//!
//! 设计令牌全部照抄 site/player.css 的 `[data-theme="news"]` 块，
//! 布局照抄 `.ledger-home`（max-width 1120 + 左右 44，三栏 1.62fr / 1fr / 1fr）。

use gpui::prelude::*;
use gpui::{
    App, Bounds, Context, FontWeight, Window, WindowBounds, WindowOptions, div, px, rgb, rgba, size,
};

// —— news 主题令牌 ——
const BG: u32 = 0xfaf8f3;
const PANEL: u32 = 0xfffdf8;
const INK: u32 = 0x14130f;
const MUTED: u32 = 0x6f6a5e;
const LINE: u32 = 0xd9d3c6;
const LINE2: u32 = 0xe8e2d5;
const ACCENT: u32 = 0x8a5a15;
const ACCENT2: u32 = 0xa8402a;

const SERIF: &str = "Georgia";

struct Home {
    nav: usize,
}

impl Home {
    fn new(_cx: &mut Context<Self>) -> Self {
        Self { nav: 0 }
    }

    fn nav_row(
        &self,
        i: usize,
        glyph: &'static str,
        label: &'static str,
        cx: &mut Context<Self>,
    ) -> impl IntoElement {
        let active = self.nav == i;
        div()
            .id(("nav", i))
            .flex()
            .items_center()
            .gap(px(12.))
            .h(px(30.))
            .mb(px(4.))
            .px(px(12.))
            .rounded_sm()
            .cursor_pointer()
            .text_size(px(12.5))
            .when(active, |el| {
                el.bg(rgb(INK))
                    .text_color(rgb(BG))
                    .child(div().w(px(16.)).text_size(px(12.)).child(glyph))
            })
            .when(active, |el| el)
            .when(!active, |el| {
                el.text_color(rgb(MUTED))
                    .hover(|s| s.bg(rgba(0x14130f10)).text_color(rgb(INK)))
                    .child(div().w(px(16.)).text_size(px(12.)).child(glyph))
            })
            .child(label)
            .on_click(cx.listener(move |this, _, _, cx| {
                this.nav = i;
                cx.notify();
            }))
    }
}

impl Render for Home {
    fn render(&mut self, _window: &mut Window, cx: &mut Context<Self>) -> impl IntoElement {
        let side_section = |title: &'static str| {
            div()
                .pt(px(10.))
                .pb(px(10.))
                .px(px(12.))
                .text_size(px(10.5))
                .text_color(rgb(MUTED))
                .child(title)
        };

        let sidebar = div()
            .flex()
            .flex_col()
            .w(px(220.))
            .h_full()
            .flex_shrink_0()
            .bg(rgb(PANEL))
            .border_r_1()
            .border_color(rgba(0x14130f1f))
            .px(px(14.))
            .pt(px(22.))
            .pb(px(22.))
            .child(
                div()
                    .flex()
                    .items_center()
                    .gap(px(12.))
                    .px(px(10.))
                    .pb(px(26.))
                    .child(
                        div()
                            .size(px(38.))
                            .rounded(px(8.))
                            .bg(rgb(PANEL))
                            .border_1()
                            .border_color(rgb(INK))
                            .flex()
                            .items_center()
                            .justify_center()
                            .text_color(rgb(INK))
                            .text_size(px(15.))
                            .child("▤"),
                    )
                    .child(
                        div()
                            .flex()
                            .flex_col()
                            .child(
                                div()
                                    .text_size(px(19.))
                                    .font_weight(FontWeight::BOLD)
                                    .child("MyTranscript"),
                            )
                            .child(
                                div()
                                    .mt(px(4.))
                                    .text_size(px(9.5))
                                    .text_color(rgb(MUTED))
                                    .child("LISTEN · READ"),
                            ),
                    ),
            )
            .child(side_section("工作台"))
            .child(self.nav_row(0, "⌂", "首页", cx))
            .child(self.nav_row(1, "▤", "播客库", cx))
            .child(self.nav_row(2, "🗀", "本地文件", cx))
            .child(self.nav_row(3, "⤓", "下载管理", cx))
            .child(self.nav_row(4, "✦", "发现", cx))
            .child(self.nav_row(5, "◉", "电台", cx))
            .child(self.nav_row(6, "⌕", "搜索", cx))
            .child(
                div()
                    .mt(px(8.))
                    .pt(px(8.))
                    .border_t_1()
                    .border_color(rgba(0x14130f14))
                    .px(px(0.)),
            )
            .child(side_section("你的收听"))
            .child(self.nav_row(7, "✉", "收件箱", cx))
            .child(self.nav_row(8, "≡", "播放队列", cx))
            .child(self.nav_row(9, "↻", "收听历史", cx))
            .child(self.nav_row(10, "▨", "统计与回顾", cx))
            .child(self.nav_row(11, "☆", "收藏", cx))
            .child(self.nav_row(12, "✎", "笔记", cx))
            .child(self.nav_row(13, "◱", "收听模式", cx))
            .child(self.nav_row(14, "⚙", "设置", cx))
            .child(
                div().mt(px(18.)).px(px(8.)).child(
                    div()
                        .w_full()
                        .py(px(9.))
                        .border_1()
                        .border_color(rgb(INK))
                        .flex()
                        .items_center()
                        .justify_center()
                        .text_size(px(12.))
                        .font_weight(FontWeight::BOLD)
                        .cursor_pointer()
                        .hover(|s| s.bg(rgb(INK)).text_color(rgb(BG)))
                        .child("＋  添加 RSS"),
                ),
            );

        let topbar = div()
            .flex()
            .items_center()
            .justify_between()
            .h(px(70.))
            .px(px(28.))
            .border_b_1()
            .border_color(rgb(INK))
            .child(
                div()
                    .flex()
                    .items_center()
                    .gap(px(12.))
                    .child(
                        div()
                            .size(px(17.))
                            .border_1()
                            .border_color(rgb(MUTED))
                            .child(div().w(px(2.)).h_full().bg(rgb(MUTED))),
                    )
                    .child(
                        div()
                            .text_size(px(12.5))
                            .font_weight(FontWeight::MEDIUM)
                            .child("首页"),
                    ),
            )
            .child(
                div()
                    .flex()
                    .items_center()
                    .gap(px(10.))
                    .child(
                        div()
                            .size(px(26.))
                            .rounded_full()
                            .border_1()
                            .border_color(rgb(LINE))
                            .flex()
                            .items_center()
                            .justify_center()
                            .text_size(px(11.))
                            .text_color(rgb(MUTED))
                            .child("◍"),
                    )
                    .child(
                        div()
                            .size(px(26.))
                            .rounded_full()
                            .border_1()
                            .border_color(rgb(LINE))
                            .flex()
                            .items_center()
                            .justify_center()
                            .text_size(px(11.))
                            .text_color(rgb(MUTED))
                            .child("☰"),
                    ),
            );

        let eyebrow = div()
            .text_size(px(10.))
            .text_color(rgb(MUTED))
            .child("PERSONAL PODCAST LEDGER · 12月12日星期六");

        let search = div()
            .flex()
            .items_center()
            .gap(px(14.))
            .mt(px(14.))
            .child(
                div()
                    .flex()
                    .items_center()
                    .gap(px(10.))
                    .w(px(302.))
                    .pb(px(7.))
                    .border_b_1()
                    .border_color(rgb(INK))
                    .child(div().text_size(px(13.)).text_color(rgb(ACCENT)).child("⌕"))
                    .child(
                        div()
                            .flex_1()
                            .text_size(px(15.))
                            .text_color(rgb(MUTED))
                            .font_family(SERIF)
                            .child("在播客和单集里搜索…"),
                    ),
            )
            .child(
                div()
                    .size(px(30.))
                    .rounded_full()
                    .border_1()
                    .border_color(rgb(INK))
                    .flex()
                    .items_center()
                    .justify_center()
                    .text_size(px(13.))
                    .cursor_pointer()
                    .hover(|s| s.bg(rgb(INK)).text_color(rgb(BG)))
                    .child("→"),
            );

        let mast_copy = div()
            .flex()
            .flex_col()
            .items_start()
            .child(eyebrow)
            .child(
                div()
                    .mt(px(6.))
                    .font_family(SERIF)
                    .text_size(px(46.))
                    .child("Listen. Read."),
            )
            .child(search);

        let mast_editor = div()
            .flex()
            .flex_col()
            .items_end()
            .w(px(250.))
            .pb(px(4.))
            .child(
                div()
                    .text_size(px(10.5))
                    .text_color(rgb(MUTED))
                    .child("今日编辑选择"),
            )
            .child(
                div()
                    .mt(px(6.))
                    .text_size(px(11.))
                    .text_color(rgb(MUTED))
                    .child("从上次停下的地方继续。"),
            )
            .child(
                div()
                    .mt(px(4.))
                    .flex()
                    .items_end()
                    .gap(px(6.))
                    .text_size(px(11.))
                    .text_color(rgb(MUTED))
                    .child("你的订阅")
                    .child(
                        div()
                            .font_family(SERIF)
                            .text_size(px(26.))
                            .text_color(rgb(ACCENT))
                            .child("0"),
                    )
                    .child("个节目"),
            );

        let mast = div()
            .flex()
            .items_end()
            .justify_between()
            .gap(px(24.))
            .pb(px(9.))
            .child(mast_copy)
            .child(mast_editor);

        let section_head = |title: &'static str, tail: &'static str, tail_accent: bool| {
            div()
                .flex()
                .items_end()
                .justify_between()
                .pb(px(8.))
                .border_b_1()
                .border_color(rgb(LINE))
                .child(div().font_family(SERIF).text_size(px(19.)).child(title))
                .child(
                    div()
                        .text_size(px(10.5))
                        .text_color(rgb(if tail_accent { ACCENT2 } else { MUTED }))
                        .child(tail),
                )
        };

        let empty_card = |caption: &'static str| {
            div()
                .flex()
                .flex_col()
                .items_center()
                .justify_center()
                .gap(px(14.))
                .h(px(250.))
                .mt(px(16.))
                .rounded(px(8.))
                .border_1()
                .border_dashed()
                .border_color(rgba(0x14130f26))
                .child(
                    div()
                        .size(px(18.))
                        .rounded_full()
                        .bg(rgba(0x14130f12))
                        .border_1()
                        .border_color(rgba(0x14130f1f)),
                )
                .child(
                    div()
                        .text_size(px(12.5))
                        .text_color(rgb(MUTED))
                        .child(caption),
                )
        };

        let picks: [(&str, &str); 12] = [
            ("99% Invisible", "订阅"),
            ("Algorithms + Data Structures = …", "订阅"),
            ("Casefile True Crime", "订阅"),
            ("Hidden Brain", "订阅"),
            ("How We Made Your Mother", "订阅"),
            ("Office Ladies", "订阅"),
            ("Programming Throwdown", "订阅"),
            ("SmartLess", "订阅"),
            ("Speaking of Psychology", "订阅"),
            ("The Aspiring Psychologist Podcast", "订阅"),
            ("The Daily", "订阅"),
            ("The Psychology of your 20s", "订阅"),
        ];

        let col_continue = div()
            .flex()
            .flex_col()
            .flex_grow(1.)
            .flex_basis(px(0.))
            .min_w_0()
            .child(section_head("继续收听", "最近 7 天", false))
            .child(empty_card("还没有收听记录；订阅后新单集会出现这里。"));

        let col_recent = div()
            .flex()
            .flex_col()
            .w(px(264.))
            .flex_shrink_0()
            .child(section_head("最近更新", "", false))
            .child(empty_card("订阅节目的最近更新会出现在这里。"));

        let col_picks = div()
            .flex()
            .flex_col()
            .w(px(290.))
            .flex_shrink_0()
            .child(section_head("推荐播客", "编辑精选", true))
            .child(
                div()
                    .flex()
                    .flex_col()
                    .children(picks.into_iter().map(|(name, act)| {
                        div()
                            .flex()
                            .items_center()
                            .justify_between()
                            .h(px(52.))
                            .border_b_1()
                            .border_color(rgb(LINE2))
                            .child(div().font_family(SERIF).text_size(px(13.)).child(name))
                            .child(
                                div()
                                    .text_size(px(11.))
                                    .text_color(rgb(ACCENT2))
                                    .cursor_pointer()
                                    .child(act),
                            )
                    })),
            );

        let grid = div()
            .flex()
            .w_full()
            .gap(px(24.))
            .mt(px(4.))
            .child(col_continue)
            .child(col_recent)
            .child(col_picks);

        let content = div().w(px(1032.)).flex().flex_col().child(mast).child(grid);

        div()
            .flex()
            .flex_row()
            .size_full()
            .bg(rgb(BG))
            .text_color(rgb(INK))
            .child(sidebar)
            .child(
                div()
                    .flex()
                    .flex_col()
                    .flex_1()
                    .h_full()
                    .min_w_0()
                    .overflow_hidden()
                    .child(topbar)
                    .child(
                        div()
                            .flex_1()
                            .overflow_hidden()
                            .flex()
                            .flex_col()
                            .items_center()
                            .pt(px(42.))
                            .child(content),
                    ),
            )
    }
}

fn main() {
    gpui_platform::application().run(|cx: &mut App| {
        let bounds = Bounds::centered(None, size(px(1440.), px(900.)), cx);
        cx.open_window(
            WindowOptions {
                window_bounds: Some(WindowBounds::Windowed(bounds)),
                ..Default::default()
            },
            |_window, cx| cx.new(|cx| Home::new(cx)),
        )
        .detach_and_log_err(cx);
        cx.activate(true);
    });
}
