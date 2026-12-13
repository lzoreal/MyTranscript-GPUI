//! MyTranscript × GPUI 探针
//!
//! 目的：不迁移项目，只用 GPUI 手搓一屏「播放器 + 单集列表」，
//! 量一下声明式写法、构建成本、中文字形、交互手感，再决定要不要继续。

use gpui::prelude::*;
use gpui::{
    App, Bounds, Context, FontWeight, SharedString, Window, WindowBounds, WindowOptions, div, px,
    relative, rgb, size,
};

const BG: u32 = 0x0f0f13;
const PANEL: u32 = 0x16161c;
const PANEL_HI: u32 = 0x1d1d25;
const LINE: u32 = 0x26262f;
const INK: u32 = 0xe9e9ef;
const INK_DIM: u32 = 0x8b8b99;
const ACCENT: u32 = 0x4c8dff;

struct Episode {
    title: SharedString,
    show: SharedString,
    minutes: u32,
    done: f32,
}

struct PlayerApp {
    episodes: Vec<Episode>,
    current: usize,
    playing: bool,
    nav: usize,
}

impl PlayerApp {
    fn new(_cx: &mut Context<Self>) -> Self {
        let episodes = vec![
            ("第 218 期 · 为什么 GPU 比 CPU 快", "硬地骇客", 62, 0.42),
            (
                "第 217 期 · 从 Atom 到 Zed：编辑器四十年",
                "硬地骇客",
                48,
                0.0,
            ),
            ("Rust 的所有权到底解决了什么", "代码之外", 55, 0.0),
            (
                "一个人维护 14 个播客管线是什么体验",
                "独立开发日记",
                37,
                0.0,
            ),
            ("为什么你的启动时间多了 800ms", "性能调优台", 29, 0.0),
        ]
        .into_iter()
        .map(|(t, s, m, d)| Episode {
            title: t.into(),
            show: s.into(),
            minutes: m,
            done: d,
        })
        .collect();

        Self {
            episodes,
            current: 0,
            playing: true,
            nav: 0,
        }
    }
}

