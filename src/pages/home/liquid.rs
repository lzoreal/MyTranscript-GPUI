//! 液态玻璃（ct-pack-liquid-glass）首页：真壳 `.ledger-home` 的大玻璃 hero +
//! 「今日编辑选择」内卡 + 「三步开始用 MyTranscript」引导 + 继续收听大卡。

use super::super::*;
use crate::app::{AppState, Page, short};
use crate::icons;
use crate::theme::Palette;
use crate::ui::{self};
use gpui::{Div, FontWeight, div, px};

impl AppState {
    pub(in crate::pages) fn home_liquid(
        &mut self,
        p: &Palette,
        cx: &mut gpui::Context<Self>,
    ) -> Div {
        let light = p.pack == crate::theme::Pack::Glass2;
        let episodes = self.library.episodes().clone();
        let subscribed = self.library.subscribed().clone();
        let n_subs = subscribed.len();
        let first = episodes.first().cloned();
        let has_progress = episodes.iter().any(|e| self.ratio(e) > 0.001);
        let step1 = n_subs > 0;
        let step2 = has_progress;
        let step3 = self.ui.page_last() == Page::Reader || self.ui.page() == Page::Reader;
        let done_n = [step1, step2, step3].iter().filter(|x| **x).count();

        let play_id = first.as_ref().map(|e| e.id.clone()).unwrap_or_default();

        // ---- hero 左列：眉标 / 两行大标题 / 副标 / 搜索胶囊 ----
        let hero_search = if light {
            // 真壳 glass2：hero 内是下划线式搜索（无胶囊底），右侧圆形描边箭头。
            div()
                .id("lg-home-search")
                .flex()
                .items_center()
                .gap(px(10.))
                .h(px(46.))
                .w_full()
                .max_w(px(520.))
                .mt(px(18.))
                .pb(px(8.))
                .border_b_1()
                .border_color(crate::theme::tokens::fixed_rgba_16223a26())
                .cursor_pointer()
                .on_click(cx.listener(|this, _, _, cx| {
                    this.go(Page::Search, cx);
                }))
                .child(icons::icon("search", 15., p.accent))
                .child(
                    div()
                        .flex_1()
                        .text_size(px(14.))
                        .text_color(p.muted)
                        .child("在播客和单集里搜索…"),
                )
                .child(
                    div()
                        .size(px(34.))
                        .rounded_full()
                        .border_1()
                        .border_color(crate::theme::tokens::fixed_rgba_16223a59())
                        .bg(crate::theme::tokens::fixed_rgba_ffffffb8())
                        .flex()
                        .items_center()
                        .justify_center()
                        .child(icons::icon("chevron_right", 15., p.ink)),
                )
        } else {
            div()
                .id("lg-home-search")
                .flex()
                .items_center()
                .gap(px(10.))
                .h(px(48.))
                .w_full()
                .mt(px(20.))
                .px(px(16.))
                .rounded(px(14.))
                .border_1()
                .border_color(crate::theme::tokens::fixed_rgba_ffffff24())
                .bg(crate::theme::tokens::fixed_rgba_060a1466())
                .cursor_pointer()
                .on_click(cx.listener(|this, _, _, cx| {
                    this.go(Page::Search, cx);
                }))
                .child(icons::icon("search", 15., p.accent))
                .child(
                    div()
                        .flex_1()
                        .text_size(px(13.5))
                        .text_color(p.muted)
                        .child("在播客和单集里搜索…"),
                )
                .child(
                    div()
                        .size(px(38.))
                        .rounded_full()
                        .bg(crate::theme::tokens::fixed_rgba_9fe8ffff())
                        .flex()
                        .items_center()
                        .justify_center()
                        .child(icons::icon(
                            "chevron_right",
                            16.,
                            crate::theme::tokens::fixed_rgba_06101cff(),
                        )),
                )
        };

        let hero_left = div()
            .flex()
            .flex_col()
            .items_start()
            .flex_1()
            .min_w(px(0.))
            .child(
                div()
                    .text_size(px(10.5))
                    .font_family("Consolas")
                    .font_weight(FontWeight::BOLD)
                    .text_color(p.accent)
                    .child(ui::tracked(&self.region_text(
                        "home.kicker",
                        "PERSONAL PODCAST LEDGER · 12月12日星期六",
                    ))),
            )
            .child(
                div()
                    .mt(px(if light { 9. } else { 14. }))
                    .line_height(px(72.))
                    .font_family(p.font())
                    .text_size(px(if light { 70. } else { 74. }))
                    .font_weight(if light {
                        FontWeight::MEDIUM
                    } else {
                        FontWeight::EXTRA_BOLD
                    })
                    .text_color(p.ink)
                    .child("Listen."),
            )
            .child(
                div()
                    .line_height(px(72.))
                    .font_family(p.font())
                    .text_size(px(if light { 70. } else { 74. }))
                    .font_weight(if light {
                        FontWeight::MEDIUM
                    } else {
                        FontWeight::EXTRA_BOLD
                    })
                    .text_color(if light { p.accent } else { p.accent2 })
                    .child("Read."),
            )
            .child(
                div()
                    .mt(px(16.))
                    .when(light, |d| {
                        d.max_w(px(460.)).text_size(px(15.)).line_height(px(26.))
                    })
                    .when(!light, |d| d.text_size(px(13.5)))
                    .text_color(p.soft)
                    .child("把订阅、进度排成一张可以扫读的版面。今天该听什么，一眼就能看到。"),
            )
            .child(hero_search);

        // ---- hero 右列：今日编辑选择（内嵌玻璃卡，整卡可点继续听）----
        let pick_id = play_id.clone();
        let pick = div()
            .id("lg-home-pick")
            .when(light, |d| {
                // 真壳 glass2 `.ledger-mast` 右列：不是内嵌白卡，而是左侧 1px 分隔线 + 底对齐文字块。
                d.w(px(260.))
                    .h(px(150.))
                    .flex_shrink_0()
                    .border_l_1()
                    .border_color(crate::theme::tokens::fixed_rgba_16223a1f())
                    .bg(gpui::Background::from(crate::theme::tokens::white_0()))
                    .pl(px(24.))
                    .flex()
                    .flex_col()
                    .justify_end()
            })
            .when(!light, |d| {
                d.w(px(331.))
                    .h(px(270.))
                    .flex_shrink_0()
                    .rounded(px(20.))
                    .border_1()
                    .border_color(crate::theme::tokens::fixed_rgba_ffffff1c())
                    .bg(crate::theme::tokens::white_04())
                    .px(px(26.))
                    .flex()
                    .flex_col()
                    .justify_center()
            })
            .cursor_pointer()
            .when(!pick_id.is_empty(), |d| {
                d.on_click(cx.listener(move |this, _, _, cx| {
                    if let Some(ep) = this
                        .library
                        .episodes()
                        .iter()
                        .find(|e| e.id == pick_id)
                        .cloned()
                    {
                        this.play_episode(ep, cx);
                    }
                }))
            })
            .child(
                div()
                    .text_size(px(10.5))
                    .font_family("Consolas")
                    .font_weight(FontWeight::BOLD)
                    .text_color(p.accent)
                    .child("今日编辑选择"),
            )
            .child(
                div()
                    .mt(px(12.))
                    .text_size(px(14.))
                    .text_color(p.ink)
                    .child("从上次停下的地方继续。"),
            )
            .child(
                div()
                    .mt(px(28.))
                    .flex()
                    .items_end()
                    .gap(px(8.))
                    .text_size(px(12.))
                    .text_color(p.muted)
                    .child("你的订阅")
                    .child(
                        div()
                            .font_family(p.font())
                            .text_size(px(36.))
                            .line_height(px(36.))
                            .font_weight(FontWeight::BOLD)
                            .text_color(if light { p.accent } else { p.accent2 })
                            .child(format!("{n_subs}")),
                    )
                    .child("个节目"),
            );

        let hero_bg: gpui::Background = if light {
            gpui::linear_gradient(
                150.,
                gpui::linear_color_stop(crate::theme::tokens::fixed_rgba_ffffff9e(), 0.),
                gpui::linear_color_stop(crate::theme::tokens::fixed_rgba_ffffff4d(), 1.),
            )
        } else {
            gpui::linear_gradient(
                150.,
                gpui::linear_color_stop(crate::theme::tokens::fixed_rgba_ffffff1c(), 0.),
                gpui::linear_color_stop(crate::theme::tokens::fixed_rgba_0a12229c(), 1.),
            )
        };
        let hero = div()
            .relative()
            .flex()
            .items_center()
            .when(light, |d| d.items_end())
            .gap(px(if light { 28. } else { 36. }))
            .p(px(if light { 32. } else { 36. }))
            .rounded(px(if light { 28. } else { 24. }))
            .border_1()
            .border_color(if light {
                crate::theme::tokens::fixed_rgba_ffffffc7()
            } else {
                p.line
            })
            .when(light, |d| d.bg(hero_bg))
            .when(!light, |d| {
                // 真壳 liquid `.ledger-mast` 是 150° 白→深底渐变 + 左上青色径向高光 + 顶部 1px
                // 内高光；底层页面蓝紫光会透上来。旧实现用单条不透明灰渐变整个盖住，卡片发灰。
                d.overflow_hidden()
                    .child(div().absolute().inset_0().bg(gpui::linear_gradient(
                        150.,
                        gpui::linear_color_stop(crate::theme::tokens::white_17(), 0.),
                        gpui::linear_color_stop(crate::theme::tokens::fixed_rgba_ffffff0d(), 1.),
                    )))
                    .child(div().absolute().inset_0().bg(gpui::linear_gradient(
                        150.,
                        gpui::linear_color_stop(crate::theme::tokens::fixed_rgba_09101e00(), 0.45),
                        gpui::linear_color_stop(crate::theme::tokens::fixed_rgba_09101e57(), 1.),
                    )))
                    .child(radial_glow(
                        crate::theme::tokens::fixed_rgba_8fe3ff29(),
                        600.,
                        170.,
                        89.,
                        0.,
                    ))
                    .child(
                        div()
                            .absolute()
                            .top_0()
                            .left_0()
                            .right_0()
                            .h(px(1.))
                            .bg(crate::theme::tokens::fixed_rgba_ffffff8c()),
                    )
            })
            .child(hero_left)
            .child(pick);

        // ---- 三步引导卡 ----
        let step_box = |n: u8,
                        label: &'static str,
                        done: bool,
                        cx: &mut gpui::Context<Self>,
                        play_id: String| {
            let id = format!("lg-step-{n}");
            let mut b = div()
                .id(id)
                .flex()
                .items_center()
                .gap(px(10.))
                .flex_1()
                .min_w(px(0.))
                .h(px(42.))
                .px(px(12.))
                .rounded(px(12.))
                .border_1()
                .border_color(if done {
                    if light {
                        crate::theme::tokens::fixed_rgba_3356ff40()
                    } else {
                        crate::theme::tokens::fixed_rgba_8fe3ff4d()
                    }
                } else {
                    if light {
                        crate::theme::tokens::fixed_rgba_16223a1f()
                    } else {
                        crate::theme::tokens::fixed_rgba_ffffff1f()
                    }
                })
                .bg(if done {
                    if light {
                        crate::theme::tokens::fixed_rgba_3356ff12()
                    } else {
                        crate::theme::tokens::fixed_rgba_8fe3ff17()
                    }
                } else {
                    if light {
                        crate::theme::tokens::fixed_rgba_ffffff40()
                    } else {
                        crate::theme::tokens::white_03()
                    }
                })
                .cursor_pointer()
                .child(
                    div()
                        .size(px(20.))
                        .rounded_full()
                        .flex()
                        .items_center()
                        .justify_center()
                        .when(done, |d| d.bg(p.accent))
                        .when(!done, |d| {
                            d.border_1()
                                .border_color(crate::theme::tokens::fixed_rgba_ffffff40())
                        })
                        .when(done, |d| {
                            d.child(icons::icon(
                                "check",
                                11.,
                                if light {
                                    crate::theme::tokens::fixed_rgb_ffffffff()
                                } else {
                                    crate::theme::tokens::fixed_rgba_06101cff()
                                },
                            ))
                        })
                        .when(!done, |d| {
                            d.text_size(px(10.5))
                                .text_color(p.muted)
                                .child(format!("{n}"))
                        }),
                )
                .child(
                    div()
                        .text_size(px(12.5))
                        .text_color(if done { p.ink } else { p.soft })
                        .child(label),
                );
            b = b.on_click(cx.listener(move |this, _, _, cx| {
                match n {
                    1 => {
                        this.go(Page::Library, cx);
                    }
                    2 => {
                        if let Some(ep) = this
                            .library
                            .episodes()
                            .iter()
                            .find(|e| e.id == play_id)
                            .cloned()
                        {
                            this.play_episode(ep, cx);
                        }
                    }
                    _ => {
                        if let Some(ep) = this
                            .library
                            .episodes()
                            .iter()
                            .find(|e| e.id == play_id)
                            .cloned()
                        {
                            this.play_episode(ep, cx);
                        }
                    }
                }
            }));
            b
        };

        let guide = div()
            .mt(px(14.))
            .p(px(18.))
            .rounded(px(18.))
            .border_1()
            .border_color(crate::theme::tokens::fixed_rgba_ffffff1a())
            .bg(crate::theme::tokens::fixed_rgba_ffffff0d())
            .flex()
            .flex_col()
            .child(
                div()
                    .flex()
                    .items_center()
                    .justify_between()
                    .child(
                        div()
                            .text_size(px(14.))
                            .font_weight(FontWeight::BOLD)
                            .text_color(p.ink)
                            .child("三步开始用 MyTranscript"),
                    )
                    .child(
                        div()
                            .text_size(px(11.5))
                            .text_color(p.muted)
                            .child(format!("{done_n} / 3 完成")),
                    ),
            )
            .child(
                div()
                    .mt(px(14.))
                    .flex()
                    .items_center()
                    .gap(px(12.))
                    .child(step_box(1, "订阅一档节目", step1, cx, play_id.clone()))
                    .child(step_box(2, "播放任意一集", step2, cx, play_id.clone()))
                    .child(step_box(3, "打开一集文字稿", step3, cx, play_id.clone())),
            )
            .child(
                div()
                    .mt(px(14.))
                    .flex()
                    .items_center()
                    .justify_between()
                    .child(
                        div()
                            .text_size(px(11.5))
                            .text_color(p.muted)
                            .child("不用配置也能离线听；AI 功能之后在设置里再开。"),
                    )
                    .child(
                        div()
                            .flex()
                            .items_center()
                            .gap(px(8.))
                            .child(
                                div()
                                    .id("lg-guide-skip")
                                    .h(px(32.))
                                    .px(px(14.))
                                    .flex()
                                    .items_center()
                                    .rounded_full()
                                    .border_1()
                                    .border_color(crate::theme::tokens::fixed_rgba_ffffff29())
                                    .text_size(px(12.))
                                    .text_color(p.soft)
                                    .cursor_pointer()
                                    .on_click(cx.listener(|this, _, _, cx| {
                                        *this.ui.guide_hidden_mut() = true;
                                        cx.notify();
                                    }))
                                    .child("跳过引导"),
                            )
                            .child(
                                div()
                                    .id("lg-guide-resume")
                                    .h(px(32.))
                                    .px(px(14.))
                                    .flex()
                                    .items_center()
                                    .rounded_full()
                                    .bg(crate::theme::tokens::fixed_rgba_9fe8ffff())
                                    .text_size(px(12.))
                                    .font_weight(FontWeight::MEDIUM)
                                    .text_color(crate::theme::tokens::fixed_rgba_06101cff())
                                    .cursor_pointer()
                                    .on_click(cx.listener(move |this, _, _, cx| {
                                        *this.ui.guide_hidden_mut() = true;
                                        if let Some(ep) = this
                                            .library
                                            .episodes()
                                            .iter()
                                            .find(|e| e.id == play_id)
                                            .cloned()
                                        {
                                            this.play_episode(ep, cx);
                                        } else {
                                            cx.notify();
                                        }
                                    }))
                                    .child("回去继续听"),
                            ),
                    ),
            );

        // ---- 继续收听大卡 ----
        let cont = if let Some(ep) = first {
            let id = ep.id.clone();
            let ratio = self.ratio(&ep).clamp(0., 1.);
            let heard = ratio * ep.seconds as f32;
            div()
                .id("lg-home-continue")
                .mt(px(if light { 18. } else { 4. }))
                .flex()
                .items_center()
                .gap(px(if light { 22. } else { 24. }))
                .when(light, |d| d.p(px(20.)).rounded(px(22.)))
                .when(!light, |d| {
                    d.pt(px(16.))
                        .pb(px(16.))
                        .pl(px(16.))
                        .pr(px(22.))
                        .rounded(px(28.))
                })
                .border_1()
                .border_color(if light {
                    crate::theme::tokens::fixed_rgba_ffffffc7()
                } else {
                    crate::theme::tokens::fixed_rgba_ffffff1c()
                })
                .bg(if light {
                    crate::theme::tokens::fixed_rgba_ffffff85()
                } else {
                    crate::theme::tokens::fixed_rgba_ffffff0d()
                })
                .cursor_pointer()
                .on_click(cx.listener(move |this, _, _, cx| {
                    if let Some(ep) = this.library.episodes().iter().find(|e| e.id == id).cloned() {
                        this.play_episode(ep, cx);
                    }
                }))
                .child(
                    div()
                        .rounded(px(if light { 2. } else { 20. }))
                        .overflow_hidden()
                        .child(ui::cover(
                            self.rt.art(),
                            ui::initial_of(&ep.show),
                            if light { 180. } else { 150. },
                            &ep.slug,
                            0.,
                        )),
                )
                .child(
                    div()
                        .flex()
                        .flex_col()
                        .flex_1()
                        .min_w(px(0.))
                        .child(
                            div()
                                .font_family(p.font())
                                .text_size(px(if light { 25. } else { 26. }))
                                .font_weight(if light {
                                    FontWeight::MEDIUM
                                } else {
                                    FontWeight::SEMIBOLD
                                })
                                .text_color(p.ink)
                                .overflow_hidden()
                                .child(short(&ep.title, 52)),
                        )
                        .child(
                            div()
                                .mt(px(if light { 6. } else { 7. }))
                                .text_size(px(if light { 11.5 } else { 12.5 }))
                                .text_color(p.muted)
                                .child(format!(
                                    "{} · 已听 {} / {}",
                                    ep.show,
                                    fmt_dur(heard),
                                    fmt_dur(ep.seconds as f32)
                                )),
                        )
                        .child(
                            div()
                                .mt(px(if light { 16. } else { 13. }))
                                .w_full()
                                .child(ui::meter(p, ratio, 4.)),
                        ),
                )
                .child(
                    div()
                        .size(px(if light { 46. } else { 50. }))
                        .rounded_full()
                        .when(light, |d| {
                            d.bg(crate::theme::tokens::fixed_rgba_ffffffe6())
                                .border_1()
                                .border_color(crate::theme::tokens::fixed_rgba_16223a40())
                        })
                        .when(!light, |d| {
                            d.bg(crate::theme::tokens::fixed_rgba_9fe8ffff())
                        })
                        .flex()
                        .items_center()
                        .justify_center()
                        .child(icons::icon(
                            "play",
                            18.,
                            if light {
                                crate::theme::tokens::fixed_rgb_16223a()
                            } else {
                                crate::theme::tokens::fixed_rgba_06101cff()
                            },
                        )),
                )
        } else {
            div()
                .id("lg-home-continue-empty")
                .mt(px(14.))
                .p(px(24.))
                .rounded(px(20.))
                .border_1()
                .border_color(p.line2)
                .text_size(px(12.5))
                .text_color(p.muted)
                .child("还没有收听记录；订阅后新单集会出现这里。")
        };

        div()
            .flex()
            .flex_col()
            .w_full()
            .max_w(px(if light { crate::layout::REF_W } else { 1240. }))
            .mx_auto()
            // 真壳 `.page{padding-top:26px}` + `.ledger-home{padding-top:34px(glass2)/30px(lg)}`
            // + glass2 `.ledger-mast{margin-top:20px}`；外层这里补 ledger-home 内垫与 margin。
            .when(light, |d| d.mt(px(20.)).pt(px(34.)))
            .when(!light, |d| d.mt(px(0.)).pt(px(30.)))
            .child(hero)
            .when(!light && !self.ui.guide_hidden(), |d| d.child(guide))
            .child(
                div()
                    .mt(px(26.))
                    .flex()
                    .items_center()
                    .justify_between()
                    .child(
                        div()
                            .text_size(px(17.))
                            .font_weight(FontWeight::BOLD)
                            .text_color(p.ink)
                            .child("继续收听"),
                    )
                    .child(
                        div()
                            .text_size(px(11.5))
                            .text_color(p.muted)
                            .child("上次停在这里"),
                    ),
            )
            .child(cont)
    }
}