impl Render for PlayerApp {
    fn render(&mut self, _window: &mut Window, cx: &mut Context<Self>) -> impl IntoElement {
        let nav_labels = ["首页", "播客库", "发现", "设置"];
        let nav_icons = ["◉", "▤", "◎", "⚙"];

        let sidebar = div()
            .flex()
            .flex_col()
            .w(px(212.))
            .h_full()
            .flex_shrink_0()
            .bg(rgb(PANEL))
            .border_r_1()
            .border_color(rgb(LINE))
            .px_3()
            .py_5()
            .gap_1()
            .child(
                div()
                    .px_3()
                    .pb_5()
                    .text_lg()
                    .font_weight(FontWeight::SEMIBOLD)
                    .text_color(rgb(INK))
                    .child("MyTranscript"),
            )
            .children(nav_labels.into_iter().enumerate().map(|(i, label)| {
                let active = i == self.nav;
                div()
                    .id(("nav", i))
                    .flex()
                    .items_center()
                    .gap_3()
                    .h(px(40.))
                    .px_3()
                    .rounded_md()
                    .text_sm()
                    .cursor_pointer()
                    .when(active, |el| el.bg(rgb(PANEL_HI)).text_color(rgb(INK)))
                    .when(!active, |el| el.text_color(rgb(INK_DIM)))
                    .hover(|s| s.bg(rgb(PANEL_HI)))
                    .child(div().w(px(16.)).child(nav_icons[i]))
                    .child(label)
                    .on_click(cx.listener(move |this, _, _, cx| {
                        this.nav = i;
                        cx.notify();
                    }))
            }));

        let header = div()
            .flex()
            .flex_col()
            .gap_1()
            .px_7()
            .pt_6()
            .pb_4()
            .child(
                div()
                    .text_2xl()
                    .font_weight(FontWeight::SEMIBOLD)
                    .child("继续收听"),
            )
            .child(div().text_sm().text_color(rgb(INK_DIM)).child(format!(
                "{} 个待听单集 · 本周已听 4 小时",
                self.episodes.len()
            )));

        let current = self.current;
        let list = div()
            .id("episode-list")
            .flex()
            .flex_col()
            .flex_1()
            .min_h_0()
            .px_5()
            .gap_2()
            .overflow_hidden()
            .children(self.episodes.iter().enumerate().map(|(i, ep)| {
                let selected = i == current;
                div()
                    .id(("ep", i))
                    .flex()
                    .items_center()
                    .gap_4()
                    .px_4()
                    .py_3()
                    .rounded_lg()
                    .cursor_pointer()
                    .when(selected, |el| el.bg(rgb(PANEL)))
                    .hover(|s| s.bg(rgb(PANEL)))
                    .child(
                        div()
                            .flex()
                            .items_center()
                            .justify_center()
                            .size(px(44.))
                            .rounded_md()
                            .flex_shrink_0()
                            .bg(if selected { rgb(ACCENT) } else { rgb(PANEL_HI) })
                            .text_sm()
                            .font_weight(FontWeight::SEMIBOLD)
                            .child(if selected && self.playing {
                                "❙❙"
                            } else {
                                "▶"
                            }),
                    )
                    .child(
                        div()
                            .flex()
                            .flex_col()
                            .flex_1()
                            .gap_1()
                            .overflow_hidden()
                            .child(
                                div()
                                    .text_sm()
                                    .font_weight(FontWeight::MEDIUM)
                                    .when(selected, |el| el.text_color(rgb(ACCENT)))
                                    .child(ep.title.clone()),
                            )
                            .child(
                                div()
                                    .text_xs()
                                    .text_color(rgb(INK_DIM))
                                    .child(format!("{} · {} 分钟", ep.show, ep.minutes)),
                            ),
                    )
                    .child(
                        div()
                            .flex()
                            .flex_col()
                            .items_end()
                            .gap_2()
                            .w(px(120.))
                            .flex_shrink_0()
                            .child(div().text_xs().text_color(rgb(INK_DIM)).child(
                                if ep.done > 0.0 {
                                    format!("已听 {}%", (ep.done * 100.0) as u32)
                                } else {
                                    "未开始".to_string()
                                },
                            ))
                            .child(div().w_full().h(px(3.)).rounded_full().bg(rgb(LINE)).when(
                                ep.done > 0.0,
                                |el| {
                                    el.child(
                                        div()
                                            .h_full()
                                            .rounded_full()
                                            .bg(rgb(if selected { ACCENT } else { 0x55555f }))
                                            .w(relative(ep.done)),
                                    )
                                },
                            )),
                    )
                    .on_click(cx.listener(move |this, _, _, cx| {
                        this.current = i;
                        this.playing = true;
                        cx.notify();
                    }))
            }));

        let now = &self.episodes[self.current];
        let dock = div()
            .flex()
            .items_center()
            .gap_5()
            .h(px(88.))
            .px_7()
            .border_t_1()
            .border_color(rgb(LINE))
            .bg(rgb(PANEL))
            .child(div().size(px(52.)).rounded_md().bg(rgb(ACCENT)))
            .child(
                div()
                    .flex()
                    .flex_col()
                    .gap_1()
                    .flex_1()
                    .min_w_0()
                    .overflow_hidden()
                    .child(
                        div()
                            .text_sm()
                            .font_weight(FontWeight::SEMIBOLD)
                            .child(now.title.clone()),
                    )
                    .child(
                        div()
                            .text_xs()
                            .text_color(rgb(INK_DIM))
                            .child(format!("{} · 12:31 / 48:00", now.show)),
                    ),
            )
            .child(
                div()
                    .flex()
                    .items_center()
                    .gap_4()
                    .child(div().text_sm().text_color(rgb(INK_DIM)).child("−15"))
                    .child(
                        div()
                            .id("play")
                            .flex()
                            .items_center()
                            .justify_center()
                            .size(px(44.))
                            .rounded_full()
                            .bg(rgb(ACCENT))
                            .text_color(rgb(0xffffff))
                            .text_sm()
                            .cursor_pointer()
                            .child(if self.playing { "❙❙" } else { "▶" })
                            .on_click(cx.listener(|this, _, _, cx| {
                                this.playing = !this.playing;
                                cx.notify();
                            })),
                    )
                    .child(div().text_sm().text_color(rgb(INK_DIM)).child("+30")),
            );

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
                    .child(header)
                    .child(list)
                    .child(dock),
            )
    }
}

fn main() {
    gpui_platform::application().run(|cx: &mut App| {
        let bounds = Bounds::centered(None, size(px(1180.), px(760.)), cx);
        cx.open_window(
            WindowOptions {
                window_bounds: Some(WindowBounds::Windowed(bounds)),
                ..Default::default()
            },
            |_window, cx| cx.new(|cx| PlayerApp::new(cx)),
        )
        .detach_and_log_err(cx);
        cx.activate(true);
    });
}