/// GPUI 0.3 无径向渐变：用同心椭圆叠出线性 alpha 回落的径向光斑（与 `app/theme.rs::glass_backdrop` 同法）。
fn radial_glow(color: gpui::Rgba, rx: f32, ry: f32, cx: f32, cy: f32) -> Div {
    let n = 32usize;
    let mut layer = div().absolute().top_0().left_0().size_full();
    for i in (1..=n).rev() {
        let t = i as f32 / n as f32;
        let a = color.a / (n as f32 - color.a * (n - i) as f32);
        layer = layer.child(
            div()
                .absolute()
                .left(px(cx - rx * t))
                .top(px(cy - ry * t))
                .w(px(rx * t * 2.))
                .h(px(ry * t * 2.))
                .rounded_full()
                .bg(gpui::Rgba { a, ..color }),
        );
    }
    layer
}

/// 与真壳 `fmt()` 一致：不足一小时显示 `mm:ss`，超过才带小时。
fn fmt_dur(secs: f32) -> String {
    let s = secs.max(0.) as u32;
    let (h, m, x) = (s / 3600, (s % 3600) / 60, s % 60);
    if h > 0 {
        format!("{}:{:02}:{:02}", h, m, x)
    } else {
        format!("{:02}:{:02}", m, x)
    }
}
